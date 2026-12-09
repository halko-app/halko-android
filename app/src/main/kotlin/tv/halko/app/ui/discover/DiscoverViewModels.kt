// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.stateIn
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.data.discover.DiscoverRow
import tv.halko.app.data.discover.DiscoverSettings
import tv.halko.app.data.sync.SyncManager
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.TitleDetail
import tv.halko.app.discover.TmdbHttpException
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SyncIdentity

fun DiscoverTitle.key() = "$type:$tmdbId"

/**
 * [rows] with the profile's requests still on their way as the first row, "Your requests": one card for each title
 * (a show can have a request for each season), and the row only once however many times Discover loads.
 */
fun withRequestsRow(rows: List<DiscoverRow>, requests: List<tv.halko.app.core.model.TitleRequest>): List<DiscoverRow> {
    // Declined, cancelled and failed requests aren't on their way, and the card can't say why, so they stay off the row.
    val onTheirWay = requests.filter { it.state.onItsWay }
    if (onTheirWay.isEmpty()) return rows
    val row = DiscoverRow(
        "Your requests",
        onTheirWay.map { r -> DiscoverTitle(r.tmdbId, r.type, r.title, r.year, null, r.poster, null, null) }.distinctBy { it.key() },
    )
    return listOf(row) + rows.filterNot { it.title == row.title }
}

/** What to say when TMDB couldn't be asked: only a rejected key (HTTP 401) is blamed on the key. */
internal fun discoverFailureMessage(e: Throwable, page: String = "Discover"): String {
    val rejected = generateSequence(e) { it.cause }.any { it is TmdbHttpException && it.code == 401 }
    return if (rejected) "TMDB rejected your key. Check your TMDB key in Settings › Discover."
    else "Couldn't load $page. Check your connection and try again."
}

sealed interface DiscoverState {
    data object NotConfigured : DiscoverState
    data object Loading : DiscoverState
    data class Failed(val message: String) : DiscoverState
    /** [local] maps a title's [key] to the user's own copy. */
    data class Ready(
        val rows: List<DiscoverRow>,
        val local: Map<String, MediaRef> = emptyMap(),
        /** The streaming services to browse (Discover's main page only). */
        val services: List<tv.halko.app.discover.StreamingService> = emptyList(),
    ) : DiscoverState
}

