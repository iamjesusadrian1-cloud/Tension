package com.example.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.platform.NotificationHelper
import com.example.playback.PlaybackRuntime

private val SilverTitleGradient = Brush.verticalGradient(
    colors = listOf(Color(0xFFFFFFFF), Color(0xFFBDC4CE)),
)

private val SilverPillGradient = Brush.horizontalGradient(
    colors = listOf(
        Color(0xFFFFFFFF),
        Color(0xFFDCE1E8),
        Color(0xFF9EA6B4),
    ),
)

private val OnboardingCardBg = Color(0xFF121418).copy(alpha = 0.80f)
private val OnboardingCardBorder = Color(0xFFFFFFFF).copy(alpha = 0.16f)
private val LegalLinkBlue = Color(0xFF60A5FA)

@Composable
fun OnboardingScreen(
    hasAudioPermission: Boolean,
    requiredAudioPermission: String,
    initialUserName: String,
    onAudioPermissionChanged: (Boolean) -> Unit,
    onComplete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var currentStep by rememberSaveable { mutableIntStateOf(0) }
    var userName by rememberSaveable { mutableStateOf(initialUserName) }
    var acceptedTerms by rememberSaveable { mutableStateOf(false) }
    var acceptedPrivacy by rememberSaveable { mutableStateOf(false) }
    var activeLegalDoc by remember { mutableStateOf<LegalDocumentRequest?>(null) }
    var audioGranted by remember(hasAudioPermission) { mutableStateOf(hasAudioPermission) }
    var notificationGranted by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        audioGranted = granted
        onAudioPermissionChanged(granted)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationGranted = granted
        if (granted) {
            PlaybackRuntime.onNotificationPermissionGranted(context)
        }
    }

    BackHandler(enabled = currentStep > 0) {
        currentStep -= 1
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF040406)),
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_onboarding_waves),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        // Deeper vertical vignette for a darker obsidian look and stronger text/card contrast
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.44f),
                        0.38f to Color.Black.copy(alpha = 0.60f),
                        0.76f to Color.Black.copy(alpha = 0.76f),
                        1.0f to Color.Black.copy(alpha = 0.62f),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(
                targetState = currentStep,
                transitionSpec = {
                    val forward = targetState > initialState
                    (slideInHorizontally(tween(300)) { width ->
                        if (forward) width / 3 else -width / 3
                    } + fadeIn(tween(260))) togetherWith
                        (slideOutHorizontally(tween(240)) { width ->
                            if (forward) -width / 3 else width / 3
                        } + fadeOut(tween(180)))
                },
                label = "onboarding_step_transition",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { step ->
                when (step) {
                    0 -> WelcomeStepContent(
                        onNext = { currentStep = 1 },
                    )

                    1 -> PermissionsStepContent(
                        audioGranted = audioGranted,
                        notificationGranted = notificationGranted,
                        onRequestAudio = {
                            if (!audioGranted) {
                                audioPermissionLauncher.launch(requiredAudioPermission)
                            }
                        },
                        onRequestNotifications = {
                            if (!notificationGranted) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    NotificationHelper.markNotificationPermissionPrompted(context)
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    notificationGranted = true
                                }
                            }
                        },
                        onNext = { currentStep = 2 },
                    )

                    else -> NameStepContent(
                        userName = userName,
                        acceptedTerms = acceptedTerms,
                        acceptedPrivacy = acceptedPrivacy,
                        onUserNameChange = { userName = it },
                        onAcceptedTermsChange = { acceptedTerms = it },
                        onAcceptedPrivacyChange = { acceptedPrivacy = it },
                        onOpenTerms = {
                            activeLegalDoc = LegalDocumentRequest(
                                title = context.getString(R.string.onboarding_terms_link),
                                url = SOUNDDECK_TERMS_URL,
                            )
                        },
                        onOpenPrivacy = {
                            activeLegalDoc = LegalDocumentRequest(
                                title = context.getString(R.string.onboarding_privacy_link),
                                url = SOUNDDECK_PRIVACY_URL,
                            )
                        },
                        onFinish = {
                            if (acceptedTerms && acceptedPrivacy) {
                                onComplete(userName.trim())
                            }
                        },
                    )
                }
            }

            OnboardingPageDots(
                totalSteps = 3,
                currentStep = currentStep,
                modifier = Modifier.padding(bottom = 26.dp, top = 8.dp),
            )
        }
    }

    activeLegalDoc?.let { request ->
        LegalDocumentDialog(
            request = request,
            onDismiss = { activeLegalDoc = null },
        )
    }
}

