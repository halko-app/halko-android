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
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
        is ServicesState.Ready -> ServicesPage(state, rows, owned, filter, onLoadRow, onOpenService, onOpen, onManage) {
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
    filters: @Composable () -> Unit,
) {
    val first = remember { FocusRequester() }
    val focusMemory = currentFocusMemory()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val poster = LocalPosterWidth.current
        val cardWidth = poster * ServiceCardSize.widthInPosters
        val rowWidth = maxWidth - TvSafeHorizontal * 2
        val count = titlesThatFit(rowWidth.value, cardWidth.value, poster.value, PosterGap.value)
        LazyColumn(
            contentPadding = PaddingValues(vertical = TvSafeVertical),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize(),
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
            itemsIndexed(state.mine, key = { _, s -> "mine:${s.id}" }) { index, service ->
                // Asked for when the row first comes on screen, and again for a new filter.
                LaunchedEffect(service.id, filter.fetchKey) { onLoadRow(service) }
                Column {
                    if (index == 0) TvRowTitle("My services")
                    ServiceRow(
                        service = service,
                        row = rows[ServicesViewModel.rowKey(service, filter)],
                        owned = owned,
                        hideOwned = filter.hideOwned,
                        count = count,
                        cardWidth = cardWidth,
                        poster = poster,
                        onOpenService = onOpenService,
                        onOpen = onOpen,
                        cardModifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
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
        runCatching { first.requestFocus() }
    }
}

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
    cardModifier: Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(PosterGap),
        modifier = Modifier.padding(horizontal = TvSafeHorizontal).focusRestorer().focusGroup(),
    ) {
        ServiceCard(service, cardWidth, poster * 1.5f, ServiceCardSize.logo, onClick = { onOpenService(service) }, modifier = cardModifier)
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
                    ServiceCard(service, poster, poster, ServiceCardSize.smallLogo, onClick = { onOpenService(service) })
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
) {
    TvCard(
        onClick = onClick,
        modifier = modifier
            .rememberFocus("service:${service.id}")
            .size(width, height)
            .semantics { contentDescription = "Open ${service.label}" },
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
