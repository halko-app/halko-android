// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwitchAccount
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.ui.res.painterResource
import tv.halko.app.R
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.core.model.Profile
import tv.halko.app.ui.common.LogoBadges
import tv.halko.app.ui.common.LogoMarks
import tv.halko.app.data.update.AvailableUpdate
import tv.halko.app.data.update.UpdateState
import tv.halko.app.ui.navigation.TopLevel
import tv.halko.app.ui.theme.TvSurface

val RailCollapsedWidth = 44.dp

/** The menu floats: this gap keeps it off the screen's top, bottom and left edges. */
val RailGap = 10.dp
private val RailShape = RoundedCornerShape(18.dp)
private val RailExpandedWidth = 176.dp
private val RailItemHeight = 36.dp
private val RailIconSize = 20.dp
private val LogoTile = 32.dp
private val MenuWidth = 232.dp

/**
 * Where content starts beside the collapsed rail. Screens pad their left edge by [TvSafeHorizontal]; the rail
 * already keeps clear of the screen edge, so content tucks [RailContentOverlap] under it and the gap stays small.
 */
internal val RailContentOverlap = 16.dp
val RailContentStart = RailCollapsedWidth + RailGap - RailContentOverlap

/**
 * Collapsed: icons only. Focused: expands over the content with labels.
 * Focus entering the rail always lands on the current section (on the logo while Settings is open).
 *
 * The logo is the account button: OK opens a small menu beside it (switch profile, Settings, Notifications, and an
 * update when one is waiting); holding OK opens Who's watching. A bell on the logo says something is waiting (a new
 * notification, an update); the menu says what. Lines at the bottom
 * appear only when there is something to say: a server that can't be reached, an update downloading or installing.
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
    update: UpdateState = UpdateState.Idle,
    /** Installs [AvailableUpdate], from the logo menu. */
    onInstallUpdate: (AvailableUpdate) -> Unit = {},
    installedVersion: String = "",
    /** The active profile: its picture sits on the logo (with two or more profiles) and heads the logo menu. */
    profile: Profile? = null,
    profileCount: Int = 1,
    /** Who's watching; null hides the profile entries. */
    onProfiles: (() -> Unit)? = null,
    /** With one profile, the menu's "Profiles" opens Settings › Profiles instead. */
    onManageProfiles: () -> Unit = {},
    /** "Den is offline", at the bottom; null when every server answers. */
    serverStatus: String? = null,
    /** Unread notifications that came since the list was last opened. */
    newNotices: Int = 0,
    /** The profile has notifications: the logo menu offers them. */
    hasNotices: Boolean = false,
    onNotifications: () -> Unit = {},
    /** Seerr ended the profile's sign-in: the bell shows, and the logo menu offers to sign in again. */
    seerrEnded: Boolean = false,
    onSeerrSignIn: () -> Unit = {},
    /** "Den runs out in 5 days": the bell shows, and the logo menu's row opens the playlists. */
    playlistEnding: String? = null,
    onPlaylists: () -> Unit = {},
) {
    var menuOpen by remember { mutableStateOf(false) }
    var railFocused by remember { mutableStateOf(false) }
    // A mouse over the rail opens it, for the labels, as focus does.
    val pointer = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by pointer.collectIsHoveredAsState()
    val expanded = railFocused || menuOpen || hovered
    val edge = tv.halko.app.ui.theme.HalkoColors.Border
    val width by animateDpAsState(if (expanded) RailExpandedWidth else RailCollapsedWidth, androidx.compose.animation.core.tween(tv.halko.app.ui.common.Motion.QUICK), label = "railWidth")
    val background by animateColorAsState(
        // A raised panel in every theme, so its rounded shape reads against the page.
        tv.halko.app.ui.theme.LocalHalkoPalette.current.let { if (expanded) it.MenuOpen else it.Menu },
        androidx.compose.animation.core.tween(tv.halko.app.ui.common.Motion.QUICK),
        label = "railBackground",
    )

    // Settings lives in the logo menu, not in the list of sections.
    val main = items.filter { it != TopLevel.SETTINGS }
    val logoFocus = remember { FocusRequester() }
    var returnToLogo by remember { mutableStateOf(false) }
    LaunchedEffect(returnToLogo) {
        if (returnToLogo) {
            withFrameNanos { }
            runCatching { logoFocus.requestFocus() }
            returnToLogo = false
        }
    }

    Column(
        modifier = modifier
            .width(width)
            .clip(RailShape)
            .background(background, RailShape)
            .border(1.dp, edge, RailShape)
            .hoverable(pointer)
            .onFocusChanged {
                railFocused = it.hasFocus
                // The menu is a window of its own: the rail counts as focused while it is open.
                onFocusChanged(it.hasFocus || menuOpen)
            }
            // Entering from the content always lands on the current section, not the nearest icon.
            .focusProperties { onEnter = { runCatching { focusRequester.requestFocus() } } }
            .focusGroup()
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box {
            // An update waiting to be installed marks the logo, as does a new notification; an update downloading shows in
            // the status line instead.
            val ready = (update as? UpdateState.Available)?.update ?: (update as? UpdateState.NeedsPermission)?.update
            LogoButton(
                expanded = expanded,
                profile = profile.takeIf { profileCount > 1 },
                profileName = profile?.name,
                updatePending = ready != null,
                newNotices = newNotices,
                seerrEnded = seerrEnded,
                playlistEnding = playlistEnding,
                current = selected == TopLevel.SETTINGS,
                open = menuOpen,
                onOpen = { menuOpen = true },
                // Always the picker, even with one profile (it offers Add and Manage): a dialog takes the key's release,
                // where moving to another page would let the release click whatever is focused there.
                onHold = onProfiles,
                modifier = Modifier
                    .focusRequester(logoFocus)
                    .then(if (selected == TopLevel.SETTINGS) Modifier.focusRequester(focusRequester) else Modifier),
            )
            if (menuOpen) {
                LogoMenu(
                    profile = profile,
                    installedVersion = installedVersion,
                    update = ready,
                    profileEntry = onProfiles?.let { if (profileCount > 1) "Switch profile" else "Profiles" },
                    onClose = { back ->
                        menuOpen = false
                        if (back) returnToLogo = true else onFocusChanged(railFocused)
                    },
                    onProfiles = { if (profileCount > 1) onProfiles?.invoke() else onManageProfiles() },
                    onSettings = { onSelect(TopLevel.SETTINGS) },
                    newNotices = newNotices,
                    onNotifications = onNotifications.takeIf { hasNotices },
                    onSeerrSignIn = onSeerrSignIn.takeIf { seerrEnded },
                    playlistEnding = playlistEnding,
                    onPlaylists = onPlaylists,
                    onInstall = { ready?.let(onInstallUpdate) },
                )
            }
        }
        // Search stays directly under the logo, however few sections there are; the rest sit in the middle of the rail.
        main.filter { it == TopLevel.SEARCH }.forEach { item ->
            RailItem(item, item == selected, expanded, focusRequester, onSelect)
        }
        Spacer(Modifier.weight(1f))
        main.filter { it != TopLevel.SEARCH }.forEach { item ->
            RailItem(item, item == selected, expanded, focusRequester, onSelect)
        }
        Spacer(Modifier.weight(1f))
        serverStatus?.let { StatusLine(Icons.Rounded.CloudOff, it, expanded) }
        UpdateStatus(update, expanded)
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
    TvSurface(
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

/** Shown only while an update downloads or installs; not focusable. */
@Composable
private fun UpdateStatus(update: UpdateState, expanded: Boolean) {
    val text = when (update) {
        is UpdateState.Downloading -> "Updating " + (update.progress * 100).toInt().coerceIn(0, 100) + "%"
        is UpdateState.Installing -> "Installing update"
        else -> return
    }
    StatusLine(Icons.Rounded.SystemUpdate, text, expanded)
}

/** A line at the bottom of the rail that says something without asking anything: not focusable, read out whole. */
@Composable
private fun StatusLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, expanded: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(RailItemHeight)
            .padding(horizontal = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(RailIconSize))
        if (expanded) {
            Spacer(Modifier.width(12.dp))
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The Halko logo, the account button. Closed, the tile carries the profile's picture (bottom right) and, when anything
 * is waiting (new notifications, an update), one bell (top right, [LogoBadges]). Open, the profile's name sits beside
 * it, over the most pressing thing.
 */
@Composable
private fun LogoButton(
    expanded: Boolean,
    profile: Profile?,
    profileName: String?,
    updatePending: Boolean,
    newNotices: Int,
    seerrEnded: Boolean,
    playlistEnding: String?,
    /** Settings is the page on screen: the logo shows as the current section. */
    current: Boolean,
    /** The menu is open: the logo keeps the current look, so only the menu's row looks focused. */
    open: Boolean,
    onOpen: () -> Unit,
    onHold: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val marked = current || open
    val second = tv.halko.app.ui.common.NoticeWords.railLine(updatePending, newNotices, seerrEnded, playlistEnding)
    TvSurface(
        onClick = onOpen,
        onLongClick = onHold,
        modifier = modifier
            .fillMaxWidth()
            .height(RailItemHeight + 4.dp)
            .semantics(mergeDescendants = true) { contentDescription = listOfNotNull(profileName, second).joinToString(", ") },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (marked) colors.surfaceVariant else Color.Transparent,
            contentColor = if (marked) colors.primary else colors.onBackground,
            focusedContainerColor = if (open) colors.surfaceVariant else colors.onBackground,
            focusedContentColor = if (open) colors.primary else colors.background,
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp)) {
            Box(Modifier.size(LogoTile)) {
                Box(
                    modifier = Modifier
                        .size(LogoTile)
                        .background(tv.halko.app.ui.theme.HalkoColors.LogoGround, RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
                    contentAlignment = Alignment.Center,
                ) {
                    // The adaptive-icon foreground keeps the mark in its central 66dp of 108dp.
                    Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(LogoTile))
                }
                profile?.let {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = 3.dp, y = 3.dp)
                            .background(tv.halko.app.ui.theme.HalkoColors.LogoGround, androidx.compose.foundation.shape.CircleShape)
                            .padding(1.dp),
                    ) { tv.halko.app.ui.profiles.ProfileAvatar(it, 14.dp) }
                }
                LogoBadges(LogoMarks(attention = playlistEnding != null, notices = newNotices > 0 || seerrEnded, update = updatePending), size = 14.dp, outset = 4.dp)
            }
            if (expanded) {
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(profileName ?: "Halko", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(second, style = MaterialTheme.typography.bodySmall, color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1)
                }
            }
        }
    }
}

