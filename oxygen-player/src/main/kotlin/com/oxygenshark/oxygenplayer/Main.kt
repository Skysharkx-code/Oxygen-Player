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
import com.oxygenshark.oxygenplayer.data.ErrorLog
import com.oxygenshark.oxygenplayer.playback.PlaybackController
import com.oxygenshark.oxygenplayer.ui.App
import com.oxygenshark.oxygenplayer.ui.PipMiniPlayer
import java.awt.Frame
import java.awt.Rectangle

fun main() {
    // Необработанные исключения попадают в журнал ошибок (Настройки → Диагностика).
    val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        ErrorLog.error("thread ${thread.name}", throwable)
        previousHandler?.uncaughtException(thread, throwable)
    }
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
        var pipOpen by remember { mutableStateOf(false) }
        var mainFrame by remember { mutableStateOf<Frame?>(null) }
        var previousBounds by remember { mutableStateOf<Rectangle?>(null) }
        var lastF11Time by remember { mutableStateOf(0L) }

        fun toggleFullscreen() {
            val now = System.currentTimeMillis()
            if (now - lastF11Time < 200L) return
            lastF11Time = now
            val frame = mainFrame
            val gd = frame?.graphicsConfiguration?.device
            val currentlyFullscreen =
                windowState.placement == WindowPlacement.Fullscreen ||
                    (gd != null && frame != null && gd.fullScreenWindow === frame)
            if (!currentlyFullscreen) {
                previousBounds = frame?.bounds
                windowState.placement = WindowPlacement.Fullscreen
            } else {
                if (gd != null && frame != null && gd.fullScreenWindow === frame) {
                    runCatching { gd.fullScreenWindow = null }
                }
                windowState.placement = WindowPlacement.Floating
                frame?.let { f ->
                    if ((f.extendedState and Frame.MAXIMIZED_BOTH) != 0) {
                        f.extendedState = Frame.NORMAL
                    }
                    previousBounds?.let { b ->
                        f.bounds = b
                    }
                    f.revalidate()
                    f.repaint()
                }
            }
        }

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
                    toggleFullscreen()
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
            val pipState = rememberWindowState(size = DpSize(368.dp, 118.dp))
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
                SideEffect {
                    window.isAlwaysOnTop = true
                }
                PipMiniPlayer(
                    controller = controller,
                    onClosePip = { pipOpen = false }
                )
            }
        }
    }
}
