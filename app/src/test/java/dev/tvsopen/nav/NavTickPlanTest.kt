package dev.tvsopen.nav

import dev.tvsopen.protocol.DashState
import dev.tvsopen.protocol.JupiterDriver
import dev.tvsopen.protocol.NtorqDriver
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
        showingMetrics: Boolean = false,
    ) =
        planNavTick(step, state, showingMetrics, ntorq, RowChars.NTORQ_LINE_2, RowChars.NTORQ_LINE_2)

    private fun jupiterTick(
        step: NavInstruction?,
        state: NavTickState = NavTickState(),
        showingMetrics: Boolean = false,
    ) =
        planNavTick(step, state, showingMetrics, jupiter, RowChars.JUPITER, RowChars.JUPITER)

    private fun send(t: NavTick): NavTick.Send = t as NavTick.Send

    // ---- nothing to send ----

    @Test
    fun `no instruction is idle`() {
        assertSame(NavTick.Idle, ntorqTick(null))
        assertSame(NavTick.Idle, jupiterTick(null, carried, showingMetrics = true))
    }

    @Test
    fun `an instruction with no distance waits instead of inventing 0m`() {
        assertSame(NavTick.AwaitingDistance, ntorqTick(short.copy(distanceMeters = -1)))
        assertSame(NavTick.AwaitingDistance, jupiterTick(short.copy(distanceMeters = -1)))
    }

    @Test
    fun `a zero distance is a real distance`() {
        val t = send(ntorqTick(short.copy(distanceMeters = 0)))
        assertEquals("5A4E0000000500000000020100000000000000FF", hex(t.control))
    }

    // ---- two-row driver ----

    @Test
    fun `two-row driver sends rows 2, the countdown phrase on 4F and the street on 50`() {
        val t = send(ntorqTick(short))
        assertEquals(true, t.twoRows)
        assertEquals("5A4E00FA00050000FA00020100000000000000FF", hex(t.control))
        assertEquals("5B4F494E203235304D204C4654000000000000FF", hex(t.primaryText))   // "IN 250M LFT"
        assertEquals("5B504D47205244000000000000000000000000FF", hex(t.secondaryText)) // "MG RD"
        // The Ntorq has no pictogram-by-name channel; the id rides in the control frame.
        assertNull(t.pictogram)
        assertEquals("turn_left", t.pictogramName)
    }

    @Test
    fun `two-row driver ignores the one-row swap flag`() {
        val a = send(ntorqTick(short, showingMetrics = false))
        val b = send(ntorqTick(short, showingMetrics = true))
        assertEquals(hex(a.control), hex(b.control))
        assertEquals(hex(a.primaryText), hex(b.primaryText))
        assertEquals(hex(a.secondaryText), hex(b.secondaryText))
    }

    @Test
    fun `two-row driver with an empty second line falls back to one row`() {
        val t = send(ntorqTick(short.copy(distanceMeters = 0, etaMinutes = 0, street = "")))
        assertEquals(false, t.twoRows)
        assertEquals("5A4E0000000000000000010100000000000000FF", hex(t.control))
        assertEquals("5B4F4C4654204E4F5700000000000000000000FF", hex(t.primaryText)) // "LFT NOW"
        assertNull(t.secondaryText)
    }

    // ---- one-row driver ----

    @Test
    fun `one-row driver sends rows 1, the pictogram by name and the countdown phrase`() {
        val t = send(jupiterTick(short))
        assertEquals(false, t.twoRows)
        assertEquals("5A4E00FA00050000FA00010100000000000000FF", hex(t.control))
        assertEquals("5B507475726E5F6C6566740000000000000000FF00", hex(t.pictogram))  // "turn_left"
        assertEquals("5B4F494E203235304D204C4654000000000000FF", hex(t.primaryText))  // "IN 250M LFT"
        assertNull(t.secondaryText)
    }

    @Test
    fun `one-row driver swaps the text line to the street name`() {
        val t = send(jupiterTick(short, showingMetrics = true))
        assertEquals(false, t.twoRows)
        // Same control and pictogram as the phrase turn; only the text differs.
        assertEquals("5A4E00FA00050000FA00010100000000000000FF", hex(t.control))
        assertEquals("5B507475726E5F6C6566740000000000000000FF00", hex(t.pictogram))
        assertEquals("5B4F4D47205244000000000000000000000000FF", hex(t.primaryText))  // "MG RD"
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
        assertEquals("5B4F494E203235304D204C4654000000000000FF", hex(t.primaryText))  // "IN 250M LFT"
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
        // carried.maneuverTick = 3 is a street slot (far from the turn), so
        // the primary shows the street window alongside the secondary.
        val t = send(ntorqTick(long, carried))
        assertEquals(carried, t.state)
        assertEquals("5A4E04B0000C0004B042020100000000000000FF", hex(t.control))
        assertEquals("5B4F722052696E672052442053560000000000FF", hex(t.primaryText))   // "r Ring RD SV"
        assertEquals("5B50722052696E672052442053560000000000FF", hex(t.secondaryText)) // "r Ring RD SV"
    }

    @Test
    fun `a new distance and eta do not restart either window`() {
        val t = send(ntorqTick(long.copy(distanceMeters = 900, etaMinutes = 9), carried))
        assertEquals(carried, t.state)
        assertEquals("5A4E0384000900038442020100000000000000FF", hex(t.control))
        assertEquals("5B4F722052696E672052442053560000000000FF", hex(t.primaryText))
        assertEquals("5B50722052696E672052442053560000000000FF", hex(t.secondaryText))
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
        // Tick reset to 0 puts the primary back on the phrase slot; the
        // action still comes from the pictogram (66 = roundabout exit 2).
        val t = send(ntorqTick(long.copy(title = "Turn right"), carried))
        assertEquals(carried.copy(maneuverTick = 0, lastManeuverKey = "Turn right|66"), t.state)
        assertEquals("5B4F494E20312E324B20524E44320000000000FF", hex(t.primaryText))   // "IN 1.2K RND2"
        assertEquals("5B50722052696E672052442053560000000000FF", hex(t.secondaryText))
    }

    @Test
    fun `a new pictogram restarts the maneuver window only`() {
        val t = send(ntorqTick(long.copy(pictogram = 67), carried))
        assertEquals(
            carried.copy(maneuverTick = 0, lastManeuverKey = "At the roundabout, take the second exit|67"),
            t.state,
        )
        assertEquals("5A4E04B0000C0004B043020100000000000000FF", hex(t.control))
        assertEquals("5B4F494E20312E324B20524E44330000000000FF", hex(t.primaryText))   // "IN 1.2K RND3"
        assertEquals("5B50722052696E672052442053560000000000FF", hex(t.secondaryText))
    }

    @Test
    fun `a new street restarts the street window only`() {
        val t = send(ntorqTick(long.copy(street = "Hosur Road"), carried))
        assertEquals(carried.copy(streetTick = 0, lastStreetKey = "Hosur Road|$maps"), t.state)
        // maneuverTick still 3: a street slot, now showing the new name.
        assertEquals("5B4F486F737572205244000000000000000000FF", hex(t.primaryText))   // "Hosur RD"
        assertEquals("5B50486F737572205244000000000000000000FF", hex(t.secondaryText)) // "Hosur RD"
    }

    @Test
    fun `a new provider restarts the street window only`() {
        val t = send(ntorqTick(long.copy(provider = "com.waze"), carried))
        assertEquals(
            carried.copy(streetTick = 0, lastStreetKey = "Outer Ring Road - Service Road|com.waze"),
            t.state,
        )
        assertEquals("5B4F4F757465722052696E6720520000000000FF", hex(t.primaryText))   // "Outer Ring R"
        assertEquals("5B504F757465722052696E6720520000000000FF", hex(t.secondaryText)) // "Outer Ring R"
    }

    @Test
    fun `a trailing ETA in the street is not part of the street key`() {
        val t = send(ntorqTick(long.copy(street = "Outer Ring Road - Service Road ETA 4 min"), carried))
        assertEquals(carried, t.state)
        assertEquals("5B4F722052696E672052442053560000000000FF", hex(t.primaryText))
        assertEquals("5B50722052696E672052442053560000000000FF", hex(t.secondaryText))
    }

    @Test
    fun `far from the turn the primary alternates phrase and street slots`() {
        // The one free-text line carries the countdown phrase, then the
        // rolling street name, two ticks each — but only while far away.
        fun at(maneuverTick: Int, streetTick: Int) =
            send(ntorqTick(long, carried.copy(maneuverTick = maneuverTick, streetTick = streetTick)))
        assertEquals("5B4F494E20312E324B20524E44320000000000FF", hex(at(0, 0).primaryText))
        assertEquals("5B4F494E20312E324B20524E44320000000000FF", hex(at(1, 1).primaryText))
        assertEquals("5B4F7465722052696E67205244000000000000FF", hex(at(2, 2).primaryText)) // "ter Ring RD"
        assertEquals("5B4F494E20312E324B20524E44320000000000FF", hex(at(4, 3).primaryText))
    }

    @Test
    fun `at or inside 300m the phrase never yields its slot to the street`() {
        val near = carried.copy(maneuverTick = 2, streetTick = 2)
        val t = send(ntorqTick(long.copy(distanceMeters = 300), near))
        assertEquals("5B4F494E203330304D20524E44320000000000FF", hex(t.primaryText)) // "IN 300M RND2"
    }

    @Test
    fun `the phrase switches to NOW inside 50 metres`() {
        val now = send(ntorqTick(short.copy(distanceMeters = 49)))
        assertEquals("5B4F4C4654204E4F5700000000000000000000FF", hex(now.primaryText)) // "LFT NOW"
        val fifty = send(ntorqTick(short.copy(distanceMeters = 50)))
        assertEquals("5B4F494E2035304D204C465400000000000000FF", hex(fifty.primaryText)) // "IN 50M LFT"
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