/**
 * The logo's menu, beside the open rail and level with the logo: a heading (picture, name, installed version), then
 * the profile entry, Settings (where focus starts), then a row for each kind of thing waiting, only while it exists:
 * Notifications (when there are any) and the update. Back or Left closes it.
 */
@Composable
private fun LogoMenu(
    profile: Profile?,
    installedVersion: String,
    update: AvailableUpdate?,
    profileEntry: String?,
    /** true when closed with Back or Left, so focus goes back to the logo. */
    onClose: (back: Boolean) -> Unit,
    onProfiles: () -> Unit,
    onSettings: () -> Unit,
    newNotices: Int,
    /** Null when there are none: the row shows only while there is something to open. */
    onNotifications: (() -> Unit)?,
    /** Null unless Seerr ended the profile's sign-in. */
    onSeerrSignIn: (() -> Unit)?,
    /** "Den runs out in 5 days"; null unless a playlist account ends soon. */
    playlistEnding: String?,
    onPlaylists: () -> Unit,
    onInstall: () -> Unit,
) {
    val palette = tv.halko.app.ui.theme.LocalHalkoPalette.current
    val settingsFocus = remember { FocusRequester() }
    // From the logo row's left edge: past the open rail, with a small gap.
    val x = with(LocalDensity.current) { (RailExpandedWidth + 4.dp).roundToPx() }
    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(x, 0),
        onDismissRequest = { onClose(true) },
        properties = PopupProperties(focusable = true),
    ) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { settingsFocus.requestFocus() }
        }
        Column(
            modifier = Modifier
                .width(MenuWidth)
                .clip(RailShape)
                .background(palette.MenuOpen, RailShape)
                .border(1.dp, tv.halko.app.ui.theme.HalkoColors.Border, RailShape)
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) {
                        onClose(true)
                        true
                    } else {
                        false
                    }
                }
                .focusGroup()
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                profile?.let {
                    tv.halko.app.ui.profiles.ProfileAvatar(it, 28.dp)
                    Spacer(Modifier.width(12.dp))
                }
                Column {
                    Text(profile?.name ?: "Halko", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (installedVersion.isNotEmpty()) {
                        Text("Halko $installedVersion", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
            profileEntry?.let { label ->
                MenuRow(Icons.Rounded.SwitchAccount, label, null) { onClose(false); onProfiles() }
            }
            MenuRow(Icons.Rounded.Settings, "Settings", null, Modifier.focusRequester(settingsFocus)) { onClose(false); onSettings() }
            onNotifications?.let { open ->
                MenuRow(Icons.Rounded.Notifications, "Notifications", tv.halko.app.ui.common.NoticeWords.newCount(newNotices)) { onClose(false); open() }
            }
            onSeerrSignIn?.let { signIn ->
                MenuRow(Icons.AutoMirrored.Rounded.Login, tv.halko.app.ui.common.NoticeWords.SEERR_SIGN_IN, "Your sign-in has ended") { onClose(false); signIn() }
            }
            playlistEnding?.let { words ->
                MenuRow(Icons.Rounded.LiveTv, words, tv.halko.app.ui.common.NoticeWords.PLAYLIST_ENDING_DETAIL) { onClose(false); onPlaylists() }
            }
            update?.let {
                MenuRow(Icons.Rounded.SystemUpdate, "Install update", "Halko " + it.version, gold = true) { onClose(false); onInstall() }
            }
        }
    }
}

/** A row of the logo menu. It takes the rail's look (a solid focus fill, no bar), as the menu is part of the rail. */
@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    detail: String?,
    modifier: Modifier = Modifier,
    /** The update row: its icon sits on a near-black disc, the only place gold is used, so it reads in every theme. */
    gold: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    TvSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(if (detail != null) 48.dp else RailItemHeight + 4.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = colors.onSurfaceVariant,
            focusedContainerColor = colors.onBackground,
            focusedContentColor = colors.background,
        ),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (gold) {
                Box(Modifier.size(28.dp).background(tv.halko.app.ui.theme.HalkoColors.LogoTile, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = tv.halko.app.ui.theme.HalkoColors.Update, modifier = Modifier.size(18.dp))
                }
            } else {
                Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(RailIconSize))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1) }
            }
        }
    }
}
