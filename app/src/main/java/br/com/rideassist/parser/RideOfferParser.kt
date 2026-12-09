package br.com.rideassist.parser

import br.com.rideassist.model.RideOffer
import java.text.Normalizer

data class OcrLine(val text: String, val confidence: Float = 1f)

/**
 * Padrões ajustáveis. Os textos abaixo são SUPOSIÇÕES sobre o layout do Uber Driver
 * e precisam ser calibrados com o modo diagnóstico em ofertas reais.
 * Palavras-chave sem acento e em minúsculas.
 */
data class ParserConfig(
    val offerKeywords: List<String> = listOf("aceitar", "selecionar"),
    val requireOfferKeyword: Boolean = true,
    val pickupKeywords: List<String> = listOf("de distancia", "embarque", "buscar", "ate o passageiro"),
    val tripKeywords: List<String> = listOf("viagem", "trajeto"),
    val totalKeywords: List<String> = listOf("total"),
    val minLineConfidence: Float = 0.5f,
    val maxValueBrl: Double = 1000.0,
    val maxKm: Double = 300.0,
    val maxMinutes: Int = 600,
)

sealed interface ParseResult {
    /** A tela não parece ser uma oferta. */
    data object NotOffer : ParseResult
    data class Offer(val offer: RideOffer) : ParseResult
    /** Parece uma oferta, mas valor/distância estão ilegíveis ou ambíguos. */
    data class Unreadable(val reasons: List<String>) : ParseResult
}

class RideOfferParser(private val config: ParserConfig = ParserConfig()) {

    private enum class Kind { PICKUP, TRIP, TOTAL, UNKNOWN }
    private class Segment(val line: Int, val minutes: Int?, val km: Double?, val kind: Kind, val confidence: Float)

    private val offerKw = config.offerKeywords.map(::norm)
    private val pickupKw = config.pickupKeywords.map(::norm)
    private val tripKw = config.tripKeywords.map(::norm)
    private val totalKw = config.totalKeywords.map(::norm)

    fun parse(rawLines: List<OcrLine>): ParseResult {
        val lines = rawLines.filter { it.text.isNotBlank() && it.confidence >= config.minLineConfidence }
        if (lines.isEmpty()) return ParseResult.NotOffer
        val normLines = lines.map { norm(it.text) }
        val keywordSeen = normLines.any { n -> offerKw.any { k -> n.contains(k) } }
        if (config.requireOfferKeyword && !keywordSeen) return ParseResult.NotOffer

        val warnings = mutableListOf<String>()

        // ---- Valor em R$ ----
        var anyMoneyPattern = false
        val moneys = mutableListOf<Pair<Double, Float>>()
        for (l in lines) for (m in MONEY.findAll(l.text)) {
            anyMoneyPattern = true
            val v = moneyValue(m)
            if (v != null && v > 0 && v <= config.maxValueBrl) moneys += (v to l.confidence)
            else warnings += "Valor em R$ fora do intervalo plausível"
        }
        if (moneys.map { it.first }.distinct().size > 1) warnings += "Mais de um valor em R$ na tela; usado o maior"
        val money = moneys.maxByOrNull { it.first }

        // ---- Trechos (tempo/distância) ----
        val hasMeasure = lines.map { TIME.containsMatchIn(it.text) || DIST.containsMatchIn(it.text) }
        val segs = mutableListOf<Segment>()
        lines.forEachIndexed { i, l ->
            if (!hasMeasure[i]) return@forEachIndexed
            val times = TIME.findAll(l.text).toList()
            val dists = DIST.findAll(l.text).toList()
            if (times.size > 1 || dists.size > 1) {
                warnings += "Linha com vários tempos/distâncias ignorada"
                return@forEachIndexed
            }
            val minutes = times.firstOrNull()?.let { minutesValue(it) }
            val km = dists.firstOrNull()?.let { kmValue(it) }
            if ((times.isNotEmpty() && minutes == null) || (dists.isNotEmpty() && km == null))
                warnings += "Tempo/distância implausível descartado"
            if (minutes == null && km == null) return@forEachIndexed
            var kind = classify(normLines[i])
            // Rótulo na linha anterior (ex.: "Viagem" / "18 min (7,3 km)"), só se ela não tiver medidas próprias
            if (kind == null && i > 0 && !hasMeasure[i - 1]) kind = classify(normLines[i - 1])
            segs += Segment(i, minutes, km, kind ?: Kind.UNKNOWN, l.confidence)
        }

        val looksLikeOffer =
            if (config.requireOfferKeyword) keywordSeen && (anyMoneyPattern || segs.isNotEmpty())
            else anyMoneyPattern && segs.isNotEmpty()
        if (!looksLikeOffer) return ParseResult.NotOffer

        var pickup = segs.firstOrNull { it.kind == Kind.PICKUP }
        var trip = segs.firstOrNull { it.kind == Kind.TRIP }
        val total = segs.firstOrNull { it.kind == Kind.TOTAL }
        val unknown = segs.filter { it.kind == Kind.UNKNOWN }
        var positional = false
        if (pickup == null && trip == null && total == null) {
            if (unknown.size >= 2) { pickup = unknown[0]; trip = unknown[1]; positional = true }
            else if (unknown.size == 1) warnings += "Trecho sem rótulo: não dá para saber se é embarque ou viagem"
        } else if (pickup != null && trip == null) {
            unknown.firstOrNull { it.line > pickup!!.line }?.let { trip = it; positional = true }
        } else if (trip != null && pickup == null) {
            unknown.firstOrNull { it.line < trip!!.line }?.let { pickup = it; positional = true }
        }
        if (positional) warnings += "Trechos classificados pela ordem na tela (sem rótulo)"

        if (total != null && pickup?.km != null && trip?.km != null &&
            kotlin.math.abs(total.km!! - (pickup!!.km!! + trip!!.km!!)) > 0.5
        ) warnings += "Total exibido difere de embarque + viagem"

        val reasons = mutableListOf<String>()
        if (money == null) reasons += "Valor da corrida ilegível"
        if (trip?.km == null && total?.km == null) reasons += "Distância da viagem ilegível"
        if (reasons.isNotEmpty()) return ParseResult.Unreadable(reasons + warnings)

        val conf = listOfNotNull(money?.second, pickup?.confidence, trip?.confidence, total?.confidence).min()
        return ParseResult.Offer(
            RideOffer(
                valueBrl = money!!.first,
                pickupKm = pickup?.km, pickupMin = pickup?.minutes,
                tripKm = trip?.km, tripMin = trip?.minutes,
                totalKm = total?.km, totalMin = total?.minutes,
                ocrConfidence = conf, warnings = warnings,
            )
        )
    }

