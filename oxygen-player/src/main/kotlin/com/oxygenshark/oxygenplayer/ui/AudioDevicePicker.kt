package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.playback.MpvSupport
import com.oxygenshark.oxygenplayer.playback.PlaybackController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Выбор устройства вывода звука (колонки, наушники, HDMI и т.д.). Применяется сразу, без перезапуска. */
@Composable
fun AudioDevicePicker(controller: PlaybackController) {
    var devices by remember { mutableStateOf<List<MpvSupport.AudioDevice>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var expanded by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableStateOf(0) }

    LaunchedEffect(refreshKey) {
        loading = true
        devices = withContext(Dispatchers.IO) { MpvSupport.listAudioDevices() }
        loading = false
    }

    val current = controller.audioDevice
    val currentLabel = if (current == "auto") {
        tr("Автоматически")
    } else {
        devices.firstOrNull { it.name == current }?.description?.ifBlank { current } ?: current
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            tr("Устройство вывода"),
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelLarge
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                OutlinedButton(onClick = {
                    expanded = true
                    refreshKey++
                }) {
                    Text(currentLabel, maxLines = 1)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = { Text(tr("Автоматически")) },
                        onClick = {
                            controller.updateAudioDevice("auto")
                            expanded = false
                        }
                    )
                    devices.filter { it.name != "auto" }.forEach { device ->
                        DropdownMenuItem(
                            text = { Text(device.description.ifBlank { device.name }, maxLines = 1) },
                            onClick = {
                                controller.updateAudioDevice(device.name)
                                expanded = false
                            }
                        )
                    }
                }
            }
            if (loading) {
                Text(tr("Поиск устройств…"), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.6f))
            }
        }
    }
}
