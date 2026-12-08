// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.Channel
import tv.halko.app.core.model.Programme
import tv.halko.app.core.model.SourceId
import tv.halko.app.ui.live.LiveMenuAction.DETAILS
import tv.halko.app.ui.live.LiveMenuAction.FAVOURITE
import tv.halko.app.ui.live.LiveMenuAction.HIDE
import tv.halko.app.ui.live.LiveMenuAction.OPEN_GUIDE
import tv.halko.app.ui.live.LiveMenuAction.REMIND
import tv.halko.app.ui.live.LiveMenuAction.WATCH
import tv.halko.app.ui.live.LiveMenuAction.WATCH_FROM_START

class LiveMenuChoicesTest {
    private fun actions(choices: List<LiveMenuChoice>) = choices.map { it.action }
    private fun labels(choices: List<LiveMenuChoice>) = choices.map { it.label }

    // Channel menu

    private val channel = ChannelMenuFacts(favourite = false, canStartOver = false, inGuide = false)

    @Test fun aChannelLeadsWithItsFavouriteSoHoldThenOkStillAddsIt() {
        assertEquals(listOf(FAVOURITE, OPEN_GUIDE, HIDE), actions(channelMenuChoices(channel)))
        assertEquals(listOf("Add to favourites", "Open the guide here", "Hide channel"), labels(channelMenuChoices(channel)))
    }

    @Test fun aFavouriteChannelOffersToRemoveIt() {
        assertEquals("Remove from favourites", labels(channelMenuChoices(channel.copy(favourite = true))).first())
    }

    @Test fun watchFromStartOnlyWhenTheProgrammeOnNowCanStartOver() {
        val got = channelMenuChoices(channel.copy(canStartOver = true))
        assertEquals(listOf(FAVOURITE, WATCH_FROM_START, OPEN_GUIDE, HIDE), actions(got))
        assertEquals("Watch from start", got[1].label)
    }

    @Test fun inTheGuideTheChannelMenuDoesNotOfferTheGuide() {
        assertEquals(listOf(FAVOURITE, HIDE), actions(channelMenuChoices(channel.copy(inGuide = true))))
    }

    @Test fun hidingAsksForASecondPressInPlace() {
        val got = channelMenuChoices(channel.copy(confirmHide = true))
        assertEquals(listOf(FAVOURITE, OPEN_GUIDE, HIDE), actions(got))
        assertEquals("Press again to hide", got.last().label)
    }

    @Test fun channelFactsReadCatchUpAndTheProgrammeOnNow() {
        // The channel's programme on now, as the list shows it.
        val on = Programme("e", 5_000, 20_000, "News")
        assertEquals(true, channelMenuFacts(ch(catchupDays = 3), on, favourite = false, inGuide = false).canStartOver)
        assertEquals(false, channelMenuFacts(ch(catchupDays = 0), on, favourite = false, inGuide = false).canStartOver)
        assertEquals(false, channelMenuFacts(ch(catchupDays = 3), null, favourite = false, inGuide = false).canStartOver)
    }

    // Programme menu

    private val day = 24 * 60 * 60_000L
    private val now = 100 * day
    private val live = Programme("e", now - 600_000, now + 600_000, "News", description = "The day's news.")
    private val past = Programme("e", now - 7_200_000, now - 3_600_000, "Film")
    private val future = Programme("e", now + 3_600_000, now + 7_200_000, "Quiz")

    private fun ch(catchupDays: Int = 0) = Channel(SourceId("p"), "1", 1, "Channel one", catchupDays = catchupDays)
    private fun facts(c: Channel, p: Programme, reminder: Boolean = false, favourite: Boolean = false) =
        programmeMenuFacts(c, p, now, reminder = reminder, channelFavourite = favourite)
    private fun programme(c: Channel, p: Programme, reminder: Boolean = false, favourite: Boolean = false) =
        programmeMenuChoices(facts(c, p, reminder, favourite))

    @Test fun aLiveProgrammeWatchesThenDetails() {
        val got = programme(ch(), live)
        assertEquals(listOf(WATCH, DETAILS), actions(got))
        assertEquals(listOf("Watch", "Details"), labels(got))
    }

    @Test fun aLiveProgrammeOnACatchUpChannelCanStartOver() {
        assertEquals(listOf(WATCH, WATCH_FROM_START, DETAILS), actions(programme(ch(catchupDays = 2), live)))
    }

