// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.navigation

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.settings.PhoneBar

enum class TopLevel(
    val route: String,
    val label: String,
    val icon: ImageVector,
    /** For the library sections below TV Shows: which one. */
    val section: tv.halko.app.data.sections.RailSection? = null,
) {
    HOME("home", "Home", Icons.Rounded.Home),
    DISCOVER("discover", "Discover", Icons.Rounded.Explore),
    SEARCH("search", "Search", Icons.Rounded.Search),
    LIVE_TV("livetv", "Live TV", Icons.Rounded.LiveTv),
    /** What is on the viewer's streaming services (TMDB). */
    SERVICES("services", "Services", Icons.Rounded.Subscriptions),
    MOVIES("movies", "Movies", Icons.Rounded.Movie),
    SHOWS("shows", "TV Shows", Icons.Rounded.Tv),
    KIDS("section/kids", "Kids", Icons.Rounded.ChildCare, tv.halko.app.data.sections.RailSection.KIDS),
    ANIME("section/anime", "Anime", Icons.Rounded.AutoAwesome, tv.halko.app.data.sections.RailSection.ANIME),
    SPORT("section/sport", "Sports", Icons.Rounded.SportsSoccer, tv.halko.app.data.sections.RailSection.SPORT),
    FOREIGN("section/foreign", "Foreign", Icons.Rounded.Public, tv.halko.app.data.sections.RailSection.FOREIGN),
    ADULT("section/adult", "Adults", Icons.Rounded.Lock, tv.halko.app.data.sections.RailSection.ADULT),
    LIBRARY("library", "Library", Icons.Rounded.VideoLibrary),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings),
    MORE("more", "More", Icons.Rounded.MoreHoriz),

    ;

    companion object {
        fun forSection(section: tv.halko.app.data.sections.RailSection): TopLevel = entries.first { it.section == section }
    }
}

/** Left rail on TV. Settings is pinned to the bottom of the rail. */
// Search sits above Home; Home stays the start screen.
val TvNav = listOf(TopLevel.SEARCH, TopLevel.HOME, TopLevel.DISCOVER, TopLevel.LIVE_TV, TopLevel.SERVICES, TopLevel.MOVIES, TopLevel.SHOWS, TopLevel.SETTINGS)

/**
 * The TV rail with the library sections that are showing ([visible], any order) below TV Shows. A section that's on
 * screen ([current]) stays while it's open, even if its library has just gone (a server not answering). Live TV
 * needs a playlist ([liveTv]) and Services a TMDB key and a chosen service ([services]); each stays while it's open.
 */
fun railItems(
    visible: List<tv.halko.app.data.sections.RailSection>,
    current: TopLevel? = null,
    liveTv: Boolean = true,
    services: Boolean = true,
): List<TopLevel> {
    val shown = visible.toSet() + listOfNotNull(current?.section)
    return TvNav.dropLast(1)
        .filter { it != TopLevel.LIVE_TV || liveTv || current == TopLevel.LIVE_TV }
        .filter { it != TopLevel.SERVICES || services || current == TopLevel.SERVICES } +
        tv.halko.app.data.sections.RailSection.entries.filter { it in shown }.map(TopLevel::forSection) + TopLevel.SETTINGS
}

/**
 * The phone's bottom bar as [bar] arranges it, by the TV rail's rules: Live TV needs a playlist ([liveTv]) and Services
 * a TMDB key and a chosen service ([services]). A place that is off the bar still shows while its screen is open
 * ([current]). Home is always first and Library is always there: it leads to the rest ([offMobileNav]).
 */
fun mobileNavItems(liveTv: Boolean, services: Boolean = false, current: TopLevel? = null, bar: PhoneBar = PhoneBar()): List<TopLevel> =
    listOf(TopLevel.HOME) + arrangedMobileNav(bar).filter { it == current || (setUp(it, liveTv, services) && !hiddenFromBar(it, bar)) }

/** The places taken off the phone's bar that are set up, which Library shows at its top. */
fun offMobileNav(liveTv: Boolean, services: Boolean, bar: PhoneBar): List<TopLevel> =
    arrangedMobileNav(bar).filter { hiddenFromBar(it, bar) && setUp(it, liveTv, services) }

/** The bar's places after Home, hidden or not, in [bar]'s order. */
fun arrangedMobileNav(bar: PhoneBar): List<TopLevel> =
    bar.arranged(MobileNavPlaces).mapNotNull { route -> MobileNav.firstOrNull { it.route == route } }

