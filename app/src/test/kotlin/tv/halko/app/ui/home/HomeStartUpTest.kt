// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package tv.halko.app.ui.home

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.data.HomeAggregator
import tv.halko.app.data.SourceRegistry

class HomeStartUpTest {

    @Test
    fun homeWaitsForTheSavedServersBeforeSayingThereAreNone() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            // At start-up the server list is empty until the saved servers have been read: that must not show the
            // welcome screen.
            val read = CompletableDeferred<Unit>()
            val home = HomeViewModel(SourceRegistry(), HomeAggregator(), serversRead = { read.await() })
            runCurrent()
            advanceTimeBy(1_000)
            assertEquals(HomeUiState.Loading, home.state.value)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
