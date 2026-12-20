// The exported log must not leak caller identity or route text as hex.

package dev.tvsopen.log

import dev.tvsopen.protocol.ClusterFrames
import dev.tvsopen.protocol.PacketBuilder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogMaskTest {

    private fun textOf(frame: ByteArray): String =
        String(frame.copyOfRange(2, 19), Charsets.UTF_8).trimEnd('\u0000')

    @Test
    fun `caller frame payload is masked before logging`() {
        val frame = PacketBuilder.callerInfo("9000000000", "Example Rider")
        val masked = Log.maskPiiFrame(frame)
        assertEquals(frame.size, masked.size)
        assertEquals(0x5B, masked[0].toInt() and 0xFF)
        assertEquals(0x43, masked[1].toInt() and 0xFF)
        assertEquals(0xFF.toByte(), masked[19])
        val payload = textOf(masked)
        assertTrue("payload leaked: $payload", "Example" !in payload && "90000" !in payload)
    }

    @Test
    fun `navigation and rider name frames are masked`() {
        val nav = PacketBuilder.navigationText("Example Road")
        assertTrue("nav text leaked", "Example" !in textOf(Log.maskPiiFrame(nav)))
        val name = PacketBuilder.riderName("Example Rider")
        assertTrue("rider name leaked", "Example" !in textOf(Log.maskPiiFrame(name)))
    }

    @Test
    fun `non-text frames pass through unchanged`() {
        val ping = PacketBuilder.navigationText("").copyOf()
        ping[1] = 0x4A
        assertArrayEquals(ping, Log.maskPiiFrame(ping))
    }

    @Test
    fun `export redaction covers voice announce lines in old files`() {
        // Older builds logged the full spoken instruction (street names)
        // after the announce prefix; exported bundles must not carry it.
        val line = "00:18:32.877 I/VoiceGuide: announce bucket=350m at=347m: " +
            "In 347 meters, Turn slight right onto Beach Road"
        val redacted = Log.redact(line)
        assertTrue("street leaked: $redacted", "Beach Road" !in redacted)
        assertTrue("prefix kept: $redacted", redacted.contains("announce bucket"))
    }

    @Test
    @Test
    fun `21-byte caller frame masks byte 19 while keeping terminator at byte 20`() {
        val frames = ClusterFrames.callerFrames(null, null, "1234567890123456Z")
        val frame = frames.single()
        assertEquals(21, frame.size)
        val masked = Log.maskPiiFrame(frame)
        assertEquals(21, masked.size)
        assertEquals(0x5B, masked[0].toInt() and 0xFF)
        assertEquals(0x43, masked[1].toInt() and 0xFF)
        assertEquals(0xFF.toByte(), masked[20])
        val payload = String(masked.copyOfRange(2, 20), Charsets.UTF_8).trimEnd('\u0000')
        assertTrue("trailing byte leaked: $payload", "Z" !in payload && "123456" !in payload)
    }

    @Test
    fun `export redaction covers caller and navigation hex in old files`() {
        val line = "12:00:00.000 D/BLE: OUT 5B 43 45 78 61 6D 00 FF (20 bytes)"
        assertEquals(
            "12:00:00.000 D/BLE: OUT 5B 43 [REDACTED] FF",
            Log.redact(line),
        )
    }
}
