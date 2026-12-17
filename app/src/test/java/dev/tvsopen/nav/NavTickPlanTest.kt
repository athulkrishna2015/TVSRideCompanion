package dev.tvsopen.nav

import dev.tvsopen.protocol.DashState
import dev.tvsopen.protocol.JupiterDriver
import dev.tvsopen.protocol.NavStep
import dev.tvsopen.protocol.NtorqDriver
import dev.tvsopen.protocol.OutboundId
import dev.tvsopen.protocol.PacketBuilder
import dev.tvsopen.protocol.ProtocolDriver
import dev.tvsopen.protocol.VehicleModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

// planNavTick: instruction + driver + carried state in, frames out.
//
// The expected frames are literals recorded from the code, and the two-row
// ones are byte-for-byte the frames NavigationBridgeLoopTest recorded from the
// loop before this function was extracted from it. They pin what the cluster
// receives; they are not a claim about what it ought to receive.
class NavTickPlanTest {

    private val ntorq = NtorqDriver()
    private val jupiter = JupiterDriver(VehicleModel.JUPITER_125)

    private val maps = "com.google.android.apps.maps"

    private val short = NavInstruction(
        title = "Turn left", street = "MG Road", distanceMeters = 250, etaMinutes = 5,
        pictogram = 0, provider = maps,
    )

    private val long = NavInstruction(
        title = "At the roundabout, take the second exit", street = "Outer Ring Road - Service Road",
        distanceMeters = 1200, etaMinutes = 12, pictogram = 66, provider = maps,
    )

    /** Mid-scroll on [long]: both windows have advanced and both keys match. */
    private val carried = NavTickState(
        maneuverTick = 3,
        streetTick = 4,
        lastManeuverKey = "At the roundabout, take the second exit|66",
        lastStreetKey = "Outer Ring Road - Service Road|$maps",
    )

    private fun hex(b: ByteArray?): String? = b?.joinToString("") { "%02X".format(it) }

    private fun ntorqTick(
        step: NavInstruction?,
        state: NavTickState = NavTickState(),
    ) =
        planNavTick(step, state, ntorq, RowChars.NTORQ_LINE_2, RowChars.NTORQ_LINE_2)

    private fun jupiterTick(
        step: NavInstruction?,
        state: NavTickState = NavTickState(),
    ) =
        planNavTick(step, state, jupiter, RowChars.JUPITER, RowChars.JUPITER)

    /**
     * A driver that still offers the secondary text line. The production
     * Ntorq driver no longer does (official capture: rows=1, no 0x50), but
     * the planner's two-row branch stays covered through this wrapper.
     */
    private class TwoRowDriver(private val d: ProtocolDriver = NtorqDriver()) : ProtocolDriver by d {
        override fun buildNavTextSecondary(nav: NavStep): ByteArray? =
            PacketBuilder.navigationText(nav.streetName, OutboundId.NAVIGATION_TEXT_ALT)
    }

    private fun twoRowTick(
        step: NavInstruction?,
        state: NavTickState = NavTickState(),
    ) =
        planNavTick(step, state, TwoRowDriver(), RowChars.NTORQ_LINE_2, RowChars.NTORQ_LINE_2)

    private fun send(t: NavTick): NavTick.Send = t as NavTick.Send

    // ---- nothing to send ----

    @Test
    fun `no instruction is idle`() {
        assertSame(NavTick.Idle, ntorqTick(null))
        assertSame(NavTick.Idle, jupiterTick(null, carried))
    }

    @Test
    fun `an instruction with no distance waits instead of inventing 0m`() {
        assertSame(NavTick.AwaitingDistance, ntorqTick(short.copy(distanceMeters = -1)))
        assertSame(NavTick.AwaitingDistance, jupiterTick(short.copy(distanceMeters = -1)))
    }

    @Test
    fun `a zero distance is a real distance`() {
        val t = send(ntorqTick(short.copy(distanceMeters = 0)))
        assertEquals("5A4E0000000500000000010100000000000000FF", hex(t.control))
    }

    // ---- two-row driver ----