    @Test fun aPastProgrammeInTheArchiveWatchesFromStart() {
        assertEquals(listOf(WATCH_FROM_START), actions(programme(ch(catchupDays = 2), past)))
    }

    @Test fun aPastProgrammeWithoutAnArchiveHasNoEntriesOfItsOwn() {
        assertEquals(emptyList<LiveMenuAction>(), actions(programme(ch(), past)))
    }

    @Test fun aPastProgrammeOlderThanTheArchiveCannotBeWatched() {
        val old = Programme("e", now - 3 * day, now - 3 * day + 3_600_000, "Old")
        assertEquals(emptyList<LiveMenuAction>(), actions(programme(ch(catchupDays = 2), old)))
    }

    @Test fun aFutureProgrammeRemindsOrCancels() {
        assertEquals(listOf(REMIND), actions(programme(ch(), future)))
        assertEquals("Remind me", labels(programme(ch(), future)).first())
        assertEquals("Cancel reminder", labels(programme(ch(), future, reminder = true)).first())
    }

    @Test fun detailsOnlyWithADescription() {
        assertEquals(listOf(REMIND, DETAILS), actions(programme(ch(), future.copy(description = "A quiz."))))
        assertEquals(listOf(REMIND), actions(programme(ch(), future.copy(description = "  "))))
    }

    // The programme menu's "This channel" section

    @Test fun underTheProgrammeThisChannelOffersTheFavouriteThenHide() {
        val got = programmeChannelChoices(facts(ch(), live))
        assertEquals(listOf(FAVOURITE, HIDE), actions(got))
        assertEquals(listOf("Add to favourites", "Hide channel"), labels(got))
        assertEquals("This channel", THIS_CHANNEL_HEADING)
    }

    @Test fun thisChannelAsksForASecondPressToHide() {
        assertEquals("Press again to hide", labels(programmeChannelChoices(facts(ch(), live).copy(confirmHide = true))).last())
    }

    @Test fun aFinishedProgrammeWithoutAnArchiveStillReachesItsChannel() {
        val got = programme(ch(), past) + programmeChannelChoices(facts(ch(), past))
        assertEquals(listOf(FAVOURITE, HIDE), actions(got))
        assertEquals(FAVOURITE, liveMenuFocus(actions(got), backFromDetails = false))
    }

    @Test fun theWholeProgrammeMenuKeepsToSixEntries() {
        val flags = listOf(false, true)
        for (live in flags) for (fromStart in flags) for (upcoming in flags) for (described in flags) {
            val f = ProgrammeMenuFacts(live, fromStart, upcoming, reminder = false, hasDescription = described, channelFavourite = false)
            val all = programmeMenuChoices(f) + programmeChannelChoices(f)
            assertTrue("${all.size} entries for $f", all.size <= 6)
            assertEquals(all.size, all.map { it.action }.toSet().size)
        }
    }

    // Focus

    @Test fun focusStartsOnTheFirstEntry() {
        assertEquals(WATCH, liveMenuFocus(listOf(WATCH, DETAILS, FAVOURITE), backFromDetails = false))
    }

    @Test fun backFromDetailsFocusesDetailsEvenWhenItIsTheFirstEntry() {
        assertEquals(DETAILS, liveMenuFocus(listOf(DETAILS, FAVOURITE), backFromDetails = true))
        assertEquals(DETAILS, liveMenuFocus(listOf(WATCH, DETAILS, FAVOURITE), backFromDetails = true))
    }

    @Test fun backFromDetailsAfterDetailsWentFocusesTheFirstEntry() {
        assertEquals(FAVOURITE, liveMenuFocus(listOf(FAVOURITE, HIDE), backFromDetails = true))
    }

    @Test fun anEmptyMenuHasNothingToFocus() {
        assertEquals(null, liveMenuFocus(emptyList(), backFromDetails = false))
    }

    @Test fun theGuideHintAlwaysMentionsTheMenu() {
        assertEquals("OK to watch  ·  hold OK for more", guideKeyHint("OK to watch"))
        assertEquals("Hold OK for more", guideKeyHint(null))
    }

    @Test fun aFavouriteChannelOffersToRemoveItFromTheProgramme() {
        assertEquals("Remove from favourites", labels(programmeChannelChoices(facts(ch(), live, favourite = true))).first())
    }

    @Test fun everyMenuEndsWithThePagesThatArrangeChannels() {
        assertEquals(listOf("Channel groups", "Manage channels"), labels(channelListChoices()))
    }
}
