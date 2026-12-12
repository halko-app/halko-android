// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.lists

import tv.halko.app.BuildConfig
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.ServiceListInfo
import tv.halko.app.data.HomeRow
import tv.halko.app.data.catalog.MergedTitle
import tv.halko.app.data.settings.HomeRowPref
import tv.halko.app.discover.TmdbClient
import tv.halko.app.discover.TmdbHttpException
import tv.halko.app.sync.mdblist.MdbListHttpException
import tv.halko.app.sync.mdblist.MdbListLists
import tv.halko.app.sync.trakt.TraktHttpException
import tv.halko.app.sync.trakt.TraktLists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A list offered in Settings, under [group] ("MDBList", "Your Trakt lists" …). */
data class Suggestion(val list: OnlineList, val group: String)

/** When a list's titles were last read, how many it has, and what went wrong last time, if anything. */
data class ListStatus(val fetchedAt: Long?, val count: Int, val error: String? = null)

@Serializable
private data class CachedList(val fetchedAt: Long, val titles: List<ListedTitle>)

/**
 * The viewer's online lists: which are on, the titles each holds (cached on the device and read again after
 * [STALE_MS]), the suggested set, and the rows they make from the servers' catalogue.
 */
class OnlineLists(
    val lists: Flow<List<OnlineList>>,
    private val update: suspend ((List<OnlineList>) -> List<OnlineList>) -> Unit,
    cacheDir: File,
    /**
     * The merged titles that [the listed titles][ListedTitle] could match, matched by title or not, leaving out the
     * libraries given ("server/library"); never the whole catalogue.
     */
    private val catalogue: suspend (List<ListedTitle>, Boolean, Set<String>) -> List<MergedTitle>,
    private val mdbKey: suspend () -> String?,
    private val traktClientId: suspend () -> String?,
    /** The signed-in viewer's Trakt token, or null when nobody is signed in. */
    private val traktToken: suspend () -> (suspend () -> String)?,
    private val tmdb: () -> TmdbClient?,
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    /** Gives titles going into a row the overviews and backdrops the catalogue read leaves out. */
    private val hydrate: suspend (List<tv.halko.app.core.model.MediaItem>) -> List<tv.halko.app.core.model.MediaItem> = { it },
) {
    private val dir = File(cacheDir, "online-lists")
    private val cache = ConcurrentHashMap<String, CachedList>()
    private val uploadLock = Mutex()
    private val locks = ConcurrentHashMap<String, Mutex>()
    /** When each list next may be tried after a failure, so a failing list isn't asked again at every redraw. */
    private val retryAfter = ConcurrentHashMap<String, Long>()
    private val _status = MutableStateFlow<Map<String, ListStatus>>(emptyMap())
    val status: StateFlow<Map<String, ListStatus>> = _status.asStateFlow()
    private val _revision = MutableStateFlow(0)
    /** Bumps whenever a list's titles change, so Home redraws its rows. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    @Volatile private var mdbSuggestions: Pair<Long, List<Suggestion>>? = null

    /** The ready-made lists for the services that are set up: MDBList, then Trakt, then TMDB. */
    suspend fun suggestions(): List<Suggestion> {
        val out = ArrayList<Suggestion>()
        if (mdbKey() != null) out += mdblistSuggestions()
        if (traktClientId() != null) {
            out += TraktLists.CHARTS.map { (ref, name) -> Suggestion(OnlineList(idOf(ListSource.TRAKT, ref), name, ListSource.TRAKT, ref, ListOrigin.SUGGESTED), "Trakt") }
        }
        if (tmdb() != null) {
            out += TmdbClient.CHARTS.map { (ref, name) -> Suggestion(OnlineList(idOf(ListSource.TMDB, ref), name, ListSource.TMDB, ref, ListOrigin.SUGGESTED), "TMDB") }
        }
        return out
    }

    private suspend fun mdblistSuggestions(): List<Suggestion> {
        mdbSuggestions?.takeIf { now() < it.first }?.let { return it.second }
        val key = mdbKey() ?: return emptyList()
        val api = MdbListLists(http, key)
        val official = attempt { api.official() }
        val top = attempt { api.top(TOP_LISTS) }
        val found = official.orEmpty() + top.orEmpty()
        val made = found.map { Suggestion(it.toList(ListSource.MDBLIST, ListOrigin.SUGGESTED), "MDBList") }
        if (official != null || top != null) {
            val lifetime = if (official != null && top != null) STALE_MS else PARTIAL_MS
            mdbSuggestions = (now() + lifetime) to made
        }
        return made
    }

    private class OwnLists(val key: String?, val token: String?, val expiresAt: Long, val lists: List<Suggestion>)

    @Volatile private var ownLists: OwnLists? = null

    /** The signed-in viewer's own MDBList and Trakt lists, kept for a few minutes. */
    suspend fun own(): List<Suggestion> {
        val key = mdbKey()
        val clientId = traktClientId()
        val provider = if (clientId != null) traktToken() else null
        val token = provider?.let { attempt { it() } }
        val tokenFailed = provider != null && token == null
        ownLists?.takeIf { !tokenFailed && it.key == key && it.token == token && now() < it.expiresAt }
            ?.let { return it.lists }

        val mdb = if (key == null) emptyList() else attempt { MdbListLists(http, key).mine() }
        val trakt = if (token == null || clientId == null) emptyList() else attempt {
            TraktLists(http, clientId, USER_AGENT, { token }).mine()
        }
        val out = mdb.orEmpty().map { Suggestion(it.toList(ListSource.MDBLIST, ListOrigin.OWN), "Your MDBList lists") } +
            trakt.orEmpty().map { Suggestion(it.toList(ListSource.TRAKT, ListOrigin.OWN), "Your Trakt lists") }
        val complete = mdb != null && trakt != null
        val partial = key != null && token != null && (mdb != null || trakt != null)
        if (!tokenFailed && (complete || partial)) {
            val lifetime = if (complete) OWN_MS else PARTIAL_MS
            ownLists = OwnLists(key, token, now() + lifetime, out)
        }
        return out
    }

    /** [username]'s public lists on MDBList or Trakt. */
    suspend fun ofUser(source: ListSource, username: String): Result<List<OnlineList>> = runCatching {
        val name = username.trim()
        require(name.isNotEmpty()) { "Enter a user name." }
        try {
            val found = when (source) {
                ListSource.MDBLIST -> MdbListLists(http, mdbKey() ?: throw ListException("Connect MDBList in Settings › Watch history sync first.")).ofUser(name)
                ListSource.TRAKT -> TraktLists(http, traktClientId() ?: throw ListException("Enter a Trakt client ID in Settings › Watch history sync first."), USER_AGENT).ofUser(name)
                else -> throw ListException("Only MDBList and Trakt lists can be found by user name.")
            }
            found.map { it.toList(source, ListOrigin.USER, owner = it.owner ?: name) }
        } catch (e: ListException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ListException(friendly(source, e, user = true))
        }
    }

    /** Adds the list at [text], once its titles have been read. */
    suspend fun addAddress(text: String): Result<OnlineList> = runCatching {
        when (val address = parseListAddress(text)) {
            is ListAddress.ExportOnly -> throw ListException(
                "Export this list from ${if (address.source == ListSource.IMDB_FILE) "IMDb" else "Letterboxd"} and upload the file in the web configuration.",
            )
            ListAddress.Unknown -> throw ListException("That isn't an MDBList, Trakt or TMDB list address.")
            is ListAddress.Found -> {
                val name = if (address.source == ListSource.TMDB) attempt { tmdb()?.listName(address.ref) } else null
                val list = OnlineList(
                    idOf(address.source, address.ref),
                    name ?: nameFromSlug(address.ref.substringAfterLast('/')),
                    address.source,
                    address.ref,
                    ListOrigin.ADDRESS,
                    address.owner,
                )
                val titles = try {
                    fetch(list)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw ListException(friendly(list.source, e))
                }
                store(list.id, titles)
                update { all -> if (all.any { it.id == list.id }) all else all + list }
                list
            }
        }
    }

    /** Keeps an uploaded export as a list; one with the same name is replaced and keeps its place on Home. */
    suspend fun upload(name: String, csv: String): Result<OnlineList> = runCatching {
        if (csv.length > MAX_UPLOAD_CHARS) throw ListException("The file is larger than 2 MB.")
        val imported = parseListCsv(csv) ?: throw ListException("That file has no IMDb IDs or titles Halko can read.")
        val title = name.trim().ifEmpty { "My list" }
        uploadLock.withLock {
            val existing = lists.first().firstOrNull { it.origin == ListOrigin.UPLOAD && it.name.equals(title, ignoreCase = true) }
            val id = existing?.id ?: "upload:${UUID.randomUUID().toString().take(8)}"
            val list = OnlineList(id, title, imported.source, id, ListOrigin.UPLOAD)
            locks.getOrPut(id) { Mutex() }.withLock {
                store(id, imported.titles)
                update { all -> if (all.any { it.id == id }) all.map { if (it.id == id) list else it } else all + list }
            }
            list
        }
    }

    /** Switches a suggested or found list on (reading its titles in the background) or off. */
    suspend fun setOn(list: OnlineList, on: Boolean) {
        if (on) {
            update { all -> if (all.any { it.id == list.id }) all else all + list }
            scope.launch { refresh(list.id) }
        } else {
            remove(list.id)
        }
    }

    suspend fun remove(id: String) {
        locks.getOrPut(id) { Mutex() }.withLock {
            update { all -> all.filterNot { it.id == id } }
            withContext(Dispatchers.IO) { file(id).delete() }
            cache.remove(id)
            retryAfter.remove(id)
            _status.update { it - id }
        }
    }

    /** Reads [id] again, or every list older than [STALE_MS]; uploads are kept as they are. */
    suspend fun refresh(id: String? = null, force: Boolean = false) {
        val due = lists.first().filter { (id == null || it.id == id) && !it.source.isUpload }
        for (list in due) read(list, force)
    }

    /** Reads [list]'s titles unless they're fresh or it failed a short while ago (unless [force]). */
    private suspend fun read(list: OnlineList, force: Boolean, chart: Boolean = false) {
        locks.getOrPut(list.id) { Mutex() }.withLock {
            // A list may have been removed since refresh started. Trending charts needn't be saved.
            if (!chart && lists.first().none { it.id == list.id }) return@withLock
            val cached = load(list.id)
            if (!force && cached != null && now() - cached.fetchedAt < STALE_MS) return@withLock
            if (!force && now() < (retryAfter[list.id] ?: 0L)) return@withLock
            try {
                store(list.id, fetch(list))
                retryAfter.remove(list.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val limited = (e as? MdbListHttpException)?.code == 429 || (e as? TraktHttpException)?.code == 429
                retryAfter[list.id] = now() + if (limited) RATE_LIMITED_RETRY_MS else RETRY_MS
                _status.update { it + (list.id to ListStatus(cached?.fetchedAt, cached?.titles?.size ?: 0, friendly(list.source, e))) }
            }
        }
    }

    /**
     * The catalogue's titles in the trending charts of the services set up (TMDB, Trakt), most widely trending first,
     * leaving out copies in [excluded], for the featured title and the Trending now row. Uses the charts read so far; charts that are due are
     * read in the background, and Home redraws when they arrive.
     */
    suspend fun trending(excluded: Set<tv.halko.app.core.model.MediaRef>): List<tv.halko.app.core.model.MediaItem> {
        val charts = buildList {
            if (tmdb() != null) add(chart(ListSource.TMDB, TMDB_TRENDING))
            if (traktClientId() != null) TRAKT_TRENDING.forEach { add(chart(ListSource.TRAKT, it)) }
        }
        val due = charts.filter { cached(it.id)?.let { c -> now() - c.fetchedAt >= STALE_MS } != false }
        if (due.isNotEmpty()) scope.launch { due.forEach { read(it, force = false, chart = true) } }
        val titles = charts.mapNotNull { cached(it.id)?.titles?.takeIf { t -> t.isNotEmpty() } }
        if (titles.isEmpty()) return emptyList()
        val catalogue = catalogue(titles.flatten(), false, emptySet())
        // Hydrated before they're picked from: only a title with a backdrop is featured.
        return hydrate(withContext(Dispatchers.Default) { tv.halko.app.data.FeaturedPicks.trending(titles, catalogue, excluded) })
    }

    /** Whether any trending chart can be read: a TMDB key or Trakt is set up. */
    suspend fun hasTrendingCharts(): Boolean = tmdb() != null || traktClientId() != null

    /** Whether Discover is set up (it needs a TMDB key). */
    fun hasDiscover(): Boolean = tmdb() != null

    private fun chart(source: ListSource, ref: String) = OnlineList(idOf(source, ref), ref, source, ref, ListOrigin.SUGGESTED)

    /**
     * A Home row for each of [lists] from the titles cached so far, without titles from the libraries in [leaveOut];
     * lists that are due are read in the background.
     */
    suspend fun rows(lists: List<OnlineList>, leaveOut: Set<String> = emptySet()): List<HomeRow> {
        val rows = withContext(Dispatchers.Default) {
            lists.map { list ->
                val listed = cached(list.id)?.titles.orEmpty()
                val matched = ListMatcher.items(listed, catalogue(listed, list.byTitle, leaveOut), list.byTitle)
                HomeRow(HomeRow.Kind.ONLINE, matched.items, list.name, HomeRowPref.ONLINE_PREFIX + list.id)
            }
        }
        val stale = lists.filter { !it.source.isUpload && cached(it.id)?.let { c -> now() - c.fetchedAt >= STALE_MS } != false }
        if (stale.isNotEmpty()) scope.launch { stale.forEach { refresh(it.id) } }
        return rows.map { it.copy(items = hydrate(it.items)) }
    }

    /**
     * How many of each list's titles the servers have, and how many it holds, by list id. Libraries in [leaveOut]
     * ("server/library") don't count, as in [rows].
     */
    suspend fun matchCounts(lists: List<OnlineList>, leaveOut: Set<String>): Map<String, Pair<Int, Int>> {
        return withContext(Dispatchers.Default) {
            lists.associate { list ->
                val listed = cached(list.id)?.titles.orEmpty()
                val m = ListMatcher.items(listed, catalogue(listed, list.byTitle, leaveOut), list.byTitle)
                list.id to (m.matched to m.total)
            }
        }
    }

    /** The titles of [lists] that no server has, each once, in list order. */
    suspend fun missing(lists: List<OnlineList>): List<ListedTitle> {
        return withContext(Dispatchers.Default) {
            lists.flatMap {
                val listed = cached(it.id)?.titles.orEmpty()
                ListMatcher.items(listed, catalogue(listed, it.byTitle, emptySet()), it.byTitle, limit = 0).missing
            }
                .distinctBy(ListMatcher::missingKey)
        }
    }

    private suspend fun fetch(list: OnlineList): List<ListedTitle> = when (list.source) {
        ListSource.MDBLIST -> MdbListLists(http, mdbKey() ?: throw ListException("Connect MDBList in Settings › Watch history sync to read this list.")).items(list.ref, MAX_LIST_TITLES)
        ListSource.TRAKT -> {
            val clientId = traktClientId() ?: throw ListException("Enter a Trakt client ID in Settings › Watch history sync to read this list.")
            val token = if (list.origin == ListOrigin.OWN) traktToken() else null
            TraktLists(http, clientId, USER_AGENT, token).items(list.ref, MAX_LIST_TITLES)
        }
        ListSource.TMDB -> (tmdb() ?: throw ListException("Add a TMDB key in Settings › Discover & requests to read this list.")).listTitles(list.ref, MAX_LIST_TITLES)
        ListSource.IMDB_FILE, ListSource.LETTERBOXD_FILE -> cached(list.id)?.titles.orEmpty()
    }

    private suspend fun store(id: String, titles: List<ListedTitle>) {
        val entry = CachedList(now(), titles.take(MAX_LIST_TITLES))
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val temp = File.createTempFile("list", ".tmp", dir)
            try {
                temp.writeText(json.encodeToString(CachedList.serializer(), entry))
                if (!temp.renameTo(file(id))) throw IOException("Couldn't replace the saved list.")
            } finally {
                temp.delete()
            }
            cache[id] = entry
            _status.update { it + (id to ListStatus(entry.fetchedAt, entry.titles.size)) }
            _revision.update { it + 1 }
        }
    }

    // Never waits: a list busy being read or removed counts as having nothing saved yet, so a Home row isn't held up
    // by a slow server (a refresh loads the saved copy into memory before it fetches).
    private suspend fun cached(id: String): CachedList? {
        cache[id]?.let { return it }
        val lock = locks.getOrPut(id) { Mutex() }
        if (!lock.tryLock()) return null
        return try { load(id) } finally { lock.unlock() }
    }

    // Hold the list's lock until the titles and status are both in place.
    private suspend fun load(id: String): CachedList? = cache[id] ?: withContext(Dispatchers.IO) {
        val file = file(id)
        val entry = runCatching { json.decodeFromString(CachedList.serializer(), file.readText()) }.getOrNull()
        entry?.takeIf { file.exists() }
    }?.also { entry ->
        cache.putIfAbsent(id, entry)
        _status.update { if (id in it) it else it + (id to ListStatus(entry.fetchedAt, entry.titles.size)) }
    }

    private fun file(id: String) = File(dir, sha1(id) + ".json")

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private class ListException(message: String) : Exception(message)

    companion object {
        const val STALE_MS = 12 * 60 * 60 * 1000L
        /** The worldwide trending charts that put a title first in line for the featured spot. */
        private const val TMDB_TRENDING = "trending/all/week"
        private val TRAKT_TRENDING = listOf("movies/trending", "shows/trending")
        private const val TOP_LISTS = 10
        private const val PARTIAL_MS = 60_000L
        private const val OWN_MS = 15 * 60 * 1000L
        private const val RETRY_MS = 30 * 60 * 1000L
        private const val RATE_LIMITED_RETRY_MS = 2 * 60 * 60 * 1000L
        private const val MAX_UPLOAD_CHARS = 2 * 1024 * 1024
        private val USER_AGENT = "Halko/${BuildConfig.VERSION_NAME}"
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun idOf(source: ListSource, ref: String) = "${source.name.lowercase()}:$ref"

        private fun ServiceListInfo.toList(source: ListSource, origin: ListOrigin, owner: String? = this.owner) =
            OnlineList(idOf(source, ref), name, source, ref, origin, owner)

        /** "best-of-2020" as "Best of 2020". */
        fun nameFromSlug(slug: String): String =
            slug.replace('-', ' ').replace('_', ' ').trim().replaceFirstChar { it.uppercase() }.ifEmpty { "List" }

        private fun sha1(text: String): String =
            MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

        /** What went wrong, in words, without the address (MDBList's carries the key). */
        fun friendly(source: ListSource, e: Throwable, user: Boolean = false): String {
            val name = source.label
            val code = when (e) {
                is MdbListHttpException -> e.code
                is TraktHttpException -> e.code
                is TmdbHttpException -> e.code
                else -> null
            }
            return when {
                e is ListException -> e.message.orEmpty()
                code == 401 || code == 403 -> if (source == ListSource.TRAKT && !user) "Trakt won't share this list. It may be private." else "$name rejected the key or client ID."
                code == 404 -> if (user) "$name has no user by that name, or their lists are private." else "$name can't find this list. It may have been deleted or made private."
                code == 429 -> "$name asked Halko to slow down. It will try again later."
                code != null -> "$name returned an error ($code)."
                e is IOException -> "Couldn't reach $name."
                else -> e.message ?: "Couldn't read this list."
            }
        }
    }
}
