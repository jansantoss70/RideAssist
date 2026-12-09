package br.com.rideassist.model

/** Dados lidos da tela. Campos nulos = não lidos / não confiáveis. Nada é inventado. */
data class RideOffer(
    val valueBrl: Double? = null,
    val pickupKm: Double? = null,
    val pickupMin: Int? = null,
    val tripKm: Double? = null,
    val tripMin: Int? = null,
    /** Total exibido pelo app, se houver (já inclui embarque + viagem). */
    val totalKm: Double? = null,
    val totalMin: Int? = null,
    /** Menor confiança do OCR entre as linhas usadas (0..1). */
    val ocrConfidence: Float = 1f,
    val warnings: List<String> = emptyList(),
) {
    /** Assinatura usada para não repetir a recomendação da mesma corrida. */
    fun signature(): String =
        listOf(valueBrl, pickupKm, pickupMin, tripKm, tripMin, totalKm, totalMin).joinToString("|")
}
