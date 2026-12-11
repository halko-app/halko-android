// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import tv.halko.app.ui.navigation.TopLevel
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Theaters
import tv.halko.app.ui.common.PosterOverlayLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.episodePlayLabel
import tv.halko.app.ui.detail.DetailState
import tv.halko.app.ui.detail.crewLine
import tv.halko.app.ui.detail.eyebrow
import tv.halko.app.ui.detail.metaFacts
import tv.halko.app.ui.detail.playLabel
import tv.halko.app.ui.detail.resumesAt
import tv.halko.app.data.settings.LibrarySection
import tv.halko.app.ui.library.JumpLetters
import tv.halko.app.ui.library.LibraryFilters
import tv.halko.app.ui.library.LibraryUiState
import kotlinx.coroutines.launch
import tv.halko.app.ui.libraryViewModel

/** Library tab: Movies / TV Shows, then one chip per library across servers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileLibraryScreen(
    onOpenItem: (MediaRef) -> Unit,
    onOpenGroup: (tv.halko.app.core.model.MediaGroup) -> Unit = {},
    /** Places taken off the bottom bar, opened from here. */
    offBar: List<TopLevel> = emptyList(),
    onOpenPlace: (TopLevel) -> Unit = {},
) {
    var typeIndex by rememberSaveable { mutableIntStateOf(0) }
    val types = listOf(MediaType.MOVIE to "Movies", MediaType.SHOW to "TV Shows")

    Column(Modifier.fillMaxSize()) {
        if (offBar.isNotEmpty()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(offBar, key = { it.route }) { place ->
                    AssistChip(
                        onClick = { onOpenPlace(place) },
                        label = { Text(place.label) },
                        leadingIcon = { Icon(place.icon, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                    )
                }
            }
        }
        PrimaryTabRow(selectedTabIndex = typeIndex) {
            types.forEachIndexed { index, (_, label) ->
                Tab(selected = index == typeIndex, onClick = { typeIndex = index }, text = { Text(label) })
            }
        }
        val type = types[typeIndex].first
        // The phone has no side menu sections yet: its Movies and TV Shows keep section libraries.
        val vm = libraryViewModel(tv.halko.app.data.sections.LibraryScope.Type(type, withSections = true))
        val state by vm.state.collectAsStateWithLifecycle()
        // A title opened from one server's own library is a choice of that server (series notes).
        val onOpenItem: (MediaRef) -> Unit = { ref ->
            if (state.tabs.getOrNull(state.selected)?.library != null) tv.halko.app.data.series.ChosenServer.mark(ref)
            onOpenItem(ref)
        }
        if (!state.hasSources) {
            MobilePlaceholderScreen("No servers", "Add a Plex, Silo, Jellyfin or Emby server under Settings › Media servers.")
            return@Column
        }
        MobileSectionChips(state.section, vm::selectSection)
        if (state.tabs.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(state.tabs) { index, tab ->
                    FilterChip(
                        selected = index == state.selected,
                        onClick = { vm.select(index) },
                        label = { Text(listOfNotNull(tab.label, tab.server).joinToString(" · ")) },
                        leadingIcon = tab.kind?.let { kind -> { tv.halko.app.ui.common.ServerKindLogo(kind) } },
                    )
                }
            }
        }
        when (state.section) {
            LibrarySection.RECOMMENDED -> MobileShelves(state, onOpenItem)
            LibrarySection.FAVOURITES -> MobileShelves(
                state.copy(shelves = listOfNotNull(state.favourites.takeIf { it.isNotEmpty() }?.let { tv.halko.app.core.model.Shelf("favourites", "Favourites", it) })),
                onOpenItem,
            )
            LibrarySection.CALENDAR -> MobileShelves(
                state.copy(
                    shelves = state.calendar.map { day ->
                        tv.halko.app.core.model.Shelf(day.id, day.title, day.entries.map { it.item }.distinctBy { it.ref })
                    },
                ),
                onOpenItem,
            )
            LibrarySection.COLLECTIONS, LibrarySection.PLAYLISTS -> MobileGroupGrid(state, onOpenGroup)
            LibrarySection.CATEGORIES -> MobileCategoryGrid(state, vm::openCategory)
            LibrarySection.BROWSE -> MobileBrowse(state, vm, onOpenItem)
        }
    }
}

