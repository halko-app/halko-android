// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.smart

import org.junit.Assert.assertEquals
import org.junit.Test

/** A list kept to one server follows that server when its id changes on switching the server's user. */
class SmartListServerTest {
    @Test
    fun aListKeptToOneServerFollowsItsNewId() {
        val lists = listOf(
            SmartList(id = "1", name = "Den films", server = "silo:192.168.1.20:8090:p1"),
            SmartList(id = "2", name = "Everything"),
            SmartList(id = "3", name = "Media box", server = "jellyfin:media-box"),
        )

        val moved = SmartList.renameServer(lists, old = "silo:192.168.1.20:8090:p1", new = "silo:192.168.1.20:8090:p2")

        assertEquals(listOf("silo:192.168.1.20:8090:p2", null, "jellyfin:media-box"), moved.map { it.server })
        assertEquals(lists.map { it.copy(server = null) }, moved.map { it.copy(server = null) })
    }
}
