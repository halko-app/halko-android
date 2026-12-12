// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import tv.halko.app.data.update.updatePending
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.zIndex
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.tv.material3.MaterialTheme
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.ui.detailViewModel
import tv.halko.app.ui.appContainer
import tv.halko.app.ui.deviceLinkViewModel
import tv.halko.app.ui.libraryViewModel
import tv.halko.app.player.PlayerScreen
import tv.halko.app.ui.addPlaylistViewModel
import tv.halko.app.ui.homeViewModel
import tv.halko.app.ui.livePlayerViewModel
import tv.halko.app.ui.liveSettingsViewModel
import tv.halko.app.ui.liveTvViewModel
import tv.halko.app.ui.live.playlistKindLabel
import tv.halko.app.ui.playlistsViewModel
import tv.halko.app.ui.playerViewModel
import tv.halko.app.ui.settings.SettingsSection
import tv.halko.app.ui.sources.kindLabel
import tv.halko.app.ui.sourcesViewModel
import tv.halko.app.ui.updatesViewModel
import tv.halko.app.ui.webConfigViewModel
import tv.halko.app.ui.about.AboutScreen
import tv.halko.app.ui.about.UpdatePrompt
import tv.halko.app.ui.searchViewModel
import tv.halko.app.ui.search.SearchScreen
import tv.halko.app.ui.discoverViewModel
import tv.halko.app.ui.discoverDetailViewModel
import tv.halko.app.ui.discoverSettingsViewModel
import tv.halko.app.ui.discover.DiscoverSettingsScreen
import tv.halko.app.ui.playerSettingsViewModel
import tv.halko.app.data.settings.PlayerSettings
import tv.halko.app.ui.groupsViewModel
import tv.halko.app.ui.live.GroupsScreen
import tv.halko.app.ui.live.ReminderPrompt
import tv.halko.app.ui.live.SettingRow
import tv.halko.app.ui.addSourceFormViewModel
import tv.halko.app.provider.plex.PlexSourceFactory
import tv.halko.app.provider.silo.SiloSourceFactory
import tv.halko.app.provider.iptv.M3uSourceFactory
import tv.halko.app.provider.iptv.XtreamSourceFactory
import tv.halko.app.ui.profilesViewModel
import tv.halko.app.ui.serverUsersViewModel
import tv.halko.app.ui.profiles.AddProfileScreen
import tv.halko.app.ui.profiles.ProfilesSettingsScreen
import tv.halko.app.ui.profiles.ServerUsersScreen
import tv.halko.app.ui.profiles.WhoIsWatchingScreen
import tv.halko.app.ui.syncSettingsViewModel
import tv.halko.app.ui.navigation.Routes
import tv.halko.app.ui.navigation.TopLevel
import tv.halko.app.ui.navigation.TvNav
import tv.halko.app.ui.navigation.railItems
import tv.halko.app.ui.navigation.navigateTopLevel
import tv.halko.app.ui.navigation.startAfresh

/**
 * TV layout: a collapsing icon rail on the left (expands with labels when focused). On any screen deeper than a
 * top-level section the rail is removed entirely so content gets the full width; Back returns to the section.
 */
