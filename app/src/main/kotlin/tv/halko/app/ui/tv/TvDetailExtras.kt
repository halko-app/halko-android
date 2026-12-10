// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.ui.common.ScoreChip
import tv.halko.app.ui.detail.chips
import tv.halko.app.ui.detail.infoLines
import tv.halko.app.ui.detail.releaseLabel

@Composable
internal fun RatingBadge(rating: Rating) {
    ScoreChip(rating, MaterialTheme.typography.labelSmall, MaterialTheme.typography.titleSmall)
}

/** Cast row and full media information, below seasons/episodes. */
fun LazyListScope.tvDetailSections(details: TitleDetails, onOpenPerson: (String) -> Unit = {}) {
    if (details.cast.isNotEmpty()) {
        item {
            Column {
                SectionTitle("Cast")
                LazyRow(contentPadding = PaddingValues(horizontal = TvSafeHorizontal), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(details.cast) { member ->
                        // Only the photo is the focusable circle; the name sits below it, on two lines when it's long.
                        Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            tv.halko.app.ui.theme.TvCard(onClick = { onOpenPerson(member.name) }, shape = CircleShape, modifier = Modifier.rememberFocus("cast:${member.name}:${member.role}").size(76.dp)) {
                                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                    if (member.photo != null) {
                                        AsyncImage(model = member.photo, contentDescription = member.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    } else {
                                        Text(member.name.take(1), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            tv.halko.app.ui.common.NameAndRole(MaterialTheme.typography.labelMedium, MaterialTheme.typography.labelSmall, name = {
                                Text(member.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            }, role = member.role?.let { role -> {
                                Text(role, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            } })
                        }
                    }
                }
            }
        }
    }
    details.versions.forEachIndexed { index, version ->
        item {
            Column(Modifier.padding(horizontal = TvSafeHorizontal).widthIn(max = 900.dp)) {
                SectionTitle(if (details.versions.size > 1) "Media info · version ${index + 1}" else "Media info", inset = false)
                // Focusable so a remote can scroll down to it.
                Card(
                    onClick = {},
                    colors = CardDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                    // It is nearly the page's width: growing would cover its own heading.
                    scale = CardDefaults.scale(focusedScale = 1f),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        version.infoLines().forEach { (label, value) ->
                            Row {
                                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(120.dp))
                                Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, inset: Boolean = true) {
    if (inset) TvRowTitle(title)
    else Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(bottom = 8.dp))
}