fun hiddenFromBar(place: TopLevel, bar: PhoneBar): Boolean = place != TopLevel.LIBRARY && place.route in bar.hidden

private fun setUp(place: TopLevel, liveTv: Boolean, services: Boolean) = when (place) {
    TopLevel.LIVE_TV -> liveTv
    TopLevel.SERVICES -> services
    else -> true
}

/**
 * Bottom bar on phones: five at most. Settings (with profiles and sources) opens from the logo at the top of Home
 * ([TopLevel.MORE] is its route); Search is the icon beside it.
 */
val MobileNav = listOf(TopLevel.HOME, TopLevel.DISCOVER, TopLevel.LIVE_TV, TopLevel.SERVICES, TopLevel.LIBRARY)

/** The places on the bar that can be moved: all but Home, by route. */
val MobileNavPlaces: List<String> = MobileNav.drop(1).map { it.route }

object Routes {
    const val SOURCES = "sources"
    /** Set-up's steps, one pass at a time (the pass is held by the set-up session). */
    const val SETUP_RUN = "setup/run"
    /** Settings › Set up Halko: what is set, and any step on its own. */
    const val SETUP_HUB = "settings/setup"
    /** Settings › Set up Halko › Check my set-up. */
    const val SETUP_CHECK = "settings/setup/check"
    const val SERVER_PRIORITY = "sources/priority"
    const val LIBRARIES = "sources/libraries"
    const val SETUP = "sources/setup/{kind}"
    fun setup(kind: String) = "sources/setup/$kind"

    /**
     * Sign-in; [url] carries a server address entered on the setup form. [code] is the server's own code sign-in,
     * offered beside a form's username and password.
     */
    const val LINK = "sources/link/{kind}?url={url}&code={code}"
    fun link(kind: String, url: String? = null, code: Boolean = false) =
        "sources/link/$kind?code=$code" + (url?.let { "&url=${Uri.encode(it)}" } ?: "")

    const val PLAYLISTS = "playlists"
    const val ADD_PLAYLIST = "playlists/add/{kind}"
    fun addPlaylist(kind: String) = "playlists/add/$kind"

    const val LIVE_SETTINGS = "settings/live"
    const val LIVE_GROUPS = "settings/live/groups"
    const val CHANNEL_MANAGER = "settings/live/channels"
    const val CHANNEL_GROUP = "settings/live/channels/{playlist}/{group}"
    fun channelGroup(playlist: String, group: String) = "settings/live/channels/${Uri.encode(playlist)}/${Uri.encode(group)}"
    const val CHANNEL_EDIT = "settings/live/channel/{playlist}/{channel}"
    fun channelEdit(playlist: String, channel: String) = "settings/live/channel/${Uri.encode(playlist)}/${Uri.encode(channel)}"
    const val SYNC_SETTINGS = "settings/sync"
    const val ABOUT = "settings/about"
    const val NOTICES = "settings/about/notices"
    const val WEB_CONFIG = "settings/web"
    const val DISCOVER_SETTINGS = "settings/discover"
    /**
     * A title in Discover. [ask] (from a library title page a server lacks) opens its request straight away: the key of the
     * place the button named, or "any" for the choice of where.
     */
    const val DISCOVER_TITLE = "discover/{type}/{id}?ask={ask}"
    /** One streaming service's page in Discover. Not under `discover/`, which [DISCOVER_TITLE] matches. */
    const val DISCOVER_SERVICE = "discover-service/{id}"
    fun discoverService(id: Int) = "discover-service/$id"
    const val DISCOVER_SERVICES = "settings/discover/services"
    /** The profile's notifications, from the logo (TV) or Settings (phone). */
    const val NOTIFICATIONS = "notifications"
    /** The whole watchlist, from the end of Home's Watchlist row. */
    const val WATCHLIST = "watchlist"
    /** Where the viewer's services show: title pages and the Services page's rows, each switched apart. */
    const val SERVICE_USES = "settings/discover/services/uses"
    /** A cast member's page; [tmdb] when known (Discover), otherwise looked up by name (server cast lists). */
    const val PERSON = "person?name={name}&tmdb={tmdb}"
    fun person(name: String, tmdbId: Long? = null) = "person?name=${android.net.Uri.encode(name)}&tmdb=${tmdbId ?: -1}"
    fun discoverTitle(type: tv.halko.app.core.model.MediaType, tmdbId: Long, ask: String? = null) =
        "discover/${type.name}/$tmdbId" + if (ask != null) "?ask=${Uri.encode(ask)}" else ""
    const val PLAYER_SETTINGS = "settings/player"
    const val COUNTRY_SETTINGS = "settings/country"
    const val APPEARANCE_SETTINGS = "settings/appearance"
    /** Appearance with one list's page already open (from its row's menu on Home). */
    const val APPEARANCE_OPEN = "settings/appearance?open={open}"
    fun appearanceOpening(rowKey: String) = "settings/appearance?open=${Uri.encode(rowKey)}"
    const val HOME_ROWS = "settings/appearance/home"
    /** The phone's bottom bar: its order, and which places it shows. */
    const val PHONE_BAR = "settings/appearance/bar"
    const val TITLE_SCORES = "settings/appearance/scores"
    /** The same page with one row already picked up, from a card's menu. */
    const val HOME_ROWS_PICK = "settings/appearance/home?pick={pick}"
    fun homeRows(pick: String) = "settings/appearance/home?pick=${Uri.encode(pick)}"
    /** "Your libraries": new libraries' places to accept or change. */
    const val LIBRARY_REVIEW = "libraries/review"
    const val SOURCE_FORM = "sources/form/{kind}"
    fun sourceForm(kind: String) = "sources/form/$kind"
    const val PROFILES = "settings/profiles"
    const val ADD_PROFILE = "settings/profiles/add"
    const val CHOOSE_PROFILE = "profiles/choose"
    const val SERVER_USERS = "sources/users/{source}"
    fun serverUsers(source: String) = "sources/users/${Uri.encode(source)}"

