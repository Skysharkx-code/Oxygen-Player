package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.Track
import com.oxygenshark.oxygenplayer.data.TrackStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Форматирует прослушанное время: секунды (< 1 мин), минуты и секунды (< 1 ч) или часы, минуты и секунды. */
private fun formatListenedDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return when {
        hours > 0L -> "$hours ${tr("ч")} $minutes ${tr("мин")} $seconds ${tr("с")}"
        minutes > 0L -> "$minutes ${tr("мин")} $seconds ${tr("с")}"
        else -> "$seconds ${tr("с")}"
    }
}

/** Вкладка «Статистика»: минималистичная сводка и чистый рейтинг треков. */
@Composable
fun StatsScreen(refreshKey: Any?, isActive: Boolean = true, onPlay: (List<Track>, Int) -> Unit) {
    val rawTint = LocalTint.current.swatch
    val accent = if (rawTint.luminance() < 0.14f) Color(0xFFD8DEE9) else rawTint
    var sortByTime by remember { mutableStateOf(true) }
    var liveTick by remember { mutableStateOf(0) }

    LaunchedEffect(isActive) {
        if (!isActive) return@LaunchedEffect
        while (true) {
            delay(2000L)
            liveTick++
        }
    }

    val rows by produceState<List<TrackStats>>(emptyList(), refreshKey, sortByTime, liveTick) {
        value = withContext(Dispatchers.IO) { Database.topPlayed(100, sortByTime = sortByTime) }
    }
    val total by produceState(0L, refreshKey, liveTick) {
        value = withContext(Dispatchers.IO) { Database.totalPlays() }
    }
    val listened by produceState(0L, refreshKey, liveTick) {
        value = withContext(Dispatchers.IO) { Database.totalListenedMs() }
    }

    val maxMetric = if (sortByTime) {
        rows.maxOfOrNull { it.listenedMs }?.coerceAtLeast(1L) ?: 1L
    } else {
        rows.maxOfOrNull { it.plays }?.coerceAtLeast(1L) ?: 1L
    }

    GlassCard(Modifier.fillMaxSize(), cornerRadius = 28.dp, minAlpha = 0.80f) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Заголовок и минималистичный переключатель сортировки
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    tr("Статистика"),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    SortPill(
                        label = tr("По времени"),
                        selected = sortByTime,
                        accent = accent,
                        onClick = { sortByTime = true }
                    )
                    SortPill(
                        label = tr("По запускам"),
                        selected = !sortByTime,
                        accent = accent,
                        onClick = { sortByTime = false }
                    )
                }
            }

            // Компактная строка ключевых метрик
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp)
            ) {
                StatMetric(
                    label = tr("Прослушано"),
                    value = formatListenedDuration(listened),
                    accent = accent
                )
                Box(Modifier.width(1.dp).height(34.dp).background(Color.White.copy(alpha = 0.12f)))
                StatMetric(
                    label = tr("прослушиваний").replaceFirstChar { it.uppercase() },
                    value = "$total",
                    accent = Color.White
                )
                rows.firstOrNull()?.let { leader ->
                    Box(Modifier.width(1.dp).height(34.dp).background(Color.White.copy(alpha = 0.12f)))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (sortByTime) tr("Лидер по времени") else tr("Самый частый трек"),
                            color = Color.White.copy(alpha = 0.55f),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            leader.track.title,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }

            // Тонкая полоса распределения топ-5 треков
            val top = rows.take(5)
            val totalSliceValue = if (sortByTime) listened.coerceAtLeast(1L) else total.coerceAtLeast(1L)
            if (top.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.White.copy(alpha = 0.08f)),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    top.forEachIndexed { idx, item ->
                        val v = if (sortByTime) item.listenedMs else item.plays
                        val w = (v.toFloat() / totalSliceValue.toFloat()).coerceAtLeast(0.01f)
                        Box(
                            Modifier.weight(w)
                                .height(5.dp)
                                .background(accent.copy(alpha = (1f - idx * 0.16f).coerceAtLeast(0.28f)))
                        )
                    }
                    val topSum = top.sumOf { if (sortByTime) it.listenedMs else it.plays }
                    val rest = (totalSliceValue - topSum).coerceAtLeast(0L)
                    if (rest > 0L) {
                        Box(
                            Modifier.weight(rest.toFloat() / totalSliceValue.toFloat())
                                .height(5.dp)
                                .background(Color.White.copy(alpha = 0.14f))
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            if (rows.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(tr("Пока ничего не прослушано"), color = Color.White.copy(alpha = 0.65f))
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(rows) { index, row ->
                        val (track, plays, trackListenedMs) = row
                        val rank = index + 1
                        val share = if (sortByTime) {
                            trackListenedMs.toFloat() / maxMetric
                        } else {
                            plays.toFloat() / maxMetric
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onPlay(rows.map { it.track }, index) }
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "$rank",
                                modifier = Modifier.width(24.dp),
                                textAlign = TextAlign.Center,
                                fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.Medium,
                                color = if (rank <= 3) accent else Color.White.copy(alpha = 0.45f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            CoverImage(track.coverPath, size = 40.dp, corner = 8.dp)
                            Column(Modifier.weight(1f)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        track.title,
                                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        formatListenedDuration(trackListenedMs),
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (rank <= 3) accent else Color.White.copy(alpha = 0.90f),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        track.artist,
                                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                                        color = Color.White.copy(alpha = 0.55f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        "$plays ${tr("раз")}",
                                        color = Color.White.copy(alpha = 0.50f),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Box(
                                    Modifier.fillMaxWidth()
                                        .height(2.dp)
                                        .clip(RoundedCornerShape(1.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                ) {
                                    Box(
                                        Modifier.fillMaxWidth(share.coerceIn(0.03f, 1f))
                                            .height(2.dp)
                                            .clip(RoundedCornerShape(1.dp))
                                            .background(accent.copy(alpha = if (rank <= 3) 0.95f else 0.55f))
                                    )
                                }
                            }
                        }
                        if (index < rows.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 88.dp, end = 8.dp),
                                color = Color.White.copy(alpha = 0.05f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatMetric(label: String, value: String, accent: Color) {
    Column {
        Text(label, color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.labelMedium)
        Text(value, color = accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun SortPill(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val bg = if (selected) accent else Color.Transparent
    val fg = if (selected) {
        if (accent.luminance() > 0.5f) Color.Black else Color.White
    } else {
        Color.White.copy(alpha = 0.72f)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
    }
}
