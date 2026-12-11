// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import tv.halko.app.data.settings.LocalPosterOverlays
import tv.halko.app.ui.common.TitleName
import androidx.compose.ui.unit.em
import tv.halko.app.ui.common.PosterOverlayLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import tv.halko.app.ui.common.cardLabel
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import tv.halko.app.data.HomeRow
import tv.halko.app.ui.home.HomeUiState
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import tv.halko.app.ui.home.HomeSection
import tv.halko.app.ui.home.rowContext
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Explore
import tv.halko.app.ui.home.OnNowCard
import tv.halko.app.ui.theme.TvOutlinedButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Fallback poster width; screens use [LocalPosterWidth], sized so a row holds the chosen number of posters. */
internal val PosterWidth = 120.dp

/** Gap between posters in rows and grids. */
internal val PosterGap = 16.dp

/** Poster width for the current screen, provided by the TV shell from the screen width and the posters-per-row setting. */
internal val LocalPosterWidth = androidx.compose.runtime.staticCompositionLocalOf { PosterWidth }

/** Width of one poster when [perRow] fit across [contentWidth] inside the TV-safe margins. */
internal fun posterWidthFor(contentWidth: androidx.compose.ui.unit.Dp, perRow: Int): androidx.compose.ui.unit.Dp =
    ((contentWidth - TvSafeHorizontal * 2 - PosterGap * (perRow - 1)) / perRow).coerceAtLeast(72.dp)

/** Landscape episode cards. */
internal val EpisodeCardWidth = 236.dp

/**
 * Screen margins. Current TVs don't overscan, so these are slimmer than the old 5% overscan keylines (48 × 27 dp),
 * giving rows more room while keeping text clear of the bezel.
 */
internal val TvSafeHorizontal = 40.dp
internal val TvSafeVertical = 24.dp

/**
 * Room at each end of a list of rows for the focused row's lift (list items grow 5 % when focused), so the first and
 * last rows aren't cut off by the list's edge.
 */
internal val TvFocusRoom = 4.dp

@Composable
fun TvHomeScreen(
    state: HomeUiState,
    onOpenItem: (MediaRef) -> Unit,
    onAddSource: () -> Unit,
    onPlay: (MediaRef) -> Unit = onOpenItem,
    onOpenChannel: (tv.halko.app.core.model.Channel) -> Unit = {},
    onRetry: () -> Unit = {},
    onAddPlaylist: () -> Unit = onAddSource,
    onOpenGroup: (tv.halko.app.core.model.MediaGroup) -> Unit = {},
    /** A row's end card: Discover or the whole watchlist. */
    onOpenEnd: (tv.halko.app.data.HomeRow.End) -> Unit = {},
    /** OK on a Continue watching card resumes it (a setting); otherwise it opens the title page. */
    continueOkResumes: Boolean = false,
) {
    when (state) {
        HomeUiState.Loading -> TvLoading(TvSkeleton.ROWS, showHeader = false)
        HomeUiState.NoSources -> TvWelcome(onAddSource, onAddPlaylist)
        is HomeUiState.Content -> if (state.isEmpty) {
            if (state.failedSourceCount > 0) {
                TvMessage(
                    "Couldn't reach your servers",
                    "Check they're online and on the same network, then try again.",
                    action = "Try again",
                    onAction = onRetry,
                    secondary = "Media servers",
                    onSecondary = onAddSource,
                )
            } else {
                TvMessage("Nothing here yet", "Start watching something and it will appear here.")
            }
        } else {
            TvHomeRows(state, onOpenItem, onPlay, onOpenChannel, onOpenGroup, onOpenEnd, continueOkResumes)
        }
    }
}

