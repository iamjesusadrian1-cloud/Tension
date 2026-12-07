package com.example.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.AudioSettingsState
import com.example.model.AudioTrack
import com.example.model.DriveBackupState
import com.example.model.NotificationSettingsState
import com.example.model.SleepTimerState
import com.example.model.TrashTrackItem
import com.example.ui.theme.AxiomThemePalette
import kotlinx.coroutines.launch

private enum class SettingsSubPage {
    HUB,
    THEMES,
    AUDIO,
    HIDDEN,
    TRASH,
    NOTIFICATIONS,
    SLEEP_TIMER,
    DRIVE_BACKUP,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    activePalette: AxiomThemePalette,
    customAccent: Color?,
    savedCustomAccent: Color,
    demoModeEnabled: Boolean,
    audioSettings: AudioSettingsState,
    notificationSettings: NotificationSettingsState,
    sleepTimer: SleepTimerState,
    driveBackup: DriveBackupState,
    hiddenTracks: List<AudioTrack>,
    trashTracks: List<TrashTrackItem>,
    snackbarHostState: SnackbarHostState,
    onSelectPalette: (AxiomThemePalette) -> Unit,
    onSelectCustomTheme: () -> Unit,
    onCustomAccentChange: (Color) -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onGaplessChange: (Boolean) -> Unit,
    onVolumeNormalizationChange: (Boolean) -> Unit,
    onSkipSilenceChange: (Boolean) -> Unit,
    onFadeOnPauseChange: (Boolean) -> Unit,
    onOpenEqualizer: () -> Unit,
    onUnhideTrack: (String) -> Unit,
    onUnhideAllTracks: () -> Unit,
    onRestoreTrashTrack: (String) -> Unit,
    onDeleteTrashForever: (String) -> Unit,
    onEmptyTrash: () -> Unit,
    onNotifyNewSongsChange: (Boolean) -> Unit,
    onNotifyPlaybackChange: (Boolean) -> Unit,
    onNotifySleepTimerChange: (Boolean) -> Unit,
    onNotifyBackupReminderChange: (Boolean) -> Unit,
    onStartSleepTimer: (Int, Boolean, Boolean) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onDriveCompressionChange: (Boolean) -> Unit,
    onDriveAuthorized: (String) -> Unit,
    onDriveDisconnect: () -> Unit,
    onDriveBackupNow: (String, (String) -> Unit) -> Unit,
    onDriveRestoreNow: (String, (String) -> Unit) -> Unit,
    onToggleDemoMode: (Boolean) -> Unit,
    onOpenDemoPlayer: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activePage by remember { mutableStateOf(SettingsSubPage.HUB) }
    val scope = rememberCoroutineScope()

    val navigateBack: () -> Unit = {
        if (activePage == SettingsSubPage.HUB) {
            onBack()
        } else {
            activePage = SettingsSubPage.HUB
        }
    }

    BackHandler(onBack = navigateBack)

