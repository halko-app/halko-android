// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui

import kotlinx.coroutines.async
import tv.halko.app.isTelevision
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import tv.halko.app.AppContainer
import tv.halko.app.HalkoApplication
import tv.halko.app.core.model.MediaRef
import tv.halko.app.player.PlayerViewModel
import tv.halko.app.core.model.MediaType
import tv.halko.app.ui.detail.DetailViewModel
import tv.halko.app.ui.home.HomeViewModel
import tv.halko.app.ui.library.LibraryViewModel
import tv.halko.app.ui.live.AddPlaylistViewModel
import tv.halko.app.ui.live.LivePlayerViewModel
import tv.halko.app.ui.live.LiveSettingsViewModel
import tv.halko.app.ui.live.LiveTvViewModel
import tv.halko.app.ui.live.PlaylistsViewModel
import tv.halko.app.ui.sources.DeviceLinkViewModel
import tv.halko.app.ui.sources.SourcesViewModel

@Composable
fun appContainer(): AppContainer =
    (LocalContext.current.applicationContext as HalkoApplication).container

private const val ON_NOW_LIMIT = 20

@Composable
fun homeViewModel(): HomeViewModel {
    val container = appContainer()
    return viewModel {
        HomeViewModel(
            container.sourceRegistry,
            container.homeAggregator,
            container.syncManager,
            container.watchNext::publish,
            container.settings.homeLayout,
            smartLists = container.settings.smartLists,
            // Lists' titles arriving redraw Home as the catalogue changing does, and so does watching on this device.
            catalogRevision = kotlinx.coroutines.flow.combine(container.catalog.revision, container.catalog.watched, container.onlineLists.revision) { a, b, c -> a + b + c },
            smartRows = container.catalog::smartRows,
            onlineLists = container.onlineLists.lists,
            onlineRows = container.onlineLists::rows,
            libraryPlaces = container.librarySections.forHome,
            discoverReady = { container.onlineLists.hasDiscover() },
            trending = container.onlineLists::trending,
            safety = container.heapSafety,
            serversRead = { tv.halko.app.awaitStartUp(container.started) },
            launchWaitsForFeatured = container.app.isTelevision(),
            showIds = container.catalog::externalIds,
            calendar = { start, end -> container.calendar.entries(start, end) },
            warmImages = { urls ->
                val loader = coil3.SingletonImageLoader.get(container.app)
                kotlinx.coroutines.coroutineScope {
                    urls.map { url ->
                        async { tv.halko.app.provider.runCatchingCancellable { loader.execute(coil3.request.ImageRequest.Builder(container.app).data(url).build()) } }
                    }.forEach { it.await() }
                }
            },
            excludedTitles = { unplaced ->
                val outside = container.librarySections.placedNow().orEmpty()
                    .filter { it.resolved != tv.halko.app.data.sections.Placement.Main }
                    .map { it.library.ref.source to it.library.ref.itemId }
                val notYetPlaced = if (unplaced.isEmpty()) emptyList()
                    else container.catalog.libraries().orEmpty().filter { (source, id) -> "${source.value}/$id" in unplaced }
                (outside + notYetPlaced).flatMap { (source, id) -> container.catalog.libraryRefs(source, id) }.toHashSet()
            },
            catalogLibraries = { container.catalog.libraries()?.mapTo(HashSet()) { (source, id) -> "${source.value}/$id" } },
            onNow = {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val iptv = container.iptvManager
                val channels = (iptv.favourites() + iptv.recentChannels()).distinctBy { it.playlist to it.id }.take(ON_NOW_LIMIT)
                val now = System.currentTimeMillis()
                val guide = iptv.guide(channels, now, now + 1)
                channels.map { ch -> tv.halko.app.ui.home.OnNowCard(ch, guide[ch]?.firstOrNull { it.isLiveAt(now) }) }
            }
            },
        )
    }
}

@Composable
fun libraryViewModel(type: MediaType): LibraryViewModel = libraryViewModel(tv.halko.app.data.sections.LibraryScope.Type(type))

/** Movies, TV Shows or a side menu section. */
@Composable
fun libraryViewModel(scope: tv.halko.app.data.sections.LibraryScope): LibraryViewModel {
    val container = appContainer()
    val key = when (scope) {
        is tv.halko.app.data.sections.LibraryScope.Type -> "library:${scope.type.name}" + if (scope.withSections) ":all" else ""
        is tv.halko.app.data.sections.LibraryScope.Section -> "library:section:${scope.section.code}"
    }
    return viewModel(key = key) {
        LibraryViewModel(
            registry = container.sourceRegistry,
            catalog = container.catalog,
            scope = scope,
            libraries = container.librarySections.librariesIn(scope),
            sourceName = { id -> container.sourceManager.configs.value.firstOrNull { it.id == id }?.let { tv.halko.app.ui.sources.serverName(it) } ?: id.value },
            sourceKind = { id -> container.sourceManager.configs.value.firstOrNull { it.id == id }?.factoryKind },
            defaultSection = container.settings.posterOverlays.map { it.defaultLibrarySection },
            sorts = tv.halko.app.ui.library.PrefsSortMemory(container.app),
            calendarRepo = container.calendar,
        )
    }
}

