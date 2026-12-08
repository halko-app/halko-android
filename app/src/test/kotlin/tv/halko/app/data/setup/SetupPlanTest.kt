// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupPlanTest {

    private fun SetupRun.walk(): List<SetupStep> = generateSequence(this) { it.next() }.map { it.current }.toList()

    @Test
    fun opensByItselfOnlyOnAFirstRun() {
        assertTrue(SetupPlan.showOnStart(done = false, SetupFacts()))
        assertFalse(SetupPlan.showOnStart(done = true, SetupFacts()))
        // An install from before set-up existed, with a server, never sees it.
        assertFalse(SetupPlan.showOnStart(done = false, SetupFacts(sources = mapOf(SetupKind.PLEX to listOf("Den")))))
        assertFalse(SetupPlan.showOnStart(done = false, SetupFacts(sources = mapOf(SetupKind.PLAYLIST to listOf("Lounge")))))
    }

    @Test
    fun tickedKindsComeServersFirstThenThePlaylist() {
        val run = SetupPlan.firstRun().next()!!.ticked(setOf(SetupKind.PLAYLIST, SetupKind.JELLYFIN, SetupKind.PLEX))
        assertEquals(SetupStep.Source(SetupKind.PLEX), run.current)
        assertEquals(
            listOf(
                SetupStep.Source(SetupKind.PLEX),
                SetupStep.Source(SetupKind.JELLYFIN),
                SetupStep.Source(SetupKind.PLAYLIST),
                SetupStep.People,
                SetupStep.Services,
                SetupStep.Finish,
            ),
            run.walk(),
        )
    }

    @Test
    fun nothingYetGoesStraightToServices() {
        val run = SetupPlan.firstRun().next()!!.ticked(emptySet())
        assertEquals(listOf(SetupStep.Services, SetupStep.Finish), run.walk())
    }

    @Test
    fun tickingAgainReplacesTheEarlierAnswer() {
        val have = SetupPlan.firstRun().next()!!
        val once = have.ticked(setOf(SetupKind.PLEX, SetupKind.SILO))
        val again = once.back().back().ticked(setOf(SetupKind.EMBY))
        assertEquals(listOf(SetupStep.Source(SetupKind.EMBY), SetupStep.People, SetupStep.Services, SetupStep.Finish), again.walk())
    }

    @Test
    fun stepCountLeavesOutWelcome() {
        val run = SetupPlan.firstRun()
        assertNull(run.position())
        val ticked = run.next()!!.ticked(setOf(SetupKind.PLEX))
        // Have, Plex, People, Services, Finish.
        assertEquals(2 to 5, ticked.position())
        assertEquals(1 to 5, ticked.back().position())
    }

    @Test
    fun aSingleStepEndsAfterItself() {
        val run = SetupPlan.single(ChecklistItem.SERVICES)!!
        assertEquals(SetupStep.Services, run.current)
        assertNull(run.position())
        assertNull(run.next())
        assertNull(SetupPlan.single(ChecklistItem.TMDB))
    }

    @Test
    fun theServersRowAsksWhatYouHaveThenOnlyThose() {
        val run = SetupPlan.single(ChecklistItem.SERVERS)!!.ticked(setOf(SetupKind.SILO))
        assertEquals(listOf(SetupStep.Source(SetupKind.SILO), SetupStep.People, SetupStep.Services), run.walk())
    }

    @Test
    fun everyStepSkipsWelcome() {
        assertEquals(SetupStep.Have, SetupPlan.everyStep().current)
    }

    @Test
    fun checklistSaysWhatIsSet() {
        val facts = SetupFacts(
            sources = mapOf(SetupKind.PLEX to listOf("Den"), SetupKind.JELLYFIN to listOf("Media box")),
            profileName = "Alex",
            servicesChosen = 4,
            tmdbKey = true,
        )
        val rows = SetupPlan.checklist(facts).associateBy { it.item }
        assertEquals("Den, Media box", rows.getValue(ChecklistItem.SERVERS).value)
        assertEquals(SetupPlan.NOT_SET, rows.getValue(ChecklistItem.PLAYLIST).value)
        assertFalse(rows.getValue(ChecklistItem.PLAYLIST).done)
        assertEquals("4 chosen", rows.getValue(ChecklistItem.SERVICES).value)
        assertEquals("Set", rows.getValue(ChecklistItem.TMDB).value)
        assertEquals(SetupPlan.NOT_SET, rows.getValue(ChecklistItem.SYNC).value)
    }

    @Test
    fun missingKeysSayWhatStaysOff() {
        val none = SetupPlan.missingKeys(SetupFacts())
        assertEquals(listOf(ChecklistItem.TMDB, ChecklistItem.SYNC), none.map { it.item })
        assertTrue(none.first().detail.startsWith("Without a TMDB key"))
        val withKey = SetupPlan.missingKeys(SetupFacts(tmdbKey = true, syncOn = true))
        assertTrue(withKey.isEmpty())
        // A set row says what it is for, not what is missing.
        val set = SetupPlan.checklist(SetupFacts(tmdbKey = true)).first { it.item == ChecklistItem.TMDB }
        assertEquals(ChecklistItem.TMDB.summary, set.detail)
    }

    @Test
    fun summaryListsWhatWasSet() {
        val facts = SetupFacts(
            sources = mapOf(SetupKind.PLEX to listOf("Den", "Media box"), SetupKind.PLAYLIST to listOf("Lounge")),
            profileName = "Alex",
            servicesChosen = 1,
        )
        assertEquals("Den and Media box · Lounge · watching as Alex · 1 service", SetupPlan.summary(facts))
        assertEquals("watching as Me", SetupPlan.summary(SetupFacts()))
        assertEquals("Den, Media box and Loft", SetupPlan.names(listOf("Den", "Media box", "Loft")))
    }

    @Test
    fun factoryKindsMapToTheList() {
        assertEquals(SetupKind.PLAYLIST, SetupKind.of("xtream"))
        assertEquals(SetupKind.PLAYLIST, SetupKind.of("m3u"))
        assertEquals(SetupKind.EMBY, SetupKind.of("emby"))
        assertNull(SetupKind.of("something-else"))
    }

    @Test
    fun `going back to What do you have keeps what was ticked`() {
        val run = SetupPlan.firstRun()
        val atHave = generateSequence(run) { it.next() }.first { it.current == SetupStep.Have }
        assertEquals(emptySet<SetupKind>(), atHave.tickedKinds)
        val ticked = atHave.ticked(setOf(SetupKind.PLEX, SetupKind.PLAYLIST))
        assertEquals(setOf(SetupKind.PLEX, SetupKind.PLAYLIST), ticked.back().tickedKinds)
        assertEquals(SetupStep.Have, ticked.back().current)
    }
}
