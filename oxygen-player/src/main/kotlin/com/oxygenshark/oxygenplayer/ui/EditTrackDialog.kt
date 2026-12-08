package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.AppPaths
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.Track
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Редактирование трека: название, исполнитель, обложка (из файла или поиск в интернете) и текст (вручную или поиск в интернете). */
@Composable
fun EditTrackDialog(track: Track, onSave: (Track, String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var title by remember(track) { mutableStateOf(track.title) }
    var artist by remember(track) { mutableStateOf(track.artist) }
    var cover by remember(track) { mutableStateOf(track.coverPath) }
    // null, пока текст загружается: тогда сохранять нельзя, чтобы не стереть его.
    var lyrics by remember(track) { mutableStateOf<String?>(null) }

    // Поиск обложки в интернете
    var searchOpen by remember(track) { mutableStateOf(false) }
    var coverQuery by remember(track) {
        mutableStateOf(listOf(track.artist, track.title).filter { it.isNotBlank() }.joinToString(" "))
    }
    var coverHits by remember(track) { mutableStateOf<List<CoverHit>>(emptyList()) }
    var hiddenUrls by remember(track) { mutableStateOf<Set<String>>(emptySet()) }
    var searchingCover by remember(track) { mutableStateOf(false) }
    var searchedCover by remember(track) { mutableStateOf(false) }
    var downloadingCover by remember(track) { mutableStateOf(false) }
    var coverStatus by remember(track) { mutableStateOf<String?>(null) }

    // Поиск текста песни в интернете
    var lyricsSearchOpen by remember(track) { mutableStateOf(false) }
    var lyricsQuery by remember(track) {
        mutableStateOf(listOf(track.artist, track.title).filter { it.isNotBlank() }.joinToString(" - "))
    }
    var lyricsHits by remember(track) { mutableStateOf<List<LyricsHit>>(emptyList()) }
    var searchingLyrics by remember(track) { mutableStateOf(false) }
    var searchedLyrics by remember(track) { mutableStateOf(false) }
    var previewLyricsHit by remember(track) { mutableStateOf<LyricsHit?>(null) }

    LaunchedEffect(track) {
        lyrics = withContext(Dispatchers.IO) { Database.getLyrics(track.id) }
    }

    fun runCoverSearch() {
        val q = coverQuery.trim()
        if (q.isEmpty()) return
        scope.launch {
            searchingCover = true
            coverStatus = null
            hiddenUrls = emptySet()
            coverHits = searchCoverHits(q)
            searchingCover = false
            searchedCover = true
        }
    }

    fun runLyricsSearch() {
        val q = lyricsQuery.trim()
        if (q.isEmpty()) return
        scope.launch {
            searchingLyrics = true
            lyricsHits = searchLyricsHits(q)
            searchingLyrics = false
            searchedLyrics = true
        }
    }

    fun applyLyricsHit(hit: LyricsHit) {
        lyrics = hit.synced.ifBlank { hit.plain }
        lyricsSearchOpen = false
        previewLyricsHit = null
    }

    fun selectRemoteCover(hit: CoverHit) {
        scope.launch {
            downloadingCover = true
            coverStatus = null
            val savedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = runCatching { downloadCoverBytes(hit.fullUrl) }
                        .getOrElse { downloadCoverBytes(hit.thumbUrl) }
                    val ext = if (hit.fullUrl.lowercase().contains(".png")) "png" else "jpg"
                    val file = File(AppPaths.coversDir, "${UUID.randomUUID()}.$ext")
                    file.writeBytes(bytes)
                    file.absolutePath
                }.getOrNull()
            }
            downloadingCover = false
            if (savedPath != null) {
                cover = savedPath
                searchOpen = false
                coverStatus = null
            } else {
                coverStatus = tr("Не удалось скачать обложку")
            }
        }
    }

    val visibleHits = remember(coverHits, hiddenUrls) { coverHits.filterNot { it.thumbUrl in hiddenUrls } }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Изменить трек")) },
        text = {
            Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CoverImage(cover, size = 84.dp, corner = 14.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                pickAndStoreCover(allowGif = true)?.let {
                                    cover = it
                                    coverStatus = null
                                }
                            }) { Text(tr("Из файла")) }
                            if (searchOpen) {
                                Button(onClick = { searchOpen = false }) {
                                    Text(tr("Найти в интернете"))
                                }
                            } else {
                                OutlinedButton(onClick = {
                                    if (coverQuery.isBlank()) {
                                        coverQuery = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
                                    }
                                    lyricsSearchOpen = false
                                    searchOpen = true
                                    if (!searchedCover && coverQuery.isNotBlank()) {
                                        runCoverSearch()
                                    }
                                }) {
                                    Text(tr("Найти в интернете"))
                                }
                            }
                        }
                        if (downloadingCover) {
                            Text(
                                tr("Скачиваем обложку…"),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.75f)
                            )
                        }
                        coverStatus?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFF8A80))
                        }
                    }
                }

                if (searchOpen) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = coverQuery,
                                onValueChange = { coverQuery = it },
                                singleLine = true,
                                placeholder = { Text(tr("Название трека или исполнитель")) },
                                trailingIcon = if (coverQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { coverQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = null)
                                        }
                                    }
                                } else null,
                                modifier = Modifier
                                    .weight(1f)
                                    .onPreviewKeyEvent { e ->
                                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                                            runCoverSearch()
                                            true
                                        } else false
                                    }
                            )
                            Button(
                                onClick = { runCoverSearch() },
                                enabled = !searchingCover && coverQuery.isNotBlank()
                            ) {
                                Text(if (searchingCover) tr("Ищем…") else tr("Искать"))
                            }
                        }

                        when {
                            searchedCover && visibleHits.isEmpty() && !searchingCover -> {
                                Text(
                                    tr("Ничего не найдено"),
                                    color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            visibleHits.isNotEmpty() -> {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(4),
                                    modifier = Modifier.fillMaxWidth().height(230.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(visibleHits, key = { it.thumbUrl }) { hit ->
                                        Column(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color.White.copy(alpha = 0.05f))
                                                .clickable(enabled = !downloadingCover) { selectRemoteCover(hit) }
                                                .padding(6.dp)
                                        ) {
                                            CoverThumb(
                                                url = hit.thumbUrl,
                                                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                                onLoadFailed = { hiddenUrls = hiddenUrls + hit.thumbUrl }
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                hit.title,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                hit.source,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White.copy(alpha = 0.6f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (lyricsSearchOpen) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                tr("Поиск текста песни"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { lyricsSearchOpen = false }) {
                                Text(tr("Назад к тексту"))
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = lyricsQuery,
                                onValueChange = { lyricsQuery = it },
                                singleLine = true,
                                placeholder = { Text(tr("Исполнитель - Название трека")) },
                                trailingIcon = if (lyricsQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { lyricsQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = null)
                                        }
                                    }
                                } else null,
                                modifier = Modifier
                                    .weight(1f)
                                    .onPreviewKeyEvent { e ->
                                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                                            runLyricsSearch()
                                            true
                                        } else false
                                    }
                            )
                            Button(
                                onClick = { runLyricsSearch() },
                                enabled = !searchingLyrics && lyricsQuery.isNotBlank()
                            ) {
                                Text(if (searchingLyrics) tr("Ищем…") else tr("Искать"))
                            }
                        }

                        when {
                            searchedLyrics && lyricsHits.isEmpty() && !searchingLyrics -> {
                                Text(
                                    tr("Ничего не найдено. Попробуйте формат «Исполнитель - Название»"),
                                    color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            lyricsHits.isNotEmpty() -> {
                                LazyColumn(
                                    modifier = Modifier.fillMaxWidth().height(250.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(lyricsHits) { hit ->
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color.White.copy(alpha = 0.05f))
                                                .clickable { applyLyricsHit(hit) }
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    hit.title,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    fontWeight = FontWeight.SemiBold,
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                                val meta = buildList {
                                                    if (hit.artist.isNotBlank()) add(hit.artist)
                                                    if (hit.album.isNotBlank()) add(hit.album)
                                                    add(hit.source)
                                                }.joinToString(" · ") + if (hit.durationMs > 0L) "  " + formatTime(hit.durationMs) else ""
                                                Text(
                                                    meta,
                                                    color = Color.White.copy(alpha = 0.68f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                            IconButton(onClick = { previewLyricsHit = hit }) {
                                                Icon(Icons.Rounded.Visibility, contentDescription = tr("Предпросмотр"))
                                            }
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(Color.White.copy(alpha = 0.14f))
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Text(kindLabel(lyricsKind(hit)), style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        label = { Text(tr("Название")) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        singleLine = true,
                        label = { Text(tr("Исполнитель")) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            tr("Текст по таймкодам"),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                        OutlinedButton(
                            enabled = lyrics != null,
                            onClick = {
                                if (lyricsQuery.isBlank()) {
                                    lyricsQuery = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - ")
                                }
                                searchOpen = false
                                lyricsSearchOpen = true
                                if (!searchedLyrics && lyricsQuery.isNotBlank()) {
                                    runLyricsSearch()
                                }
                            }
                        ) {
                            Text(tr("Найти текст в интернете"))
                        }
                    }
                    OutlinedTextField(
                        value = lyrics.orEmpty(),
                        onValueChange = { lyrics = it },
                        enabled = lyrics != null,
                        placeholder = { Text(tr("[00:12.50] первая строка\n[00:17.00] вторая строка")) },
                        modifier = Modifier.fillMaxWidth().height(190.dp)
                    )
                    Text(
                        tr("Формат: [минуты:секунды.сотые] текст. Строка без таймкода не подсвечивается."),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.6f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = title.isNotBlank() && lyrics != null && !downloadingCover,
                onClick = {
                    onSave(
                        track.copy(title = title.trim(), artist = artist.trim(), coverPath = cover),
                        lyrics.orEmpty()
                    )
                }
            ) { Text(tr("Сохранить")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )

    previewLyricsHit?.let { hit ->
        GlassAlertDialog(
            onDismissRequest = { previewLyricsHit = null },
            title = { Text("${hit.artist} — ${hit.title}".trim(' ', '—')) },
            text = {
                Column(
                    Modifier.fillMaxWidth().height(340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = hit.synced.ifBlank { hit.plain },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                }
            },
            confirmButton = {
                Button(onClick = { applyLyricsHit(hit) }) {
                    Text(tr("Выбрать этот текст"))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { previewLyricsHit = null }) {
                    Text(tr("Закрыть"))
                }
            }
        )
    }
}