@Composable
fun groupViewModel(group: tv.halko.app.core.model.MediaGroup): tv.halko.app.ui.library.GroupViewModel {
    val container = appContainer()
    return viewModel(key = "group:${group.ref.source.value}/${group.kind}/${group.ref.itemId}") {
        tv.halko.app.ui.library.GroupViewModel(container.sourceRegistry, group)
    }
}

@Composable
fun detailViewModel(ref: MediaRef): DetailViewModel {
    val container = appContainer()
    return viewModel(key = "detail:${ref.source.value}/${ref.itemId}") {
        DetailViewModel(
            container.sourceRegistry,
            ref,
            container.catalog,
            serverName = { id -> container.sourceManager.configs.value.firstOrNull { it.id == id }?.let { tv.halko.app.ui.sources.serverName(it) } ?: id.value },
            serverKind = { id -> container.sourceManager.configs.value.firstOrNull { it.id == id }?.factoryKind },
            trailerLookup = { type, tmdb -> container.discover.trailer(type, tmdb) },
            offersLookup = { type, tmdb -> container.discover.offers(type, tmdb) },
            extraRatings = { item ->
                if (!container.syncManager.hasRatings) {
                    emptyList()
                } else {
                    val identity = container.sourceRegistry[item.ref.source]?.syncIdentity(item.ref)
                    identity?.let { container.syncManager.ratings(it) }.orEmpty()
                }
            },
            seriesServer = { show -> container.seriesNotes.find(show)?.let { tv.halko.app.core.model.SourceId(it.source) } },
            allow4kFlow = container.settings.player.map { it.allow4k },
            setWatched = container.mediaActions::setWatched,
            requestPlacesLookup = { type, tmdb, have ->
                val discover = container.discover
                // Only the places serving a server without it are asked, so a title every server has costs nothing.
                val targets = if (discover.canRequest) {
                    discover.requestTargets().filter { t -> t.deliversTo.isNotEmpty() && t.deliversTo.none { it in have } }
                } else {
                    emptyList()
                }
                if (targets.isEmpty()) emptyList() else tv.halko.app.ui.discover.requestPlaces(discover.requestStates(type, tmdb, targets), have)
            },
        )
    }
}

@Composable
fun playerViewModel(ref: MediaRef): PlayerViewModel {
    val container = appContainer()
    return viewModel(key = "player:${ref.source.value}/${ref.itemId}") {
        PlayerViewModel(
            container.app,
            container.sourceRegistry,
            ref,
            container.appScope,
            container.syncManager::scrobble,
            container.settings.player,
            container.history,
            { container.profileManager.active.value },
            container.httpClient,
            tv.halko.app.player.TrackMemory(container.app),
            onStopped = { ref, position, duration, show ->
                container.appScope.launch { container.catalog.noteProgress(ref, position, duration, show) }
            },
            // None until the libraries outside Movies and TV Shows are known, so none of their trailers slips through.
            cinemaTrailers = { film, count ->
                container.librarySections.outsideMainNow()?.let { container.catalog.cinemaTrailers(film, count, it) }.orEmpty()
            },
            serverName = { id -> container.sourceManager.configs.value.firstOrNull { it.id == id }?.let { c -> tv.halko.app.ui.sources.shownName(c) } ?: id.value },
            seriesNotes = container.seriesNotes,
            showCopies = container.catalog::copiesOf,
            reach = container.serverReach,
            addressInUse = container::addressInUse,
        )
    }
}

@Composable
fun sourcesViewModel(): SourcesViewModel {
    val container = appContainer()
    return viewModel { SourcesViewModel(container.sourceManager) }
}

@Composable
fun deviceLinkViewModel(kind: String, input: Map<String, String>, codeSignIn: Boolean = false): DeviceLinkViewModel {
    val container = appContainer()
    // A code sign-in is told the Halko profile it is for, so each profile is its own device on the server.
    val withProfile = if (codeSignIn) input + (tv.halko.app.provider.CodeSignIn.PROFILE to container.profileManager.active.value) else input
    return viewModel(key = "link:$kind:$withProfile:$codeSignIn") { DeviceLinkViewModel(container.sourceManager, kind, withProfile, codeSignIn) }
}


