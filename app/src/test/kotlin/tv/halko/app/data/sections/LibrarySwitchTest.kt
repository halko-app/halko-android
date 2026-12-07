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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LibrarySwitchTest {
    @get:Rule val folder = TemporaryFolder()

    private fun withPlaces(test: suspend (LibraryPlaces) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "places.preferences_pb") }
            test(LibraryPlaces(store, MutableStateFlow("default")))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `turning a library off and on again keeps where it was placed`() = withPlaces { places ->
        places.setPlace("den/1", Placement.In(RailSection.entries.first()))
        places.setPlace("den/2", Placement.Hidden)
        places.setLoaded("den/1", false)
        places.setLoaded("den/2", false)
        assertEquals(Placement.Off, places.places.first()["den/1"])
        places.setLoaded("den/1", true)
        places.setLoaded("den/2", true)
        assertEquals(Placement.In(RailSection.entries.first()), places.places.first()["den/1"])
        assertEquals(Placement.Hidden, places.places.first()["den/2"])
    }

    @Test
    fun `a library placed automatically comes back automatic`() = withPlaces { places ->
        places.setLoaded("den/1", false)
        places.setLoaded("den/1", true)
        assertEquals(null, places.places.first()["den/1"])
    }

    @Test
    fun `turning on a library that is already on changes nothing`() = withPlaces { places ->
        places.setPlace("den/1", Placement.Hidden)
        places.setLoaded("den/1", true)
        assertEquals(Placement.Hidden, places.places.first()["den/1"])
    }
}
