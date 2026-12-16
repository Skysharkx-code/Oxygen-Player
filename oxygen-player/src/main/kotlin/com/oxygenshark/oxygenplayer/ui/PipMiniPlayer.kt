package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import com.oxygenshark.oxygenplayer.data.AppSettings
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.LyricLine
import com.oxygenshark.oxygenplayer.data.currentLyricIndex
import com.oxygenshark.oxygenplayer.data.parseLyrics
import com.oxygenshark.oxygenplayer.playback.PlaybackController
import com.oxygenshark.oxygenplayer.ui.theme.resolveTint
import java.awt.MouseInfo
import java.awt.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Компактное окно поверх всех окон (Picture-in-Picture / Always-on-Top) с обложкой, текущей строкой текста и управлением. */
@Composable
fun WindowScope.PipMiniPlayer(
    controller: PlaybackController,
    onClosePip: () -> Unit
) {
    val track = controller.current
    val tint = resolveTint(AppSettings.getTintId())
    val scheme = darkColorScheme(
        primary = Color.White,
        onPrimary = Color.Black,
        secondary = tint.swatch,
        background = tint.edge,
        surface = tint.mid,
        onSurface = Color.White,
        onBackground = Color.White
    )

    val lyrics by produceState<List<LyricLine>>(emptyList(), track?.id) {
        value = if (track != null) {
            withContext(Dispatchers.IO) { parseLyrics(Database.getLyrics(track.id)) }
        } else {
            emptyList()
        }
    }

    var livePosMs by remember { mutableLongStateOf(controller.positionMs) }
    LaunchedEffect(controller.isPlaying, track?.id) {
        while (true) {
            livePosMs = controller.precisePositionMs().toLong()
            delay(80L)
        }
    }

    val activeLyric = remember(lyrics, livePosMs, track?.lyricOffsetMs) {
        if (lyrics.none { it.timed }) null
        else {
            val offset = track?.lyricOffsetMs ?: 0L
            val idx = currentLyricIndex(lyrics, livePosMs - offset)
            lyrics.getOrNull(idx)?.text?.takeIf { it.isNotBlank() }
        }
    }

    var dragStartMouse by remember { mutableStateOf<Point?>(null) }
    var dragStartWindow by remember { mutableStateOf<Point?>(null) }

    CompositionLocalProvider(LocalTint provides tint, LocalContentColor provides Color.White) {
        MaterialTheme(colorScheme = scheme, typography = appTypography()) {
            GlassCard(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = {
                                window.toFront()
                                window.requestFocus()
                                dragStartMouse = MouseInfo.getPointerInfo()?.location
                                dragStartWindow = Point(window.x, window.y)
                            },
                            onDragEnd = {
                                dragStartMouse = null
                                dragStartWindow = null
                            },
                            onDragCancel = {
                                dragStartMouse = null
                                dragStartWindow = null
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val startMouse = dragStartMouse ?: return@detectDragGestures
                                val startWin = dragStartWindow ?: return@detectDragGestures
                                val curMouse = MouseInfo.getPointerInfo()?.location ?: return@detectDragGestures
                                window.setLocation(
                                    startWin.x + (curMouse.x - startMouse.x),
                                    startWin.y + (curMouse.y - startMouse.y)
                                )
                            }
                        )
                    },
                cornerRadius = 22.dp,
                minAlpha = 0.86f
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CoverImage(track?.coverPath, size = 46.dp, corner = 10.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                track?.title ?: "Oxygen Player",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                activeLyric ?: track?.artist?.takeIf { it.isNotBlank() } ?: tr("Ожидание трека"),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (activeLyric != null) tint.swatch else Color.White.copy(alpha = 0.72f)
                            )
                        }
                        IconButton(onClick = onClosePip, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = tr("Закрыть мини-окно"),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        IconButton(onClick = { controller.previous() }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = tr("Назад"))
                        }
                        IconButton(onClick = { controller.toggle() }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                if (controller.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (controller.isPlaying) tr("Пауза") else tr("Играть"),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        IconButton(onClick = { controller.next() }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = tr("Вперёд"))
                        }
                    }
                }
            }
        }
    }
}
