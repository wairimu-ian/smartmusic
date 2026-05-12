package com.example.smartmusic

data class Song(
    val title: String,
    val localRes: String,
    val lowUrl: String,
    val mediumUrl: String,
    val highUrl: String
) {
    // Helper to get URL based on quality
    fun getUrl(quality: AudioQuality): String {
        return when (quality) {
            AudioQuality.LOW -> lowUrl
            AudioQuality.MEDIUM -> mediumUrl
            AudioQuality.HIGH -> highUrl
        }
    }
}
