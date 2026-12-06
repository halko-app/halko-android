// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.data.HomeAggregator
import tv.halko.app.data.SourceRegistry
import tv.halko.app.data.attempt
import tv.halko.app.data.discover.DiscoverRepository
import tv.halko.app.data.iptv.IptvManager
import tv.halko.app.provider.MediaSource
import tv.halko.app.ui.search.SearchResults

/** One search across server libraries, live channels, the guide and Discover: the Search screen, voice and launcher search. */
class HalkoSearch(
    private val registry: SourceRegistry,
    private val iptv: IptvManager,
    private val discover: DiscoverRepository,
) {
    /** Every server that can search, results interleaved and de-duplicated. */
    suspend fun library(q: String): List<MediaItem> = coroutineScope {
        registry.sources.value
            .filter { MediaSource.Capability.SEARCH in it.capabilities }
            .map { s -> async { attempt { s.search(q) }.orEmpty() } }
            .awaitAll()
            .let { HomeAggregator.dedupe(HomeAggregator.interleave(it)) }
    }

    suspend fun channels(q: String): List<Channel> = withContext(Dispatchers.IO) { attempt { iptv.searchChannels(q) }.orEmpty() }

    suspend fun all(q: String): SearchResults = coroutineScope {
        val library = async { library(q) }
        val channels = async { channels(q) }
        val programmes = async { withContext(Dispatchers.IO) { attempt { iptv.searchProgrammes(q) }.orEmpty() } }
        val tmdb = async { discover.search(q) }
        SearchResults(q, false, library.await(), channels.await(), programmes.await(), tmdb.await())
    }

    /** What "Play … on Halko" should do with [q] (see [voiceTarget]). */
    suspend fun voice(q: String): VoiceTarget = coroutineScope {
        val library = async { library(q) }
        val channels = async { channels(q) }
        voiceTarget(q, library.await(), channels.await())
    }
}

/** Where a voice request ends up. */
sealed interface VoiceTarget {
    data class Play(val ref: MediaRef) : VoiceTarget
    /** A show: its page, where Play picks the next episode. */
    data class Open(val ref: MediaRef) : VoiceTarget
    data class Tune(val channel: Channel) : VoiceTarget
    /** Nothing matched clearly: the Search screen with the words filled in. */
    data class Search(val query: String) : VoiceTarget
}

/**
 * Only an exact title (or channel name) match acts straight away; anything less opens Search. A film or episode
 * plays, a show opens, and a channel tunes in when no title matches.
 */
internal fun voiceTarget(q: String, library: List<MediaItem>, channels: List<Channel>): VoiceTarget {
    val wanted = spokenKey(q)
    if (wanted.isEmpty()) return VoiceTarget.Search(q)
    val titles = library.filter { spokenKey(it.title) == wanted }
    titles.firstOrNull { it.type == MediaType.MOVIE || it.type == MediaType.EPISODE }?.let { return VoiceTarget.Play(it.ref) }
    titles.firstOrNull { it.type == MediaType.SHOW }?.let { return VoiceTarget.Open(it.ref) }
    channels.firstOrNull { channelKey(it.name) == channelKey(q) }?.let { return VoiceTarget.Tune(it) }
    return VoiceTarget.Search(q)
}

/** Lower case, letters and digits only, without a leading "the": "The Office!" and "office" match. */
internal fun spokenKey(text: String): String =
    text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().removePrefix("the ").trim()

/** Channel names also drop quality tags: "BBC One HD" matches "bbc one". */
internal fun channelKey(name: String): String =
    spokenKey(name).split(' ').filterNot { it in QUALITY }.joinToString(" ")

private val QUALITY = setOf("hd", "fhd", "uhd", "sd", "4k", "hevc")
