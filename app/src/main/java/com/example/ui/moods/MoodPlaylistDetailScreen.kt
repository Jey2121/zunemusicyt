package com.example.ui.moods

import com.example.ui.skins.ZuneAdaptiveBottomBar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.OfflineLibraryEntry
import com.example.domain.model.Track
import com.example.ui.components.LocalTrackOptionsOpener
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.components.withOccurrenceKeys
import com.example.ui.home.AddToPlaylistPickerSheet
import com.example.ui.home.CompactHybridTrackRow
import com.example.ui.home.CreateHybridPlaylistSheet
import com.example.ui.home.FloatingZuneMiniPlayer
import com.example.ui.home.MoodPlaylistDetailUiState
import com.example.ui.home.PlaybackUiState
import com.example.ui.home.PlaylistDownloadProgressState
import com.example.ui.home.findSavedPlaylistInLibrary
import com.example.ui.skins.NocheVerdeConfirmDialog
import com.example.ui.skins.NocheVerdeDetailHeader
import com.example.ui.skins.NocheVerdeDetailTopBar
import com.example.ui.skins.NocheVerdeFlatTrackRow
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Pantalla de detalle de una playlist curada de YouTube Music o guardada en biblioteca.
 * Permite reproducir toda la playlist, reproducir en aleatorio, guardarla o quitarla de la
 * biblioteca local o tocar cualquier canción individual, preservando los temas Claro,
 * Pizarra y AMOLED de Zune Music.
 */
