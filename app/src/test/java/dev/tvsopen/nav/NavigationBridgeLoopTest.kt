package dev.tvsopen.nav

import dev.tvsopen.protocol.FrameWriter
import dev.tvsopen.protocol.NavStep
import dev.tvsopen.protocol.NtorqDriver
import dev.tvsopen.protocol.ProtocolDriver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

// Drives the real NavigationBridge loop through a recording FrameWriter.
//
// Every expected frame below was recorded from the loop as it stood BEFORE the
// per-tick decision was extracted into planNavTick, with only the FrameWriter
// seam and the interval constructor parameters in place. The scooter is not
// available, so these are the evidence that the extraction changed no byte and
// no ordering.
//
// No virtual time and no sleeping. The loop's intervals are constructor
// parameters; each test sets the one the path under test must use to 1 ms and
// the other to an hour, then waits for an exact number of write attempts. The
// assertions are on content and order only, so a slow machine cannot fail them.
// Choosing the wrong interval would hang until the timeout rather than pass,
// which is what pins the cadence choice (control interval with two rows, the
// text-swap interval with one).
class NavigationBridgeLoopTest {

    /**
     * Records every write attempt as "HEX ok" or "HEX FAILED". After [count]
     * attempts it parks the loop, so what was recorded is exactly [count]
     * frames no matter how long the test thread takes to notice.
     */
    private class RecordingWriter(
        private val count: Int,
        private val failAttempts: Set<Int> = emptySet(),
    ) : FrameWriter {
        val attempts = ArrayList<String>()
        val done = CompletableDeferred<Unit>()

        override suspend fun write(bytes: ByteArray): Boolean {
            if (attempts.size >= count) awaitCancellation()
            val ok = attempts.size !in failAttempts
            attempts += bytes.joinToString("") { "%02X".format(it) } + if (ok) " ok" else " FAILED"
            if (attempts.size == count) done.complete(Unit)
            return ok
        }
    }

    /** The Ntorq frames with no second text row: the alternating path. */
    private class OneRowDriver(private val d: ProtocolDriver = NtorqDriver()) : ProtocolDriver by d {
        override fun buildNavTextSecondary(nav: NavStep): ByteArray? = null
    }

    /** A driver still offering the secondary line (production Ntorq no longer does). */
    private class TwoRowDriver(private val d: ProtocolDriver = NtorqDriver()) : ProtocolDriver by d {
        override fun buildNavTextSecondary(nav: NavStep): ByteArray? =
            dev.tvsopen.protocol.PacketBuilder.navigationText(
                nav.streetName,
                dev.tvsopen.protocol.OutboundId.NAVIGATION_TEXT_ALT,
            )
    }

    private val hour = 3_600_000L

    private class Run(val attempts: List<String>, val hud: HudState, val afterStop: HudState)

    // Each knob is a separate scenario dimension the tests vary.
    @Suppress("LongParameterList")
    private fun record(
        driver: ProtocolDriver,
        step: NavInstruction,
        count: Int,
        controlIntervalMs: Long,
        textSwapIntervalMs: Long,
        failAttempts: Set<Int> = emptySet(),
    ): Run {
        val writer = RecordingWriter(count, failAttempts)
        var hud = HudState()
        var afterStop = HudState()
        runBlocking {
            val bridge = NavigationBridge(
                writer, this, driver,
                controlIntervalMs = controlIntervalMs,
                textSwapIntervalMs = textSwapIntervalMs,
            )
            bridge.onInstruction(step)
            bridge.startNavigation()
            try {
                withTimeout(20_000) { writer.done.await() }
                hud = bridge.hud.value
            } finally {
                bridge.stopNavigation()
                afterStop = bridge.hud.value
            }
        }
        return Run(writer.attempts, hud, afterStop)
    }

    private val short = NavInstruction(
        title = "Turn left", street = "MG Road", distanceMeters = 250, etaMinutes = 5,
        pictogram = 0, provider = "com.google.android.apps.maps",
    )

    private val long = NavInstruction(
        title = "At the roundabout, take the second exit", street = "Outer Ring Road - Service Road",
        distanceMeters = 1200, etaMinutes = 12, pictogram = 66, provider = "com.google.android.apps.maps",
    )

