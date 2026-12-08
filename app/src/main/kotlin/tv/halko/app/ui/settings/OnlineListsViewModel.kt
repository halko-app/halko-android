// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.halko.app.data.lists.ListSource
import tv.halko.app.data.lists.ListStatus
import tv.halko.app.data.lists.OnlineList
import tv.halko.app.data.lists.OnlineLists
import tv.halko.app.data.lists.Suggestion
import tv.halko.app.data.settings.HomeLayout
import tv.halko.app.data.settings.HomeRowPref
import tv.halko.app.data.settings.SettingsRepository
import tv.halko.app.ui.live.SettingRow
import tv.halko.app.ui.live.TextEdit
import tv.halko.app.ui.live.settingsGroup

/** What Settings › Appearance › Online lists shows. */
data class OnlineListsState(
    /** The lists switched on. */
    val lists: List<OnlineList> = emptyList(),
    val suggestions: List<Suggestion> = emptyList(),
    val own: List<Suggestion> = emptyList(),
    val status: Map<String, ListStatus> = emptyMap(),
    /** Matched and total titles by list id. */
    val counts: Map<String, Pair<Int, Int>> = emptyMap(),
    val userSource: ListSource = ListSource.MDBLIST,
    val userName: String = "",
    val userResults: List<OnlineList> = emptyList(),
    val userMessage: String? = null,
    val addressMessage: String? = null,
    /** False until the suggestions have been asked for. */
    val loaded: Boolean = false,
)

/** What the Online lists rows do when pressed. */
interface OnlineListActions {
    fun setOn(list: OnlineList, on: Boolean)
    fun toggleOnHome(key: String)
    fun nextUserSource()
    fun findUser(name: String)
    fun addAddress(text: String)
    fun refresh(id: String)
    fun remove(id: String)
}

/** The "Online lists" group of Settings › Appearance. */
fun onlineListsRow(s: OnlineListsState, layout: HomeLayout, actions: OnlineListActions, now: Long = System.currentTimeMillis()): SettingRow {
    val on = s.lists.mapTo(HashSet()) { it.id }

    fun choice(list: OnlineList, section: String? = null) =
        SettingRow(list.name, if (list.id in on) "On" else "Off", section = section, key = "pick:${list.id}") { actions.setOn(list, list.id !in on) }

    val suggested = if (s.suggestions.isEmpty()) {
        listOf(
            SettingRow(
                if (s.loaded) "Connect MDBList, Trakt or TMDB in Settings › Watch history sync or Discover & requests to see suggestions." else "Looking for suggestions…",
                "",
            ),
        )
    } else {
        s.suggestions.map { choice(it.list, it.group) }
    }

    val user = buildList {
        add(SettingRow("Service", s.userSource.label) { actions.nextUserSource() })
        add(
            SettingRow(
                "User name", s.userName.ifEmpty { "Not set" },
                edit = TextEdit(s.userName, "Their user name on ${s.userSource.label}.") { actions.findUser(it) },
            ),
        )
        s.userMessage?.let { add(SettingRow(it, "")) }
        s.userResults.forEach { add(choice(it, "Their lists")) }
    }

    val children = buildList {
        add(settingsGroup("Suggested", suggested, value = if (s.suggestions.isEmpty()) "" else "${s.suggestions.count { it.list.id in on }} on"))
        if (s.own.isNotEmpty()) add(settingsGroup("Your lists", s.own.map { choice(it.list, it.group) }))
        add(settingsGroup("Another user's lists", user, value = "MDBList or Trakt"))
        add(
            SettingRow(
                "Add by address", s.addressMessage ?: "MDBList, Trakt or TMDB",
                edit = TextEdit("", "Paste or type a list's address, such as mdblist.com/lists/…") { actions.addAddress(it) },
            ),
        )
        add(SettingRow("Upload a file", "Upload IMDb or Letterboxd exports in the web configuration"))
        s.lists.forEach { add(listGroup(it, s, layout, actions, now)) }
    }
    return settingsGroup("Online lists", children, value = if (s.lists.isEmpty()) "Lists from MDBList, Trakt and TMDB" else "${s.lists.size} on")
}

