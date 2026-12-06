// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tv.halko.app.provider.AiSubtitleKind
import tv.halko.app.provider.SubtitleResult
import kotlinx.coroutines.launch
import java.util.Locale

/** Looking for subtitles online through the server, from the player's Subtitles menu. */
interface SubtitleSearch {
    /** Languages to offer, as ISO 639-1 codes, the likeliest first. */
    val languages: List<String>

    /** Results in [language], best first; null when the search failed. */
    suspend fun search(language: String): List<SubtitleResult>?

    /** Adds [result] to the title and switches to it; false when that failed. */
    suspend fun add(result: SubtitleResult): Boolean

    /** Whether the server can search online; when it can't, only [aiKinds] are offered. */
    val canSearch: Boolean get() = true

    /** AI subtitles the server can make for this file. */
    val aiKinds: Set<AiSubtitleKind> get() = emptySet()

    /** Starts making AI subtitles in [language]; they turn on by themselves when ready. */
    fun create(kind: AiSubtitleKind, language: String) {}

    companion object {
        private val COMMON = listOf("en", "es", "fr", "de", "it", "pt", "nl", "sv", "da", "no", "fi", "pl", "ru", "ar", "hi", "ja", "ko", "zh")

        /** The device's language, then English, then other common ones. */
        fun languagesFor(locale: Locale = Locale.getDefault()): List<String> =
            (listOf(locale.language.lowercase()) + COMMON).filter { it.length == 2 }.distinct()

        fun languageName(code: String): String =
            Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).takeIf { it.isNotBlank() }
                ?.replaceFirstChar { it.titlecase(Locale.getDefault()) } ?: code
    }
}

private sealed interface SearchStep {
    data object Languages : SearchStep
    data class Loading(val language: String) : SearchStep
    /** [note] explains an empty or failed search when AI subtitles are still on offer. */
    data class Results(val language: String, val results: List<SubtitleResult>, val note: String? = null) : SearchStep
    data class Message(val text: String) : SearchStep
    data object Adding : SearchStep
}

/** Pick a language, then a result; the panel closes once the new subtitle is showing. */
@Composable
internal fun SubtitleSearchPanel(search: SubtitleSearch, onDone: () -> Unit, onInteract: () -> Unit, modifier: Modifier = Modifier) {
    var step by remember { mutableStateOf<SearchStep>(SearchStep.Languages) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }

    LaunchedEffect((step as? SearchStep.Loading)?.language) {
        val loading = step as? SearchStep.Loading ?: return@LaunchedEffect
        if (!search.canSearch) {
            step = SearchStep.Results(loading.language, emptyList())
            return@LaunchedEffect
        }
        val results = search.search(loading.language)
        val ai = search.aiKinds.isNotEmpty()
        val failed = "The server couldn't search for subtitles. Try again later."
        val none = "No ${SubtitleSearch.languageName(loading.language)} subtitles found for this file."
        step = when {
            results == null -> if (ai) SearchStep.Results(loading.language, emptyList(), failed) else SearchStep.Message(failed)
            results.isEmpty() -> if (ai) SearchStep.Results(loading.language, emptyList(), none) else SearchStep.Message(none)
            else -> SearchStep.Results(loading.language, results)
        }
    }

    val title = when (val s = step) {
        is SearchStep.Results -> "${SubtitleSearch.languageName(s.language)} subtitles"
        else -> if (search.canSearch) "Search for subtitles" else "Make subtitles"
    }
    tv.halko.app.ui.tv.PlayerSidePanel(title, modifier) {
        when (val s = step) {
            SearchStep.Languages -> LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(search.languages) { i, code ->
                    tv.halko.app.ui.theme.ListItem(
                        selected = false,
                        onClick = { onInteract(); step = SearchStep.Loading(code) },
                        headlineContent = { Text(SubtitleSearch.languageName(code)) },
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
            is SearchStep.Loading -> Note("Searching…")
            SearchStep.Adding -> Note("Adding the subtitle…")
            is SearchStep.Message -> tv.halko.app.ui.theme.ListItem(
                selected = false,
                onClick = { onInteract(); step = SearchStep.Languages },
                headlineContent = { Text("Back to languages") },
                supportingContent = { Text(s.text) },
                modifier = Modifier.focusRequester(first),
            )
            is SearchStep.Results -> LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                s.note?.let { note -> item { Note(note) } }
                itemsIndexed(s.results) { i, r ->
                    tv.halko.app.ui.theme.ListItem(
                        selected = false,
                        onClick = {
                            onInteract()
                            step = SearchStep.Adding
                            scope.launch {
                                if (search.add(r)) onDone() else step = SearchStep.Message("The server couldn't add that subtitle. Try another.")
                            }
                        },
                        headlineContent = { Text(r.release.ifBlank { SubtitleSearch.languageName(r.language) }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(details(r), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    )
                }
                val kinds = AiSubtitleKind.entries.filter { it in search.aiKinds }
                itemsIndexed(kinds) { i, kind ->
                    val name = SubtitleSearch.languageName(s.language)
                    tv.halko.app.ui.theme.ListItem(
                        selected = false,
                        onClick = {
                            onInteract()
                            search.create(kind, s.language)
                            onDone()
                        },
                        headlineContent = {
                            Text(if (kind == AiSubtitleKind.TRANSLATE) "Translate into $name with AI" else "Write $name subtitles from speech with AI")
                        },
                        supportingContent = {
                            Text(
                                if (kind == AiSubtitleKind.TRANSLATE) "From this file's subtitles. Keeps playing while the server works."
                                else "From here on. Can take a few minutes; keeps playing meanwhile.",
                                maxLines = 2,
                            )
                        },
                        modifier = if (i == 0 && s.results.isEmpty()) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
        }
    }
    LaunchedEffect(step::class) { focusWhenLaidOut(first) }
}

@Composable
private fun Note(text: String) {
    Text(text, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(8.dp))
}

/** "OpenSubtitles · SRT · 1,204 downloads · Hearing impaired". */
internal fun details(r: SubtitleResult): String = listOfNotNull(
    r.provider.takeIf { it.isNotBlank() }?.replaceFirstChar { it.titlecase(Locale.getDefault()) },
    r.format?.uppercase(),
    r.downloads.takeIf { it > 0 }?.let { String.format(Locale.getDefault(), "%,d downloads", it) },
    "Hearing impaired".takeIf { r.hearingImpaired },
).joinToString(" · ")
