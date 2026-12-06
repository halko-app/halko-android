// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.tv

import android.app.SearchManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.BaseColumns
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import tv.halko.app.HalkoApplication
import tv.halko.app.core.model.MediaType
import tv.halko.app.ui.navigation.DeepLinks

/**
 * Launcher and voice search results from Halko: titles on your servers and live channels, each opening in
 * Halko. Launchers that show app results query this as you type; the answer is capped at a few seconds.
 */
class SearchSuggestionsProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val cursor = MatrixCursor(COLUMNS)
        val q = (selectionArgs?.firstOrNull() ?: uri.lastPathSegment)?.trim().orEmpty()
        if (q.length < 2 || q == SearchManager.SUGGEST_URI_PATH_QUERY) return cursor
        val context = context ?: return cursor
        val container = (context.applicationContext as HalkoApplication).container
        val limit = uri.getQueryParameter(SearchManager.SUGGEST_PARAMETER_LIMIT)?.toIntOrNull() ?: MAX_RESULTS
        val (titles, channels) = runBlocking {
            withTimeoutOrNull(TIMEOUT_MS) {
                container.started.await()
                coroutineScope {
                    val titles = async { container.search.library(q) }
                    val channels = async { container.search.channels(q) }
                    titles.await() to channels.await()
                }
            }
        } ?: return cursor
        var id = 0L
        titles.take(limit).forEach { item ->
            val episode = item.type == MediaType.EPISODE
            cursor.addRow(
                arrayOf<Any?>(
                    id++,
                    if (episode) item.showTitle ?: item.title else item.title,
                    if (episode) item.title else item.year?.toString(),
                    item.artwork.poster?.let { ArtworkProvider.publicUri(context, it).toString() },
                    DeepLinks.item(item.ref),
                    if (item.type == MediaType.MOVIE) "video/mp4" else "video/x-tv-episode",
                    item.year,
                    item.runtimeMs,
                ),
            )
        }
        channels.take((limit - titles.size).coerceAtLeast(MIN_CHANNELS)).forEach { channel ->
            cursor.addRow(
                arrayOf<Any?>(
                    id++,
                    channel.name,
                    "Live TV",
                    channel.logo?.let { ArtworkProvider.publicUri(context, it).toString() },
                    DeepLinks.channel(channel.playlist.value, channel.id),
                    "video/x-live",
                    null,
                    null,
                ),
            )
        }
        return cursor
    }

    override fun getType(uri: Uri) = SearchManager.SUGGEST_MIME_TYPE
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    private companion object {
        const val MAX_RESULTS = 12
        const val MIN_CHANNELS = 4
        const val TIMEOUT_MS = 4_000L
        val COLUMNS = arrayOf(
            BaseColumns._ID,
            SearchManager.SUGGEST_COLUMN_TEXT_1,
            SearchManager.SUGGEST_COLUMN_TEXT_2,
            SearchManager.SUGGEST_COLUMN_RESULT_CARD_IMAGE,
            SearchManager.SUGGEST_COLUMN_INTENT_DATA,
            SearchManager.SUGGEST_COLUMN_CONTENT_TYPE,
            SearchManager.SUGGEST_COLUMN_PRODUCTION_YEAR,
            SearchManager.SUGGEST_COLUMN_DURATION,
        )
    }
}
