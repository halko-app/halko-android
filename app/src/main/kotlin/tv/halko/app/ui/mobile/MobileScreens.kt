// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import tv.halko.app.ui.common.LogoBadges
import tv.halko.app.ui.common.LogoMarks
import androidx.compose.foundation.layout.requiredSize
import tv.halko.app.ui.common.TitleName
import tv.halko.app.ui.common.PosterOverlayLayer
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import tv.halko.app.ui.common.cardLabel
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.ui.home.HomeUiState
import androidx.compose.material.icons.rounded.MoreVert
import tv.halko.app.ui.home.HomeSection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import tv.halko.app.ui.home.rowContext
import tv.halko.app.data.HomeRow
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import tv.halko.app.ui.settings.SettingsSection

@Composable
fun MobileHomeScreen(
    state: HomeUiState,
    onOpenItem: (MediaRef) -> Unit,
    onAddSource: () -> Unit,
    onSearch: () -> Unit = {},
    onPlay: (MediaRef) -> Unit = onOpenItem,
    onOpenChannel: (tv.halko.app.core.model.Channel) -> Unit = {},
    onOpenGroup: (tv.halko.app.core.model.MediaGroup) -> Unit = {},
    onRowAction: (tv.halko.app.ui.home.HomeRowContext, tv.halko.app.ui.home.RowAction) -> Unit = { _, _ -> },
    /** A row's end card: Discover or the whole watchlist. */
    onOpenEnd: (tv.halko.app.data.HomeRow.End) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** Press and hold on the logo: "Who's watching". Null with one profile. */
    onSwitchProfile: (() -> Unit)? = null,
    /** The active profile, whose icon sits on the logo when there are several profiles. */
    profile: tv.halko.app.core.model.Profile? = null,
    updatePending: Boolean = false,
    /** Unread notifications that came since the list was last opened: they mark the logo too. */
    newNotices: Int = 0,
    /** Seerr ended the profile's sign-in: it marks the logo too. */
    seerrEnded: Boolean = false,
    /** "Den runs out in 5 days": it marks the logo too, and Settings says it. */
    playlistEnding: String? = null,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            HalkoMark(onOpenSettings, onSwitchProfile, profile, updatePending, newNotices, seerrEnded, playlistEnding)
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            androidx.compose.material3.IconButton(onClick = onSearch) {
                Icon(androidx.compose.material.icons.Icons.Rounded.Search, contentDescription = "Search")
            }
        }
        MobileHomeBody(state, onOpenItem, onAddSource, onPlay, onOpenChannel, onOpenGroup, onRowAction, onOpenEnd)
    }
}

