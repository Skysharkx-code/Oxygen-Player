package com.oxygenshark.oxygenplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.AppSettings
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.Exporter
import com.oxygenshark.oxygenplayer.data.Importer
import com.oxygenshark.oxygenplayer.data.Track
import com.oxygenshark.oxygenplayer.playback.DISCORD_CLIENT_ID
import com.oxygenshark.oxygenplayer.playback.DiscordPresence
import com.oxygenshark.oxygenplayer.playback.MprisBridge
import com.oxygenshark.oxygenplayer.playback.PlaybackController
import com.oxygenshark.oxygenplayer.playback.MpvSupport
import com.oxygenshark.oxygenplayer.ui.theme.Tint
import com.oxygenshark.oxygenplayer.ui.theme.parseHex
import com.oxygenshark.oxygenplayer.ui.theme.presetTints
import com.oxygenshark.oxygenplayer.ui.theme.resolveTint
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Упрощённый режим анимаций. Хранится в настройках и применяется сразу. */
object CalmMode {
    var on by mutableStateOf(AppSettings.getCalm())
        private set

    fun set(value: Boolean) {
        on = value
        AppSettings.setCalm(value)
    }
}

/** Состояние динамичного визуалайзера (по умолчанию включено). */
object DynamicVisualizerMode {
    var on by mutableStateOf(AppSettings.getDynamicVisualizer())
        private set

    fun set(value: Boolean) {
        on = value
        AppSettings.setDynamicVisualizer(value)
    }
}

/** Названия разделов хранятся по-русски и переводятся через tr() при показе. */
private enum class Section(val title: String, val icon: ImageVector) {
    HOME("Главная", Icons.Rounded.Home),
    LIBRARY("Библиотека", Icons.Rounded.LibraryMusic),
    PLAYLISTS("Плейлисты", Icons.AutoMirrored.Rounded.QueueMusic),
    STATS("Статистика", Icons.Rounded.BarChart),
    SETTINGS("Настройки", Icons.Rounded.Settings)
}