    private fun classify(n: String): Kind? {
        val p = pickupKw.any { n.contains(it) }
        val t = tripKw.any { n.contains(it) }
        val tot = totalKw.any { n.contains(it) }
        return when {
            p && !t && !tot -> Kind.PICKUP
            t && !p && !tot -> Kind.TRIP
            tot && !p && !t -> Kind.TOTAL
            else -> null
        }
    }

    private fun moneyValue(m: MatchResult): Double? {
        val int = m.groupValues[1].replace(".", "")
        val cents = m.groupValues[2].ifEmpty { "00" }
        return "$int.$cents".toDoubleOrNull()
    }

    private fun minutesValue(m: MatchResult): Int? {
        val h = m.groupValues[1].toIntOrNull() ?: 0
        val min = m.groupValues[2].toIntOrNull() ?: return null
        val total = h * 60 + min
        return if (total in 1..config.maxMinutes) total else null
    }

    private fun kmValue(m: MatchResult): Double? {
        val v = parseBrNumber(m.groupValues[1]) ?: return null
        val km = if (m.groupValues[2].equals("m", ignoreCase = true)) v / 1000.0 else v
        return if (km > 0 && km <= config.maxKm) km else null
    }

    companion object {
        // R$ / RS (erro comum de OCR). \x24 = '$'.
        private val MONEY = Regex("""(?<![A-Za-z])R\s?[\x24S]\s*(\d{1,3}(?:\.\d{3})+|\d+)(?:[.,](\d{2}))?""")
        private val DIST = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)\b""", RegexOption.IGNORE_CASE)
        private val TIME = Regex("""(?:(\d+)\s*h(?:ora)?s?\s*)?(\d+)\s*min""", RegexOption.IGNORE_CASE)

        fun norm(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

        /** "1.234,56" -> 1234.56 ; "3,7" -> 3.7 ; "3.7" -> 3.7 ; "1.234" -> 1234.0 */
        fun parseBrNumber(s: String): Double? {
            val t = s.trim()
            return when {
                t.contains(',') -> t.replace(".", "").replace(',', '.').toDoubleOrNull()
                Regex("""\d{1,3}(\.\d{3})+""").matches(t) -> t.replace(".", "").toDoubleOrNull()
                else -> t.toDoubleOrNull()
            }
        }
    }
}
