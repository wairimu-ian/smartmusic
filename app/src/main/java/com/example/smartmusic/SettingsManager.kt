package com.example.smartmusic

import android.content.Context
import android.content.SharedPreferences

enum class AudioQuality { LOW, MEDIUM, HIGH }
enum class AutoDownloadMode { OFF, WIFI_ONLY, ANY }

class SettingsManager(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("music_settings", Context.MODE_PRIVATE)

    var audioQuality: AudioQuality
        get() = AudioQuality.valueOf(prefs.getString("audio_quality", AudioQuality.MEDIUM.name) ?: AudioQuality.MEDIUM.name)
        set(value) = prefs.edit().putString("audio_quality", value.name).apply()

    var autoDownloadMode: AutoDownloadMode
        get() = AutoDownloadMode.valueOf(prefs.getString("auto_download_mode", AutoDownloadMode.OFF.name) ?: AutoDownloadMode.OFF.name)
        set(value) = prefs.edit().putString("auto_download_mode", value.name).apply()
}
