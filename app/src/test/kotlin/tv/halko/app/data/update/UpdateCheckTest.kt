// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.update

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    private val update = AvailableUpdate("2", "", false, "", 1, "")
    private val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    private val prompt = MutableStateFlow<AvailableUpdate?>(null)
    private val turns = CheckTurns()

    @Test
    fun `a second install cannot start during a download or installation`() {
        assertTrue(state.beginInstall(update) { true })
        assertEquals(UpdateState.Downloading(update, 0f), state.value)
        assertFalse(state.beginInstall(update) { error("already downloading") })
        state.value = UpdateState.Installing(update)
        assertFalse(state.beginInstall(update) { error("already installing") })
    }

    @Test
    fun `a late check cannot replace an install or prompt for it`() = runTest {
        for (during in listOf(UpdateState.Downloading(update, 0f), UpdateState.Installing(update), UpdateState.NeedsPermission(update))) {
            state.value = UpdateState.Idle
            state.checkForUpdate(true, prompt, turns) {
                state.value = during
                update
            }
            assertEquals(during, state.value)
            assertNull(prompt.value)
            state.value = UpdateState.Idle
            state.checkForUpdate(false, prompt, turns) {
                state.value = during
                error("offline")
            }
            assertEquals(during, state.value)
        }
    }

    @Test
    fun `a check still runs while the install permission is wanted`() = runTest {
        val newer = update.copy(version = "3")
        state.value = UpdateState.NeedsPermission(update)
        state.checkForUpdate(true, prompt, turns) { newer }
        assertEquals(UpdateState.Available(newer), state.value)
        assertEquals(newer, prompt.value)
    }

    @Test
    fun `only the newest check writes, and no background check starts while the viewer checks`() = runTest {
        val older = update.copy(version = "3")
        val newer = update.copy(version = "4")
        state.value = UpdateState.Available(update)
        state.checkForUpdate(false, prompt, turns) {
            // The viewer checks again (another channel) while this one waits, and that one answers first.
            state.checkForUpdate(false, prompt, turns) { newer }
            older
        }
        assertEquals(UpdateState.Available(newer), state.value)
        state.value = UpdateState.Checking
        var asked = false
        state.checkForUpdate(true, prompt, turns) { asked = true; null }
        assertFalse(asked)
    }

    @Test
    fun `a failed background check keeps the permission request, and a newer answer replaces the prompt`() = runTest {
        state.value = UpdateState.NeedsPermission(update)
        state.checkForUpdate(true, prompt, turns) { error("offline") }
        assertEquals(UpdateState.NeedsPermission(update), state.value)
        val newer = update.copy(version = "3")
        state.value = UpdateState.Idle
        state.checkForUpdate(true, prompt, turns) { update }
        assertEquals(update, prompt.value)
        state.checkForUpdate(false, prompt, turns) { newer }
        assertEquals(newer, prompt.value)
        state.checkForUpdate(false, prompt, turns) { null }
        assertNull(prompt.value)
    }

    @Test
    fun `cancelling an overtaken check leaves the newer one alone`() = runTest {
        val newer = update.copy(version = "4")
        state.value = UpdateState.Available(update)
        try {
            state.checkForUpdate(false, prompt, turns) {
                state.checkForUpdate(false, prompt, turns) { newer }
                throw CancellationException()
            }
        } catch (e: CancellationException) {
            // The older check was cancelled after the newer one answered.
        }
        assertEquals(UpdateState.Available(newer), state.value)
    }

    @Test
    fun `one source timing out leaves the other offer intact`() = runTest {
        val slow = attempt<AvailableUpdate?> { awaitCancellation() }
        assertTrue(slow.isFailure)
        assertEquals(update, UpdateSources.combine(slow, Result.success(update)).getOrThrow())
        assertTrue(attempt<AvailableUpdate?> { null }.isSuccess)
    }

    @Test
    fun `cancellation restores the previous offer unless an install has started`() = runTest {
        val offer = UpdateState.Available(update)
        for (install in listOf(false, true)) {
            state.value = offer
            try {
                state.checkForUpdate(false, prompt, turns) {
                    assertEquals(UpdateState.Checking, state.value)
                    if (install) state.beginInstall(update) { true }
                    throw CancellationException()
                }
                error("Cancellation was swallowed")
            } catch (e: CancellationException) {
                assertEquals(if (install) UpdateState.Downloading(update, 0f) else offer, state.value)
            }
        }
    }

    @Test
    fun `the channel is current as soon as the edit returns`() = runTest {
        val store = object : DataStore<Preferences> {
            override val data = MutableStateFlow(emptyPreferences())
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                transform(data.value).also { data.value = it }
        }
        assertFalse(store.betaChannel())
        store.edit { it[booleanPreferencesKey("update_beta_channel")] = true }
        assertTrue(store.betaChannel())
    }
}
