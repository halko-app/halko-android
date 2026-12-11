// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sources

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import tv.halko.app.data.SourceManager
import tv.halko.app.provider.FoundServer

/** The heading over the servers found on the home network. */
const val FOUND_SERVERS_TITLE = "Found on your network"

/** Servers of [kind] on the home network that Halko doesn't have yet, looked for while the page is open. */
@Composable
fun foundServers(manager: SourceManager, kind: String): List<FoundServer> {
    val found by produceState(emptyList<FoundServer>(), kind) {
        manager.findServers(kind).collect { server ->
            if (manager.alreadyAt(server.address) == null) value = value + server
        }
    }
    return found
}

/** A found server's address as it would be typed. */
fun shownAddress(server: FoundServer): String = server.address.removePrefix("http://").trimEnd('/')
