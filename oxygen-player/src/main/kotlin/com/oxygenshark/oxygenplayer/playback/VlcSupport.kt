package com.oxygenshark.oxygenplayer.playback

import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery

/** Проверка и установка libVLC на Fedora. */
object VlcSupport {

    /** Есть ли libVLC в системе. */
    fun isInstalled(): Boolean = runCatching { NativeDiscovery().discover() }.getOrDefault(false)

    /** Номер версии Fedora, например "44". Null, если определить не удалось. */
    fun fedoraVersion(): String? = runCatching {
        ProcessBuilder("rpm", "-E", "%fedora").start()
            .inputStream.bufferedReader().use { it.readText() }
            .trim()
            .takeIf { it.isNotEmpty() && it[0].isDigit() }
    }.getOrNull()

    /**
     * Команда установки: подключает RPM Fusion (если ещё не подключён) и ставит vlc.
     * VLC в Fedora берётся из RPM Fusion, поэтому без него пакет не найдётся.
     */
    fun installScript(): String? {
        val version = fedoraVersion() ?: return null
        val rpmFusion = "https://mirrors.rpmfusion.org/free/fedora/rpmfusion-free-release-$version.noarch.rpm"
        return "rpm -q rpmfusion-free-release >/dev/null 2>&1 || dnf install -y $rpmFusion && dnf install -y vlc"
    }

    /** Запускает установку через pkexec (системное окно ввода пароля). Блокирующая функция. */
    fun install(script: String): Pair<Int, String> {
        val process = ProcessBuilder("pkexec", "sh", "-c", script).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        return process.waitFor() to output
    }
}
