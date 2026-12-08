// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.about

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import tv.halko.app.data.diagnostics.CrashReporter

/** The last recorded crash on this device, for Settings › About & updates: read it, copy it into an issue, or clear it. */
class CrashReportState(private val reporter: CrashReporter, private val context: Context) {
    var text: String? by mutableStateOf(reporter.last())
        private set

    fun copy() {
        val report = text ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Halko crash report", report))
    }

    fun clear() {
        reporter.clear()
        text = null
    }

    /** The date line of the report, for a row's value. */
    val whenText: String? get() = text?.lineSequence()?.drop(1)?.firstOrNull()
}

@Composable
fun rememberCrashReport(): CrashReportState {
    val context = LocalContext.current
    return remember { CrashReportState(CrashReporter.of(context), context) }
}