@Composable
fun App(
    controller: PlaybackController = remember { PlaybackController() },
    isWindowFocused: Boolean = true,
    onTogglePip: () -> Unit = {}
) {
    var tintId by remember { mutableStateOf(AppSettings.getTintId()) }
    var wallpaper by remember { mutableStateOf(Wallpaper.decode(AppSettings.getWallpaper())) }

    // Активный раздел: при переключении старая вкладка уходит вниз, а новая появляется сверху.
    var currentSection by remember { mutableStateOf(Section.HOME) }
    val scope = rememberCoroutineScope()

    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var audioEngineReady by remember { mutableStateOf(MpvSupport.isInstalled()) }
    var showMpvDialog by remember { mutableStateOf(!audioEngineReady) }

    var showFullPlayer by remember { mutableStateOf(false) }
    var playlistTarget by remember { mutableStateOf<Track?>(null) }
    var editTarget by remember { mutableStateOf<Track?>(null) }
    var playlistsVersion by remember { mutableStateOf(0) }

    // Кнопки из панели GNOME (MPRIS) приходят сюда и управляют тем же плеером.
    val mpris = remember {
        MprisBridge { cmd, value ->
            when (cmd) {
                "play" -> if (!controller.isPlaying) controller.toggle()
                "pause" -> if (controller.isPlaying) controller.toggle()
                "playpause" -> controller.toggle()
                "stop" -> controller.stop()
                "next" -> controller.next()
                "previous" -> controller.previous()
                "seek" -> controller.seek(value / 1000)
                "seek_rel" -> controller.seek(controller.positionMs + value / 1000)
            }
        }
    }
    val discord = remember { DiscordPresence(DISCORD_CLIENT_ID) }

    // Появление интерфейса при запуске: плавно и с лёгким увеличением.
    var appVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appVisible = true }



    // Загрузка библиотеки и обновление позиции плеера раз в 250 мс.
    LaunchedEffect(Unit) {
        mpris.start()
        tracks = withContext(Dispatchers.IO) { Database.allTracks() }
        // Опрос позиции mpv идёт в своём цикле и не ждёт записи в мост панели GNOME и в Discord:
        // если та задерживается, позиция для текста всё равно обновляется каждые 250 мс.
        launch(Dispatchers.IO) {
            while (true) {
                controller.refresh()
                delay(80)
            }
        }
        launch(Dispatchers.IO) {
            while (true) {
                mpris.update(
                    track = controller.current,
                    playing = controller.isPlaying,
                    positionMs = controller.positionMs,
                    durationMs = controller.durationMs,
                    hasNext = controller.index < controller.queue.size - 1,
                    hasPrev = controller.index > 0
                )
                discord.update(controller.current, controller.isPlaying, controller.positionMs, controller.durationMs)
                delay(250)
            }
        }
    }

    fun importWith(action: () -> Int) {
        scope.launch {
            status = tr("Импорт…")
            val result = withContext(Dispatchers.IO) { runCatching { action() } }
            tracks = withContext(Dispatchers.IO) { Database.allTracks() }
            status = result.fold(
                onSuccess = { tr("Добавлено треков: ") + it },
                onFailure = { tr("Ошибка импорта: ") + it.message }
            )
        }
    }

    fun removeTrack(track: Track) {
        scope.launch {
            withContext(Dispatchers.IO) { Database.deleteTrack(track.id) }
            tracks = withContext(Dispatchers.IO) { Database.allTracks() }
        }
    }

    fun saveTrack(updated: Track, lyricsText: String) {
        scope.launch {
            withContext(Dispatchers.IO) {
                Database.updateTrack(updated.id, updated.title, updated.artist, updated.coverPath)
                Database.setLyrics(updated.id, lyricsText)
            }
            tracks = withContext(Dispatchers.IO) { Database.allTracks() }
            controller.replaceTrack(updated)
            status = tr("Трек сохранён")
        }
    }

    fun play(list: List<Track>, index: Int, playlistName: String? = null) {
        if (!audioEngineReady) {
            showMpvDialog = true
        } else {
            controller.playQueue(list, index, playlistName)
        }
    }

    fun playShuffled(list: List<Track>, playlistName: String? = null) {
        if (!audioEngineReady) {
            showMpvDialog = true
        } else {
            controller.playShuffled(list, playlistName)
        }
    }

    val tint = rememberAppTint(tintId, controller.current?.coverPath)
    val scheme = darkColorScheme(
        primary = Color.White,
        onPrimary = Color.Black,
        secondary = tint.swatch,
        background = tint.edge,
        surface = tint.mid,
        onSurface = Color.White,
        onBackground = Color.White,
        surfaceVariant = tint.center,
        onSurfaceVariant = Color.White.copy(alpha = 0.75f)
    )

    // Горячие клавиши: работают только когда фокус на корневом контейнере, а не внутри поля ввода или диалога.
    val rootFocus = remember { FocusRequester() }
    var rootFocused by remember { mutableStateOf(true) }
    val hasModalOpen = showMpvDialog || playlistTarget != null || editTarget != null
    LaunchedEffect(hasModalOpen) {
        if (!hasModalOpen) rootFocus.requestFocus()
    }
    val onKey: (KeyEvent) -> Boolean = { e ->
        val hasTrack = controller.current != null
        if (!rootFocused || hasModalOpen || e.type != KeyEventType.KeyDown) false
        else when (e.key) {
            Key.Spacebar -> if (hasTrack) { controller.toggle(); true } else false
            Key.DirectionLeft -> if (hasTrack) { controller.seek((controller.positionMs - 5000L).coerceAtLeast(0L)); true } else false
            Key.DirectionRight -> if (hasTrack) { controller.seek((controller.positionMs + 5000L).coerceAtMost(controller.durationMs)); true } else false
            Key.DirectionUp -> { controller.setVol((controller.volume + 5).coerceAtMost(100)); true }
            Key.DirectionDown -> { controller.setVol((controller.volume - 5).coerceAtLeast(0)); true }
            Key.F1 -> if (hasTrack) { controller.previous(); true } else false
            Key.F2 -> if (hasTrack) { controller.next(); true } else false
            else -> false
        }
    }

    CompositionLocalProvider(LocalTint provides tint, LocalContentColor provides Color.White) {
    MaterialTheme(colorScheme = scheme, typography = appTypography()) {
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(rootFocus)
                .onFocusChanged { rootFocused = it.isFocused }
                .focusable()
                .onKeyEvent(onKey)
        ) {
            WallpaperBackground(wallpaper, tint, isWindowFocused = isWindowFocused)
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { if (!hasModalOpen) rootFocus.requestFocus() }
            )

            AnimatedVisibility(
                visible = appVisible,
                modifier = Modifier.fillMaxSize(),
                enter = fadeIn(tween(450)) + scaleIn(tween(450), initialScale = 0.97f)
            ) {
            Row(
                Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Боковая панель слева: разделы сверху, «Настройки» в самом низу.
                GlassTabBar(
                    selected = currentSection,
                    onSelect = { target ->
                        if (target != currentSection) currentSection = target
                    }
                )
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AnimatedContent(
                    targetState = currentSection,
                    modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                    transitionSpec = {
                        if (CalmMode.on) {
                            fadeIn(tween(90)) togetherWith fadeOut(tween(90))
                        } else {
                            (slideInVertically(tween(260)) { fullHeight -> -fullHeight / 3 } + fadeIn(tween(220)))
                                .togetherWith(slideOutVertically(tween(240)) { fullHeight -> fullHeight / 3 } + fadeOut(tween(180)))
                        }
                    },
                    label = "section-transition"
                ) { section ->
                    when (section) {
                        Section.HOME -> HomeScreen()
                        Section.LIBRARY -> LibraryScreen(
                            tracks = tracks,
                            currentId = controller.current?.id,
                            status = status ?: controller.error,
                            onAddFiles = {
                                val files = chooseFiles(multi = true, filter = AUDIO_FILTER)
                                if (files.isNotEmpty()) importWith { Importer.importPaths(files) }
                            },
                            onAddFolder = {
                                val dirs = chooseFiles(dirs = true)
                                if (dirs.isNotEmpty()) importWith { Importer.importPaths(dirs) }
                            },
                            onAddZip = {
                                val zip = chooseFiles(filter = ZIP_FILTER).firstOrNull()
                                if (zip != null) importWith { Importer.importZip(zip) }
                            },
                            onExportZip = {
                                val target = chooseSaveZipFile()
                                if (target != null) {
                                    scope.launch {
                                        status = tr("Экспорт в ZIP…")
                                        val result = withContext(Dispatchers.IO) {
                                            runCatching { Exporter.exportToZip(tracks, target) }
                                        }
                                        status = result.fold(
                                            onSuccess = { tr("Экспортировано треков: ") + it },
                                            onFailure = { tr("Ошибка экспорта: ") + it.message }
                                        )
                                    }
                                }
                            },
                            onPlay = { list, index -> play(list, index) },
                            onRemove = { removeTrack(it) }
                        )
                        Section.PLAYLISTS -> PlaylistsScreen(
                            version = playlistsVersion,
                            shuffleEnabled = controller.shuffleEnabled,
                            onChanged = { playlistsVersion++ },
                            onPlay = { list, index, playlistName -> play(list, index, playlistName) },
                            onPlayShuffled = { list, playlistName -> playShuffled(list, playlistName) }
                        )
                        Section.STATS -> StatsScreen(
                            refreshKey = controller.current?.id,
                            isActive = currentSection == Section.STATS,
                            onPlay = { list, index -> play(list, index) }
                        )
                        Section.SETTINGS -> SettingsScreen(
                            controller = controller,
                            currentTint = tint,
                            tintId = tintId,
                            wallpaper = wallpaper,
                            onTint = { newId ->
                                tintId = newId
                                AppSettings.setTintId(newId)
                                if (newId != COVER_TINT_ID) AppSettings.setManualTintId(newId)
                            },
                            onWallpaper = { newWallpaper ->
                                wallpaper = newWallpaper
                                AppSettings.setWallpaper(newWallpaper.encode())
                            }
                        )
                    }
                }

                AnimatedVisibility(
                    visible = controller.current != null,
                    enter = fadeIn(tween(250)) + expandVertically(tween(250)),
                    exit = fadeOut(tween(200)) + shrinkVertically(tween(200))
                ) {
                    MiniPlayer(
                        controller = controller,
                        onOpen = { showFullPlayer = true },
                        onTogglePip = onTogglePip
                    )
                }

                }
            }
            }

            if (showMpvDialog) {
                MpvSetupDialog(
                    onDone = {
                        audioEngineReady = MpvSupport.isInstalled()
                        showMpvDialog = false
                    },
                    onDismiss = { showMpvDialog = false }
                )
            }

            AnimatedVisibility(
                visible = showFullPlayer && controller.current != null,
                modifier = Modifier.fillMaxSize().consumeAllPointers().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 16.dp),
                enter = fadeIn(tween(260)) + slideInVertically(tween(320)) { it / 6 } + scaleIn(tween(320), initialScale = 0.97f),
                exit = fadeOut(tween(220)) + slideOutVertically(tween(260)) { it / 6 }
            ) {
                FullPlayer(
                    controller = controller,
                    onClose = { showFullPlayer = false },
                    onAddToPlaylist = { playlistTarget = it },
                    onEdit = { editTarget = it },
                    onTogglePip = onTogglePip
                )
            }

            playlistTarget?.let { target ->
                AddToPlaylistDialog(
                    track = target,
                    onDone = { message ->
                        status = message
                        playlistsVersion++
                        playlistTarget = null
                    },
                    onDismiss = { playlistTarget = null }
                )
            }

            editTarget?.let { target ->
                EditTrackDialog(
                    track = target,
                    onSave = { updated, lyricsText ->
                        editTarget = null
                        saveTrack(updated, lyricsText)
                    },
                    onDismiss = { editTarget = null }
                )
            }

        }
    }
    }
}

