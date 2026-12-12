// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import tv.halko.app.core.model.CalendarBadge
import tv.halko.app.core.model.CalendarEntry
import tv.halko.app.core.model.Extra
import tv.halko.app.core.model.Library
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.Page
import tv.halko.app.core.model.Shelf
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.core.model.Trailer
import tv.halko.app.core.model.extraKindLabel
import tv.halko.app.provider.ArtworkSizes
import tv.halko.app.provider.BrowseQuery
import tv.halko.app.provider.HostContext
import tv.halko.app.provider.LocalPlay
import tv.halko.app.provider.MediaSource
import tv.halko.app.provider.MediaSource.Capability
import tv.halko.app.provider.PlaybackRequest
import tv.halko.app.provider.PlaybackSession
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.SourceConfig
import tv.halko.app.provider.decodeReply
import okhttp3.HttpUrl.Companion.toHttpUrl
import tv.halko.app.provider.SyncIdentity
import tv.halko.app.provider.runCatchingCancellable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One user on a Jellyfin or Emby server. */
class JellyfinSource internal constructor(
    config: SourceConfig,
    private val http: JellyfinHttp,
    private val host: HostContext,
) : MediaSource {

    override val id = config.id
    override val capabilities = setOf(
        Capability.ON_DECK, Capability.SEARCH, Capability.MARK_WATCHED, Capability.TRANSCODE, Capability.WATCH_SYNC,
        Capability.HIDE_CONTINUE, Capability.FAVOURITES, Capability.CALENDAR,
    )

    private val userId = http.userId!!
    private val routes = JfRoutes(http.flavour, userId)
    private val sizes = ArtworkSizes(host.screenWidthPx)
    private val mapper = JellyfinMapper(id, http.base, sizes)

    // region Requests

    private suspend fun items(route: Pair<String, Map<String, Any?>>, params: Map<String, Any?> = emptyMap()): JfItems =
        decode(JfItems.serializer(), http.get(route.first, route.second + params))

    private suspend fun one(itemId: String, fields: String = DETAIL_FIELDS): JfItem {
        val (path, params) = routes.item(itemId)
        return decode(JfItem.serializer(), http.get(path, params + ("Fields" to fields)))
    }

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, body: String): T =
        JfJson.decodeReply(serializer, body, http.flavour.label)

    /** Emby lists the last-played date only when asked (Jellyfin rejects field names it doesn't know). */
    private val userDataFields = if (http.flavour == JfFlavour.EMBY) ",UserDataPlayCount,UserDataLastPlayedDate" else ""

    private fun cards(extra: Map<String, Any?> = emptyMap()): Map<String, Any?> = mapOf(
        "Fields" to CARD_FIELDS + userDataFields,
        "EnableUserData" to true,
        "ImageTypeLimit" to 1,
        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
    ) + extra

    // endregion

    // region Browsing

    override fun libraryChanges() = JfLibraryChanges.listen(http)

    /** Ends Halko's session on the server, so its access token stops working there. Best effort: never throws. */
    override suspend fun signOut() {
        runCatchingCancellable { http.post("Sessions/Logout") }
    }

    override suspend fun libraries(): List<Library> {
        val (path, params) = routes.views()
        return decode(JfItems.serializer(), http.get(path, params)).items.mapNotNull(mapper::library)
    }

    override suspend fun browse(library: MediaRef, query: BrowseQuery, cursor: String?): Page<MediaItem> {
        val offset = cursor?.toIntOrNull() ?: 0
        val sort = when (query.sort) {
            BrowseQuery.Sort.TITLE -> "SortName"
            BrowseQuery.Sort.ADDED -> "DateCreated,SortName"
            BrowseQuery.Sort.RELEASED -> "PremiereDate,ProductionYear,SortName"
            BrowseQuery.Sort.RATING -> "CommunityRating,SortName"
            BrowseQuery.Sort.LAST_WATCHED -> "DatePlayed,SortName"
        }
        val result = items(
            routes.items(),
            cards(
                mapOf(
                    "ParentId" to library.itemId,
                    "Recursive" to true,
                    "IncludeItemTypes" to "Movie,Series",
                    "SortBy" to sort,
                    "SortOrder" to if (query.descending) "Descending" else "Ascending",
                    "StartIndex" to offset,
                    "Limit" to PAGE_SIZE,
                    "Filters" to "IsUnplayed".takeIf { query.unwatchedOnly },
                    "Genres" to query.genre,
                    "EnableTotalRecordCount" to true,
                ),
            ),
        )
        val list = result.items.map(mapper::item)
        // Without a count, a full page may not be the last: ask for the next one.
        val more = result.total?.let { offset + list.size < it } ?: (list.size >= PAGE_SIZE && offset + list.size < MOST_WITHOUT_COUNT)
        val next = (offset + list.size).takeIf { list.isNotEmpty() && more }
        return Page(list, next?.toString())
    }

    override suspend fun recentlyAdded(library: Library, limit: Int): List<MediaItem> {
        // Shows are ordered by their newest episode, so a new episode brings its show to the front.
        val shows = library.type == MediaType.SHOW
        return items(
            routes.items(),
            cards(
                mapOf(
                    "ParentId" to library.ref.itemId,
                    "Recursive" to true,
                    "IncludeItemTypes" to if (shows) "Series" else "Movie",
                    "SortBy" to if (shows) "DateLastContentAdded,DateCreated" else "DateCreated",
                    "SortOrder" to "Descending",
                    "Limit" to limit,
                ),
            ),
        ).items.map(mapper::item)
    }

    override suspend fun item(ref: MediaRef): MediaItem = mapper.item(one(ref.itemId))

    /** The server's own speed endpoint, as its web client uses it; not measured on the home network. */
    override suspend fun measureSpeedKbps(): Int? =
        if (tv.halko.app.provider.SpeedTest.isLocal(host.addressInUse(http.base.toString()).toHttpUrl().host)) null else tv.halko.app.provider.SpeedTest.run(http::timedDownload)

    override suspend fun details(ref: MediaRef): TitleDetails {
        val item = one(ref.itemId)
        val base = mapper.details(item)
        val extras = runCatchingCancellable { extras(item) }.getOrDefault(emptyList())
        val localTrailer = extras.firstOrNull { it.kind == "Trailer" }
        return base.copy(
            extras = extras,
            trailer = localTrailer?.let { Trailer(ref = it.ref) } ?: base.trailer,
        )
    }

    private suspend fun extras(item: JfItem): List<Extra> {
        if (item.type != "Movie" && item.type != "Series" && item.type != "Episode") return emptyList()
        val list = ListSerializer(JfItem.serializer())
        val trailers = if ((item.localTrailerCount ?: 0) > 0) {
            val (path, params) = routes.localTrailers(item.id)
            runCatchingCancellable { decode(list, http.get(path, params)) }.getOrDefault(emptyList())
                .map { it.copy(extraType = it.extraType ?: "Trailer") }
        } else {
            emptyList()
        }
        // Each list on its own: a server that refuses one still gives the other.
        val (path, params) = routes.specialFeatures(item.id)
        val features = runCatchingCancellable { decode(list, http.get(path, params)) }.getOrDefault(emptyList())
        return (trailers + features).map { e ->
            Extra(
                ref = MediaRef(id, e.id),
                title = e.name ?: "Extra",
                kind = extraKindLabel(e.extraType),
                durationMs = e.runTimeTicks?.div(TICKS_PER_MS),
                thumb = mapper.artwork(e).thumb,
            )
        }
    }

    override suspend fun children(ref: MediaRef): List<MediaItem> =
        items(routes.items(), cards(mapOf("ParentId" to ref.itemId, "SortBy" to "ParentIndexNumber,IndexNumber,SortName")))
            .items.filter { it.type != "Folder" }.map(mapper::item)

    override suspend fun onDeck(nextUpSinceEpochMs: Long?): List<MediaItem> {
        val resume = items(routes.resume(), cards(mapOf("Limit" to 30, "MediaTypes" to "Video", "IncludeItemTypes" to "Movie,Episode")))
            .items
        // Jellyfin (10.8 and later) leaves out shows not watched since the cutoff; an older one ignores it and sends all.
        // Emby doesn't document it, so it isn't sent there.
        val cutoff = nextUpSinceEpochMs?.takeIf { http.flavour == JfFlavour.JELLYFIN }
            ?.let { mapOf("NextUpDateCutoff" to java.time.Instant.ofEpochMilli(it).toString()) }.orEmpty()
        val next = runCatchingCancellable {
            items(routes.nextUp(), cards(mapOf("Limit" to 30, "EnableResumable" to false, "EnableRewatching" to false) + cutoff)).items
        }.getOrDefault(emptyList())
        val recent = if (http.flavour == JfFlavour.EMBY && nextUpSinceEpochMs != null && next.isNotEmpty()) {
            embyRecentNextUp(next, nextUpSinceEpochMs)
        } else {
            next
        }
        // Next-up episodes of shows already in progress are left out: the in-progress one is enough.
        val inProgressShows = resume.mapNotNull { it.seriesId }.toSet()
        return (resume + recent.filter { it.seriesId !in inProgressShows }).distinctBy { it.id }.map(mapper::item)
    }

    /** Emby's next episodes of shows played since [sinceEpochMs] ([EmbyNextUpAge]); all of them if the plays can't be read. */
    private suspend fun embyRecentNextUp(next: List<JfItem>, sinceEpochMs: Long): List<JfItem> {
        val played = runCatchingCancellable {
            items(
                routes.items(),
                mapOf(
                    "Recursive" to true,
                    "IncludeItemTypes" to "Episode",
                    "Filters" to "IsPlayed",
                    "SortBy" to "DatePlayed",
                    "SortOrder" to "Descending",
                    "Limit" to EmbyNextUpAge.PAGE,
                    "Fields" to "ProviderIds$userDataFields",
                    "EnableUserData" to true,
                    "EnableImages" to false,
                ),
            ).items
        }.getOrNull() ?: return next
        return EmbyNextUpAge.kept(next, played, EmbyNextUpAge.PAGE, sinceEpochMs)
    }

    override suspend fun search(query: String): List<MediaItem> = items(
        routes.items(),
        cards(mapOf("SearchTerm" to query, "Recursive" to true, "IncludeItemTypes" to "Movie,Series,Episode", "Limit" to 40)),
    ).items.map(mapper::item)

    override suspend fun setWatched(ref: MediaRef, watched: Boolean) {
        val (path, params) = routes.played(ref.itemId)
        if (watched) http.post(path, params) else http.delete(path, params)
    }

    override suspend fun forYouRows(): List<Shelf> {
        val (path, params) = routes.recommendations()
        val body = http.get(path, params + cards(mapOf("categoryLimit" to 4, "ItemLimit" to 16)))
        return decode(ListSerializer(JfRecommendation.serializer()), body).mapIndexedNotNull { i, r ->
            val title = recommendationTitle(r) ?: return@mapIndexedNotNull null
            // Films already seen aren't suggestions; a row of one or two isn't worth a place on Home.
            val items = r.items.map(mapper::item).filterNot { it.watchState.watched }
                .takeIf { it.size >= MIN_SUGGESTIONS } ?: return@mapIndexedNotNull null
            Shelf("foryou:${r.categoryId ?: i}", title, items)
        }
    }

    override suspend fun favourites(): List<MediaItem> = items(
        routes.items(),
        cards(
            mapOf(
                "Recursive" to true,
                "IncludeItemTypes" to "Movie,Series",
                "Filters" to "IsFavorite",
                "SortBy" to "SortName",
                "Limit" to 200,
            ),
        ),
    ).items.map(mapper::item)

    /**
     * Episodes whose air date falls in the window, including ones not yet aired that the server lists from its
     * metadata. The servers keep an air date without a time, so entries sit on that date.
     */
    override suspend fun calendar(start: String, end: String, zone: String): List<CalendarEntry> = items(
        routes.items(),
        cards(
            mapOf(
                "Recursive" to true,
                "IncludeItemTypes" to "Episode",
                "MinPremiereDate" to "${start}T00:00:00Z",
                "MaxPremiereDate" to "${end}T23:59:59Z",
                "SortBy" to "PremiereDate,SeriesSortName,ParentIndexNumber,IndexNumber",
                "Limit" to 500,
            ),
        ),
    ).items.mapNotNull { i ->
        val day = i.premiereDate?.take(10) ?: return@mapNotNull null
        val item = mapper.item(i)
        val badges = buildSet {
            if (item.episodeNumber == 1) add(if (item.seasonNumber == 1) CalendarBadge.SERIES_PREMIERE else CalendarBadge.SEASON_PREMIERE)
        }
        CalendarEntry(item, day, badges = badges)
    }

    override suspend fun isFavourite(ref: MediaRef): Boolean? = one(ref.itemId, "ProviderIds").userData?.favourite

    override suspend fun setFavourite(ref: MediaRef, favourite: Boolean) {
        val (path, params) = routes.favourite(ref.itemId)
        if (favourite) http.post(path, params) else http.delete(path, params)
    }

    override suspend fun hideFromContinueWatching(ref: MediaRef): Boolean {
        if (http.flavour == JfFlavour.EMBY) {
            http.post("Users/$userId/Items/${ref.itemId}/HideFromResume", mapOf("Hide" to true))
            return true
        }
        // Jellyfin has no hide. A part-watched title leaves Continue Watching when its resume point is cleared.
        val item = one(ref.itemId, "ProviderIds")
        if ((item.userData?.positionTicks ?: 0) > 0) {
            http.post(
                "UserItems/${ref.itemId}/UserData",
                mapOf("userId" to userId),
                buildJsonObject { put("PlaybackPositionTicks", 0) }.toString(),
            )
            return true
        }
        return item.type == "Episode" && dropFromNextUp(item.seriesId ?: return false)
    }

    /**
     * Jellyfin's Next Up lists a show while any of its episodes has a last-played date, even one started and stopped
     * at once, and then offers the first unwatched episode. A user-data update can't clear that date (an empty value
     * leaves it as it is); marking an episode unwatched does, and changes nothing else for an episode that isn't
     * watched. So the show is dropped by doing that for its unwatched episodes that carry a date. A show with a
     * watched episode can't be dropped this way without changing what was watched, so it is left alone.
     */
    private suspend fun dropFromNextUp(seriesId: String): Boolean {
        val dated = items(routes.episodes(seriesId), mapOf("Fields" to "ProviderIds", "EnableUserData" to true))
            .items.filter { it.userData?.lastPlayed != null }
        if (dated.isEmpty() || dated.any { it.userData?.played == true }) return false
        for (episode in dated) {
            val (path, params) = routes.played(episode.id)
            http.delete(path, params)
        }
        return true
    }

    override suspend fun themeMusic(ref: MediaRef): String? {
        val item = one(ref.itemId, "ProviderIds")
        val owner = if (item.type == "Episode" || item.type == "Season") item.seriesId ?: return null else item.id
        val (path, params) = routes.themeSongs(owner)
        val song = decode(JfItems.serializer(), http.get(path, params)).items.firstOrNull() ?: return null
        return withToken(http.url("Audio/${song.id}/stream", mapOf("static" to true))).toString()
    }

    override suspend fun collections(library: MediaRef): List<MediaGroup> {
        // Box sets aren't kept per library; they're listed with the films.
        val lib = libraries().firstOrNull { it.ref == library } ?: return emptyList()
        if (lib.type != MediaType.MOVIE) return emptyList()
        return items(routes.items(), cards(mapOf("IncludeItemTypes" to "BoxSet", "Recursive" to true, "SortBy" to "SortName", "Fields" to "$CARD_FIELDS$userDataFields")))
            .items.map { b ->
                MediaGroup(MediaRef(id, b.id), MediaGroup.Kind.COLLECTION, b.name ?: "Collection", mapper.artwork(b).poster, b.childCount, library.itemId)
            }
    }

    override suspend fun playlists(): List<MediaGroup> =
        items(routes.items(), cards(mapOf("IncludeItemTypes" to "Playlist", "Recursive" to true, "SortBy" to "SortName", "Fields" to "$CARD_FIELDS$userDataFields")))
            .items.filter { it.mediaType == null || it.mediaType == "Video" }
            .map { p -> MediaGroup(MediaRef(id, p.id), MediaGroup.Kind.PLAYLIST, p.name ?: "Playlist", mapper.artwork(p).poster, p.childCount) }

    override suspend fun groupItems(group: MediaGroup): List<MediaItem> = when (group.kind) {
        MediaGroup.Kind.COLLECTION -> items(routes.items(), cards(mapOf("ParentId" to group.ref.itemId, "SortBy" to "PremiereDate,SortName")))
        MediaGroup.Kind.PLAYLIST -> items(
            "Playlists/${group.ref.itemId}/Items" to mapOf((if (http.flavour == JfFlavour.JELLYFIN) "userId" else "UserId") to userId),
            cards(),
        )
    }.items.map(mapper::item)

    override suspend fun related(ref: MediaRef): List<Shelf> {
        val similar = items(routes.similar(ref.itemId), cards(mapOf("Limit" to SHELF_SIZE))).items
        return listOfNotNull(similar.takeIf { it.isNotEmpty() }?.let { Shelf("similar", "More like this", it.map(mapper::item)) })
    }

    // endregion

    // region Episodes

    /** A show's episodes that are on disk: a server set to list missing episodes would otherwise add ones that can't play. */
    private suspend fun episodes(seriesId: String, seasonId: String? = null): List<JfItem> =
        items(routes.episodes(seriesId), cards(mapOf("SeasonId" to seasonId, "IsMissing" to false, "IsVirtualUnaired" to false))).items

    override suspend fun upNext(show: MediaRef): MediaItem? =
        tv.halko.app.core.model.upNextEpisode(episodes(show.itemId).map(mapper::item))

    override suspend fun nextEpisode(ref: MediaRef): MediaItem? = neighbour(ref, 1)

    override suspend fun previousEpisode(ref: MediaRef): MediaItem? = neighbour(ref, -1)

    override suspend fun seasonEpisodes(episode: MediaRef): List<MediaItem> {
        val e = one(episode.itemId, "ProviderIds").takeIf { it.type == "Episode" } ?: return emptyList()
        val series = e.seriesId ?: return emptyList()
        e.seasonId?.takeIf { it.isNotBlank() }?.let { return episodes(series, it).map(mapper::item) }
        // No season id: the episodes with its season number; with neither, there's no season to list.
        val number = e.seasonNumber ?: return emptyList()
        return episodes(series).filter { it.seasonNumber == number }.map(mapper::item)
    }

    private suspend fun neighbour(ref: MediaRef, offset: Int): MediaItem? {
        val e = one(ref.itemId, "ProviderIds").takeIf { it.type == "Episode" } ?: return null
        val all = episodes(e.seriesId ?: return null)
        val at = all.indexOfFirst { it.id == ref.itemId }
        return all.getOrNull(at + offset)?.takeIf { at >= 0 }?.let(mapper::item)
    }

    // endregion

    // region Watch sync

    override suspend fun syncIdentity(ref: MediaRef): SyncIdentity? {
        val item = one(ref.itemId, "ProviderIds")
        return identity(item, HashMap())
    }

    /** Episodes are identified by their show's ids plus season and episode numbers. */
    private suspend fun identity(item: JfItem, shows: MutableMap<String, tv.halko.app.core.model.ExternalIds>): SyncIdentity? =
        when (item.type) {
            "Movie" -> SyncIdentity(MediaType.MOVIE, JellyfinMapper.ids(item.providerIds))
            "Series" -> SyncIdentity(MediaType.SHOW, JellyfinMapper.ids(item.providerIds))
            "Episode" -> {
                val series = item.seriesId ?: return null
                val ids = shows.getOrPut(series) { JellyfinMapper.ids(one(series, "ProviderIds").providerIds) }
                SyncIdentity(MediaType.EPISODE, ids, item.seasonNumber, item.indexNumber)
            }
            else -> null
        }?.takeIf { it.isUsable }

    /**
     * Every play since [sinceEpochMs], read a page at a time, newest first. A lookup that fails throws rather than
     * dropping the play, so the sync fails and reads it again next time; only a series the server no longer has is
     * skipped.
     */
    override suspend fun watchedSince(sinceEpochMs: Long): List<LocalPlay> {
        val pageSize = 100
        val shows = HashMap<String, tv.halko.app.core.model.ExternalIds>()
        val plays = ArrayList<LocalPlay>()
        val read = HashSet<String>()
        var offset = 0
        while (true) {
            val page = items(
                routes.items(),
                mapOf(
                    "Recursive" to true,
                    "IncludeItemTypes" to "Movie,Episode",
                    "Filters" to "IsPlayed",
                    "SortBy" to "DatePlayed",
                    "SortOrder" to "Descending",
                    "StartIndex" to offset,
                    "Limit" to pageSize,
                    "Fields" to "ProviderIds$userDataFields",
                    "EnableUserData" to true,
                    "EnableImages" to false,
                ),
            )
            // A server that ignores StartIndex sends the same page again: fail, so the sync doesn't move past unread plays.
            val fresh = page.items.filter { read.add(it.id) }
            if (page.items.isNotEmpty() && fresh.isEmpty()) {
                throw ProviderException("${http.flavour.label} sent the same watch history twice. Try again later.")
            }
            var older = false
            // An item already read (a page that shifted as plays came in) is counted once.
            for (item in fresh) {
                val at = JellyfinMapper.epochMs(item.userData?.lastPlayed) ?: continue
                // Newest first: once past the last sync, the rest is older still.
                if (at < sinceEpochMs) { older = true; break }
                val identity = try {
                    identity(item, shows)
                } catch (e: JfHttpException) {
                    if (e.code == 404) null else throw e
                } ?: continue
                plays += LocalPlay(MediaRef(id, item.id), identity, at)
            }
            offset += page.items.size
            // A short page isn't the end (a server may send fewer than asked): with a count, read until it is reached;
            // without one, until an empty page (a repeated page fails above).
            val end = page.total?.let { offset >= it } ?: false
            if (older || page.items.isEmpty() || end) break
        }
        return plays
    }

    override suspend fun findLocal(identity: SyncIdentity): MediaRef? = when (identity.type) {
        MediaType.MOVIE, MediaType.SHOW -> host.findInCatalog(id, identity.type, identity.ids)
        MediaType.EPISODE -> {
            val show = host.findInCatalog(id, MediaType.SHOW, identity.ids)
            show?.let { s -> episodeNumbers(s.itemId)[identity.season to identity.episode]?.let { MediaRef(id, it) } }
        }
        else -> null
    }

    private class EpisodeNumbers(val ids: Map<Pair<Int?, Int?>, String>, val readAt: Long)

    private val episodeNumbers = java.util.concurrent.ConcurrentHashMap<String, EpisodeNumbers>()

    /**
     * A show's episode ids by (season, episode). A sync looks up many episodes of the same show in a row, so the list
     * is kept for [EPISODE_NUMBERS_KEPT_MS] rather than read again for each one.
     */
    private suspend fun episodeNumbers(seriesId: String): Map<Pair<Int?, Int?>, String> {
        val now = System.currentTimeMillis()
        episodeNumbers[seriesId]?.takeIf { now - it.readAt < EPISODE_NUMBERS_KEPT_MS }?.let { return it.ids }
        // Reversed so that, as before, the first episode with a pair of numbers is the one found.
        val ids = episodes(seriesId).reversed().associate { (it.seasonNumber to it.indexNumber) to it.id }
        episodeNumbers.values.removeIf { now - it.readAt >= EPISODE_NUMBERS_KEPT_MS }
        episodeNumbers[seriesId] = EpisodeNumbers(ids, now)
        return ids
    }

    // endregion

    // region Playback

    override suspend fun startPlayback(ref: MediaRef, request: PlaybackRequest): PlaybackSession {
        val item = one(ref.itemId)
        val chosen = request.versionIndex?.let { item.mediaSources.getOrNull(it) } ?: item.mediaSources.firstOrNull()
        val startMs = request.startPositionMs ?: ((item.userData?.positionTicks ?: 0) / TICKS_PER_MS)
        val sdrOnly = JellyfinPlayback.embySdrOnly(http.flavour, request, chosen)
        val audioIndex = JellyfinPlayback.audioStreamIndex(chosen, request)
        var info = playbackInfo(ref.itemId, request, startMs, chosen?.id, sdrOnly, audioIndex)
        // No quality chosen and the server must re-encode the picture: ask again with a cap, or it encodes at
        // the source's bitrate (a 4K Dolby Vision file becomes a ~120 Mbps 4K encode that a NAS can't keep up with).
        val picked = info.mediaSources.firstOrNull { it.id == chosen?.id } ?: info.mediaSources.firstOrNull()
        if (request.maxBitrateKbps == null && picked != null && JellyfinPlayback.reencodesVideo(picked)) {
            info = playbackInfo(ref.itemId, request.copy(maxBitrateKbps = JellyfinPlayback.TRANSCODE_KBPS), startMs, chosen?.id, sdrOnly, audioIndex)
        }
        return session(item, info, chosen, startMs)
    }

    private suspend fun playbackInfo(
        itemId: String,
        request: PlaybackRequest,
        startMs: Long,
        mediaSourceId: String?,
        sdrOnly: Boolean,
        audioStreamIndex: Int? = null,
    ): JfPlaybackInfo {
        val (path, params) = routes.playbackInfo(itemId)
        return decode(
            JfPlaybackInfo.serializer(),
            http.post(
                path,
                params + mapOf(
                    "StartTimeTicks" to startMs * TICKS_PER_MS,
                    "MediaSourceId" to mediaSourceId,
                    "MaxStreamingBitrate" to request.maxBitrateKbps?.let { it * 1000 },
                    "AutoOpenLiveStream" to true,
                    "AudioStreamIndex" to audioStreamIndex,
                ),
                JellyfinPlayback.playbackInfoBody(request, http.flavour, userId, startMs * TICKS_PER_MS, mediaSourceId, sdrOnly, audioStreamIndex).toString(),
            ),
        )
    }

    private suspend fun session(item: JfItem, info: JfPlaybackInfo, chosen: JfMediaSource?, startMs: Long): PlaybackSession {
        info.errorCode?.let { throw ProviderException(playbackError(it)) }
        val source = info.mediaSources.firstOrNull { it.id == chosen?.id } ?: info.mediaSources.firstOrNull()
            ?: throw ProviderException("\"${item.name}\" has nothing ${http.flavour.label} can play.")

        val transcoding = source.transcodingUrl != null && !(source.supportsDirectPlay || source.supportsDirectStream)
        val url = if (transcoding) {
            withToken(http.resolve(source.transcodingUrl))
        } else {
            withToken(
                http.url(
                    "Videos/${item.id}/stream",
                    mapOf(
                        "static" to true,
                        "MediaSourceId" to source.id,
                        "PlaySessionId" to info.playSessionId,
                        "DeviceId" to http.deviceId,
                        "Container" to source.container?.substringBefore(','),
                    ),
                ),
            )
        }
        val runtimeMs = (source.runTimeTicks ?: item.runTimeTicks)?.div(TICKS_PER_MS)
        val segments = if (http.flavour == JfFlavour.JELLYFIN) {
            runCatchingCancellable { decode(JfSegments.serializer(), http.get("MediaSegments/${item.id}")).items }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val markers = JellyfinPlayback.markers(segments).ifEmpty { JellyfinPlayback.chapterMarkers(item.chapters, runtimeMs) }
        val previews = source.id?.let { sourceId ->
            JellyfinPlayback.trickplay(item, sourceId, sizes.chapterWidth) { width, index ->
                withToken(http.url("Videos/${item.id}/Trickplay/$width/$index.jpg", mapOf("MediaSourceId" to sourceId))).toString()
            }
        }
        return JellyfinPlaybackSession(
            url = url.toString(),
            headers = if (http.isServer(url)) http.headers() - "Accept" else emptyMap(),
            isTranscode = transcoding,
            subtitles = JellyfinPlayback.subtitles(source) { withToken(http.resolve(it)).toString() },
            startPositionMs = startMs,
            durationMs = runtimeMs,
            markers = markers,
            chapters = JellyfinPlayback.chapters(item.chapters, runtimeMs) { index, tag ->
                http.url("Items/${item.id}/Images/Chapter/$index", mapOf("tag" to tag, "maxWidth" to sizes.chapterWidth)).toString()
            },
            previews = previews,
            itemId = item.id,
            mediaSourceId = source.id,
            playSessionId = info.playSessionId,
            playMethod = JellyfinPlayback.playMethod(source, transcoding),
            http = http,
            subtitlePreference = JellyfinPlayback.subtitlePreference(userConfiguration()),
        )
    }

    private class ReadConfiguration(val atMs: Long, val value: JfUserConfiguration)

    @Volatile private var configuration: ReadConfiguration? = null

    /**
     * The user's subtitle settings, read again after a few minutes so a change on the server is picked up without
     * restarting Halko. The read is short: playback doesn't wait long on it. When the server won't say, the last answer
     * is used, or none.
     */
    private suspend fun userConfiguration(): JfUserConfiguration? {
        val now = System.currentTimeMillis()
        configuration?.takeIf { now - it.atMs < CONFIGURATION_KEEP_MS }?.let { return it.value }
        val read = runCatchingCancellable {
            kotlinx.coroutines.withTimeoutOrNull(CONFIGURATION_WAIT_MS) {
                decode(JfUserSettings.serializer(), http.get("Users/$userId")).configuration
            }
        }.getOrNull()
        read?.let { configuration = ReadConfiguration(now, it) }
        return read ?: configuration?.value
    }

    /**
     * Media URLs carry the token too: subtitle and image loaders don't always send the player's headers. Only for the
     * server's own address: one elsewhere that the server names gets no token.
     */
    private fun withToken(url: okhttp3.HttpUrl): okhttp3.HttpUrl {
        val token = http.token ?: return url
        if (!http.isServer(url)) return url
        val key = if (http.flavour == JfFlavour.JELLYFIN) "ApiKey" else "api_key"
        if (url.queryParameter(key) != null || url.queryParameter("api_key") != null) return url
        return url.newBuilder().addQueryParameter(key, token).build()
    }

    private fun playbackError(code: String) = when (code) {
        "NotAllowed" -> "Your ${http.flavour.label} user isn't allowed to play this."
        "NoCompatibleStream" -> "${http.flavour.label} has no version of this that this device can play."
        "RateLimitExceeded" -> "${http.flavour.label} is busy with other streams. Try again shortly."
        else -> "${http.flavour.label} couldn't start this ($code)."
    }

    // endregion

    private companion object {
        const val PAGE_SIZE = 60
        /** Without a count, a server that ignores StartIndex would page for ever: no library is read past this. */
        const val MOST_WITHOUT_COUNT = 100_000
        const val SHELF_SIZE = 30
        /** How long the user's subtitle settings are kept, and the longest playback waits to read them. */
        const val CONFIGURATION_KEEP_MS = 5 * 60_000L
        const val CONFIGURATION_WAIT_MS = 3_000L
        /** How long a show's episode numbers are kept for sync lookups; an episode added since is found after this. */
        const val EPISODE_NUMBERS_KEPT_MS = 10 * 60_000L
        /** The fewest unwatched films a recommendation row needs to be shown. */
        const val MIN_SUGGESTIONS = 3
        // Emby leaves ProductionYear out unless asked. Stream details stay off listings: they're 1–2 MB a page.
        const val CARD_FIELDS = "ProductionYear,Overview,Genres,ProviderIds,DateCreated,PremiereDate,MediaSourceCount,Width,Height,ChildCount"
        const val DETAIL_FIELDS = "$CARD_FIELDS,Taglines,Studios,People,MediaSources,MediaStreams,Chapters,RemoteTrailers,Trickplay"
    }
}
