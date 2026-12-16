package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.playback.PlaybackController

/** Мини-панель над вкладками: текущий трек, управление, эквалайзер, режим PiP и громкость. */
@Composable
fun MiniPlayer(
    controller: PlaybackController,
    onOpen: () -> Unit = {},
    onOpenEq: () -> Unit = {},
    onTogglePip: () -> Unit = {}
) {
    var dragMs by remember { mutableStateOf<Float?>(null) }
    val track = controller.current ?: return
    val duration = controller.durationMs.coerceAtLeast(1L).toFloat()

    GlassCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverImage(track.coverPath, size = 44.dp, corner = 10.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp).clickable(onClick = onOpen)) {
                    Text(
                        track.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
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
                IconButton(onClick = onOpenEq) {
                    Icon(
                        Icons.Rounded.GraphicEq,
                        contentDescription = tr("Эквалайзер"),
                        tint = if (controller.eqEnabled) LocalTint.current.swatch else Color.White.copy(alpha = 0.55f)
                    )
                }
                IconButton(onClick = onTogglePip) {
                    Icon(
                        Icons.Rounded.PictureInPictureAlt,
                        contentDescription = tr("Мини-окно поверх всех окон"),
                        tint = Color.White.copy(alpha = 0.75f)
                    )
                }
                IconButton(onClick = { controller.toggleShuffle() }) {
                    Icon(
                        Icons.Rounded.Shuffle,
                        contentDescription = tr("Случайный порядок"),
                        tint = if (controller.shuffleEnabled) LocalTint.current.swatch else Color.White.copy(alpha = 0.45f)
                    )
                }
                IconButton(onClick = { controller.previous() }) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = tr("Назад"))
                }
                IconButton(onClick = { controller.toggle() }) {
                    Icon(
                        if (controller.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (controller.isPlaying) tr("Пауза") else tr("Играть")
                    )
                }
                IconButton(onClick = { controller.next() }) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = tr("Вперёд"))
                }
                IconButton(onClick = { controller.toggleRepeat() }) {
                    Icon(
                        if (controller.repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = tr("Повтор трека"),
                        tint = if (controller.repeatOne) LocalTint.current.swatch else Color.White.copy(alpha = 0.45f)
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatTime(dragMs?.toLong() ?: controller.positionMs),
                    style = MaterialTheme.typography.labelSmall
                )
                Slider(
                    value = dragMs ?: controller.positionMs.toFloat().coerceIn(0f, duration),
                    onValueChange = { dragMs = it },
                    onValueChangeFinished = {
                        dragMs?.let { controller.seek(it.toLong()) }
                        dragMs = null
                    },
                    valueRange = 0f..duration,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Text(formatTime(controller.durationMs), style = MaterialTheme.typography.labelSmall)
                Icon(
                    Icons.Rounded.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 12.dp).size(18.dp)
                )
                Slider(
                    value = controller.volume.toFloat(),
                    onValueChange = { controller.setVol(it.toInt()) },
                    valueRange = 0f..100f,
                    modifier = Modifier.width(110.dp)
                )
            }
        }
    }
}
