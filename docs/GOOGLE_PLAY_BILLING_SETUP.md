# Jan Car — Google Play Billing

## Produto a cadastrar no Google Play Console

- Nome: Jan Car Premium
- Product ID (use exatamente): `jan_car_premium_monthly`
- Tipo: assinatura
- Plano base: `monthly`
- Preço inicial: R$ 19,90 por mês
- Renovação: automática, conforme as regras do Google Play
- Benefícios: recursos premium do Jan Car

## O que já está no código

- Dependência Google Play Billing Library 9.2.1 adicionada ao módulo Android.
- Tela inicial e identidade visual Jan Car atualizadas.
- Preço mensal de R$ 19,90 apresentado na interface.
- Ícone vetorial da marca adicionado.
- Dependências Supabase Auth/PostgREST preservadas.

## Etapas necessárias antes de cobrar usuários

1. Criar o produto de assinatura com o ID acima no Play Console e configurar o plano base mensal com preço de R$ 19,90.
2. Implementar a tela de compra usando o produto real retornado pelo Google Play.
3. Validar recibos/tokens de compra em backend confiável (idealmente uma Supabase Edge Function que valida com a Google Play Developer API); nunca liberar Premium confiando apenas no estado local do APK.
4. Implementar reconhecimento de compras existentes, restauração, cancelamento/expiração e confirmação de compras pendentes.
5. Testar com licença de teste e faixa interna no Play Console.
6. Configurar as credenciais da Google Play Developer API no backend e publicar uma versão assinada.

**Importante:** adicionar a biblioteca e mostrar o preço não ativa cobrança. O produto precisa existir no Play Console e a validação segura da assinatura precisa estar pronta antes de liberar recursos Premium.
