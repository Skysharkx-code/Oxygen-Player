package com.oxygenshark.oxygenplayer.data

import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.Types

/** Плейлист, число треков в нём и обложка (если выбрана). */
data class Playlist(val id: Long, val name: String, val count: Int, val coverPath: String?)

/** Строка статистики по треку: сам трек, число запусков и реально прослушанное время в мс. */
data class TrackStats(val track: Track, val plays: Long, val listenedMs: Long)

/** Библиотека, плейлисты и тексты в SQLite. Все методы синхронизированы, вызывать можно из любого потока. */
object Database {
    private val conn: Connection by lazy {
        DriverManager.getConnection("jdbc:sqlite:${AppPaths.databaseFile.absolutePath}").also { c ->
            c.createStatement().use { s ->
                s.executeUpdate(
                    """CREATE TABLE IF NOT EXISTS tracks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        path TEXT NOT NULL UNIQUE,
                        title TEXT NOT NULL,
                        artist TEXT NOT NULL,
                        album TEXT NOT NULL,
                        durationMs INTEGER NOT NULL,
                        coverPath TEXT,
                        lyricOffsetMs INTEGER NOT NULL DEFAULT 0
                    )"""
                )
                try {
                    s.executeUpdate("ALTER TABLE tracks ADD COLUMN lyricOffsetMs INTEGER NOT NULL DEFAULT 0")
                } catch (_: Exception) {
                }
                s.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS playlists (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, coverPath TEXT)"
                )
                try {
                    s.executeUpdate("ALTER TABLE playlists ADD COLUMN coverPath TEXT")
                } catch (_: Exception) {
                }
                s.executeUpdate(
                    """CREATE TABLE IF NOT EXISTS playlist_tracks (
                        playlistId INTEGER NOT NULL,
                        trackId INTEGER NOT NULL,
                        position INTEGER NOT NULL,
                        PRIMARY KEY (playlistId, trackId)
                    )"""
                )
                s.executeUpdate("CREATE TABLE IF NOT EXISTS lyrics (trackId INTEGER PRIMARY KEY, text TEXT NOT NULL)")
                s.executeUpdate(
                    """CREATE TABLE IF NOT EXISTS plays (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        trackId INTEGER NOT NULL,
                        playedAt INTEGER NOT NULL,
                        listenedMs INTEGER NOT NULL DEFAULT 0
                    )"""
                )
                try {
                    s.executeUpdate("ALTER TABLE plays ADD COLUMN listenedMs INTEGER")
                } catch (_: Exception) {
                }
                try {
                    s.executeUpdate("UPDATE tracks SET artist = '' WHERE artist IN ('Неизвестный исполнитель', 'Unknown Artist')")
                } catch (_: Exception) {
                }
            }
        }
    }

    private val trackColumns = "id, path, title, artist, album, durationMs, coverPath, COALESCE(lyricOffsetMs, 0)"

    private fun ResultSet.toTrack() = Track(
        id = getLong(1),
        path = getString(2),
        title = getString(3),
        artist = getString(4),
        album = getString(5),
        durationMs = getLong(6),
        coverPath = getString(7),
        lyricOffsetMs = getLong(8)
    )

    private fun exec(sql: String, vararg args: Any?) {
        conn.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, a ->
                if (a == null) ps.setNull(i + 1, Types.VARCHAR) else ps.setObject(i + 1, a)
            }
            ps.executeUpdate()
        }
    }

    private fun <T> query(sql: String, vararg args: Any?, map: (ResultSet) -> T): List<T> =
        conn.prepareStatement(sql).use { ps ->
            args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(map(rs)) } }
        }

    private fun lastInsertId(): Long =
        conn.createStatement().use { s -> s.executeQuery("SELECT last_insert_rowid()").use { rs -> rs.next(); rs.getLong(1) } }

    @Synchronized
    fun allTracks(): List<Track> = query(
        "SELECT $trackColumns FROM tracks ORDER BY artist COLLATE NOCASE, album COLLATE NOCASE, title COLLATE NOCASE"
    ) { it.toTrack() }

    /** Добавляет трек. Если такой путь уже есть, возвращает null. */
    @Synchronized
    fun insertTrack(t: Track): Track? {
        val inserted = conn.prepareStatement(
            "INSERT OR IGNORE INTO tracks(path, title, artist, album, durationMs, coverPath, lyricOffsetMs) VALUES(?,?,?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, t.path)
            ps.setString(2, t.title)
            ps.setString(3, t.artist)
            ps.setString(4, t.album)
            ps.setLong(5, t.durationMs)
            ps.setString(6, t.coverPath)
            ps.setLong(7, t.lyricOffsetMs)
            ps.executeUpdate()
        }
        if (inserted == 0) return null
        return t.copy(id = lastInsertId())
    }

    /** Убирает трек из библиотеки и из плейлистов. Сам файл остаётся на диске. */
    @Synchronized
    fun deleteTrack(id: Long) {
        exec("DELETE FROM tracks WHERE id = ?", id)
        exec("DELETE FROM playlist_tracks WHERE trackId = ?", id)
        exec("DELETE FROM lyrics WHERE trackId = ?", id)
    }

    /** Меняет название, исполнителя и обложку трека. */
    @Synchronized
    fun updateTrack(id: Long, title: String, artist: String, coverPath: String?) {
        exec("UPDATE tracks SET title = ?, artist = ?, coverPath = ? WHERE id = ?", title, artist, coverPath, id)
    }

    /** Сохраняет смещение синхронизированного текста для конкретного трека (в миллисекундах). */
    @Synchronized
    fun setTrackLyricOffset(id: Long, offsetMs: Long) {
        exec("UPDATE tracks SET lyricOffsetMs = ? WHERE id = ?", offsetMs, id)
    }

    /** Множество ID треков, у которых сохранён непустой текст. */
    @Synchronized
    fun trackIdsWithLyrics(): Set<Long> =
        query("SELECT trackId FROM lyrics WHERE LENGTH(TRIM(text)) > 0") { it.getLong(1) }.toSet()

    /** Количество запусков по каждому trackId для сортировки библиотеки. */
    @Synchronized
    fun playCountsByTrack(): Map<Long, Long> =
        query("SELECT trackId, COUNT(*) FROM plays GROUP BY trackId") { it.getLong(1) to it.getLong(2) }.toMap()

    /** Записывает запуск трека и возвращает id записи в plays для последующего учёта реальных секунд. */
    @Synchronized
    fun recordPlay(trackId: Long): Long {
        exec("INSERT INTO plays (trackId, playedAt, listenedMs) VALUES (?, ?, 0)", trackId, System.currentTimeMillis())
        return lastInsertId()
    }

    /** Обновляет фактически прослушанное время (в мс) для текущей сессии воспроизведения. */
    @Synchronized
    fun updatePlayListenedMs(playId: Long, listenedMs: Long) {
        if (playId <= 0L) return
        exec("UPDATE plays SET listenedMs = ? WHERE id = ?", listenedMs.coerceAtLeast(0L), playId)
    }

    /** Всего прослушиваний за всё время. */
    @Synchronized
    fun totalPlays(): Long = query("SELECT COUNT(*) FROM plays") { it.getLong(1) }.firstOrNull() ?: 0L

    /** Суммарное время прослушивания в мс (для новых записей — точные секунды, для старых до обновления — длительность трека). */
    @Synchronized
    fun totalListenedMs(): Long =
        query("SELECT COALESCE(SUM(CASE WHEN p.listenedMs IS NULL THEN t.durationMs ELSE p.listenedMs END), 0) FROM plays p JOIN tracks t ON t.id = p.trackId") { it.getLong(1) }
            .firstOrNull() ?: 0L

    /** Треки со статистикой прослушиваний и точным временем (по убыванию времени или запусков). */
    @Synchronized
    fun topPlayed(limit: Int, sortByTime: Boolean = true): List<TrackStats> {
        val order = if (sortByTime) "totalMs DESC, plays DESC" else "plays DESC, totalMs DESC"
        return query(
            "SELECT t.id, t.path, t.title, t.artist, t.album, t.durationMs, t.coverPath, COALESCE(t.lyricOffsetMs, 0), " +
                "COUNT(p.id) AS plays, " +
                "COALESCE(SUM(CASE WHEN p.listenedMs IS NULL THEN t.durationMs ELSE p.listenedMs END), 0) AS totalMs " +
                "FROM plays p JOIN tracks t ON t.id = p.trackId GROUP BY t.id ORDER BY $order LIMIT ?",
            limit
        ) { rs -> TrackStats(rs.toTrack(), rs.getLong(9), rs.getLong(10)) }
    }

    /** Текст песни с таймкодами. Пустая строка, если текста нет. */
    @Synchronized
    fun getLyrics(trackId: Long): String =
        query("SELECT text FROM lyrics WHERE trackId = ?", trackId) { it.getString(1) }.firstOrNull() ?: ""

    @Synchronized
    fun setLyrics(trackId: Long, text: String) {
        if (text.isBlank()) exec("DELETE FROM lyrics WHERE trackId = ?", trackId)
        else exec("INSERT OR REPLACE INTO lyrics(trackId, text) VALUES(?, ?)", trackId, text)
    }

    @Synchronized
    fun playlists(): List<Playlist> = query(
        """SELECT p.id, p.name,
                  (SELECT COUNT(*) FROM playlist_tracks pt WHERE pt.playlistId = p.id),
                  p.coverPath
           FROM playlists p ORDER BY p.name COLLATE NOCASE"""
    ) { Playlist(it.getLong(1), it.getString(2), it.getInt(3), it.getString(4)) }

    @Synchronized
    fun createPlaylist(name: String): Long {
        exec("INSERT INTO playlists(name) VALUES(?)", name)
        return lastInsertId()
    }

    /** Меняет обложку плейлиста. null — убрать обложку. */
    @Synchronized
    fun setPlaylistCover(id: Long, coverPath: String?) {
        exec("UPDATE playlists SET coverPath = ? WHERE id = ?", coverPath, id)
    }

    @Synchronized
    fun deletePlaylist(id: Long) {
        exec("DELETE FROM playlist_tracks WHERE playlistId = ?", id)
        exec("DELETE FROM playlists WHERE id = ?", id)
    }

    @Synchronized
    fun addToPlaylist(playlistId: Long, trackId: Long) {
        exec(
            """INSERT OR IGNORE INTO playlist_tracks(playlistId, trackId, position)
               VALUES(?, ?, (SELECT COALESCE(MAX(position), 0) + 1 FROM playlist_tracks WHERE playlistId = ?))""",
            playlistId, trackId, playlistId
        )
    }

    @Synchronized
    fun playlistTracks(playlistId: Long): List<Track> = query(
        """SELECT t.id, t.path, t.title, t.artist, t.album, t.durationMs, t.coverPath, COALESCE(t.lyricOffsetMs, 0)
           FROM playlist_tracks pt JOIN tracks t ON t.id = pt.trackId
           WHERE pt.playlistId = ? ORDER BY pt.position""",
        playlistId
    ) { it.toTrack() }

    /** Перемешивает порядок треков в плейлисте в случайном порядке и сохраняет его в базе. */
    @Synchronized
    fun shufflePlaylist(playlistId: Long) {
        val ids = query(
            "SELECT trackId FROM playlist_tracks WHERE playlistId = ?",
            playlistId
        ) { it.getLong(1) }.shuffled()
        ids.forEachIndexed { index, trackId ->
            exec(
                "UPDATE playlist_tracks SET position = ? WHERE playlistId = ? AND trackId = ?",
                index + 1, playlistId, trackId
            )
        }
    }
}
