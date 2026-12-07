package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import com.example.ui.nowplaying.CookieShape
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale
import com.example.ui.theme.ribbonBrush
import kotlinx.coroutines.delay
import kotlin.math.ceil

/**
 * Navigation Drawer:
 * - Dark: Night Glass canvas + top aurora glow; Light: Paper surfaceRaised + outline
 * - Header card: static 12-lobe cookie art (depth 0.07) + title + "{n} songs offline"
 * - Selected row pill matches tab pill (`surface` + `outline` light, `glassStrong` + `glassBorder` dark)
 * - Staggered row entrance, rotating refresh icon, Dark/Light/Auto appearance control
 */
@Composable
fun PulseSidebarDrawer(
    isOpen: Boolean,
    currentDestination: AppDestination,
    isEqualizerOpen: Boolean,
    isSettingsOpen: Boolean,
    isScanning: Boolean,
    themeMode: AppThemeMode,
    totalTracksCount: Int,
    favoritesCount: Int,
    onSelectDestination: (AppDestination) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSettings: () -> Unit,
    onRescanLibrary: () -> Unit,
    onImportAudioFiles: () -> Unit,
    onSelectTheme: (AppThemeMode, Offset) -> Unit
) {
    val tokens = PulseThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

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
        animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.tabSpringSpec(),
        label = "drawer_selected_pill"
    )

    val primaryPillAlpha by animateFloatAsState(
        targetValue = if (isSettingsOpen) 0f else 1f,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "drawer_primary_pill_alpha"
    )

    val drawerContainerColor = if (tokens.isDark) tokens.canvas else tokens.surfaceRaised
    val pillBg = if (tokens.isDark) tokens.glassStrong else tokens.surface
    val pillBorder = if (tokens.isDark) tokens.glassBorder else tokens.outline

    ModalDrawerSheet(
        modifier = Modifier.width(304.dp),
        drawerContainerColor = drawerContainerColor,
        drawerShape = RoundedCornerShape(topEnd = PulseRadius.Card, bottomEnd = PulseRadius.Card)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (tokens.isDark) {
                PulseSignatureGlowBackdrop(modifier = Modifier.fillMaxSize())
            }

            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                // Header glass/paper card with static 12-lobe cookie brand mark (depth 0.07)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PulseRadius.Card))
                        .background(if (tokens.isDark) tokens.glass else tokens.surface)
                        .border(1.dp, if (tokens.isDark) tokens.glassBorder else tokens.outline, RoundedCornerShape(PulseRadius.Card))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CookieShape(depthFraction = 0.07f))
                            .background(if (tokens.isDark) tokens.glassStrong else tokens.ink),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(26.dp)) {
                            val w = size.width
                            val h = size.height
                            val path = Path().apply {
                                moveTo(w * 0.06f, h * 0.50f)
                                cubicTo(w * 0.16f, h * 0.50f, w * 0.22f, h * 0.26f, w * 0.30f, h * 0.26f)
                                cubicTo(w * 0.38f, h * 0.26f, w * 0.42f, h * 0.74f, w * 0.50f, h * 0.74f)
                                cubicTo(w * 0.58f, h * 0.74f, w * 0.62f, h * 0.20f, w * 0.70f, h * 0.20f)
                                cubicTo(w * 0.78f, h * 0.20f, w * 0.82f, h * 0.64f, w * 0.90f, h * 0.64f)
                                cubicTo(w * 0.94f, h * 0.64f, w * 0.96f, h * 0.50f, w * 0.98f, h * 0.50f)
                            }
                            if (tokens.isDark) {
                                drawPath(
                                    path = path,
                                    brush = tokens.ribbonBrush(startX = 0f, endX = w),
                                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            } else {
                                drawPath(
                                    path = path,
                                    color = tokens.onInk,
                                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PulseWave",
                            style = PulseType.title,
                            color = tokens.textPrimary,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$totalTracksCount songs offline",
                            style = PulseType.caption,
                            color = tokens.textSecondary,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .graphicsLayer {
                                    alpha = primaryPillAlpha
                                    translationY = with(density) { (pillOffsetY + 2.dp).toPx() }
                                }
                                .clip(RoundedCornerShape(PulseRadius.Row))
                                .background(pillBg)
                                .border(1.dp, pillBorder, RoundedCornerShape(PulseRadius.Row))
                        )

                        Column(modifier = Modifier.fillMaxWidth()) {
                            StaggeredDrawerRow(
                                index = 0,
                                isOpen = isOpen,
                                icon = Icons.Rounded.LibraryMusic,
                                label = "Music library",
                                selected = !isSettingsOpen && selectedPrimaryIndex == 0,
                                testTag = "drawer_library",
                                onClick = { onSelectDestination(AppDestination.LIBRARY) }
                            )
                            StaggeredDrawerRow(
                                index = 1,
                                isOpen = isOpen,
                                icon = Icons.Rounded.CloudDownload,
                                label = "Download songs",
                                badge = "y2mate",
                                badgeDelayMs = 80,
                                selected = !isSettingsOpen && selectedPrimaryIndex == 1,
                                testTag = "drawer_download_songs",
                                onClick = { onSelectDestination(AppDestination.PORTAL_DOWNLOADER) }
                            )
                            StaggeredDrawerRow(
                                index = 2,
                                isOpen = isOpen,
                                icon = Icons.Rounded.Equalizer,
                                label = "Equalizer & FX",
                                selected = !isSettingsOpen && selectedPrimaryIndex == 2,
                                testTag = "drawer_equalizer",
                                onClick = onOpenEqualizer
                            )
                            StaggeredDrawerRow(
                                index = 3,
                                isOpen = isOpen,
                                icon = Icons.Rounded.Favorite,
                                label = "Favorites",
                                badge = favoritesCount.takeIf { it > 0 }?.toString(),
                                selected = !isSettingsOpen && selectedPrimaryIndex == 3,
                                testTag = "drawer_favorites",
                                onClick = { onSelectDestination(AppDestination.FAVORITES) }
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = tokens.outline
                    )

                    StaggeredDrawerRow(
                        index = 4,
                        isOpen = isOpen,
                        icon = Icons.Rounded.Refresh,
                        iconRotationDeg = refreshRotation.value,
                        label = "Rescan device audio",
                        selected = false,
                        testTag = "drawer_rescan",
                        onClick = onRescanLibrary
                    )
                    StaggeredDrawerRow(
                        index = 5,
                        isOpen = isOpen,
                        icon = Icons.Rounded.FolderOpen,
                        label = "Import audio files",
                        selected = false,
                        testTag = "drawer_import",
                        onClick = onImportAudioFiles
                    )
                    StaggeredDrawerRow(
                        index = 6,
                        isOpen = isOpen,
                        icon = Icons.Rounded.Settings,
                        label = "Settings",
                        selected = isSettingsOpen,
                        highlightPillWhenSelected = true,
                        testTag = "drawer_settings",
                        onClick = onOpenSettings
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Appearance Segmented Control (Dark / Light / Auto)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PulseRadius.Card))
                        .background(tokens.surface)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Appearance",
                        style = PulseType.label,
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
                            .background(if (tokens.isDark) tokens.canvas else tokens.surfaceRaised)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Field))
                            .padding(4.dp)
                    ) {
                        val segmentWidth = maxWidth / 3f
                        val thumbOffset by animateDpAsState(
                            targetValue = segmentWidth * selectedIdx,
                            animationSpec = if (reducedMotion) tween(MotionTokens.ReducedFade) else MotionTokens.tabSpringSpec(),
                            label = "theme_segment_thumb"
                        )

                        Box(
                            modifier = Modifier
                                .width(segmentWidth)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    translationX = with(density) { thumbOffset.toPx() }
                                }
                                .clip(RoundedCornerShape(PulseRadius.Chip))
                                .background(tokens.accent)
                        )

                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            modes.forEach { mode ->
                                val isSelected = mode == themeMode
                                val labelColor by animateColorAsState(
                                    targetValue = if (isSelected) tokens.onAccent else tokens.textSecondary,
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
                                        .clip(RoundedCornerShape(PulseRadius.Chip))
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
                                        style = PulseType.label,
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
    highlightPillWhenSelected: Boolean = false,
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
        targetValue = if (selected) {
            if (tokens.isDark) tokens.textPrimary else tokens.ink
        } else tokens.textPrimary,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "drawer_row_fg"
    )
    val iconColor by animateColorAsState(
        targetValue = if (selected) tokens.accent else tokens.textSecondary,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "drawer_row_icon"
    )
    val pillBg by animateColorAsState(
        targetValue = if (highlightPillWhenSelected && selected) {
            if (tokens.isDark) tokens.glassStrong else tokens.surface
        } else tokens.transparent,
        animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
        label = "drawer_row_pill"
    )
    val pillBorder = if (highlightPillWhenSelected && selected) {
        if (tokens.isDark) tokens.glassBorder else tokens.outline
    } else tokens.transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer {
                alpha = rowProgress.value
                translationX = (1f - rowProgress.value) * (-12.dp.toPx())
            }
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Row))
            .background(pillBg)
            .border(1.dp, pillBorder, RoundedCornerShape(PulseRadius.Row))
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
            style = PulseType.bodyStrong,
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
