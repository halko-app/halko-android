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
    SAME_NAME("a library with the same name is placed there"),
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

    /** Words for Kids, Anime and Sport: more specific than where a film is from, so they win over [FOREIGN_NAMES]. */
    private val NAMES: Map<String, RailSection> = buildMap {
        listOf("kids", "kid", "children", "childrens", "family", "cartoons", "cartoon", "animation", "animations", "animated").forEach { put(it, RailSection.KIDS) }
        put("anime", RailSection.ANIME)
        listOf("sport", "sports").forEach { put(it, RailSection.SPORT) }
    }

    /**
     * Words that say a library holds films or shows from elsewhere, each with the language it stands for (null when it
     * is a place or a style, not one language). A word for the viewer's own language doesn't count: a French
     * speaker's "French" library is not foreign to them.
     */
    private val FOREIGN_NAMES: Map<String, String?> = buildMap {
        listOf("foreign", "world", "international", "indian", "bollywood", "nollywood", "european", "asian", "african", "latin",
            "nordic", "scandinavian", "telenovela", "telenovelas", "kdrama", "jdrama", "cdrama", "subtitled", "subbed").forEach { put(it, null) }
        mapOf(
            "hindi" to "hi", "tamil" to "ta", "telugu" to "te", "malayalam" to "ml", "kannada" to "kn", "bengali" to "bn",
            "punjabi" to "pa", "urdu" to "ur", "marathi" to "mr", "india" to "hi", "korean" to "ko", "korea" to "ko",
            "japanese" to "ja", "japan" to "ja", "chinese" to "zh", "mandarin" to "zh", "cantonese" to "zh", "taiwanese" to "zh",
            "china" to "zh", "thai" to "th", "thailand" to "th", "vietnamese" to "vi", "filipino" to "tl", "tagalog" to "tl",
            "indonesian" to "id", "malay" to "ms", "french" to "fr", "france" to "fr", "german" to "de", "germany" to "de",
            "spanish" to "es", "spain" to "es", "mexican" to "es", "italian" to "it", "italy" to "it", "portuguese" to "pt",
            "brazilian" to "pt", "brazil" to "pt", "dutch" to "nl", "swedish" to "sv", "norwegian" to "no", "danish" to "da",
            "finnish" to "fi", "icelandic" to "is", "polish" to "pl", "czech" to "cs", "hungarian" to "hu", "romanian" to "ro",
            "russian" to "ru", "russia" to "ru", "ukrainian" to "uk", "turkish" to "tr", "turkey" to "tr", "greek" to "el",
            "hebrew" to "he", "israeli" to "he", "arabic" to "ar", "persian" to "fa", "iranian" to "fa",
        ).forEach { (word, language) -> put(word, language) }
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

    /**
     * The section a name points to: an adult word wins, then Kids, Anime and Sport, then a word for somewhere else.
     * [viewerLanguage] is the viewer's own language code, whose words don't count as foreign.
     */
    internal fun byName(name: String, viewerLanguage: String = java.util.Locale.getDefault().language): RailSection? {
        val words = words(name)
        if (words.any { it in ADULT_NAMES }) return RailSection.ADULT
        words.firstNotNullOfOrNull { NAMES[it] }?.let { return it }
        val own = ownLanguage(viewerLanguage)
        val foreign = words.any { it in FOREIGN_NAMES && FOREIGN_NAMES[it] != own }
        return if (foreign) RailSection.FOREIGN else null
    }

    /** Android and Java still give some languages their old codes; the name list uses the current ones. */
    private fun ownLanguage(code: String): String = when (code) {
        "nb", "nn" -> "no"
        "iw" -> "he"
        "in" -> "id"
        "fil" -> "tl"
        else -> code
    }

    private fun words(name: String): List<String> = name.lowercase().replace("'", "").replace("’", "")
        .replace("k-drama", "kdrama").replace("j-drama", "jdrama").replace("c-drama", "cdrama")
        .replace(Regex("non[- ]english"), "foreign")
        .split(Regex("[^a-z0-9+]+")).filter { it.isNotEmpty() }

    /** Words that only say what kind of library it is, or its picture quality ("TV Shows 4K"). */
    private val PLAIN_WORDS = setOf(
        "movies", "movie", "films", "film", "tv", "shows", "show", "series", "television", "tvshows",
        "4k", "uhd", "hd", "fhd", "sd", "hdr", "dv", "1080p", "2160p", "720p", "remux",
    )

    /**
     * The sections that libraries placed by hand lend to other servers' libraries of the same name: (name, section) for
     * each placed library gives same-name key to section, where every placed copy agrees. Adults is never lent, and
     * nor is a plain name such as "Movies" or "TV Shows 4K", which says nothing about what the library holds.
     */
    fun sameNamePlaces(placed: List<Pair<String, RailSection>>): Map<String, RailSection> =
        placed.map { (name, section) -> sameNameKey(name) to section }
            .filter { (key, section) -> section != RailSection.ADULT && key.split(' ').any { it.isNotEmpty() && it !in PLAIN_WORDS } }
            .groupBy({ it.first }, { it.second })
            .mapNotNull { (key, sections) -> sections.distinct().singleOrNull()?.let { key to it } }
            .toMap()

    /** A library's name reduced to what two servers' copies of it share. */
    fun sameNameKey(name: String): String = name.lowercase().replace("'", "").replace("’", "")
        .split(Regex("[^\\p{L}\\p{N}+]+")).filter { it.isNotEmpty() }.joinToString(" ")

    /** Counts a library's titles from their (age rating, genres). */
    fun contentsOf(titles: List<Pair<String?, List<String>>>): LibraryContents = LibraryContents(
        titles = titles.size,
        kidsRated = titles.count { (rating, _) -> isKidsRating(rating) },
        adultRated = titles.count { (rating, genres) -> isAdultRating(rating) || genres.any(::isAdultGenre) },
        anime = titles.count { (_, genres) -> genres.any(::isAnimeGenre) },
        sport = titles.count { (_, genres) -> genres.any(::isSportGenre) },
    )

    /** Children's age ratings, as servers report them (US, UK, Australia and similar). */
    fun isKidsRating(rating: String?): Boolean = tv.halko.app.core.model.AgeRatings.isKids(rating)
    fun isAdultRating(rating: String?): Boolean = tv.halko.app.core.model.AgeRatings.isAdult(rating)
    fun isAdultGenre(genre: String): Boolean = genre.trim().lowercase() in setOf("adult", "erotic", "erotica", "xxx", "porn", "pornography", "pornographic", "hentai")
    fun isAnimeGenre(genre: String): Boolean = genre.trim().equals("anime", ignoreCase = true)
    fun isSportGenre(genre: String): Boolean = genre.trim().lowercase() in setOf("sport", "sports")
}
