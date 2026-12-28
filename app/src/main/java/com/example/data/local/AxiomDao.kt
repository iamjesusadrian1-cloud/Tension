package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val trackCount: Int,
    val isMixed: Boolean = false,
)

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id, p.name, p.createdAt, COUNT(pt.entryId) AS trackCount, p.isMixed
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON p.id = pt.playlistId
        GROUP BY p.id
        ORDER BY p.createdAt DESC
        """,
    )
    fun observePlaylists(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY addedAt ASC")
    fun observeTracksForPlaylist(playlistId: Long): Flow<List<PlaylistTrackEntity>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY addedAt ASC")
    suspend fun getTracksForPlaylist(playlistId: Long): List<PlaylistTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET isMixed = :isMixed WHERE id = :playlistId")
    suspend fun updatePlaylistMixed(playlistId: Long, isMixed: Boolean)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTrack(track: PlaylistTrackEntity)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTracks(tracks: List<PlaylistTrackEntity>)

    @Transaction
    suspend fun replacePlaylistOrder(playlistId: Long, orderedTracks: List<PlaylistTrackEntity>) {
        clearPlaylistTracks(playlistId)
        val baseTime = System.currentTimeMillis()
        val stamped = orderedTracks.mapIndexed { idx, entry ->
            entry.copy(entryId = 0L, addedAt = baseTime + idx)
        }
        if (stamped.isNotEmpty()) {
            insertPlaylistTracks(stamped)
        }
    }

    @Query("DELETE FROM playlist_tracks WHERE entryId = :entryId")
    suspend fun deletePlaylistTrack(entryId: Long)
}

@Dao
interface ImportedTrackDao {
    @Query("SELECT * FROM imported_tracks ORDER BY importedAt DESC")
    fun observeImportedTracks(): Flow<List<ImportedTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<ImportedTrackEntity>)

    @Query("DELETE FROM imported_tracks WHERE contentUri = :contentUri")
    suspend fun deleteTrack(contentUri: String)
}

@Dao
interface UserPreferencesDao {
    @Query("SELECT * FROM user_preferences WHERE id = 1 LIMIT 1")
    fun observePreferences(): Flow<UserPreferencesEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreferences(preferences: UserPreferencesEntity)
}

@Dao
interface TrackStatsDao {
    @Query("SELECT * FROM track_stats")
    fun observeAllStats(): Flow<List<TrackStatsEntity>>

    @Query("SELECT * FROM track_stats WHERE contentUri = :contentUri LIMIT 1")
    suspend fun getStat(contentUri: String): TrackStatsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStat(stat: TrackStatsEntity)
}

@Dao
interface FavoriteTrackDao {
    @Query("SELECT contentUri FROM favorite_tracks ORDER BY addedAt DESC")
    fun observeFavoriteUris(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavorite(favorite: FavoriteTrackEntity)

    @Query("DELETE FROM favorite_tracks WHERE contentUri = :contentUri")
    suspend fun deleteFavorite(contentUri: String)
}

@Dao
interface EqualizerDao {
    @Query("SELECT * FROM equalizer_settings WHERE id = 1 LIMIT 1")
    fun observeEqualizerSettings(): Flow<EqualizerSettingsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEqualizerSettings(settings: EqualizerSettingsEntity)
}

@Dao
interface TrackLyricsDao {
    @Query("SELECT * FROM track_lyrics WHERE contentUri = :contentUri LIMIT 1")
    fun observeLyrics(contentUri: String): Flow<TrackLyricsEntity?>

    @Query("SELECT * FROM track_lyrics WHERE contentUri = :contentUri LIMIT 1")
    suspend fun getLyrics(contentUri: String): TrackLyricsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLyrics(lyrics: TrackLyricsEntity)

    @Query("DELETE FROM track_lyrics WHERE contentUri = :contentUri")
    suspend fun deleteLyrics(contentUri: String)

    @Query("SELECT contentUri FROM track_lyrics WHERE length(trim(rawLyrics)) > 0")
    fun observeUrisWithLyrics(): Flow<List<String>>
}

@Dao
interface TrackOverrideDao {
    @Query("SELECT * FROM track_overrides")
    fun observeAllOverrides(): Flow<List<TrackOverrideEntity>>

    @Query("SELECT * FROM track_overrides WHERE contentUri = :contentUri LIMIT 1")
    suspend fun getOverride(contentUri: String): TrackOverrideEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverride(override: TrackOverrideEntity)

    @Query("UPDATE track_overrides SET isHidden = 0 WHERE isHidden = 1 AND deletedAtMs IS NULL")
    suspend fun unhideAll()

    @Query("SELECT * FROM track_overrides WHERE deletedAtMs IS NOT NULL AND deletedAtMs <= :cutoffMs")
    suspend fun getExpiredTrash(cutoffMs: Long): List<TrackOverrideEntity>

    @Query("SELECT * FROM track_overrides WHERE deletedAtMs IS NOT NULL")
    suspend fun getAllTrash(): List<TrackOverrideEntity>

    @Query("UPDATE track_overrides SET permanentlyDeleted = 1, deletedAtMs = NULL, isHidden = 0 WHERE deletedAtMs IS NOT NULL AND deletedAtMs <= :cutoffMs")
    suspend fun markExpiredTrashPurged(cutoffMs: Long)

    @Query("UPDATE track_overrides SET permanentlyDeleted = 1, deletedAtMs = NULL, isHidden = 0 WHERE deletedAtMs IS NOT NULL")
    suspend fun markAllTrashPurged()
}

@Dao
interface KnownTrackUriDao {
    @Query("SELECT contentUri FROM known_track_uris")
    suspend fun getAllKnownUris(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertKnownUris(items: List<KnownTrackUriEntity>)
}

data class ArtistAvatarRecord(
    val artistKey: String,
    val avatarBytes: ByteArray?,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ArtistAvatarRecord) return false
        return artistKey == other.artistKey && avatarBytes.contentEquals(other.avatarBytes)
    }

    override fun hashCode(): Int {
        var result = artistKey.hashCode()
        result = 31 * result + (avatarBytes?.contentHashCode() ?: 0)
        return result
    }
}

@Dao
interface ArtistMediaDao {
    @Query("SELECT * FROM artist_media WHERE artistKey = :artistKey LIMIT 1")
    fun observeArtistMedia(artistKey: String): Flow<ArtistMediaEntity?>

    @Query("SELECT * FROM artist_media WHERE artistKey = :artistKey LIMIT 1")
    suspend fun getArtistMedia(artistKey: String): ArtistMediaEntity?

    @Query("SELECT artistKey, avatarBytes FROM artist_media WHERE avatarBytes IS NOT NULL")
    fun observeAllAvatars(): Flow<List<ArtistAvatarRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArtistMedia(media: ArtistMediaEntity)

    @Query("DELETE FROM artist_media")
    suspend fun clearAllArtistMedia()
}

@Dao
interface CachedMediaTrackDao {
    @Query("SELECT * FROM cached_media_tracks ORDER BY sortOrderIndex ASC")
    suspend fun getAllCachedTracks(): List<CachedMediaTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<CachedMediaTrackEntity>)

    @Query("DELETE FROM cached_media_tracks")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAll(tracks: List<CachedMediaTrackEntity>) {
        clearAll()
        if (tracks.isNotEmpty()) {
            insertTracks(tracks)
        }
    }
}

@Dao
interface TransitionConfigDao {
    @Query("SELECT * FROM transition_configs WHERE trackAId = :trackAId AND trackBId = :trackBId LIMIT 1")
    fun observeConfig(trackAId: String, trackBId: String): Flow<TransitionConfigEntity?>

    @Query("SELECT * FROM transition_configs WHERE trackAId = :trackAId AND trackBId = :trackBId LIMIT 1")
    suspend fun getConfig(trackAId: String, trackBId: String): TransitionConfigEntity?

    @Query("SELECT * FROM transition_configs ORDER BY updatedAtMs DESC")
    fun observeAllConfigs(): Flow<List<TransitionConfigEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: TransitionConfigEntity)

    @Query("DELETE FROM transition_configs WHERE trackAId = :trackAId AND trackBId = :trackBId")
    suspend fun deleteConfig(trackAId: String, trackBId: String)
}

@Dao
interface TrackAnalysisDao {
    @Query("SELECT * FROM track_analysis WHERE trackId = :trackId LIMIT 1")
    fun observeAnalysis(trackId: String): Flow<TrackAnalysisEntity?>

    @Query("SELECT * FROM track_analysis")
    fun observeAllAnalyses(): Flow<List<TrackAnalysisEntity>>

    @Query("SELECT * FROM track_analysis WHERE trackId = :trackId LIMIT 1")
    suspend fun getAnalysis(trackId: String): TrackAnalysisEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnalysis(analysis: TrackAnalysisEntity)
}