@Composable
fun MoodPlaylistDetailScreen(
    state: MoodPlaylistDetailUiState,
    playback: PlaybackUiState,
    preferences: ZuneUserPreferences,
    playlists: List<HybridPlaylist>,
    statusMessage: String?,
    onNavigateBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onToggleSavePlaylist: () -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onAddTrackToPlaylist: (HybridPlaylist, Track) -> Unit,
    onCreateHybridPlaylist: (String, String, List<Track>) -> Unit,
    onDownloadTrackOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onNotifyMessage: (String) -> Unit,
    onClearStatusMessage: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSkipPrevious: () -> Unit = {},
    downloadedEntries: List<OfflineLibraryEntry> = emptyList(),
    playlistDownloadProgress: PlaylistDownloadProgressState = PlaylistDownloadProgressState(),
    onDownloadPlaylistOffline: (playlistKey: String, playlistTitle: String, tracks: List<Track>, artworkUri: String?) -> Unit = { _, _, _, _ -> },
    onCancelPlaylistDownload: () -> Unit = {},
    onDeletePlaylistDownloads: (playlistTitle: String, trackIds: List<String>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingTrackForPlaylist by remember { mutableStateOf<Track?>(null) }
    var showCreatePlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var showDeletePlaylistDownloadsDialog by remember { mutableStateOf(false) }
    val isPlaylistSaved = remember(state.playlist, state.title, playlists) {
        findSavedPlaylistInLibrary(state, playlists) != null
    }
    val currentPlaylistKey = remember(state.playlist?.browseId, state.title) {
        state.playlist?.browseId?.takeIf { it.isNotBlank() } ?: state.title
    }
    val downloadedById = remember(downloadedEntries) {
        downloadedEntries.associate { it.track.id to it.track.id }
    }
    val downloadedByVideoId = remember(downloadedEntries) {
        downloadedEntries.mapNotNull { entry ->
            entry.track.videoId?.let { vid -> vid to entry.track.id }
        }.toMap()
    }
    val downloadedIdsInPlaylist = remember(state.tracks, downloadedById, downloadedByVideoId) {
        state.tracks.mapNotNull { track ->
            downloadedById[track.id] ?: track.videoId?.let { downloadedByVideoId[it] }
        }.distinct()
    }
    val pendingRemoteTracks = remember(state.tracks, downloadedById, downloadedByVideoId) {
        state.tracks.filter { track ->
            track.isRemote &&
                track.id !in downloadedById &&
                (track.videoId == null || track.videoId !in downloadedByVideoId)
        }
    }
    val isThisPlaylistDownloading = playlistDownloadProgress.isDownloading &&
        playlistDownloadProgress.playlistKey == currentPlaylistKey
    val downloadButtonState = remember(
        isThisPlaylistDownloading,
        playlistDownloadProgress.completedCount,
        playlistDownloadProgress.totalCount,
        pendingRemoteTracks.size,
        downloadedIdsInPlaylist.size
    ) {
        when {
            isThisPlaylistDownloading -> PlaylistDownloadButtonState.Downloading(
                completedCount = playlistDownloadProgress.completedCount,
                totalCount = playlistDownloadProgress.totalCount
            )
            pendingRemoteTracks.isEmpty() && downloadedIdsInPlaylist.isNotEmpty() -> {
                PlaylistDownloadButtonState.Downloaded
            }
            else -> PlaylistDownloadButtonState.Idle(
                pendingCount = pendingRemoteTracks.size,
                downloadedCount = downloadedIdsInPlaylist.size
            )
        }
    }
    val canTriggerDownloadAction = isThisPlaylistDownloading ||
        pendingRemoteTracks.isNotEmpty() ||
        downloadedIdsInPlaylist.isNotEmpty()
    val keyedTracks = remember(state.tracks) {
        state.tracks.withOccurrenceKeys("mood_pl_track") { it.id }
    }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val openTrackOptions = LocalTrackOptionsOpener.current
    val headerGlowBrush = remember(zuneColors.isDark, isNocheVerde) {
        Brush.verticalGradient(
            colors = listOf(
                if (isNocheVerde) Color.Transparent else ZunePalette.Magenta.copy(alpha = if (zuneColors.isDark) 0.22f else 0.12f),
                Color.Transparent
            )
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("mood_playlist_detail_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            ZuneAdaptiveBottomBar(
                track = playback.currentTrack,
                playback = playback,
                swipeUpEnabled = preferences.swipeUpMiniPlayerToOpen,
                onOpenNowPlaying = onOpenNowPlaying,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .background(headerGlowBrush)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "playlist_detail_top_bar", contentType = "top_bar") {
                    if (isNocheVerde) {
                        NocheVerdeDetailTopBar(
                            onBack = onNavigateBack,
                            backTestTag = "mood_playlist_back_button"
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                                border = BorderStroke(1.dp, zuneColors.hairlineDivider)
                            ) {
                                IconButton(
                                    onClick = onNavigateBack,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("mood_playlist_back_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = stringResource(R.string.content_desc_back),
                                        tint = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "playlist_detail_hero", contentType = "playlist_hero") {
                    val onDownloadAction: () -> Unit = {
                        when (downloadButtonState) {
                            is PlaylistDownloadButtonState.Idle -> {
                                onDownloadPlaylistOffline(
                                    currentPlaylistKey,
                                    state.title,
                                    state.tracks,
                                    state.artworkUri
                                )
                            }
                            is PlaylistDownloadButtonState.Downloaded -> {
                                showDeletePlaylistDownloadsDialog = true
                            }
                            is PlaylistDownloadButtonState.Downloading -> {
                                onCancelPlaylistDownload()
                            }
                        }
                    }
                    if (isNocheVerde) {
                        val metaLine = if (state.tracks.isNotEmpty()) {
                            if (state.totalDurationMs > 0L) {
                                stringResource(
                                    R.string.mood_playlist_tracks_summary,
                                    state.tracks.size,
                                    Track.formatDurationMs(state.totalDurationMs)
                                )
                            } else {
                                stringResource(R.string.mood_playlist_tracks_only, state.tracks.size)
                            }
                        } else null
                        val dlProgressText = (downloadButtonState as? PlaylistDownloadButtonState.Downloading)?.let { dl ->
                            stringResource(
                                R.string.mood_playlist_downloading_progress,
                                dl.completedCount,
                                dl.totalCount
                            )
                        }
                        NocheVerdeDetailHeader(
                            artworkUri = state.artworkUri,
                            title = state.title,
                            subtitle = state.subtitle.takeIf { it.isNotBlank() },
                            metaLine = metaLine,
                            titleTestTag = "mood_playlist_title",
                            showFavorite = !state.isLoading && state.title.isNotBlank(),
                            isFavorite = isPlaylistSaved,
                            canToggleFavorite = !state.isLoading && state.title.isNotBlank(),
                            favoriteContentDescription = stringResource(
                                if (isPlaylistSaved) R.string.mood_playlist_remove_saved else R.string.mood_playlist_save
                            ),
                            favoriteTestTag = "mood_playlist_save_button",
                            onToggleFavorite = onToggleSavePlaylist,
                            showDownload = canTriggerDownloadAction || state.tracks.isNotEmpty(),
                            isDownloaded = downloadButtonState is PlaylistDownloadButtonState.Downloaded,
                            isDownloading = downloadButtonState is PlaylistDownloadButtonState.Downloading,
                            downloadProgressText = dlProgressText,
                            canTriggerDownload = !state.isLoading && canTriggerDownloadAction,
                            downloadTestTag = "mood_playlist_download_button",
                            onDownloadClick = onDownloadAction,
                            showShuffle = true,
                            shuffleEnabled = state.tracks.isNotEmpty(),
                            shuffleTestTag = "mood_playlist_shuffle_button",
                            onShuffleClick = {
                                val shuffled = state.tracks.shuffled()
                                shuffled.firstOrNull()?.let { first ->
                                    onPlayTrack(first, shuffled)
                                }
                            },
                            showPlay = true,
                            playEnabled = state.tracks.isNotEmpty(),
                            playTestTag = "mood_playlist_play_all_button",
                            onPlayClick = {
                                state.tracks.firstOrNull()?.let { first ->
                                    onPlayTrack(first, state.tracks)
                                }
                            }
                        )
                    } else {
                        CuratedPlaylistHeroHeader(
                            title = state.title,
                            subtitle = state.subtitle,
                            artworkUri = state.artworkUri,
                            trackCount = state.tracks.size,
                            totalDurationMs = state.totalDurationMs,
                            hasTracks = state.tracks.isNotEmpty(),
                            canToggleSave = !state.isLoading && state.title.isNotBlank(),
                            isSaved = isPlaylistSaved,
                            downloadState = downloadButtonState,
                            canTriggerDownloadAction = !state.isLoading && canTriggerDownloadAction,
                            onPlayAll = {
                                state.tracks.firstOrNull()?.let { first ->
                                    onPlayTrack(first, state.tracks)
                                }
                            },
                            onShufflePlay = {
                                val shuffled = state.tracks.shuffled()
                                shuffled.firstOrNull()?.let { first ->
                                    onPlayTrack(first, shuffled)
                                }
                            },
                            onToggleSavePlaylist = onToggleSavePlaylist,
                            onDownloadActionClick = onDownloadAction
                        )
                    }
                }

                if (!isNocheVerde) {
                    item(key = "playlist_detail_divider", contentType = "divider") {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            thickness = 1.dp,
                            color = zuneColors.hairlineDivider.copy(alpha = 0.75f)
                        )
                    }
                }

                when {
                    state.isLoading -> {
                        item(key = "playlist_detail_loading", contentType = "mood_playlist_loading") {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, zuneColors.hairlineDivider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .testTag("mood_playlist_loading_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 36.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(34.dp),
                                        strokeWidth = 3.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(R.string.mood_playlist_loading),
                                        fontFamily = ZuneBodyFontFamily,
                                        fontSize = 14.sp,
                                        color = zuneColors.mutedMeta
                                    )
                                }
                            }
                        }
                    }

                    !state.errorMessage.isNullOrBlank() && state.tracks.isEmpty() -> {
                        item(key = "playlist_detail_error", contentType = "mood_playlist_error") {
                            CuratedPlaylistErrorCard(
                                message = state.errorMessage,
                                onRetry = onRetry
                            )
                        }
                    }

                    state.tracks.isEmpty() -> {
                        item(key = "playlist_detail_empty", contentType = "mood_playlist_empty") {
                            CuratedPlaylistErrorCard(
                                message = stringResource(R.string.mood_playlist_empty),
                                onRetry = onRetry
                            )
                        }
                    }

                    else -> {
                        itemsIndexed(
                            items = keyedTracks,
                            key = { _, entry -> entry.key },
                            contentType = { _, _ -> "mood_playlist_track_row" }
                        ) { index, entry ->
                            val track = entry.item
                            val isCurrent = track.id == playback.currentTrack?.id
                            if (isNocheVerde) {
                                val isDl = track.id in downloadedById ||
                                    (track.videoId != null && track.videoId in downloadedByVideoId)
                                NocheVerdeFlatTrackRow(
                                    title = track.title,
                                    subtitle = track.artist,
                                    artworkUri = track.artworkUri,
                                    isActive = isCurrent,
                                    isPlaying = isCurrent && playback.isPlaying,
                                    isDownloaded = isDl,
                                    onClick = { onPlayTrack(track, state.tracks) },
                                    onMoreClick = { openTrackOptions(track) },
                                    testTag = "mood_playlist_track_${track.id}"
                                )
                            } else {
                                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    CompactHybridTrackRow(
                                        track = track,
                                        fallbackStyleIndex = index,
                                        isActive = isCurrent,
                                        isPlaying = isCurrent && playback.isPlaying,
                                        extraBadge = null,
                                        showTechnicalMeta = false,
                                        onPlay = { onPlayTrack(track, state.tracks) },
                                        onEnqueue = { onEnqueueTrack(track) },
                                        onAddToPlaylist = { pendingTrackForPlaylist = track },
                                        onDownloadOffline = if (track.isRemote) {
                                            { onDownloadTrackOffline(track) }
                                        } else null,
                                        onDeleteDownload = null,
                                        onToggleFavorite = { onToggleFavorite(track.id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylistSheet) {
        CreateHybridPlaylistSheet(
            availableTracks = state.tracks,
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

    if (showDeletePlaylistDownloadsDialog && downloadedIdsInPlaylist.isNotEmpty()) {
        if (isNocheVerde) {
            NocheVerdeConfirmDialog(
                title = stringResource(R.string.mood_playlist_delete_downloads_title),
                message = stringResource(R.string.mood_playlist_delete_downloads_message),
                confirmLabel = stringResource(R.string.dialog_confirm_delete),
                dismissLabel = stringResource(R.string.dialog_cancel),
                isDestructive = true,
                confirmTestTag = "delete_playlist_downloads_confirm_button",
                dismissTestTag = "delete_playlist_downloads_cancel_button",
                onConfirm = {
                    showDeletePlaylistDownloadsDialog = false
                    onDeletePlaylistDownloads(state.title, downloadedIdsInPlaylist)
                },
                onDismiss = { showDeletePlaylistDownloadsDialog = false },
                modifier = Modifier.testTag("delete_playlist_downloads_confirm_dialog")
            )
        } else {
            AlertDialog(
                onDismissRequest = { showDeletePlaylistDownloadsDialog = false },
                modifier = Modifier.testTag("delete_playlist_downloads_confirm_dialog"),
                title = {
                    Text(
                        text = stringResource(R.string.mood_playlist_delete_downloads_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.mood_playlist_delete_downloads_message),
                        fontFamily = ZuneBodyFontFamily
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeletePlaylistDownloadsDialog = false
                            onDeletePlaylistDownloads(state.title, downloadedIdsInPlaylist)
                        },
                        modifier = Modifier.testTag("delete_playlist_downloads_confirm_button")
                    ) {
                        Text(
                            text = stringResource(R.string.dialog_confirm_delete),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showDeletePlaylistDownloadsDialog = false },
                        modifier = Modifier.testTag("delete_playlist_downloads_cancel_button")
                    ) {
                        Text(
                            text = stringResource(R.string.dialog_cancel),
                            fontFamily = ZuneBodyFontFamily
                        )
                    }
                }
            )
        }
    }
}

private sealed interface PlaylistDownloadButtonState {
    data class Idle(val pendingCount: Int = 0, val downloadedCount: Int = 0) : PlaylistDownloadButtonState
    data class Downloading(val completedCount: Int, val totalCount: Int) : PlaylistDownloadButtonState
    data object Downloaded : PlaylistDownloadButtonState
}

@Composable
private fun CuratedPlaylistHeroHeader(
    title: String,
    subtitle: String,
    artworkUri: String?,
    trackCount: Int,
    totalDurationMs: Long,
    hasTracks: Boolean,
    canToggleSave: Boolean,
    isSaved: Boolean,
    downloadState: PlaylistDownloadButtonState,
    canTriggerDownloadAction: Boolean,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onToggleSavePlaylist: () -> Unit,
    onDownloadActionClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val artworkRequest = rememberZuneImageRequest(data = artworkUri, width = 188.dp)
    val coverFallbackBrush = remember {
        Brush.linearGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(188.dp)
                .shadow(
                    elevation = if (zuneColors.isDark) 18.dp else 12.dp,
                    shape = RoundedCornerShape(24.dp),
                    ambientColor = ZunePalette.Magenta.copy(alpha = 0.25f),
                    spotColor = Color.Black.copy(alpha = 0.3f)
                )
                .clip(RoundedCornerShape(24.dp))
                .background(coverFallbackBrush),
            contentAlignment = Alignment.Center
        ) {
            if (artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(56.dp)
                )
            }
        }

        Text(
            text = stringResource(R.string.mood_playlist_eyebrow),
            fontFamily = ZuneMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 10.sp,
            letterSpacing = 1.4.sp,
            color = MaterialTheme.colorScheme.primary
        )

        Text(
            text = title,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 25.sp,
            lineHeight = 30.sp,
            letterSpacing = (-0.6).sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("mood_playlist_title")
        )

        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = zuneColors.mutedMeta,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (trackCount > 0) {
            val summaryText = if (totalDurationMs > 0L) {
                stringResource(
                    R.string.mood_playlist_tracks_summary,
                    trackCount,
                    Track.formatDurationMs(totalDurationMs)
                )
            } else {
                stringResource(R.string.mood_playlist_tracks_only, trackCount)
            }
            Text(
                text = summaryText,
                fontFamily = ZuneMonoFontFamily,
                fontSize = 12.sp,
                color = zuneColors.mutedMeta
            )
        }

        if (hasTracks || canToggleSave) {
            Spacer(modifier = Modifier.height(4.dp))
            PlaylistActionButtonsGrid(
                hasTracks = hasTracks,
                canToggleSave = canToggleSave,
                isSaved = isSaved,
                downloadState = downloadState,
                canTriggerDownloadAction = canTriggerDownloadAction,
                onPlayAll = onPlayAll,
                onShufflePlay = onShufflePlay,
                onToggleSavePlaylist = onToggleSavePlaylist,
                onDownloadActionClick = onDownloadActionClick
            )
        }
    }
}

@Composable
private fun PlaylistActionButtonsGrid(
    hasTracks: Boolean,
    canToggleSave: Boolean,
    isSaved: Boolean,
    downloadState: PlaylistDownloadButtonState,
    canTriggerDownloadAction: Boolean,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onToggleSavePlaylist: () -> Unit,
    onDownloadActionClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val zuneColors = ZuneTheme.colors
    val playGradient = remember {
        Brush.horizontalGradient(
            colors = listOf(ZunePalette.PlayGradientStart, ZunePalette.PlayGradientEnd)
        )
    }
    val secondaryPillColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val pillHeight = 50.dp
    val gridSpacing = 10.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .testTag("mood_playlist_action_grid"),
        verticalArrangement = Arrangement.spacedBy(gridSpacing)
    ) {
        // Fila 1: Reproducir (50%) | Aleatorio (50%)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Botón Reproducir con degradado magenta -> naranja
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(pillHeight)
                    .alpha(if (hasTracks) 1f else 0.45f)
                    .clip(CircleShape)
                    .background(playGradient)
                    .clickable(enabled = hasTracks, onClick = onPlayAll)
                    .padding(horizontal = 16.dp)
                    .testTag("mood_playlist_play_all_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.mood_playlist_play_all),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Botón Aleatorio
            Surface(
                shape = CircleShape,
                color = secondaryPillColor,
                border = BorderStroke(1.dp, zuneColors.hairlineDivider),
                modifier = Modifier
                    .weight(1f)
                    .height(pillHeight)
                    .alpha(if (hasTracks) 1f else 0.45f)
                    .clip(CircleShape)
                    .clickable(enabled = hasTracks, onClick = onShufflePlay)
                    .testTag("mood_playlist_shuffle_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.mood_playlist_shuffle),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Fila 2: Favorito (50%) | Descargar / Descargando / Descargada (50%)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gridSpacing),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Botón Favorito (Guardar / Quitar de biblioteca)
            val saveContentDesc = stringResource(
                if (isSaved) R.string.mood_playlist_remove_saved else R.string.mood_playlist_save
            )
            Surface(
                shape = CircleShape,
                color = secondaryPillColor,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSaved) {
                        ZunePalette.PlaylistAccentMagenta.copy(alpha = 0.45f)
                    } else {
                        zuneColors.hairlineDivider
                    }
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(pillHeight)
                    .alpha(if (canToggleSave) 1f else 0.45f)
                    .clip(CircleShape)
                    .semantics { selected = isSaved }
                    .clickable(enabled = canToggleSave) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleSavePlaylist()
                    }
                    .testTag("mood_playlist_save_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    AnimatedContent(
                        targetState = isSaved,
                        transitionSpec = {
                            (fadeIn() + scaleIn(initialScale = 0.85f)) togetherWith
                                (fadeOut() + scaleOut(targetScale = 0.85f))
                        },
                        label = "playlist_favorite_icon"
                    ) { saved ->
                        Icon(
                            imageVector = if (saved) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = saveContentDesc,
                            tint = ZunePalette.PlaylistAccentMagenta,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.mood_playlist_favorite),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Botón Descargar dinámico (Normal / Descargando X/Y / Descargada)
            val isDownloaded = downloadState is PlaylistDownloadButtonState.Downloaded
            val isDownloading = downloadState is PlaylistDownloadButtonState.Downloading
            val downloadBorderColor = if (isDownloaded || isDownloading) {
                ZunePalette.PlaylistAccentMagenta.copy(alpha = 0.45f)
            } else {
                zuneColors.hairlineDivider
            }
            Surface(
                shape = CircleShape,
                color = secondaryPillColor,
                border = BorderStroke(1.dp, downloadBorderColor),
                modifier = Modifier
                    .weight(1f)
                    .height(pillHeight)
                    .alpha(if (canTriggerDownloadAction) 1f else 0.45f)
                    .clip(CircleShape)
                    .semantics { selected = isDownloaded }
                    .clickable(enabled = canTriggerDownloadAction) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDownloadActionClick()
                    }
                    .testTag("mood_playlist_download_button")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    when (downloadState) {
                        is PlaylistDownloadButtonState.Idle -> {
                            val idleLabel = if (downloadState.downloadedCount > 0 && downloadState.pendingCount > 0) {
                                stringResource(
                                    R.string.mood_playlist_download_remaining,
                                    downloadState.pendingCount
                                )
                            } else {
                                stringResource(R.string.mood_playlist_download)
                            }
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = idleLabel,
                                tint = zuneColors.mutedMeta,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = idleLabel,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        is PlaylistDownloadButtonState.Downloading -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = ZunePalette.PlaylistAccentMagenta
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    R.string.mood_playlist_downloading_progress,
                                    downloadState.completedCount,
                                    downloadState.totalCount
                                ),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.content_desc_cancel_download),
                                tint = ZunePalette.PlaylistAccentMagenta,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        is PlaylistDownloadButtonState.Downloaded -> {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.mood_playlist_downloaded),
                                tint = ZunePalette.PlaylistAccentMagenta,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.mood_playlist_downloaded),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = ZunePalette.PlaylistAccentMagenta,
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

@Composable
private fun CuratedPlaylistErrorCard(
    message: String,
    onRetry: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, ZuneTheme.colors.hairlineDivider),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("mood_playlist_error_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WifiOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = message,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 14.sp,
                color = ZuneTheme.colors.mutedMeta,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onRetry,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("mood_playlist_retry_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.moments_retry_cta),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }
    }
}
