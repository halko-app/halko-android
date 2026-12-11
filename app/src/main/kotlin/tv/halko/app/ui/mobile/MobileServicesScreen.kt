// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import tv.halko.app.ui.common.ReorderEntry
import tv.halko.app.ui.common.TouchReorder
import tv.halko.app.ui.common.rememberTouchReorder
import tv.halko.app.ui.common.touchReorderHold
import tv.halko.app.ui.common.touchReorderLift
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.halko.app.data.discover.ServicesFilter
import tv.halko.app.data.discover.ServicesKind
import tv.halko.app.data.discover.ServicesSort
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.discover.StreamingService
import tv.halko.app.ui.common.LocalBottomBarInset
import tv.halko.app.ui.discover.DiscoverState
import tv.halko.app.ui.discover.MobileDiscoverCard
import tv.halko.app.ui.discover.ServiceRowState
import tv.halko.app.ui.discover.ServicesState
import tv.halko.app.ui.discover.ServicesViewModel
import tv.halko.app.ui.discover.key
import tv.halko.app.ui.theme.Radius

/**
 * The phone's Services page: the filter every row shares, a row of posters for each of the viewer's services (its
 * header opens the service), then the other services as small cards. Rows load as they come on screen.
 */
@Composable
fun MobileServicesScreen(
    state: ServicesState,
    rows: Map<String, ServiceRowState>,
    owned: Set<String>,
    filter: ServicesFilter,
    onLoadRow: (StreamingService) -> Unit,
    onOpenService: (StreamingService) -> Unit,
    onOpen: (DiscoverTitle) -> Unit,
    onConfigure: () -> Unit,
    onRetry: () -> Unit,
    onSort: (ServicesSort) -> Unit,
    onKind: (ServicesKind) -> Unit,
    onToggleHideOwned: () -> Unit,
    onManage: () -> Unit,
    onOrderServices: (List<StreamingService>) -> kotlinx.coroutines.Job? = { null },
) {
    // Press and hold a service's header to drag its row to a new place.
    val list = rememberLazyListState()
    val mine = (state as? ServicesState.Ready)?.mine.orEmpty()
    val byKey = remember(mine) { mine.associateBy { rowKey(it) } }
    val entries = remember(mine) { mine.map { ReorderEntry(rowKey(it), it.label, null, hidden = false) } }
    val reorder = rememberTouchReorder(list, entries) { keys -> onOrderServices(keys.mapNotNull(byKey::get)) }
    when (state) {
        ServicesState.Loading -> Box(Modifier.fillMaxSize())
        ServicesState.NotConfigured -> CentredNote(
            "Add a TMDB key in Settings › Discover & requests to see what's on your streaming services.",
            action = "Discover settings",
            onAction = onConfigure,
        )
        is ServicesState.Failed -> CentredNote(state.message, action = "Try again", onAction = onRetry, secondary = "Discover settings", onSecondary = onConfigure)
        is ServicesState.Ready -> LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp + LocalBottomBarInset.current),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "title") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
                    Text("Services", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = onManage) { Icon(Icons.Rounded.Tune, contentDescription = "Manage services") }
                }
            }
            item(key = "filters") { FilterLine(filter, onSort, onKind, onToggleHideOwned) }
            if (state.mine.isEmpty()) {
                item(key = "none") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Text("No services chosen yet. Choose yours, or tap one below and add it.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = onManage) { Text("Manage services") }
                    }
                }
            }
            itemsIndexed(reorder.shown.mapNotNull { byKey[it.key] }, key = { _, s -> rowKey(s) }) { index, service ->
                // Asked for when the row first comes on screen, and again for a new filter.
                LaunchedEffect(service.id, filter.fetchKey) { onLoadRow(service) }
                val lifted = reorder.dragging == rowKey(service)
                Surface(
                    color = if (lifted) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background,
                    shadowElevation = if (lifted) 8.dp else 0.dp,
                    modifier = Modifier
                        .then(if (lifted) Modifier else Modifier.animateItem())
                        .touchReorderLift(reorder, rowKey(service)),
                ) {
                    Column {
                        if (index == 0) {
                            SectionTitle("My services")
                            if (mine.size > 1) {
                                Text(
                                    "Press and hold a service to move it.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 16.dp, bottom = 4.dp),
                                )
                            }
                        }
                        ServiceRow(
                            service, rows[ServicesViewModel.rowKey(service, filter)], owned, filter.hideOwned, onOpenService, onOpen,
                            reorder = reorder.takeIf { mine.size > 1 },
                        )
                    }
                }
            }
            if (state.more.isNotEmpty()) {
                item(key = "more") {
                    Column {
                        SectionTitle("More services")
                        MoreServices(state.more, onOpenService)
                    }
                }
            }
            item(key = "credit") {
                Text(
                    tv.halko.app.ui.about.Notices.JUSTWATCH,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }
}

