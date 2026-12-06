// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import android.app.ActivityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import tv.halko.app.data.catalog.LibraryLoad
import tv.halko.app.ui.appContainer

/**
 * The titles loaded, whether they are a lot for this device, and whether the viewer is yet to be told. In [light] mode
 * (Halko closed while loading) the viewer is told on every start until they choose [tryAgain].
 */
data class LargeLibraries(
    val titles: Int,
    val large: Boolean,
    val due: Boolean,
    val told: () -> Unit,
    val light: Boolean = false,
    val tryAgain: () -> Unit = {},
    /** Starts kept closing: reading the libraries is paused until [rebuild] or [tryAgain]. */
    val paused: Boolean = false,
    val rebuild: () -> Unit = {},
)

/** Null until the count and the viewer's answer are known. */
@OptIn(FlowPreview::class)
@Composable
fun largeLibraries(): LargeLibraries? {
    val container = appContainer()
    val context = LocalContext.current
    val memory = remember { context.getSystemService(ActivityManager::class.java).memoryClass }
    val titles by remember { container.catalog.revision.debounce(SETTLE_MS).map<Int, Int?> { container.catalog.titleCount() } }
        .collectAsStateWithLifecycle(null)
    val told by remember { container.settings.largeLibrariesTold.map<Boolean, Boolean?> { it } }.collectAsStateWithLifecycle(null)
    val count = titles ?: return null
    val answered = told ?: return null
    // Light mode is told once a start: closing the page or the dialog counts, until the next start.
    var lightTold by remember { mutableStateOf(false) }
    val light = container.heapSafety.light()
    val large = LibraryLoad.isLarge(count, memory)
    // Well under the line: say it again if the libraries grow past it another time. A dip while a sync rewrites
    // the catalogue doesn't count, or the page would come back every time.
    val wellUnder = LibraryLoad.isWellUnder(count, memory)
    LaunchedEffect(wellUnder, answered) { if (wellUnder && answered && count > 0) container.settings.setLargeLibrariesTold(false) }
    if (light) {
        return LargeLibraries(
            count, large = true, due = !lightTold, told = { lightTold = true }, light = true,
            tryAgain = { lightTold = true; container.tryAgainAfterLightMode() },
            paused = container.heapSafety.paused(),
            rebuild = { lightTold = true; container.rebuildLibraryCopy() },
        )
    }
    return LargeLibraries(count, large, large && !answered, { container.appScope.launch { container.settings.setLargeLibrariesTold(true) } })
}

private const val SETTLE_MS = 3_000L