@Composable
private fun TvHomeRows(
    state: HomeUiState.Content,
    onOpenItem: (MediaRef) -> Unit,
    onPlay: (MediaRef) -> Unit,
    onOpenChannel: (tv.halko.app.core.model.Channel) -> Unit,
    onOpenGroup: (tv.halko.app.core.model.MediaGroup) -> Unit,
    onOpenEnd: (tv.halko.app.data.HomeRow.End) -> Unit,
    continueOkResumes: Boolean,
) {
    val first = remember { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val hasFeatured = state.featured.isNotEmpty()
    // Set once Home has given its first focus, or the viewer has pressed a key on it. Focus the system gives a card
    // by itself while Home waits doesn't count, so the featured title still takes it when it arrives.
    val firstFocusDone = remember { booleanArrayOf(false) }
    // The featured titles can take many seconds on a large catalogue; Home waits for them only briefly, so the remote
    // always has something to act on.
    var waitedOut by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(state.featuredPending) {
        if (state.featuredPending) {
            kotlinx.coroutines.delay(FEATURED_FOCUS_WAIT_MS)
            waitedOut = true
        }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = if (hasFeatured) 0.dp else TvSafeVertical, bottom = TvSafeVertical),
        verticalArrangement = Arrangement.spacedBy(RowGap),
        modifier = Modifier.fillMaxSize().featuredFade(listState).then(backToTop(listState, first)).onPreviewKeyEvent {
            if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) firstFocusDone[0] = true
            false
        },
    ) {
        if (hasFeatured) {
            item(key = FEATURED_KEY) {
                TvFeatured(
                    state.featured,
                    primary = first,
                    onPlay = onPlay,
                    onOpenItem = onOpenItem,
                    // Coming back up to the featured title shows all of it.
                    modifier = Modifier.onFocusScrollTop { scope.launch { listState.animateScrollToItem(0) } },
                )
            }
        }
        state.sections.forEachIndexed { sectionIndex, section ->
            item(key = section.key) {
                val focusFirst = !hasFeatured && sectionIndex == 0
                when (section) {
                    is HomeSection.Media -> TvMediaRow(
                        section.row,
                        onOpenItem,
                        onOpenGroup,
                        onOpenEnd,
                        if (focusFirst) first else null,
                        onPlay = onPlay.takeIf { continueOkResumes },
                    )
                    is HomeSection.OnNow -> TvRowColumn("On now") {
                        itemsIndexed(section.cards, key = { _, c -> "${c.channel.playlist.value}/${c.channel.id}" }) { i, card ->
                            TvOnNowCard(
                                card,
                                onClick = { onOpenChannel(card.channel) },
                                modifier = if (focusFirst && i == 0) Modifier.focusRequester(first) else Modifier,
                            )
                        }
                    }
                }
            }
        }
    }
    // Home starts on the featured title. The rows can arrive first, so for a moment Home gives no focus (after
    // [FEATURED_FOCUS_WAIT_MS] it starts on the first card instead, and keeps it): a card
    // focused meanwhile would lose it to the featured title's Play button seconds later, and OK would play that film.
    val focusMemory = currentFocusMemory()
    LaunchedEffect(hasFeatured, state.featuredPending, waitedOut) {
        val target = homeFirstFocus(hasFeatured, state.featuredPending && !waitedOut, firstFocusDone[0])
        if (target == HomeFirstFocus.NONE) return@LaunchedEffect
        // Coming back to Home: the card the viewer left from takes focus again, and Home keeps its place.
        if (focusMemory.awaitRestore()) {
            firstFocusDone[0] = true
            return@LaunchedEffect
        }
        if (target == HomeFirstFocus.FEATURED) listState.scrollToItem(0)
        // A row added in this frame may not be attached yet: try again once on the next frame.
        var placed = runCatching { first.requestFocus() }.getOrDefault(false)
        if (!placed) {
            withFrameNanos { }
            if (firstFocusDone[0]) return@LaunchedEffect
            if (target == HomeFirstFocus.FEATURED) listState.scrollToItem(0)
            placed = runCatching { first.requestFocus() }.getOrDefault(false)
        }
        if (placed) firstFocusDone[0] = true
    }
}

/** How long Home holds first focus back for featured titles still being chosen, before it starts on the first card. */
internal const val FEATURED_FOCUS_WAIT_MS = 2_000L

/** Where Home puts focus when it opens or its content changes. */
internal enum class HomeFirstFocus { FEATURED, FIRST_ROW, NONE }

/**
 * Home's first focus: the featured title's Play button when there is one, else the first card. While the featured
 * titles are still being chosen it waits. [done]: Home has already given its first focus, or the viewer has pressed a
 * key on it; focus is then never moved.
 */
