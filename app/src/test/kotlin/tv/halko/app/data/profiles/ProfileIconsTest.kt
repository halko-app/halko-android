// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.profiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.Profile

class ProfileIconsTest {
    @Test
    fun `an icon survives being stored and read back`() {
        val icon = ProfileIcon(ProfilePicture.ROCKET, 3)
        assertEquals("pic:ROCKET:3", icon.encode())
        assertEquals(icon, ProfileIcon.parse(icon.encode()))
    }

    @Test
    fun `anything else stored reads as no icon`() {
        assertNull(ProfileIcon.parse(null))
        assertNull(ProfileIcon.parse("https://example.com/me.png"))
        assertNull(ProfileIcon.parse("pic:UNICORN:1"))
        assertNull(ProfileIcon.parse("pic:ROCKET:99"))
        assertNull(ProfileIcon.parse("pic:ROCKET"))
    }

    @Test
    fun `the same profile always gets the same icon`() {
        assertEquals(ProfileIcon.generate("abc", emptyList()), ProfileIcon.generate("abc", emptyList()))
    }

    @Test
    fun `a new icon is unlike the ones taken while there are free pictures and colours`() {
        val taken = mutableListOf<ProfileIcon>()
        repeat(ProfileColours.size) { i ->
            val icon = ProfileIcon.generate("profile-$i", taken)
            assertEquals(false, taken.any { it.picture == icon.picture })
            assertEquals(false, taken.any { it.colour == icon.colour })
            taken += icon
        }
    }

    @Test
    fun `when every picture is taken one is still given`() {
        val taken = ProfilePicture.entries.mapIndexed { i, p -> ProfileIcon(p, i % ProfileColours.size) }
        assertNotNull(ProfileIcon.generate("late", taken))
    }

    @Test
    fun `profiles without an icon get one, unlike the others, and the rest keep theirs`() {
        val kept = ProfileIcon(ProfilePicture.STAR, 0)
        val profiles = listOf(
            Profile("a", "Den", avatar = kept.encode()),
            Profile("b", "Media box"),
            Profile("c", "Kids", avatar = "broken"),
        )
        val filled = ProfileIcon.fillMissing(profiles)
        assertEquals(kept.encode(), filled[0].avatar)
        val icons = filled.map { ProfileIcon.parse(it.avatar)!! }
        assertEquals(3, icons.map { it.picture }.toSet().size)
        assertEquals(3, icons.map { it.colour }.toSet().size)
        assertNotEquals(icons[1], icons[2])
    }

    @Test
    fun `filling is stable once every profile has an icon`() {
        val once = ProfileIcon.fillMissing(listOf(Profile("a", "Den"), Profile("b", "Media box")))
        assertEquals(once, ProfileIcon.fillMissing(once))
    }
}
