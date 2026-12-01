package pl.polsatgranie.smartmegane.domain.vehicle

enum class AutoDisplayMode { VEHICLE, SPEED }

class AutoDisplayAdvisor {
    companion object {
        internal const val STATIONARY_KPH = 0.15
        private const val STOP_DISPLAY_DELAY_MS = 300L
    }

    private var mode = AutoDisplayMode.VEHICLE
    private var stationarySinceMs: Long? = null

    fun reset() {
        mode = AutoDisplayMode.VEHICLE
        stationarySinceMs = null
    }

    fun update(
        speedKph: Double?,
        isSpeedAvailable: Boolean,
        nowMs: Long,
    ): AutoDisplayMode {
        when {
            !isSpeedAvailable || speedKph == null || !speedKph.isFinite() -> {
                stationarySinceMs = null
            }

            speedKph > STATIONARY_KPH -> {
                mode = AutoDisplayMode.SPEED
                stationarySinceMs = null
            }

            mode == AutoDisplayMode.SPEED -> {
                val since = stationarySinceMs ?: nowMs.also { stationarySinceMs = it }
                if (nowMs - since >= STOP_DISPLAY_DELAY_MS) mode = AutoDisplayMode.VEHICLE
            }
        }
        return mode
    }
}
