package pl.polsatgranie.smartmegane.domain.vehicle

import org.junit.Assert.assertEquals
import org.junit.Test

class RpmSuitabilityAdvisorTest {
    private val runningState = VehicleState(
        powerState = VehiclePowerState.ENGINE_RUNNING,
        engineRpm = 1_650,
        engineRpmPrecise = 1_650.0,
        isEngineRpmSignalAvailable = true,
        acceleratorPedalPercent = 18f,
    )

    @Test
    fun marksNormalRpmAsNormalWithOrWithoutDownshiftAdvice() {
        val result = RpmSuitabilityAdvisor.calculate(
            runningState,
            GearGuidance(),
        )
        val downshift = RpmSuitabilityAdvisor.calculate(
            runningState,
            GearGuidance(shiftDirection = ShiftDirection.DOWN),
        )
        assertEquals(RpmSuitabilityZone.NORMAL, result.zone)
        assertEquals(RpmSuitabilityZone.NORMAL, downshift.zone)
    }

    @Test
    fun usesTheSameShiftThresholdAsGearGuidance() {
        val result = RpmSuitabilityAdvisor.calculate(
            runningState.copy(engineRpmPrecise = 1_950.0),
            GearGuidance(upshiftStartRpm = 1_900),
        )
        assertEquals(RpmSuitabilityZone.SHIFT_UP, result.zone)
        assertEquals(1_900, result.shiftStartRpm)
    }

    @Test
    fun highestGearStaysGreenBelowHighRpm() {
        val result = RpmSuitabilityAdvisor.calculate(
            runningState.copy(engineRpmPrecise = 2_500.0),
            GearGuidance(estimate = GearEstimate(forwardGear = 6)),
        )
        assertEquals(RpmSuitabilityZone.NORMAL, result.zone)
        assertEquals(4_000, result.shiftStartRpm)
    }

    @Test
    fun strongerDemandRaisesTheShiftBandAndKeepsHighRpmThreshold() {
        val lightLoad = RpmSuitabilityAdvisor.calculate(
            runningState.copy(engineRpmPrecise = 2_700.0),
            GearGuidance(),
        )
        val highLoad = RpmSuitabilityAdvisor.calculate(
            runningState.copy(engineRpmPrecise = 2_700.0, acceleratorPedalPercent = 100f),
            GearGuidance(),
        )
        val highRpm = RpmSuitabilityAdvisor.calculate(
            runningState.copy(engineRpmPrecise = 4_000.0, acceleratorPedalPercent = 100f),
            GearGuidance(),
        )
        assertEquals(RpmSuitabilityZone.SHIFT_UP, lightLoad.zone)
        assertEquals(RpmSuitabilityZone.NORMAL, highLoad.zone)
        assertEquals(RpmSuitabilityZone.HIGH, highRpm.zone)
    }

    @Test
    fun missingRpmDisablesTheGaugeBands() {
        val result = RpmSuitabilityAdvisor.calculate(
            runningState.copy(isEngineRpmSignalAvailable = false),
            GearGuidance(),
        )
        assertEquals(RpmSuitabilityZone.UNAVAILABLE, result.zone)
    }
}
