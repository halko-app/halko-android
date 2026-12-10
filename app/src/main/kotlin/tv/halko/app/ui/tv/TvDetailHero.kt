// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.tv.material3.LocalContentColor
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.player.PlayOptions
import tv.halko.app.ui.detail.PrePlayMenu
import tv.halko.app.ui.detail.ServerCopy
import tv.halko.app.ui.detail.prePlayMenus
import tv.halko.app.ui.detail.crewLine
import tv.halko.app.ui.detail.eyebrow
import tv.halko.app.ui.detail.heroBadges
import tv.halko.app.ui.detail.playLabel
import tv.halko.app.ui.detail.resumesAt
import tv.halko.app.core.model.episodePlayLabel
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvOutlinedButton

/**
 * The top of a title page: poster and everything about the title, anchored to the bottom of the first screen over
 * the backdrop, with the actions last so they sit just above the rows below.
 */
@Composable
internal fun TvDetailHero(
    media: MediaItem,
    details: TitleDetails?,
    servers: List<ServerCopy>,
    primaryAction: FocusRequester,
    onPlay: (MediaRef) -> Unit,
    onToggleWatched: () -> Unit,
    onOpenItem: (MediaRef) -> Unit,
    modifier: Modifier = Modifier,
    /** Pre-play choices (version, audio, subtitles, quality) and Play from start. */
    playOptions: PlayOptions = PlayOptions(),
    onPlayOptions: ((PlayOptions) -> PlayOptions) -> Unit = {},
    onPlayFromStart: () -> Unit = {},
    /** For a show or season: the episode Play starts ("Resume S2 E3"). */
    upNext: MediaItem? = null,
    /** Progress on another server's copy when this one has none: Play resumes there. */
    resumeElsewhereMs: Long? = null,
    onTrailer: (tv.halko.app.core.model.Trailer) -> Unit = {},
    /** On the watchlist or not; null hides the button (no watchlist for this title or server). */
    watchlist: Boolean? = null,
    onToggleWatchlist: () -> Unit = {},
    /** A favourite or not; null hides the button (the server has no favourites, or it's an episode). */
    favourite: Boolean? = null,
    onToggleFavourite: () -> Unit = {},
    /** The profile's rating (1–10) and a way to change it; no button when [onRate] is null. */
    rating: Int? = null,
    onRate: (() -> Unit)? = null,
    /** Shows and seasons: play every episode in random order. */
    onShuffle: (() -> Unit)? = null,
    /** "Request on <server>" for a server that lacks the title; null hides the button. */
    requestLabel: String? = null,
    onRequest: () -> Unit = {},
    /** This server, shown alone before the services when no other server has the title. */
    here: ServerCopy? = null,
    /** The viewer's streaming services that carry it, after the servers in "Available on". */
    services: List<tv.halko.app.data.discover.WatchOnOption> = emptyList(),
    onService: (tv.halko.app.data.discover.WatchOnOption) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val playable = media.type == MediaType.MOVIE || media.type == MediaType.EPISODE
    val episode = upNext?.takeIf { !playable }
    Box(modifier) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = TvSafeHorizontal, end = TvSafeHorizontal, bottom = 20.dp),
        ) {
            val landscape = media.type == MediaType.EPISODE
            val poster = if (landscape) media.artwork.thumb ?: media.artwork.backdrop else media.artwork.poster
            if (poster != null) {
                AsyncImage(
                    model = poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(if (landscape) 272.dp else 160.dp)
                        .aspectRatio(if (landscape) 16f / 9f else 2f / 3f)
                        .clip(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium))
                        .background(colors.surfaceVariant),
                )
            }
            Column(Modifier.widthIn(max = 720.dp)) {
                val eyebrow = media.eyebrow(details)
                if (eyebrow.isNotEmpty()) {
                    Text(
                        eyebrow,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.6.sp,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                TitleOrLogo(media)
                details?.tagline?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyLarge,
                        fontStyle = FontStyle.Italic,
                        color = colors.onBackground.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(14.dp))
                // Wraps onto a second line rather than squeezing the last score when there are many badges.
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    heroBadges(media, details, tv.halko.app.ui.common.LocalCountry.current).forEach { fact ->
                        when (fact) {
                            is tv.halko.app.ui.detail.TitleFact.Rated ->
                                tv.halko.app.ui.common.AgeRatingBadge(fact.rating, MaterialTheme.typography.labelMedium, colors.onBackground)
                            is tv.halko.app.ui.detail.TitleFact.Plain -> HeroBadge(fact.text)
                        }
                    }
                }
                // Scores have their own line under the details, so neither line wraps into the other.
                val scores = tv.halko.app.data.settings.LocalPosterOverlays.current.titlePageScores(details?.ratings.orEmpty())
                if (scores.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        scores.forEach { RatingBadge(it) }
                    }
                }
                (if (tv.halko.app.data.settings.Spoilers.hides(media, tv.halko.app.data.settings.LocalPosterOverlays.current.hideSpoilers)) tv.halko.app.data.settings.Spoilers.HIDDEN_SYNOPSIS else media.overview)?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(14.dp))
                    TvOverview(media.title, it)
                }
                val crew = details?.crewLine()
                val genres = details?.genres.orEmpty().ifEmpty { media.genres }.take(4)
                if (crew != null || genres.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        crew?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                        }
                        genres.forEach { GenrePill(it) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (playable) {
                        TvButton(onClick = { onPlay(media.ref) }, modifier = Modifier.focusRequester(primaryAction)) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(media.playLabel(resumeElsewhereMs))
                        }
                    }
                    if (episode != null) {
                        TvButton(onClick = { onPlay(episode.ref) }, modifier = Modifier.focusRequester(primaryAction)) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(episode.episodePlayLabel())
                        }
                    }
                    // The rest are icon buttons; each shows its label when focused.
                    onShuffle?.let { shuffle ->
                        TvActionButton(androidx.compose.material.icons.Icons.Rounded.Shuffle, "Shuffle", shuffle)
                    }
                    if (playable && media.resumesAt(resumeElsewhereMs) != null) {
                        TvActionButton(Icons.Rounded.Replay, "Play from start", {
                            onPlayFromStart()
                            onPlay(media.ref)
                        })
                    }
                    TvActionButton(
                        if (media.watchState.watched) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        if (media.watchState.watched) "Watched" else "Mark watched",
                        onToggleWatched,
                        active = media.watchState.watched,
                        modifier = if (playable || episode != null) Modifier else Modifier.focusRequester(primaryAction),
                    )
                    watchlist?.let { on ->
                        TvActionButton(
                            if (on) androidx.compose.material.icons.Icons.Rounded.BookmarkAdded else androidx.compose.material.icons.Icons.Rounded.BookmarkBorder,
                            if (on) "On watchlist" else "Add to watchlist",
                            onToggleWatchlist,
                            active = on,
                        )
                    }
                    favourite?.let { on ->
                        TvActionButton(
                            if (on) androidx.compose.material.icons.Icons.Rounded.Favorite else androidx.compose.material.icons.Icons.Rounded.FavoriteBorder,
                            if (on) "Favourite" else "Add to favourites",
                            onToggleFavourite,
                            active = on,
                        )
                    }
                    onRate?.let { rate ->
                        TvActionButton(
                            if (rating != null) androidx.compose.material.icons.Icons.Rounded.Star else androidx.compose.material.icons.Icons.Rounded.StarBorder,
                            rating?.let { "Your rating: ${starsLabel(it)}" } ?: "Rate",
                            rate,
                            active = rating != null,
                        )
                    }
                    details?.trailer?.let { trailer ->
                        TvActionButton(Icons.Rounded.Theaters, "Trailer", { onTrailer(trailer) })
                    }
                    requestLabel?.let { label ->
                        TvActionButton(androidx.compose.material.icons.Icons.Rounded.Download, label, onRequest)
                    }
                }
                media.watchState.progress?.takeIf { playable && it > 0f && !media.watchState.watched }?.let { progress ->
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.width(240.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(colors.onBackground.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxWidth(progress).height(3.dp).background(tv.halko.app.ui.theme.HalkoColors.Primary))
                    }
                }
                if (playable) {
                    Spacer(Modifier.height(14.dp))
                    TvPrePlayOptions(prePlayMenus(details, playOptions), onPlayOptions)
                }
                if (episode != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        episode.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    episode.watchState.progress?.takeIf { it > 0f && !episode.watchState.watched }?.let { progress ->
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.width(240.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(colors.onBackground.copy(alpha = 0.25f))) {
                            Box(Modifier.fillMaxWidth(progress).height(3.dp).background(tv.halko.app.ui.theme.HalkoColors.Primary))
                        }
                    }
                }
                val playable = tv.halko.app.data.discover.WatchOn.playable(services)
                val shownServers = if (servers.isEmpty() && playable.isNotEmpty()) listOfNotNull(here) else servers
                if (shownServers.isNotEmpty() || playable.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    TvAvailableOn(shownServers, onOpenItem, playable, onService)
                }
            }
        }
    }
}

