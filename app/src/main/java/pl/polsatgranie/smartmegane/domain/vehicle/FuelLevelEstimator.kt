package pl.polsatgranie.smartmegane.domain.vehicle

import kotlin.math.roundToInt

/** Estimates remaining fuel from a manually established level and observed consumption. */
class FuelLevelEstimator(initialLiters: Double?) {
    companion object {
        const val TANK_CAPACITY_LITERS = 60.0
        const val RESERVE_LITERS = 6.0
        val RESERVE_GAUGE_POSITION = (RESERVE_LITERS / TANK_CAPACITY_LITERS).toFloat()
        private const val LITERS_PER_COUNT = 1.0 / 12_500.0
        private const val COUNTER_CYCLE_LITERS = 256 * LITERS_PER_COUNT
        private const val MAX_SAMPLE_GAP_MS = 500L
        private const val MAX_CONSUMPTION_LITERS_PER_HOUR = 60.0

        /** Converts the position on the approximate empty-to-full scale into fuel remaining. */
        fun litersForGaugePosition(position: Float): Double {
            require(position.isFinite())
            return (position.coerceIn(0f, 1f) * TANK_CAPACITY_LITERS.toFloat()).toDouble()
        }

        fun gaugePositionForLiters(liters: Double): Float {
            require(liters.isFinite())
            return (liters.coerceIn(0.0, TANK_CAPACITY_LITERS) / TANK_CAPACITY_LITERS).toFloat()
        }
    }

    var remainingLiters: Double? = initialLiters?.takeIf { it in 0.0..TANK_CAPACITY_LITERS }
        private set

    private var lastCounterLiters: Double? = null
    private var lastSampleTimestampMs: Long? = null

    fun setRemainingLiters(liters: Double) {
        require(liters in 0.0..TANK_CAPACITY_LITERS)
        remainingLiters = liters
        resetCounter()
    }

    fun resetCounter() {
        lastCounterLiters = null
        lastSampleTimestampMs = null
    }

    fun update(state: VehicleState): VehicleState {
        val counter = state.fuelUsedSinceStartLiters
        val timestamp = state.fuelCounterSampleTimestampMs
        if (!state.isEngineRunning || counter == null || timestamp == null) {
            resetCounter()
        } else if (timestamp != lastSampleTimestampMs) {
            val previous = lastCounterLiters
            val gapMs = lastSampleTimestampMs?.let { timestamp - it }
            if (previous != null && gapMs != null && gapMs in 1..MAX_SAMPLE_GAP_MS) {
                val delta = counter - previous
                val consumed = if (delta < 0.0) delta + COUNTER_CYCLE_LITERS else delta
                // The injection counter rolls over. A large jump after an ECU
                // reset or missing frames must not be counted as consumption.
                val maximum = MAX_CONSUMPTION_LITERS_PER_HOUR * gapMs / 3_600_000.0 +
                    LITERS_PER_COUNT
                if (consumed in 0.0..maximum) {
                    remainingLiters = remainingLiters?.let { (it - consumed).coerceAtLeast(0.0) }
                }
            }
            lastCounterLiters = counter
            lastSampleTimestampMs = timestamp
        }
        return applyEstimate(state)
    }

    fun applyEstimate(state: VehicleState): VehicleState {
        val percent = remainingLiters?.let { (100.0 * it / TANK_CAPACITY_LITERS).toFloat() }
        return state.copy(
            fuelLevelPercent = percent?.roundToInt() ?: 0,
            fuelLevelEstimatedPercent = percent,
            fuelLevelEstimatedLiters = remainingLiters,
        )
    }
}
