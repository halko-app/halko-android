// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.sections.PlaceChoices
import tv.halko.app.data.sections.Placement
import tv.halko.app.data.sections.PlacedLibrary
import tv.halko.app.provider.SourceConfig
import tv.halko.app.ui.common.ServerKindLogo

/** Every server's libraries with a switch for whether each is loaded. */
@Composable
fun MobileLibrariesScreen(
    servers: List<SourceConfig>,
    libraries: List<PlacedLibrary>?,
    warning: String?,
    onLoaded: (PlacedLibrary, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(contentWindowInsets = WindowInsets(0), topBar = { BackTopBar("Libraries", onBack) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Text(
                    warning ?: "A library that is switched off isn't loaded, which saves memory and loading time. Search still finds its titles.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (warning != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            if (libraries == null) {
                item { Text("Reading your libraries…", Modifier.padding(16.dp)) }
                return@LazyColumn
            }
            servers.forEach { server ->
                val theirs = libraries.filter { it.library.ref.source == server.id }
                if (theirs.isEmpty()) return@forEach
                item(key = "server:${server.id.value}") { ServerHeading(server) }
                items(theirs, key = { it.key }) { library ->
                    val on = library.resolved != Placement.Off
                    ListItem(
                        modifier = Modifier.toggleable(value = on, role = Role.Switch) { onLoaded(library, it) },
                        headlineContent = { Text(library.library.title) },
                        supportingContent = {
                            Text(
                                when {
                                    !on -> "Not loaded"
                                    library.titles == null -> "Loading…"
                                    else -> PlaceChoices.titles(library.titles)
                                },
                            )
                        },
                        trailingContent = { Switch(checked = on, onCheckedChange = null) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun ServerHeading(server: SourceConfig) {
    Row(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ServerKindLogo(server.factoryKind, 20.dp)
        Spacer(Modifier.width(8.dp))
        Text(tv.halko.app.ui.sources.shownName(server), style = MaterialTheme.typography.titleSmall)
    }
}
