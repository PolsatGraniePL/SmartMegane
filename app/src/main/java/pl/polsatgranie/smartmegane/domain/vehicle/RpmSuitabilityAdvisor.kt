package pl.polsatgranie.smartmegane.domain.vehicle

import kotlin.math.roundToInt

enum class RpmSuitabilityZone(val label: String) {
    UNAVAILABLE("Brak danych"),
    NORMAL("Zakres normalny"),
    SHIFT_UP("Zakres zmiany biegu"),
    HIGH("Wysokie obroty"),
}

data class RpmSuitabilityState(
    val currentRpm: Int = 0,
    val shiftStartRpm: Int = 1_800,
    val highStartRpm: Int = MeganeIiK9kTl4001Profile.PEAK_POWER_RPM,
    val zone: RpmSuitabilityZone = RpmSuitabilityZone.UNAVAILABLE,
)

/** Operating-band indicator for the K9K 77 kW and six-speed TL4 drivetrain. */
object RpmSuitabilityAdvisor {
    fun calculate(state: VehicleState, guidance: GearGuidance): RpmSuitabilityState {
        if (!state.isEngineRpmSignalAvailable || state.powerState != VehiclePowerState.ENGINE_RUNNING) {
            return RpmSuitabilityState()
        }

        val rpm = (state.engineRpmPrecise ?: state.engineRpm.toDouble())
            .coerceAtLeast(0.0)
            .roundToInt()
        val shiftStartRpm = guidance.upshiftStartRpm ?: GearRecommendationCalculator.upshiftStartRpm(
            load = GearRecommendationCalculator.driverDemand(
                state.acceleratorPedalPercent,
                state.requestedEngineTorqueNm,
            ) ?: 0.12,
            currentGear = guidance.estimate.forwardGear,
        )
        val highStartRpm = MeganeIiK9kTl4001Profile.PEAK_POWER_RPM
        val zone = when {
            rpm >= highStartRpm -> RpmSuitabilityZone.HIGH
            rpm >= shiftStartRpm -> RpmSuitabilityZone.SHIFT_UP
            else -> RpmSuitabilityZone.NORMAL
        }
        return RpmSuitabilityState(
            currentRpm = rpm,
            shiftStartRpm = shiftStartRpm,
            highStartRpm = highStartRpm,
            zone = zone,
        )
    }
}
