package com.oxygenshark.oxygenplayer

import java.io.File

/**
 * Привязка окна к ярлыку и иконке в GNOME (X11/XWayland/Wayland).
 *
 * GNOME сопоставляет окно с .desktop по WM_CLASS == StartupWMClass. Чтобы это работало независимо от того,
 * удалось ли подменить WM_CLASS и положил ли jpackage свой ярлык, при каждом запуске:
 *  1) пробуем выставить WM_CLASS = "oxygen-player" и читаем, какое значение реально стоит;
 *  2) пишем ~/.local/share/applications/oxygen-player.desktop с StartupWMClass = это реальное значение;
 *  3) копируем иконку в ~/.local/share/icons/hicolor/512x512/apps/.
 * Всё делается best-effort и никогда не роняет приложение.
 */
object DesktopIntegration {
    const val WM_CLASS = "oxygen-player"
    private const val FALLBACK_CLASS = "com-oxygenshark-oxygenplayer-MainKt"

    private fun isLinux() = System.getProperty("os.name", "").lowercase().contains("linux")

    /** Подменяет XToolkit.awtAppClassName и возвращает фактический WM_CLASS окна. */
    fun applyWmClass(): String {
        if (!isLinux()) return WM_CLASS
        return try {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            if (toolkit.javaClass.name != "sun.awt.X11.XToolkit") return FALLBACK_CLASS
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(toolkit, WM_CLASS)
            (field.get(toolkit) as? String) ?: FALLBACK_CLASS
        } catch (_: Throwable) {
            FALLBACK_CLASS
        }
    }

    fun install(wmClass: String) {
        if (!isLinux()) return
        try {
            val home = System.getProperty("user.home") ?: return
            val dataHome = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share"

            val iconFile = File(dataHome, "icons/hicolor/512x512/apps/oxygen-player.png")
            val iconBytes = DesktopIntegration::class.java.getResourceAsStream("/oxygen-player.png")?.use { it.readBytes() }
            if (iconBytes != null && (!iconFile.exists() || iconFile.length() != iconBytes.size.toLong())) {
                iconFile.parentFile.mkdirs()
                iconFile.writeBytes(iconBytes)
            }

            val exec = System.getProperty("jpackage.app-path")?.takeIf { File(it).exists() }
                ?: "/opt/oxygen-player/bin/oxygen-player"
            val icon = if (iconFile.exists()) iconFile.absolutePath else "oxygen-player"
            val desktop = File(dataHome, "applications/oxygen-player.desktop")
            val content = """
                [Desktop Entry]
                Type=Application
                Name=Oxygen Player
                Comment=Desktop music player
                Exec=$exec %U
                Icon=$icon
                Terminal=false
                Categories=AudioVideo;Audio;Player;
                StartupWMClass=$wmClass
                StartupNotify=true
            """.trimIndent() + "\n"

            if (!desktop.exists() || desktop.readText() != content) {
                desktop.parentFile.mkdirs()
                desktop.writeText(content)
                try {
                    ProcessBuilder("update-desktop-database", desktop.parentFile.absolutePath)
                        .redirectErrorStream(true).start()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
            // Не критично: приложение работает и без ярлыка.
        }
    }
}
