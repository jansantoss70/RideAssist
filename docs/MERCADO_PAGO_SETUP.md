# Jan Car — assinatura Mercado Pago

## Modelo
- Plano: Jan Car Premium
- Preço: R$ 9,99 por mês, BRL
- Identificação do usuário: UUID de `auth.users.id` em `external_reference`.
- Acesso: apenas status `active` com `current_period_end` no futuro, ou período de teste existente ainda válido.
- A chave privada do Mercado Pago fica exclusivamente nos secrets do Supabase; nunca no APK nem no GitHub.

## Configuração obrigatória no Supabase
No projeto `oisgucvethgscaejlkes`, abra **Project Settings → Edge Functions → Secrets** e adicione:
- `MERCADOPAGO_ACCESS_TOKEN`: Access Token da aplicação Mercado Pago (credencial de produção quando for lançar).
- `MERCADOPAGO_WEBHOOK_SECRET`: chave secreta gerada na configuração de Webhooks do Mercado Pago.

As funções também precisam dos secrets padrão `SUPABASE_URL`, `SUPABASE_ANON_KEY` e `SUPABASE_SERVICE_ROLE_KEY`. O service role só é usado no webhook servidor-servidor e jamais deve ir para o APK.

## Mercado Pago
1. Crie uma aplicação em https://www.mercadopago.com.br/developers/panel/app.
2. Configure Webhooks para o evento de assinatura/preapproval (`subscription_preapproval`) e use a URL:
   `https://oisgucvethgscaejlkes.supabase.co/functions/v1/mercadopago-webhook`
3. Copie a chave secreta gerada para `MERCADOPAGO_WEBHOOK_SECRET` no Supabase.
4. Teste primeiro com credenciais de teste e usuários de teste; só depois troque para credenciais de produção.
5. O checkout é criado pela Edge Function `create-subscription` após validar a sessão Supabase. O webhook valida assinatura HMAC e consulta a API do Mercado Pago antes de atualizar o acesso.

## Android
O botão de assinatura abre o checkout do Mercado Pago. A compra não libera Premium no retorno do navegador: o app consulta o estado no Supabase, e o estado só muda após webhook validado. O usuário precisa estar autenticado com e-mail disponível.

## Verificação
- Não teste usando um pagamento real antes de cadastrar e verificar os webhooks.
- A Edge Function `create-subscription` responde `503` até o `MERCADOPAGO_ACCESS_TOKEN` ser configurado.
- Confirme cancelamento, pagamento recusado e renovação; não conceda acesso baseado somente em query parameters ou na tela de retorno.
