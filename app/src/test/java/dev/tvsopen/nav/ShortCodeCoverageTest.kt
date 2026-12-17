package dev.tvsopen.nav

import dev.tvsopen.protocol.PictogramId
import dev.tvsopen.protocol.Pictograms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every pictogram the cluster knows must have a short code on the text
 * line: a truncated action token plus the arrow that points the way the
 * manoeuvre goes, fitting the 12-character row with its distance.
 *
 * The table is the rider's consolidated maneuver table (2026-12-17),
 * mapped onto the TVS pictogram ids: provider phrasings (Google / OSRM
 * `turn` modifiers / Mapbox) collapse onto the same token families the
 * cluster can draw. Splits the pictogram set cannot express — merge or
 * exit side, destination side, bare fork, lane use, depart — come from
 * the title tier (`titleDirectionCode`). Documented in
 * `docs/NAVIGATION.md`. This test fails if a pictogram is added to the
 * catalogue without a code here.
 */
class ShortCodeCoverageTest {

    private fun line(pictogram: Int, distanceMeters: Int = 500, title: String = ""): String =
        NavInstruction(
            title = title,
            street = "",
            distanceMeters = distanceMeters,
            pictogram = pictogram,
            provider = "test",
        ).countdownLine(RowChars.NTORQ_LINE_2)

    /** pictogram id -> expected line prefix (token + arrow) at 500 m. */
    private val expected: Map<Int, String> = mapOf(
        PictogramId.TURN_LEFT to "LFT<-",
        PictogramId.SHARP_LEFT to "SHL<<",
        PictogramId.SLIGHT_LEFT to "SLL<",
        PictogramId.TURN_RIGHT to "RGT->",
        PictogramId.SHARP_RIGHT to "SHR>>",
        PictogramId.SLIGHT_RIGHT to "SLR>",
        PictogramId.U_TURN to "UTN^V",
        PictogramId.U_TURN_LEGACY to "UTN^V",
        PictogramId.CONTINUE_STRAIGHT to "STR^",
        PictogramId.CONTINUE_STRAIGHT_21 to "STR^",
        PictogramId.DESTINATION to "DST",
        PictogramId.EXIT_HIGHWAY to "EXT",
        PictogramId.EXIT_HIGHWAY_34 to "EXT",
        PictogramId.ENTER_HIGHWAY to "MRG^",
        PictogramId.ENTER_HIGHWAY_35 to "MRG^",
        PictogramId.TAKE_NEXT_LEFT to "NXL<-",
        PictogramId.TAKE_NEXT_RIGHT to "NXR->",
        PictogramId.LEFT_AT_JUNCTION to "JCL<-",
        PictogramId.RIGHT_AT_JUNCTION to "JCR->",
        PictogramId.LEFT_AT_FORK to "FKL<",
        PictogramId.RIGHT_AT_FORK to "FKR>",
        PictogramId.SHARP_LEFT_AT_JUNCTION to "SHL<<",
        PictogramId.SHARP_RIGHT_AT_JUNCTION to "SHR>>",
        PictogramId.TAKE_LEFT_AT_JUNCTION to "JCL<-",
        PictogramId.TAKE_RIGHT_AT_JUNCTION to "JCR->",
        PictogramId.CONTINUE_LEFT to "CVL<-",
        PictogramId.LEFT_AFTER_RIGHT_CURVE to "CVL<-",
        PictogramId.CONTINUE_RIGHT to "CVR->",
        PictogramId.RIGHT_AFTER_LEFT_CURVE to "CVR->",
        PictogramId.TAKE_FERRY to "FRY",
        PictogramId.LEAVE_FERRY to "FEX",
        PictogramId.HEAD_NORTH to "HDN^",
        PictogramId.HEAD_NORTHEAST to "HDNE^>",
        PictogramId.HEAD_EAST to "HDE>",
        PictogramId.HEAD_SOUTHEAST to "HDSEV>",
        PictogramId.HEAD_SOUTH to "HDSV",
        PictogramId.HEAD_SOUTHWEST to "HDSW<V",
        PictogramId.HEAD_WEST to "HDW<",
        PictogramId.HEAD_NORTHWEST to "HDNW<^",
        PictogramId.ROUNDABOUT_EXIT_45 to "RND1<>",
        PictogramId.ROUNDABOUT_EXIT_90 to "RND2<>",
        PictogramId.ROUNDABOUT_EXIT_135 to "RND3<>",
        PictogramId.ROUNDABOUT_EXIT_180 to "RND<>",
        PictogramId.ROUNDABOUT_EXIT_225 to "RND5<>",
        PictogramId.ROUNDABOUT_EXIT_270 to "RND6<>",
        PictogramId.ROUNDABOUT_EXIT_315 to "RND7<>",
    )

