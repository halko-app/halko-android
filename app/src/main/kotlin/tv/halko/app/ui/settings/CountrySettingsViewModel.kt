// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import tv.halko.app.data.settings.CountrySetting
import tv.halko.app.data.settings.countries
import tv.halko.app.data.settings.countryName
import tv.halko.app.ui.live.SettingRow
import java.util.Locale

/** Settings › Country: one list of countries, the current one marked. */
class CountrySettingsViewModel(private val setting: CountrySetting) : ViewModel() {
    val code: StateFlow<String> = setting.code

    fun rows(current: String): List<SettingRow> {
        val list = countries(Locale.getDefault().country, current)
        return list.map { c ->
            SettingRow(
                title = c.name,
                value = if (c.code == current) "Current" else "",
                key = c.code,
                chosen = c.code == current,
                back = true,
            ) { viewModelScope.launch { setting.set(c.code) } }
        }
    }

    fun name(current: String): String = countryName(current)
}
