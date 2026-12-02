package dev.tvsopen.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Google Maps large-icon arrow is the only turn data Maps gives us. */
class ArrowGridClassifierTest {
    private val white = -1 // 0xFFFFFFFF

    @Test
    fun `right arrow resolves to turn right`() {
        val g = IntArray(256)
        for (x in 2..10) { g[7 * 16 + x] = white; g[8 * 16 + x] = white }
        for (x in 11..13) {
            val spread = x - 10
            for (y in 7 - spread..8 + spread) g[y * 16 + x] = white
        }
        assertEquals(3, ArrowGridClassifier.classify(g))
    }

    @Test
    fun `left arrow resolves to turn left`() {
        val g = IntArray(256)
        for (x in 5..13) { g[7 * 16 + x] = white; g[8 * 16 + x] = white }
        for (x in 2..4) {
            val spread = 5 - x
            for (y in 7 - spread..8 + spread) g[y * 16 + x] = white
        }
        assertEquals(0, ArrowGridClassifier.classify(g))
    }

    @Test
    fun `up arrow resolves to straight`() {
        val g = IntArray(256)
        for (y in 8..13) { g[y * 16 + 7] = white; g[y * 16 + 8] = white }
        for (y in 3..7) {
            val spread = 8 - y
            for (x in 7 - spread..8 + spread) g[y * 16 + x] = white
        }
        assertEquals(7, ArrowGridClassifier.classify(g))
    }

    @Test
    fun `diagonal up-right arrow resolves to slight right`() {
        val g = IntArray(256)
        for (i in 0..8) {
            val x = 3 + i
            val y = 12 - i
            g[y * 16 + x] = white
            g[y * 16 + x + 1] = white
        }
        assertEquals(5, ArrowGridClassifier.classify(g))
    }

    @Test
    fun `empty icon yields no pictogram`() {
        assertNull(ArrowGridClassifier.classify(IntArray(256)))
    }
}
