// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvOutlinedButton

/** What Back does in the TV shell once no screen, menu, dialog or text field has taken it. */
internal enum class ShellBack {
    /** On a top-level screen with focus in its content: focus moves to the side rail. */
    FOCUS_RAIL,

    /** There is a screen to go back to: the navigation host pops to it. */
    GO_BACK,

    /** Nothing is left to go back to, so Back would leave the app: ask first. */
    ASK_TO_LEAVE,
}

internal fun shellBack(hasPreviousScreen: Boolean, railShown: Boolean, railFocused: Boolean): ShellBack = when {
    railShown && !railFocused -> ShellBack.FOCUS_RAIL
    hasPreviousScreen -> ShellBack.GO_BACK
    else -> ShellBack.ASK_TO_LEAVE
}

/**
 * Asks before Back leaves the app. While [enabled], Back opens "Leave Halko?" instead; Leave then lets that Back
 * through to the system, so the app goes away exactly as it did before, and Cancel or Back keeps it open.
 */
@Composable
internal fun TvLeaveGuard(enabled: Boolean) {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return
    val lifecycle = LocalLifecycleOwner.current
    var asking by remember { mutableStateOf(false) }
    val callback = remember {
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                asking = true
            }
        }
    }
    SideEffect { callback.isEnabled = enabled && !asking }
    DisposableEffect(dispatcher, lifecycle) {
        dispatcher.addCallback(lifecycle, callback)
        onDispose { callback.remove() }
    }
    // The screen changed under the dialog (a link opened a title, for one): it no longer applies.
    LaunchedEffect(enabled) { if (!enabled) asking = false }
    if (asking) {
        TvLeaveDialog(
            onLeave = {
                asking = false
                callback.isEnabled = false
                dispatcher.onBackPressed()
            },
            onCancel = { asking = false },
        )
    }
}

/** "Leave Halko?" with Cancel focused, so an extra OK or Back never leaves by accident. */
@Composable
private fun TvLeaveDialog(onLeave: () -> Unit, onCancel: () -> Unit) {
    val cancel = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onCancel) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.widthIn(min = 320.dp, max = 420.dp),
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Leave Halko?", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(onClick = onCancel, modifier = Modifier.focusRequester(cancel)) { Text("Cancel") }
                    TvOutlinedButton(onClick = onLeave) { Text("Leave") }
                }
            }
        }
        // The dialog's window may attach a frame or two after its content is composed: try for a few frames.
        LaunchedEffect(Unit) {
            repeat(4) {
                if (runCatching { cancel.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)) {
                    return@LaunchedEffect
                }
                androidx.compose.runtime.withFrameNanos { }
            }
        }
    }
}
