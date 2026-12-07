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
import java.io.InputStream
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
        val url = registry(ctx).getString(hash, null)?.let(ArtworkRegistry::urlOf) ?: throw FileNotFoundException()
        val file = File(artworkDir(ctx).apply { mkdirs() }, "$hash.img")
        if (!file.exists() || file.length() == 0L) {
            val client = (ctx.applicationContext as HalkoApplication).container.httpClient
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw FileNotFoundException()
                if (!ArtworkRegistry.save(file, response.body.byteStream())) throw FileNotFoundException()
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

        private fun artworkDir(context: Context) = File(context.cacheDir, "artwork")

        /**
         * Registers [url] and returns the opaque content URI the launcher may load. An entry is written again only
         * once a day, and the oldest are dropped (with their images) when the registry is full.
         */
        fun publicUri(context: Context, url: String): Uri {
            val hash = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
            val prefs = registry(context)
            val now = System.currentTimeMillis()
            synchronized(this) {
                val current = prefs.getString(hash, null)
                if (ArtworkRegistry.needsWrite(current, url, now)) {
                    val editor = prefs.edit().putString(hash, ArtworkRegistry.entry(url, now))
                    if (current == null) {
                        @Suppress("UNCHECKED_CAST")
                        val entries = (prefs.all as Map<String, Any?>).mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
                        ArtworkRegistry.overflow(entries, ArtworkRegistry.MAX_ENTRIES - 1).forEach { old ->
                            editor.remove(old)
                            File(artworkDir(context), "$old.img").delete()
                        }
                    }
                    editor.apply()
                }
            }
            return Uri.parse("content://${context.packageName}.artwork/artwork/$hash")
        }
    }
}

/**
 * The artwork registry's entries ("<registered at>|<url>"; older entries are the bare URL) and the image cache's
 * writes, kept apart from Android so they can be tested.
 */
internal object ArtworkRegistry {
    /** Enough for the Watch Next row and a good run of launcher searches. */
    const val MAX_ENTRIES = 400
    /** How long an entry goes without being written again; Watch Next refreshes its entries at each publish. */
    const val REFRESH_MS = 24 * 60 * 60_000L

    private val STAMPED = Regex("""^(\d+)\|(.*)$""", RegexOption.DOT_MATCHES_ALL)

    fun entry(url: String, now: Long) = "$now|$url"

    fun urlOf(value: String): String = STAMPED.matchEntire(value)?.groupValues?.get(2) ?: value

    fun registeredAt(value: String): Long = STAMPED.matchEntire(value)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    fun needsWrite(current: String?, url: String, now: Long): Boolean =
        current == null || urlOf(current) != url || now - registeredAt(current) > REFRESH_MS

    /** The keys to drop, oldest first, so that at most [max] entries remain. */
    fun overflow(entries: Map<String, String>, max: Int): List<String> {
        val extra = entries.size - max
        if (extra <= 0) return emptyList()
        return entries.entries.sortedBy { registeredAt(it.value) }.take(extra).map { it.key }
    }

    /**
     * Writes [input] to [target] through a temporary file of its own, so two loads of the same image can't mix
     * their bytes. An empty image isn't kept. False when nothing was written.
     */
    fun save(target: File, input: InputStream): Boolean {
        val tmp = File.createTempFile("${target.name}.", ".tmp", target.parentFile)
        try {
            tmp.outputStream().use { out -> input.copyTo(out) }
            return tmp.length() > 0 && (tmp.renameTo(target) || target.exists())
        } finally {
            tmp.delete()
        }
    }
}
