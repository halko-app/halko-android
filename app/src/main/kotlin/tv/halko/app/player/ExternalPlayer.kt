// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/** A stream to hand to another video app. Positions are in the stream's own time. */
data class ExternalRequest(
    val url: String,
    val title: String?,
    val headers: Map<String, String> = emptyMap(),
    val startPositionMs: Long = 0,
    /** Sidecar subtitles (url, name), offered to apps that take them. */
    val subtitles: List<Pair<String, String>> = emptyList(),
)

/** Where another app stopped, when it said. */
data class ExternalResult(val positionMs: Long?, val durationMs: Long?, val finished: Boolean)

/**
 * Hand-off to another video app with Android's "open with". The extras follow the conventions VLC, MX Player and
 * Just Player share, so they start at the right spot, send the stream's headers and hand back where playback stopped.
 */
object ExternalPlayer {
    fun intent(request: ExternalRequest): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            // Most players register for video/* only, and detect HLS from the stream.
            setDataAndType(Uri.parse(request.url), "video/*")
            request.title?.let { putExtra("title", it) }
            if (request.startPositionMs > 0) putExtra("position", request.startPositionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            putExtra("return_result", true)
            if (request.headers.isNotEmpty()) putExtra("headers", request.headers.flatMap { listOf(it.key, it.value) }.toTypedArray())
            if (request.subtitles.isNotEmpty()) {
                putExtra("subs", request.subtitles.map { Uri.parse(it.first) }.toTypedArray())
                putExtra("subs.name", request.subtitles.map { it.second }.toTypedArray())
                putExtra("subtitles_location", request.subtitles.first().first)
            }
        }
    }

    /** VLC answers with `extra_position` / `extra_duration`; MX Player and Just Player with `position` / `duration`. */
    fun result(resultCode: Int, data: Intent?): ExternalResult {
        val extras = data?.extras
        fun number(vararg keys: String): Long? = keys.firstNotNullOfOrNull { key ->
            @Suppress("DEPRECATION")
            (extras?.get(key) as? Number)?.toLong()?.takeIf { it >= 0 }
        }
        val position = number("extra_position", "position")
        val duration = number("extra_duration", "duration")
        val finished = extras?.getString("end_by") == "playback_completion" ||
            (position != null && duration != null && duration > 0 && position >= duration - END_MARGIN_MS)
        return ExternalResult(position.takeIf { resultCode == Activity.RESULT_OK || it != null }, duration, finished)
    }

    private const val END_MARGIN_MS = 1_000L
}

/**
 * Opens [request] in another app once it's set, and passes back what that app reported; [onMissing] when no other
 * app can play video.
 */
@Composable
fun LaunchExternalPlayer(request: ExternalRequest?, onResult: (ExternalResult) -> Unit, onMissing: () -> Unit) {
    val result by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        result(ExternalPlayer.result(it.resultCode, it.data))
    }
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        try {
            launcher.launch(ExternalPlayer.intent(r))
        } catch (e: ActivityNotFoundException) {
            onMissing()
        }
    }
}
