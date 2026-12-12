// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.core.model

/** The classification systems Halko can write properly. Anything else is [OTHER], shown as tidy text. */
enum class RatingBoard(val displayName: String) {
    /** Australian Classification Board. */
    ACB("Australia"),

    /** British Board of Film Classification. */
    BBFC("United Kingdom"),

    /** The American film ratings. */
    MPA("United States, film"),

    /** The American television ratings. */
    US_TV("United States, television"),
    OTHER(""),
}

/** One age rating, read: the board it belongs to and how it is properly written ("MA 15+", not "au/MA15+"). */
data class AgeRating(val board: RatingBoard, val label: String)

/**
 * Reads the age ratings servers send. They come in many shapes ("PG-13", "TV-MA", "gb/15", "au/MA15+", "MA 15+", "DE-16",
 * "Not Rated"), and a bare "PG" belongs to no board in particular. One place understands them, so what is shown, what a filter
 * groups and what a kids' library check believes all agree.
 *
 * A rating written with a country ("au/MA15+") is read as that country's board. A bare rating several boards share ("G",
 * "PG") is read as the viewer's country's board when that board has the level, and otherwise as the first board that does, in
 * the order United States, United Kingdom, Australia. Nothing here converts one board's rating into another's.
 */
object AgeRatings {
    /**
     * [raw] as a server wrote it and [country] as a two-letter code ("AU", "GB", "US"), or null for no preference.
     * Returns null for no rating at all: blank, "Not Rated", "NR", "Unrated" and the like.
     */
    fun read(raw: String?, country: String? = null): AgeRating? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.equals("N/A", ignoreCase = true)) return null
        val (prefix, body) = splitPrefix(text)
        val key = keyOf(body)
        if (key.isEmpty() || key in NOT_RATED) return null

        when (prefix) {
            "AU" -> return australian(key, explicit = true) ?: other(body, prefix)
            "GB" -> return british(key) ?: other(body, prefix)
            "US" -> return american(key) ?: other(body, prefix)
        }
        if (prefix != null) return other(body, prefix)

        // Bare: the ratings only one board uses first, then the shared ones in the viewer's country's order.
        unambiguous(key)?.let { return it }
        val boards = when (country?.uppercase()) {
            "AU" -> listOf(AU, US, GB)
            "GB", "UK" -> listOf(GB, US, AU)
            else -> listOf(US, GB, AU)
        }
        for (board in boards) board(key)?.let { return it }
        return other(body, null)
    }

    /** How old an audience a rating is for, from 0 (anyone) to 3 (adults); null when it says nothing. */
    fun maturity(raw: String?): Int? {
        val rating = read(raw) ?: return null
        // Other boards may add a prefix to the label. Keep recognising bare ages such as de/16.
        val text = if (rating.board == RatingBoard.OTHER) {
            // "de/16" or "DE-16": the country goes, the age stays.
            raw.orEmpty().substringAfterLast('/').replace(Regex("^[A-Za-z]{2}-(?=\\d)"), "")
        } else rating.label
        val r = keyOf(text).replace("+", "")
        return when (r) {
            "G", "U", "TVY", "TVG", "TVY7", "P", "C", "ALL", "0", "E" -> 0
            "PG", "TVPG", "6", "7", "8", "9", "10" -> 1
            "M", "PG13", "TV14", "12", "12A", "13", "14", "15" -> 2
            "R", "MA15", "TVMA", "NC17", "R18", "X18", "16", "17", "18" -> ADULT
            else -> null
        }
    }

    /** Rated for grown-ups: R, TV-MA, MA 15+ and above. */
    fun isGrownUp(raw: String?): Boolean = maturity(raw) == ADULT

    /** Children's ratings, as servers report them. */
    fun isKids(raw: String?): Boolean = bareText(raw)?.replace(" ", "") in KIDS

    /** Ratings that mean adults only, as servers report them. */
    fun isAdult(raw: String?): Boolean = bareText(raw)?.replace(" ", "") in ADULT_ONLY

    /** The facet a filter groups a rating under: how it reads properly, or the server's own text when it is not understood. */
    fun facet(raw: String?, country: String? = null): String? = read(raw, country)?.label

    private const val ADULT = 3

    private val NOT_RATED = setOf("NR", "NOTRATED", "UNRATED", "NA", "NONE", "APPROVED", "PASSED", "REVOKED")

    private val KIDS = setOf("g", "pg", "tv-y", "tv-y7", "tv-y7-fv", "tv-g", "u", "uc", "pg-8", "p", "c", "all", "0", "6", "7", "kids", "children")
    private val ADULT_ONLY = setOf("x", "xxx", "nc-17", "r18", "r18+", "x18+", "x18", "nc17", "r-18", "adult", "aos")

    private fun bareText(raw: String?): String? =
        raw?.trim()?.lowercase()?.removePrefix("us/")?.removePrefix("gb/")?.removePrefix("au/")

    /** "au/MA15+" is ("AU", "MA15+"); "TV-MA" and "NC-17" have no country in front. */
    private fun splitPrefix(text: String): Pair<String?, String> {
        val slash = text.indexOf('/')
        if (slash in 1..3) return countryCode(text.substring(0, slash)) to text.substring(slash + 1).trim()
        // A dash only counts for the boards' own prefixes: "AU-MA 15+" and "DE-16", but not "TV-14" or "NC-17".
        if (text.length > 3 && text[2] == '-' && text.substring(0, 2).uppercase() in DASH_PREFIXES) {
            return countryCode(text.substring(0, 2)) to text.substring(3).trim()
        }
        return null to text
    }

    private fun countryCode(text: String): String = text.uppercase().let { if (it == "UK") "GB" else it }

    private val DASH_PREFIXES = setOf("AU", "GB", "UK", "US", "DE", "FR", "NZ", "CA", "IE")

    /** Spaces, dashes and case do not matter ("MA 15+", "ma15+"); the plus sign does ("R18+" is not "R18"). */
    private fun keyOf(body: String): String = body.uppercase().replace(" ", "").replace("-", "").replace("_", "")

    /** Ratings only one board writes this way. */
    private fun unambiguous(key: String): AgeRating? = when (key) {
        "PG13", "NC17" -> american(key)
        "TVY", "TVY7", "TVY7FV", "TVG", "TVPG", "TV14", "TVMA" -> american(key)
        "M", "M15+", "MA", "MA15", "MA15+", "R18+", "X18+" -> australian(key, explicit = false)
        "12A", "R18" -> british(key)
        else -> null
    }

    private val AU: (String) -> AgeRating? = { australian(it, explicit = false) }
    private val GB: (String) -> AgeRating? = { british(it) }
    private val US: (String) -> AgeRating? = { american(it) }

    /** [explicit]: the rating said it is Australian, so the shorthand "R" and "18+" can be read as R 18+. */
    private fun australian(key: String, explicit: Boolean): AgeRating? {
        val label = when (key) {
            "G" -> "G"
            "PG" -> "PG"
            "M", "M15+", "M15" -> "M"
            "MA", "MA15", "MA15+" -> "MA 15+"
            "R18+" -> "R 18+"
            "X18+" -> "X 18+"
            "R", "R18", "18+", "18" -> if (explicit) "R 18+" else null
            "X", "X18" -> if (explicit) "X 18+" else null
            "P", "C" -> if (explicit) key else null
            else -> null
        } ?: return null
        return AgeRating(RatingBoard.ACB, label)
    }

    private fun british(key: String): AgeRating? {
        val label = when (key) {
            "U", "PG", "12A", "12", "15", "18", "R18" -> key
            else -> null
        } ?: return null
        return AgeRating(RatingBoard.BBFC, label)
    }

    private fun american(key: String): AgeRating? {
        val film = when (key) {
            "G", "PG", "R" -> key
            "PG13" -> "PG-13"
            "NC17" -> "NC-17"
            else -> null
        }
        if (film != null) return AgeRating(RatingBoard.MPA, film)
        val tv = when (key) {
            "TVY" -> "TV-Y"
            "TVY7", "TVY7FV" -> "TV-Y7"
            "TVG" -> "TV-G"
            "TVPG" -> "TV-PG"
            "TV14" -> "TV-14"
            "TVMA" -> "TV-MA"
            else -> null
        } ?: return null
        return AgeRating(RatingBoard.US_TV, tv)
    }

    /** A rating from a board Halko has no badge for, or a level it doesn't know: its own text, tidied. */
    private fun other(body: String, prefix: String?): AgeRating? {
        val trimmed = body.trim()
        val bare = trimmed.trimStart('+', '-')
        // "-16" and "+16" say an age; "16+" is how that reads.
        val text = if (bare != trimmed && bare.isNotEmpty() && bare.all { it.isDigit() }) "$bare+" else bare
        if (text.isEmpty()) return null
        val label = when (prefix) {
            "DE" -> "FSK $text"
            "AU", "GB", "US", null -> text
            else -> "$prefix $text"
        }
        return AgeRating(RatingBoard.OTHER, label)
    }
}
