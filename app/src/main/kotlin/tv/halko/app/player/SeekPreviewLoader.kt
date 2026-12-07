// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import tv.halko.app.provider.SeekPreviews
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Loads seek-bar preview frames for a playing file. A BIF index is downloaded once and its JPEG frames decoded as
 * needed; sprite sheets are fetched per sheet and the thumbnail cut out of it. Recently shown frames are cached.
 */
class SeekPreviewLoader(private val client: OkHttpClient, private val previews: SeekPreviews) {
    private val frames = LruCache<Int, ImageBitmap>(FRAME_CACHE)
    private val lock = Mutex()
    private var bif: BifIndex? = null
    private val sheets = LruCache<Int, BitmapRegionDecoder>(SHEET_CACHE)
    private var failed = false

    /** The frame index for a player position, so callers only reload when the picture would change. */
    fun frameIndex(positionMs: Long): Int? {
        val mediaMs = positionMs + previews.timelineOffsetMs
        return when (previews) {
            is SeekPreviews.Sheets -> sheetFrame(mediaMs, previews.intervalMs, previews.count)
            is SeekPreviews.Bif -> bif?.frameAt(mediaMs) ?: (mediaMs / BIF_DEFAULT_INTERVAL_MS).toInt()
        }
    }

    suspend fun frame(positionMs: Long): ImageBitmap? = withContext(Dispatchers.IO) {
        if (failed) return@withContext null
        // The failure is noted while the lock is held, so a request already waiting doesn't fetch the file again.
        lock.withLock {
            if (failed) return@withLock null
            try {
                val index = frameIndex(positionMs) ?: return@withLock null
                frames.get(index)?.let { return@withLock it }
                val bitmap = when (previews) {
                    is SeekPreviews.Sheets -> cut(previews, index)
                    is SeekPreviews.Bif -> bifFrame(previews, positionMs + previews.timelineOffsetMs)
                }?.asImageBitmap()
                bitmap?.also { frames.put(index, it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // No previews this time (expired links, server offline, a bad file); the seek bar just shows the time.
                failed = true
                null
            } catch (e: OutOfMemoryError) {
                // A picture isn't worth closing the player for.
                failed = true
                bif = null
                frames.evictAll()
                sheets.evictAll()
                null
            }
        }
    }

    private fun bifFrame(p: SeekPreviews.Bif, mediaMs: Long): Bitmap? {
        val index = bif ?: BifIndex.parse(download(p.url)).also { bif = it }
        val (from, to) = index.range(index.frameAt(mediaMs) ?: return null) ?: return null
        return BitmapFactory.decodeByteArray(index.data, from, to - from)
    }

    @Suppress("DEPRECATION") // newInstance(ByteArray, …) replaced only in API 31; minSdk is 28.
    private fun cut(p: SeekPreviews.Sheets, index: Int): Bitmap? {
        val cell = sheetCell(index, p.columns, p.rows, p.width, p.height)
        val decoder = sheets.get(cell.sheet) ?: run {
            val url = p.urls.getOrNull(cell.sheet) ?: return null
            val bytes = download(url)
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false).also { sheets.put(cell.sheet, it) }
        }
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        return decoder.decodeRegion(Rect(cell.x, cell.y, cell.x + p.width, cell.y + p.height), options)
    }

    private fun download(url: String): ByteArray {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Previews: HTTP ${response.code}")
            val limit = byteLimit(Runtime.getRuntime().maxMemory())
            if (response.body.contentLength() > limit) throw IOException("Previews: too large for this device")
            return readUpTo(response.body.source(), limit)
        }
    }

    data class Cell(val sheet: Int, val x: Int, val y: Int)

    /** A parsed BIF file: frame timestamps and where each JPEG sits in [data]. */
    class BifIndex(val data: ByteArray, private val timestampsMs: LongArray, private val offsets: IntArray) {
        /** The last frame at or before [mediaMs]. */
        fun frameAt(mediaMs: Long): Int? {
            if (timestampsMs.isEmpty()) return null
            var lo = 0
            var hi = timestampsMs.size - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (timestampsMs[mid] <= mediaMs) lo = mid else hi = mid - 1
            }
            return lo
        }

        fun range(frame: Int): Pair<Int, Int>? {
            if (frame !in timestampsMs.indices) return null
            val from = offsets[frame]
            val to = offsets.getOrNull(frame + 1) ?: return null
            return (from to to).takeIf { to in (from + 1)..data.size }
        }

        companion object {
            private val MAGIC = byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0d, 0x0a, 0x1a, 0x0a)

            /** BIF: an 8-byte magic, version, frame count and interval, then from byte 64 (timestamp, offset) pairs. */
            fun parse(data: ByteArray): BifIndex {
                if (data.size < 64 || !data.copyOfRange(0, 8).contentEquals(MAGIC)) throw IOException("Not a BIF file")
                val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                val interval = buffer.getInt(16).toLong().takeIf { it > 0 } ?: 1000L
                val times = ArrayList<Long>()
                val offsets = ArrayList<Int>()
                var at = 64
                while (at + 8 <= data.size) {
                    val stamp = buffer.getInt(at)
                    val offset = buffer.getInt(at + 4)
                    offsets += offset
                    // The table ends with 0xFFFFFFFF and the end-of-data offset.
                    if (stamp == -1) break
                    times += (stamp.toLong() and 0xFFFFFFFFL) * interval
                    at += 8
                }
                return BifIndex(data, times.toLongArray(), offsets.toIntArray())
            }
        }
    }

    companion object {
        private const val FRAME_CACHE = 40
        private const val SHEET_CACHE = 3
        private const val BIF_DEFAULT_INTERVAL_MS = 10_000L

        /**
         * The largest preview file to hold in memory: a sixth of what the app may use, between 24 and 96 MB. A whole
         * film's index is kept for as long as it plays, beside the player's read-ahead.
         */
        fun byteLimit(maxHeapBytes: Long): Long = (maxHeapBytes / 6).coerceIn(24L * 1024 * 1024, 96L * 1024 * 1024)

        /** All of [source], or an [IOException] once it proves longer than [limit]. */
        fun readUpTo(source: okio.BufferedSource, limit: Long): ByteArray {
            if (source.request(limit + 1)) throw IOException("Previews: too large for this device")
            return source.readByteArray()
        }

        fun sheetFrame(mediaMs: Long, intervalMs: Long, count: Int): Int? {
            if (intervalMs <= 0 || count <= 0 || mediaMs < 0) return null
            return (mediaMs / intervalMs).toInt().coerceAtMost(count - 1)
        }

        /** Thumbnails fill each sheet left to right, top to bottom. */
        fun sheetCell(index: Int, columns: Int, rows: Int, width: Int, height: Int): Cell {
            val perSheet = columns * rows
            val within = index % perSheet
            return Cell(sheet = index / perSheet, x = (within % columns) * width, y = (within / columns) * height)
        }
    }
}
