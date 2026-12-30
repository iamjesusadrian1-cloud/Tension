package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.ui.home.HomeNavSection

@Composable
fun AxiomBottomNavBar(
    selectedSection: HomeNavSection,
    onSelectSection: (HomeNavSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleSections = remember {
        listOf(
            HomeNavSection.SONGS,
            HomeNavSection.LIBRARY,
            HomeNavSection.SEARCH,
        )
    }
    val rawSelectedIndex = visibleSections.indexOf(selectedSection)
    val hasActiveTab = rawSelectedIndex >= 0
    val clampedSelectedIndex = rawSelectedIndex.coerceAtLeast(0)
    val itemSpacing = 4.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val isLowRam = com.example.platform.LocalLowRamDevice.current
        Surface(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .height(64.dp)
                .testTag("axiom_bottom_nav_bar"),
            shape = RoundedCornerShape(36.dp),
            color = if (isLowRam) Color(0xFF19191E) else Color(0xFF19191E).copy(alpha = 0.94f),
            tonalElevation = if (isLowRam) 0.dp else 6.dp,
            shadowElevation = if (isLowRam) 2.dp else 10.dp,
            border = BorderStroke(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.08f),
            ),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            ) {
                val density = LocalDensity.current
                val totalSpacingDp = itemSpacing * (visibleSections.size - 1)
                val tabWidthDp = ((maxWidth - totalSpacingDp) / visibleSections.size).coerceAtLeast(0.dp)
                val stepPx = with(density) { (tabWidthDp + itemSpacing).toPx() }

                val pillOffsetPx = animateFloatAsState(
                    targetValue = clampedSelectedIndex * stepPx,
                    animationSpec = tween(
                        durationMillis = 180,
                        easing = FastOutSlowInEasing,
                    ),
                    label = "nav_sliding_pill_offset",
                )
                val pillAlpha = animateFloatAsState(
                    targetValue = if (hasActiveTab) 1f else 0f,
                    animationSpec = tween(durationMillis = 160),
                    label = "nav_sliding_pill_alpha",
                )

                // Single GPU-translated sliding pill indicator (hides cleanly when Stats is open from Profile)
                Box(
                    modifier = Modifier
                        .width(tabWidthDp)
                        .fillMaxHeight()
                        .graphicsLayer {
                            translationX = pillOffsetPx.value
                            alpha = pillAlpha.value
                        }
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f)),
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    visibleSections.forEach { section ->
                        val isSelected = section == selectedSection
                        val interactionSource = remember { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()

                        val iconTint by animateColorAsState(
                            targetValue = if (isSelected) {
                                Color.White
                            } else {
                                Color.White.copy(alpha = 0.56f)
                            },
                            animationSpec = tween(durationMillis = 180),
                            label = "nav_icon_tint",
                        )
                        val iconScale = animateFloatAsState(
                            targetValue = when {
                                isPressed -> 0.88f
                                isSelected -> 1.10f
                                else -> 1.0f
                            },
                            animationSpec = tween(
                                durationMillis = 140,
                                easing = FastOutSlowInEasing,
                            ),
                            label = "nav_icon_scale",
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .semantics { selected = isSelected }
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onSelectSection(section) },
                                )
                                .testTag(section.testTag),
                            contentAlignment = Alignment.Center,
                        ) {
                            val contentDesc = stringResource(section.titleRes)
                            Box(
                                modifier = Modifier.graphicsLayer {
                                    val s = iconScale.value
                                    scaleX = s
                                    scaleY = s
                                },
                                contentAlignment = Alignment.Center,
                            ) {
                                when (section) {
                                    HomeNavSection.SONGS -> {
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = contentDesc,
                                            tint = iconTint,
                                            modifier = Modifier.size(26.dp),
                                        )
                                    }
                                    HomeNavSection.LIBRARY -> {
                                        Icon(
                                            imageVector = Icons.Rounded.LibraryMusic,
                                            contentDescription = contentDesc,
                                            tint = iconTint,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                    HomeNavSection.SEARCH -> {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = contentDesc,
                                            tint = iconTint,
                                            modifier = Modifier.size(26.dp),
                                        )
                                    }
                                    HomeNavSection.STATS -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
