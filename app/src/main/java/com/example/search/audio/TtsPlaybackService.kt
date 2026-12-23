package com.example.search.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Shared command/state bridge connecting [TtsReaderEngine] and [TtsPlaybackService]
 * so lock-screen/notification MediaStyle actions control live TTS playback cleanly.
 */
object TtsSessionBridge {
    interface Listener {
        fun onMediaPlay()
        fun onMediaPause()
        fun onMediaPrev()
        fun onMediaNext()
        fun onMediaStop()
    }

    @Volatile
    var listener: Listener? = null

    @Volatile
    var currentTitle: String = "CleanSearch Audio"

    @Volatile
    var currentSubtitle: String = "Ready"

    @Volatile
    var isPlaying: Boolean = false

    fun syncState(
        context: Context,
        title: String,
        subtitle: String,
        playing: Boolean,
        active: Boolean
    ) {
        currentTitle = title.ifBlank { "CleanSearch Audio" }
        currentSubtitle = subtitle.ifBlank { "TTS Reader" }
        isPlaying = playing

        if (!active) {
            stopService(context)
            return
        }

        val intent = Intent(context, TtsPlaybackService::class.java).apply {
            action = if (playing) TtsPlaybackService.ACTION_UPDATE_FOREGROUND else TtsPlaybackService.ACTION_UPDATE_PAUSED
        }
        runCatching {
            if (playing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }

    fun stopService(context: Context) {
        isPlaying = false
        runCatching {
            context.stopService(Intent(context, TtsPlaybackService::class.java))
        }
    }
}

/**
 * Zero-dependency foreground mediaPlayback service using native Android MediaSession
 * and Notification.MediaStyle for background TTS listening with lock-screen controls.
 */
class TtsPlaybackService : Service() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        mediaSession = MediaSession(this, "CleanSearchTtsSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    TtsSessionBridge.listener?.onMediaPlay()
                }

                override fun onPause() {
                    TtsSessionBridge.listener?.onMediaPause()
                }

                override fun onSkipToPrevious() {
                    TtsSessionBridge.listener?.onMediaPrev()
                }

                override fun onSkipToNext() {
                    TtsSessionBridge.listener?.onMediaNext()
                }

                override fun onStop() {
                    TtsSessionBridge.listener?.onMediaStop()
                    stopForegroundCompat(removeNotification = true)
                    stopSelf()
                }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> {
                if (TtsSessionBridge.isPlaying) {
                    TtsSessionBridge.listener?.onMediaPause()
                } else {
                    TtsSessionBridge.listener?.onMediaPlay()
                }
                return START_NOT_STICKY
            }
            ACTION_PREV -> {
                TtsSessionBridge.listener?.onMediaPrev()
                return START_NOT_STICKY
            }
            ACTION_NEXT -> {
                TtsSessionBridge.listener?.onMediaNext()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                TtsSessionBridge.listener?.onMediaStop()
                stopForegroundCompat(removeNotification = true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_PAUSED -> {
                val notification = buildNotification(isPlaying = false)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                stopForegroundCompat(removeNotification = false)
                runCatching { nm?.notify(NOTIFICATION_ID, notification) }
                return START_NOT_STICKY
            }
            else -> {
                val notification = buildNotification(isPlaying = TtsSessionBridge.isPlaying)
                startForegroundCompat(notification)
                return START_NOT_STICKY
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            runCatching { startForeground(NOTIFICATION_ID, notification) }
        }
    }

    private fun stopForegroundCompat(removeNotification: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(if (removeNotification) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(removeNotification)
            }
        }
    }

    private fun buildNotification(isPlaying: Boolean): Notification {
        val title = TtsSessionBridge.currentTitle
        val subtitle = TtsSessionBridge.currentSubtitle

        mediaSession?.let { session ->
            val pbState = PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_STOP
                )
                .setState(
                    if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    1.0f
                )
                .build()
            session.setPlaybackState(pbState)
            session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                    .build()
            )
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevPi = serviceActionPi(ACTION_PREV, 1)
        val playPausePi = serviceActionPi(ACTION_PLAY_PAUSE, 2)
        val nextPi = serviceActionPi(ACTION_NEXT, 3)
        val stopPi = serviceActionPi(ACTION_STOP, 4)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val style = Notification.MediaStyle()
            .setShowActionsInCompactView(0, 1, 2)
        mediaSession?.sessionToken?.let { style.setMediaSession(it) }

        return builder
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentPi)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_previous,
                    "Previous",
                    prevPi
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (isPlaying) "Pause" else "Play",
                    playPausePi
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_next,
                    "Next",
                    nextPi
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Stop",
                    stopPi
                ).build()
            )
            .setStyle(style)
            .build()
    }

    private fun serviceActionPi(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, TtsPlaybackService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "TTS Audio Reader",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Background narration and playback controls for PDFs and web pages"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    override fun onDestroy() {
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "cleansearch_tts_playback"
        const val NOTIFICATION_ID = 4207
        const val ACTION_UPDATE_FOREGROUND = "com.example.tts.ACTION_UPDATE_FG"
        const val ACTION_UPDATE_PAUSED = "com.example.tts.ACTION_UPDATE_PAUSED"
        const val ACTION_PLAY_PAUSE = "com.example.tts.ACTION_PLAY_PAUSE"
        const val ACTION_PREV = "com.example.tts.ACTION_PREV"
        const val ACTION_NEXT = "com.example.tts.ACTION_NEXT"
        const val ACTION_STOP = "com.example.tts.ACTION_STOP"
    }
}
