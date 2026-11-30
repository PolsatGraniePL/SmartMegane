package pl.polsatgranie.smartmegane.domain.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
