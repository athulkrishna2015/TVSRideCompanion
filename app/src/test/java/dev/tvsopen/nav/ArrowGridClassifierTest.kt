package dev.tvsopen.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Google Maps large-icon arrow is the only turn data Maps gives us. */
class ArrowGridClassifierTest {
    private val white = 0xFFFFFFFF.toInt()

    private fun blank() = IntArray(ArrowGridClassifier.SIZE * ArrowGridClassifier.SIZE)
    private fun IntArray.dot(x: Int, y: Int) { this[y * 16 + x] = white }

    @Test
    fun `right arrow resolves to turn right`() {
        val g = blank()
        for (x in 2..10) { g.dot(x, 7); g.dot(x, 8) }
        for (x in 10..13) {
            val spread = 13 - x
            for (y in 7 - spread..8 + spread) g.dot(x, y)
        }
        assertEquals(3, ArrowGridClassifier.classify(g))
    }

    @Test
    fun `left arrow resolves to turn left`() {
        val g = blank()
        for (x in 5..13) { g.dot(x, 7); g.dot(x, 8) }
        for (x in 2..5) {
            val spread = x - 2
            for (y in 7 - spread..8 + spread) g.dot(x, y)
        }
        assertEquals(0, ArrowGridClassifier.classify(g))
    }

    @Test
    fun `up arrow resolves to straight`() {
        val g = blank()
        for (y in 8..13) { g.dot(7, y); g.dot(8, y) }
        for (y in 3..8) {
            val spread = y - 3
            for (x in 7 - spread..8 + spread) g.dot(x, y)
        }
        assertEquals(7, ArrowGridClassifier.classify(g))
    }

    @Test
    fun `black arrow on transparent ground resolves via opaque fallback`() {
        val black = 0xFF000000.toInt()
        val g = blank()
        for (x in 2..10) { g[7 * 16 + x] = black; g[8 * 16 + x] = black }
        for (x in 10..13) {
            val spread = 13 - x
            for (y in 7 - spread..8 + spread) g[y * 16 + x] = black
        }
        assertEquals(3, ArrowGridClassifier.classify(g))
    }

    @Test
    fun `up arrow with three pixel shaft still resolves straight`() {
        val g = blank()
        for (y in 8..13) for (x in 6..8) g.dot(x, y)
        for (y in 3..8) {
            val spread = y - 3
            for (x in 7 - spread..8 + spread) g.dot(x, y)
        }
        assertEquals(7, ArrowGridClassifier.classify(g))
    }

    @Test
    fun `empty icon yields no pictogram`() {
        assertNull(ArrowGridClassifier.classify(blank()))
    }

    // Live Google Maps glyphs captured 2026-12-17 on the bench (paired
    // with the on-screen banner for direction). The previous classifier
    // resolved the straight glyph to turn-left and the right-turn glyph
    // to sharp-left; both reached the cluster that way.
    private fun fromRows(rows: List<String>): IntArray {
        val g = blank()
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c -> if (c == '#') g.dot(x, y) }
        }
        return g
    }

    @Test
    fun `live straight glyph resolves straight`() {
        val glyph = listOf(
            "................",
            "................",
            ".......##.......",
            "......####......",
            ".....######.....",
            "....########....",
            "....########....",
            "....##.##.##....",
            ".......##.......",
            ".......##.......",
            ".......##.......",
            "................",
            ".......##.......",
            "................",
            ".......##.......",
            "................",
        )
        assertEquals(7, ArrowGridClassifier.classify(fromRows(glyph)))
    }

    @Test
    fun `live left glyph resolves turn left`() {
        val glyph = listOf(
            "................",
            "................",
            ".....#..........",
            "....###.........",
            "...###..........",
            "..##########....",
            ".#############..",
            "..###.......###.",
            "...###.......##.",
            "....###......##.",
            ".....#.......##.",
            ".............##.",
            ".............##.",
            ".............##.",
            "................",
            "................",
        )
        assertEquals(0, ArrowGridClassifier.classify(fromRows(glyph)))
    }

    @Test
    fun `live straight fork glyph resolves straight`() {
        val glyph = listOf(
            "................",
            "................",
            ".......##.......",
            "......####......",
            ".....######.....",
            "....########....",
            "....##.##.##....",
            ".......##.......",
            "......####......",
            "......#####.....",
            ".....##..##.....",
            "....##....##....",
            "....##....##....",
            "....##....##....",
            "................",
            "................",
        )
        assertEquals(7, ArrowGridClassifier.classify(fromRows(glyph)))
    }

    @Test
    fun `live right turn glyph resolves turn right`() {
        // Paired with a screenshot-verified right-turn banner; the
        // previous classifier called this glyph sharp-left.
        val glyph = listOf(
            "................",
            "..........#.....",
            ".........###....",
            "..........###...",
            "....##########..",
            "..#############.",
            ".###.......###..",
            ".##.......###...",
            ".##......###....",
            ".##.......#.....",
            ".##.............",
            ".##.............",
            ".##.............",
            ".##.............",
            "................",
            "................",
        )
        assertEquals(3, ArrowGridClassifier.classify(fromRows(glyph)))
    }
}
