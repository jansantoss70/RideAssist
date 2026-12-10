package br.com.rideassist.auth

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

@Composable
fun AccessGateScreen(
    repository: AuthRepository,
    checkout: QrCheckout?,
    creatingCheckout: Boolean,
    checkoutError: String?,
    onAllowed: () -> Unit,
    onSignOut: () -> Unit,
    onSubscribe: () -> Unit,
) {
    var busy by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf<AccessState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var qrExpired by remember(checkout?.orderId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            busy = true
            error = null
            try {
                state = repository.accessState()
                if (state?.allowed == true) onAllowed()
            } catch (e: Exception) {
                error = e.message ?: "Não foi possível verificar o acesso."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(checkout?.expiresAt) {
        val expiry = checkout?.expiresAt ?: return@LaunchedEffect
        val expiryMillis = runCatching { Instant.parse(expiry).toEpochMilli() }.getOrNull()
            ?: return@LaunchedEffect
        val remaining = expiryMillis - System.currentTimeMillis()
        if (remaining > 0) delay(remaining)
        qrExpired = true
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("JAN CAR PREMIUM", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            if (busy) CircularProgressIndicator()
            Text(state?.message ?: "Verificando sua assinatura…")
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            checkoutError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text("R$ 9,99 por 30 dias • compra avulsa, sem renovação automática.")

            Button(
                onClick = onSubscribe,
                enabled = !busy && !creatingCheckout && (checkout == null || qrExpired),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        creatingCheckout -> "Gerando QR…"
                        qrExpired -> "Gerar novo QR"
                        checkout != null -> "QR já gerado"
                        else -> "Gerar QR e pagar R$ 9,99"
                    }
                )
            }

            checkout?.let { current ->
                if (qrExpired) {
                    Text("Este QR expirou. Gere um novo para pagar.")
                } else {
                    Text("Escaneie o código com o Mercado Pago em outro aparelho.")
                    QrCodeImage(current.qrData)
                    Text("Pedido: ${current.orderId}", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(
                        onClick = { refresh() },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Já paguei — verificar Premium")
                    }
                }
            }

            OutlinedButton(onClick = { refresh() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Verificar acesso")
            }
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sair da conta") }
            Text(
                "O Premium só é liberado quando o servidor confirma o pagamento no Mercado Pago.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun QrCodeImage(value: String) {
    val bitmap = remember(value) {
        val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 640, 640)
        val pixels = IntArray(matrix.width * matrix.height) { index ->
            val x = index % matrix.width
            val y = index / matrix.width
            if (matrix.get(x, y)) Color.Black.toArgb() else Color.White.toArgb()
        }
        Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }
    Surface(color = Color.White, shape = RoundedCornerShape(16.dp)) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "QR Code do pagamento",
            modifier = Modifier.size(264.dp).padding(12.dp),
        )
    }
}
