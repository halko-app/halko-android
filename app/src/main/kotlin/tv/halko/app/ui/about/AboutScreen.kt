// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.about

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import tv.halko.app.ui.theme.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import tv.halko.app.ui.theme.OutlinedButton
import androidx.compose.material3.Text
import tv.halko.app.ui.theme.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.data.update.AvailableUpdate
import tv.halko.app.data.update.UpdateSettings
import tv.halko.app.data.update.UpdateState
import tv.halko.app.data.update.Updater
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class UpdatesViewModel(val updater: Updater) : ViewModel() {
    val state: StateFlow<UpdateState> = updater.state
    val settings: StateFlow<UpdateSettings> = updater.settings

    fun check() {
        viewModelScope.launch { updater.check() }
    }

    fun toggleBeta() {
        viewModelScope.launch {
            updater.update { it.copy(betaChannel = !it.betaChannel) }
            updater.check()
        }
    }

    fun toggleAutoCheck() {
        viewModelScope.launch { updater.update { it.copy(autoCheck = !it.autoCheck) } }
    }
}

/** Settings › About & updates (TV and phone). */
@Composable
fun AboutScreen(
    version: String,
    state: UpdateState,
    settings: UpdateSettings,
    onCheck: () -> Unit,
    onInstall: (AvailableUpdate) -> Unit,
    onOpenPermission: () -> Unit,
    onToggleBeta: () -> Unit,
    onToggleAutoCheck: () -> Unit,
    onNotices: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = 900.dp), contentPadding = PaddingValues(32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("About & updates", style = MaterialTheme.typography.headlineMedium)
            Text("Halko $version", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
            val audio = androidx.compose.runtime.remember { tv.halko.app.player.AudioOutput.summary() }
            Text(audio, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
        }
        item {
            UpdateStatus(state, onCheck, onInstall, onOpenPermission, Modifier.focusRequester(first))
            Spacer(Modifier.height(16.dp))
        }
        item {
            ListItem(
                headlineContent = { Text("Update channel") },
                supportingContent = { Text(if (settings.betaChannel) "Beta: new features first" else "Stable") },
                trailingContent = { TextButton(onClick = onToggleBeta) { Text(if (settings.betaChannel) "Switch to stable" else "Switch to beta") } },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Check for updates automatically") },
                trailingContent = { TextButton(onClick = onToggleAutoCheck) { Text(if (settings.autoCheck) "On" else "Off") } },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Credits and notices") },
                supportingContent = { Text("Legal, privacy and open-source licences") },
                modifier = Modifier.clickable(onClick = onNotices),
            )
            HorizontalDivider()
            val crash = rememberCrashReport()
            ListItem(
                headlineContent = { Text("Crash report") },
                supportingContent = { Text(crash.whenText?.let { "Last crash: $it" } ?: "No crash recorded") },
                trailingContent = crash.text?.let {
                    { Row { TextButton(onClick = crash::copy) { Text("Copy") }; TextButton(onClick = crash::clear) { Text("Clear") } } }
                },
            )
            crash.text?.let {
                Text(
                    "Copy it into a bug report. Addresses and keys are already removed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            HorizontalDivider()
            Spacer(Modifier.height(16.dp))
            Text(Notices.DISCLAIMER, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // The status button changes as a check runs (Check → Checking… → Check again / Download): keep focus on it.
    LaunchedEffect(state::class) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}

@Composable
private fun UpdateStatus(
    state: UpdateState,
    onCheck: () -> Unit,
    onInstall: (AvailableUpdate) -> Unit,
    onOpenPermission: () -> Unit,
    buttonModifier: Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (state) {
            UpdateState.Idle -> Button(onClick = onCheck, modifier = buttonModifier) { Text("Check for updates") }
            UpdateState.Checking -> Text("Checking…")
            UpdateState.UpToDate -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Halko is up to date.")
                Spacer(Modifier.width(16.dp))
                OutlinedButton(onClick = onCheck, modifier = buttonModifier) { Text("Check again") }
            }
            is UpdateState.Available -> {
                Text("Halko ${state.update.version} is available" + if (state.update.prerelease) " (beta)" else "", style = MaterialTheme.typography.titleMedium)
                if (state.update.notes.isNotBlank()) {
                    Text(state.update.notes, maxLines = 12, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { onInstall(state.update) }, modifier = buttonModifier) { Text("Download and install") }
            }
            is UpdateState.Downloading -> {
                Text("Downloading ${state.update.version}…  ${(state.progress * 100).toInt().coerceIn(0, 100)}%")
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            }
            is UpdateState.NeedsPermission -> {
                Text("Allow Halko to install apps, then come back and choose Download and install again.")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onOpenPermission, modifier = buttonModifier) { Text("Open settings") }
                    OutlinedButton(onClick = { onInstall(state.update) }) { Text("Try again") }
                }
            }
            is UpdateState.Installing -> Text("Installing ${state.update.version}… Confirm in the dialog Android shows.")
            is UpdateState.Failed -> {
                Text(state.message, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = onCheck, modifier = buttonModifier) { Text("Try again") }
            }
        }
    }
}

/** Shown once at start-up when the background check finds a newer release. */
@Composable
fun UpdatePrompt(update: AvailableUpdate, onInstall: () -> Unit, onLater: () -> Unit) {
    val install = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Halko ${update.version} is available") },
        text = { Text(update.notes.ifBlank { "A new version is ready to install." }, maxLines = 10, overflow = TextOverflow.Ellipsis) },
        confirmButton = { TextButton(onClick = onInstall, modifier = Modifier.focusRequester(install)) { Text("Update") } },
        dismissButton = { TextButton(onClick = onLater) { Text("Later") } },
    )
    LaunchedEffect(update.version) { runCatching { install.requestFocus() } }
}
