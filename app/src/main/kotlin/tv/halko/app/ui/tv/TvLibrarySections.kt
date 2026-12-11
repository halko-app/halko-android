// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tv.halko.app.ui.theme.TvCard
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.Shelf
import tv.halko.app.data.settings.LibrarySection
import tv.halko.app.data.settings.LocalPosterOverlays
import tv.halko.app.ui.library.CalendarDay
import tv.halko.app.ui.library.Category
import tv.halko.app.ui.library.GroupState
import tv.halko.app.ui.library.groupItemKey
import tv.halko.app.ui.library.LibraryUiState
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.TvSurface

/** Callbacks for the Recommended / Browse / Collections / Playlists / Categories views. */
data class LibrarySectionActions(
    val onSelect: (LibrarySection) -> Unit = {},
    val onOpenGroup: (MediaGroup) -> Unit = {},
    val onOpenCategory: (String) -> Unit = {},
)

/**
 * The screen title with the section tabs beside it, which scroll when large text makes them too long to fit. Tabs switch
 * on OK, so moving across them doesn't reload.
 */
@Composable
internal fun SectionHeader(title: String, selected: LibrarySection, onSelect: (LibrarySection) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = TvSafeHorizontal),
    ) {
        TvPageTitle(title, Modifier.padding(end = 24.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(end = TvSafeHorizontal),
        ) {
            LibrarySection.entries.forEach { section ->
                SectionTab(section.label, section == selected) { onSelect(section) }
            }
        }
    }
}

/** A text tab: the current one is bright with an accent underline; focus fills it with the accent. */
@Composable
private fun SectionTab(label: String, selected: Boolean, onClick: () -> Unit) {
    TvSurface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            focusedContainerColor = HalkoColors.Focus,
            focusedContentColor = HalkoColors.OnFocus,
        ),
    ) {
        Column(
            Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .width(16.dp)
                    .height(2.dp)
                    .background(if (selected) HalkoColors.Focus else Color.Transparent, RoundedCornerShape(1.dp)),
            )
        }
    }
}

@Composable
private fun SectionMessage(text: String) = TvInlineMessage(text)

/** Recommended: rows of posters, the server's own or built from the catalogue. */
@Composable
internal fun ShelfList(state: LibraryUiState, onOpenItem: (MediaRef) -> Unit) {
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    when {
        state.shelves.isEmpty() && state.sectionLoading -> TvLoading(TvSkeleton.ROWS, showHeader = false)
        state.shelves.isEmpty() -> SectionMessage("Nothing to recommend yet. Your servers may still be indexing.")
        else -> TvRowPivot(shelfPivot()) { sideways ->
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(top = 8.dp, bottom = TvSafeVertical),
                verticalArrangement = Arrangement.spacedBy(RowGap),
                modifier = Modifier.fillMaxSize().then(backToTop(list)),
            ) {
                tvShelfRows(state.shelves, onOpenItem, sideways)
            }
        }
    }
}

/** One titled row of posters per shelf. */
internal fun LazyListScope.tvShelfRows(
    shelves: List<Shelf>,
    onOpenItem: (MediaRef) -> Unit,
    /** Goes round each row's sideways list (see [TvRowPivot]). */
    sideways: @Composable (@Composable () -> Unit) -> Unit = { it() },
) {
    items(shelves, key = { "shelf:${it.id}" }) { shelf ->
        Column {
            TvRowTitle(shelf.title)
            sideways {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(PosterGap),
                ) {
                    items(shelf.items, key = { "${it.ref.source.value}/${it.ref.itemId}" }) { item ->
                        TvPosterCard(
                            item = item,
                            onClick = { onOpenItem(item.ref) },
                            focusKey = posterFocusKey("shelf:${shelf.id}", item.ref.source.value, item.ref.itemId),
                        )
                    }
                }
            }
        }
    }
}

