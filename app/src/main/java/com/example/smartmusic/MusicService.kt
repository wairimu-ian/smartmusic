package com.example.smartmusic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.io.File

class MusicService : Service() {

    private val TAG = "MusicService"
    private var mediaPlayer: MediaPlayer? = null
    private val binder = MusicBinder()
    private lateinit var settingsManager: SettingsManager
    
    private var playlist: List<Song> = emptyList()
    private var currentSongIndex: Int = 0
    private var serviceIsPlaying = false

    companion object {
        const val CHANNEL_ID = "MusicServiceChannel"
        const val NOTIFICATION_ID = 1
        const val ACTION_PLAY = "ACTION_PLAY"
        const val ACTION_PAUSE = "ACTION_PAUSE"
        const val ACTION_STOP = "ACTION_STOP"
        const val ACTION_NEXT = "ACTION_NEXT"
        const val ACTION_PREV = "ACTION_PREV"
        const val ACTION_PLAY_INDEX = "ACTION_PLAY_INDEX"
        const val EXTRA_INDEX = "EXTRA_INDEX"
        const val ACTION_SEEK = "ACTION_SEEK"
        const val EXTRA_POSITION = "EXTRA_POSITION"
        const val ACTION_STATUS_UPDATE = "ACTION_STATUS_UPDATE"
        const val EXTRA_CURRENT_POS = "EXTRA_CURRENT_POS"
        const val EXTRA_DURATION = "EXTRA_DURATION"
        const val EXTRA_IS_PLAYING = "EXTRA_IS_PLAYING"
        const val EXTRA_SONG_INDEX = "EXTRA_SONG_INDEX"
    }

    inner class MusicBinder : Binder() {
        fun getService(): MusicService = this@MusicService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate called")
        settingsManager = SettingsManager(this)
        createNotificationChannel()
        startStatusUpdateLoop()
    }

    private fun startStatusUpdateLoop() {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        handler.post(object : Runnable {
            override fun run() {
                if (mediaPlayer != null) {
                    val intent = Intent(ACTION_STATUS_UPDATE)
                    intent.putExtra(EXTRA_CURRENT_POS, getCurrentPosition())
                    intent.putExtra(EXTRA_DURATION, getDuration())
                    intent.putExtra(EXTRA_IS_PLAYING, mediaPlayer?.isPlaying ?: false)
                    intent.putExtra(EXTRA_SONG_INDEX, currentSongIndex)
                    sendBroadcast(intent)
                }
                handler.postDelayed(this, 500)
            }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand: action = ${intent?.action}")
        
        // Ensure service is in foreground immediately
        val song = playlist.getOrNull(currentSongIndex)
        val title = song?.title ?: "Smart Music"
        val status = if (serviceIsPlaying) "Playing" else "Paused"
        
        val notification = buildNotification(title, status, serviceIsPlaying)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        when (intent?.action) {
            ACTION_PLAY -> resumeMusic()
            ACTION_PAUSE -> pauseMusic()
            ACTION_PLAY_INDEX -> {
                val index = intent.getIntExtra(EXTRA_INDEX, 0)
                playMusic(index)
            }
            ACTION_STOP -> stopMusicService()
            ACTION_NEXT -> playNext()
            ACTION_PREV -> playPrevious()
            ACTION_SEEK -> {
                val pos = intent.getIntExtra(EXTRA_POSITION, 0)
                seekTo(pos)
            }
        }
        return START_STICKY
    }

    private fun stopMusicService() {
        stopPlayback()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            stopForeground(true)
        }
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_ID,
                "Music Service Channel",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Music Controls"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(serviceChannel)
        }
    }

    fun setPlaylist(list: List<Song>, index: Int, online: Boolean) {
        this.playlist = list
        this.currentSongIndex = index
    }

