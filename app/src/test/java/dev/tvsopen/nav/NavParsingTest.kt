// Pins the navigation-notification parsing to formats actually observed.
//
// Every case here came from a real notification on 2026-10-12 with Google Maps
// navigating. The first three are regressions: the original code returned -1 for
// the distance and 0 for the ETA on all of them, and none of that was visible
// as an error — the strip just quietly said "0 min to arrival" while Maps said
// "550 m".

package dev.tvsopen.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavParsingTest {

    /** 2026-10-12 21:00 local, so the clock cases are deterministic. */
    private val ninePm = 21 * 60

    /** 13:00 — used where the target is an afternoon clock time. */
    private val onePm = 13 * 60

    // --- The exact Google Maps notification that exposed the bug -------------

    @Test
    fun `google maps puts the distance in the title`() {
        val p = NavParsing.parse(
            title = "550 m",
            text = "Example Road",
            bigText = "",
            subText = "1:58 PM",
        )
        assertEquals("the title is the only place the distance appears", 550, p.distanceMeters)
    }

    @Test
    fun `google maps distance is not mistaken for a maneuver`() {
        val p = NavParsing.parse("550 m", "Example Road", "", "1:58 PM")
        assertEquals("", p.maneuver)
        assertEquals("Example Road", p.street)
    }

    @Test
    fun `a place name alone never resolves a pictogram from the street`() {
        // The street slot holds a road name for the Google Maps shape; a name
        // that merely contains a maneuver word is not an instruction. The
        // resolver rules keep matching these words in the maneuver slot.
        for (road in listOf("Sharp Left Road", "Left Road", "Right Avenue", "U-turn Road", "Slight Right Lane")) {
            val p = NavParsing.parse("550 m", road, "", "1:58 PM")
            assertEquals(road, p.street)
            assertNull(p.pictogram)
        }
    }

    @Test
    fun `an instruction carried in the street slot still resolves`() {
        // Providers that put the words in the text slot instead of the title.
        val sharp = NavParsing.parse("550 m", "Turn sharp left onto MG Rd", "", "")
        assertEquals(1, sharp.pictogram)
        val fork = NavParsing.parse("550 m", "Keep left at the fork", "", "")
        assertEquals(15, fork.pictogram)
    }

    @Test
    fun `a distance with no unit is not a distance`() {
        assertEquals(-1, NavParsing.extractDistance("Level 3", "Sector 21"))
    }

    @Test
    fun `a real instruction ending in a distance survives`() {
        // The trap: the regex match also ends at the last character here, so a
        // test anchored only at the end would throw the maneuver away.
        assertEquals(false, NavParsing.isDistanceOnly("turn right in 550 m"))
        assertEquals(true, NavParsing.isDistanceOnly("550 m"))
        assertEquals(true, NavParsing.isDistanceOnly(" 1.5 km "))
        assertEquals(true, NavParsing.isDistanceOnly(""))
        assertEquals(false, NavParsing.isDistanceOnly("Turn left"))
    }

    // --- Units ---------------------------------------------------------------

    @Test
    fun `units convert`() {
        assertEquals(1500, NavParsing.extractDistance("1.5 km"))
        assertEquals(1500, NavParsing.extractDistance("1,5 km"))  // comma decimal
        assertEquals(150, NavParsing.extractDistance("150m"))      // no space
        assertEquals(1609, NavParsing.extractDistance("1 mi"))
        assertEquals(304, NavParsing.extractDistance("1000 ft"))   // 304.8 truncated
        assertEquals(0, NavParsing.extractDistance("0 m"))         // Maps' first step
    }

    @Test
    fun `no distance anywhere yields the sentinel`() {
        assertEquals(-1, NavParsing.extractDistance("", "", "Heading north"))
    }

    @Test
    fun `minutes are not miles`() {
        // Observed live: Google Maps arrival text is "Drive 1 min (450 m) to
        // Exampletown", and longest-first alternation matched the "mi" in "min",
        // decoding every arrival as a 1609 m turn. The real distance sits later
        // in the same string and must be the one found.
        assertEquals(450, NavParsing.extractDistance("Drive 1 min (450 m) to Exampletown"))
        assertEquals(850, NavParsing.extractDistance("Drive 3 min (850 m) to Exampletown"))
        assertEquals(-1, NavParsing.extractDistance("1 min"))
        // A genuine mile still converts — the lookahead only rejects a unit
        // glued to more letters.
        assertEquals(1609, NavParsing.extractDistance("1 mi"))
        assertEquals(1609, NavParsing.extractDistance("in 1 mi"))
    }

    @Test
    fun `google maps arrival shape parses end to end`() {
        // Recorded from a live notification, 2026-10-14. The distance is the
        // parenthesised metres in the text, not the trip total in the sub-text
        // and not a mile read out of "min".
        val parsed = NavParsing.parse(
            title = "Arrive at 11:41 AM",
            text = "Drive 1 min (450 m) to Exampletown",
            bigText = "",
            subText = "1 hr 8 min · 38 km · 9:16 PM ETA",
        )
        assertEquals(450, parsed.distanceMeters)
        assertEquals("trip total rides in the sub-text metrics", 38000, parsed.remainingMeters)
        assertEquals(68, parsed.etaMinutes)
        assertEquals("Arrive at 11:41 AM", parsed.maneuver)
    }

    // --- Total remaining -----------------------------------------------------

    @Test
    fun `google maps sub text trip metrics carry total remaining`() {
        // Live shape 2026-12-17: turn distance in the title, trip total in
        // the sub-text metrics. The two must not be conflated — conflating
        // them is how the cluster showed a frozen total from an old route.
        val p = NavParsing.parse(
            title = "2.5 km",
            text = "Example Road",
            bigText = "",
            subText = "9 min · 4.8 km · 12:40 PM ETA",
            nowMinutes = 12 * 60 + 30,
        )
        assertEquals(2500, p.distanceMeters)
        assertEquals(4800, p.remainingMeters)
        assertEquals(9, p.etaMinutes)
    }

    @Test
    fun `captured arrival metrics parse with no turn distance anywhere`() {
        // Verbatim field values from a live notification, 2026-12-17 (place
        // names omitted; only the metrics string is pinned).
        val p = NavParsing.parse(
            title = "",
            text = "",
            bigText = "",
            subText = "0 min · 20 m · 12:44 PM ETA",
            nowMinutes = 12 * 60 + 44,
        )
        assertEquals(20, p.distanceMeters)
        assertEquals(20, p.remainingMeters)
        assertEquals(0, p.etaMinutes)
    }

    @Test
    fun `provider that never states a total leaves remaining zero`() {
        // The 2026-10-12 shape: sub-text is a bare arrival clock. Remaining
        // stays 0 and the frame builder falls back to the turn distance.
        val p = NavParsing.parse("550 m", "Example Road", "", "1:58 PM", onePm)
        assertEquals(550, p.distanceMeters)
        assertEquals(0, p.remainingMeters)
    }

    @Test
    fun `tvs trip metrics in text carry total remaining`() {
        val p = NavParsing.parse(
            title = "Turn left onto Hill View Road",
            text = "2.32 km • 3 min • 11:40 AM ETA",
            bigText = "",
            subText = "",
            nowMinutes = 11 * 60 + 37,
        )
        assertEquals(2320, p.remainingMeters)
    }

    // --- ETA -----------------------------------------------------------------

    @Test
    fun `google maps reports arrival as a clock time`() {
        // Baseline 13:00, because "1:58 PM" means 13:58 — against a 21:00
        // baseline the next 1:58 PM is tomorrow and the answer is 1018, which is
        // correct and is why the baseline has to be stated rather than assumed.
        val p = NavParsing.parse("550 m", "Example Road", "", "1:58 PM", onePm)
        assertEquals("1:58 PM from 13:00", 58, p.etaMinutes)
    }

    @Test
    fun `clock eta handles midnight rollover`() {
        // All against 21:00, so every value below is unambiguous:
        assertEquals("23:30 tonight", 150, NavParsing.minutesUntilClock("11:30 PM", ninePm))
        assertEquals("21:10 tonight", 10, NavParsing.minutesUntilClock("9:10 PM", ninePm))
        assertEquals("09:20 tomorrow, not tonight", 740, NavParsing.minutesUntilClock("9:20 am", ninePm))
        assertEquals("00:10 tomorrow", 190, NavParsing.minutesUntilClock("12:10 am", ninePm))
    }

    @Test
    fun `clock eta rejects things that are not clock times`() {
        assertEquals(-1, NavParsing.minutesUntilClock("550 m", ninePm))
        assertEquals(-1, NavParsing.minutesUntilClock("Example Road", ninePm))
        assertEquals(-1, NavParsing.minutesUntilClock("25:00 PM", ninePm))
        assertEquals(-1, NavParsing.minutesUntilClock("", ninePm))
    }

    @Test
    fun `a multi-unit duration is summed, not truncated`() {
        // Observed verbatim from Google Maps. `find` reported 6 h and threw
        // away the 22 min, so every long trip under-reported by 22 minutes.
        assertEquals(382, NavParsing.extractEtaMinutes("6 hr 22 min · 302 km · 4:16 AM ETA"))
        assertEquals(22, NavParsing.extractEtaMinutes("22 min"))
        assertEquals(95, NavParsing.extractEtaMinutes("1 hr 35 min"))
        assertEquals("minutes are not hours", 55, NavParsing.extractEtaMinutes("55 minutes"))
    }

    @Test
    fun `a duration beats a clock time in the same notification`() {
        // "25 min" must not be reinterpreted as half past one.
        assertEquals(25, NavParsing.extractEtaMinutes("25 min", "1:25 PM"))
        assertEquals(120, NavParsing.extractEtaMinutes("2 hr"))
    }

    @Test
    fun `missing eta is zero not negative`() {
        assertEquals(0, NavParsing.extractEtaMinutes("", "Example Road"))
    }

    // --- Shape tolerance -----------------------------------------------------

    @Test
    fun `big text stands in for empty text`() {
        val p = NavParsing.parse("550 m", "", "Example Road", "1:58 PM", onePm)
        assertEquals("Example Road", p.street)
        assertEquals(550, p.distanceMeters)
    }

    @Test
    fun `transitional 'Starting navigation' still parses without inventing data`() {
        // Observed as the very first notification. No distance, no ETA: the
        // result must be the sentinels, not zeros dressed up as real readings.
        val p = NavParsing.parse("Starting navigation…", "", "", "", ninePm)
        assertEquals(-1, p.distanceMeters)
        assertEquals(0, p.etaMinutes)
        assertTrue(p.maneuver.isNotEmpty())
    }

    @Test
    fun `a thousands separator is not a decimal comma`() {
        // "1,000 m" is 1000 m, not 1 m. A European decimal comma still works.
        assertEquals(1000, NavParsing.extractDistance("1,000 m"))
        assertEquals(2300, NavParsing.extractDistance("2,3 km"))
        assertEquals(1500, NavParsing.extractDistance("1.5 km"))
    }

    @Test
    fun `arrival clock does not require a fabricated zero minute duration`() {
        val p = NavParsing.parse("Arrive", "Example Road", "", "9:00 PM", ninePm)
        assertEquals(0, p.etaMinutes)
    }

    @Test
    fun `progress style distance is used only when no unit text exists`() {
        assertEquals(700, NavParsing.distanceFromProgress(300, 1000))
        assertEquals(0, NavParsing.distanceFromProgress(1200, 1000))
        assertEquals(-1, NavParsing.distanceFromProgress(-1, 1000))
        assertEquals(-1, NavParsing.distanceFromProgress(300, -1))
        val p = NavParsing.parse(
            "", "Example Road", "", "", ninePm,
            progress = 300, progressMax = 1000,
        )
        assertEquals(700, p.distanceMeters)
    }

    @Test
    fun `tvs trip metrics in text are not taken as the street`() {
        // TVS puts the street inside the title and trip metrics in text.
        // Taking the metrics as the street garbled line 2 and reset its
        // rolling tick on every repost.
        val p = NavParsing.parse(
            title = "Turn left onto Hill View Road",
            text = "2.32 km • 3 min • 11:40 AM ETA",
            bigText = "",
            subText = "",
            nowMinutes = 11 * 60 + 37,
        )
        assertEquals("Turn left onto Hill View Road", p.maneuver)
        assertEquals("", p.street)
        assertEquals(0, p.pictogram)
        val instruction = NavInstruction(
            title = p.maneuver, street = p.street,
            distanceMeters = p.distanceMeters, etaMinutes = p.etaMinutes,
            pictogram = p.pictogram, provider = "com.tvsm.connect",
        )
        // The street field is empty for this provider shape, so the place
        // line is blank rather than carrying the garbled metrics head; the
        // countdown phrase carries the instruction on the text line.
        val line2 = instruction.streetLine()
        assertTrue("line 2 must be blank without a street, was: $line2", line2.isEmpty())
        assertEquals("LFT<- 2320M", instruction.countdownLine(maxChars = RowChars.NTORQ_LINE_2))
    }

    @Test
    fun `clock eta accepts trailing ETA word and 24 hour clocks`() {
        assertEquals(196, NavParsing.minutesUntilClock("4:16 PM ETA", 13 * 60))
        assertEquals(150, NavParsing.minutesUntilClock("23:30", 21 * 60))
        assertEquals(30, NavParsing.minutesUntilClock("9:30 PM", ninePm))
    }
}