/** Favourites: the titles made favourites on the servers shown, as a poster grid. */
@Composable
internal fun FavouritesGrid(state: LibraryUiState, onOpenItem: (MediaRef) -> Unit) {
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    when {
        state.favourites.isEmpty() && state.sectionLoading -> TvLoading(TvSkeleton.GRID, showHeader = false)
        state.favourites.isEmpty() -> SectionMessage("No favourites yet. Hold OK on a title, or use the heart on its page, to add one.")
        else -> TvRowPivot(gridPivot(20.dp)) {
            LazyVerticalGrid(
                state = grid,
                columns = GridCells.Fixed(LocalPosterOverlays.current.postersPerRow),
                contentPadding = PaddingValues(start = TvSafeHorizontal, end = TvSafeHorizontal, top = 8.dp, bottom = TvSafeVertical),
                horizontalArrangement = Arrangement.spacedBy(PosterGap),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize().then(backToTop(grid)),
            ) {
                items(state.favourites, key = { "${it.ref.source.value}/${it.ref.itemId}" }) { item ->
                    TvPosterCard(item = item, onClick = { onOpenItem(item.ref) })
                }
            }
        }
    }
}

/** Calendar: a row for today and each day ahead with something on, then a "Recently aired" row. */
@Composable
internal fun CalendarRows(state: LibraryUiState, onOpenItem: (MediaRef) -> Unit) {
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    when {
        state.calendar.isEmpty() && state.sectionLoading -> TvLoading(TvSkeleton.ROWS, showHeader = false)
        state.calendar.isEmpty() -> SectionMessage(
            "Nothing airing in the next few weeks. Silo, Jellyfin and Emby list their shows' air dates; for Plex, " +
                "add a TMDB key under Settings › Discover & requests.",
        )
        else -> TvRowPivot(shelfPivot()) { sideways ->
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(top = 8.dp, bottom = TvSafeVertical),
                verticalArrangement = Arrangement.spacedBy(RowGap),
                modifier = Modifier.fillMaxSize().then(backToTop(list)),
            ) {
                items(state.calendar, key = { "day:${it.id}" }) { day ->
                    Column {
                        TvRowTitle(day.title)
                        sideways {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = TvSafeHorizontal),
                                horizontalArrangement = Arrangement.spacedBy(PosterGap),
                            ) {
                                itemsIndexed(day.entries, key = { i, e -> "$i/${e.item.ref.source.value}/${e.item.ref.itemId}" }) { _, e ->
                                    TvPosterCard(item = e.item, onClick = { onOpenItem(e.item.ref) }, caption = CalendarDay.caption(e))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Collections or Playlists: one poster card per group. */
@Composable
internal fun GroupGrid(state: LibraryUiState, onOpen: (MediaGroup) -> Unit) {
    val noun = if (state.section == LibrarySection.PLAYLISTS) "playlists" else "collections"
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    when {
        state.groups.isEmpty() && state.sectionLoading -> TvLoading(TvSkeleton.GRID, showHeader = false)
        state.groups.isEmpty() -> SectionMessage("No $noun on ${if (state.tabs.getOrNull(state.selected)?.library == null) "your servers" else "this server"} yet.")
        else -> TvRowPivot(gridPivot(20.dp)) {
            LazyVerticalGrid(
                state = grid,
                columns = GridCells.Fixed(LocalPosterOverlays.current.postersPerRow),
                contentPadding = PaddingValues(start = TvSafeHorizontal, end = TvSafeHorizontal, top = 8.dp, bottom = TvSafeVertical),
                horizontalArrangement = Arrangement.spacedBy(PosterGap),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize().then(backToTop(grid)),
            ) {
                items(state.groups, key = { "${it.ref.source.value}/${it.kind}/${it.ref.itemId}" }) { group ->
                    GroupCard(group) { onOpen(group) }
                }
            }
        }
    }
}

@Composable
internal fun GroupCard(group: MediaGroup, cardModifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        TvCard(
            onClick = onClick,
            modifier = cardModifier.fillMaxWidth().aspectRatio(2f / 3f),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                if (group.poster == null) {
                    Text(group.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                }
                AsyncImage(model = group.poster, contentDescription = group.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(group.title, style = posterTitleStyle(), color = MaterialTheme.colorScheme.onBackground, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(PosterTextGap))
        // Kept, empty, when the server gives no count, so every card is as tall as a poster's.
        Text(
            group.itemCount?.let { n -> "$n title${if (n == 1) "" else "s"}" }.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** Categories: a wide tile per genre, biggest first; OK opens Browse filtered to it. */
@Composable
internal fun CategoryGrid(state: LibraryUiState, onOpen: (String) -> Unit) {
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    when {
        state.categories.isEmpty() && state.loading -> TvLoading(TvSkeleton.GRID, showHeader = false)
        state.categories.isEmpty() && !state.canFilter ->
            SectionMessage("Categories appear once this library has been indexed. Browse works in the meantime.")
        state.categories.isEmpty() -> SectionMessage("No genres on these titles yet.")
        else -> LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(CATEGORY_COLUMNS),
            contentPadding = PaddingValues(start = TvSafeHorizontal, end = TvSafeHorizontal, top = 8.dp, bottom = TvSafeVertical),
            horizontalArrangement = Arrangement.spacedBy(PosterGap),
            verticalArrangement = Arrangement.spacedBy(PosterGap),
            modifier = Modifier.fillMaxSize().then(backToTop(grid)),
        ) {
            items(state.categories, key = { it.genre }) { category -> CategoryTile(category) { onOpen(category.genre) } }
        }
    }
}

@Composable
private fun CategoryTile(category: Category, onClick: () -> Unit) {
    TvCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(
                model = category.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.8f))),
                ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                Text(category.genre, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
                Text("${category.count} titles", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
            }
        }
    }
}

/** A collection or playlist opened from the library. */
@Composable
fun TvGroupScreen(
    group: MediaGroup,
    state: GroupState,
    onOpenItem: (MediaRef) -> Unit,
    onRetry: () -> Unit,
    /** Plays the collection's films and episodes in random order. */
    onShuffle: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize().padding(top = TvSafeVertical)) {
        TvPageTitle(group.title, Modifier.padding(horizontal = TvSafeHorizontal))
        androidx.compose.foundation.layout.Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = TvSafeHorizontal),
        ) {
            Text(
                if (group.kind == MediaGroup.Kind.PLAYLIST) "Playlist" else "Collection",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val playable = (state as? GroupState.Loaded)?.items.orEmpty()
                .count { it.type == tv.halko.app.core.model.MediaType.MOVIE || it.type == tv.halko.app.core.model.MediaType.EPISODE }
            if (onShuffle != null && playable > 1) {
                Spacer(Modifier.width(20.dp))
                tv.halko.app.ui.theme.TvOutlinedButton(onClick = onShuffle, scale = androidx.tv.material3.ButtonDefaults.scale(focusedScale = 1f)) {
                    androidx.tv.material3.Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Shuffle")
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        when (state) {
            GroupState.Loading -> TvLoading(TvSkeleton.GRID, showHeader = false)
            GroupState.Failed -> TvInlineMessage("Couldn't load this. Check the server is online.", action = "Try again", onAction = onRetry)
            is GroupState.Loaded -> if (state.items.isEmpty()) {
                SectionMessage("Nothing in here yet.")
            } else {
                TvRowPivot(gridPivot(20.dp)) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(LocalPosterOverlays.current.postersPerRow),
                        contentPadding = PaddingValues(start = TvSafeHorizontal, end = TvSafeHorizontal, bottom = TvSafeVertical),
                        horizontalArrangement = Arrangement.spacedBy(PosterGap),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(state.items, key = ::groupItemKey) { _, item ->
                            TvPosterCard(item = item, onClick = { onOpenItem(item.ref) }, fillCell = true)
                        }
                    }
                }
            }
        }
    }
}

private const val CATEGORY_COLUMNS = 4
