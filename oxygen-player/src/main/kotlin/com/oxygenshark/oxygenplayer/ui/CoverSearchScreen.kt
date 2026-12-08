package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.AppPaths
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.Track
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Найденная обложка: картинка для превью и полного размера, источник и подпись трека. */
data class CoverHit(
    val title: String,
    val artist: String,
    val thumbUrl: String,
    val fullUrl: String,
    val source: String = "iTunes"
)

private fun openUrl(url: String) = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
    instanceFollowRedirects = true
    connectTimeout = 8000
    readTimeout = 15000
    setRequestProperty("User-Agent", "OxygenPlayer/1.0 (https://github.com/oxygenshark/oxygen-player)")
    setRequestProperty("Accept", "application/json, image/*, */*")
}

internal fun downloadCoverBytes(url: String): ByteArray = openUrl(url).getInputStream().use { it.readBytes() }

private fun unescapeJson(s: String): String =
    Regex("\\\\u([0-9a-fA-F]{4})").replace(s) { it.groupValues[1].toInt(16).toChar().toString() }
        .replace("\\/", "/")
        .replace("\\\"", "\"")

private fun searchItunesCovers(query: String): List<CoverHit> = runCatching {
    val url = "https://itunes.apple.com/search?term=" + URLEncoder.encode(query, "UTF-8") + "&entity=song&limit=20"
    val json = downloadCoverBytes(url).toString(Charsets.UTF_8)
    json.split("\"wrapperType\"").drop(1).mapNotNull { block ->
        val art = Regex("\"artworkUrl100\":\"([^\"]+)\"").find(block)?.groupValues?.get(1) ?: return@mapNotNull null
        val title = Regex("\"trackName\":\"([^\"]*)\"").find(block)?.groupValues?.get(1).orEmpty()
        val artist = Regex("\"artistName\":\"([^\"]*)\"").find(block)?.groupValues?.get(1).orEmpty()
        val thumb = unescapeJson(art)
        CoverHit(
            title = unescapeJson(title),
            artist = unescapeJson(artist),
            thumbUrl = thumb.replace("100x100bb", "250x250bb"),
            fullUrl = thumb.replace("100x100bb", "1000x1000bb"),
            source = "iTunes"
        )
    }
}.getOrDefault(emptyList())

private fun searchDeezerCovers(query: String): List<CoverHit> = runCatching {
    val url = "https://api.deezer.com/search?q=" + URLEncoder.encode(query, "UTF-8") + "&limit=20"
    val json = downloadCoverBytes(url).toString(Charsets.UTF_8)
    val items = json.split("\"readable\":").drop(1)
    items.mapNotNull { block ->
        val title = Regex("\"title\":\"([^\"]*)\"").find(block)?.groupValues?.get(1).orEmpty()
        val artistBlock = block.substringAfter("\"artist\":", "")
        val artist = Regex("\"name\":\"([^\"]*)\"").find(artistBlock)?.groupValues?.get(1).orEmpty()
        val albumBlock = block.substringAfter("\"album\":", "")
        val coverMedium = Regex("\"cover_medium\":\"([^\"]+)\"").find(albumBlock)?.groupValues?.get(1)
            ?: return@mapNotNull null
        val coverXl = Regex("\"cover_xl\":\"([^\"]+)\"").find(albumBlock)?.groupValues?.get(1) ?: coverMedium
        val thumb = unescapeJson(coverMedium)
        val full = unescapeJson(coverXl)
        if (thumb.isBlank()) return@mapNotNull null
        CoverHit(
            title = unescapeJson(title),
            artist = unescapeJson(artist),
            thumbUrl = thumb,
            fullUrl = full,
            source = "Deezer"
        )
    }.distinctBy { it.fullUrl }
}.getOrDefault(emptyList())

private fun searchMusicBrainzCovers(query: String): List<CoverHit> = runCatching {
    val url = "https://musicbrainz.org/ws/2/release/?query=" +
        URLEncoder.encode(query, "UTF-8") + "&fmt=json&limit=12"
    val json = downloadCoverBytes(url).toString(Charsets.UTF_8)
    val releases = json.split("\"id\":\"").drop(1)
    releases.mapNotNull { block ->
        val mbid = block.substringBefore("\"", "").trim()
        if (mbid.length != 36) return@mapNotNull null
        val title = Regex("\"title\":\"([^\"]*)\"").find(block)?.groupValues?.get(1).orEmpty()
        val artistBlock = block.substringAfter("\"artist-credit\":", "")
        val artist = Regex("\"name\":\"([^\"]*)\"").find(artistBlock)?.groupValues?.get(1).orEmpty()
        CoverHit(
            title = unescapeJson(title).ifBlank { query },
            artist = unescapeJson(artist),
            thumbUrl = "https://coverartarchive.org/release/$mbid/front-250",
            fullUrl = "https://coverartarchive.org/release/$mbid/front-500",
            source = "MusicBrainz"
        )
    }.distinctBy { it.thumbUrl }
}.getOrDefault(emptyList())

