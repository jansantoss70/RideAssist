# Jan Car — assistente de rentabilidade para Uber Driver (Android)

> **STATUS: código-fonte escrito mas NÃO compilado nem executado.** Foi gerado em um ambiente sem
> Android SDK/Gradle/rede. Espere pequenos erros de compilação na primeira build; corrija-os no
> Android Studio. Nada foi testado em aparelho nem contra a tela real do Uber Driver.

## O que faz
Captura a tela (MediaProjection, com consentimento oficial), roda OCR local (ML Kit), extrai valor/distâncias/tempos
da oferta, calcula **saldo após combustível** (não é lucro líquido) e mostra ACEITAR / NÃO COMPENSA / ANÁLISE INCOMPLETA /
NÃO FOI POSSÍVEL ANALISAR em um painel flutuante. **Nunca aceita, recusa ou clica em nada.**
A versão original processava a análise localmente. A versão comercial em preparação declara permissão INTERNET para permitir integrações futuras; autenticação, assinatura e pagamentos ainda exigem configurar e validar um backend seguro.

## Arquitetura (`app/src/main/java/br/com/rideassist`)
| Pacote | Responsabilidade |
|---|---|
| `ui/` | MainActivity, SettingsScreen (Compose), SettingsViewModel |
| `capture/` | ScreenCaptureManager (VirtualDisplay/ImageReader), ScreenCaptureService (foreground, pipeline), FrameChangeDetector |
| `parser/` | RideOfferParser (padrões ajustáveis em `ParserConfig`) |
| `engine/` | RideProfitabilityEngine (custos, saldo, R$/km, R$/h, confiança, recomendação) |
| `overlay/` | FloatingOverlayManager (WindowManager, arrastável, minimizar/ocultar/parar) |
| `data/` | Room: AppDatabase, RideHistoryRepository |
| `state/`, `diagnostics/` | MonitoringState, DiagnosticsLogger |

## Compilar e gerar o APK
1. Instale o Android Studio (Ladybug ou mais novo) com JDK 17 e SDK 35.
2. `File > Open` na pasta `RideAssist`. O Studio baixa o Gradle 8.9 e as dependências (precisa de internet nessa etapa).
3. Testes unitários: `./gradlew testDebugUnitTest` (ou botão direito em `app/src/test` > Run).
4. APK instalável (debug): `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`.
   Instale com `adb install -r app-debug.apk` ou copie para o celular (permita "fontes desconhecidas").
   (Release exige assinatura própria; para uso pessoal o debug basta.)
   Se faltar o `gradlew`, rode `gradle wrapper --gradle-version 8.9` ou use o Studio.

## Uso
1. Abra o app, ajuste veículo e critérios (valores iniciais são apenas exemplos) e toque **Iniciar**.
2. Conceda "Sobrepor a outros apps", notificações e o consentimento de captura (escolha **tela inteira**).
3. Abra o Uber Driver. O painel aparece sobre ele; arraste pelo título, "—" minimiza, "✕" oculta (volta na próxima oferta nova), "PARAR" encerra.
4. Ative o **modo diagnóstico** para ver campos extraídos, erros e tempos (sem imagens, sem texto bruto).

## Limitações técnicas (leia)
- **Layout não verificado:** palavras-chave ("Aceitar", "de distância", "Viagem") e a ordem dos trechos são suposições. Calibre `ParserConfig` com o diagnóstico em ofertas reais. Destino/região **não** é extraído.
- **Captura bloqueada:** se o Uber Driver (ou uma tela dele) marcar a janela como segura, a captura sai preta. O app detecta ~6 s de quadros pretos e avisa; não há (nem deve haver) contorno.
- **Sessão:** Android 14+ exige consentimento por sessão e o token é de uso único; se o sistema encerrar a captura, é preciso tocar em **Retomar**. Se escolher "compartilhar um único app", só funciona enquanto aquele app estiver visível.
- **Detecção por mudança de quadros:** é uma miniatura 24×48 em cinza; animações (contagem regressiva) geram OCR repetido (mitigado por cooldown e deduplicação).
- **Latência:** a meta de ≤ 1 s NÃO está comprovada. O diagnóstico registra o tempo do quadro capturado até o painel (não o instante real em que a oferta surgiu).
- **Rotação de tela** não é tratada (uso em retrato).
- **Políticas:** verifique os termos do Uber e do Android/Google Play para apps de sobreposição/captura antes de usar ou distribuir.


## Versão comercial Jan Car (em desenvolvimento)

- Nome exibido: **Jan Car**; identidade visual preta e dourada.
- Plano QR: R$ 9,99 por 30 dias, compra avulsa sem renovação automática.
- O app autentica com Supabase e solicita um QR dinâmico ao endpoint protegido `create-qr-order`. A order precisa de Access Token e POS configurados no servidor.
- Segredos necessários no Supabase Edge Functions: `MERCADOPAGO_ACCESS_TOKEN`, `MERCADOPAGO_QR_EXTERNAL_POS_ID` e `MERCADOPAGO_WEBHOOK_SECRET`. O identificador do POS deve corresponder ao caixa ativo cadastrado no Mercado Pago.
- O QR é presencial, associado a loja e caixa cadastrados. A tela mostra o código para ser escaneado em outro aparelho; o webhook confirma a order antes de conceder 30 dias.
- O webhook verifica a assinatura HMAC e consulta a order canônica no Mercado Pago antes de ativar 30 dias no Supabase. Credenciais privadas ficam exclusivamente nos segredos do Supabase, nunca no APK.
- A compra QR é presencial e deve estar associada a um caixa (POS) cadastrado no Mercado Pago. O aplicativo mostra o código dinâmico; o pagamento só libera Premium após a confirmação do webhook.

## Correção de build (dezembro/2026)

Este pacote contém o projeto Android na raiz da pasta `RideAssist`, com o workflow em `.github/workflows/build.yml`. Para o GitHub Actions funcionar, envie o **conteúdo desta pasta** para a raiz do repositório, incluindo a pasta oculta `.github`; não envie apenas o ZIP como único arquivo. O workflow compila e publica `app-debug.apk` como artifact quando a compilação passa.
