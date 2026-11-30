package pl.polsatgranie.smartmegane.domain.vehicle

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoDisplayAdvisorTest {
    @Test
    fun brakingKeepsSpeedViewUntilZeroIsConfirmed() {
        val advisor = AutoDisplayAdvisor()
        assertEquals(AutoDisplayMode.SPEED, advisor.update(12.0, true, 0L))
        assertEquals(AutoDisplayMode.SPEED, advisor.update(4.0, true, 500L))
        assertEquals(AutoDisplayMode.SPEED, advisor.update(0.0, true, 600L))
        assertEquals(AutoDisplayMode.SPEED, advisor.update(0.0, true, 899L))
        assertEquals(AutoDisplayMode.VEHICLE, advisor.update(0.0, true, 900L))
    }

    @Test
    fun rollingKeepsSpeedViewEvenBelowOneKph() {
        val advisor = AutoDisplayAdvisor()
        advisor.update(0.0, true, 0L)

        assertEquals(AutoDisplayMode.SPEED, advisor.update(0.4, true, 300L))
        assertEquals(AutoDisplayMode.SPEED, advisor.update(0.4, true, 5_000L))
    }

    @Test
    fun unavailableSampleNeverForcesAViewChange() {
        val advisor = AutoDisplayAdvisor()
        advisor.update(20.0, true, 100L)
        advisor.update(0.0, true, 500L)

        assertEquals(AutoDisplayMode.SPEED, advisor.update(null, false, 5_000L))
        assertEquals(AutoDisplayMode.SPEED, advisor.update(0.0, true, 5_100L))
    }
}
