package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.data.model.AudioTrack
import com.example.ui.AppDestination
import com.example.ui.brand.EncordeWordmark
import com.example.ui.nowplaying.CookieShape
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale
import kotlinx.coroutines.delay
import kotlin.math.ceil

/**
 * Navigation Drawer:
 * - Single scrollable LazyColumn (20dp horizontal padding, 8dp between rows, 20dp between sections,
 *   bottom content padding = nav bar inset + 24dp).
 * - Order: Header -> Primary nav -> 1dp divider -> Secondary actions -> Appearance -> Recently played.
 * - Live Recently Played strip fed from Room Flow with 64dp static-cookie art, "See all" action,
 *   and empty state copy.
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
    recentlyPlayedTracks: List<AudioTrack> = emptyList(),
    hasMiniPlayer: Boolean = false,
    onSelectDestination: (AppDestination) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSettings: () -> Unit,
    onRescanLibrary: () -> Unit,
    onImportAudioFiles: () -> Unit,
    onPlayRecentTrack: (AudioTrack) -> Unit = {},
    onSeeAllRecentlyPlayed: () -> Unit = {},
    onSelectTheme: (AppThemeMode, Offset) -> Unit
) {
    val tokens = EncordeThemeTokens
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
        currentDestination == AppDestination.HISTORY -> 4
        else -> 0
    }
    val rowHeight = 48.dp
    val rowGap = 8.dp
    val rowSlotHeight = rowHeight + rowGap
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
    val dividerColor = if (tokens.isDark) tokens.glassBorder else tokens.outline
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomClearance = navBarBottom + 24.dp
    val recentCookieShape = remember { CookieShape(depthFraction = 0.07f) }

    ModalDrawerSheet(
        modifier = Modifier.width(304.dp),
        drawerContainerColor = drawerContainerColor,
        drawerShape = RoundedCornerShape(topEnd = PulseRadius.Card, bottomEnd = PulseRadius.Card)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (tokens.isDark) {
                PulseSignatureGlowBackdrop(modifier = Modifier.fillMaxSize())
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .testTag("drawer_list"),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 16.dp,
                    bottom = bottomClearance
                ),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // 1. Header card
                item(key = "drawer_header", contentType = "drawer_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PulseRadius.Card))
                            .background(if (tokens.isDark) tokens.glass else tokens.surface)
                            .border(
                                1.dp,
                                if (tokens.isDark) tokens.glassBorder else tokens.outline,
                                RoundedCornerShape(PulseRadius.Card)
                            )
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(
                                id = if (tokens.isDark) R.drawable.ic_mark_dark else R.drawable.ic_mark_light
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(48.dp)
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            EncordeWordmark(height = 24.dp)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "$totalTracksCount songs offline",
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }

                // 2. Primary navigation group with sliding pill (8dp between rows)
                item(key = "drawer_primary_nav", contentType = "drawer_nav_group") {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .graphicsLayer {
                                    alpha = primaryPillAlpha
                                    translationY = with(density) { pillOffsetY.toPx() }
                                }
                                .clip(RoundedCornerShape(PulseRadius.Row))
                                .background(pillBg)
                                .border(1.dp, pillBorder, RoundedCornerShape(PulseRadius.Row))
                        )

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(rowGap)
                        ) {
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
                            StaggeredDrawerRow(
                                index = 4,
                                isOpen = isOpen,
                                icon = Icons.Rounded.History,
                                label = "History",
                                selected = !isSettingsOpen && selectedPrimaryIndex == 4,
                                testTag = "drawer_history",
                                onClick = { onSelectDestination(AppDestination.HISTORY) }
                            )
                        }
                    }
                }

                // 3. 1dp Divider
                item(key = "drawer_divider", contentType = "drawer_divider") {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = dividerColor
                    )
                }

                // 4. Secondary actions (8dp between rows)
                item(key = "drawer_secondary_nav", contentType = "drawer_secondary_group") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(rowGap)
                    ) {
                        StaggeredDrawerRow(
                            index = 5,
                            isOpen = isOpen,
                            icon = Icons.Rounded.Refresh,
                            iconRotationDeg = refreshRotation.value,
                            label = "Rescan device audio",
                            selected = false,
                            testTag = "drawer_rescan",
                            onClick = onRescanLibrary
                        )
                        StaggeredDrawerRow(
                            index = 6,
                            isOpen = isOpen,
                            icon = Icons.Rounded.FolderOpen,
                            label = "Import audio files",
                            selected = false,
                            testTag = "drawer_import",
                            onClick = onImportAudioFiles
                        )
                        StaggeredDrawerRow(
                            index = 7,
                            isOpen = isOpen,
                            icon = Icons.Rounded.Settings,
                            label = "Settings",
                            selected = isSettingsOpen,
                            highlightPillWhenSelected = true,
                            testTag = "drawer_settings",
                            onClick = onOpenSettings
                        )
                    }
                }

                // 5. Appearance Segmented Control (Dark / Light / Auto)
                item(key = "drawer_appearance", contentType = "drawer_appearance") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PulseRadius.Card))
                            .background(if (tokens.isDark) tokens.glass else tokens.surface)
                            .border(
                                1.dp,
                                if (tokens.isDark) tokens.glassBorder else tokens.outline,
                                RoundedCornerShape(PulseRadius.Card)
                            )
                            .padding(12.dp)
                            .testTag("drawer_appearance_card")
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
                                .border(1.dp, dividerColor, RoundedCornerShape(PulseRadius.Field))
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
                                    .background(if (tokens.isDark) tokens.accent else tokens.ink)
                            )

                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                modes.forEach { mode ->
                                    val isSelected = mode == themeMode
                                    val activeFg = if (tokens.isDark) tokens.onAccent else tokens.onInk
                                    val labelColor by animateColorAsState(
                                        targetValue = if (isSelected) activeFg else tokens.textSecondary,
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

                // 6. Recently played (live Room Flow, 64dp static-cookie art, "See all", empty state)
                item(key = "drawer_recently_played", contentType = "drawer_recent_strip") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drawer_recently_played"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Recently played",
                                style = PulseType.label,
                                color = tokens.textSecondary
                            )
                            Text(
                                text = "See all",
                                style = PulseType.label,
                                color = if (tokens.isDark) tokens.accent else tokens.ink,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(PulseRadius.Chip))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSeeAllRecentlyPlayed()
                                    }
                                    .minimumInteractiveComponentSize()
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("drawer_recent_see_all")
                            )
                        }

                        if (recentlyPlayedTracks.isEmpty()) {
                            Text(
                                text = "Songs you play will appear here.",
                                style = PulseType.caption,
                                color = tokens.textTertiary,
                                modifier = Modifier.testTag("drawer_recent_empty")
                            )
                        } else {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) {
                                items(
                                    items = recentlyPlayedTracks.take(8),
                                    key = { "drawer_recent_${it.contentUri}" },
                                    contentType = { "drawer_recent_cookie" }
                                ) { track ->
                                    Column(
                                        modifier = Modifier
                                            .width(64.dp)
                                            .pressScale()
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onPlayRecentTrack(track)
                                            },
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        AlbumArtThumb(
                                            albumArtUri = track.albumArtUri,
                                            size = 64.dp,
                                            trackUri = track.contentUri,
                                            title = track.displayTitle,
                                            preferCropped = true,
                                            clipShape = recentCookieShape
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = track.displayTitle,
                                            style = PulseType.caption,
                                            color = tokens.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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
    val tokens = EncordeThemeTokens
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
            .height(48.dp)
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
