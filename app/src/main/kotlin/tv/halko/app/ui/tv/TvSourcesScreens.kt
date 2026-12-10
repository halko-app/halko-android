// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.runtime.Composable
import tv.halko.app.ui.live.SettingRow
import tv.halko.app.ui.live.settingsGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Checkbox
import androidx.tv.material3.Icon
import tv.halko.app.ui.theme.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig
import tv.halko.app.ui.sources.LinkState
import tv.halko.app.ui.sources.kindLabel
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvOutlinedButton

@Composable
fun TvSourcesScreen(
    sources: List<SourceConfig>,
    onAdd: (kind: String) -> Unit,
    onRemove: (SourceId) -> Unit,
    onSwitchUser: (SourceId) -> Unit,
    onRename: (SourceId, String) -> Unit = { _, _ -> },
    /** Whether a server can have a second address, what happened to it just now, and changing it. */
    takesSecondAddress: (SourceConfig) -> Boolean = { false },
    secondNotes: Map<SourceId, String> = emptyMap(),
    onSecondAddress: (SourceId, String) -> Unit = { _, _ -> },
    onPriority: () -> Unit = {},
    /** Other built-in source types as (kind, display name). */
    pluginKinds: List<Pair<String, String>> = emptyList(),
    /** Every server's libraries with their side menu places, in priority order. */
    libraries: List<tv.halko.app.data.sections.PlacedLibrary> = emptyList(),
    onPlace: (library: String, tv.halko.app.data.sections.Placement) -> Unit = { _, _ -> },
    onRefresh: () -> Unit = {},
) {
    // Removal needs a second press so a stray click can't drop a server.
    var pendingRemoval by remember { mutableStateOf<SourceId?>(null) }
    // One entry for adding, opening a list of server types.
    val add = settingsGroup(
        "Add a server",
        tv.halko.app.ui.sources.serverTypeChoices(pluginKinds).map { (kind, name) ->
            SettingRow(name, "", sample = tv.halko.app.ui.live.logoFor(kind)) { onAdd(kind) }
        },
        value = "Choose the type",
    )
    // Each server opens its own page with its actions.
    val priority = if (sources.size > 1) {
        listOf(SettingRow("Server priority", "Which server's copy plays first  ›") { onPriority() })
    } else {
        emptyList()
    }
    // It reads every server again, so it sits on this page, not inside one server.
    val refresh = if (sources.isNotEmpty()) listOf(SettingRow("Refresh libraries", "Read every server's libraries again now") { onRefresh() }) else emptyList()
    val rows = listOf(add) + priority + refresh + sources.mapIndexed { index, source ->
        val custom = tv.halko.app.ui.sources.customName(source)
        settingsGroup(
            tv.halko.app.ui.sources.shownName(source),
            listOfNotNull(
                SettingRow(
                    "Name",
                    custom ?: source.displayName,
                    edit = tv.halko.app.ui.live.TextEdit(custom.orEmpty(), "Leave blank to use \"${source.displayName}\"") { onRename(source.id, it) },
                ),
                librariesGroup(libraries.filter { it.library.ref.source == source.id }, onPlace),
                SettingRow(
                    "Second address",
                    tv.halko.app.ui.sources.secondAddress(source) ?: "None",
                    detail = secondNotes[source.id] ?: tv.halko.app.ui.sources.SECOND_ADDRESS_HELP,
                    edit = tv.halko.app.ui.live.TextEdit(
                        tv.halko.app.ui.sources.savedSecondAddress(source).orEmpty(),
                        "Such as https://media.example.com. Leave blank for none.",
                    ) { onSecondAddress(source.id, it) },
                ).takeIf { takesSecondAddress(source) },
                SettingRow("Switch user", "Choose who's watching on this server") { onSwitchUser(source.id) },
                SettingRow("Remove this server", if (pendingRemoval == source.id) "Press again to remove" else "") {
                    if (pendingRemoval == source.id) {
                        onRemove(source.id)
                        pendingRemoval = null
                    } else {
                        pendingRemoval = source.id
                    }
                },
            ),
            value = if (sources.size > 1) "Priority ${index + 1} · ${kindLabel(source.factoryKind)}" else kindLabel(source.factoryKind),
            sample = tv.halko.app.ui.live.logoFor(source.factoryKind),
            key = "server:${source.id.value}",
        )
    }
    TvLiveSettingsScreen(
        title = "Media servers",
        rows = rows,
        footer = {
            TvPageNote((if (sources.isEmpty()) "No servers yet. " else "") + tv.halko.app.ui.about.Notices.ADD_SOURCE)
        },
    )
}

