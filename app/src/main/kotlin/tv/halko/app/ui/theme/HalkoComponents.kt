// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceBorder
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.ListItemScale
import androidx.compose.material3.LocalContentColor as M3LocalContentColor
import androidx.compose.material3.LocalTextStyle as M3LocalTextStyle
import androidx.tv.material3.LocalContentColor as TvLocalContentColor
import androidx.tv.material3.LocalTextStyle as TvLocalTextStyle

/**
 * One focus language for the whole app: anything focusable with the D-pad gets a bright accent ring and a slight lift.
 * Material3 (phone) components only show a faint overlay on focus, which was unreadable from the sofa.
 */
fun Modifier.focusRing(shape: Shape = RoundedCornerShape(50), lift: Float = 1.05f): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) lift else 1f, label = "focusLift")
    this
        .onFocusChanged { focused = it.hasFocus }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(if (focused) Modifier.border(FocusStyle.ring, HalkoColors.Focus, shape) else Modifier)
}

/** Clickable tv Surface border: accent ring when focused. Pair with [ClickableSurfaceDefaults.colors]. */
@Composable
fun halkoSurfaceBorder(shape: Shape = RoundedCornerShape(Radius.medium)): ClickableSurfaceBorder = ClickableSurfaceDefaults.border(
    focusedBorder = Border(BorderStroke(FocusStyle.ring, HalkoColors.Focus), shape = shape),
)

// Drop-in replacements for the material3 buttons, used by screens shared between phone and TV. Same parameters as
// the material3 versions for everything the app uses; each adds [focusRing].

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.Button(
    onClick = onClick,
    modifier = modifier.focusRing(),
    enabled = enabled,
    colors = colors,
    contentPadding = contentPadding,
    content = content,
)

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.OutlinedButton(
    onClick = onClick,
    modifier = modifier.focusRing(),
    enabled = enabled,
    colors = colors,
    contentPadding = contentPadding,
    content = content,
)

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.TextButton(
    onClick = onClick,
    modifier = modifier.focusRing(),
    enabled = enabled,
    colors = colors,
    contentPadding = contentPadding,
    content = content,
)

@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit,
) = androidx.compose.material3.IconButton(
    onClick = onClick,
    modifier = modifier.focusRing(CircleShape, lift = 1.1f),
    enabled = enabled,
    colors = colors,
    content = content,
)

/** True inside a focused list row ([ListItem]), so a row's values and second lines can take the row's own colours. */
val LocalListRowFocused = compositionLocalOf { false }

/** How much a focused list row grows. */
const val ListRowFocusScale = 1.05f

/** The bar on a focused list row: its width, and how far it sits in from the row's left edge. */
private val ListRowBarWidth = 4.dp
private val ListRowBarInset = Spacing.xs

/**
 * The focus of a list row ([ListItem], the Live TV channel row): the 5 % grow ([grow]; off for full-width rows) and the
 * theme's bar inset on the left. Applied outside the row so the bar grows with it. The fill, text and (in the high-contrast
 * theme) the ring come from [HalkoPalette.RowFocus] through the row's colours and border.
 */
fun Modifier.listRowFocus(focused: Boolean, grow: Boolean = true): Modifier = composed {
    val bar = LocalHalkoPalette.current.RowFocus.bar
    val scale by animateFloatAsState(if (focused && grow) ListRowFocusScale else 1f, label = "rowLift")
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (focused && bar != null) {
                Modifier.drawWithContent {
                    drawContent()
                    val width = ListRowBarWidth.toPx()
                    val top = size.height * 0.25f
                    drawRoundRect(
                        bar,
                        topLeft = Offset(ListRowBarInset.toPx(), top),
                        size = Size(width, size.height - 2 * top),
                        cornerRadius = CornerRadius(width / 2),
                    )
                }
            } else {
                Modifier
            },
        )
}

/**
 * Taps for a tv-material surface. Its clickable surfaces answer the remote's OK and accessibility only, so on a touch screen
 * a tap on them does nothing. This adds tap and press-and-hold without making a second focus target, so the remote is
 * unchanged.
 */
