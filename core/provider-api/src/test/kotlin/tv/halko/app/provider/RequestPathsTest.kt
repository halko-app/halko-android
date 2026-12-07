// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RequestPathsTest {
    @Test
    fun `ordinary item ids are one path segment`() {
        listOf("12345", "m1", "3f2a9c1e-77b0-4d2e-9a51-0c6b8e1f2d34", "tt0111161", "series:42").forEach {
            assertTrue(it, RequestPaths.isSafeId(it))
        }
    }

    @Test
    fun `ids that would leave their segment are refused`() {
        listOf("", ".", "..", "1/children", "../../:/scrobble", "1?key=2", "1#x", "%2e%2e", "1\\2", "1\n2").forEach {
            assertFalse(it, RequestPaths.isSafeId(it))
        }
    }

    @Test
    fun `paths Halko builds pass unchanged`() {
        listOf("/library/metadata/123/children", "/:/timeline", "/api/v2/catalog/items/m1", "Users/u1/Items/abc").forEach {
            assertEquals(it, RequestPaths.checked(it))
        }
    }

    @Test
    fun `a path an id has bent is refused`() {
        listOf(
            "/library/metadata/../../:/scrobble",
            "/library/metadata/1?identifier=x",
            "/api/v2/catalog/items/m1#x",
            "/api/v2/catalog/items/%2e%2e/auth",
            "Items/./x",
            "Items/..",
        ).forEach {
            try {
                RequestPaths.checked(it)
                fail("expected $it to be refused")
            } catch (e: ProviderException) {
                assertEquals("Halko can't open that item.", e.message)
            }
        }
    }
}
