// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.halko.app.data.setup.ChecklistItem
import tv.halko.app.data.setup.SetupFacts
import tv.halko.app.data.setup.SetupKind
import tv.halko.app.data.setup.SetupPlan
import tv.halko.app.data.setup.SetupRun
import tv.halko.app.data.setup.SetupSession
import tv.halko.app.data.setup.SetupStep
import tv.halko.app.ui.common.ServerKindLogo
import tv.halko.app.ui.setup.SetupActions
import tv.halko.app.ui.setup.signInKinds
import tv.halko.app.ui.setup.stepLine
import tv.halko.app.ui.setup.stepTitle
import tv.halko.app.ui.theme.ListItem
import tv.halko.app.ui.theme.TvButton
import tv.halko.app.ui.theme.TvOutlinedButton

/**
 * Set-up on the TV, one step per screen: where you are ("Step 2 of 5"), what to do now, and a way on (Skip), back
 * (Back) and out (Finish later). Signing in opens the same pages Media servers and Playlists open.
 */
@Composable
fun TvSetupWizard(run: SetupRun, facts: SetupFacts, session: SetupSession, actions: SetupActions) {
    val step = run.current
    BackHandler(enabled = run.canGoBack) { session.back() }
    val leave = {
        session.end()
        actions.leave()
    }
    val next = {
        if (run.next() == null) leave() else session.next()
    }
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = TvSafeHorizontal, vertical = TvSafeVertical),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                run.position()?.let { (at, of) ->
                    Text("Step $at of $of", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TvPageTitle(stepTitle(step))
            }
            // Leaving is smaller than the step's own buttons and kept apart from Skip.
            if (step != SetupStep.Welcome && step != SetupStep.Finish && !run.single) {
                TvOutlinedButton(onClick = leave) { Text("Finish later") }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stepLine(step, touch = false),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 760.dp),
        )
        Spacer(Modifier.height(24.dp))
        when (step) {
            SetupStep.Welcome -> WelcomeStep(actions, onRemote = { session.next() }, onSkip = leave)
            SetupStep.Have -> HaveStep(facts, run.tickedKinds, onChosen = { kinds ->
                if (run.single && kinds.isEmpty()) leave() else session.ticked(kinds)
            })
            is SetupStep.Source -> SourceStep(step.kind, facts, actions, onSkip = next)
            SetupStep.People -> PeopleStep(facts, onSave = { name ->
                actions.rename(name)
                next()
            })
            SetupStep.Services -> ServicesStep(facts, actions, onContinue = next)
            SetupStep.Finish -> FinishStep(facts, actions, onHome = leave)
        }
    }
}

