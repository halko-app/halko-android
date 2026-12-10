// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import tv.halko.app.R

/**
 * The launch screen on the TV, drawn by the app: Android TV does not show the system launch screen, so the black
 * window would go straight to a half-drawn Home. It uses the default theme's black and the animated logo, with a faint
 * stream of clouds behind it, stays until [SplashGate] is released, then fades out, even if the H is still lighting up.
 * A window made again once Home is ready (the process still running) shows no launch screen at all. The window
 * behind it (splash_window) already shows the dim logo while the app starts.
 *
 * Everything that moves is drawn by [SplashView] on a thread of its own, over the window. In the window itself there is
 * only a still copy of its first frame, which hides Home until the fade.
 */
@Composable
fun LaunchSplash(content: @Composable () -> Unit) {
    // Time counts from when the window is actually on screen and focused, not from when the app started: a slow
    // start (or the system's own window animation) must not use the splash up before anyone can see it.
    val onScreen = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(onScreen) {
        if (!onScreen) return@LaunchedEffect
        delay(SplashGate.MAX_WAIT_MS)
        SplashGate.release()
    }
    var up by remember { mutableStateOf(!SplashGate.ready) }
    Box(Modifier.fillMaxSize()) {
        content()
        if (up) LaunchPicture(onGone = { up = false })
    }
}

@Composable
private fun LaunchPicture(onGone: () -> Unit) {
    val context = LocalContext.current
    val moving = remember {
        val still = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        SplashView(context, still)
    }
    // Keys are held back from Home until the fade has finished (MainActivity reads this).
    DisposableEffect(Unit) {
        SplashGate.showing = true
        onDispose {
            moving.stop()
            SplashGate.showing = false
            SplashGate.mark("launch screen gone") // Home is fully in view from here
        }
    }
    val ready = SplashGate.ready
    var uncovered by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        if (!moving.coversHome()) {
            onGone()
            return@LaunchedEffect
        }
        uncovered = true
        // Home is drawn where the still copy was, then the moving picture over it fades: never the other way round, or a
        // slow first drawing of Home would hold the fade up half way.
        repeat(2) { withFrameNanos { } }
        val gone = CompletableDeferred<Unit>()
        moving.leave { gone.complete(Unit) }
        withTimeoutOrNull(SplashGate.FADE_OUT_MS + FADE_GRACE_MS) { gone.await() }
        onGone()
    }
    Box(Modifier.fillMaxSize().then(if (uncovered) Modifier else Modifier.background(LAUNCH_BLACK)), contentAlignment = Alignment.Center) {
        if (!uncovered) Image(painterResource(R.drawable.splash_logo_dim), contentDescription = null, modifier = Modifier.size(SplashPainter.LOGO_DP.dp))
        AndroidView(factory = { moving }, modifier = Modifier.fillMaxSize())
    }
}

private val LAUNCH_BLACK = Color(0xFF000000 or SplashPainter.LAUNCH_BLACK_RGB.toLong())

/** How much longer than the fade itself Home waits for it, if its thread is held up. */
private const val FADE_GRACE_MS = 1_000L