@Composable
private fun GlassTabBar(selected: Section, onSelect: (Section) -> Unit) {
    val tabBounds = remember { mutableStateMapOf<Section, Rect>() }
    var draggedTab by remember { mutableStateOf<Section?>(null) }
    var currentSelected by remember { mutableStateOf(selected) }
    currentSelected = selected

    fun pickSectionAt(pos: androidx.compose.ui.geometry.Offset): Section? {
        tabBounds.entries.firstOrNull { it.value.contains(pos) }?.let { return it.key }
        return tabBounds.entries
            .filter { pos.y in (it.value.top - 10f)..(it.value.bottom + 10f) }
            .minByOrNull { kotlin.math.abs(it.value.center.y - pos.y) }
            ?.key
    }

    GlassCard(
        modifier = Modifier.width(92.dp).fillMaxHeight(),
        cornerRadius = 32.dp
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 12.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startHit = pickSectionAt(down.position)
                        var dragging = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            if (!dragging && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                dragging = true
                                draggedTab = startHit
                                if (startHit != null && startHit != currentSelected) {
                                    onSelect(startHit)
                                }
                            }
                            if (dragging) {
                                change.consume()
                                val hit = pickSectionAt(change.position)
                                draggedTab = hit
                                if (hit != null && hit != currentSelected) {
                                    onSelect(hit)
                                }
                            }
                        }
                        draggedTab = null
                    }
                }
        ) {
            Section.entries.filter { it != Section.SETTINGS }.forEach { item ->
                SideTab(
                    item = item,
                    isSelected = item == selected,
                    isDragTarget = draggedTab == item,
                    onBounds = { tabBounds[item] = it },
                    onClick = { onSelect(item) }
                )
                Spacer(Modifier.height(6.dp))
            }
            Spacer(Modifier.weight(1f))
            SideTab(
                item = Section.SETTINGS,
                isSelected = selected == Section.SETTINGS,
                isDragTarget = draggedTab == Section.SETTINGS,
                onBounds = { tabBounds[Section.SETTINGS] = it },
                onClick = { onSelect(Section.SETTINGS) }
            )
        }
    }
}