    /** Live channel ([group] enables channel switching) or, with [catchupStart], a catch-up programme. */
    const val LIVE = "live/{playlist}/{channel}?group={group}&catchup={catchup}"
    fun live(playlist: String, channel: String, group: String? = null, catchupStart: Long? = null) =
        "live/${Uri.encode(playlist)}/${Uri.encode(channel)}?group=${Uri.encode(group.orEmpty())}&catchup=${catchupStart ?: -1}"

    const val ITEM = "item/{source}/{id}"
    fun item(ref: MediaRef) = "item/${Uri.encode(ref.source.value)}/${Uri.encode(ref.itemId)}"

    /** A collection or playlist. */
    const val GROUP = "group/{source}/{kind}/{id}?library={library}&title={title}"
    fun group(g: tv.halko.app.core.model.MediaGroup) =
        "group/${Uri.encode(g.ref.source.value)}/${g.kind.name}/${Uri.encode(g.ref.itemId)}" +
            "?library=${Uri.encode(g.library.orEmpty())}&title=${Uri.encode(g.title)}"

    /** Reads the arguments of [GROUP]. */
    fun groupFrom(args: android.os.Bundle?): tv.halko.app.core.model.MediaGroup = tv.halko.app.core.model.MediaGroup(
        ref = refFrom(args),
        kind = runCatching { tv.halko.app.core.model.MediaGroup.Kind.valueOf(args?.getString("kind").orEmpty()) }
            .getOrDefault(tv.halko.app.core.model.MediaGroup.Kind.COLLECTION),
        title = args?.getString("title").orEmpty(),
        library = args?.getString("library")?.takeIf { it.isNotEmpty() },
    )

    const val PLAY = "play/{source}/{id}"
    fun play(ref: MediaRef) = "play/${Uri.encode(ref.source.value)}/${Uri.encode(ref.itemId)}"

    /** Reads the {source}/{id} arguments of [ITEM] and [PLAY]. */
    fun refFrom(args: android.os.Bundle?): MediaRef = MediaRef(
        tv.halko.app.core.model.SourceId(args?.getString("source").orEmpty()),
        args?.getString("id").orEmpty(),
    )
}

/** Switch top-level section, keeping one back stack per section. */
fun NavController.navigateTopLevel(destination: TopLevel) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * After a profile switch: Home, with every section's back stack dropped, the saved ones included, so no screen, search or
 * view model from the last profile comes back when a section is opened again.
 */
fun NavController.startAfresh() {
    val home = graph.findStartDestination().id
    popBackStack(home, inclusive = false)
    // Clearing a saved back stack also clears its screens' view models. Sections first: a stack saved under Home may
    // belong to one of them.
    TopLevel.entries.mapNotNull { graph.findNode(it.route)?.id }.filter { it != home }.forEach { clearBackStack(it) }
    // Clearing Home's own saved stack takes Home with it, so put a new one back.
    if (clearBackStack(home)) navigate(TopLevel.HOME.route)
}
