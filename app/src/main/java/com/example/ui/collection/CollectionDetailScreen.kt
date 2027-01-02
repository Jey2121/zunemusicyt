package com.example.ui.collection

import com.example.ui.skins.ZuneAdaptiveBottomBar

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodMoment
import com.example.domain.model.Track
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.components.withOccurrenceKeys
import com.example.ui.home.AddToPlaylistPickerSheet
import com.example.ui.home.CollectionTrackDeleteAction
import com.example.ui.home.CreateHybridPlaylistSheet
import com.example.ui.home.FloatingZuneMiniPlayer
import com.example.ui.home.HomeArtistItem
import com.example.ui.home.HomeUiState
import com.example.ui.home.PlaylistDownloadProgressState
import com.example.ui.skins.NocheVerdeConfirmDialog
import com.example.ui.skins.NocheVerdeDetailHeader
import com.example.ui.skins.NocheVerdeDetailTopBar
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode
import java.util.Locale

private sealed interface CollectionDrillDown {
    data class Playlist(val playlistId: Long) : CollectionDrillDown
    data class Album(val albumId: String) : CollectionDrillDown
    data class Artist(val artistId: String) : CollectionDrillDown
    data class Genre(val genreId: String) : CollectionDrillDown
}

/**
 * Pantalla de detalle unificada para cualquier apartado de "Colección" (Canciones, Listas de
 * reproducción, Álbumes, Artistas, Añadido recientemente, Tus "me gusta", Historial y Géneros),
 * adaptada a la paleta editorial Zono (`#EC008C` -> `#F7941D`) y temas Claro, Pizarra y AMOLED.
 */
