// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.setup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Set-up's state: whether it was ever finished or skipped (the one stored flag), the facts it reads, and the pass in
 * progress, if any. A pass lives in memory only: closing the app half-way and opening it again starts from what
 * exists, which [SetupPlan] works out.
 */
class SetupSession(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    facts: Flow<SetupFacts>,
) {
    /** Null until read. */
    val done: StateFlow<Boolean?> = store.data.map { it[DONE] == true }.stateIn(scope, SharingStarted.Eagerly, null)

    val facts: StateFlow<SetupFacts?> = facts.stateIn(scope, SharingStarted.Eagerly, null)

    private val _run = MutableStateFlow<SetupRun?>(null)
    val run: StateFlow<SetupRun?> = _run.asStateFlow()

    fun start(run: SetupRun) {
        _run.value = run
    }

    fun next() {
        val now = _run.value ?: return
        val after = now.next()
        if (after == null) end() else _run.value = after
    }

    fun back() {
        _run.value = _run.value?.back()
    }

    fun ticked(kinds: Set<SetupKind>) {
        _run.value = _run.value?.ticked(kinds)
    }

    /** Ends the pass ("Finish later", the last step, or "Skip set-up"); set-up never opens by itself again. */
    fun end() {
        _run.value = null
        markDone()
    }

    fun markDone() {
        if (done.value == true) return
        scope.launch { store.edit { it[DONE] = true } }
    }

    /**
     * Whether the phone still owes "Settings moved: tap the logo" to someone who used the old bar; null until read.
     * Told once, and never to a first run, which starts on the new bar ([settingsMoveTold] when set-up first opens).
     */
    val settingsMoveDue: StateFlow<Boolean?> =
        store.data.map { it[SETTINGS_MOVE_TOLD] != true }.stateIn(scope, SharingStarted.Eagerly, null)

    fun settingsMoveTold() {
        if (settingsMoveDue.value == false) return
        scope.launch { store.edit { it[SETTINGS_MOVE_TOLD] = true } }
    }

    private companion object {
        val DONE = booleanPreferencesKey("setup_done")
        val SETTINGS_MOVE_TOLD = booleanPreferencesKey("settings_move_told")
    }
}
