// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.Locale

/** A country the viewer can pick: its two-letter code and its English name. */
data class Country(val code: String, val name: String)

/**
 * The viewer's country, one value for the whole app. It decides which board's age ratings a bare "PG" or "M" belongs
 * to, where Discover looks for streaming services and which release dates it shows.
 */
class CountrySetting(
    private val dataStore: DataStore<Preferences>,
    scope: CoroutineScope,
    private val deviceCountry: () -> String? = { Locale.getDefault().country },
) {
    val code: StateFlow<String> = dataStore.data
        .map { resolveCountry(it[COUNTRY], it[DISCOVER_REGION], deviceCountry()) }
        .stateIn(scope, SharingStarted.Eagerly, resolveCountry(null, null, deviceCountry()))

    suspend fun set(code: String) {
        val clean = normaliseCountry(code) ?: return
        dataStore.edit { it[COUNTRY] = clean }
    }

    companion object {
        val COUNTRY = stringPreferencesKey("country")

        /** Discover's old Region box. Read once as a starting point so nobody's services change on upgrade. */
        val DISCOVER_REGION = stringPreferencesKey("discover_region")
    }
}

/** "au", " AU " and "UK" become "AU", "AU" and "GB"; anything that isn't two letters becomes null. */
fun normaliseCountry(raw: String?): String? {
    val c = raw?.trim()?.uppercase().orEmpty()
    if (c.length != 2 || !c.all { it in 'A'..'Z' }) return null
    return if (c == "UK") "GB" else c
}

/** The saved country, else the old Discover region, else the device's own, else "US". */
fun resolveCountry(saved: String?, oldDiscoverRegion: String?, deviceCountry: String?): String =
    normaliseCountry(saved) ?: normaliseCountry(oldDiscoverRegion) ?: normaliseCountry(deviceCountry) ?: "US"

/** The countries we put first in the list, after the device's own. */
private val SHORT_LIST = listOf("AU", "GB", "US", "CA", "NZ", "IE")

/**
 * Every country, the device's own first, then the short list, then the rest from A to Z. The viewer's current choice
 * is kept in the list even if the platform no longer knows its name.
 */
fun countries(deviceCode: String?, current: String? = null, isoCodes: Collection<String> = Locale.getISOCountries().toList()): List<Country> {
    fun named(code: String) = Country(code, countryName(code))
    val device = normaliseCountry(deviceCode)
    val known = isoCodes.mapNotNull(::normaliseCountry).toSet() + listOfNotNull(normaliseCountry(current))
    val first = (listOfNotNull(device) + SHORT_LIST).filter { it in known }.distinct()
    val rest = (known - first.toSet()).map(::named).sortedBy { it.name }
    return first.map(::named) + rest
}

/** The country's English name, or its code when it has none. */
fun countryName(code: String): String =
    Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH).ifBlank { code }
