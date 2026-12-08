// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.ui.settings.SettingsSection
import tv.halko.app.ui.theme.ListItem

/** Each section's icon on TV. */
internal val SettingsSection.icon: ImageVector
    get() = when (this) {
        SettingsSection.PROFILES -> Icons.Rounded.People
        SettingsSection.COUNTRY -> Icons.Rounded.Flag
        SettingsSection.MEDIA_SOURCES -> Icons.Rounded.Dns
        SettingsSection.PLAYLISTS -> Icons.AutoMirrored.Rounded.PlaylistPlay
        SettingsSection.LIVE_TV -> Icons.Rounded.LiveTv
        SettingsSection.PLAYER -> Icons.Rounded.PlayCircle
        SettingsSection.SYNC -> Icons.Rounded.Sync
        SettingsSection.DISCOVER -> Icons.Rounded.Explore
        SettingsSection.APPEARANCE -> Icons.Rounded.Palette
        SettingsSection.WEB -> Icons.Rounded.Language
        SettingsSection.SETUP -> Icons.Rounded.Checklist
        SettingsSection.ABOUT -> Icons.Rounded.Info
    }

/** Two-pane settings: the sections on the left, with icons; the focused section's summary on the right. */
@Composable
fun TvSettingsScreen(onOpen: (SettingsSection) -> Unit) {
    var focused by rememberSaveable { mutableStateOf(SettingsSection.entries.first()) }

    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
    ) {
        Column(Modifier.width(280.dp).fillMaxHeight()) {
            TvPageTitle("Settings")
            // With the list's own room above its first row, the rows start 8 dp under the title.
            Spacer(Modifier.height(8.dp - TvFocusRoom))
            // 38 dp rows and a small gap between groups, so all twelve sections fit on screen without scrolling.
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(1.dp),
                contentPadding = PaddingValues(top = TvFocusRoom, bottom = 24.dp),
            ) {
                items(SettingsSection.entries) { section ->
                    ListItem(
                        dense = true,
                        selected = section == focused,
                        onClick = {
                            focused = section
                            onOpen(section)
                        },
                        leadingContent = { Icon(section.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        headlineContent = { Text(section.title) },
                        headlineStyle = MaterialTheme.typography.labelLarge,
                        opensBeside = true,
                        modifier = Modifier
                            .padding(top = if (section.startsGroup && section.ordinal > 0) 6.dp else 0.dp)
                            .height(38.dp).rememberFocus("settings:${section.name}").onFocusChanged { if (it.isFocused) focused = section },
                    )
                }
            }
        }
        Spacer(Modifier.width(56.dp))
        Column(Modifier.fillMaxSize().widthIn(max = 520.dp).padding(top = 64.dp)) {
            Icon(focused.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(12.dp))
            Text(focused.title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(6.dp))
            Text(focused.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text("OK to open", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}
