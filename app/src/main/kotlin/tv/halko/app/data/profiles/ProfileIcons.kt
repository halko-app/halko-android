// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.profiles

import tv.halko.app.core.model.Profile

/** The pictures a profile can wear. Names are stored, so never rename one; add new ones at the end. */
enum class ProfilePicture(val label: String) {
    PAW("Paw"),
    RABBIT("Rabbit"),
    BEE("Bee"),
    TREE("Tree"),
    FLOWER("Flower"),
    LEAF("Leaf"),
    SUN("Sun"),
    MOON("Moon"),
    STAR("Star"),
    BOLT("Lightning"),
    ROCKET("Rocket"),
    BOAT("Boat"),
    BIKE("Bike"),
    BALL("Ball"),
    BASKETBALL("Basketball"),
    MUSIC("Music"),
    PALETTE("Paint"),
    ICE_CREAM("Ice cream"),
    CAKE("Cake"),
    PIZZA("Pizza"),
    ANCHOR("Anchor"),
    DIAMOND("Diamond"),
    CASTLE("Castle"),
    GAME("Game"),
}

/**
 * The colours behind a profile's picture: light and saturated, so the dark picture on them reads at every size.
 * Stored by position, so never reorder them; add new ones at the end.
 */
val ProfileColours: List<Long> = listOf(
    0xFF7CC4FA, // blue
    0xFFF2A541, // amber
    0xFF8BD17C, // green
    0xFFE58CC4, // pink
    0xFFB49CF2, // violet
    0xFF6ED3C5, // teal
    0xFFF28B82, // coral
    0xFFFFD866, // yellow
    0xFFA7C7E7, // slate
    0xFFC5E17A, // lime
)

/** A profile's icon: a picture on a colour ([colour] is an index into [ProfileColours]). */
data class ProfileIcon(val picture: ProfilePicture, val colour: Int) {
    /** What [Profile.avatar] holds: "pic:ROCKET:3". */
    fun encode(): String = "$PREFIX${picture.name}:$colour"

    companion object {
        private const val PREFIX = "pic:"

        /** The icon stored in [avatar], or null when there is none or it can't be read. */
        fun parse(avatar: String?): ProfileIcon? {
            if (avatar == null || !avatar.startsWith(PREFIX)) return null
            val parts = avatar.removePrefix(PREFIX).split(':')
            if (parts.size != 2) return null
            val picture = ProfilePicture.entries.firstOrNull { it.name == parts[0] } ?: return null
            val colour = parts[1].toIntOrNull()?.takeIf { it in ProfileColours.indices } ?: return null
            return ProfileIcon(picture, colour)
        }

        /**
         * A new icon for the profile [seed] (its id), unlike every icon in [taken] where it can be: first a picture
         * nobody has, then a colour nobody has. The choice among the free ones follows [seed], so it is stable.
         */
        fun generate(seed: String, taken: Collection<ProfileIcon>): ProfileIcon {
            val hash = seed.fold(7) { h, c -> h * 31 + c.code } and Int.MAX_VALUE
            val pictures = ProfilePicture.entries.filter { p -> taken.none { it.picture == p } }.ifEmpty { ProfilePicture.entries }
            val colours = ProfileColours.indices.filter { c -> taken.none { it.colour == c } }.ifEmpty { ProfileColours.indices.toList() }
            return ProfileIcon(pictures[hash % pictures.size], colours[(hash / pictures.size) % colours.size])
        }

        /**
         * [profiles] with an icon each: those without one (made before icons, or unreadable) get one unlike the
         * rest, in list order. Profiles that already have one keep it.
         */
        fun fillMissing(profiles: List<Profile>): List<Profile> {
            val taken = profiles.mapNotNullTo(ArrayList()) { parse(it.avatar) }
            return profiles.map { profile ->
                if (parse(profile.avatar) != null) {
                    profile
                } else {
                    val icon = generate(profile.id, taken)
                    taken += icon
                    profile.copy(avatar = icon.encode())
                }
            }
        }
    }
}
