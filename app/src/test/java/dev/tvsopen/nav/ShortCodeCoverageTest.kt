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
 * Coverage was audited 2026-12-17 (rider request: short codes and arrows
 * for all directions) against [Pictograms.ALL] and the OSM turn values
 * (`left`, `slight_left`, `sharp_left`, `through`, `right`,
 * `slight_right`, `sharp_right`, `reverse`, `merge_to_left/right`,
 * `slide_left/right` — wiki.openstreetmap.org/wiki/Key:turn). Compass
 * bearings and ferries previously fell through to title parsing and
 * could render as "GO"/"STAY". This test fails if a pictogram is added
 * to the catalogue without a token here.
 */
class ShortCodeCoverageTest {

    private fun line(pictogram: Int, distanceMeters: Int = 500): String =
        NavInstruction(
            title = "",
            street = "",
            distanceMeters = distanceMeters,
            pictogram = pictogram,
            provider = "test",
        ).countdownLine(RowChars.NTORQ_LINE_2)

    /** pictogram id -> expected line prefix (token + arrow) at 500 m. */
    private val expected: Map<Int, String> = mapOf(
        PictogramId.TURN_LEFT to "LFT<-",
        PictogramId.SHARP_LEFT to "SHL<<",
        PictogramId.SLIGHT_LEFT to "SLG<",
        PictogramId.TURN_RIGHT to "RGT->",
        PictogramId.SHARP_RIGHT to "SHR>>",
        PictogramId.SLIGHT_RIGHT to "SRG>",
        PictogramId.U_TURN to "UTN",
        PictogramId.U_TURN_LEGACY to "UTN",
        PictogramId.CONTINUE_STRAIGHT to "STAY^",
        PictogramId.CONTINUE_STRAIGHT_21 to "STAY^",
        PictogramId.DESTINATION to "DEST",
        PictogramId.EXIT_HIGHWAY to "EXT",
        PictogramId.EXIT_HIGHWAY_34 to "EXT",
        PictogramId.ENTER_HIGHWAY to "MRG^",
        PictogramId.ENTER_HIGHWAY_35 to "MRG^",
        PictogramId.TAKE_NEXT_LEFT to "LFT<-",
        PictogramId.TAKE_NEXT_RIGHT to "RGT->",
        PictogramId.LEFT_AT_JUNCTION to "LFT<-",
        PictogramId.RIGHT_AT_JUNCTION to "RGT->",
        PictogramId.LEFT_AT_FORK to "LFT<-",
        PictogramId.RIGHT_AT_FORK to "RGT->",
        PictogramId.SHARP_LEFT_AT_JUNCTION to "SHL<<",
        PictogramId.SHARP_RIGHT_AT_JUNCTION to "SHR>>",
        PictogramId.TAKE_LEFT_AT_JUNCTION to "LFT<-",
        PictogramId.TAKE_RIGHT_AT_JUNCTION to "RGT->",
        PictogramId.CONTINUE_LEFT to "SLG<",
        PictogramId.LEFT_AFTER_RIGHT_CURVE to "LFT<-",
        PictogramId.CONTINUE_RIGHT to "SRG>",
        PictogramId.RIGHT_AFTER_LEFT_CURVE to "RGT->",
        PictogramId.TAKE_FERRY to "FRY",
        PictogramId.LEAVE_FERRY to "FRY",
        PictogramId.HEAD_NORTH to "N^",
        PictogramId.HEAD_NORTHEAST to "NE^>",
        PictogramId.HEAD_EAST to "E>>",
        PictogramId.HEAD_SOUTHEAST to "SEv>",
        PictogramId.HEAD_SOUTH to "Svv",
        PictogramId.HEAD_SOUTHWEST to "SWv<",
        PictogramId.HEAD_WEST to "W<<",
        PictogramId.HEAD_NORTHWEST to "NW^<",
        PictogramId.ROUNDABOUT_EXIT_45 to "RND1O",
        PictogramId.ROUNDABOUT_EXIT_90 to "RND2O",
        PictogramId.ROUNDABOUT_EXIT_135 to "RND3O",
        PictogramId.ROUNDABOUT_EXIT_180 to "RNDO",
        PictogramId.ROUNDABOUT_EXIT_225 to "RND5O",
        PictogramId.ROUNDABOUT_EXIT_270 to "RND6O",
        PictogramId.ROUNDABOUT_EXIT_315 to "RND7O",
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
        assertEquals("UTN NOW", line(PictogramId.U_TURN, distanceMeters = 10))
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
