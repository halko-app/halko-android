// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

import kotlinx.serialization.Serializable

/** Identifies one configured source instance, e.g. "plex:3f9a…" or "silo:home". */
@JvmInline
@Serializable
value class SourceId(val value: String)

/** A pointer to an item on a specific source. Item ids are opaque strings per source. */
@Serializable
data class MediaRef(val source: SourceId, val itemId: String)

/**
 * Cross-service identity. Used to merge the same title across servers (dedup in the
 * unified library) and to match items against sync services such as MDBList.
 */
@Serializable
data class ExternalIds(
    val imdb: String? = null,
    val tmdb: Long? = null,
    val tvdb: Long? = null,
) {
    val isEmpty: Boolean get() = !matches(this)

    /** True when both carry the same id for at least one shared provider. */
    fun matches(other: ExternalIds): Boolean =
        (!imdb.isNullOrBlank() && imdb == other.imdb) ||
            (tmdb != null && tmdb != 0L && tmdb == other.tmdb) ||
            (tvdb != null && tvdb != 0L && tvdb == other.tvdb)
}

@Serializable
enum class MediaType { MOVIE, SHOW, SEASON, EPISODE, COLLECTION, OTHER }

@Serializable
data class Artwork(
    val poster: String? = null,
    val backdrop: String? = null,
    val thumb: String? = null,
    val logo: String? = null,
)

/** Viewer state for one item on one source (per profile). */
@Serializable
data class WatchState(
    val watched: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long? = null,
    val lastWatchedAtEpochMs: Long? = null,
) {
    val progress: Float?
        get() = durationMs?.takeIf { it > 0 }?.let { (positionMs.toFloat() / it).coerceIn(0f, 1f) }
}

/** A card-level item, as shown in rows and grids. */
@Serializable
data class MediaItem(
    val ref: MediaRef,
    val type: MediaType,
    val title: String,
    val year: Int? = null,
    val overview: String? = null,
    val artwork: Artwork = Artwork(),
    val externalIds: ExternalIds = ExternalIds(),
    val watchState: WatchState = WatchState(),
    /** For episodes: the parent show title, season and episode numbers. */
    val showTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val runtimeMs: Long? = null,
    val contentRating: String? = null,
    /** When the server added it; drives "recently added" sorting. */
    val addedAtEpochMs: Long? = null,
    /** Genre names as the server labels them; drives the library genre filter. */
    val genres: List<String> = emptyList(),
    /** One 0–10 score for filtering and sorting (audience or IMDb-style, whichever the server has). */
    val rating: Double? = null,
    /** Per-source scores for poster overlays (IMDb, Rotten Tomatoes, TMDB…), when the server lists them. */
    val ratings: List<Rating> = emptyList(),
    /** Best file's resolution label ("4K", "1080p"…) when the server's listing includes media info. */
    val resolution: String? = null,
    /** Edition name ("Director's Cut") when the server's listing includes it. */
    val edition: String? = null,
    /** For episodes and seasons: the show they belong to (for "Go to show"). */
    val showRef: MediaRef? = null,
    /** Best file's HDR format as a badge ("DV", "HDR10+", "HDR10", "HLG"), when the listing says. */
    val hdr: String? = null,
    /** Best file's audio as a badge ("Atmos", "DTS:X", "TrueHD 7.1"), when the listing says. */
    val audio: String? = null,
    /** The title has subtitles, when the listing says. */
    val subtitles: Boolean = false,
    /** How many versions (files) of the title the server has, when it says; badges show it from two up. */
    val versionCount: Int? = null,
    /** For shows: the server's airing status ("returning", "ended"…); see [showStatusLabel]. */
    val showStatus: String? = null,
    /** For shows and seasons: episodes the viewer hasn't watched yet, when the server says. */
    val unwatchedCount: Int? = null,
    /** A film's largest file bitrate, when the server's listing says. */
    val bitrateKbps: Int? = null,
)

@Serializable
data class Library(
    val ref: MediaRef,
    val title: String,
    val type: MediaType,
    /** What the server says about the library's kind beyond its type (a Plex library's metadata agent), if anything. */
    val hint: String? = null,
)

/** One page of a cursor-paged collection. A null [nextCursor] means the end. */
@Serializable
data class Page<T>(val items: List<T>, val nextCursor: String? = null)

/** A server collection or playlist: a named, ordered set of titles. */
@Serializable
data class MediaGroup(
    val ref: MediaRef,
    val kind: Kind,
    val title: String,
    val poster: String? = null,
    val itemCount: Int? = null,
    /** The library a collection belongs to (some servers need it to page the collection). */
    val library: String? = null,
) {
    enum class Kind { COLLECTION, PLAYLIST }
}

/**
 * A row the server itself recommends (Recently added, Top rated, …): titles, or on a server's Home a row of
 * collections ([groups], with no [items]).
 */
data class Shelf(val id: String, val title: String, val items: List<MediaItem>, val groups: List<MediaGroup> = emptyList())
