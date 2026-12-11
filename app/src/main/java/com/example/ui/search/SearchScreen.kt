package com.example.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.preferences.TrackSwipeAction
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.Track
import com.example.ui.components.SwipeableTrackRow
import com.example.ui.components.executeTrackListSwipeAction
import com.example.ui.components.withOccurrenceKeys
import com.example.ui.home.AddToPlaylistPickerSheet
import com.example.ui.home.CreateHybridPlaylistSheet
import com.example.ui.home.FloatingZuneMiniPlayer
import com.example.ui.home.HomeArtistItem
import com.example.ui.home.PlaybackUiState
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Pantalla de Búsqueda Zune (`SearchScreen`) organizada por 4 categorías instantáneas:
 * **Canciones**, **Playlists**, **Artistas** y **Local**, con búsqueda paralela en segundo plano,
 * acciones por pista, gestos de deslizamiento y mini-reproductor inferior persistente.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    query: String,
    selectedFilter: SearchSourceFilter,
    isSearching: Boolean,
    songResults: List<Track>,
    remotePlaylistResults: List<MoodPlaylistItem>,
    localPlaylistResults: List<HybridPlaylist>,
    artistResults: List<SearchArtistResult>,
    localTrackResults: List<Track>,
    quickSuggestions: List<HomeArtistItem>,
    playback: PlaybackUiState,
    swipeUpMiniPlayerEnabled: Boolean = true,
    isOfflineMode: Boolean,
    swipeRightAction: TrackSwipeAction = TrackSwipeAction.NONE,
    swipeLeftAction: TrackSwipeAction = TrackSwipeAction.NONE,
    playlists: List<HybridPlaylist> = emptyList(),
    statusMessage: String? = null,
    onQueryChange: (String) -> Unit,
    onSelectFilter: (SearchSourceFilter) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onOpenRemotePlaylist: (MoodPlaylistItem) -> Unit,
    onOpenLocalPlaylist: (HybridPlaylist) -> Unit,
    onOpenArtist: (SearchArtistResult) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSkipPrevious: () -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit = {},
    onAddTrackToPlaylist: (HybridPlaylist, Track) -> Unit = { _, _ -> },
    onCreateHybridPlaylist: (name: String, description: String, tracks: List<Track>) -> Unit = { _, _, _ -> },
    onDownloadOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onNotifyMessage: (String) -> Unit = {},
    onClearStatusMessage: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingTrackForPlaylist by remember { mutableStateOf<Track?>(null) }
    var showCreatePlaylistSheet by rememberSaveable { mutableStateOf(false) }

    val activeTrackId = playback.currentTrack?.id
    val isPlaying = playback.isPlaying
    val totalPlaylistMatches = localPlaylistResults.size + remotePlaylistResults.size

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    LaunchedEffect(Unit) {
        if (query.isBlank()) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("search_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            playback.currentTrack?.let { currentTrack ->
                FloatingZuneMiniPlayer(
                    track = currentTrack,
                    playback = playback,
                    swipeUpEnabled = swipeUpMiniPlayerEnabled,
                    onOpenNowPlaying = onOpenNowPlaying,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .statusBarsPadding()
            ) {
                // Encabezado + campo de búsqueda + chips categóricos
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onBack)
                                    .testTag("search_back_button"),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = stringResource(R.string.content_desc_back),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }

                            Text(
                                text = stringResource(R.string.search_screen_title),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 30.sp,
                                letterSpacing = (-0.5).sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(ZunePalette.Magenta, ZunePalette.Coral, ZunePalette.Orange)
                                    )
                                )
                        )

                        OutlinedTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .testTag("search_screen_input"),
                            singleLine = true,
                            shape = CircleShape,
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.home_search_hint),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontSize = 14.sp,
                                    color = zuneColors.mutedMeta
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onQueryChange("") },
                                        modifier = Modifier.testTag("search_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.content_desc_clear_search),
                                            tint = zuneColors.mutedMeta
                                        )
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { keyboardController?.hide() }
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        )
                    }

                    // 4 Categorías funcionales: Canciones | Playlists | Artistas | Local
                    SearchCategoryChipBar(
                        selectedFilter = selectedFilter,
                        hasActiveQuery = query.isNotBlank(),
                        songsCount = songResults.size,
                        playlistsCount = totalPlaylistMatches,
                        artistsCount = artistResults.size,
                        localCount = localTrackResults.size,
                        onSelectFilter = { nextFilter ->
                            keyboardController?.hide()
                            onSelectFilter(nextFilter)
                        }
                    )
                }

                if (query.isBlank()) {
                    SearchEmptySuggestionsPane(
                        quickSuggestions = quickSuggestions,
                        isOfflineMode = isOfflineMode,
                        selectedFilter = selectedFilter,
                        onSelectSuggestion = { term -> onQueryChange(term) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                } else {
                    when (selectedFilter) {
                        SearchSourceFilter.SONGS -> {
                            SearchSongsTabContent(
                                query = query,
                                isSearching = isSearching,
                                isOfflineMode = isOfflineMode,
                                songResults = songResults,
                                activeTrackId = activeTrackId,
                                isPlaying = isPlaying,
                                swipeRightAction = swipeRightAction,
                                swipeLeftAction = swipeLeftAction,
                                onPlayTrack = { track, queue ->
                                    keyboardController?.hide()
                                    onPlayTrack(track, queue)
                                },
                                onEnqueueTrack = onEnqueueTrack,
                                onPlayNextTrack = onPlayNextTrack,
                                onAddToPlaylist = { pendingTrackForPlaylist = it },
                                onDownloadOffline = onDownloadOffline,
                                onToggleFavorite = onToggleFavorite,
                                onNotifyMessage = onNotifyMessage,
                                onSwitchToLocal = { onSelectFilter(SearchSourceFilter.LOCAL) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }

                        SearchSourceFilter.PLAYLISTS -> {
                            SearchPlaylistsTabContent(
                                query = query,
                                isSearching = isSearching,
                                localPlaylists = localPlaylistResults,
                                remotePlaylists = remotePlaylistResults,
                                onOpenLocalPlaylist = { playlist ->
                                    keyboardController?.hide()
                                    onOpenLocalPlaylist(playlist)
                                },
                                onPlayLocalPlaylist = { playlist ->
                                    keyboardController?.hide()
                                    playlist.tracks.firstOrNull()?.let { lead ->
                                        onPlayTrack(lead, playlist.tracks)
                                    }
                                },
                                onOpenRemotePlaylist = { playlist ->
                                    keyboardController?.hide()
                                    onOpenRemotePlaylist(playlist)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }

                        SearchSourceFilter.ARTISTS -> {
                            SearchArtistsTabContent(
                                query = query,
                                isSearching = isSearching,
                                artists = artistResults,
                                onOpenArtist = { artist ->
                                    keyboardController?.hide()
                                    onOpenArtist(artist)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }

                        SearchSourceFilter.LOCAL -> {
                            SearchLocalTabContent(
                                query = query,
                                localTracks = localTrackResults,
                                activeTrackId = activeTrackId,
                                isPlaying = isPlaying,
                                swipeRightAction = swipeRightAction,
                                swipeLeftAction = swipeLeftAction,
                                onPlayTrack = { track, queue ->
                                    keyboardController?.hide()
                                    onPlayTrack(track, queue)
                                },
                                onEnqueueTrack = onEnqueueTrack,
                                onPlayNextTrack = onPlayNextTrack,
                                onAddToPlaylist = { pendingTrackForPlaylist = it },
                                onToggleFavorite = onToggleFavorite,
                                onNotifyMessage = onNotifyMessage,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylistSheet) {
        CreateHybridPlaylistSheet(
            availableTracks = (songResults + localTrackResults).distinctBy { it.id },
            onCreate = onCreateHybridPlaylist,
            onDismiss = { showCreatePlaylistSheet = false }
        )
    }

    pendingTrackForPlaylist?.let { targetTrack ->
        AddToPlaylistPickerSheet(
            track = targetTrack,
            playlists = playlists,
            onSelectPlaylist = { playlist -> onAddTrackToPlaylist(playlist, targetTrack) },
            onCreateNewPlaylist = { showCreatePlaylistSheet = true },
            onDismiss = { pendingTrackForPlaylist = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchEmptySuggestionsPane(
    quickSuggestions: List<HomeArtistItem>,
    isOfflineMode: Boolean,
    selectedFilter: SearchSourceFilter,
    onSelectSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    Column(
        modifier = modifier.padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.search_recent_suggestions),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            letterSpacing = 0.6.sp,
            color = zuneColors.mutedMeta
        )

        val suggestionLabels = remember(quickSuggestions) {
            (quickSuggestions.map { it.name } + listOf("Clubz", "Porter", "Lo-Fi", "Synthwave"))
                .distinct()
                .take(8)
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            suggestionLabels.forEach { term ->
                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onSelectSuggestion(term) }
                        .testTag("search_suggestion_$term"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = term,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = if (isOfflineMode && selectedFilter != SearchSourceFilter.LOCAL) {
                stringResource(R.string.search_offline_notice)
            } else {
                stringResource(R.string.search_empty_prompt)
            },
            fontFamily = ZuneBodyFontFamily,
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
            color = zuneColors.mutedMeta
        )
    }
}

@Composable
private fun SearchSongsTabContent(
    query: String,
    isSearching: Boolean,
    isOfflineMode: Boolean,
    songResults: List<Track>,
    activeTrackId: String?,
    isPlaying: Boolean,
    swipeRightAction: TrackSwipeAction,
    swipeLeftAction: TrackSwipeAction,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onNotifyMessage: (String) -> Unit,
    onSwitchToLocal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    when {
        isOfflineMode -> {
            Column(
                modifier = modifier.padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.search_offline_notice),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center,
                    color = zuneColors.mutedMeta
                )
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onSwitchToLocal)
                        .testTag("search_jump_to_local_button"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = stringResource(R.string.search_view_local_results),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                    )
                }
            }
        }

        isSearching && songResults.isEmpty() -> {
            SearchCategoryLoadingIndicator(modifier)
        }

        songResults.isEmpty() -> {
            SearchCategoryEmptyMessage(
                message = stringResource(R.string.search_no_results, query.trim()),
                modifier = modifier
            )
        }

        else -> {
            val topResult = songResults.first()
            val secondaryResults = remember(songResults) { songResults.drop(1) }
            val keyedSecondaryResults = remember(secondaryResults) {
                secondaryResults.withOccurrenceKeys("song") { it.id }
            }

            Column(modifier = modifier) {
                Text(
                    text = stringResource(R.string.search_results_count, songResults.size),
                    fontFamily = ZuneMonoFontFamily,
                    fontSize = 12.sp,
                    color = zuneColors.mutedMeta,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = "top_result_${topResult.id}", contentType = "search_top_result") {
                        val isTopCurrent = topResult.id == activeTrackId
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.search_top_result).uppercase(),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                letterSpacing = 0.9.sp,
                                color = zuneColors.mutedMeta,
                                modifier = Modifier.padding(horizontal = 2.dp)
                            )

                            TopSearchResultCard(
                                track = topResult,
                                isActive = isTopCurrent,
                                isPlaying = isTopCurrent && isPlaying,
                                onPlay = { onPlayTrack(topResult, songResults) },
                                onEnqueue = { onEnqueueTrack(topResult) },
                                onAddToPlaylist = { onAddToPlaylist(topResult) },
                                onDownloadOffline = if (topResult.isRemote) {
                                    { onDownloadOffline(topResult) }
                                } else null,
                                onToggleFavorite = { onToggleFavorite(topResult.id) }
                            )
                        }
                    }

                    if (secondaryResults.isNotEmpty()) {
                        item(key = "section_more_songs", contentType = "section_header") {
                            SearchSectionLabel(
                                text = stringResource(R.string.search_more_songs),
                                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 2.dp)
                            )
                        }
                    }

                    itemsIndexed(
                        items = keyedSecondaryResults,
                        key = { _, entry -> entry.key },
                        contentType = { _, _ -> "search_song_row" }
                    ) { index, entry ->
                        val track = entry.item
                        val isCurrent = track.id == activeTrackId
                        SwipeableTrackRow(
                            trackId = "search_${entry.key}",
                            swipeRightAction = swipeRightAction,
                            swipeLeftAction = swipeLeftAction,
                            isFavorite = track.isFavorite,
                            canRemove = false,
                            shape = RoundedCornerShape(16.dp),
                            onExecuteAction = { action ->
                                executeTrackListSwipeAction(
                                    action = action,
                                    onEnqueue = { onEnqueueTrack(track) },
                                    onPlayNext = { onPlayNextTrack(track) },
                                    onAddToPlaylist = { onAddToPlaylist(track) },
                                    onToggleFavorite = { onToggleFavorite(track.id) },
                                    onRemove = null,
                                    onRemoveUnavailable = {
                                        onNotifyMessage("Solo puedes eliminar pistas desde una playlist o descargas")
                                    }
                                )
                            }
                        ) {
                            SearchResultRow(
                                track = track,
                                index = index + 1,
                                isActive = isCurrent,
                                isPlaying = isCurrent && isPlaying,
                                onPlay = { onPlayTrack(track, songResults) },
                                onEnqueue = { onEnqueueTrack(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onDownloadOffline = if (track.isRemote) {
                                    { onDownloadOffline(track) }
                                } else null,
                                onToggleFavorite = { onToggleFavorite(track.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchPlaylistsTabContent(
    query: String,
    isSearching: Boolean,
    localPlaylists: List<HybridPlaylist>,
    remotePlaylists: List<MoodPlaylistItem>,
    onOpenLocalPlaylist: (HybridPlaylist) -> Unit,
    onPlayLocalPlaylist: (HybridPlaylist) -> Unit,
    onOpenRemotePlaylist: (MoodPlaylistItem) -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        isSearching && localPlaylists.isEmpty() && remotePlaylists.isEmpty() -> {
            SearchCategoryLoadingIndicator(modifier)
        }

        localPlaylists.isEmpty() && remotePlaylists.isEmpty() -> {
            SearchCategoryEmptyMessage(
                message = stringResource(R.string.search_no_playlists, query.trim()),
                modifier = modifier
            )
        }

        else -> {
            val keyedRemotePlaylists = remember(remotePlaylists) {
                remotePlaylists.withOccurrenceKeys("remote_pl") { it.browseId }
            }
            LazyColumn(
                modifier = modifier,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (localPlaylists.isNotEmpty()) {
                    item(key = "section_saved_playlists", contentType = "section_header") {
                        SearchSectionLabel(
                            text = stringResource(R.string.search_section_saved_playlists),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                    itemsIndexed(
                        items = localPlaylists,
                        key = { _, playlist -> "local_pl_${playlist.id}" },
                        contentType = { _, _ -> "search_local_playlist_row" }
                    ) { index, playlist ->
                        SearchLocalPlaylistRow(
                            playlist = playlist,
                            index = index,
                            onOpen = { onOpenLocalPlaylist(playlist) },
                            onPlay = { onPlayLocalPlaylist(playlist) }
                        )
                    }
                }

                if (remotePlaylists.isNotEmpty()) {
                    item(key = "section_ytm_playlists", contentType = "section_header") {
                        SearchSectionLabel(
                            text = stringResource(R.string.search_section_ytm_playlists),
                            modifier = Modifier.padding(
                                start = 4.dp,
                                end = 4.dp,
                                top = if (localPlaylists.isNotEmpty()) 12.dp else 4.dp,
                                bottom = 2.dp
                            )
                        )
                    }
                    itemsIndexed(
                        items = keyedRemotePlaylists,
                        key = { _, entry -> entry.key },
                        contentType = { _, _ -> "search_remote_playlist_row" }
                    ) { index, entry ->
                        val playlist = entry.item
                        SearchRemotePlaylistRow(
                            playlist = playlist,
                            index = index,
                            onClick = { onOpenRemotePlaylist(playlist) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchArtistsTabContent(
    query: String,
    isSearching: Boolean,
    artists: List<SearchArtistResult>,
    onOpenArtist: (SearchArtistResult) -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        isSearching && artists.isEmpty() -> {
            SearchCategoryLoadingIndicator(modifier)
        }

        artists.isEmpty() -> {
            SearchCategoryEmptyMessage(
                message = stringResource(R.string.search_no_artists, query.trim()),
                modifier = modifier
            )
        }

        else -> {
            val keyedArtists = remember(artists) {
                artists.withOccurrenceKeys("artist") { it.browseId }
            }
            LazyColumn(
                modifier = modifier,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "section_official_artists", contentType = "section_header") {
                    SearchSectionLabel(
                        text = stringResource(R.string.search_section_artists),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                itemsIndexed(
                    items = keyedArtists,
                    key = { _, entry -> entry.key },
                    contentType = { _, _ -> "search_artist_row" }
                ) { index, entry ->
                    val artist = entry.item
                    SearchArtistRow(
                        artist = artist,
                        index = index,
                        onClick = { onOpenArtist(artist) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchLocalTabContent(
    query: String,
    localTracks: List<Track>,
    activeTrackId: String?,
    isPlaying: Boolean,
    swipeRightAction: TrackSwipeAction,
    swipeLeftAction: TrackSwipeAction,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onNotifyMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    if (localTracks.isEmpty()) {
        SearchCategoryEmptyMessage(
            message = stringResource(R.string.search_no_local_results, query.trim()),
            modifier = modifier
        )
        return
    }

    val keyedLocalTracks = remember(localTracks) {
        localTracks.withOccurrenceKeys("local") { it.id }
    }

    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.search_local_results_count, localTracks.size),
            fontFamily = ZuneMonoFontFamily,
            fontSize = 12.sp,
            color = zuneColors.mutedMeta,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(
                items = keyedLocalTracks,
                key = { _, entry -> entry.key },
                contentType = { _, _ -> "search_local_track_row" }
            ) { index, entry ->
                val track = entry.item
                val isCurrent = track.id == activeTrackId
                SwipeableTrackRow(
                    trackId = "search_${entry.key}",
                    swipeRightAction = swipeRightAction,
                    swipeLeftAction = swipeLeftAction,
                    isFavorite = track.isFavorite,
                    canRemove = false,
                    shape = RoundedCornerShape(16.dp),
                    onExecuteAction = { action ->
                        executeTrackListSwipeAction(
                            action = action,
                            onEnqueue = { onEnqueueTrack(track) },
                            onPlayNext = { onPlayNextTrack(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onToggleFavorite = { onToggleFavorite(track.id) },
                            onRemove = null,
                            onRemoveUnavailable = {
                                onNotifyMessage("Solo puedes eliminar pistas desde una playlist o descargas")
                            }
                        )
                    }
                ) {
                    SearchResultRow(
                        track = track,
                        index = index,
                        isActive = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        onPlay = { onPlayTrack(track, localTracks) },
                        onEnqueue = { onEnqueueTrack(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onDownloadOffline = null,
                        onToggleFavorite = { onToggleFavorite(track.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text.uppercase(),
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.5.sp,
        letterSpacing = 0.9.sp,
        color = ZuneTheme.colors.mutedMeta,
        modifier = modifier
    )
}

@Composable
private fun SearchCategoryLoadingIndicator(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 2.6.dp
        )
    }
}

@Composable
private fun SearchCategoryEmptyMessage(
    message: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            fontFamily = ZuneBodyFontFamily,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            color = ZuneTheme.colors.mutedMeta
        )
    }
}