fun Modifier.touchClicks(enabled: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier =
    if (!enabled) this else composed {
        val click by rememberUpdatedState(onClick)
        val longClick by rememberUpdatedState(onLongClick)
        val hasLongClick = onLongClick != null
        pointerInput(hasLongClick) {
            detectTapGestures(
                onTap = { click() },
                onLongPress = if (hasLongClick) ({ longClick?.invoke() }) else null,
            )
        }
    }

/** A list row's surface border: the focus ring only where the theme's rows keep it (Strong); elsewhere the bar shows focus. */
@Composable
fun listRowSurfaceBorder(shape: Shape = RoundedCornerShape(Radius.medium)): ClickableSurfaceBorder =
    if (LocalHalkoPalette.current.RowFocus.ring) halkoSurfaceBorder(shape) else ClickableSurfaceDefaults.border()

/** A list row's second lines: the theme's secondary colour, or on a focused row its own text colour, a little faded. */
@Composable
fun listRowSecondary(focused: Boolean): Color =
    if (focused) LocalHalkoPalette.current.RowFocus.text.copy(alpha = 0.8f) else HalkoColors.OnSurfaceVariant

/** Gives Material3 icons and text inside a list row the row's own content colour (focused, chosen or resting), as its headline has. */
@Composable
private fun InRowColour(content: @Composable () -> Unit) =
    CompositionLocalProvider(M3LocalContentColor provides TvLocalContentColor.current, content = content)

/**
 * The tv-material list row with Halko colours. Focused: the theme's lighter fill, semibold text in its gold, a bar inset on
 * the left and a slight grow, without a ring (the high-contrast theme keeps its solid row and ring). Selected: a purple
 * tint, and with [opensBeside] a chevron pointing at what the row shows beside the list.
 */
@Composable
fun ListItem(
    selected: Boolean,
    onClick: () -> Unit,
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    overlineContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable BoxScope.() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    /** Shorter rows for long lists (channel groups). */
    dense: Boolean = false,
    /** The headline's text style, when not the row's own; the focused row draws it semibold. */
    headlineStyle: TextStyle? = null,
    /** The row's content is shown beside the list (a settings section, a channel group): when chosen, a chevron points there. */
    opensBeside: Boolean = false,
) {
    val c = HalkoColors
    val look = LocalHalkoPalette.current.RowFocus
    val shape = RoundedCornerShape(Radius.medium)
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = c.OnBackground,
            focusedContainerColor = look.fill,
            focusedContentColor = look.text,
            pressedContainerColor = look.fill,
            pressedContentColor = look.text,
            selectedContainerColor = c.PrimaryContainer,
            selectedContentColor = c.OnPrimaryContainer,
            focusedSelectedContainerColor = look.fill,
            focusedSelectedContentColor = look.text,
            pressedSelectedContainerColor = look.fill,
            pressedSelectedContentColor = look.text,
        )
    val ring = if (look.ring) Border(BorderStroke(FocusStyle.ring, c.Focus), shape = shape) else Border.None
    val border = ListItemDefaults.border(focusedBorder = ring, focusedSelectedBorder = ring, pressedBorder = ring)
    val headline: @Composable () -> Unit = {
        val base = headlineStyle ?: TvLocalTextStyle.current
        val style = if (focused) base.copy(fontWeight = FontWeight.SemiBold) else base
        // Material3 text (the player's menus) reads its own locals: give it the row's colour and weight too.
        val m3Style = M3LocalTextStyle.current.let { if (focused) it.copy(fontWeight = FontWeight.SemiBold) else it }
        CompositionLocalProvider(
            TvLocalTextStyle provides style,
            M3LocalTextStyle provides m3Style,
            M3LocalContentColor provides TvLocalContentColor.current,
            content = headlineContent,
        )
    }
    val trailing: (@Composable () -> Unit)? = if (opensBeside && selected) {
        {
            Row(verticalAlignment = Alignment.CenterVertically) {
                trailingContent?.invoke()
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
    } else {
        trailingContent
    }
    // The row's icons and text beside the headline take its colour too: a Material3 icon would otherwise keep the page's ink,
    // which vanishes on Paper's ink focus fill.
    val leading: (@Composable BoxScope.() -> Unit)? = leadingContent?.let { lead -> { InRowColour { lead() } } }
    val trailingInRow: (@Composable () -> Unit)? = trailing?.let { end -> { InRowColour(end) } }
    val rowModifier = modifier.listRowFocus(focused).touchClicks(enabled, onClick, onLongClick)
    CompositionLocalProvider(LocalListRowFocused provides focused) {
        if (dense) {
            androidx.tv.material3.DenseListItem(
                selected = selected, onClick = onClick, headlineContent = headline, modifier = rowModifier,
                enabled = enabled, onLongClick = onLongClick, overlineContent = overlineContent,
                supportingContent = supportingContent, leadingContent = leading, trailingContent = trailingInRow,
                shape = ListItemDefaults.shape(shape), colors = colors, scale = ListItemScale.None, border = border,
                interactionSource = interactionSource,
            )
        } else {
            androidx.tv.material3.ListItem(
                selected = selected, onClick = onClick, headlineContent = headline, modifier = rowModifier,
                enabled = enabled, onLongClick = onLongClick, overlineContent = overlineContent,
                supportingContent = supportingContent, leadingContent = leading, trailingContent = trailingInRow,
                shape = ListItemDefaults.shape(shape), colors = colors, scale = ListItemScale.None, border = border,
                interactionSource = interactionSource,
            )
        }
    }
}
