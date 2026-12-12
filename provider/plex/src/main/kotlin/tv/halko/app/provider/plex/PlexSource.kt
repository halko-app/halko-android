// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.plex

import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.Shelf
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.LocalPlay
import tv.halko.app.provider.SyncIdentity
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.MediaSource.Capability
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SignInExpiredException
import tv.halko.app.provider.RequestPaths
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.decodeReply
import tv.halko.app.provider.readWithin
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.util.UUID

/** None of the server's addresses took a connection, so it counts as a connection that failed. */
class PlexUnreachableException(serverName: String) : java.net.ConnectException("Can't reach Plex server \"$serverName\"")

/** One Plex Media Server, accessed with the signed-in account's token for that server. */
class PlexSource internal constructor(
    private val config: SourceConfig,
    private val http: PlexHttp,
    private val host: HostContext,
) : MediaSource {

    override val id = config.id

    /** Artwork sized for this screen. */
    private val sizes = tv.halko.app.provider.ArtworkSizes(host.screenWidthPx)
    override val capabilities = setOf(
        Capability.ON_DECK, Capability.SEARCH, Capability.MARK_WATCHED, Capability.TRANSCODE, Capability.WATCH_SYNC, Capability.HIDE_CONTINUE,
        Capability.RATE,
    )

    override val reader: String = PlexKeys.readerOf(config.values)

    private val machineId = config.values.getValue(PlexKeys.MACHINE_ID)
    // A switched Home user refreshes with their own token so the server token stays theirs.
    private val accountToken = config.values[PlexKeys.USER_TOKEN] ?: config.values[PlexKeys.ACCOUNT_TOKEN]

    @Volatile private var token: String = config.values.getValue(PlexKeys.SERVER_TOKEN)
    @Volatile private var connection: HttpUrl? = null
    private val resolveLock = Mutex()
    private val tokenLock = Mutex()

    // region Connection

    private suspend fun base(): HttpUrl =
        connection ?: resolveLock.withLock { connection ?: resolve().also { connection = it } }

    private suspend fun resolve(): HttpUrl {
        val saved = config.values[PlexKeys.CONNECTIONS]
            ?.let { runCatching { PlexJson.decodeFromString(ConnectionList, it) }.getOrNull() }
            .orEmpty()
        var chosen: HttpUrl? = null
        PlexConnections.pickRemembered(saved, lastAddress, background, ::probe, better = { c ->
            // A more preferred address answered after all (back on the home network): later requests use it, unless the
            // address has been chosen again since (a request failed meanwhile).
            val url = c.uri.toHttpUrlOrNull() ?: return@pickRemembered
            resolveLock.withLock { if (connection == chosen) connection = url else return@pickRemembered }
            remember(c)
        })?.let { picked ->
            remember(picked)
            return picked.uri.toHttpUrl().also { chosen = it }
        }

        // Addresses change (new public IP, relay assignment): refresh them from plex.tv.
        val account = accountToken ?: throw PlexUnreachableException(config.displayName)
        val resources = try {
            http.resources(account)
        } catch (e: PlexHttpException) {
            if (e.code == 401) throw signInExpired()
            throw e
        }
        val fresh = resources.firstOrNull { it.clientIdentifier == machineId }
            ?: throw PlexUnreachableException(config.displayName)
        fresh.accessToken?.takeIf { it.isNotBlank() }?.let { token = it }
        host.updateSecrets(
            id,
            mapOf(
                PlexKeys.SERVER_TOKEN to token,
                PlexKeys.CONNECTIONS to PlexJson.encodeToString(ConnectionList, fresh.connections),
            ),
        )
        return PlexConnections.pickReachable(fresh.connections, ::probe)?.also { remember(it) }?.uri?.toHttpUrl()
            ?: throw PlexUnreachableException(config.displayName)
    }

    /** The address that answered last, tried first at the next start ([PlexConnections.pickRemembered]). */
    @Volatile private var lastAddress: String? = config.values[PlexKeys.LAST_ADDRESS]

    /**
     * The full choice of address carries on here once the remembered one has answered: one check per choice, ended
     * within the probe's limit, so nothing builds up though a server set aside is never told to stop.
     */
    private val background = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    /** Remembers a direct HTTPS address only: the others are never tried first ([PlexConnections.pickRemembered]). */
    private suspend fun remember(c: PlexConnection) {
        if (c.uri == lastAddress || !PlexConnections.takenEarly(c)) return
        lastAddress = c.uri
        tv.halko.app.provider.runCatchingCancellable { host.updateSecrets(id, mapOf(PlexKeys.LAST_ADDRESS to c.uri)) }
    }

    /** Whether this server, not just something, answers at [c] ([PlexHttp.identity]). */
    private suspend fun probe(c: PlexConnection): Boolean =
        http.identity(c.uri, token.takeIf { c.relay || c.protocol == "https" }) == machineId

    /** GET a JSON [path] on the server and decode its MediaContainer; [limitMs] as in [PlexHttp.get]. */
    private suspend fun fetch(path: String, params: Map<String, String> = emptyMap(), limitMs: Long = 0): Pair<PlexMapper, PlexContainer> {
        val base = base()
        val body = send(base, path, params, limitMs)
        return PlexMapper(id, base, token, sizes) to PlexJson.decodeReply(PlexEnvelope.serializer(), body, config.displayName).container
    }

    /** GET [path] for its side effect (timeline, scrobble); the body is ignored. */
    private suspend fun send(path: String, params: Map<String, String>) {
        send(base(), path, params)
    }

    /** On a network failure the connection is re-resolved on the next call. */
    private suspend fun send(base: HttpUrl, path: String, params: Map<String, String>, limitMs: Long = 0): String {
        val url = base.resolve(RequestPaths.checked(path))!!.newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        return try {
            authorised { http.get(url, it, limitMs) }
        } catch (e: PlexHttpException) {
            throw e
        } catch (e: ProviderException) {
            throw e
        } catch (e: IOException) {
            connection = null
            throw e
        }
    }

    /**
     * Runs [call] with the server token. A server can stop accepting a token (a share changed, the device was
     * signed out): on a 401 a fresh token is read from plex.tv once and the call repeated. If that doesn't help,
     * the viewer is asked to sign in again rather than shown the bare refusal.
     */
    private suspend fun <T> authorised(call: suspend (String) -> T): T {
        val used = token
        try {
            return call(used)
        } catch (e: PlexHttpException) {
            if (e.code != 401) throw e
        }
        renewToken(stale = used)
        try {
            return call(token)
        } catch (e: PlexHttpException) {
            if (e.code == 401) throw signInExpired()
            throw e
        }
    }

    private suspend fun renewToken(stale: String) = tokenLock.withLock {
        if (token != stale) return@withLock // another call already renewed it
        val account = accountToken ?: throw signInExpired()
        val resources = try {
            http.resources(account)
        } catch (e: PlexHttpException) {
            if (e.code == 401) throw signInExpired()
            throw e
        }
        val fresh = resources.firstOrNull { it.clientIdentifier == machineId }?.accessToken?.takeIf { it.isNotBlank() }
        if (fresh == null || fresh == stale) throw signInExpired()
        token = fresh
        host.updateSecrets(id, mapOf(PlexKeys.SERVER_TOKEN to fresh))
    }

    private fun signInExpired() = SignInExpiredException(
        "Your Plex sign-in for \"${config.displayName}\" has expired. Remove the server and add it again to sign in.",
    )

    // endregion

    // region Browsing

    override fun libraryChanges() = PlexLibraryChanges.listen(http, { base() }, { token })

    override suspend fun libraries(): List<Library> {
        val (_, c) = fetch("/library/sections")
        return c.directories
            .filter { it.type == "movie" || it.type == "show" }
            .map { Library(MediaRef(id, it.key), it.title, PlexMapper.mediaType(it.type), hint = it.agent) }
    }

    override suspend fun recentlyAdded(library: Library, limit: Int): List<MediaItem> {
        // For TV, sort shows by their newest episode so a new episode brings its show to the front.
        val sort = if (library.type == tv.halko.app.core.model.MediaType.SHOW) "episode.addedAt:desc" else "addedAt:desc"
        val params = mapOf(
            "sort" to sort,
            "includeGuids" to "1",
            "X-Plex-Container-Start" to "0",
            "X-Plex-Container-Size" to limit.toString(),
        )
        val (mapper, c) = fetch("/library/sections/${library.ref.itemId}/all", params)
        return c.metadata.map(mapper::item)
    }

    override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?): Page<MediaItem> {
        // A cursor is the next start, and without a total also the last page's first title ("60/1234").
        val offset = cursor?.substringBefore('/')?.toIntOrNull() ?: 0
        val lastFirst = cursor?.substringAfter('/', missingDelimiterValue = "")?.takeIf { it.isNotEmpty() }
        val sortField = when (query.sort) {
            BrowseQuery.Sort.TITLE -> "titleSort"
            BrowseQuery.Sort.ADDED -> "addedAt"
            BrowseQuery.Sort.RELEASED -> "originallyAvailableAt"
            BrowseQuery.Sort.RATING -> "audienceRating"
            BrowseQuery.Sort.LAST_WATCHED -> "lastViewedAt"
        }
        val params = buildMap {
            put("sort", if (query.descending) "$sortField:desc" else sortField)
            put("includeGuids", "1")
            put("X-Plex-Container-Start", offset.toString())
            put("X-Plex-Container-Size", PAGE_SIZE.toString())
            if (query.unwatchedOnly) put("unwatched", "1")
            query.genre?.let { put("genre", it) }
        }
        val (mapper, c) = fetch("/library/sections/${library.itemId}/all", params)
        // A server that ignores the start sends the last page again: the end, not more of the same.
        if (lastFirst != null && c.metadata.firstOrNull()?.ratingKey == lastFirst) return Page(emptyList(), null)
        val items = c.metadata.map(mapper::item)
        // Without a total, a full page may have more after it; a short one is the end.
        val more = c.totalSize?.let { offset + items.size < it } ?: (items.size >= PAGE_SIZE)
        val next = (offset + items.size).takeIf { items.isNotEmpty() && more } ?: return Page(items, null)
        return Page(items, if (c.totalSize == null) "$next/${c.metadata.first().ratingKey}" else next.toString())
    }

    override suspend fun item(ref: MediaRef): MediaItem {
        val (mapper, c) = fetch("/library/metadata/${ref.itemId}", mapOf("includeGuids" to "1"))
        return mapper.item(c.metadata.firstOrNull() ?: throw IOException("Item ${ref.itemId} not found"))
    }

    override suspend fun details(ref: MediaRef): tv.halko.app.core.model.TitleDetails? {
        val (mapper, c) = fetch("/library/metadata/${ref.itemId}", mapOf("includeGuids" to "1", "includeExtras" to "1"))
        return c.metadata.firstOrNull()?.let { PlexDetails.from(it, mapper).copy(trailer = PlexDetails.trailer(it, id)) }
    }

    override suspend fun children(ref: MediaRef): List<MediaItem> {
        val (mapper, c) = fetch("/library/metadata/${ref.itemId}/children", mapOf("includeGuids" to "1"))
        return c.metadata.map(mapper::item)
    }

    override suspend fun onDeck(nextUpSinceEpochMs: Long?): List<MediaItem> {
        val (mapper, c) = try {
            fetch("/hubs/home/continueWatching", mapOf("includeGuids" to "1"))
        } catch (e: PlexHttpException) {
            // Older servers without the continue-watching hub.
            fetch("/library/onDeck", mapOf("includeGuids" to "1"))
        }
        val metadata = c.metadata.ifEmpty { c.hubs.flatMap { it.metadata } }
        val kept = if (nextUpSinceEpochMs == null) metadata else PlexNextUpAge.kept(metadata, lastWatchedShows(metadata), nextUpSinceEpochMs)
        return kept.map(mapper::item)
    }

    /** When the shows of [deck]'s next episodes were last watched, by key; empty if they can't be read in time. */
    private suspend fun lastWatchedShows(deck: List<PlexMetadata>): Map<String, Long> {
        val shows = deck.filter(PlexNextUpAge::isNext).mapNotNull { it.grandparentRatingKey }.distinct()
        if (shows.isEmpty()) return emptyMap()
        val read = background.readWithin(NEXT_UP_WAIT_MS) { fetch("/library/metadata/${shows.joinToString(",")}").second.metadata }
        return read.orEmpty().mapNotNull { show -> show.lastViewedAt?.let { show.ratingKey to it } }.toMap()
    }

    override suspend fun search(query: String): List<MediaItem> {
        val (mapper, c) = fetch("/hubs/search", mapOf("query" to query, "limit" to "30", "includeGuids" to "1"))
        return c.hubs
            .filter { it.type in SEARCH_TYPES }
            .flatMap { it.metadata }
            .map(mapper::item)
    }

    override suspend fun setWatched(ref: MediaRef, watched: Boolean) {
        send(
            if (watched) "/:/scrobble" else "/:/unscrobble",
            mapOf("identifier" to "com.plexapp.plugins.library", "key" to ref.itemId),
        )
    }

    override suspend fun userRating(ref: MediaRef): Int? {
        val (_, c) = fetch("/library/metadata/${ref.itemId}")
        return c.metadata.firstOrNull()?.userRating?.let { kotlin.math.round(it).toInt() }?.takeIf { it in 1..10 }
    }

    override suspend fun setUserRating(ref: MediaRef, rating: Int?) {
        val url = base().resolve("/:/rate")!!.newBuilder()
            .addQueryParameter("key", ref.itemId)
            .addQueryParameter("identifier", "com.plexapp.plugins.library")
            .addQueryParameter("rating", (rating?.coerceIn(1, 10) ?: -1).toString())
            .build()
        authorised { http.put(url, it) }
    }

    override suspend fun themeMusic(ref: MediaRef): String? {
        val base = base()
        val m = PlexJson.decodeReply(PlexEnvelope.serializer(), send(base, "/library/metadata/${ref.itemId}", emptyMap()), config.displayName)
            .container.metadata.firstOrNull() ?: return null
        val path = m.theme ?: m.parentTheme ?: m.grandparentTheme ?: return null
        return PlexPlayback.signed(base, path, token)?.toString()
    }

    override suspend fun hideFromContinueWatching(ref: MediaRef): Boolean {
        val url = base().resolve("/actions/removeFromContinueWatching")!!.newBuilder().addQueryParameter("ratingKey", ref.itemId).build()
        authorised { http.put(url, it) }
        return true
    }

    /** The hubs pinned to Plex's Home for the movie and TV libraries, in Plex's order. */
    override suspend fun homeRows(): List<Shelf> {
        val ids = libraries().joinToString(",") { it.ref.itemId }
        if (ids.isEmpty()) return emptyList()
        val (mapper, c) = fetch(
            "/hubs/promoted",
            mapOf(
                "contentDirectoryID" to ids,
                "pinnedContentDirectoryID" to ids,
                "count" to SHELF_SIZE.toString(),
                "excludeContinueWatching" to "1",
                "includeGuids" to "1",
            ),
        )
        return homeHubs(c.hubs).mapIndexed { i, hub ->
            Shelf("hub:$i:${hub.key ?: hub.hubIdentifier}", hub.title.orEmpty(), hub.metadata.map(mapper::item))
        }
    }

    override suspend fun shelves(library: MediaRef): List<Shelf> {
        val (mapper, c) = fetch("/hubs/sections/${library.itemId}", mapOf("count" to SHELF_SIZE.toString(), "includeGuids" to "1"))
        return c.hubs
            .filter { it.type in SHELF_TYPES && it.metadata.isNotEmpty() }
            .map { hub -> Shelf(hub.hubIdentifier ?: hub.title.orEmpty(), hub.title.orEmpty(), hub.metadata.map(mapper::item)) }
    }

    override suspend fun collections(library: MediaRef): List<MediaGroup> {
        val (mapper, c) = fetch("/library/sections/${library.itemId}/collections")
        return c.metadata.map { m ->
            MediaGroup(MediaRef(id, m.ratingKey), MediaGroup.Kind.COLLECTION, m.title, mapper.image(m.thumb, sizes.posterWidth, sizes.posterHeight), m.childCount, library.itemId)
        }
    }

    override suspend fun playlists(): List<MediaGroup> {
        val (mapper, c) = fetch("/playlists", mapOf("playlistType" to "video"))
        return c.metadata.map { m ->
            MediaGroup(MediaRef(id, m.ratingKey), MediaGroup.Kind.PLAYLIST, m.title, mapper.image(m.composite ?: m.thumb, sizes.posterWidth, sizes.posterHeight), m.leafCount)
        }
    }

    override suspend fun related(ref: MediaRef): List<Shelf> {
        val (mapper, c) = fetch("/hubs/metadata/${ref.itemId}/related", mapOf("count" to SHELF_SIZE.toString(), "includeGuids" to "1"))
        return c.hubs
            .filter { it.type in SHELF_TYPES && it.metadata.isNotEmpty() }
            .map { hub -> Shelf(hub.hubIdentifier ?: hub.title.orEmpty(), hub.title.orEmpty(), hub.metadata.map(mapper::item)) }
    }

    override suspend fun groupItems(group: MediaGroup): List<MediaItem> {
        val path = when (group.kind) {
            MediaGroup.Kind.COLLECTION -> "/library/collections/${group.ref.itemId}/children"
            MediaGroup.Kind.PLAYLIST -> "/playlists/${group.ref.itemId}/items"
        }
        val (mapper, c) = fetch(path, mapOf("includeGuids" to "1"))
        return c.metadata.map(mapper::item)
    }

    // endregion

    override suspend fun upNext(show: MediaRef): MediaItem? {
        // Every episode with its watch state in one request; the shared rule picks the one to play.
        val (mapper, leaves) = fetch("/library/metadata/${show.itemId}/allLeaves", mapOf("includeGuids" to "1"))
        return tv.halko.app.core.model.upNextEpisode(leaves.metadata.filter { it.type == "episode" }.map(mapper::item))
    }

    override suspend fun nextEpisode(ref: MediaRef): MediaItem? = neighbour(ref, 1)

    override suspend fun previousEpisode(ref: MediaRef): MediaItem? = neighbour(ref, -1)

    override suspend fun seasonEpisodes(episode: MediaRef): List<MediaItem> {
        val (_, c) = fetch("/library/metadata/${episode.itemId}")
        val season = c.metadata.firstOrNull()?.takeIf { it.type == "episode" }?.parentRatingKey ?: return emptyList()
        return children(MediaRef(id, season))
    }

    /** The episode [offset] places from [ref] in the show's running order (see the companion's [neighbour]). */
    private suspend fun neighbour(ref: MediaRef, offset: Int): MediaItem? {
        val (_, c) = fetch("/library/metadata/${ref.itemId}")
        val episode = c.metadata.firstOrNull()?.takeIf { it.type == "episode" } ?: return null
        val show = episode.grandparentRatingKey ?: return null
        val (mapper, leaves) = fetch("/library/metadata/$show/allLeaves")
        return neighbour(leaves.metadata, ref.itemId, offset)?.let(mapper::item)
    }

    // region Watch sync

    private val sync = PlexSync(
        source = config.id,
        fetch = { path, params -> fetch(path, params).second },
        sections = { fetch("/library/sections").second.directories },
        catalog = { type, ids -> host.findInCatalog(config.id, type, ids) },
    )

    override suspend fun syncIdentity(ref: MediaRef): SyncIdentity? = sync.identity(ref.itemId)

    override suspend fun watchedSince(sinceEpochMs: Long): List<LocalPlay> = sync.watchedSince(sinceEpochMs)

    override suspend fun findLocal(identity: SyncIdentity): MediaRef? = sync.findLocal(identity)

    // endregion

    // region Playback

    override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession {
        // A quick lookup on a live server: one that takes longer than this has stopped answering, and the viewer is told
        // so rather than left on the loading screen. The limit covers finding the address and renewing the token too.
        // The stream itself (a conversion starting) has the player's own limits.
        val (mapper, c) = kotlinx.coroutines.withTimeoutOrNull(START_WHOLE_LIMIT_MS) {
            fetch(
                "/library/metadata/${ref.itemId}",
                mapOf("includeMarkers" to "1", "includeChapters" to "1"),
                limitMs = START_LIMIT_MS,
            )
        } ?: run {
            // As for a request that failed: the address is chosen again next time, so a dead one isn't kept.
            connection = null
            throw java.io.InterruptedIOException("timeout")
        }
        val base = mapper.base
        val meta = c.metadata.firstOrNull() ?: throw IOException("Item ${ref.itemId} not found")
        val mediaIndex = request.versionIndex?.takeIf { it in meta.media.indices } ?: 0
        val media = meta.media.getOrNull(mediaIndex) ?: throw IOException("\"${meta.title}\" has no playable media")
        val part = media.parts.firstOrNull() ?: throw IOException("\"${meta.title}\" has no playable file")
        val startMs = request.startPositionMs ?: meta.viewOffset ?: 0L
        val sessionId = UUID.randomUUID().toString()
        val direct = PlexPlayback.canDirectPlay(media, request)
        if (!direct && !request.allowTranscode) {
            throw ProviderException("\"${meta.title}\" can't be played here as it is, and converting is turned off under Settings › Player › Quality.")
        }

        val url = if (direct) {
            PlexPlayback.signed(base, part.key, token) ?: throw IOException("\"${meta.title}\" has no playable file")
        } else {
            PlexPlayback.transcodeUrl(base, ref.itemId, startMs, sessionId, request, http.clientId, token, mediaIndex, media)
        }
        val subtitles = if (direct) PlexPlayback.sidecarSubtitles(part, base, token) else emptyList()

        return PlexPlaybackSession(
            url = url.toString(),
            isTranscode = !direct,
            subtitles = subtitles,
            startPositionMs = startMs,
            ratingKey = ref.itemId,
            sessionId = sessionId,
            report = { path, params -> send(path, params) },
            markers = PlexPlayback.markers(meta),
            chapters = PlexPlayback.chapters(meta) { mapper.image(it, sizes.chapterWidth, sizes.chapterHeight) },
            previews = PlexPlayback.previews(part, base, token),
        )
    }

    // endregion

    internal companion object {
        /**
         * The episode [offset] places from [key] in the show's running order. Specials (season 0) stay out of the
         * walk through the seasons and are walked among themselves, as on the other servers.
         */
        fun neighbour(leaves: List<PlexMetadata>, key: String, offset: Int): PlexMetadata? {
            val current = leaves.firstOrNull { it.ratingKey == key } ?: return null
            // Only a season numbered 0 is specials; one without a number goes after the numbered seasons.
            val special = current.parentIndex == 0
            val ordered = leaves.filter { (it.parentIndex == 0) == special }
                .sortedWith(compareBy({ it.parentIndex ?: Int.MAX_VALUE }, { it.index ?: 0 }))
            return ordered.getOrNull(ordered.indexOf(current) + offset)
        }

        /**
         * Home hubs other than the ones Halko builds itself: continue watching, on deck and in progress (Continue
         * watching), recently added (one row per library) and playlists.
         */
        fun homeHubs(hubs: List<PlexHub>): List<PlexHub> = hubs.filter { hub ->
            val id = hub.hubIdentifier.orEmpty().lowercase()
            hub.type in SHELF_TYPES && hub.metadata.isNotEmpty() && !hub.title.isNullOrBlank() &&
                OWN_HUBS.none { it in id }
        }

        private val OWN_HUBS = listOf("continue", "ondeck", "inprogress", "recentlyadded", "playlists")
        const val PAGE_SIZE = 60
        const val SHELF_SIZE = 30
        val SHELF_TYPES = setOf("movie", "show", "episode", "season", "mixed")
        val SEARCH_TYPES = setOf("movie", "show", "episode")
        val ConnectionList = ListSerializer(PlexConnection.serializer())
        /** The most a start waits for the title's details from the server. */
        const val START_LIMIT_MS = 12_000L

        /** The most a whole start waits: finding the address (two rounds of 4-second checks at worst) and the details. */
        const val START_WHOLE_LIMIT_MS = 20_000L

        /** How long Home waits to learn when the shows of next episodes were last watched. */
        private const val NEXT_UP_WAIT_MS = 3_000L
    }
}

/** Keys of [SourceConfig.values] used by Plex sources. */
object PlexKeys {
    const val MACHINE_ID = "machineId"
    /** "true" for a server the account owns, rather than one shared with it. */
    const val OWNED = "owned"
    const val ACCOUNT_TOKEN = "accountToken"
    const val SERVER_TOKEN = "serverToken"
    const val CONNECTIONS = "connections"
    /** The address that answered last: one of [CONNECTIONS]' uris. */
    const val LAST_ADDRESS = "lastAddress"
    /** Plex Home user uuid this source acts as; absent = the account that signed in. */
    const val HOME_USER = "homeUser"
    /** plex.tv token of [HOME_USER]; used to refresh server addresses and tokens. */
    const val USER_TOKEN = "userToken"

    /**
     * Which user a server's titles are read as: the Home user it acts as, or the account that signed in. An account is
     * told apart by a short one-way hash of its token, so two accounts on the same server don't share titles and the
     * token itself is never stored with them.
     */
    fun readerOf(values: Map<String, String>): String {
        values[HOME_USER]?.let { return "home:$it" }
        val token = values[ACCOUNT_TOKEN] ?: return "account"
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
        return "account:" + digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