@Composable
fun liveTvViewModel(): LiveTvViewModel {
    val container = appContainer()
    return viewModel { LiveTvViewModel(container.iptvManager, container.settings) }
}

@Composable
fun playlistsViewModel(): PlaylistsViewModel {
    val container = appContainer()
    return viewModel { PlaylistsViewModel(container.iptvManager) }
}

@Composable
fun addPlaylistViewModel(kind: String): AddPlaylistViewModel {
    val container = appContainer()
    return viewModel(key = "add-playlist:$kind") {
        AddPlaylistViewModel(container.iptvManager.configFields(kind)) { values -> container.iptvManager.add(kind, values) }
    }
}

/** Form for a media source configured by fields rather than a sign-in code. */
@Composable
fun addSourceFormViewModel(kind: String): AddPlaylistViewModel {
    val container = appContainer()
    return viewModel(key = "add-source:$kind") {
        AddPlaylistViewModel(container.sourceManager.configFields(kind)) { values -> container.sourceManager.configure(kind, values) }
    }
}

@Composable
fun livePlayerViewModel(playlist: String, channel: String, group: String?, catchupStart: Long?): LivePlayerViewModel {
    val container = appContainer()
    return viewModel(key = "live:$playlist/$channel/$group/$catchupStart") {
        LivePlayerViewModel(
            container.app,
            container.iptvManager,
            container.settings,
            tv.halko.app.core.model.SourceId(playlist),
            channel,
            group,
            catchupStart,
            container.history,
            { container.profileManager.active.value },
        )
    }
}

@Composable
fun countrySettingsViewModel(): tv.halko.app.ui.settings.CountrySettingsViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.settings.CountrySettingsViewModel(container.country) }
}

@Composable
fun setupCheckViewModel(): tv.halko.app.ui.settings.SetupCheckViewModel {
    val container = appContainer()
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    return viewModel {
        tv.halko.app.ui.settings.SetupCheckViewModel(
            servers = container.sourceManager.configs,
            source = { id ->
                kotlinx.coroutines.withTimeoutOrNull(5_000) {
                    container.sourceRegistry.sources.first { list -> list.any { it.id == id } }.first { it.id == id }
                }
            },
            reach = container.serverReach,
            playlists = container.iptvManager.playlists,
            playlistStatus = container.iptvManager.status,
            refreshPlaylist = { id -> container.appScope.launch { container.iptvManager.refresh(id) } },
            device = {
                tv.halko.app.ui.settings.SetupCheckViewModel.readDevice(context, container.settings.player.first().audioPassthrough)
            },
        )
    }
}

@Composable
fun liveSettingsViewModel(): LiveSettingsViewModel {
    val container = appContainer()
    return viewModel { LiveSettingsViewModel(container.settings, container.iptvManager) }
}

@Composable
fun syncSettingsViewModel(): tv.halko.app.ui.sync.SyncSettingsViewModel {
    val container = appContainer()
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val television = context.isTelevision()
    return viewModel {
        tv.halko.app.ui.sync.SyncSettingsViewModel(
            container.syncManager,
            container.sourceManager,
            television = television,
            openLink = { url ->
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
            webAddress = { container.webUi.status.value.takeIf { it.running }?.addresses?.firstOrNull() },
        )
    }
}

@Composable
fun profilesViewModel(): tv.halko.app.ui.profiles.ProfilesViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.profiles.ProfilesViewModel(container) }
}

@Composable
fun serverUsersViewModel(source: String): tv.halko.app.ui.profiles.ServerUsersViewModel {
    val container = appContainer()
    return viewModel(key = "users:$source") {
        tv.halko.app.ui.profiles.ServerUsersViewModel(container, tv.halko.app.core.model.SourceId(source))
    }
}

@Composable
fun discoverViewModel(withServices: Boolean = true): tv.halko.app.ui.discover.DiscoverViewModel {
    val container = appContainer()
    return viewModel {
        tv.halko.app.ui.discover.DiscoverViewModel(
            container.discover,
            missingFromLists = { container.onlineLists.missing(container.onlineLists.lists.first()) },
            withServices = withServices,
            forYou = { container.homeAggregator.forYou(container.sourceRegistry.sources.value) },
        )
    }
}

@Composable
fun personViewModel(name: String, tmdbId: Long?): tv.halko.app.ui.discover.PersonViewModel {
    val container = appContainer()
    return viewModel(key = "person:$name:$tmdbId") { tv.halko.app.ui.discover.PersonViewModel(container.discover, name, tmdbId) }
}

