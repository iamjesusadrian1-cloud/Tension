package com.example.ui.home

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import java.io.File

private val StatusOnlineColor = Color(0xFF22C55E)
private val StatusOfflineColor = Color(0xFF71717A)

private fun checkIsOnline(connectivityManager: ConnectivityManager?): Boolean {
    val cm = connectivityManager ?: return false
    val network = cm.activeNetwork ?: return false
    val capabilities = cm.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

@Composable
private fun rememberIsOnline(): Boolean {
    val context = LocalContext.current
    val connectivityManager = remember(context) {
        context.getSystemService(ConnectivityManager::class.java)
    }
    var isOnline by remember(connectivityManager) {
        mutableStateOf(checkIsOnline(connectivityManager))
    }

    DisposableEffect(connectivityManager) {
        if (connectivityManager == null) return@DisposableEffect onDispose {}
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mainHandler.post { isOnline = checkIsOnline(connectivityManager) }
            }

            override fun onLost(network: Network) {
                mainHandler.post { isOnline = checkIsOnline(connectivityManager) }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                val online = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                mainHandler.post { isOnline = online }
            }
        }
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(callback)
        }
        onDispose {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
            mainHandler.removeCallbacksAndMessages(null)
        }
    }
    return isOnline
}

@Composable
private fun OnlineStatusDot(
    isOnline: Boolean,
    size: Dp,
    borderWidth: Dp,
    borderColor: Color,
    modifier: Modifier = Modifier,
) {
    val dotColor by animateColorAsState(
        targetValue = if (isOnline) StatusOnlineColor else StatusOfflineColor,
        animationSpec = tween(durationMillis = 240),
        label = "profile_connection_dot_color",
    )
    val statusDescription = stringResource(
        if (isOnline) R.string.cd_connection_online else R.string.cd_connection_offline,
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(dotColor)
            .border(width = borderWidth, color = borderColor, shape = CircleShape)
            .semantics { contentDescription = statusDescription }
            .testTag("profile_connection_status_dot"),
    )
}

@Composable
fun ProfileHeaderButton(
    userDisplayName: String,
    userAvatarPath: String?,
    isMenuOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val avatarFile = remember(userAvatarPath) {
        userAvatarPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
    }
    val initialChar = remember(userDisplayName) {
        userDisplayName.trim().firstOrNull()?.uppercaseChar()?.toString()
    }
    val isOnline = rememberIsOnline()

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("profile_menu_button"),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(42.dp),
            shape = CircleShape,
            color = Color(0xFF19191E).copy(alpha = 0.88f),
            border = BorderStroke(
                width = 1.dp,
                color = if (isMenuOpen) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.12f),
            ),
        ) {
            Crossfade(
                targetState = Triple(avatarFile, isMenuOpen, initialChar),
                animationSpec = tween(180),
                label = "profile_button_content",
            ) { (file, open, initial) ->
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        file != null -> {
                            AsyncImage(
                                model = file,
                                contentDescription = stringResource(R.string.cd_profile_menu),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape),
                            )
                        }
                        open && !initial.isNullOrEmpty() -> {
                            Text(
                                text = initial,
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = stringResource(R.string.cd_profile_menu),
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }

        OnlineStatusDot(
            isOnline = isOnline,
            size = 11.dp,
            borderWidth = 1.8.dp,
            borderColor = Color(0xFF0E0E11),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 3.dp, bottom = 3.dp),
        )
    }
}

