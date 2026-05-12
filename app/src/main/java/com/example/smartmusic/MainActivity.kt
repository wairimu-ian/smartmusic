package com.example.smartmusic

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Start the service to ensure it's ready for foreground
        val intent = Intent(this, MusicService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }

        setContent {
            MusicApp()
        }
    }
}

@Composable
fun MusicApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager(context) }
    
    // Service Binding Logic
    var musicService by remember { mutableStateOf<MusicService?>(null) }
    val serviceConnection = remember {
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val binder = service as MusicService.MusicBinder
                musicService = binder.getService()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                musicService = null
            }
        }
    }

    DisposableEffect(Unit) {
        val intent = Intent(context, MusicService::class.java)
        context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        onDispose {
            context.unbindService(serviceConnection)
        }
    }

    // Permission Request
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (!isGranted) {
                Toast.makeText(context, "Notification permission denied", Toast.LENGTH_SHORT).show()
            }
        }
    )

    LaunchedEffect(Unit) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    // Shared State
    var currentScreen by remember { mutableStateOf("player") }
    val playlist = remember {
        listOf(
            Song("Song One", "song1", 
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3",
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3",
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"
            ),
            Song("Song Two", "song2",
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-2.mp3",
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-2.mp3",
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-2.mp3"
            ),
            Song("Song Three", "song3",
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-3.mp3",
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-3.mp3",
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-3.mp3"
            )
        )
    }

    var currentSongIndex by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("Ready to play") }
    var currentPosition by remember { mutableIntStateOf(0) }
    var totalDuration by remember { mutableIntStateOf(0) }

    // Requirement 2: Register a BroadcastReceiver to listen for updates from the service
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == MusicService.ACTION_STATUS_UPDATE) {
                    currentPosition = intent.getIntExtra(MusicService.EXTRA_CURRENT_POS, 0)
                    totalDuration = intent.getIntExtra(MusicService.EXTRA_DURATION, 0)
                    isPlaying = intent.getBooleanExtra(MusicService.EXTRA_IS_PLAYING, false)
                    currentSongIndex = intent.getIntExtra(MusicService.EXTRA_SONG_INDEX, currentSongIndex)
                }
            }
        }
        val filter = IntentFilter(MusicService.ACTION_STATUS_UPDATE)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            context.unregisterReceiver(receiver)
        }
    }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var isDownloading by remember { mutableStateOf(false) }

    var pendingPlayIndex by remember { mutableStateOf<Int?>(null) }

    // Sync state with service
    LaunchedEffect(musicService, pendingPlayIndex) {
        val service = musicService ?: return@LaunchedEffect
        val index = pendingPlayIndex ?: return@LaunchedEffect
        
        service.setPlaylist(playlist, index, isOnline(context))
        service.playMusic(index)
        pendingPlayIndex = null
        isPlaying = true
    }

    // Helper functions updated to use musicService
    fun playSong(index: Int) {
        currentSongIndex = index
        if (musicService == null) {
            val intent = Intent(context, MusicService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            pendingPlayIndex = index
        } else {
            musicService?.setPlaylist(playlist, index, isOnline(context))
            musicService?.playMusic(index)
            isPlaying = true
        }
    }

    fun downloadSong(song: Song) {
        if (isDownloading) return
        isDownloading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val url = URL(song.highUrl)
                    val connection = url.openConnection() as HttpURLConnection
                    connection.connect()
                    val fileLength = connection.contentLength
                    val input = connection.inputStream
                    val musicDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                    val file = File(musicDir, "${song.title.replace(" ", "_")}.mp3")
                    val output = FileOutputStream(file)
                    val data = ByteArray(4096)
                    var total: Long = 0
                    var count: Int
                    while (input.read(data).also { count = it } != -1) {
                        total += count.toLong()
                        if (fileLength > 0) downloadProgress = total.toFloat() / fileLength
                        output.write(data, 0, count)
                    }
                    output.flush(); output.close(); input.close(); true
                } catch (e: Exception) { false }
            }
            isDownloading = false
            if (result) statusMessage = "Downloaded"
        }
    }

    LaunchedEffect(isPlaying, musicService) {
        while (true) {
            if (isPlaying) {
                musicService?.let {
                    try {
                        currentPosition = it.getCurrentPosition()
                        totalDuration = it.getDuration()
                    } catch (e: Exception) {}
                }
            }
            delay(500)
        }
    }

    DisposableEffect(Unit) { onDispose { /* unbinding handled in previous block */ } }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentScreen == "player",
                    onClick = { currentScreen = "player" },
                    icon = { Text("🎵") }, label = { Text("Player") }
                )
                NavigationBarItem(
                    selected = currentScreen == "library",
                    onClick = { currentScreen = "library" },
                    icon = { Text("📚") }, label = { Text("Library") }
                )
                NavigationBarItem(
                    selected = currentScreen == "settings",
                    onClick = { currentScreen = "settings" },
                    icon = { Text("⚙️") }, label = { Text("Settings") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (currentScreen) {
                "player" -> PlaylistMusicPlayer(
                    currentSong = playlist[currentSongIndex],
                    statusMessage = statusMessage,
                    isPlaying = isPlaying,
                    currentPosition = currentPosition,
                    totalDuration = totalDuration,
                    isDownloading = isDownloading,
                    downloadProgress = downloadProgress,
                    onPlayPause = {
                        val action = if (isPlaying) MusicService.ACTION_PAUSE else MusicService.ACTION_PLAY
                        val intent = Intent(context, MusicService::class.java).apply { this.action = action }
                        context.startService(intent)
                    },
                    onNext = { 
                        val intent = Intent(context, MusicService::class.java).apply { action = MusicService.ACTION_NEXT }
                        context.startService(intent)
                    },
                    onPrev = { 
                        val intent = Intent(context, MusicService::class.java).apply { action = MusicService.ACTION_PREV }
                        context.startService(intent)
                    },
                    onSeek = { pos -> 
                        val intent = Intent(context, MusicService::class.java).apply {
                            action = MusicService.ACTION_SEEK
                            putExtra(MusicService.EXTRA_POSITION, pos)
                        }
                        context.startService(intent)
                    },
                    onDownload = { downloadSong(playlist[currentSongIndex]) },
                    isDownloaded = getDownloadedFile(context, playlist[currentSongIndex]) != null
                )
                "library" -> LibraryScreen(
                    playlist = playlist,
                    currentSongIndex = currentSongIndex,
                    onSongSelected = { index -> playSong(index); currentScreen = "player" },
                    onBack = { currentScreen = "player" }
                )
                "settings" -> SettingsScreen(onBack = { currentScreen = "player" })
            }
        }
    }
}