@Composable
private fun WelcomeStepContent(
    onNext: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        GlowingOrbitalBadge {
            Image(
                painter = painterResource(id = R.drawable.ic_sounddeck_menu_white),
                contentDescription = stringResource(R.string.cd_app_logo),
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(86.dp),
            )
        }

        Spacer(modifier = Modifier.height(48.dp))

        Text(
            text = stringResource(R.string.onboarding_welcome_prefix),
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = 33.sp,
                lineHeight = 38.sp,
                brush = SilverTitleGradient,
            ),
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.ExtraBold)) {
                    append(stringResource(R.string.onboarding_welcome_brand_first))
                }
                withStyle(SpanStyle(color = Color(0xFF8F96A2), fontWeight = FontWeight.SemiBold)) {
                    append(stringResource(R.string.onboarding_welcome_brand_second))
                }
            },
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = 46.sp,
                lineHeight = 52.sp,
                letterSpacing = (-0.8).sp,
            ),
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Subtle horizontal divider with centered silver mini-equalizer icon
        Row(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.50f)),
                        ),
                    ),
            )
            MiniWaveformIcon(modifier = Modifier.size(width = 24.dp, height = 20.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.White.copy(alpha = 0.50f), Color.Transparent),
                        ),
                    ),
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = stringResource(R.string.onboarding_welcome_subtitle),
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 16.5.sp,
                lineHeight = 25.sp,
            ),
            color = Color(0xFFCBD0D8),
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 340.dp),
        )

        Spacer(modifier = Modifier.height(52.dp))

        SilverNextButton(
            text = stringResource(R.string.onboarding_next),
            onClick = onNext,
            modifier = Modifier.testTag("onboarding_welcome_next_button"),
        )

        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun PermissionsStepContent(
    audioGranted: Boolean,
    notificationGranted: Boolean,
    onRequestAudio: () -> Unit,
    onRequestNotifications: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        GlowingOrbitalBadge {
            MusicFolderOutlineIcon(modifier = Modifier.size(72.dp))
        }

        Spacer(modifier = Modifier.height(34.dp))

        Text(
            text = stringResource(R.string.onboarding_permissions_title_top),
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = 39.sp,
                lineHeight = 42.sp,
                letterSpacing = (-0.5).sp,
                brush = SilverTitleGradient,
            ),
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )

        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                    append(stringResource(R.string.onboarding_permissions_title_bottom_first))
                }
                withStyle(SpanStyle(color = Color(0xFF8F96A2), fontWeight = FontWeight.Bold)) {
                    append(stringResource(R.string.onboarding_permissions_title_bottom_second))
                }
            },
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = 38.sp,
                lineHeight = 42.sp,
                letterSpacing = (-0.5).sp,
            ),
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = stringResource(R.string.onboarding_permissions_subtitle),
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.5.sp,
                lineHeight = 22.sp,
            ),
            color = Color(0xFFBEC4CE),
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 310.dp),
        )

        Spacer(modifier = Modifier.height(24.dp))

        PermissionCard(
            icon = Icons.Rounded.MusicNote,
            title = stringResource(R.string.onboarding_perm_media_title),
            description = stringResource(R.string.onboarding_perm_media_desc),
            granted = audioGranted,
            buttonTag = "onboarding_allow_media_button",
            onAllowClick = onRequestAudio,
            modifier = Modifier.widthIn(max = 460.dp),
        )

        Spacer(modifier = Modifier.height(14.dp))

        PermissionCard(
            icon = Icons.Rounded.Notifications,
            title = stringResource(R.string.onboarding_perm_notif_title),
            description = stringResource(R.string.onboarding_perm_notif_desc),
            granted = notificationGranted,
            buttonTag = "onboarding_allow_notifications_button",
            onAllowClick = onRequestNotifications,
            modifier = Modifier.widthIn(max = 460.dp),
        )

        Spacer(modifier = Modifier.height(28.dp))

        SilverNextButton(
            text = stringResource(R.string.onboarding_next),
            onClick = onNext,
            modifier = Modifier.testTag("onboarding_permissions_next_button"),
        )

        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun NameStepContent(
    userName: String,
    acceptedTerms: Boolean,
    acceptedPrivacy: Boolean,
    onUserNameChange: (String) -> Unit,
    onAcceptedTermsChange: (Boolean) -> Unit,
    onAcceptedPrivacyChange: (Boolean) -> Unit,
    onOpenTerms: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onFinish: () -> Unit,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val canContinue = acceptedTerms && acceptedPrivacy

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        GlowingOrbitalBadge {
            Box(
                modifier = Modifier.size(92.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = Color(0xFFDCE1E8),
                    modifier = Modifier.size(72.dp),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = (-2).dp, y = (-4).dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0A0B0E))
                        .border(1.5.dp, Color(0xFF9EA6B4), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color(0xFFDCE1E8),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = stringResource(R.string.onboarding_name_title),
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = 40.sp,
                lineHeight = 44.sp,
                letterSpacing = (-0.6).sp,
                brush = SilverTitleGradient,
            ),
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = stringResource(R.string.onboarding_name_subtitle),
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.5.sp,
                lineHeight = 23.sp,
            ),
            color = Color(0xFFC0C6D0),
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 340.dp),
        )

        Spacer(modifier = Modifier.height(22.dp))

        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.onboarding_name_label),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(start = 6.dp, bottom = 10.dp),
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = CircleShape,
                color = Color(0xFF14171D).copy(alpha = 0.90f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.30f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = Color(0xFFB4BAC5),
                        modifier = Modifier.size(22.dp),
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (userName.isEmpty()) {
                            Text(
                                text = stringResource(R.string.onboarding_name_placeholder),
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                                color = Color(0xFF9EA5B2),
                            )
                        }
                        BasicTextField(
                            value = userName,
                            onValueChange = { if (it.length <= 40) onUserNameChange(it) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 16.sp,
                                color = Color.White,
                                fontWeight = FontWeight.Medium,
                            ),
                            cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    keyboardController?.hide()
                                    if (canContinue) onFinish()
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_name_input"),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = Color(0xFF9EA5B2),
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp),
                )
                Text(
                    text = stringResource(R.string.onboarding_name_hint),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    ),
                    color = Color(0xFFAEB5C2),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            LegalConsentRow(
                checked = acceptedTerms,
                prefixText = stringResource(R.string.onboarding_accept_terms_prefix),
                linkText = stringResource(R.string.onboarding_terms_link),
                checkboxTag = "onboarding_terms_checkbox",
                linkTag = "onboarding_terms_link",
                onCheckedChange = onAcceptedTermsChange,
                onLinkClick = onOpenTerms,
            )

            LegalConsentRow(
                checked = acceptedPrivacy,
                prefixText = stringResource(R.string.onboarding_accept_privacy_prefix),
                linkText = stringResource(R.string.onboarding_privacy_link),
                checkboxTag = "onboarding_privacy_checkbox",
                linkTag = "onboarding_privacy_link",
                onCheckedChange = onAcceptedPrivacyChange,
                onLinkClick = onOpenPrivacy,
            )

            if (!canContinue) {
                Text(
                    text = stringResource(R.string.onboarding_legal_required_hint),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = Color(0xFF9EA5B2),
                    modifier = Modifier.padding(start = 12.dp, top = 2.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        SilverNextButton(
            text = stringResource(R.string.onboarding_forward),
            enabled = canContinue,
            onClick = {
                keyboardController?.hide()
                onFinish()
            },
            modifier = Modifier.testTag("onboarding_name_next_button"),
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun PermissionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    buttonTag: String,
    onAllowClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = OnboardingCardBg,
        border = BorderStroke(1.dp, OnboardingCardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.size(58.dp),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF1A1D24).copy(alpha = 0.85f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color(0xFFE1E5EC),
                        modifier = Modifier.size(30.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(92.dp)
                    .background(Color.White.copy(alpha = 0.22f)),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                    ),
                    color = Color(0xFFC0C6D0),
                )

                Spacer(modifier = Modifier.height(6.dp))

                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !granted, onClick = onAllowClick)
                        .testTag(buttonTag),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (granted) {
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.onboarding_perm_allowed),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .widthIn(min = 126.dp)
                                .clip(CircleShape)
                                .background(SilverPillGradient)
                                .border(1.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.onboarding_perm_allow),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0A0B0E),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegalConsentRow(
    checked: Boolean,
    prefixText: String,
    linkText: String,
    checkboxTag: String,
    linkTag: String,
    onCheckedChange: (Boolean) -> Unit,
    onLinkClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = LegalLinkBlue,
                uncheckedColor = Color(0xFF9EA5B2),
                checkmarkColor = Color(0xFF090A0D),
            ),
            modifier = Modifier.testTag(checkboxTag),
        )
        Text(
            text = prefixText,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
            color = Color(0xFFD0D5DD),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable { onCheckedChange(!checked) }
                .padding(end = 4.dp),
        )
        Text(
            text = linkText,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                textDecoration = TextDecoration.Underline,
            ),
            fontWeight = FontWeight.SemiBold,
            color = LegalLinkBlue,
            modifier = Modifier
                .weight(1f, fill = false)
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onLinkClick)
                .padding(horizontal = 4.dp, vertical = 10.dp)
                .testTag(linkTag),
        )
    }
}

