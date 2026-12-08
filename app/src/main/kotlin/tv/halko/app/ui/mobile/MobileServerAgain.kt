// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import tv.halko.app.data.SourceManager
import tv.halko.app.ui.sources.ServerAgain

/**
 * Before signing in at an address Halko already has a server for, asks first. The returned function takes the address
 * typed in and what to do if it goes ahead.
 */
@Composable
internal fun rememberMobileServerAgainCheck(manager: SourceManager): (address: String?, proceed: () -> Unit) -> Unit {
    var asking by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    asking?.let { (name, proceed) ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(ServerAgain.title(name)) },
            text = { Text(ServerAgain.BODY) },
            confirmButton = { TextButton(onClick = { asking = null; proceed() }) { Text(ServerAgain.ACTION) } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } },
        )
    }
    return remember(manager) {
        { address, proceed ->
            val existing = manager.alreadyAt(address)
            if (existing == null) proceed() else asking = tv.halko.app.ui.sources.shownName(existing) to proceed
        }
    }
}
