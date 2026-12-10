// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.tv.material3.MaterialTheme
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import tv.halko.app.core.model.MediaItem
import tv.halko.app.data.settings.LocalPosterOverlays

/** The title whose backdrop fills the screen behind Home and library rows. Cards report focus through [LocalFocusBackdrop]. */
@Stable
class FocusBackdrop {
    internal var item by mutableStateOf<MediaItem?>(null)

    fun show(item: MediaItem?) {
        this.item = item
    }
}

val LocalFocusBackdrop = staticCompositionLocalOf<FocusBackdrop?> { null }

/** Report focus on a card so the screen's backdrop follows it. */
fun Modifier.followedByBackdrop(backdrop: FocusBackdrop?, item: MediaItem): Modifier =
    if (backdrop == null) this else this.onFocusChanged { if (it.isFocused) backdrop.show(item) }

/**
 * A screen whose background is the backdrop of the focused title, faded into the page colour so text stays
 * readable. Off in Settings › Appearance, the screen is drawn as before.
 */
@Composable
fun TvFocusBackdropScreen(content: @Composable () -> Unit) {
    if (!LocalPosterOverlays.current.focusBackdrop) {
        content()
        return
    }
    val backdrop = remember { FocusBackdrop() }
    Box(Modifier.fillMaxSize()) {
        BackdropLayer(backdrop)
        CompositionLocalProvider(LocalFocusBackdrop provides backdrop) { content() }
    }
}

@Composable
private fun BackdropLayer(backdrop: FocusBackdrop) {
    val target = backdrop.item?.let { it.artwork.backdrop ?: it.artwork.thumb }
    // Wait for focus to settle so scrolling along a row doesn't flicker through every title.
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(target) {
        delay(SETTLE_MS)
        shown = target
    }
    val background = MaterialTheme.colorScheme.background
    Crossfade(targetState = shown, animationSpec = tween(tv.halko.app.ui.common.Motion.BACKDROP), label = "backdrop") { url ->
        if (url != null) {
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopEnd,
                    modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.72f).fillMaxHeight(0.8f).alpha(if (tv.halko.app.ui.theme.LocalHalkoPalette.current.isLight) 0.9f else 0.55f),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        // Solid to where the picture starts, so a bright one has no hard left edge.
                        Brush.horizontalGradient(0f to background, 0.28f to background, 0.75f to background.copy(alpha = 0.35f), 1f to Color.Transparent),
                    ),
                )
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 0.8f to background)))
            }
        }
    }
}

private const val SETTLE_MS = 350L