@Composable
fun TvShell(deepLink: android.net.Uri? = null, onDeepLinkHandled: () -> Unit = {}) {
    val nav = rememberNavController()
    // Deep links (Watch Next cards): halko://item/<source>/<id>
    val linkContainer = appContainer()
    val linkScope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(deepLink) {
        val link = deepLink ?: return@LaunchedEffect
        tv.halko.app.ui.navigation.DeepLinks.handle(link, nav, linkContainer, linkScope)
        onDeepLinkHandled()
    }
    val entry by nav.currentBackStackEntryAsState()
    tv.halko.app.ui.navigation.RemoteSearchListener(nav, entry?.destination?.route)
    val container = appContainer()
    // The rail: the fixed entries plus the library sections that have libraries (or are set to always show).
    val sections by container.librarySections.visible.collectAsStateWithLifecycle(emptyList())
    val current = (TvNav + TopLevel.entries.filter { it.section != null }).firstOrNull { it.route == entry?.destination?.route }
    val hasPlaylists by container.iptvManager.hasPlaylists.collectAsStateWithLifecycle()
    // Services needs a TMDB key and at least one chosen service, as Live TV needs a playlist.
    val discoverSetup by container.discover.settings.collectAsStateWithLifecycle()
    val savedServices by container.discover.savedServices.collectAsStateWithLifecycle()
    val servicesShown = tv.halko.app.ui.discover.servicesInMenu(discoverSetup.configured, savedServices)
    val railNav = railItems(sections, current, liveTv = hasPlaylists, services = servicesShown)
    val showRail = current != null

    // New libraries (a server added, or the first run with side menu sections): offer "Your libraries" from Home.
    val reviewLibs by container.librarySections.libraries.collectAsStateWithLifecycle()
    val reviewed by remember { container.libraryPlaces.seen.map<Set<String>, Set<String>?> { it } }.collectAsStateWithLifecycle(null)
    val load = tv.halko.app.ui.common.largeLibraries()
    // "Your libraries" is also where a device is told its libraries are a lot for it.
    val reviewDue = tv.halko.app.data.sections.PlaceChoices.reviewDue(reviewLibs, reviewed, onHome = current == TopLevel.HOME) ||
        (current == TopLevel.HOME && reviewLibs != null && load?.due == true)
    // What the page would be about, so it opens by itself once for each: never again for the same libraries, even if
    // marking them reviewed is slow or the page was left early.
    val pendingReview = buildSet {
        val all = reviewLibs
        val done = reviewed
        if (all != null && done != null) tv.halko.app.data.sections.PlaceChoices.unseen(all, done).forEach { add(it.key) }
        if (load?.due == true) add(LARGE_LIBRARIES_REVIEW)
    }
    var openedFor by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(reviewDue) {
        if (reviewDue) {
            kotlinx.coroutines.delay(REVIEW_DELAY_MS)
            if (nav.currentDestination?.route == TopLevel.HOME.route && !openedFor.containsAll(pendingReview)) {
                openedFor = openedFor + pendingReview
                nav.navigate(Routes.LIBRARY_REVIEW)
            }
        }
    }
    val shellScope = androidx.compose.runtime.rememberCoroutineScope()
    tv.halko.app.ui.setup.FirstRunSetup(container) { nav.navigate(Routes.SETUP_RUN) { launchSingleTop = true } }

    val railFocus = remember { FocusRequester() }
    var railFocused by remember { mutableStateOf(false) }

    // Choosing a section moves focus into it, so the rail closes. Screens that don't take focus themselves, or are
    // still loading, would otherwise leave focus (and the open rail) behind: keep offering it until the screen takes it.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var railChoices by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(railChoices) {
        if (railChoices == 0) return@LaunchedEffect
        repeat(RAIL_EXIT_TRIES) {
            kotlinx.coroutines.delay(RAIL_EXIT_STEP_MS)
            if (!railFocused) return@LaunchedEffect
            focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
        }
    }

    // Back from content on a top-level screen moves focus to the rail (menuPage, below). With the rail focused, Back falls
    // through: other sections pop to Home, and on Home (or any screen with nothing under it) it asks before leaving.
    val back = shellBack(hasPreviousScreen = nav.previousBackStackEntry != null, railShown = showRail, railFocused = railFocused)
    val railFocusedNow = androidx.compose.runtime.rememberUpdatedState(railFocused)
    val focusRail = remember { { runCatching { railFocus.requestFocus() }; Unit } }
    TvLeaveGuard(enabled = back == ShellBack.ASK_TO_LEAVE)

    val updateState by appContainer().updater.state.collectAsStateWithLifecycle()
    val newNotices by remember { container.notices.data.map { it.newCount } }.collectAsStateWithLifecycle(initialValue = 0)
    val hasNotices by remember { container.notices.data.map { it.items.isNotEmpty() } }.collectAsStateWithLifecycle(initialValue = false)
    val seerrEnded by container.discover.seerrSignInEnded.collectAsStateWithLifecycle(initialValue = false)
    val playlistEnding = tv.halko.app.ui.live.rememberPlaylistEnding(appContainer().iptvManager)?.words(System.currentTimeMillis())
    val offline by appContainer().serverReach.offline.collectAsStateWithLifecycle()
    val servers by appContainer().sourceManager.configs.collectAsStateWithLifecycle()
    // Named as the server list names them; a server removed meanwhile drops out.
    val serverStatus = tv.halko.app.data.ServerReach.statusLine(
        servers.filter { it.id in offline }.map { tv.halko.app.ui.sources.shownName(it) },
    )
    // While the line is up, the servers it names are asked again now and then, so it goes once they're back.
    // Only servers still in use count: a removed one, or another profile's, has nothing to ask.
    val anyOffline = servers.any { it.id in offline }
    LaunchedEffect(anyOffline) {
        while (anyOffline) {
            kotlinx.coroutines.delay(tv.halko.app.data.ServerReach.RECHECK_EVERY_MS)
            container.serverReach.recheck(container.sourceRegistry.sources.value)
        }
    }

    val contentStart by animateDpAsState(if (showRail) RailContentStart else 0.dp, label = "contentStart")

    val perRow = tv.halko.app.data.settings.LocalPosterOverlays.current.postersPerRow
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Sized against the width beside the collapsed rail, so cards don't resize as the rail animates.
        val posterWidth = posterWidthFor(maxWidth - RailContentStart, perRow)
        val mediaMenu = remember { MediaMenuController() }
        val offServerMenu = remember { OffServerMenuController() }
        val shellContext = androidx.compose.ui.platform.LocalContext.current
        val discoverRepo = appContainer().discover
        // Playing a title straight from a card or its menu: no queue left over from a shuffle, and a second quick press
        // doesn't open a second player.
        val playTitle: (MediaRef) -> Unit = { ref ->
            tv.halko.app.player.PlayQueue.clear()
            nav.navigate(Routes.play(ref)) { launchSingleTop = true }
        }
        val appearanceVm = tv.halko.app.ui.appearanceSettingsViewModel()
        var toast by remember { mutableStateOf<String?>(null) }
        // A watchlist title came out or reached a server: said quietly on a main screen (never over the player or a title page), once.
        val watchlistNotes = appContainer().watchlistNotes
        val outNote by watchlistNotes.note.collectAsStateWithLifecycle()
        LaunchedEffect(outNote, toast == null, showRail) {
            val note = outNote ?: return@LaunchedEffect
            if (toast != null || !showRail) return@LaunchedEffect
            // Marked first: setting the toast restarts this effect, which would cancel the write.
            watchlistNotes.shown(note)
            toast = note.text
        }
        val mediaActions = appContainer().mediaActions
        val themeMusic = appContainer().themeMusic
        // Theme tunes never carry on outside the app.
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { themeMusic.stop() }
        // Server badge on posters: only worth showing when titles come from more than one server.
        val sourceConfigs by appContainer().sourceManager.configs.collectAsStateWithLifecycle()
        val serverLabels = remember(sourceConfigs) {
            if (sourceConfigs.size < 2) emptyMap()
            else sourceConfigs.associate {
                it.id to tv.halko.app.data.settings.ServerBadgeLabel(
                    tv.halko.app.ui.sources.serverName(it).take(14),
                    tv.halko.app.ui.sources.kindLabel(it.factoryKind),
                    it.factoryKind,
                )
            }
        }
        val catalog = appContainer().catalog
        val badges = catalog.badges
        val memory: FocusMemory? = entry?.let { androidx.lifecycle.viewmodel.compose.viewModel<FocusMemory>(viewModelStoreOwner = it) }
        // Back on a screen whose focused card has gone: the card now in its place takes focus, not the side menu.
        LaunchedEffect(entry) { memory?.settleReturn() }
        androidx.compose.runtime.CompositionLocalProvider(
            LocalPosterWidth provides posterWidth,
            tv.halko.app.data.settings.LocalServerHosts provides badges,
            LocalMediaMenu provides mediaMenu,
            LocalOffServerMenu provides offServerMenu,
            LocalPlayTitle provides playTitle,
            tv.halko.app.data.settings.LocalServerLabels provides serverLabels,
        ) {
            TvMediaMenuHost(
                controller = mediaMenu,
                actions = mediaActions,
                onOpenItem = { nav.navigate(Routes.item(it)) },
                onPlay = playTitle,
                copiesOf = { catalog.copiesOf(it) },
                serverName = { id -> sourceConfigs.firstOrNull { it.id == id }?.let { tv.halko.app.ui.sources.shownName(it) } ?: id.value },
                serverKind = { id -> sourceConfigs.firstOrNull { it.id == id }?.factoryKind },
                servicesOf = { item ->
                    val offers = item.externalIds.tmdb?.let { discoverRepo.offers(item.type, it) }.orEmpty()
                    tv.halko.app.data.discover.WatchOn.forMenu(
                        tv.halko.app.data.discover.WatchOn.options(
                            offers,
                            tv = true,
                            installed = { tv.halko.app.data.discover.ServiceApps.isInstalled(shellContext, it, tv = true) },
                            hideMissing = discoverRepo.hideMissingApps.value,
                        ),
                    )
                },
                onWatchOn = { tv.halko.app.ui.common.openService(shellContext, it) },
                onRowAction = { row, action ->
                    when (action) {
                        tv.halko.app.ui.home.RowAction.HIDE -> {
                            appearanceVm.hideHomeRow(row.key)
                            toast = tv.halko.app.ui.home.HomeRowContext.HIDDEN_MESSAGE
                            // The card that had focus is gone: land on the first card left, not in the side menu.
                            shellScope.launch {
                                kotlinx.coroutines.delay(450)
                                runCatching { memory?.target()?.requestFocus() }
                            }
                        }
                        tv.halko.app.ui.home.RowAction.MOVE -> nav.navigate(Routes.homeRows(row.key))
                        tv.halko.app.ui.home.RowAction.EDIT_LIST -> nav.navigate(Routes.appearanceOpening(row.key))
                    }
                },
            )
            TvOffServerMenuHost(offServerMenu, onOpen = { t -> nav.navigate(Routes.discoverTitle(t.type, t.tmdbId)) })
            tv.halko.app.ui.tv.TvToast(
                toast,
                onDone = { toast = null },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp).zIndex(1f),
            )
            // Focus coming in from the rail lands on the card last used on this screen, or its first card. Only for
            // D-pad moves: a screen's own first focus request (Home's Play button) enters with Enter and is left alone.
            NavHost(
                navController = nav,
                startDestination = TopLevel.HOME.route,
                // Quick fades rather than the default 700 ms crossfade, so moving between screens feels immediate.
                enterTransition = { tv.halko.app.ui.common.ScreenEnter },
                exitTransition = { tv.halko.app.ui.common.ScreenExit },
                popEnterTransition = { tv.halko.app.ui.common.ScreenEnter },
                popExitTransition = { tv.halko.app.ui.common.ScreenExit },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = contentStart)
                    .focusProperties {
                        onEnter = {
                            if (requestedFocusDirection != androidx.compose.ui.focus.FocusDirection.Enter) {
                                memory?.target()?.let { runCatching { it.requestFocus() } }
                            }
                        }
                    }
                    .focusGroup(),
            ) {
                menuPage(TopLevel.HOME.route, railFocusedNow, focusRail) {
                    val vm = homeViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
                    // Watched, watchlist and Continue Watching changes from the hold-OK menu.
                    val changes by mediaActions.changes.collectAsStateWithLifecycle()
                    LaunchedEffect(changes) { if (changes > 0) vm.refresh() }
                    val homeLayout by appearanceVm.homeLayout.collectAsStateWithLifecycle()
                    TvFocusBackdropScreen {
                        TvHomeScreen(
                            state = state,
                            onOpenItem = { nav.navigate(Routes.item(it)) },
                            onAddSource = { with(tv.halko.app.ui.setup.SetupNav) { nav.open(container, tv.halko.app.data.setup.SetupPlan.everyStep()) } },
                            onPlay = playTitle,
                            onOpenChannel = { nav.navigate(Routes.live(it.playlist.value, it.id)) },
                            onRetry = vm::refresh,
                            onAddPlaylist = { nav.navigate(Routes.PLAYLISTS) },
                            onOpenGroup = { nav.navigate(Routes.group(it)) },
                            onOpenEnd = { end -> if (end == tv.halko.app.data.HomeRow.End.WATCHLIST) nav.navigate(Routes.WATCHLIST) else nav.navigateTopLevel(TopLevel.DISCOVER) },
                            continueOkResumes = homeLayout.continueResumes,
                        )
                    }
                }
                menuPage(TopLevel.SEARCH.route, railFocusedNow, focusRail) {
                    val vm = searchViewModel()
                    val results by vm.results.collectAsStateWithLifecycle()
                    // A query from voice search: only the Search screen on show takes it.
                    val handed by appContainer().pendingSearch.collectAsStateWithLifecycle()
                    val pendingSearch = appContainer().pendingSearch
                    LaunchedEffect(handed) {
                        handed?.let {
                            pendingSearch.value = null
                            vm.preset(it)
                        }
                    }
                    SearchScreen(
                        results = results,
                        isTelevision = true,
                        onQuery = vm::onQuery,
                        onOpenItem = { nav.navigate(Routes.item(it)) },
                        onPlayChannel = { channel -> nav.navigate(Routes.live(channel.playlist.value, channel.id)) },
                        onOpenDiscover = { title -> nav.navigate(Routes.discoverTitle(title.type, title.tmdbId)) },
                    )
                }
                menuPage(TopLevel.DISCOVER.route, railFocusedNow, focusRail) {
                    val vm = discoverViewModel(withServices = false)
                    val state by vm.state.collectAsStateWithLifecycle()
                    val forYou by vm.forYouRows.collectAsStateWithLifecycle()
                    TvDiscoverScreen(
                        state = state,
                        onOpen = { title -> nav.navigate(Routes.discoverTitle(title.type, title.tmdbId)) },
                        onConfigure = { nav.navigate(Routes.DISCOVER_SETTINGS) },
                        onRetry = vm::reload,
                        onOpenItem = { nav.navigate(Routes.item(it)) },
                        forYou = forYou,
                    )
                }
                menuPage(TopLevel.SERVICES.route, railFocusedNow, focusRail) {
                    val vm = tv.halko.app.ui.servicesViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    val rows by vm.rows.collectAsStateWithLifecycle()
                    val owned by vm.owned.collectAsStateWithLifecycle()
                    val filter by vm.filter.collectAsStateWithLifecycle()
                    TvServicesScreen(
                        state = state,
                        rows = rows,
                        owned = owned,
                        filter = filter,
                        onLoadRow = vm::load,
                        onOpenService = { nav.navigate(Routes.discoverService(it.id)) },
                        onOpen = { title -> nav.navigate(Routes.discoverTitle(title.type, title.tmdbId)) },
                        onConfigure = { nav.navigate(Routes.DISCOVER_SETTINGS) },
                        onRetry = vm::reload,
                        onSort = vm::setSort,
                        onKind = vm::setKind,
                        onToggleHideOwned = vm::toggleHideOwned,
                        onManage = { nav.navigate(Routes.DISCOVER_SERVICES) },
                        onMoveService = vm::moveService,
                    )
                }
                composable(Routes.NOTIFICATIONS) {
                    val notices = container.notices
                    val data by notices.data.collectAsStateWithLifecycle(initialValue = null)
                    val before = tv.halko.app.ui.common.rememberNoticesOpening(notices, container.appScope)
                    val d = data
                    if (d == null || before == null) {
                        TvLoading(TvSkeleton.ROWS)
                    } else {
                        TvNotificationsScreen(
                            items = d.rows,
                            seerrEnded = seerrEnded,
                            onSeerrSignIn = { nav.navigate(Routes.DISCOVER_SETTINGS) },
                            openedBefore = before,
                            update = (updateState as? tv.halko.app.data.update.UpdateState.Available)?.update
                                ?: (updateState as? tv.halko.app.data.update.UpdateState.NeedsPermission)?.update,
                            servers = servers.associateBy { it.id.value },
                            now = remember { System.currentTimeMillis() },
                            onOpen = { n ->
                                notices.markRead(n.items)
                                when (val to = n.notice.opens) {
                                    is tv.halko.app.core.model.NoticeTarget.Item -> nav.navigate(Routes.item(to.ref))
                                    is tv.halko.app.core.model.NoticeTarget.Title -> nav.navigate(Routes.discoverTitle(to.mediaType, to.tmdbId))
                                    null -> Unit
                                }
                            },
                            onInstallUpdate = { update ->
                                container.updater.dismissPrompt()
                                nav.navigate(Routes.ABOUT)
                                container.updater.install(update)
                            },
                            onMarkRead = notices::markRead,
                            onRemove = { notices.remove(it.items) },
                            onEmptied = { nav.popBackStack() },
                        )
                    }
                }
                composable(Routes.WATCHLIST) {
                    val vm = tv.halko.app.ui.watchlistViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    TvWatchlistScreen(
                        state = state,
                        onOpenLocal = { nav.navigate(Routes.item(it)) },
                        onOpenTitle = { title -> nav.navigate(Routes.discoverTitle(title.type, title.tmdbId)) },
                        onRemove = vm::remove,
                    )
                }
                composable(
                    route = Routes.DISCOVER_SERVICE,
                    arguments = listOf(navArgument("id") { type = NavType.IntType }),
                ) { entry ->
                    val vm = tv.halko.app.ui.discoverServiceViewModel(entry.arguments?.getInt("id") ?: 0)
                    val state by vm.state.collectAsStateWithLifecycle()
                    val service by vm.service.collectAsStateWithLifecycle()
                    val chosen by vm.chosen.collectAsStateWithLifecycle()
                    TvDiscoverServiceScreen(
                        service = service,
                        state = state,
                        onOpen = { title -> nav.navigate(Routes.discoverTitle(title.type, title.tmdbId)) },
                        onRetry = { vm.reload() },
                        chosen = chosen,
                        onToggleChosen = vm::toggleChosen,
                    )
                }
                composable(
                    route = Routes.DISCOVER_TITLE,
                    arguments = listOf(
                        navArgument("type") { type = NavType.StringType },
                        navArgument("id") { type = NavType.LongType },
                        navArgument("ask") { type = NavType.StringType; nullable = true; defaultValue = null },
                    ),
                ) { entry ->
                    val type = runCatching { MediaType.valueOf(entry.arguments?.getString("type").orEmpty()) }.getOrDefault(MediaType.MOVIE)
                    val vm = discoverDetailViewModel(type, entry.arguments?.getLong("id") ?: 0L)
                    // Request pressed on a library title page: ask once, not again on coming back to this page.
                    var asked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        val ask = entry.arguments?.getString("ask")
                        if (ask != null && !asked) {
                            asked = true
                            vm.askWhenLoaded(ask.takeIf { it != tv.halko.app.ui.discover.REQUEST_ANY })
                        }
                    }
                    val state by vm.state.collectAsStateWithLifecycle()
                    val message by vm.message.collectAsStateWithLifecycle()
                    TvDiscoverDetailScreen(
                        state = state,
                        message = message,
                        canRequest = vm.canRequest,
                        onPlay = { ref -> nav.navigate(Routes.play(ref)) { launchSingleTop = true } },
                        onWatchlist = vm::toggleWatchlist,
                        onRequest = vm::request,
                        onOpenLocal = { ref -> nav.navigate(Routes.item(ref)) },
                        onOpenTitle = { t -> nav.navigate(Routes.discoverTitle(t.type, t.tmdbId)) },
                        onOpenPerson = { p -> nav.navigate(Routes.person(p.name, p.personId)) },
                        onRetry = vm::load,
                    )
                    val seerrSignIn by vm.seerrSignIn.collectAsStateWithLifecycle()
                    val signingIn by vm.signingIn.collectAsStateWithLifecycle()
                    seerrSignIn?.let { prompt ->
                        tv.halko.app.ui.discover.SeerrSignInDialog(prompt, signingIn, onSignIn = vm::signInToSeerr, onDismiss = vm::dismissSeerrSignIn)
                    }
                    vm.choosing.collectAsStateWithLifecycle().value?.let { states ->
                        TvChoiceDialog(
                            tv.halko.app.ui.discover.REQUEST_ON_WHICH,
                            states.map { tv.halko.app.ui.discover.requestChoiceLabel(it) to false },
                            onPick = { i -> vm.requestOn(states[i].target) },
                            onDismiss = vm::dismissChoosing,
                            focused = states.indexOfFirst { it.status?.blocksRequest != true }.coerceAtLeast(0),
                        )
                    }
                }
                composable(
                    route = Routes.PERSON,
                    arguments = listOf(
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                        navArgument("tmdb") { type = NavType.LongType; defaultValue = -1L },
                    ),
                ) { entry ->
                    val vm = tv.halko.app.ui.personViewModel(
                        entry.arguments?.getString("name").orEmpty(),
                        entry.arguments?.getLong("tmdb")?.takeIf { it > 0 },
                    )
                    val state by vm.state.collectAsStateWithLifecycle()
                    TvPersonScreen(
                        state = state,
                        onOpenLocal = { ref -> nav.navigate(Routes.item(ref)) },
                        onOpenTitle = { t -> nav.navigate(Routes.discoverTitle(t.type, t.tmdbId)) },
                        onRetry = vm::load,
                        onSort = vm::sortBy,
                    )
                }
                composable(Routes.COUNTRY_SETTINGS) {
                    val vm = tv.halko.app.ui.countrySettingsViewModel()
                    val code by vm.code.collectAsStateWithLifecycle()
                    TvLiveSettingsScreen(
                        title = "Country",
                        rows = androidx.compose.runtime.remember(code) { vm.rows(code) },
                        startAt = code,
                        header = { androidx.tv.material3.Text("Used for age ratings, streaming services and release dates. Now: ${vm.name(code)}.", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    )
                }
                composable(Routes.DISCOVER_SETTINGS) {
                    val vm = discoverSettingsViewModel()
                    val settings by vm.settings.collectAsStateWithLifecycle()
                    val status by vm.status.collectAsStateWithLifecycle()
                    val saving by vm.saving.collectAsStateWithLifecycle()
                    TvDiscoverSettingsScreen(
                        current = settings,
                        status = status,
                        saving = saving,
                        onSave = vm::save,
                        onServices = { nav.navigate(Routes.DISCOVER_SERVICES) },
                        onServiceUses = { nav.navigate(Routes.SERVICE_USES) },
                        onCountry = { nav.navigate(Routes.COUNTRY_SETTINGS) },
                        hideMissingApps = vm.hideMissingApps.collectAsStateWithLifecycle().value,
                        onToggleHideMissingApps = vm::toggleHideMissingApps,
                        leaveWhenWatched = vm.watchlistOptions.collectAsStateWithLifecycle().value.leaveWhenWatched,
                        onToggleLeaveWhenWatched = vm::toggleLeaveWhenWatched,
                        seerrs = vm.seerrs.collectAsStateWithLifecycle().value,
                        onAddSeerr = vm::addSeerr,
                        onTieSeerr = vm::tieSeerr,
                        onRemoveSeerr = vm::removeSeerr,
                        onSignOutOfSeerr = vm::signOutOfSeerr,
                        seerrError = vm.seerrError.collectAsStateWithLifecycle().value,
                        onSignInToSeerr = vm::startSeerrSignIn,
                    )
                    vm.seerrSignIn.collectAsStateWithLifecycle().value?.let { prompt ->
                        tv.halko.app.ui.discover.SeerrSignInDialog(prompt, vm.signingIn.collectAsStateWithLifecycle().value, onSignIn = vm::signInToSeerr, onDismiss = vm::dismissSeerrSignIn)
                    }
                }
                composable(Routes.SERVICE_USES) {
                    val vm = discoverSettingsViewModel()
                    val uses by vm.serviceUses.collectAsStateWithLifecycle()
                    val mine by vm.myServices.collectAsStateWithLifecycle()
                    TvLiveSettingsScreen(rows = vm.serviceUseRows(uses, mine), title = "Where services show")
                }
                composable(Routes.DISCOVER_SERVICES) {
                    val vm = tv.halko.app.ui.discoverServicesViewModel()
                    val choices by vm.choices.collectAsStateWithLifecycle()
                    tv.halko.app.ui.common.ReorderScreen(
                        title = "Streaming services",
                        description = tv.halko.app.ui.discover.MANAGE_SERVICES_NOTE,
                        entries = vm.entries(choices),
                        onToggle = vm::toggle,
                        onMove = vm::move,
                    )
                }
                menuPage(TopLevel.LIVE_TV.route, railFocusedNow, focusRail) {
                    val vm = liveTvViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
                    TvLiveTvScreen(
                        state = state,
                        onSelectGroup = vm::select,
                        onPlay = { channel -> nav.navigate(Routes.live(channel.playlist.value, channel.id, group = state.selected.key)) },
                        onPlayCatchup = { channel, programme ->
                            nav.navigate(Routes.live(channel.playlist.value, channel.id, catchupStart = programme.startEpochMs))
                        },
                        onToggleFavourite = vm::toggleFavourite,
                        onAddPlaylist = { nav.navigate(Routes.PLAYLISTS) },
                        onToggleReminder = vm::toggleReminder,
                        onRefresh = vm::refresh,
                        onHideChannel = { channel ->
                            vm.hideChannel(channel)
                            toast = tv.halko.app.ui.live.CHANNEL_HIDDEN_MESSAGE
                        },
                        onChannelGroups = { nav.navigate(Routes.LIVE_GROUPS) },
                        onManageChannels = { nav.navigate(Routes.CHANNEL_MANAGER) },
                    )
                }
                menuPage(TopLevel.MOVIES.route, railFocusedNow, focusRail) {
                    TvLibraryRoute("Movies", tv.halko.app.data.sections.LibraryScope.Type(MediaType.MOVIE), onOpenItem = { nav.navigate(Routes.item(it)) }, onOpenGroup = { nav.navigate(Routes.group(it)) })
                }
                menuPage(TopLevel.SHOWS.route, railFocusedNow, focusRail) {
                    TvLibraryRoute("TV Shows", tv.halko.app.data.sections.LibraryScope.Type(MediaType.SHOW), onOpenItem = { nav.navigate(Routes.item(it)) }, onOpenGroup = { nav.navigate(Routes.group(it)) })
                }
                TopLevel.entries.filter { it.section != null }.forEach { section ->
                    menuPage(section.route, railFocusedNow, focusRail) {
                        TvLibraryRoute(
                            section.label,
                            tv.halko.app.data.sections.LibraryScope.Section(section.section!!),
                            onOpenItem = { nav.navigate(Routes.item(it)) },
                            onOpenGroup = { nav.navigate(Routes.group(it)) },
                        )
                    }
                }
                menuPage(TopLevel.SETTINGS.route, railFocusedNow, focusRail) {
                    TvSettingsScreen(
                        onOpen = { section ->
                            when (section) {
                                SettingsSection.MEDIA_SOURCES -> nav.navigate(Routes.SOURCES)
                                SettingsSection.PLAYLISTS -> nav.navigate(Routes.PLAYLISTS)
                                SettingsSection.LIVE_TV -> nav.navigate(Routes.LIVE_SETTINGS)
                                SettingsSection.SYNC -> nav.navigate(Routes.SYNC_SETTINGS)
                                SettingsSection.PROFILES -> nav.navigate(Routes.PROFILES)
                                SettingsSection.COUNTRY -> nav.navigate(Routes.COUNTRY_SETTINGS)
                                SettingsSection.ABOUT -> nav.navigate(Routes.ABOUT)
                                SettingsSection.WEB -> nav.navigate(Routes.WEB_CONFIG)
                                SettingsSection.SETUP -> nav.navigate(Routes.SETUP_HUB)
                                SettingsSection.DISCOVER -> nav.navigate(Routes.DISCOVER_SETTINGS)
                                SettingsSection.PLAYER -> nav.navigate(Routes.PLAYER_SETTINGS)
                                SettingsSection.APPEARANCE -> nav.navigate(Routes.APPEARANCE_SETTINGS)
                            }
                        },
                    )
                }
                composable(Routes.PLAYLISTS) {
                    val iptvFactories by appContainer().iptvManager.factoryList.collectAsStateWithLifecycle()
                    val vm = playlistsViewModel()
                    val playlists by vm.playlists.collectAsStateWithLifecycle()
                    val status by vm.status.collectAsStateWithLifecycle()
                    TvPlaylistsScreen(
                        playlists = playlists,
                        status = status,
                        onAdd = { kind -> nav.navigate(Routes.addPlaylist(kind)) },
                        onRefresh = vm::refresh,
                        onRemove = vm::remove,
                        pluginKinds = iptvFactories
                            .filter { it.kind != XtreamSourceFactory.KIND && it.kind != M3uSourceFactory.KIND }
                            .map { it.kind to it.displayName },
                        onRename = vm::rename,
                        updating = liveSettingsViewModel().let { lv -> lv.playlistUpdateRows(lv.settings.collectAsStateWithLifecycle().value, onTv = true) },
                    )
                }
                composable(
                    route = Routes.ADD_PLAYLIST,
                    arguments = listOf(navArgument("kind") { type = NavType.StringType }),
                ) { entry ->
                    val kind = entry.arguments?.getString("kind").orEmpty()
                    val vm = addPlaylistViewModel(kind)
                    val state by vm.state.collectAsStateWithLifecycle()
                    TvAddPlaylistScreen(
                        title = "Add " + (appContainer().iptvManager.factory(kind)?.displayName ?: playlistKindLabel(kind)),
                    help = appContainer().iptvManager.factory(kind)?.setupHelp,
                        fields = vm.fields,
                        state = state,
                        onSubmit = vm::submit,
                        onDone = { nav.popBackStack() },
                    )
                }
                composable(
                    route = Routes.LIVE,
                    arguments = listOf(
                        navArgument("playlist") { type = NavType.StringType },
                        navArgument("channel") { type = NavType.StringType },
                        navArgument("group") { type = NavType.StringType; defaultValue = "" },
                        navArgument("catchup") { type = NavType.LongType; defaultValue = -1L },
                    ),
                ) { entry ->
                    val args = entry.arguments
                    val catchup = args?.getLong("catchup")?.takeIf { it >= 0 }
                    val vm = livePlayerViewModel(
                        args?.getString("playlist").orEmpty(),
                        args?.getString("channel").orEmpty(),
                        args?.getString("group")?.takeIf { it.isNotEmpty() },
                        catchup,
                    )
                    val state by vm.state.collectAsStateWithLifecycle()
                    // Live channels and catch-up programmes share the live player (seeking, catch-up list, back to live).
                    run {
                        val info by vm.info.collectAsStateWithLifecycle()
                        val channelList by vm.channelList.collectAsStateWithLifecycle()
                        val sleepAt by vm.sleepAt.collectAsStateWithLifecycle()
                        val reconnecting by vm.reconnecting.collectAsStateWithLifecycle()
                        val exit by vm.exit.collectAsStateWithLifecycle()
                        val liveSettings by appContainer().settings.live.collectAsStateWithLifecycle(tv.halko.app.data.settings.LiveSettings())
                        val playerPrefs by appContainer().settings.player.collectAsStateWithLifecycle(PlayerSettings())
                        val settingsRepo = appContainer().settings
                        val scope = androidx.compose.runtime.rememberCoroutineScope()
                        LaunchedEffect(exit) { if (exit) nav.popBackStack() }
                        tv.halko.app.player.LaunchExternalPlayer(
                            request = vm.external.collectAsStateWithLifecycle().value,
                            onResult = { vm.onExternalDone() },
                            onMissing = vm::onExternalMissing,
                        )
                        TvLivePlayerScreen(
                            onNumber = vm::jumpToNumber,
                            onLastChannel = vm::lastChannel,
                            channelList = channelList,
                            currentIndex = vm.currentIndex,
                            onOpenChannelList = vm::loadChannelList,
                            onPlayAt = vm::playAt,
                            streamInfo = vm::streamInfo,
                            aspectMode = liveSettings.aspectMode,
                            onAspect = { mode -> scope.launch { settingsRepo.updateLive { it.copy(aspectMode = mode) } } },
                            sleepAt = sleepAt,
                            onSleep = vm::setSleepTimer,
                            onRestart = vm::restartStream,
                            matchFrameRate = playerPrefs.matchFrameRate,
                            reconnecting = reconnecting,
                            state = state,
                            info = info,
                            onZap = vm::zap,
                            invertSwitching = vm::invertSwitching,
                            onPause = vm::pause,
                            onRetry = vm::start,
                            onCheckSetUp = { nav.navigate(Routes.SETUP_CHECK) },
                            live = vm,
                            onOpenGuide = {
                                // Back to the guide this channel was picked from, or open Live TV fresh.
                                if (!nav.popBackStack(TopLevel.LIVE_TV.route, inclusive = false)) nav.navigate(TopLevel.LIVE_TV.route)
                            },
                            overlayTimeoutSec = liveSettings.overlayTimeoutSec,
                        )
                    }
                }
                composable(Routes.PLAYER_SETTINGS) {
                    val vm = playerSettingsViewModel()
                    val settings by vm.settings.collectAsStateWithLifecycle()
                    val kinds = container.sourceManager.configs.collectAsStateWithLifecycle().value.map { it.factoryKind }
                    TvLiveSettingsScreen(
                        rows = vm.rows(
                            settings,
                            hasSilo = SiloSourceFactory.KIND in kinds,
                            hasSubtitleServer = kinds.any { it in tv.halko.app.player.SUBTITLE_SERVERS },
                        ) { nav.navigate(Routes.LIVE_SETTINGS) },
                        title = "Playback",
                    )
                }
                composable(
                    Routes.APPEARANCE_OPEN,
                    arguments = listOf(navArgument("open") { type = NavType.StringType; defaultValue = "" }),
                ) { entry ->
                    val vm = tv.halko.app.ui.appearanceSettingsViewModel()
                    val overlays by vm.overlays.collectAsStateWithLifecycle()
                    val home by vm.homeLayout.collectAsStateWithLifecycle()
                    val smartVm = tv.halko.app.ui.smartListsViewModel()
                    val smart by smartVm.state.collectAsStateWithLifecycle()
                    val onlineVm = tv.halko.app.ui.onlineListsViewModel()
                    val online by onlineVm.state.collectAsStateWithLifecycle()
                    val placedLibs by container.librarySections.libraries.collectAsStateWithLifecycle()
                    val sectionModes by container.libraryPlaces.sections.collectAsStateWithLifecycle(emptyMap())
                    val sideMenu = vm.sideMenuRow(placedLibs.orEmpty(), sectionModes) { section, mode ->
                        shellScope.launch { container.libraryPlaces.setSection(section, mode) }
                    }
                    TvLiveSettingsScreen(rows = vm.page(overlays, vm.themeRow(overlays), vm.homeRows(home, onTv = true) { nav.navigate(Routes.HOME_ROWS) }, listOf(smartVm.row(smart, home), onlineVm.row(online, home)), sideMenu, onTv = true) { nav.navigate(Routes.TITLE_SCORES) }, title = "Appearance",
                        initialPath = tv.halko.app.ui.home.HomeRowContext.settingsPath(entry.arguments?.getString("open").orEmpty()))
                }
                composable(Routes.LIBRARY_REVIEW) {
                    TvLibraryReview(onDone = { nav.popBackStack() })
                }
                composable(Routes.TITLE_SCORES) {
                    val vm = tv.halko.app.ui.appearanceSettingsViewModel()
                    val overlays by vm.overlays.collectAsStateWithLifecycle()
                    tv.halko.app.ui.common.ReorderScreen(
                        title = "Scores on title pages",
                        description = "Choose which review scores a title page shows and in what order. A title shows only the scores its services have.",
                        entries = vm.titleScoreEntries(overlays),
                        onToggle = vm::toggleTitleScore,
                        onMove = vm::moveTitleScore,
                        onReset = vm::resetTitleScores,
                    )
                }
                composable(
                    Routes.HOME_ROWS_PICK,
                    arguments = listOf(navArgument("pick") { type = NavType.StringType; defaultValue = "" }),
                ) { entry ->
                    val vm = tv.halko.app.ui.appearanceSettingsViewModel()
                    val home by vm.homeLayout.collectAsStateWithLifecycle()
                    val smartVm = tv.halko.app.ui.smartListsViewModel()
                    val smart by smartVm.state.collectAsStateWithLifecycle()
                    val onlineRows by vm.onlineLists.collectAsStateWithLifecycle()
                    tv.halko.app.ui.common.ReorderScreen(
                        title = "Home screen rows",
                        description = "Choose which rows Home shows and in what order. Empty rows are skipped. " +
                            "Home shows what you can play. Titles your servers don't have are in Discover.",
                        entries = vm.homeRowEntries(home, smart.lists, onlineRows),
                        onToggle = vm::toggleHomeRow,
                        onMove = vm::moveHomeRow,
                        onReset = vm::resetHomeOrder,
                        initiallyCarried = entry.arguments?.getString("pick")?.takeIf { it.isNotEmpty() },
                    )
                }
                composable(Routes.ABOUT) {
                    val vm = updatesViewModel()
                    val state by vm.state.collectAsStateWithLifecycle()
                    val settings by vm.settings.collectAsStateWithLifecycle()
                    val context = androidx.compose.ui.platform.LocalContext.current
                    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
                    val audio = remember { tv.halko.app.player.AudioOutput.summary() }
                    TvAboutScreen(
                        version = vm.updater.installedVersion,
                        audio = audio,
                        state = state,
                        settings = settings,
                        onCheck = vm::check,
                        onInstall = vm.updater::install,
                        onOpenPermission = { context.startActivity(vm.updater.permissionIntent()) },
                        onToggleBeta = vm::toggleBeta,
                        onToggleAutoCheck = vm::toggleAutoCheck,
                        onNotices = { nav.navigate(Routes.NOTICES) },
                    )
                }
                composable(Routes.NOTICES) {
                    tv.halko.app.ui.about.NoticesScreen(tv = true, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = TvSafeHorizontal, vertical = TvSafeVertical))
                }
                composable(Routes.WEB_CONFIG) {
                    val vm = webConfigViewModel()
                    val status by vm.status.collectAsStateWithLifecycle()
                    TvWebConfigScreen(status = status, onToggle = vm::toggle, onRevokeAll = vm::revokeAll)
                }
                composable(
                    route = Routes.SOURCE_FORM,
                    arguments = listOf(navArgument("kind") { type = NavType.StringType }),
                ) { entry ->
                    val kind = entry.arguments?.getString("kind").orEmpty()
                    val vm = addSourceFormViewModel(kind)
                    val state by vm.state.collectAsStateWithLifecycle()
                    val sources = appContainer().sourceManager
                    // Signing in at an address Halko already has asks first, by code or by password.
                    val again = tv.halko.app.ui.tv.rememberTvServerAgainCheck(sources)
                    val codeSignIn = remember(kind) {
                        sources.codeSignIn(kind)?.let { signIn ->
                            tv.halko.app.ui.sources.CodeSignInOffer(signIn) { address -> again(address) { nav.navigate(Routes.link(kind, address, code = true)) } }
                        }
                    }
                    TvAddPlaylistScreen(
                        title = "Add " + (appContainer().sourceManager.factoryList.value.firstOrNull { it.kind == kind }?.displayName?.let { "$it server" } ?: kind),
                        help = appContainer().sourceManager.factoryList.value.firstOrNull { it.kind == kind }?.setupHelp,
                        submitLabel = "Sign in",
                        fields = vm.fields,
                        state = state,
                        codeSignIn = codeSignIn,
                        found = tv.halko.app.ui.sources.foundServers(sources, kind),
                        onSubmit = { values -> again(values["url"]) { vm.submit(values) } },
                        onDone = { with(tv.halko.app.ui.setup.SetupNav) { nav.afterAdded(container) } },
                    )
                }
                composable(Routes.PROFILES) {
                    val vm = profilesViewModel()
                    val profiles by vm.profiles.collectAsStateWithLifecycle()
                    val active by vm.active.collectAsStateWithLifecycle()
                    val error by vm.error.collectAsStateWithLifecycle()
                    TvProfilesSettingsScreen(
                        profiles = profiles,
                        activeId = active,
                        onSwitch = { nav.navigate(Routes.CHOOSE_PROFILE) },
                        onAdd = { nav.navigate(Routes.ADD_PROFILE) },
                        error = error,
                        onRemove = { profile, pin -> vm.remove(profile, pin) },
                        onSetIcon = vm::setIcon,
                    )
                }
                composable(Routes.ADD_PROFILE) {
                    val vm = profilesViewModel()
                    val error by vm.error.collectAsStateWithLifecycle()
                    AddProfileScreen(error = error, suggested = remember { vm.suggestedIcon() }, onCreate = { name, kids, pin, icon -> vm.create(name, kids, pin, icon) { nav.popBackStack() } })
                }
                composable(Routes.CHOOSE_PROFILE) {
                    val vm = profilesViewModel()
                    val profiles by vm.profiles.collectAsStateWithLifecycle()
                    val error by vm.error.collectAsStateWithLifecycle()
                    WhoIsWatchingScreen(
                        profiles = profiles,
                        error = error,
                        onChoose = { profile, pin -> vm.choose(profile, pin) { nav.startAfresh() } },
                        onClearError = vm::clearError,
                    )
                }
                composable(
                    route = Routes.SERVER_USERS,
                    arguments = listOf(navArgument("source") { type = NavType.StringType }),
                ) { entry ->
                    val source = entry.arguments?.getString("source").orEmpty()
                    val vm = serverUsersViewModel(source)
                    val state by vm.state.collectAsStateWithLifecycle()
                    val error by vm.error.collectAsStateWithLifecycle()
                    val switching by vm.switching.collectAsStateWithLifecycle()
                    val configs by appContainer().sourceManager.configs.collectAsStateWithLifecycle()
                    ServerUsersScreen(
                        serverName = configs.firstOrNull { it.id.value == source }?.let { tv.halko.app.ui.sources.shownName(it) } ?: source,
                        state = state,
                        error = error,
                        switching = switching,
                        onSelect = { profile, pin -> vm.switchTo(profile, pin) { nav.popBackStack() } },
                    )
                }
                composable(Routes.SYNC_SETTINGS) {
                    val vm = syncSettingsViewModel()
                    val settings by vm.settings.collectAsStateWithLifecycle()
                    val syncing by vm.syncing.collectAsStateWithLifecycle()
                    val sources by vm.sources.collectAsStateWithLifecycle()
                    val signIns by vm.signIns.collectAsStateWithLifecycle()
                    val connecting by vm.connecting.collectAsStateWithLifecycle()
                    val connectError by vm.connectError.collectAsStateWithLifecycle()
                    tv.halko.app.ui.sync.SignInDialog(signIns, vm::cancelSignIn)
                    TvLiveSettingsScreen(
                        rows = vm.rows(settings, sources, signIns, connecting, connectError),
                        title = "Watch history sync",
                        header = {
                            androidx.tv.material3.Text(
                                vm.status(settings, syncing),
                                color = androidx.tv.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = androidx.compose.ui.Modifier.padding(start = 12.dp, bottom = 8.dp),
                            )
                        },
                        footer = {
                            androidx.tv.material3.Text(
                                tv.halko.app.ui.sync.SyncSettingsViewModel.CREDITS,
                                style = androidx.tv.material3.MaterialTheme.typography.bodySmall,
                                color = androidx.tv.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = androidx.compose.ui.Modifier.padding(start = 12.dp, top = 12.dp),
                            )
                        },
                    )
                }
                composable(Routes.LIVE_GROUPS) {
                    val vm = groupsViewModel()
                    val groups by vm.groups.collectAsStateWithLifecycle()
                    GroupsScreen(groups = groups, playlistName = vm::playlistName, onToggle = vm::toggle, onMove = vm::move)
                }
                composable(Routes.LIVE_SETTINGS) {
                    val vm = liveSettingsViewModel()
                    val settings by vm.settings.collectAsStateWithLifecycle()
                    // The jobs people come here for first, then the options.
                    val rows = listOf(
                        SettingRow("Channel groups", "Show, hide, reorder", section = "Channels") { nav.navigate(Routes.LIVE_GROUPS) },
                        SettingRow("Manage channels", "Rename, renumber, hide", section = "Channels") { nav.navigate(Routes.CHANNEL_MANAGER) },
                    ) + vm.rows(settings)
                    TvLiveSettingsScreen(rows = rows)
                }
                composable(Routes.CHANNEL_MANAGER) {
                    val vm = tv.halko.app.ui.channelManagerViewModel()
                    val groups by vm.groups.collectAsStateWithLifecycle(emptyList())
                    TvLiveSettingsScreen(rows = vm.groupRows(groups) { g -> nav.navigate(Routes.channelGroup(g.playlist.value, g.id)) }, title = "Manage channels")
                }
                composable(
                    route = Routes.CHANNEL_GROUP,
                    arguments = listOf(navArgument("playlist") { type = NavType.StringType }, navArgument("group") { type = NavType.StringType }),
                ) { entry ->
                    val playlist = tv.halko.app.core.model.SourceId(entry.arguments?.getString("playlist").orEmpty())
                    val group = entry.arguments?.getString("group").orEmpty()
                    val vm = tv.halko.app.ui.channelManagerViewModel()
                    val channels by remember(playlist, group) { vm.channels(playlist, group) }.collectAsStateWithLifecycle(emptyList())
                    TvLiveSettingsScreen(rows = vm.channelRows(channels) { c -> nav.navigate(Routes.channelEdit(c.playlist.value, c.id)) }, title = "Channels")
                }
                composable(
                    route = Routes.CHANNEL_EDIT,
                    arguments = listOf(navArgument("playlist") { type = NavType.StringType }, navArgument("channel") { type = NavType.StringType }),
                ) { entry ->
                    val playlist = tv.halko.app.core.model.SourceId(entry.arguments?.getString("playlist").orEmpty())
                    val id = entry.arguments?.getString("channel").orEmpty()
                    val vm = tv.halko.app.ui.channelManagerViewModel()
                    val pref by remember(playlist, id) { vm.channel(playlist, id) }.collectAsStateWithLifecycle(null)
                    pref?.let { p -> TvLiveSettingsScreen(rows = vm.editorRows(playlist, id, p), title = p.name) }
                }
                composable(Routes.SERVER_PRIORITY) {
                    val vm = sourcesViewModel()
                    val sources by vm.sources.collectAsStateWithLifecycle()
                    tv.halko.app.ui.common.ReorderScreen(
                        title = "Server priority",
                        description = "When several servers have a title, a new play takes the best version, and equal versions come from the highest priority. A title you're part-way through resumes on the server you were watching it on.",
                        entries = tv.halko.app.ui.sources.serverPriorityEntries(sources),
                        onToggle = {},
                        onMove = vm::move,
                        showToggle = false,
                    )
                }
                composable(Routes.SETUP_RUN) {
                    val session = container.setup
                    val run by session.run.collectAsStateWithLifecycle()
                    val facts by session.facts.collectAsStateWithLifecycle()
                    val profiles = container.profileManager
                    val current = run
                    if (current == null) {
                        // The pass ended (or the app was reopened here): nothing to show.
                        LaunchedEffect(Unit) { if (!nav.popBackStack()) nav.navigate(TopLevel.HOME.route) }
                    } else {
                        tv.halko.app.ui.tv.TvSetupWizard(
                            run = current,
                            facts = facts ?: tv.halko.app.data.setup.SetupFacts(),
                            session = session,
                            actions = tv.halko.app.ui.setup.SetupActions(
                                add = { kind -> nav.navigate(tv.halko.app.ui.setup.signInRoute(container, kind)) },
                                services = { nav.navigate(Routes.DISCOVER_SERVICES) },
                                tmdb = { nav.navigate(Routes.DISCOVER_SETTINGS) },
                                sync = { nav.navigate(Routes.SYNC_SETTINGS) },
                                webSetup = { nav.navigate(Routes.WEB_CONFIG) },
                                rename = { name -> shellScope.launch { profiles.rename(profiles.active.value, name) } },
                                leave = {
                                    if (current.single) {
                                        nav.popBackStack()
                                    } else if (!nav.popBackStack(TopLevel.HOME.route, inclusive = false)) {
                                        nav.navigate(TopLevel.HOME.route) { popUpTo(0) }
                                    }
                                },
                            ),
                        )
                    }
                }
                composable(Routes.SETUP_HUB) {
                    val facts by container.setup.facts.collectAsStateWithLifecycle()
                    val rows = tv.halko.app.data.setup.SetupPlan.checklist(facts ?: tv.halko.app.data.setup.SetupFacts()).map { row ->
                        tv.halko.app.ui.live.SettingRow(
                            title = row.item.title,
                            value = row.value,
                            detail = row.detail,
                            onClick = {
                                val single = tv.halko.app.data.setup.SetupPlan.single(row.item)
                                when {
                                    single != null -> with(tv.halko.app.ui.setup.SetupNav) { nav.open(container, single) }
                                    row.item == tv.halko.app.data.setup.ChecklistItem.TMDB -> nav.navigate(Routes.DISCOVER_SETTINGS)
                                    else -> nav.navigate(Routes.SYNC_SETTINGS)
                                }
                            },
                        )
                    } + tv.halko.app.ui.live.SettingRow(
                        title = "Go through every step",
                        value = "",
                        section = "",
                        onClick = { with(tv.halko.app.ui.setup.SetupNav) { nav.open(container, tv.halko.app.data.setup.SetupPlan.everyStep()) } },
                    )
                    val check = tv.halko.app.ui.live.SettingRow(
                        title = "Check my set-up",
                        value = "",
                        detail = "Test your servers, and see when playlists were updated and what this device can play",
                        section = "",
                        onClick = { nav.navigate(Routes.SETUP_CHECK) },
                    )
                    TvLiveSettingsScreen(rows = rows + check, title = "Set up Halko")
                }
                composable(Routes.SETUP_CHECK) {
                    val rows by tv.halko.app.ui.setupCheckViewModel().rows.collectAsStateWithLifecycle()
                    TvLiveSettingsScreen(rows = rows, title = "Set up Halko › Check my set-up")
                }
                composable(Routes.SOURCES) {
                    val manager = appContainer().sourceManager
                    val factories by manager.factoryList.collectAsStateWithLifecycle()
                    val pluginMediaKinds = factories
                        .filter { it.kind != PlexSourceFactory.KIND && it.kind != SiloSourceFactory.KIND }
                        .map { it.kind to "${it.displayName} server" }
                    val vm = sourcesViewModel()
                    val sources by vm.sources.collectAsStateWithLifecycle()
                    val placed by container.librarySections.libraries.collectAsStateWithLifecycle()
                    TvSourcesScreen(
                        sources = sources,
                        onAdd = { kind ->
                            nav.navigate(
                                when {
                                    manager.configFields(kind).isEmpty() -> Routes.link(kind)
                                    kind == SiloSourceFactory.KIND -> Routes.setup(kind)
                                    else -> Routes.sourceForm(kind) // other source types set up from a form
                                },
                            )
                        },
                        pluginKinds = pluginMediaKinds,
                        takesSecondAddress = vm::takesSecondAddress,
                        secondNotes = vm.secondNotes.collectAsStateWithLifecycle().value,
                        onSecondAddress = vm::setSecondAddress,
                        onPriority = { nav.navigate(Routes.SERVER_PRIORITY) },
                        onRemove = vm::remove,
                        onSwitchUser = { id -> nav.navigate(Routes.serverUsers(id.value)) },
                        onRename = vm::rename,
                        libraries = placed.orEmpty(),
                        onPlace = { key, place -> shellScope.launch { container.libraryPlaces.setPlace(key, place) } },
                        onRefresh = { container.catalog.refreshNow() },
                    )
                }
                composable(
                    route = Routes.SETUP,
                    arguments = listOf(navArgument("kind") { type = NavType.StringType }),
                ) { entry ->
                    val kind = entry.arguments?.getString("kind").orEmpty()
                    val again = tv.halko.app.ui.tv.rememberTvServerAgainCheck(appContainer().sourceManager)
                    TvSetupScreen(
                        title = "Add ${kindLabel(kind)} server",
                        fieldLabel = appContainer().sourceManager.configFields(kind).firstOrNull()?.label ?: "Server address",
                        hint = appContainer().sourceManager.configFields(kind).firstOrNull()?.hint,
                        help = appContainer().sourceManager.factoryList.value.firstOrNull { it.kind == kind }?.setupHelp,
                        onSubmit = { url -> again(url) { nav.navigate(Routes.link(kind, url)) } },
                    )
                }
                composable(
                    route = Routes.LINK,
                    arguments = listOf(
                        navArgument("kind") { type = NavType.StringType },
                        navArgument("url") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                        navArgument("code") {
                            type = NavType.BoolType
                            defaultValue = false
                        },
                    ),
                ) { entry ->
                    val kind = entry.arguments?.getString("kind").orEmpty()
                    val url = entry.arguments?.getString("url")
                    val vm = deviceLinkViewModel(kind, url?.let { mapOf("url" to it) }.orEmpty(), entry.arguments?.getBoolean("code") == true)
                    // Polling waits while the app is in the background.
                    androidx.lifecycle.compose.LifecycleStartEffect(vm) {
                        vm.setForeground(true)
                        onStopOrDispose { vm.setForeground(false) }
                    }
                    val state by vm.state.collectAsStateWithLifecycle()
                    TvLinkScreen(
                        title = "Sign in to ${kindLabel(kind)}",
                        state = state,
                        onRetry = vm::start,
                        onDone = { with(tv.halko.app.ui.setup.SetupNav) { nav.afterAdded(container) } },
                        onToggle = vm::toggle,
                        onConfirm = vm::confirm,
                    )
                }
                composable(
                    route = Routes.GROUP,
                    arguments = listOf(
                        navArgument("source") { type = NavType.StringType },
                        navArgument("kind") { type = NavType.StringType },
                        navArgument("id") { type = NavType.StringType },
                        navArgument("library") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { entry ->
                    val vm = tv.halko.app.ui.groupViewModel(Routes.groupFrom(entry.arguments))
                    val state by vm.state.collectAsStateWithLifecycle()
                    val groupScope = androidx.compose.runtime.rememberCoroutineScope()
                    TvFocusBackdropScreen {
                        TvGroupScreen(
                            vm.group,
                            state,
                            onOpenItem = { nav.navigate(Routes.item(it)) },
                            onRetry = vm::reload,
                            onShuffle = {
                                groupScope.launch { mediaActions.shuffle(vm.group)?.let { nav.navigate(Routes.play(it)) { launchSingleTop = true } } }
                            },
                        )
                    }
                }
                composable(
                    route = Routes.ITEM,
                    arguments = listOf(
                        navArgument("source") { type = NavType.StringType },
                        navArgument("id") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val vm = detailViewModel(Routes.refFrom(entry.arguments))
                    val state by vm.state.collectAsStateWithLifecycle()
                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
                    // A show being watched on another server opens there (series notes).
                    val redirect by vm.redirect.collectAsStateWithLifecycle()
                    LaunchedEffect(redirect) {
                        redirect?.let { to -> nav.navigate(Routes.item(to)) { popUpTo(Routes.ITEM) { inclusive = true } } }
                    }
                    val changes by mediaActions.changes.collectAsStateWithLifecycle()
                    // Reload only when a change happens while the page is shown; on opening, the resume load covers it.
                    var seenChanges by remember { mutableStateOf(changes) }
                    LaunchedEffect(changes) {
                        if (changes != seenChanges) {
                            seenChanges = changes
                            vm.load()
                        }
                    }
                    val playOptions by vm.playOptions.collectAsStateWithLifecycle()
                    // Watchlist state for the title page's button: checked on open and after any change.
                    val shown = (state as? tv.halko.app.ui.detail.DetailState.Loaded)?.item
                    // Theme tune: one per show, carried between the show, its seasons and episodes.
                    val themeOn = tv.halko.app.data.settings.LocalPosterOverlays.current.themeMusic
                    val themeKey = shown?.let { (it.showRef ?: it.ref).let { r -> "${r.source.value}/${r.itemId}" } }
                    androidx.compose.runtime.DisposableEffect(themeKey, themeOn) {
                        val item = shown
                        if (themeKey != null && themeOn) {
                            themeMusic.hold(themeKey) { mediaActions.themeMusic(item) }
                        }
                        onDispose { if (themeKey != null && themeOn) themeMusic.release(themeKey) }
                    }
                    var watchlist by remember(shown?.ref) { mutableStateOf<Boolean?>(null) }
                    LaunchedEffect(shown?.ref, changes) {
                        shown?.let { watchlist = runCatching { mediaActions.inWatchlist(it) }.getOrNull() }
                    }
                    var favourite by remember(shown?.ref) { mutableStateOf<Boolean?>(null) }
                    LaunchedEffect(shown?.ref, changes) {
                        shown?.let { favourite = runCatching { mediaActions.isFavourite(it) }.getOrNull() }
                    }
                    val detailScope = androidx.compose.runtime.rememberCoroutineScope()
                    // The profile's star rating, read on open; the dialog sets or clears it.
                    var rating by remember(shown?.ref) { mutableStateOf<Int?>(null) }
                    var ratingOpen by remember { mutableStateOf(false) }
                    LaunchedEffect(shown?.ref) { shown?.takeIf(mediaActions::canRate)?.let { rating = mediaActions.rating(it) } }
                    if (ratingOpen && shown != null) {
                        TvRatingDialog(
                            current = rating,
                            onSave = { value ->
                                val item = shown
                                val before = rating
                                rating = value
                                ratingOpen = false
                                detailScope.launch { runCatching { mediaActions.setRating(item, value) }.onFailure { rating = before } }
                            },
                            onDismiss = { ratingOpen = false },
                        )
                    }
                    TvDetailScreen(
                        state = state,
                        onPlay = {
                            tv.halko.app.player.PlayQueue.clear()
                            // A second press before the player is up would open a second one on top of it.
                            nav.navigate(Routes.play(vm.playTarget(it))) { launchSingleTop = true }
                        },
                        onOpenItem = { nav.navigate(Routes.item(it)) },
                        onToggleWatched = vm::toggleWatched,
                        onRetry = vm::load,
                        playOptions = playOptions,
                        onPlayOptions = vm::updatePlayOptions,
                        onPlayFromStart = vm::playFromStart,
                        onSelectSeason = vm::selectSeason,
                        onOpenPerson = { name -> nav.navigate(Routes.person(name)) },
                        rating = rating,
                        onRate = shown?.takeIf(mediaActions::canRate)?.let { { ratingOpen = true } },
                        onShuffle = shown?.takeIf { it.type == MediaType.SHOW || it.type == MediaType.SEASON }?.let { item ->
                            {
                                detailScope.launch { mediaActions.shuffle(item)?.let { nav.navigate(Routes.play(it)) { launchSingleTop = true } } }
                            }
                        },
                        onOpenGroup = { nav.navigate(Routes.group(it)) },
                        watchlist = watchlist,
                        onToggleWatchlist = {
                            val item = shown
                            val now = watchlist
                            if (item != null && now != null) {
                                watchlist = !now
                                detailScope.launch {
                                    runCatching { mediaActions.setInWatchlist(item, !now) }.onFailure { watchlist = now }
                                }
                            }
                        },
                        favourite = favourite,
                        onToggleFavourite = {
                            val item = shown
                            val now = favourite
                            if (item != null && now != null) {
                                favourite = !now
                                detailScope.launch {
                                    runCatching { mediaActions.setFavourite(item, !now) }.onFailure { favourite = now }
                                }
                            }
                        },
                        onRequest = {
                            (state as? tv.halko.app.ui.detail.DetailState.Loaded)?.item?.let { item ->
                                item.externalIds.tmdb?.let { nav.navigate(Routes.discoverTitle(item.type, it, ask = tv.halko.app.ui.discover.requestAskKey((state as tv.halko.app.ui.detail.DetailState.Loaded).requestPlaces))) }
                            }
                        },
                    )
                }
                composable(
                    route = Routes.PLAY,
                    arguments = listOf(
                        navArgument("source") { type = NavType.StringType },
                        navArgument("id") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val vm = playerViewModel(Routes.refFrom(entry.arguments))
                    val state by vm.state.collectAsStateWithLifecycle()
                    val overlay by vm.overlay.collectAsStateWithLifecycle()
                    val playNext by vm.playNext.collectAsStateWithLifecycle()
                    val nowPlaying by vm.nowPlaying.collectAsStateWithLifecycle()
                    val hasNext by vm.hasNext.collectAsStateWithLifecycle()
                    val stream by vm.stream.collectAsStateWithLifecycle()
                    val playerSettings by appContainer().settings.player.collectAsStateWithLifecycle(PlayerSettings())
                    LaunchedEffect(playNext) {
                        playNext?.let { next ->
                            nav.navigate(Routes.play(next)) { popUpTo(Routes.PLAY) { inclusive = true } }
                        }
                    }
                    PlayerScreen(
                        state = state,
                        isTelevision = true,
                        onPause = vm::pause,
                        onRetry = vm::retry,
                        onAlternative = vm::playAlternative,
                        onOther = vm::playOther,
                        onCheckSetUp = { nav.navigate(Routes.SETUP_CHECK) },
                        onExit = { nav.popBackStack() },
                        overlay = overlay,
                        nowPlaying = nowPlaying,
                        hasNext = hasNext,
                        matchFrameRate = playerSettings.matchFrameRate,
                        onSkip = vm::skip,
                        onPlayNextNow = vm::playNextNow,
                        onDismissUpNext = vm::dismissUpNext,
                        onSkipToFilm = vm::skipToFilm,
                        stream = stream,
                        onQuality = vm::setQuality,
                        media = vm,
                    )
                }
            }
        }

        val updater = appContainer().updater
        val pendingUpdate by updater.prompt.collectAsStateWithLifecycle()
        pendingUpdate?.let { update ->
            UpdatePrompt(
                update = update,
                onInstall = {
                    updater.dismissPrompt()
                    nav.navigate(Routes.ABOUT)
                    updater.install(update)
                },
                onLater = updater::dismissPrompt,
            )
        }
        val iptv = appContainer().iptvManager
        val due by iptv.dueReminder.collectAsStateWithLifecycle()
        due?.let { reminder ->
            ReminderPrompt(
                reminder = reminder,
                channelName = null,
                onWatch = {
                    iptv.resolveReminder(reminder)
                    nav.navigate(Routes.live(reminder.playlist.value, reminder.channelId))
                },
                onDismiss = { iptv.resolveReminder(reminder) },
            )
        }

        // Dim content while the rail is expanded over it.
        AnimatedVisibility(
            visible = showRail && railFocused,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f)),
            )
        }

        // The profile popup, opened from the logo at the top of the rail.
        var showProfiles by remember { mutableStateOf(false) }
        val profilesVm = profilesViewModel()
        val profileList by profilesVm.profiles.collectAsStateWithLifecycle()
        val activeProfile by profilesVm.active.collectAsStateWithLifecycle()
        val profileError by profilesVm.error.collectAsStateWithLifecycle()
        if (showProfiles) {
            tv.halko.app.ui.profiles.ProfileSwitcherDialog(
                profiles = profileList,
                activeId = activeProfile,
                error = profileError,
                onChoose = { profile, pin ->
                    profilesVm.choose(profile, pin) {
                        showProfiles = false
                        nav.startAfresh()
                    }
                },
                onAdd = {
                    showProfiles = false
                    nav.navigate(Routes.ADD_PROFILE)
                },
                onManage = {
                    showProfiles = false
                    nav.navigate(Routes.PROFILES)
                },
                onClearError = profilesVm::clearError,
                onDismiss = {
                    showProfiles = false
                    profilesVm.clearError()
                },
            )
        }

        if (current != null) {
            TvNavRail(
                items = railNav,
                selected = current,
                onSelect = { dest ->
                    railChoices++
                    val wasLive = current == TopLevel.LIVE_TV
                    nav.navigateTopLevel(dest)
                    // Live TV opens on the last channel watched, in the group it was watched in; Back shows the guide.
                    if (dest == TopLevel.LIVE_TV && !wasLive) {
                        shellScope.launch {
                            if (!container.settings.live.first().resumeLastChannel) return@launch
                            val last = withContext(Dispatchers.IO) { container.iptvManager.lastChannel() } ?: return@launch
                            if (nav.currentDestination?.route == TopLevel.LIVE_TV.route) {
                                nav.navigate(Routes.live(last.first.playlist.value, last.first.id, group = last.second))
                            }
                        }
                    }
                },
                focusRequester = railFocus,
                onFocusChanged = { railFocused = it },
                update = updateState,
                onInstallUpdate = { update ->
                    updater.dismissPrompt()
                    nav.navigate(Routes.ABOUT)
                    updater.install(update)
                },
                installedVersion = updater.installedVersion,
                profile = profileList.firstOrNull { it.id == activeProfile },
                profileCount = profileList.size,
                onProfiles = { showProfiles = true },
                onManageProfiles = { nav.navigate(Routes.PROFILES) },
                serverStatus = serverStatus,
                newNotices = newNotices,
                hasNotices = hasNotices,
                onNotifications = { nav.navigate(Routes.NOTIFICATIONS) { launchSingleTop = true } },
                seerrEnded = seerrEnded,
                onSeerrSignIn = { nav.navigate(Routes.DISCOVER_SETTINGS) { launchSingleTop = true } },
                playlistEnding = playlistEnding,
                onPlaylists = { nav.navigate(Routes.PLAYLISTS) { launchSingleTop = true } },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .padding(start = RailGap, top = RailGap, bottom = RailGap),
            )
        }
    }
}

