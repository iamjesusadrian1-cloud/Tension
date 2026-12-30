package com.example.model

const val TRASH_RETENTION_DAYS = 15
const val TRASH_RETENTION_MS = TRASH_RETENTION_DAYS * 24L * 60L * 60L * 1000L

enum class LyricsSyncStyle {
    PHRASE,
    WORD,
}

data class TrashTrackItem(
    val track: AudioTrack,
    val deletedAtMs: Long,
    val daysRemaining: Int,
)

const val DEFAULT_FADE_PAUSE_MS = 80
const val MAX_FADE_PAUSE_MS = 800

data class AudioSettingsState(
    val crossfadeSeconds: Int = 0,
    val gaplessEnabled: Boolean = true,
    val volumeNormalization: Boolean = false,
    val skipSilenceEnabled: Boolean = false,
    val fadeOnPauseEnabled: Boolean = true,
    val fadeOnPauseDurationMs: Int = DEFAULT_FADE_PAUSE_MS,
)

data class NotificationSettingsState(
    val notifyNewSongs: Boolean = true,
    val notifyPlaybackStatus: Boolean = true,
    val notifySleepTimer: Boolean = true,
    val notifyBackupReminder: Boolean = false,
)

data class SleepTimerState(
    val isActive: Boolean = false,
    val totalMinutes: Int = 0,
    val remainingMs: Long = 0L,
    val fadeOutBeforeStop: Boolean = true,
    val finishCurrentSong: Boolean = false,
)

data class DriveBackupState(
    val isConnected: Boolean = false,
    val connectedEmail: String? = null,
    val compressionEnabled: Boolean = true,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0,
    val lastBackupMs: Long? = null,
    val backedUpSongCount: Int = 0,
    val backupBytesUsed: Long = 0L,
    val backupBytesSaved: Long = 0L,
)