/**
 * The app's icon at the top of Home, and the way into Settings: a tap opens Settings, press and hold switches profile
 * ([onSwitchProfile], with two or more profiles). It carries the active profile's icon (bottom right) and, when anything
 * is waiting (new notifications, an update), one bell (top right, [tv.halko.app.ui.common.LogoBadges]); Settings says what.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HalkoMark(onOpenSettings: () -> Unit, onSwitchProfile: (() -> Unit)?, profile: tv.halko.app.core.model.Profile?, updatePending: Boolean, newNotices: Int, seerrEnded: Boolean, playlistEnding: String?) {
    val label = when {
        updatePending -> "Settings, update available"
        seerrEnded -> "Settings, " + tv.halko.app.ui.common.NoticeWords.railLine(false, 0, seerrEnded = true)
        playlistEnding != null -> "Settings, $playlistEnding"
        newNotices > 0 -> "Settings, " + tv.halko.app.ui.common.NoticeWords.railLine(false, newNotices)
        else -> "Settings"
    }
    Box(
        Modifier
            .size(48.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium))
            .combinedClickable(
                onClickLabel = "Open settings",
                onLongClickLabel = if (onSwitchProfile != null) "Switch profile" else null,
                onLongClick = onSwitchProfile,
                onClick = onOpenSettings,
            )
            .settingsMarkSemantics(label, onSwitchProfile),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(tv.halko.app.ui.theme.Radius.medium))
                .background(tv.halko.app.ui.theme.HalkoColors.LogoGround),
            contentAlignment = Alignment.Center,
        ) {
            // The drawable is the adaptive-icon layer, with a wide margin round the mark: drawn larger and cropped.
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(tv.halko.app.R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(55.dp),
            )
        }
        profile?.let {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .background(MaterialTheme.colorScheme.surface, androidx.compose.foundation.shape.CircleShape)
                    .padding(1.5.dp),
            ) { tv.halko.app.ui.profiles.ProfileAvatar(it, 18.dp) }
        }
        // In the 48 dp box's corner, so it stands 4 dp out from the 40 dp tile's.
        LogoBadges(LogoMarks(attention = playlistEnding != null, notices = newNotices > 0 || seerrEnded, update = updatePending), size = 16.dp, outset = 0.dp)
    }
}

/** The logo reads as one button, "Settings", with switching profile offered as a named action. */
private fun Modifier.settingsMarkSemantics(label: String, onSwitchProfile: (() -> Unit)?): Modifier =
    this.then(
        Modifier.semantics(mergeDescendants = true) {
            contentDescription = label
            role = androidx.compose.ui.semantics.Role.Button
            if (onSwitchProfile != null) {
                customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction("Switch profile") { onSwitchProfile(); true })
            }
        },
    )

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MobileHomeBody(
    state: HomeUiState,
    onOpenItem: (MediaRef) -> Unit,
    onAddSource: () -> Unit,
    onPlay: (MediaRef) -> Unit,
    onOpenChannel: (tv.halko.app.core.model.Channel) -> Unit,
    onOpenGroup: (tv.halko.app.core.model.MediaGroup) -> Unit,
    onRowAction: (tv.halko.app.ui.home.HomeRowContext, tv.halko.app.ui.home.RowAction) -> Unit,
    onOpenEnd: (tv.halko.app.data.HomeRow.End) -> Unit,
) {
    // The featured titles come after the rows. Their place is held until then: a list keeps the row at its top where it
    // is, so titles added above it would stay out of sight. Not for good, though: they may never come.
    val featuredPending = (state as? HomeUiState.Content)?.featuredPending == true
    var holdFeatured by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(featuredPending) {
        if (featuredPending) {
            kotlinx.coroutines.delay(FEATURED_PLACE_MS)
            holdFeatured = false
        }
    }
    var menuRow by remember { mutableStateOf<tv.halko.app.ui.home.HomeRowContext?>(null) }
    menuRow?.let { row ->
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { menuRow = null }) {
            Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            row.actions.forEach { action ->
                androidx.compose.material3.ListItem(
                    headlineContent = { Text(row.label(action)) },
                    leadingContent = { Icon(tv.halko.app.ui.tv.rowActionIcon(action), contentDescription = null) },
                    modifier = Modifier.clickable {
                        menuRow = null
                        onRowAction(row, action)
                    },
                )
            }
            androidx.compose.foundation.layout.Spacer(Modifier.height(24.dp))
        }
    }
    when (state) {
        HomeUiState.Loading -> Box(Modifier.fillMaxSize())
        HomeUiState.NoSources -> MobileWelcome(onAddSource)
        is HomeUiState.Content -> if (state.isEmpty) {
            MobilePlaceholderScreen(
                "Nothing here yet",
                if (state.failedSourceCount > 0) "Some servers couldn't be reached. Check they're online."
                else "Start watching something and it will appear here.",
            )
        } else LazyColumn(
            contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp + tv.halko.app.ui.common.LocalBottomBarInset.current),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (state.featured.isNotEmpty() || (featuredPending && holdFeatured)) item(key = "featured") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.featured.isEmpty()) item {
                        Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillParentMaxWidth(0.88f).aspectRatio(16f / 9f)) {}
                    }
                    items(state.featured, key = { "${it.ref.source.value}/${it.ref.itemId}" }) { item ->
                        MobileFeaturedCard(item, onClick = { onOpenItem(item.ref) }, modifier = Modifier.fillParentMaxWidth(0.88f))
                    }
                }
            }
            items(state.sections, key = { it.key }) { section ->
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        val name = when (section) {
                            is HomeSection.Media -> section.row.title
                            is HomeSection.OnNow -> "On now"
                        }
                        Text(
                            name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        // 48 dp to touch, and the only way in that doesn't depend on knowing to press and hold.
                        androidx.compose.material3.IconButton(onClick = { menuRow = section.rowContext() }) {
                            Icon(androidx.compose.material.icons.Icons.Rounded.MoreVert, contentDescription = "Options for $name")
                        }
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (section is HomeSection.Media) {
                            items(section.row.groups, key = { "${it.ref.source.value}/${it.kind}/${it.ref.itemId}" }) { group ->
                                MobileGroupCard(group, Modifier.width(112.dp)) { onOpenGroup(group) }
                            }
                        }
                        when (section) {
                            is HomeSection.OnNow -> items(section.cards, key = { "${it.channel.playlist.value}/${it.channel.id}" }) { card ->
                                MobileWideCard(
                                    image = card.programme?.icon ?: card.channel.logo,
                                    fit = card.programme?.icon == null,
                                    title = card.channel.name,
                                    subtitle = card.programme?.title ?: "No guide information",
                                    progress = card.programme?.let { p ->
                                        ((System.currentTimeMillis() - p.startEpochMs).toFloat() / (p.endEpochMs - p.startEpochMs).coerceAtLeast(1)).coerceIn(0f, 1f)
                                    },
                                    onClick = { onOpenChannel(card.channel) },
                                )
                            }
                            is HomeSection.Media -> items(section.row.items, key = { "${it.ref.source.value}/${it.ref.itemId}" }) { item ->
                                if (section.row.kind == HomeRow.Kind.CONTINUE_WATCHING) {
                                    MobileWideCard(
                                        image = tv.halko.app.data.settings.Spoilers.picture(item, tv.halko.app.data.settings.LocalPosterOverlays.current.hideSpoilers) ?: item.artwork.poster,
                                        fit = false,
                                        title = item.showTitle ?: item.title,
                                        subtitle = tv.halko.app.ui.tv.continueSubtitle(item),
                                        progress = item.watchState.progress,
                                        // The play mark resumes; a tap anywhere else opens the title page, with Resume first;
                                        // press and hold opens the title menu, with taking it off the row.
                                        onClick = { onOpenItem(item.ref) },
                                        onLongClick = menuOpener(item, continueRow = true) ?: { onPlay(item.ref) },
                                        item = item,
                                        onPlay = { onPlay(item.ref) },
                                    )
                                } else {
                                    MobilePosterCard(item, onClick = { onOpenItem(item.ref) }, caption = section.row.captions[item.ref])
                                }
                            }
                        }
                        if (section is HomeSection.Media) section.row.end?.let { end ->
                            item(key = "end-" + end.name) { MobileRowEndCard(end) { onOpenEnd(end) } }
                        }
                    }
                }
            }
        }
    }
}

