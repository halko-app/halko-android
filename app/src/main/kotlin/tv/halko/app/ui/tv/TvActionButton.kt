// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.TvSurface

/**
 * A round icon button whose label slides out when it has focus, so a row of actions stays compact. [active] tints
 * the icon with the accent (on the watchlist, watched, rated). A button on its own can keep its label in view
 * ([labelAtRest]), and say what pressing it will do once focused ([focusedLabel], [focusedIcon]): "In my services"
 * at rest, "Remove from my services" on focus.
 */
@Composable
fun TvActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    labelAtRest: Boolean = false,
    focusedLabel: String? = null,
    focusedIcon: ImageVector? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    // Real focus only: a mouse lights the button up as focus does, but a button that grew under it would push the next one away.
    var focused by remember { mutableStateOf(false) }
    val hovered by interaction.collectIsHoveredAsState()
    val shownLabel = if (focused) focusedLabel ?: label else label
    val shownIcon = if (focused) focusedIcon ?: icon else icon
    TvSurface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.height(ActionHeight).animateContentSize(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f),
            contentColor = if (active) HalkoColors.Primary else MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = HalkoColors.Focus,
            focusedContentColor = HalkoColors.OnFocus,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(ActionHeight).widthIn(min = ActionHeight).padding(horizontal = 10.dp),
        ) {
            // With its label always in view, the label is what a screen reader says.
            Icon(shownIcon, contentDescription = if (labelAtRest) null else shownLabel, modifier = Modifier.size(20.dp))
            if (hovered && !focused && !labelAtRest) NameBelow(label)
            AnimatedVisibility(
                visible = focused || labelAtRest,
                enter = fadeIn() + expandHorizontally(),
                exit = fadeOut() + shrinkHorizontally(),
            ) {
                Text(shownLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(start = 8.dp, end = 4.dp))
            }
        }
    }
}

/** An icon button's name under a mouse, drawn below it without moving anything. */
@Composable
private fun NameBelow(label: String) {
    val below = with(LocalDensity.current) { (ActionHeight + 4.dp).roundToPx() }
    Popup(alignment = Alignment.TopCenter, offset = IntOffset(0, below), properties = PopupProperties(focusable = false)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(tv.halko.app.ui.theme.Radius.small))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** Height of [TvActionButton] and of the full Play button beside it. */
val ActionHeight = 40.dp

/**
 * A compact chip for tabs, sorts and filters: tinted when [selected], filled with the accent on focus. [menu] adds
 * a small arrow for chips that open a list.
 */
@Composable
fun TvChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    menu: Boolean = false,
    /** A server type whose logo goes before the label (library tabs, "Available on"). */
    serverKind: String? = null,
) {
    TvSurface(
        onClick = onClick,
        modifier = modifier.height(ChipHeight),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) HalkoColors.PrimaryContainer else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
            contentColor = if (selected) HalkoColors.OnPrimaryContainer else MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = HalkoColors.Focus,
            focusedContentColor = HalkoColors.OnFocus,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(ChipHeight).padding(start = 14.dp, end = if (menu) 8.dp else 14.dp),
        ) {
            if (selected && !menu) {
                Icon(androidx.compose.material.icons.Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
            }
            serverKind?.let { kind ->
                tv.halko.app.ui.common.ServerKindLogo(kind)
                androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            if (menu) {
                Icon(androidx.compose.material.icons.Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private val ChipHeight = 32.dp

/**
 * A library tab: the server type's logo on the left, then the library's name over the server's name. The merged
 * "All servers" tab has neither, so it's the name alone; every tab in the row is the same height.
 */
@Composable
fun TvLibraryTab(title: String, server: String?, kind: String?, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TvSurface(
        onClick = onClick,
        modifier = modifier.height(LibraryTabHeight),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) HalkoColors.PrimaryContainer else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
            contentColor = if (selected) HalkoColors.OnPrimaryContainer else MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = HalkoColors.Focus,
            focusedContentColor = HalkoColors.OnFocus,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(LibraryTabHeight).padding(horizontal = 14.dp),
        ) {
            kind?.let {
                tv.halko.app.ui.common.ServerKindLogo(it, 28.dp)
                androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
            }
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                server?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.72f),
                    )
                }
            }
        }
    }
}

private val LibraryTabHeight = 44.dp
