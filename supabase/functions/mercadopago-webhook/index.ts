import { createClient } from "npm:@supabase/supabase-js@2.49.1";

const encoder = new TextEncoder();

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok");
  if (req.method !== "POST") return new Response("Method not allowed", { status: 405 });

  const secret = Deno.env.get("MERCADOPAGO_WEBHOOK_SECRET");
  const accessToken = Deno.env.get("MERCADOPAGO_ACCESS_TOKEN");
  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!secret || !accessToken || !supabaseUrl || !serviceKey) {
    console.error("Subscription webhook secrets are not configured");
    return new Response("Webhook not configured", { status: 503 });
  }

  const url = new URL(req.url);
  const dataId = (url.searchParams.get("data.id") ?? url.searchParams.get("id") ?? "").toLowerCase();
  const requestId = req.headers.get("x-request-id") ?? "";
  const signature = req.headers.get("x-signature") ?? "";
  const parts = Object.fromEntries(signature.split(",").map((part) => {
    const [key, ...rest] = part.trim().split("=");
    return [key, rest.join("=")];
  }));
  if (!dataId || !requestId || !parts.ts || !parts.v1) {
    return new Response("Missing signature fields", { status: 401 });
  }

  const manifest = `id:${dataId};request-id:${requestId};ts:${parts.ts};`;
  const key = await crypto.subtle.importKey(
    "raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"],
  );
  const digest = new Uint8Array(await crypto.subtle.sign("HMAC", key, encoder.encode(manifest)));
  const expected = Array.from(digest, (b) => b.toString(16).padStart(2, "0")).join("");
  if (!constantTimeEqual(expected, parts.v1)) return new Response("Invalid signature", { status: 401 });

  // Only subscription lifecycle events are handled here. Fetch the canonical state from MP.
  const type = url.searchParams.get("type") ?? url.searchParams.get("topic") ?? "";
  if (type && !["subscription_preapproval", "preapproval"].includes(type)) {
    return new Response("Ignored", { status: 200 });
  }

  const mp = await fetch(`https://api.mercadopago.com/preapproval/${encodeURIComponent(dataId)}`, {
    headers: { "Authorization": `Bearer ${accessToken}` },
  });
  const subscription = await mp.json().catch(() => ({}));
  if (!mp.ok) {
    console.error("Could not fetch canonical subscription state", mp.status);
    return new Response("Could not verify subscription", { status: 502 });
  }

  const userId = subscription.external_reference;
  if (typeof userId !== "string" || !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(userId)) {
    return new Response("Invalid external reference", { status: 400 });
  }

  const statusMap: Record<string, string> = {
    authorized: "active",
    paused: "past_due",
    cancelled: "cancelled",
    pending: "trialing",
  };
  const status = statusMap[String(subscription.status)] ?? "expired";
  const periodEnd = typeof subscription.next_payment_date === "string"
    ? subscription.next_payment_date
    : null;

  const admin = createClient(supabaseUrl, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });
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