    @Test
    fun `every catalogue pictogram has a token and a corresponding arrow`() {
        // completeness against the catalogue itself: a new id upstream
        // must be given a code here or this fails.
        assertEquals(Pictograms.ids.toSet(), expected.keys)
        for ((id, prefix) in expected) {
            val text = line(id)
            assertTrue(
                "id $id (${Pictograms.label(id)}) rendered '$text', want prefix '$prefix'",
                text.startsWith(prefix),
            )
            assertTrue("id $id line '$text' overflows the 12-char row", text.length <= RowChars.NTORQ_LINE_2)
        }
        // ...and at the widest in-phrase distance, 999 m.
        for ((id, prefix) in expected) {
            val text = line(id, distanceMeters = 999)
            assertTrue(
                "id $id at 999 m rendered '$text' over the row",
                text.length <= RowChars.NTORQ_LINE_2 && text.startsWith(prefix),
            )
        }
    }

    @Test
    fun `arrows correspond to the turn direction`() {
        // The rider's requirement: the arrow points the way the
        // manoeuvre goes — left tokens carry '<', right tokens '>'.
        for (id in listOf(
            PictogramId.TURN_LEFT, PictogramId.SHARP_LEFT, PictogramId.SLIGHT_LEFT,
            PictogramId.TAKE_NEXT_LEFT, PictogramId.LEFT_AT_JUNCTION, PictogramId.LEFT_AT_FORK,
        )) {
            assertTrue("left id $id must point left: '${line(id)}'", '<' in line(id))
        }
        for (id in listOf(
            PictogramId.TURN_RIGHT, PictogramId.SHARP_RIGHT, PictogramId.SLIGHT_RIGHT,
            PictogramId.TAKE_NEXT_RIGHT, PictogramId.RIGHT_AT_JUNCTION, PictogramId.RIGHT_AT_FORK,
        )) {
            assertTrue("right id $id must point right: '${line(id)}'", '>' in line(id))
        }
        assertTrue(line(PictogramId.CONTINUE_STRAIGHT).contains('^'))
    }

    @Test
    fun `now forms keep the arrow`() {
        assertEquals("LFT<- NOW", line(PictogramId.TURN_LEFT, distanceMeters = 10))
        assertEquals("RGT-> NOW", line(PictogramId.TURN_RIGHT, distanceMeters = 0))
        assertEquals("UTN^V NOW", line(PictogramId.U_TURN, distanceMeters = 10))
        assertEquals("DST NOW", line(PictogramId.DESTINATION, distanceMeters = 10))
        assertEquals("STR^ NOW", line(PictogramId.CONTINUE_STRAIGHT, distanceMeters = 0))
    }

    @Test
    fun `title-tier splits the pictograms cannot express`() {
        // Merge/exit/destination sides, bare fork, lane use: the title
        // words carry the side the single cluster pictogram cannot.
        assertEquals("MGL<^ 300M", line(PictogramId.CONTINUE_LEFT, 300, "Merge left"))
        assertEquals("MGR^> 300M", line(PictogramId.CONTINUE_RIGHT, 300, "Merge right"))
        assertEquals("EXL< 300M", line(PictogramId.EXIT_HIGHWAY, 300, "Take the exit on the left"))
        assertEquals("EXR> 300M", line(PictogramId.EXIT_HIGHWAY, 300, "Take the exit on the right"))
        assertEquals("EXT 300M", line(PictogramId.EXIT_HIGHWAY, 300, "Take the exit"))
        assertEquals("DSL<- 300M", line(PictogramId.DESTINATION, 300, "Destination on the left"))
        assertEquals("DSR-> 300M", line(PictogramId.DESTINATION, 300, "Destination on the right"))
        assertEquals("FRK^ 300M", line(PictogramId.LEFT_AT_FORK, 300, "At the fork, continue"))
        assertEquals("FKL< 300M", line(PictogramId.LEFT_AT_FORK, 300, "Keep left at the fork"))
        assertEquals("LNL< 300M", line(PictogramId.CONTINUE_STRAIGHT, 300, "Use the left lane"))
        assertEquals("LNC^ 300M", line(PictogramId.CONTINUE_STRAIGHT, 300, "Use the middle lane"))
        assertEquals("LNR> 300M", line(PictogramId.CONTINUE_STRAIGHT, 300, "Use the right lane"))
        assertEquals("DEP^ 300M", line(PictogramId.CONTINUE_STRAIGHT, 300, "Starting navigation"))
    }

    @Test
    fun `wording variants resolve to the same codes`() {
        // Provider wording tiers: OSM/Google variants for the slight,
        // reverse and compass manoeuvres ride the same short codes.
        assertEquals("SLF", NavShortCodes.compress("Bear left"))
        assertEquals("SRG", NavShortCodes.compress("Slide right"))
        assertEquals("UTN", NavShortCodes.compress("Make a reverse turn"))
        assertEquals("NE", NavShortCodes.compress("Head northeast"))
        assertEquals("NW", NavShortCodes.compress("Head northwest"))
    }
}
