# Jan Car — assinatura Mercado Pago

## Modelo
- Plano QR: Jan Car Premium por R$ 9,99, pagamento único com 30 dias de acesso, BRL.
- Assinatura mensal recorrente continua opcional e separada.
- Identificação do usuário: UUID de `auth.users.id` em `external_reference`.
- Acesso: apenas status `active` com `current_period_end` no futuro, ou período de teste existente ainda válido.
- A chave privada do Mercado Pago fica exclusivamente nos secrets do Supabase; nunca no APK nem no GitHub.

## Configuração obrigatória no Supabase
No projeto `oisgucvethgscaejlkes`, abra **Project Settings → Edge Functions → Secrets** e adicione:
- `MERCADOPAGO_ACCESS_TOKEN`: Access Token da aplicação Mercado Pago (credencial de produção quando for lançar).
- `MERCADOPAGO_WEBHOOK_SECRET`: chave secreta gerada na configuração de Webhooks do Mercado Pago.
- `MERCADOPAGO_QR_EXTERNAL_POS_ID`: `external_id` do POS QR ativo (`JANCARPREMIUM01`).

As funções também precisam dos secrets padrão `SUPABASE_URL`, `SUPABASE_ANON_KEY` e `SUPABASE_SERVICE_ROLE_KEY`. O service role só é usado no webhook servidor-servidor e jamais deve ir para o APK.

## Mercado Pago
1. Crie uma aplicação em https://www.mercadopago.com.br/developers/panel/app.
2. Configure Webhooks para os eventos `order` (QR) e `subscription_preapproval` (assinatura opcional) e use a URL:
   `https://oisgucvethgscaejlkes.supabase.co/functions/v1/mercadopago-webhook`
3. Copie a chave secreta gerada para `MERCADOPAGO_WEBHOOK_SECRET` no Supabase.
4. Configure uma Store e um POS ativos no Mercado Pago; o POS precisa usar o `external_id` salvo em `MERCADOPAGO_QR_EXTERNAL_POS_ID`.
5. O checkout QR é criado pela Edge Function `create-qr-order` após validar a sessão Supabase. O webhook valida assinatura HMAC e consulta o estado da order antes de liberar 30 dias de Premium.
6. A assinatura mensal opcional continua usando `create-subscription`.

## Android
O app exige login Supabase, cria uma cobrança QR dinâmica de R$ 9,99 pela Edge Function `create-qr-order` e mostra o QR localmente no aparelho com opção de copiar o Pix. Cada order expira em 15 minutos. O retorno do app nunca libera Premium: o webhook valida a assinatura e a order; o servidor ativa 30 dias. O usuário precisa estar autenticado.

## Verificação
- Não teste usando um pagamento real antes de cadastrar e verificar os webhooks.
- A Edge Function `create-subscription` responde `503` até o `MERCADOPAGO_ACCESS_TOKEN` ser configurado.
- Confirme cancelamento, pagamento recusado e renovação; não conceda acesso baseado somente em query parameters ou na tela de retorno.