@Composable
fun discoverDetailViewModel(type: MediaType, tmdbId: Long): tv.halko.app.ui.discover.DiscoverDetailViewModel {
    val container = appContainer()
    return viewModel(key = "discover:$type:$tmdbId") {
        tv.halko.app.ui.discover.DiscoverDetailViewModel(container.discover, container.syncManager, type, tmdbId, serversOf = { ref ->
            val config = { id: tv.halko.app.core.model.SourceId -> container.sourceManager.configs.value.firstOrNull { it.id == id } }
            val name = { id: tv.halko.app.core.model.SourceId -> config(id)?.let { tv.halko.app.ui.sources.serverName(it) } ?: id.value }
            val item = container.sourceRegistry[ref.source]?.let { runCatching { it.item(ref) }.getOrNull() }
            val copies = item?.let { runCatching { container.catalog.copiesOf(it) }.getOrNull() }.orEmpty().map { it.ref }
            tv.halko.app.ui.detail.availableOn(ref, copies, name) { id -> config(id)?.factoryKind }
        })
    }
}

@Composable
fun discoverServiceViewModel(id: Int): tv.halko.app.ui.discover.DiscoverServiceViewModel {
    val container = appContainer()
    return viewModel(key = "service:$id") { tv.halko.app.ui.discover.DiscoverServiceViewModel(container.discover, id) }
}

@Composable
fun watchlistViewModel(): tv.halko.app.ui.discover.WatchlistViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.discover.WatchlistViewModel(container.discover, container.syncManager) }
}

@Composable
fun servicesViewModel(): tv.halko.app.ui.discover.ServicesViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.discover.ServicesViewModel(container.discover) }
}

@Composable
fun discoverServicesViewModel(): tv.halko.app.ui.discover.DiscoverServicesViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.discover.DiscoverServicesViewModel(container.discover) }
}

@Composable
fun discoverSettingsViewModel(): tv.halko.app.ui.discover.DiscoverSettingsViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.discover.DiscoverSettingsViewModel(container.discover, container.syncManager.local) }
}

@Composable
fun searchViewModel(): tv.halko.app.ui.search.SearchViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.search.SearchViewModel(container.search) }
}

@Composable
fun appearanceSettingsViewModel(): tv.halko.app.ui.settings.AppearanceSettingsViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.settings.AppearanceSettingsViewModel(container.settings, container.onlineLists::hasTrendingCharts) }
}

private val IPTV_KINDS = setOf(tv.halko.app.provider.iptv.M3uSourceFactory.KIND, tv.halko.app.provider.iptv.XtreamSourceFactory.KIND)

@Composable
fun onlineListsViewModel(): tv.halko.app.ui.settings.OnlineListsViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.settings.OnlineListsViewModel(
            container.onlineLists,
            container.settings,
            outsideMain = container.librarySections.libraries.map(tv.halko.app.data.sections.LibrarySections::outsideMain),
        ) }
}

@Composable
fun smartListsViewModel(): tv.halko.app.ui.settings.SmartListsViewModel {
    val container = appContainer()
    return viewModel {
        tv.halko.app.ui.settings.SmartListsViewModel(
            repository = container.settings,
            // Smart lists can choose by watching, so it counts as a change too.
            catalogRevision = kotlinx.coroutines.flow.combine(container.catalog.revision, container.catalog.watched) { a, b -> a + b },
            matchesOf = { lists ->
                container.librarySections.outsideMainNow()?.let { container.catalog.smartRows(lists, it) }.orEmpty()
            },
            choicesOf = container.catalog::smartChoices,
            servers = container.sourceManager.configs.map { configs ->
                configs.filter { it.factoryKind !in IPTV_KINDS }
                    .map { it.id.value to tv.halko.app.ui.sources.serverName(it) }
            },
        )
    }
}

@Composable
fun channelManagerViewModel(): tv.halko.app.ui.live.ChannelManagerViewModel {
    val container = appContainer()
    return viewModel(key = "channel-manager") { tv.halko.app.ui.live.ChannelManagerViewModel(container.iptvManager) }
}

@Composable
fun playerSettingsViewModel(): tv.halko.app.player.PlayerSettingsViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.player.PlayerSettingsViewModel(container.settings) }
}

@Composable
fun groupsViewModel(): tv.halko.app.ui.live.GroupsViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.live.GroupsViewModel(container.iptvManager) }
}

@Composable
fun updatesViewModel(): tv.halko.app.ui.about.UpdatesViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.about.UpdatesViewModel(container.updater) }
}

@Composable
fun webConfigViewModel(): tv.halko.app.ui.webui.WebConfigViewModel {
    val container = appContainer()
    return viewModel { tv.halko.app.ui.webui.WebConfigViewModel(container.webUi) }
}
