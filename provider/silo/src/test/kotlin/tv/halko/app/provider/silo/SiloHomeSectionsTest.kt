// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.silo

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.halko.app.core.model.MediaGroup
import tv.halko.app.core.model.SourceId

class SiloHomeSectionsTest {
    @Test
    fun keepsTheServersOwnRowsInOrder() {
        val json = """{"sections":[
            {"id":"1","section_type":"continue_watching","title":"Continue Watching","items":[{"content_id":"movie:a","type":"movie","title":"A"}]},
            {"id":"2","section_type":"seasonal_themed","title":"Halloween","items":[{"content_id":"movie:b","type":"movie","title":"B"}]},
            {"id":"3","section_type":"recently_added","title":"Recently Added","items":[{"content_id":"movie:c","type":"movie","title":"C"}]},
            {"id":"4","section_type":"collection_posters","title":"Franchises","items":[],"collections":[
                {"id":"c1","source":"library","title":"Space","poster_url":"/img/space.jpg","item_count":12,"library_id":"1"},
                {"id":"c2","source":"user","title":"Quiet nights","poster_url":"","item_count":5},
                {"id":"c3","source":"library","title":" "}
            ]},
            {"id":"8","section_type":"collection_posters","title":"Empty","items":[],"collections":[]},
            {"id":"5","section_type":"genre","title":"Crime","items":[]},
            {"id":"6","section_type":"collection","title":"Middle-earth","items":[{"content_id":"movie:d","type":"movie","title":"D"}]},
            {"id":"7","section_type":"random","title":"Hidden","hidden":true,"items":[{"content_id":"movie:e","type":"movie","title":"E"}]}
        ]}"""
        val sections = SiloJson.decodeFromString(SectionList.serializer(), json).sections
        val rows = SiloSource.serverRows(sections)
        assertEquals(listOf("Halloween", "Franchises", "Middle-earth"), rows.map { it.title })

        val mapper = SiloMapper(SourceId("s"), "http://192.168.1.20:8080/".toHttpUrl())
        val cards = rows[1].collections.mapNotNull(mapper::collection)
        assertEquals(listOf("Space", "Quiet nights"), cards.map { it.title })
        assertEquals(listOf(MediaGroup.Kind.COLLECTION, MediaGroup.Kind.PLAYLIST), cards.map { it.kind })
        assertEquals(listOf("1", null), cards.map { it.library })
        assertEquals(listOf("http://192.168.1.20:8080/img/space.jpg", null), cards.map { it.poster })
        assertEquals(listOf(12, 5), cards.map { it.itemCount })
    }
}
