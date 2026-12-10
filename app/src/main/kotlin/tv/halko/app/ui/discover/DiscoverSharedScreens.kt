// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import androidx.compose.animation.animateContentSize
import tv.halko.app.isTelevision
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.ui.draw.clip
import tv.halko.app.ui.common.PosterOverlayLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.ui.draw.alpha
import tv.halko.app.ui.theme.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import tv.halko.app.ui.theme.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.halko.app.core.model.MediaRef
import tv.halko.app.data.discover.DiscoverSettings
import tv.halko.app.discover.DiscoverTitle

/** Settings › Discover (TV and phone). Existing keys are never shown; leave blank to keep them. */
@Composable
fun DiscoverSettingsScreen(
    current: DiscoverSettings,
    status: String?,
    saving: Boolean,
    onSave: (DiscoverSettings) -> Unit,
    onCountry: () -> Unit = {},
    /** The phone's way to Manage services; null leaves it out. */
    onServices: (() -> Unit)? = null,
    onServiceUses: () -> Unit = {},
    hideMissingApps: Boolean = false,
    onToggleHideMissingApps: () -> Unit = {},
    watchlistOptions: tv.halko.app.data.watchlist.WatchlistOptions = tv.halko.app.data.watchlist.WatchlistOptions(),
    onToggleLeaveWhenWatched: () -> Unit = {},
    /** Turns notifications on or off; null leaves the switch out (the TV). */
    onNotifyOnPhone: ((Boolean) -> Unit)? = null,
    /** The household's Seerr servers, with this profile's sign-in to each. */
    seerrs: List<SeerrEntry> = emptyList(),
    onAddSeerr: (String) -> Unit = {},
    onTieSeerr: (id: String, server: String?) -> Unit = { _, _ -> },
    onRemoveSeerr: (String) -> Unit = {},
    onSignOutOfSeerr: (String) -> Unit = {},
    /** Why signing in to a Seerr couldn't start, with that Seerr's id; null when it could. */
    seerrError: Pair<String, String>? = null,
    onSignInToSeerr: (String) -> Unit = {},
) {
    var tmdb by rememberSaveable { mutableStateOf("") }
    var seerrUrl by rememberSaveable { mutableStateOf("") }
    // Signing out and removing ask for a second tap: "out:<id>" or "remove:<id>".
    // A change of sign-in or of the list disarms it, so a later single tap never acts.
    var confirm by remember(seerrs.map { it.seerr.id to it.account }) { mutableStateOf<String?>(null) }
    // The address typed stays until the Seerr is in the list, so a failed add can be corrected.
    LaunchedEffect(seerrs.size) { if (seerrs.isNotEmpty()) seerrUrl = "" }
    val first = remember { FocusRequester() }

    LazyColumn(Modifier.fillMaxSize().widthIn(max = 720.dp), contentPadding = PaddingValues(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text(
                "Discover uses The Movie Database (TMDB). Create a free account at themoviedb.org, then copy the API key " +
                    "or read access token from Settings › API.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            OutlinedTextField(
                value = tmdb,
                onValueChange = { tmdb = it.trim() },
                label = { Text(if (current.configured) "TMDB key (saved — leave blank to keep)" else "TMDB API key or read access token") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().focusRequester(first),
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { onSave(current.copy(tmdbKey = tmdb.ifEmpty { current.tmdbKey })) },
                    enabled = !saving && tmdb.isNotEmpty(),
                ) { Text(if (saving) "Checking…" else "Save key") }
                status?.let {
                    Spacer(Modifier.width(16.dp))
                    Text(it, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item { LinkRow("Country", "Titles and services available where you are", tv.halko.app.data.settings.countryName(current.region), onCountry) }
        if (onServices != null && current.configured) {
            item { LinkRow("Streaming services", "The ones on Discover and on titles", null, onServices) }
            item { LinkRow("Where services show", "Title pages and the Services page, apart", null, onServiceUses) }
            item { SwitchRow("Hide services whose app isn't installed", null, hideMissingApps) { onToggleHideMissingApps() } }
        }
        item { Text("Watchlist", style = MaterialTheme.typography.titleMedium) }
        item {
            SwitchRow(
                tv.halko.app.ui.tv.WATCHED_LEAVE_TITLE,
                tv.halko.app.ui.tv.WATCHED_LEAVE_DETAIL + ".",
                watchlistOptions.leaveWhenWatched,
            ) { onToggleLeaveWhenWatched() }
        }
        if (onNotifyOnPhone != null) item { OutNotificationsRow(watchlistOptions.notifyOnPhone, onNotifyOnPhone) }
        item { Text(tv.halko.app.ui.tv.SEERR_SECTION, style = MaterialTheme.typography.titleMedium) }
        items(seerrs, key = { it.seerr.id }) { entry ->
            SeerrCard(
                entry,
                confirm = confirm,
                error = seerrError?.takeIf { it.first == entry.seerr.id }?.second,
                onConfirm = { confirm = it },
                onTie = { onTieSeerr(entry.seerr.id, it) },
                onRemove = { confirm = null; onRemoveSeerr(entry.seerr.id) },
                onSignIn = { onSignInToSeerr(entry.seerr.id) },
                onSignOut = { confirm = null; onSignOutOfSeerr(entry.seerr.id) },
            )
        }
        item {
            Text(
                if (seerrs.isEmpty()) tv.halko.app.ui.tv.SEERR_ADD_FIRST + "." else tv.halko.app.ui.tv.SEERR_ADD_MORE + ".",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = seerrUrl,
                    onValueChange = { seerrUrl = it },
                    label = { Text("Seerr address, e.g. http://192.168.1.20:5055") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = { onAddSeerr(seerrUrl.trim()) },
                    enabled = !saving && seerrUrl.isNotBlank(),
                ) { Text("Add") }
            }
        }
    }
    // The remote needs a starting point; on a touch screen, focus on the key field would raise the keyboard unasked.
    val television = androidx.compose.ui.platform.LocalContext.current.isTelevision()
    LaunchedEffect(Unit) { if (television) runCatching { first.requestFocus() } }
}

/** One Seerr on the phone's settings page: what it serves, this profile's account, and taking it away. */
@Composable
private fun SeerrCard(
    entry: SeerrEntry,
    confirm: String?,
    error: String?,
    onConfirm: (String?) -> Unit,
    onTie: (String?) -> Unit,
    onRemove: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
) {
    val id = entry.seerr.id
    var picking by remember { mutableStateOf(false) }
    androidx.compose.material3.OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                tv.halko.app.ui.live.logoOf(tv.halko.app.ui.common.Integration.SEERR)()
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(entry.title, style = MaterialTheme.typography.titleMedium)
                    Text(entry.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (entry.choices.isNotEmpty()) {
                LinkRow(tv.halko.app.ui.tv.SEERR_SERVES_TITLE, null, entry.serves ?: tv.halko.app.ui.tv.SEERR_SERVES_CHOOSE) { picking = true }
                if (picking) {
                    SeerrServesSheet(entry, onPick = { key -> picking = false; onTie(key) }, onDismiss = { picking = false })
                }
            }
            // The account text takes the card's width, with its button underneath: side by side, a long button name
            // squeezed the text onto three lines.
            Text(tv.halko.app.ui.tv.seerrAccountLine(entry), style = MaterialTheme.typography.bodyMedium)
            if (entry.account == null) {
                Text(
                    error ?: if (entry.ended) "Sign in again to request, and to hear how your requests are going." else tv.halko.app.ui.tv.SEERR_ACCOUNT_NONE + ".",
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (entry.account != null) {
                TextButton(onClick = { if (confirm == "out:$id") onSignOut() else onConfirm("out:$id") }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (confirm == "out:$id") "Tap again to sign out" else "Sign out")
                }
            } else {
                TextButton(onClick = onSignIn, modifier = Modifier.heightIn(min = 48.dp)) { Text(seerrSignInTitle(entry.serves, false)) }
            }
            TextButton(onClick = { onConfirm("remove:$id") }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(tv.halko.app.ui.tv.SEERR_REMOVE_TITLE, color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirm == "remove:$id") {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { onConfirm(null) },
            title = { Text("Remove ${entry.title}?") },
            text = { Text(tv.halko.app.ui.tv.SEERR_REMOVE_DETAIL + ".") },
            confirmButton = { TextButton(onClick = onRemove) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { onConfirm(null) }) { Text("Cancel") } },
        )
    }
}

/** Which server a Seerr serves, as a sheet like the request chooser's, with the one in use ticked. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SeerrServesSheet(entry: SeerrEntry, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 24.dp)) {
            Text(
                tv.halko.app.ui.tv.SEERR_SERVES_TITLE,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
            )
            val rows = entry.choices.map { it.key to it.name } + (null to tv.halko.app.ui.tv.SEERR_SERVES_ANY)
            rows.forEach { (key, name) ->
                androidx.compose.material3.ListItem(
                    headlineContent = { Text(name) },
                    trailingContent = { if (key == entry.seerr.server) Icon(Icons.Rounded.Check, contentDescription = "In use") },
                    modifier = Modifier.clickable { onPick(key) },
                )
            }
        }
    }
}

/** The phone's choice of where to request a title, when it can be requested on more than one server. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MobileRequestChoice(
    states: List<tv.halko.app.data.discover.TargetState>,
    onPick: (tv.halko.app.data.discover.RequestTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 24.dp)) {
            Text(REQUEST_ON_WHICH, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
            states.forEach { state ->
                val open = state.status?.blocksRequest != true
                androidx.compose.material3.ListItem(
                    headlineContent = { Text(state.target.name) },
                    supportingContent = requestChoiceLabel(state).removePrefix(state.target.name).removePrefix(" · ").takeIf { it.isNotEmpty() }?.let { { Text(it) } },
                    leadingContent = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    modifier = Modifier.clickable(enabled = open) { onPick(state.target) }.alpha(if (open) 1f else 0.5f),
                )
            }
        }
    }
}

/** Phone Discover rows. */
@Composable
fun MobileDiscoverScreen(
    state: DiscoverState,
    onOpen: (DiscoverTitle) -> Unit,
    onConfigure: () -> Unit,
    onRetry: () -> Unit,
    /** A title from a server's taste row: its own title page. */
    onOpenItem: (MediaRef) -> Unit = {},
    /** The servers' taste rows: under TMDB's rows, the set-up prompt or the message. */
    forYou: List<tv.halko.app.data.HomeRow> = emptyList(),
    /** Opens Search, which finds titles on TMDB as well as on the servers; null leaves the button out. */
    onSearch: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize()) {
        if (onSearch != null) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Discover", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                androidx.compose.material3.IconButton(onClick = onSearch) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Search, contentDescription = "Search")
                }
            }
        }
        MobileDiscoverBody(state, onOpen, onConfigure, onRetry, onOpenItem, forYou)
    }
}

@Composable
private fun MobileDiscoverBody(
    state: DiscoverState,
    onOpen: (DiscoverTitle) -> Unit,
    onConfigure: () -> Unit,
    onRetry: () -> Unit,
    onOpenItem: (MediaRef) -> Unit,
    forYou: List<tv.halko.app.data.HomeRow>,
) {
    val bottom = 16.dp + tv.halko.app.ui.common.LocalBottomBarInset.current
    when (state) {
        DiscoverState.Loading -> Box(Modifier.fillMaxSize())
        DiscoverState.NotConfigured -> if (forYou.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { MobileSetupNote(onConfigure) }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 16.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item(key = "notice") { Column(Modifier.padding(horizontal = 16.dp)) { MobileSetupNote(onConfigure) } }
                mobileForYouRows(forYou, onOpenItem)
            }
        }
        is DiscoverState.Failed -> if (forYou.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) { MobileFailedNote(state.message, onRetry) }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 16.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item(key = "notice") { Column(Modifier.padding(horizontal = 16.dp)) { MobileFailedNote(state.message, onRetry) } }
                mobileForYouRows(forYou, onOpenItem)
            }
        }
        is DiscoverState.Ready -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 16.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            items(state.rows, key = { it.title }) { row ->
                Column {
                    Text(row.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(row.items, key = { it.key() }) { title ->
                            MobileDiscoverCard(title, owned = state.local.containsKey(title.key()), onClick = { onOpen(title) })
                        }
                    }
                }
            }
            // The servers' taste rows ("Because you watched …") after TMDB's: titles to play now, as library posters.
            mobileForYouRows(forYou, onOpenItem)
        }
    }
}

