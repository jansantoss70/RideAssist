package br.com.rideassist.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import br.com.rideassist.model.VehicleSettings
import br.com.rideassist.state.MonitoringStatus
import java.util.Locale

private fun fmt(v: Double) = String.format(Locale.US, "%.2f", v).replace('.', ',')
private fun String.num(): Double? = replace(',', '.').trim().toDoubleOrNull()

@Composable
private fun NumField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun SettingsScreen(
    settings: VehicleSettings,
    status: MonitoringStatus,
    diagnostics: List<String>,
    onSave: (VehicleSettings) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onClearDiagnostics: () -> Unit,
) {
    var name by remember(settings) { mutableStateOf(settings.vehicleName) }
    var price by remember(settings) { mutableStateOf(fmt(settings.fuelPricePerLiter)) }
    var cons by remember(settings) { mutableStateOf(fmt(settings.consumptionKmPerLiter)) }
    var minBal by remember(settings) { mutableStateOf(fmt(settings.minBalanceAfterFuel)) }
    var minKm by remember(settings) { mutableStateOf(fmt(settings.minValuePerKm)) }
    var minHour by remember(settings) { mutableStateOf(fmt(settings.minBalancePerHour)) }
    var maxPickup by remember(settings) { mutableStateOf(fmt(settings.maxPickupKm)) }
    var interval by remember(settings) { mutableStateOf(settings.captureIntervalMs.toString()) }
    var scale by remember(settings) { mutableStateOf(settings.captureScalePercent.toString()) }
    var threshold by remember(settings) { mutableStateOf(fmt(settings.changeThresholdPercent)) }
    var diag by remember(settings) { mutableStateOf(settings.diagnosticsEnabled) }
    var hist by remember(settings) { mutableStateOf(settings.saveHistory) }
    var error by remember { mutableStateOf<String?>(null) }

    fun build(): VehicleSettings? {
        val p = price.num(); val c = cons.num()
        val mb = minBal.num(); val mk = minKm.num(); val mh = minHour.num(); val mp = maxPickup.num()
        val iv = interval.trim().toLongOrNull(); val sc = scale.trim().toIntOrNull(); val th = threshold.num()
        if (p == null || p <= 0 || c == null || c <= 0) { error = "Preço e consumo devem ser maiores que zero."; return null }
        if (listOf(mb, mk, mh, mp).any { it == null || it < 0 }) { error = "Critérios devem ser números ≥ 0 (0 desliga o critério)."; return null }
        if (iv == null || iv < 100 || sc == null || sc !in 30..100 || th == null || th <= 0) {
            error = "Desempenho: intervalo ≥ 100 ms, escala 30–100%, sensibilidade > 0."; return null
        }
        error = null
        return settings.copy(
            vehicleName = name, fuelPricePerLiter = p, consumptionKmPerLiter = c,
            minBalanceAfterFuel = mb!!, minValuePerKm = mk!!, minBalancePerHour = mh!!, maxPickupKm = mp!!,
            captureIntervalMs = iv, captureScalePercent = sc, changeThresholdPercent = th,
            diagnosticsEnabled = diag, saveHistory = hist,
        )
    }

    val running = status is MonitoringStatus.Active || status is MonitoringStatus.Starting ||
        status is MonitoringStatus.FramesBlocked

    val premiumGold = Color(0xFFD4AF37)
    val premiumBlack = Color(0xFF101010)
    val premiumSurface = Color(0xFF1B1B1B)
    val premiumScheme = darkColorScheme(
        primary = premiumGold,
        onPrimary = premiumBlack,
        secondary = Color(0xFFE8C85A),
        background = premiumBlack,
        surface = premiumSurface,
        onBackground = Color(0xFFF5F5F5),
        onSurface = Color(0xFFF5F5F5),
        outline = Color(0xFF6F612D),
    )
    MaterialTheme(colorScheme = premiumScheme) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("JAN CAR", style = MaterialTheme.typography.headlineSmall, color = premiumGold)
                Text("ASSISTENTE DE RENTABILIDADE", style = MaterialTheme.typography.labelMedium, color = Color(0xFFBDBDBD))
                Surface(color = premiumSurface, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Plano Jan Car Premium", color = premiumGold, style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("R$ 9,90", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                            Text(" / mês", color = Color(0xFFBDBDBD), modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
                        }
                        Text("3 dias grátis para novos assinantes • Pix e cartão", color = Color(0xFFBDBDBD), style = MaterialTheme.typography.bodySmall)
                        Text("A ativação de conta e cobrança será liberada após configurar o servidor seguro de autenticação e pagamentos.", color = Color(0xFFE8C85A), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    when (status) {
                        MonitoringStatus.Idle -> "Monitoramento parado."
                        MonitoringStatus.Starting -> "Iniciando…"
                        MonitoringStatus.Active -> "● Monitoramento ATIVO (captura de tela e OCR locais)."
                        is MonitoringStatus.FramesBlocked -> status.message
                        is MonitoringStatus.Interrupted -> "Interrompido: ${status.reason}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (running) {
                    Button(onClick = onStop, Modifier.fillMaxWidth()) { Text("Parar monitoramento") }
                } else {
                    Button(
                        onClick = { build()?.let { onSave(it); onStart() } },
                        Modifier.fillMaxWidth(),
                    ) { Text(if (status is MonitoringStatus.Interrupted) "Retomar monitoramento" else "Iniciar monitoramento") }
                }
                Text(
                    "O painel mostra apenas o SALDO APÓS COMBUSTÍVEL (não é lucro líquido). " +
                        "A decisão de aceitar ou recusar é sempre sua; o app nunca toca no Uber Driver.",
                    style = MaterialTheme.typography.bodySmall,
                )

                Spacer(Modifier.height(6.dp))
                Text("Veículo", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(name, { name = it }, label = { Text("Veículo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                NumField("Preço do combustível (R$/litro)", price) { price = it }
                NumField("Consumo urbano (km/l) — valor de partida, ajuste", cons) { cons = it }

                Text("Critérios (0 desliga)", style = MaterialTheme.typography.titleMedium)
                NumField("Saldo mínimo após combustível (R$)", minBal) { minBal = it }
                NumField("Valor mínimo por km total (R$/km)", minKm) { minKm = it }
                NumField("Saldo mínimo por hora (R$/h)", minHour) { minHour = it }
                NumField("Distância máxima até o passageiro (km)", maxPickup) { maxPickup = it }

                Text("Desempenho", style = MaterialTheme.typography.titleMedium)
                NumField("Intervalo entre quadros (ms)", interval) { interval = it }
                NumField("Escala da captura (30–100 %)", scale) { scale = it }
                NumField("Sensibilidade a mudanças (% — menor = mais OCR)", threshold) { threshold = it }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(hist, { hist = it }); Text("  Guardar histórico local", Modifier.padding(start = 8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(diag, { diag = it }); Text("  Modo diagnóstico (sem imagens)", Modifier.padding(start = 8.dp))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedButton(onClick = { build()?.let(onSave) }, Modifier.fillMaxWidth()) { Text("Salvar configurações") }

                if (diag || diagnostics.isNotEmpty()) {
                    Text("Diagnóstico (últimos registros)", style = MaterialTheme.typography.titleMedium)
                    diagnostics.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    OutlinedButton(onClick = onClearDiagnostics) { Text("Limpar diagnóstico") }
                }
            }
        }
    }
}
