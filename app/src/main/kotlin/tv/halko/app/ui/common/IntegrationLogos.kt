// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.halko.app.R
import tv.halko.app.core.model.Rating

/**
 * The services Halko works with, as small logo tiles for settings and badges. Server tiles use the same colours as
 * the server badge (Plex charcoal and gold, Emby green, Jellyfin purple, Silo's own icon).
 */
enum class Integration(
    val label: String,
    val tile: Color,
    /** The glyph's colour; null when the artwork has its own colours. */
    val glyph: Color?,
    @param:DrawableRes val logo: Int? = null,
    val icon: ImageVector? = null,
    val monogram: String? = null,
) {
    PLEX("Plex", Color(0xFF282A2D), Color(0xFFE5A00D), logo = R.drawable.logo_plex),
    SILO("Silo", Color.Transparent, null, logo = R.drawable.logo_silo),
    JELLYFIN("Jellyfin", Color(0xFFAA5CC3), Color.White, logo = R.drawable.logo_jellyfin),
    EMBY("Emby", Color(0xFF52B54B), Color.White, logo = R.drawable.logo_emby),
    TMDB("TMDB", Color(0xFF0D253F), Color(0xFF01B4E4), logo = R.drawable.logo_tmdb),
    SEERR("Overseerr / Jellyseerr", Color.Transparent, null, logo = R.drawable.logo_seerr),
    MDBLIST("MDBList", Color(0xFF243447), Color(0xFFF5C518), monogram = "MDB"),
    TRAKT("Trakt", Color(0xFFED1C24), Color.White, logo = R.drawable.logo_trakt),
    IMDB("IMDb", Color(0xFFF5C518), Color.Black, monogram = "IMDb"),
    LETTERBOXD("Letterboxd", Color(0xFF202830), Color.White, monogram = "LB"),
    SIMKL("Simkl", Color.Black, Color.White, logo = R.drawable.logo_simkl),
    XTREAM("Xtream Codes", Color(0xFF2B3442), Color.White, icon = Icons.Rounded.LiveTv),
    M3U("M3U playlist", Color(0xFF2B3442), Color.White, icon = Icons.AutoMirrored.Rounded.PlaylistPlay),
    ;

    companion object {
        /** The service an online list comes from (or whose export it is). */
        fun forList(source: tv.halko.app.data.lists.ListSource): Integration = when (source) {
            tv.halko.app.data.lists.ListSource.MDBLIST -> MDBLIST
            tv.halko.app.data.lists.ListSource.TRAKT -> TRAKT
            tv.halko.app.data.lists.ListSource.TMDB -> TMDB
            tv.halko.app.data.lists.ListSource.IMDB_FILE -> IMDB
            tv.halko.app.data.lists.ListSource.LETTERBOXD_FILE -> LETTERBOXD
        }

        /** The integration behind a media server or playlist kind ("plex", "silo", "xtream"…). */
        fun forKind(kind: String): Integration? = when (kind) {
            tv.halko.app.provider.plex.PlexSourceFactory.KIND -> PLEX
            tv.halko.app.provider.silo.SiloSourceFactory.KIND -> SILO
            tv.halko.app.provider.jellyfin.JellyfinSourceFactory.JELLYFIN -> JELLYFIN
            tv.halko.app.provider.jellyfin.JellyfinSourceFactory.EMBY -> EMBY
            tv.halko.app.provider.iptv.XtreamSourceFactory.KIND -> XTREAM
            tv.halko.app.provider.iptv.M3uSourceFactory.KIND -> M3U
            else -> null
        }
    }
}

/** An integration's logo on its tile, [size] square. */
@Composable
fun IntegrationLogo(integration: Integration, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(size * 0.22f)
    Box(modifier.size(size).clip(shape).background(integration.tile), contentAlignment = Alignment.Center) {
        val glyph = integration.glyph
        when {
            integration.logo != null && glyph == null ->
                Image(painterResource(integration.logo), contentDescription = integration.label, modifier = Modifier.size(size))
            integration.logo != null ->
                Image(
                    painterResource(integration.logo),
                    contentDescription = integration.label,
                    colorFilter = ColorFilter.tint(glyph!!),
                    modifier = Modifier.size(size).padding(size * 0.16f),
                )
            integration.icon != null ->
                Image(
                    integration.icon,
                    contentDescription = integration.label,
                    colorFilter = ColorFilter.tint(glyph ?: Color.White),
                    modifier = Modifier.size(size).padding(size * 0.16f),
                )
            else -> BasicText(
                integration.monogram.orEmpty(),
                style = TextStyle(color = glyph ?: Color.White, fontSize = (size.value * 0.32f).sp, fontWeight = FontWeight.Black),
            )
        }
    }
}

/** A rating service's logo for the score badge; null when the service is named in words ([ratingWord]). */
@DrawableRes
fun ratingLogo(source: Rating.Source): Int? = when (source) {
    Rating.Source.TMDB -> R.drawable.logo_tmdb
    Rating.Source.TRAKT -> R.drawable.logo_trakt
    Rating.Source.IMDB, Rating.Source.RT_CRITIC, Rating.Source.RT_AUDIENCE, Rating.Source.METACRITIC, Rating.Source.LETTERBOXD -> null
}

/** The short name written beside a score whose service has no logo here. */
fun ratingWord(source: Rating.Source): String? = when (source) {
    Rating.Source.IMDB -> "IMDb"
    Rating.Source.RT_CRITIC, Rating.Source.RT_AUDIENCE -> "RT"
    Rating.Source.METACRITIC -> "MC"
    Rating.Source.LETTERBOXD -> "LB"
    Rating.Source.TMDB, Rating.Source.TRAKT -> null
}

/**
 * A server type's logo, drawn before a server's name wherever Halko names one (library tabs, "Available on",
 * Media servers), so servers read the same way across the app. Nothing for a type without a logo.
 */
@Composable
fun ServerKindLogo(kind: String, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Integration.forKind(kind)?.let { IntegrationLogo(it, size, modifier) }
}