@Composable
private fun WelcomeStep(actions: SetupActions, onRemote: () -> Unit, onSkip: () -> Unit) {
    val first = remember { FocusRequester() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TvButton(onClick = actions.webSetup, modifier = Modifier.focusRequester(first)) { Text("Set up from your phone or computer") }
        TvOutlinedButton(onClick = onRemote) { Text("Set up with the remote") }
        TvOutlinedButton(onClick = onSkip) { Text("Skip set-up") }
        Spacer(Modifier.height(8.dp))
        Text(
            "From a phone or computer, you scan a code and type on a real keyboard.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun HaveStep(facts: SetupFacts, already: Set<SetupKind>, onChosen: (Set<SetupKind>) -> Unit) {
    // Back from a later step keeps what was ticked.
    var ticked by rememberSaveable { mutableStateOf(already.map { it.name }) }
    val chosen = ticked.mapNotNull { name -> SetupKind.entries.firstOrNull { it.name == name } }.toSet()
    val first = remember { FocusRequester() }
    LazyColumn(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(SetupKind.entries, key = { it.name }) { kind ->
            val on = kind in chosen
            val have = facts.sources[kind].orEmpty()
            ListItem(
                selected = on,
                onClick = { ticked = if (on) ticked - kind.name else ticked + kind.name },
                headlineContent = { Text(kind.label) },
                supportingContent = have.takeIf { it.isNotEmpty() }?.let { { Text("Added: " + it.joinToString(", "), maxLines = 1) } },
                leadingContent = { ServerKindLogo(kind.factoryKinds.first(), size = 24.dp) },
                trailingContent = if (on) ({ Icon(Icons.Rounded.Check, contentDescription = "Chosen") }) else null,
                modifier = if (kind == SetupKind.entries.first()) Modifier.focusRequester(first) else Modifier,
            )
        }
        item(key = "actions") {
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(onClick = { onChosen(chosen) }, enabled = chosen.isNotEmpty()) { Text("Continue") }
                TvOutlinedButton(onClick = { onChosen(emptySet()) }) { Text("Nothing yet") }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun SourceStep(kind: SetupKind, facts: SetupFacts, actions: SetupActions, onSkip: () -> Unit) {
    val first = remember { FocusRequester() }
    val have = facts.sources[kind].orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (have.isNotEmpty()) {
            Text("Added: " + SetupPlan.names(have), style = MaterialTheme.typography.titleMedium)
            TvButton(onClick = onSkip, modifier = Modifier.focusRequester(first)) { Text("Continue") }
        }
        signInKinds(kind).forEachIndexed { i, (factory, label) ->
            val modifier = if (have.isEmpty() && i == 0) Modifier.focusRequester(first) else Modifier
            val text = if (have.isNotEmpty() && kind != SetupKind.PLAYLIST) "Add another" else label
            if (have.isEmpty() && i == 0) {
                TvButton(onClick = { actions.add(factory) }, modifier = modifier) { Text(text) }
            } else {
                TvOutlinedButton(onClick = { actions.add(factory) }, modifier = modifier) { Text(text) }
            }
        }
        if (have.isEmpty()) {
            TvOutlinedButton(onClick = onSkip) { Text("Skip ${if (kind == SetupKind.PLAYLIST) "the playlist" else kind.label}") }
        }
    }
    LaunchedEffect(kind) { runCatching { first.requestFocus() } }
}

@Composable
private fun PeopleStep(facts: SetupFacts, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(facts.profileName) }
    val button = remember { FocusRequester() }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { androidx.compose.material3.Text("Your name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSave(name) }),
            modifier = Modifier.width(420.dp),
        )
        // Continue is focused: keeping the name is one press.
        TvButton(onClick = { onSave(name) }, modifier = Modifier.focusRequester(button)) { Text("Continue") }
    }
    LaunchedEffect(Unit) { runCatching { button.requestFocus() } }
}

@Composable
private fun ServicesStep(facts: SetupFacts, actions: SetupActions, onContinue: () -> Unit) {
    val first = remember { FocusRequester() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (facts.tmdbKey) {
            facts.servicesChosen?.let { Text("$it chosen", style = MaterialTheme.typography.titleMedium) }
            TvButton(onClick = actions.services, modifier = Modifier.focusRequester(first)) {
                Text(if (facts.servicesChosen == null) "Choose services" else "Change services")
            }
        } else {
            MissingNote(ChecklistItem.TMDB.missing.orEmpty())
            TvButton(onClick = actions.tmdb, modifier = Modifier.focusRequester(first)) { Text("Add a TMDB key") }
        }
        TvOutlinedButton(onClick = onContinue) { Text(if (facts.servicesChosen != null) "Continue" else "Skip") }
    }
    LaunchedEffect(facts.tmdbKey) { runCatching { first.requestFocus() } }
}

@Composable
private fun FinishStep(facts: SetupFacts, actions: SetupActions, onHome: () -> Unit) {
    val home = remember { FocusRequester() }
    val missing = SetupPlan.missingKeys(facts)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(SetupPlan.summary(facts), style = MaterialTheme.typography.titleMedium)
        TvButton(onClick = onHome, modifier = Modifier.focusRequester(home)) { Text("Go to Home") }
        if (missing.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("More to set up later", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            missing.forEach { row ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TvOutlinedButton(onClick = if (row.item == ChecklistItem.TMDB) actions.tmdb else actions.sync) {
                        Text(if (row.item == ChecklistItem.TMDB) "Add a TMDB key" else "Set up sync")
                    }
                    Box(Modifier.widthIn(max = 560.dp)) { MissingNote(row.detail) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Run this again from Settings › Set up Halko.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    // After the step has settled on screen: asked for during the change of step, the button took focus but never drew it.
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { home.requestFocus() }
    }
}

/** What stays off while a key is missing. */
@Composable
private fun MissingNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
