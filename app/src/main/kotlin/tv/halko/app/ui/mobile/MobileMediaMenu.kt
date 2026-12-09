// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.data.MediaActions
import tv.halko.app.ui.common.MediaMenuHandlers
import tv.halko.app.ui.common.MediaMenuModel
import tv.halko.app.ui.common.YOUR_SERVICES
import tv.halko.app.ui.common.menuIcon
import tv.halko.app.ui.common.playFromEntries
import tv.halko.app.ui.common.rememberMediaMenuModel
import tv.halko.app.ui.detail.formatTimestamp
import tv.halko.app.ui.tv.MediaMenuController

/**
 * The phone's title menu: the TV's hold-OK menu as a bottom sheet, opened by press and hold on a poster, an episode
 * row or a Continue watching card, or by a title page's ⋮ button. The same entries in the same order
 * ([tv.halko.app.ui.common.mediaMenuChoices]); "Play from…" turns the sheet into the film's copies, and Back returns.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileMediaMenuHost(
    controller: MediaMenuController,
    actions: MediaActions,
    handlers: MediaMenuHandlers,
    serverName: (SourceId) -> String,
    /** The server's type, whose logo tells apart servers with the same name. */
    serverKind: (SourceId) -> String?,
) {
    val target = controller.target ?: return
    val menu = rememberMediaMenuModel(
        key = target,
        item = target.item,
        continueRow = target.continueRow,
        okResumes = target.okResumes,
        actions = actions,
        handlers = handlers,
        close = { controller.target = null },
    )
    if (!menu.ready) return
    ModalBottomSheet(onDismissRequest = { controller.target = null }) {
        // Back from the copies returns to the entries; otherwise the sheet's own Back closes it.
        BackHandler(enabled = menu.pickingCopy) { menu.back() }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            MenuHeading(menu.item, if (menu.pickingCopy) "Play from" else null)
            if (menu.pickingCopy) CopyList(menu, serverName, serverKind) else EntryList(menu)
            menu.error?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** A small poster, the title and where the viewer is in it. */
@Composable
private fun MenuHeading(item: MediaItem, subheading: String?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = item.artwork.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(40.dp).height(60.dp).clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.showTitle?.takeIf { item.type == MediaType.EPISODE }?.let { "$it · ${item.title}" } ?: item.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            (subheading ?: statusLine(item))?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun EntryList(menu: MediaMenuModel) {
    menu.choices.forEach { choice ->
        ListItem(
            headlineContent = { Text(choice.label) },
            leadingContent = { Icon(menuIcon(choice.action, menu.item.watchState.watched, menu.watchlist, menu.favourite), contentDescription = null) },
            modifier = Modifier.clickable(enabled = !choice.waiting) { menu.choose(choice) },
            colors = if (choice.waiting) {
                androidx.compose.material3.ListItemDefaults.colors(
                    headlineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    leadingIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
            } else {
                androidx.compose.material3.ListItemDefaults.colors()
            },
        )
    }
}

@Composable
private fun CopyList(menu: MediaMenuModel, serverName: (SourceId) -> String, serverKind: (SourceId) -> String?) {
    playFromEntries(menu.copies, serverName).forEach { (copy, name, chips) ->
        androidx.compose.runtime.key(copy.ref) {
            ListItem(
                headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = {
                    val kind = serverKind(copy.ref.source)
                    if (kind != null) tv.halko.app.ui.common.ServerKindLogo(kind, size = 22.dp)
                    else Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                },
                supportingContent = copy.watchState.takeIf { it.positionMs > 0 && !it.watched }
                    ?.let { w -> { Text("Resume from ${formatTimestamp(w.positionMs)}") } },
                trailingContent = chips.takeIf { it.isNotEmpty() }?.let { list ->
                    { Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { list.forEach { tv.halko.app.ui.common.PosterBadgeSamples.Format(it, 11f) } } }
                },
                modifier = Modifier.clickable { menu.playCopy(copy) },
            )
        }
    }
    if (menu.services.isNotEmpty()) {
        // After the servers, under their own heading: these open another app.
        if (menu.copies.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text(
            YOUR_SERVICES,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        menu.services.forEach { option ->
            ListItem(
                headlineContent = { Text(option.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(tv.halko.app.ui.tv.opensApp(option.name)) },
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null) },
                modifier = Modifier.clickable { menu.watchOn(option) },
            )
        }
        Text(
            tv.halko.app.ui.about.Notices.JUSTWATCH_SHORT,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
    }
}

/** "Resume from 12:34", "Watched", or nothing. */
private fun statusLine(item: MediaItem): String? = when {
    item.watchState.watched -> "Watched"
    item.watchState.positionMs > 0 -> "Resume from ${formatTimestamp(item.watchState.positionMs)}"
    else -> null
}

/** What press and hold says it does, for screen readers. */
internal const val MORE_OPTIONS = "More options"

/** Opens the phone's title menu for [item], when the shell provides one. */
@Composable
internal fun menuOpener(item: MediaItem?, continueRow: Boolean = false): (() -> Unit)? {
    val menu = tv.halko.app.ui.tv.LocalMediaMenu.current ?: return null
    return item?.let { { menu.open(it, continueRow = continueRow) } }
}
