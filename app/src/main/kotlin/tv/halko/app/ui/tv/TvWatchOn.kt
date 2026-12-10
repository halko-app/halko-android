// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.discover.ServiceApps
import tv.halko.app.data.discover.WatchOnOption
import tv.halko.app.ui.about.Notices
import tv.halko.app.ui.detail.ServerCopy
import tv.halko.app.ui.theme.HalkoColors
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvOutlinedButton
import tv.halko.app.ui.theme.TvSurface

/**
 * "Available on": the servers first (logo and name, as always), a thin divider, then the viewer's streaming services.
 * A service Halko can open is a button with an arrow (it leaves Halko); one whose app is missing is muted and says
 * so; one Halko can't open here is information only ("On <service>"). The JustWatch credit goes under the services.
 */
@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
internal fun TvAvailableOn(
    servers: List<ServerCopy>,
    onOpenItem: (MediaRef) -> Unit,
    services: List<WatchOnOption> = emptyList(),
    onService: (WatchOnOption) -> Unit = {},
) {
    if (servers.isEmpty() && services.isEmpty()) return
    Column {
        // Wraps onto a second line rather than running past the edge, so every chip shows whole.
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Available on", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            servers.forEach { server ->
                TvChip(server.serverName, selected = server.current, onClick = {
                    if (!server.current) {
                        // Picking a server here is a choice: its episodes play from it (series notes).
                        tv.halko.app.data.series.ChosenServer.mark(server.ref)
                        onOpenItem(server.ref)
                    }
                }, serverKind = server.kind)
            }
            if (services.isNotEmpty()) {
                if (servers.isNotEmpty()) {
                    Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
                }
                services.forEach { TvServiceChip(it, onClick = { onService(it) }) }
            }
        }
        if (services.isNotEmpty()) TvJustWatchLine(Modifier.padding(top = 6.dp))
    }
}