    @Test
    fun `two-row driver sends rows 2, the countdown phrase on 4F and the street on 50`() {
        val t = send(twoRowTick(short))
        assertEquals(true, t.twoRows)
        assertEquals("5A4E00FA00050000FA00020100000100000000FF", hex(t.control))
        assertEquals("5B4F4C46543C2D203235304D00000000000000FF", hex(t.primaryText))   // "LFT<- 250M"
        assertEquals("5B504D47205244000000000000000000000000FF", hex(t.secondaryText)) // "MG RD"
        // The Ntorq has no pictogram-by-name channel; the id rides in the control frame.
        assertNull(t.pictogram)
        assertEquals("turn_left", t.pictogramName)
    }

    @Test
    fun `the one-row line is the phrase inside 1000m and the street at 1000m`() {
        // Rider-reported 2026-12-17: the IN-phrase only inside 1 km; at
        // 1000 m the rolling street window owns the one-row line.
        val near = send(ntorqTick(short.copy(distanceMeters = 999)))
        assertEquals(false, near.primaryIsStreet)
        val far = send(ntorqTick(short.copy(distanceMeters = 1000)))
        assertEquals(true, far.primaryIsStreet)
        assertEquals("5B4F4D47205244000000000000000000000000FF", hex(far.primaryText)) // "MG RD"
    }

    @Test
    fun `ntorq driver is one-row - an empty street still sends the phrase`() {
        val t = send(ntorqTick(short.copy(distanceMeters = 0, etaMinutes = 0, street = "")))
        assertEquals(false, t.twoRows)
        assertEquals("5A4E0000000000000000010100000000000000FF", hex(t.control))
        assertEquals("5B4F4C46543C2D204E4F570000000000000000FF", hex(t.primaryText)) // "LFT<- NOW"
        assertNull(t.secondaryText)
    }

    // ---- one-row driver ----

    @Test
    fun `one-row driver sends rows 1, the pictogram by name and the countdown phrase`() {
        val t = send(jupiterTick(short))
        assertEquals(false, t.twoRows)
        assertEquals("5A4E00FA00050000FA00010100000000000000FF", hex(t.control))
        assertEquals("5B507475726E5F6C6566740000000000000000FF00", hex(t.pictogram))  // "turn_left"
        assertEquals("5B4F4C46543C2D203235304D00000000000000FF", hex(t.primaryText))  // "LFT<- 250M"
        assertNull(t.secondaryText)
    }

    @Test
    fun `one-row driver at 1200m sends the street window and marks it`() {
        // Behaviour changed 2026-12-17: at/over 1000 m the street window
        // owns the one-row line every tick (no phrase/street alternation),
        // so a long place name scrolls each send instead of every other.
        val t = send(jupiterTick(long))
        assertEquals(false, t.twoRows)
        assertEquals(true, t.primaryIsStreet)
        assertEquals("5A4E04B0000C0004B042010100000000000000FF", hex(t.control))
        assertEquals("5B50726F756E6461626F75745F657869745F61FF00", hex(t.pictogram))
        assertEquals("5B4F4F757465722052696E6720524420535643FF", hex(t.primaryText))  // "Outer Ring RD SVC"
        assertNull(t.secondaryText)
    }

    @Test
    fun `pictogram frame is built only when the glyph changed`() {
        val t = send(jupiterTick(short, NavTickState(lastPictogramName = "turn_left")))
        assertNull(t.pictogram)
        assertEquals("turn_left", t.pictogramName)
        // Planning never marks a glyph as sent: only a successful write does.
        assertEquals("turn_left", t.state.lastPictogramName)
        assertNull(send(jupiterTick(short)).state.lastPictogramName)
    }

    @Test
    fun `an unresolved pictogram goes out as continue straight`() {
        val t = send(jupiterTick(short.copy(pictogram = null)))
        assertEquals("5A4E00FA00050000FA07010100000000000000FF", hex(t.control))
        assertEquals("continue_straight", t.pictogramName)
        assertEquals("5B50636F6E74696E75655F7374726169676874FF00", hex(t.pictogram))
        // The phrase action falls back to the title when no pictogram resolved.
        assertEquals("5B4F4C4654203235304D000000000000000000FF", hex(t.primaryText))  // "LFT 250M"
    }

