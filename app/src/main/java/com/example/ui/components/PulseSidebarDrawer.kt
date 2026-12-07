package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.AppDestination
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.pressScale
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

/**
 * Navigation Drawer (Sections 1.2, 5B, 5C, 5H):
 * - Header card with signature gradient wave art (Place #1) + "{n} songs offline"
 * - Staggered row entrance (30ms apart, fade + 12dp from left, max 6)
 * - "y2mate" chip fades in 80ms after its row lands
 * - Selected-row pill (accent 12%) slides to the active row with spring(0.8, 400)
 * - Rescan refresh icon rotates (1 turn / 800ms) while scanning, finishes its turn, stops
 * - Appearance segmented control (Dark / Light / Auto) with sliding spring thumb + tap-point reveal
 */
@Composable
fun PulseSidebarDrawer(
    isOpen: Boolean,
    currentDestination: AppDestination,
    isEqualizerOpen: Boolean,
    isScanning: Boolean,
    themeMode: AppThemeMode,
    totalTracksCount: Int,
    favoritesCount: Int,
    onSelectDestination: (AppDestination) -> Unit,
    onOpenEqualizer: () -> Unit,
    onRescanLibrary: () -> Unit,
    onImportAudioFiles: () -> Unit,
    onSelectTheme: (AppThemeMode, Offset) -> Unit
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    // Rescan icon rotation: 1 turn / 800ms while scanning, finishes current turn cleanly, then stops
    val refreshRotation = remember { Animatable(0f) }
    LaunchedEffect(isScanning, reducedMotion) {
        if (isScanning && !reducedMotion) {
            while (isScanning) {
                val start = refreshRotation.value
                refreshRotation.animateTo(
                    targetValue = start + 360f,
                    animationSpec = tween(durationMillis = 800, easing = LinearEasing)
                )
            }
        } else if (refreshRotation.value % 360f != 0f) {
            val nextFullTurn = ceil(refreshRotation.value / 360f) * 360f
            val remainingFrac = (nextFullTurn - refreshRotation.value) / 360f
            refreshRotation.animateTo(
                targetValue = nextFullTurn,
                animationSpec = tween(
                    durationMillis = (remainingFrac * 800f).toInt().coerceAtLeast(100),
                    easing = LinearEasing
                )
            )
            refreshRotation.snapTo(0f)
        }
    }

    val selectedPrimaryIndex = when {
        isEqualizerOpen -> 2
        currentDestination == AppDestination.LIBRARY -> 0
        currentDestination == AppDestination.PORTAL_DOWNLOADER -> 1
        currentDestination == AppDestination.FAVORITES -> 3
        else -> 0
    }
    val rowSlotHeight = 52.dp
    val pillOffsetY by animateDpAsState(
        targetValue = rowSlotHeight * selectedPrimaryIndex,
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.springSpec(),
        label = "drawer_selected_pill"
    )

    ModalDrawerSheet(
        modifier = Modifier.width(304.dp),
        drawerContainerColor = tokens.surface,
        drawerShape = RoundedCornerShape(topEnd = PulseRadius.Card, bottomEnd = PulseRadius.Card)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // Drawer Header Card (Place #1 of Signature Gradient: 135° #8B7CFF -> #3FE0C5)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(136.dp)
                    .clip(RoundedCornerShape(PulseRadius.Card))
                    .background(tokens.signatureGradientBrush(900f, 450f))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val wave1 = Path()
                    val wave2 = Path()
                    val steps = 40
                    for (i in 0..steps) {
                        val t = i.toFloat() / steps
                        val x = t * w
                        val y1 = h * 0.42f + sin(t * 2.2f * PI).toFloat() * h * 0.14f
                        val y2 = h * 0.56f + sin(t * 2.8f * PI + 1.2f).toFloat() * h * 0.10f
                        if (i == 0) {
                            wave1.moveTo(x, y1)
                            wave2.moveTo(x, y2)
                        } else {
                            wave1.lineTo(x, y1)
                            wave2.lineTo(x, y2)
                        }
                    }
                    drawPath(
                        path = wave1,
                        color = Color.White.copy(alpha = 0.28f),
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawPath(
                        path = wave2,
                        color = Color.White.copy(alpha = 0.16f),
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                ) {
                    Text(
                        text = "PulseWave",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "$totalTracksCount songs offline",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.86f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Primary Navigation Rows with sliding selected pill (accent 12%)
            Box(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .graphicsLayer {
                            translationY = with(density) { (pillOffsetY + 2.dp).toPx() }
                        }
                        .clip(RoundedCornerShape(PulseRadius.ListRow))
                        .background(tokens.accent.copy(alpha = 0.12f))
                )

                Column(modifier = Modifier.fillMaxWidth()) {
                    StaggeredDrawerRow(
                        index = 0,
                        isOpen = isOpen,
                        icon = Icons.Rounded.LibraryMusic,
                        label = "Music Library",
                        selected = selectedPrimaryIndex == 0,
                        testTag = "drawer_library",
                        onClick = { onSelectDestination(AppDestination.LIBRARY) }
                    )
                    StaggeredDrawerRow(
                        index = 1,
                        isOpen = isOpen,
                        icon = Icons.Rounded.CloudDownload,
                        label = "Download Songs",
                        badge = "y2mate",
                        badgeDelayMs = 80,
                        selected = selectedPrimaryIndex == 1,
                        testTag = "drawer_download_songs",
                        onClick = { onSelectDestination(AppDestination.PORTAL_DOWNLOADER) }
                    )
                    StaggeredDrawerRow(
                        index = 2,
                        isOpen = isOpen,
                        icon = Icons.Rounded.Equalizer,
                        label = "Equalizer & FX",
                        selected = selectedPrimaryIndex == 2,
                        testTag = "drawer_equalizer",
                        onClick = onOpenEqualizer
                    )
                    StaggeredDrawerRow(
                        index = 3,
                        isOpen = isOpen,
                        icon = Icons.Rounded.Favorite,
                        label = "Favorites",
                        badge = favoritesCount.takeIf { it > 0 }?.toString(),
                        selected = selectedPrimaryIndex == 3,
                        testTag = "drawer_favorites",
                        onClick = { onSelectDestination(AppDestination.FAVORITES) }
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = tokens.outline
            )

            StaggeredDrawerRow(
                index = 4,
                isOpen = isOpen,
                icon = Icons.Rounded.Refresh,
                iconRotationDeg = refreshRotation.value,
                label = "Rescan Device Audio",
                selected = false,
                testTag = "drawer_rescan",
                onClick = onRescanLibrary
            )
            StaggeredDrawerRow(
                index = 5,
                isOpen = isOpen,
                icon = Icons.Rounded.FolderOpen,
                label = "Import Audio Files",
                selected = false,
                testTag = "drawer_import",
                onClick = onImportAudioFiles
            )

            Spacer(modifier = Modifier.weight(1f))

            // Appearance Segmented Control (Dark / Light / Auto)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PulseRadius.MiniPlayer))
                    .background(tokens.surfaceRaised)
                    .padding(12.dp)
            ) {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.textPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))

                val modes = listOf(AppThemeMode.DARK, AppThemeMode.LIGHT, AppThemeMode.SYSTEM)
                val selectedIdx = modes.indexOf(themeMode).coerceAtLeast(0)

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(PulseRadius.Field))
                        .background(tokens.surface)
                        .padding(4.dp)
                ) {
                    val segmentWidth = maxWidth / 3f
                    val thumbOffset by animateDpAsState(
                        targetValue = segmentWidth * selectedIdx,
                        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.springSpec(),
                        label = "theme_segment_thumb"
                    )

                    Box(
                        modifier = Modifier
                            .width(segmentWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                translationX = with(density) { thumbOffset.toPx() }
                            }
                            .clip(RoundedCornerShape(PulseRadius.Badge))
                            .background(tokens.accent)
                    )

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        modes.forEach { mode ->
                            val isSelected = mode == themeMode
                            val labelColor by animateColorAsState(
                                targetValue = if (isSelected) Color.White else tokens.textSecondary,
                                animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                                label = "theme_seg_label"
                            )
                            var centerInRoot by remember { mutableStateOf(Offset.Zero) }
                            val icon = when (mode) {
                                AppThemeMode.DARK -> Icons.Rounded.DarkMode
                                AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                                AppThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                            }
                            val tag = when (mode) {
                                AppThemeMode.DARK -> "theme_dark_chip"
                                AppThemeMode.LIGHT -> "theme_light_chip"
                                AppThemeMode.SYSTEM -> "theme_system_chip"
                            }

                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .onGloballyPositioned { coords ->
                                        val pos = coords.positionInRoot()
                                        centerInRoot = Offset(
                                            pos.x + coords.size.width / 2f,
                                            pos.y + coords.size.height / 2f
                                        )
                                    }
                                    .clip(RoundedCornerShape(PulseRadius.Badge))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectTheme(mode, centerInRoot)
                                    }
                                    .testTag(tag),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = labelColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = labelColor,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StaggeredDrawerRow(
    index: Int,
    isOpen: Boolean,
    icon: ImageVector,
    iconRotationDeg: Float = 0f,
    label: String,
    badge: String? = null,
    badgeDelayMs: Int = 0,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current

    val rowProgress = remember { Animatable(1f) }
    val badgeAlpha = remember { Animatable(1f) }

    LaunchedEffect(isOpen) {
        if (isOpen) {
            if (reducedMotion || index >= 6) {
                rowProgress.snapTo(1f)
                badgeAlpha.snapTo(1f)
            } else {
                rowProgress.snapTo(0f)
                badgeAlpha.snapTo(0f)
                delay((index * 30).toLong())
                rowProgress.animateTo(1f, MotionTokens.standardTween(MotionTokens.Base))
                if (badge != null) {
                    if (badgeDelayMs > 0) delay(badgeDelayMs.toLong())
                    badgeAlpha.animateTo(1f, MotionTokens.standardTween(MotionTokens.Fast))
                } else {
                    badgeAlpha.snapTo(1f)
                }
            }
        }
    }

    val fgColor by animateColorAsState(
        targetValue = if (selected) tokens.accent else tokens.textPrimary,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "drawer_row_fg"
    )
    val iconColor by animateColorAsState(
        targetValue = if (selected) tokens.accent else tokens.textSecondary,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "drawer_row_icon"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer {
                alpha = rowProgress.value
                translationX = (1f - rowProgress.value) * (-12.dp.toPx())
            }
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.ListRow))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer { rotationZ = iconRotationDeg }
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = fgColor,
            modifier = Modifier.weight(1f),
            maxLines = 1
        )
        if (badge != null) {
            PulseBadgeChip(
                text = badge,
                modifier = Modifier.graphicsLayer { alpha = badgeAlpha.value }
            )
        }
    }
}
