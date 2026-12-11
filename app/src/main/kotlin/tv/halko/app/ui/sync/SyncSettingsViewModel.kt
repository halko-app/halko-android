// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import tv.halko.app.data.IntegrationHelp
import tv.halko.app.data.sync.ServiceSync
import tv.halko.app.data.sync.SyncDirection
import tv.halko.app.data.sync.SyncServiceIds
import tv.halko.app.data.sync.SyncTiming
import tv.halko.app.provider.SetupHelp
import tv.halko.app.data.SourceManager
import tv.halko.app.data.sync.SignInState
import tv.halko.app.data.sync.SyncManager
import tv.halko.app.data.sync.SyncSettings
import tv.halko.app.data.sync.Tracker
import tv.halko.app.data.sync.TrackerState
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig
import tv.halko.app.ui.common.Integration
import tv.halko.app.ui.live.SettingRow
import tv.halko.app.ui.live.TextEdit
import tv.halko.app.ui.live.logoFor
import tv.halko.app.ui.live.logoOf
import tv.halko.app.ui.live.settingsGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SyncSettingsViewModel(
    private val manager: SyncManager,
    sources: SourceManager,
    /** On a TV, links point to the web configuration instead of opening a browser. */
    private val television: Boolean = false,
    /** Opens a web page in the phone's browser. */
    private val openLink: (String) -> Unit = {},
    /** The web configuration's address when it is on, for the TV's pointer to it. */
    private val webAddress: () -> String? = { null },
) : ViewModel() {

    val settings: StateFlow<SyncSettings> = manager.settings
    val syncing: StateFlow<Boolean> = manager.syncing
    val sources: StateFlow<List<SourceConfig>> = sources.configs
    val signIns: StateFlow<Map<Tracker, SignInState>> = manager.trackers.signIns

    private val _connectError = MutableStateFlow<String?>(null)
    val connectError: StateFlow<String?> = _connectError.asStateFlow()
    private val _connecting = MutableStateFlow(false)
    val connecting: StateFlow<Boolean> = _connecting.asStateFlow()

    private fun connect(apiKey: String) {
        if (_connecting.value || apiKey.isBlank()) return
        _connecting.value = true
        _connectError.value = null
        viewModelScope.launch {
            try {
                manager.connect(apiKey)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                _connectError.value = e.message
            } catch (e: Exception) {
                _connectError.value = "Couldn't connect to MDBList."
            } finally {
                _connecting.value = false
            }
        }
    }

    fun cancelSignIn(tracker: Tracker) = manager.trackers.cancelSignIn(tracker)

    private fun update(change: (SyncSettings) -> SyncSettings) {
        viewModelScope.launch { manager.update(change) }
    }

    fun status(s: SyncSettings, syncing: Boolean): String {
        if (!s.connected) return "Not connected. Pick a service below."
        val who = "Connected: " + s.accounts.joinToString { (service, account) -> listOfNotNull(service, account?.let { "($it)" }).joinToString(" ") }
        if (syncing) return "$who · syncing…"
        return listOfNotNull(
            who,
            s.latestSyncEpochMs?.let { "last sync ${tv.halko.app.ui.common.DateWords.dayAndTime(it)}" },
            s.lastResult,
        ).joinToString(" · ")
    }

    fun rows(
        s: SyncSettings,
        sources: List<SourceConfig>,
        signIns: Map<Tracker, SignInState>,
        connecting: Boolean,
        connectError: String?,
    ): List<SettingRow> = buildList {
        if (s.tracksWatched) {
            val section = "Watched sync"
            add(
                SettingRow("Sync", SyncTiming.intervalLabel(s.intervalHours), section = section) {
                    update { it.copy(intervalHours = next(SyncTiming.INTERVAL_HOURS, it.intervalHours)) }
                },
            )
            sources.forEach { source ->
                val on = s.includes(source)
                add(
                    SettingRow(
                        "Sync ${tv.halko.app.ui.sources.shownName(source)}",
                        if (on) "On" else "Off",
                        section = section,
                        sample = logoFor(source.factoryKind),
                    ) { update { it.withServerSwitch(source, !it.includes(source)) } },
                )
            }
            add(SettingRow("Sync now", "", section = section) { manager.syncNow() })
            // Rarely changed, with a safe default: kept out of the way, last in the section.
            add(
                settingsGroup(
                    "Advanced",
                    listOf(
                        SettingRow("A first sync looks back", SyncTiming.lookbackLabel(s.lookbackDays)) {
                            update { it.copy(lookbackDays = next(SyncTiming.LOOKBACK_DAYS, it.lookbackDays)) }
                        },
                    ),
                    value = "",
                ).copy(section = section),
            )
        }
        add(mdblist(s, connecting, connectError).copy(section = "Accounts"))
        Tracker.entries.forEach { add(tracker(it, s, s.trackers[it] ?: TrackerState(), signIns[it]).copy(section = "Accounts")) }
    }

    /** What each connected service syncs: watched history's direction, the watchlist and scrobbling. */
    private fun options(id: String, s: SyncSettings): List<SettingRow> {
        val o = s.options(id)
        fun change(edit: (ServiceSync) -> ServiceSync) = update { cur ->
            val own = cur.options(id)
            cur.copy(services = cur.services + (id to edit(own)))
        }
        val watchlist = SettingRow("Watchlist on Home and title pages", if (o.watchlist) "On" else "Off") { change { it.copy(watchlist = !it.watchlist) } }
        if (Tracker.of(id)?.tracksWatched == false) return listOf(watchlist)
        return listOf(
            SettingRow(
                "Watched history",
                (o.direction ?: SyncDirection.TWO_WAY).label,
                // Four values, one of them "Off": a list on the phone, never a switch that is off in one state only.
                choices = tv.halko.app.ui.live.settingChoices(SyncDirection.entries, o.direction ?: SyncDirection.TWO_WAY, { it.label }) { v ->
                    change { it.copy(direction = v) }
                },
            ) {
                change { it.copy(direction = next(SyncDirection.entries, it.direction ?: SyncDirection.TWO_WAY)) }
            },
            watchlist,
            SettingRow("Scrobble what I'm watching", if (o.scrobble != false) "On" else "Off") { change { it.copy(scrobble = it.scrobble == false) } },
        )
    }

    /**
     * The steps to connect, one row each, after what setting it up involves. The phone adds a row that opens the page
     * where it starts; the TV points to the web configuration, where the same steps have links.
     */
    private fun howTo(help: SetupHelp): SettingRow {
        val steps = help.steps.mapIndexed { i, step -> SettingRow("${i + 1}. $step", "", key = "step$i") }
        val link = help.link?.let { url ->
            if (television) {
                SettingRow(
                    "Easier on a phone or computer",
                    "",
                    detail = webAddress()?.let { "Open $it in a browser: the web configuration has these steps with links." }
                        ?: "Turn on Settings › Web configuration, then open its address in a browser: it has these steps with links.",
                    key = "web",
                )
            } else {
                SettingRow("Open ${help.linkLabel ?: url}", "", key = "link") { openLink(url) }
            }
        }
        return settingsGroup("How to connect", listOfNotNull(help.intro?.let { SettingRow(it, "", key = "intro") }) + steps + listOfNotNull(link))
    }

    private fun mdblist(s: SyncSettings, connecting: Boolean, error: String?): SettingRow {
        val children = if (s.mdblistConnected) {
            listOf(SettingRow("Signed in as", s.account.orEmpty())) + options(SyncServiceIds.MDBLIST, s) +
                SettingRow("Disconnect MDBList", "") { viewModelScope.launch { manager.disconnect() } }
        } else {
            listOfNotNull(
                SettingRow(
                    "API key",
                    if (connecting) "Checking…" else "Not set",
                    edit = TextEdit("", "From mdblist.com › Preferences › API: a string of letters and numbers.", secret = true, onSave = ::connect),
                ),
                error?.let { SettingRow(it, "") },
                howTo(IntegrationHelp.MDBLIST),
            )
        }
        return settingsGroup("MDBList", children, if (s.mdblistConnected) s.account.orEmpty() else "Not connected", logoOf(Integration.MDBLIST))
    }

    private fun tracker(t: Tracker, s: SyncSettings, state: TrackerState, progress: SignInState?): SettingRow {
        val accounts = manager.trackers
        val checking = progress == SignInState.Starting && state.clientId == null
        val clientId = SettingRow(
            "App client ID",
            when {
                checking -> "Checking…"
                state.ownClientId != null -> "Set"
                state.builtInClientId != null -> "Built in"
                else -> "Not set"
            },
            edit = TextEdit(
                state.ownClientId.orEmpty(),
                "Register an app at ${t.registerAt} (see How to connect), then enter its Client ID. No secret is needed.",
            ) { value -> viewModelScope.launch { accounts.setClientId(t, value) } },
        )
        val children = buildList {
            if (state.signedIn) {
                add(SettingRow("Signed in as", state.account.orEmpty()))
                addAll(options(t.id, s))
                add(SettingRow("Sign out of ${t.label}", "") { viewModelScope.launch { accounts.signOut(t) } })
            } else if (state.clientId != null) {
                add(SettingRow("Sign in", if (progress == SignInState.Starting) (if (t.ownClientId) "Getting a code…" else "Starting…") else if (t.ownClientId) "With a code" else "On your phone or computer") { accounts.beginSignIn(t) })
            }
            (progress as? SignInState.Failed)?.let { add(SettingRow(it.message, "")) }
            if (t.ownClientId) add(clientId) else if (state.clientId == null) add(SettingRow("TMDB key needed", "", detail = "TMDB uses the key you add in Settings › Discover."))
            if (!state.signedIn) add(howTo(t.help))
        }
        val value = if (state.signedIn) state.account.orEmpty() else "Not connected"
        val logo = when (t) {
            Tracker.TRAKT -> Integration.TRAKT
            Tracker.SIMKL -> Integration.SIMKL
            Tracker.TMDB -> Integration.TMDB
        }
        return settingsGroup(t.label, children, value, logoOf(logo))
    }

    private fun <T> next(choices: List<T>, current: T): T = choices[(choices.indexOf(current) + 1) % choices.size]

    companion object {
        /** Shown under the settings, as the services ask. */
        const val CREDITS = "${tv.halko.app.ui.about.Notices.TRAKT} ${tv.halko.app.ui.about.Notices.SIMKL} ${tv.halko.app.ui.about.Notices.TMDB}"

    }
}
