// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.resolutionBadge
import tv.halko.app.core.model.showStatusLabel
import tv.halko.app.data.settings.LocalPosterOverlays
import tv.halko.app.data.settings.PosterOverlays
import tv.halko.app.data.settings.BadgeSpot
import tv.halko.app.data.settings.BadgeCaps
import tv.halko.app.data.settings.BadgeShape
import tv.halko.app.data.settings.BadgeStyle
import tv.halko.app.data.settings.BadgeWeight
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import tv.halko.app.data.settings.LocalServerHosts
import tv.halko.app.data.settings.LocalServerLabels
import tv.halko.app.data.settings.PosterBadge
import tv.halko.app.data.settings.ServerBadge
import tv.halko.app.ui.theme.HalkoColors

/**
 * Badges and the progress bar drawn over a poster, as chosen in Settings › Appearance. Shared by TV and phone cards;
 * uses foundation text so both UI libraries render it the same.
 *
 * Each badge sits where the user put it ([PosterOverlays.spot]); by default picture and sound top left (resolution,
 * HDR, audio, versions), the watched tick or episodes left top right, the score on the right side, edition, show
 * status, age rating and server bottom left, and CC bottom right. Badges in the same place stack one per line, in
 * [PosterBadge] order. The progress bar always runs along the bottom edge.
 */