    @Test
    fun `two rows - control then phrase then street every tick on the control cadence`() {
        val r = record(TwoRowDriver(), short, 6, controlIntervalMs = 1, textSwapIntervalMs = hour)
        assertEquals(
            listOf(
                "5A4E00FA00050000FA00020100000100000000FF ok",
                "5B4F494E203235304D204C4654000000000000FF ok",   // "IN 250M LFT"
                "5B504D47205244000000000000000000000000FF ok",   // "MG RD"
                "5A4E00FA00050000FA00020100000100000000FF ok",
                "5B4F494E203235304D204C4654000000000000FF ok",   // "IN 250M LFT"
                "5B504D47205244000000000000000000000000FF ok",   // "MG RD"
            ),
            r.attempts,
        )
        assertEquals(2, r.hud.framesSent)
    }

    @Test
    fun `two rows - far from the turn the primary alternates phrase and street slots`() {
        val r = record(TwoRowDriver(), long, 9, controlIntervalMs = 1, textSwapIntervalMs = hour)
        assertEquals(
            listOf(
                "5A4E04B0000C0004B042020100000100000000FF ok",
                "5B4F313230304D20524E443200000000000000FF ok",   // "1200M RND2"
                "5B504F757465722052696E6720520000000000FF ok",   // "Outer Ring R"
                "5A4E04B0000C0004B042020100000100000000FF ok",
                "5B4F313230304D20524E443200000000000000FF ok",   // "1200M RND2"
                "5B50757465722052696E672052440000000000FF ok",   // "uter Ring RD"
                "5A4E04B0000C0004B042020100000100000000FF ok",
                "5B4F7465722052696E67205244000000000000FF ok",   // "ter Ring RD"
                "5B507465722052696E67205244000000000000FF ok",   // "ter Ring RD"
            ),
            r.attempts,
        )
        assertEquals(3, r.hud.framesSent)
    }

    @Test
    fun `one row - phrase and street line swap on the text cadence`() {
        val r = record(OneRowDriver(), short, 6, controlIntervalMs = hour, textSwapIntervalMs = 1)
        // The control frame says rows = 1 and goes out once per text swap, not
        // once per control interval: the known one-row cadence, pinned as it is.
        assertEquals(
            listOf(
                "5A4E00FA00050000FA00010100000100000000FF ok",
                "5B4F494E203235304D204C4654000000000000FF ok",   // "IN 250M LFT"
                "5A4E00FA00050000FA00010100000100000000FF ok",
                "5B4F4D47205244000000000000000000000000FF ok",   // "MG RD"
                "5A4E00FA00050000FA00010100000100000000FF ok",
                "5B4F494E203235304D204C4654000000000000FF ok",   // "IN 250M LFT"
            ),
            r.attempts,
        )
        assertEquals(3, r.hud.framesSent)
    }

    @Test
    fun `one row - each line keeps its own rolling offset across swaps`() {
        val r = record(OneRowDriver(), long, 8, controlIntervalMs = hour, textSwapIntervalMs = 1)
        assertEquals(
            listOf(
                "5A4E04B0000C0004B042010100000100000000FF ok",
                "5B4F313230304D20524E443200000000000000FF ok",   // "1200M RND2"
                "5A4E04B0000C0004B042010100000100000000FF ok",
                "5B4F4F757465722052696E6720520000000000FF ok",   // "Outer Ring R"
                "5A4E04B0000C0004B042010100000100000000FF ok",
                "5B4F313230304D20524E443200000000000000FF ok",   // "1200M RND2"
                "5A4E04B0000C0004B042010100000100000000FF ok",
                "5B4F757465722052696E672052440000000000FF ok",   // "uter Ring RD"
            ),
            r.attempts,
        )
        assertEquals(4, r.hud.framesSent)
    }

    @Test
    fun `two rows - control is retried once and a dropped text frame does not advance its window`() {
        val r = record(
            TwoRowDriver(),
            long,
            10,
            controlIntervalMs = 1,
            textSwapIntervalMs = hour,
            failAttempts = setOf(0, 3, 5),
        )
        assertEquals(
            listOf(
                "5A4E04B0000C0004B042020100000100000000FF FAILED",
                "5A4E04B0000C0004B042020100000100000000FF ok",
                "5B4F313230304D20524E443200000000000000FF ok",   // "1200M RND2"
                "5B504F757465722052696E6720520000000000FF FAILED",   // "Outer Ring R"
                "5A4E04B0000C0004B042020100000100000000FF ok",
                "5B4F313230304D20524E443200000000000000FF FAILED",   // "1200M RND2"
                "5B504F757465722052696E6720520000000000FF ok",   // "Outer Ring R"
                "5A4E04B0000C0004B042020100000100000000FF ok",
                "5B4F313230304D20524E443200000000000000FF ok",   // "1200M RND2"
                "5B50757465722052696E672052440000000000FF ok",   // "uter Ring RD"
            ),
            r.attempts,
        )
        assertEquals(3, r.hud.framesSent)
    }

