// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import tv.halko.app.data.SourceManager
import tv.halko.app.ui.sources.ServerAgain
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvOutlinedButton

/**
 * Before signing in at an address Halko already has a server for, asks first: Cancel is focused, so an extra OK never
 * replaces a sign-in by accident. The returned function takes the address typed in and what to do if it goes ahead.
 */
@Composable
internal fun rememberTvServerAgainCheck(manager: SourceManager): (address: String?, proceed: () -> Unit) -> Unit {
    var asking by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    asking?.let { (name, proceed) ->
        TvServerAgainDialog(name, onAgain = { asking = null; proceed() }, onCancel = { asking = null })
    }
    return remember(manager) {
        { address, proceed ->
            val existing = manager.alreadyAt(address)
            if (existing == null) proceed() else asking = tv.halko.app.ui.sources.shownName(existing) to proceed
        }
    }
}

@Composable
private fun TvServerAgainDialog(name: String, onAgain: () -> Unit, onCancel: () -> Unit) {
    val cancel = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onCancel) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.widthIn(min = 320.dp, max = 480.dp),
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(ServerAgain.title(name), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(
                    ServerAgain.BODY,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(onClick = onCancel, modifier = Modifier.focusRequester(cancel)) { Text("Cancel") }
                    TvOutlinedButton(onClick = onAgain) { Text(ServerAgain.ACTION) }
                }
            }
        }
        LaunchedEffect(Unit) { focusSoon(cancel) }
    }
}