/**
 * The overview, three lines at most. When it's cut short it can be focused, and OK shows all of it.
 */
@Composable
internal fun TvOverview(title: String, text: String, maxLines: Int = 3) {
    var cut by remember(text) { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val body = @Composable {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onBackground.copy(alpha = 0.9f),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (it.hasVisualOverflow) cut = true },
        )
    }
    if (!cut) {
        body()
    } else {
        tv.halko.app.ui.theme.TvSurface(
            onClick = { open = true },
            shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
            scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
            colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                contentColor = colors.onBackground,
                focusedContainerColor = colors.onBackground.copy(alpha = 0.12f),
                focusedContentColor = colors.onBackground,
            ),
            // Pulled out by its own padding, so its text lines up with everything above and below.
            modifier = Modifier.offset(x = (-8).dp),
        ) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                body()
                Text("More", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = colors.primary)
            }
        }
    }
    if (open) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { open = false }) {
            val close = remember { FocusRequester() }
            androidx.tv.material3.Surface(
                shape = RoundedCornerShape(16.dp),
                colors = androidx.tv.material3.SurfaceDefaults.colors(containerColor = colors.surface),
                modifier = Modifier.widthIn(max = 720.dp),
            ) {
                Column(Modifier.padding(28.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurface,
                        modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    )
                    Spacer(Modifier.height(20.dp))
                    TvButton(onClick = { open = false }, modifier = Modifier.focusRequester(close)) { Text("Close") }
                }
            }
            androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { close.requestFocus() } }
        }
    }
}