@Composable
private fun SilverNextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .widthIn(min = 216.dp)
            .height(54.dp)
            .alpha(if (enabled) 1f else 0.40f)
            .shadow(
                elevation = if (enabled) 16.dp else 0.dp,
                shape = CircleShape,
                ambientColor = Color.White.copy(alpha = 0.35f),
                spotColor = Color.White.copy(alpha = 0.35f),
            )
            .clip(CircleShape)
            .background(SilverPillGradient)
            .border(1.dp, Color.White.copy(alpha = 0.85f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                fontWeight = FontWeight.Bold,
                color = Color(0xFF090A0D),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = Color(0xFF090A0D),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun GlowingOrbitalBadge(
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier.size(164.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val mainRadius = size.minDimension * 0.44f

            // Subtle outer concentric halo rings
            drawCircle(
                color = Color.White.copy(alpha = 0.06f),
                radius = mainRadius * 1.18f,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.04f),
                radius = mainRadius * 1.34f,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )

            // Dark translucent inner circle fill
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF1A1D24).copy(alpha = 0.45f),
                        Color(0xFF07080B).copy(alpha = 0.78f),
                    ),
                    center = center,
                    radius = mainRadius,
                ),
                radius = mainRadius,
                center = center,
            )

            // Soft glow behind rim
            drawCircle(
                color = Color.White.copy(alpha = 0.16f),
                radius = mainRadius,
                center = center,
                style = Stroke(width = 5.dp.toPx()),
            )

            // Crisp metallic silver ring with bright top-left specular gleam
            drawCircle(
                brush = Brush.sweepGradient(
                    0.0f to Color.White.copy(alpha = 0.25f),
                    0.18f to Color.White.copy(alpha = 0.75f),
                    0.32f to Color.White.copy(alpha = 0.20f),
                    0.62f to Color.White.copy(alpha = 0.96f),
                    0.78f to Color.White.copy(alpha = 0.30f),
                    1.0f to Color.White.copy(alpha = 0.25f),
                    center = center,
                ),
                radius = mainRadius,
                center = center,
                style = Stroke(width = 1.75.dp.toPx()),
            )
        }
        content()
    }
}

