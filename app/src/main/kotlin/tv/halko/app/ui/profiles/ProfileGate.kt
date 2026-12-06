// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.halko.app.ui.profilesViewModel

/** Shows "Who's watching?" until a profile is chosen for this session, then [content]. */
@Composable
fun ProfileGate(content: @Composable () -> Unit) {
    val vm = profilesViewModel()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val chosen by vm.chosen.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    when {
        !loaded -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        !chosen -> {
            androidx.compose.runtime.LaunchedEffect(Unit) { tv.halko.app.ui.common.SplashGate.release() }
            WhoIsWatchingScreen(profiles, error, onChoose = { p, pin -> vm.choose(p, pin) }, onClearError = vm::clearError)
        }
        else -> content()
    }
}