/** Пункт боковой панели: только иконка. Выбранный пункт подсвечен подложкой, при наведении иконка ярче. На светлом оттенке иконки чёрные. */
@Composable
private fun SideTab(
    item: Section,
    isSelected: Boolean,
    isDragTarget: Boolean = false,
    onBounds: (Rect) -> Unit = {},
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val active = isSelected || hovered || isDragTarget
    val light = LocalTint.current.light
    val ink = if (light) Color.Black else Color.White
    val pill by animateFloatAsState(
        if (isSelected) 1f else if (hovered || isDragTarget) 0.5f else 0f,
        animationSpec = tween(300),
        label = "tab-pill"
    )
    val scale by animateFloatAsState(if (active) 1.08f else 1f, animationSpec = tween(250), label = "tab-scale")
    val iconColor by animateColorAsState(
        if (active) ink else ink.copy(alpha = 0.6f),
        animationSpec = tween(250),
        label = "tab-tint"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .onGloballyPositioned { onBounds(it.boundsInParent()) }
            .clip(CircleShape)
            .background(ink.copy(alpha = (if (light) 0.10f else 0.14f) * pill))
            .hoverable(source)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            item.icon,
            contentDescription = tr(item.title),
            tint = iconColor,
            modifier = Modifier.size(28.dp).graphicsLayer(scaleX = scale, scaleY = scale)
        )
    }
}

