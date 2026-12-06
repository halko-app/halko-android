// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.lists

import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType

data class ImportedList(val source: ListSource, val titles: List<ListedTitle>)

const val MAX_LIST_TITLES = 500

/**
 * Reads an exported list: IMDb's (a `Const` column of tt ids), Letterboxd's (`Name` and `Year`), or any CSV with IMDb
 * or TMDB id columns. Null when the file has none of these.
 */
fun parseListCsv(text: String): ImportedList? {
    val all = readCsv(text.removePrefix("\uFEFF"))
    // A list exported from a Letterboxd list page starts with a block about the list itself; its titles follow
    // their own header row.
    val rows = if (all.firstOrNull()?.firstOrNull()?.trim()?.lowercase()?.startsWith("letterboxd list export") == true) {
        all.drop(all.indexOfFirst { row -> row.any { it.trim().equals("position", ignoreCase = true) } }.takeIf { it > 0 } ?: return null)
    } else {
        all
    }
    if (rows.size < 2) return null
    val header = rows.first().map { it.trim().lowercase() }
    fun col(vararg names: String) = names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } }
    val imdb = col("const", "imdb", "imdb_id", "imdbid", "imdb id", "tconst")
    val tmdb = col("tmdb", "tmdb_id", "tmdbid", "tmdb id")
    val title = col("title", "name", "primarytitle")
    val year = col("year", "release year", "release_year", "startyear")
    val kind = col("title type", "titletype", "type", "mediatype")
    val letterboxd = col("letterboxd uri", "url").takeIf { "name" in header && imdb == null && tmdb == null }
    val source = when {
        imdb != null || tmdb != null -> ListSource.IMDB_FILE
        letterboxd != null && title != null -> ListSource.LETTERBOXD_FILE
        else -> return null
    }
    val titles = rows.drop(1).asSequence().mapNotNull { row ->
        fun at(i: Int?) = i?.let { row.getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() }
        val ids = ExternalIds(
            imdb = at(imdb)?.takeIf { it.startsWith("tt") },
            tmdb = at(tmdb)?.toLongOrNull()?.takeIf { it > 0 },
        )
        val name = at(title)
        if (source == ListSource.IMDB_FILE && ids.isEmpty) return@mapNotNull null
        if (source == ListSource.LETTERBOXD_FILE && name == null) return@mapNotNull null
        ListedTitle(typeOf(at(kind)), ids, name, at(year)?.take(4)?.toIntOrNull())
    }.take(MAX_LIST_TITLES).toList()
    return ImportedList(source, titles).takeIf { titles.isNotEmpty() }
}

private fun typeOf(kind: String?): MediaType {
    val k = kind?.lowercase()?.replace(" ", "")?.replace("-", "") ?: return MediaType.MOVIE
    return if (k.startsWith("tv") && "movie" !in k && "special" !in k && "short" !in k || k == "show" || k == "series") MediaType.SHOW else MediaType.MOVIE
}

/** RFC 4180 CSV: quoted fields with doubled quotes, commas and line breaks inside them, CRLF or LF line ends. */
internal fun readCsv(text: String): List<List<String>> {
    val rows = ArrayList<List<String>>()
    var row = ArrayList<String>()
    val field = StringBuilder()
    var quoted = false
    var i = 0
    fun endField() { row += field.toString(); field.setLength(0) }
    fun endRow() { endField(); if (row.any { it.isNotEmpty() }) rows += row; row = ArrayList() }
    while (i < text.length) {
        val c = text[i]
        when {
            quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
            c == '"' -> quoted = !quoted
            quoted -> field.append(c)
            c == ',' -> endField()
            c == '\r' -> Unit
            c == '\n' -> endRow()
            else -> field.append(c)
        }
        i++
    }
    if (field.isNotEmpty() || row.isNotEmpty()) endRow()
    return rows
}
