// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.images

import android.app.ActivityManager
import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import coil3.request.crossfade
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/**
 * The app's one image loader. It shares Halko's HTTP client (one connection pool, the same timeouts), keeps a
 * fixed-size disk cache, and on low-RAM boxes decodes artwork at half the memory (RGB 565) with a smaller memory
 * cache and no crossfade.
 */
fun halkoImageLoader(context: Context, client: OkHttpClient): ImageLoader {
    val lowRam = (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
    return ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, if (lowRam) 0.15 else 0.25).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("images").toOkioPath())
                .maxSizeBytes(DISK_CACHE_BYTES)
                .build()
        }
        .crossfade(if (lowRam) 0 else CROSSFADE_MS)
        .allowRgb565(lowRam)
        .build()
}

private const val DISK_CACHE_BYTES = 256L * 1024 * 1024
private const val CROSSFADE_MS = 120
