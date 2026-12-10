// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import tv.halko.app.ui.appContainer

/**
 * Words typed on the web set-up page open Search, as a voice search does. Halko listens only while this screen is in
 * front, past the profile chooser, and no player is showing ([route] is the current one), so a search never waits to pop
 * up later and never takes the viewer out of what they are watching: the page is told to try again instead.
 */
@Composable
fun RemoteSearchListener(nav: NavController, route: String?) {
    if (route == Routes.PLAY || route == Routes.LIVE) return
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle, nav) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            container.webUi.remoteSearch.words.collect { DeepLinks.handle(DeepLinks.voiceSearch(it), nav, container, scope) }
        }
    }
}
