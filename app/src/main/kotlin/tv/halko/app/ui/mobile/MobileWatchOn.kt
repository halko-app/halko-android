// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import tv.halko.app.data.discover.ServiceApps
import tv.halko.app.data.discover.WatchOnOption
import tv.halko.app.ui.about.Notices

/**
 * The viewer's services on a phone title page, after the servers: a chip with an arrow for each one Halko can open
 * (it leaves Halko), muted with "not installed" when the app is missing, and "On …" for information only.
 */
@Composable
internal fun MobileServiceChips(services: List<WatchOnOption>, onService: (WatchOnOption) -> Unit) {
    if (services.isEmpty()) return
    val logos = tv.halko.app.data.settings.LocalPosterOverlays.current.serviceLogos
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(services, key = { it.offer.service.id }) { option ->
            // Logos on: the logo before the name. Off: the service's own colour, a light wash when it is information
            // only; a missing app stays plain, so "not installed" reads first.
            val look = if (logos || !option.installed && !option.infoOnly) null else tv.halko.app.ui.common.serviceLook(option.name)
            val logo = option.offer.service.logo.takeIf { logos }
            AssistChip(
                leadingIcon = logo?.let { url -> { tv.halko.app.ui.common.ServiceLogo(url, 18.dp) } },
                colors = when {
                    look == null -> androidx.compose.material3.AssistChipDefaults.assistChipColors()
                    option.infoOnly -> androidx.compose.material3.AssistChipDefaults.assistChipColors(
                        containerColor = look.container.copy(alpha = 0.3f),
                        disabledContainerColor = look.container.copy(alpha = 0.3f),
                    )
                    else -> androidx.compose.material3.AssistChipDefaults.assistChipColors(
                        containerColor = look.container,
                        labelColor = look.content,
                        trailingIconContentColor = look.content,
                    )
                },
                border = if (look != null && !option.infoOnly) null else androidx.compose.material3.AssistChipDefaults.assistChipBorder(enabled = true),
                onClick = { onService(option) },
                // A service Halko has no app for still has TMDB's where-to-watch page.
                enabled = !option.infoOnly || option.offer.link != null,
                label = {
                    Text(
                        when {
                            option.infoOnly -> "On ${option.name}"
                            option.installed -> option.name
                            else -> "${option.name} · not installed"
                        },
                    )
                },
                trailingIcon = if (option.infoOnly && option.offer.link == null) null else ({ Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp)) }),
            )
        }
    }
    MobileJustWatchLine()
}

@Composable
internal fun MobileJustWatchLine() {
    Text(Notices.JUSTWATCH_SHORT, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * What a tap on a service does on the phone: opens its app, or, when it isn't installed, a sheet with TMDB's
 * where-to-watch page in the browser (it always works) and the app's store page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberMobileServiceAction(): (WatchOnOption) -> Unit {
    val context = LocalContext.current
    var missing by remember { mutableStateOf<WatchOnOption?>(null) }
    missing?.let { option ->
        ModalBottomSheet(onDismissRequest = { missing = null }) {
            Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${option.name} isn't installed", style = MaterialTheme.typography.titleMedium)
                option.offer.link?.let { link ->
                    TextButton(onClick = {
                        missing = null
                        ServiceApps.openPage(context, link)
                    }) { Text("Open where-to-watch page") }
                }
                option.app?.takeIf { ServiceApps.canOpenStore(context, it, tv = false) }?.let { app ->
                    TextButton(onClick = {
                        missing = null
                        ServiceApps.openStore(context, app, tv = false)
                    }) { Text("Get the app") }
                }
                MobileJustWatchLine()
            }
        }
    }
    return remember(context) {
        { option ->
            when {
                option.installed -> tv.halko.app.ui.common.openService(context, option)
                option.canOpen -> missing = option
                else -> option.offer.link?.let { ServiceApps.openPage(context, it) }
            }
        }
    }
}