/** The short JustWatch credit, wherever offers show. */
@Composable
internal fun TvJustWatchLine(modifier: Modifier = Modifier) {
    Text(Notices.JUSTWATCH_SHORT, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/**
 * One service in "Available on" (see [TvAvailableOn]). With service logos on, its logo comes before the name; with them
 * off, a service Halko can open takes its own colour, and one that is information only a light wash of it, so it never
 * looks pressable. A missing app stays muted either way, so "not installed" reads first.
 */
@Composable
internal fun TvServiceChip(option: WatchOnOption, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val logos = tv.halko.app.data.settings.LocalPosterOverlays.current.serviceLogos
    val look = if (logos) null else tv.halko.app.ui.common.serviceLook(option.name)
    val logo = option.offer.service.logo.takeIf { logos }
    if (option.infoOnly) {
        Row(
            modifier
                .height(ChipHeight)
                .background(look?.container?.copy(alpha = 0.3f) ?: MaterialTheme.colorScheme.onBackground.copy(alpha = 0.05f), RoundedCornerShape(50))
                .padding(start = if (logo != null) 6.dp else 14.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (logo != null) {
                tv.halko.app.ui.common.ServiceLogo(logo, ChipLogo)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                "On ${option.name}",
                style = MaterialTheme.typography.labelLarge,
                color = if (look != null) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        return
    }
    val muted = !option.installed
    val brand = look?.takeIf { !muted }
    TvSurface(
        onClick = onClick,
        modifier = modifier.height(ChipHeight),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = brand?.container ?: MaterialTheme.colorScheme.onBackground.copy(alpha = if (muted) 0.04f else 0.08f),
            contentColor = brand?.content ?: MaterialTheme.colorScheme.onBackground.copy(alpha = if (muted) 0.55f else 1f),
            focusedContainerColor = HalkoColors.Focus,
            focusedContentColor = HalkoColors.OnFocus,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(ChipHeight).padding(start = if (logo != null) 6.dp else 14.dp, end = 14.dp),
        ) {
            if (logo != null) {
                tv.halko.app.ui.common.ServiceLogo(logo, ChipLogo, Modifier.alpha(if (muted) 0.55f else 1f))
                Spacer(Modifier.width(8.dp))
            }
            Text(if (muted) "${option.name} · not installed" else option.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

/** A service's logo on a chip: a little smaller than the chip, with even space above and below. */
private val ChipLogo = 22.dp

private val ChipHeight = 32.dp

/**
 * What OK on a service does on the TV: opens its app, or, when the app isn't installed, a small dialog saying so.
 * [playFrom] names a server that has the title (the dialog then offers to play it there with [onPlayServer]).
 */
@Composable
internal fun rememberTvServiceAction(playFrom: String? = null, onPlayServer: (() -> Unit)? = null): (WatchOnOption) -> Unit {
    val context = LocalContext.current
    var missing by remember { mutableStateOf<WatchOnOption?>(null) }
    missing?.let { option ->
        TvNotInstalledDialog(
            option = option,
            playFrom = playFrom?.takeIf { onPlayServer != null },
            onPlayServer = { missing = null; onPlayServer?.invoke() },
            onDismiss = { missing = null },
        )
    }
    return remember(context) {
        { option ->
            if (option.installed) tv.halko.app.ui.common.openService(context, option) else if (option.canOpen) missing = option
        }
    }
}

/**
 * "<Service> isn't installed on this TV": Close first and focused, then "Open Google Play" when a store is there to
 * open, and "Play from <server>" when a server has the title. Back closes it.
 */
@Composable
private fun TvNotInstalledDialog(option: WatchOnOption, playFrom: String?, onPlayServer: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = option.app
    val store = remember(option) { app != null && ServiceApps.canOpenStore(context, app, tv = true) }
    val close = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.widthIn(min = 320.dp, max = 480.dp),
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${option.name} isn't installed on this TV", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(onClick = onDismiss, modifier = Modifier.focusRequester(close)) { Text("Close") }
                    if (store && app != null) {
                        TvOutlinedButton(onClick = {
                            onDismiss()
                            ServiceApps.openStore(context, app, tv = true)
                        }) { Text("Open Google Play") }
                    }
                    playFrom?.let { TvOutlinedButton(onClick = onPlayServer) { Text("Play from $it") } }
                }
                Spacer(Modifier.height(14.dp))
                TvJustWatchLine()
            }
        }
        LaunchedEffect(Unit) { focusSoon(close) }
    }
}

/**
 * Opens the hold-OK menu of a title no server has (Discover and Services posters). Provided by the TV shell; only
 * [enabled] once the viewer has chosen their services, since "Watch on" is all it adds to the title page.
 */
@androidx.compose.runtime.Stable
class OffServerMenuController {
    internal var target by mutableStateOf<tv.halko.app.discover.DiscoverTitle?>(null)
    internal var extras by mutableStateOf<OffServerMenuExtras?>(null)
    var enabled by mutableStateOf(false)
        internal set

    /** [extras]: the watchlist page's own entries (Play, its own title page, Remove from watchlist). */
    fun open(title: tv.halko.app.discover.DiscoverTitle, extras: OffServerMenuExtras? = null) {
        this.extras = extras
        target = title
    }
}

/**
 * What the watchlist page adds to a title's menu: [play] for a film a server has, [details] when its page is the
 * server's copy, and [remove] to take it off the list.
 */
class OffServerMenuExtras(
    val play: (() -> Unit)? = null,
    val details: (() -> Unit)? = null,
    val remove: (suspend () -> Unit)? = null,
)

val LocalOffServerMenu = androidx.compose.runtime.staticCompositionLocalOf<OffServerMenuController?> { null }

/**
 * The menu of a title no server has: "Watch on <service>" (or "Watch on…" opening the list) and Details. Only
 * services whose app can be opened straight away are listed; the credit goes at the foot.
 */
@Composable
fun TvOffServerMenuHost(
    controller: OffServerMenuController,
    onOpen: (tv.halko.app.discover.DiscoverTitle) -> Unit,
) {
    val discover = tv.halko.app.ui.appContainer().discover
    val mine by discover.myServices.collectAsStateWithLifecycle()
    val settings by discover.settings.collectAsStateWithLifecycle()
    LaunchedEffect(mine, settings.configured) {
        controller.enabled = tv.halko.app.data.discover.WatchOn.applies(settings.configured, mine)
    }
    val title = controller.target ?: return
    val extras = controller.extras
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var services by remember(title) { mutableStateOf<List<WatchOnOption>?>(null) }
    var picking by remember(title) { mutableStateOf(false) }
    LaunchedEffect(title) {
        val offers = kotlinx.coroutines.withTimeoutOrNull(1_500L) {
            tv.halko.app.data.attempt { discover.offers(title.type, title.tmdbId) }
        }.orEmpty()
        val options = tv.halko.app.data.discover.WatchOn.options(
            offers,
            tv = true,
            installed = { ServiceApps.isInstalled(context, it, tv = true) },
            hideMissing = discover.hideMissingApps.value,
        )
        services = tv.halko.app.data.discover.WatchOn.forMenu(options)
    }
    val list = services ?: return
    fun close() {
        controller.target = null
        controller.extras = null
    }
    val choices = tv.halko.app.ui.common.offServerMenuChoices(
        list.map { it.name },
        playable = extras?.play != null,
        onWatchlist = extras?.remove != null,
    )
    val first = remember(title) { FocusRequester() }
    TvMenuDialog(
        target = title,
        heading = title.title,
        subheading = if (picking) tv.halko.app.ui.common.WATCH_ON_MANY.removeSuffix("…") else null,
        footer = if (list.isNotEmpty()) Notices.JUSTWATCH_SHORT else null,
        onDismiss = { if (picking) picking = false else close() },
    ) {
        if (picking) {
            list.forEachIndexed { i, option ->
                TvWatchOnMenuItem(
                    option,
                    onClick = {
                        close()
                        tv.halko.app.ui.common.openService(context, option)
                    },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                )
            }
        } else {
            choices.forEachIndexed { i, choice ->
                tv.halko.app.ui.theme.ListItem(
                    selected = false,
                    onClick = {
                        when (choice.action) {
                            tv.halko.app.ui.common.MenuAction.WATCH_ON -> if (list.size == 1) {
                                close()
                                tv.halko.app.ui.common.openService(context, list.single())
                            } else {
                                picking = true
                            }
                            tv.halko.app.ui.common.MenuAction.PLAY -> {
                                close()
                                extras?.play?.invoke()
                            }
                            tv.halko.app.ui.common.MenuAction.WATCHLIST -> {
                                val remove = extras?.remove
                                close()
                                if (remove != null) scope.launch { tv.halko.app.data.attempt { remove() } }
                            }
                            else -> {
                                val details = extras?.details
                                close()
                                details?.invoke() ?: onOpen(title)
                            }
                        }
                    },
                    leadingContent = {
                        Icon(
                            when (choice.action) {
                                tv.halko.app.ui.common.MenuAction.WATCH_ON -> Icons.AutoMirrored.Rounded.OpenInNew
                                tv.halko.app.ui.common.MenuAction.PLAY -> Icons.Rounded.PlayArrow
                                tv.halko.app.ui.common.MenuAction.WATCHLIST -> Icons.Rounded.BookmarkRemove
                                else -> Icons.Rounded.Info
                            },
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    headlineContent = { Text(choice.label) },
                    supportingContent = if (choice.action == tv.halko.app.ui.common.MenuAction.WATCH_ON && list.size == 1) {
                        { Text(opensApp(list.single().name)) }
                    } else {
                        null
                    },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
    }
    LaunchedEffect(title, picking) { focusSoon(first) }
}