@Composable
fun ProfileMenuOverlay(
    visible: Boolean,
    userDisplayName: String,
    userAvatarPath: String?,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenEditProfile: () -> Unit,
    onPickAvatar: (Uri) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = visible, onBack = onDismiss)

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onPickAvatar(uri)
        }
    }

    val defaultName = stringResource(R.string.profile_default_name)
    val displayName = remember(userDisplayName, defaultName) {
        userDisplayName.trim().ifEmpty { defaultName }
    }
    val initialChar = remember(displayName) {
        displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "S"
    }

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(180)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 6.dp, end = 14.dp, start = 14.dp),
                contentAlignment = Alignment.TopEnd,
            ) {
                AnimatedVisibility(
                    visible = visible,
                    enter = scaleIn(
                        initialScale = 0.16f,
                        transformOrigin = TransformOrigin(0.92f, 0.05f),
                        animationSpec = spring(
                            dampingRatio = 0.80f,
                            stiffness = 390f,
                        ),
                    ) + fadeIn(tween(160)),
                    exit = scaleOut(
                        targetScale = 0.16f,
                        transformOrigin = TransformOrigin(0.92f, 0.05f),
                        animationSpec = tween(190),
                    ) + fadeOut(tween(150)),
                ) {
                    Surface(
                        modifier = Modifier
                            .width(276.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            )
                            .testTag("profile_menu_card"),
                        shape = RoundedCornerShape(28.dp),
                        color = Color(0xFF151518),
                        shadowElevation = 24.dp,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color(0xFF1E1E24),
                                            Color(0xFF121215),
                                        ),
                                    ),
                                )
                                .padding(top = 24.dp, bottom = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val isOnline = rememberIsOnline()
                            Box(contentAlignment = Alignment.BottomEnd) {
                                ProfileAvatarCircle(
                                    userAvatarPath = userAvatarPath,
                                    initialChar = initialChar,
                                    size = 90.dp,
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    modifier = Modifier.testTag("profile_menu_avatar"),
                                )
                                OnlineStatusDot(
                                    isOnline = isOnline,
                                    size = 18.dp,
                                    borderWidth = 2.5.dp,
                                    borderColor = Color(0xFF151518),
                                    modifier = Modifier.padding(end = 3.dp, bottom = 3.dp),
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontSize = 22.sp,
                                    lineHeight = 26.sp,
                                ),
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .padding(horizontal = 20.dp)
                                    .testTag("profile_menu_name"),
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color(0xFF25252B),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(onClick = onOpenEditProfile)
                                    .testTag("profile_edit_pill_button"),
                            ) {
                                Text(
                                    text = stringResource(R.string.profile_edit_action),
                                    color = Color.White.copy(alpha = 0.92f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.08f),
                                thickness = 1.dp,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            ProfileMenuActionRow(
                                label = stringResource(R.string.profile_option_settings),
                                iconRes = R.drawable.ic_settings_hex,
                                onClick = onOpenSettings,
                                testTag = "profile_option_settings",
                            )

                            ProfileMenuActionRow(
                                label = stringResource(R.string.profile_option_stats),
                                iconRes = R.drawable.ic_stats_chart,
                                onClick = onOpenStats,
                                testTag = "profile_option_stats",
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileAvatarCircle(
    userAvatarPath: String?,
    initialChar: String,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val avatarFile = remember(userAvatarPath) {
        userAvatarPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xFF232328))
            .border(width = 1.5.dp, color = Color.White.copy(alpha = 0.65f), shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (avatarFile != null) {
            AsyncImage(
                model = avatarFile,
                contentDescription = stringResource(R.string.cd_profile_photo),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape),
            )
        } else {
            Text(
                text = initialChar,
                color = Color.White,
                fontSize = (size.value * 0.40f).sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ProfileMenuActionRow(
    label: String,
    iconRes: Int,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = Color(0xFF141417),
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = label,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun EditProfileDialog(
    initialName: String,
    userAvatarPath: String?,
    onDismiss: () -> Unit,
    onSaveName: (String) -> Unit,
    onPickAvatar: (Uri) -> Unit,
    onRemoveAvatar: () -> Unit,
) {
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onPickAvatar(uri)
        }
    }
    val hasPhoto = remember(userAvatarPath) {
        userAvatarPath?.takeIf { it.isNotBlank() }?.let(::File)?.exists() == true
    }
    val initialChar = remember(nameInput) {
        nameInput.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "S"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF18181C),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = stringResource(R.string.profile_edit_dialog_title),
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    ProfileAvatarCircle(
                        userAvatarPath = userAvatarPath,
                        initialChar = initialChar,
                        size = 86.dp,
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        modifier = Modifier.testTag("edit_profile_avatar"),
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .border(2.dp, Color(0xFF18181C), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = Color(0xFF18181C),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        modifier = Modifier.testTag("edit_profile_pick_photo_button"),
                    ) {
                        Text(
                            text = stringResource(
                                if (hasPhoto) R.string.profile_edit_change_photo else R.string.profile_edit_add_photo,
                            ),
                            fontSize = 13.sp,
                        )
                    }
                    if (hasPhoto) {
                        TextButton(
                            onClick = onRemoveAvatar,
                            colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFF8A80)),
                            modifier = Modifier.testTag("edit_profile_remove_photo_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.profile_edit_remove_photo),
                                fontSize = 13.sp,
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { if (it.length <= 40) nameInput = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.profile_edit_name_label)) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            onSaveName(nameInput)
                            onDismiss()
                        },
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.White.copy(alpha = 0.72f),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                        focusedLabelColor = Color.White.copy(alpha = 0.85f),
                        unfocusedLabelColor = Color.White.copy(alpha = 0.55f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_profile_name_input"),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = Color.White.copy(alpha = 0.72f),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSaveName(nameInput)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF141417),
                ),
                modifier = Modifier.testTag("edit_profile_save_button"),
            ) {
                Text(
                    text = stringResource(R.string.profile_edit_save),
                    fontWeight = FontWeight.Bold,
                )
            }
        },
    )
}