@Composable
fun BoxScope.PosterOverlayLayer(item: MediaItem, compact: Boolean = false, overlays: PosterOverlays = LocalPosterOverlays.current) {
    // Small: they label the art without covering it, and stay readable from the sofa at 1080p.
    val pad = if (compact) 3.dp else 4.dp
    // One size for every badge (Settings › Appearance › Poster badges › Badge size); smaller on compact cards.
    val textSize = (overlays.badgeSize.sp * if (compact) 0.87f else 1f).sp
    val gap = Arrangement.spacedBy(2.dp)

    // Every server that has the title (the one it plays from first), or just that one. The others are looked up once
    // the card is drawn, so they can appear a moment after it.
    val labels = LocalServerLabels.current
    val lookup = LocalServerHosts.current.takeIf { overlays.server != ServerBadge.OFF && overlays.serverAll && labels.isNotEmpty() }
    // Asked again when the catalogue changes (a server gains or loses the title, light mode ends); the old answer
    // stays on the card until the new one arrives.
    val generation = lookup?.generation?.collectAsState()?.value
    val hostsState = androidx.compose.runtime.remember(item) { androidx.compose.runtime.mutableStateOf(lookup?.cached(item) ?: listOf(item.ref.source)) }
    androidx.compose.runtime.LaunchedEffect(item, lookup, generation) {
        hostsState.value = if (lookup == null) listOf(item.ref.source) else lookup.of(item)
    }
    val hosts by hostsState
    val servers = if (overlays.server == ServerBadge.OFF || labels.isEmpty()) emptyList() else hosts.mapNotNull { labels[it] }
    val hdr = item.hdr.takeIf { overlays.hdr }
    // 4K unless "also FHD and below" is on; dropped when an HDR badge already says it (HDR titles are 4K).
    val resolution = resolutionBadge(item.resolution)
        ?.takeIf { overlays.resolution && (it == "4K" || overlays.resolutionAll) }
        ?.takeUnless { it == "4K" && hdr != null }
    val badges: List<Pair<PosterBadge, @Composable () -> Unit>> = buildList {
        fun plain(badge: PosterBadge, text: String?) {
            text?.takeIf { it.isNotBlank() }?.let { t -> add(badge to { Badge(t, Scrim, Color.White, textSize) }) }
        }
        plain(PosterBadge.RESOLUTION, resolution)
        hdr?.let { chip -> add(PosterBadge.HDR to { Chip(chip, textSize) }) }
        // Atmos and DTS:X only, unless everyday formats are on too.
        item.audio?.takeIf { overlays.audio && (overlays.audioAll || it in SPECIAL_AUDIO) }?.let { chip ->
            add(PosterBadge.AUDIO to { Chip(chip, textSize) })
        }
        if (overlays.versions) plain(PosterBadge.VERSIONS, item.versionCount?.takeIf { it > 1 }?.let { "×$it" })
        if (overlays.watched && item.watchState.watched) add(PosterBadge.WATCHED to { PosterTick("Watched", compact) })
        item.unwatchedCount?.takeIf { overlays.unwatched && it > 0 && !item.watchState.watched }?.let { n ->
            add(PosterBadge.UNWATCHED to { Badge(if (n > 99) "99+" else n.toString(), HalkoColors.Primary, HalkoColors.OnPrimary, textSize) })
        }
        // The score alone on the service's colour (IMDb yellow, Rotten Tomatoes red, TMDB blue); no source name.
        overlays.scoresFor(item).forEach { rating ->
            add(PosterBadge.SCORE to { ScoreBadgeView(rating, textSize, overlays.scoreLogo) })
        }
        if (overlays.edition) plain(PosterBadge.EDITION, item.edition)
        if (overlays.showStatus) plain(PosterBadge.SHOW_STATUS, showStatusLabel(item.showStatus))
        if (overlays.contentRating) plain(PosterBadge.CONTENT_RATING, displayRating(item.contentRating, LocalCountry.current))
        // One per line, so several servers stack down the poster's side.
        servers.forEach { s -> add(PosterBadge.SERVER to { ServerBadgeView(s.name, s.type, s.kind, overlays.server, overlays.logos, textSize) }) }
        if (overlays.subtitles && item.subtitles) plain(PosterBadge.SUBTITLES, "CC")
    }
    val progress = item.watchState.progress?.takeIf { overlays.progress && it > 0f && !item.watchState.watched }
    // Bottom badges sit just above the progress bar.
    val bottomPad = pad + if (progress != null) 3.dp else 0.dp

    badges.groupBy { overlays.spot(it.first) }.forEach { (spot, here) ->
        val end = spot == BadgeSpot.TOP_RIGHT || spot == BadgeSpot.RIGHT || spot == BadgeSpot.BOTTOM_RIGHT
        val alignment = when (spot) {
            BadgeSpot.TOP_LEFT -> Alignment.TopStart
            BadgeSpot.TOP_RIGHT -> Alignment.TopEnd
            BadgeSpot.RIGHT -> Alignment.CenterEnd
            BadgeSpot.BOTTOM_LEFT -> Alignment.BottomStart
            BadgeSpot.BOTTOM_RIGHT -> Alignment.BottomEnd
            BadgeSpot.LEFT -> Alignment.CenterStart
        }
        val bottom = spot == BadgeSpot.BOTTOM_LEFT || spot == BadgeSpot.BOTTOM_RIGHT
        Column(
            Modifier
                .align(alignment)
                // Left stacks may run longer (show status, server name); right ones stay narrow beside them.
                .fillMaxWidth(if (end) 0.5f else 0.6f)
                .padding(start = pad, end = pad, top = pad, bottom = if (bottom) bottomPad else pad),
            verticalArrangement = gap,
            horizontalAlignment = if (end) Alignment.End else Alignment.Start,
        ) {
            here.forEach { it.second() }
        }
    }
    progress?.let { Box(Modifier.align(Alignment.BottomStart).fillMaxWidth()) { ProgressBar(it, 3.dp) } }
}

/** Picture and sound chips; Dolby Vision, Atmos, DTS:X and HDR10+ stand out on the accent colour. */
@Composable
private fun Chip(chip: String, size: androidx.compose.ui.unit.TextUnit) {
    val accent = chip == "DV" || chip == "Atmos" || chip == "DTS:X" || chip == "HDR10+"
    val bg = if (accent) HalkoColors.Primary.copy(alpha = 0.9f) else Scrim
    Badge(chip, bg, if (accent) HalkoColors.OnPrimary else Color.White, size)
}

