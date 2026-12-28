package com.tpa.snakewars.core

import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/** Snake colours, written as "#rrggbb". Players may pick any, as long as nobody else has a similar one. */
object Palette {
    /** Given out in this order to players who haven't picked one. Easy to tell apart, also for colour-blind players. */
    val DEFAULTS = listOf("#fff06b", "#ee4b42", "#4fb8ff", "#ffffff", "#ff7fd0", "#72e07a", "#9b7bff", "#f7911f")

    /** Two colours closer than this are too similar for one game. */
    const val MIN_DISTANCE = 0.08f

    private val PATTERN = Regex("#[0-9a-f]{6}")

    fun isColor(text: String) = PATTERN.matches(text)

    /** How different two colours look: 1 between black and white. This is their distance in the OKLab colour space. */
    fun distance(a: String, b: String): Float {
        val difference = lab(a).zip(lab(b)) { x, y -> x - y }
        return sqrt(difference.sumOf { it * it }).toFloat()
    }

    private fun lab(color: String): List<Double> {
        val (r, g, b) = color.drop(1).chunked(2).map { linear(it.toInt(16) / 255.0) }
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return listOf(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    private fun linear(channel: Double) = if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
}
