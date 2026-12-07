// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Test

class FormValuesSaverTest {
    private val scope = SaverScope { true }

    @Test
    fun `typed values are kept, passwords are not`() {
        val saver = formValuesSaver(secret = setOf("password"))
        val values = mutableStateMapOf("url" to "http://192.168.1.20:8080", "username" to "Den", "password" to "example")
        val saved = with(saver) { scope.save(values) }!!
        assertEquals(mapOf("url" to "http://192.168.1.20:8080", "username" to "Den"), saved.toMap())
        val restored = saver.restore(saved)!!
        assertEquals(mapOf("url" to "http://192.168.1.20:8080", "username" to "Den"), restored.toMap())
        assertEquals(null, restored["password"])
    }
}
