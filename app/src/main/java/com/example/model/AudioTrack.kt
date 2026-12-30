package com.example.model

import androidx.compose.runtime.Immutable
import java.util.Locale

enum class SongSortOrder {
    ALPHABETICAL_AZ,
    MOST_PLAYED,
}

@Immutable
data class AudioTrack(
    val id: String,
    val contentUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumArtUri: String? = null,
    val dateAddedMs: Long = 0L,
)

@Immutable
data class LibraryStats(
    val totalSongs: Int = 0,
    val totalMinutesPlayed: Long = 0L,
    val favoriteArtist: String? = null,
    val favoriteArtistMinutes: Long = 0L,
    val favoriteArtistPlays: Int = 0,
    val topAlbum: String? = null,
    val topAlbumArtUri: String? = null,
)

fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = durationMs / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
}
