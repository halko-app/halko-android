// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.about

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tv.halko.app.R
import tv.halko.app.ui.theme.Radius

/**
 * Settings › About & updates › Credits and notices. [tv] shows the legal page as a QR code and address (a TV has no browser to
 * follow a link); the phone opens it. Every block takes focus, so a remote can scroll the whole page.
 */
@Composable
fun NoticesScreen(tv: Boolean, contentPadding: PaddingValues = PaddingValues(32.dp)) {
    var open by rememberSaveable { mutableStateOf<Notices.Licence?>(null) }
    // Where the page was, so Back from a licence returns to the row that opened it.
    val list = rememberLazyListState()
    var from by rememberSaveable { mutableStateOf("") }
    val licence = open
    if (licence != null) {
        BackHandler { open = null }
        LicenceText(licence, contentPadding)
        return
    }
    val context = LocalContext.current
    val additional = remember {
        context.assets.list("licences").orEmpty().any { "licences/$it" == Notices.Licence.ADDITIONAL.asset }
    }
    val first = remember { FocusRequester() }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Heading("Credits and notices") }
        item { Block(if (from.isEmpty()) Modifier.focusRequester(first) else Modifier) { Body(Notices.DISCLAIMER) } }
        item {
            val openPage = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Notices.LEGAL_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                Unit
            }
            Block(onClick = if (tv) null else openPage) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (tv) Image(painterResource(R.drawable.qr_legal), contentDescription = "QR code for the legal page", Modifier.size(112.dp))
                    Column {
                        Title("Legal and privacy")
                        Body(if (tv) "Scan the code, or visit ${Notices.LEGAL_ADDRESS}" else "Open ${Notices.LEGAL_ADDRESS}")
                    }
                }
            }
        }
        item { Heading("What leaves this device") }
        item { Block { Body(Notices.LEAVES_INTRO) } }
        items(Notices.connections) { Block { Title(it.who); Body(it.what) } }
        item { Block { Body(Notices.LEAVES_END) } }
        item {
            Block {
                Image(painterResource(R.drawable.tmdb_attribution), contentDescription = "The Movie Database")
                Body(Notices.TMDB)
                Body("${Notices.TRAKT} ${Notices.SIMKL}")
                Body(Notices.JUSTWATCH)
            }
        }
        item { Heading("Names and logos") }
        items(Notices.credits) { Block { Title(it.name); Body(it.use) } }
        item { Heading("Open-source licences") }
        item {
            Block(
                if (from == "Halko") Modifier.focusRequester(first) else Modifier,
                onClick = { from = "Halko"; open = Notices.APP_LICENCE },
            ) {
                Title("Halko")
                Body(Notices.ownNotice(additional))
            }
        }
        if (additional) item {
            val terms = Notices.Licence.ADDITIONAL
            Block(
                if (from == terms.title) Modifier.focusRequester(first) else Modifier,
                onClick = { from = terms.title; open = terms },
            ) {
                Title(terms.title)
                Body("What anyone sharing Halko, or a changed copy, must also do.")
            }
        }
        items(Notices.libraries) { library ->
            Block(
                if (from == library.name) Modifier.focusRequester(first) else Modifier,
                onClick = { from = library.name; open = library.licence },
            ) {
                Title(library.name)
                Body("${library.by} · ${library.licence.title}")
            }
        }
    }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}

@Composable
private fun LicenceText(licence: Notices.Licence, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val parts = remember(licence) {
        val text = context.assets.open(licence.asset).bufferedReader().use { it.readText() }
        Notices.paragraphs(if (licence.prose) Notices.reflow(text) else text)
    }
    val first = remember { FocusRequester() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item { Heading(licence.title) }
        itemsIndexed(parts) { index, part ->
            Block(if (index == 0) Modifier.focusRequester(first) else Modifier) {
                if (licence.prose) {
                    Body(part)
                } else {
                    Text(part, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    LaunchedEffect(parts) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}

@Composable
private fun Block(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier
            .widthIn(max = 760.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.large))
            .background(if (focused) MaterialTheme.colorScheme.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(interaction, indication = null) { onClick?.invoke() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) { content() }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun Title(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
}

@Composable
private fun Body(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
