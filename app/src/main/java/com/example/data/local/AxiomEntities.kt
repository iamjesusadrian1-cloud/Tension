package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.model.SongSortOrder
import com.example.ui.theme.AxiomThemePalette

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playlist_tracks",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["playlistId"])],
)
data class PlaylistTrackEntity(
    @PrimaryKey(autoGenerate = true) val entryId: Long = 0,
    val playlistId: Long,
    val trackUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumArtUri: String?,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "imported_tracks")
data class ImportedTrackEntity(
    @PrimaryKey val contentUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumArtUri: String?,
    val importedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "user_preferences")
data class UserPreferencesEntity(
    @PrimaryKey val id: Int = 1,
    val paletteName: String = AxiomThemePalette.NEON_VICE.name,
    val customAccentArgb: Long? = null,
    val playbackSpeed: Float = 1.0f,
    val pitchSemitones: Float = 0.0f,
    val sortOrder: String = SongSortOrder.ALPHABETICAL_AZ.name,
)

@Entity(tableName = "track_stats")
data class TrackStatsEntity(
    @PrimaryKey val contentUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val playCount: Int = 0,
    val listenedMs: Long = 0L,
)
