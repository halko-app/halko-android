// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.sections

/** What a library holds, counted from the local catalogue, for [LibraryPlacer.suggest]. */
data class LibraryContents(
    val titles: Int,
    val kidsRated: Int,
    val adultRated: Int,
    val anime: Int,
    val sport: Int,
)

/** What made Halko suggest a library's place. */
enum class PlaceReason(val text: String) {
    NAME("from the library's name"),
    AGENT("its server reads it with an anime agent"),
    ADULT_RATINGS("most titles have adult ratings or genres"),
    KIDS_RATINGS("most titles have children's age ratings"),
    ANIME_GENRE("most titles are tagged Anime"),
    SPORT_GENRE("most titles are tagged Sport"),
    NONE("no sign it belongs in a section"),
}

/** A suggested section (null: Movies or TV Shows) and why. */
data class Suggestion(val section: RailSection?, val reason: PlaceReason)

/**
 * Suggests a side menu section for a library: its name first, then the server's hints (a Plex anime metadata
 * agent), then what it holds. Null means Movies or TV Shows.
 */
object LibraryPlacer {
    /** Words that put a library in Adult wherever they sit in its name ("Adult Animation" is Adult, not Kids). */
    private val ADULT_NAMES = listOf("adult", "adults", "xxx", "18+", "porn", "porno", "pornography", "erotic", "erotica", "nsfw", "hentai", "uncensored", "jav")

    private val NAMES: Map<String, RailSection> = buildMap {
        listOf("kids", "kid", "children", "childrens", "family", "cartoons", "cartoon", "animation", "animations", "animated").forEach { put(it, RailSection.KIDS) }
        put("anime", RailSection.ANIME)
        listOf("sport", "sports").forEach { put(it, RailSection.SPORT) }
        listOf("foreign", "world", "international", "indian", "india", "bollywood").forEach { put(it, RailSection.FOREIGN) }
        ADULT_NAMES.forEach { put(it, RailSection.ADULT) }
    }

    private val ANIME_AGENTS = listOf("hama", "anidb", "anilist")

    /** At least this many titles, and this share of them agreeing, for the contents to decide. */
    const val MIN_TITLES = 10
    const val SHARE = 0.8

    fun suggest(name: String, hint: String?, contents: LibraryContents?): RailSection? = explain(name, hint, contents).section

    /** [suggest] with what decided it, for settings to show. */
    fun explain(name: String, hint: String?, contents: LibraryContents?): Suggestion {
        byName(name)?.let { return Suggestion(it, PlaceReason.NAME) }
        val agent = hint?.lowercase()
        if (agent != null && ANIME_AGENTS.any { it in agent }) return Suggestion(RailSection.ANIME, PlaceReason.AGENT)
        val c = contents?.takeIf { it.titles >= MIN_TITLES } ?: return Suggestion(null, PlaceReason.NONE)
        fun most(n: Int) = n >= c.titles * SHARE
        return when {
            most(c.adultRated) -> Suggestion(RailSection.ADULT, PlaceReason.ADULT_RATINGS)
            most(c.kidsRated) -> Suggestion(RailSection.KIDS, PlaceReason.KIDS_RATINGS)
            most(c.anime) -> Suggestion(RailSection.ANIME, PlaceReason.ANIME_GENRE)
            most(c.sport) -> Suggestion(RailSection.SPORT, PlaceReason.SPORT_GENRE)
            else -> Suggestion(null, PlaceReason.NONE)
        }
    }

    private fun byName(name: String): RailSection? {
        val words = name.lowercase().replace("'", "").replace("’", "").split(Regex("[^a-z0-9+]+")).filter { it.isNotEmpty() }
        if (words.any { it in ADULT_NAMES }) return RailSection.ADULT
        return words.firstNotNullOfOrNull { NAMES[it] }
    }

    /** Counts a library's titles from their (age rating, genres). */
    fun contentsOf(titles: List<Pair<String?, List<String>>>): LibraryContents = LibraryContents(
        titles = titles.size,
        kidsRated = titles.count { (rating, _) -> isKidsRating(rating) },
        adultRated = titles.count { (rating, genres) -> isAdultRating(rating) || genres.any(::isAdultGenre) },
        anime = titles.count { (_, genres) -> genres.any(::isAnimeGenre) },
        sport = titles.count { (_, genres) -> genres.any(::isSportGenre) },
    )

    /** Children's age ratings, as servers report them (US, UK, Australia and similar). */
    private val KIDS_RATINGS = setOf("g", "pg", "tv-y", "tv-y7", "tv-y7-fv", "tv-g", "u", "uc", "pg-8", "p", "c", "all", "0", "6", "7", "kids", "children")
    private val ADULT_RATINGS = setOf("x", "xxx", "nc-17", "r18", "r18+", "x18+", "x18", "nc17", "r-18", "r 18", "adult", "aos")

    fun isKidsRating(rating: String?): Boolean = rating?.trim()?.lowercase()?.removePrefix("us/")?.removePrefix("gb/")?.removePrefix("au/") in KIDS_RATINGS
    fun isAdultRating(rating: String?): Boolean = rating?.trim()?.lowercase()?.removePrefix("us/")?.removePrefix("gb/")?.removePrefix("au/") in ADULT_RATINGS
    fun isAdultGenre(genre: String): Boolean = genre.trim().lowercase() in setOf("adult", "erotic", "erotica", "xxx", "porn", "pornography", "pornographic", "hentai")
    fun isAnimeGenre(genre: String): Boolean = genre.trim().equals("anime", ignoreCase = true)
    fun isSportGenre(genre: String): Boolean = genre.trim().lowercase() in setOf("sport", "sports")
}
