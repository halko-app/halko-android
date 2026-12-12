// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sync

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tv.halko.app.data.sync.SignInState
import tv.halko.app.data.sync.Tracker

/** The code to approve on a phone or computer, shown while Halko waits for it. */
@Composable
fun SignInDialog(
    signIns: Map<Tracker, SignInState>,
    onCancel: (Tracker) -> Unit,
    /** Opens the approval page on this device; null on a TV, which shows it to scan. */
    onOpen: ((String) -> Unit)? = null,
) {
    val (tracker, state) = signIns.entries.firstOrNull { it.value is SignInState.Waiting }?.toPair() ?: return
    val code = (state as SignInState.Waiting).code
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = { onCancel(tracker) },
        title = { Text("Sign in to ${tracker.label}") },
        text = {
            Column {
                if (code.userCode.isEmpty()) {
                    Approve(tracker, code.verificationUrl, scan = onOpen == null)
                    return@Column
                }
                Text("On your phone or computer, go to")
                Text(code.verificationUrl.removePrefix("https://"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                Text("and enter")
                Text(code.userCode, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("Waiting for your approval…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        dismissButton = onOpen?.takeIf { code.userCode.isEmpty() }?.let { open ->
            { TextButton(onClick = { open(code.verificationUrl) }) { Text("Open ${tracker.label}") } }
        },
        confirmButton = { TextButton(onClick = { onCancel(tracker) }, modifier = Modifier.focusRequester(focus)) { Text("Cancel") } },
    )
    LaunchedEffect(tracker) { runCatching { focus.requestFocus() } }
}

/** A service with no code: the viewer opens a page and approves there. */
@Composable
private fun Approve(tracker: Tracker, url: String, scan: Boolean) {
    if (scan) {
        Text("Scan this with your phone, then approve Halko on ${tracker.label}'s page.")
        Spacer(Modifier.height(12.dp))
        tv.halko.app.ui.common.QrCode(url, "The page to approve Halko on ${tracker.label}", size = 180.dp)
        Spacer(Modifier.height(12.dp))
        Text("No camera? Sign in from the web configuration.", style = MaterialTheme.typography.bodySmall)
    } else {
        Text("Open ${tracker.label}'s page, approve Halko there, then come back.")
    }
    Spacer(Modifier.height(12.dp))
    Text("Waiting for your approval…", color = MaterialTheme.colorScheme.onSurfaceVariant)
}
