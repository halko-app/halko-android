// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.navigation

import android.net.Uri
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.halko.app.AppContainer
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.search.VoiceTarget
import tv.halko.app.provider.RequestPaths

/**
 * Links into Halko, from Watch Next cards, launcher search and voice:
 * - halko://item/<source>/<id>: a title's page;
 * - halko://title/<MOVIE|SHOW>/<tmdb id>: a title's page by its TMDB id (Watch Next's watchlist cards, notifications);
 * - halko://watchlist: the watchlist page (a notification for several titles);
 * - halko://channel/<playlist>/<id>: tune in;
 * - halko://voice/search?q=…: the Search screen with the words filled in;
 * - halko://voice/play?q=…: play the best match (see [tv.halko.app.data.search.voiceTarget]);
 * - halko://play/<source>/<id>: play a title, in debug builds only (for scripted playback checks).
 */
object DeepLinks {
    fun voiceSearch(query: String): Uri = Uri.parse("halko://voice/search?q=${Uri.encode(query)}")
    fun voicePlay(query: String): Uri = Uri.parse("halko://voice/play?q=${Uri.encode(query)}")
    fun item(ref: MediaRef): String = "halko://item/${Uri.encode(ref.source.value)}/${Uri.encode(ref.itemId)}"
    fun channel(playlist: String, id: String): String = "halko://channel/${Uri.encode(playlist)}/${Uri.encode(id)}"

    fun handle(link: Uri, nav: NavController, container: AppContainer, scope: CoroutineScope) {
        val segments = link.pathSegments
        // A link can open Halko from cold, before the saved servers are read: a title's page would then say its server
        // is gone, and "play …" would find nothing and fall back to Search. Wait for start-up first (briefly).
        scope.launch {
            tv.halko.app.awaitStartUp(container.started)
            when (link.host) {
                // Any app can send this link, and the id goes into a request to the server: it must be just an id.
                "item" -> if (segments.size >= 2 && RequestPaths.isSafeId(segments[1])) {
                    nav.navigate(Routes.item(MediaRef(SourceId(segments[0]), segments[1])))
                }
                // Only a film or show and a number: anything else is ignored.
                "title" -> titleTarget(segments)?.let { (type, id) -> nav.navigate(Routes.discoverTitle(type, id)) }
                "watchlist" -> nav.navigate(Routes.WATCHLIST)
                "channel" -> if (segments.size >= 2) nav.navigate(Routes.live(segments[0], segments[1]))
                // Debug builds only: release builds never start playback from another app's link.
                "play" -> if (tv.halko.app.BuildConfig.DEBUG && segments.size >= 2 && RequestPaths.isSafeId(segments[1])) {
                    // One player at a time: one left under the new one would keep its server session (and its probe).
                    while (nav.popBackStack(Routes.PLAY, inclusive = true) || nav.popBackStack(Routes.LIVE, inclusive = true)) Unit
                    nav.navigate(Routes.play(MediaRef(SourceId(segments[0]), segments[1])))
                }
                "voice" -> {
                    val q = link.getQueryParameter("q").orEmpty().trim()
                    if (q.isEmpty()) return@launch
                    when (segments.firstOrNull()) {
                        "search" -> search(q, nav, container)
                        "play" -> {
                            val target = container.search.voice(q)
                            android.util.Log.i("Halko", "Voice play: ${target::class.simpleName}")
                            when (target) {
                                is VoiceTarget.Play -> nav.navigate(Routes.play(target.ref))
                                is VoiceTarget.Open -> nav.navigate(Routes.item(target.ref))
                                is VoiceTarget.Tune -> nav.navigate(Routes.live(target.channel.playlist.value, target.channel.id))
                                is VoiceTarget.Search -> search(target.query, nav, container)
                            }
                        }
                    }
                }
            }
        }
    }

    /** A title link's type and TMDB id, or null when it isn't a film or show with a plain number. */
    internal fun titleTarget(segments: List<String>): Pair<tv.halko.app.core.model.MediaType, Long>? {
        if (segments.size != 2) return null
        val type = when (segments[0]) {
            "MOVIE" -> tv.halko.app.core.model.MediaType.MOVIE
            "SHOW" -> tv.halko.app.core.model.MediaType.SHOW
            else -> return null
        }
        val id = segments[1].takeIf { it.length in 1..12 && it.all(Char::isDigit) }?.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return type to id
    }

    private fun search(q: String, nav: NavController, container: AppContainer) {
        container.pendingSearch.value = q
        nav.navigateTopLevel(TopLevel.SEARCH)
    }
}
