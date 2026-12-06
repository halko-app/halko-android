// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import tv.halko.app.R
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tv.halko.app.ui.navigation.TopLevel

val RailCollapsedWidth = 44.dp

/** The menu floats: this gap keeps it off the screen's top, bottom and left edges. */
val RailGap = 10.dp
private val RailShape = RoundedCornerShape(18.dp)
private val RailExpandedWidth = 176.dp
private val RailItemHeight = 36.dp
private val RailIconSize = 20.dp

/**
 * Where content starts beside the collapsed rail. Screens pad their left edge by [TvSafeHorizontal]; the rail
 * already keeps clear of the screen edge, so content tucks [RailContentOverlap] under it and the gap stays small.
 */
internal val RailContentOverlap = 16.dp
val RailContentStart = RailCollapsedWidth + RailGap - RailContentOverlap

/**
 * Collapsed: icons only. Focused: expands over the content with labels.
 * Focus entering the rail always lands on the current section.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvNavRail(
    items: List<TopLevel>,
    selected: TopLevel,
    onSelect: (TopLevel) -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Shows a yellow "Update available" entry above Settings. */
    updateAvailable: Boolean = false,
    onUpdate: () -> Unit = {},
    /** The active profile, shown beside the logo when the rail is open. */
    profileName: String? = null,
    /** The logo opens the profile popup. */
    onProfiles: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val light = tv.halko.app.ui.theme.LocalHalkoPalette.current.isLight
    val edge = tv.halko.app.ui.theme.HalkoColors.Border
    val width by animateDpAsState(if (expanded) RailExpandedWidth else RailCollapsedWidth, androidx.compose.animation.core.tween(tv.halko.app.ui.common.Motion.QUICK), label = "railWidth")
    val background by animateColorAsState(
        // A raised panel in every theme, so its rounded shape reads against the page.
        tv.halko.app.ui.theme.LocalHalkoPalette.current.let { if (expanded) it.MenuOpen else it.Menu },
        androidx.compose.animation.core.tween(tv.halko.app.ui.common.Motion.QUICK),
        label = "railBackground",
    )

    val main = items.filter { it != TopLevel.SETTINGS }
    val footer = items.filter { it == TopLevel.SETTINGS }

    Column(
        modifier = modifier
            .width(width)
            .clip(RailShape)
            .background(background, RailShape)
            .border(1.dp, edge, RailShape)
            .onFocusChanged {
                expanded = it.hasFocus
                onFocusChanged(it.hasFocus)
            }
            // Entering from the content always lands on the current section, not the nearest icon.
            .focusProperties { onEnter = { runCatching { focusRequester.requestFocus() } } }
            .focusGroup()
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // The logo sits at the top and Settings at the bottom, near the edges; the sections are grouped between them.
        Wordmark(expanded, profileName, onProfiles)
        Spacer(Modifier.weight(1f))
        main.forEach { item ->
            RailItem(item, item == selected, expanded, focusRequester, onSelect)
        }
        Spacer(Modifier.weight(1f))
        if (updateAvailable) UpdateItem(expanded, onUpdate)
        footer.forEach { item ->
            RailItem(item, item == selected, expanded, focusRequester, onSelect)
        }
    }
}

@Composable
private fun RailItem(
    item: TopLevel,
    isSelected: Boolean,
    expanded: Boolean,
    selectedFocusRequester: FocusRequester,
    onSelect: (TopLevel) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { onSelect(item) },
        modifier = Modifier
            .fillMaxWidth()
            .height(RailItemHeight)
            .then(if (isSelected) Modifier.focusRequester(selectedFocusRequester) else Modifier),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (isSelected) colors.surfaceVariant else Color.Transparent,
            contentColor = if (isSelected) colors.primary else colors.onSurfaceVariant,
            focusedContainerColor = colors.onBackground,
            focusedContentColor = colors.background,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(item.icon, contentDescription = item.label, modifier = Modifier.size(RailIconSize))
            if (expanded) {
                Spacer(Modifier.width(12.dp))
                Text(item.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            }
        }
    }
}

/** Update-ready badge: yellow so it stands out from the rail's neutral icons. */
@Composable
private fun UpdateItem(expanded: Boolean, onClick: () -> Unit) {
    val UpdateYellow = tv.halko.app.ui.theme.HalkoColors.Update
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(RailItemHeight),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = UpdateYellow.copy(alpha = 0.16f),
            contentColor = UpdateYellow,
            focusedContainerColor = UpdateYellow,
            focusedContentColor = Color(0xFF1A1400),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.SystemUpdate, contentDescription = "Update available", modifier = Modifier.size(RailIconSize))
            if (expanded) {
                Spacer(Modifier.width(12.dp))
                Text("Update available", style = MaterialTheme.typography.titleSmall, maxLines = 1)
            }
        }
    }
}


/** The Halko logo; a button that opens the profile popup, with the active profile beside it when open. */
@Composable
private fun Wordmark(expanded: Boolean, profileName: String?, onProfiles: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { onProfiles?.invoke() },
        enabled = onProfiles != null,
        modifier = Modifier.fillMaxWidth().height(RailItemHeight + 4.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = colors.onBackground,
            focusedContainerColor = colors.onBackground,
            focusedContentColor = colors.background,
            disabledContainerColor = Color.Transparent,
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp)) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(colorResource(R.color.ic_launcher_background), RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
                contentAlignment = Alignment.Center,
            ) {
                // The adaptive-icon foreground keeps the mark in its central 66dp of 108dp.
                Image(
                    painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = if (onProfiles != null) "Switch profile" else null,
                    modifier = Modifier.size(32.dp),
                )
            }
            if (expanded) {
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        profileName ?: "Halko",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    if (onProfiles != null) {
                        Text("Switch profile", style = MaterialTheme.typography.labelSmall, color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1)
                    }
                }
            }
        }
    }
}
