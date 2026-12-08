// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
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

/**
 * Set-up on the phone, touch first: one question per page, a top bar with Back and "Finish later", and the main
 * button full width at the bottom, in thumb reach. Signing in opens the same pages Media servers and Playlists open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileSetupWizard(run: SetupRun, facts: SetupFacts, session: SetupSession, actions: SetupActions) {
    val step = run.current
    BackHandler(enabled = run.canGoBack) { session.back() }
    val leave = {
        session.end()
        actions.leave()
    }
    val next = { if (run.next() == null) leave() else session.next() }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        TopAppBar(
            title = { run.position()?.let { (at, of) -> Text("Step $at of $of", style = MaterialTheme.typography.titleSmall) } },
            windowInsets = WindowInsets(0),
            navigationIcon = {
                if (run.canGoBack) {
                    IconButton(onClick = { session.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                }
            },
            actions = {
                if (step != SetupStep.Welcome && step != SetupStep.Finish && !run.single) {
                    TextButton(onClick = leave) { Text("Finish later") }
                }
            },
        )
        Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
            Text(stepTitle(step), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(stepLine(step, touch = true), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(20.dp))
            when (step) {
                SetupStep.Welcome -> WelcomeStep(onStart = { session.next() }, onSkip = leave)
                SetupStep.Have -> HaveStep(facts, run.tickedKinds, onChosen = { kinds ->
                    if (run.single && kinds.isEmpty()) leave() else session.ticked(kinds)
                })
                is SetupStep.Source -> SourceStep(step.kind, facts, actions, onNext = next)
                SetupStep.People -> PeopleStep(facts, onSave = { name ->
                    actions.rename(name)
                    next()
                })
                SetupStep.Services -> ServicesStep(facts, actions, onNext = next)
                SetupStep.Finish -> FinishStep(facts, actions, onHome = leave)
            }
        }
    }
}

/** The page's buttons at the bottom, full width: the main one first. */
@Composable
private fun BottomButtons(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

private val Wide = Modifier.fillMaxWidth().heightIn(min = 48.dp)

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.WelcomeStep(onStart: () -> Unit, onSkip: () -> Unit) {
    Spacer(Modifier.weight(1f))
    BottomButtons {
        Button(onClick = onStart, modifier = Wide) { Text("Get started") }
        OutlinedButton(onClick = onSkip, modifier = Wide) { Text("Skip set-up") }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.HaveStep(facts: SetupFacts, already: Set<SetupKind>, onChosen: (Set<SetupKind>) -> Unit) {
    // Back from a later step keeps what was ticked.
    var ticked by rememberSaveable { mutableStateOf(already.map { it.name }) }
    val chosen = ticked.mapNotNull { name -> SetupKind.entries.firstOrNull { it.name == name } }.toSet()
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.weight(1f),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        items(SetupKind.entries, key = { it.name }, span = { if (it == SetupKind.PLAYLIST) GridItemSpan(2) else GridItemSpan(1) }) { kind ->
            val on = kind in chosen
            val have = facts.sources[kind].orEmpty()
            Card(
                onClick = { ticked = if (on) ticked - kind.name else ticked + kind.name },
                colors = CardDefaults.cardColors(
                    containerColor = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                ),
                border = if (on) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                modifier = Modifier.heightIn(min = 88.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ServerKindLogo(kind.factoryKinds.first(), size = 28.dp)
                        Text(kind.label, style = MaterialTheme.typography.titleMedium)
                        if (have.isNotEmpty()) {
                            Text("Added: " + have.joinToString(", "), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                    }
                    if (on) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = "Chosen",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.TopEnd),
                        )
                    }
                }
            }
        }
    }
    BottomButtons {
        Button(onClick = { onChosen(chosen) }, enabled = chosen.isNotEmpty(), modifier = Wide) { Text("Continue") }
        OutlinedButton(onClick = { onChosen(emptySet()) }, modifier = Wide) { Text("Nothing yet") }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SourceStep(
    kind: SetupKind,
    facts: SetupFacts,
    actions: SetupActions,
    onNext: () -> Unit,
) {
    val have = facts.sources[kind].orEmpty()
    if (have.isNotEmpty()) Text("Added: " + SetupPlan.names(have), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.weight(1f))
    BottomButtons {
        if (have.isNotEmpty()) Button(onClick = onNext, modifier = Wide) { Text("Continue") }
        signInKinds(kind).forEachIndexed { i, (factory, label) ->
            val text = if (have.isNotEmpty() && kind != SetupKind.PLAYLIST) "Add another" else label
            if (have.isEmpty() && i == 0) {
                Button(onClick = { actions.add(factory) }, modifier = Wide) { Text(text) }
            } else {
                OutlinedButton(onClick = { actions.add(factory) }, modifier = Wide) { Text(text) }
            }
        }
        if (have.isEmpty()) {
            TextButton(onClick = onNext, modifier = Wide) {
                Text("Skip ${if (kind == SetupKind.PLAYLIST) "the playlist" else kind.label}")
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.PeopleStep(facts: SetupFacts, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(facts.profileName) }
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Your name") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSave(name) }),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.weight(1f))
    BottomButtons { Button(onClick = { onSave(name) }, modifier = Wide) { Text("Continue") } }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ServicesStep(facts: SetupFacts, actions: SetupActions, onNext: () -> Unit) {
    if (!facts.tmdbKey) MissingNote(ChecklistItem.TMDB.missing.orEmpty())
    facts.servicesChosen?.let { Text("$it chosen", style = MaterialTheme.typography.titleMedium) }
    Spacer(Modifier.weight(1f))
    BottomButtons {
        if (facts.tmdbKey) {
            Button(onClick = actions.services, modifier = Wide) {
                Text(if (facts.servicesChosen == null) "Choose services" else "Change services")
            }
        } else {
            Button(onClick = actions.tmdb, modifier = Wide) { Text("Add a TMDB key") }
        }
        OutlinedButton(onClick = onNext, modifier = Wide) { Text(if (facts.servicesChosen != null) "Continue" else "Skip") }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.FinishStep(facts: SetupFacts, actions: SetupActions, onHome: () -> Unit) {
    val missing = SetupPlan.missingKeys(facts)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(SetupPlan.summary(facts), style = MaterialTheme.typography.titleMedium)
        if (missing.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("More to set up later", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            missing.forEach { row ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MissingNote(row.detail)
                    OutlinedButton(onClick = if (row.item == ChecklistItem.TMDB) actions.tmdb else actions.sync) {
                        Text(if (row.item == ChecklistItem.TMDB) "Add a TMDB key" else "Set up sync")
                    }
                }
            }
        }
        Text(
            "Run this again from Settings › Set up Halko.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    BottomButtons { Button(onClick = onHome, modifier = Wide) { Text("Go to Home") } }
}

@Composable
private fun MissingNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