/** A poster-sized card at a row's end: Discover, or the whole watchlist. */
@Composable
private fun MobileRowEndCard(end: tv.halko.app.data.HomeRow.End, onClick: () -> Unit) {
    Card(onClick = onClick, shape = RoundedCornerShape(8.dp), modifier = Modifier.width(96.dp).aspectRatio(2f / 3f)) {
        Column(
            Modifier.fillMaxSize().padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(tv.halko.app.ui.tv.rowEndIcon(end), contentDescription = null, modifier = Modifier.size(32.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
            tv.halko.app.ui.common.FittedLabel(end.label, MaterialTheme.typography.bodyMedium, androidx.compose.material3.LocalContentColor.current)
        }
    }
}

/** How long the phone's Home keeps an empty place for featured titles still being chosen. */
private const val FEATURED_PLACE_MS = 10_000L

@Composable
private fun MobileFeaturedCard(item: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(onClick = onClick, shape = RoundedCornerShape(12.dp), modifier = modifier.aspectRatio(16f / 9f)) {
        Box(Modifier.fillMaxSize()) {
            AsyncImage(model = item.artwork.backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(0.45f to androidx.compose.ui.graphics.Color.Transparent, 1f to androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.85f)),
                ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                if (item.artwork.logo != null) {
                    AsyncImage(
                        model = item.artwork.logo,
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart,
                        modifier = Modifier.height(48.dp).fillMaxWidth(0.6f),
                    )
                } else {
                    Text(item.title, style = MaterialTheme.typography.titleLarge, color = androidx.compose.ui.graphics.Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                listOfNotNull(item.year?.toString(), item.genres.firstOrNull()).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f))
                }
            }
        }
    }
}