    // ---- carried state ----

    @Test
    fun `a first tick records both keys and starts both windows at zero`() {
        val t = send(ntorqTick(short))
        assertEquals(
            NavTickState(
                maneuverTick = 0,
                streetTick = 0,
                lastManeuverKey = "Turn left|0",
                lastStreetKey = "MG Road|$maps",
                lastPictogramName = null,
            ),
            t.state,
        )
    }

    @Test
    fun `an unchanged instruction keeps both windows where they were`() {
        // One-row path (production Ntorq driver): the phrase rides 0x4F and
        // there is no secondary frame, whatever the carried ticks are.
        val t = send(ntorqTick(long, carried))
        assertEquals(carried, t.state)
        assertEquals("5A4E04B0000C0004B042010100000100000000FF", hex(t.control))
        assertEquals("5B4F722052696E672052442053560000000000FF", hex(t.primaryText)) // "r Ring RD SV"
        assertNull(t.secondaryText)
    }

    @Test
    fun `a new distance and eta do not restart either window`() {
        val t = send(ntorqTick(long.copy(distanceMeters = 900, etaMinutes = 9), carried))
        assertEquals(carried, t.state)
        assertEquals("5A4E0384000900038442010100000100000000FF", hex(t.control))
        assertEquals("5B4F524E44323C3E203930304D000000000000FF", hex(t.primaryText)) // "RND2<> 900M"
        assertNull(t.secondaryText)
    }

    @Test
    fun `numbers changing inside the title do not restart the maneuver window`() {
        // Providers embed the countdown in the title itself ("In 300 m
        // turn left" -> "In 280 m turn left"): the key must not see the
        // digits change, or the window resets every repost and long
        // instructions freeze at the head frame, clipped on the cluster.
        val state = carried.copy(maneuverTick = 7, lastManeuverKey = "In # m turn left|0")
        val t = send(ntorqTick(long.copy(title = "In 280 m turn left", pictogram = 0), state))
        assertEquals(state, t.state)
    }

    @Test
    fun `a changing eta suffix in the street does not restart its window`() {
        val state = carried.copy(
            streetTick = 9,
            lastStreetKey = "Beach Road - # min -|$maps",
        )
        val t = send(
            ntorqTick(long.copy(street = "Beach Road - 11 min - ETA 10:29 AM"), state),
        )
        assertEquals(state, t.state)
    }

    @Test
    fun `a new title restarts the maneuver window only`() {
        // 1200 m keeps the primary on the street window (tick 4 carried);
        // the manoeuvre reset only restarts the phrase slot counter.
        val t = send(ntorqTick(long.copy(title = "Turn right"), carried))
        assertEquals(carried.copy(maneuverTick = 0, lastManeuverKey = "Turn right|66"), t.state)
        assertEquals("5B4F722052696E672052442053560000000000FF", hex(t.primaryText))   // "r Ring RD SV"
        assertNull(t.secondaryText)
    }

    @Test
    fun `a new pictogram restarts the maneuver window only`() {
        val t = send(ntorqTick(long.copy(pictogram = 67), carried))
        assertEquals(
            carried.copy(maneuverTick = 0, lastManeuverKey = "At the roundabout, take the second exit|67"),
            t.state,
        )
        assertEquals("5A4E04B0000C0004B043010100000100000000FF", hex(t.control))
        assertEquals("5B4F722052696E672052442053560000000000FF", hex(t.primaryText))   // "r Ring RD SV"
        assertNull(t.secondaryText)
    }

    @Test
    fun `a new street restarts the street window only`() {
        val t = send(ntorqTick(long.copy(street = "Hosur Road"), carried))
        assertEquals(carried.copy(streetTick = 0, lastStreetKey = "Hosur Road|$maps"), t.state)
        assertEquals("5B4F486F737572205244000000000000000000FF", hex(t.primaryText))   // "Hosur RD"
        assertNull(t.secondaryText)
    }

