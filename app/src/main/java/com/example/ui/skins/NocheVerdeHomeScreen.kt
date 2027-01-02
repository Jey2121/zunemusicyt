package com.example.ui.skins

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.example.R
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodMoment
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.PodcastEpisode
import com.example.domain.model.PodcastEpisodeProgress
import com.example.domain.model.PodcastShow
import com.example.domain.model.Track
import com.example.ui.collection.CollectionCategory
import com.example.ui.collection.CollectionOverviewData
import com.example.ui.components.LocalTrackOptionsOpener
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.ArtistAlbumItem
import com.example.ui.home.HomeArtistItem
import com.example.ui.home.HomeTab
import com.example.ui.home.HomeUiState
import com.example.ui.home.LocalLibraryFilter
import com.example.ui.home.isIndividualRecentTrack
import com.example.ui.home.localTabItems
import com.example.ui.home.momentsTabItems
import com.example.ui.podcasts.PodcastsHomeUiState
import com.example.ui.theme.ZuneBodyFontFamily
import java.util.Locale

private val NocheVerdeAvatarAmber = Color(0xFF5E4312)
private val NocheVerdeArtistPlaceholder = Color(0xFF333333)
private val NocheVerdeCardShape = RoundedCornerShape(4.dp)
private val NocheVerdeRankedRowShape = RoundedCornerShape(6.dp)
private const val QUICK_ACCESS_MAX_ITEMS = 8
private const val MOST_PLAYED_MAX_ITEMS = 3
private const val ARTISTS_MAX_ITEMS = 16
private const val ALBUMS_MAX_ITEMS = 15
private const val GLOBAL_HITS_MAX_ITEMS = 15

@Immutable
private data class NocheVerdeTrendingAlbumCardModel(
    val id: String,
    val title: String,
    val artistOrMeta: String,
    val artworkUri: String?,
    val remoteAlbum: ArtistAlbumItem?,
    val localTracks: List<Track> = emptyList()
)

private fun isMeaningfulAlbumTitle(title: String): Boolean {
    val clean = title.trim().lowercase(Locale.ROOT)
    return clean.isNotBlank() &&
        clean != "unknown album" &&
        clean != "álbum desconocido" &&
        clean != "album desconocido" &&
        clean != "desconocido" &&
        clean != "unknown" &&
        clean != "singles"
}

/**
 * Pantalla de Inicio independiente del skin Noche Verde:
 * 1. Fila superior: avatar circular (abre Configuración) + píldoras (activa verde #1ED760 / texto negro).
 * 2. Cuadrícula de 2 columnas x 4 filas: tarjetas de 56 dp (#2A2A2A), portada cuadrada y título de hasta 2 líneas, separación 8 dp.
 * 3. "Álbumes tendencia para ti": carrusel de portadas de 144 dp con título y artista debajo.
 * 4. "Más escuchados": exactamente 3 filas numeradas con portada de 48 dp, título, artista y menú de tres puntos.
 * 5. "Artistas": carrusel de fotos circulares de 112 dp.
 * 6. "Éxitos globales": carrusel de portadas de 144 dp.
 * 7. Mini reproductor y barra inferior fijos (provistos por ZuneAdaptiveBottomBar).
 */
