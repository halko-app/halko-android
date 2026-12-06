// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceBorder
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ListItemDefaults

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

/**
 * The tv-material list row with Halko colours. Focused: a lift of the surface with the ivory focus ring. Selected: purple tint plus a
 * purple outline, so the current choice stands out even when focus is elsewhere.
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
) {
    val c = HalkoColors
    val shape = RoundedCornerShape(Radius.medium)
    val colors = ListItemDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = c.OnBackground,
            focusedContainerColor = c.FocusContainer,
            focusedContentColor = c.OnFocusContainer,
            pressedContainerColor = c.FocusContainer,
            pressedContentColor = c.OnFocusContainer,
            selectedContainerColor = c.PrimaryContainer,
            selectedContentColor = c.OnPrimaryContainer,
            focusedSelectedContainerColor = c.FocusContainer,
            focusedSelectedContentColor = c.OnFocusContainer,
            pressedSelectedContainerColor = c.FocusContainer,
            pressedSelectedContentColor = c.OnFocusContainer,
        )
    val border = ListItemDefaults.border(
        focusedBorder = Border(BorderStroke(FocusStyle.ring, c.Focus), shape = shape),
        selectedBorder = Border(BorderStroke(2.dp, c.Accent), shape = shape),
        focusedSelectedBorder = Border(BorderStroke(FocusStyle.ring, c.Focus), shape = shape),
    )
    if (dense) {
        androidx.tv.material3.DenseListItem(
            selected = selected, onClick = onClick, headlineContent = headlineContent, modifier = modifier,
            enabled = enabled, onLongClick = onLongClick, overlineContent = overlineContent,
            supportingContent = supportingContent, leadingContent = leadingContent, trailingContent = trailingContent,
            shape = ListItemDefaults.shape(shape), colors = colors, border = border,
        )
    } else {
        androidx.tv.material3.ListItem(
            selected = selected, onClick = onClick, headlineContent = headlineContent, modifier = modifier,
            enabled = enabled, onLongClick = onLongClick, overlineContent = overlineContent,
            supportingContent = supportingContent, leadingContent = leadingContent, trailingContent = trailingContent,
            shape = ListItemDefaults.shape(shape), colors = colors, border = border,
        )
    }
}
