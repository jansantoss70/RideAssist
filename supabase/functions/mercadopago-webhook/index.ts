import { createClient } from "npm:@supabase/supabase-js@2.49.1";

const encoder = new TextEncoder();
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok");
  if (req.method !== "POST") return new Response("Method not allowed", { status: 405 });

  const secret = Deno.env.get("MERCADOPAGO_WEBHOOK_SECRET");
  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!secret || !supabaseUrl || !serviceKey) {
    console.error("Mercado Pago webhook secrets are not configured");
    return new Response("Webhook not configured", { status: 503 });
  }

  const url = new URL(req.url);
  const rawDataId = url.searchParams.get("data.id") ?? url.searchParams.get("id") ?? "";
  const canonicalDataId = rawDataId.toLowerCase();
  const requestId = req.headers.get("x-request-id") ?? "";
  const signature = req.headers.get("x-signature") ?? "";
  const parts = Object.fromEntries(signature.split(",").map((part) => {
    const [key, ...rest] = part.trim().split("=");
    return [key, rest.join("=")];
  }));
  if (!canonicalDataId || !requestId || !parts.ts || !parts.v1) {
    return new Response("Missing signature fields", { status: 401 });
  }

  const manifest = `id:${canonicalDataId};request-id:${requestId};ts:${parts.ts};`;
  const key = await crypto.subtle.importKey(
    "raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"],
  );
  const digest = new Uint8Array(await crypto.subtle.sign("HMAC", key, encoder.encode(manifest)));
  const expected = Array.from(digest, (b) => b.toString(16).padStart(2, "0")).join("");
  if (!constantTimeEqual(expected, parts.v1)) return new Response("Invalid signature", { status: 401 });

  const type = url.searchParams.get("type") ?? url.searchParams.get("topic") ?? "";
  const admin = createClient(supabaseUrl, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  if (type === "order") {
    const payload = await req.json().catch(() => null);
    const payloadOrderId = typeof payload?.data?.id === "string" ? payload.data.id : "";
    if (payload?.type !== "order" || !payloadOrderId ||
        payloadOrderId.toLowerCase() !== canonicalDataId) {
      return new Response("Invalid order notification", { status: 400 });
    }

    if (payload.action !== "order.processed") {
      return new Response("Order event acknowledged", { status: 200 });
    }

    const accessToken = Deno.env.get("MERCADOPAGO_ACCESS_TOKEN");
    const expectedPosId = Deno.env.get("MERCADOPAGO_QR_EXTERNAL_POS_ID");
    if (!accessToken || !expectedPosId) {
      console.error("Mercado Pago QR verification secrets are not configured");
      return new Response("QR webhook not configured", { status: 503 });
    }

    const mp = await fetch(`https://api.mercadopago.com/v1/orders/${encodeURIComponent(rawDataId)}`, {
      headers: { "Authorization": `Bearer ${accessToken}` },
    });
    const order = await mp.json().catch(() => ({}));
    if (!mp.ok) {
      console.error("Could not fetch canonical QR order state", mp.status);
      return new Response("Could not verify order", { status: 502 });
    }

    const externalReference = typeof order.external_reference === "string" ? order.external_reference : "";
    const amount = Number(order.total_amount);
    const currency = order.currency ?? order.currency_id;
    if (
      order.id !== rawDataId ||
      order.type !== "qr" ||
      order.status !== "processed" ||
      order.config?.qr?.external_pos_id !== expectedPosId ||
      !UUID_RE.test(externalReference) ||
      !Number.isFinite(amount) ||
      Math.abs(amount - 9.90) > 0.001 ||
      currency !== "BRL"
    ) {
      return new Response("Order is not an eligible Jan Car Premium payment", { status: 400 });
    }

    const { data: checkout, error: lookupError } = await admin.from("mp_qr_orders")
      .select("user_id, order_id, amount, status")
      .eq("external_reference", externalReference)
      .maybeSingle();
    if (lookupError) {
      console.error("Could not look up Jan Car QR checkout", lookupError.message);
      return new Response("Could not verify checkout", { status: 500 });
    }
    if (!checkout || checkout.order_id !== rawDataId || Number(checkout.amount) !== 9.90) {
      console.error("Processed QR order did not match a pending Jan Car checkout");
      return new Response("Order does not match checkout", { status: 400 });
    }

    const { error: activationError } = await admin.rpc("activate_premium_from_qr_order", {
      p_order_id: rawDataId,
      p_user_id: checkout.user_id,
      p_paid_at: typeof order.last_updated_date === "string" &&
        Number.isFinite(Date.parse(order.last_updated_date))
        ? new Date(order.last_updated_date).toISOString()
        : new Date().toISOString(),
    });
    if (activationError) {
      console.error("Premium activation from QR order failed", activationError.message);
      return new Response("Could not activate Premium", { status: 500 });
    }

    const { error: updateError } = await admin.from("mp_qr_orders")
      .update({ status: "processed", updated_at: new Date().toISOString() })
      .eq("external_reference", externalReference);
    if (updateError) {
      console.error("Could not mark QR checkout processed", updateError.message);
      return new Response("Could not update checkout", { status: 500 });
    }
    return new Response("QR payment processed", { status: 200 });
  }

  // Keep the existing recurring subscription notification flow.
  if (type && !["subscription_preapproval", "preapproval"].includes(type)) {
    return new Response("Ignored", { status: 200 });
  }
  const accessToken = Deno.env.get("MERCADOPAGO_ACCESS_TOKEN");
  if (!accessToken) {
    console.error("Mercado Pago access token is not configured for subscription events");
    return new Response("Subscription webhook not configured", { status: 503 });
  }

  const mp = await fetch(`https://api.mercadopago.com/preapproval/${encodeURIComponent(rawDataId)}`, {
    headers: { "Authorization": `Bearer ${accessToken}` },
  });
  const subscription = await mp.json().catch(() => ({}));
  if (!mp.ok) {
    console.error("Could not fetch canonical subscription state", mp.status);
    return new Response("Could not verify subscription", { status: 502 });
  }

  const userId = subscription.external_reference;
  if (typeof userId !== "string" || !UUID_RE.test(userId)) {
    return new Response("Invalid external reference", { status: 400 });
  }

  const statusMap: Record<string, string> = {
    authorized: "active",
    paused: "past_due",
    cancelled: "cancelled",
    pending: "expired",
  };
  const status = statusMap[String(subscription.status)] ?? "expired";
  const periodEnd = typeof subscription.next_payment_date === "string"
    ? subscription.next_payment_date
    : null;

  const { error } = await admin.from("user_subscriptions").upsert({
    user_id: userId,
    status,
    provider: "mercadopago",
    provider_subscription_id: String(subscription.id),
    current_period_end: periodEnd,
    updated_at: new Date().toISOString(),
  }, { onConflict: "user_id" });
  if (error) {
    console.error("Subscription state update failed", error.message);
    return new Response("Could not update subscription", { status: 500 });
  }
  return new Response("ok", { status: 200 });
});

function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}