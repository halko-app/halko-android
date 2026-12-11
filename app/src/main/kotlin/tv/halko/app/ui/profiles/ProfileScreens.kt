// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import tv.halko.app.ui.theme.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import tv.halko.app.ui.theme.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import tv.halko.app.ui.theme.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.halko.app.core.model.Profile
import tv.halko.app.provider.RemoteProfile

/*
 * Profile screens shared by TV and phone. Material 3 controls are D-pad focusable,
 * and each screen puts initial focus on its first control.
 */

private val AvatarColors = listOf(0xFF7CC4FA, 0xFFF2A541, 0xFF8BD17C, 0xFFE58CC4, 0xFFB49CF2, 0xFF6ED3C5)

@Composable
private fun Avatar(name: String, index: Int, size: Int) {
    Box(
        Modifier.size(size.dp).background(androidx.compose.ui.graphics.Color(AvatarColors[index % AvatarColors.size]), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.take(1).uppercase(),
            fontSize = (size / 2.4).sp,
            fontWeight = FontWeight.Bold,
            color = androidx.compose.ui.graphics.Color(0xFF0E1116),
        )
    }
}

@Composable
private fun PinField(value: String, onChange: (String) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(4)) },
        label = { Text("PIN") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.width(200.dp),
    )
}

/** "Who's watching?" — shown at start-up when there's more than one profile, or a PIN. */
@Composable
fun WhoIsWatchingScreen(
    profiles: List<Profile>,
    error: String?,
    onChoose: (Profile, String?) -> Unit,
    onClearError: () -> Unit,
) {
    var pending by remember { mutableStateOf<Profile?>(null) }
    var pin by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    val pinFocus = remember { FocusRequester() }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Who's watching?", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(32.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(24.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(profiles, key = { it.id }) { profile ->
                val index = profiles.indexOf(profile)
                Card(
                    onClick = {
                        onClearError()
                        if (profile.pinHash == null) {
                            onChoose(profile, null)
                        } else {
                            pending = profile
                            pin = ""
                        }
                    },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                ) {
                    Column(Modifier.padding(20.dp).width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        ProfileAvatar(profile, 88.dp)
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(profile.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            if (profile.pinHash != null) {
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Rounded.Lock, contentDescription = "PIN", modifier = Modifier.size(14.dp))
                            }
                        }
                        if (profile.isKids) Text("Kids", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        pending?.let { profile ->
            Spacer(Modifier.height(28.dp))
            Text("Enter the PIN for ${profile.name}", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PinField(pin, { pin = it }, { onChoose(profile, pin) }, Modifier.focusRequester(pinFocus))
                Spacer(Modifier.width(12.dp))
                Button(onClick = { onChoose(profile, pin) }, enabled = pin.length == 4) { Text("Continue") }
            }
            LaunchedEffect(profile) { runCatching { pinFocus.requestFocus() } }
        }
        error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }
    }
    LaunchedEffect(profiles.isNotEmpty()) { if (profiles.isNotEmpty()) runCatching { first.requestFocus() } }
}

/** A PIN field's text and the PIN last tried, so an error shows only while that PIN is still in the field. */
data class PinPrompt(val pin: String = "", private val triedPin: String? = null) {
    fun typed(next: String) = copy(pin = next)
    fun tried() = copy(triedPin = pin)

    /** [message] while the field still holds the PIN it was about; nothing once the PIN is changed or the prompt is new. */
    fun error(message: String?): String? = message?.takeIf { triedPin == pin }
}

/**
 * Asks for [profile]'s PIN before it's removed, with the same PIN field as choosing it. [onRemove] gets the PIN.
 */
@Composable
fun RemoveProfilePin(profile: Profile, error: String?, onRemove: (String) -> Unit, modifier: Modifier = Modifier) {
    var prompt by remember(profile.id) { mutableStateOf(PinPrompt()) }
    val pinFocus = remember { FocusRequester() }
    val remove = {
        prompt = prompt.tried()
        onRemove(prompt.pin)
    }
    Column(modifier) {
        Text("Enter the PIN for ${profile.name} to remove it", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PinField(prompt.pin, { prompt = prompt.typed(it) }, { if (prompt.pin.length == 4) remove() }, Modifier.focusRequester(pinFocus))
            Spacer(Modifier.width(12.dp))
            Button(onClick = remove, enabled = prompt.pin.length == 4) { Text("Remove") }
        }
        prompt.error(error)?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }
    }
    LaunchedEffect(profile.id) { runCatching { pinFocus.requestFocus() } }
}