@Composable
fun PlaylistMusicPlayer(
    currentSong: Song,
    statusMessage: String,
    isPlaying: Boolean,
    currentPosition: Int,
    totalDuration: Int,
    isDownloading: Boolean,
    downloadProgress: Float,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Int) -> Unit,
    onDownload: () -> Unit,
    isDownloaded: Boolean
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = "Now Playing", fontSize = 14.sp)
        Text(text = currentSong.title, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(text = statusMessage, color = MaterialTheme.colorScheme.secondary)

        Spacer(modifier = Modifier.height(16.dp))

        if (isDownloading) {
            LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
        }

        Spacer(modifier = Modifier.height(16.dp))

        var sliderDragging by remember { mutableStateOf(false) }
        var dragValue by remember { mutableStateOf(0f) }

        Slider(
            value = if (sliderDragging) dragValue else currentPosition.toFloat(),
            onValueChange = { sliderDragging = true; dragValue = it },
            onValueChangeFinished = { onSeek(dragValue.toInt()); sliderDragging = false },
            valueRange = 0f..totalDuration.coerceAtLeast(1).toFloat(),
            modifier = Modifier.fillMaxWidth()
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = formatTime(if (sliderDragging) dragValue.toInt() else currentPosition), fontSize = 12.sp)
            Text(text = formatTime(totalDuration), fontSize = 12.sp)
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onPrev) { Text("Prev") }
            Button(onClick = onPlayPause, modifier = Modifier.width(100.dp)) { Text(if (isPlaying) "Pause" else "Play") }
            Button(onClick = onNext) { Text("Next") }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(onClick = onDownload, enabled = !isDownloading && !isDownloaded, modifier = Modifier.fillMaxWidth()) {
            Text(if (isDownloaded) "Downloaded" else "Download MP3")
        }
    }
}

fun isOnline(context: Context): Boolean {
    val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = connectivityManager.activeNetwork ?: return false
    val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

fun isWifi(context: Context): Boolean {
    val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = connectivityManager.activeNetwork ?: return false
    val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

fun formatTime(ms: Int): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

fun getDownloadedFile(context: Context, song: Song): File? {
    val musicDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
    val file = File(musicDir, "${song.title.replace(" ", "_")}.mp3")
    return if (file.exists()) file else null
}
