// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.ui.live.SettingRow

class SettingSwitchTest {
    @Test
    fun `an on or off row is a switch on the phone, and nothing else is`() {
        assertEquals(true, switchState(SettingRow("Channel numbers", "On")))
        assertEquals(false, switchState(SettingRow("Reconnect", "Off")))
        assertEquals(true, switchState(SettingRow("Show in lists and the guide", "Shown")))
        assertEquals(false, switchState(SettingRow("Show in lists and the guide", "Hidden")))
        // A row with more than two values, a sub-page or a text field keeps its value as text.
        assertEquals(null, switchState(SettingRow("Buffer size", "Large")))
        assertEquals(null, switchState(SettingRow("Guide layout", "Grid")))
        assertEquals(null, switchState(SettingRow("Sports", "On", children = emptyList())))
    }

    @Test
    fun `a row that is off but has places to choose opens its list, not a switch`() {
        val off = tv.halko.app.ui.live.settingChoices(listOf("Off", "Top left", "Top right"), "Off", { it }) {}
        assertEquals(null, switchState(SettingRow("Quality badge", "Off", choices = off)))
    }

    @Test
    fun `a row that asks first is never a switch, even when its value reads Hidden`() {
        // A channel whose only change is being hidden: its reset row's summary is "Hidden".
        val ask = tv.halko.app.ui.live.SettingConfirm("Reset BBC One?", "Its changes are lost.", "Reset")
        assertEquals(null, switchState(SettingRow("Reset to the playlist's name and number", "Hidden", confirm = ask)))
    }

    @Test
    fun `a row that opens its own page shows its value, not a switch`() {
        // Manage channels: each channel reads Shown or Hidden, and a tap opens that channel's page.
        assertEquals(null, switchState(SettingRow("101  BBC One", "Shown", opens = true)))
    }
}