/** The score on its service's colour; with [logo] on, the service's logo or short name goes before it. */
@Composable
private fun ScoreBadgeView(rating: Rating, size: androidx.compose.ui.unit.TextUnit, logo: Boolean) {
    val (bg, fg) = scoreColors(rating)
    val mark = if (logo) ratingLogo(rating.source) else null
    val word = if (logo) ratingWord(rating.source) else null
    Badge(listOfNotNull(word, rating.display).joinToString(" "), bg, fg, size, logo = mark)
}

/**
 * The server's name or type on the type's colour; with [logos], the type's logo replaces the type's name. The
 * [ServerBadge.LOGO] mode shows the logo alone.
 */
@Composable
private fun ServerBadgeView(name: String, type: String, kind: String, mode: ServerBadge, logos: Boolean, size: androidx.compose.ui.unit.TextUnit) {
    val (bg, fg) = serverColors(kind)
    val integration = Integration.forKind(kind)
    val text = if (mode == ServerBadge.TYPE) type else name
    val logoOnly = mode == ServerBadge.LOGO
    when {
        logoOnly && integration?.logo == null -> Badge(type, bg, fg, size)
        logoOnly -> Badge("", bg, fg, size, logo = integration?.logo, tintLogo = integration != Integration.SILO)
        !logos || integration?.logo == null -> Badge(text, bg, fg, size)
        // Silo's icon has its own colours and background: shown as it is.
        integration == Integration.SILO -> Badge(if (mode == ServerBadge.TYPE) "" else name, bg, fg, size, logo = integration.logo, tintLogo = false)
        else -> Badge(if (mode == ServerBadge.TYPE) "" else name, bg, fg, size, logo = integration.logo)
    }
}

private val Scrim = Color.Black.copy(alpha = 0.72f)

/** Audio formats worth a badge on their own: object audio. */
private val SPECIAL_AUDIO = setOf("Atmos", "DTS:X")

/** Each poster badge as it looks on a poster, for the rows of Settings › Appearance › Poster badges. */
object PosterBadgeSamples {
    private val size get() = 7.5.sp

    @Composable
    fun Plain(text: String) = Badge(text, Scrim, Color.White, size)

    /** Dolby Vision, Atmos and the other premium formats stand out on the accent colour. */
    @Composable
    fun Accent(text: String) = Badge(text, HalkoColors.Primary.copy(alpha = 0.9f), HalkoColors.OnPrimary, size)

    @Composable
    fun Count(text: String) = Badge(text, HalkoColors.Primary, HalkoColors.OnPrimary, size)

    @Composable
    fun Format(chip: String, s: Float) = Chip(chip, s.sp)

    @Composable
    fun Score(rating: Rating, logo: Boolean = false, s: Float = 7.5f) = ScoreBadgeView(rating, s.sp, logo)

    @Composable
    fun Server(name: String, kind: String, mode: ServerBadge, logos: Boolean, s: Float = 7.5f) =
        ServerBadgeView(name, Integration.forKind(kind)?.label ?: kind, kind, mode, logos, s.sp)

    @Composable
    fun Sized(text: String, s: Float) = Badge(text, Scrim, Color.White, s.sp)

    @Composable
    fun Tick() = PosterTick("Watched")

    @Composable
    fun Progress() = Box(Modifier.size(width = 40.dp, height = 3.dp)) { ProgressBar(0.6f, 3.dp) }
}

/**
 * A badge: [text] with an optional logo before it. [background] is the badge's own colour (a score's service, a
 * server's type, a premium format), or [Scrim] for a plain badge; [content] is the text colour that goes with it.
 * The badge style (Settings › Appearance › Poster badges) decides how that colour is used:
 * as the fill, a tint, the text colour, or an edge.
 */