@Composable
private fun MobileBrowse(state: LibraryUiState, vm: tv.halko.app.ui.library.LibraryViewModel, onOpenItem: (MediaRef) -> Unit) {
    var filtersOpen by remember { mutableStateOf(false) }
    if (filtersOpen) MobileFiltersDialog(state, onApply = vm::applyFilters, onClear = vm::clearFilters) { filtersOpen = false }
    Column(Modifier.fillMaxSize()) {
        // Two dropdowns showing their current choice: the sort (choosing it again turns it round) and the filters.
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MenuChip(
                "Sort: ${state.sort.label}",
                selected = false,
                options = state.sorts.map { sort -> (if (state.sort.sort == sort) "✓ ${sort.label}" else sort.label) to { vm.setSort(sort) } },
            )
            FilterChip(
                selected = state.filters.any,
                onClick = { filtersOpen = true },
                label = { Text("Filters: ${state.filters.summary()}") },
                trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, contentDescription = null) },
            )
        }
        MobileLibraryGrid(state, onLoadMore = vm::loadMore, onShowing = vm::showing, onOpenItem = onOpenItem)
    }
}

/** The Filters panel: each filter with its value; tapping one lists its values in the same panel. */
@Composable
private fun MobileFiltersDialog(
    state: LibraryUiState,
    onApply: (tv.halko.app.ui.library.LibraryFilters) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val rows = tv.halko.app.ui.library.LibraryFilterRows.of(state)
    var openLabel by remember { mutableStateOf<String?>(null) }
    val open = rows.firstOrNull { it.label == openLabel }
    // The rows take the dialog's own colour.
    val clear = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(open?.label ?: "Filters") },
        text = {
            LazyColumn {
                if (open == null) {
                    items(rows, key = { it.label }) { row ->
                        ListItem(
                            headlineContent = { Text(row.label) },
                            supportingContent = { Text(row.value) },
                            colors = clear,
                            modifier = Modifier.clickable { openLabel = row.label },
                        )
                    }
                } else {
                    items(open.options, key = { it.label }) { option ->
                        ListItem(
                            headlineContent = { Text(option.label) },
                            trailingContent = { if (option.selected) Icon(Icons.Rounded.Check, contentDescription = "Chosen") },
                            colors = clear,
                            modifier = Modifier.clickable { onApply(option.filters); openLabel = null },
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (open != null) TextButton(onClick = { openLabel = null }) { Text("Back") }
            else TextButton(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = {
            if (open == null && state.filters.any) TextButton(onClick = onClear) { Text("Clear filters") }
        },
    )
}

@Composable
private fun MobileLibraryGrid(
    state: LibraryUiState,
    onLoadMore: () -> Unit,
    onShowing: (Int, Int) -> Unit,
    onOpenItem: (MediaRef) -> Unit,
) {
    val content = state.grid
    Column(Modifier.fillMaxSize()) {
        state.notice?.let {
            androidx.compose.material3.Text(
                it,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (content.isEmpty() && !state.loading) {
            MobilePlaceholderScreen(
                "",
                when {
                    state.failed -> "Couldn't load this library."
                    state.filters.any -> "Nothing matches these filters."
                    else -> "This library is empty."
                },
            )
        } else Row(Modifier.fillMaxSize()) {
            val grid = rememberLazyGridState()
            val scope = rememberCoroutineScope()
            // A new tab, sort or filters starts at the top; a reload keeps the place.
            var generation by rememberSaveable { mutableIntStateOf(state.generation) }
            LaunchedEffect(state.generation) {
                if (state.generation != generation) {
                    generation = state.generation
                    grid.scrollToItem(0)
                }
            }
            // Titles are read for what is on screen, and a page either side.
            LaunchedEffect(grid) {
                androidx.compose.runtime.snapshotFlow {
                    grid.layoutInfo.visibleItemsInfo.let { (it.firstOrNull()?.index ?: 0) to (it.lastOrNull()?.index ?: 0) }
                }.collect { (first, last) -> onShowing(first, last) }
            }
            LaunchedEffect(content.spine) { onShowing(grid.firstVisibleItemIndex, grid.firstVisibleItemIndex + 30) }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 92.dp),
                state = grid,
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, bottom = 16.dp, end = if (state.showJumpBar) 4.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                items(content.size, key = { content.key(it) }) { index ->
                    if (content.spine == null && index >= content.size - 18) {
                        LaunchedEffect(content.size) { onLoadMore() }
                    }
                    val media = content.item(index)
                    if (media != null) MobileGridPoster(media, onClick = { onOpenItem(media.ref) }) else MobileGridPosterWaiting()
                }
            }
            if (state.showJumpBar) {
                val present = remember(content.spine, content.live) { content.letters }
                Column(
                    Modifier.fillMaxHeight().width(24.dp).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    JumpLetters.ALL.forEach { letter ->
                        val has = letter in present
                        Text(
                            letter.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (has) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.clickable(enabled = has) {
                                content.indexOf(letter)?.let { scope.launch { grid.scrollToItem(it) } }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** A filter chip that opens a menu of choices. */
@Composable
internal fun MenuChip(label: String, selected: Boolean, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { open = true },
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, contentDescription = null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (text, pick) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { pick(); open = false })
            }
        }
    }
}

/** A grid cell whose title hasn't been read yet: the poster's space and its name line, empty. */
@Composable
private fun MobileGridPosterWaiting() {
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
        )
        Spacer(Modifier.height(6.dp))
        Text("", style = MaterialTheme.typography.bodySmall, minLines = 2, maxLines = 2)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun MobileGridPoster(media: MediaItem, onClick: () -> Unit) {
    val openMenu = menuOpener(media)
    Column(Modifier.combinedClickable(onClick = onClick, onLongClick = openMenu, onLongClickLabel = openMenu?.let { MORE_OPTIONS })) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            AsyncImage(
                model = media.artwork.poster,
                contentDescription = media.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            PosterOverlayLayer(media, compact = true)
        }
        Spacer(Modifier.height(6.dp))
        tv.halko.app.ui.common.TitleName(media.title, media, MaterialTheme.typography.bodySmall, MaterialTheme.colorScheme.onBackground, minLines = 2, maxLines = 2)
    }
}

@Composable
fun MobileDetailScreen(
    state: DetailState,
    onBack: () -> Unit,
    onPlay: (MediaRef) -> Unit,
    onOpenItem: (MediaRef) -> Unit,
    onToggleWatched: () -> Unit,
    onRetry: () -> Unit,
    playOptions: tv.halko.app.player.PlayOptions = tv.halko.app.player.PlayOptions(),
    onPlayOptions: ((tv.halko.app.player.PlayOptions) -> tv.halko.app.player.PlayOptions) -> Unit = {},
    onPlayFromStart: () -> Unit = {},
    onSelectSeason: (MediaRef) -> Unit = {},
    onOpenPerson: (String) -> Unit = {},
    /** Opens the title in Discover to request it on a server that lacks it; shown only when there's somewhere to ask. */
    onRequest: () -> Unit = {},
) {
    when (state) {
        DetailState.Loading -> Box(Modifier.fillMaxSize())
        is DetailState.Failed -> Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(state.message)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry) { Text("Try again") }
        }
        is DetailState.Loaded -> MobileDetailContent(
            state, onBack, onPlay, onOpenItem, onToggleWatched, playOptions, onPlayOptions, onPlayFromStart, onSelectSeason, onOpenPerson,
            onRequest,
        )
    }
}

@Composable
private fun MobileDetailContent(
    state: DetailState.Loaded,
    onBack: () -> Unit,
    onPlay: (MediaRef) -> Unit,
    onOpenItem: (MediaRef) -> Unit,
    onToggleWatched: () -> Unit,
    playOptions: tv.halko.app.player.PlayOptions,
    onPlayOptions: ((tv.halko.app.player.PlayOptions) -> tv.halko.app.player.PlayOptions) -> Unit,
    onPlayFromStart: () -> Unit,
    onSelectSeason: (MediaRef) -> Unit,
    onOpenPerson: (String) -> Unit,
    onRequest: () -> Unit,
) {
    val media = state.item
    val children = state.children
    val details = state.details
    val servers = state.servers
    val services = tv.halko.app.ui.common.rememberWatchOnOptions(state.offers)
    val onService = rememberMobileServiceAction()
    val related = state.related
    val episode = state.upNext?.takeIf { media.type == MediaType.SHOW || media.type == MediaType.SEASON }
    val background = MaterialTheme.colorScheme.background
    // Most logos are white, which a light theme's pale page would hide: the title in text instead.
    val light = tv.halko.app.ui.theme.LocalHalkoPalette.current.isLight
    val logo = media.artwork.logo?.takeIf { media.type != MediaType.EPISODE && !light }
    val playable = media.type == MediaType.MOVIE || media.type == MediaType.EPISODE

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                AsyncImage(
                    model = media.artwork.backdrop ?: media.artwork.thumb ?: media.artwork.poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to background)))
                logo?.let {
                    AsyncImage(
                        model = it,
                        contentDescription = media.title,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 4.dp).height(64.dp).fillMaxWidth(0.6f),
                    )
                }
                BackOverArtwork(onBack, Modifier.statusBarsPadding().padding(4.dp))
                // The title menu, as press and hold opens it on a poster.
                menuOpener(media)?.let { open ->
                    OverArtworkButton(open, Icons.Rounded.MoreVert, MORE_OPTIONS, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(4.dp))
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                media.eyebrow(details).takeIf { it.isNotEmpty() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = androidx.compose.ui.unit.TextUnit(1.4f, androidx.compose.ui.unit.TextUnitType.Sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (logo == null) Text(media.title, style = MaterialTheme.typography.headlineSmall)
                details?.tagline?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                tv.halko.app.ui.detail.TitleFactsLine(
                    media.metaFacts(tv.halko.app.ui.common.LocalCountry.current),
                    MaterialTheme.typography.bodyMedium,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
                details?.let { MobileRatingsAndMedia(it) }
                val genres = details?.genres.orEmpty().ifEmpty { media.genres }.take(4)
                listOfNotNull(details?.crewLine(), genres.joinToString().takeIf { it.isNotEmpty() }).forEach {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(16.dp))
                val openTrailer = tv.halko.app.ui.common.rememberTrailerOpener(onPlay)
                // Wraps on a narrow screen, as on a Discover title page.
                // The request button comes once Seerr has answered: the row grows smoothly, so what is below slides rather than jumps.
                androidx.compose.foundation.layout.FlowRow(Modifier.animateContentSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (playable) {
                        Button(onClick = { onPlay(media.ref) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(media.playLabel(state.resumeElsewhereMs))
                        }
                    }
                    if (episode != null) {
                        Button(onClick = { onPlay(episode.ref) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(episode.episodePlayLabel())
                        }
                    }
                    OutlinedButton(onClick = onToggleWatched) {
                        Icon(
                            if (media.watchState.watched) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (media.watchState.watched) "Watched" else "Mark watched")
                    }
                    details?.trailer?.let { trailer ->
                        OutlinedButton(onClick = { openTrailer(trailer) }) {
                            Icon(Icons.Rounded.Theaters, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Trailer")
                        }
                    }
                    state.requestPlaces.takeIf { p -> p.any { it.status?.blocksRequest != true } }?.let { places ->
                        OutlinedButton(onClick = onRequest) {
                            Icon(androidx.compose.material.icons.Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tv.halko.app.ui.discover.requestMoreLabel(places))
                        }
                    }
                }
                if (playable) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (media.resumesAt(state.resumeElsewhereMs) != null) item {
                            FilterChip(
                                selected = false,
                                onClick = { onPlayFromStart(); onPlay(media.ref) },
                                label = { Text("From start") },
                            )
                        }
                        items(tv.halko.app.ui.detail.prePlayMenus(details, playOptions)) { menu ->
                            MenuChip(
                                "${menu.title}: ${menu.current}",
                                menu.choices.firstOrNull()?.selected == false,
                                menu.choices.map { c -> c.label to { onPlayOptions(c.apply) } },
                            )
                        }
                    }
                }
                // Servers first, then the viewer's streaming services.
                val playable = tv.halko.app.data.discover.WatchOn.playable(services)
                val shownServers = if (servers.isEmpty() && playable.isNotEmpty()) listOfNotNull(state.here) else servers
                if (shownServers.isNotEmpty() || playable.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("Available on", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(shownServers) { server ->
                            FilterChip(
                                selected = server.current,
                                onClick = {
                                    if (!server.current) {
                                        tv.halko.app.data.series.ChosenServer.mark(server.ref)
                                        onOpenItem(server.ref)
                                    }
                                },
                                label = { Text(server.serverName) },
                                leadingIcon = server.kind?.let { kind -> { tv.halko.app.ui.common.ServerKindLogo(kind) } },
                            )
                        }
                    }
                    MobileServiceChips(playable, onService)
                }
                (if (tv.halko.app.data.settings.Spoilers.hides(media, tv.halko.app.data.settings.LocalPosterOverlays.current.hideSpoilers)) tv.halko.app.data.settings.Spoilers.HIDDEN_SYNOPSIS else media.overview)?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(16.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (media.type == MediaType.EPISODE) {
            state.previousEpisode?.let { ep ->
                item {
                    Text("Previous episode", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp))
                    MobileEpisodeRow(ep, onClick = { onOpenItem(ep.ref) })
                }
            }
            state.nextEpisode?.let { ep ->
                item {
                    Text("Next episode", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp))
                    MobileEpisodeRow(ep, onClick = { onOpenItem(ep.ref) })
                }
            }
        }
        if (children.isNotEmpty()) {
            item {
                Text(
                    if (media.type == MediaType.SHOW) "Seasons" else "Episodes",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp),
                )
            }
            if (media.type == MediaType.SHOW) {
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(children, key = { it.ref.itemId }) { season ->
                            FilterChip(
                                selected = season.ref == state.selectedSeason,
                                onClick = { onSelectSeason(season.ref) },
                                label = { Text(tv.halko.app.ui.tv.seasonLabel(season)) },
                            )
                        }
                    }
                }
                items(state.seasonEpisodes, key = { "ep:${it.ref.itemId}" }) { ep ->
                    MobileEpisodeRow(ep, onClick = { onOpenItem(ep.ref) })
                }
            } else {
                items(children, key = { it.ref.itemId }) { episode ->
                    MobileEpisodeRow(episode, onClick = { onOpenItem(episode.ref) })
                }
            }
        }
        details?.let { mobileDetailSections(it, onOpenPerson) }
        items(related, key = { "shelf:${it.id}" }) { shelf ->
            Column(Modifier.padding(top = 24.dp)) {
                Text(shelf.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shelf.items, key = { "${it.ref.source.value}/${it.ref.itemId}" }) { item ->
                        Column(Modifier.width(104.dp)) { MobileGridPoster(item, onClick = { onOpenItem(item.ref) }) }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MobileEpisodeRow(episode: MediaItem, onClick: () -> Unit) {
    val openMenu = menuOpener(episode)
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = openMenu, onLongClickLabel = openMenu?.let { MORE_OPTIONS })
            .padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(144.dp)
                .aspectRatio(16f / 9f)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)),
        ) {
            AsyncImage(
                model = tv.halko.app.data.settings.Spoilers.picture(episode, tv.halko.app.data.settings.LocalPosterOverlays.current.hideSpoilers),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            episode.watchState.progress?.takeIf { it > 0f && !episode.watchState.watched }?.let { progress ->
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(progress)
                        .height(3.dp)
                        .background(tv.halko.app.ui.theme.HalkoColors.Primary),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                listOfNotNull(episode.episodeNumber?.let { "$it." }, episode.title).joinToString(" "),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            episode.runtimeMs?.let {
                Text(
                    tv.halko.app.ui.detail.formatRuntime(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (episode.watchState.watched) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = "Watched", tint = MaterialTheme.colorScheme.primary)
        }
        // The menu without knowing the gesture.
        openMenu?.let { open ->
            IconButton(onClick = open) { Icon(Icons.Rounded.MoreVert, contentDescription = MORE_OPTIONS) }
        }
    }
}
