package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        ImportedTrackEntity::class,
        UserPreferencesEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AxiomDatabase : RoomDatabase() {
    abstract fun playlistDao(): PlaylistDao
    abstract fun importedTrackDao(): ImportedTrackDao
    abstract fun userPreferencesDao(): UserPreferencesDao

    companion object {
        @Volatile
        private var instance: AxiomDatabase? = null

        fun getInstance(context: Context): AxiomDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AxiomDatabase::class.java,
                    "axiom_player.db",
                ).build().also { instance = it }
            }
        }
    }
}
