// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import tv.halko.app.ui.common.TitleName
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.rounded.Info
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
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
import tv.halko.app.core.model.MediaRef
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.StreamingService
import tv.halko.app.ui.discover.DiscoverDetailState
import tv.halko.app.ui.discover.DiscoverState
import tv.halko.app.ui.discover.key
import tv.halko.app.ui.discover.DiscoverAction
import tv.halko.app.ui.discover.requestMoreLabel
import tv.halko.app.ui.discover.asPosterItem
import tv.halko.app.ui.discover.crewLine
import tv.halko.app.ui.discover.discoverAction
import tv.halko.app.ui.discover.discoverStatus
import tv.halko.app.ui.discover.eyebrow
import tv.halko.app.ui.common.PosterOverlayLayer
import tv.halko.app.ui.theme.TvOutlinedButton
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch

@Composable
fun TvDiscoverScreen(
    state: DiscoverState,
    onOpen: (DiscoverTitle) -> Unit,
    onConfigure: () -> Unit,
    onRetry: () -> Unit,
    /** A title from a server's taste row: its own title page. */
    onOpenItem: (MediaRef) -> Unit = {},
    /** The servers' taste rows: under TMDB's rows, the set-up prompt or the message. */
    forYou: List<tv.halko.app.data.HomeRow> = emptyList(),
) {
    when (state) {
        DiscoverState.Loading -> TvLoading(TvSkeleton.ROWS)
        DiscoverState.NotConfigured -> if (forYou.isEmpty()) TvDiscoverSetupPrompt(onConfigure) else TvDiscoverNotice(
            "Discover what's new everywhere",
            "Trending titles and new releases across streaming services. Add a free TMDB API key to turn it on.",
            "Set up Discover", onConfigure, null, {}, forYou, onOpenItem,
        )
        is DiscoverState.Failed -> if (forYou.isEmpty()) {
            TvMessage("Discover", state.message, action = "Try again", onAction = onRetry, secondary = "Discover settings", onSecondary = onConfigure)
        } else {
            TvDiscoverNotice("Discover", state.message, "Try again", onRetry, "Discover settings", onConfigure, forYou, onOpenItem)
        }
        // Streaming services have their own page in the side menu (Services).
        is DiscoverState.Ready -> TvDiscoverRows(state, onOpen, onOpenItem, forYou, backGoesToTop = true) { _ ->
            item(key = "title") { TvPageTitle("Discover", Modifier.padding(start = TvSafeHorizontal)) }
        }
    }
}

/**
 * One streaming service's page: its trending, popular, new, top rated and genre rows, and a button to add it to
 * "My services" or take it out.
 */