internal fun homeFirstFocus(hasFeatured: Boolean, featuredPending: Boolean, done: Boolean): HomeFirstFocus = when {
    done -> HomeFirstFocus.NONE
    hasFeatured -> HomeFirstFocus.FEATURED
    featuredPending -> HomeFirstFocus.NONE
    else -> HomeFirstFocus.FIRST_ROW
}

private fun Modifier.onFocusScrollTop(onFocus: () -> Unit): Modifier =
    this.onFocusChanged { if (it.hasFocus) onFocus() }

/** A titled horizontal row inside the TV-safe margins. */
@Composable
private fun TvRowColumn(
    title: String,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Column {
        TvRowTitle(title)
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
            horizontalArrangement = Arrangement.spacedBy(PosterGap),
            content = content,
        )
    }
}

@Composable
private fun TvMediaRow(
    row: HomeRow,
    onOpenItem: (MediaRef) -> Unit,
    onOpenGroup: (tv.halko.app.core.model.MediaGroup) -> Unit,
    onOpenEnd: (tv.halko.app.data.HomeRow.End) -> Unit,
    first: FocusRequester?,
    /** Set when OK on a Continue watching card resumes it rather than opening the title page. */
    onPlay: ((MediaRef) -> Unit)? = null,
) {
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    var focusedKey by remember { mutableStateOf<String?>(null) }
    fun Modifier.tracked(key: String) = onFocusChanged {
        if (it.hasFocus) focusedKey = key else if (focusedKey == key) focusedKey = null
    }
    val firstKey = row.groups.firstOrNull()?.let(::groupKey) ?: row.items.firstOrNull()?.let(::itemKey)
    // The title just watched moves to the front of Continue watching while the row keeps its scroll; bring the
    // focused card back into view rather than leave it under the side rail.
    LaunchedEffect(focusedKey, firstKey) {
        if (scrollRowToStart(focusedKey, firstKey, rowState.firstVisibleItemIndex, rowState.firstVisibleItemScrollOffset)) {
            rowState.scrollToItem(0)
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalHomeRow provides row.rowContext()) {
    TvRowColumn(row.title, rowState) {
        itemsIndexed(row.groups, key = { _, g -> groupKey(g) }) { i, group ->
            val modifier = (if (first != null && i == 0) Modifier.focusRequester(first) else Modifier).tracked(groupKey(group))
            Box(Modifier.width(LocalPosterWidth.current)) { GroupCard(group, modifier) { onOpenGroup(group) } }
        }
        itemsIndexed(row.items, key = { _, it -> itemKey(it) }) { i, item ->
            val modifier = (if (first != null && i == 0) Modifier.focusRequester(first) else Modifier).tracked(itemKey(item))
            if (row.kind == HomeRow.Kind.CONTINUE_WATCHING) {
                // OK opens the title page, where Resume comes first, unless the viewer chose OK to resume. The remote's
                // play button resumes either way, and holding OK offers what OK doesn't do first.
                if (onPlay != null) {
                    TvContinueCard(item, onClick = { onPlay(item.ref) }, modifier = modifier, okResumes = true)
                } else {
                    TvContinueCard(item, onClick = { onOpenItem(item.ref) }, modifier = modifier)
                }
            } else {
                TvPosterCard(item = item, onClick = { onOpenItem(item.ref) }, modifier = modifier, caption = row.captions[item.ref])
            }
        }
        row.end?.let { end ->
            item(key = "end-" + end.name) {
                // Alone in its row (a watchlist no server has yet), the end card takes the first focus.
                val alone = first != null && row.items.isEmpty() && row.groups.isEmpty()
                TvRowEndCard(end, if (alone) Modifier.focusRequester(first!!) else Modifier) { onOpenEnd(end) }
            }
        }
    }
    }
}

private fun groupKey(group: tv.halko.app.core.model.MediaGroup) = "${group.ref.source.value}/${group.kind}/${group.ref.itemId}"
private fun itemKey(item: MediaItem) = "${item.ref.source.value}/${item.ref.itemId}"

/**
 * Whether a row should scroll back to its start: the focused card is now its first, but the row is still scrolled, so
 * that card sits off screen or under the side rail.
 */
internal fun scrollRowToStart(focusedKey: String?, firstKey: String?, firstVisibleIndex: Int, firstVisibleOffset: Int): Boolean =
    focusedKey != null && focusedKey == firstKey && (firstVisibleIndex > 0 || firstVisibleOffset > 0)

/** The end of Trending now: a poster-sized card that opens Discover, where the titles you don't have are. */
@Composable
private fun TvRowEndCard(end: tv.halko.app.data.HomeRow.End, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val backdrop = LocalFocusBackdrop.current
    tv.halko.app.ui.theme.TvCard(
        onClick = onClick,
        modifier = modifier
            .rememberFocus("end-" + end.name)
            .onFocusChanged { if (it.isFocused) backdrop?.show(null) }
            .width(LocalPosterWidth.current)
            .aspectRatio(2f / 3f),
    ) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(rowEndIcon(end), contentDescription = null, modifier = Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            tv.halko.app.ui.common.FittedLabel(end.label, MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Featured titles at the top of Home, taking turns every few seconds: backdrop, logo, a line of detail and actions. */
@Composable
private fun TvFeatured(
    items: List<MediaItem>,
    primary: FocusRequester,
    onPlay: (MediaRef) -> Unit,
    onOpenItem: (MediaRef) -> Unit,
    modifier: Modifier = Modifier,
) {
    var index by remember(items) { mutableIntStateOf(0) }
    // Hold the current title while its buttons have focus, so OK plays what's on screen.
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(items, held) {
        while (items.size > 1 && !held) {
            delay(FEATURED_TURN_MS)
            index = (index + 1) % items.size
        }
    }
    val item = items[index.coerceIn(0, items.lastIndex)]
    val background = MaterialTheme.colorScheme.background
    val backdrop = LocalFocusBackdrop.current
    Box(
        modifier.fillMaxWidth().height(FeaturedHeight).onFocusChanged {
            held = it.hasFocus
            if (it.hasFocus) backdrop?.show(null)
        },
    ) {
        Crossfade(targetState = item, label = "featured") { shown ->
            AsyncImage(
                model = shown.artwork.backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to background.copy(alpha = 0.92f), 0.55f to background.copy(alpha = 0.35f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to background)))
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = TvSafeHorizontal, bottom = 4.dp).width(480.dp),
        ) {
            FeaturedTitle(item)
            Spacer(Modifier.height(8.dp))
            val facts = listOfNotNull(
                tv.halko.app.ui.detail.plainFact(item.year?.toString()),
                tv.halko.app.ui.detail.ratedFact(item.contentRating, tv.halko.app.ui.common.LocalCountry.current),
                tv.halko.app.ui.detail.plainFact(item.genres.take(3).joinToString(" · ")),
            )
            if (facts.isNotEmpty()) {
                tv.halko.app.ui.detail.TitleFactsLine(facts, MaterialTheme.typography.labelLarge, MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
            }
            item.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item.type == tv.halko.app.core.model.MediaType.MOVIE) {
                    TvButton(onClick = { onPlay(item.ref) }, modifier = Modifier.focusRequester(primary)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (item.watchState.positionMs > 0) "Resume" else "Play")
                    }
                    TvOutlinedButton(onClick = { onOpenItem(item.ref) }) { Text("More info") }
                } else {
                    TvButton(onClick = { onOpenItem(item.ref) }, modifier = Modifier.focusRequester(primary)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Watch")
                    }
                }
                if (items.size > 1) {
                    Spacer(Modifier.width(12.dp))
                    items.indices.forEach { i ->
                        Box(
                            Modifier
                                .size(if (i == index) 8.dp else 6.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(if (i == index) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedTitle(item: MediaItem) {
    var logoFailed by remember(item.artwork.logo) { mutableStateOf(false) }
    // Most logos are white, which a light theme's pale page would hide.
    val logo = item.artwork.logo?.takeUnless { logoFailed || tv.halko.app.ui.theme.LocalHalkoPalette.current.isLight }
    if (logo != null) {
        AsyncImage(
            model = logo,
            contentDescription = item.title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            onError = { logoFailed = true },
            modifier = Modifier.height(80.dp).fillMaxWidth(0.8f),
        )
    } else {
        Text(item.title, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Continue watching: the episode still (or backdrop) with progress and what's left. */
@Composable
fun TvContinueCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    /** OK resumes: the focused card shows a play mark, and the menu leads with the title page. */
    okResumes: Boolean = false,
) {
    val menu = LocalMediaMenu.current
    val row = LocalHomeRow.current
    val backdrop = LocalFocusBackdrop.current
    val play = LocalPlayTitle.current
    var focused by remember { mutableStateOf(false) }
    Column(modifier.width(ContinueCardWidth)) {
        TvCard(
            onClick = onClick,
            // Hold OK (or Menu): resume (or the title page), play from start, remove from Continue watching, go to show, watched.
            onLongClick = onLongClick ?: menu?.let { m -> { m.open(item, continueRow = true, row = row, okResumes = okResumes) } },
            onPlay = play?.let { p -> { p(item.ref) } },
            modifier = Modifier
                .rememberFocus("cw:${item.ref.source.value}/${item.ref.itemId}")
                .followedByBackdrop(backdrop, item)
                .onFocusChanged { focused = it.isFocused }
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                AsyncImage(
                    model = tv.halko.app.data.settings.Spoilers.picture(item, tv.halko.app.data.settings.LocalPosterOverlays.current.hideSpoilers) ?: item.artwork.poster,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                item.watchState.progress?.takeIf { it > 0f }?.let { CardProgress(it, Modifier.align(Alignment.BottomStart)) }
                // Only when OK plays, so the mark never promises what OK doesn't do.
                androidx.compose.animation.AnimatedVisibility(
                    visible = okResumes && focused,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)),
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    tv.halko.app.ui.theme.PlayMark()
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        TitleName(item.showTitle ?: item.title, item, posterTitleStyle(), MaterialTheme.colorScheme.onBackground)
        Text(continueSubtitle(item), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "S2 E3 · The Title" for episodes, "42m left" for part-watched films, the year otherwise. */
internal fun continueSubtitle(item: MediaItem): String {
    val left = item.watchState.durationMs?.let { it - item.watchState.positionMs }?.takeIf { item.watchState.positionMs > 0 && it > 60_000 }
        ?.let { "${tv.halko.app.ui.detail.formatRuntime(it)} left" }
    return when {
        item.seasonNumber != null && item.episodeNumber != null ->
            listOfNotNull("S${item.seasonNumber} E${item.episodeNumber}", item.title.takeIf { item.showTitle != null }, left).joinToString(" · ")
        else -> left ?: item.year?.toString().orEmpty()
    }
}

/** A live channel: the programme's image or the channel logo, what's on and how far through it is. */
@Composable
private fun TvOnNowCard(card: OnNowCard, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val programme = card.programme
    val backdrop = LocalFocusBackdrop.current
    Column(modifier.width(ContinueCardWidth)) {
        TvCard(
            onClick = onClick,
            modifier = Modifier
                .rememberFocus("live:${card.channel.playlist.value}/${card.channel.id}")
                .onFocusChanged { if (it.isFocused) backdrop?.show(null) }
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                if (programme?.icon != null) {
                    AsyncImage(model = programme.icon, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    AsyncImage(
                        model = card.channel.logo,
                        contentDescription = card.channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(28.dp),
                    )
                }
                programme?.let { p ->
                    val now = System.currentTimeMillis()
                    val progress = ((now - p.startEpochMs).toFloat() / (p.endEpochMs - p.startEpochMs).coerceAtLeast(1)).coerceIn(0f, 1f)
                    CardProgress(progress, Modifier.align(Alignment.BottomStart))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(card.channel.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(programme?.title ?: "No guide information", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Just over half the screen, so the whole first row shows on arrival: its cards, their names and the line under them. */
private val FeaturedHeight = 296.dp

private const val FEATURED_KEY = "featured"

/** How far below the featured title the page colour fades out. */
private val FeaturedFade = 96.dp

/**
 * Below the featured title, the page colour fades into the focused title's backdrop, which would otherwise begin at a
 * hard line. The fade shrinks as the featured title scrolls off, so it is gone by the time the list drops that title.
 */
@Composable
private fun Modifier.featuredFade(list: androidx.compose.foundation.lazy.LazyListState): Modifier {
    val background = MaterialTheme.colorScheme.background
    return drawBehind {
        val featured = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == FEATURED_KEY } ?: return@drawBehind
        val edge = (featured.offset + featured.size).toFloat()
        val fade = minOf(FeaturedFade.toPx(), edge)
        if (fade <= 0f) return@drawBehind
        drawRect(
            Brush.verticalGradient(0f to background, 1f to background.copy(alpha = 0f), startY = edge, endY = edge + fade),
            topLeft = Offset(0f, edge),
            size = Size(size.width, fade),
        )
    }
}
private val ContinueCardWidth = 256.dp

/** Gap between rows on Home and in libraries. */
internal val RowGap = 20.dp
private const val FEATURED_TURN_MS = 10_000L

/** A poster with title and year. In a grid pass [fillCell] so the card takes the cell's width. */
@Composable
fun TvPosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillCell: Boolean = false,
    /** Replaces the second line (the year, or season and episode). */
    caption: String? = null,
) = TvPosterCard(item, onClick, modifier, fillCell, caption, focusKey = null)

/**
 * What focus memory knows a poster by: its server and id, and the row it sits in when there is one, so the same title
 * in two rows is remembered as two cards.
 */
internal fun posterFocusKey(row: String?, source: String, itemId: String): String =
    if (row == null) "p:$source/$itemId" else "p:$row/$source/$itemId"

/**
 * A poster card that may still be waiting for its title ([item] null): the same card, focusable and the same size,
 * drawn empty until the title arrives, so focus stays on it when it does. [focusKey] is what [rememberFocus] knows it
 * by (its server and id when null).
 */
@Composable
fun TvPosterCard(
    item: MediaItem?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillCell: Boolean = false,
    caption: String? = null,
    focusKey: String?,
) {
    val menu = LocalMediaMenu.current
    val row = LocalHomeRow.current
    val backdrop = LocalFocusBackdrop.current
    val play = LocalPlayTitle.current
    val label = item?.cardLabel(tv.halko.app.ui.common.LocalCountry.current) ?: "Loading"
    Column(if (fillCell) modifier.fillMaxWidth() else modifier.width(LocalPosterWidth.current)) {
        TvCard(
            onClick = { if (item != null) onClick() },
            // Hold OK (or Menu): the play choices, go to show, watched, watchlist, favourites.
            onLongClick = if (item == null) null else menu?.let { m -> { m.open(item, row = row) } },
            // The remote's play button plays a film or episode without opening its page. Home rows only: elsewhere a
            // card can be a title that can't play yet (the calendar's coming episodes).
            onPlay = play?.takeIf { row != null && row.playable }?.takeIf { item?.type == tv.halko.app.core.model.MediaType.MOVIE || item?.type == tv.halko.app.core.model.MediaType.EPISODE }
                ?.let { p -> { item?.let { p(it.ref) } } },
            modifier = Modifier
                .rememberFocus(focusKey ?: item?.let { posterFocusKey(row?.let { r -> "${r.key}/${r.title}" }, it.ref.source.value, it.ref.itemId) }.orEmpty())
                .then(if (item != null) Modifier.followedByBackdrop(backdrop, item) else Modifier)
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .semantics { contentDescription = label },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (item != null) {
                    AsyncImage(
                        model = item.artwork.poster,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    PosterOverlayLayer(item)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        if (item == null) {
            // The two title lines and the detail line, empty, so the row keeps its height.
            Text("", style = posterTitleStyle(), minLines = 2, maxLines = 2)
            Spacer(Modifier.height(PosterTextGap))
            Text("", style = MaterialTheme.typography.bodySmall, maxLines = 1)
            return@Column
        }
        val subtitle = when {
            caption != null -> caption
            item.seasonNumber != null && item.episodeNumber != null -> "S${item.seasonNumber} · E${item.episodeNumber}"
            item.year != null -> item.year.toString()
            else -> null
        }
        val name = item.showTitle ?: item.title
        TitleName(
            // The year has its own line, so "Trinity (2026)" reads "Trinity".
            if (subtitle == item.year?.toString()) tv.halko.app.core.model.titleWithoutYear(name, item.year) else name,
            item,
            style = posterTitleStyle(),
            plain = MaterialTheme.colorScheme.onBackground,
            // Two lines kept for every title, so long ones fit and the year lines up across a row.
            minLines = 2,
            maxLines = 2,
        )
        Spacer(Modifier.height(PosterTextGap))
        PosterDetailLine(subtitle, item.contentRating, MaterialTheme.typography.bodySmall, MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Between a poster's title and the year under it, so a two-line title doesn't run into it. */
internal val PosterTextGap = 3.dp

internal const val POSTER_NAME_LINE_HEIGHT = 1.2f

/** Under a row's title, before its cards. */
internal val RowTitleGap = 8.dp

/** A poster's title, set close so its two lines read as one name. */
@Composable
internal fun posterTitleStyle() = MaterialTheme.typography.bodyMedium.copy(
    lineHeight = POSTER_NAME_LINE_HEIGHT.em,
    // A soft shadow keeps coloured names readable over a backdrop.
    shadow = androidx.compose.ui.graphics.Shadow(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.8f), blurRadius = 4f),
)

/**
 * The line under a poster's title: the year (or episode) on the left, the age rating's badge on the right. On a card too
 * narrow for both, the badge is left out; the title's own page has it.
 */
@Composable
internal fun PosterDetailLine(detail: String?, contentRating: String?, style: androidx.compose.ui.text.TextStyle, color: androidx.compose.ui.graphics.Color) {
    val rating = tv.halko.app.ui.common.readRating(contentRating, tv.halko.app.ui.common.LocalCountry.current)
    if (detail == null && rating == null) return
    androidx.compose.ui.layout.Layout(
        content = {
            Text(detail.orEmpty(), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            rating?.let { tv.halko.app.ui.common.AgeRatingBadge(it, style, color, look = tv.halko.app.ui.common.AgeRatingLook.QUIET) }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val any = androidx.compose.ui.unit.Constraints.Infinity
        val gap = 6.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val captionWidth = if (detail.isNullOrEmpty()) 0 else measurables[0].maxIntrinsicWidth(any)
        val badge = measurables.getOrNull(1)
            ?.takeIf { tv.halko.app.ui.common.ratingFits(captionWidth, it.maxIntrinsicWidth(any), gap, constraints.maxWidth) }
            ?.measure(loose)
        val caption = measurables[0].measure(loose)
        val height = maxOf(caption.height, badge?.height ?: 0)
        layout(constraints.maxWidth, height) {
            caption.placeRelative(0, (height - caption.height) / 2)
            badge?.placeRelative(constraints.maxWidth - badge.width, (height - badge.height) / 2)
        }
    }
}

@Composable
private fun TvWelcome(onAddSource: () -> Unit, onAddPlaylist: () -> Unit) {
    val button = remember { FocusRequester() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Welcome to Halko", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(12.dp))
        Text(
            "Add a Plex, Silo, Jellyfin or Emby server, or an IPTV playlist, to get started.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))
        TvButton(onClick = onAddSource, modifier = Modifier.focusRequester(button)) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Set up Halko")
        }
        Spacer(Modifier.height(12.dp))
        TvOutlinedButton(onClick = onAddPlaylist) { Text("Add an IPTV playlist") }
        Spacer(Modifier.height(24.dp))
        Text(
            tv.halko.app.ui.about.Notices.ADD_SOURCE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    LaunchedEffect(Unit) { runCatching { button.requestFocus() } }
}

@Composable
fun TvPlaceholderScreen(title: String, message: String) = TvMessage(title, message)

/** A row's title, the same on Home, libraries and title pages. */
@Composable
internal fun TvRowTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = TvSafeHorizontal, bottom = RowTitleGap),
    )
}

/** Watch progress along the bottom of a card: a thin rounded bar inset from the edges. */
@Composable
internal fun CardProgress(progress: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.3f)),
    ) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxSize().background(tv.halko.app.ui.theme.HalkoColors.Primary))
    }
}

/** The icon on a row's end card. */
internal fun rowEndIcon(end: tv.halko.app.data.HomeRow.End) = when (end) {
    tv.halko.app.data.HomeRow.End.DISCOVER -> Icons.Rounded.Explore
    tv.halko.app.data.HomeRow.End.WATCHLIST -> Icons.Rounded.BookmarkBorder
}
