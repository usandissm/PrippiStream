package com.prippi.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import androidx.compose.runtime.remember
import kotlinx.coroutines.withContext

internal val LocalBadgesActive = compositionLocalOf { true }

@Composable
internal fun PosterQualityBadge(item: ContentItem, modifier: Modifier = Modifier, seriesCard: Boolean = false) {
    if (!PosterQuality.supports(item)) return
    val target = remember(item,seriesCard) { if (seriesCard && item.isEpisode) {
        runCatching { item.toJson().optJSONObject("_app_series_parent")
            ?.let { ContentItem.fromJson(it, item.channel) } }.getOrNull()
            ?.takeIf { it.isSeries && !it.isEpisode } ?: item
    } else item }
    key(target.channel, target.tmdbId, target.title, target.season, target.episode) {
        val active = LocalBadgesActive.current
        val height by produceState(0, target.rawJson, active) {
            if (!active) return@produceState
            PosterQuality.revision.collect {
                value = withContext(Dispatchers.Default) {
                    maxOf(PosterQuality.rememberedHeight(target), ExperimentalTorrentAccess.badgeHeight(target))
                }
            }
        }
        LaunchedEffect(target.rawJson, active) {
            if (!active) return@LaunchedEffect
            delay(550)
            for (attempt in 0 until 24) {
                if (withContext(Dispatchers.Default) { ExperimentalTorrentAccess.prefetchBadge(target) }) break
                delay(1_200L + (target.title.hashCode().toLong() and 511L))
            }
        }
        PosterQuality.label(height)?.let { label ->
            Text(
                text = label,
                modifier = modifier.padding(6.dp)
                    .background(Color(0xE609111A), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}
