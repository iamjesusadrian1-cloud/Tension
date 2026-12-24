package com.example.ui.settings

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UploadFile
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
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    onShareBackupWithOtherApp: ((Uri?, String) -> Unit) -> Unit,
    onExportBackupToUri: (Uri) -> Unit,
    onRestoreBackupFromUri: (Uri) -> Unit,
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
    var pendingAccountEmail by rememberSaveable {
        mutableStateOf(state.connectedEmail?.takeIf { it.contains("@") })
    }
    var isAuthorizing by remember { mutableStateOf(false) }
    var localErrorMessage by remember { mutableStateOf<String?>(null) }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            onExportBackupToUri(uri)
        }
    }

    val importDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onRestoreBackupFromUri(uri)
        }
    }

    LaunchedEffect(state.connectedEmail) {
        val email = state.connectedEmail?.takeIf { it.contains("@") }
        if (email != null) {
            pendingAccountEmail = email
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage.orEmpty()
        val oldToken = cachedAccessToken
        val isAuthExpired = msg.contains("401") ||
            (msg.contains("403") &&
                !msg.contains("API de Google Drive no está habilitada", ignoreCase = true) &&
                !msg.contains("espacio suficiente", ignoreCase = true))
        if (isAuthExpired && !oldToken.isNullOrBlank()) {
            cachedAccessToken = null
            cachedTokenTimeMs = 0L
            withContext(Dispatchers.IO) {
                runCatching { GoogleAuthUtil.clearToken(context.applicationContext, oldToken) }
            }
        }
    }

    fun dispatchAuthorizedAction(action: PendingDriveAction, token: String) {
        isAuthorizing = false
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
            CommonStatusCodes.INTERNAL_ERROR -> context.getString(R.string.drive_auth_internal_error)
            CommonStatusCodes.SIGN_IN_REQUIRED -> context.getString(R.string.drive_auth_error)
            CommonStatusCodes.DEVELOPER_ERROR -> context.getString(R.string.drive_auth_config_error)
            else -> context.getString(R.string.drive_auth_failed_code, statusCode)
        }
    }

    var recoverableAuthLauncherRef: androidx.activity.result.ActivityResultLauncher<android.content.Intent>? = null
    var accountPickerLauncherRef: androidx.activity.result.ActivityResultLauncher<android.content.Intent>? = null

    fun fetchTokenWithGoogleAuthUtil(
        act: Activity,
        action: PendingDriveAction,
        accountEmail: String?,
        allowAccountPicker: Boolean = true,
    ) {
        val resolvedEmail = accountEmail?.takeIf { it.contains("@") }
        if (resolvedEmail == null) {
            if (allowAccountPicker) {
                val pickerIntent = AccountManager.newChooseAccountIntent(
                    null,
                    null,
                    arrayOf(GoogleAuthUtil.GOOGLE_ACCOUNT_TYPE),
                    null,
                    null,
                    null,
                    null,
                )
                val launched = runCatching {
                    accountPickerLauncherRef?.launch(pickerIntent)
                }.isSuccess
                if (!launched) {
                    reportAuthFailure(context.getString(R.string.drive_auth_error))
                }
            } else {
                reportAuthFailure(context.getString(R.string.drive_auth_error))
            }
            return
        }

        pendingAccountEmail = resolvedEmail
        coroutineScope.launch {
            val tokenOutcome = withContext(Dispatchers.IO) {
                runCatching {
                    GoogleAuthUtil.getToken(
                        act.applicationContext,
                        Account(resolvedEmail, GoogleAuthUtil.GOOGLE_ACCOUNT_TYPE),
                        "oauth2:https://www.googleapis.com/auth/drive.file",
                    )
                }
            }
            tokenOutcome.onSuccess { token ->
                if (token.isNotBlank()) {
                    dispatchAuthorizedAction(action, token)
                } else {
                    reportAuthFailure(context.getString(R.string.drive_auth_error))
                }
            }.onFailure { err ->
                when (err) {
                    is UserRecoverableAuthException -> {
                        val consentIntent = err.intent
                        if (consentIntent != null) {
                            runCatching {
                                recoverableAuthLauncherRef?.launch(consentIntent)
                            }.onFailure { launchErr ->
                                Log.w(TAG, "Failed to launch GoogleAuthUtil consent intent", launchErr)
                                reportAuthFailure(context.getString(R.string.drive_auth_internal_error))
                            }
                        } else {
                            reportAuthFailure(context.getString(R.string.drive_auth_internal_error))
                        }
                    }
                    is IOException -> {
                        Log.w(TAG, "GoogleAuthUtil network error", err)
                        reportAuthFailure(context.getString(R.string.drive_auth_network_error))
                    }
                    is GoogleAuthException -> {
                        Log.w(TAG, "GoogleAuthUtil auth error: ${err.javaClass.simpleName}: ${err.message}", err)
                        val detail = err.message?.take(80)?.takeIf { it.isNotBlank() }
                        val base = context.getString(R.string.drive_auth_blocked_fallback)
                        reportAuthFailure(if (detail != null) "$base ($detail)" else base)
                    }
                    else -> {
                        Log.w(TAG, "GoogleAuthUtil unexpected error: ${err.javaClass.simpleName}: ${err.message}", err)
                        val detail = err.message?.take(80)?.takeIf { it.isNotBlank() }
                        val base = context.getString(R.string.drive_auth_blocked_fallback)
                        reportAuthFailure(if (detail != null) "$base ($detail)" else base)
                    }
                }
            }
        }
    }

    val recoverableAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val act = activity
        if (act == null) {
            reportAuthFailure(context.getString(R.string.drive_auth_error))
            return@rememberLauncherForActivityResult
        }
        if (result.resultCode == Activity.RESULT_OK) {
            fetchTokenWithGoogleAuthUtil(
                act = act,
                action = pendingAction,
                accountEmail = pendingAccountEmail,
                allowAccountPicker = false,
            )
        } else {
            reportAuthFailure(context.getString(R.string.drive_auth_cancelled))
        }
    }
    recoverableAuthLauncherRef = recoverableAuthLauncher

    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val act = activity
        if (act == null) {
            reportAuthFailure(context.getString(R.string.drive_auth_error))
            return@rememberLauncherForActivityResult
        }
        if (result.resultCode == Activity.RESULT_OK) {
            val selectedEmail = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            fetchTokenWithGoogleAuthUtil(
                act = act,
                action = pendingAction,
                accountEmail = selectedEmail,
                allowAccountPicker = false,
            )
        } else {
            reportAuthFailure(context.getString(R.string.drive_auth_cancelled))
        }
    }
    accountPickerLauncherRef = accountPickerLauncher

    val authLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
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
                    Log.w(TAG, "Authorization returned RESULT_OK with null token; retrying via GoogleAuthUtil")
                    fetchTokenWithGoogleAuthUtil(act, pendingAction, pendingAccountEmail)
                }
            }.onFailure { err ->
                Log.w(TAG, "getAuthorizationResultFromIntent failed: ${err.javaClass.simpleName}", err)
                if (err is ApiException &&
                    (err.statusCode == CommonStatusCodes.INTERNAL_ERROR ||
                        err.statusCode == CommonStatusCodes.SIGN_IN_REQUIRED)
                ) {
                    fetchTokenWithGoogleAuthUtil(act, pendingAction, pendingAccountEmail)
                } else {
                    val msg = if (err is ApiException) {
                        mapApiExceptionMessage(err.statusCode)
                    } else {
                        context.getString(R.string.drive_auth_error)
                    }
                    reportAuthFailure(msg)
                }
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
            if (apiError is ApiException &&
                (apiError.statusCode == CommonStatusCodes.INTERNAL_ERROR ||
                    apiError.statusCode == CommonStatusCodes.SIGN_IN_REQUIRED)
            ) {
                fetchTokenWithGoogleAuthUtil(act, pendingAction, pendingAccountEmail)
            } else {
                val msg = if (apiError is ApiException) {
                    mapApiExceptionMessage(apiError.statusCode)
                } else {
                    context.getString(R.string.drive_auth_cancelled)
                }
                reportAuthFailure(msg)
            }
        }
    }

    fun launchDriveScopeAuthorization(
        act: Activity,
        action: PendingDriveAction,
        accountEmail: String?,
        allowAccountHint: Boolean = true,
    ) {
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(Scope("https://www.googleapis.com/auth/drive.file")),
            )
        val validEmail = accountEmail?.takeIf { it.contains("@") }
        if (allowAccountHint && validEmail != null) {
            builder.setAccount(Account(validEmail, GoogleAuthUtil.GOOGLE_ACCOUNT_TYPE))
        }

        Identity.getAuthorizationClient(act)
            .authorize(builder.build())
            .addOnSuccessListener { authResult ->
                if (authResult.hasResolution()) {
                    val intentSender = authResult.pendingIntent?.intentSender
                    if (intentSender != null) {
                        runCatching {
                            authLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                        }.onFailure { launchErr ->
                            Log.w(TAG, "Failed to launch Google Drive consent intent", launchErr)
                            if (allowAccountHint && validEmail != null) {
                                launchDriveScopeAuthorization(act, action, validEmail, allowAccountHint = false)
                            } else {
                                fetchTokenWithGoogleAuthUtil(act, action, validEmail)
                            }
                        }
                    } else {
                        Log.w(TAG, "hasResolution() was true but pendingIntent was null")
                        if (allowAccountHint && validEmail != null) {
                            launchDriveScopeAuthorization(act, action, validEmail, allowAccountHint = false)
                        } else {
                            fetchTokenWithGoogleAuthUtil(act, action, validEmail)
                        }
                    }
                } else {
                    val token = authResult.accessToken
                    if (!token.isNullOrBlank()) {
                        dispatchAuthorizedAction(action, token)
                    } else {
                        Log.w(TAG, "Silent authorization returned null token; retrying via GoogleAuthUtil")
                        fetchTokenWithGoogleAuthUtil(act, action, validEmail)
                    }
                }
            }
            .addOnFailureListener { err ->
                Log.w(TAG, "AuthorizationClient.authorize failed: ${err.javaClass.simpleName}", err)
                val retryable = err is ApiException &&
                    (err.statusCode == CommonStatusCodes.INTERNAL_ERROR ||
                        err.statusCode == CommonStatusCodes.SIGN_IN_REQUIRED ||
                        err.statusCode == CommonStatusCodes.ERROR)
                if (retryable && allowAccountHint && validEmail != null) {
                    launchDriveScopeAuthorization(act, action, validEmail, allowAccountHint = false)
                } else if (retryable) {
                    fetchTokenWithGoogleAuthUtil(act, action, validEmail)
                } else {
                    val msg = if (err is ApiException) {
                        mapApiExceptionMessage(err.statusCode)
                    } else {
                        context.getString(R.string.drive_auth_error)
                    }
                    reportAuthFailure(msg)
                }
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
        // Play Services establishes the account cleanly before Drive scope authorization.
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

                var discoveredEmail: String? = pendingAccountEmail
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
                                .onSuccess { googleCred ->
                                    val email = googleCred.id.takeIf { it.contains("@") }
                                    if (email != null) {
                                        discoveredEmail = email
                                        pendingAccountEmail = email
                                    }
                                }
                        }
                        launchDriveScopeAuthorization(act, action, discoveredEmail)
                        return@launch
                    }.onFailure { err ->
                        when (err) {
                            is GetCredentialCancellationException -> {
                                Log.w(TAG, "Credential Manager sign-in cancelled")
                                reportAuthFailure(context.getString(R.string.drive_auth_cancelled))
                                return@launch
                            }
                            is GetCredentialException -> {
                                Log.w(TAG, "Credential Manager fallback: ${err.javaClass.simpleName}")
                            }
                            else -> {
                                Log.w(TAG, "Unexpected Credential Manager error: ${err.javaClass.simpleName}")
                            }
                        }
                    }
                }
                launchDriveScopeAuthorization(act, action, discoveredEmail)
            }
        } else {
            launchDriveScopeAuthorization(act, action, pendingAccountEmail)
        }
    }

    LazyColumn(
        modifier = modifier
            .widthIn(max = 700.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1) Universal Backup & Restore with Any App (Drive app, MEGA, Telegram, Files, SD)
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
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
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.backup_other_app_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.backup_other_app_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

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
                        onClick = {
                            onShareBackupWithOtherApp { shareUri, msg ->
                                if (shareUri != null) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/zip"
                                        putExtra(Intent.EXTRA_STREAM, shareUri)
                                        putExtra(Intent.EXTRA_SUBJECT, "SoundDeck Backup")
                                        clipData = ClipData.newRawUri("SoundDeck Backup", shareUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    val chooser = Intent.createChooser(
                                        shareIntent,
                                        context.getString(R.string.backup_share_chooser_title),
                                    ).apply {
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    val launched = runCatching {
                                        context.startActivity(chooser)
                                    }.isSuccess
                                    if (!launched) {
                                        onShowMessage(context.getString(R.string.backup_share_no_app))
                                    } else {
                                        onShowMessage(msg)
                                    }
                                } else {
                                    onShowMessage(msg)
                                }
                            }
                        },
                        enabled = !state.isBusy && !isAuthorizing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("backup_share_other_app_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.backup_action_share_other_app))
                    }

                    OutlinedButton(
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                            exportDocumentLauncher.launch("SoundDeck_Backup_$stamp.zip")
                        },
                        enabled = !state.isBusy && !isAuthorizing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("backup_export_zip_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.backup_action_save_zip))
                    }

                    OutlinedButton(
                        onClick = {
                            importDocumentLauncher.launch(
                                arrayOf(
                                    "application/zip",
                                    "application/x-zip-compressed",
                                    "application/octet-stream",
                                    "*/*",
                                ),
                            )
                        },
                        enabled = !state.isBusy && !isAuthorizing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("backup_restore_zip_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.backup_action_restore_zip))
                    }
                }
            }
        }

        // 2) Low-storage compression toggle (applies to ZIP & Drive sync)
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

        // 3) Last Backup Stats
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

        // 4) Optional Direct Google Drive OAuth Sync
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
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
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
                                    val oldToken = cachedAccessToken
                                    cachedAccessToken = null
                                    cachedTokenTimeMs = 0L
                                    pendingAccountEmail = null
                                    localErrorMessage = null
                                    coroutineScope.launch {
                                        if (!oldToken.isNullOrBlank()) {
                                            withContext(Dispatchers.IO) {
                                                runCatching {
                                                    GoogleAuthUtil.clearToken(context.applicationContext, oldToken)
                                                }
                                            }
                                        }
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
                        OutlinedButton(
                            onClick = { requestDriveAuthorization(PendingDriveAction.CONNECT_ONLY) },
                            enabled = !state.isBusy && !isAuthorizing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("drive_connect_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            if (isAuthorizing && pendingAction == PendingDriveAction.CONNECT_ONLY) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(stringResource(R.string.drive_auth_connecting))
                            } else {
                                Text(stringResource(R.string.drive_connect_button))
                            }
                        }
                    } else {
                        Button(
                            onClick = { requestDriveAuthorization(PendingDriveAction.BACKUP) },
                            enabled = !state.isBusy && !isAuthorizing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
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
                                .heightIn(min = 50.dp)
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
