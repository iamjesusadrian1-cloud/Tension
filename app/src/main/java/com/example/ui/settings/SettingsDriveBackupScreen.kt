package com.example.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DriveBackupState
import com.example.ui.components.formatBytes
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PendingDriveAction {
    CONNECT_ONLY,
    BACKUP,
    RESTORE,
}

@Composable
fun DriveBackupSubScreen(
    state: DriveBackupState,
    onCompressionChange: (Boolean) -> Unit,
    onAuthorized: (String) -> Unit,
    onDisconnect: () -> Unit,
    onStartBackup: (String) -> Unit,
    onStartRestore: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var cachedAccessToken by remember { mutableStateOf<String?>(null) }
    var pendingAction by remember { mutableStateOf(PendingDriveAction.CONNECT_ONLY) }

    val authLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && activity != null) {
            runCatching {
                val authResult = Identity.getAuthorizationClient(activity)
                    .getAuthorizationResultFromIntent(result.data)
                val token = authResult.accessToken
                if (!token.isNullOrBlank()) {
                    cachedAccessToken = token
                    when (pendingAction) {
                        PendingDriveAction.CONNECT_ONLY -> onAuthorized(token)
                        PendingDriveAction.BACKUP -> onStartBackup(token)
                        PendingDriveAction.RESTORE -> onStartRestore(token)
                    }
                } else {
                    onShowMessage(context.getString(R.string.drive_auth_error))
                }
            }.onFailure {
                onShowMessage(context.getString(R.string.drive_auth_error))
            }
        }
    }

    fun requestDriveAuthorization(action: PendingDriveAction) {
        val currentToken = cachedAccessToken
        if (!currentToken.isNullOrBlank() && action != PendingDriveAction.CONNECT_ONLY) {
            when (action) {
                PendingDriveAction.BACKUP -> onStartBackup(currentToken)
                PendingDriveAction.RESTORE -> onStartRestore(currentToken)
                PendingDriveAction.CONNECT_ONLY -> Unit
            }
            return
        }
        val act = activity
        if (act == null) {
            onShowMessage(context.getString(R.string.drive_auth_error))
            return
        }
        pendingAction = action
        val authRequest = AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(
                    Scope("https://www.googleapis.com/auth/drive.file"),
                    Scope("https://www.googleapis.com/auth/userinfo.email"),
                ),
            )
            .build()

        Identity.getAuthorizationClient(act)
            .authorize(authRequest)
            .addOnSuccessListener { authResult ->
                if (authResult.hasResolution()) {
                    val intentSender = authResult.pendingIntent?.intentSender
                    if (intentSender != null) {
                        authLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                    } else {
                        onShowMessage(context.getString(R.string.drive_auth_error))
                    }
                } else {
                    val token = authResult.accessToken
                    if (!token.isNullOrBlank()) {
                        cachedAccessToken = token
                        when (action) {
                            PendingDriveAction.CONNECT_ONLY -> onAuthorized(token)
                            PendingDriveAction.BACKUP -> onStartBackup(token)
                            PendingDriveAction.RESTORE -> onStartRestore(token)
                        }
                    } else {
                        onShowMessage(context.getString(R.string.drive_auth_error))
                    }
                }
            }
            .addOnFailureListener {
                onShowMessage(context.getString(R.string.drive_auth_error))
            }
    }

    LazyColumn(
        modifier = modifier
            .widthIn(max = 700.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Account connection card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (state.isConnected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            modifier = Modifier.size(46.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                androidx.compose.material3.Icon(
                                    imageVector = Icons.Rounded.CloudDone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.drive_connect_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = state.connectedEmail ?: stringResource(R.string.drive_not_connected),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.isConnected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        if (state.isConnected) {
                            TextButton(
                                onClick = {
                                    cachedAccessToken = null
                                    onDisconnect()
                                },
                                enabled = !state.isBusy,
                            ) {
                                Text(stringResource(R.string.drive_disconnect_button))
                            }
                        }
                    }

                    if (!state.isConnected) {
                        Button(
                            onClick = { requestDriveAuthorization(PendingDriveAction.CONNECT_ONLY) },
                            enabled = !state.isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("drive_connect_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(stringResource(R.string.drive_connect_button))
                        }
                    }
                }
            }
        }

        // Low-storage compression toggle
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    SettingsSwitchItem(
                        icon = Icons.Rounded.Compress,
                        title = stringResource(R.string.drive_compact_title),
                        subtitle = stringResource(R.string.drive_compact_desc),
                        checked = state.compressionEnabled,
                        onCheckedChange = onCompressionChange,
                        testTag = "drive_compact_switch",
                    )
                }
            }
        }

        // Backup & Restore buttons + progress
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.isBusy) {
                        Text(
                            text = state.statusMessage ?: stringResource(R.string.drive_status_preparing),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        if (state.progressTotal > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (state.progressCurrent.toFloat() / state.progressTotal.toFloat()).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    } else if (!state.statusMessage.isNullOrBlank()) {
                        Text(
                            text = state.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Button(
                        onClick = { requestDriveAuthorization(PendingDriveAction.BACKUP) },
                        enabled = !state.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("drive_backup_now_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.drive_action_backup))
                    }

                    OutlinedButton(
                        onClick = { requestDriveAuthorization(PendingDriveAction.RESTORE) },
                        enabled = !state.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("drive_restore_now_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.drive_action_restore))
                    }
                }
            }
        }

        // Last Backup Stats
        if (state.lastBackupMs != null) {
            item {
                val dateText = remember(state.lastBackupMs) {
                    SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
                        .format(Date(state.lastBackupMs))
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.drive_stats_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.drive_stats_songs, state.backedUpSongCount),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(R.string.drive_stats_used, formatBytes(state.backupBytesUsed)),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(R.string.drive_stats_saved, formatBytes(state.backupBytesSaved)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.drive_stats_last, dateText),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? {
    return when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
