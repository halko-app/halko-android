// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.SourceId
import tv.halko.app.core.model.WatchState
import tv.halko.app.ui.common.MenuAction.FAVOURITE
import tv.halko.app.ui.common.MenuAction.GO_TO_SHOW
import tv.halko.app.ui.common.MenuAction.PLAY
import tv.halko.app.ui.common.MenuAction.PLAY_FROM
import tv.halko.app.ui.common.MenuAction.PLAY_FROM_START
import tv.halko.app.ui.common.MenuAction.PLAY_NEXT
import tv.halko.app.ui.common.MenuAction.REMOVE_CONTINUE
import tv.halko.app.ui.common.MenuAction.SHUFFLE
import tv.halko.app.ui.common.MenuAction.UNWATCHED
import tv.halko.app.ui.common.MenuAction.WATCHED
import tv.halko.app.ui.common.MenuAction.WATCHLIST

class MediaMenuChoicesTest {
    private fun actions(f: MenuFacts) = mediaMenuChoices(f).map { it.action }
    private fun labels(f: MenuFacts) = mediaMenuChoices(f).map { it.label }

    private val film = MenuFacts(
        type = MediaType.MOVIE,
        canMarkWatched = true,
        watchlist = MenuToggle.OFF,
        favourite = MenuToggle.OFF,
    )

    @Test fun anUnwatchedFilmPlaysThenStateEntries() {
        assertEquals(listOf(PLAY, WATCHED, WATCHLIST, FAVOURITE), actions(film))
        assertEquals("Play", labels(film).first())
    }

    @Test fun aPartWatchedFilmResumesAndCanStartOver() {
        val f = film.copy(partWatched = true)
        assertEquals(listOf("Resume", "Play from start"), labels(f).take(2))
    }

    @Test fun playFromOnlyWhenAFilmHasMoreThanOneCopy() {
        assertTrue(PLAY_FROM !in actions(film.copy(copies = 1)))
        assertEquals(listOf(PLAY, PLAY_FROM, WATCHED), actions(film.copy(copies = 2)).take(3))
        // Episodes have no catalogue copies to choose from.
        assertTrue(PLAY_FROM !in actions(MenuFacts(type = MediaType.EPISODE, copies = 3)))
    }

    @Test fun anythingStartedCanBeMarkedUnwatched() {
        assertTrue(UNWATCHED !in actions(film))
        assertEquals(listOf("Mark as watched", "Mark as unwatched"), labels(film.copy(partWatched = true)).subList(2, 4))
        // Watched: only the one that changes something.
        assertEquals(listOf(PLAY, UNWATCHED, WATCHLIST, FAVOURITE), actions(film.copy(watched = true)))
        assertTrue(UNWATCHED !in actions(film.copy(watched = true, canMarkWatched = false)))
    }

    @Test fun aShowAsksAgainBeforeEveryEpisodeIsCleared() {
        val show = MenuFacts(type = MediaType.SHOW, canMarkWatched = true)
        assertEquals("Mark as unwatched", labels(show).last())
        assertEquals(CONFIRM_UNWATCHED, labels(show.copy(confirmUnwatched = true)).last())
        assertEquals(actions(show), actions(show.copy(confirmUnwatched = true)))
    }

    @Test fun aFullFilmMenuStopsAtSeven() {
        val f = film.copy(partWatched = true, copies = 2, watchlist = MenuToggle.ON, favourite = MenuToggle.ON)
        assertEquals(listOf(PLAY, PLAY_FROM_START, PLAY_FROM, WATCHED, UNWATCHED, WATCHLIST, FAVOURITE), actions(f))
        assertEquals(MENU_MOST, mediaMenuChoices(f).size)
        assertEquals(listOf("Remove from watchlist", "Remove from favourites"), labels(f).takeLast(2))
    }

    @Test fun anEpisodeGoesToItsShow() {
        val f = MenuFacts(type = MediaType.EPISODE, partWatched = true, hasShow = true, canMarkWatched = true)
        assertEquals(listOf(PLAY, PLAY_FROM_START, GO_TO_SHOW, WATCHED, UNWATCHED), actions(f))
    }

    @Test fun aShowPlaysItsNextEpisodeAndShuffles() {
        val loading = MenuFacts(type = MediaType.SHOW, canMarkWatched = true, watchlist = MenuToggle.OFF)
        assertEquals(listOf(PLAY_NEXT, SHUFFLE, WATCHED, UNWATCHED, WATCHLIST), actions(loading))
        assertEquals(NEXT_EPISODE, labels(loading).first())
        val known = loading.copy(nextLoaded = true, nextLabel = "Resume S2 E5")
        assertEquals("Resume S2 E5", labels(known).first())
    }

