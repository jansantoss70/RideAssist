package br.com.rideassist

import br.com.rideassist.engine.Confidence
import br.com.rideassist.engine.Recommendation
import br.com.rideassist.engine.RideProfitabilityEngine
import br.com.rideassist.model.RideOffer
import br.com.rideassist.model.VehicleSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideProfitabilityEngineTest {
    private val engine = RideProfitabilityEngine()
    private val s = VehicleSettings() // R$ 6,40/l, 8 km/l, mínimos: R$8 | R$1,50/km | R$25/h | 3 km

    @Test fun costPerKm() = assertEquals(0.8, engine.costPerKm(6.40, 8.0)!!, 1e-9)

    @Test fun costPerKmInvalid() = assertNull(engine.costPerKm(6.40, 0.0))

    @Test fun acceptExampleFromSpec() {
        val a = engine.analyze(RideOffer(22.0, pickupKm = 3.0, pickupMin = 10, tripKm = 8.0, tripMin = 20, ocrConfidence = 0.95f), s)
        assertEquals(11.0, a.totalKm!!, 1e-9)
        assertEquals(8.8, a.fuelCost!!, 1e-9)
        assertEquals(13.2, a.balanceAfterFuel!!, 1e-9)
        assertEquals(26.4, a.balancePerHour!!, 1e-9)
        assertEquals(2.0, a.valuePerKm!!, 1e-9)
        assertEquals(Confidence.HIGH, a.confidence)
        assertEquals(Recommendation.ACCEPT, a.recommendation)
    }

    @Test fun notWorthWhenBalanceTooLow() {
        val a = engine.analyze(RideOffer(9.0, pickupKm = 3.0, pickupMin = 10, tripKm = 8.0, tripMin = 20), s)
        assertEquals(Recommendation.NOT_WORTH, a.recommendation)
    }

    @Test fun notWorthWhenPickupTooFar() {
        val a = engine.analyze(RideOffer(40.0, pickupKm = 5.0, pickupMin = 15, tripKm = 8.0, tripMin = 20), s)
        assertEquals(Recommendation.NOT_WORTH, a.recommendation)
    }

    @Test fun displayedTotalIsNotDoubleCounted() {
        val a = engine.analyze(RideOffer(22.0, pickupKm = 3.0, tripKm = 8.0, totalKm = 11.0), s)
        assertEquals(11.0, a.totalKm!!, 1e-9)
    }

    @Test fun missingPickupIsPartialAndIncomplete() {
        val a = engine.analyze(RideOffer(22.0, tripKm = 8.0, tripMin = 20), s)
        assertTrue(a.partialDistance)
        assertEquals(Recommendation.INCOMPLETE, a.recommendation)
    }

    @Test fun partialDataCanStillFail() {
        // Mesmo sem o embarque, o saldo já é negativo: só pode piorar.
        val a = engine.analyze(RideOffer(6.0, tripKm = 8.0, tripMin = 20), s)
        assertEquals(Recommendation.NOT_WORTH, a.recommendation)
    }

    @Test fun lowOcrConfidenceIsIncomplete() {
        val a = engine.analyze(RideOffer(22.0, pickupKm = 3.0, pickupMin = 10, tripKm = 8.0, tripMin = 20, ocrConfidence = 0.3f), s)
        assertEquals(Confidence.LOW, a.confidence)
        assertEquals(Recommendation.INCOMPLETE, a.recommendation)
    }

    @Test fun missingTimeMakesHourlyUnknown() {
        val a = engine.analyze(RideOffer(22.0, pickupKm = 3.0, tripKm = 8.0), s)
        assertNull(a.balancePerHour)
        assertEquals(Recommendation.INCOMPLETE, a.recommendation)
    }

    @Test fun disabledCriteriaAreIgnored() {
        val relaxed = s.copy(minBalancePerHour = 0.0)
        val a = engine.analyze(RideOffer(22.0, pickupKm = 3.0, tripKm = 8.0), relaxed)
        assertEquals(Recommendation.ACCEPT, a.recommendation)
    }

    @Test fun invalidConsumptionIsIncomplete() {
        val a = engine.analyze(RideOffer(22.0, pickupKm = 3.0, tripKm = 8.0, tripMin = 20, pickupMin = 10), s.copy(consumptionKmPerLiter = 0.0))
        assertNull(a.fuelCost)
        assertEquals(Recommendation.INCOMPLETE, a.recommendation)
    }
}
