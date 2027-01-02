package com.example.ui.home

import com.example.ui.skins.LocalZuneSkin
import com.example.ui.skins.NocheVerdeHomeBody
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.ZuneAdaptiveBottomBar
import com.example.ui.skins.ZuneSkin

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateColorAsState
import com.example.domain.model.ArtistNameNormalizer
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.example.R
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodMoment
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import com.example.playback.LocalPlaybackPositionFlow
import com.example.ui.collection.CollectionCategory
import com.example.ui.collection.buildCollectionOverviewData
import com.example.ui.collection.collectionTabItems
import com.example.ui.collection.resolveDownloadedOfflinePlaylists
import com.example.ui.components.LocalTrackOptionsOpener
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.podcasts.podcastsHomeTabItems
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.LocalIsObscuredByPlayer
import com.example.ui.theme.LocalNavAnimatedVisibilityScope
import com.example.ui.theme.LocalNowPlayingSharedScopeTag
import com.example.ui.theme.LocalSharedTransitionScope
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode
import com.example.ui.theme.nowPlayingSharedArtworkKey
import com.example.ui.theme.rememberIsLifecycleResumed
import com.example.ui.theme.sharedArtworkBoundsTransform
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Pantalla Principal Zune (`HomeScreen`) con soporte completo para las 4 pestañas:
 * `Music`, `Momentos`, `Playlists` y `Local`, manteniendo intactos el carrusel Hero superior,
 * el header flotante y el mini-reproductor inferior.
 */
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    preferences: ZuneUserPreferences,
    onSelectTab: (HomeTab) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onPlayHeroSuggestion: (HeroSlide.Suggestion) -> Unit,
    onCoverWallTileClick: (CoverWallTileItem) -> Unit = {},
    onArtistClick: (HomeArtistItem) -> Unit,
    onMoodClick: (MoodMoment) -> Unit,
    onCreateHybridPlaylist: (name: String, description: String, tracks: List<Track>) -> Unit,
    onAddTrackToPlaylist: (HybridPlaylist, Track) -> Unit,
    onRemoveTrackFromPlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (HybridPlaylist) -> Unit,
    onPlayPlaylist: (HybridPlaylist) -> Unit,
    onEditPlaylist: (HybridPlaylist, String, String) -> Unit = { _, _, _ -> },
    onImportPlaylist: (rawUrl: String, onResult: (Boolean, String) -> Unit) -> Unit = { _, onResult ->
        onResult(false, "")
    },
    onSelectLocalFilter: (LocalLibraryFilter) -> Unit,
    onRefreshLocalLibrary: () -> Unit,
    onDownloadTrackOffline: (Track) -> Unit,
    onDeleteDownloadedTrack: (Track) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSkipPrevious: () -> Unit = {},
    onOpenNowPlaying: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit = {},
    onToggleFavorite: (String) -> Unit,
    onAudioPermissionResult: (Boolean) -> Unit,
    onClearStatusMessage: () -> Unit,
    onNotifyMessage: (String) -> Unit = {},
    onRetryRecentlyPlayed: () -> Unit = onRefreshLocalLibrary,
    onRetryMostPlayed: () -> Unit = {},
    onRetryMoodCategories: () -> Unit = {},
    onOpenGlobalCharts: () -> Unit = {},
    onOpenGlobalChartPlaylist: (MoodPlaylistItem) -> Unit = {},
    onRetryGlobalCharts: () -> Unit = {},
    onOpenCollectionCategory: (CollectionCategory) -> Unit = {},
    onOpenAlbum: (ArtistAlbumItem) -> Unit = {},
    onDeletePlaylistDownloads: (playlistTitle: String, trackIds: List<String>) -> Unit = { _, _ -> },
    podcastsState: com.example.ui.podcasts.PodcastsHomeUiState = com.example.ui.podcasts.PodcastsHomeUiState(),
    onEnsurePodcastsLoaded: (Boolean) -> Unit = {},
    onResumePodcastProgress: (com.example.domain.model.PodcastEpisodeProgress) -> Unit = {},
    onRemovePodcastProgress: (String) -> Unit = {},
    onOpenPodcastShow: (com.example.domain.model.PodcastShow) -> Unit = {},
    onToggleFollowPodcastShow: (com.example.domain.model.PodcastShow) -> Unit = {},
    onPlayPodcastEpisode: (com.example.domain.model.PodcastEpisode, List<com.example.domain.model.PodcastEpisode>) -> Unit = { _, _ -> },
    nvChartBundle: com.example.data.remote.metadata.MetadataChartBundle = com.example.data.remote.metadata.MetadataChartBundle(),
    onEnsureNvHomeDataLoaded: () -> Unit = {},
    isObscuredByPlayer: Boolean = false,
    modifier: Modifier = Modifier
) {
    var showCreatePlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var pendingTrackForPlaylist by remember { mutableStateOf<Track?>(null) }
    var selectedLocalPlaylistKey by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    val isNocheVerde = LocalZuneSkin.current == ZuneSkin.NOCHE_VERDE
    val activeTab = when {
        isNocheVerde && uiState.selectedTab == HomeTab.MOMENTOS -> HomeTab.MUSIC
        !uiState.isOnline && uiState.selectedTab == HomeTab.PODCASTS -> HomeTab.LOCAL
        else -> uiState.selectedTab
    }

    LaunchedEffect(isNocheVerde, uiState.isOnline, uiState.selectedTab) {
        when {
            isNocheVerde && uiState.selectedTab == HomeTab.MOMENTOS -> onSelectTab(HomeTab.MUSIC)
            !uiState.isOnline && uiState.selectedTab == HomeTab.PODCASTS -> onSelectTab(HomeTab.LOCAL)
            uiState.isOnline && uiState.selectedTab == HomeTab.PODCASTS -> onEnsurePodcastsLoaded(false)
        }
    }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = onAudioPermissionResult
    )

    val combinedPlaylistCandidates = remember(
        uiState.isOnline,
        uiState.allOfflineEntries,
        uiState.recentlyPlayed,
        uiState.mostPlayedTracks
    ) {
        if (uiState.isOnline) {
            (uiState.recentlyPlayed + uiState.mostPlayedTracks)
                .filter { it.isRemote }
                .distinctBy { it.id }
        } else {
            uiState.allOfflineEntries.map { it.track }.filter { it.isLocal }.distinctBy { it.id }
        }
    }
    val collectionOverview = remember(
        uiState.isOnline,
        uiState.hasYouTubeSession,
        uiState.isLoadingOnlineLibrary,
        uiState.onlinePlaylists,
        uiState.onlineLibrarySongs,
        uiState.onlineLikedSongs,
        uiState.onlineHistoryTracks,
        uiState.onlineSavedAlbums,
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
    val downloadedOfflinePlaylists = remember(
        uiState.downloadedEntries,
        uiState.downloadedPlaylistGroups,
        uiState.playlists,
        uiState.favoriteTracks
    ) {
        val localFavoriteIds = uiState.favoriteTracks.filter { it.isLocal }.map { it.id }.toSet()
        resolveDownloadedOfflinePlaylists(uiState = uiState, localFavoriteIds = localFavoriteIds)
    }
    val selectedLocalPlaylist = selectedLocalPlaylistKey?.let { key ->
        downloadedOfflinePlaylists.firstOrNull { (it.sourceBrowseId ?: it.id.toString()) == key }
    }
    val localEntriesQueue = remember(uiState.filteredOfflineEntries) {
        uiState.filteredOfflineEntries.map { it.track }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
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
        if (LocalZuneSkin.current == ZuneSkin.NOCHE_VERDE) {
            NocheVerdeHomeBody(
                uiState = uiState,
                activeTab = activeTab,
                preferences = preferences,
                collectionOverview = collectionOverview,
                downloadedOfflinePlaylists = downloadedOfflinePlaylists,
                localEntriesQueue = localEntriesQueue,
                podcastsState = podcastsState,
                bottomPadding = innerPadding,
                onSelectTab = onSelectTab,
                onPlayTrack = onPlayTrack,
                onEnqueueTrack = onEnqueueTrack,
                onToggleFavorite = onToggleFavorite,
                onRequestAddToPlaylist = { track -> pendingTrackForPlaylist = track },
                onDeleteDownloadedTrack = onDeleteDownloadedTrack,
                onOpenDownloadedPlaylist = { playlist ->
                    selectedLocalPlaylistKey = playlist.sourceBrowseId ?: playlist.id.toString()
                },
                onPlayDownloadedPlaylist = onPlayPlaylist,
                onSelectLocalFilter = onSelectLocalFilter,
                onRefreshLocalLibrary = onRefreshLocalLibrary,
                onRequestAudioPermission = { permissionLauncher.launch(audioPermission) },
                onArtistClick = onArtistClick,
                onOpenAlbum = onOpenAlbum,
                onMoodClick = onMoodClick,
                onRetryMoodCategories = onRetryMoodCategories,
                onOpenGlobalChartPlaylist = onOpenGlobalChartPlaylist,
                onOpenCollectionCategory = onOpenCollectionCategory,
                onOpenSearch = onOpenSearch,
                onOpenSettings = onOpenSettings,
                onEnsurePodcastsLoaded = onEnsurePodcastsLoaded,
                onResumePodcastProgress = onResumePodcastProgress,
                onRemovePodcastProgress = onRemovePodcastProgress,
                onOpenPodcastShow = onOpenPodcastShow,
                onToggleFollowPodcastShow = onToggleFollowPodcastShow,
                onPlayPodcastEpisode = onPlayPodcastEpisode,
                onOpenCreatePlaylist = { showCreatePlaylistSheet = true },
                onImportPlaylist = onImportPlaylist,
                onEditPlaylist = onEditPlaylist,
                onDeletePlaylist = onDeletePlaylist,
                onPlayPlaylist = onPlayPlaylist,
                nvChartBundle = nvChartBundle,
                onEnsureNvHomeDataLoaded = onEnsureNvHomeDataLoaded
            )
        } else {
            val homeListState = rememberLazyListState()
        val isHeroVisible by remember {
            derivedStateOf { homeListState.firstVisibleItemIndex == 0 }
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = homeListState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(
                    bottom = innerPadding.calculateBottomPadding() + 18.dp
                )
            ) {
                // 1 y 2. Carrusel Hero automático + Header flotante + Bloque "Tu música" (Slide 1 intacto) / Sugerencias inmersivas (Slides 2+) + Chips
                item(key = "hero_and_editorial", contentType = "home_hero") {
                    HomeHeroCarousel(
                        slides = uiState.heroSlides,
                        isViewportVisible = isHeroVisible && !isObscuredByPlayer,
                        onSearchClick = onOpenSearch,
                        onSettingsClick = onOpenSettings,
                        onPlaySuggestion = onPlayHeroSuggestion,
                        onCoverWallTileClick = onCoverWallTileClick,
                        coverWallHeaderOverlay = {
                            EditorialCoverWallHeader()
                        },
                        tabChipsOverlay = {
                            HomeTabChipsRow(
                                selectedTab = activeTab,
                                isOnline = uiState.isOnline,
                                onSelectTab = onSelectTab
                            )
                        }
                    )
                }

                item(key = "editorial_divider", contentType = "divider") {
                    HorizontalDivider(
                        modifier = Modifier.padding(top = 12.dp, bottom = 14.dp),
                        thickness = 0.75.dp,
                        color = ZuneTheme.colors.hairlineDivider.copy(alpha = 0.75f)
                    )
                }

                // Contenido dinámico según la pestaña activa
                when (activeTab) {
                    HomeTab.MUSIC -> {
                        if (uiState.isOnline) {
                            item(key = "global_hits_section", contentType = "global_hits_carousel") {
                                GlobalHitsSection(
                                    playlists = uiState.globalChartPlaylists,
                                    isLoading = uiState.isLoadingGlobalCharts && uiState.globalChartPlaylists.isEmpty(),
                                    errorMessage = uiState.globalChartsError,
                                    onHeaderClick = {
                                        onOpenGlobalCharts()
                                    },
                                    onPlaylistClick = onOpenGlobalChartPlaylist,
                                    onOpenSettings = onOpenSettings,
                                    onRetryLoad = onRetryGlobalCharts
                                )
                            }
                        } else {
                            item(key = "recently_played_section", contentType = "recent_carousel") {
                                val effectiveRecentTracks = remember(
                                    uiState.recentlyPlayed,
                                    uiState.allOfflineEntries
                                ) {
                                    uiState.recentlyPlayed
                                        .filter { it.isLocal && isIndividualRecentTrack(it) }
                                        .ifEmpty {
                                            uiState.allOfflineEntries
                                                .map { it.track }
                                                .filter { it.isLocal && isIndividualRecentTrack(it) }
                                                .take(15)
                                        }
                                }
                                RecentlyPlayedSection(
                                    tracks = effectiveRecentTracks,
                                    activeTrackId = uiState.playback.currentTrack?.id,
                                    isPlaying = uiState.playback.isPlaying,
                                    isLoading = uiState.isLoadingFeed && effectiveRecentTracks.isEmpty(),
                                    isLocalOnlyMode = true,
                                    hasAudioPermission = uiState.hasAudioPermission,
                                    onTrackClick = { track -> onPlayTrack(track, effectiveRecentTracks) },
                                    onEnqueueTrack = onEnqueueTrack,
                                    onPlayNextTrack = onPlayNextTrack,
                                    onAddToPlaylist = { track -> pendingTrackForPlaylist = track },
                                    onDownloadOffline = onDownloadTrackOffline,
                                    onToggleFavorite = onToggleFavorite,
                                    onRequestAudioPermission = { permissionLauncher.launch(audioPermission) },
                                    onRetryLoad = onRetryRecentlyPlayed
                                )
                            }
                        }

                        item(key = "most_played_spacer", contentType = "spacer") {
                            Spacer(modifier = Modifier.height(24.dp))
                        }

                        item(key = "most_played_section", contentType = "most_played_columns") {
                            val effectiveMostPlayed = remember(
                                uiState.isOnline,
                                uiState.mostPlayedTracks,
                                uiState.allOfflineEntries,
                                uiState.recentlyPlayed
                            ) {
                                if (uiState.isOnline) {
                                    uiState.mostPlayedTracks
                                        .filter { it.isRemote && isIndividualRecentTrack(it) }
                                        .ifEmpty {
                                            uiState.recentlyPlayed
                                                .filter { it.isRemote && isIndividualRecentTrack(it) }
                                                .take(18)
                                        }
                                } else {
                                    uiState.mostPlayedTracks
                                        .filter { it.isLocal && isIndividualRecentTrack(it) }
                                        .ifEmpty {
                                            uiState.allOfflineEntries
                                                .map { it.track }
                                                .filter { it.isLocal && isIndividualRecentTrack(it) }
                                                .take(18)
                                        }
                                }
                            }
                            MostPlayedRegionalSection(
                                tracks = effectiveMostPlayed,
                                activeTrackId = uiState.playback.currentTrack?.id,
                                isPlaying = uiState.playback.isPlaying,
                                isLoading = uiState.isLoadingMostPlayed && effectiveMostPlayed.isEmpty(),
                                isOfflineMode = !uiState.isOnline,
                                onTrackClick = { track -> onPlayTrack(track, effectiveMostPlayed) },
                                onEnqueueTrack = onEnqueueTrack,
                                onPlayNextTrack = onPlayNextTrack,
                                onAddToPlaylist = { track -> pendingTrackForPlaylist = track },
                                onDownloadOffline = onDownloadTrackOffline,
                                onToggleFavorite = onToggleFavorite,
                                onRetryLoad = onRetryMostPlayed
                            )
                        }

                        item(key = "section_spacer", contentType = "spacer") {
                            Spacer(modifier = Modifier.height(24.dp))
                        }

                        item(key = "artists_section", contentType = "artists_carousel") {
                            HomeArtistsSection(
                                artists = uiState.artists,
                                isOnline = uiState.isOnline,
                                hasYouTubeSession = uiState.hasYouTubeSession,
                                isLoading = uiState.isOnline && uiState.isLoadingOnlineLibrary,
                                onHeaderClick = { onOpenCollectionCategory(CollectionCategory.ARTISTS) },
                                onArtistClick = onArtistClick,
                                onOpenSettings = onOpenSettings
                            )
                        }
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
                            activeTrackId = uiState.playback.currentTrack?.id,
                            isPlaying = uiState.playback.isPlaying,
                            onMoodClick = onMoodClick,
                            onRetryCategories = onRetryMoodCategories,
                            onPlayTrack = onPlayTrack,
                            onArtistClick = onArtistClick
                        )
                    }

                    HomeTab.PODCASTS -> {
                        podcastsHomeTabItems(
                            state = podcastsState,
                            activeTrackId = uiState.playback.currentTrack?.id,
                            isPlaying = uiState.playback.isPlaying,
                            onResumeProgress = onResumePodcastProgress,
                            onRemoveProgress = onRemovePodcastProgress,
                            onOpenShow = onOpenPodcastShow,
                            onPlayEpisode = onPlayPodcastEpisode,
                            onRetrySuggestions = { onEnsurePodcastsLoaded(true) }
                        )
                    }

                    HomeTab.PLAYLISTS -> {
                        collectionTabItems(
                            overview = collectionOverview,
                            onOpenCategory = onOpenCollectionCategory,
                            onOpenSettings = onOpenSettings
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
                            activeTrackId = uiState.playback.currentTrack?.id,
                            isPlaying = uiState.playback.isPlaying,
                            onSelectFilter = onSelectLocalFilter,
                            onRefreshClick = onRefreshLocalLibrary,
                            onRequestPermission = { permissionLauncher.launch(audioPermission) },
                            onPlayTrack = onPlayTrack,
                            onEnqueueTrack = onEnqueueTrack,
                            onRequestAddToPlaylist = { track -> pendingTrackForPlaylist = track },
                            onToggleFavorite = onToggleFavorite,
                            onDeleteDownload = onDeleteDownloadedTrack,
                            downloadedPlaylists = downloadedOfflinePlaylists,
                            onOpenDownloadedPlaylist = { playlist ->
                                selectedLocalPlaylistKey = playlist.sourceBrowseId ?: playlist.id.toString()
                            },
                            onPlayDownloadedPlaylist = onPlayPlaylist
                        )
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

    selectedLocalPlaylist?.let { localPlaylist ->
        LocalOfflinePlaylistSheet(
            playlist = localPlaylist,
            activeTrackId = uiState.playback.currentTrack?.id,
            isPlaying = uiState.playback.isPlaying,
            onPlayTrack = onPlayTrack,
            onEnqueueTrack = onEnqueueTrack,
            onAddToPlaylist = { track -> pendingTrackForPlaylist = track },
            onToggleFavorite = onToggleFavorite,
            onDeleteDownload = onDeleteDownloadedTrack,
            onDeletePlaylistDownloads = onDeletePlaylistDownloads,
            onDismiss = { selectedLocalPlaylistKey = null }
        )
    }
}

@Composable
private fun EditorialCoverWallHeader() {
    val zuneColors = ZuneTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.home_title),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 31.sp,
            letterSpacing = (-0.8).sp,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = stringResource(R.string.home_subtitle),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            color = zuneColors.mutedMeta
        )
    }
}

@Composable
private fun HomeTabChipsRow(
    selectedTab: HomeTab,
    isOnline: Boolean,
    onSelectTab: (HomeTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HomePillChip(
            label = stringResource(R.string.home_tab_music),
            selected = selectedTab == HomeTab.MUSIC,
            onClick = { onSelectTab(HomeTab.MUSIC) },
            testTag = "home_tab_music"
        )
        HomePillChip(
            label = stringResource(R.string.home_tab_moments),
            selected = selectedTab == HomeTab.MOMENTOS,
            onClick = { onSelectTab(HomeTab.MOMENTOS) },
            testTag = "home_tab_momentos"
        )
        if (isOnline) {
            HomePillChip(
                label = stringResource(R.string.home_tab_podcasts),
                selected = selectedTab == HomeTab.PODCASTS,
                onClick = { onSelectTab(HomeTab.PODCASTS) },
                testTag = "home_tab_podcasts"
            )
        }
        HomePillChip(
            label = stringResource(R.string.home_tab_playlists),
            selected = selectedTab == HomeTab.PLAYLISTS,
            onClick = { onSelectTab(HomeTab.PLAYLISTS) },
            testTag = "home_tab_playlists"
        )
        HomePillChip(
            label = stringResource(R.string.home_tab_local),
            selected = selectedTab == HomeTab.LOCAL,
            onClick = { onSelectTab(HomeTab.LOCAL) },
            testTag = "home_tab_local"
        )
    }
}

@Composable
private fun HomePillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val animConfig = LocalAnimationConfig.current
    val isNocheVerde = LocalZuneSkin.current == ZuneSkin.NOCHE_VERDE
    val activeFill = if (isNocheVerde) NocheVerdePalette.Accent else ZuneTheme.colors.accentColor.deepColor
    val inactiveFill = if (isNocheVerde) NocheVerdePalette.Pill else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val containerColor by animateColorAsState(
        targetValue = if (selected) activeFill else inactiveFill,
        animationSpec = animConfig.scaledTween(180),
        label = "home_pill_chip_bg"
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) {
            if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White
        } else {
            if (isNocheVerde) NocheVerdePalette.OnBackground else MaterialTheme.colorScheme.onSurface
        },
        animationSpec = animConfig.scaledTween(180),
        label = "home_pill_chip_label"
    )
    Surface(
        modifier = Modifier
            .height(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = CircleShape,
        color = containerColor,
        border = if (selected) {
            null
        } else {
            BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        }
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 13.sp,
                color = labelColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

internal fun isIndividualRecentTrack(track: Track): Boolean {
    val titleClean = track.title.trim()
    if (titleClean.isEmpty()) return false
    val normalizedTitle = titleClean.lowercase()
        .replace("\"", "")
        .replace("'", "")
        .replace("á", "a")
        .replace("é", "e")
        .replace("í", "i")
        .replace("ó", "o")
        .replace("ú", "u")
    if (normalizedTitle == "tus me gusta" ||
        normalizedTitle == "liked songs" ||
        normalizedTitle == "liked music" ||
        normalizedTitle == "musica que me gusta" ||
        normalizedTitle == "your likes"
    ) {
        return false
    }
    val idUpper = track.id.trim().uppercase()
    val videoIdUpper = track.videoId?.trim()?.uppercase().orEmpty()
    val isPlaylistContainer = idUpper.startsWith("PLAYLIST:") ||
        idUpper.startsWith("VLLM") ||
        idUpper.startsWith("VLPL") ||
        idUpper.startsWith("OLAK") ||
        idUpper == "LM" ||
        videoIdUpper == "LM" ||
        videoIdUpper == "VLLM" ||
        (track.mediaUri.contains("/playlist?list=", ignoreCase = true) &&
            !track.mediaUri.contains("watch?v=", ignoreCase = true))
    return !isPlaylistContainer
}

@Composable
private fun GlobalHitsSection(
    playlists: List<MoodPlaylistItem>,
    isLoading: Boolean,
    errorMessage: String?,
    onHeaderClick: () -> Unit,
    onPlaylistClick: (MoodPlaylistItem) -> Unit,
    onOpenSettings: () -> Unit,
    onRetryLoad: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_global_hits_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onHeaderClick)
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(end = 6.dp)
                    .testTag("home_global_hits_header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_global_hits),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.4).sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = stringResource(R.string.home_global_hits),
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (playlists.isNotEmpty()) {
                val firstBrowseId = playlists.firstOrNull()?.browseId.orEmpty()
                val hasTrackItems =
                    firstBrowseId.startsWith(com.example.data.remote.catalog.CatalogIds.LEGACY_TRACK_ITEM_PREFIX) ||
                        firstBrowseId.startsWith(com.example.data.remote.catalog.CatalogIds.TRACK_ITEM_PREFIX)
                Text(
                    text = stringResource(
                        if (hasTrackItems) R.string.home_tracks_count else R.string.home_playlists_count,
                        playlists.size
                    ),
                    fontFamily = ZuneMonoFontFamily,
                    fontSize = 12.5.sp,
                    color = ZuneTheme.colors.mutedMeta,
                    modifier = Modifier.testTag("home_global_hits_count_label")
                )
            }
        }

        when {
            isLoading -> {
                RecentlyPlayedSkeletonCarousel()
            }

            playlists.isEmpty() -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = errorMessage?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.home_global_hits_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ZuneTheme.colors.mutedMeta
                        )
                        Button(
                            onClick = onRetryLoad,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ZuneTheme.colors.accentDeep,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("home_global_hits_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.content_desc_reload),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            else -> {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_global_hits_carousel"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(
                        items = playlists,
                        key = { index, playlist -> "global_hit_${index}_${playlist.browseId}" },
                        contentType = { _, _ -> "global_hit_playlist_card" }
                    ) { index, playlist ->
                        GlobalHitPlaylistCard(
                            playlist = playlist,
                            fallbackStyleIndex = index,
                            onClick = { onPlaylistClick(playlist) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalHitPlaylistCard(
    playlist: MoodPlaylistItem,
    fallbackStyleIndex: Int,
    onClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val artworkRequest = rememberZuneImageRequest(data = playlist.artworkUri, width = 156.dp)
    val cardShape = RoundedCornerShape(36.dp)
    val borderStrokeColor = MaterialTheme.colorScheme.outlineVariant.copy(
        alpha = if (zuneColors.isDark) 0.45f else 0.7f
    )
    val subtitleText = playlist.subtitle.ifBlank { playlist.sectionTitle }

    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .testTag("global_hit_playlist_card_${playlist.browseId}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(156.dp)
                .clip(cardShape)
                .border(
                    width = 0.75.dp,
                    color = borderStrokeColor,
                    shape = cardShape
                )
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleIndex,
                modifier = Modifier.fillMaxSize()
            )
            if (artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = playlist.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = playlist.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                letterSpacing = (-0.2).sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitleText.isNotBlank()) {
                Text(
                    text = subtitleText,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    color = zuneColors.mutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RecentlyPlayedSection(
    tracks: List<Track>,
    activeTrackId: String?,
    isPlaying: Boolean,
    isLoading: Boolean,
    isLocalOnlyMode: Boolean,
    hasAudioPermission: Boolean,
    onTrackClick: (Track) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRetryLoad: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_recently_played_section"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_recently_played),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.4).sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (tracks.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.home_tracks_count, tracks.size),
                    fontFamily = ZuneMonoFontFamily,
                    fontSize = 12.5.sp,
                    color = ZuneTheme.colors.mutedMeta,
                    modifier = Modifier.testTag("home_recent_count_label")
                )
            }
        }

        when {
            isLoading -> {
                RecentlyPlayedSkeletonCarousel()
            }
            tracks.isEmpty() -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(
                                if (isLocalOnlyMode) R.string.home_local_recent_empty else R.string.artists_search_empty
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ZuneTheme.colors.mutedMeta
                        )
                        Button(
                            onClick = {
                                if (isLocalOnlyMode && !hasAudioPermission) {
                                    onRequestAudioPermission()
                                } else {
                                    onRetryLoad()
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ZuneTheme.colors.accentDeep,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("home_recent_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isLocalOnlyMode && !hasAudioPermission) {
                                    stringResource(R.string.home_local_permission_cta)
                                } else {
                                    stringResource(R.string.content_desc_reload)
                                },
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
            else -> {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_recently_played_carousel"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(
                        items = tracks,
                        key = { index, track -> "recent_card_${index}_${track.id}" },
                        contentType = { _, _ -> "recent_track_card" }
                    ) { index, track ->
                        val isCurrent = track.id == activeTrackId
                        RecentTrackCarouselCard(
                            track = track,
                            fallbackStyleIndex = index,
                            isActive = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            onClick = { onTrackClick(track) },
                            onEnqueue = { onEnqueueTrack(track) },
                            onPlayNext = { onPlayNextTrack(track) },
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

@Composable
private fun RecentTrackCarouselCard(
    track: Track,
    fallbackStyleIndex: Int,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onEnqueue: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadOffline: (() -> Unit)?,
    onToggleFavorite: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val haptic = LocalHapticFeedback.current
    val openTrackOptions = LocalTrackOptionsOpener.current
    val artworkRequest = rememberZuneImageRequest(data = track.artworkUri, width = 156.dp)

    val cardShape = RoundedCornerShape(36.dp)
    val titleColor = if (isActive) {
        if (zuneColors.isDark) Color(0xFFFF79B8) else Color(0xFFB8006D)
    } else {
        MaterialTheme.colorScheme.onBackground
    }
    val borderStrokeColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (zuneColors.isDark) 0.45f else 0.7f)
    }

    @OptIn(ExperimentalFoundationApi::class)
    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(24.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    openTrackOptions(track)
                }
            )
            .testTag("recent_track_card_${track.id}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(156.dp)
                .clip(cardShape)
                .border(
                    width = if (isActive) 2.dp else 0.75.dp,
                    color = borderStrokeColor,
                    shape = cardShape
                )
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleIndex,
                modifier = Modifier.fillMaxSize()
            )
            if (artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (isActive) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.68f)
                ) {
                    Box(modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
                        AnimatedZuneEqualizer(isPlaying = isPlaying)
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                letterSpacing = (-0.2).sp,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                color = zuneColors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecentlyPlayedSkeletonCarousel() {
    val animConfig = LocalAnimationConfig.current
    val isLifecycleResumed = rememberIsLifecycleResumed()
    val isObscuredByPlayer = LocalIsObscuredByPlayer.current
    val isPulseActive = animConfig.enabled && isLifecycleResumed && !isObscuredByPlayer
    val shimmerAlpha = if (isPulseActive) {
        val transition = rememberInfiniteTransition(label = "recent_skeleton_pulse")
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.62f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = animConfig.scaledDuration(850).coerceAtLeast(120)),
                repeatMode = RepeatMode.Reverse
            ),
            label = "recent_skeleton_alpha"
        ).value
    } else {
        0.4f
    }
    val placeholderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = shimmerAlpha)

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_recently_played_loading"),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        userScrollEnabled = false
    ) {
        items(
            count = 3,
            key = { index -> "recent_skeleton_$index" },
            contentType = { "recent_skeleton_card" }
        ) {
            Column(
                modifier = Modifier.width(156.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(156.dp)
                        .clip(RoundedCornerShape(36.dp))
                        .background(placeholderColor)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.78f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(placeholderColor)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(11.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(placeholderColor)
                )
            }
        }
    }
}

private val MOST_PLAYED_ROW_MIN_HEIGHT = 64.dp
private val HOME_COLUMN_WIDTH = 304.dp
private val HOME_COLUMN_SPACING = 16.dp
private val HOME_SECTION_HORIZONTAL_PADDING = 20.dp

/**
 * Contenedor horizontal de columnas con ajuste magnético estricto (1 columna por gesto)
 * alineado al borde inicial (`SnapPosition.Start`) y asomo limpio de la siguiente columna.
 */
@Composable
private fun <T> SnappingColumnTrackPager(
    columns: List<List<T>>,
    columnKey: (Int, List<T>) -> Any,
    modifier: Modifier = Modifier,
    columnContent: @Composable (columnIndex: Int, columnItems: List<T>) -> Unit
) {
    if (columns.isEmpty()) return

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { columns.size }
    )

    LaunchedEffect(columns.size) {
        if (columns.isNotEmpty() && pagerState.currentPage >= columns.size) {
            pagerState.scrollToPage(columns.lastIndex)
        }
    }

    val snapFlingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        snapPositionalThreshold = 0.30f
    )

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val columnWidth = (maxWidth - 72.dp).coerceIn(256.dp, HOME_COLUMN_WIDTH)
        val endPadding = if (columns.size > 1) {
            (maxWidth - HOME_SECTION_HORIZONTAL_PADDING - columnWidth)
                .coerceAtLeast(HOME_SECTION_HORIZONTAL_PADDING)
        } else {
            HOME_SECTION_HORIZONTAL_PADDING
        }

        HorizontalPager(
            state = pagerState,
            pageSize = PageSize.Fill,
            contentPadding = PaddingValues(
                start = HOME_SECTION_HORIZONTAL_PADDING,
                end = endPadding
            ),
            pageSpacing = HOME_COLUMN_SPACING,
            beyondViewportPageCount = 2,
            verticalAlignment = Alignment.Top,
            snapPosition = SnapPosition.Start,
            flingBehavior = snapFlingBehavior,
            key = { colIndex ->
                val column = columns.getOrNull(colIndex)
                if (column != null) columnKey(colIndex, column) else "stale_col_$colIndex"
            },
            modifier = Modifier.fillMaxWidth()
        ) { colIndex ->
            val column = columns.getOrNull(colIndex) ?: return@HorizontalPager
            columnContent(colIndex, column)
        }
    }
}

@Composable
private fun MostPlayedRegionalSection(
    tracks: List<Track>,
    activeTrackId: String?,
    isPlaying: Boolean,
    isLoading: Boolean,
    isOfflineMode: Boolean,
    onTrackClick: (Track) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRetryLoad: () -> Unit
) {
    val columns = remember(tracks) { tracks.chunked(3) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_most_played_section"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_most_played),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.4).sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (tracks.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.home_tracks_count, tracks.size),
                    fontFamily = ZuneMonoFontFamily,
                    fontSize = 12.5.sp,
                    color = ZuneTheme.colors.mutedMeta,
                    modifier = Modifier.testTag("home_most_played_count_label")
                )
            }
        }

        when {
            isLoading -> {
                MostPlayedSkeletonColumns()
            }
            tracks.isEmpty() -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(
                                if (isOfflineMode) R.string.home_local_recent_empty else R.string.home_most_played_empty
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ZuneTheme.colors.mutedMeta
                        )
                        Button(
                            onClick = onRetryLoad,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ZuneTheme.colors.accentDeep,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("home_most_played_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.content_desc_reload),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
            else -> {
                SnappingColumnTrackPager(
                    columns = columns,
                    columnKey = { colIndex, colTracks ->
                        "most_played_col_${colIndex}_${colTracks.joinToString("_") { it.id }}"
                    },
                    modifier = Modifier.testTag("home_most_played_grid")
                ) { colIndex, columnTracks ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_most_played_column_$colIndex"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        columnTracks.forEachIndexed { rowIndex, track ->
                            val rank = colIndex * 3 + rowIndex + 1
                            val isCurrent = track.id == activeTrackId
                            MostPlayedRankedTrackRow(
                                rank = rank,
                                track = track,
                                fallbackStyleIndex = rank - 1,
                                isActive = isCurrent,
                                isPlaying = isCurrent && isPlaying,
                                onClick = { onTrackClick(track) },
                                onEnqueue = { onEnqueueTrack(track) },
                                onPlayNext = { onPlayNextTrack(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onDownloadOffline = if (track.isRemote) {
                                    { onDownloadOffline(track) }
                                } else null,
                                onToggleFavorite = { onToggleFavorite(track.id) }
                            )
                        }

                        val missingSlots = (3 - columnTracks.size).coerceAtLeast(0)
                        repeat(missingSlots) {
                            Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(MOST_PLAYED_ROW_MIN_HEIGHT)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MostPlayedRankedTrackRow(
    rank: Int,
    track: Track,
    fallbackStyleIndex: Int,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onEnqueue: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadOffline: (() -> Unit)?,
    onToggleFavorite: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val haptic = LocalHapticFeedback.current
    val openTrackOptions = LocalTrackOptionsOpener.current
    val artworkRequest = rememberZuneImageRequest(data = track.artworkUri, width = 52.dp)

    val rowBackground = if (isActive) zuneColors.softPink else Color.Transparent
    val titleColor = if (isActive) {
        if (zuneColors.isDark) Color(0xFFFF79B8) else Color(0xFFB8006D)
    } else {
        MaterialTheme.colorScheme.onBackground
    }
    val optionsCircleFill = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFFECEEF2)
    }

    @OptIn(ExperimentalFoundationApi::class)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MOST_PLAYED_ROW_MIN_HEIGHT)
            .clip(RoundedCornerShape(16.dp))
            .background(rowBackground)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    openTrackOptions(track)
                }
            )
            .padding(start = 2.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
            .testTag("most_played_track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = rank.toString(),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 19.sp,
            color = if (isActive) titleColor else MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(30.dp)
        )

        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleIndex,
                modifier = Modifier.fillMaxSize()
            )
            if (artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.5.sp,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.5.sp,
                color = zuneColors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isActive) {
            AnimatedZuneEqualizer(isPlaying = isPlaying)
        }

        IconButton(
            onClick = { openTrackOptions(track) },
            modifier = Modifier
                .size(48.dp)
                .testTag("most_played_menu_${track.id}")
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(optionsCircleFill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.content_desc_more_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun MostPlayedSkeletonColumns() {
    val animConfig = LocalAnimationConfig.current
    val isLifecycleResumed = rememberIsLifecycleResumed()
    val isObscuredByPlayer = LocalIsObscuredByPlayer.current
    val isPulseActive = animConfig.enabled && isLifecycleResumed && !isObscuredByPlayer
    val shimmerAlpha = if (isPulseActive) {
        val transition = rememberInfiniteTransition(label = "most_played_skeleton_pulse")
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.62f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = animConfig.scaledDuration(850).coerceAtLeast(120)),
                repeatMode = RepeatMode.Reverse
            ),
            label = "most_played_skeleton_alpha"
        ).value
    } else {
        0.4f
    }
    val placeholderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = shimmerAlpha)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .testTag("home_most_played_loading"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        repeat(3) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = MOST_PLAYED_ROW_MIN_HEIGHT)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(placeholderColor)
                )
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(placeholderColor)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.65f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(placeholderColor)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.45f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(placeholderColor)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(placeholderColor)
                )
            }
        }
    }
}

@Composable
private fun HomeArtistsSection(
    artists: List<HomeArtistItem>,
    isOnline: Boolean,
    hasYouTubeSession: Boolean,
    isLoading: Boolean,
    onHeaderClick: () -> Unit,
    onArtistClick: (HomeArtistItem) -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_artists_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onHeaderClick)
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 4.dp)
                .testTag("home_artists_header_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.home_artists_section),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                letterSpacing = (-0.4).sp,
                color = MaterialTheme.colorScheme.onBackground
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp)
            )
        }

        when {
            isLoading && artists.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = ZuneTheme.colors.accentMagenta
                    )
                }
            }

            artists.isEmpty() -> {
                val emptyText = if (isOnline) {
                    stringResource(R.string.home_artists_online_empty)
                } else {
                    stringResource(R.string.home_artists_offline_empty)
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .testTag("home_artists_empty_card"),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = emptyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ZuneTheme.colors.mutedMeta,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                    )
                }
            }

            else -> {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    itemsIndexed(
                        items = artists,
                        key = { _, artist -> artist.id },
                        contentType = { _, _ -> "home_artist_card" }
                    ) { _, artist ->
                        val isDarkTheme = ZuneTheme.colors.isDark
                        val initials = remember(artist.name) {
                            ArtistNameNormalizer.initials(artist.name)
                        }
                        val fallbackBrush = remember(artist.accentHex, isDarkTheme) {
                            val accent = Color(artist.accentHex)
                            if (isDarkTheme) {
                                Brush.linearGradient(
                                    listOf(
                                        Color(0xFF1D1423),
                                        accent.copy(alpha = 0.78f),
                                        Color(0xFF120B16)
                                    )
                                )
                            } else {
                                Brush.linearGradient(
                                    listOf(
                                        accent.copy(alpha = 0.22f),
                                        accent.copy(alpha = 0.42f),
                                        Color(0xFFEAE6F2)
                                    )
                                )
                            }
                        }
                        val initialsColor = if (isDarkTheme) {
                            Color.White.copy(alpha = 0.92f)
                        } else {
                            Color(0xFF1C1624).copy(alpha = 0.90f)
                        }

                        Column(
                            modifier = Modifier
                                .width(104.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onArtistClick(artist) }
                                .padding(vertical = 2.dp)
                                .testTag("home_artist_item_${artist.id}"),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(96.dp)
                                    .clip(CircleShape)
                                    .background(fallbackBrush),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = initials,
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 26.sp,
                                    color = initialsColor
                                )
                                val avatarRequest = rememberZuneImageRequest(
                                    data = artist.avatarUrl,
                                    width = 96.dp
                                )
                                if (avatarRequest != null) {
                                    AsyncImage(
                                        model = avatarRequest,
                                        contentDescription = artist.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = artist.name,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = artist.genre,
                                fontFamily = ZuneBodyFontFamily,
                                fontSize = 12.sp,
                                color = ZuneTheme.colors.mutedMeta,
                                textAlign = TextAlign.Center,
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun FloatingZuneMiniPlayer(
    track: Track,
    playback: PlaybackUiState,
    swipeUpEnabled: Boolean,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val zuneColors = ZuneTheme.colors
    val surfaceColor = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFFF7F5F8)
    }

    val latestOnOpenNowPlaying by rememberUpdatedState(onOpenNowPlaying)
    val latestSwipeUpEnabled by rememberUpdatedState(swipeUpEnabled)
    val latestAnimConfig by rememberUpdatedState(LocalAnimationConfig.current)

    // Interacción estrictamente vertical hacia arriba (cero gesto horizontal, dy > 0 acotado a 0f):
    // observa en PointerEventPass.Initial para responder al primer arrastre sobre cualquier zona
    // del mini-reproductor sin interferir con toques cortos ni botones hijos.
    var miniDragOffsetY by remember { mutableFloatStateOf(0f) }
    var settleJobY by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(swipeUpEnabled) {
        if (!swipeUpEnabled && miniDragOffsetY != 0f) {
            settleJobY?.cancel()
            miniDragOffsetY = 0f
        }
    }

    val animateBackY: () -> Unit = remember {
        {
            val start = miniDragOffsetY
            if (start != 0f) {
                settleJobY?.cancel()
                settleJobY = coroutineScope.launch {
                    val cfg = latestAnimConfig
                    if (!cfg.enabled) {
                        miniDragOffsetY = 0f
                    } else {
                        animate(
                            initialValue = start,
                            targetValue = 0f,
                            animationSpec = cfg.scaledSpring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        ) { value, _ ->
                            miniDragOffsetY = value
                        }
                    }
                }
            }
        }
    }

    val openPlayerLabel = stringResource(R.string.content_desc_open_now_playing)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .pointerInput(Unit) {
                    val thresholdPx = 12.dp.toPx()
                    val quickFlickThresholdPx = 8.dp.toPx()
                    val liftStartPx = 6.dp.toPx()
                    val maxSubtleLiftPx = 10.dp.toPx()

                    awaitPointerEventScope {
                        var activePointerId: PointerId? = null
                        var downPos = Offset.Zero
                        var downTime = 0L
                        var hasTriggered = false

                        while (true) {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)

                            val newDown = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() }
                            if (newDown != null) {
                                if (!latestSwipeUpEnabled) {
                                    activePointerId = null
                                    hasTriggered = false
                                    continue
                                }
                                val prevChange = activePointerId?.let { prevId ->
                                    event.changes.firstOrNull { it.id == prevId }
                                }
                                val prevStillPressed = prevChange?.pressed == true
                                if (!prevStillPressed || !hasTriggered) {
                                    settleJobY?.cancel()
                                    activePointerId = newDown.id
                                    downPos = newDown.position
                                    downTime = newDown.uptimeMillis
                                    hasTriggered = false
                                    continue
                                }
                            }

                            val trackedId = activePointerId ?: continue
                            val change = event.changes.firstOrNull { it.id == trackedId }
                            if (change == null) {
                                if (!hasTriggered) {
                                    animateBackY()
                                }
                                activePointerId = null
                                hasTriggered = false
                                continue
                            }

                            if (hasTriggered) {
                                // Consumimos el resto del gesto (move/up) para cancelar cualquier
                                // clic tardío o conflictivo en los botones hijos o la tarjeta.
                                change.consume()
                                if (!change.pressed) {
                                    activePointerId = null
                                    hasTriggered = false
                                }
                                continue
                            }

                            val dx = change.position.x - downPos.x
                            val dy = change.position.y - downPos.y
                            val absDx = abs(dx)
                            val absDy = abs(dy)
                            val dt = change.uptimeMillis - downTime
                            val isPredominantlyUp = dy < 0f && absDy >= absDx * 0.85f
                            val isUpTrigger = isPredominantlyUp && dy <= -thresholdPx
                            val isQuickReleaseFlick = (!change.pressed || change.changedToUpIgnoreConsumed()) &&
                                isPredominantlyUp &&
                                dy <= -quickFlickThresholdPx &&
                                dt <= 280L

                            if (isUpTrigger || isQuickReleaseFlick) {
                                hasTriggered = true
                                change.consume()
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                latestOnOpenNowPlaying()
                                animateBackY()
                                if (!change.pressed) {
                                    activePointerId = null
                                    hasTriggered = false
                                }
                                continue
                            }

                            if (isPredominantlyUp && dy <= -liftStartPx) {
                                // Elevación sutil estrictamente <= 0f; cero reacción lateral o hacia abajo.
                                miniDragOffsetY = ((dy + liftStartPx) * 0.25f)
                                    .coerceIn(-maxSubtleLiftPx, 0f)
                            } else {
                                miniDragOffsetY = 0f
                            }

                            if (!change.pressed) {
                                animateBackY()
                                activePointerId = null
                                hasTriggered = false
                            }
                        }
                    }
                }
                .graphicsLayer {
                    translationY = if (swipeUpEnabled) miniDragOffsetY else 0f
                }
                .clip(RoundedCornerShape(18.dp))
                .testTag("home_floating_mini_player"),
            shape = RoundedCornerShape(18.dp),
            color = surfaceColor,
            shadowElevation = 6.dp,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Zona táctil directa de la pista separada de los botones de transporte
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 18.dp,
                                    bottomStart = 14.dp,
                                    topEnd = 12.dp,
                                    bottomEnd = 12.dp
                                )
                            )
                            .clickable(
                                onClickLabel = openPlayerLabel,
                                onClick = onOpenNowPlaying
                            )
                            .padding(start = 12.dp, end = 6.dp, top = 9.dp, bottom = 9.dp)
                            .testTag("mini_player_track_area"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val animConfig = LocalAnimationConfig.current
                        val sharedTransitionScope = LocalSharedTransitionScope.current
                        val navAnimatedVisibilityScope = LocalNavAnimatedVisibilityScope.current
                        val isObscuredByPlayer = LocalIsObscuredByPlayer.current
                        val sharedScopeTag = LocalNowPlayingSharedScopeTag.current
                        val sharedArtworkKey = remember(track.id, sharedScopeTag) {
                            nowPlayingSharedArtworkKey(track.id, sharedScopeTag)
                        }
                        val sharedBoundsTransform = remember(animConfig.enabled, animConfig.speedMultiplier) {
                            sharedArtworkBoundsTransform(animConfig)
                        }
                        val artworkRequest = rememberZuneImageRequest(
                            data = track.artworkUri,
                            width = 44.dp,
                            height = 44.dp,
                            crossfadeMs = 0,
                            reuseMemoryCachePlaceholder = true
                        )
                        var hasArtworkLoadError by remember(track.id, track.artworkUri) {
                            mutableStateOf(false)
                        }
                        val miniArtworkShape = RoundedCornerShape(11.dp)
                        val neutralArtworkBg = MaterialTheme.colorScheme.surfaceContainerHighest
                        val canShareArtwork = animConfig.enabled &&
                            sharedTransitionScope != null &&
                            navAnimatedVisibilityScope != null &&
                            navAnimatedVisibilityScope.transition.targetState == EnterExitState.Visible

                        // Espacio contenedor con fondo neutro sólido del mini-reproductor para que jamás
                        // queden expuestas las curvas placeholder mientras el sharedElement viaja en overlay.
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .aspectRatio(1f)
                                .clip(miniArtworkShape)
                                .background(surfaceColor)
                        ) {
                            if (canShareArtwork) {
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = !isObscuredByPlayer,
                                    enter = fadeIn(
                                        animationSpec = animConfig.scaledTween(140, FastOutSlowInEasing)
                                    ),
                                    exit = fadeOut(
                                        animationSpec = animConfig.scaledTween(120, FastOutSlowInEasing)
                                    ),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    with(sharedTransitionScope) {
                                        Box(
                                            modifier = Modifier
                                                .sharedElement(
                                                    sharedContentState = rememberSharedContentState(key = sharedArtworkKey),
                                                    animatedVisibilityScope = this@AnimatedVisibility,
                                                    boundsTransform = sharedBoundsTransform,
                                                    clipInOverlayDuringTransition = OverlayClip(miniArtworkShape)
                                                )
                                                .fillMaxSize()
                                                .aspectRatio(1f)
                                                .clip(miniArtworkShape)
                                                .background(neutralArtworkBg)
                                        ) {
                                            if (artworkRequest != null && !hasArtworkLoadError) {
                                                AsyncImage(
                                                    model = artworkRequest,
                                                    contentDescription = track.title,
                                                    contentScale = ContentScale.Crop,
                                                    onState = { state ->
                                                        if (state is AsyncImagePainter.State.Error) {
                                                            hasArtworkLoadError = true
                                                        }
                                                    },
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                EditorialArtworkCanvas(
                                                    styleIndex = 0,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .aspectRatio(1f)
                                        .clip(miniArtworkShape)
                                        .background(neutralArtworkBg)
                                ) {
                                    if (artworkRequest != null && !hasArtworkLoadError) {
                                        AsyncImage(
                                            model = artworkRequest,
                                            contentDescription = track.title,
                                            contentScale = ContentScale.Crop,
                                            onState = { state ->
                                                if (state is AsyncImagePainter.State.Error) {
                                                    hasArtworkLoadError = true
                                                }
                                            },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        EditorialArtworkCanvas(
                                            styleIndex = 0,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = track.title,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                fontFamily = ZuneBodyFontFamily,
                                fontSize = 12.5.sp,
                                color = zuneColors.mutedMeta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onTogglePlayPause)
                            .testTag("mini_player_play_pause"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFB8006D)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (playback.playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(
                                    if (playback.playWhenReady) R.string.content_desc_pause else R.string.content_desc_play
                                ),
                                tint = Color.White,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier.testTag("mini_player_next")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.content_desc_next),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Barra de progreso aislada: únicamente este componente observa los ticks de 250 ms
                MiniPlayerProgressBar(
                    durationMs = playback.durationMs.coerceAtLeast(track.durationMs),
                    accentBrush = zuneColors.accentHorizontalGradient
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressBar(
    durationMs: Long,
    accentBrush: Brush
) {
    // Aislamiento total en fase Draw: leer positionState.value dentro de drawBehind evita
    // recomposiciones y relayouts en cada tick de 250 ms.
    val positionState = LocalPlaybackPositionFlow.current.collectAsStateWithLifecycle()
    val trackBgColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .drawBehind {
                drawRect(color = trackBgColor, size = size)
                val progressFraction = if (durationMs > 0L) {
                    (positionState.value.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val displayedFraction = if (progressFraction > 0f) progressFraction else 0.04f
                drawRect(
                    brush = accentBrush,
                    size = Size(width = size.width * displayedFraction, height = size.height)
                )
            }
    )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun HomeMomentsPreview() {
    val sampleTrack = Track(
        "t1", "Pulso Solar", "Clubz", "Destellos", 222_000L,
        TrackSource.YOUTUBE_MUSIC, "", audioFormat = AudioFormat.OPUS
    )
    ZuneTheme {
        HomeScreen(
            uiState = HomeUiState(
                selectedTab = HomeTab.MOMENTOS,
                recentlyPlayed = listOf(sampleTrack),
                isLoadingFeed = false,
                playback = PlaybackUiState(
                    currentTrack = sampleTrack,
                    isPlaying = true,
                    positionMs = 84_000L,
                    durationMs = 222_000L
                )
            ),
            preferences = ZuneUserPreferences(),
            onSelectTab = {},
            onPlayTrack = { _, _ -> },
            onPlayHeroSuggestion = {},
            onArtistClick = {},
            onMoodClick = {},
            onCreateHybridPlaylist = { _, _, _ -> },
            onAddTrackToPlaylist = { _, _ -> },
            onRemoveTrackFromPlaylist = { _, _ -> },
            onDeletePlaylist = {},
            onPlayPlaylist = {},
            onSelectLocalFilter = {},
            onRefreshLocalLibrary = {},
            onDownloadTrackOffline = {},
            onDeleteDownloadedTrack = {},
            onTogglePlayPause = {},
            onSkipNext = {},
            onOpenNowPlaying = {},
            onOpenSearch = {},
            onOpenSettings = {},
            onEnqueueTrack = {},
            onToggleFavorite = {},
            onAudioPermissionResult = {},
            onClearStatusMessage = {}
        )
    }
}
