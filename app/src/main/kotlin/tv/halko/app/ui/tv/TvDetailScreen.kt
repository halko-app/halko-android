// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvCard
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.ui.detail.DetailState
import tv.halko.app.ui.detail.ServerCopy
import tv.halko.app.ui.detail.playLabel
import tv.halko.app.ui.theme.TvOutlinedButton

@Composable
fun TvDetailScreen(
    state: DetailState,
    onPlay: (MediaRef) -> Unit,
    onOpenItem: (MediaRef) -> Unit,
    onToggleWatched: () -> Unit,
    onRetry: () -> Unit,
    playOptions: tv.halko.app.player.PlayOptions = tv.halko.app.player.PlayOptions(),
    onPlayOptions: ((tv.halko.app.player.PlayOptions) -> tv.halko.app.player.PlayOptions) -> Unit = {},
    onPlayFromStart: () -> Unit = {},
    onSelectSeason: (MediaRef) -> Unit = {},
    onOpenPerson: (String) -> Unit = {},
    watchlist: Boolean? = null,
    onToggleWatchlist: () -> Unit = {},
    rating: Int? = null,
    onRate: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    onOpenGroup: (tv.halko.app.core.model.MediaGroup) -> Unit = {},
    favourite: Boolean? = null,
    onToggleFavourite: () -> Unit = {},
    /** Opens the title in Discover to request it on a server that lacks it; shown only when there's somewhere to ask. */
    onRequest: () -> Unit = {},
) {
    when (state) {
        DetailState.Loading -> TvLoading(TvSkeleton.HERO)
        is DetailState.Failed -> TvMessage("Couldn't open this title", state.message, action = "Try again", onAction = onRetry)
        is DetailState.Loaded -> TvDetailContent(
            state, onPlay, onOpenItem, onToggleWatched, playOptions, onPlayOptions, onPlayFromStart, onSelectSeason, onOpenPerson,
            watchlist, onToggleWatchlist, rating, onRate, onShuffle, onOpenGroup, favourite, onToggleFavourite, onRequest,
        )
    }
}