class DiscoverViewModel(
    private val repository: DiscoverRepository,
    /** Titles on the viewer's online lists that no server has. */
    private val missingFromLists: suspend () -> List<tv.halko.app.core.model.ListedTitle> = { emptyList() },
    /** The streaming services and a row for each; off on the TV, which has a Services page for them. */
    private val withServices: Boolean = true,
    /** The servers' taste rows, Discover's main page only. */
    private val forYou: suspend () -> List<tv.halko.app.data.HomeRow> = { emptyList() },
) : ViewModel() {
    private val _state = MutableStateFlow<DiscoverState>(DiscoverState.Loading)
    val state: StateFlow<DiscoverState> = _state.asStateFlow()

    private val _forYou = MutableStateFlow<List<tv.halko.app.data.HomeRow>>(emptyList())

    /**
     * The servers' taste rows ("Because you watched …"), read apart from TMDB, so they show under TMDB's rows, under the
     * set-up prompt when there's no key, and under the message when TMDB can't be reached.
     */
    val forYouRows: StateFlow<List<tv.halko.app.data.HomeRow>> = _forYou.asStateFlow()

    private fun loadForYou() {
        viewModelScope.launch {
            val found = try { forYou() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            // A failed read keeps what was there.
            if (found != null) _forYou.value = found
        }
    }

    init {
        loadForYou()
        viewModelScope.launch {
            // The key, the region and the chosen services: any change redraws Discover (cached rows are reused).
            kotlinx.coroutines.flow.combine(
                repository.settings.map { it.tmdbKey to it.region }.distinctUntilChanged(),
                repository.savedServices,
            ) { setup, _ -> setup }.collectLatest { (key, _) ->
                if (key.isNullOrBlank()) _state.value = DiscoverState.NotConfigured else load(force = false)
            }
        }
    }

    fun reload() {
        loadForYou()
        viewModelScope.launch { load(force = true) }
    }

    private suspend fun load(force: Boolean) = kotlinx.coroutines.coroutineScope {
        if (_state.value !is DiscoverState.Ready) _state.value = DiscoverState.Loading
        val home = try {
            repository.home(force, withServices)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = DiscoverState.Failed(discoverFailureMessage(e))
            return@coroutineScope
        }
        val rows = home.rows
        if (rows.isEmpty()) {
            _state.value = DiscoverState.Failed("TMDB has nothing to show right now. Try again later.")
            return@coroutineScope
        }
        // Keep the in-library ticks already found, so a redraw doesn't flash them off.
        val before = _state.value as? DiscoverState.Ready
        _state.value = DiscoverState.Ready(rows, local = before?.local.orEmpty(), services = home.services)
        // The profile's requests still on their way, first, once the server answers.
        val requests = repository.myRequests()
        if (requests.isNotEmpty()) {
            _state.update { s -> if (s is DiscoverState.Ready) s.copy(rows = withRequestsRow(s.rows, requests)) else s }
        }
        // Titles from the viewer's online lists that no server has, after the first row.
        val fromLists = try {
            repository.fromYourLists(missingFromLists())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        fromLists?.let { row ->
            _state.update { s ->
                if (s is DiscoverState.Ready && s.rows.none { it.title == row.title }) {
                    val at = s.rows.indexOfFirst { it.title == "Trending this week" }.let { if (it < 0) 0 else it + 1 }
                    s.copy(rows = s.rows.take(at) + row + s.rows.drop(at))
                } else {
                    s
                }
            }
        }
        // Badge titles the user already has, row by row, without holding up the screen.
        rows.forEach { row ->
            val matches = repository.localMatches(row.items)
            if (matches.isNotEmpty()) {
                _state.update { s -> if (s is DiscoverState.Ready) s.copy(local = s.local + matches) else s }
            }
        }
    }
}

sealed interface DiscoverDetailState {
    data object Loading : DiscoverDetailState
    data class Failed(val message: String) : DiscoverDetailState
    data class Ready(
        val detail: TitleDetail,
        val local: MediaRef?,
        /** From Seerr, when it's set up; null without it. */
        val status: tv.halko.app.discover.RequestStatus? = null,
        /** The viewer's streaming services that carry it, in their order; empty unless they chose them. */
        val offers: List<tv.halko.app.discover.ServiceOffer> = emptyList(),
        /** Every server that has it, for "Available on": logo and name, as on a library title page. */
        val servers: List<tv.halko.app.ui.detail.ServerCopy> = emptyList(),
        /** Review scores: TMDB's own, then MDBList's when it's connected. The page keeps to the viewer's choice. */
        val ratings: List<tv.halko.app.core.model.Rating> = emptyList(),
        /** Whether it is on Halko's watchlist. */
        val inWatchlist: Boolean = false,
    ) : DiscoverDetailState
}

class DiscoverDetailViewModel(
    private val repository: DiscoverRepository,
    private val sync: SyncManager,
    private val type: MediaType,
    private val tmdbId: Long,
    /** The servers that have the title found at [MediaRef]; just that one when the catalogue can't say. */
    private val serversOf: suspend (MediaRef) -> List<tv.halko.app.ui.detail.ServerCopy> = { emptyList() },
) : ViewModel() {
    private val _state = MutableStateFlow<DiscoverDetailState>(DiscoverDetailState.Loading)
    val state: StateFlow<DiscoverDetailState> = _state.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    /** Result of the last action (added to watchlist, requested, or why not). */
    val message: StateFlow<String?> = _message.asStateFlow()
    val canRequest: Boolean get() = repository.canRequest
    private val _seerrSignIn = MutableStateFlow<tv.halko.app.data.discover.SeerrPrompt?>(null)
    /** The Seerr sign-in to ask for before a request can go; null when none is needed. */
    val seerrSignIn: StateFlow<tv.halko.app.data.discover.SeerrPrompt?> = _seerrSignIn.asStateFlow()
    private val _signingIn = MutableStateFlow(false)
    val signingIn: StateFlow<Boolean> = _signingIn.asStateFlow()

    private var job: kotlinx.coroutines.Job? = null

    init { load() }

    fun load() {
        job?.cancel()
        _state.value = DiscoverDetailState.Loading
        job = viewModelScope.launch {
            _state.value = try {
                val detail = repository.detail(type, tmdbId)
                val local = repository.findLocal(detail.title, ExternalIds(imdb = detail.imdbId, tvdb = detail.tvdbId))
                val tmdbScore = detail.title.rating?.let { listOf(tv.halko.app.core.model.Rating(tv.halko.app.core.model.Rating.Source.TMDB, it.toFloat())) }.orEmpty()
                DiscoverDetailState.Ready(detail, local, offers = repository.offersIn(detail), ratings = tmdbScore)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Assign before leaving: returning from inside the try expression skipped this before.
                _state.value = DiscoverDetailState.Failed("Couldn't load this title. Check your connection.")
                return@launch
            }
            val ready = _state.value as? DiscoverDetailState.Ready ?: return@launch
            launch {
                val on = runCatching { sync.watchlistContains(identity(ready.detail)) }.getOrDefault(false)
                _state.update { s -> if (s is DiscoverDetailState.Ready) s.copy(inWatchlist = on) else s }
            }
            // The servers and the other scores arrive after the page is up, so neither holds it back.
            ready.local?.let { ref ->
                launch {
                    val servers = runCatching { serversOf(ref) }.getOrNull().orEmpty()
                    _state.update { s -> if (s is DiscoverDetailState.Ready) s.copy(servers = servers) else s }
                }
            }
            if (sync.hasRatings) {
                launch {
                    val identity = SyncIdentity(type, ExternalIds(imdb = ready.detail.imdbId, tmdb = tmdbId, tvdb = ready.detail.tvdbId))
                    val more = try { sync.ratings(identity) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                    _state.update { s ->
                        if (s is DiscoverDetailState.Ready) s.copy(ratings = mergedScores(s.ratings, more)) else s
                    }
                }
            }
            // Request state arrives after the page is up; Seerr may be slower than TMDB.
            val status = repository.requestStatus(type, tmdbId)
            _state.update { s -> if (s is DiscoverDetailState.Ready) s.copy(status = status) else s }
        }
    }

    private fun identity(detail: TitleDetail) =
        SyncIdentity(type, ExternalIds(imdb = detail.imdbId, tmdb = tmdbId, tvdb = detail.tvdbId))

    /** Adds the title to Halko's watchlist, or takes it off when it is already there. */
    fun toggleWatchlist() {
        val ready = _state.value as? DiscoverDetailState.Ready ?: return
        val adding = !ready.inWatchlist
        act(if (adding) "Added to your watchlist." else "Taken off your watchlist.") {
            val t = ready.detail.title
            if (adding) {
                val out = repository.releaseDate(type, tmdbId) ?: t.released
                sync.addToWatchlist(identity(ready.detail), t.title, t.year, t.poster, out)
            }
            else sync.removeFromWatchlist(identity(ready.detail))
            _state.update { s -> if (s is DiscoverDetailState.Ready) s.copy(inWatchlist = adding) else s }
        }
    }

    fun request() = act("Requested. It will appear on your server once it's downloaded.") {
        val title = (_state.value as? DiscoverDetailState.Ready)?.detail?.title ?: return@act
        repository.request(type, tmdbId, title.title, title.year)
        _state.update { s -> if (s is DiscoverDetailState.Ready) s.copy(status = tv.halko.app.discover.RequestStatus.REQUESTED) else s }
    }

    /** Signs in to Seerr from the dialog, then makes the request it was asked for. */
    fun signInToSeerr(user: String, password: String) {
        val prompt = _seerrSignIn.value ?: return
        if (_signingIn.value) return
        _signingIn.value = true
        viewModelScope.launch {
            try {
                repository.signInToSeerr(user, password, prompt.email)
                _seerrSignIn.value = null
                request()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _seerrSignIn.value = prompt.copy(user = user, error = (e as? ProviderException)?.message ?: "That didn't work. Try again.")
            } finally {
                _signingIn.value = false
            }
        }
    }

    fun dismissSeerrSignIn() {
        _seerrSignIn.value = null
    }

    private fun act(success: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _message.value = try {
                block()
                success
            } catch (e: CancellationException) {
                throw e
            } catch (e: tv.halko.app.data.discover.SeerrSignInNeeded) {
                _seerrSignIn.value = e.prompt
                null
            } catch (e: ProviderException) {
                e.message
            } catch (e: Exception) {
                "That didn't work. Try again."
            }
        }
    }
}

class DiscoverSettingsViewModel(
    private val repository: DiscoverRepository,
    /** The active profile's watchlist, for its settings; null leaves them out. */
    private val watchlist: tv.halko.app.data.watchlist.Watchlist? = null,
) : ViewModel() {
    /** The active profile's watchlist settings. */
    val watchlistOptions: StateFlow<tv.halko.app.data.watchlist.WatchlistOptions> =
        (watchlist?.options ?: kotlinx.coroutines.flow.flowOf(tv.halko.app.data.watchlist.WatchlistOptions()))
            .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), tv.halko.app.data.watchlist.WatchlistOptions())

    /** The name the active profile is signed in to Seerr as, or null. */
    val seerrAccount: StateFlow<String?> = repository.seerrAccount.map { it?.name }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), null)

    fun signOutOfSeerr() {
        viewModelScope.launch { runCatching { repository.signOutOfSeerr() } }
    }

    /** Seerr ended the profile's sign-in, and it hasn't signed in again. */
    val seerrEnded: StateFlow<Boolean> = repository.seerrSignInEnded
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), false)

    private val _seerrSignIn = MutableStateFlow<tv.halko.app.data.discover.SeerrPrompt?>(null)
    /** What the sign-in dialog asks; null while it isn't open. */
    val seerrSignIn: StateFlow<tv.halko.app.data.discover.SeerrPrompt?> = _seerrSignIn.asStateFlow()
    private val _signingIn = MutableStateFlow(false)
    val signingIn: StateFlow<Boolean> = _signingIn.asStateFlow()
    private val _seerrError = MutableStateFlow<String?>(null)
    /** Why signing in couldn't start (Seerr refused this profile's Plex account, say); null when it could. */
    val seerrError: StateFlow<String?> = _seerrError.asStateFlow()

    /** Signs in: by itself where the profile's server allows, otherwise the dialog opens. */
    fun startSeerrSignIn() {
        if (_signingIn.value) return
        _signingIn.value = true
        _seerrError.value = null
        viewModelScope.launch {
            try {
                _seerrSignIn.value = repository.startSeerrSignIn()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _seerrError.value = (e as? ProviderException)?.message ?: "That didn't work. Try again."
            } finally {
                _signingIn.value = false
            }
        }
    }

    fun signInToSeerr(user: String, password: String) {
        val prompt = _seerrSignIn.value ?: return
        if (_signingIn.value) return
        _signingIn.value = true
        viewModelScope.launch {
            try {
                repository.signInToSeerr(user, password, prompt.email)
                _seerrSignIn.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _seerrSignIn.value = prompt.copy(user = user, error = (e as? ProviderException)?.message ?: "That didn't work. Try again.")
            } finally {
                _signingIn.value = false
            }
        }
    }

    fun dismissSeerrSignIn() {
        _seerrSignIn.value = null
    }

    fun toggleLeaveWhenWatched() {
        viewModelScope.launch { watchlist?.run { changeOptions(profileId) { it.copy(leaveWhenWatched = !it.leaveWhenWatched) } } }
    }

    /** Phones: notifications when a watchlist title comes out (the permission is asked for before this is turned on). */
    fun setNotifyOnPhone(on: Boolean) {
        viewModelScope.launch { watchlist?.run { changeOptions(profileId) { it.copy(notifyOnPhone = on) } } }
    }

    val settings: StateFlow<DiscoverSettings> = repository.settings
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()
    val hideMissingApps: StateFlow<Boolean> = repository.hideMissingApps

    fun toggleHideMissingApps() {
        viewModelScope.launch { repository.setHideMissingApps(!hideMissingApps.value) }
    }

    val serviceUses: StateFlow<tv.halko.app.data.discover.ServiceUses> = repository.serviceUses
    val myServices: StateFlow<List<tv.halko.app.discover.StreamingService>?> = repository.myServices

    private fun changeUses(edit: (tv.halko.app.data.discover.ServiceUses) -> tv.halko.app.data.discover.ServiceUses) {
        viewModelScope.launch { repository.setServiceUses(edit(repository.serviceUses.value)) }
    }

    /**
     * Settings › Discover & requests › Where services show: a switch for title pages and one for the Services page's
     * rows, then each chosen service with the same two switches of its own.
     */
    fun serviceUseRows(
        uses: tv.halko.app.data.discover.ServiceUses,
        mine: List<tv.halko.app.discover.StreamingService>?,
    ): List<tv.halko.app.ui.live.SettingRow> {
        fun onOff(on: Boolean) = if (on) "On" else "Off"
        val all = listOf(
            tv.halko.app.ui.live.SettingRow(
                SERVICE_TITLES_ROW,
                onOff(uses.titles),
                section = "All your services",
                detail = "Offer to play a title in the service's app",
            ) { changeUses { it.copy(titles = !it.titles) } },
            tv.halko.app.ui.live.SettingRow(
                SERVICE_ROWS_ROW,
                onOff(uses.rows),
                section = "All your services",
                detail = "A row of each service's titles",
            ) { changeUses { it.copy(rows = !it.rows) } },
        )
        val each = mine.orEmpty().map { service ->
            val titles = uses.onTitles(service.id)
            val rows = uses.inRows(service.id)
            tv.halko.app.ui.live.SettingRow(
                title = service.name,
                value = serviceUseValue(titles, rows),
                section = "Each service",
                key = "service:${service.id}",
                children = listOf(
                    tv.halko.app.ui.live.SettingRow(SERVICE_TITLES_ROW, onOff(titles), detail = if (!uses.titles) "Off for all services" else null) {
                        changeUses { it.withTitles(service.id, service.id in it.offTitles) }
                    },
                    tv.halko.app.ui.live.SettingRow(SERVICE_ROWS_ROW, onOff(rows), detail = if (!uses.rows) "Off for all services" else null) {
                        changeUses { it.withRows(service.id, service.id in it.offRows) }
                    },
                ),
            )
        }
        // Nothing to set one by one until services are chosen: say so rather than leave the page short.
        val none = if (each.isEmpty()) {
            listOf(
                tv.halko.app.ui.live.SettingRow(
                    "No services chosen yet",
                    "",
                    section = "Each service",
                    detail = "Choose yours in Streaming services; each then gets its own switches here.",
                ) {},
            )
        } else {
            emptyList()
        }
        return all + each + none
    }

    fun save(new: DiscoverSettings) {
        if (_saving.value) return
        _saving.value = true
        viewModelScope.launch {
            _status.value = try {
                repository.save(new)
                "Saved."
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                e.message
            } catch (e: Exception) {
                "Couldn't save. Check the details and your connection."
            } finally {
                _saving.value = false
            }
        }
    }
}

