// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.Trailer

/** Plays a server trailer in Halko's player, or hands a YouTube one to the YouTube app (or a browser). */
@Composable
fun rememberTrailerOpener(onPlay: (MediaRef) -> Unit): (Trailer) -> Unit {
    val context = LocalContext.current
    return remember(context, onPlay) {
        { trailer ->
            when {
                trailer.ref != null -> onPlay(trailer.ref!!)
                trailer.youtubeId != null -> openYoutube(context, trailer.youtubeId!!)
            }
        }
    }
}

fun openYoutube(context: Context, id: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Install YouTube to watch trailers.", Toast.LENGTH_LONG).show()
    }
}