    @Test
    fun `a new provider restarts the street window only`() {
        val t = send(ntorqTick(long.copy(provider = "com.waze"), carried))
        assertEquals(
            carried.copy(streetTick = 0, lastStreetKey = "Outer Ring Road - Service Road|com.waze"),
            t.state,
        )
        assertEquals("5B4F4F757465722052696E6720520000000000FF", hex(t.primaryText))   // "Outer Ring R"
        assertNull(t.secondaryText)
    }

    @Test
    fun `a trailing ETA in the street is not part of the street key`() {
        val t = send(ntorqTick(long.copy(street = "Outer Ring Road - Service Road ETA 4 min"), carried))
        assertEquals(carried, t.state)
        assertEquals("5B4F722052696E672052442053560000000000FF", hex(t.primaryText))
        assertNull(t.secondaryText)
    }

    @Test
    fun `far from the turn the primary alternates phrase and street slots`() {
        // The one free-text line carries the countdown phrase, then the
        // rolling street name, two ticks each — but only while far away.
        fun at(maneuverTick: Int, streetTick: Int) =
            send(twoRowTick(long, carried.copy(maneuverTick = maneuverTick, streetTick = streetTick)))
        assertEquals("5B4F524E44323C3E20313230304D0000000000FF", hex(at(0, 0).primaryText))
        assertEquals("5B4F524E44323C3E20313230304D0000000000FF", hex(at(1, 1).primaryText))
        assertEquals("5B4F7465722052696E67205244000000000000FF", hex(at(2, 2).primaryText)) // "ter Ring RD"
        assertEquals("5B4F524E44323C3E20313230304D0000000000FF", hex(at(4, 3).primaryText))
    }

    @Test
    fun `inside 1000m the phrase never yields its slot to the street`() {
        val near = carried.copy(maneuverTick = 2, streetTick = 2)
        val t = send(twoRowTick(long.copy(distanceMeters = 999), near))
        assertEquals("5B4F524E44323C3E203939394D000000000000FF", hex(t.primaryText)) // "RND2<> 999M"
    }

    @Test
    fun `the phrase switches to NOW inside 50 metres`() {
        val now = send(ntorqTick(short.copy(distanceMeters = 49)))
        assertEquals("5B4F4C46543C2D204E4F570000000000000000FF", hex(now.primaryText)) // "LFT<- NOW"
        val fifty = send(ntorqTick(short.copy(distanceMeters = 50)))
        assertEquals("5B4F4C46543C2D2035304D0000000000000000FF", hex(fifty.primaryText)) // "LFT<- 50M"
    }

    @Test
    fun `planning is repeatable and leaves its input state alone`() {
        val before = carried.copy()
        val a = send(ntorqTick(long.copy(title = "Turn right"), carried))
        val b = send(ntorqTick(long.copy(title = "Turn right"), carried))
        assertEquals(before, carried)
        assertEquals(a.state, b.state)
        assertEquals(hex(a.primaryText), hex(b.primaryText))
    }

    // ---- keepalive ----

    /** The keepalive carries the wall clock in [6..9] and [12..14]; blank it. */
    private fun withoutClock(b: ByteArray?): String? =
        hex(b?.copyOf()?.also { for (i in listOf(6, 7, 8, 9, 12, 13, 14)) it[i] = 0 })

    @Test
    fun `keepalive carries the find-my flag in byte 17`() {
        val dash = DashState(0, batteryBars = 4, signalBars = 3)
        assertEquals(
            "5B4A3400000200000000000000000000000000FF",
            withoutClock(keepaliveFrame(ntorq, dash, findMy = false)),
        )
        assertEquals(
            "5B4A3400000200000000000000000000000100FF",
            withoutClock(keepaliveFrame(ntorq, dash, findMy = true)),
        )
    }

    @Test
    fun `the bridge's find-my flag overrides whatever the dash state says`() {
        val on = DashState(0, findMyScooter = true)
        val off = DashState(0, findMyScooter = false)
        for (driver in listOf(ntorq, jupiter)) {
            assertEquals(0, keepaliveFrame(driver, on, findMy = false)!![17].toInt())
            assertEquals(1, keepaliveFrame(driver, off, findMy = true)!![17].toInt())
        }
    }
}