    @Test fun aShowWithNothingToPlayKeepsShuffle() {
        val f = MenuFacts(type = MediaType.SHOW, nextLoaded = true, nextLabel = null)
        assertEquals(listOf(SHUFFLE), actions(f))
    }

    @Test fun aSeasonNowHasPlayChoices() {
        assertEquals(listOf(PLAY_NEXT, SHUFFLE), actions(MenuFacts(type = MediaType.SEASON)))
    }

    @Test fun watchlistAndFavouritesHoldTheirPlacesWhileRead() {
        val f = film.copy(watchlist = MenuToggle.LOADING, favourite = MenuToggle.LOADING)
        val choices = mediaMenuChoices(f)
        assertEquals(listOf(PLAY, WATCHED, WATCHLIST, FAVOURITE), choices.map { it.action })
        assertEquals(listOf(false, false, true, true), choices.map { it.waiting })
        assertEquals(listOf("Add to watchlist", "Add to favourites"), choices.takeLast(2).map { it.label })
    }

    @Test fun entriesThatDontApplyAreLeftOut() {
        val f = MenuFacts(type = MediaType.MOVIE)
        assertEquals(listOf(PLAY), actions(f))
    }

    @Test fun continueWatchingLeadsWithResumeAndRemove() {
        val f = MenuFacts(
            type = MediaType.EPISODE,
            partWatched = true,
            hasShow = true,
            continueRow = true,
            canMarkWatched = true,
            canHideFromContinue = true,
        )
        assertEquals(listOf(PLAY, PLAY_FROM_START, REMOVE_CONTINUE, GO_TO_SHOW, WATCHED, UNWATCHED), actions(f))
        assertEquals("Remove from Continue watching", labels(f)[2])
    }

    @Test fun continueWatchingLeavesOutWatchlistAndFavourites() {
        val f = film.copy(partWatched = true, continueRow = true, canHideFromContinue = true, copies = 2, watchlist = MenuToggle.ON, favourite = MenuToggle.ON)
        assertEquals(listOf(PLAY, PLAY_FROM_START, REMOVE_CONTINUE, WATCHED, UNWATCHED, PLAY_FROM), actions(f))
    }

    private fun copy(
        server: String,
        id: String,
        resolution: String? = null,
        edition: String? = null,
        positionMs: Long = 0,
        hdr: String? = null,
        audio: String? = null,
    ) = MediaItem(
        MediaRef(SourceId(server), id),
        MediaType.MOVIE,
        "Film",
        resolution = resolution,
        edition = edition,
        hdr = hdr,
        audio = audio,
        watchState = WatchState(positionMs = positionMs),
    )

    private val names = mapOf("a" to "Den", "b" to "Media box", "c" to "Den")
    private fun entries(vararg copies: MediaItem) = playFromEntries(copies.toList()) { names.getValue(it.value) }

    @Test fun copiesKeepServerOrderBestPictureFirst() {
        val got = entries(copy("a", "1", "1080p"), copy("b", "2", "4K"), copy("a", "3", "4K"))
        assertEquals(listOf("Den", "Den", "Media box"), got.map { it.name })
        assertEquals(listOf(listOf("4K"), listOf("1080p"), listOf("4K")), got.map { it.chips })
    }

    @Test fun copiesOnOneServerThatReadTheSameAreOneEntryKeepingProgress() {
        val got = entries(copy("a", "1", "4K"), copy("a", "2", "4K", positionMs = 60_000))
        assertEquals(1, got.size)
        assertEquals("2", got.single().copy.ref.itemId)
    }

    @Test fun anEditionTellsCopiesApart() {
        val got = entries(copy("a", "1", "4K"), copy("a", "2", "4K", edition = "Director's Cut"))
        assertEquals(listOf("Den", "Den · Director's Cut"), got.map { it.name })
    }

    @Test fun serversThatShareANameStaySeparate() {
        // Their logos tell them apart when their types differ.
        assertEquals(2, entries(copy("a", "1", "4K"), copy("c", "2", "4K")).size)
    }

    @Test fun dolbyVisionAndAtmosSetACopyApartAndComeFirst() {
        val got = entries(copy("a", "1", "4K"), copy("a", "2", "4K", hdr = "DV", audio = "Atmos"))
        assertEquals(listOf(listOf("4K", "DV", "Atmos"), listOf("4K")), got.map { it.chips })
    }

    @Test fun whenOkResumesContinueWatchingLeadsWithDetails() {
        val f = MenuFacts(type = MediaType.MOVIE, partWatched = true, continueRow = true, okResumes = true, canHideFromContinue = true)
        assertEquals(listOf(MenuAction.DETAILS, PLAY_FROM_START, REMOVE_CONTINUE), actions(f))
    }

