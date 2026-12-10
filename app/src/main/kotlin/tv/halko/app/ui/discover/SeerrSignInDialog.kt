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
 * Asks for the profile's own Seerr sign-in the first time it requests (TV and phone): with its account on the server the
 * Seerr serves ("Sign in with Den"), the user name filled in, or with an account made in Seerr itself. The password goes to
 * Seerr once and is never kept; Halko keeps only the session Seerr gives back.
 */
@Composable
fun SeerrSignInDialog(prompt: SeerrPrompt, busy: Boolean, onSignIn: (user: String, password: String, email: Boolean) -> Unit, onDismiss: () -> Unit) {
    // The viewer may switch to an account made in Seerr itself, when Seerr takes those too.
    // After a failed try it comes back the way it was left; the switch keeps its meaning from the first prompt.
    var email by remember(prompt) { mutableStateOf(prompt.triedEmail ?: prompt.email) }
    var user by remember(prompt, email) {
        mutableStateOf(
            when (email) {
                prompt.triedEmail -> prompt.triedUser.orEmpty()
                prompt.email -> prompt.user
                else -> ""
            },
        )
    }
    var password by remember { mutableStateOf("") }
    val userFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val send = { if (!busy) onSignIn(user, password, email) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(seerrSignInTitle(prompt.serves, email)) },
        text = {
            Column {
                Text(
                    if (!email && prompt.serves != null) "Use your ${prompt.serves} user name and password. Your requests go in under your own name. Halko sends the password to Seerr once and never keeps it."
                    else "Your requests go in under your own Seerr account. Halko sends the password to Seerr once and never keeps it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Where the password goes: an address set from a paired browser could be someone else's machine.
                prompt.address?.let {
                    Spacer(Modifier.height(8.dp))
                    Text("Seerr at $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text(if (email) "Email address" else prompt.serves?.let { "$it user name" } ?: "User name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Next,
                        keyboardType = if (email) KeyboardType.Email else KeyboardType.Text,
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
                prompt.error?.takeIf { email == (prompt.triedEmail ?: prompt.email) }?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                if (prompt.emailToo) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = { email = !email; password = "" }) {
                        Text(if (email) seerrSignInTitle(prompt.serves, false) + " instead" else "Use a Seerr account instead")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = send, enabled = !busy) { Text(if (busy) "Signing in…" else "Sign in") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    // The name is filled in from the profile's server when it can be, so the password is what's left to type.
    LaunchedEffect(email) { runCatching { (if (user.isBlank()) userFocus else passwordFocus).requestFocus() } }
}

/** "Sign in with Den" for the server's own account, else "Sign in to Seerr", the same on the dialog and in Settings. */
fun seerrSignInTitle(serves: String?, email: Boolean): String =
    if (!email && serves != null) "Sign in with $serves" else "Sign in to Seerr"
