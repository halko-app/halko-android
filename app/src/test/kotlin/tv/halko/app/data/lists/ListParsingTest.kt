// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.data.lists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.halko.app.core.model.ExternalIds
import tv.halko.app.core.model.ListedTitle
import tv.halko.app.core.model.MediaType

class ListParsingTest {

    @Test
    fun mdblistTraktAndTmdbAddresses() {
        assertEquals(ListAddress.Found(ListSource.MDBLIST, "someone/best-of-2020", "someone"), parseListAddress("https://mdblist.com/lists/someone/best-of-2020"))
        assertEquals(ListAddress.Found(ListSource.TRAKT, "users/someone/lists/my-list", "someone"), parseListAddress("https://trakt.tv/users/someone/lists/my-list"))
        assertEquals(ListAddress.Found(ListSource.TRAKT, "lists/123", null), parseListAddress("https://trakt.tv/lists/123"))
        assertEquals(ListAddress.Found(ListSource.TMDB, "list/8123", null), parseListAddress("https://www.themoviedb.org/list/8123-great-films"))
    }

    @Test
    fun addressesIgnoreQueryTrailingSlashAndWww() {
        assertEquals(ListAddress.Found(ListSource.MDBLIST, "someone/x", "someone"), parseListAddress("www.mdblist.com/lists/someone/x/?utm_source=a"))
        assertEquals(ListAddress.Found(ListSource.TRAKT, "users/someone/lists/my-list", "someone"), parseListAddress("  trakt.tv/users/someone/lists/my-list/ "))
    }

    @Test
    fun imdbAndLetterboxdAskForAnExport() {
        assertEquals(ListAddress.ExportOnly(ListSource.IMDB_FILE), parseListAddress("https://www.imdb.com/list/ls012345678/"))
        assertEquals(ListAddress.ExportOnly(ListSource.LETTERBOXD_FILE), parseListAddress("https://letterboxd.com/someone/list/faves/"))
        assertEquals(ListAddress.Unknown, parseListAddress("hello"))
        assertEquals(ListAddress.Unknown, parseListAddress("https://mdblist.com/"))
    }

    private val imdb = listOf(
        "Position,Const,Created,Modified,Description,Title,URL,Title Type,IMDb Rating",
        "1,tt0111161,2024-01-01,2024-01-01,,The Shawshank Redemption,https://www.imdb.com/title/tt0111161/,Movie,9.3",
        "2,tt0903747,2024-01-01,2024-01-01,\"A note, with a comma\",Breaking Bad,https://www.imdb.com/title/tt0903747/,TV Series,9.5",
    )

    private val imdbTitles = listOf(
        ListedTitle(MediaType.MOVIE, ExternalIds(imdb = "tt0111161"), "The Shawshank Redemption"),
        ListedTitle(MediaType.SHOW, ExternalIds(imdb = "tt0903747"), "Breaking Bad"),
    )

    @Test
    fun imdbCsv() {
        val got = parseListCsv(imdb.joinToString("\n"))!!
        assertEquals(ListSource.IMDB_FILE, got.source)
        assertEquals(imdbTitles, got.titles)
    }

    @Test
    fun imdbTitleTypesFromTheirOwnExport() {
        val csv = "const,title,titleType\ntt1,A,movie\ntt2,B,tvSeries\ntt3,C,tvMiniSeries"
        assertEquals(listOf(MediaType.MOVIE, MediaType.SHOW, MediaType.SHOW), parseListCsv(csv)!!.titles.map { it.type })
    }

    @Test
    fun letterboxdCsv() {
        val csv = "Date,Name,Year,Letterboxd URI\n2024-01-01,\"Crouching Tiger, Hidden Dragon\",2000,https://boxd.it/x"
        val got = parseListCsv(csv)!!
        assertEquals(ListSource.LETTERBOXD_FILE, got.source)
        assertEquals(listOf(ListedTitle(MediaType.MOVIE, ExternalIds(), "Crouching Tiger, Hidden Dragon", 2000)), got.titles)
    }

    @Test
    fun letterboxdListExportWithItsHeaderBlock() {
        val csv = listOf(
            "Letterboxd list export v7",
            "Date,Name,Tags,URL,Description",
            "2024-01-01,My faves,,https://letterboxd.com/someone/list/faves/,",
            "",
            "Position,Name,Year,URL,Description",
            "1,\"Crouching Tiger, Hidden Dragon\",2000,https://boxd.it/x,",
            "2,Heat,1995,https://boxd.it/y,",
        ).joinToString("\r\n")
        val got = parseListCsv(csv)!!
        assertEquals(ListSource.LETTERBOXD_FILE, got.source)
        assertEquals(listOf("Crouching Tiger, Hidden Dragon" to 2000, "Heat" to 1995), got.titles.map { it.title to it.year })
    }

    @Test
    fun importHandlesBomQuotesAndCrlf() {
        val text = "﻿" + imdb.joinToString("\r\n").replaceFirst("Const", "const").replaceFirst("Title Type", "title type") + "\r\n"
        assertEquals(imdbTitles, parseListCsv(text)!!.titles)
    }

    @Test
    fun genericCsvWithTmdbIds() {
        val got = parseListCsv("tmdb_id,title,year\n603,The Matrix,1999")!!
        assertEquals(ListSource.IMDB_FILE, got.source)
        assertEquals(ExternalIds(tmdb = 603), got.titles.single().ids)
    }

    @Test
    fun unknownCsvIsNull() {
        assertNull(parseListCsv("a,b\n1,2"))
        assertNull(parseListCsv(""))
    }

    @Test
    fun importIsCapped() {
        val csv = "Const\n" + (1..700).joinToString("\n") { "tt$it" }
        assertEquals(500, parseListCsv(csv)!!.titles.size)
    }

    @Test
    fun onlineListsRoundTrip() {
        val lists = listOf(
            OnlineList("trakt:movies/trending", "Trending films", ListSource.TRAKT, "movies/trending", ListOrigin.SUGGESTED),
            OnlineList("u1", "Faves", ListSource.MDBLIST, "someone/faves", ListOrigin.USER, owner = "someone"),
        )
        assertEquals(lists, OnlineList.decode(OnlineList.encode(lists)))
        assertTrue(OnlineList.decode("junk").isEmpty())
        assertTrue(OnlineList.decode(null).isEmpty())
    }
}
