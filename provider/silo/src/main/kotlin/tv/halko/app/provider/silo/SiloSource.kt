// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import tv.halko.app.provider.LocalPlay

import tv.halko.app.provider.SyncIdentity

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withLock
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.RequestState
import tv.halko.app.core.model.Shelf
import tv.halko.app.core.model.TitleRequest
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.MediaSource.Capability
import tv.halko.app.provider.PlaybackMarker
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.readWithin
import tv.halko.app.provider.runCatchingCancellable

/** One Silo server, acting as one household profile. */
class SiloSource internal constructor(
    config: SourceConfig,
    private val http: SiloHttp,
    private val host: HostContext,
    history: SiloHistoryStore? = null,
) : MediaSource {

    override val id = config.id
    override val capabilities = setOf(
        Capability.ON_DECK,
        Capability.WATCHLIST,
        Capability.RECOMMENDED,
        Capability.SEARCH,
        Capability.MARK_WATCHED,
        Capability.PROFILES,
        Capability.TRANSCODE,
        Capability.WATCH_SYNC,
        Capability.FAVOURITES,
        Capability.WATCHLIST_EDIT,
        Capability.HIDE_CONTINUE,
        Capability.RATE,
        Capability.CALENDAR,
    )

    private val mapper = SiloMapper(id, http.base)

    private val sync = SiloSync(id, http, host, ::item, ::children, history, "${id.value}/${config.values[SiloKeys.PROFILE_ID].orEmpty()}")

    override suspend fun syncIdentity(ref: MediaRef): SyncIdentity? = sync.identity(ref)

    override suspend fun watchedSince(sinceEpochMs: Long): List<LocalPlay> = sync.watchedSince(sinceEpochMs, "")

    override suspend fun watchedSince(sinceEpochMs: Long, reader: String): List<LocalPlay> = sync.watchedSince(sinceEpochMs, reader)

    override suspend fun findLocal(identity: SyncIdentity): MediaRef? = sync.findLocal(identity)

    /** Remembers item types and titles so [children] knows whether it was handed a series or a season. */
    private val known = ConcurrentHashMap<String, Known>()

    /** Only what [children] needs, so a long browse doesn't keep every title's full details. */
    private class Known(val type: MediaType, val title: String, val showTitle: String?)

    private fun MediaItem.known() = Known(type, title, showTitle)

    private fun remember(items: List<MediaItem>): List<MediaItem> = items.onEach { known[it.ref.itemId] = it.known() }

    private suspend fun cards(path: String, params: Map<String, String> = emptyMap()): CardPage =
        http.get(path, params, CardPage.serializer())

    /** A whole list, page after page, up to [LIST_MAX] titles: a playlist played from the top needs all of it. */
    private suspend fun allCards(path: String, params: Map<String, String> = emptyMap()): List<CatalogItem> {
        val items = ArrayList<CatalogItem>()
        val seen = HashSet<String>()
        var cursor: String? = null
        while (true) {
            val page = cards(path, cursor?.let { params + ("cursor" to it) } ?: params)
            items += page.items
            cursor = page.page?.takeIf { it.hasMore }?.nextCursor
            // A cursor seen before would go round for ever and list the same titles again.
            if (cursor == null || items.size >= LIST_MAX || !seen.add(cursor)) return items.distinctBy { it.contentId }.take(LIST_MAX)
        }
    }

    @Volatile private var hasServerName = config.values.containsKey(tv.halko.app.provider.SourceKeys.SERVER_NAME)

    override suspend fun signOut() = siloSignOut(http)

    override suspend fun libraries(): List<Library> {
        // Sources added before Halko kept the server's name pick it up on first use.
        if (!hasServerName) {
            hasServerName = true
            serverName(http)?.let { host.updateSecrets(id, mapOf(tv.halko.app.provider.SourceKeys.SERVER_NAME to it)) }
        }
        return http.get("/api/v2/user/libraries", emptyMap(), LibraryList.serializer()).items
            .map { Library(MediaRef(id, it.id), it.name, SiloMapper.libraryType(it.type)) }
            .filter { it.type == MediaType.MOVIE || it.type == MediaType.SHOW }
    }

    override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?): Page<MediaItem> {
        fun params(query: BrowseQuery) = buildMap {
            put("library_id", library.itemId)
            put("sort", sortParam(query))
            put("limit", PAGE_SIZE.toString())
            put("skip_total", "true")
            query.genre?.let { put("genre", it) }
            if (query.unwatchedOnly) put("groups", UNWATCHED_RULE)
            cursor?.let { put("cursor", it) }
        }
        val page = try {
            cards("/api/v2/catalog", params(query))
        } catch (e: SiloHttpException) {
            // A server that can't sort by bitrate or filter by watched state still gives the library, just without
            // bitrates; watched titles are then left out below.
            if (!(query.withBitrate || query.unwatchedOnly) || e.code !in REJECTED) throw e
            cards("/api/v2/catalog", params(query.copy(withBitrate = false, unwatchedOnly = false)))
        }
        val items = remember(page.items.map(mapper::item))
            .let { all -> if (query.unwatchedOnly) all.filterNot { it.watchState.watched } else all }
        return Page(items, page.page?.takeIf { it.hasMore }?.nextCursor)
    }

    override suspend fun item(ref: MediaRef): MediaItem {
        val detail = http.get("/api/v2/catalog/items/${ref.itemId}", emptyMap(), CatalogItem.serializer())
        return mapper.item(detail).also { known[it.ref.itemId] = it.known() }
    }

    override suspend fun details(ref: MediaRef): tv.halko.app.core.model.TitleDetails {
        val d = http.get("/api/v2/catalog/items/${ref.itemId}", emptyMap(), CatalogItem.serializer())
        return SiloDetails.from(d, mapper).copy(trailer = SiloDetails.trailer(d, id))
    }

    override suspend fun children(ref: MediaRef): List<MediaItem> {
        val parent = known[ref.itemId] ?: item(ref).known()
        return when (parent.type) {
            MediaType.SHOW ->
                http.get("/api/v2/catalog/series/${ref.itemId}/seasons", emptyMap(), SeasonList.serializer())
                    .items.map { mapper.season(it, parent.title) }
            MediaType.SEASON ->
                http.get("/api/v2/catalog/items/${ref.itemId}/episodes", emptyMap(), EpisodeList.serializer())
                    .items.map { mapper.episode(it, parent.showTitle) }
            else -> emptyList()
        }.let(::remember)
    }

    override suspend fun onDeck(nextUpSinceEpochMs: Long?): List<MediaItem> {
        val cards = homeSections().filter { it.sectionType in ON_DECK_SECTIONS }.flatMap { s -> s.items.map { s.sectionType to it } }
        val history = nextUpSinceEpochMs?.takeIf { cards.any { (section, card) -> isNextUp(section, card) } }?.let {
            requests.readWithin(NEXT_UP_WAIT_MS) {
                http.get("/api/v2/history", mapOf("limit" to SiloNextUpAge.PAGE.toString()), HistoryPage.serializer())
            }
        }
        val kept = if (history == null) cards else cards.filter { (section, card) ->
            !isNextUp(section, card) || SiloNextUpAge.keeps(card, history, nextUpSinceEpochMs)
        }
        return remember(kept.map { (_, card) -> mapper.item(card) })
    }

    /** A next episode, on a row of its own or (the server's default) inside Continue watching: the card's source says. */
    private fun isNextUp(sectionType: String, card: CatalogItem) = sectionType == NEXT_UP || card.itemSource == NEXT_UP

    override suspend fun subtitleAppearance(): tv.halko.app.provider.SubtitleAppearance? =
        SiloAppearance.parse(
            http.get("/api/v2/settings/subtitle-appearance/effective", emptyMap(), EffectiveSubtitleAppearance.serializer()).effectiveValue,
        )?.toAppearance()

    override suspend fun homeRows(): List<Shelf> =
        serverRows(homeSections()).map { s ->
            Shelf("home:${s.id}", s.title, remember(s.items.map(mapper::item)), s.collections.mapNotNull(mapper::collection))
        }

    /**
     * Owns the shared home request, so it keeps running if the screen that asked first goes away while others wait
     * for it, and the history read that dates next episodes. A failure stays in the request and reaches each caller that
     * awaits it.
     */
    private val requests = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob())
    private var sectionsInFlight: kotlinx.coroutines.Deferred<List<Section>>? = null
    private val sectionsLock = kotlinx.coroutines.sync.Mutex()

    /** Home asks for Continue Watching and the other rows at once; they share the request in flight. */
    private suspend fun homeSections(): List<Section> {
        val pending = sectionsLock.withLock {
            sectionsInFlight?.takeIf { !it.isCompleted }
                ?: requests.async {
                    http.get("/api/v2/home/sections", mapOf("item_limit" to "30"), SectionList.serializer()).sections
                }.also { sectionsInFlight = it }
        }
        return pending.await()
    }

    override suspend fun watchlist(): List<MediaItem> =
        remember(cards("/api/v2/watchlist").items.map(mapper::item))

    /** Silo's main For You row; popular titles until it has learnt the profile's taste. */
    override suspend fun recommended(): List<MediaItem> {
        val forYou = try {
            http.get("/api/v2/recommendations/for-you/main", mapOf("limit" to "30"), RecommendationRow.serializer()).items
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val cards = forYou.ifEmpty { cards("/api/v2/recommendations/popular", mapOf("limit" to "30")).items }
        return remember(cards.map(mapper::item))
    }

    override suspend fun forYouRows(): List<Shelf> =
        http.get("/api/v2/recommendations/for-you/rows", mapOf("limit" to "20"), RecommendationRowList.serializer()).items
            // Recently added and popular rows repeat Home's own.
            .filter { it.type in TASTE_ROWS && it.items.isNotEmpty() && it.title.isNotBlank() }
            .mapIndexed { i, row -> Shelf("foryou:${row.key ?: i}", row.title, remember(row.items.map(mapper::item))) }

    override suspend fun search(query: String): List<MediaItem> =
        remember(cards("/api/v2/catalog", mapOf("q" to query, "type" to "video", "limit" to "30")).items.map(mapper::item))

    override suspend fun setWatched(ref: MediaRef, watched: Boolean) {
        http.send(if (watched) "POST" else "DELETE", "/api/v2/watched/${ref.itemId}")
    }

    override suspend fun inWatchlist(ref: MediaRef): Boolean? =
        http.get("/api/v2/watchlist/${ref.itemId}/membership", emptyMap(), ListMembership.serializer()).isMember

    override suspend fun setInWatchlist(ref: MediaRef, add: Boolean) {
        http.send(if (add) "PUT" else "DELETE", "/api/v2/watchlist/${ref.itemId}")
    }

    override suspend fun favourites(): List<MediaItem> =
        remember(cards("/api/v2/favorites", mapOf("limit" to "200")).items.map(mapper::item))

    override suspend fun isFavourite(ref: MediaRef): Boolean? =
        http.get("/api/v2/favorites/${ref.itemId}/membership", emptyMap(), ListMembership.serializer()).isMember

    override suspend fun setFavourite(ref: MediaRef, favourite: Boolean) {
        http.send(if (favourite) "PUT" else "DELETE", "/api/v2/favorites/${ref.itemId}")
    }

    override suspend fun canRequest(): Boolean =
        http.get("/api/v2/requests/status", emptyMap(), SiloCapability.serializer()).usable

    override suspend fun requestState(type: MediaType, tmdbId: Long): RequestState? {
        return titleState(http.get("/api/v2/requests/detail/${requestType(type)}/$tmdbId", emptyMap(), RequestMediaDetail.serializer()))
    }

    override suspend fun request(type: MediaType, tmdbId: Long, title: String, year: Int?) {
        val body = SiloJson.encodeToString(MediaRequestCreate.serializer(), MediaRequestCreate(requestType(type), tmdbId, title, year))
        http.send("POST", "/api/v2/requests", body)
    }

    override suspend fun myRequests(): List<TitleRequest> =
        http.get("/api/v2/requests/mine", mapOf("limit" to "50"), SiloMediaRequestList.serializer()).items.map { r ->
            TitleRequest(
                type = if (r.mediaType == "movie") MediaType.MOVIE else MediaType.SHOW,
                tmdbId = r.tmdbId,
                title = r.title,
                year = r.year,
                poster = r.posterPath?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w342$it" },
                state = requestState(r.state),
                percent = r.download?.percent,
            )
        }

    private val inbox = SiloNotices(id, http)

    override suspend fun notices(limit: Int): List<tv.halko.app.core.model.Notice>? = inbox.newest(limit)

    override suspend fun markNoticesRead(ids: List<String>) = inbox.markRead(ids)

    override suspend fun calendar(start: String, end: String, zone: String): List<CalendarEntry> =
        http.get("/api/v2/calendar", mapOf("start" to start, "end" to end, "timezone" to zone), SiloCalendar.serializer())
            .events.flatMap { day -> day.items.map { mapper.calendarEntry(it, day.date) } }

    override suspend fun userRating(ref: MediaRef): Int? = try {
        http.get("/api/v2/ratings/${ref.itemId}", emptyMap(), RatingEntry.serializer()).rating.takeIf { it in 1..10 }
    } catch (e: SiloHttpException) {
        if (e.code == 404) null else throw e
    }

    override suspend fun setUserRating(ref: MediaRef, rating: Int?) {
        if (rating == null) {
            http.send("DELETE", "/api/v2/ratings/${ref.itemId}")
        } else {
            http.send("PUT", "/api/v2/ratings/${ref.itemId}", SiloJson.encodeToString(RatingEntry.serializer(), RatingEntry(rating.coerceIn(1, 10))))
        }
    }

    /** Server collections (Halko's collections) and personal ones (its playlists) that store the title. */
    override suspend fun itemCollections(ref: MediaRef): List<MediaGroup> =
        http.get("/api/v2/catalog/items/${ref.itemId}/collections", emptyMap(), ItemCollections.serializer()).items.map { c ->
            MediaGroup(
                MediaRef(id, c.id),
                if (c.source == "user") MediaGroup.Kind.PLAYLIST else MediaGroup.Kind.COLLECTION,
                c.title,
                mapper.image(c.posterUrl?.takeIf { it.isNotBlank() }),
                c.itemCount,
                c.libraryId,
            )
        }

    override suspend fun themeMusic(ref: MediaRef): String? {
        val themes = http.get("/api/v2/catalog/items/${ref.itemId}", emptyMap(), CatalogItem.serializer()).themes ?: return null
        val song = themes.items.firstOrNull() ?: return null
        val body = SiloJson.encodeToString(ThemePlaybackRequest.serializer(), ThemePlaybackRequest(THEME_FORMATS))
        val grant = http.post("/api/v2/catalog/items/${themes.ownerId}/themes/${song.id}/playback", body, ThemePlayback.serializer())
        return http.absolute(grant.url)
    }

    /**
     * Dismisses the title's Home card. A Continue Watching dismissal is anchored to the progress time on the card (item
     * details don't carry it), so it lasts until the title is played again; a Next Up card is dismissed by its show.
     * A next episode can sit inside the Continue Watching row (the server's default): the card's own source says which
     * kind it is, not the row. A title no longer on either row has nothing to dismiss.
     */
    override suspend fun hideFromContinueWatching(ref: MediaRef): Boolean {
        val (section, card) = homeSections().filter { it.sectionType in ON_DECK_SECTIONS }
            .flatMap { s -> s.items.map { s.sectionType to it } }
            .firstOrNull { it.second.contentId == ref.itemId } ?: return false
        val surface = if (card.itemSource == NEXT_UP) NEXT_UP else section
        val dismissal = when (surface) {
            NEXT_UP -> HomeDismissal(seriesId = card.seriesId ?: error("No show on the Next Up card"))
            else -> HomeDismissal(progressUpdatedAt = card.progressUpdatedAt ?: error("No progress time on the card"))
        }
        http.send("PUT", "/api/v2/home/dismissals/$surface/${ref.itemId}", SiloJson.encodeToString(HomeDismissal.serializer(), dismissal))
        return true
    }

    override suspend fun shelves(library: MediaRef): List<Shelf> =
        http.get("/api/v2/library/${library.itemId}/sections", mapOf("item_limit" to SHELF_SIZE.toString()), SectionList.serializer())
            .sections.filter { it.items.isNotEmpty() }
            .map { s -> Shelf(s.id, s.title, remember(s.items.map(mapper::item))) }

    override suspend fun collections(library: MediaRef): List<MediaGroup> =
        http.get("/api/v2/library/${library.itemId}/collections", emptyMap(), LibraryCollectionTab.serializer())
            .collections.map { c ->
                MediaGroup(MediaRef(id, c.id), MediaGroup.Kind.COLLECTION, c.title, mapper.image(c.posterUrl), c.itemCount, library.itemId)
            }

    override suspend fun playlists(): List<MediaGroup> =
        http.get("/api/v2/collections", emptyMap(), PersonalCollectionList.serializer()).items.map { c ->
            MediaGroup(MediaRef(id, c.id), MediaGroup.Kind.PLAYLIST, c.name, mapper.image(c.posterUrl), c.itemCount)
        }

    override suspend fun related(ref: MediaRef): List<Shelf> = coroutineScope {
        val boxSet = async {
            runCatchingCancellable { http.get("/api/v2/catalog/items/${ref.itemId}/box-set", emptyMap(), ItemBoxSet.serializer()).boxSet }.getOrNull()
                ?.takeIf { it.items.size > 1 }
                ?.let { Shelf("box-set", it.title, remember(it.items.map(mapper::item))) }
        }
        val similar = async {
            runCatching { cards("/api/v2/recommendations/similar/${ref.itemId}", mapOf("limit" to SHELF_SIZE.toString())).items }
                .getOrDefault(emptyList())
                .takeIf { it.isNotEmpty() }
                ?.let { Shelf("similar", "More like this", remember(it.map(mapper::item))) }
        }
        listOfNotNull(boxSet.await(), similar.await())
    }

    override suspend fun groupItems(group: MediaGroup): List<MediaItem> {
        val params = buildMap {
            put("source", if (group.kind == MediaGroup.Kind.COLLECTION) "library_collection" else "user_collection")
            put("collection_id", group.ref.itemId)
            group.library?.let { put("library_id", it) }
            put("limit", GROUP_LIMIT.toString())
        }
        return remember(allCards("/api/v2/catalog", params).map(mapper::item))
    }

    @Volatile private var installationId: String? = null

    /** The server's installation id, which every v3 playback request must echo. */
    private suspend fun installationId(): String = installationId ?: run {
        val caps = http.get("/api/v2/playback/capabilities", emptyMap(), PlaybackCapabilities.serializer())
        if (!caps.allowed || PROTOCOL_V3 !in caps.protocolVersions) {
            throw ProviderException("This Silo server doesn't allow playback for this account, or needs updating.")
        }
        caps.installationId?.also { installationId = it }
            ?: throw ProviderException("This Silo server didn't identify itself for playback.")
    }

    override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession {
        val detail = http.get("/api/v2/catalog/items/${ref.itemId}", emptyMap(), CatalogItem.serializer())
        val version = request.versionIndex?.let { detail.versions.getOrNull(it) } ?: detail.versions.firstOrNull()
        val fileId = version?.fileId
            ?: throw ProviderException("\"${detail.title}\" has no playable file on the server.")
        val profileId = http.profileId ?: throw ProviderException("No Silo profile is selected.")
        val startSeconds = request.startPositionMs?.let { it / 1000.0 }
            ?: detail.positionSeconds?.takeIf { detail.userState?.played != true }

        val body = SiloPlaybackRequests.startBody(installationId(), fileId, profileId, request, startSeconds, host)
        val decision = try {
            http.post("/api/v2/playback/start", SiloJson.encodeToString(StartBody.serializer(), body), Decision.serializer())
        } catch (e: SiloHttpException) {
            if (e.code == 409) installationId = null // server reinstalled: refetch next time
            throw e
        }
        val plan = decision.playbackPlan
        if (decision.outcome != "playable" || plan == null) {
            val message = decision.terminal?.message?.takeIf { it.isNotBlank() }
            throw ProviderException(message ?: "Silo can't play this title on this device.")
        }
        val sessionId = decision.sessionId ?: plan.sessionId
            ?: throw ProviderException("Silo started playback without a session.")
        if (!request.allowTranscode && plan.delivery == "server_transcode_hls") {
            // The server has already set the session up: end it, or it holds a conversion slot until it times out.
            runCatching {
                kotlinx.coroutines.withTimeoutOrNull(STOP_WAIT_MS) {
                val stop = StopBody(body.installationId, UUID.randomUUID().toString(), startSeconds ?: 0.0, sequence = 1)
                http.send("DELETE", "/api/v2/playback/$sessionId", SiloJson.encodeToString(StopBody.serializer(), stop))
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            throw ProviderException("\"${detail.title}\" can't be played here as it is, and converting is turned off under Settings › Player › Quality.")
        }
        return SiloAttempt(
            http, body, sessionId, ref.itemId, markers(detail), SiloDetails.chapters(version, mapper::image),
            SiloPlaybackRequests.subtitlePreference(detail),
        ).session(plan)
    }

    /** Silo's markers are in source seconds, the timeline the player works in. */
    private fun markers(detail: CatalogItem): List<PlaybackMarker> = listOfNotNull(
        detail.intro?.let { PlaybackMarker.Type.INTRO to it },
        detail.recap?.let { PlaybackMarker.Type.RECAP to it },
        detail.credits?.let { PlaybackMarker.Type.CREDITS to it },
    ).mapNotNull { (type, m) ->
        val start = (m.start * 1000).toLong()
        val end = (m.end * 1000).toLong()
        PlaybackMarker(type, start.coerceAtLeast(0), end).takeIf { end > 0 && end > start }
    }

    override suspend fun upNext(show: MediaRef): MediaItem? {
        // The server resolves the viewer's next episode for a series (the same target as its own Play button).
        val detail = http.get("/api/v2/catalog/items/${show.itemId}", emptyMap(), CatalogItem.serializer())
        val target = detail.playContentId?.takeIf { it.isNotBlank() && it != show.itemId } ?: return null
        return item(MediaRef(id, target)).takeIf { it.type == MediaType.EPISODE }
    }

    override suspend fun nextEpisode(ref: MediaRef): MediaItem? {
        val current = http.get("/api/v2/catalog/items/${ref.itemId}", emptyMap(), CatalogItem.serializer())
        if (current.type != "episode") return null
        val series = current.seriesId ?: return null
        val season = current.seasonNumber ?: return null
        val number = current.episodeNumber ?: return null
        val seasons = http.get("/api/v2/catalog/series/$series/seasons", emptyMap(), SeasonList.serializer()).items
            .filter { (it.seasonNumber == 0) == (season == 0) }.sortedBy { it.seasonNumber }
        for (s in seasons.filter { it.seasonNumber >= season }) {
            val episodes = http.get("/api/v2/catalog/items/${s.contentId}/episodes", emptyMap(), EpisodeList.serializer()).items
                .sortedBy { it.episodeNumber }
            val next = episodes.firstOrNull { s.seasonNumber > season || it.episodeNumber > number } ?: continue
            return mapper.episode(next, current.seriesTitle)
        }
        return null
    }

    override suspend fun seasonEpisodes(episode: MediaRef): List<MediaItem> {
        val current = http.get("/api/v2/catalog/items/${episode.itemId}", emptyMap(), CatalogItem.serializer())
        if (current.type != "episode") return emptyList()
        val series = current.seriesId ?: return emptyList()
        val season = http.get("/api/v2/catalog/series/$series/seasons", emptyMap(), SeasonList.serializer()).items
            .firstOrNull { it.seasonNumber == current.seasonNumber } ?: return emptyList()
        return http.get("/api/v2/catalog/items/${season.contentId}/episodes", emptyMap(), EpisodeList.serializer()).items
            .sortedBy { it.episodeNumber }
            .map { mapper.episode(it, current.seriesTitle) }
    }

    override suspend fun previousEpisode(ref: MediaRef): MediaItem? {
        val current = http.get("/api/v2/catalog/items/${ref.itemId}", emptyMap(), CatalogItem.serializer())
        if (current.type != "episode") return null
        val series = current.seriesId ?: return null
        val season = current.seasonNumber ?: return null
        val number = current.episodeNumber ?: return null
        val seasons = http.get("/api/v2/catalog/series/$series/seasons", emptyMap(), SeasonList.serializer()).items
            .filter { (it.seasonNumber == 0) == (season == 0) }.sortedByDescending { it.seasonNumber }
        for (s in seasons.filter { it.seasonNumber <= season }) {
            val episodes = http.get("/api/v2/catalog/items/${s.contentId}/episodes", emptyMap(), EpisodeList.serializer()).items
                .sortedByDescending { it.episodeNumber }
            val previous = episodes.firstOrNull { s.seasonNumber < season || it.episodeNumber < number } ?: continue
            return mapper.episode(previous, current.seriesTitle)
        }
        return null
    }

    internal companion object {
        /** The name set under Silo's branding; null when it's still the default "Silo" or can't be read. */
        suspend fun serverName(http: SiloHttp): String? = runCatching {
            http.get("/api/v2/theme/branding", emptyMap(), Branding.serializer()).serverName
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() && !it.equals("Silo", ignoreCase = true) }

        const val PAGE_SIZE = 60

        /** How the server refuses a request it can't make sense of. */
        private val REJECTED = setOf(400, 422)

        /** The catalogue's rule for titles the profile hasn't watched. */
        private const val UNWATCHED_RULE = """[{"match":"all","rules":[{"field":"watched","op":"is","value":false}]}]"""

        /** The catalogue's sort parameter: the server's own field names, "-" for descending. */
        fun sortParam(query: BrowseQuery): String {
            if (query.withBitrate) return "-bitrate"
            val field = when (query.sort) {
                BrowseQuery.Sort.TITLE -> "title"
                BrowseQuery.Sort.ADDED -> "added_at"
                BrowseQuery.Sort.RELEASED -> "release_date"
                BrowseQuery.Sort.RATING -> "rating_imdb"
                BrowseQuery.Sort.LAST_WATCHED -> "date_viewed"
            }
            return if (query.descending) "-$field" else field
        }
        const val SHELF_SIZE = 30
        const val GROUP_LIMIT = 200
        const val LIST_MAX = 5_000

        /** How long a refused conversion waits to end the server's session before saying why. */
        private const val STOP_WAIT_MS = 5_000L
        const val NEXT_UP = "next_up"

        /** How long Home waits to learn when the shows of next episodes were last watched. */
        private const val NEXT_UP_WAIT_MS = 3_000L
        val ON_DECK_SECTIONS = setOf("continue_watching", NEXT_UP)

        /**
         * Silo's Home sections that Halko doesn't build itself: everything but continue watching, recently added
         * (Halko has one row per library), the watchlist, favourites and the main For You row. A row holds titles
         * or collections.
         */
        fun serverRows(sections: List<Section>): List<Section> =
            sections.filter { !it.hidden && it.sectionType !in OWN_SECTIONS && (it.items.isNotEmpty() || it.collections.isNotEmpty()) && it.title.isNotBlank() }

        private val OWN_SECTIONS = ON_DECK_SECTIONS + setOf("recently_added", "watchlist", "favorites", "recommended_for_you")

        fun requestType(type: MediaType) = if (type == MediaType.MOVIE) "movie" else "series"

        /**
         * A title's state from its request detail. The detail carries only an active request; with none, `requestable`
         * and `reason` say whether this profile may ask now.
         */
        internal fun titleState(d: RequestMediaDetail): RequestState = when {
            d.availability == "available" -> RequestState.AVAILABLE
            !d.request.state.isNullOrEmpty() -> requestState(d.request.state)
            !d.request.requestable && d.request.reason == "quota_exceeded" -> RequestState.LIMIT_REACHED
            else -> RequestState.NONE
        }

        /** Silo's one user-facing request state. */
        fun requestState(state: String?): RequestState = when (state) {
            "pending" -> RequestState.PENDING
            "approved" -> RequestState.APPROVED
            "processing" -> RequestState.PROCESSING
            "partially_available" -> RequestState.PARTLY_AVAILABLE
            "available" -> RequestState.AVAILABLE
            "declined" -> RequestState.DECLINED
            "cancelled" -> RequestState.CANCELLED
            "failed" -> RequestState.FAILED
            else -> RequestState.NONE
        }

        /** For You rows drawn from the profile's taste. */
        val TASTE_ROWS = setOf("cluster", "similar_users_liked", "genre_sampler")
    }
}

/** What Halko plays for theme tunes; anything else Silo converts to AAC. */
private val THEME_FORMATS = listOf(
    ThemeAudioFormat("mp3", "mp3"),
    ThemeAudioFormat("mp4", "aac"),
    ThemeAudioFormat("m4a", "aac"),
    ThemeAudioFormat("aac", "aac"),
    ThemeAudioFormat("flac", "flac"),
    ThemeAudioFormat("ogg", "vorbis"),
    ThemeAudioFormat("ogg", "opus"),
    ThemeAudioFormat("opus", "opus"),
    ThemeAudioFormat("wav", "pcm"),
)
