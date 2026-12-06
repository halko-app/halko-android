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
 * until [SplashGate] is released (and at least [MIN_SHOW_MS], so the animation can finish), then fades out.
 */
@Composable
fun LaunchSplash(content: @Composable () -> Unit) {
    var minimumPassed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(MIN_SHOW_MS)
        minimumPassed = true
    }
    Box(Modifier.fillMaxSize()) {
        content()
        AnimatedVisibility(
            visible = !(SplashGate.ready && minimumPassed),
            exit = fadeOut(tween(Motion.QUICK * 2)),
        ) {
            Box(Modifier.fillMaxSize().background(Color(0xFF080706)), contentAlignment = Alignment.Center) {
                AndroidView(
                    factory = { context ->
                        ImageView(context).apply {
                            setImageResource(R.drawable.splash_logo_animated)
                            (drawable as? Animatable)?.start()
                        }
                    },
                    modifier = Modifier.size(260.dp),
                )
            }
        }
    }
}

private const val MIN_SHOW_MS = 900L
