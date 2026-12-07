// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A slow stream of thin white wisps behind the launch logo, on [background]. Three layers drift at different speeds
 * for depth, and the middle is kept clear so the logo stays the subject.
 *
 * It is built for weak TV boxes: each layer is one small picture, made once off the main thread, and a frame only
 * slides and stretches those pictures (a handful of textured rectangles, no blur, nothing created per frame). Nothing
 * is drawn until the pictures are ready, and they then fade in, so the first frame matches the still window behind.
 * With the system's animations turned off it shows one still frame. The drift stops when this leaves the screen.
 */
@Composable
internal fun SplashClouds(background: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val still = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val textures by produceState<List<ImageBitmap>?>(initialValue = null) {
        value = withContext(Dispatchers.Default) { SplashCloudMaths.layers.map { wispImage(it.seed) } }
    }
    // Read only while drawing, so a new frame redraws the clouds without recomposing anything.
    val elapsedNanos = remember { mutableLongStateOf(0L) }
    val ready = textures != null
    LaunchedEffect(ready, still) {
        if (!ready || still) return@LaunchedEffect
        val start = withFrameNanos { it }
        val tick: (Long) -> Unit = { elapsedNanos.longValue = it - start }
        while (true) withFrameNanos(tick)
    }
    Spacer(
        modifier.drawWithCache {
            val unit = SplashCloudMaths.unit(size.width, size.height)
            val clearingRadius = SplashCloudMaths.CLEARING_RADIUS_DP.dp.toPx()
            val clearing = Brush.radialGradient(
                0f to background.copy(alpha = SplashCloudMaths.CLEARING_STRENGTH),
                0.35f to background.copy(alpha = SplashCloudMaths.CLEARING_STRENGTH * 0.8f),
                1f to background.copy(alpha = 0f),
                center = size.center,
                radius = clearingRadius,
            )
            onDrawBehind {
                val images = textures ?: return@onDrawBehind
                val nanos = if (still) SplashCloudMaths.STILL_FRAME_NANOS else elapsedNanos.longValue
                val strength = if (still) 1f else SplashCloudMaths.fadeIn(nanos)
                if (strength <= 0f) return@onDrawBehind
                val layers = SplashCloudMaths.layers
                for (i in layers.indices) {
                    val layer = layers[i]
                    val image = images[i]
                    val bandHeight = layer.height * unit
                    val tileWidth = bandHeight * layer.stretch
                    val top = layer.centreY * size.height - bandHeight / 2f
                    val left = SplashCloudMaths.firstTileLeft(nanos, layer.speed * unit, tileWidth, layer.phase)
                    val scaleX = tileWidth / image.width
                    val scaleY = bandHeight / image.height
                    for (k in 0 until SplashCloudMaths.tilesToCover(size.width, tileWidth)) {
                        withTransform({
                            translate(left + k * tileWidth, top)
                            scale(scaleX, scaleY, Offset.Zero)
                        }) {
                            drawImage(image, alpha = layer.opacity * strength)
                        }
                    }
                }
                // The clouds thin out towards the logo: the background's own colour, laid softly back over them.
                drawCircle(clearing, clearingRadius, size.center)
            }
        },
    )
}

/** The default theme's warm white, so the wisps sit with its warm black. */
private const val WISP_RGB = 0x00FBF8F2

private fun wispImage(seed: Int): ImageBitmap {
    val width = SplashCloudMaths.TEXTURE_WIDTH
    val height = SplashCloudMaths.TEXTURE_HEIGHT
    val white = SplashCloudMaths.wispTexture(width, height, seed)
    val pixels = IntArray(white.size) { ((white[it].toInt() and 0xFF) shl 24) or WISP_RGB }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}
