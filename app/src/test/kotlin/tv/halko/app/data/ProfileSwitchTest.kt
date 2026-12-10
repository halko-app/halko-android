// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Switching to a profile removed meanwhile (from the web set-up page, say) leaves the profile in use and its servers. */
class ProfileSwitchTest {
    @get:Rule val folder = TemporaryFolder()

    private val steps = ArrayList<String>()

    private fun run(test: suspend (ProfileSwitch, ProfileManager, other: String) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { java.io.File(folder.root, "profiles.preferences_pb") }
            val profiles = ProfileManager(store).apply { load() }
            val other = profiles.create("Den", isKids = false, pin = null).id
            val switch = ProfileSwitch(
                profiles,
                withdraw = { steps += "withdraw" },
                useServersOf = { steps += "servers:$it" },
                changed = { steps += "changed" },
            )
            test(switch, profiles, other)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a profile that is still there is switched to, servers and all`() = run { switch, profiles, other ->
        assertTrue(switch.to(other))
        assertEquals(other, profiles.active.value)
        assertEquals(listOf("withdraw", "servers:$other", "changed"), steps)
    }

    @Test
    fun `a removed profile changes nothing`() = run { switch, profiles, other ->
        profiles.delete(other)
        assertFalse(switch.to(other))
        assertEquals(ProfileManager.DEFAULT_ID, profiles.active.value)
        // The servers in use are never withdrawn, so the list doesn't empty.
        assertEquals(emptyList<String>(), steps)
    }
}
