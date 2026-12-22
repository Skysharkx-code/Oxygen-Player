package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowScope
import com.oxygenshark.oxygenplayer.data.AppSettings
import com.oxygenshark.oxygenplayer.playback.PlaybackController
import com.oxygenshark.oxygenplayer.ui.theme.resolveTint
import java.awt.MouseInfo
import java.awt.Point
import javax.swing.SwingUtilities

private class PipDragState {
    var startMouse: Point? = null
    var startWindow: Point? = null
}

/**
 * Компактное плавающее окно поверх всех окон (Always-on-Top / PiP).
 * Перетаскивается за любую свободную область независимо от фокуса и положения основного окна.
 */
@Composable
fun WindowScope.PipMiniPlayer(
    controller: PlaybackController,
    onClosePip: () -> Unit
) {
    val track = controller.current
    val subtitle = track?.artist?.takeIf { it.isNotBlank() }
        ?: controller.currentPlaylistName?.takeIf { it.isNotBlank() }
        ?: tr("Ожидание трека")
    val tint = rememberAppTint(AppSettings.getTintId(), track?.coverPath)
    val accent = if (tint.swatch.luminance() < 0.14f) Color(0xFFD8DEE9) else tint.swatch
    val scheme = darkColorScheme(
        primary = Color.White,
        onPrimary = Color.Black,
        secondary = accent,
        background = tint.edge,
        surface = tint.mid,
        onSurface = Color.White,
        onBackground = Color.White
    )

    val duration = controller.durationMs.coerceAtLeast(1L).toFloat()
    val progress = (controller.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val dragState = remember { PipDragState() }
    val cardShape = RoundedCornerShape(22.dp)

    CompositionLocalProvider(LocalTint provides tint, LocalContentColor provides Color.White) {
        MaterialTheme(colorScheme = scheme, typography = appTypography()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
                    .clip(cardShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xEB14151A),
                                Color(0xE81C1E26)
                            )
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.14f), cardShape)
                    // pointerInput(window) не перезапускается при тиках прогресса во время воспроизведения.
                    // Не вызываем requestFocus(), чтобы GNOME/XWayland не срывал жест перетаскивания.
                    .pointerInput(window) {
                        detectDragGestures(
                            onDragStart = {
                                val pointer = MouseInfo.getPointerInfo()?.location
                                if (pointer != null) {
                                    dragState.startMouse = pointer
                                    dragState.startWindow = window.location
                                }
                            },
                            onDragEnd = {
                                dragState.startMouse = null
                                dragState.startWindow = null
                            },
                            onDragCancel = {
                                dragState.startMouse = null
                                dragState.startWindow = null
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val startMouse = dragState.startMouse
                                val startWin = dragState.startWindow
                                val curMouse = MouseInfo.getPointerInfo()?.location
                                val targetX: Int
                                val targetY: Int
                                if (startMouse != null && startWin != null && curMouse != null) {
                                    targetX = startWin.x + (curMouse.x - startMouse.x)
                                    targetY = startWin.y + (curMouse.y - startMouse.y)
                                } else {
                                    val loc = window.location
                                    targetX = loc.x + dragAmount.x.toInt()
                                    targetY = loc.y + dragAmount.y.toInt()
                                }
                                SwingUtilities.invokeLater {
                                    window.setLocation(targetX, targetY)
                                }
                            }
                        )
                    }
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CoverImage(track?.coverPath, size = 56.dp, corner = 12.dp)

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                track?.title ?: "Oxygen Player",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                subtitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.62f)
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = { controller.previous() },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.SkipPrevious,
                                        contentDescription = tr("Назад"),
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(accent.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    IconButton(
                                        onClick = { controller.toggle() },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            if (controller.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (controller.isPlaying) tr("Пауза") else tr("Играть"),
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { controller.next() },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.SkipNext,
                                        contentDescription = tr("Вперёд"),
                                        tint = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.padding(top = 2.dp),
                            verticalArrangement = Arrangement.Top,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            IconButton(
                                onClick = onClosePip,
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = tr("Закрыть мини-окно"),
                                    tint = Color.White.copy(alpha = 0.60f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Тонкий индикатор прогресса вдоль нижней кромки
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(3.dp)
                                .background(accent)
                        )
                    }
                }
            }
        }
    }
}
