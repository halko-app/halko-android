// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Anchor
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Castle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CrueltyFree
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.EmojiNature
import androidx.compose.material.icons.rounded.Icecream
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.LocalPizza
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Sailing
import androidx.compose.material.icons.rounded.SportsBasketball
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.halko.app.core.model.Profile
import tv.halko.app.data.profiles.ProfileColours
import tv.halko.app.data.profiles.ProfileIcon
import tv.halko.app.data.profiles.ProfilePicture
import tv.halko.app.ui.theme.focusRing
import tv.halko.app.ui.tv.TvSafeVertical

/** The dark ink every picture and letter is drawn in, on the light profile colours. */
private val Ink = Color(0xFF0E1116)

fun ProfilePicture.vector(): ImageVector = when (this) {
    ProfilePicture.PAW -> Icons.Rounded.Pets
    ProfilePicture.RABBIT -> Icons.Rounded.CrueltyFree
    ProfilePicture.BEE -> Icons.Rounded.EmojiNature
    ProfilePicture.TREE -> Icons.Rounded.Park
    ProfilePicture.FLOWER -> Icons.Rounded.LocalFlorist
    ProfilePicture.LEAF -> Icons.Rounded.Eco
    ProfilePicture.SUN -> Icons.Rounded.WbSunny
    ProfilePicture.MOON -> Icons.Rounded.DarkMode
    ProfilePicture.STAR -> Icons.Rounded.Star
    ProfilePicture.BOLT -> Icons.Rounded.Bolt
    ProfilePicture.ROCKET -> Icons.Rounded.RocketLaunch
    ProfilePicture.BOAT -> Icons.Rounded.Sailing
    ProfilePicture.BIKE -> Icons.AutoMirrored.Rounded.DirectionsBike
    ProfilePicture.BALL -> Icons.Rounded.SportsSoccer
    ProfilePicture.BASKETBALL -> Icons.Rounded.SportsBasketball
    ProfilePicture.MUSIC -> Icons.Rounded.MusicNote
    ProfilePicture.PALETTE -> Icons.Rounded.Palette
    ProfilePicture.ICE_CREAM -> Icons.Rounded.Icecream
    ProfilePicture.CAKE -> Icons.Rounded.Cake
    ProfilePicture.PIZZA -> Icons.Rounded.LocalPizza
    ProfilePicture.ANCHOR -> Icons.Rounded.Anchor
    ProfilePicture.DIAMOND -> Icons.Rounded.Diamond
    ProfilePicture.CASTLE -> Icons.Rounded.Castle
    ProfilePicture.GAME -> Icons.Rounded.SportsEsports
}

private fun colourOf(index: Int) = Color(ProfileColours[index.coerceIn(ProfileColours.indices)])

/** A Halko profile's icon: its picture on its colour, or (without one) the first letter of its name. */
@Composable
fun ProfileAvatar(profile: Profile, size: Dp, modifier: Modifier = Modifier) {
    IconCircle(ProfileIcon.parse(profile.avatar), profile.name, size, modifier)
}

@Composable
fun IconCircle(icon: ProfileIcon?, name: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).background(colourOf(icon?.colour ?: 0), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Icon(icon.picture.vector(), contentDescription = null, tint = Ink, modifier = Modifier.size(size * 0.56f))
        } else {
            Text(name.take(1).uppercase(), fontSize = (size.value / 2.4f).sp, fontWeight = FontWeight.Bold, color = Ink)
        }
    }
}

/**
 * Choosing a profile's icon: the icon as it will look, a line of colours, then the pictures in lines. Works by touch
 * and with a remote (every choice is focusable, with the focus ring the app uses; the chosen ones carry a tick).
 */
