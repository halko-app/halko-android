// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.series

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
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import java.io.File

class SeriesNotesForgetTest {
    @get:Rule val folder = TemporaryFolder()

    private val show = MediaItem(MediaRef(SourceId("den"), "s1"), MediaType.SHOW, "Show", externalIds = ExternalIds(tmdb = 7))

    @Test
    fun `forgetting a removed profile clears its series notes and leaves the others`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "notes.preferences_pb") }
            val active = MutableStateFlow("kid")
            val notes = SeriesNotes(store, active)
            notes.remember(SeriesNote(SeriesNotes.keysOf(show), source = "den", show = "s1", at = 1))
            active.value = "default"
            notes.remember(SeriesNote(SeriesNotes.keysOf(show), source = "box", show = "s1", at = 2))

            notes.forget("kid")

            assertEquals("box", notes.find(show)?.source)
            active.value = "kid"
            assertNull(notes.find(show))
        } finally {
            scope.cancel()
        }
    }
}
