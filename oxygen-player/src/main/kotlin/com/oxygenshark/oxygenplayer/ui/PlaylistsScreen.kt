package com.oxygenshark.oxygenplayer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.Exporter
import com.oxygenshark.oxygenplayer.data.Importer
import com.oxygenshark.oxygenplayer.data.Playlist
import com.oxygenshark.oxygenplayer.data.Track
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SMART_TOP_50_ID = -50L
private const val SMART_TOP_100_ID = -100L

/** Экран плейлистов: умные автоплейлисты (Топ-50, Топ-100), пользовательские плейлисты и экспорт в ZIP. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaylistsScreen(
    version: Int,
    shuffleEnabled: Boolean,
    onChanged: () -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit,
    onPlayShuffled: (List<Track>, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var selected by remember { mutableStateOf<Playlist?>(null) }
    var newName by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var importStatus by remember { mutableStateOf<String?>(null) }
    var addMenuOpen by remember { mutableStateOf(false) }

    val top50Count by produceState(0, version) {
        value = withContext(Dispatchers.IO) { Database.topPlayed(50, sortByTime = true).size }
    }
    val top100Count by produceState(0, version) {
        value = withContext(Dispatchers.IO) { Database.topPlayed(100, sortByTime = true).size }
    }

    val smartPlaylists = remember(top50Count, top100Count, Lang.code) {
        listOf(
            Playlist(SMART_TOP_50_ID, tr("Топ-50"), top50Count, null),
            Playlist(SMART_TOP_100_ID, tr("Топ-100"), top100Count, null)
        )
    }

    LaunchedEffect(version, smartPlaylists) {
        playlists = withContext(Dispatchers.IO) { Database.playlists() }
        selected = selected?.let { s ->
            smartPlaylists.firstOrNull { it.id == s.id } ?: playlists.firstOrNull { it.id == s.id }
        }
    }

    val tracks by produceState<List<Track>>(emptyList(), selected?.id, version) {
        value = when (val id = selected?.id) {
            null -> emptyList()
            SMART_TOP_50_ID -> withContext(Dispatchers.IO) { Database.topPlayed(50, sortByTime = true).map { it.track } }
            SMART_TOP_100_ID -> withContext(Dispatchers.IO) { Database.topPlayed(100, sortByTime = true).map { it.track } }
            else -> withContext(Dispatchers.IO) { Database.playlistTracks(id) }
        }
    }

    fun importIntoSelected(names: Set<String>, action: () -> Any?) {
        val playlist = selected ?: return
        if (playlist.id < 0L) return
        scope.launch {
            importing = true
            importStatus = tr("Импорт в плейлист…")
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val before = Database.allTracks().map { it.id }.toSet()
                    action()
                    Database.allTracks()
                        .filter { it.id !in before || (names.isNotEmpty() && File(it.path).name in names) }
                        .onEach { Database.addToPlaylist(playlist.id, it.id) }
                        .size
                }
            }
            importing = false
            importStatus = result.fold(
                onSuccess = { tr("Добавлено в плейлист: ") + it },
                onFailure = { tr("Ошибка импорта: ") + it.message }
            )
            onChanged()
        }
    }

    GlassCard(Modifier.fillMaxSize(), cornerRadius = 28.dp) {
        Row(
            Modifier.fillMaxSize().padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Column(Modifier.width(280.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Плейлисты"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        placeholder = { Text(tr("Название")) },
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = newName.isNotBlank(),
                        onClick = {
                            val name = newName.trim()
                            scope.launch {
                                withContext(Dispatchers.IO) { Database.createPlaylist(name) }
                                newName = ""
                                onChanged()
                            }
                        }
                    ) { Text(tr("Создать")) }
                }

                // Умные автоплейлисты: Топ-50 и Топ-100
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    smartPlaylists.forEach { sp ->
                        val isSelected = sp.id == selected?.id
                        val rowBackground by animateColorAsState(
                            if (isSelected) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f),
                            animationSpec = tween(250),
                            label = "smart-bg"
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(rowBackground)
                                .clickable {
                                    selected = sp
                                    importStatus = null
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = LocalTint.current.swatch,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                sp.name,
                                Modifier.weight(1f).padding(horizontal = 10.dp),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${sp.count}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                LazyColumn(Modifier.fillMaxSize()) {
                    items(playlists, key = { it.id }) { playlist ->
                        val isSelected = playlist.id == selected?.id
                        val rowBackground by animateColorAsState(
                            if (isSelected) Color.White.copy(alpha = 0.12f) else Color.Transparent,
                            animationSpec = tween(300),
                            label = "playlist-bg"
                        )
                        Row(
                            Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(rowBackground)
                                .clickable {
                                    selected = playlist
                                    importStatus = null
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverImage(playlist.coverPath, size = 36.dp, corner = 8.dp)
                            Text(
                                playlist.name,
                                Modifier.weight(1f).padding(horizontal = 10.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${playlist.count}",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }

            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val current = selected
                if (current == null) {
                    Text(
                        tr("Выберите плейлист слева или создайте новый. Добавить трек можно через меню ⋮ в полном плеере."),
                        color = Color.White.copy(alpha = 0.7f)
                    )
                } else {
                    val isSmart = current.id < 0L
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (isSmart) {
                            Box(
                                modifier = Modifier
                                    .size(96.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(LocalTint.current.swatch.copy(alpha = 0.25f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = LocalTint.current.swatch,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                        } else {
                            CoverImage(current.coverPath, size = 96.dp, corner = 18.dp)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                current.name,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isSmart) {
                                Text(
                                    tr("Умный автоплейлист на основе времени прослушивания"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.7f)
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(enabled = tracks.isNotEmpty(), onClick = { onPlay(tracks, 0, current.name) }) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("Играть плейлист"))
                                }
                                OutlinedButton(
                                    enabled = tracks.isNotEmpty(),
                                    onClick = {
                                        val target = chooseSaveZipFile()
                                        if (target != null) {
                                            scope.launch {
                                                importStatus = tr("Экспорт в ZIP…")
                                                val result = withContext(Dispatchers.IO) {
                                                    runCatching { Exporter.exportToZip(tracks, target, numbered = true) }
                                                }
                                                importStatus = result.fold(
                                                    onSuccess = { tr("Экспортировано треков: ") + it },
                                                    onFailure = { tr("Ошибка экспорта: ") + it.message }
                                                )
                                            }
                                        }
                                    }
                                ) {
                                    Text(tr("Экспорт в ZIP"))
                                }
                                if (!isSmart) {
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            val path = withContext(Dispatchers.IO) { pickAndStoreCover(allowGif = true) }
                                            if (path != null) {
                                                withContext(Dispatchers.IO) { Database.setPlaylistCover(current.id, path) }
                                                onChanged()
                                            }
                                        }
                                    }) { Text(tr("Сменить обложку")) }
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) { Database.deletePlaylist(current.id) }
                                            selected = null
                                            onChanged()
                                        }
                                    }) { Text(tr("Удалить")) }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (!isSmart) {
                                    Box {
                                        OutlinedButton(enabled = !importing, onClick = { addMenuOpen = true }) {
                                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(tr("Добавить"))
                                        }
                                        DropdownMenu(expanded = addMenuOpen, onDismissRequest = { addMenuOpen = false }) {
                                            DropdownMenuItem(
                                                text = { Text(tr("Добавить файлы")) },
                                                onClick = {
                                                    addMenuOpen = false
                                                    val files = chooseFiles(multi = true, filter = AUDIO_FILTER)
                                                    if (files.isNotEmpty()) {
                                                        importIntoSelected(files.map { it.name }.toSet()) { Importer.importPaths(files) }
                                                    }
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(tr("Добавить папку")) },
                                                onClick = {
                                                    addMenuOpen = false
                                                    val dirs = chooseFiles(dirs = true)
                                                    if (dirs.isNotEmpty()) {
                                                        val names = dirs.flatMap { d -> d.walkTopDown().filter { it.isFile }.map { it.name }.toList() }
                                                        importIntoSelected(names.toSet()) { Importer.importPaths(dirs) }
                                                    }
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(tr("Добавить ZIP-архив")) },
                                                onClick = {
                                                    addMenuOpen = false
                                                    val zip = chooseFiles(filter = ZIP_FILTER).firstOrNull()
                                                    if (zip != null) importIntoSelected(emptySet()) { Importer.importZip(zip) }
                                                }
                                            )
                                        }
                                    }
                                }
                                if (shuffleEnabled) {
                                    Button(
                                        enabled = tracks.isNotEmpty(),
                                        onClick = { onPlayShuffled(tracks, current.name) }
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(tr("Случайный порядок"))
                                    }
                                } else {
                                    OutlinedButton(
                                        enabled = tracks.isNotEmpty(),
                                        onClick = { onPlayShuffled(tracks, current.name) }
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(tr("Случайный порядок"))
                                    }
                                }
                            }
                            importStatus?.let {
                                Text(it, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
                            }
                        }
                    }

                    if (tracks.isEmpty()) {
                        Text(tr("В плейлисте пока нет треков."), color = Color.White.copy(alpha = 0.6f))
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                                Row(
                                    Modifier
                                        .animateItem()
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onPlay(tracks, index, current.name) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CoverImage(track.coverPath, size = 44.dp)
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (track.artist.isNotBlank()) {
                                            Text(
                                                track.artist,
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
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
