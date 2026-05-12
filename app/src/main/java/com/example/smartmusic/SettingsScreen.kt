package com.example.smartmusic

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager(context) }
    
    var quality by remember { mutableStateOf(settingsManager.audioQuality) }
    var autoDownload by remember { mutableStateOf(settingsManager.autoDownloadMode) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Text("Settings", fontSize = 24.sp, modifier = Modifier.padding(bottom = 16.dp))

        Text("Audio Quality", fontSize = 18.sp)
        Row {
            AudioQuality.values().forEach { q ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = (quality == q),
                        onClick = { 
                            quality = q
                            settingsManager.audioQuality = q
                        }
                    )
                    Text(text = q.name)
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text("Auto Download Mode", fontSize = 18.sp)
        Column {
            AutoDownloadMode.values().forEach { mode ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = (autoDownload == mode),
                        onClick = { 
                            autoDownload = mode
                            settingsManager.autoDownloadMode = mode
                        }
                    )
                    Text(text = mode.name.replace("_", " "))
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text("Back to Player")
        }
    }
}