@Composable
private fun TvDetailContent(
    state: DetailState.Loaded,
    onPlay: (MediaRef) -> Unit,
    onOpenItem: (MediaRef) -> Unit,
    onToggleWatched: () -> Unit,
    playOptions: tv.halko.app.player.PlayOptions,
    onPlayOptions: ((tv.halko.app.player.PlayOptions) -> tv.halko.app.player.PlayOptions) -> Unit,
    onPlayFromStart: () -> Unit,
    onSelectSeason: (MediaRef) -> Unit,
    onOpenPerson: (String) -> Unit,
    watchlist: Boolean?,
    onToggleWatchlist: () -> Unit,
    rating: Int?,
    onRate: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    onOpenGroup: (tv.halko.app.core.model.MediaGroup) -> Unit,
    favourite: Boolean?,
    onToggleFavourite: () -> Unit,
    onRequest: () -> Unit,
) {
    val media = state.item
    val children = state.children
    val details = state.details
    val background = MaterialTheme.colorScheme.background
    val primaryAction = remember { FocusRequester() }
    // Set on the first key press, so focus is only moved for the viewer before they've moved it themselves.
    var moved by remember(media.ref) { androidx.compose.runtime.mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val services = tv.halko.app.ui.common.rememberWatchOnOptions(state.offers)
    // Play stays the server's: the dialog for a missing app offers this server's copy, never the other way round.
    val playHere: (() -> Unit)? = if (media.type == MediaType.SHOW || media.type == MediaType.SEASON) {
        state.upNext?.let { next -> { onPlay(next.ref) } }
    } else {
        { onPlay(media.ref) }
    }
    val onService = rememberTvServiceAction(playFrom = state.here?.serverName, onPlayServer = playHere)
    Box(Modifier.fillMaxSize().background(background)) {
        AsyncImage(
            model = media.artwork.backdrop,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Scrims keep text legible over any artwork.
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(0f to background.copy(alpha = 0.95f), 0.5f to background.copy(alpha = 0.6f), 1f to Color.Transparent)),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.35f to Color.Transparent, 0.9f to background)),
        )

        // Once the page is scrolled its rows sit over the picture: dim it, so names don't have to be read off faces.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val scrolled = if (listState.firstVisibleItemIndex > 0) 1f else listState.firstVisibleItemScrollOffset / (size.height * 0.5f)
                    alpha = scrolled.coerceIn(0f, 1f) * 0.85f
                }
                .background(background),
        )

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = TvSafeVertical),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize().onPreviewKeyEvent {
                if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) moved = true
                false
            },
        ) {
            // The hero fills the first screen, so the title, actions and backdrop are all visible on open.
            item {
                TvDetailHero(
                    media = media,
                    details = details,
                    servers = state.servers,
                    primaryAction = primaryAction,
                    resumeElsewhereMs = state.resumeElsewhereMs,
                    onPlay = onPlay,
                    onToggleWatched = onToggleWatched,
                    onOpenItem = onOpenItem,
                    watchlist = watchlist,
                    onToggleWatchlist = onToggleWatchlist,
                    favourite = favourite,
                    onToggleFavourite = onToggleFavourite,
                    rating = rating,
                    onRate = onRate,
                    onShuffle = onShuffle,
                    requestLabel = state.requestPlaces.takeIf { p -> p.any { it.status?.blocksRequest != true } }
                        ?.let { tv.halko.app.ui.discover.requestMoreLabel(it) },
                    onRequest = onRequest,
                    // At least a screen tall, growing when a title has many choices so nothing is cut off.
                    // Coming back up to the actions must show the whole hero (logo and title), not just the buttons.
                    modifier = Modifier
                        .onFocusChanged { if (it.hasFocus && listState.firstVisibleItemIndex + listState.firstVisibleItemScrollOffset > 0) scope.launch { listState.animateScrollToItem(0) } }
                        .fillParentMaxWidth()
                        .heightIn(min = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp),
                    playOptions = playOptions,
                    onPlayOptions = onPlayOptions,
                    onPlayFromStart = onPlayFromStart,
                    upNext = state.upNext,
                    onTrailer = tv.halko.app.ui.common.rememberTrailerOpener(onPlay),
                    here = state.here,
                    services = services,
                    onService = onService,
                )
            }
            if (media.type == MediaType.EPISODE && (state.previousEpisode != null || state.nextEpisode != null)) {
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        modifier = Modifier.padding(horizontal = TvSafeHorizontal),
                    ) {
                        state.previousEpisode?.let { NeighbourEpisode("Previous episode", it, onOpenItem) }
                        state.nextEpisode?.let { NeighbourEpisode("Next episode", it, onOpenItem) }
                    }
                }
            }
            if (media.type == MediaType.SHOW && children.isNotEmpty()) {
                item { TvSeasonTabs(state, onSelectSeason, onOpenItem) }
            } else if (children.isNotEmpty()) {
                item {
                    Column {
                        TvRowTitle(if (media.type == MediaType.SHOW) "Seasons" else "Episodes")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
                            horizontalArrangement = Arrangement.spacedBy(PosterGap),
                        ) {
                            items(children, key = { it.ref.itemId }) { child ->
                                if (child.type == MediaType.EPISODE) {
                                    TvEpisodeCard(child, onClick = { onOpenItem(child.ref) })
                                } else {
                                    TvPosterCard(child.copy(showTitle = null), onClick = { onOpenItem(child.ref) })
                                }
                            }
                        }
                    }
                }
            }
            details?.let { tvDetailSections(it, onOpenPerson) }
            details?.extras?.takeIf { it.isNotEmpty() }?.let { extras ->
                item(key = "extras") {
                    Column {
                        TvRowTitle("Extras")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
                            horizontalArrangement = Arrangement.spacedBy(PosterGap),
                        ) {
                            items(extras, key = { "extra:${it.ref.itemId}" }) { extra -> TvExtraCard(extra, onClick = { onPlay(extra.ref) }) }
                        }
                    }
                }
            }
            tvShelfRows(state.related, onOpenItem)
            if (state.collections.isNotEmpty()) {
                item(key = "also-in") {
                    Column {
                        TvRowTitle("Also in")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
                            horizontalArrangement = Arrangement.spacedBy(PosterGap),
                        ) {
                            items(state.collections, key = { "group:${it.kind}:${it.ref.itemId}" }) { group ->
                                Box(Modifier.width(LocalPosterWidth.current)) { GroupCard(group, onClick = { onOpenGroup(group) }) }
                            }
                        }
                    }
                }
            }
        }
    }
    // A show's Play button (its next episode) arrives after the page: until then the first action holds focus, so
    // focus moves on to Play when it appears, unless the viewer has already moved.
    val focusMemory = currentFocusMemory()
    LaunchedEffect(media.ref, state.upNext != null) {
        if (moved) return@LaunchedEffect
        // Coming back to the page: the card the viewer left from takes focus again, and the page keeps its place.
        if (focusMemory.awaitRestore()) {
            moved = true
            return@LaunchedEffect
        }
        androidx.compose.runtime.withFrameNanos { }
        runCatching { primaryAction.requestFocus() }
        // Focusing the actions must not scroll the hero out of view.
        listState.scrollToItem(0)
    }
}

