package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.ErrorLog
import com.oxygenshark.oxygenplayer.playback.PlaybackController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Журнал ошибок и отчёт для разработчика: сведения о системе, mpv и последние события. Кнопка копирует всё в буфер. */
@Composable
fun ErrorLogDialog(controller: PlaybackController, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var report by remember { mutableStateOf("…") }
    var reloadKey by remember { mutableStateOf(0) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(reloadKey) {
        val extra = listOf(
            "Audio device: ${controller.audioDevice}",
            "Crossfade: ${controller.crossfadeSec} s, repeat one: ${controller.repeatOne}, shuffle: ${controller.shuffleEnabled}",
            "Last error: ${controller.error ?: "-"}"
        )
        report = withContext(Dispatchers.IO) { ErrorLog.report(extra) }
    }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Журнал ошибок")) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer {
                        Text(report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
                if (copied) Text(tr("Скопировано"), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = {
                clipboard.setText(AnnotatedString(report))
                copied = true
            }) { Text(tr("Скопировать")) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    ErrorLog.clear()
                    copied = false
                    reloadKey++
                }) { Text(tr("Очистить")) }
                TextButton(onClick = {
                    copied = false
                    reloadKey++
                }) { Text(tr("Обновить")) }
                TextButton(onClick = onDismiss) { Text(tr("Закрыть")) }
            }
        }
    )
}
