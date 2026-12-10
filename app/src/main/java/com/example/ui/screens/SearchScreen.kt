package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs
import com.example.data.model.AlbumGroup
import com.example.data.model.ArtistGroup
import com.example.data.model.AudioTrack
import com.example.data.model.FolderGroup
import com.example.data.model.PlaylistWithTracks
import com.example.data.search.SearchEngine
import com.example.data.search.SearchFilter
import com.example.data.search.SearchResults
import com.example.data.search.SearchTopResult
import com.example.ui.components.AlbumArtThumb
import com.example.ui.components.LazyListFastScrollerOverlay
import com.example.ui.components.TopBarScrollBorder
import com.example.ui.components.TrackListItem
import com.example.ui.components.encordeAnimateItem
import com.example.ui.components.fastScrollInitial
import com.example.ui.components.formatDuration
import com.example.ui.nowplaying.CookieShape
import com.example.ui.nowplaying.MiniRibbonIndicator
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.pressScale

/**
 * Stable single-instance search input field that owns local [TextFieldValue] state to preserve IME
 * composition and selection, requests focus once on mount, and debounces updates to the ViewModel
 * without ever writing ViewModel state back mid-typing.
 */
@Composable
internal fun SearchInputField(
    initialQuery: String,
    externalQueryCommand: Pair<Int, String>?,
    onDebouncedQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val focusRequester = remember { FocusRequester() }
    var textFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = initialQuery,
                selection = TextRange(initialQuery.length)
            )
        )
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(externalQueryCommand?.first) {
        if (externalQueryCommand != null) {
            val externalText = externalQueryCommand.second
            if (textFieldValue.text != externalText) {
                textFieldValue = TextFieldValue(
                    text = externalText,
                    selection = TextRange(externalText.length)
                )
            }
        }
    }

    LaunchedEffect(textFieldValue.text) {
        val currentText = textFieldValue.text
        if (currentText.isEmpty()) {
            onDebouncedQueryChange("")
        } else {
            delay(80L)
            onDebouncedQueryChange(currentText)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PulseRadius.Field))
            .background(tokens.surfaceRaised)
            .border(1.dp, tokens.outlineStrong, RoundedCornerShape(PulseRadius.Field))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = tokens.accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (textFieldValue.text.isEmpty()) {
                Text(
                    text = "Search songs, artists, albums, folders",
                    style = PulseType.body,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = textFieldValue,
                onValueChange = { next -> textFieldValue = next },
                textStyle = PulseType.body.copy(color = tokens.textPrimary),
                cursorBrush = SolidColor(tokens.accent),
                singleLine = true,
                enabled = true,
                readOnly = false,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { onSubmitSearch(textFieldValue.text) }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("search_input")
            )
        }
        if (textFieldValue.text.isNotEmpty()) {
            IconButton(
                onClick = {
                    textFieldValue = TextFieldValue("")
                    onDebouncedQueryChange("")
                },
                modifier = Modifier
                    .size(24.dp)
                    .testTag("search_clear_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear search",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Section 11 Search Screen:
 * - Before typing: Recent searches (last 8; tap, X to remove, "Clear") + Recently played cookie row.
 * - While typing: Filter chips (All · Songs · Artists · Albums · Folders · Playlists, 150ms crossfade).
 * - Grouped results with headings & "See all": Top result card with play button, Songs (5),
 *   Artists (4, round initials avatar + song count), Albums (4), Folders (3), Playlists (3).
 * - Matched characters highlighted (`bodyStrong` + primary; rest secondary).
 * - No results: "No matches for “{query}”." + "Check the spelling or try an artist or album name."
 *   + "Rescan device audio" text button.
 * - Hides keyboard ONLY on real user vertical drag gesture past threshold; stable keys throughout.
 */
@Composable
fun SearchScreen(
    query: String,
    results: SearchResults,
    activeFilter: SearchFilter,
    recentSearches: List<String>,
    recentlyPlayedTracks: List<AudioTrack>,
    playCountByUri: Map<String, Int> = emptyMap(),
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onSelectFilter: (SearchFilter) -> Unit,
    onSelectRecentSearch: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onPlaySongFromSearch: (AudioTrack, List<AudioTrack>) -> Unit,
    onPlayRecentTrack: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit,
    onOpenArtist: (ArtistGroup) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenFolder: (FolderGroup) -> Unit,
    onOpenPlaylist: (PlaylistWithTracks) -> Unit,
    onRescanAudio: () -> Unit,
    onScrolledChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val bottomPad = if (hasMiniPlayer) 96.dp else 24.dp

    val dragDismissThresholdPx = remember(density) { with(density) { 24.dp.toPx() } }
    var dragAccumPx by remember { mutableFloatStateOf(0f) }
    var dismissedThisDrag by remember { mutableStateOf(false) }
    val dragDismissKeyboardConnection = remember(keyboardController, dragDismissThresholdPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    val deltaY = abs(available.y)
                    if (!dismissedThisDrag && deltaY > 0f) {
                        dragAccumPx += deltaY
                        if (dragAccumPx >= dragDismissThresholdPx) {
                            dismissedThisDrag = true
                            keyboardController?.hide()
                        }
                    }
                } else {
                    dragAccumPx = 0f
                    dismissedThisDrag = false
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                dragAccumPx = 0f
                dismissedThisDrag = false
                return Velocity.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .nestedScroll(dragDismissKeyboardConnection)
    ) {
        if (query.isBlank()) {
            val preTypeListState = rememberLazyListState()
            val preTypeScrolled by remember(preTypeListState) {
                derivedStateOf {
                    preTypeListState.firstVisibleItemIndex > 0 || preTypeListState.firstVisibleItemScrollOffset > 0
                }
            }
            LaunchedEffect(preTypeScrolled) {
                onScrolledChanged(preTypeScrolled)
            }

            LazyColumn(
                state = preTypeListState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("search_empty_query_list"),
                contentPadding = PaddingValues(
                    start = PulseSpace.Screen,
                    end = PulseSpace.Screen,
                    top = 12.dp,
                    bottom = bottomPad
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            if (recentSearches.isNotEmpty()) {
                item(key = "recent_searches_header", contentType = "search_section_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recent searches",
                            style = PulseType.heading,
                            color = tokens.textPrimary
                        )
                        TextButton(
                            onClick = onClearRecentSearches,
                            modifier = Modifier.testTag("clear_recent_searches_button")
                        ) {
                            Text("Clear", style = PulseType.label, color = tokens.accent)
                        }
                    }
                }

                items(
                    items = recentSearches.take(8),
                    key = { "recent_q_$it" },
                    contentType = { "recent_search_row" }
                ) { recent ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PulseRadius.Row))
                            .background(tokens.surface)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
                            .clickable {
                                keyboardController?.hide()
                                onSelectRecentSearch(recent)
                            }
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = tokens.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = recent,
                            style = PulseType.body,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onRemoveRecentSearch(recent) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Remove $recent",
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (recentlyPlayedTracks.isNotEmpty()) {
                item(key = "search_recent_played_section", contentType = "search_recent_played") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Recently played",
                            style = PulseType.heading,
                            color = tokens.textPrimary
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp)
                        ) {
                            items(
                                items = recentlyPlayedTracks.take(10),
                                key = { "search_rp_${it.contentUri}" },
                                contentType = { "recent_played_cookie" }
                            ) { track ->
                                Column(
                                    modifier = Modifier
                                        .width(72.dp)
                                        .pressScale()
                                        .clickable {
                                            keyboardController?.hide()
                                            onPlayRecentTrack(track)
                                        },
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    AlbumArtThumb(
                                        albumArtUri = track.albumArtUri,
                                        size = 64.dp,
                                        trackUri = track.contentUri,
                                        title = track.title,
                                        clipShape = CookieShape(depthFraction = 0.07f)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = track.title,
                                        style = PulseType.caption,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = track.artist,
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (recentSearches.isEmpty() && recentlyPlayedTracks.isEmpty()) {
                item(key = "search_intro_hint", contentType = "search_empty_hint") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = tokens.textTertiary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Find songs, artists, albums, folders, or playlists",
                            style = PulseType.body,
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
        return@Box
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Filter chips (All · Songs · Artists · Albums · Folders · Playlists, tab pill style)
        SearchFilterChipsRow(
            activeFilter = activeFilter,
            onSelectFilter = onSelectFilter
        )

        AnimatedContent(
            targetState = activeFilter,
            transitionSpec = {
                val dur = if (reducedMotion) MotionTokens.ReducedFade else 150
                fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
            },
            modifier = Modifier.weight(1f),
            label = "search_filter_crossfade"
        ) { filter ->
            val hasResultsForFilter = when (filter) {
                SearchFilter.ALL -> !results.isEmpty
                SearchFilter.SONGS -> results.songs.isNotEmpty()
                SearchFilter.ARTISTS -> results.artists.isNotEmpty()
                SearchFilter.ALBUMS -> results.albums.isNotEmpty()
                SearchFilter.FOLDERS -> results.folders.isNotEmpty()
                SearchFilter.PLAYLISTS -> results.playlists.isNotEmpty()
            }

            if (!hasResultsForFilter) {
                LaunchedEffect(filter) {
                    onScrolledChanged(false)
                }
                SearchNoResultsView(
                    query = query.trim(),
                    onRescanAudio = onRescanAudio
                )
            } else {
                val resultsListState = rememberLazyListState()
                val resultsScrolled by remember(resultsListState) {
                    derivedStateOf {
                        resultsListState.firstVisibleItemIndex > 0 || resultsListState.firstVisibleItemScrollOffset > 0
                    }
                }
                LaunchedEffect(resultsScrolled) {
                    onScrolledChanged(resultsScrolled)
                }

                LazyColumn(
                    state = resultsListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("search_results_list"),
                    contentPadding = PaddingValues(
                        start = PulseSpace.Screen,
                        end = PulseSpace.Screen,
                        top = 8.dp,
                        bottom = bottomPad
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 1. Top result card (All view)
                    if (filter == SearchFilter.ALL && results.topResult != null) {
                        item(key = "top_result_heading", contentType = "search_section_header") {
                            Text(
                                text = "Top result",
                                style = PulseType.heading,
                                color = tokens.textPrimary,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                            )
                        }
                        item(key = "top_result_card", contentType = "search_top_result") {
                            TopResultCard(
                                topResult = results.topResult,
                                query = query,
                                onPlaySong = { track ->
                                    keyboardController?.hide()
                                    onPlaySongFromSearch(track, results.songs.ifEmpty { listOf(track) })
                                },
                                onPlayCollection = { tracks ->
                                    keyboardController?.hide()
                                    tracks.firstOrNull()?.let { first ->
                                        onPlaySongFromSearch(first, tracks)
                                    }
                                },
                                onOpenArtist = {
                                    keyboardController?.hide()
                                    onOpenArtist(it)
                                },
                                onOpenAlbum = {
                                    keyboardController?.hide()
                                    onOpenAlbum(it)
                                },
                                onOpenFolder = {
                                    keyboardController?.hide()
                                    onOpenFolder(it)
                                },
                                onOpenPlaylist = {
                                    keyboardController?.hide()
                                    onOpenPlaylist(it)
                                }
                            )
                        }
                    }

                    // 2. Songs (5 in All, full list in Songs filter)
                    if ((filter == SearchFilter.ALL || filter == SearchFilter.SONGS) && results.songs.isNotEmpty()) {
                        val visibleSongs = if (filter == SearchFilter.ALL) results.songs.take(5) else results.songs
                        item(key = "songs_section_header", contentType = "search_section_header") {
                            SearchSectionHeader(
                                title = "Songs",
                                showSeeAll = filter == SearchFilter.ALL && results.songs.size > 5,
                                onSeeAll = { onSelectFilter(SearchFilter.SONGS) }
                            )
                        }
                        itemsIndexed(
                            items = visibleSongs,
                            key = { _, track -> "search_song_${track.contentUri}" },
                            contentType = { _, _ -> "search_song_row" }
                        ) { _, track ->
                            val rowPlayCount = playCountByUri[
                                com.example.data.model.canonicalContentUri(track.contentUri)
                            ] ?: playCountByUri[track.contentUri] ?: 0
                            SearchSongRow(
                                track = track,
                                query = query,
                                playCount = rowPlayCount,
                                isCurrentTrack = track.contentUri == currentTrackUri,
                                isPlaying = isPlaying,
                                onClick = {
                                    keyboardController?.hide()
                                    onPlaySongFromSearch(track, results.songs)
                                },
                                onOpenMenu = {
                                    keyboardController?.hide()
                                    onOpenTrackMenu(track)
                                }
                            )
                        }
                    }

                    // 3. Artists (4 in All, full list in Artists filter)
                    if ((filter == SearchFilter.ALL || filter == SearchFilter.ARTISTS) && results.artists.isNotEmpty()) {
                        val visibleArtists = if (filter == SearchFilter.ALL) results.artists.take(4) else results.artists
                        item(key = "artists_section_header", contentType = "search_section_header") {
                            SearchSectionHeader(
                                title = "Artists",
                                showSeeAll = filter == SearchFilter.ALL && results.artists.size > 4,
                                onSeeAll = { onSelectFilter(SearchFilter.ARTISTS) }
                            )
                        }
                        items(
                            items = visibleArtists,
                            key = { "search_artist_${it.name}" },
                            contentType = { "search_artist_row" }
                        ) { artist ->
                            SearchArtistRow(
                                artist = artist,
                                query = query,
                                onClick = {
                                    keyboardController?.hide()
                                    onOpenArtist(artist)
                                }
                            )
                        }
                    }

                    // 4. Albums (4 in All, full list in Albums filter)
                    if ((filter == SearchFilter.ALL || filter == SearchFilter.ALBUMS) && results.albums.isNotEmpty()) {
                        val visibleAlbums = if (filter == SearchFilter.ALL) results.albums.take(4) else results.albums
                        item(key = "albums_section_header", contentType = "search_section_header") {
                            SearchSectionHeader(
                                title = "Albums",
                                showSeeAll = filter == SearchFilter.ALL && results.albums.size > 4,
                                onSeeAll = { onSelectFilter(SearchFilter.ALBUMS) }
                            )
                        }
                        items(
                            items = visibleAlbums,
                            key = { "search_album_${it.name}" },
                            contentType = { "search_album_row" }
                        ) { album ->
                            SearchAlbumRow(
                                album = album,
                                query = query,
                                onClick = {
                                    keyboardController?.hide()
                                    onOpenAlbum(album)
                                }
                            )
                        }
                    }

                    // 5. Folders (3 in All, full list in Folders filter)
                    if ((filter == SearchFilter.ALL || filter == SearchFilter.FOLDERS) && results.folders.isNotEmpty()) {
                        val visibleFolders = if (filter == SearchFilter.ALL) results.folders.take(3) else results.folders
                        item(key = "folders_section_header", contentType = "search_section_header") {
                            SearchSectionHeader(
                                title = "Folders",
                                showSeeAll = filter == SearchFilter.ALL && results.folders.size > 3,
                                onSeeAll = { onSelectFilter(SearchFilter.FOLDERS) }
                            )
                        }
                        items(
                            items = visibleFolders,
                            key = { "search_folder_${it.folderName}" },
                            contentType = { "search_folder_row" }
                        ) { folder ->
                            SearchFolderRow(
                                folder = folder,
                                query = query,
                                onClick = {
                                    keyboardController?.hide()
                                    onOpenFolder(folder)
                                }
                            )
                        }
                    }

                    // 6. Playlists (3 in All, full list in Playlists filter)
                    if ((filter == SearchFilter.ALL || filter == SearchFilter.PLAYLISTS) && results.playlists.isNotEmpty()) {
                        val visiblePlaylists = if (filter == SearchFilter.ALL) results.playlists.take(3) else results.playlists
                        item(key = "playlists_section_header", contentType = "search_section_header") {
                            SearchSectionHeader(
                                title = "Playlists",
                                showSeeAll = filter == SearchFilter.ALL && results.playlists.size > 3,
                                onSeeAll = { onSelectFilter(SearchFilter.PLAYLISTS) }
                            )
                        }
                        items(
                            items = visiblePlaylists,
                            key = { "search_playlist_${it.id}" },
                            contentType = { "search_playlist_row" }
                        ) { playlist ->
                            SearchPlaylistRow(
                                playlist = playlist,
                                query = query,
                                onClick = {
                                    keyboardController?.hide()
                                    onOpenPlaylist(playlist)
                                }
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
private fun SearchFilterChipsRow(
    activeFilter: SearchFilter,
    onSelectFilter: (SearchFilter) -> Unit
) {
    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentPadding = PaddingValues(horizontal = PulseSpace.Screen),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(
            items = SearchFilter.entries,
            key = { it.name },
            contentType = { "search_filter_chip" }
        ) { filter ->
            val selected = filter == activeFilter
            val bg by animateColorAsState(
                targetValue = if (selected) {
                    if (tokens.isDark) tokens.glassStrong else tokens.surface
                } else tokens.transparent,
                animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                label = "search_chip_bg"
            )
            val borderColor by animateColorAsState(
                targetValue = if (selected) {
                    if (tokens.isDark) tokens.glassBorder else tokens.outlineStrong
                } else tokens.outline,
                animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                label = "search_chip_border"
            )
            val textColor by animateColorAsState(
                targetValue = if (selected) tokens.textPrimary else tokens.textSecondary,
                animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                label = "search_chip_fg"
            )

            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(bg)
                    .border(1.dp, borderColor, RoundedCornerShape(19.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectFilter(filter)
                    }
                    .padding(horizontal = 14.dp)
                    .testTag("search_filter_${filter.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = filter.label,
                    style = PulseType.label,
                    color = textColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SearchSectionHeader(
    title: String,
    showSeeAll: Boolean,
    onSeeAll: () -> Unit
) {
    val tokens = EncordeThemeTokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = PulseType.heading,
            color = tokens.textPrimary
        )
        if (showSeeAll) {
            TextButton(onClick = onSeeAll) {
                Text("See all", style = PulseType.label, color = tokens.accent)
            }
        }
    }
}

@Composable
private fun TopResultCard(
    topResult: SearchTopResult,
    query: String,
    onPlaySong: (AudioTrack) -> Unit,
    onPlayCollection: (List<AudioTrack>) -> Unit,
    onOpenArtist: (ArtistGroup) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenFolder: (FolderGroup) -> Unit,
    onOpenPlaylist: (PlaylistWithTracks) -> Unit
) {
    val tokens = EncordeThemeTokens
    val title: String
    val subtitle: String
    val badge: String
    val artUri: String?
    val trackUri: String?
    val onCardClick: () -> Unit
    val onPlayClick: () -> Unit

    when (topResult) {
        is SearchTopResult.Song -> {
            title = topResult.track.title
            subtitle = "${topResult.track.artist}  •  ${formatDuration(topResult.track.durationMs)}"
            badge = "Song"
            artUri = topResult.track.albumArtUri
            trackUri = topResult.track.contentUri
            onCardClick = { onPlaySong(topResult.track) }
            onPlayClick = { onPlaySong(topResult.track) }
        }
        is SearchTopResult.Artist -> {
            title = topResult.group.name
            val c = topResult.group.tracks.size
            subtitle = "$c ${if (c == 1) "song" else "songs"}"
            badge = "Artist"
            artUri = topResult.group.tracks.firstOrNull()?.albumArtUri
            trackUri = topResult.group.tracks.firstOrNull()?.contentUri
            onCardClick = { onOpenArtist(topResult.group) }
            onPlayClick = { onPlayCollection(topResult.group.tracks) }
        }
        is SearchTopResult.Album -> {
            title = topResult.group.name
            subtitle = "${topResult.group.artist}  •  ${topResult.group.tracks.size} songs"
            badge = "Album"
            artUri = topResult.group.albumArtUri
            trackUri = topResult.group.tracks.firstOrNull()?.contentUri
            onCardClick = { onOpenAlbum(topResult.group) }
            onPlayClick = { onPlayCollection(topResult.group.tracks) }
        }
        is SearchTopResult.Folder -> {
            title = topResult.group.folderName
            subtitle = "${topResult.group.tracks.size} audio files"
            badge = "Folder"
            artUri = topResult.group.tracks.firstOrNull()?.albumArtUri
            trackUri = topResult.group.tracks.firstOrNull()?.contentUri
            onCardClick = { onOpenFolder(topResult.group) }
            onPlayClick = { onPlayCollection(topResult.group.tracks) }
        }
        is SearchTopResult.Playlist -> {
            title = topResult.playlist.name
            subtitle = "${topResult.playlist.tracks.size} songs"
            badge = "Playlist"
            artUri = topResult.playlist.tracks.firstOrNull()?.albumArtUri
            trackUri = topResult.playlist.tracks.firstOrNull()?.contentUri
            onCardClick = { onOpenPlaylist(topResult.playlist) }
            onPlayClick = { onPlayCollection(topResult.playlist.tracks) }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Card))
            .background(tokens.surface)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
            .clickable(onClick = onCardClick)
            .padding(14.dp)
            .testTag("search_top_result_card"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (topResult is SearchTopResult.Artist) {
            ArtistInitialsAvatar(name = title, sizeDp = 56)
        } else {
            AlbumArtThumb(
                albumArtUri = artUri,
                size = 56.dp,
                cornerRadius = PulseRadius.Thumb,
                trackUri = trackUri,
                title = title
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = badge,
                style = PulseType.caption,
                color = tokens.accent
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = rememberHighlightedText(title, query),
                style = PulseType.heading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = PulseType.caption,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        IconButton(
            onClick = onPlayClick,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("search_top_result_play")
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(tokens.accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play $title",
                    tint = tokens.onAccent,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchSongRow(
    track: AudioTrack,
    query: String,
    playCount: Int = 0,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onOpenMenu: () -> Unit
) {
    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    val playCountCaption = remember(playCount) {
        com.example.data.model.formatPlayCountCaption(playCount)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Row))
            .background(if (isCurrentTrack) tokens.surface else tokens.transparent)
            .combinedClickable(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onOpenMenu()
                }
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AlbumArtThumb(
            albumArtUri = track.albumArtUri,
            size = 44.dp,
            cornerRadius = PulseRadius.Thumb,
            trackUri = track.contentUri,
            title = track.title
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rememberHighlightedText(track.title, query),
                style = PulseType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = rememberHighlightedText(track.artist, query),
                style = PulseType.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isCurrentTrack) {
                MiniRibbonIndicator(isPlaying = isPlaying, modifier = Modifier.padding(end = 2.dp))
            }
            Text(
                text = formatDuration(track.durationMs),
                style = PulseType.tabularCaption,
                color = tokens.textSecondary
            )
            if (playCountCaption != null) {
                Text(
                    text = playCountCaption,
                    style = PulseType.caption,
                    color = tokens.textSecondary,
                    maxLines = 1
                )
            }
        }
        IconButton(
            onClick = onOpenMenu,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Song actions",
                tint = tokens.textSecondary
            )
        }
    }
}

@Composable
private fun SearchArtistRow(
    artist: ArtistGroup,
    query: String,
    onClick: () -> Unit
) {
    val tokens = EncordeThemeTokens
    val count = artist.tracks.size
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Row))
            .background(tokens.surface)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtistInitialsAvatar(name = artist.name, sizeDp = 44)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rememberHighlightedText(artist.name, query),
                style = PulseType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$count ${if (count == 1) "song" else "songs"}",
                style = PulseType.caption,
                color = tokens.textSecondary
            )
        }
    }
}

@Composable
private fun ArtistInitialsAvatar(name: String, sizeDp: Int) {
    val tokens = EncordeThemeTokens
    val initials = remember(name) {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        when {
            parts.size >= 2 -> "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "?"
        }
    }
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(if (tokens.isDark) tokens.glassStrong else tokens.surfaceRaised)
            .border(1.dp, tokens.outline, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            style = PulseType.bodyStrong,
            color = tokens.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun SearchAlbumRow(
    album: AlbumGroup,
    query: String,
    onClick: () -> Unit
) {
    val tokens = EncordeThemeTokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Row))
            .background(tokens.surface)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (album.tracks.isNotEmpty()) {
            AlbumArtThumb(
                albumArtUri = album.albumArtUri,
                size = 44.dp,
                cornerRadius = PulseRadius.Thumb,
                trackUri = album.tracks.first().contentUri,
                title = album.name
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(PulseRadius.Thumb))
                    .background(tokens.surfaceRaised),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Album, contentDescription = null, tint = tokens.accent)
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rememberHighlightedText(album.name, query),
                style = PulseType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${album.artist}  •  ${album.tracks.size} ${if (album.tracks.size == 1) "song" else "songs"}",
                style = PulseType.caption,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SearchFolderRow(
    folder: FolderGroup,
    query: String,
    onClick: () -> Unit
) {
    val tokens = EncordeThemeTokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Row))
            .background(tokens.surface)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(PulseRadius.Thumb))
                .background(tokens.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Folder, contentDescription = null, tint = tokens.accent)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rememberHighlightedText(folder.folderName, query),
                style = PulseType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${folder.tracks.size} ${if (folder.tracks.size == 1) "song" else "songs"}",
                style = PulseType.caption,
                color = tokens.textSecondary
            )
        }
    }
}

@Composable
private fun SearchPlaylistRow(
    playlist: PlaylistWithTracks,
    query: String,
    onClick: () -> Unit
) {
    val tokens = EncordeThemeTokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale()
            .clip(RoundedCornerShape(PulseRadius.Row))
            .background(tokens.surface)
            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Row))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(PulseRadius.Thumb))
                .background(tokens.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = tokens.accent)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = rememberHighlightedText(playlist.name, query),
                style = PulseType.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${playlist.tracks.size} ${if (playlist.tracks.size == 1) "song" else "songs"}",
                style = PulseType.caption,
                color = tokens.textSecondary
            )
        }
    }
}

@Composable
private fun SearchNoResultsView(
    query: String,
    onRescanAudio: () -> Unit
) {
    val tokens = EncordeThemeTokens
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .testTag("search_no_results"),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = tokens.textTertiary,
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "No matches for “$query”.",
                style = PulseType.heading,
                color = tokens.textPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Check the spelling or try an artist or album name.",
                style = PulseType.body,
                color = tokens.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(14.dp))
            TextButton(
                onClick = onRescanAudio,
                modifier = Modifier.testTag("search_rescan_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = tokens.accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Rescan device audio", style = PulseType.bodyStrong, color = tokens.accent)
            }
        }
    }
}

/**
 * Highlights matched characters in `bodyStrong` (SemiBold) + `textPrimary`; unmatched text uses `textSecondary`.
 */
@Composable
private fun rememberHighlightedText(
    text: String,
    query: String
): AnnotatedString {
    val tokens = EncordeThemeTokens
    val ranges = remember(text, query) { SearchEngine.findHighlightRanges(text, query) }
    return remember(text, ranges, tokens.textPrimary, tokens.textSecondary) {
        if (ranges.isEmpty()) {
            buildAnnotatedString {
                pushStyle(SpanStyle(color = tokens.textPrimary, fontWeight = FontWeight.Medium))
                append(text)
                pop()
            }
        } else {
            buildAnnotatedString {
                var cursor = 0
                for (range in ranges) {
                    val start = range.first.coerceIn(cursor, text.length)
                    val end = (range.last + 1).coerceIn(start, text.length)
                    if (start > cursor) {
                        pushStyle(SpanStyle(color = tokens.textSecondary, fontWeight = FontWeight.Normal))
                        append(text.substring(cursor, start))
                        pop()
                    }
                    if (end > start) {
                        pushStyle(SpanStyle(color = tokens.textPrimary, fontWeight = FontWeight.SemiBold))
                        append(text.substring(start, end))
                        pop()
                    }
                    cursor = end
                }
                if (cursor < text.length) {
                    pushStyle(SpanStyle(color = tokens.textSecondary, fontWeight = FontWeight.Normal))
                    append(text.substring(cursor))
                    pop()
                }
            }
        }
    }
}

/**
 * Artist detail screen opened from Search artist rows or top result card.
 */
@Composable
fun ArtistDetailScreen(
    artistName: String,
    tracks: List<AudioTrack>,
    playCountByUri: Map<String, Int> = emptyMap(),
    currentTrackUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (AudioTrack, List<AudioTrack>, String) -> Unit,
    onPlayAll: (List<AudioTrack>, String) -> Unit,
    onShuffle: (List<AudioTrack>, String) -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onOpenTrackMenu: (AudioTrack) -> Unit
) {
    BackHandler(onBack = onBack)
    val tokens = EncordeThemeTokens
    val haptic = LocalHapticFeedback.current
    val bottomPad = if (hasMiniPlayer) 96.dp else 24.dp
    val listState = rememberLazyListState()
    val isScrolled by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        if (tokens.isDark) {
            PulseSignatureGlowBackdrop()
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .pressScale()
                        .testTag("artist_detail_back")
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (tokens.isDark) tokens.glass else tokens.surfaceRaised)
                            .border(
                                1.dp,
                                if (tokens.isDark) tokens.glassBorder else tokens.outline,
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                ArtistInitialsAvatar(name = artistName, sizeDp = 42)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = artistName,
                        style = PulseType.title,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
                        style = PulseType.caption,
                        color = tokens.textSecondary
                    )
                }
            }

            TopBarScrollBorder(isScrolled = isScrolled)

            if (tracks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PulseSpace.Screen, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPlayAll(tracks, artistName)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = tokens.onAccent
                        ),
                        shape = RoundedCornerShape(PulseRadius.Button),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .pressScale()
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Play all", style = PulseType.bodyStrong)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .pressScale()
                            .clip(RoundedCornerShape(PulseRadius.Button))
                            .background(tokens.surfaceRaised)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Button))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onShuffle(tracks, artistName)
                            },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Shuffle", style = PulseType.bodyStrong, color = tokens.textPrimary)
                    }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomPad)
                ) {
                    itemsIndexed(
                        items = tracks,
                        key = { _, t -> "artist_track_${t.contentUri}" },
                        contentType = { _, _ -> "artist_track_row" }
                    ) { idx, track ->
                        val rowPlayCount = playCountByUri[
                            com.example.data.model.canonicalContentUri(track.contentUri)
                        ] ?: playCountByUri[track.contentUri] ?: 0
                        TrackListItem(
                            track = track,
                            trackNumber = idx + 1,
                            isCurrentTrack = track.contentUri == currentTrackUri,
                            isPlaying = isPlaying,
                            playCount = rowPlayCount,
                            onClick = { onPlayTrack(track, tracks, artistName) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onOpenMenu = { onOpenTrackMenu(track) },
                            modifier = Modifier.then(encordeAnimateItem())
                        )
                    }
                }
                LazyListFastScrollerOverlay(
                    listState = listState,
                    itemCount = tracks.size,
                    labelForIndex = { idx ->
                        tracks.getOrNull(idx)?.let { fastScrollInitial(it.title) } ?: "#"
                    }
                )
            }
        }
    }
}
