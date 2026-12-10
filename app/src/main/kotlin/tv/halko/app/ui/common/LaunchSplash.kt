// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import android.graphics.drawable.Animatable
import android.widget.ImageView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import tv.halko.app.R

/**
 * The launch screen on the TV, drawn by the app: Android TV does not show the system launch screen, so the black
 * window would go straight to a half-drawn Home. It uses the default theme's black and the animated logo, stays
 * until [SplashGate] is released, then fades out, even if the H is still lighting up. A window made again once Home is
 * ready (the process still running) shows no launch screen at all. The window
 * behind it (splash_window) already shows the dim logo while the app starts. A faint stream of clouds ([SplashClouds])
 * fades in behind the logo; it takes no part in the timing.
 */
@Composable
fun LaunchSplash(content: @Composable () -> Unit) {
    var logo by remember { mutableStateOf<ImageView?>(null) }
    // Time counts from when the window is actually on screen and focused, not from when the app started: a slow
    // start (or the system's own window animation) must not use the splash up before anyone can see it.
    val onScreen = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(onScreen) {
        if (!onScreen) return@LaunchedEffect
        withFrameNanos { }
        // The H lights up now, while it can be seen (until then the logo sits dim, as in the window behind).
        (logo?.drawable as? Animatable)?.start()
    }
    LaunchedEffect(onScreen) {
        if (!onScreen) return@LaunchedEffect
        delay(SplashGate.MAX_WAIT_MS)
        SplashGate.release()
    }
    Box(Modifier.fillMaxSize()) {
        content()
        AnimatedVisibility(
            visible = !SplashGate.ready,
            exit = fadeOut(tween(SplashGate.FADE_OUT_MS)),
        ) {
            // Keys are held back from Home until the fade has finished (MainActivity reads this).
            androidx.compose.runtime.DisposableEffect(Unit) {
                SplashGate.showing = true
                onDispose {
                    SplashGate.showing = false
                    SplashGate.mark("launch screen gone") // Home is fully in view from here
                }
            }
            Box(Modifier.fillMaxSize().background(LAUNCH_BLACK), contentAlignment = Alignment.Center) {
                SplashClouds(LAUNCH_BLACK, Modifier.fillMaxSize())
                // Same size and place as the logo in the window behind, so the hand-over does not jump.
                AndroidView(
                    factory = { context ->
                        ImageView(context).apply {
                            setImageResource(R.drawable.splash_logo_tv)
                            logo = this
                        }
                    },
                    modifier = Modifier.size(260.dp),
                )
            }
        }
    }
}

/** The default theme's black, the same as the window behind (halko_background). */
private val LAUNCH_BLACK = Color(0xFF080706)