@Composable
fun TvDiscoverServiceScreen(
    service: StreamingService?,
    state: DiscoverState,
    onOpen: (DiscoverTitle) -> Unit,
    onRetry: () -> Unit,
    /** Whether it is one of "My services"; null hides the button. */
    chosen: Boolean? = null,
    onToggleChosen: () -> Unit = {},
) {
    val name = service?.label ?: "Streaming service"
    when (state) {
        DiscoverState.Loading, DiscoverState.NotConfigured -> TvLoading(TvSkeleton.ROWS)
        is DiscoverState.Failed -> TvMessage(name, state.message, action = "Try again", onAction = onRetry)
        is DiscoverState.Ready -> TvDiscoverRows(state, onOpen) { _ ->
            item(key = "title") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = TvSafeHorizontal)) {
                    service?.logo?.let {
                        AsyncImage(
                            model = it,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
                        )
                        Spacer(Modifier.width(14.dp))
                    }
                    TvPageTitle(name)
                    if (chosen != null) {
                        Spacer(Modifier.width(14.dp))
                        // Labelled at rest, so it reads from across the room; on focus a chosen one says what OK does.
                        TvActionButton(
                            icon = if (chosen) Icons.Rounded.CheckCircle else Icons.Rounded.Add,
                            label = if (chosen) "In my services" else "Add to my services",
                            onClick = onToggleChosen,
                            active = chosen,
                            labelAtRest = true,
                            focusedLabel = if (chosen) "Remove from my services" else null,
                            focusedIcon = if (chosen) Icons.Rounded.RemoveCircleOutline else null,
                        )
                    }
                    Spacer(Modifier.width(18.dp))
                    Text(tv.halko.app.ui.about.Notices.JUSTWATCH, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Discover's rows of posters, under a [header]; focus starts on the first poster. */
@Composable
private fun TvDiscoverRows(
    state: DiscoverState.Ready,
    onOpen: (DiscoverTitle) -> Unit,
    onOpenItem: (MediaRef) -> Unit = {},
    forYou: List<tv.halko.app.data.HomeRow> = emptyList(),
    /** One of the side menu's own pages: Back on a lower row goes to the top before the menu. */
    backGoesToTop: Boolean = false,
    header: androidx.compose.foundation.lazy.LazyListScope.(FocusRequester) -> Unit,
) {
    val first = remember { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var moved by remember { androidx.compose.runtime.mutableStateOf(false) }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = TvSafeVertical),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier.fillMaxSize().then(backToTop(listState, first, enabled = backGoesToTop)).onPreviewKeyEvent {
            if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) moved = true
            false
        }.pointerInput(Unit) {
            // A mouse's wheel or click counts too, without taking it from the cards.
            awaitPointerEventScope {
                while (!moved) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Scroll || event.type == androidx.compose.ui.input.pointer.PointerEventType.Press) moved = true
                }
            }
        },
    ) {
        header(first)
        items(state.rows, key = { it.title }) { row ->
            Column {
                Text(
                    row.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = TvSafeHorizontal, bottom = 10.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(PosterGap),
                ) {
                    items(row.items, key = { it.key() }) { title ->
                        TvDiscoverCard(
                            title = title,
                            owned = state.local.containsKey(title.key()),
                            onClick = { onOpen(title) },
                            modifier = if (row == state.rows.first() && title == row.items.first()) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                }
            }
        }
        // The servers' taste rows ("Because you watched …") after TMDB's: titles to play now, as library posters.
        tvForYouRows(forYou, onOpenItem)
    }
    // The first row can change while the page opens (the viewer's requests arrive after TMDB's rows): the list would keep its place on
    // the row that was first and open part-scrolled. Until the viewer moves, the page stays at its top.
    val focusMemory = currentFocusMemory()
    var settled by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Coming back to the page: the card the viewer left from takes focus again, and the page keeps its place.
        if (focusMemory.awaitRestore()) moved = true
        settled = true
    }
    LaunchedEffect(settled, state.rows.firstOrNull()?.title) {
        if (!settled || moved) return@LaunchedEffect
        listState.scrollToItem(0)
        androidx.compose.runtime.withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}

/** The servers' taste rows as rows of library posters, each opening the title's own page. */
private fun androidx.compose.foundation.lazy.LazyListScope.tvForYouRows(rows: List<tv.halko.app.data.HomeRow>, onOpenItem: (MediaRef) -> Unit) {
    items(rows, key = { "foryou:${it.id}" }) { row ->
        Column {
            Text(
                row.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = TvSafeHorizontal, bottom = 10.dp),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
                horizontalArrangement = Arrangement.spacedBy(PosterGap),
            ) {
                items(row.items, key = { "${it.ref.source.value}/${it.ref.itemId}" }) { item ->
                    TvPosterCard(item, onClick = { onOpenItem(item.ref) })
                }
            }
        }
    }
}

/**
 * Discover without TMDB's rows (no key, or TMDB unreachable) when the servers have taste rows: the note and its buttons
 * at the top, focused first, then the rows, so what can be played is still there.
 */
@Composable
private fun TvDiscoverNotice(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
    secondary: String?,
    onSecondary: () -> Unit,
    forYou: List<tv.halko.app.data.HomeRow>,
    onOpenItem: (MediaRef) -> Unit,
) {
    val button = remember { FocusRequester() }
    LazyColumn(
        contentPadding = PaddingValues(vertical = TvSafeVertical),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "notice") {
            Column(Modifier.padding(horizontal = TvSafeHorizontal).widthIn(max = 720.dp)) {
                TvPageTitle(title)
                Spacer(Modifier.height(8.dp))
                Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(onClick = onAction, modifier = Modifier.focusRequester(button)) { Text(action) }
                    secondary?.let { TvOutlinedButton(onClick = onSecondary) { Text(it) } }
                }
            }
        }
        tvForYouRows(forYou, onOpenItem)
    }
    LaunchedEffect(Unit) { runCatching { button.requestFocus() } }
}

@Composable
private fun TvDiscoverSetupPrompt(onConfigure: () -> Unit) {
    val button = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TvPageTitle("Discover what's new everywhere")
        Spacer(Modifier.height(8.dp))
        Text(
            "Trending titles and new releases across streaming services. Add a free TMDB API key to turn it on.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        TvButton(onClick = onConfigure, modifier = Modifier.focusRequester(button)) { Text("Set up Discover") }
    }
    LaunchedEffect(Unit) { runCatching { button.requestFocus() } }
}

