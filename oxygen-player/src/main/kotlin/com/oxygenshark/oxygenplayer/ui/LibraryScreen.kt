package com.oxygenshark.oxygenplayer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class LibraryFilter(val label: String) {
    ALL("Все"),
    NO_COVER("Без обложки"),
    NO_LYRICS("Без текста")
}

private enum class LibrarySort(val label: String) {
    DEFAULT("По умолчанию"),
    TITLE("По названию"),
    PLAYS("По прослушиваниям"),
    DURATION("По длительности")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    tracks: List<Track>,
    currentId: Long?,
    status: String?,
    onAddFiles: () -> Unit,
    onAddFolder: () -> Unit,
    onAddZip: () -> Unit,
    onExportZip: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onRemove: (Track) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var sort by remember { mutableStateOf(LibrarySort.DEFAULT) }

    val lyricIds by produceState<Set<Long>>(emptySet(), tracks) {
        value = withContext(Dispatchers.IO) { Database.trackIdsWithLyrics() }
    }
    val playCounts by produceState<Map<Long, Long>>(emptyMap(), tracks, currentId) {
        value = withContext(Dispatchers.IO) { Database.playCountsByTrack() }
    }

    val filtered = remember(tracks, query, filter, sort, lyricIds, playCounts) {
        val byFilter = when (filter) {
            LibraryFilter.ALL -> tracks
            LibraryFilter.NO_COVER -> tracks.filter { it.coverPath.isNullOrBlank() }
            LibraryFilter.NO_LYRICS -> tracks.filter { it.id !in lyricIds }
        }
        val byQuery = if (query.isBlank()) byFilter else byFilter.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.artist.contains(query, ignoreCase = true) ||
                it.album.contains(query, ignoreCase = true)
        }
        when (sort) {
            LibrarySort.DEFAULT -> byQuery
            LibrarySort.TITLE -> byQuery.sortedBy { it.title.lowercase() }
            LibrarySort.PLAYS -> byQuery.sortedByDescending { playCounts[it.id] ?: 0L }
            LibrarySort.DURATION -> byQuery.sortedByDescending { it.durationMs }
        }
    }

    GlassCard(Modifier.fillMaxSize(), cornerRadius = 28.dp) {
        Column(
            Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onAddFiles) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Файлы"))
                }
                OutlinedButton(onClick = onAddFolder) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Папка"))
                }
                OutlinedButton(onClick = onAddZip) { Text("ZIP") }
                OutlinedButton(
                    onClick = onExportZip,
                    enabled = tracks.isNotEmpty()
                ) {
                    Text(tr("Экспорт в ZIP"))
                }
                Spacer(Modifier.weight(1f))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(tr("Поиск")) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    modifier = Modifier.width(240.dp)
                )
            }

            if (tracks.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LibraryFilter.entries.forEach { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(tr(f.label)) },
                            modifier = Modifier.height(32.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    LibrarySort.entries.forEach { s ->
                        FilterChip(
                            selected = sort == s,
                            onClick = { sort = s },
                            label = { Text(tr(s.label)) },
                            modifier = Modifier.height(32.dp)
                        )
                    }
                }
            }

            status?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
            }

            if (tracks.isEmpty()) {
                Text(
                    tr("Библиотека пуста. Добавьте файлы, папку или ZIP-архив."),
                    color = Color.White.copy(alpha = 0.7f)
                )
            } else {
                val countLabel = if (filtered.size == tracks.size) {
                    tr("Треков: ") + tracks.size
                } else {
                    "${tr("Показано: ")}${filtered.size} ${tr("из")} ${tracks.size}"
                }
                Text(
                    countLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.6f)
                )
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(filtered, key = { _, t -> t.id }) { index, track ->
                        TrackRow(
                            track = track,
                            playing = track.id == currentId,
                            modifier = Modifier.animateItem(),
                            onClick = { onPlay(filtered, index) },
                            onRemove = { onRemove(track) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackRow(track: Track, playing: Boolean, modifier: Modifier, onClick: () -> Unit, onRemove: () -> Unit) {
    val rowBackground by animateColorAsState(
        if (playing) Color.White.copy(alpha = 0.12f) else Color.Transparent,
        animationSpec = tween(300),
        label = "row-bg"
    )
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverImage(track.coverPath, size = 44.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (playing) FontWeight.SemiBold else FontWeight.Normal
            )
            val subtitle = listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ")
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
        }
        Text(
            formatTime(track.durationMs),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.7f)
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Rounded.Close, contentDescription = tr("Убрать из библиотеки"), tint = Color.White.copy(alpha = 0.7f))
        }
    }
}
