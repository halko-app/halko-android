// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.tv

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType
import tv.halko.app.isTelevision

/**
 * Publishes On Deck to the Android TV / Google TV "Watch Next" (Continue watching)
 * row, and watchlist titles that have just come out or reached a server ([publishWatchlist]). Each card deep-links back into Halko (halko://item/<source>/<id>). Halko
 * replaces its own entries on every update; failures are ignored (not every
 * launcher has the provider).
 */
class WatchNextPublisher(private val context: Context) {

    private val prefs = context.getSharedPreferences("watch_next", Context.MODE_PRIVATE)

    @SuppressLint("RestrictedApi")
    fun publish(items: List<MediaItem>) {
        if (!context.isTelevision()) return
        runCatching {
            val resolver = context.contentResolver
            prefs.getStringSet(KEY_IDS, emptySet()).orEmpty().forEach { id ->
                runCatching { resolver.delete(TvContractCompat.buildWatchNextProgramUri(id.toLong()), null, null) }
            }
            val published = items.take(MAX_ITEMS).mapNotNull { item ->
                val episode = item.type == MediaType.EPISODE
                val position = item.watchState.positionMs
                val builder = WatchNextProgram.Builder()
                    .setType(if (episode) TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE else TvContractCompat.PreviewPrograms.TYPE_MOVIE)
                    .setWatchNextType(
                        if (position > 0) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                        else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT,
                    )
                    .setLastEngagementTimeUtcMillis(item.watchState.lastWatchedAtEpochMs ?: System.currentTimeMillis())
                    .setTitle(item.showTitle ?: item.title)
                    .setDescription(item.overview)
                    .setInternalProviderId("${item.ref.source.value}/${item.ref.itemId}")
                    .setIntentUri(deepLink(item))
                if (episode) {
                    builder.setEpisodeTitle(item.title)
                    item.seasonNumber?.let { builder.setSeasonNumber(it) }
                    item.episodeNumber?.let { builder.setEpisodeNumber(it) }
                }
                if (position > 0) builder.setLastPlaybackPositionMillis(position.toInt())
                item.watchState.durationMs?.let { builder.setDurationMillis(it.toInt()) }
                item.artwork.poster?.let { poster ->
                    builder.setPosterArtUri(ArtworkProvider.publicUri(context, poster))
                    builder.setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
                }
                resolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, builder.build().toContentValues())
                    ?.let { ContentUris.parseId(it).toString() }
            }
            prefs.edit().putStringSet(KEY_IDS, published.toSet()).apply()
        }
    }

    /**
     * Puts watchlist titles that have just come out or reached a server on the row as "watchlist" cards, replacing the
     * last ones. A card opens the server's copy when a server has it (halko://item/<source>/<id>), else the title's page
     * (halko://title/<type>/<tmdb id>), which shows where it can be watched. True when every card with a link was
     * written; false when any couldn't be, or the launcher has no provider.
     */
    @SuppressLint("RestrictedApi")
    fun publishWatchlist(cards: List<tv.halko.app.data.watchlist.WatchlistArrived.Card>): Boolean {
        if (!context.isTelevision()) return false
        return runCatching {
            var complete = true
            val resolver = context.contentResolver
            prefs.getStringSet(KEY_WATCHLIST_IDS, emptySet()).orEmpty().forEach { id ->
                runCatching { resolver.delete(TvContractCompat.buildWatchNextProgramUri(id.toLong()), null, null) }
            }
            val published = cards.mapNotNull { card ->
                val e = card.entry
                val link = card.copy?.let(::deepLink) ?: e.tmdb?.let { titleLink(e.type, it) } ?: return@mapNotNull null
                val builder = WatchNextProgram.Builder()
                    .setType(if (e.type == MediaType.SHOW) TvContractCompat.PreviewPrograms.TYPE_TV_SERIES else TvContractCompat.PreviewPrograms.TYPE_MOVIE)
                    .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST)
                    .setLastEngagementTimeUtcMillis(e.addedAt)
                    .setTitle(card.title)
                    .setInternalProviderId("watchlist/${e.type.name}/${e.tmdb ?: e.imdb ?: e.tvdb}")
                    .setIntentUri(link)
                e.poster?.let { poster ->
                    builder.setPosterArtUri(ArtworkProvider.publicUri(context, poster))
                    builder.setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
                }
                resolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, builder.build().toContentValues())
                    ?.let { ContentUris.parseId(it).toString() }
                    .also { if (it == null) complete = false }
            }
            prefs.edit().putStringSet(KEY_WATCHLIST_IDS, published.toSet()).apply()
            complete
        }.getOrDefault(false)
    }

    /** What the watchlist cards on the row were last given ([tv.halko.app.data.watchlist.WatchlistArrived.signature]). */
    fun watchlistSignature(): String? = prefs.getString(KEY_WATCHLIST_SIGNATURE, null)

    fun rememberWatchlistSignature(signature: String) {
        prefs.edit().putString(KEY_WATCHLIST_SIGNATURE, signature).apply()
    }

    companion object {
        private const val KEY_IDS = "ids"
        private const val KEY_WATCHLIST_IDS = "watchlist_ids"
        private const val KEY_WATCHLIST_SIGNATURE = "watchlist_signature"

        /** A title's page from its TMDB id, whether or not a server has it. */
        fun titleLink(type: MediaType, tmdbId: Long): Uri = Uri.Builder()
            .scheme("halko").authority("title")
            .appPath(type.name).appPath(tmdbId.toString())
            .build()
        private const val MAX_ITEMS = 10

        fun deepLink(item: MediaItem): Uri = deepLink(item.ref)

        /** A server copy's page. */
        fun deepLink(ref: tv.halko.app.core.model.MediaRef): Uri = Uri.Builder()
            .scheme("halko").authority("item")
            .appPath(ref.source.value).appPath(ref.itemId)
            .build()

        private fun Uri.Builder.appPath(segment: String) = appendPath(segment)
    }
}