/** The order and the kind each open a menu with the current one ticked; "Hide what I have" is a switch. */
@Composable
private fun FilterLine(
    filter: ServicesFilter,
    onSort: (ServicesSort) -> Unit,
    onKind: (ServicesKind) -> Unit,
    onToggleHideOwned: () -> Unit,
) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            MenuChip(filter.sort.label, selected = false, options = ServicesSort.entries.map { tick(it.label, it == filter.sort) to { onSort(it) } })
        }
        item {
            MenuChip(filter.kind.label, selected = filter.kind != ServicesKind.ALL, options = ServicesKind.entries.map { tick(it.label, it == filter.kind) to { onKind(it) } })
        }
        item {
            FilterChip(
                selected = filter.hideOwned,
                onClick = onToggleHideOwned,
                label = { Text("Hide what I have") },
                leadingIcon = if (filter.hideOwned) {
                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                } else {
                    null
                },
            )
        }
    }
}

/** A menu line with the current choice marked. */
private fun tick(label: String, current: Boolean) = if (current) "✓  $label" else label

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
}

/** One service: a header (logo, name, country) that opens it, then its posters, scrolled sideways. */
@Composable
private fun ServiceRow(
    service: StreamingService,
    row: ServiceRowState?,
    owned: Set<String>,
    hideOwned: Boolean,
    onOpenService: (StreamingService) -> Unit,
    onOpen: (DiscoverTitle) -> Unit,
    reorder: TouchReorder? = null,
) {
    val latest by rememberUpdatedState(service)
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (reorder == null) {
                        Modifier
                    } else {
                        Modifier
                            .touchReorderHold(reorder, rowKey(service))
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction("Move up") { reorder.nudge(rowKey(latest), -1); true },
                                    CustomAccessibilityAction("Move down") { reorder.nudge(rowKey(latest), 1); true },
                                )
                            }
                    },
                )
                .clickable(onClickLabel = "Open ${service.label}", role = Role.Button) { onOpenService(service) }
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            ServiceLogo(service, 32.dp)
            Spacer(Modifier.width(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Text(service.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                service.countryTag?.let {
                    Spacer(Modifier.width(6.dp))
                    CountryTag(it)
                }
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        when (row) {
            null, ServiceRowState.Loading -> LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                userScrollEnabled = false,
            ) {
                items(4) { PosterShape() }
            }
            ServiceRowState.Failed -> RowNote("Couldn't reach TMDB. This row tries again when you come back to it.")
            is ServiceRowState.Ready -> {
                // Touch scrolls, so the row shows every title it loaded (the TV shows only those that fit).
                val titles = row.titles.filter { !hideOwned || it.key() !in owned }
                if (titles.isEmpty()) {
                    RowNote("Nothing for this filter.")
                } else {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(titles, key = { it.key() }) { title ->
                            MobileDiscoverCard(title, owned = title.key() in owned, onClick = { onOpen(title) })
                        }
                    }
                }
            }
        }
    }
}