@Composable
private fun TvLibraryRoute(
    title: String,
    scope: tv.halko.app.data.sections.LibraryScope,
    onOpenItem: (MediaRef) -> Unit,
    onOpenGroup: (tv.halko.app.core.model.MediaGroup) -> Unit,
) {
    val vm = libraryViewModel(scope)
    val state by vm.state.collectAsStateWithLifecycle()
    val watchedChange by appContainer().mediaActions.lastWatched.collectAsStateWithLifecycle()
    // A title opened from one server's own library tab is a choice of that server (series notes).
    val onOpenItem: (MediaRef) -> Unit = { ref ->
        if (state.tabs.getOrNull(state.selected)?.library != null) tv.halko.app.data.series.ChosenServer.mark(ref)
        onOpenItem(ref)
    }
    LaunchedEffect(watchedChange) { watchedChange?.let { vm.applyWatched(it.ref, it.watched) } }
    TvFocusBackdropScreen { TvLibraryScreen(
        title = title,
        state = state,
        onSelectTab = vm::select,
        onRetry = vm::retry,
        onLoadMore = vm::loadMore,
        onOpenItem = onOpenItem,
        onSort = vm::setSort,
        onShowing = vm::showing,
        filters = LibraryFilterActions(onApply = vm::applyFilters, onClear = vm::clearFilters),
        sections = LibrarySectionActions(
            onSelect = vm::selectSection,
            onOpenGroup = onOpenGroup,
            onOpenCategory = vm::openCategory,
        ),
    ) }
}

