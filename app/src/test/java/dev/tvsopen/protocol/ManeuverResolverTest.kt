package dev.tvsopen.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class ManeuverResolverTest {

    @Test
    fun `specific roundabout exits beat generic roundabout`() {
        assertEquals(65, ManeuverResolver.fromText("Roundabout, first exit"))
        assertEquals(66, ManeuverResolver.fromText("Roundabout, second exit"))
    }

    @Test
    fun `compass and merge instructions resolve to useful symbols`() {
        assertEquals(56, ManeuverResolver.fromText("Head west"))
        assertEquals(22, ManeuverResolver.fromText("Merge left"))
        assertEquals(24, ManeuverResolver.fromText("Merge right"))
        assertEquals(Pictograms.STRAIGHT, ManeuverResolver.fromText("Continue straight"))
    }

    @Test
    fun `exit-first phrasing keeps its ordinal`() {
        // Regression: the first-exit rule's bare "exit ... roundabout"
        // alternative matched every ordinal and returned 65.
        assertEquals(66, ManeuverResolver.fromText("Take the second exit at the roundabout"))
        assertEquals(67, ManeuverResolver.fromText("Take the third exit at the roundabout"))
        assertEquals(65, ManeuverResolver.fromText("Take the first exit at the roundabout"))
    }

    @Test
    fun `destination and exit beat generic left and right`() {
        assertEquals(8, ManeuverResolver.fromText("Destination is on the left"))
        assertEquals(9, ManeuverResolver.fromText("Take the exit on the left"))
        assertEquals(15, ManeuverResolver.fromText("At the fork, keep left"))
        assertEquals(16, ManeuverResolver.fromText("At the fork, keep right"))
    }

    @Test
    fun `unknown pictogram id labels as straight, not left`() {
        assertEquals("continue_straight", Pictograms.label(999))
        assertEquals("continue_straight", Pictograms.label(82))
        assertEquals("turn_left", Pictograms.label(0))
    }

    @Test
    fun `roundabout exits four through seven resolve to their ids`() {
        assertEquals(68, ManeuverResolver.fromText("At the roundabout, take the fourth exit"))
        assertEquals(69, ManeuverResolver.fromText("At the roundabout, take the fifth exit"))
        assertEquals(70, ManeuverResolver.fromText("At the roundabout, take the sixth exit"))
        assertEquals(71, ManeuverResolver.fromText("At the roundabout, take the seventh exit"))
    }
}
