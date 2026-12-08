// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.SwitchAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.halko.app.provider.SourceConfig
import tv.halko.app.core.model.SourceId
import tv.halko.app.ui.sources.LinkState
import tv.halko.app.ui.sources.kindLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title) },
        // The outer shell Scaffold already applies the system bar insets.
        windowInsets = WindowInsets(0),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
        },
    )
}

@Composable
fun MobileSourcesScreen(
    sources: List<SourceConfig>,
    onAdd: (kind: String) -> Unit,
    onRemove: (SourceId) -> Unit,
    onRename: (SourceId, String) -> Unit = { _, _ -> },
    onSwitchUser: (SourceId) -> Unit,
    onBack: () -> Unit,
    pluginKinds: List<Pair<String, String>> = emptyList(),
    onPriority: () -> Unit = {},
    onLibraries: () -> Unit = {},
) {
    var confirmRemove by remember { mutableStateOf<SourceConfig?>(null) }
    var renaming by remember { mutableStateOf<SourceConfig?>(null) }
    var choosingType by remember { mutableStateOf(false) }

    Scaffold(contentWindowInsets = WindowInsets(0), topBar = { BackTopBar("Media servers", onBack) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { choosingType = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Add a server")
                    }
                    if (sources.size > 1) {
                        OutlinedButton(onClick = onPriority, modifier = Modifier.fillMaxWidth()) { Text("Server priority") }
                    }
                    if (sources.isNotEmpty()) {
                        OutlinedButton(onClick = onLibraries, modifier = Modifier.fillMaxWidth()) { Text("Libraries") }
                    }
                    Text(
                        tv.halko.app.ui.about.Notices.ADD_SOURCE,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(sources, key = { it.id.value }) { source ->
                ListItem(
                    headlineContent = { Text(tv.halko.app.ui.sources.shownName(source)) },
                    modifier = Modifier.clickable { renaming = source },
                    supportingContent = {
                        val at = sources.indexOf(source) + 1
                        Text(if (sources.size > 1) "Priority $at · ${kindLabel(source.factoryKind)}" else kindLabel(source.factoryKind))
                    },
                    leadingContent = {
                        if (tv.halko.app.ui.common.Integration.forKind(source.factoryKind) != null) tv.halko.app.ui.common.ServerKindLogo(source.factoryKind, 24.dp)
                        else Icon(Icons.Rounded.Dns, contentDescription = null)
                    },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { onSwitchUser(source.id) }) {
                                Icon(Icons.Rounded.SwitchAccount, contentDescription = "Switch user on ${tv.halko.app.ui.sources.shownName(source)}")
                            }
                            IconButton(onClick = { confirmRemove = source }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Remove ${tv.halko.app.ui.sources.shownName(source)}")
                            }
                        }
                    },
                )
                HorizontalDivider()
            }
        }
    }

    if (choosingType) {
        AlertDialog(
            onDismissRequest = { choosingType = false },
            title = { Text("Add a server") },
            text = {
                Column {
                    tv.halko.app.ui.sources.serverTypeChoices(pluginKinds).forEach { (kind, name) ->
                        ListItem(
                            headlineContent = { Text(name) },
                            leadingContent = { tv.halko.app.ui.live.logoFor(kind)?.invoke() ?: Icon(Icons.Rounded.Dns, contentDescription = null) },
                            modifier = Modifier.clickable {
                                choosingType = false
                                onAdd(kind)
                            },
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosingType = false }) { Text("Cancel") } },
        )
    }
    renaming?.let { source ->
        MobileRenameDialog(source, onSave = { onRename(source.id, it) }, onDismiss = { renaming = null })
    }
    confirmRemove?.let { source ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove ${tv.halko.app.ui.sources.shownName(source)}?") },
            text = { Text("Its content will no longer appear in Halko. You can add it again later.") },
            confirmButton = {
                TextButton(onClick = {
                    onRemove(source.id)
                    confirmRemove = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun MobileLinkScreen(
    kind: String,
    state: LinkState,
    onRetry: () -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
    onToggle: (String) -> Unit = {},
    onConfirm: () -> Unit = {},
) {
    val uriHandler = LocalUriHandler.current
    Scaffold(contentWindowInsets = WindowInsets(0), topBar = { BackTopBar("Sign in to ${kindLabel(kind)}", onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (state) {
                LinkState.Starting -> Text("Getting a code…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                is LinkState.ShowCode -> if (state.instructions != null) {
                    Text(state.instructions, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Text(state.code, fontSize = 48.sp, fontWeight = FontWeight.Bold, letterSpacing = 8.sp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "This screen updates automatically once the code is approved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    Text("Go to ${state.url.removePrefix("https://").removePrefix("http://")} and enter", textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Text(state.code, fontSize = 48.sp, fontWeight = FontWeight.Bold, letterSpacing = 8.sp)
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = { uriHandler.openUri(state.url) }) { Text("Open ${state.url.removePrefix("https://").removePrefix("http://")}") }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "This screen updates automatically once you've signed in.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                is LinkState.Choose -> {
                    val ready = tv.halko.app.ui.sources.ServerOffers.chosen(state.offers, state.picked).isNotEmpty()
                    Text("Choose the servers to add", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(16.dp))
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(state.offers.size, key = { state.offers[it].config.id.value }) { i ->
                            val offer = state.offers[i]
                            val id = offer.config.id.value
                            ListItem(
                                modifier = Modifier.toggleable(
                                    value = offer.added || id in state.picked,
                                    enabled = !offer.added,
                                    role = androidx.compose.ui.semantics.Role.Checkbox,
                                ) { onToggle(id) },
                                leadingContent = { tv.halko.app.ui.common.ServerKindLogo(offer.config.factoryKind, 32.dp) },
                                headlineContent = { Text(offer.config.displayName) },
                                supportingContent = { Text(if (offer.added) "Already added" else offer.detail) },
                                trailingContent = {
                                    androidx.compose.material3.Checkbox(checked = offer.added || id in state.picked, onCheckedChange = null, enabled = !offer.added)
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onConfirm, enabled = ready) { Text(if (ready) "Add" else "Tick a server to add") }
                }
                is LinkState.Linked -> {
                    Text("Added ${state.serverNames.joinToString()}", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    state.note?.let {
                        Spacer(Modifier.height(12.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = onDone) { Text("Done") }
                }
                LinkState.Expired -> {
                    Text("This code has expired.", textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = onRetry) { Text("Get a new code") }
                }
                is LinkState.Failed -> {
                    Text(state.message, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = onRetry) { Text("Try again") }
                }
            }
        }
    }
}

/** Renames a server or playlist: tapping its row. Blank goes back to its default name ([SourceConfig.displayName]). */
@Composable
fun MobileRenameDialog(config: tv.halko.app.provider.SourceConfig, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(tv.halko.app.ui.sources.customName(config).orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Name") },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text(config.displayName) },
                supportingText = { Text("Leave blank to use \"${config.displayName}\"") },
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
