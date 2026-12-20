import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.1"
}

group = "com.oxygenshark"
version = "1.2.0"


dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("uk.co.caprica:vlcj:4.8.2")                       // libVLC: только резерв для видеообоев и анимированных обложек
    implementation("org.xerial:sqlite-jdbc:3.46.1.0")                 // библиотека в SQLite
    implementation("net.jthink:jaudiotagger:3.0.1")                   // теги и обложки
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("org.sejda.imageio:webp-imageio:0.1.6")           // чтение .webp для обложек
}
kotlin {
    jvmToolchain(21)
}

compose.desktop {
    application {
        mainClass = "com.oxygenshark.oxygenplayer.MainKt"
        // Skia хранит картинки в родной памяти, которую Java освобождает только при сборке мусора.
        // Картинки текста живут всю песню, попадают в старую область и без этого почти не чистятся.
        // Раз в 30 с G1 делает фоновую (не останавливающую программу) очистку, и память не копится от песни к песне.
        jvmArgs += listOf("-Xmx320m", "-XX:MaxDirectMemorySize=128m", "-XX:+UseStringDeduplication", "-XX:G1PeriodicGCInterval=30000")
        // Доступ к XToolkit.awtAppClassName: задаёт WM_CLASS окна = "oxygen-player" (см. Main.kt),
        // чтобы GNOME сопоставил окно с ярлыком и иконкой в доке.
        jvmArgs += listOf("--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED")

        nativeDistributions {
            targetFormats(TargetFormat.Rpm)
            // Модули JDK, которые подгружаются во время работы и не находятся статически:
            // java.sql — база SQLite, java.prefs — настройки (Preferences).
            modules("java.sql", "java.prefs", "java.desktop")
            packageName = "oxygen-player"
            packageVersion = "1.2.0"
            description = "Oxygen Player — local desktop music player"
            vendor = "oxygenshark"

            linux {
                menuGroup = "AudioVideo;Audio;"
                shortcut = true
                // Иконка в списке приложений: 512x512 PNG.
                iconFile.set(project.file("packaging/oxygen-player.png"))
            }
        }
    }
}

// Свой шаблон .desktop для jpackage: добавляет StartupWMClass=oxygen-player.
// jpackage берёт файл <имя-лаунчера>.desktop из --resource-dir вместо стандартного шаблона.
// Доступ через рефлексию, чтобы сборка не ломалась, если в версии плагина нет этого свойства.
tasks.matching { it.javaClass.name.contains("JPackageTask") || it.javaClass.name.contains("AbstractJPackage") }.configureEach {
    try {
        val getter = javaClass.methods.firstOrNull { it.name == "getJpackageResources" && it.parameterCount == 0 }
        @Suppress("UNCHECKED_CAST")
        val prop = getter?.invoke(this) as? org.gradle.api.file.DirectoryProperty
        prop?.set(layout.projectDirectory.dir("packaging/jpackage-resources"))
    } catch (e: Exception) {
        logger.warn("jpackageResources недоступен, .desktop будет создан по умолчанию: ${e.message}")
    }
}
