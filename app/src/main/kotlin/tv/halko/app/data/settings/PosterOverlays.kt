// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.settings

import androidx.compose.runtime.staticCompositionLocalOf
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.Rating

/** Which score a poster shows in its corner. */
enum class ScoreBadge(val label: String, val source: Rating.Source?) {
    OFF("Off", null),
    BEST("Highest", null),
    IMDB("IMDb", Rating.Source.IMDB),
    RT_CRITIC("Rotten Tomatoes", Rating.Source.RT_CRITIC),
    RT_AUDIENCE("RT Audience", Rating.Source.RT_AUDIENCE),
    TMDB("TMDB", Rating.Source.TMDB),
    /** Every score the title has, stacked. */
    ALL("All, stacked", null),
    ;

    companion object {
        /** A choice saved before one score became the rule: stacked scores go back to the highest one, once. */
        fun fromEarlier(saved: String?): ScoreBadge? =
            entries.firstOrNull { it.name == saved }?.let { if (it == ALL) BEST else it }
    }
}

/** What the server badge says, when titles come from more than one server. */
enum class ServerBadge(val label: String) {
    OFF("Off"),
    NAME("Server name"),
    TYPE("Server type"),
    LOGO("Server logo"),
}

/** One size for every poster badge; [sp] is the text size on a full-size poster card. */
enum class BadgeSize(val label: String, val sp: Float) {
    SMALL("Small", 6.5f),
    MEDIUM("Medium", 7.5f),
    LARGE("Large", 9f),
}

/**
 * How every badge is drawn. [STANDARD] or one of the other looks.
 */
enum class BadgeStyle(val label: String) {
    STANDARD("Standard"),
    MINIMAL("Minimal"),
    CLASSIC("Classic"),
    VIBRANT("Vibrant"),
    PILL("Pill"),
    SQUARE("Square"),
    PLATE("Plate"),
    BAND("Band"),
}

/** Badge corners, or the style's own. */
enum class BadgeShape(val label: String) { STYLE("Style's own"), PILL("Pill"), ROUNDED("Rounded"), SQUARE("Square") }

/** Badge text weight, or the style's own. */
enum class BadgeWeight(val label: String) { STYLE("Style's own"), REGULAR("Regular"), SEMIBOLD("Semibold"), EXTRA_BOLD("Extra bold") }

/** Capital letters on badges, or the style's own. */
enum class BadgeCaps(val label: String) { STYLE("Style's own"), ON("On"), OFF("Off") }

/** Where on a poster a badge sits. Badges in the same place stack, one per line. */
enum class BadgeSpot(val label: String) {
    TOP_LEFT("Top left"),
    TOP_RIGHT("Top right"),
    RIGHT("Right side"),
    BOTTOM_LEFT("Bottom left"),
    BOTTOM_RIGHT("Bottom right"),
    LEFT("Left side"),
}

/** Each badge a poster can show, in stacking order, with where it sits unless the user moves it. */
enum class PosterBadge(val default: BadgeSpot) {
    RESOLUTION(BadgeSpot.TOP_LEFT),
    HDR(BadgeSpot.TOP_LEFT),
    AUDIO(BadgeSpot.TOP_LEFT),
    VERSIONS(BadgeSpot.TOP_LEFT),
    WATCHED(BadgeSpot.TOP_RIGHT),
    UNWATCHED(BadgeSpot.TOP_RIGHT),
    SCORE(BadgeSpot.RIGHT),
    EDITION(BadgeSpot.BOTTOM_LEFT),
    SHOW_STATUS(BadgeSpot.BOTTOM_LEFT),
    CONTENT_RATING(BadgeSpot.BOTTOM_LEFT),
    SERVER(BadgeSpot.LEFT),
    SUBTITLES(BadgeSpot.BOTTOM_RIGHT),
    ;

    companion object {
        /** "HDR=TOP_RIGHT,SCORE=BOTTOM_RIGHT": only badges moved from their usual place. */
        fun encode(spots: Map<PosterBadge, BadgeSpot>): String =
            spots.filter { (b, s) -> s != b.default }.entries.joinToString(",") { "${it.key.name}=${it.value.name}" }

        fun decode(value: String?): Map<PosterBadge, BadgeSpot> = value.orEmpty().split(',').mapNotNull { token ->
            val (b, s) = token.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            val badge = entries.firstOrNull { it.name == b } ?: return@mapNotNull null
            val spot = BadgeSpot.entries.firstOrNull { it.name == s } ?: return@mapNotNull null
            badge to spot
        }.toMap()
    }
}

