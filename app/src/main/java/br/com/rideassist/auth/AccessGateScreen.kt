package br.com.rideassist.auth

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.Instant

@Composable
fun AccessGateScreen(
    repository: AuthRepository,
    onAllowed: () -> Unit,
    onSignOut: () -> Unit,
    autoContinueWhenAllowed: Boolean = true,
    showBackButton: Boolean = false,
) {
    var busy by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf<AccessState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var qrCheckout by remember { mutableStateOf<QrCheckout?>(null) }
    var showQr by remember { mutableStateOf(false) }
    var creatingQr by remember { mutableStateOf(false) }
    var qrError by remember { mutableStateOf<String?>(null) }
    var creatingSubscription by remember { mutableStateOf(false) }
    var subscriptionError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    fun refresh() {
        scope.launch {
            busy = true
            error = null
            try {
                state = repository.accessState()
                if (autoContinueWhenAllowed && state?.allowed == true) onAllowed()
            } catch (e: Exception) {
                error = e.message ?: "Não foi possível verificar o acesso."
            } finally { busy = false }
        }
    }

    LaunchedEffect(Unit) { refresh() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("JAN CAR PREMIUM", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            if (busy) CircularProgressIndicator()
            Text(state?.message ?: "Verificando sua assinatura…")
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text("Assinatura mensal: R$ 9,90/mês com renovação automática. Também existe opção de Pix avulso por 30 dias.")
            Button(
                onClick = {
                    val existing = qrCheckout
                    val stillValid = existing?.let {
                        runCatching { Instant.parse(it.expiresAt).isAfter(Instant.now()) }.getOrDefault(false)
                    } == true
                    if (stillValid) {
                        showQr = true
                    } else {
                        scope.launch {
                            creatingQr = true
                            qrError = null
                            try {
                                qrCheckout = repository.createQrCheckout()
                                showQr = true
                            } catch (e: Exception) {
                                qrError = e.message ?: "Não foi possível criar o QR."
                            } finally { creatingQr = false }
                        }
                    }
                },
                enabled = !busy && !creatingQr && !creatingSubscription,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (creatingQr) CircularProgressIndicator()
                else Text("Pagar R$ 9,90 via Pix (30 dias, sem renovação)")
            }
            qrError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = {
                    android.widget.Toast.makeText(context, "Abrindo o checkout do Jan Car Premium…", android.widget.Toast.LENGTH_SHORT).show()
                    scope.launch {
                        creatingSubscription = true
                        subscriptionError = null
                        try {
                            val checkoutUrl = repository.createSubscriptionCheckout()
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(checkoutUrl))
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            val message = e.message
                                ?: "Não foi possível abrir o pagamento. Verifique sua conexão e tente novamente."
                            subscriptionError = message
                            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                        } finally {
                            creatingSubscription = false
                        }
                    }
                },
                enabled = !busy && !creatingQr && !creatingSubscription,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (creatingSubscription) CircularProgressIndicator()
                else Text("ATIVAR ASSINATURA • R$ 9,90/mês")
            }
            subscriptionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedButton(
                onClick = { refresh() },
                enabled = !busy && !creatingQr && !creatingSubscription,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Já paguei — verificar Premium") }
            if (showBackButton) {
                OutlinedButton(onClick = onAllowed, modifier = Modifier.fillMaxWidth()) { Text("Voltar ao app") }
            }
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sair da conta") }
            Text(
                "O Pix é uma cobrança avulsa. A assinatura mensal renova automaticamente. O Premium só será liberado depois que o servidor validar o pagamento.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    if (showQr) {
        qrCheckout?.let { checkout ->
            QrCheckoutDialog(
                checkout = checkout,
                onDismiss = { showQr = false },
                onVerify = { showQr = false; refresh() },
            )
        }
    }
}