/** Settings › Profiles. */
@Composable
fun ProfilesSettingsScreen(
    profiles: List<Profile>,
    activeId: String,
    error: String?,
    onSwitch: () -> Unit,
    onAdd: () -> Unit,
    /** Removes a profile; the PIN is null for a profile without one. */
    onRemove: (Profile, String?) -> Unit,
    onSetIcon: (Profile, tv.halko.app.data.profiles.ProfileIcon) -> Unit = { _, _ -> },
) {
    val first = remember { FocusRequester() }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var editingIcon by remember { mutableStateOf<Profile?>(null) }
    editingIcon?.let { profile ->
        ProfileIconDialog(profile, onSave = { onSetIcon(profile, it); editingIcon = null }, onDismiss = { editingIcon = null })
    }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = 900.dp), contentPadding = PaddingValues(32.dp)) {
        item {
            Text("Profiles", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Each profile has its own media servers, tracking sign-ins and favourites. IPTV playlists are shared.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onSwitch, modifier = Modifier.focusRequester(first)) { Text("Switch profile") }
                OutlinedButton(onClick = onAdd) { Text("Add profile") }
            }
            Spacer(Modifier.height(16.dp))
        }
        items(profiles, key = { it.id }) { profile ->
            val index = profiles.indexOf(profile)
            ListItem(
                leadingContent = {
                    // Tap the icon to change it.
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .clickable(onClickLabel = "Change icon", role = androidx.compose.ui.semantics.Role.Button) { editingIcon = profile }
                            .semantics { contentDescription = "Icon for ${profile.name}" },
                    ) { ProfileAvatar(profile, 40.dp) }
                },
                headlineContent = { Text(profile.name) },
                supportingContent = {
                    Text(
                        listOfNotNull(
                            "Active".takeIf { profile.id == activeId },
                            "Kids".takeIf { profile.isKids },
                            "PIN".takeIf { profile.pinHash != null },
                        ).joinToString(" · "),
                    )
                },
                trailingContent = {
                    if (profile.id != activeId) {
                        val pending = pendingDelete == profile.id
                        TextButton(onClick = {
                            when {
                                // A profile with a PIN is removed from its PIN field below; pressing again closes it.
                                pending && profile.pinHash != null -> pendingDelete = null
                                pending -> {
                                    onRemove(profile, null)
                                    pendingDelete = null
                                }
                                else -> pendingDelete = profile.id
                            }
                        }) {
                            Text(
                                when {
                                    !pending -> "Remove"
                                    profile.pinHash != null -> "Cancel"
                                    else -> "Press again to remove"
                                },
                            )
                        }
                    }
                },
            )
            if (pendingDelete == profile.id && profile.pinHash != null) {
                RemoveProfilePin(profile, error, { pin -> onRemove(profile, pin) }, Modifier.padding(16.dp))
            }
            HorizontalDivider()
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
fun AddProfileScreen(
    error: String?,
    suggested: tv.halko.app.data.profiles.ProfileIcon,
    onCreate: (name: String, isKids: Boolean, pin: String?, icon: tv.halko.app.data.profiles.ProfileIcon) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var icon by remember { mutableStateOf(suggested) }
    var kids by rememberSaveable { mutableStateOf(false) }
    var pin by rememberSaveable { mutableStateOf("") }
    val first = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(32.dp).widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Add profile", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().focusRequester(first),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = kids, onCheckedChange = { kids = it })
            Spacer(Modifier.width(12.dp))
            Text("Kids profile")
        }
        Text("Optional four-digit PIN", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PinField(pin, { pin = it }, {})
        Text("Icon", style = MaterialTheme.typography.titleSmall)
        ProfileIconPicker(icon, name.ifBlank { "?" }, { icon = it })
        Button(onClick = { onCreate(name, kids, pin.ifEmpty { null }, icon) }, enabled = name.isNotBlank()) { Text("Create profile") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** Plex Home users or Silo household profiles for one server. */
@Composable
fun ServerUsersScreen(
    serverName: String,
    state: RemoteProfilesState,
    error: String?,
    switching: Boolean,
    onSelect: (RemoteProfile, String?) -> Unit,
) {
    var pending by remember { mutableStateOf<RemoteProfile?>(null) }
    var pin by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = 900.dp), contentPadding = PaddingValues(32.dp)) {
        item {
            Text("Switch user", style = MaterialTheme.typography.headlineMedium)
            Text(serverName, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
        }
        when (state) {
            RemoteProfilesState.Loading -> item { Text("Loading…") }
            is RemoteProfilesState.Failed -> item { Text(state.message) }
            is RemoteProfilesState.Loaded -> {
                items(state.profiles, key = { it.id }) { profile ->
                    val index = state.profiles.indexOf(profile)
                    ListItem(
                        leadingContent = { Avatar(profile.name, index, 40) },
                        headlineContent = { Text(profile.name) },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    "Current".takeIf { profile.isCurrent },
                                    "Restricted".takeIf { profile.isRestricted },
                                    "PIN".takeIf { profile.hasPin },
                                ).joinToString(" · "),
                            )
                        },
                        trailingContent = {
                            TextButton(
                                onClick = {
                                    if (profile.hasPin) {
                                        pending = profile
                                        pin = ""
                                    } else {
                                        onSelect(profile, null)
                                    }
                                },
                                enabled = !profile.isCurrent && !switching,
                                modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                            ) { Text(if (profile.isCurrent) "In use" else "Use") }
                        },
                    )
                    HorizontalDivider()
                }
                item { LaunchedEffect(Unit) { runCatching { first.requestFocus() } } }
            }
        }
        pending?.let { profile ->
            item {
                Spacer(Modifier.height(16.dp))
                Text("PIN for ${profile.name}")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PinField(pin, { pin = it }, { onSelect(profile, pin) })
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = { onSelect(profile, pin) }, enabled = pin.isNotEmpty() && !switching) { Text("Continue") }
                }
            }
        }
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
    }
}

