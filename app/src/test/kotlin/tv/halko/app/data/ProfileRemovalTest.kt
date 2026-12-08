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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.SourceConfig

class ProfileRemovalTest {
    @get:Rule val folder = TemporaryFolder()

    private val storeHolder = arrayOfNulls<androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>>(1)
    private val store get() = storeHolder[0]!!

    private val signedOut = ArrayList<String>()
    private val forgotten = ArrayList<String>()
    private val favouritesCleared = ArrayList<String>()

    /** When set, deleting favourites fails this many more times. */
    private var favouritesFailures = 0

    private fun server(id: String, token: String) = SourceConfig(SourceId(id), "jellyfin", "Den", mapOf("token" to token))

    /** Runs [test] with a profile list of the default profile, a parent's profile with PIN 1234, and a kids profile. */
    private fun run(test: suspend (ProfileRemoval, ProfileManager, parent: String, kids: String) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { java.io.File(folder.root, "profiles.preferences_pb") }
            val profiles = ProfileManager(store).apply { load() }
            storeHolder[0] = store
            val parent = profiles.create("Parent", isKids = false, pin = "1234").id
            val kids = profiles.create("Kids", isKids = true, pin = null).id
            val servers = mapOf(
                ProfileManager.DEFAULT_ID to listOf(server("jellyfin:shared", "t-shared")),
                parent to listOf(server("jellyfin:den", "t-parent"), server("jellyfin:shared", "t-shared")),
                kids to emptyList(),
            )
            val removal = ProfileRemoval(
                profiles,
                servers = { servers[it].orEmpty() },
                signOut = { synchronized(signedOut) { signedOut += it.values.getValue("token") } },
                forget = listOf<suspend (String) -> Unit>(
                    { id -> forgotten += id },
                    { id: String ->
                        if (favouritesFailures > 0) {
                            favouritesFailures--
                            error("disk full")
                        }
                        favouritesCleared += id
                    },
                ),
            )
            test(removal, profiles, parent, kids)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aPinProtectedProfileIsntRemovedWithoutItsPin() = run { removal, profiles, parent, _ ->
        assertEquals(ProfileRemoval.Outcome.WRONG_PIN, removal.remove(parent, null))
        assertEquals(ProfileRemoval.Outcome.WRONG_PIN, removal.remove(parent, "0000"))
        assertEquals(3, profiles.profiles.value.size)
        assertEquals(emptyList<String>(), forgotten)
        assertEquals(emptyList<String>(), signedOut)
    }

    @Test
    fun removingAProfileSignsOutItsOwnServersAndForgetsItsData() = run { removal, profiles, parent, _ ->
        assertEquals(ProfileRemoval.Outcome.REMOVED, removal.remove(parent, "1234"))
        assertEquals(null, profiles.profile(parent))
        assertEquals(listOf(parent), forgotten)
        // The shared sign-in is still used by another profile, so it stays.
        assertEquals(listOf("t-parent"), signedOut)
    }

    @Test
    fun aProfileWithoutAPinNeedsNone() = run { removal, profiles, _, kids ->
        assertEquals(ProfileRemoval.Outcome.REMOVED, removal.remove(kids, null))
        assertEquals(null, profiles.profile(kids))
    }

    @Test
    fun theActiveProfileIsntRemoved() = run { removal, profiles, _, _ ->
        assertEquals(ProfileRemoval.Outcome.NOT_ALLOWED, removal.remove(ProfileManager.DEFAULT_ID, null))
        assertEquals(3, profiles.profiles.value.size)
        assertEquals(emptyList<String>(), forgotten)
        assertEquals(emptyList<String>(), signedOut)
    }

    @Test
    fun aFailedStepDoesntStopTheOthersAndIsDoneAgainNextStart() = run { removal, profiles, parent, _ ->
        favouritesFailures = 1
        assertEquals(ProfileRemoval.Outcome.REMOVED, removal.remove(parent, "1234"))
        assertEquals(null, profiles.profile(parent))
        assertEquals(listOf(parent), forgotten)
        assertEquals(listOf("t-parent"), signedOut)
        assertEquals(emptyList<String>(), favouritesCleared)

        // The next start finishes it, even with the profile list read afresh.
        val restarted = ProfileManager(store).apply { load() }
        assertEquals(setOf(parent), restarted.unfinishedRemovals())
        removal.finishUnfinished()
        assertEquals(listOf(parent), favouritesCleared)
        assertEquals(emptySet<String>(), profiles.unfinishedRemovals())
        assertEquals(emptySet<String>(), ProfileManager(store).apply { load() }.unfinishedRemovals())

        // Nothing is left to do after that.
        removal.finishUnfinished()
        assertEquals(listOf(parent), favouritesCleared)
    }

    @Test
    fun aSignOutThatThrowsDoesntStopTheRemoval() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { java.io.File(folder.root, "throws.preferences_pb") }
            val profiles = ProfileManager(store).apply { load() }
            val other = profiles.create("Other", isKids = false, pin = null).id
            val removal = ProfileRemoval(
                profiles,
                servers = { if (it == other) listOf(server("jellyfin:a", "t-a"), server("jellyfin:b", "t-b")) else emptyList() },
                signOut = { if (it.values["token"] == "t-a") error("offline") else signedOut += it.values.getValue("token") },
                forget = listOf<suspend (String) -> Unit>({ id -> forgotten += id }),
            )
            assertEquals(ProfileRemoval.Outcome.REMOVED, removal.remove(other, null))
            assertEquals(listOf(other), forgotten)
            assertEquals(listOf("t-b"), signedOut)
            assertEquals(emptySet<String>(), profiles.unfinishedRemovals())
        } finally {
            scope.cancel()
        }
    }
}
