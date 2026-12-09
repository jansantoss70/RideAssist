package br.com.rideassist.engine

import br.com.rideassist.model.RideOffer
import br.com.rideassist.model.VehicleSettings
import java.util.Locale

enum class Recommendation(val label: String) {
    ACCEPT("ACEITAR"),
    NOT_WORTH("NÃO COMPENSA"),
    INCOMPLETE("ANÁLISE INCOMPLETA"),
    UNREADABLE("NÃO FOI POSSÍVEL ANALISAR"),
}

enum class Confidence(val label: String) { HIGH("Alta"), MEDIUM("Média"), LOW("Baixa") }

data class RideAnalysis(
    val offerValue: Double?,
    val totalKm: Double?,
    val fuelCost: Double?,
    /** Saldo APÓS COMBUSTÍVEL. Não é lucro líquido (sem manutenção, depreciação etc.). */
    val balanceAfterFuel: Double?,
    val valuePerKm: Double?,
    val totalMinutes: Int?,
    val balancePerHour: Double?,
    val confidence: Confidence,
    val partialDistance: Boolean,
    val partialTime: Boolean,
    val recommendation: Recommendation,
    val reasons: List<String>,
)

class RideProfitabilityEngine {

    private enum class Check { DISABLED, PASS, FAIL, UNKNOWN }

    fun costPerKm(price: Double, consumptionKmPerLiter: Double): Double? =
        if (price > 0 && consumptionKmPerLiter > 0) price / consumptionKmPerLiter else null

    fun analyze(offer: RideOffer, s: VehicleSettings): RideAnalysis {
        val value = offer.valueBrl

        // Distância total: usa o total exibido; senão embarque + viagem (nunca soma duas vezes).
        var partialDistance = false
        val totalKm: Double? = offer.totalKm ?: when {
            offer.pickupKm != null && offer.tripKm != null -> offer.pickupKm + offer.tripKm
            offer.tripKm != null -> { partialDistance = true; offer.tripKm }
            else -> null
        }
        var partialTime = false
        val totalMin: Int? = offer.totalMin ?: when {
            offer.pickupMin != null && offer.tripMin != null -> offer.pickupMin + offer.tripMin
            offer.tripMin != null -> { partialTime = true; offer.tripMin }
            else -> null
        }

        val cpk = costPerKm(s.fuelPricePerLiter, s.consumptionKmPerLiter)
        val fuel = if (totalKm != null && cpk != null) totalKm * cpk else null
        val balance = if (value != null && fuel != null) value - fuel else null
        val perKm = if (value != null && totalKm != null && totalKm > 0) value / totalKm else null
        val perHour = if (balance != null && totalMin != null && totalMin > 0) balance / (totalMin / 60.0) else null

        // Distância/tempo parcial SUPERESTIMA o resultado: só pode reprovar, nunca aprovar.
        val cBalance = atLeast(balance, s.minBalanceAfterFuel, partialDistance)
        val cPerKm = atLeast(perKm, s.minValuePerKm, partialDistance)
        val cHour = atLeast(perHour, s.minBalancePerHour, partialDistance || partialTime)
        val cPickup = when {
            s.maxPickupKm <= 0 -> Check.DISABLED
            offer.pickupKm == null -> Check.UNKNOWN
            offer.pickupKm <= s.maxPickupKm -> Check.PASS
            else -> Check.FAIL
        }

        val base = when {
            offer.ocrConfidence >= 0.85f && offer.warnings.isEmpty() -> Confidence.HIGH
            offer.ocrConfidence >= 0.6f -> Confidence.MEDIUM
            else -> Confidence.LOW
        }
        val confidence = if ((partialDistance || partialTime) && base == Confidence.HIGH) Confidence.MEDIUM else base

        val reasons = mutableListOf<String>()
        fun note(c: Check, failMsg: String, unknownMsg: String) {
            if (c == Check.FAIL) reasons += failMsg else if (c == Check.UNKNOWN) reasons += unknownMsg
        }
        note(cBalance, "Saldo abaixo do mínimo", "Saldo não confirmável")
        note(cPerKm, "R$/km abaixo do mínimo", "R$/km não confirmável")
        note(cHour, "Saldo/hora abaixo do mínimo", "Saldo/hora não confirmável (tempo ausente/parcial)")
        note(cPickup, "Embarque além do máximo", "Distância de embarque não lida")
        if (partialDistance) reasons += "Cálculo parcial: sem distância de busca"
        if (confidence == Confidence.LOW) reasons += "Leitura com baixa confiança"
        if (cpk == null) reasons += "Preço/consumo inválidos nas configurações"

        val checks = listOf(cBalance, cPerKm, cHour, cPickup)
        val recommendation = when {
            value == null -> Recommendation.UNREADABLE
            confidence == Confidence.LOW -> Recommendation.INCOMPLETE
            checks.any { it == Check.FAIL } -> Recommendation.NOT_WORTH
            totalKm == null || checks.any { it == Check.UNKNOWN } -> Recommendation.INCOMPLETE
            else -> Recommendation.ACCEPT
        }

        return RideAnalysis(
            value, totalKm, fuel, balance, perKm, totalMin, perHour,
            confidence, partialDistance, partialTime, recommendation, reasons,
        )
    }

    private fun atLeast(v: Double?, min: Double, partial: Boolean): Check = when {
        min <= 0 -> Check.DISABLED
        v == null -> Check.UNKNOWN
        v >= min -> if (partial) Check.UNKNOWN else Check.PASS
        else -> Check.FAIL
    }

    companion object {
        fun brl(v: Double?): String = v?.let { String.format(Locale.forLanguageTag("pt-BR"), "R$ %.2f", it) } ?: "—"
    }
}
