// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import tv.halko.app.ui.common.LocalBottomBarInset
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.data.update.updatePending
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import tv.halko.app.ui.detailViewModel
import tv.halko.app.ui.appContainer
import tv.halko.app.ui.deviceLinkViewModel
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
import tv.halko.app.ui.discover.MobileDiscoverScreen
import tv.halko.app.ui.discover.MobileDiscoverDetailScreen
import tv.halko.app.core.model.MediaType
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
import tv.halko.app.ui.navigation.MobileNav
import tv.halko.app.ui.navigation.Routes
import tv.halko.app.ui.navigation.TopLevel
import tv.halko.app.ui.navigation.navigateTopLevel
import tv.halko.app.ui.navigation.startAfresh

/** Phone layout: bottom navigation, hidden on detail screens. */
@Composable
fun MobileShell(deepLink: android.net.Uri? = null, onDeepLinkHandled: () -> Unit = {}) {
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
    val current = MobileNav.firstOrNull { it.route == entry?.destination?.route }
    val hasPlaylists by appContainer().iptvManager.hasPlaylists.collectAsStateWithLifecycle()
    val updateState by appContainer().updater.state.collectAsStateWithLifecycle()
    val updatePending = updateState.updatePending
    val noticeData = appContainer().notices.data
    val newNotices by androidx.compose.runtime.remember(noticeData) { noticeData.map { it.newCount } }.collectAsStateWithLifecycle(initialValue = 0)
    val hasNotices by androidx.compose.runtime.remember(noticeData) { noticeData.map { it.items.isNotEmpty() } }.collectAsStateWithLifecycle(initialValue = false)
    val seerrEnded by appContainer().discover.seerrSignInEnded.collectAsStateWithLifecycle(initialValue = false)
    val playlistEnding = tv.halko.app.ui.live.rememberPlaylistEnding(appContainer().iptvManager)?.words(System.currentTimeMillis())
    // Services needs a TMDB key and at least one chosen service, as on the TV's side menu.
    val discoverSetup by appContainer().discover.settings.collectAsStateWithLifecycle()
    val savedServices by appContainer().discover.savedServices.collectAsStateWithLifecycle()
    val servicesShown = tv.halko.app.ui.discover.servicesInMenu(discoverSetup.configured, savedServices)
    val savedBar by appContainer().phoneBar.collectAsStateWithLifecycle()
    val phoneBar = savedBar ?: tv.halko.app.data.settings.PhoneBar()
    // The logo on Home carries the active profile's icon when there's more than one profile.
    val profiles by appContainer().profileManager.profiles.collectAsStateWithLifecycle()
    val activeProfile by appContainer().profileManager.active.collectAsStateWithLifecycle()
    val badgeProfile = if (profiles.size > 1) profiles.firstOrNull { it.id == activeProfile } else null

    val load = tv.halko.app.ui.common.largeLibraries()
    if (load?.due == true && current == TopLevel.HOME) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = load.told,
            title = { androidx.compose.material3.Text(tv.halko.app.data.catalog.LibraryLoad.TITLE) },
            text = { androidx.compose.material3.Text(tv.halko.app.data.catalog.LibraryLoad.warning(load.titles, television = false, light = load.light, paused = load.paused)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { load.told(); nav.navigate(Routes.LIBRARIES) }) {
                    androidx.compose.material3.Text("Choose libraries")
                }
            },
            dismissButton = {
                if (load.paused) {
                    androidx.compose.foundation.layout.Row {
                        androidx.compose.material3.TextButton(onClick = load.tryAgain) { androidx.compose.material3.Text("Try again") }
                        androidx.compose.material3.TextButton(onClick = load.rebuild) { androidx.compose.material3.Text("Rebuild") }
                    }
                } else if (load.light) {
                    androidx.compose.material3.TextButton(onClick = load.tryAgain) { androidx.compose.material3.Text("Try again") }
                } else {
                    androidx.compose.material3.TextButton(onClick = load.told) { androidx.compose.material3.Text("Not now") }
                }
            },
        )
    }

    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val appearanceVm = tv.halko.app.ui.appearanceSettingsViewModel()
    val shellScope = androidx.compose.runtime.rememberCoroutineScope()
    val container = appContainer()
    tv.halko.app.ui.setup.FirstRunSetup(container) { nav.navigate(Routes.SETUP_RUN) { launchSingleTop = true } }
    // Settings left the bar for the logo on Home: say so once to someone who knew "More".
    val settingsMoveDue by container.setup.settingsMoveDue.collectAsStateWithLifecycle()
    val setupDone by container.setup.done.collectAsStateWithLifecycle()
    LaunchedEffect(settingsMoveDue, setupDone, current) {
        if (settingsMoveDue == true && setupDone == true && current == TopLevel.HOME) {
            container.setup.settingsMoveTold()
            snackbar.showSnackbar("Settings moved: tap the logo at the top.", duration = androidx.compose.material3.SnackbarDuration.Long)
        }
    }
    // A watchlist title came out or reached a server and no notification told of it: a snackbar on a main page, once.
    val outNote by container.watchlistNotes.note.collectAsStateWithLifecycle()
    LaunchedEffect(outNote, current != null) {
        val note = outNote ?: return@LaunchedEffect
        if (current == null) return@LaunchedEffect
        container.watchlistNotes.shown(note)
        shellScope.launch {
            val result = snackbar.showSnackbar(note.text, actionLabel = "Open", duration = androidx.compose.material3.SnackbarDuration.Long)
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                val one = note.titles.singleOrNull()
                val tmdb = one?.tmdb
                val opens = note.opens
                nav.navigate(
                    when {
                        opens != null -> Routes.item(opens)
                        one != null && tmdb != null -> Routes.discoverTitle(one.type, tmdb)
                        else -> Routes.WATCHLIST
                    },
                )
            }
        }
    }
    Scaffold(
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
        bottomBar = {
            if (current != null) {
                // The bar floats: rounded on every side, with a gap to the screen's edges and the system bar.
                val shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
                androidx.compose.material3.Surface(
                    modifier = Modifier
                        // Sit low: the gesture bar's own height less a little, never closer than 6 dp to the edge.
                        .padding(
                            start = 12.dp,
                            end = 12.dp,
                            top = 4.dp,
                            bottom = (with(androidx.compose.ui.platform.LocalDensity.current) {
                                androidx.compose.foundation.layout.WindowInsets.Companion.navigationBars.getBottom(this).toDp()
                            } - 14.dp).coerceAtLeast(6.dp),
                        ),
                    shape = shape,
                    color = tv.halko.app.ui.theme.LocalHalkoPalette.current.Menu,
                    border = androidx.compose.foundation.BorderStroke(1.dp, HalkoColors.Border),
                    shadowElevation = 6.dp,
                ) {
                NavigationBar(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
                ) {
                    tv.halko.app.ui.navigation.mobileNavItems(hasPlaylists, servicesShown, current, phoneBar)
                        // Empty until it is read, so an arranged bar never shows the usual order for a moment.
                        .takeIf { savedBar != null }.orEmpty().forEach { item ->
                        NavigationBarItem(
                            selected = item == current,
                            onClick = { nav.navigateTopLevel(item) },
                            icon = { Icon(item.icon, contentDescription = null) },
                            // The bar's labels stop growing at 130 %: wider and a word breaks across two lines ("Disco/ver").
                            label = {
                                val density = androidx.compose.ui.platform.LocalDensity.current
                                androidx.compose.runtime.CompositionLocalProvider(
                                    androidx.compose.ui.platform.LocalDensity provides
                                        androidx.compose.ui.unit.Density(density.density, density.fontScale.coerceAtMost(1.3f)),
                                ) { Text(item.label, maxLines = 1, softWrap = false) }
                            },
                        )
                    }
                }
                }
            }
        },
    ) { padding ->
        // Press and hold on a title (or its page's ⋮): the same title menu as the TV's, as a sheet.
        val mediaMenu = remember { tv.halko.app.ui.tv.MediaMenuController() }
        val menuContext = androidx.compose.ui.platform.LocalContext.current
        val menuConfigs by container.sourceManager.configs.collectAsStateWithLifecycle()
        androidx.compose.runtime.CompositionLocalProvider(
            LocalBottomBarInset provides padding.calculateBottomPadding(),
            tv.halko.app.ui.tv.LocalMediaMenu provides mediaMenu,
        ) {
        tv.halko.app.ui.mobile.MobileMediaMenuHost(
            controller = mediaMenu,
            actions = container.mediaActions,
            handlers = tv.halko.app.ui.common.MediaMenuHandlers(
                onOpenItem = { nav.navigate(Routes.item(it)) },
                // No queue left over from a shuffle, and a second quick press doesn't open a second player.
                onPlay = { ref ->
                    tv.halko.app.player.PlayQueue.clear()
                    nav.navigate(Routes.play(ref)) { launchSingleTop = true }
                },
                copiesOf = { container.catalog.copiesOf(it) },
                servicesOf = { item ->
                    val offers = item.externalIds.tmdb?.let { container.discover.offers(item.type, it) }.orEmpty()
                    tv.halko.app.data.discover.WatchOn.forMenu(
                        tv.halko.app.data.discover.WatchOn.options(
                            offers,
                            tv = false,
                            installed = { tv.halko.app.data.discover.ServiceApps.isInstalled(menuContext, it, tv = false) },
                            hideMissing = container.discover.hideMissingApps.value,
                        ),
                    )
                },
                onWatchOn = { tv.halko.app.ui.common.openService(menuContext, it) },
            ),
            serverName = { id -> menuConfigs.firstOrNull { it.id == id }?.let { tv.halko.app.ui.sources.shownName(it) } ?: id.value },
            serverKind = { id -> menuConfigs.firstOrNull { it.id == id }?.factoryKind },
        )
        NavHost(
            navController = nav,
            startDestination = TopLevel.HOME.route,
            // Quick fades rather than the default 700 ms crossfade, so moving between screens feels immediate.
            enterTransition = { tv.halko.app.ui.common.ScreenEnter },
            exitTransition = { tv.halko.app.ui.common.ScreenExit },
            popEnterTransition = { tv.halko.app.ui.common.ScreenEnter },
            popExitTransition = { tv.halko.app.ui.common.ScreenExit },
            // The bar floats over the content, so only the top is reserved; lists add the bar's height at their end.
            modifier = Modifier.padding(top = padding.calculateTopPadding()),
        ) {
            composable(TopLevel.HOME.route) {
                val vm = homeViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
                MobileHomeScreen(
                    onSearch = { nav.navigate(TopLevel.SEARCH.route) { launchSingleTop = true } },
                    onOpenSettings = { nav.navigate(TopLevel.MORE.route) { launchSingleTop = true } },
                    onSwitchProfile = if (profiles.size > 1) ({ nav.navigate(Routes.CHOOSE_PROFILE) }) else null,
                    profile = badgeProfile,
                    updatePending = updatePending,
                    newNotices = newNotices,
                    seerrEnded = seerrEnded,
                    playlistEnding = playlistEnding,
                    state = state,
                    onOpenItem = { nav.navigate(Routes.item(it)) },
                    onAddSource = { with(tv.halko.app.ui.setup.SetupNav) { nav.open(container, tv.halko.app.data.setup.SetupPlan.everyStep()) } },
                    onPlay = { nav.navigate(Routes.play(it)) { launchSingleTop = true } },
                    onOpenChannel = { nav.navigate(Routes.live(it.playlist.value, it.id)) },
                    onOpenGroup = { nav.navigate(Routes.group(it)) },
                    onOpenEnd = { end -> if (end == tv.halko.app.data.HomeRow.End.WATCHLIST) nav.navigate(Routes.WATCHLIST) else nav.navigateTopLevel(TopLevel.DISCOVER) },
                    onRowAction = { row, action ->
                        when (action) {
                            tv.halko.app.ui.home.RowAction.HIDE -> {
                                appearanceVm.hideHomeRow(row.key)
                                shellScope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    val result = snackbar.showSnackbar("Row hidden", actionLabel = "Undo", duration = androidx.compose.material3.SnackbarDuration.Long)
                                    if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) appearanceVm.showHomeRow(row.key)
                                }
                            }
                            tv.halko.app.ui.home.RowAction.MOVE -> nav.navigate(Routes.homeRows(row.key))
                            tv.halko.app.ui.home.RowAction.EDIT_LIST -> nav.navigate(Routes.appearanceOpening(row.key))
                        }
                    },
                )
            }
            composable(TopLevel.DISCOVER.route) {
                // Each service's rows live on the Services page, as on the TV.
                val vm = discoverViewModel(withServices = false)
                val state by vm.state.collectAsStateWithLifecycle()
                val forYou by vm.forYouRows.collectAsStateWithLifecycle()
                MobileDiscoverScreen(
                    state = state,
                    onOpen = { title -> nav.navigate(Routes.discoverTitle(title.type, title.tmdbId)) },
                    onConfigure = { nav.navigate(Routes.DISCOVER_SETTINGS) },
                    onRetry = vm::reload,
                    onOpenItem = { nav.navigate(Routes.item(it)) },
                    forYou = forYou,
                    onSearch = { nav.navigate(TopLevel.SEARCH.route) { launchSingleTop = true } },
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
                MobileDiscoverDetailScreen(
                    state = state,
                    message = message,
                    canRequest = vm.canRequest,
                    onPlay = { ref -> nav.navigate(Routes.play(ref)) { launchSingleTop = true } },
                    onWatchlist = vm::toggleWatchlist,
                    onRequest = vm::request,
                    onOpenLocal = { ref -> nav.navigate(Routes.item(ref)) },
                    onOpenTitle = { t -> nav.navigate(Routes.discoverTitle(t.type, t.tmdbId)) },
                    onBack = { nav.popBackStack() },
                    onOpenPerson = { p -> nav.navigate(Routes.person(p.name, p.personId)) },
                )
                val seerrSignIn by vm.seerrSignIn.collectAsStateWithLifecycle()
                val signingIn by vm.signingIn.collectAsStateWithLifecycle()
                seerrSignIn?.let { prompt ->
                    tv.halko.app.ui.discover.SeerrSignInDialog(prompt, signingIn, onSignIn = vm::signInToSeerr, onDismiss = vm::dismissSeerrSignIn)
                }
                vm.choosing.collectAsStateWithLifecycle().value?.let { states ->
                    tv.halko.app.ui.discover.MobileRequestChoice(states, onPick = vm::requestOn, onDismiss = vm::dismissChoosing)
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
                tv.halko.app.ui.discover.MobilePersonScreen(
                    state = state,
                    onOpenLocal = { ref -> nav.navigate(Routes.item(ref)) },
                    onOpenTitle = { t -> nav.navigate(Routes.discoverTitle(t.type, t.tmdbId)) },
                    onBack = { nav.popBackStack() },
                    onSort = vm::sortBy,
                )
            }
            composable(Routes.COUNTRY_SETTINGS) {
                val vm = tv.halko.app.ui.countrySettingsViewModel()
                val code by vm.code.collectAsStateWithLifecycle()
                MobileLiveSettingsScreen(rows = androidx.compose.runtime.remember(code) { vm.rows(code) }, onBack = { nav.popBackStack() }, title = "Country", searchable = true)
            }
            composable(Routes.DISCOVER_SETTINGS) {
                val vm = discoverSettingsViewModel()
                val settings by vm.settings.collectAsStateWithLifecycle()
                val status by vm.status.collectAsStateWithLifecycle()
                val saving by vm.saving.collectAsStateWithLifecycle()
                val hideMissing by vm.hideMissingApps.collectAsStateWithLifecycle()
                androidx.compose.material3.Scaffold(
                    contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
                    topBar = { BackTopBar("Discover & requests") { nav.popBackStack() } },
                ) { inner -> androidx.compose.foundation.layout.Box(Modifier.padding(inner)) {
                DiscoverSettingsScreen(
                    current = settings,
                    status = status,
                    saving = saving,
                    onSave = vm::save,
                    onCountry = { nav.navigate(Routes.COUNTRY_SETTINGS) },
                    onServices = { nav.navigate(Routes.DISCOVER_SERVICES) },
                    onServiceUses = { nav.navigate(Routes.SERVICE_USES) },
                    hideMissingApps = hideMissing,
                    onToggleHideMissingApps = vm::toggleHideMissingApps,
                    watchlistOptions = vm.watchlistOptions.collectAsStateWithLifecycle().value,
                    onToggleLeaveWhenWatched = vm::toggleLeaveWhenWatched,
                    onNotifyOnPhone = vm::setNotifyOnPhone,
                    seerrs = vm.seerrs.collectAsStateWithLifecycle().value,
                    onAddSeerr = vm::addSeerr,
                    onTieSeerr = vm::tieSeerr,
                    onRemoveSeerr = vm::removeSeerr,
                    onSignOutOfSeerr = vm::signOutOfSeerr,
                    seerrError = vm.seerrError.collectAsStateWithLifecycle().value,
                    onSignInToSeerr = vm::startSeerrSignIn,
                )
                } }
                vm.seerrSignIn.collectAsStateWithLifecycle().value?.let { prompt ->
                    tv.halko.app.ui.discover.SeerrSignInDialog(prompt, vm.signingIn.collectAsStateWithLifecycle().value, onSignIn = vm::signInToSeerr, onDismiss = vm::dismissSeerrSignIn)
                }
            }
            composable(Routes.SERVICE_USES) {
                val vm = discoverSettingsViewModel()
                val uses by vm.serviceUses.collectAsStateWithLifecycle()
                val mine by vm.myServices.collectAsStateWithLifecycle()
                MobileLiveSettingsScreen(rows = vm.serviceUseRows(uses, mine), title = "Where services show", onBack = { nav.popBackStack() })
            }
            composable(Routes.DISCOVER_SERVICES) {
                val vm = tv.halko.app.ui.discoverServicesViewModel()
                val choices by vm.choices.collectAsStateWithLifecycle()
                tv.halko.app.ui.common.ReorderScreen(
                    title = "Streaming services",
                    description = tv.halko.app.ui.discover.MANAGE_SERVICES_NOTE,
                    entries = vm.entries(choices),
                    onToggle = vm::toggle,
                    onOrder = vm::order,
                    onBack = { nav.popBackStack() },
                )
            }
            composable(TopLevel.LIVE_TV.route) {
                val vm = liveTvViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
                MobileLiveTvScreen(
                    state = state,
                    onSelectGroup = vm::select,
                    onPlay = { channel -> nav.navigate(Routes.live(channel.playlist.value, channel.id, group = state.selected.key)) },
                    onToggleFavourite = vm::toggleFavourite,
                    onAddPlaylist = { nav.navigate(Routes.PLAYLISTS) },
                    onChannelGroups = { nav.navigate(Routes.LIVE_GROUPS) },
                    onManageChannels = { nav.navigate(Routes.CHANNEL_MANAGER) },
                    onToggleReminder = vm::toggleReminder,
                )
            }
            composable(TopLevel.LIBRARY.route) {
                MobileLibraryScreen(
                    onOpenItem = { nav.navigate(Routes.item(it)) },
                    onOpenGroup = { nav.navigate(Routes.group(it)) },
                    offBar = tv.halko.app.ui.navigation.offMobileNav(hasPlaylists, servicesShown, phoneBar),
                    // As if from the bar, which shows it while it is open: Back goes Home, as from any of the bar's places.
                    onOpenPlace = { nav.navigateTopLevel(it) },
                )
            }
            composable(TopLevel.SEARCH.route) {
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
                androidx.compose.material3.Scaffold(
                    contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
                    topBar = { BackTopBar("Search") { nav.popBackStack() } },
                ) { inner ->
                    androidx.compose.foundation.layout.Box(Modifier.padding(inner)) {
                        SearchScreen(
                            results = results,
                            isTelevision = false,
                            onQuery = vm::onQuery,
                            onOpenItem = { nav.navigate(Routes.item(it)) },
                            onPlayChannel = { channel -> nav.navigate(Routes.live(channel.playlist.value, channel.id)) },
                            onOpenDiscover = { title -> nav.navigate(Routes.discoverTitle(title.type, title.tmdbId)) },
                        )
                    }
                }
            }
            composable(TopLevel.SERVICES.route) {
                val vm = tv.halko.app.ui.servicesViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val rows by vm.rows.collectAsStateWithLifecycle()
                val owned by vm.owned.collectAsStateWithLifecycle()
                val filter by vm.filter.collectAsStateWithLifecycle()
                MobileServicesScreen(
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
                    onOrderServices = vm::orderServices,
                )
            }
            composable(Routes.NOTIFICATIONS) {
                val notices = container.notices
                val data by notices.data.collectAsStateWithLifecycle(initialValue = null)
                val before = tv.halko.app.ui.common.rememberNoticesOpening(notices, container.appScope)
                val configs by container.sourceManager.configs.collectAsStateWithLifecycle()
                val d = data
                if (d != null && before != null) {
                    MobileNotificationsScreen(
                        items = d.rows,
                        seerrEnded = seerrEnded,
                        onSeerrSignIn = { nav.navigate(Routes.DISCOVER_SETTINGS) },
                        openedBefore = before,
                        update = (updateState as? tv.halko.app.data.update.UpdateState.Available)?.update
                            ?: (updateState as? tv.halko.app.data.update.UpdateState.NeedsPermission)?.update,
                        servers = configs.associateBy { it.id.value },
                        now = androidx.compose.runtime.remember { System.currentTimeMillis() },
                        onBack = { nav.popBackStack() },
                        onOpen = { n ->
                            notices.markRead(n.items)
                            when (val to = n.notice.opens) {
                                is tv.halko.app.core.model.NoticeTarget.Item -> nav.navigate(Routes.item(to.ref))
                                is tv.halko.app.core.model.NoticeTarget.Title -> nav.navigate(Routes.discoverTitle(to.mediaType, to.tmdbId))
                                null -> Unit
                            }
                        },
                        onInstallUpdate = { nav.navigate(Routes.ABOUT) },
                        onMarkRead = notices::markRead,
                        onRemove = { notices.remove(it.items) },
                    )
                }
            }
            composable(Routes.WATCHLIST) {
                val vm = tv.halko.app.ui.watchlistViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                tv.halko.app.ui.discover.MobileWatchlistScreen(
                    state = state,
                    onOpenLocal = { nav.navigate(Routes.item(it)) },
                    onOpenTitle = { title -> nav.navigate(Routes.discoverTitle(title.type, title.tmdbId)) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(
                route = Routes.DISCOVER_SERVICE,
                arguments = listOf(androidx.navigation.navArgument("id") { type = androidx.navigation.NavType.IntType }),
            ) { entry ->
                val vm = tv.halko.app.ui.discoverServiceViewModel(entry.arguments?.getInt("id") ?: 0)
                val state by vm.state.collectAsStateWithLifecycle()
                val service by vm.service.collectAsStateWithLifecycle()
                val chosen by vm.chosen.collectAsStateWithLifecycle()
                MobileServiceScreen(
                    service = service,
                    state = state,
                    onOpen = { title -> nav.navigate(Routes.discoverTitle(title.type, title.tmdbId)) },
                    onRetry = { vm.reload() },
                    onBack = { nav.popBackStack() },
                    chosen = chosen,
                    onToggleChosen = vm::toggleChosen,
                )
            }
            composable(TopLevel.MORE.route) {
                MobileSettingsScreen(
                    onBack = { nav.popBackStack() },
                    updatePending = updatePending,
                    onNotifications = ({ nav.navigate(Routes.NOTIFICATIONS) { launchSingleTop = true } }).takeIf { hasNotices || seerrEnded },
                    newNotices = newNotices,
                    seerrEnded = seerrEnded,
                    playlistEnding = playlistEnding,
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
                MobilePlaylistsScreen(
                    playlists = playlists,
                    status = status,
                    onAdd = { kind -> nav.navigate(Routes.addPlaylist(kind)) },
                    onRefresh = vm::refresh,
                    onRemove = vm::remove,
                    pluginKinds = iptvFactories
                        .filter { it.kind != XtreamSourceFactory.KIND && it.kind != M3uSourceFactory.KIND }
                        .map { it.kind to it.displayName },
                    onBack = { nav.popBackStack() },
                    onRename = vm::rename,
                    updating = liveSettingsViewModel().let { lv -> lv.playlistUpdateRows(lv.settings.collectAsStateWithLifecycle().value, onTv = false) },
                )
            }
            composable(
                route = Routes.ADD_PLAYLIST,
                arguments = listOf(navArgument("kind") { type = NavType.StringType }),
            ) { entry ->
                val kind = entry.arguments?.getString("kind").orEmpty()
                val vm = addPlaylistViewModel(kind)
                val state by vm.state.collectAsStateWithLifecycle()
                MobileAddPlaylistScreen(
                    title = "Add " + (appContainer().iptvManager.factory(kind)?.displayName ?: playlistKindLabel(kind)),
                help = appContainer().iptvManager.factory(kind)?.setupHelp,
                    fields = vm.fields,
                    state = state,
                    onSubmit = vm::submit,
                    onDone = { nav.popBackStack() },
                    onBack = { nav.popBackStack() },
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
                val exit by vm.exit.collectAsStateWithLifecycle()
                LaunchedEffect(exit) { if (exit) nav.popBackStack() }
                tv.halko.app.player.LaunchExternalPlayer(
                    request = vm.external.collectAsStateWithLifecycle().value,
                    onResult = { vm.onExternalDone() },
                    onMissing = vm::onExternalMissing,
                )
                LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onForeground() }
                PlayerScreen(
                    state = state,
                    isTelevision = false,
                    onPause = vm::pause,
                    onRetry = vm::start,
                    onCheckSetUp = { nav.navigate(Routes.SETUP_CHECK) },
                    onExit = { nav.popBackStack() },
                    onRestart = vm::restartStream,
                )
            }
            composable(Routes.PLAYER_SETTINGS) {
                val vm = playerSettingsViewModel()
                val settings by vm.settings.collectAsStateWithLifecycle()
                val kinds = container.sourceManager.configs.collectAsStateWithLifecycle().value.map { it.factoryKind }
                MobileLiveSettingsScreen(
                    rows = vm.rows(
                        settings,
                        hasSilo = SiloSourceFactory.KIND in kinds,
                        hasSubtitleServer = kinds.any { it in tv.halko.app.player.SUBTITLE_SERVERS },
                    ) { nav.navigate(Routes.LIVE_SETTINGS) },
                    onBack = { nav.popBackStack() },
                    title = "Playback",
                )
            }
            composable(
                Routes.APPEARANCE_OPEN,
                arguments = listOf(androidx.navigation.navArgument("open") { type = androidx.navigation.NavType.StringType; defaultValue = "" }),
            ) { entry ->
                val vm = tv.halko.app.ui.appearanceSettingsViewModel()
                val overlays by vm.overlays.collectAsStateWithLifecycle()
                val home by vm.homeLayout.collectAsStateWithLifecycle()
                val smartVm = tv.halko.app.ui.smartListsViewModel()
                val smart by smartVm.state.collectAsStateWithLifecycle()
                val onlineVm = tv.halko.app.ui.onlineListsViewModel()
                val online by onlineVm.state.collectAsStateWithLifecycle()
                MobileLiveSettingsScreen(
                    rows = vm.page(overlays, vm.themeRow(overlays), vm.homeRows(home) { nav.navigate(Routes.HOME_ROWS) }, listOf(smartVm.row(smart, home), onlineVm.row(online, home)), sideMenu = vm.phoneBarRow(tv.halko.app.ui.navigation.mobileNavItems(hasPlaylists, servicesShown, bar = phoneBar)) { nav.navigate(Routes.PHONE_BAR) }, onTv = false) { nav.navigate(Routes.TITLE_SCORES) },
                    onBack = { nav.popBackStack() },
                    title = "Appearance",
                    initialPath = tv.halko.app.ui.home.HomeRowContext.settingsPath(entry.arguments?.getString("open").orEmpty()),
                )
            }
            composable(Routes.PHONE_BAR) {
                val vm = tv.halko.app.ui.appearanceSettingsViewModel()
                tv.halko.app.ui.common.ReorderScreen(
                    title = "Menu bar",
                    description = "Choose what the bar at the bottom shows and in what order. Home is always first. Anything you take off is at the top of Library.",
                    entries = vm.phoneBarEntries(phoneBar, hasPlaylists, servicesShown),
                    onToggle = vm::togglePhoneBar,
                    onOrder = vm::orderPhoneBar,
                    onReset = vm::resetPhoneBar,
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.TITLE_SCORES) {
                val vm = tv.halko.app.ui.appearanceSettingsViewModel()
                val overlays by vm.overlays.collectAsStateWithLifecycle()
                tv.halko.app.ui.common.ReorderScreen(
                    title = "Scores on title pages",
                    description = "Choose which review scores a title page shows and in what order. A title shows only the scores its services have.",
                    entries = vm.titleScoreEntries(overlays),
                    onToggle = vm::toggleTitleScore,
                    onOrder = vm::orderTitleScores,
                    onReset = vm::resetTitleScores,
                    onBack = { nav.popBackStack() },
                )
            }
            composable(
                Routes.HOME_ROWS_PICK,
                arguments = listOf(androidx.navigation.navArgument("pick") { type = androidx.navigation.NavType.StringType; defaultValue = "" }),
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
                    onOrder = vm::orderHomeRows,
                    onReset = vm::resetHomeOrder,
                    onBack = { nav.popBackStack() },
                    initiallyCarried = entry.arguments?.getString("pick")?.takeIf { it.isNotEmpty() },
                )
            }
            composable(Routes.ABOUT) {
                val vm = updatesViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val settings by vm.settings.collectAsStateWithLifecycle()
                val context = androidx.compose.ui.platform.LocalContext.current
                AboutScreen(
                    version = vm.updater.installedVersion,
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
                tv.halko.app.ui.about.NoticesScreen(tv = false, contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp))
            }
            composable(Routes.WEB_CONFIG) {
                val vm = webConfigViewModel()
                val status by vm.status.collectAsStateWithLifecycle()
                tv.halko.app.ui.webui.WebConfigScreen(status = status, onToggle = vm::toggle, onRevokeAll = vm::revokeAll)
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
                val again = tv.halko.app.ui.mobile.rememberMobileServerAgainCheck(sources)
                val codeSignIn = remember(kind) {
                    sources.codeSignIn(kind)?.let { signIn ->
                        tv.halko.app.ui.sources.CodeSignInOffer(signIn) { address -> again(address) { nav.navigate(Routes.link(kind, address, code = true)) } }
                    }
                }
                MobileAddPlaylistScreen(
                    title = "Add " + (appContainer().sourceManager.factoryList.value.firstOrNull { it.kind == kind }?.displayName?.let { "$it server" } ?: kind),
                    help = appContainer().sourceManager.factoryList.value.firstOrNull { it.kind == kind }?.setupHelp,
                        submitLabel = "Sign in",
                    fields = vm.fields,
                    state = state,
                    codeSignIn = codeSignIn,
                    found = tv.halko.app.ui.sources.foundServers(sources, kind),
                    onSubmit = { values -> again(values["url"]) { vm.submit(values) } },
                    onDone = { with(tv.halko.app.ui.setup.SetupNav) { nav.afterAdded(container) } },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.PROFILES) {
                val vm = profilesViewModel()
                val profiles by vm.profiles.collectAsStateWithLifecycle()
                val active by vm.active.collectAsStateWithLifecycle()
                val error by vm.error.collectAsStateWithLifecycle()
                ProfilesSettingsScreen(
                    profiles = profiles,
                    activeId = active,
                    error = error,
                    onSwitch = { nav.navigate(Routes.CHOOSE_PROFILE) },
                    onAdd = { nav.navigate(Routes.ADD_PROFILE) },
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
                val approvals = androidx.compose.ui.platform.LocalUriHandler.current
                tv.halko.app.ui.sync.SignInDialog(signIns, vm::cancelSignIn, onOpen = { url -> runCatching { approvals.openUri(url) } })
                MobileLiveSettingsScreen(
                    rows = vm.rows(settings, sources, signIns, connecting, connectError),
                    onBack = { nav.popBackStack() },
                    title = "Watch history sync",
                    header = {
                        androidx.compose.material3.Text(
                            vm.status(settings, syncing),
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = androidx.compose.ui.Modifier.padding(16.dp),
                        )
                    },
                    footer = {
                        androidx.compose.material3.Text(
                            tv.halko.app.ui.sync.SyncSettingsViewModel.CREDITS,
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = androidx.compose.ui.Modifier.padding(16.dp),
                        )
                    },
                )
            }
            composable(Routes.LIVE_GROUPS) {
                val vm = groupsViewModel()
                val groups by vm.groups.collectAsStateWithLifecycle()
                GroupsScreen(groups = groups, playlistName = vm::playlistName, onToggle = vm::toggle, onOrder = vm::order, onBack = { nav.popBackStack() })
            }
            composable(Routes.LIVE_SETTINGS) {
                val vm = liveSettingsViewModel()
                val settings by vm.settings.collectAsStateWithLifecycle()
                // The jobs people come here for first, then the options.
                val rows = listOf(
                    SettingRow("Channel groups", "Show, hide, reorder", section = "Channels") { nav.navigate(Routes.LIVE_GROUPS) },
                    SettingRow("Manage channels", "Rename, renumber, hide", section = "Channels") { nav.navigate(Routes.CHANNEL_MANAGER) },
                ) + vm.rows(settings, onTv = false)
                MobileLiveSettingsScreen(rows = rows, onBack = { nav.popBackStack() })
            }
            composable(Routes.CHANNEL_MANAGER) {
                val vm = tv.halko.app.ui.channelManagerViewModel()
                val groups by vm.groups.collectAsStateWithLifecycle(emptyList())
                MobileLiveSettingsScreen(rows = vm.groupRows(groups) { g -> nav.navigate(Routes.channelGroup(g.playlist.value, g.id)) }, title = "Manage channels", onBack = { nav.popBackStack() })
            }
            composable(
                route = Routes.CHANNEL_GROUP,
                arguments = listOf(navArgument("playlist") { type = NavType.StringType }, navArgument("group") { type = NavType.StringType }),
            ) { entry ->
                val playlist = tv.halko.app.core.model.SourceId(entry.arguments?.getString("playlist").orEmpty())
                val group = entry.arguments?.getString("group").orEmpty()
                val vm = tv.halko.app.ui.channelManagerViewModel()
                val channels by remember(playlist, group) { vm.channels(playlist, group) }.collectAsStateWithLifecycle(emptyList())
                MobileLiveSettingsScreen(rows = vm.channelRows(channels) { c -> nav.navigate(Routes.channelEdit(c.playlist.value, c.id)) }, title = "Channels", onBack = { nav.popBackStack() })
            }
            composable(
                route = Routes.CHANNEL_EDIT,
                arguments = listOf(navArgument("playlist") { type = NavType.StringType }, navArgument("channel") { type = NavType.StringType }),
            ) { entry ->
                val playlist = tv.halko.app.core.model.SourceId(entry.arguments?.getString("playlist").orEmpty())
                val id = entry.arguments?.getString("channel").orEmpty()
                val vm = tv.halko.app.ui.channelManagerViewModel()
                val pref by remember(playlist, id) { vm.channel(playlist, id) }.collectAsStateWithLifecycle(null)
                pref?.let { p -> MobileLiveSettingsScreen(rows = vm.editorRows(playlist, id, p), title = p.name, onBack = { nav.popBackStack() }) }
            }
            composable(Routes.SERVER_PRIORITY) {
                val vm = sourcesViewModel()
                val sources by vm.sources.collectAsStateWithLifecycle()
                tv.halko.app.ui.common.ReorderScreen(
                    title = "Server priority",
                    description = "When several servers have a title, a new play takes the best version, and equal versions come from the highest priority. A title you're part-way through resumes on the server you were watching it on.",
                    entries = tv.halko.app.ui.sources.serverPriorityEntries(sources),
                    onToggle = {},
                    onOrder = vm::order,
                    showToggle = false,
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.SETUP_RUN) {
                val session = container.setup
                val run by session.run.collectAsStateWithLifecycle()
                val facts by session.facts.collectAsStateWithLifecycle()
                val profiles = container.profileManager
                val current = run
                if (current == null) {
                    LaunchedEffect(Unit) { if (!nav.popBackStack()) nav.navigate(TopLevel.HOME.route) }
                } else {
                    MobileSetupWizard(
                        run = current,
                        facts = facts ?: tv.halko.app.data.setup.SetupFacts(),
                        session = session,
                        actions = tv.halko.app.ui.setup.SetupActions(
                            add = { kind -> nav.navigate(tv.halko.app.ui.setup.signInRoute(container, kind)) },
                            services = { nav.navigate(Routes.DISCOVER_SERVICES) },
                            tmdb = { nav.navigate(Routes.DISCOVER_SETTINGS) },
                            sync = { nav.navigate(Routes.SYNC_SETTINGS) },
                            webSetup = {},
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
                    SettingRow(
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
                } + SettingRow(
                    title = "Go through every step",
                    value = "",
                    section = "",
                    onClick = { with(tv.halko.app.ui.setup.SetupNav) { nav.open(container, tv.halko.app.data.setup.SetupPlan.everyStep()) } },
                )
                val check = SettingRow(
                    title = "Check my set-up",
                    value = "",
                    detail = "Test your servers, and see when playlists were updated and what this device can play",
                    section = "",
                    onClick = { nav.navigate(Routes.SETUP_CHECK) },
                )
                MobileLiveSettingsScreen(rows = rows + check, title = "Set up Halko", onBack = { nav.popBackStack() })
            }
            composable(Routes.SETUP_CHECK) {
                val rows by tv.halko.app.ui.setupCheckViewModel().rows.collectAsStateWithLifecycle()
                MobileLiveSettingsScreen(rows = rows, title = "Check my set-up", onBack = { nav.popBackStack() })
            }
            composable(Routes.SOURCES) {
                val manager = appContainer().sourceManager
                val factories by manager.factoryList.collectAsStateWithLifecycle()
                val pluginMediaKinds = factories
                    .filter { it.kind != PlexSourceFactory.KIND && it.kind != SiloSourceFactory.KIND }
                    .map { it.kind to "${it.displayName} server" }
                val vm = sourcesViewModel()
                val sources by vm.sources.collectAsStateWithLifecycle()
                MobileSourcesScreen(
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
                    onLibraries = { nav.navigate(Routes.LIBRARIES) },
                    onRemove = vm::remove,
                    onRename = vm::rename,
                    onSwitchUser = { id -> nav.navigate(Routes.serverUsers(id.value)) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.LIBRARIES) {
                val container = appContainer()
                val vm = sourcesViewModel()
                val servers by vm.sources.collectAsStateWithLifecycle()
                val libraries by container.librarySections.libraries.collectAsStateWithLifecycle()
                val load = tv.halko.app.ui.common.largeLibraries()
                MobileLibrariesScreen(
                    servers = servers,
                    libraries = libraries,
                    warning = load?.takeIf { it.large }?.let { tv.halko.app.data.catalog.LibraryLoad.warning(it.titles, television = false, light = it.light) },
                    onLoaded = { library, on -> container.appScope.launch { container.libraryPlaces.setLoaded(library.key, on) } },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(
                route = Routes.SETUP,
                arguments = listOf(navArgument("kind") { type = NavType.StringType }),
            ) { entry ->
                val kind = entry.arguments?.getString("kind").orEmpty()
                val again = tv.halko.app.ui.mobile.rememberMobileServerAgainCheck(appContainer().sourceManager)
                MobileSetupScreen(
                    title = "Add ${kindLabel(kind)} server",
                    fieldLabel = appContainer().sourceManager.configFields(kind).firstOrNull()?.label ?: "Server address",
                    hint = appContainer().sourceManager.configFields(kind).firstOrNull()?.hint,
                    help = appContainer().sourceManager.factoryList.value.firstOrNull { it.kind == kind }?.setupHelp,
                    onSubmit = { url -> again(url) { nav.navigate(Routes.link(kind, url)) } },
                    onBack = { nav.popBackStack() },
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
                MobileLinkScreen(
                    kind = kind,
                    state = state,
                    onRetry = vm::start,
                    onDone = { with(tv.halko.app.ui.setup.SetupNav) { nav.afterAdded(container) } },
                    onBack = { nav.popBackStack() },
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
                MobileGroupScreen(vm.group, state, onBack = { nav.popBackStack() }, onOpenItem = { nav.navigate(Routes.item(it)) }, onRetry = vm::reload)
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
                val playOptions by vm.playOptions.collectAsStateWithLifecycle()
                MobileDetailScreen(
                    state = state,
                    onBack = { nav.popBackStack() },
                    onPlay = { nav.navigate(Routes.play(vm.playTarget(it))) { launchSingleTop = true } },
                    onOpenItem = { nav.navigate(Routes.item(it)) },
                    onToggleWatched = vm::toggleWatched,
                    onRetry = vm::load,
                    playOptions = playOptions,
                    onPlayOptions = vm::updatePlayOptions,
                    onPlayFromStart = vm::playFromStart,
                    onSelectSeason = vm::selectSeason,
                    onOpenPerson = { name -> nav.navigate(Routes.person(name)) },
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
                    isTelevision = false,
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

    }
}
