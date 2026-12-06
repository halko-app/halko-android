// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider.jellyfin

import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JfRecommendationsTest {
    @Test
    fun namesEachKindOfRow() {
        val json = """[
            {"Items":[{"Id":"a","Name":"Ronin","Type":"Movie"}],"RecommendationType":"SimilarToRecentlyPlayed","BaselineItemName":"Heat","CategoryId":12345},
            {"Items":[],"RecommendationType":"HasActorFromRecentlyPlayed","BaselineItemName":"Al Pacino","CategoryId":"6"}
        ]"""
        val rows = JfJson.decodeFromString(ListSerializer(JfRecommendation.serializer()), json)
        assertEquals("12345", rows[0].categoryId)
        assertEquals("Because you watched Heat", recommendationTitle(rows[0]))
        assertEquals("Starring Al Pacino", recommendationTitle(rows[1]))
        assertEquals("Directed by Michael Mann", recommendationTitle(JfRecommendation(type = "HasLikedDirector", baseline = "Michael Mann")))
        assertNull(recommendationTitle(JfRecommendation(type = "Something", baseline = "x")))
        assertNull(recommendationTitle(JfRecommendation(type = "SimilarToLikedItem", baseline = " ")))
    }
}
