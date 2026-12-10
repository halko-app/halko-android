// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.tv.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.data.discover.ServicesFilter
import tv.halko.app.data.discover.ServicesKind
import tv.halko.app.data.discover.ServicesSort
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.StreamingService
import tv.halko.app.ui.discover.ServiceRowState
import tv.halko.app.ui.discover.ServicesState
import tv.halko.app.ui.discover.ServicesViewModel
import tv.halko.app.ui.discover.cardsPerLine
import tv.halko.app.ui.discover.key
import tv.halko.app.ui.discover.rowTitles
import tv.halko.app.ui.discover.titlesThatFit
import tv.halko.app.ui.theme.Radius
import tv.halko.app.ui.theme.ServiceCardSize
import tv.halko.app.ui.theme.TvCard

/**
 * The Services page: a row for each of the viewer's services (its card, then as many titles as fit the screen, no
 * more), then the other services. Rows load as they come on screen.
 */
@Composable
fun TvServicesScreen(
    state: ServicesState,
    rows: Map<String, ServiceRowState>,
    owned: Set<String>,
    filter: ServicesFilter,
    onLoadRow: (StreamingService) -> Unit,
    onOpenService: (StreamingService) -> Unit,
    onOpen: (DiscoverTitle) -> Unit,
    onConfigure: () -> Unit,
    onRetry: () -> Unit,
    onSort: (ServicesSort) -> Unit = {},
    onKind: (ServicesKind) -> Unit = {},
    onToggleHideOwned: () -> Unit = {},
    onManage: () -> Unit = {},
    onMoveService: (StreamingService, Int) -> Unit = { _, _ -> },
) {
    when (state) {
        ServicesState.Loading -> TvLoading(TvSkeleton.ROWS)
        ServicesState.NotConfigured -> TvMessage(
            "Services",
            "Add a TMDB key in Settings › Discover & requests to see what's on your streaming services.",
            action = "Discover settings",
            onAction = onConfigure,
        )
        is ServicesState.Failed -> TvMessage("Services", state.message, action = "Try again", onAction = onRetry, secondary = "Discover settings", onSecondary = onConfigure)
        is ServicesState.Ready -> ServicesPage(state, rows, owned, filter, onLoadRow, onOpenService, onOpen, onManage, onMoveService) {
            FilterLine(filter, onSort, onKind, onToggleHideOwned, onManage)
        }
    }
}

