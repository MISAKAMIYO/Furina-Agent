package com.misaka.furina.ui.music

import android.graphics.BitmapFactory
import android.media.AudioManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misaka.furina.data.Api
import com.misaka.furina.service.MusicService
import com.misaka.furina.service.MusicSong
import com.misaka.furina.service.MusicState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val MODE_LABEL = mapOf(
    "order" to "顺序播放",
    "loop" to "列表循环",
    "single" to "单曲循环",
    "shuffle" to "随机播放"
)

/** 遥控电脑端音乐页：读 now-playing 状态，下发 play/pause/next/prev/seek/volume/mode/fav。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicRemoteScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(JSONObject()) }
    var cover by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf("") }
    var seeking by remember { mutableStateOf(false) }
    var seekFraction by remember { mutableStateOf(0f) }
    var volumeOverride by remember { mutableStateOf(-1f) }

    LaunchedEffect(Unit) {
        while (true) {
            val fresh = runCatching { withContext(Dispatchers.IO) { Api.musicState() } }.getOrNull()
            if (fresh != null) {
                state = fresh
                error = ""
            } else {
                error = "读不到播放状态，确认已连接且电脑端音乐页开着"
            }
            delay(1500)
        }
    }

    val coverPath = state.optString("cover")
    LaunchedEffect(coverPath) {
        cover = if (coverPath.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                Api.musicCover(coverPath)?.let { bytes ->
                    runCatching {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
                    }.getOrNull()
                }
            }
        }
    }

    fun send(action: String, value: Double = 0.0) {
        scope.launch(Dispatchers.IO) { runCatching { Api.musicCommand(action, value) } }
        scope.launch {
            delay(320)
            runCatching { withContext(Dispatchers.IO) { Api.musicState() } }.getOrNull()?.let { state = it }
        }
    }

    val playing = state.optBoolean("playing")
    val duration = state.optDouble("duration", 0.0)
    val current = state.optDouble("time", 0.0)
    val title = state.optString("title")
    val artist = state.optString("artist")
    val lyric = state.optJSONObject("line")?.optString("text").orEmpty()
    val mode = state.optString("mode")
    val favorite = state.optBoolean("favorite")
    val volume = if (volumeOverride >= 0f) volumeOverride else state.optDouble("volume", 0.5).toFloat()
    val fraction = when {
        seeking -> seekFraction
        duration > 0 -> (current / duration).toFloat().coerceIn(0f, 1f)
        else -> 0f
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            "遥控电脑",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                )
            }
        }
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(22.dp))
            Box(
                Modifier
                    .size(220.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                val art = cover
                if (art != null) {
                    Image(
                        bitmap = art,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        Icons.Default.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                title.ifBlank { "未在播放" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                artist.ifBlank {
                    if (title.isBlank()) "在电脑端打开音乐页后，这里可以远程控制" else "未知歌手"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp)
            )

            Spacer(Modifier.height(10.dp))
            Text(
                lyric.ifBlank { " " },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )

            Spacer(Modifier.height(6.dp))
            Slider(
                value = fraction,
                onValueChange = {
                    seeking = true
                    seekFraction = it
                },
                onValueChangeFinished = {
                    seeking = false
                    if (duration > 0) send("seek", seekFraction * duration)
                },
                enabled = duration > 0
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(
                    formatTime(if (seeking) seekFraction * duration else current),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Text(
                    formatTime(duration),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = { send("mode") }) {
                    Text(
                        MODE_LABEL[mode] ?: "播放模式",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                IconButton(onClick = { send("prev") }) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "上一首", modifier = Modifier.size(30.dp))
                }
                FilledIconButton(
                    onClick = { send("toggle") },
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playing) "暂停" else "播放",
                        modifier = Modifier.size(34.dp)
                    )
                }
                IconButton(onClick = { send("next") }) {
                    Icon(Icons.Default.SkipNext, contentDescription = "下一首", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = { send("fav") }) {
                    Icon(
                        if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "收藏",
                        tint = if (favorite) Color(0xFFE05B7A) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = volume.coerceIn(0f, 1f),
                    onValueChange = { volumeOverride = it },
                    onValueChangeFinished = {
                        if (volumeOverride >= 0f) {
                            send("volume", volumeOverride.toDouble())
                            volumeOverride = -1f
                        }
                    },
                    modifier = Modifier.weight(1f).padding(start = 10.dp)
                )
            }

            if (error.isNotBlank()) {
                Text(
                    error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Text(
                "控制的是电脑端音乐页的播放，手机不发声。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp, bottom = 20.dp)
            )
        }
    }
}

private fun formatTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

/** 手机本地播放：曲库来自电脑端，音频走 /api/mobile/music/stream，后台播放交给 MusicService。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(onBack: () -> Unit, onOpenRemote: () -> Unit) {
    val ctx = LocalContext.current
    val audio = remember { ctx.getSystemService(AudioManager::class.java) }
    var songs by remember { mutableStateOf<List<MusicSong>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var cover by remember { mutableStateOf<ImageBitmap?>(null) }
    var seeking by remember { mutableStateOf(false) }
    var seekPos by remember { mutableStateOf(0f) }
    var volume by remember {
        mutableStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat())
    }
    val maxVolume = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }

    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { Api.musicPlaylist() } }
            .onSuccess { arr ->
                songs = (0 until arr.length()).map { i ->
                    val o = arr.optJSONObject(i) ?: JSONObject()
                    MusicSong(
                        filename = o.optString("filename"),
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        cover = o.optString("cover")
                    )
                }
                error = ""
            }
            .onFailure { error = it.message ?: "曲库加载失败" }
        loading = false
    }

    LaunchedEffect(MusicState.cover) {
        cover = if (MusicState.cover.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                Api.musicCover(MusicState.cover)?.let { bytes ->
                    runCatching {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
                    }.getOrNull()
                }
            }
        }
    }

    val duration = MusicState.duration
    val position = if (seeking) seekPos.toInt() else MusicState.position
    val fraction = if (duration > 0) {
        (position.toFloat() / duration).coerceIn(0f, 1f)
    } else {
        0f
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            "音乐",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenRemote) {
                            Icon(Icons.Default.Computer, contentDescription = "遥控电脑播放")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                )
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        val art = cover
                        if (art != null) {
                            Image(
                                bitmap = art,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(
                                Icons.Default.MusicNote,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(
                            MusicState.title.ifBlank { "还没有在手机播放" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            MusicState.artist.ifBlank { "点下面的歌开始播放" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledIconButton(
                        onClick = { MusicService.Controller.toggle(ctx) },
                        modifier = Modifier.size(48.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            if (MusicState.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (MusicState.playing) "暂停" else "播放",
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Slider(
                    value = fraction,
                    onValueChange = {
                        seeking = true
                        seekPos = it
                    },
                    onValueChangeFinished = {
                        seeking = false
                        if (duration > 0) MusicService.Controller.seek(ctx, (seekPos * duration).toInt())
                    },
                    enabled = duration > 0
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        formatTime(position / 1000.0),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        formatTime(duration / 1000.0),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { MusicService.Controller.prev(ctx) }) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "上一首", modifier = Modifier.size(26.dp))
                    }
                    IconButton(onClick = { MusicService.Controller.next(ctx) }) {
                        Icon(Icons.Default.SkipNext, contentDescription = "下一首", modifier = Modifier.size(26.dp))
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = volume.coerceIn(0f, maxVolume.coerceAtLeast(1f)),
                        onValueChange = {
                            volume = it
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, it.toInt(), 0)
                        },
                        valueRange = 0f..maxVolume.coerceAtLeast(1f),
                        modifier = Modifier.weight(1f).padding(start = 8.dp)
                    )
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
            )

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                songs.isEmpty() -> Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        error.ifBlank { "电脑上的曲库还是空的" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    itemsIndexed(songs) { index, song ->
                        val current = song.filename == MusicState.filename
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { MusicService.Controller.play(ctx, songs, index) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    song.title.ifBlank { song.filename.substringBeforeLast('.') },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    song.artist.ifBlank { "未知歌手" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            if (current) {
                                Icon(
                                    Icons.Default.GraphicEq,
                                    contentDescription = if (MusicState.playing) "播放中" else "已暂停",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
