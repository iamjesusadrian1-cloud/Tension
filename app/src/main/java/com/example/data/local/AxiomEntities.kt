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
    val isMixed: Boolean = false,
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
    val customAccentArgb: Long? = 0xFF000000L,
    val savedCustomAccentArgb: Long? = 0xFF000000L,
    val savedCustomSecondaryArgb: Long = 0xFFFF007FL,
    val savedCustomTertiaryArgb: Long = 0xFF00E5FFL,
    val customGradientColorCount: Int = 1,
    val playbackSpeed: Float = 1.0f,
    val pitchSemitones: Float = 0.0f,
    val sortOrder: String = SongSortOrder.ALPHABETICAL_AZ.name,
    val demoModeEnabled: Boolean = false,
    val crossfadeSeconds: Int = 0,
    val gaplessEnabled: Boolean = true,
    val volumeNormalization: Boolean = false,
    val skipSilenceEnabled: Boolean = false,
    val fadeOnPauseEnabled: Boolean = true,
    val fadeOnPauseDurationMs: Int = 80,
    val notifyNewSongs: Boolean = true,
    val notifyPlaybackStatus: Boolean = true,
    val notifySleepTimer: Boolean = true,
    val notifyBackupReminder: Boolean = false,
    val driveBackupCompression: Boolean = true,
    val driveConnectedEmail: String? = null,
    val lastDriveBackupMs: Long? = null,
    val lastDriveBackupCount: Int = 0,
    val lastDriveBackupBytes: Long = 0L,
    val lastDriveSavedBytes: Long = 0L,
)

@Entity(tableName = "track_stats")
data class TrackStatsEntity(
    @PrimaryKey val contentUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val playCount: Int = 0,
    val listenedMs: Long = 0L,
    val lastPlayedAtMs: Long = 0L,
)

@Entity(tableName = "favorite_tracks")
data class FavoriteTrackEntity(
    @PrimaryKey val contentUri: String,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "equalizer_settings")
data class EqualizerSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val enabled: Boolean = false,
    val presetName: String = "FLAT",
    val bandGainsCsv: String = "0,0,0,0,0,0,0,0,0,0",
    val bassBoost: Float = 0f,
    val virtualizer: Float = 0f,
    val preAmpDb: Float = 0f,
    val limiterEnabled: Boolean = true,
    val slowedReverbEnabled: Boolean = false,
    val slowedSpeed: Float = 0.84f,
    val reverbLevel: Float = 0.75f,
)

@Entity(tableName = "track_lyrics")
data class TrackLyricsEntity(
    @PrimaryKey val contentUri: String,
    val rawLyrics: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "track_overrides")
data class TrackOverrideEntity(
    @PrimaryKey val contentUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumArtUri: String?,
    val customTitle: String? = null,
    val customArtist: String? = null,
    val customAlbumArtUri: String? = null,
    val isHidden: Boolean = false,
    val deletedAtMs: Long? = null,
    val permanentlyDeleted: Boolean = false,
)

@Entity(tableName = "known_track_uris")
data class KnownTrackUriEntity(
    @PrimaryKey val contentUri: String,
    val firstSeenAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "artist_media")
data class ArtistMediaEntity(
    @PrimaryKey val artistKey: String,
    val artistName: String,
    @androidx.room.ColumnInfo(typeAffinity = androidx.room.ColumnInfo.BLOB)
    val avatarBytes: ByteArray? = null,
    @androidx.room.ColumnInfo(typeAffinity = androidx.room.ColumnInfo.BLOB)
    val bannerBytes: ByteArray? = null,
    val isCustomBanner: Boolean = false,
    val bannerSourceUrl: String? = null,
    val bannerDeletedByUser: Boolean = false,
    val bannerSearchHint: String? = null,
    val excludedBannerUrlsCsv: String = "",
    val excludedBannerHashesCsv: String = "",
    val lastAttemptAtMs: Long = 0L,
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ArtistMediaEntity) return false
        if (artistKey != other.artistKey) return false
        if (artistName != other.artistName) return false
        if (!avatarBytes.contentEquals(other.avatarBytes)) return false
        if (!bannerBytes.contentEquals(other.bannerBytes)) return false
        if (isCustomBanner != other.isCustomBanner) return false
        if (bannerSourceUrl != other.bannerSourceUrl) return false
        if (bannerDeletedByUser != other.bannerDeletedByUser) return false
        if (bannerSearchHint != other.bannerSearchHint) return false
        if (excludedBannerUrlsCsv != other.excludedBannerUrlsCsv) return false
        if (excludedBannerHashesCsv != other.excludedBannerHashesCsv) return false
        if (lastAttemptAtMs != other.lastAttemptAtMs) return false
        if (updatedAtMs != other.updatedAtMs) return false
        return true
    }

    override fun hashCode(): Int {
        var result = artistKey.hashCode()
        result = 31 * result + artistName.hashCode()
        result = 31 * result + (avatarBytes?.contentHashCode() ?: 0)
        result = 31 * result + (bannerBytes?.contentHashCode() ?: 0)
        result = 31 * result + isCustomBanner.hashCode()
        result = 31 * result + (bannerSourceUrl?.hashCode() ?: 0)
        result = 31 * result + bannerDeletedByUser.hashCode()
        result = 31 * result + (bannerSearchHint?.hashCode() ?: 0)
        result = 31 * result + excludedBannerUrlsCsv.hashCode()
        result = 31 * result + excludedBannerHashesCsv.hashCode()
        result = 31 * result + lastAttemptAtMs.hashCode()
        result = 31 * result + updatedAtMs.hashCode()
        return result
    }
}

@Entity(tableName = "cached_media_tracks")
data class CachedMediaTrackEntity(
    @PrimaryKey val contentUri: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumArtUri: String?,
    val dateAddedMs: Long,
    val sortOrderIndex: Int,
)

@Entity(
    tableName = "transition_configs",
    primaryKeys = ["trackAId", "trackBId"],
)
data class TransitionConfigEntity(
    val trackAId: String,
    val trackBId: String,
    val bars: Int = 4,
    val offsetMs: Long = 0L,
    val mixOutStartMs: Long = -1L,
    val mixInStartMs: Long = -1L,
    val volumeMode: String = "FADE_IN_OUT",
    val eqMode: String = "END_BASS_SWAP",
    val filterMode: String = "NONE",
    val effectMode: String = "NONE",
    val loopBeats: Int = 0,
    val preset: String = "AUTO",
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "track_analysis")
data class TrackAnalysisEntity(
    @PrimaryKey val trackId: String,
    val bpm: Float = 120f,
    val camelotKey: String = "8A",
    val keyConfidence: Float = 0.5f,
    val waveformPeaksJson: String = "[]",
    val bassPeaksJson: String = "[]",
    val midPeaksJson: String = "[]",
    val highPeaksJson: String = "[]",
    val vocalPeaksJson: String = "[]",
    val phraseOffsetsMsJson: String = "[]",
    val cueInMs: Long = 0L,
    val cueOutMs: Long = 0L,
    val analyzedAtMs: Long = System.currentTimeMillis(),
)

