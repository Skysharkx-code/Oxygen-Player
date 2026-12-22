# Changelog

## [2.1.1] — 2026-12-22

### Added
- **Theme from the current track's cover** (`CoverTint.kt`, `App.kt`, `PipMiniPlayer.kt`, `AppSettings.kt`, `Lang.kt`): Settings → Tint → "Theme from the current track's cover". The accent colour is taken from the dominant vivid hue of the cover (12 hue buckets, cached for the last 64 covers, computed off the UI thread) and the whole interface fades to it over 0.8 s whenever the track changes. Tracks without a cover use Mint. The wallpaper-based buttons keep working. Switching the option off returns to the last manually chosen tint. The mini player window follows the same colour.

## [2.1.0] — 2026-12-20

### Added
- **Gapless playback** (`MpvPlayer.kt`, `PlaybackController.kt`): the next track is appended to the mpv playlist right after the current one starts (`--gapless-audio=yes`), so the transition has no pause. Works with shuffle (the preloaded track is the one `Next` will play) and with repeat-one. Crossfade, when enabled, replaces gapless. Preload is dropped on seek-independent changes: manual track switch, stop, shuffle/repeat toggle, crossfade change.
- **Output device selection** (`AudioDevicePicker.kt`, `MpvSupport.kt`, `AppSettings.kt`): Settings → Sound → "Output device" lists devices reported by `mpv --audio-device=help`; the choice is saved and applied live to all mpv processes.
- **Error log** (`ErrorLog.kt`, `ErrorLogDialog.kt`, `Main.kt`): Settings → Diagnostics → "Error log" shows a report (app, OS, Java, mpv and PipeWire versions, current audio settings, last events) with Copy / Refresh / Clear buttons. mpv warnings and errors, player errors and uncaught exceptions are recorded; the log is also written to `~/.local/share/oxygen-player/oxygen-player.log`.

## [1.2.0] — 2026-12-20

### Changed
- **Audio engine: libVLC replaced by mpv** (`MpvPlayer.kt` new, `VlcPlayer.kt` removed, `PlaybackController.kt`, `MpvSupport.kt`, `MpvSetupDialog.kt`, `App.kt`, `Lang.kt`): playback now runs through an `mpv` process controlled over JSON IPC (unix socket), with native PipeWire output (`--ao=pipewire,pulse,alsa`). The process stays alive between tracks, so the audio stream is no longer recreated for every track. This removes the need for the pause/resume "audio kick", fresh-`MediaPlayer` and delayed-release workarounds. Crossfade uses a second, lazily started `mpv` process; the roles are swapped at the end of a fade.
- **Beat analyzer** (`AudioBeatAnalyzer.kt`): decodes with `mpv` first (raw PCM), then `ffmpeg`, then `cvlc`.
- **Setup dialog**: now offers to install `mpv` (RPM Fusion) instead of `vlc`.
- libVLC (`vlcj`) is kept only as a fallback for video wallpapers and animated covers.

### Added
- Stale `mpv` processes left by a killed app instance are cleaned up on the next start; `mpv` is also stopped by a JVM shutdown hook.

### Requires
- `mpv` installed (Fedora: RPM Fusion Free, `sudo dnf install -y mpv`), mpv 0.36 or newer recommended for `--ao=pipewire`.

## [1.1.7] — 2026-12-19

### Fixed
- **Skipped Start Time on Next Track** (`PlaybackController.kt`): fixed an issue where the timeline/lyrics would visually jump to 2-3 seconds at the very beginning of a newly played track by properly setting the monotonic anchor to 0 on `playAt()` and filtering out stale/jumpy `timeChanged` events from libVLC's buffering phase.

- **Audio Starts at 2-3 s After Auto-Advance** (`VlcPlayer.kt`, `PlaybackController.kt`): the problem was in the audio itself, not in the timeline. The 60 ms pause/resume "audio kick" ran during libVLC's start-up buffering and ate the beginning of the next track. It is now skipped on automatic transition to the next track (`play(path, audioKick = false)`); it stays for manual switching and repeat.

## [1.1.6] — 2026-12-19

### Added
- **Reset Audio Button** (`App.kt`, `PlaybackController.kt`, `Lang.kt`): added a "Reset audio" ("Сбросить звук") button in Settings → Audio that releases VLC, restarts `pipewire`, `pipewire-pulse`, and `wireplumber`, and resumes playback at the saved position.

### Changed
- **Minimalist Statistics Screen** (`StatsScreen.kt`): replaced the thick donut chart and heavy bordered cards with a clean header, segmented pill switcher, compact metrics strip, thin top-5 distribution bar, and slim list rows with subtle dividers.
- **Redesigned PiP Mini Player** (`PipMiniPlayer.kt`, `Main.kt`): sleeker floating card layout (`368×118 dp`) with larger cover art, compact transport buttons, circular Play/Pause highlight, and a thin bottom progress bar.

### Fixed
- **F11 Fullscreen Toggle** (`Main.kt`): removed the separate `isFullscreen` boolean, added a 200 ms debounce, explicitly cleared `GraphicsDevice.fullScreenWindow`, and restored previous window bounds on exit.
- **PiP Mini Player Dragging** (`PipMiniPlayer.kt`, `Main.kt`): moved drag state into a remembered holder, keyed `pointerInput` on `window` so playback ticks don't cancel dragging, removed `requestFocus()` during drag, and applied window position updates via `SwingUtilities.invokeLater` so the mini-player drags smoothly while playing regardless of where the main window is.

## [1.1.5] — 2026-12-19

