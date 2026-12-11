// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.SourceId

class UpdatedChannelsTest {
    private val den = SourceId("den")

    private fun channel(id: String, name: String = "News", number: Int? = null, playlist: SourceId = den) =
        Channel(playlist = playlist, id = id, number = number, name = name)

    @Test
    fun theSameIdIsTheSameChannelEvenRenamed() {
        val now = channel("a", name = "News HD")
        assertEquals(now, UpdatedChannels(listOf(now)).find(channel("a")))
    }

    @Test
    fun aChannelWhoseAddressChangedIsFoundByName() {
        val now = channel("http://192.168.1.20/new")
        assertEquals(now, UpdatedChannels(listOf(now)).find(channel("http://192.168.1.20/old")))
    }

    @Test
    fun channelsThatShareANameAreToldApartByNumber() {
        val second = channel("c", number = 2)
        assertEquals(second, UpdatedChannels(listOf(channel("b", number = 1), second)).find(channel("old", number = 2)))
    }

    @Test
    fun aGuessIsNeverMade() {
        val updated = UpdatedChannels(listOf(channel("b", number = 1), channel("c", number = 1)))
        assertNull(updated.find(channel("old", number = 1)))
        assertNull(UpdatedChannels(listOf(channel("a", playlist = SourceId("other")))).find(channel("old")))
    }
}
