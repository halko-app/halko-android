// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.data.notices.NoticeRow
import tv.halko.app.data.notices.StoredNotice
import tv.halko.app.data.update.AvailableUpdate
import tv.halko.app.provider.SourceConfig
import tv.halko.app.ui.common.NoticeWords
import tv.halko.app.ui.common.ServerKindLogo
import tv.halko.app.ui.theme.ListItem
import tv.halko.app.ui.theme.listRowSecondary

/**
 * The profile's notifications, from the logo menu: what needs attention (an update waiting), then what arrived since
 * the list was last opened ([openedBefore]), then the rest. OK opens a notification and marks it read; holding OK offers
 * "Mark as read" and "Remove".
 */
@Composable
fun TvNotificationsScreen(
    items: List<NoticeRow>,
    openedBefore: Long,
    update: AvailableUpdate?,
    /** Seerr ended the profile's sign-in: a row at the top asks it to sign in again ([onSeerrSignIn]). */
    seerrEnded: Boolean = false,
    /** The profile's servers by id, for each notification's logo and name. */
    servers: Map<String, SourceConfig>,
    now: Long,
    onOpen: (NoticeRow) -> Unit,
    onInstallUpdate: (AvailableUpdate) -> Unit,
    onMarkRead: (Collection<StoredNotice>) -> Unit,
    onRemove: (NoticeRow) -> Unit,
    onSeerrSignIn: () -> Unit = {},
    /** The last one was removed while the page was open: nothing is left to hold focus, so the page goes back. */
    onEmptied: () -> Unit = {},
) {
    val empty = items.isEmpty() && update == null && !seerrEnded
    var hadAny by remember { mutableStateOf(!empty) }
    LaunchedEffect(empty) {
        if (!empty) hadAny = true else if (hadAny) onEmptied()
    }
    if (empty) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical)) {
            TvPageTitle("Notifications")
            Spacer(Modifier.height(24.dp))
            Text(NoticeWords.EMPTY_TITLE, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(NoticeWords.EMPTY_MESSAGE, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    var menuFor by remember { mutableStateOf<NoticeRow?>(null) }
    val first = remember { FocusRequester() }
    val unread = items.filter { !it.notice.read }
    LazyColumn(
        contentPadding = PaddingValues(start = TvSafeHorizontal, end = TvSafeHorizontal, top = TvSafeVertical, bottom = TvSafeVertical),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                TvPageTitle("Notifications")
                Spacer(Modifier.weight(1f))
                if (unread.isNotEmpty()) {
                    TvActionButton(Icons.Rounded.DoneAll, "Mark all as read", onClick = { onMarkRead(unread.flatMap { it.items }) }, labelAtRest = true)
                }
            }
        }
        if (update != null || seerrEnded) item { TvNoticeHeading("Needs attention") }
        if (seerrEnded) {
            item {
                ListItem(
                    selected = false,
                    onClick = onSeerrSignIn,
                    modifier = Modifier.focusRequester(first),
                    headlineContent = { Text(NoticeWords.SEERR_ENDED, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(NoticeWords.SEERR_ENDED_DETAIL, style = MaterialTheme.typography.bodySmall, color = listRowSecondary(tv.halko.app.ui.theme.LocalListRowFocused.current), maxLines = 1) },
                    leadingContent = {
                        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(22.dp))
                        }
                    },
                )
            }
        }
        if (update != null) {
            item {
                ListItem(
                    selected = false,
                    onClick = { onInstallUpdate(update) },
                    modifier = if (seerrEnded) Modifier else Modifier.focusRequester(first),
                    headlineContent = { Text("Halko ${update.version} is ready to install", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = {
                        Box(Modifier.size(40.dp).background(tv.halko.app.ui.theme.HalkoColors.LogoTile, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = tv.halko.app.ui.theme.HalkoColors.Update, modifier = Modifier.size(22.dp))
                        }
                    },
                )
            }
        }
        NoticeWords.groups(items, openedBefore).forEachIndexed { g, (heading, group) ->
            item(key = "h:$heading") { TvNoticeHeading(heading) }
            items(group, key = { "${it.origin}:${it.notice.id}" }) { n ->
                val focus = if (update == null && !seerrEnded && g == 0 && n === group.first()) Modifier.focusRequester(first) else Modifier
                TvNoticeRow(n, servers[n.origin], now, focus, onClick = { onOpen(n) }, onHold = { menuFor = n })
            }
        }
    }
    // Focus starts on the first row, not on the button.
    LaunchedEffect(Unit) { focusSoon(first) }

    menuFor?.let { n ->
        TvMenuDialog(target = n, heading = NoticeWords.title(n.notice), onDismiss = { menuFor = null }) {
            if (!n.notice.read) {
                ListItem(selected = false, onClick = { onMarkRead(n.items); menuFor = null }, headlineContent = { Text("Mark as read") })
            }
            ListItem(selected = false, onClick = { onRemove(n); menuFor = null }, headlineContent = { Text("Remove") })
        }
    }
}

@Composable
private fun TvNoticeHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp),
    )
}

/** Unread: a small dot and a semibold title. The second line says why, from which server (logo, then name) and when. */
@Composable
private fun TvNoticeRow(n: NoticeRow, server: SourceConfig?, now: Long, modifier: Modifier, onClick: () -> Unit, onHold: () -> Unit) {
    val unread = !n.notice.read
    val focused = tv.halko.app.ui.theme.LocalListRowFocused
    ListItem(
        selected = false,
        onClick = onClick,
        onLongClick = onHold,
        modifier = modifier,
        headlineContent = {
            Text(
                NoticeWords.title(n.notice),
                fontWeight = if (unread) FontWeight.SemiBold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val secondary = listRowSecondary(focused.current)
                val style = MaterialTheme.typography.bodySmall
                val why = NoticeWords.why(n.notice)
                if (why != null) {
                    Text(why, style = style, color = secondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(" · ", style = style, color = secondary)
                }
                if (server != null) {
                    ServerKindLogo(server.factoryKind, size = 14.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(tv.halko.app.ui.sources.shownName(server), style = style, color = secondary, maxLines = 1)
                    Text(" · ", style = style, color = secondary)
                }
                if (server == null && n.origin == tv.halko.app.data.notices.NoticeMerge.SEERR) {
                    Text("Seerr · ", style = style, color = secondary, maxLines = 1)
                }
                Text(NoticeWords.whenText(n.notice.atEpochMs, now), style = style, color = secondary, maxLines = 1)
            }
        },
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                Modifier.size(8.dp).then(
                    if (unread) Modifier.background(MaterialTheme.colorScheme.primary, CircleShape).semantics { contentDescription = "Unread" } else Modifier,
                ),
            )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(width = 36.dp, height = 54.dp).clip(RoundedCornerShape(tv.halko.app.ui.theme.Radius.small)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    n.notice.poster?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
            }
        },
    )
}
