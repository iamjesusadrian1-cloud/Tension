package com.example.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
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
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.example.R
import com.example.model.DriveBackupState
import com.example.ui.components.formatBytes
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class PendingDriveAction {
    CONNECT_ONLY,
    BACKUP,
    RESTORE,
}

private const val TOKEN_CACHE_TTL_MS = 45 * 60 * 1000L
private const val TAG = "DriveAuth"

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
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember(context, activity) { CredentialManager.create(activity ?: context) }

    var cachedAccessToken by rememberSaveable { mutableStateOf<String?>(null) }
    var cachedTokenTimeMs by rememberSaveable { mutableLongStateOf(0L) }
    var pendingAction by rememberSaveable { mutableStateOf(PendingDriveAction.CONNECT_ONLY) }
    var isAuthorizing by remember { mutableStateOf(false) }
    var localErrorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage.orEmpty()
        if ((msg.contains("401") || msg.contains("403")) && cachedAccessToken != null) {
            cachedAccessToken = null
            cachedTokenTimeMs = 0L
        }
    }

    fun dispatchAuthorizedAction(action: PendingDriveAction, token: String) {
        localErrorMessage = null
        cachedAccessToken = token
        cachedTokenTimeMs = System.currentTimeMillis()
        when (action) {
            PendingDriveAction.CONNECT_ONLY -> onAuthorized(token)
            PendingDriveAction.BACKUP -> onStartBackup(token)
            PendingDriveAction.RESTORE -> onStartRestore(token)
        }
    }

    fun reportAuthFailure(message: String) {
        isAuthorizing = false
        localErrorMessage = message
        onShowMessage(message)
    }

    fun mapApiExceptionMessage(statusCode: Int): String {
        return when (statusCode) {
            CommonStatusCodes.CANCELED, 12501 -> context.getString(R.string.drive_auth_cancelled)
            CommonStatusCodes.NETWORK_ERROR -> context.getString(R.string.drive_auth_network_error)
            CommonStatusCodes.SIGN_IN_REQUIRED -> context.getString(R.string.drive_auth_error)
            CommonStatusCodes.DEVELOPER_ERROR -> context.getString(R.string.drive_auth_config_error)
            else -> context.getString(R.string.drive_auth_failed_code, statusCode)
        }
    }

    val authLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        isAuthorizing = false
        val act = activity
        if (act == null) {
            reportAuthFailure(context.getString(R.string.drive_auth_error))
            return@rememberLauncherForActivityResult
        }

        if (result.resultCode == Activity.RESULT_OK) {
            runCatching {
                val authResult = Identity.getAuthorizationClient(act)
                    .getAuthorizationResultFromIntent(result.data)
                val token = authResult.accessToken
                if (!token.isNullOrBlank()) {
                    dispatchAuthorizedAction(pendingAction, token)
                } else {
                    Log.w(TAG, "Authorization returned RESULT_OK with null access token")
                    reportAuthFailure(context.getString(R.string.drive_auth_error))
                }
            }.onFailure { err ->
                Log.w(TAG, "getAuthorizationResultFromIntent failed", err)
                val msg = if (err is ApiException) {
                    mapApiExceptionMessage(err.statusCode)
                } else {
                    context.getString(R.string.drive_auth_error)
                }
                reportAuthFailure(msg)
            }
        } else {
            val apiError = result.data?.let { intentData ->
                runCatching {
                    Identity.getAuthorizationClient(act).getAuthorizationResultFromIntent(intentData)
                }.exceptionOrNull()
            }
            Log.w(
                TAG,
                "Authorization activity ended with resultCode=${result.resultCode}",
                apiError,
            )
            val msg = if (apiError is ApiException) {
                mapApiExceptionMessage(apiError.statusCode)
            } else {
                context.getString(R.string.drive_auth_cancelled)
            }
            reportAuthFailure(msg)
        }
    }

    fun launchDriveScopeAuthorization(act: Activity, action: PendingDriveAction) {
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
                        runCatching {
                            authLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                        }.onFailure { launchErr ->
                            Log.w(TAG, "Failed to launch Google Drive consent intent", launchErr)
                            reportAuthFailure(context.getString(R.string.drive_auth_error))
                        }
                    } else {
                        Log.w(TAG, "hasResolution() was true but pendingIntent was null")
                        reportAuthFailure(context.getString(R.string.drive_auth_error))
                    }
                } else {
                    isAuthorizing = false
                    val token = authResult.accessToken
                    if (!token.isNullOrBlank()) {
                        dispatchAuthorizedAction(action, token)
                    } else {
                        Log.w(TAG, "Silent authorization returned null token")
                        reportAuthFailure(context.getString(R.string.drive_auth_error))
                    }
                }
            }
            .addOnFailureListener { err ->
                Log.w(TAG, "AuthorizationClient.authorize failed", err)
                val msg = if (err is ApiException) {
                    mapApiExceptionMessage(err.statusCode)
                } else {
                    context.getString(R.string.drive_auth_error)
                }
                reportAuthFailure(msg)
            }
    }

    fun requestDriveAuthorization(action: PendingDriveAction) {
        if (isAuthorizing || state.isBusy) return
        localErrorMessage = null

        val currentToken = cachedAccessToken
        val isTokenFresh = !currentToken.isNullOrBlank() &&
            (System.currentTimeMillis() - cachedTokenTimeMs) < TOKEN_CACHE_TTL_MS
        if (isTokenFresh && action != PendingDriveAction.CONNECT_ONLY) {
            dispatchAuthorizedAction(action, currentToken!!)
            return
        }

        val act = activity
        if (act == null) {
            reportAuthFailure(context.getString(R.string.drive_auth_error))
            return
        }

        val playAvailability = GoogleApiAvailability.getInstance()
        val playStatus = playAvailability.isGooglePlayServicesAvailable(act)
        if (playStatus != ConnectionResult.SUCCESS) {
            if (playAvailability.isUserResolvableError(playStatus)) {
                runCatching { playAvailability.getErrorDialog(act, playStatus, 9001)?.show() }
            }
            reportAuthFailure(context.getString(R.string.drive_play_services_unavailable))
            return
        }

        pendingAction = action
        isAuthorizing = true

        // If user hasn't signed in yet, run Google Sign-In via Credential Manager first so
        // Play Services sets the app's default account cleanly before Drive scope authorization.
        if (!state.isConnected) {
            coroutineScope.launch {
                @Suppress("DiscouragedApi")
                val webClientId = runCatching {
                    val resId = context.resources.getIdentifier(
                        "default_web_client_id",
                        "string",
                        context.packageName,
                    )
                    if (resId != 0) context.getString(resId) else ""
                }.getOrDefault("")

                if (webClientId.isNotBlank()) {
                    val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
                    val credRequest = GetCredentialRequest.Builder()
                        .addCredentialOption(signInOption)
                        .build()

                    val credResult = try {
                        Result.success(
                            credentialManager.getCredential(
                                context = act,
                                request = credRequest,
                            ),
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Result.failure(t)
                    }

                    credResult.onSuccess { response ->
                        val cred = response.credential
                        if (cred is CustomCredential &&
                            cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                        ) {
                            runCatching { GoogleIdTokenCredential.createFrom(cred.data) }
                        }
                        launchDriveScopeAuthorization(act, action)
                        return@launch
                    }.onFailure { err ->
                        when (err) {
                            is GetCredentialCancellationException -> {
                                Log.w(TAG, "Credential Manager sign-in cancelled", err)
                                reportAuthFailure(context.getString(R.string.drive_auth_cancelled))
                                return@launch
                            }
                            is GetCredentialException -> {
                                Log.w(TAG, "Credential Manager fallback to AuthorizationClient", err)
                            }
                            else -> {
                                Log.w(TAG, "Unexpected Credential Manager error", err)
                            }
                        }
                    }
                }
                launchDriveScopeAuthorization(act, action)
            }
        } else {
            launchDriveScopeAuthorization(act, action)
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
                                Icon(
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
                                text = when {
                                    isAuthorizing -> stringResource(R.string.drive_auth_connecting)
                                    state.connectedEmail != null -> state.connectedEmail
                                    else -> stringResource(R.string.drive_not_connected)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.isConnected || isAuthorizing) {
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
                                    cachedTokenTimeMs = 0L
                                    localErrorMessage = null
                                    coroutineScope.launch {
                                        runCatching {
                                            credentialManager.clearCredentialState(ClearCredentialStateRequest())
                                        }
                                    }
                                    onDisconnect()
                                },
                                enabled = !state.isBusy && !isAuthorizing,
                            ) {
                                Text(stringResource(R.string.drive_disconnect_button))
                            }
                        }
                    }

                    if (localErrorMessage != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = localErrorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }

                    if (!state.isConnected) {
                        Button(
                            onClick = { requestDriveAuthorization(PendingDriveAction.CONNECT_ONLY) },
                            enabled = !state.isBusy && !isAuthorizing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("drive_connect_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            if (isAuthorizing && pendingAction == PendingDriveAction.CONNECT_ONLY) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(stringResource(R.string.drive_auth_connecting))
                            } else {
                                Text(stringResource(R.string.drive_connect_button))
                            }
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
                    if (state.isBusy || isAuthorizing) {
                        Text(
                            text = if (isAuthorizing) {
                                stringResource(R.string.drive_auth_connecting)
                            } else {
                                state.statusMessage ?: stringResource(R.string.drive_status_preparing)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        if (state.isBusy && state.progressTotal > 0) {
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
                        enabled = !state.isBusy && !isAuthorizing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("drive_backup_now_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.drive_action_backup))
                    }

                    OutlinedButton(
                        onClick = { requestDriveAuthorization(PendingDriveAction.RESTORE) },
                        enabled = !state.isBusy && !isAuthorizing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("drive_restore_now_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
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
