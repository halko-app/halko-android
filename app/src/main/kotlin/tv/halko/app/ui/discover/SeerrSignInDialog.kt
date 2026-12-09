// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import tv.halko.app.data.discover.SeerrPrompt
import tv.halko.app.ui.theme.TextButton

/**
 * Asks for the profile's own Seerr sign-in the first time it requests (TV and phone). The password goes to Seerr once and
 * isn't kept; Halko keeps only the session Seerr gives back.
 */
@Composable
fun SeerrSignInDialog(prompt: SeerrPrompt, busy: Boolean, onSignIn: (user: String, password: String) -> Unit, onDismiss: () -> Unit) {
    var user by remember(prompt.user) { mutableStateOf(prompt.user) }
    var password by remember { mutableStateOf("") }
    val userFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val send = { if (!busy) onSignIn(user, password) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(prompt.serves?.let { "Sign in to Seerr for $it" } ?: "Sign in to Seerr") },
        text = {
            Column {
                Text(
                    "Your requests go in under your own Seerr account. Halko keeps the sign-in, not the password.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text(if (prompt.email) "Email address" else "User name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Next,
                        keyboardType = if (prompt.email) KeyboardType.Email else KeyboardType.Text,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onNext = { runCatching { passwordFocus.requestFocus() } }),
                    modifier = Modifier.fillMaxWidth().focusRequester(userFocus),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onDone = { send() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus),
                )
                prompt.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = send, enabled = !busy) { Text(if (busy) "Signing in…" else "Sign in") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    // The name is filled in from the profile's server when it can be, so the password is what's left to type.
    LaunchedEffect(Unit) { runCatching { (if (prompt.user.isBlank()) userFocus else passwordFocus).requestFocus() } }
}
