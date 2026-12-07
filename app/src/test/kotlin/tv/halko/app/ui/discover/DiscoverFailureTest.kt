// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.discover

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.discover.TmdbHttpException
import java.io.IOException

class DiscoverFailureTest {

    @Test
    fun aRejectedKeyPointsAtTheKey() {
        assertTrue("TMDB key" in discoverFailureMessage(TmdbHttpException(401)))
    }

    @Test
    fun aNetworkFailureDoesNotBlameTheKey() {
        val message = discoverFailureMessage(IOException("timeout"))
        assertFalse("key" in message)
        assertTrue("connection" in message)
    }

    @Test
    fun aServerErrorDoesNotBlameTheKey() {
        assertFalse("key" in discoverFailureMessage(TmdbHttpException(503)))
    }
}
