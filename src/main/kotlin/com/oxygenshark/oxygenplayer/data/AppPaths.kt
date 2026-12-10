package com.oxygenshark.oxygenplayer.data

import java.io.File

/** Папки приложения: по стандарту XDG, например ~/.local/share/oxygen-player. */
object AppPaths {
    private val home = System.getProperty("user.home")
    private val base = System.getenv("XDG_DATA_HOME") ?: "$home/.local/share"

    val dataDir: File = File(base, "oxygen-player").apply {
        if (!exists()) {
            val legacy = File(base, "mint-player")
            if (legacy.exists()) {
                legacy.copyRecursively(this, overwrite = false)
            }
        }
        mkdirs()
    }
    val coversDir: File = File(dataDir, "covers").apply { mkdirs() }
    val importedDir: File = File(dataDir, "imported").apply { mkdirs() }
    val databaseFile: File = File(dataDir, "library.db")
}
