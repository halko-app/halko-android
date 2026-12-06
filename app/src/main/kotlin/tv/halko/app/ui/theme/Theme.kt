// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor as M3LocalContentColor
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.material3.darkColorScheme as m3DarkColorScheme
import androidx.tv.material3.LocalContentColor as TvLocalContentColor
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.tv.material3.darkColorScheme as tvDarkColorScheme

/**
 * Every colour the app reads, as one theme. [HalkoColors] reads the current palette, so screens never hold a raw colour.
 * The themes are listed in [HalkoPalettes], in the order Settings › Appearance › Theme shows them.
 */
@androidx.compose.runtime.Immutable
data class HalkoPalette(
    /** Stable name kept in settings; never change one. */
    val id: String,
    /** What the picker calls it. */
    val label: String,
    /** One line in the picker. */
    val description: String,
    val isLight: Boolean,
    val Background: Color,
    val Surface: Color,
    val SurfaceVariant: Color,
    val SurfaceHigh: Color,
    val Border: Color,
    val OnBackground: Color,
    val OnSurfaceVariant: Color,
    /** The gold flourish: progress, ratings, badges and labels. Always paired with [OnPrimary] text. */
    val Primary: Color,
    val OnPrimary: Color,
    /** Purple, for what is on or chosen: toggles, selected chips and rows, links. */
    val Accent: Color,
    val PrimaryContainer: Color,
    val OnPrimaryContainer: Color,
    val Error: Color,
    val OnError: Color,
    val Live: Color,
    /** Focus ring and the focused fill of buttons, always paired with [OnPrimary] text. */
    val Focus: Color,
    /** A focused list row: a lift of the surface, with the focus ring, so rows stay calm. */
    val FocusContainer: Color,
    val OnFocusContainer: Color,
    /** Update-available badge (TV rail, phone nav bar and settings). */
    val Update: Color,
    val OnUpdate: Color,
    /** The small tick on posters: watched, or in your library (Discover). */
    val Tick: Color,
    val OnTick: Color,
    /** Thickness of the focus ring. */
    val FocusRing: androidx.compose.ui.unit.Dp = 2.dp,
)

/** The themes, in the order they are shown. The first is the default and the fallback. */
object HalkoPalettes {
    // Black and white lead, each as a ramp of tones: warm black to ivory. Purple and gold are the accents.
    val Ivory = HalkoPalette(
        id = "ivory", label = "Ivory", description = "Warm black and ivory. The default.", isLight = false,
        Background = Color(0xFF080706), Surface = Color(0xFF171513), SurfaceVariant = Color(0xFF201E1B),
        SurfaceHigh = Color(0xFF2C2A27), Border = Color(0xFF3A3733),
        OnBackground = Color(0xFFFBF8F2), OnSurfaceVariant = Color(0xFFCFC9BF),
        Primary = Color(0xFFEBC15E), OnPrimary = Color(0xFF14110D),
        Accent = Color(0xFFC08CFF), PrimaryContainer = Color(0xFF2C2140), OnPrimaryContainer = Color(0xFFF1E8FF),
        Error = Color(0xFFFF8A80), OnError = Color(0xFF3B0907), Live = Color(0xFFE5484D),
        Focus = Color(0xFFFBF8F2), FocusContainer = Color(0xFF34312D), OnFocusContainer = Color(0xFFFBF8F2),
        Update = Color(0xFFF2C14E), OnUpdate = Color(0xFF1A1400),
        Tick = Color(0xFF3FB950), OnTick = Color(0xFF04210B),
    )

    val all: List<HalkoPalette> = listOf(Ivory)
    val default: HalkoPalette = Ivory

    /** The theme with this id; an unknown or missing id gives the default. */
    fun byId(id: String?): HalkoPalette = all.firstOrNull { it.id == id } ?: default
}

val LocalHalkoPalette = androidx.compose.runtime.staticCompositionLocalOf { HalkoPalettes.default }

/** The colours of the current theme. Read these inside composables; never write a raw colour in a screen. */
object HalkoColors {
    val Background: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Background
    val Surface: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Surface
    val SurfaceVariant: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.SurfaceVariant
    val SurfaceHigh: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.SurfaceHigh
    val Border: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Border
    val OnBackground: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnBackground
    val OnSurfaceVariant: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnSurfaceVariant
    val Primary: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Primary
    val OnPrimary: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnPrimary
    val Accent: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Accent
    val PrimaryContainer: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.PrimaryContainer
    val OnPrimaryContainer: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnPrimaryContainer
    val Error: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Error
    val OnError: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnError
    val Live: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Live
    val Focus: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Focus
    val FocusContainer: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.FocusContainer
    val OnFocusContainer: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnFocusContainer
    val Update: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Update
    val OnUpdate: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnUpdate
    val Tick: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Tick
    val OnTick: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnTick
}

@Composable
fun HalkoTheme(palette: HalkoPalette = HalkoPalettes.default, content: @Composable () -> Unit) {
    val c = palette
    // Every role is set below, so the dark builder serves light themes too.
    val m3 = m3DarkColorScheme(
        primary = c.Accent,
        onPrimary = c.OnPrimary,
        primaryContainer = c.PrimaryContainer,
        onPrimaryContainer = c.OnPrimaryContainer,
        secondary = c.Accent,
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
        primary = c.Accent,
        onPrimary = c.OnPrimary,
        primaryContainer = c.PrimaryContainer,
        onPrimaryContainer = c.OnPrimaryContainer,
        secondary = c.Accent,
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
                LocalHalkoPalette provides palette,
                M3LocalContentColor provides c.OnBackground,
                TvLocalContentColor provides c.OnBackground,
                content = content,
            )
        }
    }
}