/** Season tabs with the open season's episodes underneath, scrolled to the next one to watch. */
@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
private fun TvSeasonTabs(state: DetailState.Loaded, onSelectSeason: (MediaRef) -> Unit, onOpenItem: (MediaRef) -> Unit) {
    Column {
        LazyRow(
            contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(bottom = 16.dp),
        ) {
            items(state.children, key = { it.ref.itemId }) { season ->
                TvChip(seasonLabel(season), selected = season.ref == state.selectedSeason, onClick = { onSelectSeason(season.ref) })
            }
        }
        val episodes = state.seasonEpisodes
        val start = episodes.indexOfFirst { it.ref == state.upNext?.ref }.coerceAtLeast(0)
        // A new list state per season, opening on the next episode to watch.
        val rowState = androidx.compose.runtime.key(state.selectedSeason) { rememberLazyListState(initialFirstVisibleItemIndex = start) }
        if (episodes.isEmpty()) {
            // Keeps the page from jumping while a season loads.
            Spacer(Modifier.height(EpisodeCardWidth * 9f / 16f + 32.dp))
        } else {
            LazyRow(
                state = rowState,
                contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(episodes, key = { it.ref.itemId }) { episode ->
                    TvEpisodeCard(episode, onClick = { onOpenItem(episode.ref) })
                }
            }
        }
    }
}

internal fun seasonLabel(season: MediaItem): String = when {
    season.seasonNumber == 0 -> "Specials"
    season.title.isNotBlank() -> season.title
    else -> "Season ${season.seasonNumber}"
}

/** An extra: its still with the running time, the title, and what kind it is. OK plays it. */
@Composable
private fun TvExtraCard(extra: tv.halko.app.core.model.Extra, onClick: () -> Unit) {
    Column(Modifier.width(EpisodeCardWidth)) {
        TvCard(
            onClick = onClick,
            modifier = Modifier.rememberFocus("extra:${extra.ref.source.value}/${extra.ref.itemId}").fillMaxWidth().aspectRatio(16f / 9f),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                if (extra.thumb != null) {
                    AsyncImage(model = extra.thumb, contentDescription = extra.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center).size(36.dp),
                    )
                }
                extra.durationMs?.takeIf { it >= 1_000 }?.let { ms ->
                    Text(
                        tv.halko.app.player.formatTime(ms),
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(extra.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        extra.kind?.takeIf { !it.equals(extra.title, ignoreCase = true) }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
fun TvEpisodeCard(item: MediaItem, onClick: () -> Unit) {
    val menu = LocalMediaMenu.current
    Column(Modifier.width(EpisodeCardWidth)) {
        TvCard(
            onClick = onClick,
            onLongClick = menu?.let { m -> { m.open(item) } },
            modifier = Modifier.rememberFocus("ep:${item.ref.source.value}/${item.ref.itemId}").fillMaxWidth().aspectRatio(16f / 9f),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                AsyncImage(
                    model = tv.halko.app.data.settings.Spoilers.picture(item, tv.halko.app.data.settings.LocalPosterOverlays.current.hideSpoilers),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (item.watchState.watched) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = "Watched",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(22.dp),
                    )
                }
                item.watchState.progress?.takeIf { it > 0f && !item.watchState.watched }?.let { CardProgress(it, Modifier.align(Alignment.BottomStart)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            listOfNotNull(item.episodeNumber?.let { "$it." }, item.title).joinToString(" "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "Previous episode" / "Next episode" on an episode's page. */
@Composable
private fun NeighbourEpisode(label: String, episode: tv.halko.app.core.model.MediaItem, onOpenItem: (MediaRef) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(bottom = 12.dp))
        TvEpisodeCard(episode, onClick = { onOpenItem(episode.ref) })
    }
}