/** The services not chosen, as small cards in lines, as many a line as fit; each opens its page, where it can be added. */
@Composable
private fun MoreServices(services: List<StreamingService>, onOpenService: (StreamingService) -> Unit) {
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp)) {
        val perLine = tv.halko.app.ui.discover.cardsPerLine(maxWidth.value, SMALL_CARD.value, 12f).coerceIn(3, 6)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            services.chunked(perLine).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    line.forEach { service -> SmallServiceCard(service, onOpenService, Modifier.weight(1f)) }
                    repeat(perLine - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private val SMALL_CARD = 88.dp

@Composable
private fun SmallServiceCard(service: StreamingService, onOpenService: (StreamingService) -> Unit, modifier: Modifier) {
    Box(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(Radius.medium))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button) { onOpenService(service) }
            .semantics(mergeDescendants = true) { contentDescription = "Open ${service.label}" },
    ) {
        Column(
            Modifier.fillMaxSize().padding(6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ServiceLogo(service, 40.dp)
            Spacer(Modifier.height(6.dp))
            Text(service.name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        service.countryTag?.let { CountryTag(it, Modifier.align(Alignment.TopEnd).padding(4.dp)) }
    }
}

@Composable
private fun ServiceLogo(service: StreamingService, size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(Radius.small)).background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        if (service.logo != null) {
            AsyncImage(model = service.logo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(service.name.take(1), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun CountryTag(region: String, modifier: Modifier = Modifier) {
    Text(
        region,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(Radius.small))
            .padding(horizontal = 4.dp),
    )
}

@Composable
private fun PosterShape() {
    Box(
        Modifier
            .width(96.dp)
            .aspectRatio(2f / 3f)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f), RoundedCornerShape(8.dp)),
    )
}

@Composable
private fun RowNote(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
}

@Composable
private fun CentredNote(text: String, action: String, onAction: () -> Unit, secondary: String? = null, onSecondary: () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Services", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAction) { Text(action) }
        if (secondary != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSecondary) { Text(secondary) }
        }
    }
}

/**
 * One streaming service's page on the phone: its logo and name, a button to add it to "My services" or take it out,
 * then its rows (trending, popular, new, top rated and genres).
 */
@Composable
fun MobileServiceScreen(
    service: StreamingService?,
    state: DiscoverState,
    onOpen: (DiscoverTitle) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    /** Whether it is one of "My services"; null hides the button. */
    chosen: Boolean? = null,
    onToggleChosen: () -> Unit = {},
) {
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(key = "head") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, end = 16.dp, top = 4.dp)) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                    service?.let {
                        ServiceLogo(it, 36.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(service?.label ?: "Streaming service", style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (chosen != null) {
                    Spacer(Modifier.height(8.dp))
                    val button: @Composable () -> Unit = {
                        Icon(if (chosen) Icons.Rounded.Check else Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (chosen) "In my services" else "Add to my services")
                    }
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        if (chosen) {
                            OutlinedButton(onClick = onToggleChosen, modifier = Modifier.semantics { contentDescription = "In my services. Tap to remove it." }) { button() }
                        } else {
                            Button(onClick = onToggleChosen) { button() }
                        }
                    }
                }
            }
        }
        when (state) {
            DiscoverState.Loading, DiscoverState.NotConfigured -> Unit
            is DiscoverState.Failed -> item(key = "failed") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text(state.message)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = onRetry) { Text("Try again") }
                }
            }
            is DiscoverState.Ready -> {
                items(state.rows, key = { it.title }) { row ->
                    Column {
                        SectionTitle(row.title)
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(row.items, key = { it.key() }) { title ->
                                MobileDiscoverCard(title, owned = state.local.containsKey(title.key()), onClick = { onOpen(title) })
                            }
                        }
                    }
                }
                item(key = "credit") {
                    Text(
                        tv.halko.app.ui.about.Notices.JUSTWATCH,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}

/** A service's row: its key in the page's list, and in the drag that moves it. */
private fun rowKey(service: StreamingService) = "mine:${service.id}"
