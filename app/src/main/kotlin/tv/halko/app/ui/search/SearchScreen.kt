// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.search

import tv.halko.app.ui.common.TitleName
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.MediaRef
import tv.halko.app.discover.DiscoverTitle
import tv.halko.app.ui.tv.rememberFocus

/**
 * Search everything (TV and phone). On Google TV the on-screen keyboard's microphone
 * gives voice input in the same field.
 */
@Composable
fun SearchScreen(
    results: SearchResults,
    isTelevision: Boolean,
    onQuery: (String) -> Unit,
    onOpenItem: (MediaRef) -> Unit,
    onPlayChannel: (Channel) -> Unit,
    onOpenDiscover: (DiscoverTitle) -> Unit,
) {
    var text by rememberSaveable(results.presetId) { mutableStateOf(results.query) }
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val pad = if (isTelevision) tv.halko.app.ui.tv.TvSafeHorizontal else 16.dp
    val poster = if (isTelevision) 140.dp else 104.dp

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = if (isTelevision) tv.halko.app.ui.tv.TvSafeVertical else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTelevision) 16.dp else 20.dp),
    ) {
        item {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    onQuery(it)
                },
                placeholder = { Text(if (isTelevision) "Movies, shows, channels, programmes…" else "Titles, channels, programmes", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                // On the phone, one tap empties the field; the TV's remote has no use for it.
                trailingIcon = if (!isTelevision && text.isNotEmpty()) {
                    {
                        androidx.compose.material3.IconButton(onClick = { text = ""; onQuery("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear")
                        }
                    }
                } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    if (isTelevision) focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                }),
                // The text field keeps D-pad Down for its cursor; on TV it moves on to the results instead.
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = pad)
                    .focusRequester(field)
                    .onPreviewKeyEvent { e ->
                        if (isTelevision && e.key == androidx.compose.ui.input.key.Key.DirectionDown &&
                            e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
                        ) {
                            keyboard?.hide()
                            focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                        } else {
                            false
                        }
                    },
            )
        }
        when {
            text.isBlank() -> item {
                Text(
                    "Search your servers, live channels, the guide and titles you don't have yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = pad),
                )
            }
            results.searching && results.isEmpty -> item { Text("Searching…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = pad)) }
            results.query.length >= 2 && !results.searching && results.isEmpty ->
                item { Text("Nothing found for \"${results.query}\".", modifier = Modifier.padding(horizontal = pad)) }
        }
        if (results.library.isNotEmpty()) {
            item {
                Section("On your servers", pad) {
                    items(results.library, key = { "${it.ref.source.value}/${it.ref.itemId}" }) { item ->
                        if (isTelevision) {
                            tv.halko.app.ui.tv.TvPosterCard(item = item, onClick = { onOpenItem(item.ref) })
                        } else {
                            PosterCard(item.artwork.poster, tv.halko.app.core.model.titleWithoutYear(item.showTitle ?: item.title, item.year), item.year?.toString(), poster, "lib:${item.ref.source.value}/${item.ref.itemId}", item.contentRating, item) { onOpenItem(item.ref) }
                        }
                    }
                }
            }
        }
        if (results.channels.isNotEmpty()) {
            item {
                Section("Channels", pad) {
                    items(results.channels, key = { "${it.playlist.value}/${it.id}" }) { channel ->
                        WideCard(channel.logo, channel.name, channel.number?.toString(), "ch:${channel.playlist.value}/${channel.id}") { onPlayChannel(channel) }
                    }
                }
            }
        }
        if (results.programmes.isNotEmpty()) {
            item {
                val now = System.currentTimeMillis()
                Section("In the guide", pad) {
                    items(results.programmes, key = ::guideRowKey) { (channel, programme) ->
                        val whenText = if (programme.isLiveAt(now)) "On now" else tv.halko.app.ui.common.DateWords.dayAndTime(programme.startEpochMs)
                        val line = listOf(whenText, channel.name).filter { it.isNotBlank() }.joinToString(" · ")
                        WideCard(channel.logo, programme.title, line, "epg:${channel.playlist.value}/${channel.id}/${programme.startEpochMs}") { onPlayChannel(channel) }
                    }
                }
            }
        }
        if (results.discover.isNotEmpty()) {
            item {
                Section("Everywhere else", pad) {
                    items(results.discover, key = { "${it.type}:${it.tmdbId}" }) { title ->
                        if (isTelevision) {
                            // The same poster cards as Discover, at the library's poster width.
                            tv.halko.app.ui.tv.TvDiscoverCard(title, owned = false, onClick = { onOpenDiscover(title) })
                        } else {
                            PosterCard(title.poster, title.title, title.year?.toString(), poster, "tmdb:${title.type}:${title.tmdbId}") { onOpenDiscover(title) }
                        }
                    }
                }
            }
        }
    }
    // Start in the field only for a new search; coming back from a result returns to that result instead.
    LaunchedEffect(Unit) { if (text.isBlank()) runCatching { field.requestFocus() } }
}

@Composable
private fun Section(title: String, pad: Dp, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = pad, bottom = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

/** A card that shows a clear outline when focused with a remote. */
@Composable
private fun FocusCard(width: Dp, focusKey: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Card(
        onClick = onClick,
        interactionSource = interaction,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .rememberFocus(focusKey)
            .width(width)
            .then(
                if (focused) {
                    Modifier.border(tv.halko.app.ui.theme.FocusStyle.ring, tv.halko.app.ui.theme.HalkoColors.Focus, RoundedCornerShape(12.dp))
                } else {
                    Modifier
                },
            ),
    ) { content() }
}

@Composable
private fun PosterCard(image: String?, title: String, subtitle: String?, width: Dp, focusKey: String, contentRating: String? = null, item: tv.halko.app.core.model.MediaItem? = null, onClick: () -> Unit) {
    FocusCard(width, focusKey, onClick) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(MaterialTheme.colorScheme.surfaceVariant)) {
                AsyncImage(model = image, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.padding(8.dp)) {
                if (item != null) {
                    TitleName(title, item, MaterialTheme.typography.bodySmall, androidx.compose.material3.LocalContentColor.current, minLines = 2, maxLines = 2)
                } else {
                    Text(title, style = MaterialTheme.typography.bodySmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(2.dp))
                tv.halko.app.ui.tv.PosterDetailLine(subtitle, contentRating, MaterialTheme.typography.labelSmall, MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun WideCard(logo: String?, title: String, subtitle: String?, focusKey: String, onClick: () -> Unit) {
    FocusCard(236.dp, focusKey, onClick) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 56.dp, height = 34.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))) {
                AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(4.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
            }
        }
    }
}
