// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The numbers behind the launch screen's clouds, kept apart from the drawing so they can be tested. Each layer is one
 * small picture of wisps that repeats sideways; the screen stretches it into a band and slides it along.
 */
internal object SplashCloudMaths {

    /**
     * One layer of the stream. Sizes are in "units" (see [unit]) so a TV and an upright phone get the same look.
     *
     * @param centreY where the band's middle sits, as a share of the screen's height
     * @param height the band's height in units
     * @param stretch how many times wider than tall one repeat of the band is: more is thinner, longer wisps
     * @param speed how far the band drifts each second, in units
     * @param opacity the layer's strength at its densest point, 0 to 1
     * @param phase where the band starts, as a share of one repeat, so the layers do not line up
     */
    class Layer(
        val seed: Int,
        val centreY: Float,
        val height: Float,
        val stretch: Float,
        val speed: Float,
        val opacity: Float,
        val phase: Float,
    )

    /** Back to front: the far layer is tall, faint and slow; the near ones are thinner, a little brighter and quicker. */
    val layers = listOf(
        Layer(seed = 11, centreY = 0.46f, height = 1.00f, stretch = 3.0f, speed = 0.016f, opacity = 0.11f, phase = 0.10f),
        Layer(seed = 29, centreY = 0.24f, height = 0.50f, stretch = 4.4f, speed = 0.030f, opacity = 0.15f, phase = 0.55f),
        Layer(seed = 47, centreY = 0.77f, height = 0.44f, stretch = 5.0f, speed = 0.046f, opacity = 0.17f, phase = 0.30f),
    )

    /** The wisp pictures' size in pixels. Small: they hold only soft shapes, and stretching them keeps them soft. */
    const val TEXTURE_WIDTH = 256
    const val TEXTURE_HEIGHT = 96

    /** How long the clouds take to appear, so the first frame matches the still window behind and nothing pops. */
    const val FADE_IN_MS = 1_800L

    /** The moment shown when the system's animations are off: a still frame, as if the stream had been running a while. */
    const val STILL_FRAME_NANOS = 20_000_000_000L

    /** How much of the clouds is taken away at the very middle of the logo, and how far out that reaches (in dp). */
    const val CLEARING_STRENGTH = 0.80f
    const val CLEARING_RADIUS_DP = 230f

    /** The length every layer is measured in: the same on a 16:9 TV as its height, and a little less on an upright phone. */
    fun unit(width: Float, height: Float): Float = 0.75f * sqrt(max(width, 0f) * max(height, 0f))

    /** [value] folded into 0 (included) to [period] (not included), for negative values too. */
    fun wrap(value: Double, period: Double): Double {
        if (period <= 0.0) return 0.0
        val folded = value - floor(value / period) * period
        // Rounding can land exactly on the period for a tiny negative value.
        return if (folded >= period) 0.0 else folded
    }

    /**
     * Where the first copy of a band's picture starts, in pixels from the screen's left edge: never right of the edge,
     * and never more than one repeat left of it, so copies laid side by side from here always cover the screen.
     */
    fun firstTileLeft(elapsedNanos: Long, speedPerSecond: Float, tileWidth: Float, phase: Float): Float {
        if (tileWidth <= 0f) return 0f
        val period = tileWidth.toDouble()
        val travelled = elapsedNanos / 1e9 * speedPerSecond + phase.toDouble() * period
        return (wrap(travelled, period) - period).toFloat()
    }

    /** How many copies side by side cover [screenWidth], wherever [firstTileLeft] puts the first. */
    fun tilesToCover(screenWidth: Float, tileWidth: Float): Int =
        if (tileWidth <= 0f || screenWidth <= 0f) 0 else ceil(screenWidth / tileWidth).toInt() + 1

    /** The clouds' strength while they appear: 0 at the start, 1 from [FADE_IN_MS] on, eased at both ends. */
    fun fadeIn(elapsedNanos: Long): Float {
        val t = (elapsedNanos / 1e6 / FADE_IN_MS).coerceIn(0.0, 1.0).toFloat()
        return t * t * (3f - 2f * t)
    }

    /** How much of the launch screen is left, 1 to 0, as it fades away over [SplashGate.FADE_OUT_MS]. */
    fun fadeOut(sinceNanos: Long): Float = 1f - smooth((sinceNanos / 1e6 / SplashGate.FADE_OUT_MS).coerceIn(0.0, 1.0).toFloat())

    /** How far the logo's H has lit up, 0 to 1. */
    fun logoLit(elapsedNanos: Long): Float =
        smooth(((elapsedNanos / 1e6 - LOGO_LIGHTS_AFTER_MS) / LOGO_LIGHTS_FOR_MS).coerceIn(0.0, 1.0).toFloat())

