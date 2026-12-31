package dev.tvsopen.protocol

import dev.tvsopen.session.Telemetry
import dev.tvsopen.session.reduce
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IQubeDriverTest {

    private fun hex(s: String): ByteArray =
        s.trim().split(Regex("\\s+")).flatMap { tok ->
            val parts = tok.split("*")
            val b = parts[0].toInt(16).toByte()
            List(if (parts.size == 2) parts[1].toInt() else 1) { b }
        }.toByteArray()

    @Test
    fun `decodes 0x13 primary battery SoC and range and rejects out-of-range SoC`() {
        val raw = hex("5A 13 3C 02 58 00*14 FF")
        val decoded = IQubeDriver.decode(raw)!!
        assertEquals(60L, decoded.field(Field.BATTERY_PERCENTAGE))
        assertEquals(600L, decoded.field(Field.DISTANCE_TO_EMPTY))

        val reduced = Telemetry().reduce(decoded, fuelLowNibble = false, nowMillis = 1_000L)
        assertEquals(60, reduced.batteryPercent)
        assertEquals(60, reduced.distanceToEmptyKm)

        // SoC > 100 drops the whole frame.
        assertNull(IQubeDriver.decode(hex("5A 13 C8 02 58 00*14 FF")))
    }

    @Test
    fun `decodes 0x10 four-byte odometer and masks handlebar button bit 0x80`() {
        val raw = hex("5A 10 00 00 30 39 00*6 83 00*6 FF")
        val decoded = IQubeDriver.decode(raw)!!
        assertEquals(12_345L, decoded.field(Field.ODOMETER))
        assertEquals(3L, decoded.field(Field.SWITCH_STATUS))

        val reduced = Telemetry().reduce(decoded, fuelLowNibble = false, nowMillis = 2_000L)
        assertEquals(1234.5, reduced.odometerKm!!, 0.001)
    }

    @Test
    fun `decodes 0x11 ignition and fallback battery SoC without overwriting 0x13`() {
        val status = IQubeDriver.decode(hex("5A 11 00 00 00 01 3C 00*12 FF"))!!
        assertEquals(1L, status.field(Field.IGNITION_ON))
        assertEquals(60L, status.field(Field.BATTERY_PERCENTAGE))

        val after11 = Telemetry().reduce(status, fuelLowNibble = false, nowMillis = 1_000L)
        assertEquals(true, after11.ignitionOn)
        assertEquals(60, after11.batteryPercent)

        // Primary 0x13 updates SoC to 58%; a later 0x11 copy (60%) must not overwrite it.
        val battery = IQubeDriver.decode(hex("5A 13 3A 02 44 00*14 FF"))!!
        val after13 = after11.reduce(battery, fuelLowNibble = false, nowMillis = 2_000L)
        assertEquals(58, after13.batteryPercent)
        assertEquals(58, after13.distanceToEmptyKm)

        val afterSecond11 = after13.reduce(status, fuelLowNibble = false, nowMillis = 3_000L)
        assertEquals(58, afterSecond11.batteryPercent)
    }

    @Test
    fun `heartbeat matches AM and PM wire layouts after FrameCodec IQube masking`() {
        val amWire = FrameCodec.IQube.toWire(buildIqubeHeartbeat(9, 5, 30))
        assertArrayEquals(
            hex("5B 4A DB 93 EB E9 E2 EE F5 EB EB EE EB*7 FF"),
            amWire,
        )

        val pmWire = FrameCodec.IQube.toWire(buildIqubeHeartbeat(16, 20, 15))
        assertArrayEquals(
            hex("5B 4A A8 93 EB E9 EF FF E4 EA FB EF EB*7 FF"),
            pmWire,
        )
    }

    @Test
    fun `outbound caller, sms, music and nav frames mask with 0xEB while inbound stays plain`() {
        val callWire = FrameCodec.IQube.toWire(IQubeDriver.buildCallerInfo("000", "Asha", Command.CALL_RINGING))
        assertArrayEquals(hex("5B 43 AA 98 83 8A EB*13 FF"), callWire)

        val musicFrames = IQubeDriver.buildMusic(
            MusicInfo(
                title = "Blue Sky",
                artist = "Nila",
                playing = true,
                elapsedSec = 0,
                durationSec = 0,
                volume = 0,
            ),
        )
        assertEquals(1, musicFrames.size)
        val musicWire = FrameCodec.IQube.toWire(musicFrames[0])
        assertArrayEquals(
            hex("5B 63 A9 87 9E 8E CB B8 80 92 CB C6 CB A5 82 87 8A EB EB FF"),
            musicWire,
        )

        val plainIn = hex("5A 13 3C 02 58 00*14 FF")
        assertArrayEquals(plainIn, FrameCodec.IQube.fromWire(plainIn))
        assertTrue(FrameCodec.IQube.supportsWrites)
    }

    @Test
    fun `detects advertised iQube names and rejects malformed frames`() {
        assertEquals(VehicleModel.IQUBE, VehicleModel.detect("TVSiQUBEEKD9484"))
        assertEquals(VehicleModel.IQUBE, VehicleModel.detect("TVSiQUBETEST00"))
        assertNull(IQubeDriver.decode(hex("5A 13 3C 02 58 00*14 00")))
        assertNull(IQubeDriver.decode(hex("5A 13 3C 02 58 00*13 FF")))
        assertFalse(IQubeDriver.acceptsStartId(0x9A))
        assertNull(IQubeDriver.buildChallengeResponse(hex("9B F2 00*17 FF")))
    }
}
