// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class TvRowPivotTest {
    @Test fun `a card below the pivot scrolls up to it`() = assertEquals(200f, pivotScroll(300f, 250f, 600f, 100f), 0f)

    @Test fun `a card above the pivot scrolls down to it`() = assertEquals(-150f, pivotScroll(-50f, 250f, 600f, 100f), 0f)

    @Test fun `a tall card stops where its end shows`() = assertEquals(250f, pivotScroll(300f, 550f, 600f, 100f), 0f)

    @Test fun `a card longer than the view starts at its top`() = assertEquals(300f, pivotScroll(300f, 700f, 600f, 100f), 0f)
}