@Composable
private fun Badge(
    text: String,
    background: Color,
    content: Color,
    size: androidx.compose.ui.unit.TextUnit,
    modifier: Modifier = Modifier,
    @androidx.annotation.DrawableRes logo: Int? = null,
    tintLogo: Boolean = true,
) {
    val o = LocalPosterOverlays.current
    val accent = background.takeIf { it != Scrim }
    val look = badgeLook(o.badgeStyle, accent, content)
    val shape = when (o.badgeShape) {
        BadgeShape.PILL -> RoundedCornerShape(50)
        BadgeShape.ROUNDED -> RoundedCornerShape(4.dp)
        BadgeShape.SQUARE -> RoundedCornerShape(1.dp)
        BadgeShape.STYLE -> look.shape
    }
    val weight = when (o.badgeWeight) {
        BadgeWeight.REGULAR -> FontWeight.Normal
        BadgeWeight.SEMIBOLD -> FontWeight.SemiBold
        BadgeWeight.EXTRA_BOLD -> FontWeight.ExtraBold
        BadgeWeight.STYLE -> look.weight
    }
    val caps = when (o.badgeCaps) {
        BadgeCaps.ON -> true
        BadgeCaps.OFF -> false
        BadgeCaps.STYLE -> look.caps
    }
    val style = TextStyle(
        color = look.text,
        fontSize = size,
        fontWeight = weight,
        lineHeight = size * 1.15f,
        letterSpacing = if (caps) 0.5.sp else 0.2.sp,
        shadow = if (look.textShadow) androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(0f, 1.5f), 3f) else null,
    )
    var m = modifier
    if (look.raised) m = m.shadow(2.dp, shape, clip = false)
    m = m.background(look.fill, shape)
    look.border?.let { m = m.border(1.dp, it, shape) }
    look.edge?.let { edge ->
        m = m.drawBehind { drawRect(edge, size = androidx.compose.ui.geometry.Size(2.dp.toPx(), this.size.height)) }
    }
    Row(
        m.padding(horizontal = look.padX, vertical = look.padY),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        logo?.let { res ->
            // As tall as the text's capitals and a little more, so wordmarks (Plex, DTS) stay legible.
            val height = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 1.1f).toDp() }
            Image(
                androidx.compose.ui.res.painterResource(res),
                contentDescription = null,
                colorFilter = if (tintLogo) ColorFilter.tint(look.text) else null,
                modifier = Modifier.height(height),
                contentScale = androidx.compose.ui.layout.ContentScale.FillHeight,
            )
        }
        if (text.isNotEmpty()) BasicText(if (caps) text.uppercase() else text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What a badge style does with a badge's [accent] (null on plain badges) and its [onAccent] text colour. */
private class BadgeLook(
    val fill: Color,
    val text: Color,
    val shape: RoundedCornerShape,
    val weight: FontWeight,
    val caps: Boolean,
    val padX: Dp,
    val padY: Dp,
    val border: Color? = null,
    /** A 2 dp bar down the left side. */
    val edge: Color? = null,
    val textShadow: Boolean = false,
    val raised: Boolean = false,
)

private fun badgeLook(style: BadgeStyle, accent: Color?, onAccent: Color): BadgeLook {
    val pill = RoundedCornerShape(50)
    val mix = { base: Color, amount: Float -> accent?.let { androidx.compose.ui.graphics.lerp(base, it.copy(alpha = base.alpha), amount) } ?: base }
    return when (style) {
        BadgeStyle.STANDARD -> BadgeLook(accent ?: Scrim, if (accent != null) onAccent else Color.White, RoundedCornerShape(3.dp), FontWeight.Bold, false, 3.dp, 0.5.dp)
        BadgeStyle.MINIMAL -> BadgeLook(Color.Transparent, accent ?: Color.White.copy(alpha = 0.85f), RoundedCornerShape(2.dp), FontWeight.SemiBold, true, 2.dp, 0.dp, textShadow = true)
        BadgeStyle.CLASSIC -> BadgeLook(mix(Color.Black.copy(alpha = 0.6f), 0.28f), Color.White, pill, FontWeight.SemiBold, true, 4.dp, 1.dp, border = Color.White.copy(alpha = 0.15f))
        BadgeStyle.VIBRANT -> BadgeLook(accent ?: Color(0xF2DCDCDC), if (accent != null) onAccent else Color.Black, RoundedCornerShape(4.dp), FontWeight.Bold, true, 4.dp, 1.dp, raised = true)
        BadgeStyle.PILL -> BadgeLook(mix(Color(0xB314141E), 0.2f), Color.White, pill, FontWeight.SemiBold, true, 5.dp, 2.dp, border = Color.White.copy(alpha = 0.15f))
        BadgeStyle.SQUARE -> BadgeLook(Color.Black.copy(alpha = 0.8f), accent ?: Color.White, RoundedCornerShape(2.dp), FontWeight.Bold, true, 3.dp, 1.dp, edge = accent)
        BadgeStyle.PLATE -> BadgeLook(
            Color.Black.copy(alpha = 0.72f), Color.White, RoundedCornerShape(3.dp), FontWeight.ExtraBold, true, 4.dp, 2.dp,
            border = accent?.copy(alpha = 0.45f) ?: Color.White.copy(alpha = 0.1f), raised = true,
        )
        BadgeStyle.BAND -> BadgeLook(Color.Transparent, accent ?: Color.White, RoundedCornerShape(0.dp), FontWeight.ExtraBold, true, 0.dp, 0.5.dp, textShadow = true)
    }
}

@Composable
private fun ProgressBar(progress: Float, height: Dp) {
    Box(Modifier.fillMaxWidth().height(height).background(HalkoColors.Background.copy(alpha = 0.7f))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(height).background(HalkoColors.Primary))
    }
}