@Composable
fun ProfileIconPicker(icon: ProfileIcon, name: String, onChange: (ProfileIcon) -> Unit, firstFocus: FocusRequester? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconCircle(icon, name, 72.dp)
        Spacer(Modifier.height(16.dp))
        // As many whole 48 dp cells in a line as the dialog's width holds (a phone held upright takes four), so every
        // choice can be reached; a TV keeps its usual lines.
        BoxWithConstraints {
            val colourColumns = pickerColumns(maxWidth.value, COLOURS_PER_LINE)
            val pictureColumns = pickerColumns(maxWidth.value, PICTURES_PER_LINE)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Column(verticalArrangement = Arrangement.spacedBy(PICK_GAP_DP.dp)) {
                    ProfileColours.indices.chunked(colourColumns).forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(PICK_GAP_DP.dp)) {
                            line.forEach { c ->
                                PickCell(
                                    selected = icon.colour == c,
                                    label = "Colour ${c + 1}",
                                    onClick = { onChange(icon.copy(colour = c)) },
                                    modifier = Modifier.size(PICK_CELL_DP.dp)
                                        .then(if (c == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier),
                                ) { Box(Modifier.size(28.dp).background(colourOf(c), CircleShape)) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(PICK_GAP_DP.dp)) {
                    pictureLines(pictureColumns).forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(PICK_GAP_DP.dp)) {
                            line.forEach { p ->
                                PickCell(
                                    selected = icon.picture == p,
                                    label = p.label,
                                    onClick = { onChange(icon.copy(picture = p)) },
                                    modifier = Modifier.size(PICK_CELL_DP.dp),
                                ) {
                                    Box(Modifier.size(36.dp).background(colourOf(icon.colour), CircleShape), contentAlignment = Alignment.Center) {
                                        Icon(p.vector(), contentDescription = null, tint = Ink, modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A choice's touch target, and the gap between choices, in dp. */
internal const val PICK_CELL_DP = 48
internal const val PICK_GAP_DP = 8

/** How many [PICK_CELL_DP] cells fit in a line [availableDp] wide, at least one and at most [most]. */
internal fun pickerColumns(availableDp: Float, most: Int): Int =
    ((availableDp + PICK_GAP_DP) / (PICK_CELL_DP + PICK_GAP_DP)).toInt().coerceIn(1, most)

/** The pictures in lines of [columns]. */
internal fun pictureLines(columns: Int): List<List<ProfilePicture>> = ProfilePicture.entries.chunked(columns)

private const val PICTURES_PER_LINE = 6
private const val COLOURS_PER_LINE = 5

/**
 * One choice in the picker. Chosen and focused look different, so both can be read at once: the chosen one carries a
 * tick in the accent colour, and the focused one gets the app's focus ring and lift.
 */
@Composable
private fun PickCell(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** False when the content draws its own tick, where the cell's corner would fall on text. */
    showTick: Boolean = true,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .focusRing(RoundedCornerShape(50), lift = 1.1f)
            .padding(4.dp)
            // No second focus or press layer: it is a square, and its corners showed outside the ring and the round choice.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (selected && showTick) ChosenTick(Modifier.align(Alignment.BottomEnd))
    }
}

/** The tick on a chosen colour, picture or profile. */
@Composable
private fun ChosenTick(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(16.dp)
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            .padding(1.dp)
            .background(tv.halko.app.ui.theme.HalkoColors.Primary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Check, contentDescription = null, tint = tv.halko.app.ui.theme.HalkoColors.OnPrimary, modifier = Modifier.size(12.dp))
    }
}

/** Changing an existing profile's icon, from Settings › Profiles. */
@Composable
fun ProfileIconDialog(profile: Profile, onSave: (ProfileIcon) -> Unit, onDismiss: () -> Unit) {
    var icon by remember(profile.id) { mutableStateOf(ProfileIcon.parse(profile.avatar) ?: ProfileIcon(ProfilePicture.STAR, 0)) }
    val first = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                // Taller than a TV screen (540 dp) or a phone on its side: it scrolls, and focus brings each choice and
                // the buttons into view.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Icon for ${profile.name}", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            ProfileIconPicker(icon, profile.name, { icon = it }, firstFocus = first)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                Button(onClick = { onSave(icon) }) { Text("Save") }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/**
 * Changing profile icons on a TV, where the profile rows already act on OK: the profiles along the top, the chosen
 * one's icon to change below. Starts on [start], or the first profile. A pick is only a pick until Save: it can be made
 * for several profiles, Save keeps them all, and Cancel (or Back) keeps none.
 */
@Composable
fun ProfileIconsDialog(profiles: List<Profile>, start: String?, onSave: (Profile, ProfileIcon) -> Unit, onDismiss: () -> Unit) {
    if (profiles.isEmpty()) return
    var chosenId by remember { mutableStateOf(start ?: profiles.first().id) }
    val profile = profiles.firstOrNull { it.id == chosenId } ?: profiles.first()
    // Icons picked in this dialog and not saved yet, by profile id.
    val picks = remember { mutableStateMapOf<String, ProfileIcon>() }
    val icon = picks[profile.id] ?: ProfileIcon.parse(profile.avatar) ?: ProfileIcon(ProfilePicture.STAR, 0)
    val first = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                // Kept inside the screen's safe area, clear of the top and bottom edges.
                .padding(vertical = TvSafeVertical)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                // Taller than a TV screen (540 dp): it scrolls, and focus brings each choice and the buttons into view.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Profile icons", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                profiles.forEachIndexed { i, p ->
                    PickCell(
                        selected = p.id == profile.id,
                        label = p.name,
                        onClick = { chosenId = p.id },
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        showTick = false,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 6.dp)) {
                            // The tick sits on the picture's corner, not on the end of the name below it.
                            Box {
                                ProfileAvatar(picks[p.id]?.let { p.copy(avatar = it.encode()) } ?: p, 36.dp)
                                if (p.id == profile.id) ChosenTick(Modifier.align(Alignment.BottomEnd))
                            }
                            Text(p.name, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            ProfileIconPicker(icon, profile.name, { picks[profile.id] = it })
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // The TV's own buttons: focus fills them, so it can be seen from the sofa.
                tv.halko.app.ui.theme.TvOutlinedButton(onClick = onDismiss) { androidx.tv.material3.Text("Cancel") }
                tv.halko.app.ui.theme.TvButton(
                    onClick = {
                        profiles.forEach { p -> picks[p.id]?.let { onSave(p, it) } }
                        onDismiss()
                    },
                ) { androidx.tv.material3.Text("Save") }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}