/** The servers a sign-in found: OK ticks one, then Add. */
@Composable
private fun TvServerChoice(state: LinkState.Choose, onToggle: (String) -> Unit, onConfirm: () -> Unit) {
    val first = remember { FocusRequester() }
    val ready = tv.halko.app.ui.sources.ServerOffers.chosen(state.offers, state.picked).isNotEmpty()
    Text("Choose the servers to add", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
    Spacer(Modifier.height(16.dp))
    LazyColumn(Modifier.widthIn(max = 560.dp).heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = TvFocusRoom)) {
        itemsIndexed(state.offers, key = { _, o -> o.config.id.value }) { i, offer ->
            val id = offer.config.id.value
            ListItem(
                selected = false,
                onClick = { if (!offer.added) onToggle(id) },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                leadingContent = { tv.halko.app.ui.common.ServerKindLogo(offer.config.factoryKind, 32.dp) },
                headlineContent = { Text(offer.config.displayName) },
                supportingContent = { Text(if (offer.added) "Already added" else offer.detail) },
                trailingContent = { Checkbox(checked = offer.added || id in state.picked, onCheckedChange = null) },
            )
        }
    }
    Spacer(Modifier.height(20.dp))
    TvButton(onClick = onConfirm, enabled = ready) { Text(if (ready) "Add" else "Tick a server to add") }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** A server's libraries: OK on one steps its place through Automatic, Movies or TV Shows, each section and Hidden. */
private fun librariesGroup(
    libraries: List<tv.halko.app.data.sections.PlacedLibrary>,
    onPlace: (String, tv.halko.app.data.sections.Placement) -> Unit,
): SettingRow = settingsGroup(
    "Libraries",
    libraries.map { lib ->
        SettingRow(
            lib.library.title,
            tv.halko.app.data.sections.PlaceChoices.label(lib),
            key = lib.key,
            detail = tv.halko.app.data.sections.PlaceChoices.detail(lib),
        ) { onPlace(lib.key, tv.halko.app.data.sections.PlaceChoices.next(lib.chosen)) }
    },
    note = tv.halko.app.data.sections.PlaceChoices.NOTE,
    value = when (libraries.size) {
        0 -> "None found yet"
        1 -> "1 library"
        else -> "${libraries.size} libraries"
    },
)

@Composable
fun TvLinkScreen(
    title: String,
    state: LinkState,
    onRetry: () -> Unit,
    onDone: () -> Unit,
    onToggle: (String) -> Unit = {},
    onConfirm: () -> Unit = {},
) {
    val action = remember { FocusRequester() }
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TvPageTitle(title)
        Spacer(Modifier.height(32.dp))
        when (state) {
            LinkState.Starting -> Text("Getting a code…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            is LinkState.ShowCode -> if (state.instructions != null) {
                Text(
                    state.instructions,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.widthIn(max = 640.dp),
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    state.code,
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    "This screen updates automatically once the code is approved.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "On your phone or computer, go to",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    state.url.removePrefix("https://").removePrefix("http://"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(24.dp))
                Text("and enter", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text(
                    state.code,
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    "This screen updates automatically once you've signed in.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is LinkState.Choose -> TvServerChoice(state, onToggle, onConfirm)
            is LinkState.Linked -> {
                Text(
                    tv.halko.app.ui.sources.linkedTitle(state),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                state.note?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(24.dp))
                TvButton(onClick = onDone, modifier = Modifier.focusRequester(action)) { Text("Done") }
                LaunchedEffect(Unit) { runCatching { action.requestFocus() } }
            }
            LinkState.Expired -> {
                Text("This code has expired.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(24.dp))
                TvButton(onClick = onRetry, modifier = Modifier.focusRequester(action)) { Text("Get a new code") }
                LaunchedEffect(Unit) { runCatching { action.requestFocus() } }
            }
            is LinkState.Failed -> {
                Text(state.message, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(24.dp))
                TvButton(onClick = onRetry, modifier = Modifier.focusRequester(action)) { Text("Try again") }
                LaunchedEffect(Unit) { runCatching { action.requestFocus() } }
            }
        }
    }
}
