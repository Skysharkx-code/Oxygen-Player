# Changelog

## [1.0.3] — 2026-12-16

### Fixed
- **Visualizer Anti-Jitter & Liquid Smoothing** (`AudioBeatAnalyzer.kt`, `FullPlayer.kt`): added temporal envelope smoothing across 20 ms FFT frames, 5-band spatial blending, frame-rate-independent exponential damping, and a phase-locked playback clock in the visualizer to eliminate VLC 250 ms timestamp jumps and micro-jitter on fast Eurobeat tracks.

## [1.0.2] — 2026-12-16

### Improved
- **Dynamic Visualizer** (`AudioBeatAnalyzer.kt`, `FullPlayer.kt`): added ~140 ms beat detector debounce and tuned compression/smoothing so fast high-BPM genres like Eurobeat keep clear spectral dynamics instead of pegging all bars at 100%.

## [1.0.1] — 2026-12-10

### Added
- **Export Library to ZIP** button in the top toolbar of the Library tab (`Exporter.kt`): embeds track title, artist, album, cover art, and lyrics directly into audio file tags via `jaudiotagger`, and bundles companion `.lrc` / `.txt` lyric files alongside each track for mobile players.

## [1.0.0] — 2026-12-08

First stable release of **Oxygen Player v1.0.0**.

### Highlights & Features
- Local desktop audio player powered by **Kotlin 2.0**, **Compose Multiplatform 1.7**, and **libVLC (vlcj)**.
- **Liquid Glass** interface with adjustable opacity, blur, corner radius, 12 color themes, custom HEX color picker, and wallpapers.
- Built-in cover art search (iTunes, Deezer, MusicBrainz) and lyrics search (LRCLIB, Lyrics.ovh, Genius) directly inside the track editor dialog.
- Smooth vertical slide transitions between navigation sections.
- Syllable-aware synchronized lyric highlighting with smooth punctuation progression.
- Readable cursive (`Lora Italic`) styling for non-synchronized (`Plain Text`) lyrics.
- Listening statistics, playlists, folder & ZIP archive import, GNOME MPRIS controls, and Discord Rich Presence.
