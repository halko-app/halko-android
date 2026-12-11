// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import tv.halko.app.data.settings.LocalPosterOverlays
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.settings.LibrarySection
import tv.halko.app.ui.library.JumpLetters
import tv.halko.app.ui.library.LibraryFilters
import tv.halko.app.ui.library.LibrarySort
import tv.halko.app.ui.library.LibraryUiState
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.TvSurface
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Filter callbacks for the library screen. */
data class LibraryFilterActions(
    val onApply: (tv.halko.app.ui.library.LibraryFilters) -> Unit = {},
    val onClear: () -> Unit = {},
)

/** Which list is open over the library: the sorts, the filters, or one filter's values. */
private sealed interface LibraryPicker {
    data object Sort : LibraryPicker
    /** [from] is the filter just visited, where focus returns. */
    data class Filters(val from: String? = null) : LibraryPicker
    data class Filter(val row: tv.halko.app.ui.library.FilterRow) : LibraryPicker
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvLibraryScreen(
    title: String,
    state: LibraryUiState,
    onSelectTab: (Int) -> Unit,
    onLoadMore: () -> Unit,
    onOpenItem: (MediaRef) -> Unit,
    onSort: (LibrarySort) -> Unit = {},
    /** The grid shows these positions: their titles are read. */
    onShowing: (first: Int, last: Int) -> Unit = { _, _ -> },
    filters: LibraryFilterActions = LibraryFilterActions(),
    sections: LibrarySectionActions = LibrarySectionActions(),
    onRetry: () -> Unit = {},
) {
    if (!state.hasSources) {
        TvPlaceholderScreen(title, "Add a Plex, Silo, Jellyfin or Emby server in Settings › Media servers.")
        return
    }
    if (state.tabs.isEmpty()) {
        if (state.loading) TvLoading(TvSkeleton.GRID)
        else TvMessage(title, "None of your servers has a ${title.lowercase()} library.")
        return
    }
    var picker by remember { mutableStateOf<LibraryPicker?>(null) }
    picker?.let { open ->
        LibraryPickerDialog(open, state, onSort, filters, onOpen = { picker = it }) { picker = null }
    }
    Column(Modifier.fillMaxSize().padding(top = TvSafeVertical)) {
        SectionHeader(title, state.section, sections.onSelect)
        Spacer(Modifier.height(12.dp))
        if (state.tabs.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(state.tabs) { index, tab ->
                    TvLibraryTab(tab.label, tab.server, tab.kind, selected = index == state.selected, onClick = { onSelectTab(index) })
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        state.notice?.let { TvPageNote(it, Modifier.padding(horizontal = TvSafeHorizontal - 12.dp)) }
        when (state.section) {
            LibrarySection.BROWSE -> {
                // Two dropdowns showing their current choice: the sort, and the filters (a panel of filter rows).
                Row(
                    modifier = Modifier.padding(horizontal = TvSafeHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TvChip("Sort: ${state.sort.label}", selected = false, onClick = { picker = LibraryPicker.Sort }, menu = true)
                    TvChip("Filters: ${state.filters.summary()}", selected = state.filters.any, onClick = { picker = LibraryPicker.Filters() }, menu = true)
                }
                Spacer(Modifier.height(16.dp))
                when {
                    state.grid.isEmpty() && state.failed ->
                        TvInlineMessage("Couldn't load this library. Check the server is online.", action = "Try again", onAction = onRetry)
                    state.grid.isEmpty() && state.loading -> TvLoading(TvSkeleton.GRID, showHeader = false)
                    state.grid.isEmpty() && state.filters.any ->
                        TvInlineMessage("Nothing matches these filters.", action = "Clear filters", onAction = filters.onClear)
                    state.grid.isEmpty() -> TvInlineMessage(
                        if (state.tabs.getOrNull(state.selected)?.library == null) "Nothing here yet. Your servers are still being indexed." else "Nothing here yet.",
                    )
                    else -> LibraryGrid(state, onLoadMore, onShowing, onOpenItem)
                }
            }
            LibrarySection.RECOMMENDED -> ShelfList(state, onOpenItem)
            LibrarySection.FAVOURITES -> FavouritesGrid(state, onOpenItem)
            LibrarySection.CALENDAR -> CalendarRows(state, onOpenItem)
            LibrarySection.COLLECTIONS, LibrarySection.PLAYLISTS -> GroupGrid(state, sections.onOpenGroup)
            LibrarySection.CATEGORIES -> CategoryGrid(state, sections.onOpenCategory)
        }
    }
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
private fun LibraryGrid(state: LibraryUiState, onLoadMore: () -> Unit, onShowing: (Int, Int) -> Unit, onOpenItem: (MediaRef) -> Unit) {
    val grid = rememberLazyGridState()
    val jumpFocus = remember { FocusRequester() }
    var jumpTarget by remember { mutableStateOf<Int?>(null) }
    // Counts presses, so pressing the letter already jumped to jumps again.
    var jumps by remember { mutableStateOf(0) }
    val content = state.grid
    val current by androidx.compose.runtime.rememberUpdatedState(content)
    // A new tab, sort or filters starts at the top; a reload (a sync, a watched mark) keeps the place.
    var generation by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(state.generation) }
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
    LaunchedEffect(content.spine) { onShowing(grid.firstVisibleItemIndex, grid.firstVisibleItemIndex + VISIBLE_GUESS) }
    LaunchedEffect(jumps) {
        val target = jumpTarget ?: return@LaunchedEffect
        grid.scrollToItem(target)
        // Focus moves once the title there has been read, so it lands on a real card.
        kotlinx.coroutines.withTimeoutOrNull(JUMP_WAIT_MS) {
            androidx.compose.runtime.snapshotFlow { current.item(target) != null || target >= current.size }.first { it }
        }
        runCatching { jumpFocus.requestFocus() }
    }
    Row(Modifier.fillMaxSize()) {
        TvRowPivot(gridPivot(16.dp)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(LocalPosterOverlays.current.postersPerRow),
                state = grid,
                contentPadding = PaddingValues(
                    start = TvSafeHorizontal,
                    end = if (state.showJumpBar) 12.dp else TvSafeHorizontal,
                    bottom = TvSafeVertical,
                    top = 8.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(PosterGap),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f).fillMaxHeight().then(backToTop(grid)),
            ) {
                items(content.size, key = { content.key(it) }) { index ->
                    if (content.spine == null && index >= content.size - PREFETCH_DISTANCE) {
                        LaunchedEffect(content.size) { onLoadMore() }
                    }
                    val item = content.item(index)
                    TvPosterCard(
                        item = item,
                        onClick = { item?.let { onOpenItem(it.ref) } },
                        modifier = if (index == jumpTarget) Modifier.focusRequester(jumpFocus) else Modifier,
                        fillCell = true,
                        focusKey = content.focusKey(index),
                    )
                }
            }
        }
        if (state.showJumpBar) {
            // Running down the bar previews only the letter it rests on, so not every letter's titles are read.
            val preview = remember { kotlinx.coroutines.flow.MutableStateFlow<Char?>(null) }
            LaunchedEffect(preview) {
                preview.debounce(PREVIEW_SETTLE_MS).collect { letter ->
                    letter?.let { current.indexOf(it) }?.let { grid.scrollToItem(it) }
                }
            }
            JumpBar(
                present = remember(content.spine, content.live) { content.letters },
                // Focusing a letter previews the spot; OK moves focus into the grid there.
                onPreview = { letter -> preview.value = letter },
                onJump = { letter -> jumpTarget = content.indexOf(letter); jumps++ },
                modifier = Modifier.padding(end = TvSafeHorizontal - 12.dp, bottom = TvSafeVertical),
            )
        }
    }
}

/** Posters on screen at once, roughly, before the grid has measured. */
private const val VISIBLE_GUESS = 30
private const val PREVIEW_SETTLE_MS = 150L
/** How long a jump waits for its titles before moving focus anyway. */
private const val JUMP_WAIT_MS = 3_000L

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun JumpBar(present: Set<Char>, onPreview: (Char) -> Unit, onJump: (Char) -> Unit, modifier: Modifier = Modifier) {
    val letters = JumpLetters.ALL.filter { it in present }
    LazyColumn(
        modifier = modifier.width(28.dp).fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(letters) { letter ->
            TvSurface(
                onClick = { onJump(letter) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(tv.halko.app.ui.theme.Radius.small)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    focusedContainerColor = HalkoColors.Focus,
                    focusedContentColor = HalkoColors.OnFocus,
                ),
                modifier = Modifier.size(24.dp).onFocusChanged { if (it.isFocused) onPreview(letter) },
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(letter.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** The sort list (choosing the current sort again turns it round), the filters panel, or one filter's values. */
@Composable
private fun LibraryPickerDialog(
    picker: LibraryPicker,
    state: LibraryUiState,
    onSort: (LibrarySort) -> Unit,
    actions: LibraryFilterActions,
    onOpen: (LibraryPicker) -> Unit,
    onDismiss: () -> Unit,
) {
    when (picker) {
        LibraryPicker.Sort -> TvChoiceDialog(
            title = "Sort · choose again to turn round",
            choices = state.sorts.map { it.label to (state.sort.sort == it) },
            onPick = { i -> onSort(state.sorts[i]) },
            onDismiss = onDismiss,
        )
        is LibraryPicker.Filters -> {
            val rows = tv.halko.app.ui.library.LibraryFilterRows.of(state)
            val clear = if (state.filters.any) listOf("Clear filters" to false) else emptyList()
            // The dialog closes itself after a pick; opening a filter's values replaces it instead.
            var opened = false
            TvChoiceDialog(
                title = "Filters",
                choices = rows.map { "${it.label}: ${it.value}" to false } + clear,
                onPick = { i -> if (i < rows.size) { opened = true; onOpen(LibraryPicker.Filter(rows[i])) } else actions.onClear() },
                onDismiss = { if (!opened) onDismiss() },
                focused = rows.indexOfFirst { it.label == picker.from }.coerceAtLeast(0),
            )
        }
        is LibraryPicker.Filter -> TvChoiceDialog(
            title = picker.row.label,
            choices = picker.row.options.map { it.label to it.selected },
            // Back to the panel, so several filters can be set in a row.
            onPick = { i -> actions.onApply(picker.row.options[i].filters); onOpen(LibraryPicker.Filters(picker.row.label)) },
            onDismiss = { onOpen(LibraryPicker.Filters(picker.row.label)) },
        )
    }
}

private const val PREFETCH_DISTANCE = 18
