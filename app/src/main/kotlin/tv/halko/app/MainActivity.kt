// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app

import tv.halko.app.data.settings.PosterOverlays
import tv.halko.app.data.settings.LocalPosterOverlays
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.CompositionLocalProvider
import tv.halko.app.ui.common.LocalCountry
import android.app.UiModeManager
import androidx.compose.runtime.Composable
import tv.halko.app.ui.common.LaunchSplash
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import tv.halko.app.ui.mobile.MobileShell
import tv.halko.app.ui.profiles.ProfileGate
import tv.halko.app.ui.theme.HalkoPalettes
import tv.halko.app.ui.theme.HalkoTheme
import tv.halko.app.ui.tv.TvShell

class MainActivity : ComponentActivity() {
    /** halko://item/<source>/<id> from Watch Next cards; consumed by the shell. */
    private var deepLink by mutableStateOf<Uri?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        deepLink = linkFor(intent)
    }

    /** While the TV's launch screen shows, keys (Back included) don't reach the Home underneath it. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        when (tv.halko.app.ui.common.SplashGate.keyWhileShowing(tv.halko.app.ui.common.SplashGate.showing, event.keyCode)) {
            tv.halko.app.ui.common.SplashGate.SplashKey.PASS -> super.dispatchKeyEvent(event)
            tv.halko.app.ui.common.SplashGate.SplashKey.SWALLOW -> true
        }

    /** Watch Next cards and launcher search open a link; voice search and "play …" carry the spoken words. */
    private fun linkFor(intent: Intent?): Uri? {
        val query = intent?.getStringExtra(android.app.SearchManager.QUERY)?.trim()
        return when (intent?.action) {
            Intent.ACTION_SEARCH -> query?.takeIf { it.isNotEmpty() }?.let(tv.halko.app.ui.navigation.DeepLinks::voiceSearch)
            android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH ->
                query?.takeIf { it.isNotEmpty() }?.let(tv.halko.app.ui.navigation.DeepLinks::voicePlay)
            else -> intent?.data
        }
    }

    /** Whether the app's theme is a light one. */
    private var lightTheme = false

    /** Dark status and navigation bar icons on a light theme, white ones otherwise. */
    private fun showBarIcons() {
        val bars = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = lightTheme
        bars.isAppearanceLightNavigationBars = lightTheme
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val television = isTelevision()
        splash.setKeepOnScreenCondition {
            tv.halko.app.ui.common.SplashGate.holdsFirstFrame(television, tv.halko.app.ui.common.SplashGate.ready)
        }
        // The system launch screen fades into Home instead of cutting (Android 12 and later).
        splash.setOnExitAnimationListener { view ->
            view.view.animate().alpha(0f).setDuration(tv.halko.app.ui.common.SplashGate.FADE_OUT_MS.toLong())
                .withEndAction {
                    view.remove()
                    // Removing it puts back the window theme's own white icons, whatever the app's theme.
                    showBarIcons()
                }.start()
        }
        // The system launch screen (phones) is held by this gate, and it ends at the cap. The TV's own timer starts after its
        // first frame; this one is a last resort in case that frame never gets the window's focus.
        android.os.Handler(mainLooper).postDelayed(
            { tv.halko.app.ui.common.SplashGate.release() },
            if (television) tv.halko.app.ui.common.SplashGate.MAX_WAIT_MS * 2 else tv.halko.app.ui.common.SplashGate.MAX_WAIT_MS,
        )
        if (savedInstanceState == null) deepLink = linkFor(intent)
        val tv = isTelevision()
        if (!tv) enableEdgeToEdge()
        setContent {
            val overlays by (application as HalkoApplication).container.settings.posterOverlays
                .collectAsStateWithLifecycle(PosterOverlays())
            val palette = HalkoPalettes.byId(overlays.themeId)
            // The status and navigation bars follow the app's theme, not the device's dark mode: dark icons on a light theme.
            androidx.compose.runtime.SideEffect {
                lightTheme = palette.isLight
                showBarIcons()
            }
            HalkoTheme(palette) {
                val country by (application as HalkoApplication).container.country.code.collectAsStateWithLifecycle()
                CompositionLocalProvider(LocalPosterOverlays provides overlays, LocalCountry provides country) {
                    // The system launch screen does not show on a TV, so the app draws its own over Home.
                    val wrap: @Composable (@Composable () -> Unit) -> Unit =
                        if (tv) { inner -> LaunchSplash(inner) } else { inner -> inner() }
                    wrap {
                    ProfileGate {
                        val consume = { deepLink = null }
                        if (tv) {
                            // Interface size: a smaller density gives every TV screen more room, text included.
                            val density = androidx.compose.ui.platform.LocalDensity.current
                            val scale = overlays.interfaceScale / 100f
                            CompositionLocalProvider(
                                androidx.compose.ui.platform.LocalDensity provides
                                    androidx.compose.ui.unit.Density(density.density * scale, density.fontScale),
                            ) { TvShell(deepLink, consume) }
                        } else {
                            MobileShell(deepLink, consume)
                        }
                    }
                    }
                }
            }
        }
        // A mouse click on nothing in particular would otherwise take the remote's focus off the screen.
        if (tv) {
            (findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as? androidx.compose.ui.platform.ComposeView)
                ?.autoClearFocusBehavior = androidx.compose.ui.platform.AutoClearFocusBehavior.None
        }
    }
}

/** One adaptive APK: pick the TV (D-pad, 10-foot) or phone (touch) experience. */
fun Context.isTelevision(): Boolean {
    val uiMode = getSystemService(UiModeManager::class.java)?.currentModeType
    return uiMode == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}