@Composable
private fun ServicesPage(
    state: ServicesState.Ready,
    rows: Map<String, ServiceRowState>,
    owned: Set<String>,
    filter: ServicesFilter,
    onLoadRow: (StreamingService) -> Unit,
    onOpenService: (StreamingService) -> Unit,
    onOpen: (DiscoverTitle) -> Unit,
    onManage: () -> Unit,
    onMoveService: (StreamingService, Int) -> Unit,
    filters: @Composable () -> Unit,
) {
    val first = remember { FocusRequester() }
    val focusMemory = currentFocusMemory()
    val list = rememberLazyListState()
    // The row being moved with the remote (held OK): its service and the place it was picked up from, and the order
    // shown meanwhile, kept after OK until the saved order comes back.
    var carry by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var preview by remember { mutableStateOf<List<StreamingService>?>(null) }
    val mine = preview ?: state.mine
    LaunchedEffect(state.mine) { if (carry == null) preview = null }
    // The place of the row last focused. A service removed on its own page leaves that place to the next one.
    var lastRow by rememberSaveable { mutableIntStateOf(0) }
    val rowFocus = remember { HashMap<Int, FocusRequester>() }

    fun step(service: StreamingService, direction: Int) {
        val order = preview ?: state.mine
        val from = order.indexOfFirst { it.id == service.id }
        val to = (from + direction).coerceIn(0, order.lastIndex)
        if (from < 0 || to == from) return
        preview = order.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun drop(service: StreamingService) {
        val from = carry?.second ?: return
        carry = null
        val delta = mine.indexOfFirst { it.id == service.id } - from
        if (delta == 0) preview = null else onMoveService(service, delta)
    }

    BackHandler(enabled = carry != null) {
        carry = null
        preview = null
    }

    // Keeps a moving row on screen as it goes up and down.
    LaunchedEffect(preview) {
        val id = carry?.first ?: return@LaunchedEffect
        val row = mine.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return@LaunchedEffect
        val index = row + MINE_FIRST_INDEX
        val info = list.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null || item.offset < info.viewportStartOffset || item.offset + item.size > info.viewportEndOffset) {
            list.animateScrollToItem(index)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val poster = LocalPosterWidth.current
        val cardWidth = poster * ServiceCardSize.widthInPosters
        val rowWidth = maxWidth - TvSafeHorizontal * 2
        val count = titlesThatFit(rowWidth.value, cardWidth.value, poster.value, PosterGap.value)
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(vertical = TvSafeVertical),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize().then(backToTop(list, first.takeIf { mine.isNotEmpty() }, enabled = carry == null)),
        ) {
            item(key = "title") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = TvSafeHorizontal)) {
                    TvPageTitle("Services")
                    Spacer(Modifier.width(18.dp))
                    Text(tv.halko.app.ui.about.Notices.JUSTWATCH, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item(key = "filters") { filters() }
            if (state.mine.isEmpty()) {
                item(key = "none") {
                    TvInlineMessage("No services chosen yet. Choose yours, or open one below and add it.", action = "Manage services", onAction = onManage)
                }
            }
            itemsIndexed(mine, key = { _, s -> "mine:${s.id}" }) { index, service ->
                // Asked for when the row first comes on screen, and again for a new filter.
                LaunchedEffect(service.id, filter.fetchKey) { onLoadRow(service) }
                val carried = carry?.first == service.id
                val requester = remember(service.id) { FocusRequester().also { rowFocus[service.id] = it } }
                Column(Modifier.onFocusChanged { if (it.hasFocus && carry == null) lastRow = index }) {
                    if (index == 0) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            TvRowTitle("My services")
                            Text(
                                "Hold OK on a service to move it",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 12.dp, bottom = 10.dp),
                            )
                        }
                    }
                    if (carried) {
                        Text(
                            "Moving ${service.name}: up and down to move, OK to put it here, Back to cancel",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = TvSafeHorizontal, bottom = 8.dp),
                        )
                    }
                    ServiceRow(
                        service = service,
                        row = rows[ServicesViewModel.rowKey(service, filter)],
                        owned = owned,
                        hideOwned = filter.hideOwned,
                        count = count,
                        cardWidth = cardWidth,
                        poster = poster,
                        onOpenService = { if (carried) drop(it) else if (carry == null) onOpenService(it) },
                        onOpen = onOpen,
                        carried = carried,
                        onPickUp = if (carry == null && mine.size > 1) ({ carry = service.id to index; preview = state.mine }) else null,
                        cardModifier = Modifier
                            .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                            .focusRequester(requester)
                            .onPreviewKeyEvent { e ->
                                if (!carried) return@onPreviewKeyEvent false
                                when (e.key) {
                                    Key.DirectionUp, Key.DirectionDown -> {
                                        if (e.type == KeyEventType.KeyDown) step(service, if (e.key == Key.DirectionUp) -1 else 1)
                                        true
                                    }
                                    Key.DirectionLeft, Key.DirectionRight -> true // stay on the card while it's carried
                                    else -> false
                                }
                            },
                    )
                }
            }
            if (state.more.isNotEmpty()) {
                item(key = "more") {
                    Column {
                        TvRowTitle("More services")
                        MoreServices(state.more, rowWidth, poster, onOpenService)
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (focusMemory.awaitRestore()) return@LaunchedEffect
        // Back from a service removed on its own page: its card has gone, so focus the one now in its place (else the
        // first card, which may be scrolled off screen, can't take focus and it falls to the side menu).
        val row = lastRow.coerceAtMost(state.mine.lastIndex)
        if (row > 0) {
            list.scrollToItem(row + MINE_FIRST_INDEX)
            withFrameNanos { }
            if (runCatching { rowFocus[state.mine[row].id]?.requestFocus() }.getOrDefault(false) == true) return@LaunchedEffect
        }
        if (row >= 0 && list.firstVisibleItemIndex > MINE_FIRST_INDEX) list.scrollToItem(0)
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}

/** The list index of the first of the viewer's services: after the title and the filters. */
private const val MINE_FIRST_INDEX = 2

/** One filter for every row: the order, films or shows, and whether titles a server has are left out. */
@Composable
private fun FilterLine(
    filter: ServicesFilter,
    onSort: (ServicesSort) -> Unit,
    onKind: (ServicesKind) -> Unit,
    onToggleHideOwned: () -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = TvSafeHorizontal),
    ) {
        ServicesSort.entries.forEach { TvChip(it.label, selected = filter.sort == it, onClick = { onSort(it) }) }
        Spacer(Modifier.width(16.dp))
        ServicesKind.entries.forEach { TvChip(it.label, selected = filter.kind == it, onClick = { onKind(it) }) }
        Spacer(Modifier.width(16.dp))
        TvChip("Hide what I have", selected = filter.hideOwned, onClick = onToggleHideOwned)
        Spacer(Modifier.weight(1f))
        TvActionButton(Icons.Rounded.Tune, "Manage services", onClick = onManage)
    }
}

