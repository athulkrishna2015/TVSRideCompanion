package dev.tvsopen.nav

import dev.tvsopen.protocol.Pictograms

/**
 * Turn a Google Maps notification's large-icon bitmap into a cluster pictogram.
 *
 * Google Maps does not put a turn instruction in readable notification text —
 * it draws a direction arrow into the notification's large icon instead. The
 * arrow is the same route data the rider sees on the phone, and it is available
 * to a `NotificationListenerService` via `Notification.getLargeIcon()` (unlike
 * the deprecated `EXTRA_LARGE_ICON`, which Maps does not set).
 *
 * The classifier works on a small, normalised grid of ARGB pixels produced by
 * [NavIconReader], with no Android types here so it can be unit-tested.
 */
internal object ArrowGridClassifier {
    const val SIZE = 16

    // Official cluster ids from Pictograms.ALL.
    private const val TURN_LEFT = 0
    private const val SHARP_LEFT = 1
    private const val SLIGHT_LEFT = 2
    private const val TURN_RIGHT = 3
    private const val SHARP_RIGHT = 4
    private const val SLIGHT_RIGHT = 5

    /** Return a cluster pictogram id, or null when the icon has no usable arrow. */
    fun classify(argb: IntArray, size: Int = SIZE): Int? {
        if (argb.size < size * size) return null
        // White/light pixels are the arrow itself; Google draws it over a
        // coloured disc. Fall back to every opaque pixel if there is no white.
        var white = ArrayList<Pair<Int, Int>>(size * size)
        var opaque = ArrayList<Pair<Int, Int>>(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val p = argb[y * size + x]
                val a = p ushr 24
                if (a < 48) continue
                val pt = x to y
                opaque.add(pt)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                if (r > 170 && g > 170 && b > 170) white.add(pt)
            }
        }
        val pts = if (white.size >= 6) white else opaque
        if (pts.size < 6) return null

        val cx = pts.sumOf { it.first }.toDouble() / pts.size
        val cy = pts.sumOf { it.second }.toDouble() / pts.size
        // Average the far edge, not a single pixel: an arrowhead is symmetric,
        // so one corner of an up-arrow would otherwise look like a diagonal.
        val dists = pts.map { (x, y) ->
            val ddx = x - cx
            val ddy = y - cy
            ddx * ddx + ddy * ddy
        }
        val cutoff = dists.sorted()[dists.size * 3 / 4].coerceAtLeast(1.0)
        val far = pts.filterIndexed { i, _ -> dists[i] >= cutoff }
        val tipX = far.sumOf { it.first }.toDouble() / far.size
        val tipY = far.sumOf { it.second }.toDouble() / far.size
        val dx = tipX - cx
        val dy = tipY - cy
        if (dx * dx + dy * dy < 2.0) return Pictograms.STRAIGHT

        // Bitmap y grows downward, so a negative dy is an upward arrow.
        return when {
            dx > 0 && kotlin.math.abs(dx) >= kotlin.math.abs(dy) * 1.5 -> TURN_RIGHT
            dx < 0 && kotlin.math.abs(dx) >= kotlin.math.abs(dy) * 1.5 -> TURN_LEFT
            dy < 0 && dx > 2.0 -> SLIGHT_RIGHT
            dy < 0 && dx < -2.0 -> SLIGHT_LEFT
            dy < 0 -> Pictograms.STRAIGHT
            dy > 0 && dx > 2.0 -> SHARP_RIGHT
            dy > 0 && dx < -2.0 -> SHARP_LEFT
            else -> Pictograms.STRAIGHT
        }
    }
}
