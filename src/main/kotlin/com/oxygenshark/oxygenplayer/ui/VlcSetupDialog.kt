package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.playback.VlcSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Диалог установки VLC. Если VLC уже стоит, его не нужно показывать. */
@Composable
fun VlcSetupDialog(onDone: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var installing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var output by remember { mutableStateOf("") }
    val script = remember { VlcSupport.installScript() }

    GlassAlertDialog(
        onDismissRequest = { if (!installing) onDismiss() },
        title = { Text(tr("Нужен VLC")) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr("Для воспроизведения нужна библиотека libVLC. Установка подключит RPM Fusion и поставит пакет vlc. " +
                            "Fedora попросит пароль администратора.")
                )
                if (script == null) {
                    Text(tr("Не удалось определить версию Fedora. Установите VLC вручную и перезапустите приложение."))
                }
                result?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (output.isNotBlank()) {
                    Text(output.takeLast(800), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = script != null && !installing,
                onClick = {
                    val command = script ?: return@Button
                    installing = true
                    result = null
                    output = ""
                    scope.launch {
                        val (code, out) = withContext(Dispatchers.IO) { VlcSupport.install(command) }
                        installing = false
                        if (code == 0 && VlcSupport.isInstalled()) {
                            onDone()
                        } else {
                            result = tr("Установка не удалась (код %s). Проверьте вывод ниже или установите VLC вручную.")
                                .replace("%s", code.toString())
                            output = out
                        }
                    }
                }
            ) {
                Text(if (installing) tr("Устанавливаю…") else tr("Установить"))
            }
        },
        dismissButton = {
            TextButton(enabled = !installing, onClick = onDismiss) { Text(tr("Позже")) }
        }
    )
}
