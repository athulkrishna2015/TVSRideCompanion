package dev.tvsopen.nav

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon

/** Reads the turn arrow Google Maps draws into its navigation large icon. */
internal object NavIconReader {
    /**
     * Normalise [icon] to a small ARGB grid, or null if there is no icon.
     *
     * `getLargeIcon()` returns an `Icon` that may wrap a Bitmap, a drawable
     * resource or a URI. `loadDrawable` covers all three; rendering it to a
     * Canvas and downscaling gives the classifier a fixed-size input.
     */
    fun read(context: Context, icon: Icon?, size: Int = ArrowGridClassifier.SIZE): IntArray? {
        if (icon == null) return null
        val drawable = runCatching { icon.loadDrawable(context) }.getOrNull() ?: return null
        val w = drawable.intrinsicWidth.coerceIn(1, 256)
        val h = drawable.intrinsicHeight.coerceIn(1, 256)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        val small = Bitmap.createScaledBitmap(bitmap, size, size, true)
        val out = IntArray(size * size)
        small.getPixels(out, 0, size, 0, 0, size, size)
        small.recycle()
        bitmap.recycle()
        return out
    }

    /** Compact, PII-free rendering for the on-device log during calibration. */
    fun describe(grid: IntArray?, size: Int = ArrowGridClassifier.SIZE): String {
        if (grid == null || grid.size < size * size) return "none"
        val sb = StringBuilder(size * size + size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val p = grid[y * size + x]
                val a = p ushr 24
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                sb.append(
                    when {
                        a < 48 -> '.'
                        r > 170 && g > 170 && b > 170 -> '#'
                        else -> '+'
                    },
                )
            }
            sb.append('/')
        }
        return sb.toString()
    }
}
