package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.Track
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Найденный текст: обычный (plain) и/или с таймкодами (synced) и источник. */
data class LyricsHit(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val plain: String,
    val synced: String,
    val source: String = "LRCLIB"
)

private val WORD_TAG = Regex("<\\d+:\\d+[.:]\\d+>")

/** word — с подсветкой слов, synced — с таймкодами строк, plain — без таймкодов, null — текста нет. */
fun lyricsKind(hit: LyricsHit): String? = when {
    hit.synced.isNotBlank() && WORD_TAG.containsMatchIn(hit.synced) -> "word"
    hit.synced.isNotBlank() -> "synced"
    hit.plain.isNotBlank() -> "plain"
    else -> null
}

private fun openLyricsUrl(url: String): String =
    (URI(url).toURL().openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = true
        connectTimeout = 8000
        readTimeout = 15000
        setRequestProperty("User-Agent", "OxygenPlayer/1.0 (desktop)")
        setRequestProperty("Accept", "application/json, text/plain, */*")
        setRequestProperty("Accept-Charset", "UTF-8")
    }.getInputStream().use { it.readBytes().toString(Charsets.UTF_8) }

private fun jsonUnescape(s: String): String =
    Regex("\\\\(u[0-9a-fA-F]{4}|.)").replace(s) { m ->
        val g = m.groupValues[1]
        when {
            g.length == 5 && g[0] == 'u' -> g.substring(1).toInt(16).toChar().toString()
            g == "n" -> "\n"
            g == "r" -> "\r"
            g == "t" -> "\t"
            else -> g
        }
    }