### Fixed
- **Silent Track on Track Switch** (`VlcPlayer.kt`): enabled the guarded one-shot pause/resume (60 ms) and volume/mute restore on every `play(path)` call instead of only on `repeatOne` / same-track replay, fixing missing audio when switching to the previous or next track on PipeWire/PulseAudio.

## [1.1.4] — 2026-12-19

### Changed
- **Removed Equalizer** (`EqualizerDialog.kt`, `VlcPlayer.kt`, `PlaybackController.kt`, `AppSettings.kt`, `App.kt`, `MiniPlayer.kt`, `FullPlayer.kt`): completely removed the 10-band equalizer feature, UI, and settings.

### Improved
- **Memory Usage** (`build.gradle.kts`, `Common.kt`, `Wallpaper.kt`, `VlcPlayer.kt`):
  - Added JVM memory limits (`-Xmx320m`, `-XX:MaxDirectMemorySize=128m`, `-XX:+UseStringDeduplication`) alongside `-XX:G1PeriodicGCInterval=30000`.
  - Closed temporary native Skia images (`makeImageSnapshot()`, `SkiaImage.makeRaster()`) immediately after converting to Compose `ImageBitmap` to prevent native memory growth.
  - Lowered `CoverBitmapCache` cap from 160 to 48 entries.
  - Bounded `VlcPlayer`'s async `disposer` executor to 2 threads and reduced the pre-`release()` delay from 1500 ms to 600 ms.
  - Removed leftover `showEqDialog` reference in `App.kt`.

### Fixed
- **Silent Track on Repeat** (`VlcPlayer.kt`): added a guarded one-shot pause/resume (60 ms) and volume/mute restore when restarting or repeating a track so PipeWire/PulseAudio resumes audio output immediately without manual pause/unpause.

## [1.1.3] — 2026-12-19

### Fixed
- **VLC Audio Output & Repeat Silence** (`VlcPlayer.kt`):
  - Replaced `MediaPlayer` reuse on `play()` / `startCrossfade()` with a fresh `MediaPlayer` instance (releasing the old one asynchronously) so libVLC reliably re-opens PipeWire/PulseAudio output on repeat and track switches.
  - Moved `setMute(false)` / `setVolume(...)` out of the native libVLC `playing` event callback onto a dedicated daemon executor thread to avoid silent audio / event-thread deadlocks.
  - Actually implemented the fresh-`MediaPlayer`-per-track logic in `VlcPlayer.kt` (it was missing from the previous source): every `play()` / `startCrossfade()` now creates a new `MediaPlayer` (the libVLC audio output lives inside the player and stayed broken after the end of a track with repeat), and the old one is stopped and released in the background. The equalizer is re-applied to each new player.

## [1.1.2] — 2026-12-19

### Fixed
- **Playback & Repeat Audio** (`VlcPlayer.kt`):
  - Added `controls().stop()` before `media().play(path)` to cleanly reset libVLC's audio output and fix missing sound on track repeat.
  - Re-applied `setMute(false)` and target volume in the `playing` event listener so volume isn't lost after track restart.
  - Lowered local buffering with `--file-caching=150` so individual tracks start playing faster.

## [1.1.1] — 2026-12-16

### Changed
- **PiP Mini Player** (`PipMiniPlayer.kt`, `PlaybackController.kt`, `PlaylistsScreen.kt`): replaced synced lyrics line with the active playlist name (or blank space when playing outside a playlist).

### Fixed
- **PiP Cross-Workspace Dragging** (`PipMiniPlayer.kt`): switched to direct screen-coordinate window dragging so the floating mini player moves smoothly across workspaces.
- **Build & Compilation** (`Main.kt`, `VlcPlayer.kt`): fixed window reference in F11 fullscreen handler and removed invalid equalizer release call.

## [1.1.0] — 2026-12-16

### Added
- **Playlist ZIP Export** (`PlaylistsScreen.kt`, `Exporter.kt`): export individual playlists (including Smart Playlists) to numbered ZIP archives with embedded tags, covers, and `.lrc`/`.txt` files.
- **10-Band Graphic Equalizer** (`EqualizerDialog.kt`, `VlcPlayer.kt`, `PlaybackController.kt`): hardware libVLC equalizer (60 Hz – 16 kHz) with presets (*Flat*, *Bass Boost*, *Eurobeat*, *Vocal*, *Rock*, *Custom*) and preamp control.
- **Smooth Crossfade & Volume Normalization** (`PlaybackController.kt`, `VlcPlayer.kt`, `AudioBeatAnalyzer.kt`): configurable 2–8s crossfade transitions and RMS-based track loudness leveling.
- **Always-on-Top PiP Mini Player** (`PipMiniPlayer.kt`, `Main.kt`): draggable compact floating window with live synced lyrics and playback controls.
- **Smart Playlists** (`PlaylistsScreen.kt`): dynamic **Top 50** and **Top 100** playlists powered by listening time statistics.
- **Library Filters & Sorting** (`LibraryScreen.kt`): instant filtering (*All*, *No cover*, *No lyrics*) and sorting (*Default*, *By title*, *By plays*, *By duration*).
- **Per-Track Lyrics Offset (±0.1s)** (`FullPlayer.kt`, `Database.kt`): fine-tune synced lyric timing per track and click any synced or plain lyric line to seek.

### Changed
- Updated application icon to the winter edition artwork (`512x512` PNG).

### Fixed
- **F11 Fullscreen Exit** (`Main.kt`): synchronized Compose window placement with AWT `Frame` state so exiting fullscreen restores the normal window on the first key press.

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
