// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package tv.halko.app.ui.home

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.ui.home.HomeViewModel.Companion.awaitFirstScreen

/** What the launch screen waits for once Home has its first rows. */
class FirstScreenTest {

    private val rowsOnly = HomeUiState.Content(sections = emptyList(), failedSourceCount = 0, featuredPending = true)
    private val whole = rowsOnly.copy(featuredPending = false)

    @Test
    fun `waits for the featured title and then its pictures`() = runTest {
        val state = MutableStateFlow<HomeUiState>(rowsOnly)
        val warmed = mutableListOf<HomeUiState.Content>()
        launch { delay(700); state.value = whole }
        awaitFirstScreen(state, rowsOnly, limitMs = 2_000) { warmed += it; delay(100) }
        assertEquals(800L, currentTime)
        assertEquals(listOf(rowsOnly, whole), warmed)
    }

    @Test
    fun `a featured title that never comes holds it no longer than the limit`() = runTest {
        awaitFirstScreen(MutableStateFlow(rowsOnly), rowsOnly, limitMs = 2_000) { }
        assertEquals(2_000L, currentTime)
    }

    @Test
    fun `pictures that never come hold it no longer than the limit`() = runTest {
        val state = MutableStateFlow<HomeUiState>(rowsOnly)
        launch { delay(700); state.value = whole }
        awaitFirstScreen(state, rowsOnly, limitMs = 2_000) { awaitCancellation() }
        assertEquals(2_000L, currentTime)
    }

    @Test
    fun `waits only for the pictures when no featured title is on its way`() = runTest {
        var warmed = 0
        awaitFirstScreen(MutableStateFlow(whole), whole, limitMs = 2_000) { warmed++; delay(100) }
        assertEquals(100L, currentTime)
        assertEquals(1, warmed)
    }

    @Test
    fun `a phone waits only for the pictures, as its Home holds the featured title's place`() = runTest {
        val warmed = mutableListOf<HomeUiState.Content>()
        awaitFirstScreen(MutableStateFlow(rowsOnly), rowsOnly, limitMs = 2_000, featured = false) { warmed += it; delay(100) }
        assertEquals(100L, currentTime)
        assertEquals(listOf(rowsOnly), warmed)
    }

    @Test
    fun `stops waiting when Home no longer has anything to show`() = runTest {
        val state = MutableStateFlow<HomeUiState>(rowsOnly)
        launch { delay(300); state.value = HomeUiState.NoSources }
        awaitFirstScreen(state, rowsOnly, limitMs = 2_000) { }
        assertEquals(300L, currentTime)
    }
}