@Composable
private fun HomeScreen() {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassCard(Modifier.fillMaxWidth(), cornerRadius = 28.dp) {
            Column(Modifier.padding(24.dp)) {
                Text("Oxygen Player", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("Локальный плеер. Добавьте музыку в «Библиотеку», оттенок и обои настраиваются в «Настройках». " +
                            "Листайте мышью влево или вправо, чтобы переходить между разделами."),
                    color = Color.White.copy(alpha = 0.75f)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsScreen(
    controller: PlaybackController,
    currentTint: Tint,
    tintId: String,
    wallpaper: Wallpaper,
    onTint: (String) -> Unit,
    onWallpaper: (Wallpaper) -> Unit
) {
    var hexInput by remember { mutableStateOf("") }
    var wallpaperStatus by remember { mutableStateOf<String?>(null) }

    GlassCard(Modifier.fillMaxSize(), cornerRadius = 28.dp) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(tr("Оттенок"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Switch(
                    checked = tintId == COVER_TINT_ID,
                    onCheckedChange = { on -> onTint(if (on) COVER_TINT_ID else AppSettings.getManualTintId()) }
                )
                Text(tr("Тема из обложки текущего трека"), color = Color.White.copy(alpha = 0.85f))
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 92.dp),
                modifier = Modifier.fillMaxWidth().height(225.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(presetTints) { option ->
                    TintChip(option, selected = option.id == currentTint.id) { onTint(option.id) }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { hexInput = it },
                    singleLine = true,
                    placeholder = { Text("#RRGGBB") },
                    modifier = Modifier.width(180.dp)
                )
                Button(
                    enabled = parseHex(hexInput) != null,
                    onClick = { onTint("custom:" + hexInput.trim().removePrefix("#")) }
                ) { Text(tr("Свой цвет")) }
                parseHex(hexInput)?.let {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(it))
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(tr("Обои"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    pickWallpaper()?.let { path ->
                        when {
                            Wallpaper.isStillImage(path) -> {
                                onWallpaper(Wallpaper.Still(path))
                                wallpaperStatus = null
                            }
                            Wallpaper.isAnimatedMedia(path) -> {
                                onWallpaper(Wallpaper.Animated(path))
                                wallpaperStatus = null
                            }
                            else -> wallpaperStatus = tr("Формат файла не поддерживается.")
                        }
                    }
                }) { Text(tr("Выбрать обои")) }
                OutlinedButton(onClick = {
                    onWallpaper(Wallpaper.None)
                    wallpaperStatus = null
                }) {
                    Text(tr("Без обоев"))
                }
            }

            Text(
                when (wallpaper) {
                    Wallpaper.None -> tr("Сейчас: градиент оттенка")
                    is Wallpaper.Still -> tr("Сейчас: ") + wallpaper.path.substringAfterLast('/')
                    is Wallpaper.Animated -> tr("Сейчас (анимация): ") + wallpaper.path.substringAfterLast('/')
                },
                color = Color.White.copy(alpha = 0.7f)
            )
            (wallpaperStatus ?: WallpaperDiagnostics.status)?.let {
                Text(it, color = Color.White.copy(alpha = 0.75f))
            }

            Spacer(Modifier.height(4.dp))
            Text(tr("Тема из картинки"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    pickWallpaper()?.let { path -> dominantHex(path)?.let { onTint("custom:$it") } }
                }) { Text(tr("Взять цвет из картинки")) }
                val currentPath = when (wallpaper) {
                    is Wallpaper.Still -> wallpaper.path
                    is Wallpaper.Animated -> wallpaper.path
                    Wallpaper.None -> null
                }
                OutlinedButton(
                    enabled = currentPath != null,
                    onClick = { currentPath?.let { p -> dominantHex(p)?.let { onTint("custom:$it") } } }
                ) { Text(tr("Цвет из текущих обоев")) }
            }

            Spacer(Modifier.height(4.dp))
            AppearanceSection(tintId = tintId, onTint = onTint)

            Spacer(Modifier.height(4.dp))
            Text(tr("Звук"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Switch(
                    checked = controller.normalizeVolume,
                    onCheckedChange = { controller.updateNormalizeVolume(it) }
                )
                Text(tr("Нормализация громкости"), color = Color.White.copy(alpha = 0.85f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val cf = controller.crossfadeSec
                Text(
                    "${tr("Плавный кроссфейд")}: ${if (cf == 0) tr("Выкл") else "$cf ${tr("с")}"}",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelLarge
                )
                androidx.compose.material3.Slider(
                    value = cf.toFloat(),
                    onValueChange = { controller.updateCrossfade(it.toInt()) },
                    valueRange = 0f..8f,
                    steps = 7
                )
            }
            AudioDevicePicker(controller)
            var audioResetBusy by remember { mutableStateOf(false) }
            var audioResetStatus by remember { mutableStateOf<String?>(null) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    enabled = !audioResetBusy,
                    onClick = {
                        audioResetBusy = true
                        audioResetStatus = tr("Перезапуск звука...")
                        controller.resetAudio { _, msg ->
                            audioResetBusy = false
                            audioResetStatus = msg
                        }
                    }
                ) {
                    Text(if (audioResetBusy) tr("Перезапуск звука...") else tr("Сбросить звук"))
                }
                audioResetStatus?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.75f))
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(tr("Диагностика"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            var showErrorLog by remember { mutableStateOf(false) }
            OutlinedButton(onClick = { showErrorLog = true }) { Text(tr("Журнал ошибок")) }
            if (showErrorLog) {
                ErrorLogDialog(controller = controller, onDismiss = { showErrorLog = false })
            }

            Spacer(Modifier.height(4.dp))
            Text(tr("Язык"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LanguageButton(label = "English", code = "en")
                LanguageButton(label = "Русский", code = "ru")
            }

            Spacer(Modifier.height(4.dp))
            var perfOpen by remember { mutableStateOf(false) }
            OutlinedButton(onClick = { perfOpen = !perfOpen }) {
                Text(if (perfOpen) "${tr("Производительность")} ▲" else "${tr("Производительность")} ▼")
            }
            AnimatedVisibility(
                visible = perfOpen,
                enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                exit = fadeOut(tween(160)) + shrinkVertically(tween(180))
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(tr("Производительность"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Switch(checked = CalmMode.on, onCheckedChange = { CalmMode.set(it) })
                            Text(tr("Упрощённые анимации (меньше лагов)"), color = Color.White.copy(alpha = 0.85f))
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Switch(checked = DynamicVisualizerMode.on, onCheckedChange = { DynamicVisualizerMode.set(it) })
                            Text(tr("Динамичный визуалайзер"), color = Color.White.copy(alpha = 0.85f))
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tr("Отрисовка (после перезапуска)"), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
                            var render by remember { mutableStateOf(AppSettings.getRender()) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "auto" to tr("Авто"),
                                    "opengl" to "OpenGL",
                                    "software" to tr("Программная")
                                ).forEach { (mode, label) ->
                                    val choose = { render = mode; AppSettings.setRender(mode) }
                                    if (render == mode) Button(onClick = choose) { Text(label) }
                                    else OutlinedButton(onClick = choose) { Text(label) }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tr("Частота кадров (после перезапуска)"), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
                            var fpsLimit by remember { mutableStateOf(AppSettings.getFpsLimit()) }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppSettings.FPS_OPTIONS.forEach { hz ->
                                    val choose: () -> Unit = {
                                        fpsLimit = hz
                                        AppSettings.setFpsLimit(hz)
                                    }
                                    val label = "$hz Hz"
                                    if (fpsLimit == hz) Button(onClick = choose) { Text(label) }
                                    else OutlinedButton(onClick = choose) { Text(label) }
                                }
                            }
                        }

                        var vsync by remember { mutableStateOf(AppSettings.getVsync()) }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Switch(checked = vsync, onCheckedChange = { vsync = it; AppSettings.setVsync(it) })
                            Text(tr("Вертикальная синхронизация (после перезапуска)"), color = Color.White.copy(alpha = 0.85f))
                        }
                    }
                }
            }
        }
    }
}

/** Кнопка выбора языка: выбранный язык выделен заливкой. Выбор сохраняется в настройках. */
@Composable
private fun LanguageButton(label: String, code: String) {
    if (Lang.code == code) {
        Button(onClick = { Lang.set(code) }) { Text(label) }
    } else {
        OutlinedButton(onClick = { Lang.set(code) }) { Text(label) }
    }
}

@Composable
private fun TintChip(option: Tint, selected: Boolean, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1.1f else 1f, animationSpec = tween(300), label = "chip-scale")
    val ring by animateDpAsState(if (selected) 3.dp else 1.dp, animationSpec = tween(300), label = "chip-ring")
    val ringColor by animateColorAsState(
        if (selected) Color.White else Color.White.copy(alpha = 0.4f),
        animationSpec = tween(300),
        label = "chip-color"
    )
    Column(
        modifier = Modifier.clip(CircleShape).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .graphicsLayer(scaleX = scale, scaleY = scale)
                .size(40.dp)
                .clip(CircleShape)
                .background(option.swatch)
                .border(width = ring, color = ringColor, shape = CircleShape)
        )
        Text(option.title, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

/** Выбор картинки, GIF или видео для обоев через системное окно. Возвращает путь или null, если отменили. */
private fun pickWallpaper(): String? {
    val mediaPattern = tr("Обои (картинки, GIF, видео)") +
        " | *.png *.jpg *.jpeg *.bmp *.gif *.webp *.mp4 *.webm *.mkv *.avi *.mov *.m4v"
    zenityFiles(tr("Выберите обои"), multi = false, dirs = false, pattern = mediaPattern)
        ?.let { return it.firstOrNull()?.absolutePath }

    val dialog = FileDialog(null as Frame?, tr("Выберите обои"), FileDialog.LOAD).apply {
        setFilenameFilter { _, name -> Wallpaper.isSupported(name) }
    }
    dialog.isVisible = true
    val file = dialog.file ?: return null
    return File(dialog.directory, file).absolutePath
}

/** Яркий насыщенный средний цвет картинки или первого кадра видео/GIF, в виде RRGGBB. Null, если файл не читается. */
private fun dominantHex(path: String): String? {
    val img = extractWallpaperPreviewFrame(path) ?: return null
    val step = maxOf(1, minOf(img.width, img.height) / 64)
    var r = 0.0
    var g = 0.0
    var b = 0.0
    var w = 0.0
    for (y in 0 until img.height step step) {
        for (x in 0 until img.width step step) {
            val rgb = img.getRGB(x, y)
            val rr = ((rgb shr 16) and 0xFF) / 255.0
            val gg = ((rgb shr 8) and 0xFF) / 255.0
            val bb = (rgb and 0xFF) / 255.0
            val max = maxOf(rr, gg, bb)
            val min = minOf(rr, gg, bb)
            val sat = if (max == 0.0) 0.0 else (max - min) / max
            // Насыщенные и яркие пиксели важнее серых, чтобы тема не получилась мутной.
            val weight = (0.1 + sat) * (0.2 + max)
            r += rr * weight
            g += gg * weight
            b += bb * weight
            w += weight
        }
    }
    if (w == 0.0) return null
    return "%02X%02X%02X".format((r / w * 255).toInt(), (g / w * 255).toInt(), (b / w * 255).toInt())
}

/**
 * Поглощает все нажатия и движения мыши в области полного плеера.
 * Без этого клики по пустому месту проходят к элементам под плеером (мини-плеер, строки библиотеки).
 * Сами кнопки и строки текста работают как раньше: они обрабатывают события раньше этого слоя.
 */
private fun Modifier.consumeAllPointers(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent().changes.forEach { it.consume() }
        }
    }
}