@Composable
private fun MobileSetupNote(onConfigure: () -> Unit) {
    Text("Discover what's new everywhere", style = MaterialTheme.typography.titleLarge)
    Spacer(Modifier.height(8.dp))
    Text("Add a free TMDB API key to see trending titles and new releases.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(16.dp))
    Button(onClick = onConfigure) { Text("Set up Discover") }
}

@Composable
private fun MobileFailedNote(message: String, onRetry: () -> Unit) {
    Text(message)
    Spacer(Modifier.height(12.dp))
    OutlinedButton(onClick = onRetry) { Text("Try again") }
}

/** The servers' taste rows as rows of library posters, each opening the title's own page. */
private fun androidx.compose.foundation.lazy.LazyListScope.mobileForYouRows(rows: List<tv.halko.app.data.HomeRow>, onOpenItem: (MediaRef) -> Unit) {
    items(rows, key = { "foryou:${it.id}" }) { row ->
        Column {
            Text(row.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(row.items, key = { "${it.ref.source.value}/${it.ref.itemId}" }) { item ->
                    tv.halko.app.ui.mobile.MobilePosterCard(item, onClick = { onOpenItem(item.ref) })
                }
            }
        }
    }
}

/** Phone title page for a Discover item: backdrop with logo, status, actions, where to watch, cast, more like this. */
@Composable
fun MobileDiscoverDetailScreen(
    state: DiscoverDetailState,
    message: String?,
    canRequest: Boolean,
    onPlay: (MediaRef) -> Unit,
    onWatchlist: () -> Unit,
    onRequest: () -> Unit,
    onOpenLocal: (MediaRef) -> Unit = onPlay,
    onOpenTitle: (DiscoverTitle) -> Unit = {},
    onBack: () -> Unit = {},
    onOpenPerson: (tv.halko.app.discover.CastCredit) -> Unit = {},
) {
    when (state) {
        DiscoverDetailState.Loading -> Box(Modifier.fillMaxSize())
        is DiscoverDetailState.Failed -> Text(state.message, modifier = Modifier.padding(24.dp))
        is DiscoverDetailState.Ready -> {
            val d = state.detail
            val background = MaterialTheme.colorScheme.background
            val action = discoverAction(d.title.type, state.local, state.status, canRequest)
            val services = tv.halko.app.ui.common.rememberWatchOnOptions(state.offers)
            // A service leads only when no server has the title.
            val watchOn = tv.halko.app.data.discover.WatchOn.main(services, onServer = state.local != null)
            val onService = tv.halko.app.ui.mobile.rememberMobileServiceAction()
            val context = androidx.compose.ui.platform.LocalContext.current
            // Most logos are white, which a light theme's pale page would hide: the title in text instead.
            val logo = d.logo?.takeUnless { tv.halko.app.ui.theme.LocalHalkoPalette.current.isLight }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                        AsyncImage(model = d.title.backdrop ?: d.title.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.4f to androidx.compose.ui.graphics.Color.Transparent, 1f to background)))
                        logo?.let {
                            AsyncImage(
                                model = it,
                                contentDescription = d.title.title,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.BottomStart,
                                modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 4.dp).height(64.dp).fillMaxWidth(0.6f),
                            )
                        }
                        tv.halko.app.ui.mobile.BackOverArtwork(onBack, Modifier.statusBarsPadding().padding(4.dp))
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(d.eyebrow(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (logo == null) Text(d.title.title, style = MaterialTheme.typography.headlineSmall)
                        d.tagline?.let { Text(it, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(
                            listOfNotNull(
                                discoverStatus(state.local, state.status),
                                d.genres.take(3).joinToString().takeIf { it.isNotEmpty() },
                            ).joinToString("  ·  "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.local != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Every score is a chip on its own line, as on a library title page.
                        val scores = tv.halko.app.data.settings.LocalPosterOverlays.current.titlePageScores(state.ratings)
                        if (scores.isNotEmpty()) {
                            androidx.compose.foundation.layout.FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                scores.forEach { tv.halko.app.ui.common.ScoreChip(it, MaterialTheme.typography.labelSmall, MaterialTheme.typography.labelLarge) }
                            }
                        }
                        // Wraps on a narrow screen: a row that scrolls sideways hides its last buttons with nothing to say so.
                        // The request button comes once Seerr has answered: the row grows smoothly, so what is below slides rather than jumps.
                        androidx.compose.foundation.layout.FlowRow(Modifier.animateContentSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val local = state.local
                            when (action) {
                                DiscoverAction.PLAY -> {
                                    Button(onClick = { onPlay(local!!) }) { Text("Play") }
                                    OutlinedButton(onClick = { onOpenLocal(local!!) }) { Text("Title page") }
                                }
                                DiscoverAction.OPEN -> Button(onClick = { onOpenLocal(local!!) }) { Text("Watch on your server") }
                                DiscoverAction.REQUEST, DiscoverAction.REQUESTED, DiscoverAction.NONE -> Unit
                            }
                            // On some servers already: it can still be asked for on one that lacks it.
                            if (local != null && canRequest) {
                                state.requestPlaces.takeIf { p -> p.any { it.status?.blocksRequest != true } }?.let { places ->
                                    OutlinedButton(onClick = onRequest) { Text(requestMoreLabel(places)) }
                                }
                            }
                            watchOn?.let { option ->
                                // Logos off: the service's own colour.
                                val brand = tv.halko.app.ui.common.serviceLook(option.name)
                                    ?.takeIf { !tv.halko.app.data.settings.LocalPosterOverlays.current.serviceLogos && option.installed }
                                Button(
                                    onClick = { onService(option) },
                                    colors = if (brand == null) androidx.compose.material3.ButtonDefaults.buttonColors()
                                    else androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = brand.container, contentColor = brand.content),
                                ) {
                                    if (tv.halko.app.data.settings.LocalPosterOverlays.current.serviceLogos) {
                                        tv.halko.app.ui.common.ServiceLogo(option.offer.service.logo, 20.dp)
                                        if (option.offer.service.logo != null) Spacer(Modifier.width(8.dp))
                                    }
                                    Text("Watch on ${option.name}")
                                    Spacer(Modifier.width(6.dp))
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (action == DiscoverAction.REQUEST) {
                                if (watchOn == null) Button(onClick = onRequest) { Text("Request") } else OutlinedButton(onClick = onRequest) { Text("Request") }
                            }
                            OutlinedButton(onClick = onWatchlist) { Text(if (state.inWatchlist) "On watchlist" else "Watchlist") }
                            d.trailerYoutubeId?.let { id ->
                                val context = androidx.compose.ui.platform.LocalContext.current
                                OutlinedButton(onClick = { tv.halko.app.ui.common.openYoutube(context, id) }) { Text("Trailer") }
                            }
                        }
                        watchOn?.let {
                            Text(
                                if (it.installed) tv.halko.app.ui.tv.opensApp(it.name) else "The ${it.name} app isn't installed",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // The title on TMDB's where-to-watch page, in the browser: from there each service opens its app at the title.
                        (watchOn?.offer?.link ?: services.firstOrNull()?.offer?.link)?.let { link ->
                            androidx.compose.material3.TextButton(onClick = { tv.halko.app.data.discover.ServiceApps.openPage(context, link) }) {
                                Text("Open where-to-watch page")
                            }
                        }
                        // Servers first (logo and name), then the services not already on the main button.
                        val otherServices = tv.halko.app.data.discover.WatchOn.playable(services).filter { it !== watchOn }
                        if (state.servers.isNotEmpty() || otherServices.isNotEmpty()) {
                            Text("Available on", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (state.servers.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(state.servers, key = { it.ref.source.value }) { server ->
                                    androidx.compose.material3.FilterChip(
                                        selected = false,
                                        onClick = { onOpenLocal(server.ref) },
                                        label = { Text(server.serverName) },
                                        leadingIcon = server.kind?.let { kind -> { tv.halko.app.ui.common.ServerKindLogo(kind) } },
                                    )
                                }
                            }
                        }
                        tv.halko.app.ui.mobile.MobileServiceChips(otherServices, onService)
                        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                        d.title.overview?.let { Text(it) }
                        d.crewLine()?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        val streaming = d.watch.subscription.joinToString { it.name }
                        Text(
                            if (streaming.isNotEmpty()) "Streaming on $streaming" else "Not streaming in your country",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(tv.halko.app.ui.about.Notices.JUSTWATCH, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (d.cast.isNotEmpty()) item {
                    Column(Modifier.padding(top = 20.dp)) {
                        Text("Cast", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(d.cast, key = { "${it.personId}:${it.character}" }) { person ->
                                Column(Modifier.width(88.dp).clickable { onOpenPerson(person) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(Modifier.size(68.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                        AsyncImage(model = person.photo, contentDescription = person.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                    Text(person.name, style = MaterialTheme.typography.labelSmall, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                        }
                    }
                }
                if (d.recommendations.isNotEmpty()) item {
                    Column(Modifier.padding(top = 20.dp)) {
                        Text("More like this", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(d.recommendations, key = { it.key() }) { title -> MobileDiscoverCard(title, owned = false, onClick = { onOpenTitle(title) }) }
                        }
                    }
                }
            }
        }
    }
}

/** Poster with the same score badge as library posters, and a play mark when it's on your server. */
@Composable
internal fun MobileDiscoverCard(title: DiscoverTitle, owned: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(96.dp).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(model = title.poster, contentDescription = title.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            PosterOverlayLayer(title.asPosterItem(), compact = true)
            if (owned) {
                tv.halko.app.ui.common.PosterOnServer(compact = true, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(title.title, style = MaterialTheme.typography.bodySmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Phone page for a cast member: photo and biography, their titles on your servers, then everything else. */
@Composable
fun MobilePersonScreen(
    state: PersonState,
    onOpenLocal: (MediaRef) -> Unit,
    onOpenTitle: (DiscoverTitle) -> Unit,
    onBack: () -> Unit,
    onSort: (CreditSort) -> Unit = {},
) {
    when (state) {
        PersonState.Loading -> Box(Modifier.fillMaxSize())
        is PersonState.Failed -> Text(state.message, modifier = Modifier.statusBarsPadding().padding(24.dp))
        is PersonState.NeedsTmdb -> Text(
            "Add a TMDB key in Settings › Discover & requests to see what else ${state.name} has been in.",
            modifier = Modifier.statusBarsPadding().padding(24.dp),
        )
        is PersonState.Ready -> {
            val p = state.person
            var expanded by rememberSaveable(p.id) { mutableStateOf(false) }
            LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    androidx.compose.material3.IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
                item {
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(96.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                            AsyncImage(model = p.photo, contentDescription = p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        Column {
                            Text(p.name, style = MaterialTheme.typography.headlineSmall)
                            p.knownFor?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                p.biography?.let { bio ->
                    item {
                        Text(
                            bio,
                            maxLines = if (expanded) Int.MAX_VALUE else 5,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp).clickable { expanded = !expanded },
                        )
                    }
                }
                // Work still to come, soonest first: its page has Add to watchlist.
                val upcoming = state.upcoming
                if (upcoming.isNotEmpty()) item {
                    PersonRow("Coming up", upcoming, owned = false, caption = { PersonCredits.dueLabel(it.released) }, onClick = onOpenTitle)
                }
                item {
                    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        tv.halko.app.ui.mobile.MenuChip(
                            "Sort: ${state.sort.label}",
                            selected = state.sort != CreditSort.POPULAR,
                            options = CreditSort.entries.map { s -> (if (s == state.sort) "✓  ${s.label}" else s.label) to { onSort(s) } },
                        )
                        if (state.moneyLoading) {
                            Spacer(Modifier.width(12.dp))
                            Text("Reading box office…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                val caption: (DiscoverTitle) -> String? = { t -> PersonCredits.moneyLabel(state.sort, state.money[t.tmdbId])?.let { "${state.sort.label} $it" } }
                val onServer = state.onServer
                if (onServer.isNotEmpty()) item {
                    PersonRow("On your server", onServer, owned = true, caption = caption) { t -> state.local[t.key()]?.let(onOpenLocal) }
                }
                val elsewhere = state.elsewhere
                if (elsewhere.isNotEmpty()) item {
                    PersonRow("More from ${p.name}", elsewhere, owned = false, caption = caption, onClick = onOpenTitle)
                }
            }
        }
    }
}

@Composable
internal fun PersonRow(
    title: String,
    titles: List<DiscoverTitle>,
    owned: Boolean,
    caption: (DiscoverTitle) -> String? = { null },
    onClick: (DiscoverTitle) -> Unit,
) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(titles, key = { it.key() }) { t ->
                Column(Modifier.width(96.dp)) {
                    MobileDiscoverCard(t, owned = owned, onClick = { onClick(t) })
                    caption(t)?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** The whole watchlist on the phone: ready to watch, coming soon (with its date) and out but on none of the servers. */
@Composable
fun MobileWatchlistScreen(
    state: WatchlistState,
    onOpenLocal: (MediaRef) -> Unit,
    onOpenTitle: (DiscoverTitle) -> Unit,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text("Watchlist", style = MaterialTheme.typography.titleLarge)
            }
        }
        when (state) {
            WatchlistState.Loading -> Unit
            WatchlistState.Empty -> item {
                Text(
                    "Nothing on your watchlist yet. Add a film or show from its page, even before it's out.",
                    modifier = Modifier.padding(16.dp),
                )
            }
            is WatchlistState.Ready -> {
                if (state.ready.isNotEmpty()) item {
                    PersonRow("Ready to watch", state.ready, owned = true) { t -> state.local[t.key()]?.let(onOpenLocal) ?: onOpenTitle(t) }
                }
                if (state.comingSoon.isNotEmpty()) item {
                    PersonRow("Coming soon", state.comingSoon, owned = false, caption = { PersonCredits.dueLabel(it.released) }, onClick = onOpenTitle)
                }
                if (state.elsewhere.isNotEmpty()) item {
                    PersonRow("Out, not on your servers", state.elsewhere, owned = false, onClick = onOpenTitle)
                }
            }
        }
    }
}

/** A setting that opens a page or a chooser: the title, a line saying what it holds, its value and ›; the whole row opens it. */
@Composable
private fun LinkRow(title: String, detail: String?, value: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text(listOfNotNull(value, "›").joinToString("  "), color = MaterialTheme.colorScheme.primary)
    }
}

/** A setting with a switch: the title, a line saying what it does, and the switch; the whole row toggles it. */
@Composable
private fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = null)
    }
}

/**
 * "Tell me when a watchlist title comes out", off by default. Turning it on asks for Android's permission to post
 * notifications first (Android 13 and later), and only then; refused, it stays off and says where to allow it.
 */
@Composable
private fun OutNotificationsRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        refused = !granted
        if (granted) onChange(true)
    }
    Column {
        SwitchRow(
            "Notify me when a watchlist title comes out",
            if (refused) "Notifications are off for Halko. Allow them in Android's settings › Apps › Halko." else "Also when one reaches your server. On this phone, as a notification.",
            on,
        ) { wanted ->
            when {
                !wanted -> onChange(false)
                android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED -> onChange(true)
                else -> ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