    val pageTitle = when (activePage) {
        SettingsSubPage.HUB -> stringResource(R.string.settings_title)
        SettingsSubPage.THEMES -> stringResource(R.string.settings_item_themes)
        SettingsSubPage.AUDIO -> stringResource(R.string.settings_item_audio)
        SettingsSubPage.HIDDEN -> stringResource(R.string.settings_item_hidden)
        SettingsSubPage.TRASH -> stringResource(R.string.settings_item_trash)
        SettingsSubPage.NOTIFICATIONS -> stringResource(R.string.settings_item_notifications)
        SettingsSubPage.SLEEP_TIMER -> stringResource(R.string.settings_item_sleep_timer)
        SettingsSubPage.DRIVE_BACKUP -> stringResource(R.string.settings_item_drive)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Top bar inspired by clean dark settings layout
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    IconButton(
                        onClick = navigateBack,
                        modifier = Modifier
                            .size(46.dp)
                            .testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                Text(
                    text = pageTitle,
                    style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp),
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                AnimatedContent(
                    targetState = activePage,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "settings_subpage",
                ) { page ->
                    when (page) {
                        SettingsSubPage.HUB -> {
                            SettingsHubList(
                                activePalette = activePalette,
                                customAccent = customAccent,
                                audioSettings = audioSettings,
                                hiddenCount = hiddenTracks.size,
                                trashCount = trashTracks.size,
                                sleepTimer = sleepTimer,
                                driveBackup = driveBackup,
                                demoModeEnabled = demoModeEnabled,
                                onOpenPage = { activePage = it },
                                onToggleDemoMode = onToggleDemoMode,
                                onOpenDemoPlayer = onOpenDemoPlayer,
                            )
                        }

                        SettingsSubPage.THEMES -> {
                            ThemeSettingsSubScreen(
                                activePalette = activePalette,
                                customAccent = customAccent,
                                savedCustomAccent = savedCustomAccent,
                                onSelectPalette = onSelectPalette,
                                onSelectCustomTheme = onSelectCustomTheme,
                                onCustomAccentChange = onCustomAccentChange,
                            )
                        }

                        SettingsSubPage.AUDIO -> {
                            AudioSettingsSubScreen(
                                audioSettings = audioSettings,
                                onCrossfadeChange = onCrossfadeChange,
                                onGaplessChange = onGaplessChange,
                                onVolumeNormalizationChange = onVolumeNormalizationChange,
                                onSkipSilenceChange = onSkipSilenceChange,
                                onFadeOnPauseChange = onFadeOnPauseChange,
                                onOpenEqualizer = onOpenEqualizer,
                            )
                        }

                        SettingsSubPage.HIDDEN -> {
                            HiddenFilesSubScreen(
                                hiddenTracks = hiddenTracks,
                                onUnhideTrack = onUnhideTrack,
                                onUnhideAll = onUnhideAllTracks,
                            )
                        }

                        SettingsSubPage.TRASH -> {
                            TrashFilesSubScreen(
                                trashTracks = trashTracks,
                                onRestoreTrack = onRestoreTrashTrack,
                                onDeleteForever = onDeleteTrashForever,
                                onEmptyTrash = onEmptyTrash,
                            )
                        }

                        SettingsSubPage.NOTIFICATIONS -> {
                            NotificationSettingsSubScreen(
                                settings = notificationSettings,
                                onNotifyNewSongsChange = onNotifyNewSongsChange,
                                onNotifyPlaybackChange = onNotifyPlaybackChange,
                                onNotifySleepTimerChange = onNotifySleepTimerChange,
                                onNotifyBackupReminderChange = onNotifyBackupReminderChange,
                            )
                        }

                        SettingsSubPage.SLEEP_TIMER -> {
                            SleepTimerSubScreen(
                                sleepTimer = sleepTimer,
                                onStartTimer = onStartSleepTimer,
                                onCancelTimer = onCancelSleepTimer,
                            )
                        }

                        SettingsSubPage.DRIVE_BACKUP -> {
                            DriveBackupSubScreen(
                                state = driveBackup,
                                onCompressionChange = onDriveCompressionChange,
                                onAuthorized = onDriveAuthorized,
                                onDisconnect = onDriveDisconnect,
                                onStartBackup = { token ->
                                    onDriveBackupNow(token) { msg ->
                                        scope.launch {
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    }
                                },
                                onStartRestore = { token ->
                                    onDriveRestoreNow(token) { msg ->
                                        scope.launch {
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    }
                                },
                                onShowMessage = { msg ->
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsHubList(
    activePalette: AxiomThemePalette,
    customAccent: Color?,
    audioSettings: AudioSettingsState,
    hiddenCount: Int,
    trashCount: Int,
    sleepTimer: SleepTimerState,
    driveBackup: DriveBackupState,
    demoModeEnabled: Boolean,
    onOpenPage: (SettingsSubPage) -> Unit,
    onToggleDemoMode: (Boolean) -> Unit,
    onOpenDemoPlayer: () -> Unit,
) {
    val themeSummary = if (customAccent != null) {
        stringResource(R.string.settings_custom_theme_name)
    } else {
        activePalette.displayName
    }
    val audioSummary = if (audioSettings.crossfadeSeconds > 0) {
        "Crossfade ${audioSettings.crossfadeSeconds}s"
    } else {
        null
    }
    val hiddenSummary = if (hiddenCount == 1) {
        stringResource(R.string.settings_single_file_count)
    } else {
        stringResource(R.string.settings_files_count, hiddenCount)
    }
    val trashSummary = if (trashCount == 1) {
        stringResource(R.string.settings_single_file_count)
    } else {
        stringResource(R.string.settings_files_count, trashCount)
    }
    val sleepSummary = if (sleepTimer.isActive) {
        formatCountdown(sleepTimer.remainingMs)
    } else {
        stringResource(R.string.settings_sleep_off)
    }

    LazyColumn(
        modifier = Modifier
            .widthIn(max = 700.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Group 1: 1. Temas & 2. Configuración de audio
        item {
            SettingsCardGroup {
                SettingsHubRow(
                    icon = Icons.Rounded.Checkroom,
                    title = stringResource(R.string.settings_item_themes),
                    trailingValue = themeSummary,
                    testTag = "settings_btn_themes",
                    onClick = { onOpenPage(SettingsSubPage.THEMES) },
                )
                SettingsHubRow(
                    icon = Icons.Rounded.Headphones,
                    title = stringResource(R.string.settings_item_audio),
                    trailingValue = audioSummary,
                    testTag = "settings_btn_audio",
                    onClick = { onOpenPage(SettingsSubPage.AUDIO) },
                )
            }
        }

        // Group 2: 3. Archivos ocultos & 4. Archivos eliminados (Papelera 15 días)
        item {
            SettingsCardGroup {
                SettingsHubRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = stringResource(R.string.settings_item_hidden),
                    trailingValue = hiddenSummary,
                    testTag = "settings_btn_hidden",
                    onClick = { onOpenPage(SettingsSubPage.HIDDEN) },
                )
                SettingsHubRow(
                    icon = Icons.Rounded.DeleteOutline,
                    title = stringResource(R.string.settings_item_trash),
                    trailingValue = trashSummary,
                    testTag = "settings_btn_trash",
                    onClick = { onOpenPage(SettingsSubPage.TRASH) },
                )
            }
        }

        // Group 3: 5. Notificaciones & 6. Temporizador para dormir
        item {
            SettingsCardGroup {
                SettingsHubRow(
                    icon = Icons.Rounded.NotificationsNone,
                    title = stringResource(R.string.settings_item_notifications),
                    testTag = "settings_btn_notifications",
                    onClick = { onOpenPage(SettingsSubPage.NOTIFICATIONS) },
                )
                SettingsHubRow(
                    icon = Icons.Rounded.Alarm,
                    title = stringResource(R.string.settings_item_sleep_timer),
                    trailingValue = sleepSummary,
                    testTag = "settings_btn_sleep",
                    onClick = { onOpenPage(SettingsSubPage.SLEEP_TIMER) },
                )
            }
        }

        // Group 4: 7. Respaldar y cargar canciones (Google Drive)
        item {
            SettingsCardGroup {
                SettingsHubRow(
                    icon = Icons.Rounded.CloudUpload,
                    title = stringResource(R.string.settings_item_drive),
                    subtitle = driveBackup.connectedEmail ?: stringResource(R.string.settings_item_drive_sub),
                    testTag = "settings_btn_drive",
                    onClick = { onOpenPage(SettingsSubPage.DRIVE_BACKUP) },
                )
            }
        }

        // Temporary Demo Mode card (kept at bottom as requested until removed later)
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_demo_card"),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (demoModeEnabled) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    },
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Science,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_demo_section),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.settings_demo_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Switch(
                            checked = demoModeEnabled,
                            onCheckedChange = onToggleDemoMode,
                            modifier = Modifier.testTag("demo_mode_switch"),
                        )
                    }

                    if (demoModeEnabled) {
                        OutlinedButton(
                            onClick = onOpenDemoPlayer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("open_demo_player_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(stringResource(R.string.settings_demo_open_player))
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun SettingsCardGroup(
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsHubRow(
    icon: ImageVector,
    title: String,
    testTag: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    trailingValue: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 58.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailingValue.isNullOrBlank()) {
            Text(
                text = trailingValue,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
    }
}
