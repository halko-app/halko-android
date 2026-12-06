// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tv.halko.app.core.model.Rating
import tv.halko.app.core.model.TitleDetails
import tv.halko.app.ui.detail.chips
import tv.halko.app.ui.detail.infoLines
import tv.halko.app.ui.detail.releaseLabel

@Composable
fun MobileRatingsAndMedia(details: TitleDetails) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        if (details.ratings.isNotEmpty()) {
            // Wraps onto a second line rather than squeezing the last score when there are many.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                details.ratings.forEach { r ->
                    val mark = when (r.source) {
                        Rating.Source.IMDB -> "IMDb"
                        Rating.Source.RT_CRITIC -> if (r.fresh) "🍅" else "🟢"
                        Rating.Source.RT_AUDIENCE -> "🍿"
                        Rating.Source.TMDB -> "TMDB"
                        Rating.Source.METACRITIC -> "MC"
                        Rating.Source.LETTERBOXD -> "Letterboxd"
                        Rating.Source.TRAKT -> "Trakt"
                    }
                    Text("$mark ${r.display}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        details.versions.firstOrNull()?.chips()?.takeIf { it.isNotEmpty() }?.let { chips ->
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chips.forEach {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

fun LazyListScope.mobileDetailSections(details: TitleDetails, onOpenPerson: (String) -> Unit = {}) {
    if (details.cast.isNotEmpty()) {
        item {
            Text("Cast", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(details.cast) { member ->
                    Column(Modifier.width(88.dp).clickable { onOpenPerson(member.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                            if (member.photo != null) {
                                AsyncImage(model = member.photo, contentDescription = member.name, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp))
                            } else {
                                Text(member.name.take(1), color = Color.White)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(member.name, style = MaterialTheme.typography.labelSmall, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        member.role?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
    details.versions.forEachIndexed { index, version ->
        item {
            Column(Modifier.padding(16.dp)) {
                Text(
                    if (details.versions.size > 1) "Media info · version ${index + 1}" else "Media info",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                version.infoLines().forEach { (label, value) ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
                        Text(value, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
