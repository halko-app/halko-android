// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.smart

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

@Serializable
enum class TitleRule(val label: String) { BOTH("Films and shows"), FILMS("Films"), SHOWS("Shows") }

@Serializable
enum class WatchRule(val label: String) { ANY("Any"), UNWATCHED("Unwatched"), IN_PROGRESS("Part-watched"), WATCHED("Watched") }

@Serializable
enum class QualityRule(val label: String) { ANY("Any"), UHD("4K only"), FHD("1080p and up"), BELOW_UHD("Below 4K") }

@Serializable
enum class PictureRule(val label: String) { ANY("Any"), HDR("HDR of any kind"), DOLBY_VISION("Dolby Vision") }

@Serializable
enum class SmartSort(val label: String) {
    ADDED("Recently added"), RELEASED("Newest release"), SCORE("Highest score"), TITLE("Title"), RANDOM("Shuffled daily")
}

/**
 * A Home row made from rules, answered from the local catalogue so it covers every server at once. Every rule left
 * at its default lets everything through.
 */
@Serializable
data class SmartList(
    val id: String,
    val name: String,
    val titles: TitleRule = TitleRule.BOTH,
    val watch: WatchRule = WatchRule.ANY,
    val quality: QualityRule = QualityRule.ANY,
    val picture: PictureRule = PictureRule.ANY,
    val atmos: Boolean = false,
    val subtitles: Boolean = false,
    /** Any one of these. */
    val genres: Set<String> = emptySet(),
    /** None of these. */
    val excludedGenres: Set<String> = emptySet(),
    val decade: Int? = null,
    /** Released this year or in the [releasedWithinYears] - 1 before it. */
    val releasedWithinYears: Int? = null,
    /** Highest score of at least this, out of 10. */
    val minScore: Int? = null,
    val contentRatings: Set<String> = emptySet(),
    val maxMinutes: Int? = null,
    val addedWithinDays: Int? = null,
    /** One server's id; null for all. */
    val server: String? = null,
    val sort: SmartSort = SmartSort.ADDED,
    val limit: Int = DEFAULT_LIMIT,
) {
    companion object {
        const val DEFAULT_LIMIT = 30
        val LIMITS = listOf(15, 30, 60, 100)
        val SCORES = listOf(null, 5, 6, 7, 8, 9)
        val LENGTHS = listOf(null, 30, 60, 90, 120, 150)
        val ADDED_DAYS = listOf(null, 7, 30, 90, 365)
        val RELEASE_YEARS = listOf(null, 1, 2, 5, 10)

        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun encode(lists: List<SmartList>): String = json.encodeToString(ListSerializer(serializer()), lists)

        fun decode(value: String?): List<SmartList> {
            if (value == null) return emptyList()
            val entries = runCatching { json.parseToJsonElement(value) }.getOrNull() as? JsonArray ?: return emptyList()
            return entries.mapNotNull { runCatching { json.decodeFromJsonElement(serializer(), it) }.getOrNull() }
        }

        /** [lists] with those kept to server [old] kept to [new] instead, for a server whose id has changed. */
        fun renameServer(lists: List<SmartList>, old: String, new: String): List<SmartList> =
            lists.map { if (it.server == old) it.copy(server = new) else it }

        /** [wanted], numbered when another list already has it. */
        fun uniqueName(wanted: String, others: List<SmartList>): String {
            val taken = others.mapTo(HashSet()) { it.name.lowercase() }
            if (wanted.lowercase() !in taken) return wanted
            return generateSequence(2) { it + 1 }.map { "$wanted $it" }.first { it.lowercase() !in taken }
        }

        /** Ready-made lists to start from; each is added with a new id. */
        val PRESETS: List<SmartList> = listOf(
            SmartList("", "Unwatched 4K", titles = TitleRule.FILMS, watch = WatchRule.UNWATCHED, quality = QualityRule.UHD),
            SmartList("", "Top rated, unwatched", watch = WatchRule.UNWATCHED, minScore = 8, sort = SmartSort.SCORE),
            SmartList("", "New this month", watch = WatchRule.UNWATCHED, addedWithinDays = 30),
            SmartList("", "Dolby Vision", picture = PictureRule.DOLBY_VISION),
            SmartList("", "Dolby Atmos", atmos = true),
            SmartList("", "Under 90 minutes", titles = TitleRule.FILMS, watch = WatchRule.UNWATCHED, maxMinutes = 90, sort = SmartSort.RANDOM),
            SmartList("", "Surprise me", watch = WatchRule.UNWATCHED, minScore = 7, sort = SmartSort.RANDOM),
            SmartList("", "Watch again", watch = WatchRule.WATCHED, minScore = 8, sort = SmartSort.RANDOM),
        )
    }
}