@Composable
internal fun NocheVerdeHomeBody(
    uiState: HomeUiState,
    activeTab: HomeTab,
    preferences: ZuneUserPreferences,
    collectionOverview: CollectionOverviewData,
    downloadedOfflinePlaylists: List<HybridPlaylist>,
    localEntriesQueue: List<Track>,
    podcastsState: PodcastsHomeUiState,
    bottomPadding: PaddingValues,
    onSelectTab: (HomeTab) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRequestAddToPlaylist: (Track) -> Unit,
    onDeleteDownloadedTrack: (Track) -> Unit,
    onOpenDownloadedPlaylist: (HybridPlaylist) -> Unit,
    onPlayDownloadedPlaylist: (HybridPlaylist) -> Unit,
    onSelectLocalFilter: (LocalLibraryFilter) -> Unit,
    onRefreshLocalLibrary: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onArtistClick: (HomeArtistItem) -> Unit,
    onOpenAlbum: (ArtistAlbumItem) -> Unit,
    onMoodClick: (MoodMoment) -> Unit,
    onRetryMoodCategories: () -> Unit,
    onOpenGlobalChartPlaylist: (MoodPlaylistItem) -> Unit,
    onOpenCollectionCategory: (CollectionCategory) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onEnsurePodcastsLoaded: (Boolean) -> Unit,
    onResumePodcastProgress: (PodcastEpisodeProgress) -> Unit,
    onRemovePodcastProgress: (String) -> Unit,
    onOpenPodcastShow: (PodcastShow) -> Unit,
    onToggleFollowPodcastShow: (PodcastShow) -> Unit,
    onPlayPodcastEpisode: (PodcastEpisode, List<PodcastEpisode>) -> Unit,
    onOpenCreatePlaylist: () -> Unit,
    onImportPlaylist: (rawUrl: String, onResult: (Boolean, String) -> Unit) -> Unit,
    onEditPlaylist: (HybridPlaylist, String, String) -> Unit,
    onDeletePlaylist: (HybridPlaylist) -> Unit,
    onPlayPlaylist: (HybridPlaylist) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    var showImportPlaylistDialog by remember { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<HybridPlaylist?>(null) }
    var deletingPlaylist by remember { mutableStateOf<HybridPlaylist?>(null) }
    val isLibraryMode = activeTab == HomeTab.PLAYLISTS || activeTab == HomeTab.LOCAL
    val activeTrackId = uiState.playback.currentTrack?.id
    val isPlaying = uiState.playback.isPlaying
    var selectedPodcastFilterKey by rememberSaveable { mutableStateOf(NV_PODCAST_FILTER_FOR_YOU) }
    val derivedPodcastsState = rememberNocheVerdePodcastsDerivedState(
        state = podcastsState,
        selectedFilterKey = selectedPodcastFilterKey
    )

    // 2. Cuadrícula 2x4 de accesos recientes reales
    val quickAccessTracks = remember(
        uiState.isOnline,
        uiState.recentlyPlayed,
        uiState.listeningHistory,
        uiState.favoriteTracks,
        uiState.mostPlayedTracks,
        uiState.onlineLibrarySongs,
        uiState.allOfflineEntries
    ) {
        val candidates = if (uiState.isOnline) {
            uiState.recentlyPlayed.filter { it.isRemote } +
                uiState.listeningHistory.filter { it.isRemote } +
                uiState.favoriteTracks.filter { it.isRemote } +
                uiState.mostPlayedTracks.filter { it.isRemote } +
                uiState.onlineLibrarySongs.filter { it.isRemote }
        } else {
            uiState.recentlyPlayed.filter { it.isLocal } +
                uiState.listeningHistory.filter { it.isLocal } +
                uiState.favoriteTracks.filter { it.isLocal } +
                uiState.mostPlayedTracks.filter { it.isLocal } +
                uiState.allOfflineEntries.map { it.track }.filter { it.isLocal }
        }
        candidates
            .filter { isIndividualRecentTrack(it) }
            .distinctBy { it.id }
            .take(QUICK_ACCESS_MAX_ITEMS)
    }

    // 3. "Álbumes tendencia para ti": álbumes reales guardados online o derivados de la colección real
    val trendingAlbums = remember(
        uiState.isOnline,
        uiState.onlineSavedAlbums,
        collectionOverview.albums
    ) {
        val fromSaved = if (uiState.isOnline) {
            uiState.onlineSavedAlbums
                .filter { it.browseId.isNotBlank() && isMeaningfulAlbumTitle(it.title) }
                .distinctBy { it.browseId }
                .map { album ->
                    NocheVerdeTrendingAlbumCardModel(
                        id = "saved_${album.browseId}",
                        title = album.title,
                        artistOrMeta = album.subtitle.trim().ifBlank { album.year.trim() },
                        artworkUri = album.artworkUri,
                        remoteAlbum = album
                    )
                }
        } else {
            emptyList()
        }
        val fromCollection = collectionOverview.albums
            .filter { isMeaningfulAlbumTitle(it.title) && (it.browseId != null || it.tracks.isNotEmpty()) }
            .map { album ->
                val remoteRef = album.browseId?.takeIf { it.isNotBlank() }?.let { bid ->
                    ArtistAlbumItem(
                        browseId = bid,
                        title = album.title,
                        subtitle = album.artist.ifBlank { album.subtitle },
                        artworkUri = album.artworkUri
                    )
                }
                NocheVerdeTrendingAlbumCardModel(
                    id = "col_${album.id}",
                    title = album.title,
                    artistOrMeta = album.artist.trim().ifBlank { album.subtitle.trim() },
                    artworkUri = album.artworkUri,
                    remoteAlbum = remoteRef,
                    localTracks = album.tracks
                )
            }
        (fromSaved + fromCollection)
            .distinctBy { it.title.trim().lowercase(Locale.ROOT) }
            .take(ALBUMS_MAX_ITEMS)
    }

    // 4. "Más escuchados": exactamente 3 filas numeradas con pistas reales
    val mostPlayedTracks = remember(
        uiState.isOnline,
        uiState.mostPlayedTracks,
        uiState.listeningHistory
    ) {
        val modeMostPlayed = if (uiState.isOnline) {
            uiState.mostPlayedTracks.filter { it.isRemote }
        } else {
            uiState.mostPlayedTracks.filter { it.isLocal }
        }
        val primary = modeMostPlayed
            .filter { isIndividualRecentTrack(it) }
            .distinctBy { it.id }
        if (primary.isNotEmpty()) {
            primary.take(MOST_PLAYED_MAX_ITEMS)
        } else {
            val modeHistory = if (uiState.isOnline) {
                uiState.listeningHistory.filter { it.isRemote }
            } else {
                uiState.listeningHistory.filter { it.isLocal }
            }
            modeHistory
                .filter { isIndividualRecentTrack(it) }
                .distinctBy { it.id }
                .take(MOST_PLAYED_MAX_ITEMS)
        }
    }

    // 5. "Artistas": fotos circulares reales
    val artists = remember(uiState.artists) {
        uiState.artists
            .filter { it.name.isNotBlank() }
            .distinctBy { it.id.ifBlank { it.name.lowercase(Locale.ROOT) } }
            .take(ARTISTS_MAX_ITEMS)
    }

    // 6. "Éxitos globales": portadas de 144 dp reales en modo en línea
    val globalHits = remember(uiState.isOnline, uiState.globalChartPlaylists) {
        if (uiState.isOnline) {
            uiState.globalChartPlaylists
                .filter { it.title.isNotBlank() && it.browseId.isNotBlank() }
                .distinctBy { it.browseId }
                .take(GLOBAL_HITS_MAX_ITEMS)
        } else {
            emptyList()
        }
    }

    val hasAnyHomeSection = quickAccessTracks.isNotEmpty() ||
        trendingAlbums.isNotEmpty() ||
        mostPlayedTracks.isNotEmpty() ||
        artists.isNotEmpty() ||
        globalHits.isNotEmpty()

    val isLoadingHome = uiState.isLoadingFeed ||
        uiState.isLoadingMostPlayed ||
        uiState.isLoadingGlobalCharts ||
        uiState.isLoadingOnlineLibrary

    val downloadedArtwork = remember(uiState.downloadedEntries) {
        uiState.downloadedEntries.firstOrNull { !it.track.artworkUri.isNullOrBlank() }?.track?.artworkUri
    }
    val localArtwork = remember(uiState.localTracks) {
        uiState.localTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
    }
    val offlinePlaylistArtwork = remember(downloadedOfflinePlaylists) {
        downloadedOfflinePlaylists.firstOrNull { it.coverUris.isNotEmpty() }?.coverUris?.firstOrNull()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NocheVerdePalette.Background)
            .testTag("noche_verde_home_root"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Fila superior fija con avatar y píldoras
        NocheVerdeTopHeader(
            preferences = preferences,
            activeTab = activeTab,
            isOnline = uiState.isOnline,
            isLibraryMode = isLibraryMode,
            onSelectTab = onSelectTab,
            onOpenSettings = onOpenSettings,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(
                top = 6.dp,
                bottom = bottomPadding.calculateBottomPadding() + 24.dp
            )
        ) {
            when (activeTab) {
                HomeTab.MUSIC -> {
                    if (!hasAnyHomeSection) {
                        item(key = "nv_home_empty", contentType = "nv_empty") {
                            NocheVerdeHomeEmptyState(
                                isLoading = isLoadingHome,
                                isOnline = uiState.isOnline,
                                hasAudioPermission = uiState.hasAudioPermission,
                                onOpenSearch = onOpenSearch,
                                onRequestAudioPermission = onRequestAudioPermission
                            )
                        }
                    } else {
                        // 2. Cuadrícula 2 columnas x 4 filas
                        if (quickAccessTracks.isNotEmpty()) {
                            item(key = "nv_quick_access", contentType = "nv_quick_access_grid") {
                                NocheVerdeQuickAccessGrid(
                                    tracks = quickAccessTracks,
                                    activeTrackId = activeTrackId,
                                    isPlaying = isPlaying,
                                    onTrackClick = { track -> onPlayTrack(track, quickAccessTracks) },
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }

                        // 3. Álbumes tendencia para ti
                        if (trendingAlbums.isNotEmpty()) {
                            item(key = "nv_albums_spacer", contentType = "spacer") {
                                Spacer(modifier = Modifier.height(26.dp))
                            }
                            item(key = "nv_trending_albums", contentType = "nv_albums_carousel") {
                                NocheVerdeTrendingAlbumsSection(
                                    albums = trendingAlbums,
                                    onAlbumClick = { album ->
                                        when {
                                            album.remoteAlbum != null -> onOpenAlbum(album.remoteAlbum)
                                            album.localTracks.isNotEmpty() -> onPlayTrack(
                                                album.localTracks.first(),
                                                album.localTracks
                                            )
                                        }
                                    }
                                )
                            }
                        }

                        // 4. Más escuchados (exactamente 3 filas numeradas)
                        if (mostPlayedTracks.isNotEmpty()) {
                            item(key = "nv_most_played_spacer", contentType = "spacer") {
                                Spacer(modifier = Modifier.height(26.dp))
                            }
                            item(key = "nv_most_played", contentType = "nv_most_played_list") {
                                NocheVerdeMostPlayedSection(
                                    tracks = mostPlayedTracks,
                                    activeTrackId = activeTrackId,
                                    isPlaying = isPlaying,
                                    onTrackClick = { track -> onPlayTrack(track, mostPlayedTracks) },
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }

                        // 5. Artistas
                        if (artists.isNotEmpty()) {
                            item(key = "nv_artists_spacer", contentType = "spacer") {
                                Spacer(modifier = Modifier.height(26.dp))
                            }
                            item(key = "nv_artists", contentType = "nv_artists_carousel") {
                                NocheVerdeArtistsSection(
                                    artists = artists,
                                    onArtistClick = onArtistClick
                                )
                            }
                        }

                        // 6. Éxitos globales
                        if (globalHits.isNotEmpty()) {
                            item(key = "nv_global_hits_spacer", contentType = "spacer") {
                                Spacer(modifier = Modifier.height(26.dp))
                            }
                            item(key = "nv_global_hits", contentType = "nv_global_hits_carousel") {
                                NocheVerdeGlobalHitsSection(
                                    playlists = globalHits,
                                    onPlaylistClick = onOpenGlobalChartPlaylist
                                )
                            }
                        }
                    }
                }

                HomeTab.PODCASTS -> {
                    nocheVerdePodcastsHomeTabItems(
                        state = podcastsState,
                        derived = derivedPodcastsState,
                        activeTrackId = activeTrackId,
                        isPlaying = isPlaying,
                        onSelectFilter = { selectedPodcastFilterKey = it },
                        onResumeProgress = onResumePodcastProgress,
                        onRemoveProgress = onRemovePodcastProgress,
                        onOpenShow = onOpenPodcastShow,
                        onToggleFollowShow = onToggleFollowPodcastShow,
                        onPlayEpisode = onPlayPodcastEpisode,
                        onRetrySuggestions = { onEnsurePodcastsLoaded(true) }
                    )
                }

                HomeTab.MOMENTOS -> {
                    val offlineRecent = uiState.recentlyPlayed
                        .filter { it.isLocal && isIndividualRecentTrack(it) }
                        .ifEmpty {
                            uiState.allOfflineEntries
                                .map { it.track }
                                .filter { it.isLocal && isIndividualRecentTrack(it) }
                                .take(15)
                        }
                    val offlineMostPlayed = uiState.mostPlayedTracks
                        .filter { it.isLocal && isIndividualRecentTrack(it) }
                        .ifEmpty {
                            uiState.allOfflineEntries
                                .map { it.track }
                                .filter { it.isLocal && isIndividualRecentTrack(it) }
                                .take(12)
                        }
                    momentsTabItems(
                        isOnline = uiState.isOnline,
                        moods = uiState.moodMoments,
                        isLoadingCategories = uiState.isLoadingMoodCategories,
                        categoriesError = uiState.moodCategoriesError,
                        offlineRecentTracks = offlineRecent,
                        offlineMostPlayedTracks = offlineMostPlayed,
                        offlineArtists = if (uiState.isOnline) emptyList() else uiState.artists,
                        activeTrackId = activeTrackId,
                        isPlaying = isPlaying,
                        onMoodClick = onMoodClick,
                        onRetryCategories = onRetryMoodCategories,
                        onPlayTrack = onPlayTrack,
                        onArtistClick = onArtistClick
                    )
                }

                HomeTab.PLAYLISTS -> {
                    nocheVerdeLibraryItems(
                        overview = collectionOverview,
                        downloadedCount = uiState.downloadedEntries.size,
                        localDeviceCount = uiState.localTracks.size,
                        downloadedPlaylistCount = downloadedOfflinePlaylists.size,
                        downloadedArtworkUri = downloadedArtwork,
                        localArtworkUri = localArtwork,
                        offlinePlaylistArtworkUri = offlinePlaylistArtwork,
                        isOnline = uiState.isOnline,
                        onOpenCategory = onOpenCollectionCategory,
                        onOpenOffline = { onSelectTab(HomeTab.LOCAL) },
                        onOpenCreatePlaylist = onOpenCreatePlaylist,
                        onOpenImportPlaylist = { showImportPlaylistDialog = true },
                        onPlayPlaylist = onPlayPlaylist,
                        onRequestEditPlaylist = { editingPlaylist = it },
                        onRequestDeletePlaylist = { deletingPlaylist = it }
                    )
                }

                HomeTab.LOCAL -> {
                    localTabItems(
                        entries = uiState.filteredOfflineEntries,
                        queue = localEntriesQueue,
                        totalDeviceCount = uiState.localTracks.size,
                        totalDownloadCount = uiState.downloadedEntries.size,
                        selectedFilter = uiState.localFilter,
                        hasAudioPermission = uiState.hasAudioPermission,
                        activeTrackId = activeTrackId,
                        isPlaying = isPlaying,
                        onSelectFilter = onSelectLocalFilter,
                        onRefreshClick = onRefreshLocalLibrary,
                        onRequestPermission = onRequestAudioPermission,
                        onPlayTrack = onPlayTrack,
                        onEnqueueTrack = onEnqueueTrack,
                        onRequestAddToPlaylist = onRequestAddToPlaylist,
                        onToggleFavorite = onToggleFavorite,
                        onDeleteDownload = onDeleteDownloadedTrack,
                        downloadedPlaylists = downloadedOfflinePlaylists,
                        onOpenDownloadedPlaylist = onOpenDownloadedPlaylist,
                        onPlayDownloadedPlaylist = onPlayDownloadedPlaylist
                    )
                }
            }
        }
    }

    if (showImportPlaylistDialog) {
        NocheVerdeImportPlaylistDialog(
            onDismiss = { showImportPlaylistDialog = false },
            onConfirmImport = onImportPlaylist
        )
    }

    editingPlaylist?.let { target ->
        NocheVerdeEditPlaylistDialog(
            playlist = target,
            onDismiss = { editingPlaylist = null },
            onSave = { name, desc -> onEditPlaylist(target, name, desc) }
        )
    }

    deletingPlaylist?.let { target ->
        NocheVerdeDeletePlaylistDialog(
            playlist = target,
            onDismiss = { deletingPlaylist = null },
            onConfirmDelete = { onDeletePlaylist(target) }
        )
    }
}

@Composable
private fun NocheVerdeTopHeader(
    preferences: ZuneUserPreferences,
    activeTab: HomeTab,
    isOnline: Boolean,
    isLibraryMode: Boolean,
    onSelectTab: (HomeTab) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pillScrollState = rememberScrollState()
    Column(
        modifier = modifier
            .background(NocheVerdePalette.Background)
            .statusBarsPadding()
            .padding(top = 8.dp, bottom = 10.dp)
    ) {
        if (isLibraryMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NocheVerdeProfileAvatarButton(
                    userName = preferences.userName,
                    userEmail = preferences.userEmail,
                    avatarUrl = preferences.userAvatarUrl,
                    onClick = onOpenSettings
                )
                Text(
                    text = stringResource(R.string.skin_nv_library_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 26.sp,
                    letterSpacing = (-0.5).sp,
                    color = NocheVerdePalette.OnBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (activeTab == HomeTab.LOCAL) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(pillScrollState)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NocheVerdeFilterPill(
                        label = stringResource(R.string.skin_nv_library_pill_all),
                        selected = false,
                        testTag = "noche_verde_pill_coleccion",
                        onClick = { onSelectTab(HomeTab.PLAYLISTS) }
                    )
                    NocheVerdeFilterPill(
                        label = stringResource(R.string.skin_nv_library_pill_offline),
                        selected = true,
                        testTag = "noche_verde_pill_local",
                        onClick = { onSelectTab(HomeTab.LOCAL) }
                    )
                }
            }
        } else {
            // start = 8.dp + (48 - 32)/2 = 16.dp exactos al borde visual del avatar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(pillScrollState)
                    .padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NocheVerdeProfileAvatarButton(
                    userName = preferences.userName,
                    userEmail = preferences.userEmail,
                    avatarUrl = preferences.userAvatarUrl,
                    onClick = onOpenSettings
                )
                NocheVerdeFilterPill(
                    label = stringResource(R.string.skin_nv_pill_music),
                    selected = activeTab == HomeTab.MUSIC,
                    testTag = "noche_verde_pill_music",
                    onClick = { onSelectTab(HomeTab.MUSIC) }
                )
                if (isOnline) {
                    NocheVerdeFilterPill(
                        label = stringResource(R.string.skin_nv_pill_podcasts),
                        selected = activeTab == HomeTab.PODCASTS,
                        testTag = "noche_verde_pill_podcasts",
                        onClick = { onSelectTab(HomeTab.PODCASTS) }
                    )
                }
                NocheVerdeFilterPill(
                    label = stringResource(R.string.skin_nv_pill_moments),
                    selected = activeTab == HomeTab.MOMENTOS,
                    testTag = "noche_verde_pill_momentos",
                    onClick = { onSelectTab(HomeTab.MOMENTOS) }
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeProfileAvatarButton(
    userName: String,
    userEmail: String,
    avatarUrl: String,
    onClick: () -> Unit
) {
    val openSettingsDesc = stringResource(R.string.skin_nv_open_settings)
    val initial = remember(userName, userEmail) {
        val candidate = userName.trim().ifBlank { userEmail.trim() }
        candidate.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString()
    }
    var imageFailed by remember(avatarUrl) { mutableStateOf(false) }
    val avatarRequest = rememberZuneImageRequest(
        data = avatarUrl.takeIf { it.isNotBlank() && !imageFailed },
        width = 32.dp,
        height = 32.dp
    )

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = openSettingsDesc,
                onClick = onClick
            )
            .semantics { contentDescription = openSettingsDesc }
            .testTag("noche_verde_avatar_settings"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(NocheVerdeAvatarAmber),
            contentAlignment = Alignment.Center
        ) {
            if (avatarRequest != null && !imageFailed) {
                AsyncImage(
                    model = avatarRequest,
                    contentDescription = openSettingsDesc,
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        if (state is AsyncImagePainter.State.Error) {
                            imageFailed = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (!initial.isNullOrBlank()) {
                Text(
                    text = initial,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    lineHeight = 14.sp,
                    color = NocheVerdePalette.OnBackground
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = NocheVerdePalette.OnBackground,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeFilterPill(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val bgColor = if (selected) NocheVerdePalette.Accent else NocheVerdePalette.Pill
    val contentColor = if (selected) NocheVerdePalette.OnAccent else NocheVerdePalette.OnBackground

    Surface(
        onClick = onClick,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 32.dp)
            .semantics { this.selected = selected }
            .testTag(testTag),
        shape = RoundedCornerShape(50),
        color = bgColor,
        contentColor = contentColor
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NocheVerdeQuickAccessGrid(
    tracks: List<Track>,
    activeTrackId: String?,
    isPlaying: Boolean,
    onTrackClick: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val rows = remember(tracks) { tracks.chunked(2) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("noche_verde_quick_access_grid"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEach { rowTracks ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowTracks.forEach { track ->
                    val isCurrent = track.id == activeTrackId
                    NocheVerdeQuickAccessCard(
                        track = track,
                        isActive = isCurrent && isPlaying,
                        onClick = { onTrackClick(track) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowTracks.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NocheVerdeQuickAccessCard(
    track: Track,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trackOptionsOpener = LocalTrackOptionsOpener.current
    var hasImageError by remember(track.id, track.artworkUri) { mutableStateOf(false) }
    val artworkRequest = rememberZuneImageRequest(
        data = track.artworkUri,
        width = 56.dp,
        height = 56.dp
    )

    Row(
        modifier = modifier
            .height(56.dp)
            .clip(NocheVerdeCardShape)
            .background(NocheVerdePalette.Pill)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { trackOptionsOpener(track) }
            )
            .testTag("noche_verde_quick_access_${track.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .background(NocheVerdeArtistPlaceholder),
            contentAlignment = Alignment.Center
        ) {
            if (artworkRequest != null && !hasImageError) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        if (state is AsyncImagePainter.State.Error) {
                            hasImageError = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = track.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp,
                lineHeight = 15.5.sp,
                color = if (isActive) NocheVerdePalette.Accent else NocheVerdePalette.OnBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isActive) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = NocheVerdePalette.Accent,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeTrendingAlbumsSection(
    albums: List<NocheVerdeTrendingAlbumCardModel>,
    onAlbumClick: (NocheVerdeTrendingAlbumCardModel) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("noche_verde_trending_albums"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NocheVerdeSectionHeader(
            title = stringResource(R.string.skin_nv_section_suggested_albums),
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(items = albums, key = { it.id }) { album ->
                val subtitle = if (album.artistOrMeta.isNotBlank()) {
                    stringResource(R.string.skin_nv_album_label_with_meta, album.artistOrMeta)
                } else {
                    stringResource(R.string.skin_nv_album_label)
                }
                NocheVerdeMediaSquareCard(
                    title = album.title,
                    subtitle = subtitle,
                    artworkUri = album.artworkUri,
                    isAlbumPlaceholder = true,
                    onClick = { onAlbumClick(album) },
                    testTag = "noche_verde_album_${album.id}"
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeGlobalHitsSection(
    playlists: List<MoodPlaylistItem>,
    onPlaylistClick: (MoodPlaylistItem) -> Unit
) {
    val defaultSubtitle = stringResource(R.string.skin_nv_playlist_label)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("noche_verde_global_hits"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NocheVerdeSectionHeader(
            title = stringResource(R.string.skin_nv_section_global_hits),
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(items = playlists, key = { it.browseId }) { playlist ->
                val subtitle = playlist.subtitle.trim().ifBlank { defaultSubtitle }
                NocheVerdeMediaSquareCard(
                    title = playlist.title,
                    subtitle = subtitle,
                    artworkUri = playlist.artworkUri,
                    isAlbumPlaceholder = false,
                    onClick = { onPlaylistClick(playlist) },
                    testTag = "noche_verde_global_hit_${playlist.browseId}"
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeMediaSquareCard(
    title: String,
    subtitle: String,
    artworkUri: String?,
    isAlbumPlaceholder: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    var hasImageError by remember(artworkUri) { mutableStateOf(false) }
    val artworkRequest = rememberZuneImageRequest(
        data = artworkUri,
        width = 144.dp,
        height = 144.dp
    )

    Column(
        modifier = Modifier
            .width(144.dp)
            .clip(NocheVerdeCardShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(144.dp)
                .clip(NocheVerdeCardShape)
                .background(NocheVerdePalette.Pill),
            contentAlignment = Alignment.Center
        ) {
            if (artworkRequest != null && !hasImageError) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        if (state is AsyncImagePainter.State.Error) {
                            hasImageError = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = if (isAlbumPlaceholder) Icons.Rounded.Album else Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                color = NocheVerdePalette.OnBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = NocheVerdePalette.MutedMeta,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NocheVerdeMostPlayedSection(
    tracks: List<Track>,
    activeTrackId: String?,
    isPlaying: Boolean,
    onTrackClick: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("noche_verde_most_played"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            NocheVerdeSectionHeader(
                title = stringResource(R.string.skin_nv_section_most_played),
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(R.string.skin_nv_section_most_played_subtitle),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = NocheVerdePalette.MutedMeta,
                maxLines = 1
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tracks.take(MOST_PLAYED_MAX_ITEMS).forEachIndexed { index, track ->
                NocheVerdeRankedTrackRow(
                    rank = index + 1,
                    track = track,
                    isActive = track.id == activeTrackId,
                    isPlaying = track.id == activeTrackId && isPlaying,
                    onClick = { onTrackClick(track) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NocheVerdeRankedTrackRow(
    rank: Int,
    track: Track,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit
) {
    val trackOptionsOpener = LocalTrackOptionsOpener.current
    val optionsLabel = stringResource(R.string.skin_nv_options_for, track.title)
    var hasImageError by remember(track.id, track.artworkUri) { mutableStateOf(false) }
    val artworkRequest = rememberZuneImageRequest(
        data = track.artworkUri,
        width = 48.dp,
        height = 48.dp
    )
    val rankColor = if (rank == 1 || isActive) {
        NocheVerdePalette.Accent
    } else {
        NocheVerdePalette.MutedMeta
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(NocheVerdeRankedRowShape)
            .background(NocheVerdePalette.Pill)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { trackOptionsOpener(track) }
            )
            .padding(start = 8.dp, end = 2.dp, top = 8.dp, bottom = 8.dp)
            .testTag("noche_verde_ranked_track_${track.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = rank.toString(),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = rankColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(20.dp)
        )
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(NocheVerdeCardShape)
                .background(NocheVerdeArtistPlaceholder),
            contentAlignment = Alignment.Center
        ) {
            if (artworkRequest != null && !hasImageError) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        if (state is AsyncImagePainter.State.Error) {
                            hasImageError = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isPlaying) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = NocheVerdePalette.Accent,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = track.title,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    color = if (isActive) NocheVerdePalette.Accent else NocheVerdePalette.OnBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = track.artist,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                color = NocheVerdePalette.MutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = { trackOptionsOpener(track) },
            modifier = Modifier.testTag("noche_verde_ranked_options_${track.id}")
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreHoriz,
                contentDescription = optionsLabel,
                tint = NocheVerdePalette.MutedMeta,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun NocheVerdeArtistsSection(
    artists: List<HomeArtistItem>,
    onArtistClick: (HomeArtistItem) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("noche_verde_artists"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NocheVerdeSectionHeader(
            title = stringResource(R.string.skin_nv_section_artists),
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = artists,
                key = { it.id.ifBlank { it.name.lowercase(Locale.ROOT) } }
            ) { artist ->
                NocheVerdeArtistAvatarCard(
                    artist = artist,
                    onClick = { onArtistClick(artist) }
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeArtistAvatarCard(
    artist: HomeArtistItem,
    onClick: () -> Unit
) {
    var hasImageError by remember(artist.id, artist.avatarUrl) { mutableStateOf(false) }
    val avatarRequest = rememberZuneImageRequest(
        data = artist.avatarUrl,
        width = 112.dp,
        height = 112.dp
    )
    val initial = remember(artist.name) {
        artist.name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString().orEmpty()
    }

    Column(
        modifier = Modifier
            .width(112.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag("noche_verde_artist_${artist.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(112.dp)
                .clip(CircleShape)
                .background(NocheVerdeArtistPlaceholder),
            contentAlignment = Alignment.Center
        ) {
            if (avatarRequest != null && !hasImageError) {
                AsyncImage(
                    model = avatarRequest,
                    contentDescription = artist.name,
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        if (state is AsyncImagePainter.State.Error) {
                            hasImageError = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (initial.isNotBlank()) {
                Text(
                    text = initial,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp,
                    color = NocheVerdePalette.OnBackground
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(40.dp)
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = artist.name,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = NocheVerdePalette.OnBackground,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.skin_nv_artist_label),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                color = NocheVerdePalette.MutedMeta,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun NocheVerdeSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.2).sp,
        color = NocheVerdePalette.OnBackground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun NocheVerdeHomeEmptyState(
    isLoading: Boolean,
    isOnline: Boolean,
    hasAudioPermission: Boolean,
    onOpenSearch: () -> Unit,
    onRequestAudioPermission: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 72.dp)
            .testTag("noche_verde_home_empty"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = NocheVerdePalette.Accent,
                strokeWidth = 3.dp,
                modifier = Modifier.size(34.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = NocheVerdePalette.MutedMeta,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = stringResource(R.string.skin_nv_empty_home_title),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = NocheVerdePalette.OnBackground,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.skin_nv_empty_home_subtitle),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = NocheVerdePalette.MutedMeta,
                textAlign = TextAlign.Center
            )
            if (isOnline) {
                Button(
                    onClick = onOpenSearch,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NocheVerdePalette.Accent,
                        contentColor = NocheVerdePalette.OnAccent
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.skin_nv_empty_home_search_cta),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }
            } else if (!hasAudioPermission) {
                Button(
                    onClick = onRequestAudioPermission,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NocheVerdePalette.Accent,
                        contentColor = NocheVerdePalette.OnAccent
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.skin_nv_empty_home_permission_cta),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}
