package com.misaka.furina.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.misaka.furina.MainActivity
import com.misaka.furina.R
import com.misaka.furina.data.Api
import org.json.JSONArray
import org.json.JSONObject

/** 手机本地播放的一首歌：音频从电脑端 /api/mobile/music/stream 流式拉取。 */
data class MusicSong(val filename: String, val title: String, val artist: String, val cover: String)

/** 播放器实时状态：Service 负责写，页面直接订阅（同进程内共享）。 */
object MusicState {
    var filename by mutableStateOf("")
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var cover by mutableStateOf("")
    var playing by mutableStateOf(false)
    var position by mutableStateOf(0)
    var duration by mutableStateOf(0)
    var index by mutableStateOf(-1)
}

/**
 * 手机本地音乐播放服务：MediaPlayer + 前台通知 + MediaSession。
 * 退到后台 / 锁屏后继续播放，通知栏和锁屏都能控制上一首/播放暂停/下一首。
 */
class MusicService : Service() {
    companion object {
        const val ACTION_PLAY = "com.misaka.furina.MUSIC_PLAY"
        const val ACTION_TOGGLE = "com.misaka.furina.MUSIC_TOGGLE"
        const val ACTION_NEXT = "com.misaka.furina.MUSIC_NEXT"
        const val ACTION_PREV = "com.misaka.furina.MUSIC_PREV"
        const val ACTION_SEEK = "com.misaka.furina.MUSIC_SEEK"
        const val ACTION_STOP = "com.misaka.furina.MUSIC_STOP"
        private const val EXTRA_SONGS = "songs"
        private const val EXTRA_INDEX = "index"
        private const val EXTRA_SEEK = "seek"
        private const val CHANNEL = "furina_music"
        private const val NOTIF_ID = 1002
    }

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var songs: List<MusicSong> = emptyList()
    private var index = -1
    private lateinit var session: MediaSession

    private val ticker = object : Runnable {
        override fun run() {
            val mp = player ?: return
            runCatching { MusicState.position = mp.currentPosition }
            updateSession()
            handler.postDelayed(this, 500)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        session = MediaSession(this, "FurinaMusic").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (!MusicState.playing) toggle()
                }

                override fun onPause() {
                    if (MusicState.playing) toggle()
                }

                override fun onSkipToNext() = next()

                override fun onSkipToPrevious() = prev()

                override fun onSeekTo(pos: Long) {
                    runCatching { player?.seekTo(pos.toInt()) }
                    MusicState.position = pos.toInt()
                    updateSession()
                }

                override fun onStop() {
                    stopPlayback()
                    stopSelf()
                }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                readSongs(intent)
                playAt(intent.getIntExtra(EXTRA_INDEX, 0))
            }

            ACTION_TOGGLE -> {
                if (player == null) return stopNow()
                toggle()
            }

            ACTION_NEXT -> {
                if (player == null) return stopNow()
                next()
            }

            ACTION_PREV -> {
                if (player == null) return stopNow()
                prev()
            }

            ACTION_SEEK -> {
                if (player == null) return stopNow()
                val pos = intent.getIntExtra(EXTRA_SEEK, 0)
                runCatching { player?.seekTo(pos) }
                MusicState.position = pos
                updateSession()
            }

            ACTION_STOP -> {
                stopPlayback()
                stopSelf()
                return START_NOT_STICKY
            }

