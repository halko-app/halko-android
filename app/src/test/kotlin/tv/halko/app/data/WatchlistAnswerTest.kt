// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchlistAnswerTest {
    private val unused = WatchlistAnswer.NotUsed

    @Test fun onTheServersListOnly() =
        assertEquals(true, watchlistAnswer(WatchlistAnswer.Read(true), WatchlistAnswer.Read(false)))

    @Test fun onTheServicesListOnly() =
        assertEquals(true, watchlistAnswer(WatchlistAnswer.Read(false), WatchlistAnswer.Read(true)))

    @Test fun onNeither() =
        assertEquals(false, watchlistAnswer(WatchlistAnswer.Read(false), WatchlistAnswer.Read(false)))

    @Test fun onlyOneListInUse() {
        assertEquals(false, watchlistAnswer(WatchlistAnswer.Read(false), unused))
        assertEquals(true, watchlistAnswer(unused, WatchlistAnswer.Read(true)))
    }

    @Test fun noListInUse() = assertEquals(null, watchlistAnswer(unused, unused))

    @Test fun aFailedReadIsUnknownUnlessTheOtherSaysYes() {
        assertEquals(null, watchlistAnswer(WatchlistAnswer.Failed, WatchlistAnswer.Read(false)))
        assertEquals(null, watchlistAnswer(WatchlistAnswer.Read(false), WatchlistAnswer.Failed))
        assertEquals(true, watchlistAnswer(WatchlistAnswer.Failed, WatchlistAnswer.Read(true)))
        assertEquals(null, watchlistAnswer(WatchlistAnswer.Failed, unused))
    }
}
