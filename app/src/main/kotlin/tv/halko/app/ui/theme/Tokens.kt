// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Typography

/*
 * Halko's design tokens. TV screens are designed for 4K first and checked at 1080p; both lay out on the same
 * 960 × 540 dp canvas, so these values are in dp and look the same on either, only sharper at 4K.
 */

/** Spacing scale. Pick from it rather than inventing new gaps. */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp
}

/** Corner radii. */
object Radius {
    /** Badges, chips and small labels. */
    val small = 4.dp
    /** Cards, tiles and list rows. */
    val medium = 8.dp
    /** Panels and side sheets. */
    val large = 12.dp
    /** Dialogs. */
    val dialog = 16.dp
}

/** How focus looks: a thin accent ring and a small lift, the same on every card. */
object FocusStyle {
    /** The thickness of the focus ring, from the current theme. */
    val ring: androidx.compose.ui.unit.Dp
        @androidx.compose.runtime.Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.FocusRing
    const val cardScale = 1.06f
}

/**
 * A streaming service's card on the Services page: the size of a poster, so the row's posters end at the page's right
 * edge, the service's logo in the middle and its name under it. The cards under "More services" have a smaller logo.
 */
object ServiceCardSize {
    /** The card's width, in posters. */
    const val widthInPosters = 1f
    val logo = 72.dp
    val smallLogo = 48.dp
}

/**
 * The TV type scale: tighter than the tv-material defaults, with semibold headings, so screens read cleanly at
 * 4K without the oversized look of the defaults. Body sizes stay sofa-readable.
 */
val HalkoTvTypography = Typography(
    displayLarge = TextStyle(fontSize = 48.sp, lineHeight = 56.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    displayMedium = TextStyle(fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
    displaySmall = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
    headlineLarge = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
)

/**
 * The one TV card: artwork tiles for posters, stills, extras, collections and people. Focus gives the accent ring
 * and [FocusStyle.cardScale] lift, so every row feels the same. [onPlay], when given, is what the remote's play
 * button does on the focused card (play or resume the title), whatever OK does.
 */
@Composable
fun TvCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(Radius.medium),
    onPlay: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    androidx.tv.material3.Card(
        onClick = onClick,
        // The remote's Menu key does what holding OK does, for remotes that can't hold a press reliably.
        modifier = modifier
            .let { m -> if (onPlay == null) m else m.onPlayKey(onPlay) }
            .let { m -> if (onLongClick == null) m else m.onMenuKey(onLongClick) }
            .pointerClicks(interactions, enabled = true, onClick, onLongClick),
        onLongClick = onLongClick,
        interactionSource = interactions,
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = FocusStyle.cardScale),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(FocusStyle.ring, HalkoColors.Focus), shape = shape)),
        content = content,
    )
}

/**
 * The remote's Menu key runs [onMenu] once per press (what holding OK does), for remotes that can't hold a press
 * reliably. Both halves of the press are used up.
 */
fun Modifier.onMenuKey(onMenu: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    if (e.key != Key.Menu) return@onPreviewKeyEvent false
    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onMenu()
    true
}

/**
 * The remote's play button (Play/Pause or Play) runs [onPlay] once per press; both halves of the press are used up,
 * so nothing behind the card sees it.
 */
internal fun Modifier.onPlayKey(onPlay: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    when (playKey(e.key, e.type == KeyEventType.KeyDown, e.nativeKeyEvent.repeatCount)) {
        PlayKey.PLAY -> { onPlay(); true }
        PlayKey.USED -> true
        PlayKey.NOT_OURS -> false
    }
}

internal enum class PlayKey { PLAY, USED, NOT_OURS }

/** A play key's first key-down plays; its repeats and its release are used up; any other key passes. */
internal fun playKey(key: Key, isDown: Boolean, repeatCount: Int): PlayKey = when {
    key != Key.MediaPlayPause && key != Key.MediaPlay -> PlayKey.NOT_OURS
    isDown && repeatCount == 0 -> PlayKey.PLAY
    else -> PlayKey.USED
}

/**
 * The play mark drawn over a card's picture (Continue watching): a 40 dp circle, see-through so the picture shows, and
 * the same in every theme and on TV and phone, since it sits on artwork rather than on the theme's background.
 */
@Composable
fun PlayMark(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f))
            .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            rememberVectorPainter(Icons.Rounded.PlayArrow),
            contentDescription = null,
            colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.85f)),
            modifier = Modifier.size(24.dp),
        )
    }
}