/**
 * The title's logo when the server has one (falling back to text if it fails to load), otherwise large text. Light themes
 * use text: most logos are white, which their pale page would hide.
 */
@Composable
private fun TitleOrLogo(media: MediaItem) {
    var logoFailed by remember(media.artwork.logo) { mutableStateOf(false) }
    val logo = media.artwork.logo?.takeUnless { logoFailed || media.type == MediaType.EPISODE || tv.halko.app.ui.theme.LocalHalkoPalette.current.isLight }
    if (logo != null) {
        AsyncImage(
            model = logo,
            contentDescription = media.title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            onError = { logoFailed = true },
            modifier = Modifier.height(80.dp).widthIn(max = 400.dp).fillMaxWidth(),
        )
    } else {
        Text(
            media.title,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeroBadge(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        modifier = Modifier
            .border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(tv.halko.app.ui.theme.Radius.small))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun GenrePill(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** Version · Audio · Subtitles · Quality: each shows its current choice and opens a list on OK. */
@Composable
private fun TvPrePlayOptions(menus: List<PrePlayMenu>, onChange: ((PlayOptions) -> PlayOptions) -> Unit) {
    var open by remember { mutableStateOf<PrePlayMenu?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        menus.forEach { menu -> OptionChip(menu.title, menu.current) { open = menu } }
    }
    open?.let { menu ->
        TvChoiceDialog(
            title = menu.title,
            choices = menu.choices.map { it.label to it.selected },
            onPick = { i -> onChange(menu.choices[i].apply) },
            onDismiss = { open = null },
        )
    }
}

@Composable
private fun OptionChip(title: String, value: String, onClick: () -> Unit) {
    tv.halko.app.ui.theme.TvSurface(
        onClick = onClick,
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f),
            contentColor = MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = tv.halko.app.ui.theme.HalkoColors.Focus,
            focusedContentColor = tv.halko.app.ui.theme.HalkoColors.OnFocus,
        ),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).widthIn(max = 260.dp)) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, letterSpacing = 1.sp, maxLines = 1)
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A list of choices in a dialog, opening on the selected one. */
@Composable
internal fun TvChoiceDialog(
    title: String,
    choices: List<Pair<String, Boolean>>,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    /** The row to focus on opening; the selected one when not given. */
    focused: Int? = null,
) {
    val focus = remember { FocusRequester() }
    val start = (focused ?: choices.indexOfFirst { it.second }).coerceIn(0, (choices.size - 1).coerceAtLeast(0))
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.tv.material3.Surface(
            shape = RoundedCornerShape(16.dp),
            colors = androidx.tv.material3.SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.widthIn(min = 320.dp, max = 480.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp))
                androidx.compose.foundation.lazy.LazyColumn(
                    // Starts at the focused row, so it can take focus even when it would be out of sight.
                    state = androidx.compose.foundation.lazy.rememberLazyListState(start),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = TvFocusRoom),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                ) {
                    items(choices.size) { i ->
                        val (label, selected) = choices[i]
                        tv.halko.app.ui.theme.ListItem(
                            selected = selected,
                            onClick = {
                                onPick(i)
                                onDismiss()
                            },
                            headlineContent = { Text(label) },
                            modifier = if (i == start) Modifier.focusRequester(focus) else Modifier,
                        )
                    }
                }
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