/** A 16:9 card with a progress bar: Continue watching and On now. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MobileWideCard(
    image: String?,
    fit: Boolean,
    title: String,
    subtitle: String,
    progress: Float?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    /** The title behind the card, so its name takes its score's colour. */
    item: MediaItem? = null,
    /** A play mark over the picture that resumes [item]; the rest of the card still does [onClick]. */
    onPlay: (() -> Unit)? = null,
) {
    Column(Modifier.width(200.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            AsyncImage(
                model = image,
                contentDescription = null,
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize().padding(if (fit) 20.dp else 0.dp),
            )
            progress?.takeIf { it > 0f }?.let {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(it).height(3.dp).background(tv.halko.app.ui.theme.HalkoColors.Primary))
            }
            onPlay?.let { play -> ResumeMark(onClick = play, onLongClick = onLongClick, label = "Resume $title", modifier = Modifier.align(Alignment.Center)) }
        }
        Spacer(Modifier.height(6.dp))
        if (item != null) tv.halko.app.ui.common.TitleName(title, item, MaterialTheme.typography.bodySmall, MaterialTheme.colorScheme.onBackground)
        else Text(title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A quiet, see-through play mark over a card's picture: a 40 dp circle inside a 48 dp touch target. It lets the
 * picture show through and sits on the picture only, never over the title under it.
 *
 * Press and hold does what it does on the rest of the card (the title menu), never resume: a hold that lands on the
 * mark must not start playing.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ResumeMark(onClick: () -> Unit, label: String, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null) {
    Box(
        modifier
            .size(48.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .combinedClickable(
                role = androidx.compose.ui.semantics.Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClick?.let { MORE_OPTIONS },
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        tv.halko.app.ui.theme.PlayMark()
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun MobilePosterCard(item: MediaItem, onClick: () -> Unit, caption: String? = null) {
    val label = item.cardLabel(tv.halko.app.ui.common.LocalCountry.current)
    val openMenu = menuOpener(item)
    Column(Modifier.width(96.dp)) {
        Card(
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .combinedClickable(onClick = onClick, onLongClick = openMenu, onLongClickLabel = openMenu?.let { MORE_OPTIONS })
                .semantics { contentDescription = label },
        ) {
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = item.artwork.poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                PosterOverlayLayer(item, compact = true)
            }
        }
        Spacer(Modifier.height(6.dp))
        // Two lines, so a long name isn't cut after a word; one above a caption. Kept for short names, so a row stays one height.
        val lines = if (caption == null) 2 else 1
        TitleName(item.showTitle ?: item.title, item, MaterialTheme.typography.bodySmall, MaterialTheme.colorScheme.onBackground, minLines = lines, maxLines = lines)
        caption?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MobileWelcome(onAddSource: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Welcome to Halko", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Add a Plex, Silo, Jellyfin or Emby server, or an IPTV playlist, to get started.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAddSource) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Set up Halko")
        }
        Spacer(Modifier.height(16.dp))
        Text(
            tv.halko.app.ui.about.Notices.ADD_SOURCE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun MobileSettingsScreen(
    onOpen: (SettingsSection) -> Unit,
    updatePending: Boolean = false,
    onBack: (() -> Unit)? = null,
    /** Notifications, the first row, saying how many are new; null (when there are none) leaves the row out. */
    onNotifications: (() -> Unit)? = null,
    newNotices: Int = 0,
    /** Seerr ended the profile's sign-in: the Notifications row says so. */
    seerrEnded: Boolean = false,
    /** "Den runs out in 5 days": a row of its own under Notifications, opening the playlists. */
    playlistEnding: String? = null,
) {
    // Opened from the logo on Home, as a page of its own: the bar hides and a back arrow leads back.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp)) {
                if (onBack != null) {
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                } else {
                    Spacer(Modifier.width(12.dp))
                }
                Text("Settings", style = MaterialTheme.typography.headlineSmall)
            }
        }
        if (onNotifications != null) {
            item {
                ListItem(
                    headlineContent = { Text("Notifications") },
                    supportingContent = { Text("Requests, new episodes and updates") },
                    trailingContent = (if (seerrEnded) "Sign in needed" else tv.halko.app.ui.common.NoticeWords.newCount(newNotices))?.let { count ->
                        { Text(count, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                    },
                    modifier = Modifier.clickable(onClick = onNotifications),
                )
                HorizontalDivider()
            }
        }
        if (playlistEnding != null) {
            item {
                ListItem(
                    headlineContent = { Text(playlistEnding) },
                    supportingContent = { Text(tv.halko.app.ui.common.NoticeWords.PLAYLIST_ENDING_DETAIL) },
                    modifier = Modifier.clickable { onOpen(SettingsSection.PLAYLISTS) },
                )
                HorizontalDivider()
            }
        }
        items(SettingsSection.entries) { section ->
            if (section.startsGroup) {
                Text(
                    section.group.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = if (section.ordinal == 0) 4.dp else 20.dp, bottom = 4.dp),
                )
            }
            val update = updatePending && section == SettingsSection.ABOUT
            ListItem(
                headlineContent = { Text(section.title) },
                supportingContent = { Text(if (update) "An update is ready to install" else section.summary) },
                trailingContent = if (update) {
                    {
                        Icon(
                            Icons.Rounded.SystemUpdate,
                            contentDescription = "Update available",
                            tint = tv.halko.app.ui.theme.HalkoColors.Update,
                        )
                    }
                } else {
                    null
                },
                modifier = Modifier.clickable { onOpen(section) },
            )
            HorizontalDivider()
        }
    }
}

@Composable
fun MobilePlaceholderScreen(title: String, message: String) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
