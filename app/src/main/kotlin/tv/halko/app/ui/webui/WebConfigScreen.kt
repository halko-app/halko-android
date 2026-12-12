// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.webui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import tv.halko.app.ui.theme.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import tv.halko.app.ui.theme.OutlinedButton
import androidx.compose.material3.Text
import tv.halko.app.ui.theme.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.data.webui.WebUiManager
import tv.halko.app.data.webui.WebUiStatus
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class WebConfigViewModel(private val manager: WebUiManager) : ViewModel() {
    val status: StateFlow<WebUiStatus> = manager.status

    init {
        manager.refreshAddresses()
    }

    fun toggle() {
        viewModelScope.launch { manager.setEnabled(!manager.enabled.value) }
    }

    fun revokeAll() = manager.revokeAll()
}

/** Settings › Web configuration (TV and phone). */
@Composable
fun WebConfigScreen(status: WebUiStatus, onToggle: () -> Unit, onRevokeAll: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    LazyColumn(
        Modifier.fillMaxSize().widthIn(max = 900.dp),
        contentPadding = PaddingValues(32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text("Web configuration", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Set Halko up from a browser on your phone or computer, and see what's playing, your watch history and statistics.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
        }
        item {
            ListItem(
                headlineContent = { Text("Web configuration") },
                supportingContent = { Text(if (status.enabled) "On while Halko is open" else "Off") },
                trailingContent = {
                    TextButton(onClick = onToggle, modifier = Modifier.focusRequester(first)) { Text(if (status.enabled) "Turn off" else "Turn on") }
                },
            )
        }
        status.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        if (status.running) {
            item {
                Column(
                    Modifier
                        .padding(vertical = 16.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("1. On the same network, open", style = MaterialTheme.typography.titleMedium)
                    if (status.addresses.isEmpty()) {
                        Text("No network connection found.", color = MaterialTheme.colorScheme.error)
                    } else {
                        status.addresses.forEach {
                            Text(it, fontFamily = FontFamily.Monospace, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text("2. Enter this code", style = MaterialTheme.typography.titleMedium)
                    Row {
                        Text(
                            status.code.chunked(4).joinToString("  "),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,
                        )
                    }
                    Text(
                        "The code works once and changes after each sign-in or after ${WebUiManager.MAX_FAILURES} wrong tries. Browsers stay signed in for 12 hours, or until this is turned off.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                ListItem(
                    headlineContent = { Text("Signed-in browsers") },
                    supportingContent = { Text(if (status.sessions == 0) "None" else "${status.sessions}") },
                    trailingContent = {
                        if (status.sessions > 0) OutlinedButton(onClick = onRevokeAll) { Text("Sign all out") }
                    },
                )
            }
            item {
                Text(
                    "Only use this on a network you trust. Traffic between the browser and the TV isn't encrypted yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (!status.enabled) {
            item { Button(onClick = onToggle) { Text("Turn on") } }
        }
    }
}
