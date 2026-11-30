package pl.polsatgranie.smartmegane.domain.vehicle

import kotlin.math.max
import kotlin.math.roundToInt

enum class RpmSuitabilityZone(val label: String) {
    UNAVAILABLE("Brak danych"),
    NORMAL("Zakres normalny"),
    SHIFT_UP("Zakres zmiany biegu"),
    HIGH("Wysokie obroty"),
}

data class RpmSuitabilityState(
    val currentRpm: Int = 0,
    val shiftStartRpm: Int = 2_200,
    val highStartRpm: Int = 4_000,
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
        val acceleratorLoad = (state.acceleratorPedalPercent ?: 0f) / 100f
        val torqueLoad = (state.requestedEngineTorqueNm ?: 0)
            .coerceAtLeast(0) / MeganeIiK9kTl4001Profile.MAX_ENGINE_TORQUE_NM
        val load = max(acceleratorLoad.toDouble(), torqueLoad).coerceIn(0.0, 1.0)
        val baseShiftStartRpm = (2_200.0 + 900.0 * load).roundToInt()
        val shiftStartRpm = if (guidance.shiftDirection == ShiftDirection.UP) {
            minOf(baseShiftStartRpm, rpm)
        } else {
            baseShiftStartRpm
        }
        // Peak-power RPM is a high-RPM cue for this diesel, not its rev limiter.
        val highStartRpm = 4_000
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
