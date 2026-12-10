package br.com.rideassist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.rideassist.model.VehicleSettings
import br.com.rideassist.state.MonitoringStatus
import java.util.Locale

private val JanGreen = Color(0xFF35D07F)
private val JanBackground = Color(0xFF08111F)
private val JanCard = Color(0xFF111E30)
private val JanMuted = Color(0xFF9AA9BC)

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
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = JanCard),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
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
    onManagePremium: () -> Unit,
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
    val scheme = darkColorScheme(
        primary = JanGreen, onPrimary = Color(0xFF062013), secondary = Color(0xFF8CE8B4),
        background = JanBackground, surface = JanCard, onBackground = Color.White,
        onSurface = Color.White, outline = Color(0xFF43536A),
    )

    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = JanBackground) {
            Column(
                Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(modifier = Modifier.size(56.dp), shape = RoundedCornerShape(18.dp), color = JanGreen) {
                        BoxLogo()
                    }
                    Column {
                        Text("JAN CAR", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                        Text("INTELIGÊNCIA PARA QUEM DIRIGE", color = JanMuted, fontSize = 10.sp, letterSpacing = 1.sp)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Seu próximo ganho começa aqui.", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("Analise ofertas e acompanhe o saldo estimado após combustível.", color = JanMuted, fontSize = 14.sp)
                }

                SectionCard("JAN CAR PREMIUM") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("R$ 9,90", color = JanGreen, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                            Text("por mês • renovação automática", color = JanMuted, fontSize = 12.sp)
                        }
                        Surface(color = Color(0xFF183D30), shape = RoundedCornerShape(12.dp)) {
                            Text("PREMIUM", color = JanGreen, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text("• Análise de ofertas em tempo real\n• Critérios de rentabilidade ajustáveis\n• Histórico local e diagnóstico", color = Color(0xFFD8E2EE), fontSize = 13.sp, lineHeight = 21.sp)
                    Text("Pagamento via Mercado Pago. O Premium é liberado após confirmação segura do pagamento pelo servidor.", color = Color(0xFFFFD27A), fontSize = 12.sp, lineHeight = 17.sp)
                    Button(onClick = onManagePremium, modifier = Modifier.fillMaxWidth()) {
                        Text("ATIVAR ASSINATURA • R$ 9,90/mês", fontWeight = FontWeight.Bold)
                    }
                }

                SectionCard("STATUS DO MONITORAMENTO") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(modifier = Modifier.size(9.dp), shape = CircleShape, color = if (running) JanGreen else JanMuted) {}
                        Text(
                            when (status) {
                                MonitoringStatus.Idle -> "Pronto para iniciar"
                                MonitoringStatus.Starting -> "Iniciando monitoramento…"
                                MonitoringStatus.Active -> "Monitoramento ativo"
                                is MonitoringStatus.FramesBlocked -> status.message
                                is MonitoringStatus.Interrupted -> "Interrompido: ${status.reason}"
                            },
                            color = Color.White, fontSize = 14.sp,
                        )
                    }
                    if (running) {
                        Button(onClick = onStop, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF26374D))) { Text("Parar monitoramento") }
                    } else {
                        Button(onClick = { build()?.let { onSave(it); onStart() } }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (status is MonitoringStatus.Interrupted) "Retomar monitoramento" else "Iniciar monitoramento")
                        }
                    }
                    Text("O Jan Car não aceita nem recusa corridas automaticamente. A decisão é sempre sua; o valor exibido é saldo após combustível, não lucro líquido.", color = JanMuted, fontSize = 11.sp, lineHeight = 16.sp)
                }

                SectionCard("SEU VEÍCULO") {
                    OutlinedTextField(name, { name = it }, label = { Text("Nome do veículo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    NumField("Preço do combustível (R$/litro)", price) { price = it }
                    NumField("Consumo urbano (km/l)", cons) { cons = it }
                }

                SectionCard("CRITÉRIOS DE RENTABILIDADE") {
                    NumField("Saldo mínimo após combustível (R$)", minBal) { minBal = it }
                    NumField("Valor mínimo por km total (R$/km)", minKm) { minKm = it }
                    NumField("Saldo mínimo por hora (R$/h)", minHour) { minHour = it }
                    NumField("Distância máxima até o passageiro (km)", maxPickup) { maxPickup = it }
                }

                SectionCard("DESEMPENHO E PRIVACIDADE") {
                    NumField("Intervalo entre quadros (ms)", interval) { interval = it }
                    NumField("Escala da captura (30–100%)", scale) { scale = it }
                    NumField("Sensibilidade a mudanças (%)", threshold) { threshold = it }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(hist, { hist = it }); Text("Guardar histórico local", Modifier.padding(start = 8.dp), color = Color.White)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(diag, { diag = it }); Text("Modo diagnóstico (sem imagens)", Modifier.padding(start = 8.dp), color = Color.White)
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedButton(onClick = { build()?.let(onSave) }, modifier = Modifier.fillMaxWidth()) { Text("Salvar configurações") }
                }

                if (diag || diagnostics.isNotEmpty()) {
                    SectionCard("DIAGNÓSTICO") {
                        diagnostics.forEach { Text(it, color = JanMuted, fontSize = 12.sp) }
                        OutlinedButton(onClick = onClearDiagnostics) { Text("Limpar diagnóstico") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("JAN CAR • Assistente de rentabilidade", color = JanMuted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun BoxLogo() {
    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
        Text("JC", color = Color(0xFF062013), fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp)
    }
}
