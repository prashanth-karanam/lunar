package com.lunar.music.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import com.lunar.music.LunarApp
import com.lunar.music.MainActivity
import com.lunar.music.R
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Battery-first foreground service active ONLY during music playback.
 * Releases mic, sensors, and foreground lock immediately when paused or unplugged.
 */
class LunarPlaybackService : Service() {

    private lateinit var coordinator: LunarPlayerCoordinator
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var awarenessWorker: AwarenessMicWorker
    private lateinit var sensorController: ZeroTouchSensorController
    private lateinit var audioManager: AudioManager
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lastArtUri: String? = null
    private var cachedArtBitmap: Bitmap? = null
    private var artLoadJob: Job? = null

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                coordinator.pausePlayback()
                coordinator.refreshEarphonesConnected()
                syncRuntimeState()
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            coordinator.refreshEarphonesConnected()
            syncRuntimeState()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            coordinator.refreshEarphonesConnected()
            syncRuntimeState()
        }
    }

    override fun onCreate() {
        super.onCreate()
        coordinator = (application as LunarApp).coordinator
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createChannel()

        mediaSession = MediaSessionCompat(this, "LunarMediaSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = coordinator.resumePlayback()
                override fun onPause() = coordinator.pausePlayback()
                override fun onSkipToNext() = coordinator.skipNext()
                override fun onSkipToPrevious() = coordinator.skipPrevious()
                override fun onSeekTo(pos: Long) = coordinator.seekTo(pos)
                override fun onStop() {
                    coordinator.pausePlayback()
                    stopSelf()
                }
            })
            isActive = true
        }

        awarenessWorker = AwarenessMicWorker(
            context = this,
            engine = coordinator.engine,
            onStatusChanged = { st -> coordinator.updateAwarenessStatus(st) },
        )

        sensorController = ZeroTouchSensorController(
            context = this,
            onPocketDoubleTap = { coordinator.togglePlayPause() },
            onFaceDownChanged = { muted -> coordinator.setFaceDownMuted(muted) },
            onMotionDetected = { coordinator.onUserMotionDetected() },
        )

        registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, null)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android 12+ kills the process if startForeground() is not called within ~5s
        // of startForegroundService(). Do it before anything else can throw.
        ensureForeground()
        MediaButtonReceiver.handleIntent(mediaSession, intent)
        when (intent?.action) {
            ACTION_TOGGLE -> coordinator.togglePlayPause()
            ACTION_NEXT -> coordinator.skipNext()
            ACTION_PREV -> coordinator.skipPrevious()
        }
        syncRuntimeState()
        return START_NOT_STICKY
    }

    private fun syncRuntimeState() {
        val st = coordinator.playbackState.value
        val track = st.currentTrack
        val artUri = track?.artworkUri

        if (artUri != lastArtUri) {
            lastArtUri = artUri
            cachedArtBitmap = null
            artLoadJob?.cancel()
            if (!artUri.isNullOrBlank()) {
                artLoadJob = serviceScope.launch(Dispatchers.IO) {
                    val req = ImageRequest.Builder(this@LunarPlaybackService)
                        .data(artUri)
                        .size(256, 256)
                        .allowHardware(false)
                        .build()
                    val bmp = (imageLoader.execute(req) as? SuccessResult)
                        ?.drawable
                        ?.let { (it as? BitmapDrawable)?.bitmap }
                    if (bmp != null && lastArtUri == artUri) {
                        cachedArtBitmap = bmp
                        launch(Dispatchers.Main) { pushSessionAndNotification() }
                    }
                }
            }
        }

        pushSessionAndNotification()
    }

    private fun pushSessionAndNotification() {
        val st = coordinator.playbackState.value
        val track = st.currentTrack

        val metaBuilder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track?.title ?: "Lunar")
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track?.artist ?: "Audio")
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, track?.album ?: "")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, st.durationMs)
        cachedArtBitmap?.let { bmp ->
            metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bmp)
        }
        mediaSession.setMetadata(metaBuilder.build())

        val stateCode = if (st.isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO
                )
                .setState(stateCode, coordinator.positionMs.value, 1.0f)
                .build()
        )

        val shouldRunAwareness = st.isPlaying && st.earphonesConnected &&
            (st.smart.conversationAwareness || st.smart.hazardDucking)
        awarenessWorker.updateState(
            shouldRun = shouldRunAwareness,
            enableConversation = st.smart.conversationAwareness,
            enableHazard = st.smart.hazardDucking,
        )
        sensorController.update(st.isPlaying, st.smart)

        val notification = buildNotification(track?.title ?: "Lunar Audio", track?.artist ?: "Ready", st.isPlaying)
        LunarWidgetProvider.updateAll(
            context = this,
            title = track?.title ?: "Lunar",
            artist = track?.artist ?: getString(R.string.widget_idle),
            isPlaying = st.isPlaying,
            artwork = cachedArtBitmap,
        )
        if (track != null || st.isPlaying) {
            // Stay foreground for the whole session. Bailing out of foreground while the
            // service was started via startForegroundService() is what crashed the app.
            startForegroundCompat(notification)
        } else {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureForeground() {
        val st = coordinator.playbackState.value
        startForegroundCompat(
            buildNotification(
                st.currentTrack?.title ?: "Lunar Audio",
                st.currentTrack?.artist ?: "Ready",
                st.isPlaying,
            )
        )
    }

    private fun buildNotification(title: String, artist: String, isPlaying: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val prevPi = actionPendingIntent(ACTION_PREV, 1)
        val togglePi = actionPendingIntent(ACTION_TOGGLE, 2)
        val nextPi = actionPendingIntent(ACTION_NEXT, 3)

        val toggleIcon = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val toggleText = if (isPlaying) "Pause" else "Play"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lunar_note)
            .apply { cachedArtBitmap?.let(::setLargeIcon) }
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(isPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Previous", prevPi)
            .addAction(toggleIcon, toggleText, togglePi)
            .addAction(android.R.drawable.ic_media_next, "Next", nextPi)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun actionPendingIntent(action: String, code: Int): PendingIntent {
        val intent = Intent(this, LunarPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            code,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_playback),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        awarenessWorker.stop()
        sensorController.unregister()
        try {
            unregisterReceiver(noisyReceiver)
        } catch (_: Throwable) {
        }
        try {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        } catch (_: Throwable) {
        }
        mediaSession.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "lunar_playback_channel"
        private const val NOTIFICATION_ID = 701
        private const val ACTION_SYNC = "com.lunar.music.action.SYNC"
        const val ACTION_TOGGLE = "com.lunar.music.action.TOGGLE"
        const val ACTION_NEXT = "com.lunar.music.action.NEXT"
        const val ACTION_PREV = "com.lunar.music.action.PREV"

        fun notifyStateChanged(context: Context) {
            val st = (context.applicationContext as LunarApp).coordinator.playbackState.value
            if (!st.isPlaying && st.currentTrack == null) return
            val intent = Intent(context, LunarPlaybackService::class.java).setAction(ACTION_SYNC)
            if (st.isPlaying) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                try {
                    context.startService(intent)
                } catch (_: IllegalStateException) {
                }
            }
        }
    }
}
