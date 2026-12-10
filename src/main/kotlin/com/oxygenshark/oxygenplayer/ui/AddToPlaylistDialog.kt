package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.Playlist
import com.oxygenshark.oxygenplayer.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Окно «Добавить в плейлист»: выбрать существующий или создать новый. */
@Composable
fun AddToPlaylistDialog(track: Track, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var newName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        playlists = withContext(Dispatchers.IO) { Database.playlists() }
    }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Добавить в плейлист")) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (playlists.isEmpty()) {
                    Text(tr("Плейлистов пока нет. Создайте первый ниже."), color = Color.White.copy(alpha = 0.7f))
                }
                playlists.forEach { playlist ->
                    TextButton(
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { Database.addToPlaylist(playlist.id, track.id) }
                                onDone(tr("Добавлено в «%s»").replace("%s", playlist.name))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("${playlist.name} (${playlist.count})", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = { Text(tr("Новый плейлист")) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = newName.isNotBlank(),
                onClick = {
                    val name = newName.trim()
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            val id = Database.createPlaylist(name)
                            Database.addToPlaylist(id, track.id)
                        }
                        onDone(tr("Создан плейлист «%s»").replace("%s", name))
                    }
                }
            ) { Text(tr("Создать и добавить")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )
}
