// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import tv.halko.app.ui.theme.ListItem
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvOutlinedButton
import tv.halko.app.ui.theme.TvSurface
import tv.halko.app.ui.theme.listRowFocus
import tv.halko.app.ui.theme.listRowSecondary
import tv.halko.app.ui.theme.listRowSurfaceBorder
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.text.font.FontWeight
import tv.halko.app.ui.theme.onMenuKey
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.iptv.PlaylistStatus
import tv.halko.app.provider.ConfigField
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.iptv.M3uSourceFactory
import tv.halko.app.provider.iptv.XtreamSourceFactory
import tv.halko.app.ui.live.AddPlaylistState
import tv.halko.app.ui.live.accountLine
import tv.halko.app.ui.live.LiveChannelRow
import tv.halko.app.ui.live.LiveGroup
import tv.halko.app.ui.live.LiveUiState
import tv.halko.app.ui.live.playlistKindLabel
import tv.halko.app.ui.live.progressAt
import tv.halko.app.ui.live.summary
import tv.halko.app.ui.live.timeRange

/**
 * Live TV: groups on the left, channels with what's on now and next. In guide (grid) mode the groups fold away so
 * the guide gets the width; Left at the guide's edge or its group button brings them back.
 */
@Composable
fun TvLiveTvScreen(
    state: LiveUiState,
    onSelectGroup: (LiveGroup) -> Unit,
    onPlay: (Channel) -> Unit,
    onPlayCatchup: (Channel, Programme) -> Unit,
    onToggleFavourite: (Channel) -> Unit,
    onAddPlaylist: () -> Unit,
    onToggleReminder: (Channel, Programme) -> Unit = { _, _ -> },
    onRefresh: () -> Unit = {},
    onHideChannel: (Channel) -> Unit = {},
    onChannelGroups: () -> Unit = {},
    onManageChannels: () -> Unit = {},
) {
    // The clock for progress bars and the guide's "now" line.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(CLOCK_TICK_MS - System.currentTimeMillis() % CLOCK_TICK_MS)
            now = System.currentTimeMillis()
        }
    }
    // Reload when the first programme on screen ends, so "now" and "next" move on by themselves.
    val nextChange = state.rows.mapNotNull { it.now?.endEpochMs }.filter { it > System.currentTimeMillis() }.minOrNull()
    LaunchedEffect(nextChange) {
        if (nextChange != null) {
            kotlinx.coroutines.delay(nextChange - System.currentTimeMillis() + 1_000)
            onRefresh()
        }
    }
    if (!state.hasPlaylists && !state.loading) {
        TvMessage("Live TV", "No playlists yet. Add an Xtream Codes account or an M3U playlist to watch live channels.", action = "Add a playlist", onAction = onAddPlaylist)
        return
    }

    // "Open the guide here" from the list shows the guide until Back, without changing the layout setting.
    var guideHere by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val grid = state.settings.guideGrid || guideHere
    var groupsOpen by remember { mutableStateOf(false) }
    var groupsHadFocus by remember { mutableStateOf(false) }
    var gridFocusTick by remember { mutableStateOf(0) }
    val selectedGroupFocus = remember { FocusRequester() }
    fun closeGroups() {
        groupsOpen = false
        groupsHadFocus = false
        gridFocusTick++
    }
    // The channel a menu sends focus to (the guide opened on it, or the one after a hidden channel), until the focus
    // lands there; else the one watched last.
    var menuFocusKey by remember { mutableStateOf<String?>(null) }
    // The channel "Open the guide here" was chosen on: Back to the list returns the focus to it.
    var guideOpenedOn by remember { mutableStateOf<String?>(null) }
    var listFocusTick by remember { mutableStateOf(0) }
    var groupFocusTick by remember { mutableStateOf(0) }
    val focusKey = menuFocusKey ?: state.currentKey
    // Another group: its own channel watched last takes the focus, not one a menu chose in the group before.
    LaunchedEffect(state.selected.key) { menuFocusKey = null }
    var menu by remember { mutableStateOf<LiveMenuTarget?>(null) }
    menu?.let { target ->
        TvLiveMenu(
            target = target,
            now = now,
            reminders = state.reminders,
            onDismiss = { menu = null },
            onPlay = onPlay,
            onPlayFromStart = onPlayCatchup,
            onToggleFavourite = onToggleFavourite,
            onToggleReminder = onToggleReminder,
            onChannelGroups = onChannelGroups,
            onManageChannels = onManageChannels,
            onOpenGuide = { channel ->
                menuFocusKey = tv.halko.app.ui.live.channelKey(channel)
                guideOpenedOn = menuFocusKey
                guideHere = true
            },
            onHide = { channel ->
                // Focus moves to the next channel (the previous one at the end) before this one leaves the list.
                val i = state.rows.indexOfFirst { it.channel == channel }
                val next = state.rows.getOrNull(i + 1) ?: state.rows.getOrNull(i - 1)
                if (next != null) {
                    menuFocusKey = tv.halko.app.ui.live.channelKey(next.channel)
                    if (grid) gridFocusTick++ else listFocusTick++
                } else {
                    // The only channel here: once it goes, only the groups can take the focus, so open them.
                    if (grid) groupsOpen = true
                    groupFocusTick++
                }
                onHideChannel(channel)
            },
        )
    }
    androidx.activity.compose.BackHandler(enabled = guideHere && !state.settings.guideGrid) {
        menuFocusKey = guideOpenedOn
        guideHere = false
    }
    androidx.activity.compose.BackHandler(enabled = grid && groupsOpen) { closeGroups() }
    LaunchedEffect(groupsOpen) { if (groupsOpen) runCatching { selectedGroupFocus.requestFocus() } }
    LaunchedEffect(groupFocusTick) { if (groupFocusTick > 0) focusSoon(selectedGroupFocus) }

    // The guide keeps a small left inset of its own, so it starts clear of the rail it tucks under.
    Row(Modifier.fillMaxSize().padding(start = RailContentOverlap, top = TvSafeVertical, bottom = TvSafeVertical)) {
        if (!grid || groupsOpen) {
            LazyColumn(
                modifier = Modifier
                    .width(220.dp)
                    .fillMaxHeight()
                    .padding(start = 16.dp)
                    // In the guide, the groups fold away again once focus leaves them.
                    .onFocusChanged {
                        if (it.hasFocus) {
                            groupsHadFocus = true
                        } else if (grid && groupsOpen && groupsHadFocus) {
                            groupsOpen = false
                            groupsHadFocus = false
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(vertical = TvFocusRoom),
                state = androidx.compose.foundation.lazy.rememberLazyListState(
                    initialFirstVisibleItemIndex = (state.groups.indexOfFirst { it.key == state.selected.key } - 3).coerceAtLeast(0),
                ),
            ) {
                items(state.groups, key = { it.key }) { group ->
                    val selected = group.key == state.selected.key
                    ListItem(
                        dense = true,
                        selected = selected,
                        onClick = {
                            onSelectGroup(group)
                            if (grid) closeGroups()
                        },
                        headlineContent = { Text(group.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        headlineStyle = MaterialTheme.typography.labelLarge,
                        opensBeside = true,
                        modifier = (if (selected) Modifier.focusRequester(selectedGroupFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused && group.key != state.selected.key) onSelectGroup(group) }
                            .onPreviewKeyEvent { e ->
                                // Right from the groups goes back into the guide.
                                if (grid && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                                    e.key == androidx.compose.ui.input.key.Key.DirectionRight
                                ) {
                                    closeGroups()
                                    true
                                } else {
                                    false
                                }
                            },
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
        } else {
            Spacer(Modifier.width(8.dp))
        }
        if (state.rows.isEmpty() && state.loading) {
            TvLoading(TvSkeleton.LIST)
        } else if (state.rows.isEmpty()) {
            Text("No channels in this group.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        } else if (grid) {
            TvGuideGrid(
                rows = state.rows,
                showNumbers = state.settings.showChannelNumbers,
                earliestMs = state.windowStartMs,
                onPlayLive = onPlay,
                onPlayCatchup = onPlayCatchup,
                onOpenMenu = { row, programme ->
                    menu = if (programme == null) LiveMenuTarget.ChannelMenu(row, inGuide = true) else LiveMenuTarget.ProgrammeMenu(row, programme)
                },
                reminders = state.reminders,
                onToggleReminder = onToggleReminder,
                now = now,
                groupTitle = state.selected.title,
                onOpenGroups = { groupsOpen = true },
                focusTick = gridFocusTick,
                groupsOpen = groupsOpen,
                currentKey = state.currentKey,
                focusKey = focusKey,
                onFocusUsed = { menuFocusKey = null },
            )
            return@Row
        }
        // The list starts on the channel being watched, as the guide does.
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        val currentFocus = remember { FocusRequester() }
        val currentIndex = state.rows.indexOfFirst { tv.halko.app.ui.live.channelKey(it.channel) == focusKey }
        // Once the focus is where a menu sent it, the channel watched last leads again.
        fun focusCurrent() {
            val landed = runCatching { currentFocus.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)
            if (landed) menuFocusKey = null
        }
        LaunchedEffect(state.currentKey, state.rows.isNotEmpty()) {
            if (currentIndex >= 0) {
                listState.scrollToItem((currentIndex - 3).coerceAtLeast(0))
                androidx.compose.runtime.withFrameNanos { }
                focusCurrent()
            }
        }
        // A menu moved focus (a channel hidden): only scroll when that channel is off screen.
        LaunchedEffect(listFocusTick) {
            if (listFocusTick == 0 || currentIndex < 0) return@LaunchedEffect
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == currentIndex }) listState.scrollToItem((currentIndex - 3).coerceAtLeast(0))
            androidx.compose.runtime.withFrameNanos { }
            focusCurrent()
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(end = TvSafeHorizontal),
            contentPadding = PaddingValues(top = TvFocusRoom, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            itemsIndexed(state.rows, key = { _, it -> "${it.channel.playlist.value}/${it.channel.id}" }) { index, row ->
                TvChannelRow(
                    row,
                    now,
                    showNumber = state.settings.showChannelNumbers,
                    onClick = { onPlay(row.channel) },
                    onLongClick = { menu = LiveMenuTarget.ChannelMenu(row, inGuide = false) },
                    modifier = if (index == currentIndex) Modifier.focusRequester(currentFocus) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun TvChannelRow(row: LiveChannelRow, now: Long, showNumber: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val rowFocus = tv.halko.app.ui.theme.LocalHalkoPalette.current.RowFocus
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    // A list row: the shared focused-row look, without the grow, since the row spans the screen.
    TvSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = colors.surface,
            contentColor = colors.onSurface,
            focusedContainerColor = rowFocus.fill,
            focusedContentColor = rowFocus.text,
            pressedContainerColor = rowFocus.fill,
            pressedContentColor = rowFocus.text,
        ),
        border = listRowSurfaceBorder(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
        interactionSource = interactionSource,
        modifier = modifier.onMenuKey(onLongClick).listRowFocus(focused, grow = false).fillMaxWidth().height(50.dp),
    ) {
        val text = androidx.tv.material3.LocalContentColor.current
        val secondary = listRowSecondary(focused)
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (showNumber) {
                Text(
                    row.channel.number?.toString() ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    color = secondary,
                    maxLines = 1,
                    modifier = Modifier.width(36.dp),
                )
            }
            Box(
                Modifier.size(width = 52.dp, height = 32.dp).background(colors.background, RoundedCornerShape(tv.halko.app.ui.theme.Radius.small)),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(model = row.channel.logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.padding(3.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.fillMaxWidth(0.34f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (row.favourite) {
                        Icon(Icons.Rounded.Star, contentDescription = "Favourite", tint = if (focused) text else colors.primary, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        row.channel.name,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (focused) FontWeight.SemiBold else null,
                        color = text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (row.channel.catchupDays > 0) CatchupLabel(row.channel.catchupDays, color = if (focused) text else colors.primary)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                val current = row.now
                Text(
                    current?.title ?: "No programme information",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (current != null) text else secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (current != null) {
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (focused) text.copy(alpha = 0.25f) else colors.border, RoundedCornerShape(1.dp))) {
                        Box(Modifier.fillMaxWidth(current.progressAt(now)).height(2.dp).background(if (focused) text else colors.primary, RoundedCornerShape(1.dp)))
                    }
                }
                row.next?.let {
                    Spacer(Modifier.height(3.dp))
                    Text("Next: ${it.title}", style = MaterialTheme.typography.labelSmall, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            row.now?.let {
                Spacer(Modifier.width(12.dp))
                Text(it.timeRange(), style = MaterialTheme.typography.labelSmall, color = secondary)
            }
        }
    }
}

/** Settings › Playlists. */
@Composable
fun TvPlaylistsScreen(
    playlists: List<SourceConfig>,
    status: Map<SourceId, PlaylistStatus>,
    onAdd: (kind: String) -> Unit,
    onRefresh: (SourceId) -> Unit,
    onRemove: (SourceId) -> Unit,
    pluginKinds: List<Pair<String, String>> = emptyList(),
    onRename: (SourceId, String) -> Unit = { _, _ -> },
    /** How playlists update: under the playlists, on the same page. */
    updating: List<tv.halko.app.ui.live.SettingRow> = emptyList(),
) {
    var pendingRemoval by remember { mutableStateOf<SourceId?>(null) }
    val now = remember(status) { System.currentTimeMillis() }
    val adds = listOf(XtreamSourceFactory.KIND to "Xtream Codes", M3uSourceFactory.KIND to "M3U playlist") + pluginKinds
    // Each playlist opens its own page with its actions.
    val rows = adds.map { (kind, name) -> tv.halko.app.ui.live.SettingRow("Add $name", "", sample = tv.halko.app.ui.live.logoFor(kind)) { onAdd(kind) } } + playlists.map { playlist ->
        val state = status[playlist.id] ?: PlaylistStatus()
        val summary = state.summary()
        val account = state.accountLine(now)
        // Only an end that is near (or just past) joins the line on the list; the rest waits on the playlist's page.
        val ending = account.takeIf { state.expiresEpochMs?.let { kotlin.math.abs(tv.halko.app.ui.live.daysUntil(it, now)) <= tv.halko.app.ui.live.ACCOUNT_WARN_DAYS } == true }
        tv.halko.app.ui.live.settingsGroup(
            tv.halko.app.ui.sources.shownName(playlist),
            listOfNotNull(
                tv.halko.app.ui.sources.customName(playlist).let { custom ->
                    tv.halko.app.ui.live.SettingRow(
                        "Name",
                        custom ?: playlist.displayName,
                        edit = tv.halko.app.ui.live.TextEdit(custom.orEmpty(), "Leave blank to use \"${playlist.displayName}\"") { onRename(playlist.id, it) },
                    )
                },
                tv.halko.app.ui.live.SettingRow("Update now", summary) { onRefresh(playlist.id) },
                account?.let {
                    tv.halko.app.ui.live.SettingRow("Account", it, detail = "As your provider gives it; read again at each update") { onRefresh(playlist.id) }
                },
                tv.halko.app.ui.live.SettingRow("Remove this playlist", if (pendingRemoval == playlist.id) "Press again to remove" else "") {
                    if (pendingRemoval == playlist.id) {
                        onRemove(playlist.id)
                        pendingRemoval = null
                    } else {
                        pendingRemoval = playlist.id
                    }
                },
            ),
            value = listOfNotNull(playlistKindLabel(playlist.factoryKind), ending, summary).joinToString(" · "),
            sample = tv.halko.app.ui.live.logoFor(playlist.factoryKind),
            key = "playlist:${playlist.id.value}",
        )
    }
    TvLiveSettingsScreen(
        title = "Playlists",
        rows = rows + updating,
        footer = if (playlists.isEmpty()) ({ TvPageNote("No playlists yet.") }) else null,
    )
}

/** Form built from a provider's [ConfigField]s (Xtream server/username/password, M3U URL…). */
@Composable
fun TvAddPlaylistScreen(
    title: String,
    fields: List<ConfigField>,
    state: AddPlaylistState,
    onSubmit: (Map<String, String>) -> Unit,
    onDone: () -> Unit,
    submitLabel: String = "Add playlist",
    help: tv.halko.app.provider.SetupHelp? = null,
    /** Offered under the address once the server there says it allows signing in with a code. */
    codeSignIn: tv.halko.app.ui.sources.CodeSignInOffer? = null,
    /** Servers on the home network, to fill in the address. */
    found: List<tv.halko.app.provider.FoundServer> = emptyList(),
) {
    val values = remember { mutableStateMapOf<String, String>() }
    val first = remember { FocusRequester() }
    val afterAddress = remember { FocusRequester() }
    // How many times a found server was chosen: the row goes, so the focus moves on to the next field.
    var picked by remember { mutableStateOf(0) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val ready = fields.filter { it.required }.all { !values[it.key].isNullOrBlank() }
    val addressField = fields.firstOrNull { it.kind == ConfigField.Kind.URL }
    val address = addressField?.let { values[it.key] }.orEmpty().trim()
    val codeAllowed = tv.halko.app.ui.sources.codeSignInAllowed(codeSignIn, address) { values.toMap() }

    LaunchedEffect(state) { if (state == AddPlaylistState.Added) onDone() }
    LaunchedEffect(picked) { if (picked > 0) focusSoon(afterAddress) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { TvPageTitle(title) }
        help?.let { item { tv.halko.app.ui.common.SetupHelpSteps(it, Modifier.widthIn(max = 760.dp)) } }
        fields.forEach { field ->
            item(key = field.key) {
                OutlinedTextField(
                    value = values[field.key].orEmpty(),
                    onValueChange = { values[field.key] = it },
                    label = { androidx.compose.material3.Text(field.label) },
                    supportingText = field.hint?.let { hint -> { androidx.compose.material3.Text(hint) } },
                    singleLine = true,
                    visualTransformation = if (field.kind == ConfigField.Kind.SECRET) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = when (field.kind) {
                            ConfigField.Kind.URL -> KeyboardType.Uri
                            ConfigField.Kind.SECRET -> KeyboardType.Password
                            ConfigField.Kind.NUMBER -> KeyboardType.Number
                            else -> KeyboardType.Text
                        },
                        autoCorrectEnabled = false,
                        // The keyboard's tick moves to the next field, and submits from the last.
                        imeAction = if (field == fields.last()) androidx.compose.ui.text.input.ImeAction.Done else androidx.compose.ui.text.input.ImeAction.Next,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) },
                        onDone = { if (ready && state != AddPlaylistState.Checking) onSubmit(values.toMap()) },
                    ),
                    modifier = Modifier.width(640.dp)
                        .then(if (field == fields.first()) Modifier.focusRequester(first) else Modifier)
                        .then(if (field == fields.getOrNull(fields.indexOf(addressField) + 1)) Modifier.focusRequester(afterAddress) else Modifier),
                )
            }
            // Under the address, so they never move it, and only until there is one.
            if (field == addressField && address.isEmpty() && found.isNotEmpty()) {
                item(key = "found-title") { Text(tv.halko.app.ui.sources.FOUND_SERVERS_TITLE, style = MaterialTheme.typography.titleMedium) }
                items(found, key = { "found:${it.address}" }) { server ->
                    ListItem(
                        selected = false,
                        onClick = {
                            values[field.key] = server.address.trimEnd('/')
                            picked++
                        },
                        headlineContent = { Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(tv.halko.app.ui.sources.shownAddress(server)) },
                        modifier = Modifier.width(640.dp),
                    )
                }
            }
            if (field == addressField && codeSignIn != null && codeAllowed != null) {
                item(key = "code-sign-in") { TvCodeSignInOffer(codeSignIn, codeAllowed, address) }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvButton(onClick = { onSubmit(values.toMap()) }, enabled = ready && state != AddPlaylistState.Checking) {
                    Text(if (state == AddPlaylistState.Checking) "Checking…" else submitLabel)
                }
                if (state is AddPlaylistState.Failed) {
                    Spacer(Modifier.width(16.dp))
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** Under a server's address: the button to sign in with a code, or a short note that the server has it off. */
@Composable
private fun TvCodeSignInOffer(offer: tv.halko.app.ui.sources.CodeSignInOffer, allowed: Boolean, address: String) {
    if (!allowed) {
        Text(offer.offNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        tv.halko.app.ui.theme.TvOutlinedButton(onClick = { offer.onStart(address) }) {
            Text(tv.halko.app.ui.sources.CodeSignInOffer.LABEL)
        }
        Spacer(Modifier.width(16.dp))
        Text(
            tv.halko.app.ui.sources.CodeSignInOffer.DETAIL,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 420.dp),
        )
    }
}

private const val CLOCK_TICK_MS = 30_000L
