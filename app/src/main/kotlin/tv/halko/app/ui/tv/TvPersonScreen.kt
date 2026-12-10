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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.core.model.MediaRef
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.ui.discover.PersonState
import tv.halko.app.ui.discover.key

/** A cast member: who they are, then their titles on your servers, then everything else they've been in. */
@Composable
fun TvPersonScreen(
    state: PersonState,
    onOpenLocal: (MediaRef) -> Unit,
    onOpenTitle: (DiscoverTitle) -> Unit,
    onRetry: () -> Unit = {},
    onSort: (tv.halko.app.ui.discover.CreditSort) -> Unit = {},
) {
    when (state) {
        PersonState.Loading -> TvLoading(TvSkeleton.ROWS)
        is PersonState.Failed -> TvMessage("Cast", state.message, action = "Try again", onAction = onRetry)
        is PersonState.NeedsTmdb -> TvPlaceholderScreen(state.name, "Add a TMDB key in Settings › Discover & requests to see what else ${state.name} has been in.")
        is PersonState.Ready -> TvPerson(state, onOpenLocal, onOpenTitle, onSort)
    }
}

@Composable
private fun TvPerson(
    state: PersonState.Ready,
    onOpenLocal: (MediaRef) -> Unit,
    onOpenTitle: (DiscoverTitle) -> Unit,
    onSort: (tv.halko.app.ui.discover.CreditSort) -> Unit,
) {
    val p = state.person
    val colors = MaterialTheme.colorScheme
    val first = remember { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val onServer = state.onServer
    val elsewhere = state.elsewhere
    val upcoming = state.upcoming
    val caption: (DiscoverTitle) -> String? = { t ->
        tv.halko.app.ui.discover.PersonCredits.moneyLabel(state.sort, state.money[t.tmdbId])
            ?.let { "${state.sort.label} $it" }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = TvSafeVertical, bottom = TvSafeVertical),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize().background(colors.background),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp), modifier = Modifier.padding(horizontal = TvSafeHorizontal)) {
                Box(Modifier.size(120.dp).clip(CircleShape).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                    if (p.photo != null) {
                        AsyncImage(model = p.photo, contentDescription = p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Text(p.name.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString(""), style = MaterialTheme.typography.displaySmall)
                    }
                }
                Column(Modifier.widthIn(max = 820.dp)) {
                    p.knownFor?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant) }
                    Spacer(Modifier.height(6.dp))
                    Text(p.name, style = MaterialTheme.typography.displaySmall, color = colors.onBackground)
                    p.biography?.let {
                        Spacer(Modifier.height(12.dp))
                        TvOverview(p.name, it, maxLines = 3)
                    }
                }
            }
        }
        // Work still to come, soonest first: its page has Add to watchlist.
        if (upcoming.isNotEmpty()) item {
            CreditRow("Coming up", upcoming, first, owned = false, caption = { tv.halko.app.ui.discover.PersonCredits.dueLabel(it.released) }, onClick = onOpenTitle)
        }
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = TvSafeHorizontal),
            ) {
                Text("Sort by", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                tv.halko.app.ui.discover.CreditSort.entries.forEach { s ->
                    TvChip(s.label, selected = state.sort == s, onClick = { onSort(s) })
                }
                if (state.moneyLoading) {
                    Spacer(Modifier.width(8.dp))
                    Text("Reading box office…", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
        }
        if (onServer.isNotEmpty()) item {
            CreditRow("On your server", onServer, first.takeIf { upcoming.isEmpty() }, owned = true, caption = caption) { t -> state.local[t.key()]?.let(onOpenLocal) }
        }
        if (elsewhere.isNotEmpty()) item {
            CreditRow("More from ${p.name}", elsewhere, first.takeIf { onServer.isEmpty() && upcoming.isEmpty() }, owned = false, caption = caption, onClick = onOpenTitle)
        }
    }
    val focusMemory = currentFocusMemory()
    LaunchedEffect(p.id) {
        // Coming back to the page: the card the viewer left from takes focus again, and the page keeps its place.
        if (focusMemory.awaitRestore()) return@LaunchedEffect
        runCatching { first.requestFocus() }
        // Focusing the first title must not scroll the person's name off the page.
        listState.scrollToItem(0)
    }
}

@Composable
internal fun CreditRow(
    title: String,
    titles: List<DiscoverTitle>,
    focus: FocusRequester?,
    owned: Boolean,
    caption: (DiscoverTitle) -> String? = { null },
    /** Hold OK on a card: the screen's own menu, when it has one. */
    onHold: ((DiscoverTitle) -> Unit)? = null,
    onClick: (DiscoverTitle) -> Unit,
) {
    Column {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(start = TvSafeHorizontal, bottom = 12.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = TvSafeHorizontal), horizontalArrangement = Arrangement.spacedBy(PosterGap)) {
            items(titles, key = { it.key() }) { t ->
                val m = if (focus != null && t === titles.first()) Modifier.focusRequester(focus) else Modifier
                val line = caption(t)
                val hold = onHold?.let { h -> { h(t) } }
                if (line == null) {
                    TvDiscoverCard(t, owned = owned, onClick = { onClick(t) }, modifier = m, onHold = hold)
                } else {
                    Column(Modifier.width(LocalPosterWidth.current)) {
                        TvDiscoverCard(t, owned = owned, onClick = { onClick(t) }, modifier = m, onHold = hold)
                        Text(line, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

/** The whole watchlist: ready to watch, coming soon (with its date) and out but on none of the servers. */
@Composable
fun TvWatchlistScreen(
    state: tv.halko.app.ui.discover.WatchlistState,
    onOpenLocal: (MediaRef) -> Unit,
    onOpenTitle: (DiscoverTitle) -> Unit,
    /** Takes a title off the watchlist, from its hold-OK menu. */
    onRemove: suspend (DiscoverTitle) -> Unit = {},
) {
    val menu = LocalOffServerMenu.current
    val play = LocalPlayTitle.current
    // Hold OK: Play for a film a server has, Watch on, the title page (the server's copy when there is one) and Remove.
    fun hold(state: tv.halko.app.ui.discover.WatchlistState.Ready): (DiscoverTitle) -> Unit = { t ->
        val local = state.local[t.key()]
        menu?.open(
            t,
            OffServerMenuExtras(
                play = local?.takeIf { t.type == tv.halko.app.core.model.MediaType.MOVIE && play != null }?.let { ref -> { play?.invoke(ref) } },
                details = local?.let { ref -> { onOpenLocal(ref) } },
                remove = { onRemove(t) },
            ),
        )
    }
    when (state) {
        tv.halko.app.ui.discover.WatchlistState.Loading -> TvLoading(TvSkeleton.ROWS)
        tv.halko.app.ui.discover.WatchlistState.Empty -> TvMessage(
            "Watchlist",
            "Nothing on your watchlist yet. Add a film or show from its page, even before it's out.",
        )
        is tv.halko.app.ui.discover.WatchlistState.Ready -> {
            val first = remember { FocusRequester() }
            val firstRow = listOf(state.ready, state.comingSoon, state.elsewhere).first { it.isNotEmpty() }
            LazyColumn(
                contentPadding = PaddingValues(top = TvSafeVertical, bottom = TvSafeVertical),
                verticalArrangement = Arrangement.spacedBy(32.dp),
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            ) {
                item { TvPageTitle("Watchlist", Modifier.padding(start = TvSafeHorizontal)) }
                if (state.ready.isNotEmpty()) item {
                    CreditRow("Ready to watch", state.ready, first.takeIf { firstRow === state.ready }, owned = true, onHold = hold(state)) { t ->
                        state.local[t.key()]?.let(onOpenLocal) ?: onOpenTitle(t)
                    }
                }
                if (state.comingSoon.isNotEmpty()) item {
                    CreditRow(
                        "Coming soon",
                        state.comingSoon,
                        first.takeIf { firstRow === state.comingSoon },
                        owned = false,
                        caption = { tv.halko.app.ui.discover.PersonCredits.dueLabel(it.released) },
                        onHold = hold(state),
                        onClick = onOpenTitle,
                    )
                }
                if (state.elsewhere.isNotEmpty()) item {
                    CreditRow("Out, not on your servers", state.elsewhere, first.takeIf { firstRow === state.elsewhere }, owned = false, onHold = hold(state), onClick = onOpenTitle)
                }
            }
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        }
    }
}
