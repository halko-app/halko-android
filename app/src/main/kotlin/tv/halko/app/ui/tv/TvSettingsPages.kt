// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.core.model.Profile
import tv.halko.app.data.discover.DiscoverSettings
import tv.halko.app.data.update.AvailableUpdate
import tv.halko.app.data.update.UpdateSettings
import tv.halko.app.data.update.UpdateState
import tv.halko.app.data.webui.WebUiManager
import tv.halko.app.data.webui.WebUiStatus
import tv.halko.app.ui.common.QrCode
import tv.halko.app.ui.live.SettingRow
import tv.halko.app.ui.live.TextEdit
import tv.halko.app.ui.theme.Radius

// TV versions of the settings pages that were phone layouts: each is the dense settings page with a short note
// above or below the rows.

/** A short note on a settings page. */
@Composable
fun TvPageNote(text: String, modifier: Modifier = Modifier) = PageNote(text, modifier)

@Composable
private fun PageNote(text: String, modifier: Modifier = Modifier, error: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** The key of the update row: it stays the same in every state, so the row keeps focus while its words change. */
internal const val UPDATE_ROW_KEY = "update"

/**
 * The first row of About & updates. Its title changes with the state ("Updates", then "Halko 0.8.0 beta 12"), and the
 * list tells rows apart by key; a fixed key keeps the row, and the focus on it, when a check finds an update.
 */
internal fun updateRow(
    state: UpdateState,
    onCheck: () -> Unit,
    onInstall: (AvailableUpdate) -> Unit,
    onOpenPermission: () -> Unit,
): SettingRow = when (state) {
    UpdateState.Idle -> SettingRow("Updates", "Check now", key = UPDATE_ROW_KEY, onClick = onCheck)
    UpdateState.Checking -> SettingRow("Updates", "Checking…", key = UPDATE_ROW_KEY)
    UpdateState.UpToDate -> SettingRow("Updates", "Up to date · check again", key = UPDATE_ROW_KEY, onClick = onCheck)
    is UpdateState.Available -> SettingRow(
        "Halko ${state.update.version}" + if (state.update.prerelease) " (beta)" else "",
        "Download and install",
        key = UPDATE_ROW_KEY,
    ) { onInstall(state.update) }
    is UpdateState.Downloading ->
        SettingRow("Updates", "Downloading ${(state.progress * 100).toInt().coerceIn(0, 100)}%", key = UPDATE_ROW_KEY)
    is UpdateState.NeedsPermission ->
        SettingRow("Allow Halko to install apps", "Open settings", key = UPDATE_ROW_KEY, onClick = onOpenPermission)
    is UpdateState.Installing -> SettingRow("Updates", "Installing ${state.update.version}…", key = UPDATE_ROW_KEY)
    is UpdateState.Failed -> SettingRow("Updates", "Try again", key = UPDATE_ROW_KEY, onClick = onCheck)
}

/** Settings › About & updates on TV. */
@Composable
fun TvAboutScreen(
    version: String,
    audio: String,
    state: UpdateState,
    settings: UpdateSettings,
    onCheck: () -> Unit,
    onInstall: (AvailableUpdate) -> Unit,
    onOpenPermission: () -> Unit,
    onToggleBeta: () -> Unit,
    onToggleAutoCheck: () -> Unit,
    onNotices: () -> Unit,
) {
    val update = updateRow(state, onCheck, onInstall, onOpenPermission)
    val retry = (state as? UpdateState.NeedsPermission)?.let { listOf(SettingRow("Then", "Download and install again") { onInstall(it.update) }) }
    val crash = tv.halko.app.ui.about.rememberCrashReport()
    TvLiveSettingsScreen(
        title = "About & updates",
        rows = listOf(update) + retry.orEmpty() + listOf(
            SettingRow("Update channel", if (settings.betaChannel) "Beta: new features first" else "Stable", onClick = onToggleBeta),
            SettingRow("Check for updates automatically", if (settings.autoCheck) "On" else "Off", onClick = onToggleAutoCheck),
            SettingRow("Credits and notices", "Legal, privacy, licences  ›", onClick = onNotices),
            SettingRow("Crash report", crash.whenText?.let { "Last crash: $it" } ?: "None recorded"),
        ) + (if (crash.text != null) listOf(SettingRow("Clear the crash report", "Clear", onClick = crash::clear)) else emptyList()),
        header = {
            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
                Text("Halko $version", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
                Text(audio, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        footer = {
            Column {
                when (state) {
                    is UpdateState.Available -> if (state.update.notes.isNotBlank()) {
                        PageNote(state.update.notes.take(1200), Modifier.fillMaxWidth())
                    }
                    is UpdateState.Failed -> PageNote(state.message, error = true)
                    is UpdateState.Installing -> PageNote("Confirm in the dialog Android shows.")
                    else -> Unit
                }
                crash.text?.let { PageNote(it.lines().drop(2).joinToString("\n").take(900), Modifier.padding(top = 8.dp)) }
                PageNote(tv.halko.app.ui.about.Notices.DISCLAIMER, Modifier.padding(top = 8.dp))
            }
        },
    )
}

/** Settings › Web configuration on TV: a QR code that opens the page already paired, the address and code beside it, and the switches as rows. */
@Composable
fun TvWebConfigScreen(status: WebUiStatus, onToggle: () -> Unit, onRevokeAll: () -> Unit) {
    val rows = buildList {
        add(SettingRow("Web configuration", if (status.enabled) "On while Halko is open" else "Off", onClick = onToggle))
        if (status.running) {
            add(
                SettingRow(
                    "Signed-in browsers",
                    if (status.sessions == 0) "None" else "${status.sessions} · sign all out",
                    onClick = { if (status.sessions > 0) onRevokeAll() },
                ),
            )
        }
    }
    TvLiveSettingsScreen(
        title = "Web configuration",
        rows = rows,
        header = {
            PageNote(
                "Set Halko up from a browser on your phone or computer, and see what's playing, your watch history and statistics.",
                Modifier.padding(bottom = 6.dp),
            )
        },
        footer = {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                status.error?.let { PageNote(it, error = true) }
                if (status.running) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, androidx.compose.foundation.shape.RoundedCornerShape(Radius.large))
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Scanning opens the page already paired; the address and code stay as text for typing.
                        val link = status.pairingLink
                        if (link != null) {
                            QrCode(link, "QR code. Scan it with your phone's camera to open web configuration, already connected.", size = 180.dp)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (link != null) {
                                Text(
                                    "Scan the code with your phone's camera to open set-up, already signed in.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Column {
                                Text(
                                    if (link != null) "Or, on the same network, open" else "On the same network, open",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (status.addresses.isEmpty()) {
                                    Text("No network connection found.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                                }
                                status.addresses.forEach {
                                    Text(
                                        it,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Column {
                                Text(if (link != null) "and enter this code" else "Then enter this code", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    status.code.chunked(4).joinToString("  "),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 3.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    PageNote(
                        "The code works once and changes after each sign-in or after ${WebUiManager.MAX_FAILURES} wrong tries. " +
                            "Browsers stay signed in for 12 hours. Only use this on a network you trust: traffic isn't encrypted yet.",
                    )
                }
            }
        },
    )
}

/** The profile's Seerr account row, in the same words on the TV and the phone. */
const val SEERR_ACCOUNT_TITLE = "Your Seerr account"
const val SEERR_ACCOUNT_NONE = "This profile signs in the first time it requests"

/** The watchlist's "leave when watched" setting, in the same words on the TV, the phone and the web page. */
const val WATCHED_LEAVE_TITLE = "Watched titles leave the watchlist"
const val WATCHED_LEAVE_DETAIL = "A film once watched; a show once it has ended and every episode is watched. Halko's own watchlist only"

/** Settings › Discover on TV: each field opens a text box and saves (and checks) straight away. */
@Composable
fun TvDiscoverSettingsScreen(
    current: DiscoverSettings,
    status: String?,
    saving: Boolean,
    onSave: (DiscoverSettings) -> Unit,
    onServices: () -> Unit = {},
    onServiceUses: () -> Unit = {},
    onCountry: () -> Unit = {},
    hideMissingApps: Boolean = false,
    onToggleHideMissingApps: () -> Unit = {},
    leaveWhenWatched: Boolean = true,
    onToggleLeaveWhenWatched: () -> Unit = {},
    /** The name this profile is signed in to Seerr as, or null. */
    seerrAccount: String? = null,
    onSignOutOfSeerr: () -> Unit = {},
    /** Seerr ended the profile's sign-in. */
    seerrEnded: Boolean = false,
    /** Why signing in couldn't start; null when it could. */
    seerrError: String? = null,
    onSignInToSeerr: () -> Unit = {},
) {
    // Signing out asks for a second press.
    var confirmSignOut by androidx.compose.runtime.remember(seerrAccount) { androidx.compose.runtime.mutableStateOf(false) }
    TvLiveSettingsScreen(
        title = "Discover & requests",
        rows = listOfNotNull(
            SettingRow(
                "TMDB API key or read access token",
                if (current.configured) "Saved" else "Not set",
                sample = tv.halko.app.ui.live.logoOf(tv.halko.app.ui.common.Integration.TMDB),
                edit = TextEdit("", if (current.configured) "Saved. Enter a new one to replace it." else "From themoviedb.org › Settings › API.", secret = true) { key ->
                    if (key.isNotBlank()) onSave(current.copy(tmdbKey = key.trim()))
                },
            ),
            SettingRow("Country", tv.halko.app.data.settings.countryName(current.region), detail = "Change it in Settings › Country", onClick = onCountry),
            SettingRow("Streaming services", "Choose and order", detail = "The services on the Services page and on titles", sample = tv.halko.app.ui.live.logoOf(tv.halko.app.ui.common.Integration.TMDB), onClick = onServices).takeIf { current.configured },
            SettingRow(
                "Where services show",
                "Title pages, Services page",
                detail = "Switch title pages and the Services page's rows apart, for all or each service",
                onClick = onServiceUses,
            ).takeIf { current.configured },
            SettingRow(
                "Hide services whose app isn't installed",
                if (hideMissingApps) "On" else "Off",
                detail = "On title pages",
                onClick = onToggleHideMissingApps,
            ).takeIf { current.configured },
            SettingRow(
                WATCHED_LEAVE_TITLE,
                if (leaveWhenWatched) "On" else "Off",
                detail = WATCHED_LEAVE_DETAIL,
                onClick = onToggleLeaveWhenWatched,
            ),
            SettingRow(
                "Overseerr or Jellyseerr address",
                current.seerrUrl ?: "Not set",
                sample = tv.halko.app.ui.live.logoOf(tv.halko.app.ui.common.Integration.SEERR),
                edit = TextEdit(current.seerrUrl.orEmpty(), "For example http://192.168.1.20:5055. Leave empty to turn requests off.") { url ->
                    onSave(current.copy(seerrUrl = url.trim().ifBlank { null }))
                },
            ),
            SettingRow(
                SEERR_ACCOUNT_TITLE,
                when {
                    seerrAccount == null && seerrEnded -> "Your sign-in has ended"
                    seerrAccount == null -> "Not signed in"
                    confirmSignOut -> "Press again to sign out"
                    else -> seerrAccount
                },
                detail = when {
                    seerrAccount != null -> "This profile's requests go in under this account. OK signs out"
                    seerrError != null -> seerrError
                    seerrEnded -> "Sign in again to request, and to hear how your requests are going. OK signs in"
                    else -> "$SEERR_ACCOUNT_NONE. OK signs in now"
                },
                sample = tv.halko.app.ui.live.logoOf(tv.halko.app.ui.common.Integration.SEERR),
                onClick = {
                    if (seerrAccount != null) {
                        if (confirmSignOut) onSignOutOfSeerr() else confirmSignOut = true
                    } else {
                        onSignInToSeerr()
                    }
                },
            ).takeIf { current.canRequest },
        ),
        header = {
            PageNote(
                "Discover uses The Movie Database (TMDB): create a free account at themoviedb.org for a key. " +
                    "Overseerr or Jellyseerr is optional, to request titles you don't have.",
                Modifier.padding(bottom = 6.dp),
            )
        },
        footer = {
            when {
                saving -> PageNote("Checking…", Modifier.padding(top = 8.dp))
                status != null -> PageNote(status, Modifier.padding(top = 8.dp))
            }
        },
    )
}

/** Settings › Profiles on TV. */
@Composable
fun TvProfilesSettingsScreen(
    profiles: List<Profile>,
    activeId: String,
    onSwitch: () -> Unit,
    onAdd: () -> Unit,
    error: String?,
    /** Removes a profile; the PIN is null for a profile without one. */
    onRemove: (Profile, String?) -> Unit,
    onSetIcon: (Profile, tv.halko.app.data.profiles.ProfileIcon) -> Unit = { _, _ -> },
) {
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var editingIcons by remember { mutableStateOf(false) }
    if (editingIcons) {
        tv.halko.app.ui.profiles.ProfileIconsDialog(profiles, activeId, onSave = onSetIcon, onDismiss = { editingIcons = false })
    }
    val avatar: (Profile) -> @Composable () -> Unit = { p -> { tv.halko.app.ui.profiles.ProfileAvatar(p, 28.dp) } }
    val rows = listOf(
        SettingRow("Switch profile", "Who's watching?", onClick = onSwitch),
        SettingRow("Add profile", "New", onClick = onAdd),
        SettingRow("Profile icons", "Choose each profile's picture and colour") { editingIcons = true },
    ) + profiles.map { profile ->
        val tags = listOfNotNull("Kids".takeIf { profile.isKids }, "PIN".takeIf { profile.pinHash != null })
        if (profile.id == activeId) {
            SettingRow(profile.name, (listOf("Active") + tags).joinToString(" · "), sample = avatar(profile))
        } else {
            val confirming = pendingDelete == profile.id
            val value = when {
                !confirming -> (tags + "Remove").joinToString(" · ")
                profile.pinHash != null -> "Enter its PIN below"
                else -> "Press again to remove"
            }
            SettingRow(profile.name, value, sample = avatar(profile)) {
                when {
                    // A profile with a PIN is removed from its PIN field below; pressing again closes it.
                    confirming && profile.pinHash != null -> pendingDelete = null
                    confirming -> {
                        onRemove(profile, null)
                        pendingDelete = null
                    }
                    else -> pendingDelete = profile.id
                }
            }
        }
    }
    val asking = profiles.firstOrNull { it.id == pendingDelete && it.pinHash != null }
    TvLiveSettingsScreen(
        title = "Profiles",
        rows = rows,
        header = {
            PageNote(
                "Each profile has its own media servers, tracking sign-ins and favourites. IPTV playlists are shared.",
                Modifier.padding(bottom = 6.dp),
            )
        },
        footer = asking?.let { profile ->
            { tv.halko.app.ui.profiles.RemoveProfilePin(profile, error, { pin -> onRemove(profile, pin) }, Modifier.padding(top = 12.dp)) }
        },
    )
}
