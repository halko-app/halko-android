// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Runs one piece of work at a time in [scope]: starting another cancels the one before, so the last asked for wins. */
class LatestOnly(private val scope: CoroutineScope) {
    private var job: Job? = null

    fun launch(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch { block() }
    }
}
