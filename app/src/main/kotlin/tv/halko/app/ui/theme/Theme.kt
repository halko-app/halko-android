// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
    /**
     * The gold flourish: progress, ratings, badges and labels, and the text and bar of a focused list row. As a fill it is
     * always paired with [OnPrimary] text; as text it sits only on the page, a panel or a focused row's fill.
     */
    val Primary: Color,
    val OnPrimary: Color,
    /** Purple, for what is on or chosen: toggles, selected chips and rows, links. As a fill it is paired with [OnAccent]. */
    val Accent: Color,
    val PrimaryContainer: Color,
    val OnPrimaryContainer: Color,
    val Error: Color,
    val OnError: Color,
    val Live: Color,
    /** Focus ring and the focused fill of buttons, always paired with [OnPrimary] text. */
    val Focus: Color,
    /** Text and icons on the [Focus] fill. */
    val OnFocus: Color,
    /** A focused list row's fill: a lighter step off the page (a dark purple in Amethyst, ink in Paper). No ring. */
    val FocusContainer: Color,
    /** A focused list row's text, semibold: the theme's gold (a brighter gold in Paper, black in Strong). */
    val OnFocusContainer: Color,
    /** The 4 dp bar inset on the left of a focused list row: the theme's gold, or lilac in Amethyst. */
    val FocusBar: Color,
    /** Update-available badge (TV rail, phone nav bar and settings). */
    val Update: Color,
    val OnUpdate: Color,
    /** The small tick on posters: watched, or in your library (Discover). */
    val Tick: Color,
    val OnTick: Color,
    /** Thickness of the focus ring. */
    val FocusRing: androidx.compose.ui.unit.Dp = 2.dp,
    /** A focused list row keeps the focus ring instead of the bar: the high-contrast theme, whose rows were already solid. */
    val RowFocusRing: Boolean = false,
    /** Behind the logo, where the near-black tile doesn't suit the page; null keeps the near-black. */
    val LogoGround: Color? = null,
) {
    /** How a focused list row looks in this theme. */
    val RowFocus: RowFocusLook get() = RowFocusLook(
        fill = FocusContainer,
        text = OnFocusContainer,
        bar = if (RowFocusRing) null else FocusBar,
        ring = RowFocusRing,
    )

    /** Text and icons on the [Accent] fill: white or the theme's dark ink, whichever reads better on its purple. */
    val OnAccent: Color get() {
        fun contrast(on: Color) = (maxOf(on.luminance(), Accent.luminance()) + 0.05f) / (minOf(on.luminance(), Accent.luminance()) + 0.05f)
        return if (contrast(OnPrimary) >= contrast(Color.White)) OnPrimary else Color.White
    }

    /** The floating menus (TV side menu, phone bottom bar): a step off the page in this theme's own ramp, so they stand out. */
    val Menu: Color get() = if (isLight) SurfaceHigh else SurfaceVariant

    /** The TV side menu while open: one step further. */
    val MenuOpen: Color get() = SurfaceHigh
}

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
        Focus = Color(0xFFFBF8F2), OnFocus = Color(0xFF14110D), FocusContainer = Color(0xFF3E3A35), OnFocusContainer = Color(0xFFEBC15E),
        FocusBar = Color(0xFFEBC15E),
        Update = Color(0xFFF2C14E), OnUpdate = Color(0xFF1A1400),
        Tick = Color(0xFF3FB950), OnTick = Color(0xFF04210B),
    )

    val OLED = HalkoPalette(
        id = "oled", label = "OLED", description = "Pure black and white. Flat, nothing else lit.", isLight = false,
        Background = Color(0xFF000000), Surface = Color(0xFF0B0B0B), SurfaceVariant = Color(0xFF141414),
        SurfaceHigh = Color(0xFF1F1F1F), Border = Color(0xFF2C2C2C),
        OnBackground = Color(0xFFFFFFFF), OnSurfaceVariant = Color(0xFFBEBEBE),
        Primary = Color(0xFFF0C040), OnPrimary = Color(0xFF000000),
        Accent = Color(0xFFB58CFF), PrimaryContainer = Color(0xFF1D1432), OnPrimaryContainer = Color(0xFFF1E8FF),
        Error = Color(0xFFFF8A80), OnError = Color(0xFF3B0907), Live = Color(0xFFE5484D),
        Focus = Color(0xFFFFFFFF), OnFocus = Color(0xFF000000), FocusContainer = Color(0xFF2A2A2A), OnFocusContainer = Color(0xFFF0C040),
        FocusBar = Color(0xFFF0C040),
        Update = Color(0xFFF2C14E), OnUpdate = Color(0xFF1A1400),
        Tick = Color(0xFF3FB950), OnTick = Color(0xFF04210B),
    )

    val Soft = HalkoPalette(
        id = "soft", label = "Soft", description = "Lifted charcoal and cream. Lower contrast.", isLight = false,
        Background = Color(0xFF16151A), Surface = Color(0xFF25242A), SurfaceVariant = Color(0xFF2D2C33),
        SurfaceHigh = Color(0xFF37363E), Border = Color(0xFF45434D),
        OnBackground = Color(0xFFEAE5DC), OnSurfaceVariant = Color(0xFFB9B3A8),
        Primary = Color(0xFFD8B66C), OnPrimary = Color(0xFF18161C),
        Accent = Color(0xFFBBA3EC), PrimaryContainer = Color(0xFF3A3151), OnPrimaryContainer = Color(0xFFF1E8FF),
        Error = Color(0xFFFF8A80), OnError = Color(0xFF3B0907), Live = Color(0xFFE5484D),
        Focus = Color(0xFFD9D2C6), OnFocus = Color(0xFF1B1914), FocusContainer = Color(0xFF4A4853), OnFocusContainer = Color(0xFFD8B66C),
        FocusBar = Color(0xFFD8B66C),
        Update = Color(0xFFF2C14E), OnUpdate = Color(0xFF1A1400),
        Tick = Color(0xFF3FB950), OnTick = Color(0xFF04210B),
    )

    val Strong = HalkoPalette(
        id = "strong", label = "Strong", description = "High contrast, a thick focus ring, bolder accents.", isLight = false,
        Background = Color(0xFF000000), Surface = Color(0xFF101013), SurfaceVariant = Color(0xFF1B1B1F),
        SurfaceHigh = Color(0xFF2B2B30), Border = Color(0xFF6A6A72),
        OnBackground = Color(0xFFFFFFFF), OnSurfaceVariant = Color(0xFFE6E6EC),
        Primary = Color(0xFFFFD033), OnPrimary = Color(0xFF000000),
        Accent = Color(0xFFCDA4FF), PrimaryContainer = Color(0xFF3A2270), OnPrimaryContainer = Color(0xFFF4EAFF),
        Error = Color(0xFFFF8A80), OnError = Color(0xFF3B0907), Live = Color(0xFFE5484D),
        Focus = Color(0xFFFFFFFF), OnFocus = Color(0xFF000000), FocusContainer = Color(0xFFFFFFFF), OnFocusContainer = Color(0xFF000000),
        FocusBar = Color(0xFFFFD033),
        Update = Color(0xFFF2C14E), OnUpdate = Color(0xFF1A1400),
        Tick = Color(0xFF3FB950), OnTick = Color(0xFF04210B),
        FocusRing = 4.dp, RowFocusRing = true,
    )

    val Paper = HalkoPalette(
        id = "paper", label = "Paper", description = "The light theme: warm white and ink.", isLight = true,
        Background = Color(0xFFF3EDE0), Surface = Color(0xFFFBF8F0), SurfaceVariant = Color(0xFFEBE4D4),
        SurfaceHigh = Color(0xFFDDD4C0), Border = Color(0xFFC8BCA2),
        OnBackground = Color(0xFF14110D), OnSurfaceVariant = Color(0xFF4A453D),
        Primary = Color(0xFFA87D00), OnPrimary = Color(0xFF14110D),
        Accent = Color(0xFF6B3FD0), PrimaryContainer = Color(0xFFE8DEFA), OnPrimaryContainer = Color(0xFF2A1470),
        Error = Color(0xFFB3261E), OnError = Color(0xFFFBF8F0), Live = Color(0xFFD32F2F),
        Focus = Color(0xFF14110D), OnFocus = Color(0xFFFBF8F2), FocusContainer = Color(0xFF14110D), OnFocusContainer = Color(0xFFF2C14E),
        FocusBar = Color(0xFFF2C14E),
        Update = Color(0xFFF2C14E), OnUpdate = Color(0xFF1A1400),
        Tick = Color(0xFF2E7D32), OnTick = Color(0xFFFBF8F0),
        // The theme's own deep purple: near-black is a hole in a cream page, and the logo's pale lines vanish on anything light.
        LogoGround = Color(0xFF2A1470),
    )

    val Amethyst = HalkoPalette(
        id = "amethyst", label = "Amethyst", description = "Purple leads, for focus and chosen items.", isLight = false,
        Background = Color(0xFF08070C), Surface = Color(0xFF16121E), SurfaceVariant = Color(0xFF1E1929),
        SurfaceHigh = Color(0xFF2A2337), Border = Color(0xFF3B3250),
        OnBackground = Color(0xFFF8F5FF), OnSurfaceVariant = Color(0xFFCFC8E0),
        Primary = Color(0xFFE6BE55), OnPrimary = Color(0xFF120A22),
        Accent = Color(0xFFC7A5FF), PrimaryContainer = Color(0xFF33225C), OnPrimaryContainer = Color(0xFFF1E8FF),
        Error = Color(0xFFFF8A80), OnError = Color(0xFF3B0907), Live = Color(0xFFE5484D),
        Focus = Color(0xFFC7A5FF), OnFocus = Color(0xFF120A22), FocusContainer = Color(0xFF3F2D66), OnFocusContainer = Color(0xFFE6BE55),
        FocusBar = Color(0xFFC7A5FF),
        Update = Color(0xFFF2C14E), OnUpdate = Color(0xFF1A1400),
        Tick = Color(0xFF3FB950), OnTick = Color(0xFF04210B),
    )

    val Gilt = HalkoPalette(
        id = "gilt", label = "Gilt", description = "Gold leads, on the focus edge and the main button.", isLight = false,
        Background = Color(0xFF090806), Surface = Color(0xFF191612), SurfaceVariant = Color(0xFF221F19),
        SurfaceHigh = Color(0xFF2F2B24), Border = Color(0xFF413C32),
        OnBackground = Color(0xFFFBF6EA), OnSurfaceVariant = Color(0xFFD3CCBB),
        Primary = Color(0xFFF0BF3E), OnPrimary = Color(0xFF1A1100),
        Accent = Color(0xFFC08CFF), PrimaryContainer = Color(0xFF2C2140), OnPrimaryContainer = Color(0xFFF1E8FF),
        Error = Color(0xFFFF8A80), OnError = Color(0xFF3B0907), Live = Color(0xFFE5484D),
        Focus = Color(0xFFF2C14E), OnFocus = Color(0xFF1A1100), FocusContainer = Color(0xFF443C2E), OnFocusContainer = Color(0xFFF0BF3E),
        FocusBar = Color(0xFFF0BF3E),
        Update = Color(0xFFF2C14E), OnUpdate = Color(0xFF1A1400),
        Tick = Color(0xFF3FB950), OnTick = Color(0xFF04210B),
    )

    val all: List<HalkoPalette> = listOf(Ivory, OLED, Soft, Strong, Paper, Amethyst, Gilt)
    val default: HalkoPalette = Ivory

    /** The theme with this id; an unknown or missing id gives the default. */
    fun byId(id: String?): HalkoPalette = all.firstOrNull { it.id == id } ?: default
}