/**
 * The profile popup opened from the Halko logo at the top of the TV side menu: every profile as an avatar (the
 * active one marked), a PIN box for protected profiles, and shortcuts to add or manage profiles.
 */
@Composable
fun ProfileSwitcherDialog(
    profiles: List<Profile>,
    activeId: String,
    error: String?,
    onChoose: (Profile, String?) -> Unit,
    onAdd: () -> Unit,
    onManage: () -> Unit,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pending by remember { mutableStateOf<Profile?>(null) }
    var pin by remember { mutableStateOf("") }
    val active = remember { FocusRequester() }
    val pinFocus = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .background(MaterialTheme.colorScheme.surface, androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Who's watching?", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(20.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(profiles, key = { it.id }) { profile ->
                    val index = profiles.indexOf(profile)
                    val isActive = profile.id == activeId
                    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    Card(
                        interactionSource = interaction,
                        onClick = {
                            onClearError()
                            when {
                                isActive -> onDismiss()
                                profile.pinHash == null -> onChoose(profile, null)
                                else -> {
                                    pending = profile
                                    pin = ""
                                }
                            }
                        },
                        colors = CardDefaults.cardColors(
                            containerColor = if (isActive) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                        ),
                        modifier = (if (isActive) Modifier.focusRequester(active) else Modifier).then(
                            if (focused) {
                                Modifier.border(2.dp, tv.halko.app.ui.theme.HalkoColors.Focus, CardDefaults.shape)
                            } else {
                                Modifier
                            },
                        ),
                    ) {
                        Column(Modifier.padding(12.dp).width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            ProfileAvatar(profile, 56.dp)
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(profile.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                if (profile.pinHash != null) {
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.Rounded.Lock, contentDescription = "PIN", modifier = Modifier.size(12.dp))
                                }
                            }
                            Text(
                                when {
                                    isActive -> "Watching"
                                    profile.isKids -> "Kids"
                                    else -> " "
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            pending?.let { profile ->
                Spacer(Modifier.height(16.dp))
                Text("Enter the PIN for ${profile.name}", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PinField(pin, { pin = it }, { onChoose(profile, pin) }, Modifier.focusRequester(pinFocus))
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = { onChoose(profile, pin) }, enabled = pin.length == 4) { Text("Continue") }
                }
                LaunchedEffect(profile) { runCatching { pinFocus.requestFocus() } }
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onAdd) { Text("Add profile") }
                OutlinedButton(onClick = onManage) { Text("Manage profiles") }
            }
        }
    }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { active.requestFocus() }
    }
}