    private const val LOGO_LIGHTS_AFTER_MS = 700
    private const val LOGO_LIGHTS_FOR_MS = 1_500

    /**
     * One layer's picture: how white each pixel is, 0 to 255, row by row. It is made of long thin soft strands
     * gathered into wisps over a faint haze. The left and right edges join up, so copies side by side show no seam, and the top and
     * bottom rows are empty, so a band has no hard edge. The same seed always gives the same picture.
     */
    fun wispTexture(width: Int, height: Int, seed: Int): ByteArray {
        val random = Random(seed)
        val field = FloatArray(width * height)
        val w = width.toFloat()
        val h = height.toFloat()
        repeat(WISPS) {
            val cx = random.nextFloat() * w
            val cy = h * (0.30f + 0.40f * random.nextFloat())
            val length = w * (0.05f + 0.07f * random.nextFloat())
            val slope = (random.nextFloat() - 0.5f) * 0.10f
            // Every strand of a wisp bows the same way, so they sweep together like combed fibres.
            val bend = (random.nextFloat() - 0.5f) * 2.4f
            // A broad faint haze holds the wisp together.
            strand(field, width, height, cx, cy, length * 1.2f, h * 0.10f, slope, bend * 0.3f, 0.10f)
            repeat(4 + random.nextInt(4)) {
                strand(
                    field, width, height,
                    cx = cx + (random.nextFloat() - 0.5f) * length * 2.2f,
                    cy = cy + (random.nextFloat() - 0.5f) * h * 0.24f,
                    sx = length * (0.35f + 0.85f * random.nextFloat()),
                    sy = h * (0.012f + 0.030f * random.nextFloat()),
                    slope = slope + (random.nextFloat() - 0.5f) * 0.04f,
                    bend = bend * (0.6f + 0.8f * random.nextFloat()),
                    strength = 0.25f + 0.55f * random.nextFloat(),
                )
            }
        }
        // Fine streaks along the drift thin the strands unevenly, which is what makes them read as wisps and not bars.
        val grainX = 12
        val grainY = 24
        val grain = FloatArray(grainX * grainY) { random.nextFloat() }
        for (y in 0 until height) {
            val gy = y * (grainY - 1f) / height
            val y0 = gy.toInt()
            val fy = smooth(gy - y0)
            for (x in 0 until width) {
                val gx = x * grainX.toFloat() / width
                val x0 = gx.toInt() % grainX
                val x1 = (x0 + 1) % grainX
                val fx = smooth(gx - gx.toInt())
                val top = grain[y0 * grainX + x0] * (1f - fx) + grain[y0 * grainX + x1] * fx
                val bottom = grain[(y0 + 1) * grainX + x0] * (1f - fx) + grain[(y0 + 1) * grainX + x1] * fx
                field[y * width + x] *= 0.30f + 1.10f * (top * (1f - fy) + bottom * fy)
            }
        }
        val out = ByteArray(width * height)
        val margin = h * 0.16f
        for (y in 0 until height) {
            // Nothing in the first and last rows, easing in over the margin.
            val edge = (min(y, height - 1 - y) / margin).coerceIn(0f, 1f)
            val window = edge * edge * (3f - 2f * edge)
            for (x in 0 until width) {
                // Where strands pile up the white levels off instead of clipping.
                val a = (1f - exp(-field[y * width + x])) * window
                out[y * width + x] = (a * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return out
    }

    private const val WISPS = 8

    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

    /** Adds one soft strand, [sx] long and [sy] thick (as spreads), wrapping round the left and right edges. */
    private fun strand(
        field: FloatArray, width: Int, height: Int,
        cx: Float, cy: Float, sx: Float, sy: Float, slope: Float, bend: Float, strength: Float,
    ) {
        val reach = (sx * 3f).toInt() + 1
        val centre = floor(cx).toInt()
        for (i in -reach..reach) {
            val dx = centre + i + 0.5f - cx
            val u = dx / sx
            val along = exp(-0.5f * u * u)
            if (along < 0.004f) continue
            val x = Math.floorMod(centre + i, width)
            // The strand's middle line tilts and bows a little along its length.
            val middle = cy + slope * dx + bend * sy * u * u
            val from = max(0, (middle - sy * 3f).toInt())
            val to = min(height - 1, (middle + sy * 3f).toInt() + 1)
            for (y in from..to) {
                val v = (y + 0.5f - middle) / sy
                field[y * width + x] += strength * along * exp(-0.5f * v * v)
            }
        }
    }
}