@Composable
internal fun TvDiscoverCard(
    title: DiscoverTitle,
    owned: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** For focus memory: unique on the screen, so a title in two rows comes back to the right one. */
    focusKey: String = "d:${title.type}:${title.tmdbId}",
    /** Hold OK, when the screen has its own menu for the title (the watchlist page); otherwise the off-server menu. */
    onHold: (() -> Unit)? = null,
) {
    val menu = LocalOffServerMenu.current?.takeIf { it.enabled && !owned }
    Column(modifier.width(LocalPosterWidth.current)) {
        TvCard(
            onClick = onClick,
            // Hold OK (or Menu): "Watch on" with the viewer's services, and the title page.
            onLongClick = onHold ?: menu?.let { m -> { m.open(title) } },
            modifier = Modifier.rememberFocus(focusKey).fillMaxWidth().aspectRatio(2f / 3f),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                AsyncImage(model = title.poster, contentDescription = title.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                // Same score badge as library posters (Settings › Appearance).
                PosterOverlayLayer(title.asPosterItem())
                if (owned) {
                    tv.halko.app.ui.common.PosterOnServer(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        TitleName(title.title, title.asPosterItem(), posterTitleStyle(), MaterialTheme.colorScheme.onBackground, minLines = 2, maxLines = 2)
        title.year?.let {
            Spacer(Modifier.height(PosterTextGap))
            Text(it.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun TvDiscoverDetailScreen(
    state: DiscoverDetailState,
    message: String?,
    canRequest: Boolean,
    onPlay: (MediaRef) -> Unit,
    onWatchlist: () -> Unit,
    onRequest: () -> Unit,
    onOpenLocal: (MediaRef) -> Unit = onPlay,
    onOpenTitle: (DiscoverTitle) -> Unit = {},
    onOpenPerson: (tv.halko.app.discover.CastCredit) -> Unit = {},
    onRetry: () -> Unit = {},
) {
    when (state) {
        DiscoverDetailState.Loading -> TvLoading(TvSkeleton.HERO)
        is DiscoverDetailState.Failed -> TvMessage("Couldn't open this title", state.message, action = "Try again", onAction = onRetry)
        is DiscoverDetailState.Ready -> TvDiscoverDetail(state, message, canRequest, onPlay, onWatchlist, onRequest, onOpenLocal, onOpenTitle, onOpenPerson)
    }
}

/** Same layout as a library title page: full-bleed hero, then where to watch, cast and similar titles. */
@Composable
private fun TvDiscoverDetail(
    state: DiscoverDetailState.Ready,
    message: String?,
    canRequest: Boolean,
    onPlay: (MediaRef) -> Unit,
    onWatchlist: () -> Unit,
    onRequest: () -> Unit,
    onOpenLocal: (MediaRef) -> Unit,
    onOpenTitle: (DiscoverTitle) -> Unit,
    onOpenPerson: (tv.halko.app.discover.CastCredit) -> Unit,
) {
    val d = state.detail
    val background = MaterialTheme.colorScheme.background
    val colors = MaterialTheme.colorScheme
    val primary = remember { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val action = discoverAction(d.title.type, state.local, state.status, canRequest)
    val services = tv.halko.app.ui.common.rememberWatchOnOptions(state.offers)
    // A service leads only when no server has the title; the servers' Play is never moved.
    val watchOn = tv.halko.app.data.discover.WatchOn.main(services, onServer = state.local != null)
    val otherServices = tv.halko.app.data.discover.WatchOn.playable(services).filter { it !== watchOn }
    // A missing app's dialog offers the server's copy, as a library title page does: a film plays, a show opens its page.
    val local = state.local
    val onService = rememberTvServiceAction(
        playFrom = local?.let { state.servers.firstOrNull { s -> s.ref == it }?.serverName ?: "your server" },
        onPlayServer = local?.let { ref -> if (d.title.type == tv.halko.app.core.model.MediaType.MOVIE) ({ onPlay(ref) }) else ({ onOpenLocal(ref) }) },
    )
    val scores = tv.halko.app.data.settings.LocalPosterOverlays.current.titlePageScores(state.ratings)
    Box(Modifier.fillMaxSize().background(background)) {
        AsyncImage(model = d.title.backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to background.copy(alpha = 0.95f), 0.5f to background.copy(alpha = 0.6f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 0.9f to background)))
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = TvSafeVertical),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Box(
                    Modifier
                        .onFocusChanged { if (it.hasFocus) scope.launch { listState.animateScrollToItem(0) } }
                        .fillParentMaxWidth()
                        .heightIn(min = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = TvSafeHorizontal, end = TvSafeHorizontal, bottom = 20.dp),
                    ) {
                        d.title.poster?.let {
                            AsyncImage(
                                model = it,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.width(160.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
                            )
                        }
                        Column(Modifier.widthIn(max = 720.dp)) {
                            Text(
                                d.eyebrow(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                letterSpacing = 1.6.sp,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(10.dp))
                            DiscoverTitleOrLogo(d)
                            d.tagline?.let {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                    color = colors.onBackground.copy(alpha = 0.75f),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                StatusPill(discoverStatus(state.local, state.status), onServer = state.local != null)
                                d.genres.take(3).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                                    Text(it, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                                }
                            }
                            // Every score is a chip on its own line, as on a library title page.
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
                            d.title.overview?.let {
                                Spacer(Modifier.height(14.dp))
                                TvOverview(d.title.title, it, maxLines = 4)
                            }
                            d.crewLine()?.let {
                                Spacer(Modifier.height(8.dp))
                                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(16.dp))
                            // One full button for the main action; the rest are icon buttons that show their label on focus.
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                when (action) {
                                    DiscoverAction.PLAY -> {
                                        TvButton(onClick = { onPlay(local!!) }, modifier = Modifier.focusRequester(primary)) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Play")
                                        }
                                        TvActionButton(Icons.Rounded.Info, "Title page", { onOpenLocal(local!!) })
                                    }
                                    DiscoverAction.OPEN -> TvButton(onClick = { onOpenLocal(local!!) }, modifier = Modifier.focusRequester(primary)) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Watch on your server")
                                    }
                                    DiscoverAction.REQUEST, DiscoverAction.REQUESTED, DiscoverAction.NONE -> Unit
                                }
                                // On some servers already: it can still be asked for on one that lacks it.
                                if (local != null && canRequest) {
                                    state.requestPlaces.takeIf { p -> p.any { it.status?.blocksRequest != true } }?.let { places ->
                                        TvActionButton(Icons.Rounded.Download, requestMoreLabel(places), onRequest)
                                    }
                                }
                                watchOn?.let { option ->
                                    // Logos off: the service's own colour at rest; focus looks as on every other button.
                                    val brand = tv.halko.app.ui.common.serviceLook(option.name)
                                        ?.takeIf { !tv.halko.app.data.settings.LocalPosterOverlays.current.serviceLogos && option.installed }
                                    TvButton(
                                        onClick = { onService(option) },
                                        modifier = Modifier.focusRequester(primary),
                                        colors = if (brand == null) androidx.tv.material3.ButtonDefaults.colors()
                                        else androidx.tv.material3.ButtonDefaults.colors(containerColor = brand.container, contentColor = brand.content),
                                    ) {
                                        Column {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (tv.halko.app.data.settings.LocalPosterOverlays.current.serviceLogos) {
                                                    tv.halko.app.ui.common.ServiceLogo(option.offer.service.logo, 22.dp)
                                                    if (option.offer.service.logo != null) Spacer(Modifier.width(8.dp))
                                                }
                                                Text("Watch on ${option.name}")
                                                Spacer(Modifier.width(8.dp))
                                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                            }
                                            Text(
                                                if (option.installed) opensApp(option.name) else "The app isn't installed",
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }
                                }
                                if (action == DiscoverAction.REQUEST) {
                                    if (watchOn == null) {
                                        TvButton(onClick = onRequest, modifier = Modifier.focusRequester(primary)) {
                                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Request")
                                        }
                                    } else {
                                        TvActionButton(Icons.Rounded.Download, "Request", onRequest)
                                    }
                                }
                                val watchlistFirst = watchOn == null && (action == DiscoverAction.REQUESTED || action == DiscoverAction.NONE)
                                TvActionButton(
                                    if (state.inWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                                    if (state.inWatchlist) "On watchlist" else "Watchlist",
                                    onWatchlist,
                                    modifier = if (watchlistFirst) Modifier.focusRequester(primary) else Modifier,
                                )
                                d.trailerYoutubeId?.let { id ->
                                    val context = androidx.compose.ui.platform.LocalContext.current
                                    TvActionButton(Icons.Rounded.Theaters, "Trailer", { tv.halko.app.ui.common.openYoutube(context, id) })
                                }
                            }
                            // Servers first (logo and name), then the services not already on the main button.
                            if (state.servers.isNotEmpty() || otherServices.isNotEmpty()) {
                                Spacer(Modifier.height(14.dp))
                                TvAvailableOn(state.servers, onOpenLocal, otherServices, onService)
                            } else if (watchOn != null) {
                                TvJustWatchLine(Modifier.padding(top = 8.dp))
                            }
                            message?.let {
                                Spacer(Modifier.height(12.dp))
                                Text(it, color = colors.primary)
                            }
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = TvSafeHorizontal)) {
                    Text("Where to watch", style = MaterialTheme.typography.titleMedium, color = colors.onBackground, modifier = Modifier.padding(bottom = 12.dp))
                    WhereToWatch("Stream", d.watch.subscription)
                    WhereToWatch("Rent", d.watch.rent)
                    WhereToWatch("Buy", d.watch.buy)
                    if (d.watch.subscription.isEmpty() && d.watch.rent.isEmpty() && d.watch.buy.isEmpty()) {
                        Text("Not available to stream in your country yet.", color = colors.onSurfaceVariant)
                    }
                    Text(tv.halko.app.ui.about.Notices.JUSTWATCH, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
            if (d.cast.isNotEmpty()) item {
                Column {
                    Text("Cast", style = MaterialTheme.typography.titleMedium, color = colors.onBackground, modifier = Modifier.padding(start = TvSafeHorizontal, bottom = 12.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = TvSafeHorizontal), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(d.cast, key = { "${it.personId}:${it.character}" }) { person -> TvCastCard(person, onClick = { onOpenPerson(person) }) }
                    }
                }
            }
            if (d.recommendations.isNotEmpty()) item {
                Column {
                    Text("More like this", style = MaterialTheme.typography.titleMedium, color = colors.onBackground, modifier = Modifier.padding(start = TvSafeHorizontal, bottom = 12.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = TvSafeHorizontal), horizontalArrangement = Arrangement.spacedBy(PosterGap)) {
                        items(d.recommendations, key = { it.key() }) { title -> TvDiscoverCard(title, owned = false, onClick = { onOpenTitle(title) }) }
                    }
                }
            }
        }
    }
    val focusMemory = currentFocusMemory()
    LaunchedEffect(d.title.tmdbId) {
        // Coming back to the page: the card the viewer left from takes focus again, and the page keeps its place.
        if (focusMemory.awaitRestore()) return@LaunchedEffect
        runCatching { primary.requestFocus() }
        listState.scrollToItem(0)
    }
}

@Composable
private fun DiscoverTitleOrLogo(d: tv.halko.app.discover.TitleDetail) {
    var failed by remember(d.logo) { androidx.compose.runtime.mutableStateOf(false) }
    // Most logos are white, which a light theme's pale page would hide.
    val logo = d.logo?.takeUnless { failed || tv.halko.app.ui.theme.LocalHalkoPalette.current.isLight }
    if (logo != null) {
        AsyncImage(
            model = logo,
            contentDescription = d.title.title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            onError = { failed = true },
            modifier = Modifier.height(80.dp).widthIn(max = 400.dp).fillMaxWidth(),
        )
    } else {
        Text(d.title.title, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** "On your server", "Requested", "Not on your server": green when it's yours to play. */
@Composable
private fun StatusPill(text: String, onServer: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(if (onServer) colors.primary else colors.surfaceVariant, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        if (onServer) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (onServer) colors.onPrimary else colors.onSurfaceVariant)
    }
}

@Composable
private fun TvCastCard(person: tv.halko.app.discover.CastCredit, onClick: () -> Unit) {
    Column(Modifier.width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TvCard(
            onClick = onClick,
            shape = androidx.compose.foundation.shape.CircleShape,
            modifier = Modifier.rememberFocus("cast:${person.personId}:${person.character}").size(104.dp),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                if (person.photo != null) {
                    AsyncImage(model = person.photo, contentDescription = person.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Text(person.name.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString(""), style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        tv.halko.app.ui.common.NameAndRole(MaterialTheme.typography.bodySmall, MaterialTheme.typography.labelSmall, name = {
            Text(person.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }, role = person.character?.let { role -> {
            Text(role, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        } })
    }
}

@Composable
private fun WhereToWatch(label: String, services: List<StreamingService>) {
    if (services.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(64.dp))
        services.take(8).forEach { s ->
            AsyncImage(
                model = s.logo,
                contentDescription = s.name,
                modifier = Modifier.size(36.dp).padding(end = 6.dp),
            )
        }
    }
}
