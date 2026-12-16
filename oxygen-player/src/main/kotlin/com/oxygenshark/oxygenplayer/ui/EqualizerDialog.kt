package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.oxygenshark.oxygenplayer.playback.PlaybackController
import kotlin.math.roundToInt

private val EQ_FREQUENCIES = listOf("60", "170", "310", "600", "1k", "3k", "6k", "12k", "14k", "16k")

private data class EqPresetOption(val id: String, val label: String, val preamp: Float, val bands: List<Float>)

private val EQ_PRESETS = listOf(
    EqPresetOption("flat", "Ровный", 0f, listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    EqPresetOption("bass", "Бас", 0f, listOf(6.5f, 5.0f, 3.0f, 1.0f, 0f, 0f, 0f, 1.0f, 1.5f, 2.0f)),
    EqPresetOption("eurobeat", "Eurobeat", 0f, listOf(5.5f, 4.0f, 1.5f, -1.0f, 0.5f, 2.0f, 3.5f, 4.5f, 5.0f, 5.5f)),
    EqPresetOption("vocal", "Вокал", 0f, listOf(-2.0f, -1.5f, 0f, 2.5f, 4.5f, 4.5f, 3.0f, 1.0f, 0f, -1.0f)),
    EqPresetOption("rock", "Рок", 0f, listOf(4.5f, 3.0f, 1.0f, -1.0f, -0.5f, 1.5f, 3.5f, 4.5f, 4.5f, 4.5f))
)

/** Диалог 10-полосного графического эквалайзера VLC с пресетами. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerDialog(controller: PlaybackController, onDismiss: () -> Unit) {
    val enabled = controller.eqEnabled
    val preset = controller.eqPreset
    val preamp = controller.eqPreamp
    val bands = controller.eqBands

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.width(640.dp), cornerRadius = 26.dp, minAlpha = 0.85f) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        tr("Эквалайзер"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (enabled) tr("Вкл") else tr("Выкл"),
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Switch(
                            checked = enabled,
                            onCheckedChange = { controller.updateEqualizer(enabled = it) }
                        )
                    }
                }

                // Пресеты
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EQ_PRESETS.forEach { opt ->
                        val choose = {
                            controller.updateEqualizer(
                                enabled = true,
                                preset = opt.id,
                                preamp = opt.preamp,
                                bands = opt.bands
                            )
                        }
                        if (preset == opt.id) Button(onClick = choose) { Text(tr(opt.label)) }
                        else OutlinedButton(onClick = choose) { Text(tr(opt.label)) }
                    }
                    if (preset == "custom") {
                        Button(onClick = {}) { Text(tr("Свой")) }
                    }
                }

                // Предусиление (Preamp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "${tr("Предусиление")}: ${formatDb(preamp)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.width(150.dp)
                    )
                    Slider(
                        value = preamp,
                        onValueChange = {
                            controller.updateEqualizer(enabled = true, preamp = it)
                        },
                        valueRange = -12f..12f,
                        modifier = Modifier.weight(1f)
                    )
                }

                // 10 частотных полос
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 0 until 10) {
                        val db = bands.getOrElse(i) { 0f }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.width(50.dp)
                        ) {
                            Text(
                                formatDb(db),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (enabled) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.45f)
                            )
                            VerticalSlider(
                                value = db,
                                onValueChange = { newVal ->
                                    val updated = bands.toMutableList()
                                    while (updated.size < 10) updated.add(0f)
                                    updated[i] = newVal
                                    controller.updateEqualizer(enabled = true, preset = "custom", bands = updated)
                                },
                                modifier = Modifier.height(140.dp).width(32.dp)
                            )
                            Text(
                                EQ_FREQUENCIES[i],
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onClick = {
                        controller.updateEqualizer(
                            preset = "flat",
                            preamp = 0f,
                            bands = List(10) { 0f }
                        )
                    }) {
                        Text(tr("Сбросить"))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onDismiss) {
                        Text(tr("Закрыть"))
                    }
                }
            }
        }
    }
}

private fun formatDb(db: Float): String {
    val rounded = (db * 10f).roundToInt() / 10f
    return if (rounded > 0f) "+$rounded" else "$rounded"
}

@Composable
private fun VerticalSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = -12f..12f,
        modifier = modifier
            .graphicsLayer {
                rotationZ = 270f
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(
                    Constraints(
                        minWidth = constraints.minHeight,
                        maxWidth = constraints.maxHeight,
                        minHeight = constraints.minWidth,
                        maxHeight = constraints.maxHeight
                    )
                )
                layout(placeable.height, placeable.width) {
                    placeable.place(-placeable.width, 0)
                }
            }
    )
}
