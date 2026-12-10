package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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

/** Форматирует прослушанное время: только секунды (< 1 мин), минуты и секунды (< 1 ч) или часы, минуты и секунды. */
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

/** Вкладка «Статистика»: анализ прослушанных часов, минут и секунд по каждому треку на плотной стеклянной подложке. */
@Composable
fun StatsScreen(refreshKey: Any?, isActive: Boolean = true, onPlay: (List<Track>, Int) -> Unit) {
    val rawTint = LocalTint.current.swatch
    // На тёмных оттенках (например, Black) делаем акцент светло-серебристым, чтобы цифры и графики не сливались со стеклом.
    val accent = if (rawTint.luminance() < 0.14f) Color(0xFFD8DEE9) else rawTint
    var sortByTime by remember { mutableStateOf(true) }
    var liveTick by remember { mutableStateOf(0) }

    // Обновляем статистику каждые 2 секунды только пока вкладка «Статистика» открыта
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

    // Плотная стеклянная карточка (minAlpha = 0.78f): сохраняет стиль Liquid Glass, но защищает текст от ярких обоев.
    GlassCard(Modifier.fillMaxSize(), cornerRadius = 28.dp, minAlpha = 0.78f) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val headerShape = RoundedCornerShape(20.dp)
            // Сводка: слева кольцо по топ-5 трекам, справа общее время (ч/мин/с) и лидер прослушивания.
            Row(
                Modifier.fillMaxWidth()
                    .clip(headerShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.34f),
                                accent.copy(alpha = 0.14f)
                            )
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.18f), headerShape)
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp)
            ) {
                val top = rows.take(5)
                val slices = if (sortByTime) {
                    val topSum = top.sumOf { it.listenedMs }
                    top.map { it.track.title to it.listenedMs.coerceAtLeast(1L) } +
                        listOfNotNull((listened - topSum).takeIf { it > 0L }?.let { tr("Остальные") to it })
                } else {
                    top.map { it.track.title to it.plays } +
                        listOfNotNull((total - top.sumOf { it.plays }).takeIf { it > 0L }?.let { tr("Остальные") to it })
                }

                Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
                    PlaysDonut(slices, accent, Modifier.fillMaxSize())
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$total", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
                        Text(tr("прослушиваний"), color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(tr("Статистика"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(tr("Прослушано"), color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelLarge)
                            Text(
                                formatListenedDuration(listened),
                                color = accent,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.headlineMedium
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (sortByTime) {
                                Button(onClick = { sortByTime = true }) { Text(tr("По времени")) }
                                OutlinedButton(onClick = { sortByTime = false }) { Text(tr("По запускам")) }
                            } else {
                                OutlinedButton(onClick = { sortByTime = true }) { Text(tr("По времени")) }
                                Button(onClick = { sortByTime = false }) { Text(tr("По запускам")) }
                            }
                        }
                    }
                    rows.firstOrNull()?.let { leader ->
                        Column {
                            Text(
                                if (sortByTime) tr("Лидер по времени") else tr("Самый частый трек"),
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                leader.track.title,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "${formatListenedDuration(leader.listenedMs)} · ${leader.plays} ${tr("раз")}",
                                color = Color.White.copy(alpha = 0.82f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            if (rows.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(tr("Пока ничего не прослушано"), color = Color.White.copy(alpha = 0.75f))
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(rows) { index, row ->
                        val (track, plays, trackListenedMs) = row
                        val rank = index + 1
                        val share = if (sortByTime) {
                            trackListenedMs.toFloat() / maxMetric
                        } else {
                            plays.toFloat() / maxMetric
                        }
                        val rowShape = RoundedCornerShape(16.dp)
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(rowShape)
                                .background(Color.Black.copy(alpha = if (rank <= 3) 0.34f else 0.24f))
                                .border(1.dp, Color.White.copy(alpha = if (rank <= 3) 0.20f else 0.10f), rowShape)
                                .clickable { onPlay(rows.map { it.track }, index) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // Место в рейтинге: первые три — цветом акцента.
                            Text(
                                "$rank",
                                modifier = Modifier.width(30.dp),
                                textAlign = TextAlign.Center,
                                fontWeight = FontWeight.Bold,
                                color = if (rank <= 3) accent else Color.White.copy(alpha = 0.65f),
                                style = MaterialTheme.typography.titleMedium
                            )
                            CoverImage(track.coverPath, size = 48.dp, corner = 10.dp)
                            Column(Modifier.weight(1f)) {
                                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                if (track.artist.isNotBlank()) {
                                    Text(
                                        track.artist,
                                        color = Color.White.copy(alpha = 0.75f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                // Полоска относительного времени или числа прослушиваний.
                                Box(
                                    Modifier.fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Color.White.copy(alpha = 0.16f))
                                ) {
                                    Box(
                                        Modifier.fillMaxWidth(share.coerceIn(0.04f, 1f))
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(accent)
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(124.dp)) {
                                Text(
                                    formatListenedDuration(trackListenedMs),
                                    fontWeight = FontWeight.Bold,
                                    color = if (rank <= 3) accent else Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1
                                )
                                Text(
                                    "$plays ${tr("раз")}",
                                    color = Color.White.copy(alpha = 0.68f),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Кольцо долей: каждый трек — дуга, цвет от акцента (прозрачнее к концу списка). */
@Composable
private fun PlaysDonut(slices: List<Pair<String, Long>>, accent: Color, modifier: Modifier) {
    val total = slices.sumOf { it.second }.coerceAtLeast(1L).toFloat()
    Canvas(modifier) {
        val stroke = size.minDimension * 0.18f
        val inset = stroke / 2f
        var start = -90f
        slices.forEachIndexed { i, (_, value) ->
            val sweep = value / total * 360f
            if (sweep > 3f) {
                drawArc(
                    color = accent.copy(alpha = (1f - i * 0.14f).coerceAtLeast(0.28f)),
                    startAngle = start + 1.5f,
                    sweepAngle = sweep - 3f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
            start += sweep
        }
    }
}
