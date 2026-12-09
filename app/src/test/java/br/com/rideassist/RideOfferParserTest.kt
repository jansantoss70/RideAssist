package br.com.rideassist

import br.com.rideassist.model.RideOffer
import br.com.rideassist.parser.OcrLine
import br.com.rideassist.parser.ParseResult
import br.com.rideassist.parser.RideOfferParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideOfferParserTest {
    private val parser = RideOfferParser()
    private fun l(t: String, c: Float = 0.95f) = OcrLine(t, c)
    private fun offer(vararg lines: OcrLine): RideOffer {
        val r = parser.parse(lines.toList())
        assertTrue("esperava Offer, veio $r", r is ParseResult.Offer)
        return (r as ParseResult.Offer).offer
    }

    @Test fun brazilianNumbers() {
        assertEquals(1234.56, RideOfferParser.parseBrNumber("1.234,56")!!, 1e-9)
        assertEquals(3.7, RideOfferParser.parseBrNumber("3,7")!!, 1e-9)
        assertEquals(12.5, RideOfferParser.parseBrNumber("12,50")!!, 1e-9)
        assertEquals(3.7, RideOfferParser.parseBrNumber("3.7")!!, 1e-9)
    }

    @Test fun fullLabeledOffer() {
        val o = offer(l("UberX"), l("R$ 22,00"), l("5 min (1,8 km) de distância"), l("Viagem de 18 min (7,3 km)"), l("Aceitar"))
        assertEquals(22.0, o.valueBrl!!, 1e-9)
        assertEquals(1.8, o.pickupKm!!, 1e-9); assertEquals(5, o.pickupMin)
        assertEquals(7.3, o.tripKm!!, 1e-9); assertEquals(18, o.tripMin)
        assertTrue(o.warnings.isEmpty())
    }

    @Test fun labelOnPreviousLine() {
        val o = offer(l("R$ 15,50"), l("5 min (1,8 km) de distância"), l("Viagem"), l("18 min (7,3 km)"), l("Aceitar"))
        assertEquals(7.3, o.tripKm!!, 1e-9); assertEquals(1.8, o.pickupKm!!, 1e-9)
    }

    @Test fun positionalFallbackAddsWarning() {
        val o = offer(l("R$ 12,50"), l("4 min (1,2 km)"), l("10 min (3,7 km)"), l("Aceitar"))
        assertEquals(1.2, o.pickupKm!!, 1e-9); assertEquals(3.7, o.tripKm!!, 1e-9)
        assertTrue(o.warnings.isNotEmpty())
    }

    @Test fun metersAreConverted() {
        val o = offer(l("R$ 9,00"), l("350 m de distância"), l("Viagem 12 min (4,1 km)"), l("Aceitar"))
        assertEquals(0.35, o.pickupKm!!, 1e-9)
    }

    @Test fun missingValueIsUnreadable() {
        val r = parser.parse(listOf(l("Viagem 12 min (4,1 km)"), l("Aceitar")))
        assertTrue(r is ParseResult.Unreadable)
    }

    @Test fun lowConfidenceLinesAreDropped() {
        val r = parser.parse(listOf(l("R$ 22,00", 0.2f), l("Viagem 12 min (4,1 km)"), l("Aceitar")))
        assertTrue(r is ParseResult.Unreadable)
    }

    @Test fun screenWithoutOfferKeywordIsNotOffer() {
        assertEquals(ParseResult.NotOffer, parser.parse(listOf(l("Ganhos de hoje R$ 120,00"), l("32 km"))))
    }

    @Test fun implausibleDistanceDiscarded() {
        val r = parser.parse(listOf(l("R$ 22,00"), l("Viagem 12 min (4100 km)"), l("Aceitar")))
        assertTrue(r is ParseResult.Unreadable)
    }

    @Test fun signatureIsStableForSameOffer() {
        val a = offer(l("R$ 22,00"), l("Viagem 18 min (7,3 km)"), l("Aceitar"))
        val b = offer(l("R$ 22,00"), l("Viagem 18 min (7,3 km)"), l("Aceitar"))
        assertEquals(a.signature(), b.signature())
        assertNotNull(a.valueBrl); assertNull(a.pickupKm)
    }
}