/**
 * How a focused list row looks: its [fill] and [text], and either a [bar] inset on the left or, in the high-contrast
 * theme, the focus [ring] (and no bar).
 */
@androidx.compose.runtime.Immutable
data class RowFocusLook(val fill: Color, val text: Color, val bar: Color?, val ring: Boolean)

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
    val OnFocus: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnFocus
    val OnFocusContainer: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnFocusContainer
    val Update: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Update
    val OnUpdate: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnUpdate
    val Tick: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.Tick
    val OnTick: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.OnTick

    /** Near-black, the same in every theme: behind channel logos and gold marks, so they always read. The logo itself sits on [LogoGround]. */
    val LogoTile: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() =
        androidx.compose.ui.res.colorResource(tv.halko.app.R.color.ic_launcher_background)

    /** The logo's background, and the edge of whatever sits on the logo: near-black, or the theme's own ([HalkoPalette.LogoGround]). */
    val LogoGround: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalHalkoPalette.current.LogoGround ?: LogoTile
}

@Composable
fun HalkoTheme(palette: HalkoPalette = HalkoPalettes.default, content: @Composable () -> Unit) {
    val c = palette
    // Every role is set below, so the dark builder serves light themes too.
    val m3 = m3DarkColorScheme(
        primary = c.Accent,
        onPrimary = c.OnAccent,
        primaryContainer = c.PrimaryContainer,
        onPrimaryContainer = c.OnPrimaryContainer,
        secondary = c.Accent,
        onSecondary = c.OnAccent,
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
        onPrimary = c.OnAccent,
        primaryContainer = c.PrimaryContainer,
        onPrimaryContainer = c.OnPrimaryContainer,
        secondary = c.Accent,
        onSecondary = c.OnAccent,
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
