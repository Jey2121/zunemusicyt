package com.example.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.R
import com.example.data.local.preferences.TrackSwipeAction
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.Track
import com.example.ui.components.SwipeableTrackRow
import com.example.ui.components.executeTrackListSwipeAction
import com.example.ui.home.AddToPlaylistPickerSheet
import com.example.ui.home.ArtistDetailUiState
import com.example.ui.home.CreateHybridPlaylistSheet
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.home.FloatingZuneMiniPlayer
import com.example.ui.home.PlaybackUiState
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Pantalla editorial de detalle de un Artista oficial abierto desde Búsqueda (`Artistas`).
 * Muestra avatar circular de alta resolución, botones Reproducir / Aleatorio, top canciones
 * oficiales y playlists relacionadas, manteniendo el mini-reproductor inferior y soporte de temas.
 */
@Composable
fun ArtistDetailScreen(
    state: ArtistDetailUiState,
    playback: PlaybackUiState,
    swipeUpMiniPlayerEnabled: Boolean = true,
    swipeRightAction: TrackSwipeAction = TrackSwipeAction.NONE,
    swipeLeftAction: TrackSwipeAction = TrackSwipeAction.NONE,
    playlists: List<HybridPlaylist> = emptyList(),
    statusMessage: String? = null,
    onNavigateBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onOpenPlaylist: (MoodPlaylistItem) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onAddTrackToPlaylist: (HybridPlaylist, Track) -> Unit,
    onCreateHybridPlaylist: (name: String, description: String, tracks: List<Track>) -> Unit,
    onDownloadTrackOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onNotifyMessage: (String) -> Unit,
    onClearStatusMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingTrackForPlaylist by remember { mutableStateOf<Track?>(null) }
    var showCreatePlaylistSheet by rememberSaveable { mutableStateOf(false) }

    val activeTrackId = playback.currentTrack?.id
    val isPlaying = playback.isPlaying
    val backgroundColor = MaterialTheme.colorScheme.background
    val ambientWash = remember(zuneColors.isDark, backgroundColor) {
        Brush.verticalGradient(
            colors = listOf(
                ZunePalette.Magenta.copy(alpha = if (zuneColors.isDark) 0.28f else 0.14f),
                ZunePalette.Orange.copy(alpha = if (zuneColors.isDark) 0.12f else 0.06f),
                backgroundColor
            )
        )
    }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("artist_detail_screen"),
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
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ambientWash)
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .statusBarsPadding(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Cabecera editorial con botón Atrás, avatar circular y acciones
                item(key = "artist_header", contentType = "artist_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onNavigateBack)
                                    .testTag("artist_detail_back_button"),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.9f)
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
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Surface(
                            modifier = Modifier.size(136.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                2.dp,
                                Brush.linearGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
                            )
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                EditorialArtworkCanvas(
                                    styleIndex = 2,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (!state.avatarUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(state.avatarUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = state.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Person,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(56.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = state.name,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 28.sp,
                            letterSpacing = (-0.5).sp,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (state.subtitle.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = state.subtitle,
                                fontFamily = ZuneBodyFontFamily,
                                fontSize = 13.5.sp,
                                textAlign = TextAlign.Center,
                                color = zuneColors.mutedMeta,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (state.topTracks.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(18.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .height(48.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            val first = state.topTracks.first()
                                            onPlayTrack(first, state.topTracks)
                                        }
                                        .testTag("artist_detail_play_button"),
                                    shape = CircleShape,
                                    color = Color.Transparent
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(ZunePalette.Magenta, ZunePalette.Orange)
                                                )
                                            )
                                            .padding(horizontal = 24.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(21.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.artist_detail_play),
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp,
                                            color = Color.White
                                        )
                                    }
                                }

                                Surface(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            val shuffled = state.topTracks.shuffled()
                                            shuffled.firstOrNull()?.let { onPlayTrack(it, shuffled) }
                                        }
                                        .testTag("artist_detail_shuffle_button"),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Shuffle,
                                            contentDescription = stringResource(R.string.artist_detail_shuffle),
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                when {
                    state.isLoading -> {
                        item(key = "artist_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    strokeWidth = 2.6.dp
                                )
                            }
                        }
                    }

                    state.errorMessage != null && state.topTracks.isEmpty() -> {
                        item(key = "artist_error") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = state.errorMessage,
                                    fontFamily = ZuneBodyFontFamily,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center,
                                    color = zuneColors.mutedMeta
                                )
                                Surface(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = onRetry)
                                        .testTag("artist_detail_retry_button"),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        text = stringResource(R.string.artist_detail_retry),
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        if (state.topTracks.isNotEmpty()) {
                            item(key = "artist_songs_header", contentType = "section_header") {
                                Text(
                                    text = stringResource(R.string.artist_detail_top_songs).uppercase(),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    letterSpacing = 0.9.sp,
                                    color = zuneColors.mutedMeta,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                                )
                            }

                            itemsIndexed(
                                items = state.topTracks,
                                key = { index, track -> "artist_track_${index}_${track.id}" },
                                contentType = { _, _ -> "artist_track_row" }
                            ) { index, track ->
                                val isCurrent = track.id == activeTrackId
                                Box(modifier = Modifier.padding(horizontal = 14.dp)) {
                                    SwipeableTrackRow(
                                        trackId = "artist_detail_${track.id}",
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
                                                onAddToPlaylist = { pendingTrackForPlaylist = track },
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
                                            onPlay = { onPlayTrack(track, state.topTracks) },
                                            onEnqueue = { onEnqueueTrack(track) },
                                            onAddToPlaylist = { pendingTrackForPlaylist = track },
                                            onDownloadOffline = if (track.isRemote) {
                                                { onDownloadTrackOffline(track) }
                                            } else null,
                                            onToggleFavorite = { onToggleFavorite(track.id) }
                                        )
                                    }
                                }
                            }
                        }

                        if (state.playlists.isNotEmpty()) {
                            item(key = "artist_playlists_header", contentType = "section_header") {
                                Text(
                                    text = stringResource(R.string.artist_detail_playlists).uppercase(),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    letterSpacing = 0.9.sp,
                                    color = zuneColors.mutedMeta,
                                    modifier = Modifier.padding(
                                        start = 20.dp,
                                        end = 20.dp,
                                        top = 14.dp,
                                        bottom = 4.dp
                                    )
                                )
                            }

                            item(key = "artist_playlists_carousel", contentType = "artist_playlists_carousel") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsIndexed(
                                        items = state.playlists,
                                        key = { index, pl -> "artist_pl_${index}_${pl.browseId}" },
                                        contentType = { _, _ -> "artist_playlist_card" }
                                    ) { index, playlist ->
                                        ArtistPlaylistCard(
                                            playlist = playlist,
                                            styleIndex = index,
                                            onClick = { onOpenPlaylist(playlist) }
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

    if (showCreatePlaylistSheet) {
        CreateHybridPlaylistSheet(
            availableTracks = state.topTracks,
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

@Composable
private fun ArtistPlaylistCard(
    playlist: MoodPlaylistItem,
    styleIndex: Int,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("artist_playlist_card_${playlist.browseId}"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(136.dp)
                .clip(RoundedCornerShape(14.dp))
        ) {
            EditorialArtworkCanvas(
                styleIndex = styleIndex + 1,
                modifier = Modifier.fillMaxSize()
            )
            if (!playlist.artworkUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(playlist.artworkUri)
                        .crossfade(true)
                        .build(),
                    contentDescription = playlist.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Text(
            text = playlist.title,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
