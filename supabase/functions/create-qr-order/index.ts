import { createClient } from "npm:@supabase/supabase-js@2.49.1";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return reply(405, { error: "Método não permitido." });

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const mpToken = Deno.env.get("MERCADOPAGO_ACCESS_TOKEN");
  const externalPosId = Deno.env.get("MERCADOPAGO_QR_EXTERNAL_POS_ID");
  if (!supabaseUrl || !anonKey || !serviceKey || !mpToken || !externalPosId) {
    return reply(503, { error: "Checkout QR ainda não foi configurado no servidor." });
  }

  const auth = req.headers.get("Authorization");
  if (!auth?.startsWith("Bearer ")) return reply(401, { error: "Faça login para continuar." });
  const userClient = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: auth } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: { user }, error: authError } = await userClient.auth.getUser();
  if (authError || !user) return reply(401, { error: "Sessão inválida. Entre novamente." });

  const body = await req.json().catch(() => null);
  const requestId = typeof body?.request_id === "string" ? body.request_id : "";
  if (!isUuid(requestId)) return reply(400, { error: "Envie um request_id UUID para evitar cobranças duplicadas." });

  const admin = createClient(supabaseUrl, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });

  let { data: checkout } = await admin.from("mp_qr_orders")
    .select("external_reference, order_id, qr_data, status, expires_at")
    .eq("user_id", user.id)
    .eq("request_id", requestId)
    .maybeSingle();

  if (checkout?.status === "processed") {
    return reply(409, { error: "Este checkout já foi pago." });
  }
  if (checkout?.status === "created" && checkout.expires_at &&
      Date.parse(checkout.expires_at) <= Date.now()) {
    await admin.from("mp_qr_orders").update({ status: "expired", updated_at: new Date().toISOString() })
      .eq("external_reference", checkout.external_reference);
    return reply(410, { error: "Este QR expirou. Inicie um novo checkout." });
  }
  if (checkout?.status === "created" && checkout.order_id && checkout.qr_data && checkout.expires_at) {
    return reply(200, {
      order_id: checkout.order_id,
      qr_data: checkout.qr_data,
      amount: "9.90",
      currency: "BRL",
      expires_at: checkout.expires_at,
    });
  }

  if (!checkout) {
    const externalReference = crypto.randomUUID();
    const { data, error } = await admin.from("mp_qr_orders").insert({
      external_reference: externalReference,
      user_id: user.id,
      request_id: requestId,
      amount: 9.90,
      status: "pending",
    }).select("external_reference, order_id, qr_data, status, expires_at").single();

    if (error) {
      // Recover a concurrent call using the same client-generated idempotency key.
      const recovered = await admin.from("mp_qr_orders")
        .select("external_reference, order_id, qr_data, status, expires_at")
        .eq("user_id", user.id)
        .eq("request_id", requestId)
        .maybeSingle();
      if (recovered.error || !recovered.data) {
        console.error("Could not reserve QR checkout", error.message);
        return reply(500, { error: "Não foi possível iniciar o checkout." });
      }
      checkout = recovered.data;
    } else {
      checkout = data;
    }
  }

  const externalReference = checkout.external_reference;
  const mpResponse = await fetch("https://api.mercadopago.com/v1/orders", {
    method: "POST",
    headers: {
      "Authorization": `Bearer ${mpToken}`,
      "Content-Type": "application/json",
      "X-Idempotency-Key": externalReference,
    },
    body: JSON.stringify({
      type: "qr",
      total_amount: "9.90",
      description: "Jan Car Premium - 30 dias",
      external_reference: externalReference,
      expiration_time: "PT15M",
      config: {
        qr: { external_pos_id: externalPosId, mode: "dynamic" },
      },
      transactions: { payments: [{ amount: "9.90" }] },
      items: [{
        title: "Jan Car Premium - 30 dias",
        unit_price: "9.90",
        quantity: 1,
        unit_measure: "unit",
      }],
    }),
  });
  const result = await mpResponse.json().catch(() => ({}));
  const qrData = typeof result?.type_response?.qr_data === "string"
    ? result.type_response.qr_data
    : typeof result?.qr_data === "string" ? result.qr_data : "";

  if (!mpResponse.ok || typeof result?.id !== "string" || !qrData) {
    await admin.from("mp_qr_orders").update({ status: "failed", updated_at: new Date().toISOString() })
      .eq("external_reference", externalReference);
    // Sanitized diagnostics only: never log access tokens or full payment payloads.
    const providerMessage = typeof result?.message === "string" ? result.message : null;
    const providerError = typeof result?.error === "string" ? result.error : null;
    const providerCauses = Array.isArray(result?.cause)
      ? result.cause.map((item: any) => ({
          code: item?.code ?? null,
          description: typeof item?.description === "string" ? item.description : null,
          type: item?.type ?? null,
        }))
      : [];
    const providerErrors = Array.isArray(result?.errors)
      ? result.errors.map((item: any) => ({
          code: item?.code ?? null,
          message: typeof item?.message === "string" ? item.message : null,
          details: item?.details ?? item?.description ?? null,
        }))
      : [];
    console.error("Mercado Pago QR order creation failed", JSON.stringify({
      http_status: mpResponse.status,
      provider_message: providerMessage,
      provider_error: providerError,
      provider_causes: providerCauses,
      provider_errors: providerErrors,
      response_keys: Object.keys(result ?? {}),
    }));
    return reply(502, { error: "O Mercado Pago não conseguiu criar a cobrança QR. Tente novamente em instantes." });
  }

  const expiresAt = new Date(Date.now() + 15 * 60 * 1000).toISOString();
  const { error: saveError } = await admin.from("mp_qr_orders").update({
    order_id: result.id,
    qr_data: qrData,
    status: "created",
    expires_at: expiresAt,
    updated_at: new Date().toISOString(),
  }).eq("external_reference", externalReference);

  if (saveError) {
    console.error("Could not save QR order", saveError.message);
    return reply(500, { error: "A cobrança foi criada, mas não foi possível salvar o checkout." });
  }

  return reply(200, {
    order_id: result.id,
    qr_data: qrData,
    amount: "9.90",
    currency: "BRL",
    expires_at: expiresAt,
  });
});

function isUuid(value: string): boolean {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value);
}
function reply(status: number, data: unknown) {
  return new Response(JSON.stringify(data), { status, headers: cors });
}