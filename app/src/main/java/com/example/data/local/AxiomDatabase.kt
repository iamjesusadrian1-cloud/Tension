package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        ImportedTrackEntity::class,
        UserPreferencesEntity::class,
        TrackStatsEntity::class,
        FavoriteTrackEntity::class,
        EqualizerSettingsEntity::class,
        TrackLyricsEntity::class,
        TrackOverrideEntity::class,
        KnownTrackUriEntity::class,
        ArtistMediaEntity::class,
        CachedMediaTrackEntity::class,
        TransitionConfigEntity::class,
        TrackAnalysisEntity::class,
    ],
    version = 22,
    exportSchema = false,
)
abstract class AxiomDatabase : RoomDatabase() {
    abstract fun playlistDao(): PlaylistDao
    abstract fun importedTrackDao(): ImportedTrackDao
    abstract fun userPreferencesDao(): UserPreferencesDao
    abstract fun trackStatsDao(): TrackStatsDao
    abstract fun favoriteTrackDao(): FavoriteTrackDao
    abstract fun equalizerDao(): EqualizerDao
    abstract fun trackLyricsDao(): TrackLyricsDao
    abstract fun trackOverrideDao(): TrackOverrideDao
    abstract fun knownTrackUriDao(): KnownTrackUriDao
    abstract fun artistMediaDao(): ArtistMediaDao
    abstract fun cachedMediaTrackDao(): CachedMediaTrackDao
    abstract fun transitionConfigDao(): TransitionConfigDao
    abstract fun trackAnalysisDao(): TrackAnalysisDao