    fun playMusic(index: Int) {
        Log.d(TAG, "playMusic called for index: $index")
        if (playlist.isEmpty()) return
        
        currentSongIndex = index
        val song = playlist[currentSongIndex]
        
        stopPlayback()

        val musicDir = getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        val downloadedFile = File(musicDir, "${song.title.replace(" ", "_")}.mp3")

        try {
            if (downloadedFile.exists()) {
                Log.d(TAG, "Playing downloaded file: ${downloadedFile.absolutePath}")
                mediaPlayer = MediaPlayer.create(this, Uri.fromFile(downloadedFile)).apply {
                    start()
                    serviceIsPlaying = true
                    updateForeground(song.title, "Playing Local", true)
                    setOnCompletionListener {
                        serviceIsPlaying = false
                        updateForeground(song.title, "Finished", false)
                    }
                }
            } else if (isOnline()) {
                val quality = settingsManager.audioQuality
                Log.d(TAG, "Streaming online, quality: $quality")
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build()
                    )
                    setDataSource(song.getUrl(quality))
                    setOnPreparedListener { mp ->
                        Log.d(TAG, "onPrepared: Online stream ready")
                        mp.start()
                        serviceIsPlaying = true
                        updateForeground(song.title, "Playing Online", true)
                    }
                    setOnCompletionListener {
                        serviceIsPlaying = false
                        updateForeground(song.title, "Finished", false)
                    }
                    setOnErrorListener { _, what, extra ->
                        Log.e(TAG, "MediaPlayer Error: what=$what, extra=$extra")
                        serviceIsPlaying = false
                        updateForeground(song.title, "Streaming Error", false)
                        true
                    }
                    prepareAsync()
                }
            } else {
                Log.d(TAG, "Starting Offline (raw) playback: ${song.localRes}")
                val resId = resources.getIdentifier(song.localRes, "raw", packageName)
                if (resId != 0) {
                    mediaPlayer = MediaPlayer.create(this, resId)
                    mediaPlayer?.apply {
                        start()
                        serviceIsPlaying = true
                        updateForeground(song.title, "Playing Offline", true)
                        setOnCompletionListener {
                            serviceIsPlaying = false
                            updateForeground(song.title, "Finished", false)
                        }
                    }
                } else {
                    Log.e(TAG, "Local file '${song.localRes}' not found")
                    serviceIsPlaying = false
                    updateForeground(song.title, "Local File Missing", false)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in playMusic: ${e.message}", e)
            serviceIsPlaying = false
            updateForeground(song.title, "Playback Error", false)
        }
    }

    fun stopPlayback() {
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
        serviceIsPlaying = false
    }

    fun pauseMusic() {
        mediaPlayer?.let {
            if (it.isPlaying) {
                it.pause()
                serviceIsPlaying = false
                val song = playlist.getOrNull(currentSongIndex)
                updateForeground(song?.title ?: "Smart Music", "Paused", false)
            }
        }
    }

    fun resumeMusic() {
        if (mediaPlayer != null) {
            mediaPlayer?.start()
            serviceIsPlaying = true
            val song = playlist.getOrNull(currentSongIndex)
            updateForeground(song?.title ?: "Smart Music", "Playing", true)
        } else {
            // Requirement 2 & 6: Play current index if player is null
            playMusic(currentSongIndex)
        }
    }

    fun playNext() {
        if (playlist.isEmpty()) return
        currentSongIndex = (currentSongIndex + 1) % playlist.size
        playMusic(currentSongIndex)
    }

    fun playPrevious() {
        if (playlist.isEmpty()) return
        currentSongIndex = if (currentSongIndex > 0) currentSongIndex - 1 else playlist.size - 1
        playMusic(currentSongIndex)
    }

    fun getCurrentPosition(): Int = try { mediaPlayer?.currentPosition ?: 0 } catch (e: Exception) { 0 }
    fun getDuration(): Int = try { mediaPlayer?.duration ?: 0 } catch (e: Exception) { 0 }
    
    fun seekTo(position: Int) {
        mediaPlayer?.seekTo(position)
    }

    private fun updateForeground(title: String, status: String, isPlaying: Boolean) {
        val notification = buildNotification(title, status, isPlaying)
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, notification)
        
        // Ensure stays in foreground
        if (isPlaying) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun buildNotification(title: String, content: String, isPlaying: Boolean): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val playPauseIcon = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playPauseAction = if (isPlaying) ACTION_PAUSE else ACTION_PLAY
        
        val ppIntent = Intent(this, MusicService::class.java).apply { action = playPauseAction }
        val ppPending = PendingIntent.getService(this, 1, ppIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        val nextIntent = Intent(this, MusicService::class.java).apply { action = ACTION_NEXT }
        val nextPending = PendingIntent.getService(this, 2, nextIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        val prevIntent = Intent(this, MusicService::class.java).apply { action = ACTION_PREV }
        val prevPending = PendingIntent.getService(this, 3, prevIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        val stopIntent = Intent(this, MusicService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(this, 4, stopIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_media_play) // MUST be valid
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(isPlaying)
            .setContentIntent(pendingIntent)
            .setSilent(true)
            .addAction(android.R.drawable.ic_media_previous, "Prev", prevPending)
            .addAction(playPauseIcon, if (isPlaying) "Pause" else "Play", ppPending)
            .addAction(android.R.drawable.ic_media_next, "Next", nextPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle()
                .setShowActionsInCompactView(0, 1, 2))
        
        return builder.build()
    }

    private fun isOnline(): Boolean {
        val connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy called")
        stopPlayback()
        super.onDestroy()
    }
}
