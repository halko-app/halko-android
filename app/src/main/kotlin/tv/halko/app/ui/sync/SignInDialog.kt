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
fun SignInDialog(signIns: Map<Tracker, SignInState>, onCancel: (Tracker) -> Unit) {
    val (tracker, state) = signIns.entries.firstOrNull { it.value is SignInState.Waiting }?.toPair() ?: return
    val code = (state as SignInState.Waiting).code
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = { onCancel(tracker) },
        title = { Text("Sign in to ${tracker.label}") },
        text = {
            Column {
                Text("On your phone or computer, go to")
                Text(code.verificationUrl.removePrefix("https://"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                Text("and enter")
                Text(code.userCode, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("Waiting for your approval…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onCancel(tracker) }, modifier = Modifier.focusRequester(focus)) { Text("Cancel") } },
    )
    LaunchedEffect(tracker) { runCatching { focus.requestFocus() } }
}
