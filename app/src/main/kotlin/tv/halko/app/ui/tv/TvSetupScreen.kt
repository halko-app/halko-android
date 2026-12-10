// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.ui.theme.TvButton

/** Asks for a server address before sign-in (Silo and other self-hosted servers). */
@Composable
fun TvSetupScreen(
    title: String,
    fieldLabel: String,
    onSubmit: (String) -> Unit,
    hint: String? = null,
    help: tv.halko.app.provider.SetupHelp? = null,
) {
    var value by rememberSaveable { mutableStateOf("") }
    val field = remember { FocusRequester() }
    val submit = { if (value.isNotBlank()) onSubmit(value.trim()) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
    ) {
        TvPageTitle(title)
        Spacer(Modifier.height(8.dp))
        Text(
            "Press OK to type. Halko will then show a code to approve on your server.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        help?.let {
            Spacer(Modifier.height(12.dp))
            tv.halko.app.ui.common.SetupHelpSteps(it, Modifier.widthIn(max = 760.dp))
        }
        Spacer(Modifier.height(28.dp))
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            label = { androidx.compose.material3.Text(fieldLabel) },
            supportingText = hint?.let { h -> { androidx.compose.material3.Text(h) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = { submit() }),
            modifier = Modifier
                .width(560.dp)
                .focusRequester(field),
        )
        Spacer(Modifier.height(20.dp))
        TvButton(onClick = submit, enabled = value.isNotBlank()) { Text("Continue") }
    }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
}