/**
 * Поиск обложек сразу по трём каталогам: iTunes, Deezer и MusicBrainz (Cover Art Archive).
 */
suspend fun searchCoverHits(query: String): List<CoverHit> = coroutineScope {
    val itunesJob = async(Dispatchers.IO) { searchItunesCovers(query) }
    val deezerJob = async(Dispatchers.IO) { searchDeezerCovers(query) }
    val mbJob = async(Dispatchers.IO) { searchMusicBrainzCovers(query) }

    val itunes = itunesJob.await()
    val deezer = deezerJob.await()
    val mb = mbJob.await()

    val merged = mutableListOf<CoverHit>()
    val maxLen = maxOf(itunes.size, deezer.size, mb.size)
    for (i in 0 until maxLen) {
        if (i < itunes.size) merged.add(itunes[i])
        if (i < deezer.size) merged.add(deezer[i])
        if (i < mb.size) merged.add(mb[i])
    }
    merged.distinctBy { it.fullUrl }
}

/** Превью обложки из интернета. Картинка грузится в фоне; если у релиза нет обложки — карточка скрывается. */
@Composable
internal fun CoverThumb(url: String, modifier: Modifier, onLoadFailed: (() -> Unit)? = null) {
    val bitmap by produceState<ImageBitmap?>(null, url) {
        value = withContext(Dispatchers.IO) {
            runCatching { loadImageBitmap(downloadCoverBytes(url).inputStream()) }.getOrNull()
        }
        if (value == null) onLoadFailed?.invoke()
    }
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center
    ) {
        bitmap?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * Вкладка «Обложки»: поиск по названию (iTunes, Deezer, MusicBrainz), выбор картинки и применение к треку.
 */
@Composable
fun CoverSearchScreen(tracks: List<Track>, onApplied: (Track) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<CoverHit>>(emptyList()) }
    var hiddenUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<CoverHit?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun runSearch() {
        if (query.isBlank()) return
        scope.launch {
            searching = true
            message = null
            hiddenUrls = emptySet()
            hits = searchCoverHits(query.trim())
            searching = false
            searched = true
        }
    }

    fun applyCover(track: Track, hit: CoverHit) {
        chosen = null
        scope.launch {
            val updated = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = runCatching { downloadCoverBytes(hit.fullUrl) }
                        .getOrElse { downloadCoverBytes(hit.thumbUrl) }
                    val ext = if (hit.fullUrl.lowercase().contains(".png")) "png" else "jpg"
                    val file = File(AppPaths.coversDir, "${UUID.randomUUID()}.$ext")
                    file.writeBytes(bytes)
                    val result = track.copy(coverPath = file.absolutePath)
                    Database.updateTrack(result.id, result.title, result.artist, result.coverPath)
                    result
                }.getOrNull()
            }
            if (updated != null) onApplied(updated) else message = tr("Не удалось скачать обложку")
        }
    }

    val visibleHits = remember(hits, hiddenUrls) { hits.filterNot { it.thumbUrl in hiddenUrls } }

    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(tr("Обложки"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(tr("Название трека или исполнитель (iTunes, Deezer, MusicBrainz)")) },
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
            searched && visibleHits.isEmpty() && !searching -> Text(tr("Ничего не найдено"), color = Color.White.copy(alpha = 0.7f))
            visibleHits.isNotEmpty() -> {
                Text(tr("Нажмите на обложку, затем выберите трек"), color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelLarge)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(170.dp),
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visibleHits, key = { it.thumbUrl }) { hit ->
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .clickable { chosen = hit }
                                .padding(10.dp)
                        ) {
                            CoverThumb(
                                url = hit.thumbUrl,
                                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                onLoadFailed = { hiddenUrls = hiddenUrls + hit.thumbUrl }
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(hit.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${hit.artist} • ${hit.source}",
                                color = Color.White.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }

    chosen?.let { hit ->
        TrackPicker(
            tracks = tracks,
            onPick = { track -> applyCover(track, hit) },
            onDismiss = { chosen = null }
        )
    }
}

/** Выбор трека из библиотеки, которому нужно поставить обложку. */
@Composable
internal fun TrackPicker(tracks: List<Track>, onPick: (Track) -> Unit, onDismiss: () -> Unit) {
    var filter by remember { mutableStateOf("") }
    val shown = remember(tracks, filter) {
        if (filter.isBlank()) tracks
        else tracks.filter { it.title.contains(filter, ignoreCase = true) || it.artist.contains(filter, ignoreCase = true) }
    }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Выберите трек")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    singleLine = true,
                    placeholder = { Text(tr("Поиск в библиотеке")) },
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(Modifier.height(360.dp)) {
                    items(shown, key = { it.id }) { track ->
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPick(track) }
                                .padding(10.dp)
                        ) {
                            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            if (track.artist.isNotBlank()) {
                                Text(
                                    track.artist,
                                    color = Color.White.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { OutlinedButton(onClick = onDismiss) { Text(tr("Отмена")) } }
    )
}