    @Test fun resumeOnContinueWatchingTeachesThePlayKey() {
        val f = MenuFacts(type = MediaType.MOVIE, partWatched = true, continueRow = true)
        assertTrue(mediaMenuChoices(f).first().playKeyHint)
        assertTrue(!mediaMenuChoices(f.copy(continueRow = false)).first().playKeyHint)
    }

    @Test fun aWatchlistThatCouldntBeReadStaysInPlaceGreyed() {
        val f = film.copy(watchlist = MenuToggle.FAILED, favourite = MenuToggle.ON)
        val choices = mediaMenuChoices(f)
        assertEquals(listOf(PLAY, WATCHED, WATCHLIST, FAVOURITE), choices.map { it.action })
        assertEquals("Couldn't check the watchlist", choices[2].label)
        assertTrue(choices[2].waiting)
    }

    // Streaming services: after the servers, inside "Play from…", never a top-level entry ahead of a server.

    @Test fun aFilmOnOneServerWithAServiceGetsPlayFromAfterPlay() {
        val f = film.copy(copies = 1, services = 1)
        assertEquals(listOf(PLAY, PLAY_FROM, WATCHED, WATCHLIST, FAVOURITE), actions(f))
    }

    @Test fun servicesNeverPushTheMenuPastSevenOrAheadOfPlay() {
        val f = film.copy(partWatched = true, copies = 2, services = 3, hasShow = false)
        val got = actions(f)
        assertEquals(MENU_MOST, got.size)
        assertEquals(listOf(PLAY, PLAY_FROM_START, PLAY_FROM), got.take(3))
        assertEquals(1, got.count { it == PLAY_FROM })
    }

    @Test fun aShowWithAServiceGetsPlayFromAfterItsPlayEntries() {
        val show = MenuFacts(type = MediaType.SHOW, nextLabel = "Play S1 E1", nextLoaded = true, canMarkWatched = true, services = 1)
        assertEquals(listOf(PLAY_NEXT, SHUFFLE, PLAY_FROM, WATCHED, UNWATCHED), actions(show))
        assertEquals(listOf(PLAY_NEXT, SHUFFLE, WATCHED, UNWATCHED), actions(show.copy(services = 0)))
    }

    @Test fun episodesAndSeasonsNeverOfferServices() {
        val episode = MenuFacts(type = MediaType.EPISODE, services = 2)
        assertTrue(PLAY_FROM !in actions(episode))
        val season = MenuFacts(type = MediaType.SEASON, nextLoaded = true, nextLabel = "Play S1 E1", services = 2)
        assertTrue(PLAY_FROM !in actions(season))
    }

    @Test fun aTitleNoServerHasOffersOneWatchOnEntryFirst() {
        assertEquals(listOf("Watch on Netflix", "Details"), offServerMenuChoices(listOf("Netflix")).map { it.label })
        assertEquals(listOf("Watch on…", "Details"), offServerMenuChoices(listOf("Netflix", "Stan")).map { it.label })
        assertEquals(listOf(MenuAction.WATCH_ON, MenuAction.DETAILS), offServerMenuChoices(listOf("Netflix")).map { it.action })
        assertEquals(listOf(MenuAction.DETAILS), offServerMenuChoices(emptyList()).map { it.action })
    }

    @Test fun aWatchlistPageTitleCanBeTakenOffTheList() {
        // Out elsewhere: Watch on, the title page, then off the list.
        assertEquals(
            listOf("Watch on Netflix", "Details", "Remove from watchlist"),
            offServerMenuChoices(listOf("Netflix"), onWatchlist = true).map { it.label },
        )
        // Coming soon, on no service yet.
        assertEquals(listOf(MenuAction.DETAILS, MenuAction.WATCHLIST), offServerMenuChoices(emptyList(), onWatchlist = true).map { it.action })
        // A film a server has: play first.
        assertEquals(
            listOf("Play", "Details", "Remove from watchlist"),
            offServerMenuChoices(emptyList(), playable = true, onWatchlist = true).map { it.label },
        )
    }

    @Test
    fun aServersOwnErrorTextNeverReachesTheMenu() {
        val raw = IllegalStateException("progress_updated_at is required")
        assertEquals("Couldn't remove it from Continue watching. Try again.", menuErrorText(REMOVE_CONTINUE, raw))
        assertEquals("That didn't work. Try again.", menuErrorText(WATCHED, raw))
        assertEquals("There's nothing to play here yet.", menuErrorText(PLAY, MenuFailure("There's nothing to play here yet.")))
    }
}
