// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.data.HomeRow
import tv.halko.app.data.settings.HomeLayout
import tv.halko.app.data.settings.HomeRowPref
import tv.halko.app.data.settings.SettingsRepository
import tv.halko.app.data.smart.PictureRule
import tv.halko.app.data.smart.QualityRule
import tv.halko.app.data.smart.SmartList
import tv.halko.app.data.smart.SmartSort
import tv.halko.app.data.smart.TitleRule
import tv.halko.app.data.smart.WatchRule
import tv.halko.app.ui.live.SettingRow
import tv.halko.app.ui.live.TextEdit
import tv.halko.app.ui.live.settingChoices
import tv.halko.app.ui.live.settingsGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

/** What Settings › Appearance › Smart lists shows. */
data class SmartListsState(
    val lists: List<SmartList> = emptyList(),
    /** What each list matches now, by list id; a list not yet answered is absent. */
    val matches: Map<String, List<String>> = emptyMap(),
    val genres: List<String> = emptyList(),
    val contentRatings: List<String> = emptyList(),
    /** Server ids and names. */
    val servers: List<Pair<String, String>> = emptyList(),
)

/** Making and editing smart lists: Home rows built from the viewer's own rules. */
class SmartListsViewModel(
    private val repository: SettingsRepository,
    catalogRevision: Flow<Int>,
    matchesOf: suspend (List<SmartList>) -> List<HomeRow>,
    choicesOf: suspend () -> Pair<List<String>, List<String>>,
    servers: Flow<List<Pair<String, String>>>,
) : ViewModel() {

    val state: StateFlow<SmartListsState> = combine(
        repository.smartLists,
        combine(repository.smartLists, catalogRevision) { lists, _ -> lists }.map { lists ->
            matchesOf(lists).associate { row -> row.id.removePrefix(HomeRowPref.LIST_PREFIX) to row.items.map { it.title } }
        },
        catalogRevision.map { choicesOf() },
        servers,
    ) { lists, matches, choices, names -> SmartListsState(lists, matches, choices.first, choices.second, names) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SmartListsState())

    private fun update(change: (List<SmartList>) -> List<SmartList>) {
        viewModelScope.launch { repository.updateSmartLists(change) }
    }

    private fun edit(id: String, change: (SmartList) -> SmartList) = update { all -> all.map { if (it.id == id) change(it) else it } }

    private fun add(template: SmartList) = update { all ->
        all + template.copy(id = UUID.randomUUID().toString().take(8), name = SmartList.uniqueName(template.name, all))
    }

    private fun toggleOnHome(key: String) {
        viewModelScope.launch { repository.updateHomeLayout { it.toggled(key) } }
    }

    /** The "Smart lists" row of Appearance, opening the lists and the ways to add one. */
    fun row(s: SmartListsState, layout: HomeLayout): SettingRow {
        val adding = SmartList.PRESETS.map { preset ->
            SettingRow(preset.name, describe(preset), section = "Ready made", back = true) { add(preset) }
        } + SettingRow("Blank list", "Choose every rule yourself", section = "Your own", back = true) {
            add(SmartList("", "My list"))
        }
        val rows = listOf(settingsGroup("Add a list", adding)) + s.lists.map { listRow(it, s, layout) }
        return settingsGroup("Smart lists", rows, value = if (s.lists.isEmpty()) "Your own Home rows" else "${s.lists.size}")
    }

    private fun listRow(list: SmartList, s: SmartListsState, layout: HomeLayout): SettingRow {
        val id = list.id
        val key = HomeRowPref.LIST_PREFIX + id
        val onHome = layout.rows.firstOrNull { it.key == key }?.shown ?: true
        val found = s.matches[id]

        /** The TV steps to the next of [choices] with OK; the phone lists them, each named by [label]. */
        fun <T> choice(title: String, section: String, choices: List<T>, current: T, label: (T) -> String, set: (SmartList, T) -> SmartList) =
            SettingRow(
                title, label(current), section = section,
                choices = settingChoices(choices, current, label) { v -> edit(id) { set(it, v) } },
            ) { edit(id) { set(it, choices[(choices.indexOf(current) + 1) % choices.size]) } }

        fun toggle(title: String, section: String, on: Boolean, set: (SmartList, Boolean) -> SmartList) =
            SettingRow(title, if (on) "Yes" else "Any", section = section) { edit(id) { set(it, !on) } }

        /** A sub-page ticking any number of [all]; ones already chosen stay listed even when the catalogue drops them. */
        fun several(title: String, section: String, all: List<String>, chosen: Set<String>, none: String, set: (SmartList, Set<String>) -> SmartList): SettingRow {
            val options = (all + chosen).distinct()
            val clear = SettingRow("Clear", if (chosen.isEmpty()) "" else "${chosen.size} chosen") { edit(id) { set(it, emptySet()) } }
            val children = listOf(clear) + options.map { option ->
                SettingRow(option, if (option in chosen) "✓" else "") {
                    edit(id) { set(it, if (option in chosen) chosen - option else chosen + option) }
                }
            }
            val value = when {
                chosen.isEmpty() -> none
                chosen.size <= 2 -> chosen.joinToString(", ")
                else -> "${chosen.size} chosen"
            }
            return SettingRow(title, value, children = children, section = section)
        }

        val what = "What goes in"
        val file = "Picture and sound"
        val order = "Order"
        val decades = listOf<Int?>(null, 2020, 2010, 2000, 1990, 1980, 1970, 1960, 1950)
        val serverIds = listOf<String?>(null) + s.servers.map { it.first }

        val rows = buildList {
            add(
                SettingRow(
                    "Name", list.name,
                    edit = TextEdit(list.name, "The row's title on Home.") { typed ->
                        val wanted = typed.trim()
                        if (wanted.isNotEmpty()) update { all ->
                            all.map { if (it.id == id) it.copy(name = SmartList.uniqueName(wanted, all.filter { o -> o.id != id })) else it }
                        }
                    },
                ),
            )
            add(SettingRow("On Home", if (onHome) "On" else "Off") { toggleOnHome(key) })
            add(
                SettingRow(
                    "Matches now",
                    when {
                        found == null -> "Checking…"
                        found.isEmpty() -> "Nothing, so the row is hidden"
                        found.size >= list.limit -> "${found.size} or more"
                        else -> "${found.size}"
                    },
                    children = found?.takeIf { it.isNotEmpty() }?.map { SettingRow(it, "", key = "match:$it") },
                ),
            )
            add(choice("Films or shows", what, TitleRule.entries, list.titles, { it.label }) { l, v -> l.copy(titles = v) })
            add(choice("Watched", what, WatchRule.entries, list.watch, { it.label }) { l, v -> l.copy(watch = v) })
            add(several("Genres (any of)", what, s.genres, list.genres, "Any") { l, v -> l.copy(genres = v) })
            add(several("Leave out genres", what, s.genres, list.excludedGenres, "None") { l, v -> l.copy(excludedGenres = v) })
            add(choice("Decade", what, decades, list.decade, { d -> d?.let { "${it}s" } ?: "Any" }) { l, v -> l.copy(decade = v) })
            add(
                choice("Released", what, SmartList.RELEASE_YEARS, list.releasedWithinYears, ::releasedLabel) { l, v ->
                    l.copy(releasedWithinYears = v)
                },
            )
            add(choice("Lowest score", what, SmartList.SCORES, list.minScore, { n -> n?.let { "$it out of 10" } ?: "Any" }) { l, v -> l.copy(minScore = v) })
            add(several("Age ratings", what, s.contentRatings, list.contentRatings, "Any") { l, v -> l.copy(contentRatings = v) })
            add(
                choice("Longest film", what, SmartList.LENGTHS, list.maxMinutes, { n -> n?.let { "$it minutes" } ?: "Any" }) { l, v ->
                    l.copy(maxMinutes = v)
                },
            )
            add(choice("Added", what, SmartList.ADDED_DAYS, list.addedWithinDays, ::addedLabel) { l, v -> l.copy(addedWithinDays = v) })
            if (s.servers.size > 1 || list.server != null) {
                val name = { server: String? -> server?.let { chosen -> s.servers.firstOrNull { it.first == chosen }?.second ?: "A removed server" } ?: "All" }
                add(choice("Server", what, serverIds, list.server, name) { l, v -> l.copy(server = v) })
            }
            add(choice("Resolution", file, QualityRule.entries, list.quality, { it.label }) { l, v -> l.copy(quality = v) })
            add(choice("HDR", file, PictureRule.entries, list.picture, { it.label }) { l, v -> l.copy(picture = v) })
            add(toggle("Dolby Atmos only", file, list.atmos) { l, v -> l.copy(atmos = v) })
            add(toggle("With subtitles only", file, list.subtitles) { l, v -> l.copy(subtitles = v) })
            add(choice("Sorted by", order, SmartSort.entries, list.sort, { it.label }) { l, v -> l.copy(sort = v) })
            add(choice("Titles in the row", order, SmartList.LIMITS, list.limit, { "Up to $it" }) { l, v -> l.copy(limit = v) })
            add(
                SettingRow(
                    "Delete this list", "", section = " ",
                    children = listOf(SettingRow("Yes, delete it", list.name) { update { all -> all.filter { it.id != id } } }),
                ),
            )
        }
        val value = listOfNotNull(if (onHome) null else "Off Home", found?.let { if (it.size == 1) "1 title" else "${it.size} titles" })
        return SettingRow(list.name, value.joinToString(" · "), children = rows, key = key)
    }

    private fun releasedLabel(years: Int?) = when (years) {
        null -> "Any time"
        1 -> "This year"
        else -> "Last $years years"
    }

    private fun addedLabel(days: Int?) = when (days) {
        null -> "Any time"
        365 -> "In the last year"
        else -> "In the last $days days"
    }

    /** A few words on what a ready-made list holds. */
    private fun describe(l: SmartList): String = listOfNotNull(
        l.titles.takeIf { it != TitleRule.BOTH }?.label,
        l.watch.takeIf { it != WatchRule.ANY }?.label,
        l.quality.takeIf { it != QualityRule.ANY }?.label,
        l.picture.takeIf { it != PictureRule.ANY }?.label,
        "Atmos".takeIf { l.atmos },
        l.minScore?.let { "scored $it+" },
        l.maxMinutes?.let { "up to $it minutes" },
        l.addedWithinDays?.let { addedLabel(it).replaceFirst("In the", "added in the") },
        l.sort.takeIf { it == SmartSort.RANDOM }?.label,
    ).mapIndexed { i, words -> if (i == 0) words else words.lowercaseStart() }.joinToString(", ")

    /** Mid-sentence casing; names such as Dolby, Atmos and 4K keep theirs. */
    private fun String.lowercaseStart() = if (startsWith("Dolby") || startsWith("Atmos")) this else replaceFirstChar { it.lowercase() }
}
