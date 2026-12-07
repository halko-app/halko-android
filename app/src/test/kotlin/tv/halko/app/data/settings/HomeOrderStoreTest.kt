// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HomeOrderStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val rows = stringPreferencesKey("home_rows")

    /** The order every home had until it was arranged, as betas 1 to 4 saved it. */
    private val earlierDefault = "CONTINUE_WATCHING,WATCHLIST,RECOMMENDED,!ON_NOW,!LIBRARY_ADDED,FAVOURITES,FOR_YOU,SERVER_ROWS"

    /** Writes [saved] as an earlier version would have, then opens the store as this version does. */
    private fun withStored(saved: String, test: suspend (SettingsRepository) -> Unit) = runBlocking {
        val file = File(folder.root, "settings.preferences_pb")
        val before = CoroutineScope(Dispatchers.IO + Job())
        PreferenceDataStoreFactory.create(scope = before) { file }.edit { it[rows] = saved }
        before.coroutineContext.job.cancel()
        before.coroutineContext.job.join()
        val now = CoroutineScope(Dispatchers.IO + Job())
        try {
            test(SettingsRepository(PreferenceDataStoreFactory.create(migrations = listOf(HomeOrderUpgrade), scope = now) { file }))
        } finally {
            now.cancel()
        }
    }

    @Test
    fun `opening the store moves a home that was never arranged to the new order`() = withStored(earlierDefault) { settings ->
        val layout = settings.homeLayout.first()
        assertEquals(HomeLayout.DEFAULT_ROWS.map { it.key }, layout.rows.map { it.key })
        assertFalse(layout.rows.first { it.key == "ON_NOW" }.shown)
    }

    @Test
    fun `an order arranged back to the earlier one stays put`() = withStored(earlierDefault) { settings ->
        val earlier = HomeLayout.decode(earlierDefault).map { it.key }
        settings.updateHomeLayout { it.reordered(earlier) }
        assertEquals(earlier, settings.homeLayout.first().rows.map { it.key })
    }

    @Test
    fun `reset puts the default order back`() = withStored("ON_NOW,FAVOURITES,CONTINUE_WATCHING") { settings ->
        settings.updateHomeLayout { it.toggled(HomeRowType.WATCHLIST) }
        settings.resetHomeOrder()
        val layout = settings.homeLayout.first()
        assertEquals(HomeLayout.DEFAULT_ROWS.map { it.key }, layout.rows.map { it.key })
        assertFalse(layout.rows.first { it.key == "WATCHLIST" }.shown)
    }
}
