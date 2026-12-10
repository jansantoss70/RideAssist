package br.com.rideassist.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun AccessGateScreen(repository: AuthRepository, onAllowed: () -> Unit, onSignOut: () -> Unit, onSubscribe: () -> Unit) {
    var busy by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf<AccessState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun refresh() {
        scope.launch {
            busy = true
            error = null
            try {
                state = repository.accessState()
                if (state?.allowed == true) onAllowed()
            } catch (e: Exception) {
                error = e.message ?: "Não foi possível verificar a assinatura."
            } finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { refresh() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("JAN CAR PREMIUM", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            if (busy) CircularProgressIndicator()
            Text(state?.message ?: "Verificando sua assinatura…")
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text("Plano mensal: R$ 9,99")
            Button(onClick = onSubscribe, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Assinar por R$ 9,99/mês")
            }
            OutlinedButton(onClick = { refresh() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Já paguei — verificar assinatura")
            }
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sair da conta") }
            Text("O pagamento é processado pelo Mercado Pago. O Premium será liberado após confirmação segura pelo servidor; voltar do checkout, sozinho, não libera acesso.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
