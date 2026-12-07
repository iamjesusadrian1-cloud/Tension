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
    ],
    version = 2,
    exportSchema = false,
)
abstract class AxiomDatabase : RoomDatabase() {
    abstract fun playlistDao(): PlaylistDao
    abstract fun importedTrackDao(): ImportedTrackDao
    abstract fun userPreferencesDao(): UserPreferencesDao
    abstract fun trackStatsDao(): TrackStatsDao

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

        fun getInstance(context: Context): AxiomDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AxiomDatabase::class.java,
                    "axiom_player.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
