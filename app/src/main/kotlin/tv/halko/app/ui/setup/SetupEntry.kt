// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.setup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavController
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import tv.halko.app.AppContainer
import tv.halko.app.awaitStartUp
import tv.halko.app.data.setup.SetupFacts
import tv.halko.app.data.setup.SetupPlan
import tv.halko.app.data.setup.SetupRun
import tv.halko.app.provider.silo.SiloSourceFactory
import tv.halko.app.ui.navigation.Routes
import tv.halko.app.ui.navigation.TopLevel

/**
 * Opens set-up by itself on a first run, once start-up has read the saved servers and playlists (so an install with
 * servers never sees it). An install that has any marks set-up done, which is the upgrade rule.
 */
@Composable
fun FirstRunSetup(container: AppContainer, open: () -> Unit) {
    LaunchedEffect(Unit) {
        // Unsure (start-up too slow): stay quiet rather than show set-up to someone who has servers.
        if (!awaitStartUp(container.started)) return@LaunchedEffect
        val session = container.setup
        val hasSource = container.sourceManager.configs.value.isNotEmpty() || container.iptvManager.playlists.value.isNotEmpty()
        if (hasSource) {
            session.markDone()
            return@LaunchedEffect
        }
        val done = session.done.filterNotNull().first()
        if (SetupPlan.showOnStart(done, SetupFacts())) {
            // A first run starts on today's layout: nothing has moved for it.
            session.settingsMoveTold()
            session.start(SetupPlan.firstRun())
            open()
        }
    }
}


/** The page that signs in to one provider kind: the same one Media servers and Playlists open. */
fun signInRoute(container: AppContainer, factoryKind: String): String = when {
    container.iptvManager.factory(factoryKind) != null -> Routes.addPlaylist(factoryKind)
    container.sourceManager.configFields(factoryKind).isEmpty() -> Routes.link(factoryKind)
    factoryKind == SiloSourceFactory.KIND -> Routes.setup(factoryKind)
    else -> Routes.sourceForm(factoryKind)
}

/** Set-up's moves between pages, shared by the TV and phone shells. */
object SetupNav {
    /** Starts a pass and opens it. */
    fun NavController.open(container: AppContainer, run: SetupRun) {
        container.setup.start(run)
        navigate(Routes.SETUP_RUN) { launchSingleTop = true }
    }

    /**
     * Where a finished sign-in goes: back to set-up's step when a pass is open (it then shows what was added, with
     * Continue and Add another), otherwise Home, as before.
     */
    fun NavController.afterAdded(container: AppContainer) {
        if (container.setup.run.value != null && popBackStack(Routes.SETUP_RUN, inclusive = false)) return
        popBackStack(TopLevel.HOME.route, inclusive = false)
    }
}