    companion object {
        @Volatile
        private var instance: AxiomDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE user_preferences ADD COLUMN sortOrder TEXT NOT NULL DEFAULT 'ALPHABETICAL_AZ'",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_stats` (
                        `contentUri` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `playCount` INTEGER NOT NULL,
                        `listenedMs` INTEGER NOT NULL,
                        PRIMARY KEY(`contentUri`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE user_preferences ADD COLUMN demoModeEnabled INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `favorite_tracks` (
                        `contentUri` TEXT NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`contentUri`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `equalizer_settings` (
                        `id` INTEGER NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `presetName` TEXT NOT NULL,
                        `bandGainsCsv` TEXT NOT NULL,
                        `bassBoost` REAL NOT NULL,
                        `virtualizer` REAL NOT NULL,
                        `preAmpDb` REAL NOT NULL,
                        `limiterEnabled` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_lyrics` (
                        `contentUri` TEXT NOT NULL,
                        `rawLyrics` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`contentUri`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE equalizer_settings ADD COLUMN slowedReverbEnabled INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE equalizer_settings ADD COLUMN slowedSpeed REAL NOT NULL DEFAULT 0.84",
                )
                db.execSQL(
                    "ALTER TABLE equalizer_settings ADD COLUMN reverbLevel REAL NOT NULL DEFAULT 0.75",
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN savedCustomAccentArgb INTEGER DEFAULT -5745161")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN crossfadeSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN gaplessEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN volumeNormalization INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN skipSilenceEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN fadeOnPauseEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN notifyNewSongs INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN notifyPlaybackStatus INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN notifySleepTimer INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN notifyBackupReminder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN driveBackupCompression INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN driveConnectedEmail TEXT")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN lastDriveBackupMs INTEGER")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN lastDriveBackupCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN lastDriveBackupBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN lastDriveSavedBytes INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_overrides` (
                        `contentUri` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `albumArtUri` TEXT,
                        `customTitle` TEXT,
                        `customArtist` TEXT,
                        `isHidden` INTEGER NOT NULL,
                        `deletedAtMs` INTEGER,
                        `permanentlyDeleted` INTEGER NOT NULL,
                        PRIMARY KEY(`contentUri`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `known_track_uris` (
                        `contentUri` TEXT NOT NULL,
                        `firstSeenAt` INTEGER NOT NULL,
                        PRIMARY KEY(`contentUri`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE track_stats ADD COLUMN lastPlayedAtMs INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `artist_media` (
                        `artistKey` TEXT NOT NULL,
                        `artistName` TEXT NOT NULL,
                        `avatarBytes` BLOB,
                        `bannerBytes` BLOB,
                        `isCustomBanner` INTEGER NOT NULL DEFAULT 0,
                        `lastAttemptAtMs` INTEGER NOT NULL DEFAULT 0,
                        `updatedAtMs` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`artistKey`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE artist_media SET bannerBytes = NULL, lastAttemptAtMs = 0 WHERE isCustomBanner = 0",
                )
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE artist_media ADD COLUMN bannerSourceUrl TEXT")
                db.execSQL("ALTER TABLE artist_media ADD COLUMN bannerDeletedByUser INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE artist_media ADD COLUMN excludedBannerUrlsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE artist_media ADD COLUMN excludedBannerHashesCsv TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE artist_media ADD COLUMN bannerSearchHint TEXT")
            }
        }

        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_media_tracks` (
                        `contentUri` TEXT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `albumArtUri` TEXT,
                        `dateAddedMs` INTEGER NOT NULL,
                        `sortOrderIndex` INTEGER NOT NULL,
                        PRIMARY KEY(`contentUri`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN savedCustomSecondaryArgb INTEGER NOT NULL DEFAULT -65409")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN savedCustomTertiaryArgb INTEGER NOT NULL DEFAULT -16718337")
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN customGradientColorCount INTEGER NOT NULL DEFAULT 3")
            }
        }

        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE user_preferences SET customAccentArgb = -16777216, savedCustomAccentArgb = -16777216, customGradientColorCount = 1 WHERE id = 1",
                )
            }
        }

        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE artist_media SET bannerBytes = NULL, bannerSourceUrl = NULL, lastAttemptAtMs = 0 WHERE isCustomBanner = 0",
                )
            }
        }

        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE artist_media SET bannerBytes = NULL, bannerSourceUrl = NULL, lastAttemptAtMs = 0 WHERE isCustomBanner = 0",
                )
            }
        }

        private val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE artist_media SET bannerBytes = NULL, bannerSourceUrl = NULL, lastAttemptAtMs = 0 WHERE isCustomBanner = 0",
                )
            }
        }

        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `transition_configs` (
                        `trackAId` TEXT NOT NULL,
                        `trackBId` TEXT NOT NULL,
                        `bars` INTEGER NOT NULL DEFAULT 4,
                        `offsetMs` INTEGER NOT NULL DEFAULT 0,
                        `volumeMode` TEXT NOT NULL DEFAULT 'FADE_IN_OUT',
                        `eqMode` TEXT NOT NULL DEFAULT 'END_BASS_SWAP',
                        `effectMode` TEXT NOT NULL DEFAULT 'NONE',
                        `preset` TEXT NOT NULL DEFAULT 'AUTO',
                        `updatedAtMs` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`trackAId`, `trackBId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_analysis` (
                        `trackId` TEXT NOT NULL,
                        `bpm` REAL NOT NULL DEFAULT 120.0,
                        `waveformPeaksJson` TEXT NOT NULL DEFAULT '[]',
                        `cueInMs` INTEGER NOT NULL DEFAULT 0,
                        `cueOutMs` INTEGER NOT NULL DEFAULT 0,
                        `analyzedAtMs` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`trackId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN isMixed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE transition_configs ADD COLUMN mixOutStartMs INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE transition_configs ADD COLUMN mixInStartMs INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE transition_configs ADD COLUMN filterMode TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE transition_configs ADD COLUMN loopBeats INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE track_analysis ADD COLUMN camelotKey TEXT NOT NULL DEFAULT '8A'")
                db.execSQL("ALTER TABLE track_analysis ADD COLUMN keyConfidence REAL NOT NULL DEFAULT 0.5")
                db.execSQL("ALTER TABLE track_analysis ADD COLUMN bassPeaksJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE track_analysis ADD COLUMN midPeaksJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE track_analysis ADD COLUMN highPeaksJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE track_analysis ADD COLUMN vocalPeaksJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE track_analysis ADD COLUMN phraseOffsetsMsJson TEXT NOT NULL DEFAULT '[]'")
            }
        }

        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE track_overrides ADD COLUMN customAlbumArtUri TEXT")
            }
        }

        private val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_preferences ADD COLUMN fadeOnPauseDurationMs INTEGER NOT NULL DEFAULT 80")
            }
        }

        fun getInstance(context: Context): AxiomDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AxiomDatabase::class.java,
                    "axiom_player.db",
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17,
                        MIGRATION_17_18,
                        MIGRATION_18_19,
                        MIGRATION_19_20,
                        MIGRATION_20_21,
                        MIGRATION_21_22,
                    )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