/** One streaming service's page in Discover. */
class DiscoverServiceViewModel(private val repository: DiscoverRepository, private val serviceId: Int) : ViewModel() {
    private val _state = MutableStateFlow<DiscoverState>(DiscoverState.Loading)
    val state: StateFlow<DiscoverState> = _state.asStateFlow()

    private val _service = MutableStateFlow<tv.halko.app.discover.StreamingService?>(null)
    val service: StateFlow<tv.halko.app.discover.StreamingService?> = _service.asStateFlow()

    private val _chosen = MutableStateFlow<Boolean?>(null)
    /** Whether the service is one of "My services"; null until known. */
    val chosen: StateFlow<Boolean?> = _chosen.asStateFlow()

    init {
        reload(force = false)
        viewModelScope.launch {
            repository.savedServices.collectLatest {
                _chosen.value = try {
                    repository.serviceChoices().firstOrNull { c -> c.service.id == serviceId }?.shown
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    /** Adds the service to "My services", or takes it out. */
    fun toggleChosen() {
        val now = _chosen.value ?: return
        viewModelScope.launch {
            try {
                repository.setServiceChosen(serviceId, !now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Nothing saved; the button stays as it was.
            }
        }
    }

    fun reload(force: Boolean = true) {
        viewModelScope.launch {
            _state.value = DiscoverState.Loading
            val rows = try {
                val service = _service.value
                    ?: repository.serviceChoices().firstOrNull { it.service.id == serviceId }?.service
                    ?: throw ProviderException("That service isn't available in your country.")
                _service.value = service
                repository.servicePage(service, force)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                _state.value = DiscoverState.Failed(e.message ?: "Couldn't load this service.")
                return@launch
            } catch (e: Exception) {
                _state.value = DiscoverState.Failed(discoverFailureMessage(e))
                return@launch
            }
            if (rows.isEmpty()) {
                _state.value = DiscoverState.Failed("TMDB has nothing listed for this service in your country.")
                return@launch
            }
            _state.value = DiscoverState.Ready(rows)
            rows.forEach { row ->
                val matches = repository.localMatches(row.items)
                if (matches.isNotEmpty()) {
                    _state.update { s -> if (s is DiscoverState.Ready) s.copy(local = s.local + matches) else s }
                }
            }
        }
    }
}

const val SERVICE_TITLES_ROW = "On title pages"
const val SERVICE_ROWS_ROW = "Rows on the Services page"

/** One service's row value in "Where services show". */
internal fun serviceUseValue(titles: Boolean, rows: Boolean): String = when {
    titles && rows -> "Title pages and a row"
    titles -> "Title pages only"
    rows -> "A row only"
    else -> "Off"
}

/** What Manage services says it is for: the services chosen there are also offered on titles. */
const val MANAGE_SERVICES_NOTE = "Choose your services and their order. Each one you show gets a row on the Services page and is offered on titles it carries; Settings › Discover & requests › Where services show turns either off. The list starts with the most popular services in your country, then well-known ones from the US, the UK, Canada, New Zealand and Australia."

/** Manage services: which services are the viewer's own, and in what order. */
class DiscoverServicesViewModel(private val repository: DiscoverRepository) : ViewModel() {
    private val _choices = MutableStateFlow<List<tv.halko.app.data.discover.ServiceChoice>>(emptyList())
    val choices: StateFlow<List<tv.halko.app.data.discover.ServiceChoice>> = _choices.asStateFlow()

    init {
        viewModelScope.launch { _choices.value = runCatching { repository.serviceChoices() }.getOrDefault(emptyList()) }
    }

    fun entries(choices: List<tv.halko.app.data.discover.ServiceChoice>) =
        choices.map { tv.halko.app.ui.common.ReorderEntry(it.service.id.toString(), it.service.label, it.service.originLabel, hidden = !it.shown, image = it.service.logo) }

    fun toggle(entry: tv.halko.app.ui.common.ReorderEntry) = change { list ->
        list.map { if (it.service.id.toString() == entry.key) it.copy(shown = !it.shown) else it }
    }

    fun move(entry: tv.halko.app.ui.common.ReorderEntry, delta: Int) = change { list ->
        val from = list.indexOfFirst { it.service.id.toString() == entry.key }
        if (from < 0) return@change list
        val to = (from + delta).coerceIn(0, list.lastIndex)
        list.toMutableList().apply { add(to, removeAt(from)) }
    }

    private fun change(edit: (List<tv.halko.app.data.discover.ServiceChoice>) -> List<tv.halko.app.data.discover.ServiceChoice>) {
        val next = edit(_choices.value)
        _choices.value = next
        viewModelScope.launch { repository.saveServiceChoices(next) }
    }
}

/** MDBList's scores in its order, with TMDB's own score kept when MDBList has none for TMDB. */
internal fun mergedScores(own: List<tv.halko.app.core.model.Rating>, more: List<tv.halko.app.core.model.Rating>): List<tv.halko.app.core.model.Rating> =
    more.distinctBy { it.source } + own.filter { o -> more.none { it.source == o.source } }
