// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.halko.app.data.notices.NoticeCentre

/**
 * For the notifications page: when the list was last opened before this visit (null until known), which splits New
 * from Earlier. It is kept across a trip to a title and back, so the groups don't shift. Opening checks the servers;
 * leaving counts what came in meanwhile as seen, so the dot doesn't light for what was on screen.
 */
@Composable
fun rememberNoticesOpening(notices: NoticeCentre, scope: CoroutineScope): Long? {
    var before by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        if (before == null) before = notices.opened()
        scope.launch { notices.check() }
    }
    DisposableEffect(Unit) { onDispose { scope.launch { notices.opened() } } }
    return before
}