/** One service: its card on the left, then the titles that fit. Focus coming back to the row returns to its last card. */
@Composable
private fun ServiceRow(
    service: StreamingService,
    row: ServiceRowState?,
    owned: Set<String>,
    hideOwned: Boolean,
    count: Int,
    cardWidth: Dp,
    poster: Dp,
    onOpenService: (StreamingService) -> Unit,
    onOpen: (DiscoverTitle) -> Unit,
    carried: Boolean,
    onPickUp: (() -> Unit)?,
    cardModifier: Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(PosterGap),
        modifier = Modifier.padding(horizontal = TvSafeHorizontal).focusRestorer().focusGroup(),
    ) {
        ServiceCard(
            service, cardWidth, poster * 1.5f, ServiceCardSize.logo,
            onClick = { onOpenService(service) },
            onLongClick = onPickUp,
            carried = carried,
            modifier = cardModifier,
        )
        when (row) {
            null, ServiceRowState.Loading -> repeat(count) { PosterShape(poster) }
            ServiceRowState.Failed -> RowNote("Couldn't reach TMDB. This row tries again when you come back to it.", poster)
            is ServiceRowState.Ready -> {
                val titles = rowTitles(row.titles, owned, hideOwned, count)
                if (titles.isEmpty()) {
                    RowNote("Nothing for this filter.", poster)
                } else {
                    titles.forEach { title ->
                        TvDiscoverCard(
                            title = title,
                            owned = title.key() in owned,
                            onClick = { onOpen(title) },
                            focusKey = "s${service.id}:${title.key()}",
                        )
                    }
                }
            }
        }
    }
}

/** The services not chosen, as smaller cards in lines; each opens its page, where it can be added. */
@Composable
private fun MoreServices(services: List<StreamingService>, rowWidth: Dp, poster: Dp, onOpenService: (StreamingService) -> Unit) {
    val perLine = cardsPerLine(rowWidth.value, poster.value, PosterGap.value)
    Column(verticalArrangement = Arrangement.spacedBy(PosterGap), modifier = Modifier.padding(horizontal = TvSafeHorizontal)) {
        services.chunked(perLine).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(PosterGap)) {
                line.forEach { service ->
                    ServiceCard(service, poster, poster, ServiceCardSize.smallLogo, onClick = { onOpenService(service) }, focusKey = "more:${service.id}")
                }
            }
        }
    }
}

/** A service's card: its logo, its name under it, and its country when it is from another one ("US"). */
@Composable
private fun ServiceCard(
    service: StreamingService,
    width: Dp,
    height: Dp,
    logo: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    carried: Boolean = false,
    // Its own key under "More services": a service removed from the viewer's rows reappears there, and focus coming
    // back to the page goes to the row in its place, not down to it.
    focusKey: String = "service:${service.id}",
) {
    TvCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .rememberFocus(focusKey)
            .size(width, height)
            .semantics { contentDescription = if (carried) "Moving ${service.label}" else "Open ${service.label}" },
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
            Column(
                Modifier.fillMaxSize().padding(8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(logo).clip(RoundedCornerShape(Radius.medium)), contentAlignment = Alignment.Center) {
                    if (service.logo != null) {
                        AsyncImage(model = service.logo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Text(service.name.take(1), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    service.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            service.countryTag?.let { region ->
                Text(
                    region,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(Radius.small))
                        .padding(horizontal = 4.dp),
                )
            }
            if (carried) {
                Icon(
                    Icons.Rounded.SwapVert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(Radius.small))
                        .padding(2.dp)
                        .size(20.dp),
                )
            }
        }
    }
}

/** An empty poster while a row loads. */
@Composable
private fun PosterShape(poster: Dp) {
    Box(
        Modifier
            .size(poster, poster * 1.5f)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f), RoundedCornerShape(Radius.medium)),
    )
}

/** A short note in place of a row's titles, level with the middle of the card. */
@Composable
private fun RowNote(text: String, poster: Dp) {
    Box(Modifier.height(poster * 1.5f), contentAlignment = Alignment.CenterStart) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
