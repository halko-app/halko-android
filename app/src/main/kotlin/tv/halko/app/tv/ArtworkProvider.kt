// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.tv

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import tv.halko.app.HalkoApplication
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/**
 * Serves artwork to the system launcher for the Watch Next row.
 *
 * Server image URLs can carry credentials (Plex puts the token in the URL), so they
 * never leave Halko: the launcher only sees content://…/artwork/<hash>, and Halko
 * fetches and caches the image itself. Only registered hashes are served.
 */
class ArtworkProvider : ContentProvider() {

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        val hash = uri.lastPathSegment?.takeIf { it.matches(HASH) } ?: throw FileNotFoundException()
        val url = registry(ctx).getString(hash, null) ?: throw FileNotFoundException()
        val file = File(File(ctx.cacheDir, "artwork").apply { mkdirs() }, "$hash.img")
        if (!file.exists() || file.length() == 0L) {
            val client = (ctx.applicationContext as HalkoApplication).container.httpClient
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw FileNotFoundException()
                val tmp = File(file.parentFile, "$hash.tmp")
                tmp.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                tmp.renameTo(file)
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/*"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private val HASH = Regex("[0-9a-f]{40}")

        private fun registry(context: Context) = context.getSharedPreferences("artwork_registry", Context.MODE_PRIVATE)

        /** Registers [url] and returns the opaque content URI the launcher may load. */
        fun publicUri(context: Context, url: String): Uri {
            val hash = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
            registry(context).edit().putString(hash, url).apply()
            return Uri.parse("content://${context.packageName}.artwork/artwork/$hash")
        }
    }
}
