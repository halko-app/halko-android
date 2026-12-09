// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.halko.app.data.notices.NoticeRow
import tv.halko.app.data.notices.StoredNotice
import tv.halko.app.data.update.AvailableUpdate
import tv.halko.app.provider.SourceConfig
import tv.halko.app.ui.common.NoticeWords
import tv.halko.app.ui.common.ServerKindLogo

/**
 * The profile's notifications on a phone, from Settings' first row: an update waiting, then what arrived since the list
 * was last opened ([openedBefore]), then the rest. A tap opens one and marks it read; press and hold offers "Mark as
 * read" and "Remove".
 */
@Composable
fun MobileNotificationsScreen(
    items: List<NoticeRow>,
    openedBefore: Long,
    update: AvailableUpdate?,
    /** Seerr ended the profile's sign-in: a row at the top asks it to sign in again ([onSeerrSignIn]). */
    seerrEnded: Boolean = false,
    servers: Map<String, SourceConfig>,
    now: Long,
    onBack: () -> Unit,
    onOpen: (NoticeRow) -> Unit,
    onInstallUpdate: (AvailableUpdate) -> Unit,
    onMarkRead: (Collection<StoredNotice>) -> Unit,
    onRemove: (NoticeRow) -> Unit,
    onSeerrSignIn: () -> Unit = {},
) {
    val unread = items.filter { !it.notice.read }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                Text("Notifications", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (unread.isNotEmpty()) TextButton(onClick = { onMarkRead(unread.flatMap { it.items }) }) { Text("Mark all as read") }
            }
        }
        if (items.isEmpty() && update == null && !seerrEnded) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(NoticeWords.EMPTY_TITLE, style = MaterialTheme.typography.titleMedium)
                    Text(NoticeWords.EMPTY_MESSAGE, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (update != null || seerrEnded) item { Heading("Needs attention") }
        if (seerrEnded) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
                        .combinedClickable(onClick = onSeerrSignIn)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(NoticeWords.SEERR_ENDED, style = MaterialTheme.typography.bodyLarge)
                        Text(NoticeWords.SEERR_ENDED_DETAIL, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider()
            }
        }
        if (update != null) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
                        .combinedClickable(onClick = { onInstallUpdate(update) })
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Box(Modifier.size(40.dp).background(tv.halko.app.ui.theme.HalkoColors.LogoTile, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = tv.halko.app.ui.theme.HalkoColors.Update, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Text("Halko ${update.version} is ready to install", style = MaterialTheme.typography.bodyLarge)
                }
                HorizontalDivider()
            }
        }
        NoticeWords.groups(items, openedBefore).forEach { (heading, group) ->
            item(key = "h:$heading") { Heading(heading) }
            items(group, key = { "${it.origin}:${it.notice.id}" }) { n ->
                NoticeLine(n, servers[n.origin], now, onOpen = { onOpen(n) }, onMarkRead = { onMarkRead(n.items) }, onRemove = { onRemove(n) })
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoticeLine(n: NoticeRow, server: SourceConfig?, now: Long, onOpen: () -> Unit, onMarkRead: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val unread = !n.notice.read
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = "More options")
                .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Box(
                Modifier.size(8.dp).then(
                    if (unread) Modifier.background(MaterialTheme.colorScheme.primary, CircleShape).semantics { contentDescription = "Unread" } else Modifier,
                ),
            )
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(width = 40.dp, height = 60.dp).clip(RoundedCornerShape(tv.halko.app.ui.theme.Radius.small)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                n.notice.poster?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    NoticeWords.title(n.notice),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (unread) FontWeight.SemiBold else null,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val secondary = MaterialTheme.colorScheme.onSurfaceVariant
                val style = MaterialTheme.typography.bodySmall
                NoticeWords.why(n.notice)?.let { Text(it, style = style, color = secondary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (server != null) {
                        ServerKindLogo(server.factoryKind, size = 14.dp)
                        Spacer(Modifier.width(4.dp))
                        Text(tv.halko.app.ui.sources.shownName(server) + " · ", style = style, color = secondary, maxLines = 1)
                    }
                    if (server == null && n.origin == tv.halko.app.data.notices.NoticeMerge.SEERR) {
                        Text("Seerr · ", style = style, color = secondary, maxLines = 1)
                    }
                    Text(NoticeWords.whenText(n.notice.atEpochMs, now), style = style, color = secondary, maxLines = 1)
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (unread) DropdownMenuItem(text = { Text("Mark as read") }, onClick = { menu = false; onMarkRead() })
            DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onRemove() })
        }
    }
}