private fun jsonField(block: String, key: String): String? =
    Regex("\"$key\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(block)?.groupValues?.get(1)?.let(::jsonUnescape)

/** Разбивает JSON-массив объектов верхнего уровня с учётом вложенных скобок и кавычек. */
private fun splitJsonObjects(jsonArray: String): List<String> {
    val result = mutableListOf<String>()
    var depth = 0
    var inString = false
    var escape = false
    var start = -1
    for (i in jsonArray.indices) {
        val c = jsonArray[i]
        if (escape) {
            escape = false
            continue
        }
        if (c == '\\' && inString) {
            escape = true
            continue
        }
        if (c == '"') {
            inString = !inString
            continue
        }
        if (inString) continue
        if (c == '{') {
            if (depth == 0) start = i
            depth++
        } else if (c == '}') {
            depth--
            if (depth == 0 && start >= 0) {
                result.add(jsonArray.substring(start, i + 1))
                start = -1
            }
        }
    }
    return result
}

private fun cleanQueryForLyrics(raw: String): String = raw
    .replace(Regex("""\[[^\]]*]"""), " ")
    .replace(
        Regex(
            """\((?:hardstyle|rawstyle|uptempo|frenchcore|nightcore|sped up|slowed|remix|bootleg|edit|extended|radio|club|original|official)[^)]*\)""",
            RegexOption.IGNORE_CASE
        ),
        " "
    )
    .replace(Regex("""\s+(?:feat\.?|ft\.?)\s+.*$""", RegexOption.IGNORE_CASE), "")
    .replace(Regex("""\s+"""), " ")
    .trim()

private fun splitArtistTitle(query: String): Pair<String, String>? {
    val separators = listOf(" - ", " – ", " — ")
    for (sep in separators) {
        val idx = query.indexOf(sep)
        if (idx > 0 && idx + sep.length < query.length) {
            val artist = query.substring(0, idx).trim()
            val title = query.substring(idx + sep.length).trim()
            if (artist.isNotBlank() && title.isNotBlank()) return artist to title
        }
    }
    return null
}

private fun fetchLrclib(q: String): List<LyricsHit> = runCatching {
    val url = "https://lrclib.net/api/search?q=" + URLEncoder.encode(q, "UTF-8")
    val json = openLyricsUrl(url)
    splitJsonObjects(json).map { block ->
        val seconds = Regex("\"duration\"\\s*:\\s*([0-9.]+)").find(block)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        LyricsHit(
            title = jsonField(block, "trackName").orEmpty(),
            artist = jsonField(block, "artistName").orEmpty(),
            album = jsonField(block, "albumName").orEmpty(),
            durationMs = (seconds * 1000).toLong(),
            plain = jsonField(block, "plainLyrics").orEmpty(),
            synced = jsonField(block, "syncedLyrics").orEmpty(),
            source = "LRCLIB"
        )
    }.filter { lyricsKind(it) != null }
}.getOrDefault(emptyList())

private fun fetchLrclibStructured(artist: String, title: String): List<LyricsHit> = runCatching {
    val url = "https://lrclib.net/api/search?artist_name=" +
        URLEncoder.encode(artist, "UTF-8") +
        "&track_name=" + URLEncoder.encode(title, "UTF-8")
    val json = openLyricsUrl(url)
    splitJsonObjects(json).map { block ->
        val seconds = Regex("\"duration\"\\s*:\\s*([0-9.]+)").find(block)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        LyricsHit(
            title = jsonField(block, "trackName").orEmpty().ifBlank { title },
            artist = jsonField(block, "artistName").orEmpty().ifBlank { artist },
            album = jsonField(block, "albumName").orEmpty(),
            durationMs = (seconds * 1000).toLong(),
            plain = jsonField(block, "plainLyrics").orEmpty(),
            synced = jsonField(block, "syncedLyrics").orEmpty(),
            source = "LRCLIB"
        )
    }.filter { lyricsKind(it) != null }
}.getOrDefault(emptyList())

private fun fetchLyricsOvh(artist: String, title: String): List<LyricsHit> = runCatching {
    val encArtist = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
    val encTitle = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
    val json = openLyricsUrl("https://api.lyrics.ovh/v1/$encArtist/$encTitle")
    val lyrics = jsonField(json, "lyrics")?.trim().orEmpty()
    if (lyrics.isBlank()) return@runCatching emptyList()
    listOf(
        LyricsHit(
            title = title,
            artist = artist,
            album = "",
            durationMs = 0L,
            plain = lyrics,
            synced = "",
            source = "Lyrics.ovh"
        )
    )
}.getOrDefault(emptyList())

private fun fetchLyrist(artist: String, title: String): List<LyricsHit> = runCatching {
    val encArtist = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
    val encTitle = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
    val json = openLyricsUrl("https://lyrist.vercel.app/api/$encTitle/$encArtist")
    val lyrics = jsonField(json, "lyrics")?.trim().orEmpty()
    if (lyrics.isBlank()) return@runCatching emptyList()
    val foundTitle = jsonField(json, "title").orEmpty().ifBlank { title }
    val foundArtist = jsonField(json, "artist").orEmpty().ifBlank { artist }
    listOf(
        LyricsHit(
            title = foundTitle,
            artist = foundArtist,
            album = "",
            durationMs = 0L,
            plain = lyrics,
            synced = "",
            source = "Genius / Lyrist"
        )
    )
}.getOrDefault(emptyList())

/**
 * Поиск текстов сразу по нескольким базам: LRCLIB (общий и по полям), Lyrics.ovh и Genius/Lyrist.
 */
suspend fun searchLyricsHits(query: String): List<LyricsHit> = coroutineScope {
    val cleaned = cleanQueryForLyrics(query)
    val pair = splitArtistTitle(cleaned) ?: splitArtistTitle(query)

    val lrclibDirectJob = async(Dispatchers.IO) { fetchLrclib(query) }
    val lrclibCleanJob = async(Dispatchers.IO) {
        if (cleaned.isNotBlank() && cleaned != query) fetchLrclib(cleaned) else emptyList()
    }
    val lrclibStructJob = async(Dispatchers.IO) {
        if (pair != null) fetchLrclibStructured(pair.first, pair.second) else emptyList()
    }
    val ovhJob = async(Dispatchers.IO) {
        if (pair != null) fetchLyricsOvh(pair.first, pair.second) else emptyList()
    }
    val lyristJob = async(Dispatchers.IO) {
        if (pair != null) fetchLyrist(pair.first, pair.second) else emptyList()
    }

    val all = buildList {
        addAll(lrclibDirectJob.await())
        addAll(lrclibStructJob.await())
        addAll(lrclibCleanJob.await())
        addAll(ovhJob.await())
        addAll(lyristJob.await())
    }

    // Убираем дубликаты и ставим первыми тексты с таймкодами
    all.distinctBy { "${it.source}:${it.artist.lowercase()}:${it.title.lowercase()}:${it.synced.take(40)}:${it.plain.take(40)}" }
        .sortedBy {
            when (lyricsKind(it)) {
                "word" -> 0
                "synced" -> 1
                "plain" -> 2
                else -> 3
            }
        }
}

/** Вкладка «Тексты»: поиск по базам, предпросмотр текста и привязка к треку. */
@Composable
fun LyricsSearchScreen(tracks: List<Track>, onApplied: (Track) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<LyricsHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<LyricsHit?>(null) }
    var previewHit by remember { mutableStateOf<LyricsHit?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun runSearch() {
        if (query.isBlank()) return
        scope.launch {
            searching = true
            message = null
            hits = searchLyricsHits(query.trim())
            searching = false
            searched = true
        }
    }

    fun applyLyrics(track: Track, hit: LyricsHit) {
        chosen = null
        scope.launch {
            val text = hit.synced.ifBlank { hit.plain }
            val ok = withContext(Dispatchers.IO) { runCatching { Database.setLyrics(track.id, text) }.isSuccess }
            if (ok) onApplied(track) else message = tr("Не удалось сохранить текст")
        }
    }

    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(tr("Тексты"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(tr("Исполнитель - Название трека (LRCLIB, Lyrics.ovh, Genius)")) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }
                } else null,
                modifier = Modifier
                    .weight(1f)
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                            runSearch()
                            true
                        } else false
                    }
            )
            Button(onClick = { runSearch() }, enabled = !searching && query.isNotBlank()) {
                Text(if (searching) tr("Ищем…") else tr("Искать"))
            }
        }

        message?.let { Text(it, color = Color.White.copy(alpha = 0.8f)) }

        when {
            searched && hits.isEmpty() && !searching ->
                Text(tr("Ничего не найдено. Попробуйте формат «Исполнитель - Название»"), color = Color.White.copy(alpha = 0.7f))
            hits.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(hits) { hit ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .clickable { chosen = hit }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(hit.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            val meta = buildList {
                                if (hit.artist.isNotBlank()) add(hit.artist)
                                if (hit.album.isNotBlank()) add(hit.album)
                                add(hit.source)
                            }.joinToString(" · ") + if (hit.durationMs > 0L) "  " + formatTime(hit.durationMs) else ""
                            Text(
                                meta,
                                color = Color.White.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { previewHit = hit }) {
                            Icon(Icons.Rounded.Visibility, contentDescription = tr("Предпросмотр"))
                        }
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(kindLabel(lyricsKind(hit)), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }

    previewHit?.let { hit ->
        GlassAlertDialog(
            onDismissRequest = { previewHit = null },
            title = { Text("${hit.artist} — ${hit.title}".trim(' ', '—')) },
            text = {
                Column(
                    Modifier.fillMaxWidth().height(360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = hit.synced.ifBlank { hit.plain },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val selected = hit
                    previewHit = null
                    chosen = selected
                }) {
                    Text(tr("Выбрать трек"))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { previewHit = null }) {
                    Text(tr("Закрыть"))
                }
            }
        )
    }

    chosen?.let { hit ->
        TrackPicker(
            tracks = tracks,
            onPick = { track -> applyLyrics(track, hit) },
            onDismiss = { chosen = null }
        )
    }
}

internal fun kindLabel(kind: String?): String = when (kind) {
    "word" -> tr("С подсветкой слов")
    "synced" -> tr("С таймкодами")
    "plain" -> tr("Без таймкодов")
    else -> ""
}