/** The views at the top of Movies and TV Shows. */
enum class LibrarySection(val label: String) {
    RECOMMENDED("Recommended"),
    BROWSE("Browse"),
    FAVOURITES("Favourites"),
    CALENDAR("Calendar"),
    COLLECTIONS("Collections"),
    PLAYLISTS("Playlists"),
    CATEGORIES("Categories"),
}

/** What's drawn over library and home posters. Every option is the user's choice in Settings › Appearance. */
data class PosterOverlays(
    val score: ScoreBadge = ScoreBadge.BEST,
    val resolution: Boolean = true,
    val edition: Boolean = true,
    val contentRating: Boolean = false,
    /** Dolby Vision, HDR10+, HDR10, HLG. */
    val hdr: Boolean = true,
    /** Atmos and DTS:X; the codec and layout of other audio too with [audioAll]. */
    val audio: Boolean = true,
    val subtitles: Boolean = false,
    /** "×2" when the server has more than one version. */
    val versions: Boolean = true,
    /** Which server a title comes from, when there's more than one: its name or its type, on the type's colour. */
    val server: ServerBadge = ServerBadge.OFF,
    /** A server badge for every server that has the title, not just the one it plays from. */
    val serverAll: Boolean = true,
    /** A show's airing status (Returning, Ended…). */
    val showStatus: Boolean = true,
    /** Episodes left to watch on a show or season the viewer has started or not finished. */
    val unwatched: Boolean = true,
    val watched: Boolean = true,
    val progress: Boolean = true,
    /** Names under posters are coloured red to green by the title's highest score. */
    val titleColours: Boolean = true,
    /** Posters across one row of a TV grid or shelf. */
    val postersPerRow: Int = DEFAULT_PER_ROW,
    /** The view Movies and TV Shows open on. */
    val defaultLibrarySection: LibrarySection = LibrarySection.RECOMMENDED,
    /** The colour theme's id (see HalkoPalettes). Per device; an unknown id gives the default theme. */
    val themeId: String = tv.halko.app.ui.theme.HalkoPalettes.default.id,
    /** Size of the whole TV interface, in percent: smaller fits more on screen. */
    val interfaceScale: Int = DEFAULT_SCALE,
    /** Home and library screens show the focused title's backdrop behind the rows. */
    val focusBackdrop: Boolean = true,
    /** Title pages play the show's or film's theme tune quietly. */
    val themeMusic: Boolean = true,
    /** Badges moved from their usual place ([PosterBadge.default]). */
    val spots: Map<PosterBadge, BadgeSpot> = emptyMap(),
    val badgeSize: BadgeSize = BadgeSize.MEDIUM,
    val badgeStyle: BadgeStyle = BadgeStyle.STANDARD,
    val badgeShape: BadgeShape = BadgeShape.STYLE,
    val badgeWeight: BadgeWeight = BadgeWeight.STYLE,
    val badgeCaps: BadgeCaps = BadgeCaps.STYLE,
    /** Resolution badges below 4K (QHD, FHD, HD, SD); off, so only 4K stands out. */
    val resolutionAll: Boolean = false,
    /** Audio badges for everyday formats (TrueHD 7.1, DD+ 5.1…), not just Atmos and DTS:X; off. */
    val audioAll: Boolean = false,
    /** Logos in place of words where a badge has one: the server's type, Dolby and DTS formats. */
    val logos: Boolean = false,
    /** The rating service's logo beside the score. */
    val scoreLogo: Boolean = false,
    /** The review scores a title page shows, as chips on their own line; the rest are a choice in Settings. */
    val titleScores: Set<Rating.Source> = DEFAULT_TITLE_SCORES,
    /** The order of the scores on a title page, every service listed, shown or not. */
    val scoreOrder: List<Rating.Source> = DEFAULT_SCORE_ORDER,
    /**
     * Streaming services' logos beside their names ("Watch on", "Available on"). Off, a service's chip takes its own
     * colour instead (`serviceLook`).
     */
    val serviceLogos: Boolean = true,
    /** Review services' logos in place of their short names on title page score chips, where Halko has the logo. */
    val scoreChipLogos: Boolean = false,
    /** Episodes not watched yet show the show's picture and no synopsis ([Spoilers]). Off unless chosen. */
    val hideSpoilers: Boolean = false,
) {
    fun spot(badge: PosterBadge): BadgeSpot = spots[badge] ?: badge.default

    fun moved(badge: PosterBadge, spot: BadgeSpot): PosterOverlays =
        copy(spots = if (spot == badge.default) spots - badge else spots + (badge to spot))

    /** The score to show for [item], or null when it has none or scores are off. */
    fun scoreFor(item: MediaItem): Rating? = when (score) {
        ScoreBadge.OFF -> null
        ScoreBadge.ALL -> scoresFor(item).firstOrNull()
        // The highest one; level scores go to the better known service.
        ScoreBadge.BEST -> scoresByFame(item).maxByOrNull { it.outOfTen }
        else -> item.ratings.firstOrNull { it.source == score.source }
    }

    /** The scores a title page shows: the viewer's choice, in the viewer's order. */
    fun titlePageScores(ratings: List<Rating>): List<Rating> {
        val order = scoreOrder()
        return ratings.distinctBy { it.source }.filter { it.source in titleScores }.sortedBy { order.indexOf(it.source) }
    }

    /** [scoreOrder] with any service it lacks (one added since it was saved) at the end. */
    fun scoreOrder(): List<Rating.Source> = scoreOrder.distinct() + Rating.Source.entries.filter { it !in scoreOrder }

    /** Moves [source] [delta] places in the title page's order. */
    fun scoreMoved(source: Rating.Source, delta: Int): PosterOverlays {
        val order = scoreOrder().toMutableList()
        val from = order.indexOf(source)
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (from < 0 || from == to) return this
        order.add(to, order.removeAt(from))
        return copy(scoreOrder = order)
    }

    /** The scores to show for [item]: every one it has with [ScoreBadge.ALL], best known first; otherwise the one. */
    fun scoresFor(item: MediaItem): List<Rating> =
        if (score == ScoreBadge.ALL) scoresByFame(item) else listOfNotNull(scoreFor(item))

    private fun scoresByFame(item: MediaItem): List<Rating> =
        item.ratings.distinctBy { it.source }.sortedBy { r -> BEST_ORDER.indexOf(r.source).let { if (it < 0) BEST_ORDER.size else it } }

    companion object {
        /** Six across, so posters and their names have room. */
        const val DEFAULT_PER_ROW = 6
        val PER_ROW_CHOICES = listOf(5, 6, 7, 8, 9)
        /** A count saved while seven was the default: seven becomes the new default, anything else was chosen. */
        fun perRowFromEarlier(saved: Int?): Int? = saved?.let { if (it == 7) DEFAULT_PER_ROW else it }
        const val DEFAULT_SCALE = 100
        val SCALE_CHOICES = listOf(100 to "Standard", 90 to "Compact", 80 to "Smallest")

        /** IMDb and both Rotten Tomatoes scores: the ones most people know. */
        val DEFAULT_TITLE_SCORES = setOf(Rating.Source.IMDB, Rating.Source.RT_CRITIC, Rating.Source.TMDB)

        /** The well-known three first, then the rest as the services are listed. */
        val DEFAULT_SCORE_ORDER = DEFAULT_TITLE_SCORES.toList() + Rating.Source.entries.filter { it !in DEFAULT_TITLE_SCORES }

        /** "IMDB,RT_CRITIC": the saved form; an empty string means none, a missing one the default. */
        fun encodeScores(sources: Set<Rating.Source>): String = Rating.Source.entries.filter { it in sources }.joinToString(",") { it.name }

        fun decodeScores(value: String?): Set<Rating.Source>? = decodeOrder(value)?.toSet()

        /** The order, saved the same way; unknown names are skipped. */
        fun encodeOrder(order: List<Rating.Source>): String = order.distinct().joinToString(",") { it.name }

        fun decodeOrder(value: String?): List<Rating.Source>? = value?.split(',')?.mapNotNull { n ->
            Rating.Source.entries.firstOrNull { it.name == n }
        }?.distinct()

        /** Services from the most widely recognised down: the order stacked scores show in, and who wins a tie. */
        val BEST_ORDER = listOf(Rating.Source.IMDB, Rating.Source.RT_CRITIC, Rating.Source.TMDB, Rating.Source.RT_AUDIENCE)
    }
}

/** A media server as its poster badge shows it: [kind] is the factory kind ("plex", "silo"…). */
data class ServerBadgeLabel(val name: String, val type: String, val kind: String)

/** The media servers by source, provided only when there's more than one (for the server badge). */
val LocalServerLabels = staticCompositionLocalOf<Map<tv.halko.app.core.model.SourceId, ServerBadgeLabel>> { emptyMap() }

/**
 * Looks up the servers that have a title, the one it plays from first. Null where every badge shows just the title's
 * own server.
 */
val LocalServerHosts = staticCompositionLocalOf<tv.halko.app.data.catalog.ServerBadges?> { null }

/** Provided once at the top of the UI so every poster card reads the same choices. */
val LocalPosterOverlays = staticCompositionLocalOf { PosterOverlays() }
