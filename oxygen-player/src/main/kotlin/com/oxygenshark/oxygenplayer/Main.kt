package com.oxygenshark.oxygenplayer

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.application
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.rememberWindowState
import com.oxygenshark.oxygenplayer.data.AppSettings
import com.oxygenshark.oxygenplayer.ui.App

fun main() {
    // До создания окна: WM_CLASS и ярлык/иконка для GNOME (см. DesktopIntegration.kt).
    DesktopIntegration.install(DesktopIntegration.applyWmClass())
    // Режим отрисовки выбирается в Настройках и должен быть задан до создания первого окна.
    when (AppSettings.getRender()) {
        "software" -> System.setProperty("skiko.renderApi", "SOFTWARE")
        "opengl" -> System.setProperty("skiko.renderApi", "OPENGL")
    }
    val fpsLimit = AppSettings.getFpsLimit()
    if (System.getProperty("skiko.fps.limit") == null) {
        System.setProperty("skiko.fps.limit", fpsLimit.toString())
    }
    if (!AppSettings.getVsync()) {
        System.setProperty("skiko.vsync.enabled", "false")
    }
    application {
        val windowState = rememberWindowState(size = DpSize(1100.dp, 720.dp))
        Window(
            onCloseRequest = ::exitApplication,
            title = "Oxygen Player",
            icon = painterResource("oxygen-player.png"),
            state = windowState,
            // F11 переключает полноэкранный режим окна.
            onPreviewKeyEvent = { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.F11) {
                    windowState.placement = if (windowState.placement == WindowPlacement.Fullscreen) {
                        WindowPlacement.Floating
                    } else {
                        WindowPlacement.Fullscreen
                    }
                    true
                } else {
                    false
                }
            }
        ) {
            App(isWindowFocused = !windowState.isMinimized)
        }
    }
}
