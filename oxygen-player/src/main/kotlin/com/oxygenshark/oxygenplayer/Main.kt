package com.oxygenshark.oxygenplayer

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.oxygenshark.oxygenplayer.data.AppSettings
import com.oxygenshark.oxygenplayer.playback.PlaybackController
import com.oxygenshark.oxygenplayer.ui.App
import com.oxygenshark.oxygenplayer.ui.PipMiniPlayer
import java.awt.Frame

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
        val controller = remember { PlaybackController() }
        var isFullscreen by remember { mutableStateOf(false) }
        var pipOpen by remember { mutableStateOf(false) }
        var mainFrame by remember { mutableStateOf<Frame?>(null) }

        DisposableEffect(Unit) {
            onDispose { controller.release() }
        }

        Window(
            onCloseRequest = ::exitApplication,
            title = "Oxygen Player",
            icon = painterResource("oxygen-player.png"),
            state = windowState,
            // Надёжное переключение F11: синхронизирует состояние Compose и AWT Frame,
            // чтобы выход из полноэкранного режима срабатывал с первого нажатия.
            onPreviewKeyEvent = { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.F11) {
                    val entering = !isFullscreen
                    isFullscreen = entering
                    if (entering) {
                        windowState.placement = WindowPlacement.Fullscreen
                    } else {
                        windowState.placement = WindowPlacement.Floating
                        mainFrame?.let { frame ->
                            if ((frame.extendedState and Frame.MAXIMIZED_BOTH) != 0) {
                                frame.extendedState = Frame.NORMAL
                            }
                        }
                    }
                    true
                } else {
                    false
                }
            }
        ) {
            SideEffect {
                mainFrame = this.window
            }
            App(
                controller = controller,
                isWindowFocused = !windowState.isMinimized,
                onTogglePip = { pipOpen = !pipOpen }
            )
        }

        if (pipOpen) {
            val pipState = rememberWindowState(size = DpSize(380.dp, 138.dp))
            Window(
                onCloseRequest = { pipOpen = false },
                title = "Oxygen Player Mini",
                icon = painterResource("oxygen-player.png"),
                state = pipState,
                alwaysOnTop = true,
                undecorated = true,
                transparent = true,
                resizable = false
            ) {
                PipMiniPlayer(
                    controller = controller,
                    onClosePip = { pipOpen = false }
                )
            }
        }
    }
}
