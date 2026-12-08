// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.halko.app.data.discover.ServiceApps
import tv.halko.app.data.discover.WatchOn
import tv.halko.app.data.discover.WatchOnOption
import tv.halko.app.discover.ServiceOffer
import tv.halko.app.isTelevision
import tv.halko.app.ui.appContainer

/**
 * [offers] as this device shows them ([WatchOn.options]). Whether each app is installed is asked again whenever the
 * screen comes back, so an app installed meanwhile turns into a button.
 */
@Composable
fun rememberWatchOnOptions(offers: List<ServiceOffer>): List<WatchOnOption> {
    val context = LocalContext.current
    val tv = remember(context) { context.isTelevision() }
    val hide by appContainer().discover.hideMissingApps.collectAsStateWithLifecycle()
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    return remember(offers, hide, resumed, tv) {
        if (offers.isEmpty()) emptyList() else WatchOn.options(offers, tv, { ServiceApps.isInstalled(context, it, tv) }, hide)
    }
}

/** Opens [option]'s app at its home; says so when it couldn't. */
fun openService(context: Context, option: WatchOnOption) {
    val app = option.app ?: return
    if (!ServiceApps.launch(context, app, context.isTelevision())) {
        Toast.makeText(context, "Couldn't open the ${option.name} app.", Toast.LENGTH_LONG).show()
    }
}
