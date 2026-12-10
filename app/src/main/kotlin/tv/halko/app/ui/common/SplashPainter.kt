// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.drawable.toBitmap
import tv.halko.app.R

/**
 * Draws the launch screen: the default theme's black, a slow stream of thin white wisps, and the logo, whose H lights up.
 * Three layers of wisps drift at different speeds for depth, and the middle is kept clear so the logo stays the subject.
 *
 * It is built for weak TV boxes: each layer is one small picture, made once, and a frame only slides and stretches those
 * pictures (a handful of textured rectangles, no blur, nothing created per frame). The first frame is the dim logo alone,
 * the same as the still window behind; the clouds fade in once their pictures are ready.
 *
 * One thread at a time, except [makeClouds].
 */
internal class SplashPainter(private val context: Context) {
    @Volatile private var clouds: List<Bitmap>? = null
    val cloudsReady: Boolean get() = clouds != null

    private var width = 0f
    private var height = 0f
    private var logoDim: Bitmap? = null
    private var logoLit: Bitmap? = null
    private var logoSize = 0
    private var clearingRadius = 0f
    private val clearing = Paint()
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private var cloudsFromNanos = -1L

    /** Makes the clouds' pictures: slow, so on a thread of its own. */
    fun makeClouds() {
        clouds = SplashCloudMaths.layers.map { wisps(it.seed) }
    }

    /** The surface is [width] by [height] pixels, at [density] of its pixels to a dp. */
    fun resize(width: Int, height: Int, density: Float) {
        this.width = width.toFloat()
        this.height = height.toFloat()
        // Same size and place as the logo in the window behind, so the hand-over does not jump.
        val size = (LOGO_DP * density + 0.5f).toInt().coerceAtLeast(1)
        if (size != logoSize) {
            logoSize = size
            logoDim = context.getDrawable(R.drawable.splash_logo_dim)?.toBitmap(size, size)
            logoLit = context.getDrawable(R.drawable.ic_launcher_foreground)?.toBitmap(size, size)
        }
        clearingRadius = SplashCloudMaths.CLEARING_RADIUS_DP * density
        clearing.shader = RadialGradient(
            this.width / 2f, this.height / 2f, clearingRadius,
            intArrayOf(black(SplashCloudMaths.CLEARING_STRENGTH), black(SplashCloudMaths.CLEARING_STRENGTH * 0.8f), black(0f)),
            floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP,
        )
    }

    /** One frame, [elapsedNanos] since the first; [left] is how much of the launch screen is left as it fades, 1 to 0. */
    fun draw(canvas: Canvas, elapsedNanos: Long, left: Float, still: Boolean) {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        // It fades as one picture: fading each part would let the logo, drawn twice, outlast the rest.
        val whole = if (left < 1f) canvas.saveLayerAlpha(null, alpha(left)) else canvas.save()
        canvas.drawColor(black(1f))
        clouds?.let { images ->
            if (cloudsFromNanos < 0) cloudsFromNanos = elapsedNanos
            val nanos = if (still) SplashCloudMaths.STILL_FRAME_NANOS else elapsedNanos - cloudsFromNanos
            val strength = if (still) 1f else SplashCloudMaths.fadeIn(nanos)
            if (strength > 0f) drawClouds(canvas, images, nanos, strength)
            // The clouds thin out towards the logo: the background's own colour, laid softly back over them.
            canvas.drawCircle(width / 2f, height / 2f, clearingRadius, clearing)
        }
        val x = (width - logoSize) / 2f
        val y = (height - logoSize) / 2f
        val lit = if (still) 1f else SplashCloudMaths.logoLit(elapsedNanos)
        picture.alpha = 255
        logoDim?.let { canvas.drawBitmap(it, x, y, picture) }
        picture.alpha = alpha(lit)
        if (lit > 0f) logoLit?.let { canvas.drawBitmap(it, x, y, picture) }
        canvas.restoreToCount(whole)
    }

    private fun drawClouds(canvas: Canvas, images: List<Bitmap>, nanos: Long, strength: Float) {
        val unit = SplashCloudMaths.unit(width, height)
        val layers = SplashCloudMaths.layers
        for (i in layers.indices) {
            val layer = layers[i]
            val image = images[i]
            val bandHeight = layer.height * unit
            val tileWidth = bandHeight * layer.stretch
            val top = layer.centreY * height - bandHeight / 2f
            val first = SplashCloudMaths.firstTileLeft(nanos, layer.speed * unit, tileWidth, layer.phase)
            picture.alpha = alpha(layer.opacity * strength)
            for (k in 0 until SplashCloudMaths.tilesToCover(width, tileWidth)) {
                matrix.setScale(tileWidth / image.width, bandHeight / image.height)
                matrix.postTranslate(first + k * tileWidth, top)
                canvas.drawBitmap(image, matrix, picture)
            }
        }
    }

    private fun wisps(seed: Int): Bitmap {
        val w = SplashCloudMaths.TEXTURE_WIDTH
        val h = SplashCloudMaths.TEXTURE_HEIGHT
        val white = SplashCloudMaths.wispTexture(w, h, seed)
        val pixels = IntArray(white.size) { ((white[it].toInt() and 0xFF) shl 24) or WISP_RGB }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun black(strength: Float) = (alpha(strength) shl 24) or LAUNCH_BLACK_RGB

    private fun alpha(strength: Float) = (strength * 255f + 0.5f).toInt().coerceIn(0, 255)

    companion object {
        const val LOGO_DP = 260f
        /** The default theme's black, the same as the window behind (halko_background). */
        const val LAUNCH_BLACK_RGB = 0x080706
        /** The default theme's warm white, so the wisps sit with its warm black. */
        private const val WISP_RGB = 0x00FBF8F2
    }
}