            else -> if (player == null) return stopNow()
        }
        startForegroundCompat()
        updateNotification()
        return START_NOT_STICKY
    }

    private fun stopNow(): Int {
        stopSelf()
        return START_NOT_STICKY
    }

    private fun readSongs(intent: Intent) {
        val raw = intent.getStringExtra(EXTRA_SONGS) ?: return
        runCatching {
            val arr = JSONArray(raw)
            songs = (0 until arr.length()).map { i ->
                val o = arr.optJSONObject(i) ?: JSONObject()
                MusicSong(
                    filename = o.optString("filename"),
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    cover = o.optString("cover")
                )
            }
        }
    }

    private fun playAt(target: Int) {
        val song = songs.getOrNull(target) ?: return
        index = target
        MusicState.index = target
        MusicState.filename = song.filename
        MusicState.title = song.title.ifBlank { song.filename.substringBeforeLast('.') }
        MusicState.artist = song.artist
        MusicState.cover = song.cover
        MusicState.position = 0
        MusicState.duration = 0
        MusicState.playing = false

        handler.removeCallbacks(ticker)
        runCatching { player?.release() }
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            setDataSource(this@MusicService, Uri.parse(Api.musicStreamUri(song.filename)))
            setOnPreparedListener { mp ->
                MusicState.duration = mp.duration.coerceAtLeast(0)
                mp.start()
                MusicState.playing = true
                handler.removeCallbacks(ticker)
                handler.post(ticker)
                updateNotification()
                updateSession()
            }
            setOnCompletionListener { next() }
            setOnErrorListener { _, _, _ ->
                MusicState.playing = false
                updateNotification()
                updateSession()
                true
            }
            prepareAsync()
        }
        updateSession()
    }

    private fun toggle() {
        val mp = player ?: run {
            if (songs.isNotEmpty()) playAt(if (index >= 0) index else 0)
            return
        }
        val nowPlaying = runCatching { mp.isPlaying }.getOrDefault(false)
        if (nowPlaying) {
            runCatching { mp.pause() }
            MusicState.playing = false
            handler.removeCallbacks(ticker)
        } else {
            runCatching { mp.start() }
            MusicState.playing = true
            handler.removeCallbacks(ticker)
            handler.post(ticker)
        }
        updateNotification()
        updateSession()
    }

    private fun next() {
        if (songs.isEmpty()) return
        val target = if (index + 1 < songs.size) index + 1 else 0
        playAt(target)
        updateNotification()
    }

    private fun prev() {
        if (songs.isEmpty()) return
        val mp = player
        val pos = runCatching { mp?.currentPosition ?: 0 }.getOrDefault(0)
        if (pos > 3000) {
            runCatching { mp?.seekTo(0) }
            MusicState.position = 0
            updateSession()
            return
        }
        val target = if (index - 1 >= 0) index - 1 else songs.size - 1
        playAt(target)
        updateNotification()
    }

    private fun stopPlayback() {
        handler.removeCallbacks(ticker)
        MusicState.playing = false
        MusicState.position = 0
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
    }

    private fun updateSession() {
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_STOP
        val state = if (MusicState.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        runCatching {
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(actions)
                    .setState(state, MusicState.position.toLong(), 1f)
                    .build()
            )
            session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, MusicState.title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, MusicState.artist)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, MusicState.duration.toLong())
                    .build()
            )
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "音乐播放", NotificationManager.IMPORTANCE_LOW).apply {
                description = "手机播放电脑端音乐时的控制条"
                setShowBadge(false)
            }
        )
    }

    private fun actionIntent(action: String): PendingIntent =
        PendingIntent.getService(
            this,
            action.hashCode(),
            Intent(this, MusicService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun action(iconRes: Int, label: String, act: String): Notification.Action =
            Notification.Action.Builder(
                Icon.createWithResource(this, iconRes),
                label,
                actionIntent(act)
            ).build()

        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(MusicState.title.ifBlank { "音乐" })
            .setContentText(MusicState.artist.ifBlank { "Furina Agent" })
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(MusicState.playing)
            .setOnlyAlertOnce(true)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .addAction(action(android.R.drawable.ic_media_previous, "上一首", ACTION_PREV))
            .addAction(
                action(
                    if (MusicState.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (MusicState.playing) "暂停" else "播放",
                    ACTION_TOGGLE
                )
            )
            .addAction(action(android.R.drawable.ic_media_next, "下一首", ACTION_NEXT))
            .build()
    }

    private fun updateNotification() {
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
        }
    }

    private fun startForegroundCompat() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { player?.release() }
        player = null
        MusicState.playing = false
        runCatching { session.isActive = false; session.release() }
        super.onDestroy()
    }

    /** 给页面/通知使用的便捷入口。 */
    object Controller {
        fun play(ctx: Context, songs: List<MusicSong>, index: Int) {
            val arr = JSONArray()
            songs.forEach { s ->
                arr.put(
                    JSONObject()
                        .put("filename", s.filename)
                        .put("title", s.title)
                        .put("artist", s.artist)
                        .put("cover", s.cover)
                )
            }
            val intent = Intent(ctx, MusicService::class.java)
                .setAction(ACTION_PLAY)
                .putExtra(EXTRA_SONGS, arr.toString())
                .putExtra(EXTRA_INDEX, index)
            ctx.startForegroundService(intent)
        }

        fun toggle(ctx: Context) = send(ctx, ACTION_TOGGLE)

        fun next(ctx: Context) = send(ctx, ACTION_NEXT)

        fun prev(ctx: Context) = send(ctx, ACTION_PREV)

        fun seek(ctx: Context, ms: Int) = send(ctx, ACTION_SEEK, ms)

        fun stop(ctx: Context) {
            val intent = Intent(ctx, MusicService::class.java).setAction(ACTION_STOP)
            runCatching { ctx.startService(intent) }
        }

        private fun send(ctx: Context, action: String, seekMs: Int = 0) {
            val intent = Intent(ctx, MusicService::class.java)
                .setAction(action)
                .putExtra(EXTRA_SEEK, seekMs)
            runCatching { ctx.startForegroundService(intent) }
        }
    }
}
