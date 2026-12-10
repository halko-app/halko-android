// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashCloudMathsTest {

    private val maths = SplashCloudMaths

    // A 1080p TV, an upright phone and the same phone on its side, in pixels.
    private val screens = listOf(1920f to 1080f, 1080f to 2400f, 2400f to 1080f)

    @Test
    fun wrapFoldsIntoThePeriodForNegativeValuesToo() {
        assertEquals(2.0, maths.wrap(12.0, 10.0), 1e-9)
        assertEquals(7.0, maths.wrap(-3.0, 10.0), 1e-9)
        assertEquals(0.0, maths.wrap(10.0, 10.0), 1e-9)
        assertEquals(0.0, maths.wrap(5.0, 0.0), 1e-9)
        assertTrue(maths.wrap(-1e-18, 10.0) < 10.0)
    }

    @Test
    fun theCopiesAlwaysCoverTheScreen() {
        for ((width, height) in screens) {
            val unit = maths.unit(width, height)
            for (layer in maths.layers) {
                val tile = layer.height * unit * layer.stretch
                val copies = maths.tilesToCover(width, tile)
                // From the first frame to an hour in, in uneven steps.
                var nanos = 0L
                while (nanos < 3_600_000_000_000L) {
                    val left = maths.firstTileLeft(nanos, layer.speed * unit, tile, layer.phase)
                    assertTrue("starts at or left of the edge", left <= 0f)
                    assertTrue("no more than one repeat off screen", left >= -tile)
                    assertTrue("reaches the right edge", left + copies * tile >= width)
                    nanos += 16_666_667L * 37 + nanos / 7
                }
            }
        }
    }

    @Test
    fun aBandDriftsSmoothlyAndComesRoundAgain() {
        val tile = 1000f
        val speed = 100f
        val a = maths.firstTileLeft(1_000_000_000L, speed, tile, 0f)
        val b = maths.firstTileLeft(1_016_666_667L, speed, tile, 0f)
        // One frame at 60 a second moves a hundred pixels a second by about 1.67 pixels, to the right.
        assertEquals(1.6667f, b - a, 0.01f)
        // After a whole repeat it is back where it began.
        assertEquals(a, maths.firstTileLeft(11_000_000_000L, speed, tile, 0f), 0.01f)
        // The phase shifts the start by that share of a repeat.
        assertEquals(-750f, maths.firstTileLeft(0L, speed, tile, 0.25f), 0.01f)
    }

    @Test
    fun nothingIsDrawnForAnEmptyScreen() {
        assertEquals(0, maths.tilesToCover(0f, 100f))
        assertEquals(0, maths.tilesToCover(100f, 0f))
        assertEquals(0f, maths.firstTileLeft(5_000_000_000L, 10f, 0f, 0.5f), 0f)
        assertEquals(0f, maths.unit(0f, 1080f), 0f)
    }

    @Test
    fun theCloudsFadeInFromNothingAndStay() {
        assertEquals(0f, maths.fadeIn(0L), 0f)
        assertEquals(0.5f, maths.fadeIn(maths.FADE_IN_MS * 1_000_000L / 2), 0.001f)
        assertEquals(1f, maths.fadeIn(maths.FADE_IN_MS * 1_000_000L), 0f)
        assertEquals(1f, maths.fadeIn(maths.STILL_FRAME_NANOS), 0f)
        var last = 0f
        for (ms in 0..maths.FADE_IN_MS step 50) {
            val now = maths.fadeIn(ms * 1_000_000L)
            assertTrue(now >= last)
            last = now
        }
    }

    @Test
    fun theUnitIsTheHeightOnA16By9Screen() {
        assertEquals(1080f, maths.unit(1920f, 1080f), 0.5f)
        // The same whichever way up the screen is.
        assertEquals(maths.unit(1080f, 2400f), maths.unit(2400f, 1080f), 0.001f)
    }

    @Test
    fun aPictureIsTheSameEveryTimeAndDiffersByLayer() {
        val first = maths.wispTexture(maths.TEXTURE_WIDTH, maths.TEXTURE_HEIGHT, 11)
        assertArrayEquals(first, maths.wispTexture(maths.TEXTURE_WIDTH, maths.TEXTURE_HEIGHT, 11))
        assertFalse(first.contentEquals(maths.wispTexture(maths.TEXTURE_WIDTH, maths.TEXTURE_HEIGHT, 29)))
    }

    @Test
    fun aPictureHasNoHardEdgesAndNoSeam() {
        val width = maths.TEXTURE_WIDTH
        val height = maths.TEXTURE_HEIGHT
        for (layer in maths.layers) {
            val white = maths.wispTexture(width, height, layer.seed)
            fun at(x: Int, y: Int) = white[y * width + x].toInt() and 0xFF
            var total = 0L
            var peak = 0
            var seam = 0
            var step = 0
            for (y in 0 until height) {
                seam = maxOf(seam, abs(at(0, y) - at(width - 1, y)))
                for (x in 0 until width) {
                    total += at(x, y)
                    peak = maxOf(peak, at(x, y))
                    if (x > 0) step = maxOf(step, abs(at(x, y) - at(x - 1, y)))
                }
            }
            for (x in 0 until width) {
                assertEquals("top row is empty", 0, at(x, 0))
                assertEquals("bottom row is empty", 0, at(x, height - 1))
            }
            // The jump across the join is no bigger than the jump between any two neighbours inside.
            assertTrue("seam $seam, largest step inside $step", seam <= step)
            assertTrue("soft along the drift: largest step $step", step <= 24)
            assertTrue("something to see: peak $peak", peak >= 96)
            // Wisps, not a blanket: most of the picture is close to empty.
            val mean = total.toFloat() / (width * height)
            assertTrue("mean $mean", mean in 4f..70f)
        }
    }

    @Test
    fun theLayersAreFaintAndDriftAtDifferentSpeeds() {
        assertEquals(3, maths.layers.size)
        assertTrue(maths.layers.all { it.opacity in 0.03f..0.20f })
        assertEquals(maths.layers.size, maths.layers.map { it.speed }.distinct().size)
        assertEquals(maths.layers.size, maths.layers.map { it.seed }.distinct().size)
        // The nearer a layer, the quicker it goes.
        assertEquals(maths.layers.map { it.speed }, maths.layers.map { it.speed }.sorted())
    }

    @Test
    fun `the launch screen fades from whole to nothing and stays gone`() {
        fun left(ms: Long) = SplashCloudMaths.fadeOut(ms * 1_000_000)
        assertEquals(1f, left(0), 0.001f)
        assertEquals(0.5f, left(SplashGate.FADE_OUT_MS / 2L), 0.001f)
        assertEquals(0f, left(SplashGate.FADE_OUT_MS.toLong()), 0f)
        assertEquals(0f, left(60_000), 0f)
        assertTrue((0L..600L step 20).map(::left).zipWithNext().all { (a, b) -> b <= a })
    }

    @Test
    fun `the logo starts dim and ends lit`() {
        fun lit(ms: Long) = SplashCloudMaths.logoLit(ms * 1_000_000)
        assertEquals(0f, lit(0), 0f)
        assertEquals(0f, lit(700), 0f)
        assertEquals(1f, lit(2_200), 0f)
        assertEquals(1f, lit(60_000), 0f)
        assertTrue((0L..3_000L step 50).map(::lit).zipWithNext().all { (a, b) -> b >= a })
    }
}
