package dev.tvsopen.nav

import dev.tvsopen.protocol.PictogramId
import dev.tvsopen.protocol.Pictograms

/**
 * Turn a Google Maps notification's large-icon bitmap into a cluster pictogram.
 *
 * Google Maps does not put a turn instruction in readable notification text —
 * it draws a direction arrow into the notification's large icon instead. That
 * arrow is available to a `NotificationListenerService` through
 * `Notification.getLargeIcon()`, unlike the deprecated `EXTRA_LARGE_ICON`
 * extra, which Maps does not set.
 *
 * The classifier works on a small, normalised ARGB grid produced by
 * [NavIconReader], with no Android types here so it can be unit-tested.
 * A drawn arrow is wide at its base and narrow at its tip, so the narrow end
 * of its bounding box is the direction of travel.
 */
internal object ArrowGridClassifier {
    const val SIZE = 16

    /** Longest run of thin (shaft) cells along one axis. */
    private fun longestThinRun(counts: IntArray, from: Int, to: Int): Int {
        var best = 0
        var run = 0
        for (i in from..to) {
            if (counts[i] in 1..3) {
                run++
                if (run > best) best = run
            } else {
                run = 0
            }
        }
        return best
    }

    fun classify(argb: IntArray, size: Int = SIZE): Int? {
        if (argb.size < size * size) return null
        val points = ArrayList<Pair<Int, Int>>(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val p = argb[y * size + x]
                val a = p ushr 24
                if (a < 48) continue
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                // White/light pixels are the arrow drawn over a coloured disc.
                // Use them when present, otherwise every opaque pixel.
                if (r > 170 && g > 170 && b > 170) points.add(x to y)
            }
        }
        // Fall back to every opaque pixel when there is no near-white arrow
        // (dark or coloured glyph). The size check must come after this
        // selection, not before: the previous order returned null here and
        // made the fallback unreachable.
        val opaque = ArrayList<Pair<Int, Int>>(size * size)
        if (points.size < 6) {
            for (y in 0 until size) {
                for (x in 0 until size) if ((argb[y * size + x] ushr 24) >= 48) opaque.add(x to y)
            }
        }
        val pts = if (points.size >= 6) points else opaque
        if (pts.size < 6) return null

        val minX = pts.minOf { it.first }
        val maxX = pts.maxOf { it.first }
        val minY = pts.minOf { it.second }
        val maxY = pts.maxOf { it.second }
        val colCount = IntArray(size)
        val rowCount = IntArray(size)
        pts.forEach { (x, y) -> colCount[x]++; rowCount[y]++ }

        // Orientation: the shaft is the long thin run; a tie goes to the
        // bounding box's long axis. Curved glyphs carry shaft segments on
        // both axes, so this only picks the axis the thirds cut along.
        val colRun = longestThinRun(colCount, minX, maxX)
        val rowRun = longestThinRun(rowCount, minY, maxY)
        val vertical = rowRun > colRun ||
            (rowRun == colRun && (maxY - minY) >= (maxX - minX))
        // The head end is the denser outer third: the arrowhead triangle
        // plus the segment feeding it outweighs a plain shaft third. The
        // previous widest-row/column logic misread curved glyphs (their
        // widest row is the bend, not the head base) and tied straight
        // arrows into the horizontal branch — both reached the cluster
        // live on 2026-12-17 (a straight glyph rendering as turn-left, a
        // right turn as sharp-left). Direction is then tail-third
        // centroid to head-third centroid, as an angle from ahead (up).
        val (head, tail) = if (vertical) {
            val top = pts.filter { it.second * 3 <= minY * 2 + maxY }
            val bottom = pts.filter { it.second * 3 >= maxY * 2 + minY }
            if (top.size >= bottom.size) top to bottom else bottom to top
        } else {
            val left = pts.filter { it.first * 3 <= minX * 2 + maxX }
            val right = pts.filter { it.first * 3 >= maxX * 2 + minX }
            if (right.size >= left.size) right to left else left to right
        }
        if (head.isEmpty() || tail.isEmpty()) return Pictograms.STRAIGHT
        val dx = (head.sumOf { it.first }.toDouble() / head.size) -
            (tail.sumOf { it.first }.toDouble() / tail.size)
        val dy = (head.sumOf { it.second }.toDouble() / head.size) -
            (tail.sumOf { it.second }.toDouble() / tail.size)
        val angleDeg = kotlin.math.atan2(dx, -dy) / kotlin.math.PI * HALF_TURN_DEG
        val magnitude = kotlin.math.abs(angleDeg)
        return when {
            magnitude <= STRAIGHT_MAX_DEG -> Pictograms.STRAIGHT
            magnitude <= SLIGHT_MAX_DEG ->
                if (angleDeg > 0) PictogramId.SLIGHT_RIGHT else PictogramId.SLIGHT_LEFT
            magnitude <= TURN_MAX_DEG ->
                if (angleDeg > 0) PictogramId.TURN_RIGHT else PictogramId.TURN_LEFT
            magnitude <= SHARP_MAX_DEG ->
                if (angleDeg > 0) PictogramId.SHARP_RIGHT else PictogramId.SHARP_LEFT
            else -> PictogramId.U_TURN
        }
    }

    private const val HALF_TURN_DEG = 180.0
    private const val STRAIGHT_MAX_DEG = 25.0
    private const val SLIGHT_MAX_DEG = 65.0
    private const val TURN_MAX_DEG = 115.0
    private const val SHARP_MAX_DEG = 160.0
}
