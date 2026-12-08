# Oxygen Player `v1.0.0`

[![Version](https://img.shields.io/badge/version-1.0.0-00d2ff?style=flat-square)](https://github.com/oxygenshark/oxygen-player/releases)
[![Platform](https://img.shields.io/badge/platform-Linux%20(Fedora%20%2F%20RPM)-51a2da?style=flat-square)](https://fedoraproject.org/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7f52ff?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Compose Desktop](https://img.shields.io/badge/Compose%20Multiplatform-1.7.1-4285f4?style=flat-square)](https://www.jetbrains.com/lp/compose-multiplatform/)

Локальный десктопный музыкальный плеер для Linux с интерфейсом **Liquid Glass**, синхронизированными текстами песен (karaoke / word-level & line-level), встроенным поиском обложек и текстов, визуализатором, статистикой прослушиваний и интеграцией с GNOME MPRIS и Discord Rich Presence.

---

## Возможности `v1.0.0`

- **Интерфейс Liquid Glass** — полупрозрачные стеклянные панели с настройкой плотности, размытия, скругления, шрифтов и 12 цветовых оттенков (+ произвольный HEX-цвет) и живыми/статичными обоями.
- **Умный движок текстов и ритма (`LyricRhythmAnalyzer`)** — плавная подсветка слов и строк с учётом слогового темпа языка и микропауз на знаках препинания; несинхронизированные тексты (`Plain Text`) отображаются читаемым курсивом (`Lora Italic`).
- **Встроенный поиск обложек и текстов** — поиск обложек (iTunes, Deezer, MusicBrainz) и текстов с таймкодами или без (LRCLIB, Lyrics.ovh, Genius) прямо внутри окна редактирования трека, плюс поддержка локальных изображений и GIF.
- **Библиотека и плейлисты** — импорт отдельных аудиофайлов, папок и `.zip`-архивов в локальную базу SQLite, чтение метаданных через `jaudiotagger`, создание и перемешивание плейлистов.
- **Интеграция с системой** — управление из системного трея / панели GNOME через **MPRIS**, статус в **Discord Rich Presence**, автоматическая регистрация ярлыка `.desktop` и иконки `512x512`.
- **Горячие клавиши:**
  - `Space` — пауза / воспроизведение
  - `←` / `→` — перемотка на ±5 секунд
  - `↑` / `↓` — громкость ±5%
  - `F1` / `F2` — предыдущий / следующий трек
  - `F11` — полноэкранный режим

---

## Требования

Для сборки и работы на **Fedora / RHEL-совместимых дистрибутивах** нужны JDK 21, Gradle, `rpm-build` и `vlc` (для движка воспроизведения `vlcj`):

```bash
sudo dnf install -y java-21-openjdk-devel gradle rpm-build vlc
```

---

## Быстрая установка и сборка

### Вариант 1: Автоматическая сборка и установка `.rpm`

В корне репозитория есть готовый скрипт `install.sh`:

```bash
chmod +x install.sh
./install.sh
```

Скрипт соберёт `.rpm`-пакет версии `1.0.0` и установит его через `sudo dnf install -y`.

### Вариант 2: Ручная сборка и запуск

```bash
cd oxygen-player

# Запуск в режиме разработки без установки пакета
gradle run

# Сборка RPM-пакета
gradle packageRpm
```

Готовый пакет появится в:
`oxygen-player/build/compose/binaries/main/rpm/oxygen-player-1.0.0-1.x86_64.rpm`

Установить его вручную:
```bash
sudo dnf install -y oxygen-player/build/compose/binaries/main/rpm/oxygen-player-1.0.0-1.x86_64.rpm
```

---

## Структура репозитория

```text
.
├── .github/workflows/build.yml   # GitHub Actions: автоматическая сборка RPM
├── install.sh                    # Скрипт сборки и установки RPM в Fedora
├── CHANGELOG.md                  # История изменений (релиз v1.0.0)
├── LICENSE                       # Лицензия MIT
├── README.md                     # Документация и инструкция
└── oxygen-player/                # Исходный код проекта (Kotlin + Compose Desktop)
    ├── build.gradle.kts          # Конфигурация Gradle и jpackage (v1.0.0)
    ├── packaging/                # Иконка 512x512, .desktop-шаблон и скрипт ярлыка
    └── src/main/
        ├── kotlin/com/oxygenshark/oxygenplayer/
        │   ├── data/             # SQLite БД, импортёр, парсер LRC и анализатор ритма
        │   ├── playback/         # VLCj плеер, MPRIS и Discord Rich Presence
        │   └── ui/               # Экраны, Liquid Glass компоненты, плеер, диалоги
        └── resources/            # Шрифты (OFL), иконка и MPRIS D-Bus мост
```

---

## Иконка в доке GNOME

При запуске Oxygen Player автоматически регистрирует ярлык `~/.local/share/applications/oxygen-player.desktop` и копирует иконку в `~/.local/share/icons/hicolor/512x512/apps/` (`DesktopIntegration.kt`). При запуске через `gradle run` без установки `.rpm` можно также выполнить:

```bash
./oxygen-player/packaging/install-desktop.sh
```