private fun listGroup(list: OnlineList, s: OnlineListsState, layout: HomeLayout, actions: OnlineListActions, now: Long): SettingRow {
    val key = HomeRowPref.ONLINE_PREFIX + list.id
    val onHome = layout.rows.firstOrNull { it.key == key }?.shown ?: true
    val status = s.status[list.id]
    val counts = s.counts[list.id]
    val rows = buildList {
        add(SettingRow("On Home", if (onHome) "On" else "Off") { actions.toggleOnHome(key) })
        add(SettingRow("On your servers", counts?.let { "${it.first} of ${it.second}" } ?: "Checking…"))
        add(SettingRow("From", list.owner?.let { "${list.source.label}, ${it}" } ?: list.source.label))
        if (list.byTitle) add(SettingRow("Matched by title and year", "Letterboxd exports have no IDs"))
        add(SettingRow("Updated", status?.error ?: status?.fetchedAt?.let { ago(now - it) } ?: "Not yet"))
        if (!list.source.isUpload) add(SettingRow("Refresh now", "") { actions.refresh(list.id) })
        add(SettingRow("Remove", "", section = " ", children = listOf(SettingRow("Yes, remove it", list.name, back = true) { actions.remove(list.id) })))
    }
    val value = listOfNotNull(if (onHome) null else "Off Home", counts?.let { "${it.first} of ${it.second}" }).joinToString(" · ")
    return SettingRow(list.name, value, children = rows, section = "Your online lists", key = key)
}

private fun ago(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> if (minutes == 1L) "1 minute ago" else "$minutes minutes ago"
        minutes < 48 * 60 -> (minutes / 60).let { if (it == 1L) "1 hour ago" else "$it hours ago" }
        else -> "${minutes / (24 * 60)} days ago"
    }
}

/** Online lists: suggestions, the viewer's own, another user's, by address; each switched on becomes a Home row. */
class OnlineListsViewModel(
    private val lists: OnlineLists,
    private val settings: SettingsRepository,
    /**
     * Libraries ("server/library") outside Movies and TV Shows, which the Home rows leave out, so the counts do too.
     * Null while the places aren't known; the counts wait for them.
     */
    outsideMain: kotlinx.coroutines.flow.Flow<Set<String>?> = kotlinx.coroutines.flow.flowOf(emptySet()),
) : ViewModel(), OnlineListActions {

    private val extra = MutableStateFlow(OnlineListsState())

    private val counts = combine(lists.lists, lists.revision, outsideMain.filterNotNull()) { l, _, leaveOut -> l to leaveOut }
        .map { (l, leaveOut) -> lists.matchCounts(l, leaveOut) }

    val state: StateFlow<OnlineListsState> = combine(lists.lists, lists.status, extra, counts) { l, status, e, c ->
        e.copy(lists = l, status = status, counts = c)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OnlineListsState())

    init {
        viewModelScope.launch {
            val suggestions = lists.suggestions()
            extra.update { it.copy(suggestions = suggestions, loaded = true) }
            val own = lists.own()
            extra.update { it.copy(own = own) }
        }
        viewModelScope.launch { lists.refresh() }
    }

    fun row(s: OnlineListsState, layout: HomeLayout): SettingRow = onlineListsRow(s, layout, this)

    override fun setOn(list: OnlineList, on: Boolean) {
        viewModelScope.launch { lists.setOn(list, on) }
    }

    override fun toggleOnHome(key: String) {
        viewModelScope.launch { settings.updateHomeLayout { it.toggled(key) } }
    }

    override fun nextUserSource() {
        extra.update {
            val next = if (it.userSource == ListSource.MDBLIST) ListSource.TRAKT else ListSource.MDBLIST
            it.copy(userSource = next, userResults = emptyList(), userMessage = null)
        }
        extra.value.userName.takeIf { it.isNotBlank() }?.let(::findUser)
    }

    override fun findUser(name: String) {
        extra.update { it.copy(userName = name.trim(), userMessage = "Looking…", userResults = emptyList()) }
        viewModelScope.launch {
            lists.ofUser(extra.value.userSource, name).fold(
                onSuccess = { found ->
                    extra.update { it.copy(userResults = found, userMessage = if (found.isEmpty()) "No public lists" else null) }
                },
                onFailure = { e -> extra.update { it.copy(userMessage = e.message ?: "Couldn't find their lists.") } },
            )
        }
    }

    override fun addAddress(text: String) {
        if (text.isBlank()) return
        extra.update { it.copy(addressMessage = "Reading the list…") }
        viewModelScope.launch {
            val result = lists.addAddress(text)
            extra.update { it.copy(addressMessage = result.fold({ l -> "Added ${l.name}" }, { e -> e.message ?: "Couldn't add that list." })) }
        }
    }

    override fun refresh(id: String) {
        viewModelScope.launch { lists.refresh(id, force = true) }
    }

    override fun remove(id: String) {
        viewModelScope.launch { lists.remove(id) }
    }
}
