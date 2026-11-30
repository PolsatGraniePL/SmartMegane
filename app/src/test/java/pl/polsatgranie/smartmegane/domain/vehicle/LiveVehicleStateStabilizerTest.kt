package pl.polsatgranie.smartmegane.domain.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.polsatgranie.smartmegane.data.can.CanFrame
import pl.polsatgranie.smartmegane.data.vehicle.VehicleSignalAdapter
import pl.polsatgranie.smartmegane.domain.signal.SignalDefinitions
import pl.polsatgranie.smartmegane.domain.signal.SignalMapper
import pl.polsatgranie.smartmegane.domain.signal.SignalState
import pl.polsatgranie.smartmegane.domain.signal.SignalValue
import kotlin.math.roundToInt

class LiveVehicleStateStabilizerTest {
    @Test
    fun passesThroughLiveSpeedIncludingTheFirstZero() {
        val stabilizer = LiveVehicleStateStabilizer()
        val moving = stabilizer.stabilize(
            speedState(18.0),
            signal(SignalDefinitions.vehicleSpeedKph.id, SignalValue.Number(18.0), 100L),
            100L,
        )
        val oneZero = stabilizer.stabilize(
            speedState(0.0),
            signal(SignalDefinitions.vehicleSpeedKph.id, SignalValue.Number(0.0), 200L),
            200L,
        )

        assertEquals(18.0, moving.speedKphPrecise ?: 0.0, 0.0)
        assertEquals(0.0, oneZero.speedKphPrecise ?: -1.0, 0.0)
    }

    @Test
    fun bodyChangesNeedTwoFramesBeforeEngineStarts() {
        val stabilizer = LiveVehicleStateStabilizer()
        val first = stabilizer.stabilize(
            VehicleState(isFrontLeftDoorOpen = true),
            signal(SignalDefinitions.doorFrontLeft.id, SignalValue.Bool(true), 100L),
            100L,
        )
        val second = stabilizer.stabilize(
            VehicleState(isFrontLeftDoorOpen = true),
            signal(SignalDefinitions.doorFrontLeft.id, SignalValue.Bool(true), 200L),
            200L,
        )
        val glitch = stabilizer.stabilize(
            VehicleState(isFrontLeftDoorOpen = false),
            signal(SignalDefinitions.doorFrontLeft.id, SignalValue.Bool(false), 300L),
            300L,
        )

        assertFalse(first.isFrontLeftDoorOpen)
        assertTrue(second.isFrontLeftDoorOpen)
        assertTrue(glitch.isFrontLeftDoorOpen)
    }

    @Test
    fun staleBodySampleNeverTurnsIntoSyntheticFalseWhileEngineRuns() {
        val stabilizer = LiveVehicleStateStabilizer()
        val timestamp = 100L
        val first = stabilizer.stabilize(
            VehicleState(
                engineRpm = 800,
                engineRpmPrecise = 800.0,
                isEngineRpmSignalAvailable = true,
                isFrontLeftDoorOpen = true,
            ),
            signal(SignalDefinitions.doorFrontLeft.id, SignalValue.Bool(true), timestamp),
            timestamp,
        )
        val repeatedTimestampWithAdapterDefault = stabilizer.stabilize(
            VehicleState(
                engineRpm = 800,
                engineRpmPrecise = 800.0,
                isEngineRpmSignalAvailable = true,
                isFrontLeftDoorOpen = false,
            ),
            signal(SignalDefinitions.doorFrontLeft.id, SignalValue.Bool(true), timestamp),
            3_000L,
        )

        assertTrue(first.isFrontLeftDoorOpen)
        assertTrue(repeatedTimestampWithAdapterDefault.isFrontLeftDoorOpen)
    }

    @Test
    fun wipersAppearAfterTwoFramesBeforeEngineStartAndDisappearWhenSignalExpires() {
        val mapper = SignalMapper(SignalDefinitions.specs)
        val adapter = VehicleSignalAdapter()
        val stabilizer = LiveVehicleStateStabilizer()
        var signals = SignalState()

        fun receive(code: Int, timeMs: Long) {
            val data = ByteArray(8).apply { this[2] = (code shl 5).toByte() }
            signals = mapper.applyFrame(signals, CanFrame(0x35D, data.size, data, timeMs))
        }

        fun at(nowMs: Long): VehicleState =
            stabilizer.stabilize(adapter.merge(signals, nowMs), signals, nowMs)

        receive(7, 100L)
        assertFalse(at(100L).isActive(VehicleIndicator.WIPERS))
        assertFalse(at(150L).isActive(VehicleIndicator.WIPERS))
        receive(0, 200L)
        assertFalse(at(200L).isActive(VehicleIndicator.WIPERS))

        receive(1, 300L)
        assertFalse(at(300L).isActive(VehicleIndicator.WIPERS))
        assertFalse(at(350L).isActive(VehicleIndicator.WIPERS))
        receive(1, 400L)
        val intermittent = at(400L)
        assertTrue(intermittent.isActive(VehicleIndicator.WIPERS))
        assertEquals(WiperMode.INTERMITTENT, intermittent.wiperMode)
        assertFalse(at(2_401L).isActive(VehicleIndicator.WIPERS))

        receive(6, 2_600L)
        assertFalse(at(2_600L).isActive(VehicleIndicator.WIPERS))
        receive(6, 2_700L)
        assertEquals(WiperMode.LOW, at(2_700L).wiperMode)
        receive(0, 2_800L)
        at(2_800L)
        receive(0, 2_900L)
        assertFalse(at(2_900L).isActive(VehicleIndicator.WIPERS))
    }

    private fun speedState(speed: Double) = VehicleState(
        speedKphPrecise = speed,
        speedKph = speed.roundToInt(),
        isSpeedSignalAvailable = true,
    )

    private fun signal(
        id: String,
        value: SignalValue,
        timestamp: Long,
    ) = SignalState(
        values = mapOf(id to value),
        timestampsMs = mapOf(id to timestamp),
    )
}