@Composable
fun CollectionDetailScreen(
    category: CollectionCategory,
    uiState: HomeUiState,
    preferences: ZuneUserPreferences,
    onNavigateBack: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onPlayPlaylist: (HybridPlaylist) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onEnqueueAllTracks: (List<Track>, String) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onAddTrackToPlaylist: (HybridPlaylist, Track) -> Unit,
    onCreateHybridPlaylist: (name: String, description: String, tracks: List<Track>) -> Unit,
    onRemoveTrackFromPlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (HybridPlaylist) -> Unit,
    onRemoveTrackFromLiked: (Track) -> Unit = {},
    onRemoveTrackFromCollection: (Track, Boolean) -> Unit = { _, _ -> },
    onRemoveAlbumFromCollection: (CollectionAlbumItem) -> Unit = {},
    onRemoveArtistFromCollection: (CollectionArtistSummary) -> Unit = {},
    onOpenCollectionTrackOptions: (Track, CollectionTrackDeleteAction) -> Unit = { _, _ -> },
    onDownloadTrackOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onArtistClick: (HomeArtistItem) -> Unit,
    onOpenOnlineAlbum: (CollectionAlbumItem) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onMoodClick: (MoodMoment) -> Unit,
    onClearStatusMessage: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSkipPrevious: () -> Unit,
    onDeletePlaylistDownloads: (playlistTitle: String, trackIds: List<String>) -> Unit = { _, _ -> },
    playlistDownloadProgress: PlaylistDownloadProgressState = PlaylistDownloadProgressState(),
    onDownloadPlaylistOffline: (playlistKey: String, playlistTitle: String, tracks: List<Track>, artworkUri: String?) -> Unit = { _, _, _, _ -> },
    onCancelPlaylistDownload: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val overview = remember(
        uiState.isOnline,
        uiState.hasYouTubeSession,
        uiState.isLoadingOnlineLibrary,
        uiState.onlinePlaylists,
        uiState.onlineLibrarySongs,
        uiState.onlineLikedSongs,
        uiState.onlineHistoryTracks,
        uiState.onlineSavedAlbums,
        uiState.followedArtists,
        uiState.onlineSubscribedArtists,
        uiState.allOfflineEntries,
        uiState.downloadedEntries,
        uiState.downloadedPlaylistGroups,
        uiState.playlists,
        uiState.onlinePlaylistIds,
        uiState.offlinePlaylistIds,
        uiState.removedCollectionAlbumKeys,
        uiState.removedCollectionArtistKeys,
        uiState.removedCollectionRemotePlaylistKeys,
        uiState.removedCollectionSongIds,
        uiState.artists,
        uiState.favoriteTracks,
        uiState.listeningHistory,
        uiState.moodMoments
    ) {
        buildCollectionOverviewData(uiState = uiState)
    }

    var drillDown by remember { mutableStateOf<CollectionDrillDown?>(null) }
    var sortOption by rememberSaveable { mutableStateOf(CollectionSortOption.DATE_ADDED) }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showCreatePlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var pendingTrackForPlaylist by remember { mutableStateOf<Track?>(null) }
    var activeItemSheetTarget by remember { mutableStateOf<CollectionItemSheetTarget?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    val handleBack: () -> Unit = {
        if (drillDown != null) {
            drillDown = null
            searchQuery = ""
            searchVisible = false
        } else {
            onNavigateBack()
        }
    }

    BackHandler(enabled = drillDown != null) {
        handleBack()
    }

    val activePlaylist = (drillDown as? CollectionDrillDown.Playlist)?.let { target ->
        overview.playlists.firstOrNull { it.id == target.playlistId }
    }
    val activePlaylistKey = remember(activePlaylist?.id, activePlaylist?.sourceBrowseId, activePlaylist?.name) {
        val playlist = activePlaylist ?: return@remember ""
        playlist.sourceBrowseId?.takeIf { it.isNotBlank() }
            ?: if (playlist.id > 0L) "local_playlist:${playlist.id}" else playlist.name
    }
    val activePlaylistDownloadedIds = remember(activePlaylist, uiState.downloadedEntries) {
        val playlist = activePlaylist ?: return@remember emptyList()
        val byId = uiState.downloadedEntries.associate { it.track.id to it.track.id }
        val byVideoId = uiState.downloadedEntries.mapNotNull { entry ->
            entry.track.videoId?.let { vid -> vid to entry.track.id }
        }.toMap()
        playlist.tracks.mapNotNull { track ->
            byId[track.id] ?: track.videoId?.let { byVideoId[it] }
        }.distinct()
    }
    val activePlaylistPendingRemoteTracks = remember(activePlaylist, uiState.downloadedEntries) {
        val playlist = activePlaylist ?: return@remember emptyList()
        val byId = uiState.downloadedEntries.map { it.track.id }.toHashSet()
        val byVideoId = uiState.downloadedEntries.mapNotNull { it.track.videoId }.toHashSet()
        playlist.tracks.filter { track ->
            track.isRemote &&
                track.id !in byId &&
                (track.videoId == null || track.videoId !in byVideoId)
        }
    }
    val isActivePlaylistDownloading = activePlaylist != null &&
        playlistDownloadProgress.isDownloading &&
        playlistDownloadProgress.playlistKey == activePlaylistKey
    var showConfirmDeleteDownloads by remember(activePlaylist?.id) { mutableStateOf(false) }

    val activeAlbum = (drillDown as? CollectionDrillDown.Album)?.let { target ->
        overview.albums.firstOrNull { it.id == target.albumId }
    }
    val activeArtist = (drillDown as? CollectionDrillDown.Artist)?.let { target ->
        overview.artists.firstOrNull { it.id == target.artistId }
    }
    val activeGenre = (drillDown as? CollectionDrillDown.Genre)?.let { target ->
        overview.genres.firstOrNull { it.id == target.genreId }
    }

    val isTrackListingMode = drillDown != null || category in setOf(
        CollectionCategory.SONGS,
        CollectionCategory.RECENTLY_ADDED,
        CollectionCategory.LIKED_SONGS,
        CollectionCategory.HISTORY
    )

    val rawTracks: List<Track> = when {
        activePlaylist != null -> activePlaylist.tracks
        activeAlbum != null -> activeAlbum.tracks
        activeArtist != null -> activeArtist.tracks
        activeGenre != null -> activeGenre.tracks
        else -> when (category) {
            CollectionCategory.SONGS -> overview.allSongs
            CollectionCategory.RECENTLY_ADDED -> overview.recentlyAdded
            CollectionCategory.LIKED_SONGS -> overview.likedSongs
            CollectionCategory.HISTORY -> overview.historyTracks
            CollectionCategory.PLAYLISTS -> overview.playlists.flatMap { it.tracks }.distinctBy { it.id }
            CollectionCategory.ALBUMS -> overview.albums.flatMap { it.tracks }.distinctBy { it.id }
            CollectionCategory.ARTISTS,
            CollectionCategory.FOLLOWED_ARTISTS -> overview.artists.flatMap { it.tracks }.distinctBy { it.id }
            CollectionCategory.GENRES -> overview.genres.flatMap { it.tracks }.distinctBy { it.id }
        }
    }

    val normalizedQuery = searchQuery.trim().lowercase(Locale.ROOT)

    val displayedTracks = remember(rawTracks, sortOption, normalizedQuery) {
        val filtered = if (normalizedQuery.isEmpty()) {
            rawTracks
        } else {
            rawTracks.filter {
                it.title.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    it.artist.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    it.album.lowercase(Locale.ROOT).contains(normalizedQuery)
            }
        }
        when (sortOption) {
            CollectionSortOption.DATE_ADDED -> filtered
            CollectionSortOption.TITLE -> filtered.sortedBy { it.title.lowercase(Locale.ROOT) }
            CollectionSortOption.ARTIST -> filtered.sortedBy { it.artist.lowercase(Locale.ROOT) }
            CollectionSortOption.DURATION -> filtered.sortedByDescending { it.durationMs }
        }
    }

    val displayedPlaylists = remember(overview.playlists, sortOption, normalizedQuery) {
        val filtered = if (normalizedQuery.isEmpty()) overview.playlists else overview.playlists.filter {
            it.name.lowercase(Locale.ROOT).contains(normalizedQuery)
        }
        when (sortOption) {
            CollectionSortOption.DATE_ADDED -> filtered.sortedByDescending { it.updatedAtEpochMs }
            CollectionSortOption.TITLE -> filtered.sortedBy { it.name.lowercase(Locale.ROOT) }
            CollectionSortOption.ARTIST -> filtered.sortedByDescending { it.trackCount }
            CollectionSortOption.DURATION -> filtered.sortedByDescending { it.totalDurationMs }
        }
    }

    val displayedAlbums = remember(overview.albums, sortOption, normalizedQuery) {
        val filtered = if (normalizedQuery.isEmpty()) overview.albums else overview.albums.filter {
            it.title.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                it.artist.lowercase(Locale.ROOT).contains(normalizedQuery)
        }
        when (sortOption) {
            CollectionSortOption.DATE_ADDED -> filtered
            CollectionSortOption.TITLE -> filtered.sortedBy { it.title.lowercase(Locale.ROOT) }
            CollectionSortOption.ARTIST -> filtered.sortedBy { it.artist.lowercase(Locale.ROOT) }
            CollectionSortOption.DURATION -> filtered.sortedByDescending { it.totalDurationMs }
        }
    }

    val displayedArtists = remember(overview.artists, sortOption, normalizedQuery) {
        val filtered = if (normalizedQuery.isEmpty()) overview.artists else overview.artists.filter {
            it.name.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                it.genre.lowercase(Locale.ROOT).contains(normalizedQuery)
        }
        when (sortOption) {
            CollectionSortOption.TITLE, CollectionSortOption.ARTIST ->
                filtered.sortedBy { it.name.lowercase(Locale.ROOT) }
            CollectionSortOption.DURATION -> filtered.sortedByDescending { it.totalDurationMs }
            CollectionSortOption.DATE_ADDED -> filtered
        }
    }

    val displayedGenres = remember(overview.genres, sortOption, normalizedQuery) {
        val filtered = if (normalizedQuery.isEmpty()) overview.genres else overview.genres.filter {
            it.title.lowercase(Locale.ROOT).contains(normalizedQuery)
        }
        when (sortOption) {
            CollectionSortOption.TITLE, CollectionSortOption.ARTIST ->
                filtered.sortedBy { it.title.lowercase(Locale.ROOT) }
            CollectionSortOption.DURATION -> filtered.sortedByDescending { it.tracks.size }
            CollectionSortOption.DATE_ADDED -> filtered
        }
    }

    val heroTitle = when {
        activePlaylist != null -> activePlaylist.name
        activeAlbum != null -> activeAlbum.title
        activeArtist != null -> activeArtist.name
        activeGenre != null -> activeGenre.title
        else -> categoryTitle(category)
    }

    val heroSubtitle = when {
        isTrackListingMode -> {
            val count = rawTracks.size
            val duration = formatCollectionTotalDuration(rawTracks.sumOf { it.durationMs })
            buildString {
                append("$count ${if (count == 1) "canción" else "canciones"}")
                if (duration.isNotEmpty()) {
                    append(" · ")
                    append(duration)
                }
            }
        }
        category == CollectionCategory.PLAYLISTS -> {
            val pCount = overview.playlists.size
            val tCount = rawTracks.size
            "$pCount ${if (pCount == 1) "lista" else "listas"} · $tCount ${if (tCount == 1) "canción" else "canciones"}"
        }
        category == CollectionCategory.ALBUMS -> {
            val aCount = overview.albums.size
            val duration = formatCollectionTotalDuration(rawTracks.sumOf { it.durationMs })
            buildString {
                append("$aCount ${if (aCount == 1) "álbum" else "álbumes"}")
                if (duration.isNotEmpty()) {
                    append(" · ")
                    append(duration)
                }
            }
        }
        category == CollectionCategory.ARTISTS || category == CollectionCategory.FOLLOWED_ARTISTS -> {
            val count = overview.artists.size
            "$count ${if (count == 1) "artista" else "artistas"}"
        }
        else -> {
            val count = overview.genres.size
            "$count ${if (count == 1) "género" else "géneros"}"
        }
    }

    val heroArtworkUri = when {
        activePlaylist != null -> activePlaylist.coverUris.firstOrNull()
        activeAlbum != null -> activeAlbum.artworkUri
        activeArtist != null -> activeArtist.avatarUrl
        activeGenre != null -> activeGenre.artworkUri
        else -> null
    }
    val heroArtworkCircular = activeArtist != null

    val playableQueue = if (isTrackListingMode) displayedTracks else rawTracks

    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val backgroundColor = if (isNocheVerde) NocheVerdePalette.Background else MaterialTheme.colorScheme.background
    val ambientGradient = remember(zuneColors.themeMode, zuneColors.accentColor, category, drillDown, isNocheVerde) {
        if (isNocheVerde) {
            Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
        } else {
            val primaryGlow = when (category) {
                CollectionCategory.LIKED_SONGS -> ZunePalette.Magenta
                CollectionCategory.RECENTLY_ADDED -> ZunePalette.Orange
                else -> zuneColors.accentMagenta
            }
            val secondaryGlow = when (category) {
                CollectionCategory.LIKED_SONGS -> ZunePalette.Orange
                CollectionCategory.RECENTLY_ADDED -> ZunePalette.Magenta
                else -> zuneColors.accentOrange
            }
            val topAlpha = when (zuneColors.themeMode) {
                ZuneThemeMode.LIGHT -> 0.22f
                ZuneThemeMode.SLATE -> 0.34f
                ZuneThemeMode.AMOLED -> 0.32f
            }
            val midAlpha = when (zuneColors.themeMode) {
                ZuneThemeMode.LIGHT -> 0.11f
                ZuneThemeMode.SLATE -> 0.16f
                ZuneThemeMode.AMOLED -> 0.14f
            }
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to primaryGlow.copy(alpha = topAlpha),
                    0.38f to secondaryGlow.copy(alpha = midAlpha),
                    0.78f to backgroundColor.copy(alpha = 0.94f),
                    1.00f to backgroundColor
                )
            )
        }
    }

    val combinedPlaylistCandidates = remember(overview.isOnline, overview.allSongs, uiState.mostPlayedTracks) {
        val base = if (overview.isOnline) {
            overview.allSongs + uiState.mostPlayedTracks.filter { it.isRemote }
        } else {
            overview.allSongs.filter { it.isLocal }
        }
        base.distinctBy { it.id }
    }
    val keyedDisplayedTracks = remember(displayedTracks) {
        displayedTracks.withOccurrenceKeys("col_track") { it.id }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("collection_detail_screen"),
        containerColor = backgroundColor,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            ZuneAdaptiveBottomBar(
                track = uiState.playback.currentTrack,
                playback = uiState.playback,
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
                .background(backgroundColor),
            contentAlignment = Alignment.TopCenter
        ) {
            // Degradado ambiental superior estilo Zono Music fundido con el tema activo
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(410.dp)
                    .background(ambientGradient)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .statusBarsPadding(),
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 24.dp
                )
            ) {
                // 1. Barra superior: botón circular `<` a la izquierda y menú de descargas si la playlist tiene archivos locales
                item(key = "collection_top_bar", contentType = "top_bar") {
                    var playlistMenuExpanded by remember(activePlaylist?.id) { mutableStateOf(false) }

                    if (isNocheVerde) {
                        NocheVerdeDetailTopBar(
                            onBack = handleBack,
                            backTestTag = "collection_detail_back_button",
                            trailing = {
                                if (activePlaylist != null && activePlaylistDownloadedIds.isNotEmpty()) {
                                    Box {
                                        IconButton(
                                            onClick = { playlistMenuExpanded = true },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("collection_playlist_options_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MoreVert,
                                                contentDescription = stringResource(R.string.content_desc_more_options),
                                                tint = NocheVerdePalette.OnBackground
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = playlistMenuExpanded,
                                            onDismissRequest = { playlistMenuExpanded = false },
                                            containerColor = NocheVerdePalette.Pill
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(R.string.delete_playlist_downloads_option),
                                                        fontFamily = ZuneBodyFontFamily,
                                                        color = NocheVerdePalette.Error
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Rounded.DeleteOutline,
                                                        contentDescription = null,
                                                        tint = NocheVerdePalette.Error
                                                    )
                                                },
                                                onClick = {
                                                    playlistMenuExpanded = false
                                                    showConfirmDeleteDownloads = true
                                                },
                                                modifier = Modifier.testTag("collection_playlist_delete_downloads_option")
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CollectionTopCircleButton(
                                onClick = handleBack,
                                testTag = "collection_detail_back_button"
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = stringResource(R.string.content_desc_back),
                                    tint = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            if (activePlaylist != null && activePlaylistDownloadedIds.isNotEmpty()) {
                                Box {
                                    CollectionTopCircleButton(
                                        onClick = { playlistMenuExpanded = true },
                                        testTag = "collection_playlist_options_button"
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = stringResource(R.string.content_desc_more_options),
                                            tint = MaterialTheme.colorScheme.onBackground,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = playlistMenuExpanded,
                                        onDismissRequest = { playlistMenuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(R.string.delete_playlist_downloads_option),
                                                    fontFamily = ZuneBodyFontFamily,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            },
                                            onClick = {
                                                playlistMenuExpanded = false
                                                showConfirmDeleteDownloads = true
                                            },
                                            modifier = Modifier.testTag("collection_playlist_delete_downloads_option")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (showConfirmDeleteDownloads && activePlaylist != null && activePlaylistDownloadedIds.isNotEmpty()) {
                        if (isNocheVerde) {
                            NocheVerdeConfirmDialog(
                                title = stringResource(R.string.delete_playlist_downloads_dialog_title),
                                message = stringResource(R.string.delete_playlist_downloads_dialog_message),
                                confirmLabel = stringResource(R.string.dialog_confirm_delete),
                                dismissLabel = stringResource(R.string.dialog_cancel),
                                isDestructive = true,
                                confirmTestTag = "collection_delete_playlist_downloads_confirm",
                                dismissTestTag = "collection_delete_playlist_downloads_cancel",
                                onConfirm = {
                                    showConfirmDeleteDownloads = false
                                    onDeletePlaylistDownloads(activePlaylist.name, activePlaylistDownloadedIds)
                                },
                                onDismiss = { showConfirmDeleteDownloads = false },
                                modifier = Modifier.testTag("collection_delete_playlist_downloads_dialog")
                            )
                        } else {
                            AlertDialog(
                                onDismissRequest = { showConfirmDeleteDownloads = false },
                                modifier = Modifier.testTag("collection_delete_playlist_downloads_dialog"),
                                title = {
                                    Text(
                                        text = stringResource(R.string.delete_playlist_downloads_dialog_title),
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                text = {
                                    Text(
                                        text = stringResource(R.string.delete_playlist_downloads_dialog_message),
                                        fontFamily = ZuneBodyFontFamily
                                    )
                                },
                                confirmButton = {
                                    TextButton(
                                        onClick = {
                                            showConfirmDeleteDownloads = false
                                            onDeletePlaylistDownloads(activePlaylist.name, activePlaylistDownloadedIds)
                                        },
                                        modifier = Modifier.testTag("collection_delete_playlist_downloads_confirm")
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
                                        onClick = { showConfirmDeleteDownloads = false },
                                        modifier = Modifier.testTag("collection_delete_playlist_downloads_cancel")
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

                // 2. Bloque Hero centrado + Título + Subtítulo + Fila de acciones rápidas + Búsqueda + Ordenamiento
                item(key = "collection_hero_and_actions", contentType = "hero_actions") {
                    if (isNocheVerde) {
                        val canPlay = playableQueue.isNotEmpty()
                        val showPlaylistDownload = activePlaylist != null &&
                            (isActivePlaylistDownloading || activePlaylistPendingRemoteTracks.isNotEmpty() || activePlaylistDownloadedIds.isNotEmpty())
                        val isFullyDownloaded = !isActivePlaylistDownloading &&
                            activePlaylistPendingRemoteTracks.isEmpty() &&
                            activePlaylistDownloadedIds.isNotEmpty()
                        val dlProgressText = if (isActivePlaylistDownloading) {
                            stringResource(
                                R.string.collection_playlist_downloading_compact,
                                playlistDownloadProgress.completedCount,
                                playlistDownloadProgress.totalCount
                            )
                        } else null
                        val fallbackIcon: ImageVector = when (category) {
                            CollectionCategory.SONGS -> Icons.Rounded.MusicNote
                            CollectionCategory.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
                            CollectionCategory.ALBUMS -> Icons.Rounded.Album
                            CollectionCategory.ARTISTS,
                            CollectionCategory.FOLLOWED_ARTISTS -> Icons.Rounded.Person
                            CollectionCategory.RECENTLY_ADDED -> Icons.Rounded.LibraryAdd
                            CollectionCategory.LIKED_SONGS -> Icons.Rounded.FavoriteBorder
                            CollectionCategory.HISTORY -> Icons.Rounded.History
                            CollectionCategory.GENRES -> Icons.Rounded.GraphicEq
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            NocheVerdeDetailHeader(
                                artworkUri = heroArtworkUri,
                                title = heroTitle,
                                metaLine = heroSubtitle,
                                isCircularArtwork = heroArtworkCircular,
                                artworkSize = 188.dp,
                                fallbackIcon = fallbackIcon,
                                titleTestTag = "collection_detail_title",
                                showDownload = showPlaylistDownload,
                                isDownloaded = isFullyDownloaded,
                                isDownloading = isActivePlaylistDownloading,
                                downloadProgressText = dlProgressText,
                                downloadTestTag = "collection_playlist_download_button",
                                onDownloadClick = if (showPlaylistDownload && activePlaylist != null) {
                                    {
                                        when {
                                            isActivePlaylistDownloading -> onCancelPlaylistDownload()
                                            activePlaylistPendingRemoteTracks.isNotEmpty() -> {
                                                onDownloadPlaylistOffline(
                                                    activePlaylistKey,
                                                    activePlaylist.name,
                                                    activePlaylist.tracks,
                                                    activePlaylist.coverUris.firstOrNull()
                                                )
                                            }
                                            else -> showConfirmDeleteDownloads = true
                                        }
                                    }
                                } else null,
                                leadingExtra = {
                                    IconButton(
                                        onClick = {
                                            searchVisible = !searchVisible
                                            if (!searchVisible) searchQuery = ""
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("collection_detail_search_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = stringResource(R.string.content_desc_search),
                                            tint = if (searchVisible) NocheVerdePalette.Accent else NocheVerdePalette.MutedMeta,
                                            modifier = Modifier.size(25.dp)
                                        )
                                    }
                                    if (category == CollectionCategory.PLAYLISTS && drillDown == null) {
                                        IconButton(
                                            onClick = { showCreatePlaylistSheet = true },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("collection_detail_new_playlist_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Add,
                                                contentDescription = stringResource(R.string.playlists_new_cta),
                                                tint = NocheVerdePalette.MutedMeta,
                                                modifier = Modifier.size(26.dp)
                                            )
                                        }
                                    }
                                },
                                showShuffle = true,
                                shuffleEnabled = canPlay,
                                shuffleTestTag = "collection_detail_shuffle_button",
                                onShuffleClick = {
                                    val shuffled = playableQueue.shuffled()
                                    shuffled.firstOrNull()?.let { first ->
                                        onPlayTrack(first, shuffled)
                                    }
                                },
                                showPlay = true,
                                playEnabled = canPlay,
                                playTestTag = "collection_detail_play_button",
                                onPlayClick = {
                                    playableQueue.firstOrNull()?.let { first ->
                                        onPlayTrack(first, playableQueue)
                                    }
                                }
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                        ) {
                            Spacer(modifier = Modifier.height(14.dp))

                            CollectionDetailHeroGraphic(
                                category = category,
                                artworkUri = heroArtworkUri,
                                isCircularArtwork = heroArtworkCircular,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            )

                            Spacer(modifier = Modifier.height(34.dp))

                            Text(
                                text = heroTitle,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 28.sp,
                                lineHeight = 32.sp,
                                letterSpacing = (-0.6).sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("collection_detail_title")
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = heroSubtitle,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = 14.sp,
                                color = zuneColors.mutedMeta,
                                modifier = Modifier.testTag("collection_detail_subtitle")
                            )

                            Spacer(modifier = Modifier.height(18.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val canPlay = playableQueue.isNotEmpty()
                                Box(
                                    modifier = Modifier
                                        .height(48.dp)
                                        .alpha(if (canPlay) 1f else 0.45f)
                                        .clip(CircleShape)
                                        .background(zuneColors.accentHorizontalGradient)
                                        .clickable(enabled = canPlay) {
                                            playableQueue.firstOrNull()?.let { first ->
                                                onPlayTrack(first, playableQueue)
                                            }
                                        }
                                        .padding(start = 20.dp, end = 24.dp)
                                        .testTag("collection_detail_play_button"),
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
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.home_hero_play_cta),
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.5.sp,
                                            color = Color.White
                                        )
                                    }
                                }

                                CollectionActionCircleButton(
                                    enabled = canPlay,
                                    selected = false,
                                    onClick = {
                                        val shuffled = playableQueue.shuffled()
                                        shuffled.firstOrNull()?.let { first ->
                                            onPlayTrack(first, shuffled)
                                        }
                                    },
                                    testTag = "collection_detail_shuffle_button"
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shuffle,
                                        contentDescription = stringResource(R.string.content_desc_shuffle),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }

                                CollectionActionCircleButton(
                                    enabled = true,
                                    selected = searchVisible,
                                    onClick = {
                                        searchVisible = !searchVisible
                                        if (!searchVisible) searchQuery = ""
                                    },
                                    testTag = "collection_detail_search_button"
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = stringResource(R.string.content_desc_search),
                                        tint = if (searchVisible) Color.White else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }

                                if (category == CollectionCategory.PLAYLISTS && drillDown == null) {
                                    CollectionActionCircleButton(
                                        enabled = true,
                                        selected = false,
                                        onClick = { showCreatePlaylistSheet = true },
                                        testTag = "collection_detail_new_playlist_button"
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = stringResource(R.string.playlists_new_cta),
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }

                                if (
                                    activePlaylist != null &&
                                    (
                                        isActivePlaylistDownloading ||
                                            activePlaylistPendingRemoteTracks.isNotEmpty() ||
                                            activePlaylistDownloadedIds.isNotEmpty()
                                        )
                                ) {
                                    val haptic = LocalHapticFeedback.current
                                    val isFullyDownloaded = !isActivePlaylistDownloading &&
                                        activePlaylistPendingRemoteTracks.isEmpty() &&
                                        activePlaylistDownloadedIds.isNotEmpty()
                                    val pillSurface = when (zuneColors.themeMode) {
                                        ZuneThemeMode.LIGHT -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                        ZuneThemeMode.SLATE -> Color.White.copy(alpha = 0.14f)
                                        ZuneThemeMode.AMOLED -> Color.White.copy(alpha = 0.13f)
                                    }
                                    val pillBorder = if (isActivePlaylistDownloading || isFullyDownloaded) {
                                        ZunePalette.PlaylistAccentMagenta.copy(alpha = 0.50f)
                                    } else {
                                        zuneColors.hairlineDivider
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = pillSurface,
                                        border = BorderStroke(0.9.dp, pillBorder),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                when {
                                                    isActivePlaylistDownloading -> onCancelPlaylistDownload()
                                                    activePlaylistPendingRemoteTracks.isNotEmpty() -> {
                                                        onDownloadPlaylistOffline(
                                                            activePlaylistKey,
                                                            activePlaylist.name,
                                                            activePlaylist.tracks,
                                                            activePlaylist.coverUris.firstOrNull()
                                                        )
                                                    }
                                                    else -> showConfirmDeleteDownloads = true
                                                }
                                            }
                                            .testTag("collection_playlist_download_button")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            when {
                                                isActivePlaylistDownloading -> {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(15.dp),
                                                        strokeWidth = 2.dp,
                                                        color = ZunePalette.PlaylistAccentMagenta
                                                    )
                                                    Text(
                                                        text = stringResource(
                                                            R.string.collection_playlist_downloading_compact,
                                                            playlistDownloadProgress.completedCount,
                                                            playlistDownloadProgress.totalCount
                                                        ),
                                                        fontFamily = ZuneBodyFontFamily,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 13.sp,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = stringResource(R.string.content_desc_cancel_download),
                                                        tint = ZunePalette.PlaylistAccentMagenta,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }

                                                isFullyDownloaded -> {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = stringResource(R.string.mood_playlist_downloaded),
                                                        tint = ZunePalette.PlaylistAccentMagenta,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.mood_playlist_downloaded),
                                                        fontFamily = ZuneBodyFontFamily,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 13.sp,
                                                        color = ZunePalette.PlaylistAccentMagenta,
                                                        maxLines = 1
                                                    )
                                                }

                                                else -> {
                                                    val downloadLabel = if (activePlaylistDownloadedIds.isNotEmpty()) {
                                                        stringResource(
                                                            R.string.mood_playlist_download_remaining,
                                                            activePlaylistPendingRemoteTracks.size
                                                        )
                                                    } else {
                                                        stringResource(R.string.mood_playlist_download)
                                                    }
                                                    Icon(
                                                        imageVector = Icons.Rounded.Download,
                                                        contentDescription = downloadLabel,
                                                        tint = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Text(
                                                        text = downloadLabel,
                                                        fontFamily = ZuneBodyFontFamily,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 13.sp,
                                                        color = MaterialTheme.colorScheme.onSurface,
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

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {

                        // Campo de búsqueda interna desplegable
                        AnimatedVisibility(
                            visible = searchVisible,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.collection_search_hint, heroTitle),
                                        fontFamily = ZuneBodyFontFamily,
                                        fontSize = 14.sp
                                    )
                                },
                                singleLine = true,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = stringResource(R.string.content_desc_clear_search),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = zuneColors.accentMagenta,
                                    unfocusedBorderColor = zuneColors.hairlineDivider
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp)
                                    .testTag("collection_detail_search_input")
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Selector de ordenamiento compacto (ej. "Fecha añadida v")
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { sortMenuExpanded = true }
                                    .padding(vertical = 8.dp, horizontal = 2.dp)
                                    .testTag("collection_sort_selector"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = sortOptionLabel(sortOption),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.86f)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false },
                                containerColor = if (isNocheVerde) NocheVerdePalette.Pill else MaterialTheme.colorScheme.surface
                            ) {
                                CollectionSortOption.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = sortOptionLabel(option),
                                                fontWeight = if (option == sortOption) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (option == sortOption) zuneColors.accentMagenta else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        onClick = {
                                            sortOption = option
                                            sortMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }

                // 3. Listado de contenido dinámico según la categoría o sub-vista activa
                when {
                    isTrackListingMode -> {
                        if (displayedTracks.isEmpty()) {
                            item(key = "collection_tracks_empty", contentType = "collection_empty_state") {
                                CollectionEmptyStateCard(
                                    message = when {
                                        normalizedQuery.isNotEmpty() ->
                                            stringResource(R.string.search_no_results, searchQuery)
                                        else ->
                                            categoryEmptyMessage(category, isOnline = overview.isOnline)
                                    }
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = keyedDisplayedTracks,
                                key = { _, entry -> entry.key },
                                contentType = { _, _ -> "collection_track_row" }
                            ) { index, entry ->
                                val track = entry.item
                                val isCurrent = track.id == uiState.playback.currentTrack?.id
                                val deleteLabel = stringResource(R.string.collection_action_delete)
                                val deleteAction = when {
                                    activePlaylist != null && activePlaylist.id > 0L -> CollectionTrackDeleteAction(
                                        label = deleteLabel,
                                        dialogTitle = stringResource(R.string.collection_delete_playlist_song_title),
                                        dialogMessage = stringResource(
                                            R.string.collection_delete_playlist_song_message,
                                            track.title,
                                            activePlaylist.name
                                        ),
                                        confirmLabel = deleteLabel,
                                        onConfirm = { onRemoveTrackFromPlaylist(activePlaylist.id, track.id) }
                                    )
                                    drillDown == null && category == CollectionCategory.LIKED_SONGS -> CollectionTrackDeleteAction(
                                        label = deleteLabel,
                                        dialogTitle = stringResource(R.string.collection_delete_liked_song_title),
                                        dialogMessage = stringResource(
                                            R.string.collection_delete_liked_song_message,
                                            track.title
                                        ),
                                        confirmLabel = deleteLabel,
                                        onConfirm = { onRemoveTrackFromLiked(track) }
                                    )
                                    drillDown == null && category == CollectionCategory.HISTORY -> CollectionTrackDeleteAction(
                                        label = deleteLabel,
                                        dialogTitle = stringResource(R.string.collection_delete_history_song_title),
                                        dialogMessage = stringResource(
                                            R.string.collection_delete_history_song_message,
                                            track.title
                                        ),
                                        confirmLabel = deleteLabel,
                                        onConfirm = { onRemoveTrackFromCollection(track, true) }
                                    )
                                    else -> CollectionTrackDeleteAction(
                                        label = deleteLabel,
                                        dialogTitle = stringResource(R.string.collection_delete_collection_song_title),
                                        dialogMessage = stringResource(
                                            R.string.collection_delete_collection_song_message,
                                            track.title
                                        ),
                                        confirmLabel = deleteLabel,
                                        onConfirm = { onRemoveTrackFromCollection(track, false) }
                                    )
                                }
                                CollectionTrackRow(
                                    track = track,
                                    fallbackStyleIndex = index,
                                    isActive = isCurrent,
                                    isPlaying = isCurrent && uiState.playback.isPlaying,
                                    onClick = { onPlayTrack(track, displayedTracks) },
                                    onEnqueue = { onEnqueueTrack(track) },
                                    onPlayNext = { onPlayNextTrack(track) },
                                    onAddToPlaylist = { pendingTrackForPlaylist = track },
                                    onDownloadOffline = if (track.isRemote) {
                                        { onDownloadTrackOffline(track) }
                                    } else null,
                                    onToggleFavorite = { onToggleFavorite(track.id) },
                                    onRemoveFromPlaylist = activePlaylist?.takeIf { it.id > 0L }?.let { playlist ->
                                        { onRemoveTrackFromPlaylist(playlist.id, track.id) }
                                    },
                                    onOpenOptions = {
                                        onOpenCollectionTrackOptions(track, deleteAction)
                                    }
                                )
                            }
                        }
                    }

                    category == CollectionCategory.PLAYLISTS -> {
                        if (displayedPlaylists.isEmpty()) {
                            item(key = "collection_playlists_empty", contentType = "collection_empty_state") {
                                CollectionEmptyStateCard(
                                    message = if (overview.isOnline) {
                                        stringResource(R.string.collection_online_playlists_empty)
                                    } else {
                                        stringResource(R.string.playlists_empty_subtitle)
                                    },
                                    actionLabel = stringResource(R.string.playlists_new_cta),
                                    onActionClick = { showCreatePlaylistSheet = true }
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = displayedPlaylists,
                                key = { _, playlist -> "col_pl_${playlist.id}" },
                                contentType = { _, _ -> "collection_playlist_row" }
                            ) { index, playlist ->
                                CollectionPlaylistRow(
                                    playlist = playlist,
                                    fallbackStyleIndex = index,
                                    onOpen = {
                                        searchQuery = ""
                                        searchVisible = false
                                        drillDown = CollectionDrillDown.Playlist(playlist.id)
                                    },
                                    onOpenOptions = {
                                        activeItemSheetTarget = CollectionItemSheetTarget.Playlist(
                                            playlist = playlist,
                                            fallbackStyleIndex = index
                                        )
                                    }
                                )
                            }
                        }
                    }

                    category == CollectionCategory.ALBUMS -> {
                        if (displayedAlbums.isEmpty()) {
                            item(key = "collection_albums_empty", contentType = "collection_empty_state") {
                                CollectionEmptyStateCard(
                                    message = if (overview.isOnline) {
                                        stringResource(R.string.collection_online_albums_empty)
                                    } else {
                                        stringResource(R.string.collection_offline_albums_empty)
                                    }
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = displayedAlbums,
                                key = { _, album -> album.id },
                                contentType = { _, _ -> "collection_album_row" }
                            ) { index, album ->
                                CollectionAlbumRow(
                                    album = album,
                                    fallbackStyleIndex = index,
                                    onOpen = {
                                        if (album.tracks.isEmpty() && !album.browseId.isNullOrBlank()) {
                                            onOpenOnlineAlbum(album)
                                        } else {
                                            searchQuery = ""
                                            searchVisible = false
                                            drillDown = CollectionDrillDown.Album(album.id)
                                        }
                                    },
                                    onOpenOptions = {
                                        activeItemSheetTarget = CollectionItemSheetTarget.Album(
                                            album = album,
                                            fallbackStyleIndex = index
                                        )
                                    }
                                )
                            }
                        }
                    }

                    category == CollectionCategory.ARTISTS || category == CollectionCategory.FOLLOWED_ARTISTS -> {
                        if (displayedArtists.isEmpty()) {
                            item(key = "collection_artists_empty", contentType = "collection_empty_state") {
                                CollectionEmptyStateCard(
                                    message = when {
                                        normalizedQuery.isNotEmpty() ->
                                            stringResource(R.string.search_no_artists, searchQuery)
                                        overview.isOnline ->
                                            stringResource(R.string.collection_online_artists_empty)
                                        else ->
                                            stringResource(R.string.collection_offline_artists_empty)
                                    }
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = displayedArtists,
                                key = { _, artist -> artist.id },
                                contentType = { _, _ -> "collection_artist_row" }
                            ) { _, artist ->
                                CollectionArtistRow(
                                    artist = artist,
                                    onOpen = {
                                        val targetArtist = artist.homeArtist ?: HomeArtistItem(
                                            id = artist.id,
                                            name = artist.name,
                                            genre = artist.genre,
                                            avatarUrl = artist.avatarUrl,
                                            accentHex = artist.accentHex
                                        )
                                        onArtistClick(targetArtist)
                                    },
                                    onOpenOptions = {
                                        activeItemSheetTarget = CollectionItemSheetTarget.Artist(
                                            artist = artist
                                        )
                                    }
                                )
                            }
                        }
                    }

                    category == CollectionCategory.GENRES -> {
                        if (displayedGenres.isEmpty()) {
                            item(key = "collection_genres_empty", contentType = "collection_empty_state") {
                                CollectionEmptyStateCard(
                                    message = stringResource(R.string.collection_genres_empty)
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = displayedGenres,
                                key = { _, genre -> genre.id },
                                contentType = { _, _ -> "collection_genre_row" }
                            ) { _, genre ->
                                CollectionGenreRow(
                                    genre = genre,
                                    onOpen = {
                                        if (genre.tracks.isNotEmpty()) {
                                            searchQuery = ""
                                            searchVisible = false
                                            drillDown = CollectionDrillDown.Genre(genre.id)
                                        } else {
                                            genre.moodMoment?.let(onMoodClick)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylistSheet) {
        CreateHybridPlaylistSheet(
            availableTracks = combinedPlaylistCandidates,
            onCreate = onCreateHybridPlaylist,
            onDismiss = { showCreatePlaylistSheet = false }
        )
    }

    pendingTrackForPlaylist?.let { targetTrack ->
        AddToPlaylistPickerSheet(
            track = targetTrack,
            playlists = uiState.activeModeEditablePlaylists,
            onSelectPlaylist = { playlist -> onAddTrackToPlaylist(playlist, targetTrack) },
            onCreateNewPlaylist = { showCreatePlaylistSheet = true },
            onDismiss = { pendingTrackForPlaylist = null }
        )
    }

    activeItemSheetTarget?.let { target ->
        CollectionItemOptionsSheet(
            target = target,
            onOpenPlaylist = { playlist ->
                searchQuery = ""
                searchVisible = false
                drillDown = CollectionDrillDown.Playlist(playlist.id)
            },
            onPlayPlaylist = onPlayPlaylist,
            onEnqueuePlaylist = { playlist -> onEnqueueAllTracks(playlist.tracks, playlist.name) },
            onDeletePlaylist = onDeletePlaylist,
            onOpenAlbum = { album ->
                if (album.tracks.isEmpty() && !album.browseId.isNullOrBlank()) {
                    onOpenOnlineAlbum(album)
                } else {
                    searchQuery = ""
                    searchVisible = false
                    drillDown = CollectionDrillDown.Album(album.id)
                }
            },
            onPlayAlbum = { album ->
                album.tracks.firstOrNull()?.let { first -> onPlayTrack(first, album.tracks) }
            },
            onEnqueueAlbum = { album -> onEnqueueAllTracks(album.tracks, album.title) },
            onRemoveAlbum = onRemoveAlbumFromCollection,
            onOpenArtist = { artist ->
                val targetArtist = artist.homeArtist ?: HomeArtistItem(
                    id = artist.id,
                    name = artist.name,
                    genre = artist.genre,
                    avatarUrl = artist.avatarUrl,
                    accentHex = artist.accentHex
                )
                onArtistClick(targetArtist)
            },
            onPlayArtist = { artist ->
                artist.tracks.firstOrNull()?.let { first -> onPlayTrack(first, artist.tracks) }
            },
            onRemoveArtist = onRemoveArtistFromCollection,
            onDismiss = { activeItemSheetTarget = null }
        )
    }
}

@Composable
private fun CollectionTopCircleButton(
    onClick: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val fill = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color.White.copy(alpha = 0.78f)
        ZuneThemeMode.SLATE -> Color.Black.copy(alpha = 0.28f)
        ZuneThemeMode.AMOLED -> Color.White.copy(alpha = 0.12f)
    }

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = CircleShape,
            color = fill,
            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                content()
            }
        }
    }
}

@Composable
private fun CollectionActionCircleButton(
    enabled: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val fill = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color(0xFFECE7EB)
        ZuneThemeMode.SLATE -> Color(0xFF282E3E)
        ZuneThemeMode.AMOLED -> Color(0xFF1F1F26)
    }

    Box(
        modifier = Modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .then(
                if (selected) Modifier.background(zuneColors.accentHorizontalGradient)
                else Modifier.background(fill)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun CollectionDetailHeroGraphic(
    category: CollectionCategory,
    artworkUri: String?,
    isCircularArtwork: Boolean,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val heroRequest = rememberZuneImageRequest(data = artworkUri, width = 136.dp)

    if (heroRequest != null) {
        val shape = if (isCircularArtwork) CircleShape else RoundedCornerShape(26.dp)
        val borderColor = if (zuneColors.isDark) {
            Color.White.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
        }
        Box(
            modifier = modifier
                .size(136.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, borderColor, shape),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = heroRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        val heroIcon: ImageVector = when (category) {
            CollectionCategory.SONGS -> Icons.Rounded.MusicNote
            CollectionCategory.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
            CollectionCategory.ALBUMS -> Icons.Rounded.Album
            CollectionCategory.ARTISTS,
            CollectionCategory.FOLLOWED_ARTISTS -> Icons.Rounded.Person
            CollectionCategory.RECENTLY_ADDED -> Icons.Rounded.LibraryAdd
            CollectionCategory.LIKED_SONGS -> Icons.Rounded.FavoriteBorder
            CollectionCategory.HISTORY -> Icons.Rounded.History
            CollectionCategory.GENRES -> Icons.Rounded.GraphicEq
        }

        val iconTint = if (zuneColors.isDark) {
            Color.White
        } else {
            zuneColors.accentDeep
        }

        Box(
            modifier = modifier.size(126.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = heroIcon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(108.dp)
            )
        }
    }
}

@Composable
private fun categoryTitle(category: CollectionCategory): String = when (category) {
    CollectionCategory.SONGS -> stringResource(R.string.collection_songs)
    CollectionCategory.PLAYLISTS -> stringResource(R.string.collection_playlists)
    CollectionCategory.ALBUMS -> stringResource(R.string.collection_albums)
    CollectionCategory.ARTISTS,
    CollectionCategory.FOLLOWED_ARTISTS -> stringResource(R.string.collection_artists)
    CollectionCategory.RECENTLY_ADDED -> stringResource(R.string.collection_recently_added)
    CollectionCategory.LIKED_SONGS -> stringResource(R.string.collection_liked_songs)
    CollectionCategory.HISTORY -> stringResource(R.string.collection_filter_history)
    CollectionCategory.GENRES -> stringResource(R.string.collection_filter_genres)
}

@Composable
private fun sortOptionLabel(option: CollectionSortOption): String = when (option) {
    CollectionSortOption.DATE_ADDED -> stringResource(R.string.collection_sort_date_added)
    CollectionSortOption.TITLE -> stringResource(R.string.collection_sort_title)
    CollectionSortOption.ARTIST -> stringResource(R.string.collection_sort_artist)
    CollectionSortOption.DURATION -> stringResource(R.string.collection_sort_duration)
}

@Composable
private fun categoryEmptyMessage(category: CollectionCategory, isOnline: Boolean): String = when (category) {
    CollectionCategory.LIKED_SONGS -> if (isOnline) {
        stringResource(R.string.collection_online_liked_empty)
    } else {
        stringResource(R.string.collection_offline_liked_empty)
    }
    CollectionCategory.HISTORY -> if (isOnline) {
        stringResource(R.string.collection_online_history_empty)
    } else {
        stringResource(R.string.collection_offline_history_empty)
    }
    CollectionCategory.ARTISTS,
    CollectionCategory.FOLLOWED_ARTISTS -> if (isOnline) {
        stringResource(R.string.collection_online_artists_empty)
    } else {
        stringResource(R.string.collection_offline_artists_empty)
    }
    else -> if (isOnline) {
        stringResource(R.string.collection_online_songs_empty)
    } else {
        stringResource(R.string.collection_offline_songs_empty)
    }
}
