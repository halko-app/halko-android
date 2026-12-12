// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.notices

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeCentreTest {
    @Test
    fun `a check finishing after profile removal cannot restore its data`() = runTest {
        for (sweep in listOf(false, true)) {
            val store = object : DataStore<Preferences> {
                override val data = MutableStateFlow(emptyPreferences())
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    transform(data.value).also { data.value = it }
            }
            lateinit var centre: NoticeCentre
            centre = NoticeCentre(store, MutableStateFlow("old"), { emptyList() }, {
                if (sweep) centre.keepOnly { setOf("new") } else centre.forget("old")
                emptySet()
            }, this)
            centre.opened()
            assertTrue(store.data.value.asMap().isNotEmpty())
            centre.check()
            assertTrue(store.data.value.asMap().isEmpty())
        }
    }
}