@Composable
private fun MiniWaveformIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val heights = floatArrayOf(0.45f, 0.75f, 1.0f, 0.62f)
        val barWidth = size.width * 0.14f
        val gap = (size.width - barWidth * heights.size) / (heights.size - 1)
        heights.forEachIndexed { idx, frac ->
            val h = size.height * frac
            val x = idx * (barWidth + gap)
            val top = (size.height - h) / 2f
            drawRoundRect(
                brush = SilverTitleGradient,
                topLeft = Offset(x, top),
                size = Size(barWidth, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
private fun MusicFolderOutlineIcon(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(w * 0.14f, h * 0.28f)
                lineTo(w * 0.38f, h * 0.28f)
                lineTo(w * 0.46f, h * 0.36f)
                lineTo(w * 0.86f, h * 0.36f)
                lineTo(w * 0.86f, h * 0.80f)
                lineTo(w * 0.14f, h * 0.80f)
                close()
            }
            drawPath(
                path = path,
                color = Color(0xFFDDE2EA),
                style = Stroke(
                    width = 3.2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = Color(0xFFE4E8EF),
            modifier = Modifier
                .offset(y = 6.dp)
                .size(28.dp),
        )
    }
}

@Composable
private fun OnboardingPageDots(
    totalSteps: Int,
    currentStep: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until totalSteps) {
            val isActive = i == currentStep
            val dotSize by animateDpAsState(
                targetValue = if (isActive) 9.dp else 8.dp,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "onboarding_dot_size",
            )
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(
                        if (isActive) Color.White else Color.White.copy(alpha = 0.28f),
                    ),
            )
        }
    }
}
