package app.aeri.mobile.ui.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Colour maths on plain ARGB ints, kept free of Android types so it can be unit-tested. */
object Accent {
    private fun channel(value: Int): Double {
        val c = value / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    fun luminance(argb: Int): Double =
        0.2126 * channel(argb shr 16 and 0xFF) + 0.7152 * channel(argb shr 8 and 0xFF) + 0.0722 * channel(argb and 0xFF)

    /** WCAG contrast ratio, from 1 to 21. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** Black or white, whichever reads better on [background]. */
    fun onColor(background: Int): Int =
        if (contrast(background, WHITE) >= contrast(background, BLACK)) WHITE else BLACK

    /**
     * Moves [color] toward white (dark theme) or black (light theme) until it stands out from
     * [background], keeping its hue.
     */
    fun readable(color: Int, background: Int, minContrast: Double = 4.5): Int {
        val opaque = color or (0xFF shl 24)
        if (contrast(opaque, background) >= minContrast) return opaque
        val target = if (luminance(background) < 0.18) WHITE else BLACK
        for (step in 1..20) {
            val mixed = mix(opaque, target, step / 20f)
            if (contrast(mixed, background) >= minContrast) return mixed
        }
        return target
    }

    fun mix(a: Int, b: Int, amount: Float): Int {
        fun part(shift: Int): Int {
            val x = a shr shift and 0xFF
            val y = b shr shift and 0xFF
            return (x + (y - x) * amount).toInt().coerceIn(0, 255) shl shift
        }
        return (0xFF shl 24) or part(16) or part(8) or part(0)
    }

    /** Greyish covers give a muddy accent, so those fall back to the brand colour. */
    fun isColorful(argb: Int): Boolean {
        val r = argb shr 16 and 0xFF
        val g = argb shr 8 and 0xFF
        val b = argb and 0xFF
        val spread = max(r, max(g, b)) - min(r, min(g, b))
        return spread >= 40 || abs(r - g) + abs(g - b) >= 60
    }

    const val WHITE = 0xFFFFFFFF.toInt()
    const val BLACK = 0xFF000000.toInt()
}
