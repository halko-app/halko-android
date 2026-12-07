// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.settings.LibrarySection
import tv.halko.app.ui.library.GroupState
import tv.halko.app.ui.library.groupItemKey
import tv.halko.app.ui.library.LibraryUiState

/** Recommended / Browse / Collections / Playlists / Categories. */
@Composable
internal fun MobileSectionChips(selected: LibrarySection, onSelect: (LibrarySection) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(LibrarySection.entries.toList()) { section ->
            FilterChip(selected = section == selected, onClick = { onSelect(section) }, label = { Text(section.label) })
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
}

@Composable
internal fun MobileShelves(state: LibraryUiState, onOpenItem: (MediaRef) -> Unit) {
    when {
        state.shelves.isEmpty() && state.sectionLoading -> Message("Loading…")
        state.shelves.isEmpty() -> Message("Nothing to recommend yet. Your servers may still be indexing.")
        else -> LazyColumn(
            contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp + tv.halko.app.ui.common.LocalBottomBarInset.current),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.shelves, key = { it.id }) { shelf ->
                Column {
                    Text(shelf.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(shelf.items, key = { "${it.ref.source.value}/${it.ref.itemId}" }) { item ->
                            Box(Modifier.width(ShelfPosterWidth)) { MobileGridPoster(item, onClick = { onOpenItem(item.ref) }) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MobileGroupGrid(state: LibraryUiState, onOpen: (MediaGroup) -> Unit) {
    val noun = if (state.section == LibrarySection.PLAYLISTS) "playlists" else "collections"
    when {
        state.groups.isEmpty() && state.sectionLoading -> Message("Loading…")
        state.groups.isEmpty() -> Message("No $noun yet.")
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + tv.halko.app.ui.common.LocalBottomBarInset.current),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.groups, key = { "${it.ref.source.value}/${it.kind}/${it.ref.itemId}" }) { group ->
                MobileGroupCard(group) { onOpen(group) }
            }
        }
    }
}

/** A collection or playlist: poster, name and how many titles it holds. */
@Composable
internal fun MobileGroupCard(group: MediaGroup, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (group.poster == null) Text(group.title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(6.dp))
            AsyncImage(model = group.poster, contentDescription = group.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(6.dp))
        Text(group.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        group.itemCount?.let { Text("$it titles", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
internal fun MobileCategoryGrid(state: LibraryUiState, onOpen: (String) -> Unit) {
    when {
        state.categories.isEmpty() && state.loading -> Message("Loading…")
        state.categories.isEmpty() && !state.canFilter -> Message("Categories appear once this library has been indexed.")
        state.categories.isEmpty() -> Message("No genres on these titles yet.")
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + tv.halko.app.ui.common.LocalBottomBarInset.current),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.categories, key = { it.genre }) { c ->
                Box(
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onOpen(c.genre) },
                ) {
                    AsyncImage(model = c.poster, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.1f), Color.Black.copy(alpha = 0.8f)))))
                    Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                        Text(c.genre, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text("${c.count} titles", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }
        }
    }
}

/** A collection or playlist. */
@Composable
fun MobileGroupScreen(group: MediaGroup, state: GroupState, onBack: () -> Unit, onOpenItem: (MediaRef) -> Unit, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Column {
                Text(group.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (group.kind == MediaGroup.Kind.PLAYLIST) "Playlist" else "Collection",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when (state) {
            GroupState.Loading -> Message("Loading…")
            GroupState.Failed -> Column(Modifier.padding(16.dp)) {
                Text("Couldn't load this. Check the server is online.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRetry) { Text("Try again") }
            }
            is GroupState.Loaded -> if (state.items.isEmpty()) Message("Nothing in here yet.") else LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 92.dp),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + tv.halko.app.ui.common.LocalBottomBarInset.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(state.items, key = ::groupItemKey) { _, item ->
                    MobileGridPoster(item, onClick = { onOpenItem(item.ref) })
                }
            }
        }
    }
}

private val ShelfPosterWidth = 104.dp
