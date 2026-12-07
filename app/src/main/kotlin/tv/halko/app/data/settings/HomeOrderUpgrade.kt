// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import tv.halko.app.data.smart.SmartList

internal val HOME_ROWS_KEY = stringPreferencesKey("home_rows")
internal val SMART_LISTS_KEY = stringPreferencesKey("smart_lists")

/**
 * Moves a saved home to the current default order, once, if its order was never changed (see
 * [HomeLayout.upgradeSaved]). Done once, so an order later arranged to look like the earlier one is left alone.
 */
object HomeOrderUpgrade : DataMigration<Preferences> {
    private val ORDER_VERSION = intPreferencesKey("home_order_version")
    private const val CURRENT = 1

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = (currentData[ORDER_VERSION] ?: 0) < CURRENT

    override suspend fun migrate(currentData: Preferences): Preferences {
        val next = currentData.toMutablePreferences()
        HomeLayout.upgradeSaved(next[HOME_ROWS_KEY], SmartList.decode(next[SMART_LISTS_KEY]).map { it.id })?.let { next[HOME_ROWS_KEY] = it }
        next[ORDER_VERSION] = CURRENT
        return next.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}
