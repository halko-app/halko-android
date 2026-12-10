// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvOutlinedButton

/** Shapes a loading screen takes, matching the page that will replace it. */
enum class TvSkeleton {
    /** Title page: backdrop, title, metadata and buttons. */
    HERO,
    /** Rows of posters (Home, Discover, Recommended). */
    ROWS,
    /** A poster grid (library views). */
    GRID,
    /** A list of rows with a logo and two lines (channel lists). */
    LIST,
}

/**
 * Placeholder blocks in the shape of the page being loaded. Shown only after a short pause,
 * so quick loads don't flash.
 */
@Composable
fun TvLoading(skeleton: TvSkeleton, modifier: Modifier = Modifier, showHeader: Boolean = true) {
    // Nothing while the launch screen covers it: nobody can see it, and drawing it takes time from what they can see.
    val uncovered = tv.halko.app.ui.common.SplashGate.ready
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(uncovered) {
        if (!uncovered) return@LaunchedEffect
        delay(SHOW_AFTER_MS)
        visible = true
    }
    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(visible = visible, enter = fadeIn()) {
            val transition = rememberInfiniteTransition(label = "skeleton")
            val alpha = transition.animateFloat(
                initialValue = 0.05f,
                targetValue = 0.12f,
                animationSpec = infiniteRepeatable(tween(tv.halko.app.ui.common.Motion.SHIMMER, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "skeleton-alpha",
            )
            // Read only while drawing, so the shimmer redraws the blocks without building them again every frame.
            Box(
                Modifier.graphicsLayer {
                    this.alpha = alpha.value
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                },
            ) {
                when (skeleton) {
                    TvSkeleton.HERO -> HeroSkeleton(Color.White)
                    TvSkeleton.ROWS -> RowsSkeleton(Color.White, showHeader)
                    TvSkeleton.GRID -> GridSkeleton(Color.White, showHeader)
                    TvSkeleton.LIST -> ListSkeleton(Color.White)
                }
            }
        }
    }
}

@Composable
private fun Bar(color: Color, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(width, height).background(color, RoundedCornerShape(6.dp)))
}

@Composable
private fun HeroSkeleton(block: Color) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Bar(block, 420.dp, 72.dp)
        Spacer(Modifier.height(20.dp))
        Bar(block, 360.dp, 18.dp)
        Spacer(Modifier.height(16.dp))
        Bar(block, 620.dp, 16.dp)
        Spacer(Modifier.height(8.dp))
        Bar(block, 560.dp, 16.dp)
        Spacer(Modifier.height(8.dp))
        Bar(block, 480.dp, 16.dp)
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Bar(block, 150.dp, 44.dp)
            Bar(block, 150.dp, 44.dp)
            Bar(block, 44.dp, 44.dp)
        }
        Spacer(Modifier.height(48.dp))
    }
}

@Composable
private fun RowsSkeleton(block: Color, showHeader: Boolean) {
    Column(Modifier.fillMaxSize().padding(vertical = TvSafeVertical)) {
        if (showHeader) {
            Bar(block, 260.dp, 36.dp, Modifier.padding(start = TvSafeHorizontal))
            Spacer(Modifier.height(28.dp))
        }
        repeat(2) {
            Bar(block, 220.dp, 22.dp, Modifier.padding(start = TvSafeHorizontal))
            Spacer(Modifier.height(14.dp))
            Row(Modifier.padding(start = TvSafeHorizontal), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(7) { Box(Modifier.width(140.dp).aspectRatio(2f / 3f).background(block, RoundedCornerShape(8.dp))) }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun GridSkeleton(block: Color, showHeader: Boolean) {
    Column(Modifier.fillMaxSize().padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical)) {
        if (showHeader) {
            Bar(block, 260.dp, 36.dp)
            Spacer(Modifier.height(28.dp))
        }
        repeat(2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(6) { Box(Modifier.weight(1f).aspectRatio(2f / 3f).background(block, RoundedCornerShape(8.dp))) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ListSkeleton(block: Color) {
    Column(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(8) {
            Row {
                Bar(block, 72.dp, 44.dp)
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Bar(block, 260.dp, 16.dp)
                    Bar(block, 420.dp, 14.dp)
                }
            }
        }
    }
}

/**
 * The one design for empty and error states on TV: a heading, a line or two of explanation and,
 * when something can be done about it, a button that takes focus.
 */
@Composable
fun TvMessage(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    secondary: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    Column(modifier.fillMaxSize().padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical)) {
        TvPageTitle(title)
        Spacer(Modifier.height(10.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 640.dp),
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(onClick = onAction, modifier = Modifier.focusRequester(focus)) { Text(action) }
                if (secondary != null && onSecondary != null) TvOutlinedButton(onClick = onSecondary) { Text(secondary) }
            }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        }
    }
}

/** A message inside a page (below its header), with an optional action button. */
@Composable
fun TvInlineMessage(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(modifier.padding(horizontal = TvSafeHorizontal, vertical = 8.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 640.dp))
        if (action != null && onAction != null) {
            Spacer(Modifier.height(14.dp))
            TvButton(onClick = onAction) { Text(action) }
        }
    }
}

private const val SHOW_AFTER_MS = 300L
