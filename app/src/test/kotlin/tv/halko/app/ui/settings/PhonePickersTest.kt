// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.halko.app.data.settings.HomeLayout
import tv.halko.app.data.settings.SettingsRepository
import tv.halko.app.data.smart.SmartList
import tv.halko.app.ui.live.SettingRow
import java.io.File

/** Settings with more than two values give the phone a list to pick from, so a tap never steps past the one wanted. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhonePickersTest {
    @get:Rule val folder = TemporaryFolder()

    /** The store works on the calling thread, so a pick is saved before it returns and nothing outlives the test. */
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())
    private lateinit var settings: SettingsRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        settings = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") })
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        scope.cancel()
    }

    @Test
    fun `featured titles offers each count and saves the one picked`() = runBlocking {
        val vm = AppearanceSettingsViewModel(settings)
        val row = vm.homeRows(HomeLayout().copy(featured = true, featuredCount = 10)) {}.first { it.title == "Featured titles" }
        val choices = requireNotNull(row.choices) { "Featured titles has no list" }
        assertEquals(listOf("5", "10", "15", "20"), choices.map { it.label })
        assertEquals(listOf("10"), choices.filter { it.chosen }.map { it.label })

        choices.first { it.label == "20" }.pick()
        withTimeout(5_000) { settings.homeLayout.first { it.featuredCount == 20 } }
        Unit
    }

    @Test
    fun `every smart list rule with fixed values offers them as a list`() = runBlocking {
        val list = SmartList("a1", "Late films", decade = 1990)
        settings.updateSmartLists { listOf(list) }
        val vm = SmartListsViewModel(settings, flowOf(0), { emptyList() }, { emptyList<String>() to emptyList() }, emptyFlow())
        val state = SmartListsState(lists = listOf(list), servers = listOf("s1" to "Den", "s2" to "Media box"))
        val page = vm.row(state, HomeLayout()).children!!.first { it.title == "Late films" }.children!!

        val stepping = listOf(
            "Films or shows", "Watched", "Decade", "Released", "Lowest score", "Longest film", "Added", "Server",
            "Resolution", "HDR", "Sorted by", "Titles in the row",
        )
        stepping.forEach { title -> assertNotNull("$title has no list", page.row(title).choices) }

        val decade = page.row("Decade").choices!!
        assertEquals("Any", decade.first().label)
        assertEquals(listOf("1990s"), decade.filter { it.chosen }.map { it.label })
        assertEquals(listOf("All", "Den", "Media box"), page.row("Server").choices!!.map { it.label })

        decade.first { it.label == "1970s" }.pick()
        withTimeout(5_000) { settings.smartLists.first { it.single().decade == 1970 } }
        Unit
    }

    private fun List<SettingRow>.row(title: String) = first { it.title == title }
}