/** A moment on Home before "Your libraries" opens, so it doesn't jump in while Home is still drawing. */
private const val REVIEW_DELAY_MS = 1_500L
private const val LARGE_LIBRARIES_REVIEW = "large-libraries"

/** "Your libraries": each new library with the place Halko suggests; leaving the page accepts them. */
@Composable
private fun TvLibraryReview(onDone: () -> Unit) {
    val container = appContainer()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val libs by container.librarySections.libraries.collectAsStateWithLifecycle()
    val seen by remember { container.libraryPlaces.seen.map<Set<String>, Set<String>?> { it } }.collectAsStateWithLifecycle(null)
    // The libraries this review is about, fixed when it opens so they don't vanish as they're accepted.
    var shownKeys by remember { mutableStateOf<List<String>?>(null) }
    val load = tv.halko.app.ui.common.largeLibraries()
    // Fixed as the page opens, like the list itself.
    var warning by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(libs, seen) {
        val all = libs ?: return@LaunchedEffect
        val reviewed = seen ?: return@LaunchedEffect
        if (shownKeys != null) return@LaunchedEffect
        // The size count settles a few seconds after a sync; the libraries don't wait for it, or leaving early
        // would leave them unreviewed and the page would open again.
        val size = load
        // Light mode is known at once; it doesn't wait for the count.
        val light = container.heapSafety.light()
        if (light) warning = if (container.heapSafety.paused()) tv.halko.app.data.catalog.LibraryLoad.PAUSED_WARNING else tv.halko.app.data.catalog.LibraryLoad.LIGHT_WARNING
        else if (size?.large == true) warning = tv.halko.app.data.catalog.LibraryLoad.warning(size.titles, television = true)
        // Told about large libraries: every library is there to choose from.
        shownKeys = (if (light || size?.due == true) all else tv.halko.app.data.sections.PlaceChoices.unseen(all, reviewed)).map { it.key }
        if (size?.due == true) size.told()
    }
    // The count arrived after the page opened: note the warning and that they were told.
    LaunchedEffect(load?.due, load?.large) {
        val size = load ?: return@LaunchedEffect
        if (shownKeys == null) return@LaunchedEffect
        if (size.large && warning == null) warning = tv.halko.app.data.catalog.LibraryLoad.warning(size.titles, television = true, light = size.light)
        if (size.due) size.told()
    }
    val shown = libs.orEmpty().filter { it.key in shownKeys.orEmpty() }
    // However the page is left (Use these, or Back), what's shown counts as reviewed.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { shownKeys?.let { keys -> container.appScope.launch { container.libraryPlaces.markSeen(keys) } } }
    }
    val names = container.sourceManager.configs.collectAsStateWithLifecycle().value.associate { it.id to tv.halko.app.ui.sources.shownName(it) }
    val tryAgain = if (!container.heapSafety.light()) emptyList() else {
        listOfNotNull(
            if (container.heapSafety.paused()) {
                tv.halko.app.ui.live.SettingRow("Rebuild", "", detail = "Clear Halko's copy of your libraries and read them again. It can take a while.", back = false) { container.rebuildLibraryCopy(); onDone() }
            } else {
                null
            },
            tv.halko.app.ui.live.SettingRow("Try again", "", detail = "Build the Home rows from your libraries again", back = false) { container.tryAgainAfterLightMode(); onDone() },
        )
    }
    val rows = listOf(tv.halko.app.ui.live.SettingRow("Use these places", "", detail = "You can change them later in Settings › Media servers", back = false) { onDone() }) + tryAgain +
        shown.map { lib ->
            tv.halko.app.ui.live.SettingRow(
                lib.library.title + (names[lib.library.ref.source]?.let { " · $it" } ?: ""),
                tv.halko.app.data.sections.PlaceChoices.label(lib),
                key = lib.key,
                detail = tv.halko.app.data.sections.PlaceChoices.detail(lib),
            ) { scope.launch { container.libraryPlaces.setPlace(lib.key, tv.halko.app.data.sections.PlaceChoices.next(lib.chosen)) } }
        }
    TvLiveSettingsScreen(
        rows = rows,
        title = "Your libraries",
        header = { TvPageNote(warning ?: "Halko has placed your libraries in the side menu. Check them, then choose Use these places.") },
        footer = { TvPageNote(tv.halko.app.data.sections.PlaceChoices.NOTE) },
    )
}

/** How long, in steps, the shell keeps moving focus from the rail into a chosen screen that's still loading. */
private const val RAIL_EXIT_TRIES = 20
private const val RAIL_EXIT_STEP_MS = 100L

/**
 * A page of the side menu. Back from its content goes to the menu: the handler sits inside the page because the
 * navigation host, which would pop to Home, comes after the shell and so is asked before it. It is the page's first, so
 * anything the page itself does with Back still comes before it.
 */
private fun androidx.navigation.NavGraphBuilder.menuPage(
    route: String,
    railFocused: androidx.compose.runtime.State<Boolean>,
    focusRail: () -> Unit,
    content: @Composable (androidx.navigation.NavBackStackEntry) -> Unit,
) = composable(route) { entry ->
    BackHandler(enabled = !railFocused.value && pageInFront(), onBack = focusRail)
    content(entry)
}
