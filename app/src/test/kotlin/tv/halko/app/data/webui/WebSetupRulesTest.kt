// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.webui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSetupRulesTest {
    private val saved = "http://192.168.1.20:5055"

    @Test fun aNewAddressWithoutItsKeyIsRefused() {
        assertTrue(keyNeededAgain(savedUrl = saved, newUrl = "http://198.51.100.7:5055", sentKey = null))
        assertTrue(keyNeededAgain(savedUrl = saved, newUrl = "http://198.51.100.7:5055", sentKey = "  "))
        // Nothing saved before: a first address needs a key too.
        assertTrue(keyNeededAgain(savedUrl = null, newUrl = saved, sentKey = null))
    }

    @Test fun theSameAddressKeepsTheSavedKey() {
        assertFalse(keyNeededAgain(savedUrl = saved, newUrl = saved, sentKey = null))
        assertFalse(keyNeededAgain(savedUrl = saved, newUrl = " HTTP://192.168.1.20:5055/ ", sentKey = null))
    }

    @Test fun aKeySentWithTheAddressIsFine() {
        assertFalse(keyNeededAgain(savedUrl = saved, newUrl = "http://198.51.100.7:5055", sentKey = "new-key"))
    }

    @Test fun clearingTheAddressNeedsNoKey() {
        assertFalse(keyNeededAgain(savedUrl = saved, newUrl = "", sentKey = null))
        assertFalse(keyNeededAgain(savedUrl = saved, newUrl = null, sentKey = null))
    }
}
