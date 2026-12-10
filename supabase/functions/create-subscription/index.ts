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

  const mpToken = Deno.env.get("MERCADOPAGO_ACCESS_TOKEN");
  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  if (!mpToken || !supabaseUrl || !anonKey) {
    return reply(503, { error: "Pagamento ainda não configurado no servidor." });
  }

  const auth = req.headers.get("Authorization");
  if (!auth?.startsWith("Bearer ")) return reply(401, { error: "Faça login para continuar." });
  const supabase = createClient(supabaseUrl, anonKey, {
    global: { headers: { Authorization: auth } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const { data: { user }, error } = await supabase.auth.getUser();
  if (error || !user) return reply(401, { error: "Sessão inválida. Entre novamente." });

  const email = user.email;
  if (!email) return reply(400, { error: "A conta precisa ter um e-mail confirmado." });

  const body = await req.json().catch(() => ({}));
  const requested = typeof body.return_url === "string" ? body.return_url : "https://example.com/jan-car/retorno";
  // Do not accept arbitrary return URLs supplied by a client.
  const backUrl = requested.startsWith("https://") && requested.includes("jan-car")
    ? requested
    : "https://example.com/jan-car/retorno";

  const payload = {
    reason: "Jan Car Premium - assinatura mensal",
    external_reference: user.id,
    payer_email: email,
    back_url: backUrl,
    auto_recurring: {
      frequency: 1,
      frequency_type: "months",
      transaction_amount: 9.90,
      currency_id: "BRL",
    },
    status: "pending",
  };

  const mpResponse = await fetch("https://api.mercadopago.com/preapproval", {
    method: "POST",
    headers: {
      "Authorization": `Bearer ${mpToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify(payload),
  });
  const result = await mpResponse.json().catch(() => ({}));
  if (!mpResponse.ok || typeof result.init_point !== "string" || typeof result.id !== "string") {
    console.error("Mercado Pago subscription creation failed", mpResponse.status, result.message ?? "");
    return reply(502, { error: "Não foi possível criar a assinatura. Tente novamente mais tarde." });
  }

  // The pending subscription is not granted access until a signed webhook confirms it.
  return reply(200, { checkout_url: result.init_point });
});

function reply(status: number, data: unknown) {
  return new Response(JSON.stringify(data), { status, headers: cors });
}
