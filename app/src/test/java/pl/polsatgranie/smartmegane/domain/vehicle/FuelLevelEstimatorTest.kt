package pl.polsatgranie.smartmegane.domain.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelLevelEstimatorTest {
    @Test
    fun consumptionAloneCannotEstablishALevel() {
        val estimator = FuelLevelEstimator(null)

        estimator.update(sample(count = 100, timestampMs = 100))
        val state = estimator.update(sample(count = 110, timestampMs = 200))

        assertNull(state.fuelLevelEstimatedLiters)
        assertNull(state.fuelLevelEstimatedPercent)
        assertFalse(state.isLowFuelWarningActive)
        assertFalse(state.isActive(VehicleIndicator.LOW_FUEL))
    }

    @Test
    fun reserveIndicatorUsesEstimatedLitersWithoutFakingTheFactorySignal() {
        val estimator = FuelLevelEstimator(6.01)
        assertFalse(estimator.applyEstimate(VehicleState()).isActive(VehicleIndicator.LOW_FUEL))

        estimator.setRemainingLiters(6.0)
        val reserve = estimator.applyEstimate(VehicleState())
        assertTrue(reserve.isFuelReserveEstimated)
        assertTrue(reserve.isActive(VehicleIndicator.LOW_FUEL))
        assertFalse(reserve.isLowFuelWarningActive)

        val factoryWarning = VehicleState(isLowFuelWarningActive = true)
        assertTrue(factoryWarning.isActive(VehicleIndicator.LOW_FUEL))
    }

    @Test
    fun approximateGaugeMapsEmptyReserveAndQuarterMarksToLiters() {
        val marks = listOf(
            0f to 0.0,
            FuelLevelEstimator.RESERVE_GAUGE_POSITION to FuelLevelEstimator.RESERVE_LITERS,
            0.25f to 15.0,
            0.5f to 30.0,
            0.75f to 45.0,
            1f to 60.0,
        )

        marks.forEach { (position, liters) ->
            assertEquals(liters, FuelLevelEstimator.litersForGaugePosition(position), 0.0)
            assertEquals(position, FuelLevelEstimator.gaugePositionForLiters(liters), 0f)
        }
        assertEquals(0.0, FuelLevelEstimator.litersForGaugePosition(-0.01f), 0.0)
        assertEquals(60.0, FuelLevelEstimator.litersForGaugePosition(1.01f), 0.0)
    }

    @Test
    fun settingNeedleAtReserveStartsTheEstimateAndConsumptionLowersIt() {
        val estimator = FuelLevelEstimator(null)
        estimator.setRemainingLiters(
            FuelLevelEstimator.litersForGaugePosition(FuelLevelEstimator.RESERVE_GAUGE_POSITION),
        )
        assertTrue(estimator.applyEstimate(VehicleState()).isFuelReserveEstimated)
        estimator.update(sample(count = 100, timestampMs = 100L))
        val state = estimator.update(sample(count = 110, timestampMs = 200L))

        assertEquals(6.0 - 10.0 / 12_500.0, state.fuelLevelEstimatedLiters!!, 1e-9)
    }

    @Test
    fun countsAWrapOnlyOnceAndUpdatesAStoredLevel() {
        val estimator = FuelLevelEstimator(30.0)
        estimator.update(sample(count = 250, timestampMs = 100))

        val sample = sample(count = 4, timestampMs = 200)
        estimator.update(sample)
        val state = estimator.update(sample)

        assertEquals(30.0 - 10.0 / 12_500.0, state.fuelLevelEstimatedLiters!!, 1e-9)
        assertEquals(50, state.fuelLevelPercent)
    }

    @Test
    fun ignoresGapsImplausibleJumpsAndTheFirstSampleAfterRestart() {
        val estimator = FuelLevelEstimator(13.0)
        estimator.update(sample(count = 190, timestampMs = 100))
        estimator.update(sample(count = 200, timestampMs = 700))
        estimator.update(sample(count = 0, timestampMs = 800))
        estimator.update(VehicleState())
        estimator.update(sample(count = 100, timestampMs = 900))

        assertEquals(13.0, estimator.remainingLiters!!, 1e-9)

        estimator.update(sample(count = 110, timestampMs = 1_000))
        assertEquals(13.0 - 10.0 / 12_500.0, estimator.remainingLiters!!, 1e-9)
    }

    @Test
    fun calibratingResetsThePreviousCounterAndFuelDoesNotGoBelowZero() {
        val estimator = FuelLevelEstimator(30.0)
        estimator.update(sample(count = 20, timestampMs = 100))

        estimator.setRemainingLiters(0.0004)
        estimator.update(sample(count = 30, timestampMs = 200))
        assertEquals(0.0004, estimator.remainingLiters!!, 1e-9)

        estimator.update(sample(count = 40, timestampMs = 300))
        assertEquals(0.0, estimator.remainingLiters!!, 1e-9)
    }

    private fun sample(count: Int, timestampMs: Long) = VehicleState(
        isEngineRunning = true,
        fuelUsedSinceStartLiters = count / 12_500.0,
        fuelCounterSampleTimestampMs = timestampMs,
    )
}
