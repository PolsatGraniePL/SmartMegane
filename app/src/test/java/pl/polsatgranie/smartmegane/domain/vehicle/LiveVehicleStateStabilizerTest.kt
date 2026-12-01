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
    fun wipersRequireFreshRunningRpmAndFreshRecognizedMode() {
        val mapper = SignalMapper(SignalDefinitions.specs)
        val adapter = VehicleSignalAdapter()
        val stabilizer = LiveVehicleStateStabilizer()
        var signals = SignalState()

        fun receiveMode(code: Int, timeMs: Long) {
            val data = ByteArray(8).apply {
                this[2] = (code shl 5).toByte()
                this[5] = 0x01 // The same frame may report its engine-running bit.
            }
            signals = mapper.applyFrame(signals, CanFrame(0x35D, data.size, data, timeMs))
        }

        fun receiveRpm(rpm: Int, timeMs: Long) {
            val encodedRpm = rpm * 8
            val data = ByteArray(8).apply {
                this[0] = (encodedRpm ushr 8).toByte()
                this[1] = encodedRpm.toByte()
                this[7] = 0x02
            }
            signals = mapper.applyFrame(signals, CanFrame(0x181, data.size, data, timeMs))
        }

        fun at(nowMs: Long): VehicleState =
            stabilizer.stabilize(adapter.merge(signals, nowMs), signals, nowMs)

        receiveMode(7, 100L)
        assertFalse(at(100L).isActive(VehicleIndicator.WIPERS))
        receiveRpm(0, 200L)
        receiveMode(7, 200L)
        assertFalse(at(200L).isActive(VehicleIndicator.WIPERS))
        assertEquals(7, (signals.get(SignalDefinitions.wipersMode) as SignalValue.Enum).code)

        receiveRpm(800, 300L)
        receiveMode(1, 300L)
        val intermittent = at(300L)
        assertTrue(intermittent.isActive(VehicleIndicator.WIPERS))
        assertEquals(WiperMode.INTERMITTENT, intermittent.wiperMode)
        val staleRpm = at(801L)
        assertEquals(800, staleRpm.engineRpm)
        assertFalse(staleRpm.isActive(VehicleIndicator.WIPERS))

        receiveRpm(800, 2_301L)
        assertFalse(at(2_301L).isActive(VehicleIndicator.WIPERS))
        receiveMode(6, 2_400L)
        assertEquals(WiperMode.LOW, at(2_400L).wiperMode)
        receiveMode(3, 2_500L)
        assertFalse(at(2_500L).isActive(VehicleIndicator.WIPERS))
        receiveMode(7, 2_600L)
        assertEquals(WiperMode.HIGH, at(2_600L).wiperMode)
        receiveRpm(0, 2_700L)
        assertFalse(at(2_700L).isActive(VehicleIndicator.WIPERS))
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
