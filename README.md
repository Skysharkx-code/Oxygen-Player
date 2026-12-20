# Oxygen Player `v2.1.0`

[![Version](https://img.shields.io/badge/version-1.3.0-00d2ff?style=flat-square)](https://github.com/Skysharkx-code/Oxygen-Player/releases)
[![Platform](https://img.shields.io/badge/platform-Linux%20(Fedora%20%2F%20RPM)-51a2da?style=flat-square)](https://fedoraproject.org/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7f52ff?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Compose Desktop](https://img.shields.io/badge/Compose%20Multiplatform-1.7.1-4285f4?style=flat-square)](https://www.jetbrains.com/lp/compose-multiplatform/)

A local desktop music player for Linux built with Kotlin and Compose Multiplatform, featuring a **Liquid Glass** interface, synchronized karaoke lyrics, built-in cover art and lyrics search, an audio visualizer, playback statistics, and GNOME MPRIS / Discord Rich Presence integration.

---

## Features

- **Liquid Glass UI** — Translucent glass panels with customizable opacity, blur, corner radius, fonts, 12 color themes (+ custom HEX color picker), and static or animated wallpapers.
- **Smart Lyric & Rhythm Engine (`LyricRhythmAnalyzer`)** — Smooth word-by-word and line-by-line highlighting adapted to language syllable cadence and punctuation pauses; non-synchronized lyrics (`Plain Text`) are rendered in clean, legible cursive (`Lora Italic`).
- **Built-in Cover Art & Lyrics Search** — Search album covers (iTunes, Deezer, MusicBrainz) and synced or plain lyrics (LRCLIB, Lyrics.ovh, Genius) directly inside the track editor dialog, with support for local images and GIFs.
- **Library & Playlists** — Import individual audio files, folders, or `.zip` archives into a local SQLite database, read metadata tags via `jaudiotagger`, and create or shuffle playlists.
- **Desktop Integration** — System media controls via **GNOME MPRIS**, **Discord Rich Presence** status updates, and automatic `.desktop` shortcut and `512x512` icon registration.
- **Keyboard Shortcuts:**
  - `Space` — Play / Pause
  - `←` / `→` — Seek backward / forward 5 seconds
  - `↑` / `↓` — Volume ±5%
  - `F1` / `F2` — Previous / Next track
  - `F11` — Toggle fullscreen

---

## Installation

### Fedora / RHEL-based Distributions (Prebuilt RPM)

Prebuilt `.rpm` packages are automatically built and attached to every tag on the [GitHub Releases](https://github.com/Skysharkx-code/Oxygen-Player/releases) page—no JDK or Gradle setup required.

1. Download `oxygen-player-1.3.0-1.x86_64.rpm` from the [Latest Release](https://github.com/Skysharkx-code/Oxygen-Player/releases/latest).
2. Install the package with `dnf` (audio playback needs `mpv`, which the app can install for you on first launch):

```bash
sudo dnf install -y ~/Downloads/oxygen-player-1.3.0-1.x86_64.rpm
```

*(If `mpv` is not installed, make sure RPM Fusion is enabled and run `sudo dnf install -y mpv`.)*

---

## Repository Structure

```text
.
├── .github/workflows/build.yml   # GitHub Actions CI: automated RPM build & Release
├── install.sh                    # Helper script to build & install RPM from source
├── CHANGELOG.md                  # Release notes (v1.3.0)
├── LICENSE                       # MIT License
├── README.md                     # Project documentation
└── oxygen-player/                # Source code (Kotlin + Compose Desktop)
    ├── build.gradle.kts          # Gradle & jpackage configuration (v1.3.0)
    ├── packaging/                # 512x512 icon, .desktop template & desktop installer
    └── src/main/
        ├── kotlin/com/oxygenshark/oxygenplayer/
        │   ├── data/             # SQLite DB, importer, LRC parser & rhythm analyzer
        │   ├── playback/         # mpv player (JSON IPC), MPRIS bridge & Discord Rich Presence
        │   └── ui/               # Screens, Liquid Glass components, player & dialogs
        └── resources/            # Bundled OFL fonts, app icon & MPRIS D-Bus bridge
```

---

## Building from Source (Developers)

If you want to modify the source code or test `main` before a release is published:

### Build Requirements

```bash
sudo dnf install -y java-21-openjdk-devel java-21-openjdk-jmods rpm-build mpv unzip curl
```

> **Note:** Fedora 41+ no longer ships `gradle` in its default DNF repositories. Both `install.sh` and the GitHub Actions workflow automatically download Gradle `8.10.2` if `gradle` is not already installed on your system.

### Automated Local Build & Install

```bash
chmod +x install.sh
./install.sh
```

### Manual Gradle Commands

```bash
cd oxygen-player

# Run directly in development mode
gradle run

# Build the RPM package manually
gradle packageRpm
```

The generated `.rpm` will be written to `oxygen-player/build/compose/binaries/main/rpm/`. When running via `gradle run` without installing the `.rpm`, you can register the GNOME desktop entry manually with `./oxygen-player/packaging/install-desktop.sh`.