    @Test
    fun `one row - a dropped text frame is re-sent and does not swap lines`() {
        val r = record(
            OneRowDriver(),
            long,
            8,
            controlIntervalMs = hour,
            textSwapIntervalMs = 1,
            failAttempts = setOf(1, 4, 5),
        )
        // Attempts 4 and 5 are a control frame failing both tries: the text
        // frame still goes out after it.
        assertEquals(
            listOf(
                "5A4E04B0000C0004B042010100000100000000FF ok",
                "5B4F313230304D20524E443200000000000000FF FAILED",   // "1200M RND2"
                "5A4E04B0000C0004B042010100000100000000FF ok",
                "5B4F313230304D20524E443200000000000000FF ok",   // "1200M RND2"
                "5A4E04B0000C0004B042010100000100000000FF FAILED",
                "5A4E04B0000C0004B042010100000100000000FF FAILED",
                "5B4F4F757465722052696E6720520000000000FF ok",   // "Outer Ring R"
                "5A4E04B0000C0004B042010100000100000000FF ok",
            ),
            r.attempts,
        )
        assertEquals(3, r.hud.framesSent)
    }

    @Test
    fun `no pictogram and no title - straight ahead and GO`() {
        val r = record(
            NtorqDriver(),
            short.copy(pictogram = null, title = ""),
            4,
            controlIntervalMs = hour,
            textSwapIntervalMs = 1,
        )
        assertEquals(
            listOf(
                "5A4E00FA00050000FA07010100000100000000FF ok",
                "5B4F494E203235304D20474F00000000000000FF ok",   // "IN 250M GO"
                "5A4E00FA00050000FA07010100000100000000FF ok",
                "5B4F4D47205244000000000000000000000000FF ok",   // "MG RD"
            ),
            r.attempts,
        )
        assertEquals(2, r.hud.framesSent)
    }

    @Test
    fun `two row driver with nothing for line 2 falls back to the one row path`() {
        val r = record(
            NtorqDriver(),
            short.copy(distanceMeters = 0, etaMinutes = 0, street = ""),
            4,
            controlIntervalMs = hour,
            textSwapIntervalMs = 1,
        )
        // rows = 1 in the control frame, the text-swap cadence, and an
        // all-zero text frame on the metrics turn.
        assertEquals(
            listOf(
                "5A4E0000000000000000010100000000000000FF ok",
                "5B4F4C4654204E4F5700000000000000000000FF ok",   // "LFT NOW"
                "5A4E0000000000000000010100000000000000FF ok",
                "5B4F0000000000000000000000000000000000FF ok",   // ""
            ),
            r.attempts,
        )
        assertEquals(2, r.hud.framesSent)
    }

    @Test
    fun `distance is clamped to the 16-bit field`() {
        val r = record(
            NtorqDriver(),
            short.copy(distanceMeters = 70000, etaMinutes = 95),
            4,
            controlIntervalMs = hour,
            textSwapIntervalMs = 1,
        )
        assertEquals(
            listOf(
                "5A4EFFFF005F00FFFF00010100000100000000FF ok",
                "5B4F494E2037304B204C465400000000000000FF ok",   // "IN 70K LFT"
                "5A4EFFFF005F00FFFF00010100000100000000FF ok",
                "5B4F4D47205244000000000000000000000000FF ok",   // "MG RD"
            ),
            r.attempts,
        )
        assertEquals(2, r.hud.framesSent)
    }

    @Test
    fun `the hud reports the navigation data id while active and resets on stop`() {
        val r = record(NtorqDriver(), short, 3, controlIntervalMs = hour, textSwapIntervalMs = 1)
        assertEquals(true, r.hud.active)
        assertEquals(0x4E, r.hud.navigationDataId)
        assertEquals(short, r.hud.instruction)
        assertEquals(null, r.hud.lastError)
        assertEquals(HudState(active = false), r.afterStop)
    }
}