/** Each service's own colour, so the score is recognisable at a glance without its name. */
internal fun scoreColors(rating: Rating): Pair<Color, Color> = when (rating.source) {
    Rating.Source.IMDB -> Color(0xFFF5C518) to Color.Black
    Rating.Source.RT_CRITIC, Rating.Source.RT_AUDIENCE -> Color(0xFFFA320A) to Color.White
    Rating.Source.TMDB -> Color(0xFF01B4E4) to Color(0xFF0D253F)
    Rating.Source.METACRITIC -> Color(0xFF66CC33) to Color.Black
    Rating.Source.LETTERBOXD -> Color(0xFF202830) to Color(0xFF40BCF4)
    Rating.Source.TRAKT -> Color(0xFFED1C24) to Color.White
}

/** Each server type's colour: Plex yellow, Emby green, Jellyfin purple, Silo blue. */
internal fun serverColors(kind: String): Pair<Color, Color> = when (kind) {
    tv.halko.app.provider.plex.PlexSourceFactory.KIND -> Color(0xFF282A2D) to Color(0xFFE5A00D)
    tv.halko.app.provider.jellyfin.JellyfinSourceFactory.EMBY -> Color(0xFF52B54B) to Color.White
    tv.halko.app.provider.jellyfin.JellyfinSourceFactory.JELLYFIN -> Color(0xFFAA5CC3) to Color.White
    tv.halko.app.provider.silo.SiloSourceFactory.KIND -> Color(0xFF2F7BEF) to Color.White
    else -> Scrim to Color.White
}

/** The small green tick in a poster's corner: watched. (On your server has its own mark, [PosterOnServer].) */
@Composable
fun PosterTick(description: String, compact: Boolean = false, modifier: Modifier = Modifier) {
    Box(
        modifier.size(if (compact) 10.dp else 12.dp).background(HalkoColors.Tick, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            Icons.Rounded.Check,
            contentDescription = description,
            colorFilter = ColorFilter.tint(HalkoColors.OnTick),
            modifier = Modifier.size(if (compact) 7.dp else 9.dp),
        )
    }
}

/**
 * The small mark in a poster's corner on Discover, Services and the watchlist: this title is on one of your servers, so it
 * can be played now. A play mark on the accent colour, not the green tick, which says a title has been watched.
 */
@Composable
fun PosterOnServer(compact: Boolean = false, modifier: Modifier = Modifier) {
    Box(
        modifier.size(if (compact) 12.dp else 14.dp).background(HalkoColors.Primary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            Icons.Rounded.PlayArrow,
            contentDescription = "On your server",
            colorFilter = ColorFilter.tint(HalkoColors.OnPrimary),
            modifier = Modifier.size(if (compact) 9.dp else 11.dp),
        )
    }
}
