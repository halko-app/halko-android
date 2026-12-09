// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LibraryPlacesForgetTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `forgetting a removed profile clears its side menu and leaves the others`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "places.preferences_pb") }
            val active = MutableStateFlow("kid")
            val places = LibraryPlaces(store, active)
            places.setPlace("den/1", Placement.Hidden)
            places.setLoaded("den/2", false)
            places.setSection(RailSection.entries.first(), SectionMode.entries.first { it != SectionMode.AUTO })
            places.markSeen(listOf("den/1"))
            active.value = "default"
            places.setPlace("den/1", Placement.Hidden)
            places.markSeen(listOf("den/3"))

            places.forget("kid")

            assertEquals(mapOf("den/1" to Placement.Hidden), places.places.first())
            assertEquals(setOf("den/3"), places.seen.first())
            active.value = "kid"
            assertTrue(places.places.first().isEmpty())
            assertTrue(places.sections.first().isEmpty())
            assertTrue(places.seen.first().isEmpty())
            assertTrue(store.data.first().asMap().keys.none { it.name.endsWith("@kid") })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `keeping only the current profiles clears a profile removed earlier`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "places.preferences_pb") }
            val active = MutableStateFlow("gone")
            val places = LibraryPlaces(store, active)
            places.setPlace("den/1", Placement.Hidden)
            places.setLoaded("den/2", false)
            active.value = "kid"
            places.setPlace("den/1", Placement.Hidden)
            active.value = "default"
            places.setPlace("den/1", Placement.Hidden)

            places.keepOnly { setOf("default", "kid") }

            assertEquals(mapOf("den/1" to Placement.Hidden), places.places.first())
            active.value = "kid"
            assertEquals(mapOf("den/1" to Placement.Hidden), places.places.first())
            assertTrue(store.data.first().asMap().keys.none { it.name.endsWith("@gone") })
        } finally {
            scope.cancel()
        }
    }
}
