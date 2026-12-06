// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.LocalContentColor as M3LocalContentColor
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.material3.darkColorScheme as m3DarkColorScheme
import androidx.tv.material3.LocalContentColor as TvLocalContentColor
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme

/**
 * Single palette shared by the TV (tv-material) and phone (material3) UIs.
 *
 * Every role either library reads is set explicitly. Library defaults (purple-grey containers, black content colour
 * outside a Surface) made some screens unreadable on the dark background.
 */
object HalkoColors {
    val Background = Color(0xFF0E1116)
    val Surface = Color(0xFF171B22)
    val SurfaceVariant = Color(0xFF222833)
    val SurfaceHigh = Color(0xFF2A3140)
    val Border = Color(0xFF2E3542)
    val Primary = Color(0xFF7CC4FA)
    val OnPrimary = Color(0xFF00213A)
    val PrimaryContainer = Color(0xFF1C4466)
    val OnPrimaryContainer = Color(0xFFD3EBFF)
    val OnBackground = Color(0xFFE8ECF2)
    val OnSurfaceVariant = Color(0xFFA9B3C1)
    val Error = Color(0xFFFF8A80)
    val OnError = Color(0xFF3B0907)
    val Live = Color(0xFFE5484D)

    /** Focus ring / focused fill: the brightest accent, always paired with [OnPrimary] text. */
    val Focus = Primary
    /** Update-available badge (TV rail, phone nav bar and settings). */
    val Update = Color(0xFFFFC83D)
    val OnUpdate = Color(0xFF1A1400)
    /** The small tick on posters: watched, or in your library (Discover). */
    val Tick = Color(0xFF3FB950)
    val OnTick = Color(0xFF04210B)
}

@Composable
fun HalkoTheme(content: @Composable () -> Unit) {
    val c = HalkoColors
    val m3 = m3DarkColorScheme(
        primary = c.Primary,
        onPrimary = c.OnPrimary,
        primaryContainer = c.PrimaryContainer,
        onPrimaryContainer = c.OnPrimaryContainer,
        secondary = c.Primary,
        onSecondary = c.OnPrimary,
        secondaryContainer = c.PrimaryContainer,
        onSecondaryContainer = c.OnPrimaryContainer,
        tertiary = c.Primary,
        onTertiary = c.OnPrimary,
        background = c.Background,
        onBackground = c.OnBackground,
        surface = c.Surface,
        onSurface = c.OnBackground,
        surfaceVariant = c.SurfaceVariant,
        onSurfaceVariant = c.OnSurfaceVariant,
        surfaceContainerLowest = c.Background,
        surfaceContainerLow = c.Surface,
        surfaceContainer = c.Surface,
        surfaceContainerHigh = c.SurfaceVariant,
        surfaceContainerHighest = c.SurfaceHigh,
        surfaceBright = c.SurfaceHigh,
        inverseSurface = c.OnBackground,
        inverseOnSurface = c.Background,
        inversePrimary = c.PrimaryContainer,
        error = c.Error,
        onError = c.OnError,
        outline = c.Border,
        outlineVariant = c.Border,
    )
    val tv = tvDarkColorScheme(
        primary = c.Primary,
        onPrimary = c.OnPrimary,
        primaryContainer = c.PrimaryContainer,
        onPrimaryContainer = c.OnPrimaryContainer,
        secondary = c.Primary,
        onSecondary = c.OnPrimary,
        secondaryContainer = c.PrimaryContainer,
        onSecondaryContainer = c.OnPrimaryContainer,
        tertiary = c.Primary,
        onTertiary = c.OnPrimary,
        background = c.Background,
        onBackground = c.OnBackground,
        surface = c.Surface,
        onSurface = c.OnBackground,
        surfaceVariant = c.SurfaceVariant,
        onSurfaceVariant = c.OnSurfaceVariant,
        inverseSurface = c.OnBackground,
        inverseOnSurface = c.Background,
        inversePrimary = c.PrimaryContainer,
        error = c.Error,
        onError = c.OnError,
        border = c.Border,
        borderVariant = c.Border,
    )
    M3Theme(colorScheme = m3) {
        TvTheme(colorScheme = tv, typography = HalkoTvTypography) {
            // Both libraries default LocalContentColor to black outside a Surface; screens drawn straight on the
            // background (About & updates, Web configuration, profiles…) inherited it and rendered black text.
            CompositionLocalProvider(
                M3LocalContentColor provides c.OnBackground,
                TvLocalContentColor provides c.OnBackground,
                content = content,
            )
        }
    }
}
