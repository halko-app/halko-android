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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import java.io.File

class SavedSuggestionsTest {
    @get:Rule val folder = TemporaryFolder()

    private val films = Library(MediaRef(SourceId("den"), "1"), "Movies", MediaType.MOVIE)
    private val anime = Library(MediaRef(SourceId("den"), "2"), "Cartoons", MediaType.SHOW, hint = "an agent")
    private val libraries = listOf(
        Triple(films, Suggestion(null, PlaceReason.NONE), 120),
        Triple(anime, Suggestion(RailSection.ANIME, PlaceReason.AGENT), 0),
    )

    /** Opens the settings file as a start of the app would, runs [block], and closes it again. */
    private fun <T> started(file: File, profile: MutableStateFlow<String>, block: suspend (SavedSuggestions, LibraryPlaces) -> T): T = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val places = LibraryPlaces(PreferenceDataStoreFactory.create(scope = scope) { file }, profile)
            block(SavedSuggestions(places), places)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `what one start writes the next start reads, for its own profile only`() {
        val file = File(folder.root, "settings.preferences_pb")
        val profile = MutableStateFlow("default")
        started(file, profile) { saved, _ ->
            assertNull(saved.read())
            saved.write(libraries)
        }
        // DataStore allows one open file per process at a time; the first scope is closed above.
        val (mine, other) = started(file, profile) { saved, _ ->
            val mine = saved.read()
            profile.value = "kid"
            mine to saved.read()
        }

        assertEquals(libraries, mine)
        assertNull(other)
    }

    @Test
    fun `suggestions worked out for one profile are saved under it after a switch`() {
        val file = File(folder.root, "settings.preferences_pb")
        val profile = MutableStateFlow("default")
        val (kid, other) = started(file, profile) { saved, _ ->
            // Worked out for "kid", saved after the switch to "default".
            saved.write("kid", libraries)
            saved.read("kid") to saved.read()
        }

        assertEquals(libraries, kid)
        assertNull(other)
    }

    @Test
    fun `a removed profile's saved copy goes with it`() {
        val file = File(folder.root, "settings.preferences_pb")
        val profile = MutableStateFlow("kid")
        val after = started(file, profile) { saved, places ->
            saved.write(libraries)
            places.forget("kid")
            saved.read()
        }

        assertNull(after)
    }

    @Test
    fun `an entry this version doesn't understand is left out, the rest kept`() {
        val raw = SavedSuggestions.encode(libraries).replace("\"AGENT\"", "\"SOMETHING_NEWER\"")

        assertEquals(listOf(libraries.first()), SavedSuggestions.decode(raw))
    }
}
