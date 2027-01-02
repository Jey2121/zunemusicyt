package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.HybridPlaylist
import com.example.playback.LocalPlaybackPositionFlow
import com.example.playback.LocalSpectrumFlow
import com.example.ui.collection.CollectionCategory
import com.example.ui.collection.CollectionDetailScreen
import com.example.ui.components.LocalTrackOptionsOpener
import com.example.ui.components.ZuneTrackOptionsSheet
import com.example.ui.home.AddToPlaylistPickerSheet
import com.example.ui.home.CreateHybridPlaylistSheet
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeTab
import com.example.ui.home.PlaybackUiState
import com.example.ui.home.ZuneViewModel
import com.example.ui.moods.MoodCategoryDetailScreen
import com.example.ui.moods.MoodPlaylistDetailScreen
import com.example.ui.nowplaying.AudioOutputSheet
import com.example.ui.nowplaying.NowPlayingScreen
import com.example.ui.search.ArtistDetailScreen
import com.example.ui.search.SearchScreen
import com.example.ui.settings.SettingsCallbacks
import com.example.ui.settings.SettingsScreen
import com.example.ui.share.ZuneShareSheet
import com.example.ui.skins.LocalZuneSkin
import com.example.ui.skins.LocalZuneSkinChrome
import com.example.ui.skins.NocheVerdeNavTab
import com.example.ui.skins.NocheVerdeNowPlayingScreen
import com.example.ui.skins.NocheVerdePlayerMenuState
import com.example.ui.skins.NocheVerdeSearchExtras
import com.example.ui.skins.ZuneSkin
import com.example.ui.skins.ZuneSkinChromeController
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.LocalIsObscuredByPlayer
import com.example.ui.theme.LocalNavAnimatedVisibilityScope
import com.example.ui.theme.LocalNowPlayingAnimatedVisibilityScope
import com.example.ui.theme.LocalNowPlayingSharedScopeTag
import com.example.ui.theme.LocalSharedTransitionScope
import com.example.ui.theme.ZuneAnimationConfig
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Serializable
private data object HomeRoute

@Serializable
private data object SearchRoute

@Serializable
private data object ArtistDetailRoute

@Serializable
private data object SettingsRoute

@Serializable
private data object MoodDetailRoute

@Serializable
private data object MoodPlaylistDetailRoute

@Serializable
private data class CollectionDetailRoute(val category: CollectionCategory)

@Serializable
private data object PodcastShowDetailRoute

/**
 * Actividad principal de Zune Music (`@AndroidEntryPoint`):
 * - Activa diseño edge-to-edge y tema reactivo (Claro, Pizarra, AMOLED + 4 acentos).
 * - Aísla la observación de preferencias de tema/animación y los flujos de alta frecuencia
 *   (`LocalPlaybackPositionFlow`, `LocalSpectrumFlow`) para evitar recomposiciones globales.
 * - Solicita permisos en tiempo de ejecución (`READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` y `POST_NOTIFICATIONS`).
 * - Arranca directamente en `HomeScreen` y orquesta la navegación hacia `NowPlayingScreen`,
 *   `SearchScreen`, `SettingsScreen` (con gestión de cuenta YTMusic) y detalle de Momentos.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val zuneViewModel: ZuneViewModel by viewModels()
    private val podcastsViewModel: com.example.ui.podcasts.PodcastsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        val splashStartElapsedMs = SystemClock.elapsedRealtime()
        splashScreen.setKeepOnScreenCondition {
            !zuneViewModel.isAppReady.value &&
                (SystemClock.elapsedRealtime() - splashStartElapsedMs) < 350L
        }
        enableEdgeToEdge()
        setContent {
            ZuneAppRoot(
                zuneViewModel = zuneViewModel,
                podcastsViewModel = podcastsViewModel
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ZuneAppRoot(
    zuneViewModel: ZuneViewModel,
    podcastsViewModel: com.example.ui.podcasts.PodcastsViewModel
) {
    val isAppReady by zuneViewModel.isAppReady.collectAsStateWithLifecycle()

    // No renderizamos ZuneTheme con tema Claro fijo ni HomeScreen vacío mientras DataStore y
    // la caché local inicial terminan de hidratarse (SplashScreen mantiene la ventana cubierta).
    if (!isAppReady) {
        val systemDark = isSystemInDarkTheme()
        ForceSystemBarIcons(useLightIcons = systemDark)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (systemDark) ZunePalette.SlateBackground else ZunePalette.LightBackground)
        )
        return
    }

    val themePrefs by zuneViewModel.themePrefs.collectAsStateWithLifecycle()

    ZuneTheme(
        skin = themePrefs.skin,
        themeMode = themePrefs.themeMode,
        accentColor = themePrefs.accentColor,
        animationsEnabled = themePrefs.animationsEnabled,
        animationSpeedMultiplier = themePrefs.animationSpeedMultiplier
    ) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val selectedHomeTab by remember(zuneViewModel) {
            zuneViewModel.uiState.map { it.selectedTab }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = HomeTab.MUSIC)
        var showNocheVerdeAudioOutputSheet by rememberSaveable { mutableStateOf(false) }

        val activeDestination = backStackEntry?.destination
        val activeNavTab = when {
            activeDestination?.hasRoute<SearchRoute>() == true -> NocheVerdeNavTab.BUSCAR
            activeDestination?.hasRoute<CollectionDetailRoute>() == true -> NocheVerdeNavTab.BIBLIOTECA
            activeDestination?.hasRoute<HomeRoute>() == true &&
                (selectedHomeTab == HomeTab.PLAYLISTS || selectedHomeTab == HomeTab.LOCAL) -> NocheVerdeNavTab.BIBLIOTECA
            else -> NocheVerdeNavTab.INICIO
        }

        val skinChromeController = remember(themePrefs.skin, activeNavTab, navController) {
            if (themePrefs.skin == ZuneSkin.NOCHE_VERDE) {
                ZuneSkinChromeController(
                    activeNavTab = activeNavTab,
                    onSelectNavTab = { targetTab ->
                        val currentDest = navController.currentBackStackEntry?.destination
                        when (targetTab) {
                            NocheVerdeNavTab.INICIO -> {
                                zuneViewModel.selectTab(HomeTab.MUSIC)
                                if (currentDest?.hasRoute<HomeRoute>() != true) {
                                    navController.popBackStack(HomeRoute, inclusive = false)
                                }
                            }
                            NocheVerdeNavTab.BUSCAR -> {
                                if (currentDest?.hasRoute<SearchRoute>() != true) {
                                    navController.navigate(SearchRoute) {
                                        popUpTo(HomeRoute) { inclusive = false }
                                        launchSingleTop = true
                                    }
                                }
                            }
                            NocheVerdeNavTab.BIBLIOTECA -> {
                                zuneViewModel.selectTab(HomeTab.PLAYLISTS)
                                if (currentDest?.hasRoute<HomeRoute>() != true) {
                                    navController.popBackStack(HomeRoute, inclusive = false)
                                }
                            }
                        }
                    },
                    audioOutputStateFlow = zuneViewModel.audioOutputState,
                    onOpenAudioOutput = { showNocheVerdeAudioOutputSheet = true },
                    onToggleFavorite = zuneViewModel::toggleFavorite
                )
            } else {
                null
            }
        }

        // Proveemos las referencias estables de los StateFlows de alta frecuencia sin colectarlos aquí.
        CompositionLocalProvider(
            LocalPlaybackPositionFlow provides zuneViewModel.playbackPositionMs,
            LocalSpectrumFlow provides zuneViewModel.spectrumState,
            LocalTrackOptionsOpener provides zuneViewModel::openTrackOptions,
            LocalZuneSkinChrome provides skinChromeController
        ) {
            val animConfig = LocalAnimationConfig.current

            Box(modifier = Modifier.fillMaxSize()) {
                SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(
                    LocalSharedTransitionScope provides this@SharedTransitionLayout
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        enterTransition = { zuneDetailEnterTransition(animConfig) },
                        exitTransition = { zuneDetailExitTransition(animConfig) },
                        popEnterTransition = { zuneDetailPopEnterTransition(animConfig) },
                        popExitTransition = { zuneDetailPopExitTransition(animConfig) }
                    ) {
                        composable<HomeRoute>(
                            enterTransition = { zuneTopLevelEnterTransition(animConfig) },
                            exitTransition = { zuneTopLevelExitTransition(animConfig) },
                            popEnterTransition = { zuneTopLevelEnterTransition(animConfig) },
                            popExitTransition = { zuneTopLevelExitTransition(animConfig) }
                        ) {
                            val homeUiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                            val homePrefs by zuneViewModel.activeUserPreferences.collectAsStateWithLifecycle()
                            val podcastsHomeState by podcastsViewModel.homeState.collectAsStateWithLifecycle()
                            val nvChartBundle by zuneViewModel.nvHomeChartBundle.collectAsStateWithLifecycle()
                            var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }
                            var nowPlayingOpenRequestId by rememberSaveable { mutableIntStateOf(0) }

                            // Solicitud de permisos en tiempo de ejecución: audio local + notificaciones del servicio Media3
                            RequestZuneRuntimePermissions(
                                onAudioPermissionResult = zuneViewModel::onAudioPermissionResult
                            )

                            val isNowPlayingVisible = isNowPlayingOpen && homeUiState.playback.currentTrack != null
                            ForceSystemBarIcons(
                                useLightIcons = isNowPlayingVisible || ZuneTheme.colors.isDark
                            )

                            CompositionLocalProvider(
                                LocalNowPlayingSharedScopeTag provides "home",
                                LocalNavAnimatedVisibilityScope provides this@composable
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    CompositionLocalProvider(
                                        LocalIsObscuredByPlayer provides isNowPlayingVisible
                                    ) {
                                        HomeScreen(
                                            uiState = homeUiState,
                                            preferences = homePrefs,
                                            isObscuredByPlayer = isNowPlayingVisible,
                            onSelectTab = zuneViewModel::selectTab,
                            onPlayTrack = zuneViewModel::playTrack,
                            onPlayHeroSuggestion = zuneViewModel::playHeroSuggestion,
                            onCoverWallTileClick = zuneViewModel::playCoverWallTile,
                            onArtistClick = { artist ->
                                zuneViewModel.openHomeArtistDetail(artist)
                                navController.navigate(ArtistDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onMoodClick = { mood ->
                                zuneViewModel.openMoodCategory(mood)
                                navController.navigate(MoodDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                            onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                            onRemoveTrackFromPlaylist = zuneViewModel::removeTrackFromPlaylist,
                            onDeletePlaylist = zuneViewModel::deletePlaylist,
                            onPlayPlaylist = zuneViewModel::playPlaylist,
                            onEditPlaylist = zuneViewModel::updatePlaylistDetails,
                            onImportPlaylist = zuneViewModel::importSpotifyPlaylist,
                            onSelectLocalFilter = zuneViewModel::selectLocalFilter,
                            onRefreshLocalLibrary = zuneViewModel::refreshLocalLibrary,
                            onDownloadTrackOffline = zuneViewModel::downloadTrackOffline,
                            onDeleteDownloadedTrack = zuneViewModel::deleteDownloadedTrack,
                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                            onSkipNext = zuneViewModel::skipToNext,
                            onSkipPrevious = zuneViewModel::skipToPrevious,
                            onOpenNowPlaying = {
                                if (homeUiState.playback.currentTrack != null) {
                                    nowPlayingOpenRequestId += 1
                                    isNowPlayingOpen = true
                                }
                            },
                            onOpenSearch = {
                                navController.navigate(SearchRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenSettings = {
                                navController.navigate(SettingsRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onEnqueueTrack = zuneViewModel::enqueueTrack,
                            onPlayNextTrack = zuneViewModel::playNextTrack,
                            onToggleFavorite = zuneViewModel::toggleFavorite,
                            onAudioPermissionResult = zuneViewModel::onAudioPermissionResult,
                            onClearStatusMessage = zuneViewModel::clearStatusMessage,
                            onNotifyMessage = zuneViewModel::notifyStatusMessage,
                            onRetryRecentlyPlayed = zuneViewModel::retryLoadRecentlyPlayed,
                            onRetryMostPlayed = zuneViewModel::retryLoadMostPlayed,
                            onRetryMoodCategories = { zuneViewModel.loadMoodCategories(forceRefresh = true) },
                            onOpenGlobalCharts = {
                                zuneViewModel.openGlobalChartsCatalog()
                                navController.navigate(MoodDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenGlobalChartPlaylist = { playlist ->
                                if (zuneViewModel.isCatalogTrackItem(playlist.browseId)) {
                                    zuneViewModel.playGlobalHitTrack(playlist)
                                } else {
                                    zuneViewModel.openMoodPlaylist(playlist)
                                    navController.navigate(MoodPlaylistDetailRoute) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onRetryGlobalCharts = { zuneViewModel.loadGlobalChartsPlaylists(forceRefresh = true) },
                            onOpenCollectionCategory = { category ->
                                navController.navigate(CollectionDetailRoute(category)) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenAlbum = { album ->
                                zuneViewModel.openArtistAlbum(album)
                                navController.navigate(MoodPlaylistDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onDeletePlaylistDownloads = zuneViewModel::deleteDownloadedTracksForPlaylist,
                            podcastsState = podcastsHomeState,
                            onEnsurePodcastsLoaded = podcastsViewModel::ensureHomeSuggestionsLoaded,
                            onResumePodcastProgress = podcastsViewModel::resumeProgress,
                            onRemovePodcastProgress = podcastsViewModel::removeFromContinueListening,
                            onOpenPodcastShow = { show ->
                                podcastsViewModel.openShow(show)
                                navController.navigate(PodcastShowDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onToggleFollowPodcastShow = podcastsViewModel::toggleFollowShow,
                            onPlayPodcastEpisode = podcastsViewModel::playEpisode,
                            nvChartBundle = nvChartBundle,
                            onEnsureNvHomeDataLoaded = zuneViewModel::ensureNocheVerdeHomeSuggestionsLoaded
                        )
                        }

                                    ZuneNowPlayingHostOverlay(
                                        visible = isNowPlayingVisible,
                                        openRequestId = nowPlayingOpenRequestId,
                                        zuneViewModel = zuneViewModel,
                                        playback = homeUiState.playback,
                                        playlists = homeUiState.activeModeEditablePlaylists,
                                        preferences = homePrefs,
                                        onDismiss = { isNowPlayingOpen = false }
                                    )
                                }
                            }
                        }

                        composable<SearchRoute> {
                            val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                            val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                            val podcastsSearchState by podcastsViewModel.searchState.collectAsStateWithLifecycle()
                            val podcastsHomeState by podcastsViewModel.homeState.collectAsStateWithLifecycle()
                            val nvChartBundle by zuneViewModel.nvHomeChartBundle.collectAsStateWithLifecycle()
                            val nvCategoryCoverUrls by zuneViewModel.nvCategoryCoverUrls.collectAsStateWithLifecycle()
                            var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }
                            var nowPlayingOpenRequestId by rememberSaveable { mutableIntStateOf(0) }

                            val isNowPlayingVisible = isNowPlayingOpen && uiState.playback.currentTrack != null
                            ForceSystemBarIcons(useLightIcons = isNowPlayingVisible || ZuneTheme.colors.isDark)

                            CompositionLocalProvider(
                                LocalNowPlayingSharedScopeTag provides "search",
                                LocalNavAnimatedVisibilityScope provides this@composable
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    CompositionLocalProvider(
                                        LocalIsObscuredByPlayer provides isNowPlayingVisible
                                    ) {
                                        SearchScreen(
                            query = uiState.searchQuery,
                            lastSubmittedQuery = uiState.lastSubmittedSearchQuery,
                            selectedFilter = uiState.searchFilter,
                            isSearching = uiState.isSearching,
                            isLoadingSecondary = uiState.isLoadingSecondarySearch,
                            hasSearchError = uiState.searchFailed,
                            isShowingSuggestions = uiState.isShowingSearchSuggestions,
                            isLoadingSuggestions = uiState.isLoadingSuggestions,
                            hasSuggestionsError = uiState.searchSuggestionsFailed,
                            textSuggestions = uiState.searchTextSuggestions,
                            suggestedSong = uiState.searchSuggestedSong,
                            suggestedArtists = uiState.searchSuggestedArtists,
                            songResults = uiState.searchResults,
                            remotePlaylistResults = uiState.searchRemotePlaylists,
                            localPlaylistResults = uiState.searchLocalPlaylists,
                            artistResults = uiState.searchArtists,
                            localTrackResults = uiState.searchLocalResults,
                            quickSuggestions = uiState.artists,
                            playback = uiState.playback,
                            swipeUpMiniPlayerEnabled = homePrefs.swipeUpMiniPlayerToOpen,
                            isOfflineMode = homePrefs.isOfflineMode,
                            playlists = uiState.activeModeEditablePlaylists,
                            statusMessage = uiState.statusMessage,
                            onQueryChange = zuneViewModel::onSearchQueryChanged,
                            onSubmitSearch = zuneViewModel::submitSearch,
                            onDismissSuggestions = zuneViewModel::dismissSearchSuggestions,
                            onRetrySuggestions = zuneViewModel::retrySuggestions,
                            onRetrySearch = zuneViewModel::retrySearch,
                            onSelectFilter = zuneViewModel::onSearchFilterChanged,
                            onPlayTrack = zuneViewModel::playTrack,
                            onOpenRemotePlaylist = { playlist ->
                                zuneViewModel.openMoodPlaylist(playlist)
                                navController.navigate(MoodPlaylistDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenLocalPlaylist = { playlist ->
                                zuneViewModel.openHybridPlaylistDetail(playlist)
                                navController.navigate(MoodPlaylistDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenArtist = { artist ->
                                zuneViewModel.openSearchArtistDetail(artist)
                                navController.navigate(ArtistDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenNowPlaying = {
                                if (uiState.playback.currentTrack != null) {
                                    nowPlayingOpenRequestId += 1
                                    isNowPlayingOpen = true
                                }
                            },
                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                            onSkipNext = zuneViewModel::skipToNext,
                            onSkipPrevious = zuneViewModel::skipToPrevious,
                            onEnqueueTrack = zuneViewModel::enqueueTrack,
                            onPlayNextTrack = zuneViewModel::playNextTrack,
                            onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                            onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                            onDownloadOffline = zuneViewModel::downloadTrackOffline,
                            onToggleFavorite = zuneViewModel::toggleFavorite,
                            onNotifyMessage = zuneViewModel::notifyStatusMessage,
                            onClearStatusMessage = zuneViewModel::clearStatusMessage,
                            onBack = { navController.popBackStack() },
                            podcastSearchState = podcastsSearchState,
                            podcastProgressByEpisodeId = podcastsHomeState.progressByEpisodeId,
                            onSearchPodcasts = podcastsViewModel::searchPodcasts,
                            onOpenPodcastShow = { show ->
                                podcastsViewModel.openShow(show)
                                navController.navigate(PodcastShowDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onPlayPodcastEpisode = podcastsViewModel::playEpisode,
                            nocheVerdeExtras = if (themePrefs.skin == ZuneSkin.NOCHE_VERDE) {
                                NocheVerdeSearchExtras(
                                    userName = homePrefs.userName,
                                    userEmail = homePrefs.userEmail,
                                    userAvatarUrl = homePrefs.userAvatarUrl,
                                    moodMoments = uiState.moodMoments,
                                    isLoadingMoods = uiState.isLoadingMoodCategories,
                                    moodsError = uiState.moodCategoriesError,
                                    hasGlobalCharts = uiState.globalChartPlaylists.isNotEmpty() || nvChartBundle.playlists.isNotEmpty(),
                                    globalChartsArtworkUri = (nvChartBundle.playlists + uiState.globalChartPlaylists)
                                        .firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                                    musicArtworkUri = (uiState.mostPlayedTracks + uiState.recentlyPlayed)
                                        .firstOrNull { it.isRemote && !it.artworkUri.isNullOrBlank() }?.artworkUri,
                                    hasLocalTracks = uiState.allOfflineEntries.isNotEmpty(),
                                    localArtworkUri = uiState.allOfflineEntries
                                        .firstOrNull { !it.track.artworkUri.isNullOrBlank() }?.track?.artworkUri,
                                    onOpenSettings = {
                                        navController.navigate(SettingsRoute) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onOpenMoodCategory = { mood ->
                                        zuneViewModel.openMoodCategory(mood)
                                        navController.navigate(MoodDetailRoute) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onOpenGlobalCharts = {
                                        zuneViewModel.openGlobalChartsCatalog()
                                        navController.navigate(MoodDetailRoute) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onOpenPodcastsTab = {
                                        zuneViewModel.selectTab(HomeTab.PODCASTS)
                                        navController.popBackStack(HomeRoute, inclusive = false)
                                    },
                                    onOpenLocalLibrary = {
                                        zuneViewModel.selectTab(HomeTab.LOCAL)
                                        navController.popBackStack(HomeRoute, inclusive = false)
                                    },
                                    onRetryMoods = { zuneViewModel.loadMoodCategories(forceRefresh = true) },
                                    onEnsureMoodsLoaded = { zuneViewModel.loadMoodCategories(forceRefresh = false) },
                                    categoryCoverUrls = nvCategoryCoverUrls,
                                    onRequestCategoryCover = zuneViewModel::requestNocheVerdeCategoryCover
                                )
                            } else {
                                null
                            }
                        )
                        }

                                    ZuneNowPlayingHostOverlay(
                                        visible = isNowPlayingVisible,
                                        openRequestId = nowPlayingOpenRequestId,
                                        zuneViewModel = zuneViewModel,
                                        playback = uiState.playback,
                                        playlists = uiState.activeModeEditablePlaylists,
                                        preferences = homePrefs,
                                        onDismiss = { isNowPlayingOpen = false }
                                    )
                                }
                            }
                        }

                        composable<ArtistDetailRoute> {
                            val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                            val artistState by zuneViewModel.artistDetailState.collectAsStateWithLifecycle()
                            val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                            var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }
                            var nowPlayingOpenRequestId by rememberSaveable { mutableIntStateOf(0) }

                            val activeArtistBrowseId = artistState.artist?.browseId?.trim()?.takeIf { it.isNotBlank() }
                            val activeChannelId = artistState.channelId?.trim()?.removePrefix("MPLA")?.takeIf { it.isNotBlank() }
                                ?: activeArtistBrowseId?.removePrefix("MPLA")
                            val activeArtistName = artistState.name.trim()
                            val activeArtistId = activeChannelId
                                ?: activeArtistBrowseId
                                ?: "artist_${activeArtistName.lowercase()}"
                            val isCurrentArtistFollowed = remember(
                                uiState.isOnline,
                                uiState.followedArtists,
                                uiState.onlineSubscribedArtists,
                                artistState.isSubscribed,
                                activeChannelId,
                                activeArtistBrowseId,
                                activeArtistName
                            ) {
                                zuneViewModel.isArtistCurrentlyFollowed(uiState, artistState)
                            }

                            val isNowPlayingVisible = isNowPlayingOpen && uiState.playback.currentTrack != null
                            ForceSystemBarIcons(useLightIcons = true)

                            CompositionLocalProvider(
                                LocalNowPlayingSharedScopeTag provides "artist",
                                LocalNavAnimatedVisibilityScope provides this@composable
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    CompositionLocalProvider(
                                        LocalIsObscuredByPlayer provides isNowPlayingVisible
                                    ) {
                                        ArtistDetailScreen(
                            state = artistState,
                            playback = uiState.playback,
                            swipeUpMiniPlayerEnabled = homePrefs.swipeUpMiniPlayerToOpen,
                            horizontalMiniPlayerSwipeEnabled = homePrefs.miniPlayerSwipeGesturesEnabled,
                            playlists = uiState.activeModeEditablePlaylists,
                            statusMessage = uiState.statusMessage,
                            isFollowed = isCurrentArtistFollowed,
                            onToggleFollow = {
                                zuneViewModel.toggleFollowArtist(
                                    artistId = activeArtistId,
                                    name = activeArtistName,
                                    thumbnailUrl = artistState.avatarUrl ?: artistState.heroBannerUrl,
                                    browseId = activeChannelId ?: activeArtistBrowseId
                                )
                            },
                            onNavigateBack = {
                                zuneViewModel.navigateBackFromArtistDetail {
                                    navController.popBackStack()
                                }
                            },
                            onRetry = zuneViewModel::retryArtistDetail,
                            onPlayTrack = zuneViewModel::playTrack,
                            onOpenAlbum = { album ->
                                zuneViewModel.openArtistAlbum(album)
                                navController.navigate(MoodPlaylistDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenRelatedArtist = { relatedArtist ->
                                zuneViewModel.openSearchArtistDetail(
                                    artist = relatedArtist,
                                    pushCurrentToHistory = true
                                )
                            },
                            onOpenPlaylist = { playlist ->
                                zuneViewModel.openMoodPlaylist(playlist)
                                navController.navigate(MoodPlaylistDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenNowPlaying = {
                                if (uiState.playback.currentTrack != null) {
                                    nowPlayingOpenRequestId += 1
                                    isNowPlayingOpen = true
                                }
                            },
                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                            onSkipNext = zuneViewModel::skipToNext,
                            onSkipPrevious = zuneViewModel::skipToPrevious,
                            onEnqueueTrack = zuneViewModel::enqueueTrack,
                            onPlayNextTrack = zuneViewModel::playNextTrack,
                            onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                            onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                            onDownloadTrackOffline = zuneViewModel::downloadTrackOffline,
                            onToggleFavorite = zuneViewModel::toggleFavorite,
                            onNotifyMessage = zuneViewModel::notifyStatusMessage,
                            onClearStatusMessage = zuneViewModel::clearStatusMessage
                        )
                        }

                                    ZuneNowPlayingHostOverlay(
                                        visible = isNowPlayingVisible,
                                        openRequestId = nowPlayingOpenRequestId,
                                        zuneViewModel = zuneViewModel,
                                        playback = uiState.playback,
                                        playlists = uiState.activeModeEditablePlaylists,
                                        preferences = homePrefs,
                                        onDismiss = { isNowPlayingOpen = false }
                                    )
                                }
                            }
                        }

                        composable<SettingsRoute> {
                    val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                    val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()

                    ForceSystemBarIcons(useLightIcons = ZuneTheme.colors.isDark)

                    Box(modifier = Modifier.fillMaxSize()) {
                        SettingsScreen(
                            preferences = homePrefs,
                            statusMessage = uiState.statusMessage,
                            onClearStatusMessage = zuneViewModel::clearStatusMessage,
                            callbacks = SettingsCallbacks(
                                onBack = { navController.popBackStack() },
                                onImportSpotifyPlaylist = zuneViewModel::importSpotifyPlaylist,
                                onSetOfflineMode = zuneViewModel::setOfflineMode,
                                onSetSkin = zuneViewModel::setSkin,
                                onSetAccentColor = zuneViewModel::setAccentColor,
                                onSetThemeMode = zuneViewModel::setThemeMode,
                                onSetReactiveVisualizer = zuneViewModel::setReactiveVisualizerEnabled,
                                onSetCrossfadeSeconds = zuneViewModel::setCrossfadeSeconds,
                                onSetAudioQuality = zuneViewModel::setAudioQuality,
                                onSetGaplessPlayback = zuneViewModel::setGaplessPlayback,
                                onSetSyncedLyrics = zuneViewModel::setSyncedLyricsEnabled,
                                onSetAnimationsEnabled = zuneViewModel::setAnimationsEnabled,
                                onSetAnimationSpeedMultiplier = zuneViewModel::setAnimationSpeedMultiplier,
                                onSetFloatingLyrics = zuneViewModel::setFloatingLyricsEnabled,
                                onSetShowPlayerTopBar = zuneViewModel::setShowPlayerTopBar,
                                onSetShowPlayerBottomBar = zuneViewModel::setShowPlayerBottomBar,
                                onSetSwipeDownToDismiss = zuneViewModel::setSwipeDownToDismissPlayer,
                                onSetSwipeUpToOpen = zuneViewModel::setSwipeUpMiniPlayerToOpen
                            )
                        )
                    }
                }

                        composable<MoodDetailRoute> {
                            val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                            val moodDetailState by zuneViewModel.moodDetailState.collectAsStateWithLifecycle()
                            val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                            var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }
                            var nowPlayingOpenRequestId by rememberSaveable { mutableIntStateOf(0) }

                            val isNowPlayingVisible = isNowPlayingOpen && uiState.playback.currentTrack != null
                            ForceSystemBarIcons(useLightIcons = isNowPlayingVisible || ZuneTheme.colors.isDark)

                            CompositionLocalProvider(
                                LocalNowPlayingSharedScopeTag provides "mood",
                                LocalNavAnimatedVisibilityScope provides this@composable
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    CompositionLocalProvider(
                                        LocalIsObscuredByPlayer provides isNowPlayingVisible
                                    ) {
                                        MoodCategoryDetailScreen(
                            state = moodDetailState,
                            playback = uiState.playback,
                            preferences = homePrefs,
                            onNavigateBack = { navController.popBackStack() },
                            onRetry = zuneViewModel::retryMoodCategory,
                            onPlaylistClick = { playlist ->
                                if (zuneViewModel.isCatalogTrackItem(playlist.browseId)) {
                                    zuneViewModel.playGlobalHitTrack(playlist)
                                } else {
                                    zuneViewModel.openMoodPlaylist(playlist)
                                    navController.navigate(MoodPlaylistDetailRoute) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onOpenNowPlaying = {
                                if (uiState.playback.currentTrack != null) {
                                    nowPlayingOpenRequestId += 1
                                    isNowPlayingOpen = true
                                }
                            },
                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                            onSkipNext = zuneViewModel::skipToNext,
                            onSkipPrevious = zuneViewModel::skipToPrevious
                        )
                        }

                                    ZuneNowPlayingHostOverlay(
                                        visible = isNowPlayingVisible,
                                        openRequestId = nowPlayingOpenRequestId,
                                        zuneViewModel = zuneViewModel,
                                        playback = uiState.playback,
                                        playlists = uiState.activeModeEditablePlaylists,
                                        preferences = homePrefs,
                                        onDismiss = { isNowPlayingOpen = false }
                                    )
                                }
                            }
                        }

                        composable<MoodPlaylistDetailRoute> {
                            val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                            val playlistState by zuneViewModel.moodPlaylistDetailState.collectAsStateWithLifecycle()
                            val playlistDownloadProgress by zuneViewModel.playlistDownloadState.collectAsStateWithLifecycle()
                            val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                            var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }
                            var nowPlayingOpenRequestId by rememberSaveable { mutableIntStateOf(0) }

                            val isNowPlayingVisible = isNowPlayingOpen && uiState.playback.currentTrack != null
                            ForceSystemBarIcons(useLightIcons = isNowPlayingVisible || ZuneTheme.colors.isDark)

                            CompositionLocalProvider(
                                LocalNowPlayingSharedScopeTag provides "mood_playlist",
                                LocalNavAnimatedVisibilityScope provides this@composable
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    CompositionLocalProvider(
                                        LocalIsObscuredByPlayer provides isNowPlayingVisible
                                    ) {
                                        MoodPlaylistDetailScreen(
                            state = playlistState,
                            playback = uiState.playback,
                            preferences = homePrefs,
                            playlists = uiState.activeModeEditablePlaylists,
                            statusMessage = uiState.statusMessage,
                            onNavigateBack = { navController.popBackStack() },
                            onRetry = zuneViewModel::retryMoodPlaylist,
                            onPlayTrack = zuneViewModel::playTrack,
                            onEnqueueTrack = zuneViewModel::enqueueTrack,
                            onToggleSavePlaylist = zuneViewModel::toggleSaveCurrentMoodPlaylist,
                            onPlayNextTrack = zuneViewModel::playNextTrack,
                            onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                            onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                            onDownloadTrackOffline = zuneViewModel::downloadTrackOffline,
                            onToggleFavorite = zuneViewModel::toggleFavorite,
                            onNotifyMessage = zuneViewModel::notifyStatusMessage,
                            onClearStatusMessage = zuneViewModel::clearStatusMessage,
                            onOpenNowPlaying = {
                                if (uiState.playback.currentTrack != null) {
                                    nowPlayingOpenRequestId += 1
                                    isNowPlayingOpen = true
                                }
                            },
                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                            onSkipNext = zuneViewModel::skipToNext,
                            onSkipPrevious = zuneViewModel::skipToPrevious,
                            downloadedEntries = uiState.downloadedEntries,
                            playlistDownloadProgress = playlistDownloadProgress,
                            onDownloadPlaylistOffline = zuneViewModel::downloadPlaylistOffline,
                            onCancelPlaylistDownload = zuneViewModel::cancelPlaylistDownload,
                            onDeletePlaylistDownloads = zuneViewModel::deleteDownloadedTracksForPlaylist
                        )
                        }

                                    ZuneNowPlayingHostOverlay(
                                        visible = isNowPlayingVisible,
                                        openRequestId = nowPlayingOpenRequestId,
                                        zuneViewModel = zuneViewModel,
                                        playback = uiState.playback,
                                        playlists = uiState.activeModeEditablePlaylists,
                                        preferences = homePrefs,
                                        onDismiss = { isNowPlayingOpen = false }
                                    )
                                }
                            }
                        }

                        composable<CollectionDetailRoute> { backStackEntry ->
                            val route = backStackEntry.toRoute<CollectionDetailRoute>()
                            val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                            val playlistDownloadProgress by zuneViewModel.playlistDownloadState.collectAsStateWithLifecycle()
                            val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                            var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }
                            var nowPlayingOpenRequestId by rememberSaveable { mutableIntStateOf(0) }

                            val isNowPlayingVisible = isNowPlayingOpen && uiState.playback.currentTrack != null
                            ForceSystemBarIcons(useLightIcons = isNowPlayingVisible || ZuneTheme.colors.isDark)

                            CompositionLocalProvider(
                                LocalNowPlayingSharedScopeTag provides "collection_${route.category.name}",
                                LocalNavAnimatedVisibilityScope provides this@composable
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    CompositionLocalProvider(
                                        LocalIsObscuredByPlayer provides isNowPlayingVisible
                                    ) {
                                        CollectionDetailScreen(
                            category = route.category,
                            uiState = uiState,
                            preferences = homePrefs,
                            onNavigateBack = { navController.popBackStack() },
                            onPlayTrack = zuneViewModel::playTrack,
                            onPlayPlaylist = zuneViewModel::playPlaylist,
                            onEnqueueTrack = zuneViewModel::enqueueTrack,
                            onEnqueueAllTracks = zuneViewModel::enqueueTracks,
                            onPlayNextTrack = zuneViewModel::playNextTrack,
                            onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                            onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                            onRemoveTrackFromPlaylist = zuneViewModel::removeTrackFromPlaylist,
                            onDeletePlaylist = zuneViewModel::deletePlaylist,
                            onRemoveTrackFromLiked = zuneViewModel::removeTrackFromLikedCollection,
                            onRemoveTrackFromCollection = zuneViewModel::removeTrackFromCollectionLibrary,
                            onRemoveAlbumFromCollection = zuneViewModel::removeAlbumFromCollection,
                            onRemoveArtistFromCollection = zuneViewModel::removeArtistFromCollection,
                            onOpenCollectionTrackOptions = zuneViewModel::openCollectionTrackOptions,
                            onDownloadTrackOffline = zuneViewModel::downloadTrackOffline,
                            onToggleFavorite = zuneViewModel::toggleFavorite,
                            onArtistClick = { artist ->
                                zuneViewModel.openHomeArtistDetail(artist)
                                navController.navigate(ArtistDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenOnlineAlbum = { album ->
                                val browseId = album.browseId
                                if (!browseId.isNullOrBlank()) {
                                    zuneViewModel.openOnlineAlbum(
                                        browseId = browseId,
                                        title = album.title,
                                        artistName = album.artist,
                                        artworkUri = album.artworkUri
                                    )
                                    navController.navigate(MoodPlaylistDetailRoute) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onOpenSettings = {
                                navController.navigate(SettingsRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onMoodClick = { mood ->
                                zuneViewModel.openMoodCategory(mood)
                                navController.navigate(MoodDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onClearStatusMessage = zuneViewModel::clearStatusMessage,
                            onOpenNowPlaying = {
                                if (uiState.playback.currentTrack != null) {
                                    nowPlayingOpenRequestId += 1
                                    isNowPlayingOpen = true
                                }
                            },
                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                            onSkipNext = zuneViewModel::skipToNext,
                            onSkipPrevious = zuneViewModel::skipToPrevious,
                            onDeletePlaylistDownloads = zuneViewModel::deleteDownloadedTracksForPlaylist,
                            playlistDownloadProgress = playlistDownloadProgress,
                            onDownloadPlaylistOffline = zuneViewModel::downloadPlaylistOffline,
                            onCancelPlaylistDownload = zuneViewModel::cancelPlaylistDownload
                        )
                        }

                                    ZuneNowPlayingHostOverlay(
                                        visible = isNowPlayingVisible,
                                        openRequestId = nowPlayingOpenRequestId,
                                        zuneViewModel = zuneViewModel,
                                        playback = uiState.playback,
                                        playlists = uiState.activeModeEditablePlaylists,
                                        preferences = homePrefs,
                                        onDismiss = { isNowPlayingOpen = false }
                                    )
                                }
                            }
                        }

                        composable<PodcastShowDetailRoute> {
                            val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                            val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                            val detailState by podcastsViewModel.detailState.collectAsStateWithLifecycle()
                            val podcastsHomeState by podcastsViewModel.homeState.collectAsStateWithLifecycle()
                            var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }
                            var nowPlayingOpenRequestId by rememberSaveable { mutableIntStateOf(0) }

                            val isNowPlayingVisible = isNowPlayingOpen && uiState.playback.currentTrack != null
                            ForceSystemBarIcons(useLightIcons = isNowPlayingVisible || ZuneTheme.colors.isDark)

                            CompositionLocalProvider(
                                LocalNowPlayingSharedScopeTag provides "podcast_detail",
                                LocalNavAnimatedVisibilityScope provides this@composable
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    CompositionLocalProvider(
                                        LocalIsObscuredByPlayer provides isNowPlayingVisible
                                    ) {
                                        com.example.ui.podcasts.PodcastShowDetailScreen(
                                            state = detailState,
                                            progressByEpisodeId = podcastsHomeState.progressByEpisodeId,
                                            playback = uiState.playback,
                                            swipeUpMiniPlayerEnabled = homePrefs.swipeUpMiniPlayerToOpen,
                                            onBack = { navController.popBackStack() },
                                            onToggleFollow = podcastsViewModel::toggleFollowShow,
                                            onPlayEpisode = podcastsViewModel::playEpisode,
                                            onRetry = podcastsViewModel::retryOpenShow,
                                            onOpenNowPlaying = {
                                                if (uiState.playback.currentTrack != null) {
                                                    nowPlayingOpenRequestId += 1
                                                    isNowPlayingOpen = true
                                                }
                                            },
                                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                                            onSkipNext = zuneViewModel::skipToNext
                                        )
                                    }

                                    ZuneNowPlayingHostOverlay(
                                        visible = isNowPlayingVisible,
                                        openRequestId = nowPlayingOpenRequestId,
                                        zuneViewModel = zuneViewModel,
                                        playback = uiState.playback,
                                        playlists = uiState.activeModeEditablePlaylists,
                                        preferences = homePrefs,
                                        onDismiss = { isNowPlayingOpen = false }
                                    )
                                }
                            }
                        }
                    }
                }
                }
                ZuneTrackOptionsHost(
                    zuneViewModel = zuneViewModel,
                    onNavigateToArtist = { navController.navigate(ArtistDetailRoute) }
                )
                ZuneShareSheetHost(zuneViewModel = zuneViewModel)
                if (themePrefs.skin == ZuneSkin.NOCHE_VERDE && showNocheVerdeAudioOutputSheet) {
                    NocheVerdeAudioOutputHost(
                        zuneViewModel = zuneViewModel,
                        onDismiss = { showNocheVerdeAudioOutputSheet = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun NocheVerdeAudioOutputHost(
    zuneViewModel: ZuneViewModel,
    onDismiss: () -> Unit
) {
    val audioOutputState by zuneViewModel.audioOutputState.collectAsStateWithLifecycle()
    AudioOutputSheet(
        outputState = audioOutputState,
        onSelectOutputDevice = { device ->
            zuneViewModel.selectAudioOutputDevice(device)
            onDismiss()
        },
        onStartCastDiscovery = zuneViewModel::startCastDiscovery,
        onStopCastDiscovery = zuneViewModel::stopCastDiscovery,
        onSelectCastRoute = { routeId ->
            zuneViewModel.selectCastRoute(routeId)
            onDismiss()
        },
        onDisconnectCast = {
            zuneViewModel.disconnectCast()
            onDismiss()
        },
        onDismiss = onDismiss
    )
}

/**
 * Host centralizado del `ModalBottomSheet` contextual de pistas (`ZuneTrackOptionsSheet`)
 * y del selector de playlists.
 * Observa exclusivamente [ZuneViewModel.trackOptionsState] para evitar recomposiciones en `NavHost`.
 */
@Composable
private fun ZuneTrackOptionsHost(
    zuneViewModel: ZuneViewModel,
    onNavigateToArtist: () -> Unit
) {
    val sheetState by zuneViewModel.trackOptionsState.collectAsStateWithLifecycle()
    val hasActiveOverlay = sheetState.optionsTrack != null ||
        sheetState.pendingPlaylistTrack != null
    if (!hasActiveOverlay) return

    val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
    var showCreatePlaylistSheet by remember { mutableStateOf(false) }

    sheetState.optionsTrack?.let { track ->
        val matchedDownloadEntry = uiState.downloadedEntries.firstOrNull { entry ->
            entry.track.id == track.id ||
                (!track.videoId.isNullOrBlank() && entry.track.videoId == track.videoId)
        }
        val isDownloaded = matchedDownloadEntry != null
        val isDownloading = track.id in uiState.downloadingTrackIds
        ZuneTrackOptionsSheet(
            track = track,
            isDownloaded = isDownloaded,
            isDownloading = isDownloading,
            onToggleFavorite = { zuneViewModel.toggleFavorite(track.id) },
            onDownloadClick = {
                if (track.isRemote && !isDownloaded && !isDownloading) {
                    zuneViewModel.downloadTrackOffline(track)
                }
            },
            onDeleteDownload = {
                val targetToDelete = matchedDownloadEntry?.track ?: track
                zuneViewModel.deleteDownloadedTrack(targetToDelete)
            },
            onPlayNext = { zuneViewModel.playNextTrack(track) },
            onAddToPlaylist = { zuneViewModel.openPlaylistPickerForTrack(track) },
            onShare = { zuneViewModel.openShareSheet(track) },
            onViewArtist = {
                zuneViewModel.openArtistFromTrack(track)
                onNavigateToArtist()
            },
            onStartRadio = { zuneViewModel.startTrackRadio(track) },
            onAddToQueue = { zuneViewModel.enqueueTrack(track) },
            collectionDeleteAction = sheetState.collectionDeleteAction,
            onDismiss = zuneViewModel::dismissTrackOptions
        )
    }

    sheetState.pendingPlaylistTrack?.let { targetTrack ->
        AddToPlaylistPickerSheet(
            track = targetTrack,
            playlists = uiState.activeModeEditablePlaylists,
            onSelectPlaylist = { playlist -> zuneViewModel.addTrackToPlaylist(playlist, targetTrack) },
            onCreateNewPlaylist = { showCreatePlaylistSheet = true },
            onDismiss = zuneViewModel::dismissPlaylistPickerForTrack
        )
    }

    if (showCreatePlaylistSheet) {
        val availableTracks = remember(
            uiState.isOnline,
            uiState.recentlyPlayed,
            uiState.allOfflineEntries,
            uiState.onlineLibrarySongs
        ) {
            zuneViewModel.buildCreatePlaylistAvailableTracks(uiState)
        }
        CreateHybridPlaylistSheet(
            availableTracks = availableTracks,
            onCreate = zuneViewModel::createHybridPlaylist,
            onDismiss = { showCreatePlaylistSheet = false }
        )
    }
}

/**
 * Host aislado del panel unificado de **Compartir** (`ZuneShareSheet`).
 * Observa exclusivamente [ZuneViewModel.shareSheetState] para no recomponer `NavHost`.
 */
@Composable
private fun ZuneShareSheetHost(
    zuneViewModel: ZuneViewModel
) {
    val shareState by zuneViewModel.shareSheetState.collectAsStateWithLifecycle()
    if (shareState.track == null) return

    ZuneShareSheet(
        state = shareState,
        onToggleLyricLine = zuneViewModel::toggleShareLyricLine,
        onExportStateChange = zuneViewModel::setShareExportState,
        onDismiss = zuneViewModel::dismissShareSheet
    )
}

private fun zuneTopLevelEnterTransition(animConfig: ZuneAnimationConfig): EnterTransition =
    if (animConfig.enabled) {
        fadeIn(animationSpec = animConfig.scaledTween(200, FastOutSlowInEasing))
    } else {
        EnterTransition.None
    }

private fun zuneTopLevelExitTransition(animConfig: ZuneAnimationConfig): ExitTransition =
    if (animConfig.enabled) {
        fadeOut(animationSpec = animConfig.scaledTween(180, FastOutSlowInEasing))
    } else {
        ExitTransition.None
    }

private fun zuneDetailEnterTransition(animConfig: ZuneAnimationConfig): EnterTransition =
    if (animConfig.enabled) {
        slideInHorizontally(
            animationSpec = animConfig.scaledTween(240, FastOutSlowInEasing),
            initialOffsetX = { (it * 0.10f).toInt() }
        ) + fadeIn(
            animationSpec = animConfig.scaledTween(200, FastOutSlowInEasing)
        )
    } else {
        EnterTransition.None
    }

private fun zuneDetailExitTransition(animConfig: ZuneAnimationConfig): ExitTransition =
    if (animConfig.enabled) {
        slideOutHorizontally(
            animationSpec = animConfig.scaledTween(220, FastOutSlowInEasing),
            targetOffsetX = { -(it * 0.06f).toInt() }
        ) + fadeOut(
            animationSpec = animConfig.scaledTween(180, FastOutSlowInEasing)
        )
    } else {
        ExitTransition.None
    }

private fun zuneDetailPopEnterTransition(animConfig: ZuneAnimationConfig): EnterTransition =
    if (animConfig.enabled) {
        slideInHorizontally(
            animationSpec = animConfig.scaledTween(220, FastOutSlowInEasing),
            initialOffsetX = { -(it * 0.06f).toInt() }
        ) + fadeIn(
            animationSpec = animConfig.scaledTween(200, FastOutSlowInEasing)
        )
    } else {
        EnterTransition.None
    }

private fun zuneDetailPopExitTransition(animConfig: ZuneAnimationConfig): ExitTransition =
    if (animConfig.enabled) {
        slideOutHorizontally(
            animationSpec = animConfig.scaledTween(230, FastOutSlowInEasing),
            targetOffsetX = { (it * 0.10f).toInt() }
        ) + fadeOut(
            animationSpec = animConfig.scaledTween(180, FastOutSlowInEasing)
        )
    } else {
        ExitTransition.None
    }

/**
 * Contenedor diferido del reproductor expandido: únicamente colecta `audioOutputState` y `lyricsState`
 * mientras el reproductor está visible, evitando trabajo y recomposiciones cuando el usuario navega
 * por Home, Búsqueda, Momentos o Colección.
 *
 * Expone [LocalNowPlayingAnimatedVisibilityScope] para coordinar la transición compartida de carátula
 * y escala toda su curva de entrada/salida con [LocalAnimationConfig].
 */
private class NowPlayingSessionTracker(
    var sessionId: Int = 0,
    var wasVisible: Boolean = false,
    var lastOpenRequestId: Int = 0
)

@Composable
private fun ZuneNowPlayingHostOverlay(
    visible: Boolean,
    openRequestId: Int,
    zuneViewModel: ZuneViewModel,
    playback: PlaybackUiState,
    playlists: List<HybridPlaylist>,
    preferences: ZuneUserPreferences,
    onDismiss: () -> Unit
) {
    val animConfig = LocalAnimationConfig.current
    val sessionTracker = remember { NowPlayingSessionTracker() }
    val becameVisible = visible && !sessionTracker.wasVisible
    val reopenedWhileVisible = visible && openRequestId != sessionTracker.lastOpenRequestId
    if (becameVisible || reopenedWhileVisible) {
        sessionTracker.sessionId += 1
    }
    sessionTracker.wasVisible = visible
    sessionTracker.lastOpenRequestId = openRequestId

    val activeSessionId = sessionTracker.sessionId

    LaunchedEffect(playback.currentTrack == null) {
        if (playback.currentTrack == null) {
            onDismiss()
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = if (animConfig.enabled) {
            slideInVertically(
                animationSpec = animConfig.scaledTween(300, FastOutSlowInEasing),
                initialOffsetY = { it }
            ) + fadeIn(animationSpec = animConfig.scaledTween(210, FastOutSlowInEasing))
        } else {
            EnterTransition.None
        },
        exit = if (animConfig.enabled) {
            slideOutVertically(
                animationSpec = animConfig.scaledTween(250, FastOutSlowInEasing),
                targetOffsetY = { it }
            ) + fadeOut(animationSpec = animConfig.scaledTween(180, FastOutSlowInEasing))
        } else {
            ExitTransition.None
        }
    ) {
        key(activeSessionId) {
            CompositionLocalProvider(
                LocalNowPlayingAnimatedVisibilityScope provides this@AnimatedVisibility
            ) {
                val audioOutputState by zuneViewModel.audioOutputState.collectAsStateWithLifecycle()
                val lyricsState by zuneViewModel.lyricsState.collectAsStateWithLifecycle()

                if (LocalZuneSkin.current == ZuneSkin.NOCHE_VERDE) {
                    val hostUiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                    val currentTrack = playback.currentTrack
                    val matchedDownloadEntry = currentTrack?.let { target ->
                        hostUiState.downloadedEntries.firstOrNull { entry ->
                            entry.track.id == target.id ||
                                (!target.videoId.isNullOrBlank() && entry.track.videoId == target.videoId)
                        }
                    }
                    val menuState = NocheVerdePlayerMenuState(
                        isDownloaded = matchedDownloadEntry != null,
                        isDownloading = currentTrack != null && currentTrack.id in hostUiState.downloadingTrackIds,
                        onShareTrack = zuneViewModel::openShareSheet,
                        onDownloadTrack = zuneViewModel::downloadTrackOffline,
                        onDeleteDownload = { target ->
                            zuneViewModel.deleteDownloadedTrack(matchedDownloadEntry?.track ?: target)
                        },
                        onAddToPlaylistClick = zuneViewModel::openPlaylistPickerForTrack
                    )
                    NocheVerdeNowPlayingScreen(
                        playback = playback,
                        audioOutputState = audioOutputState,
                        lyricsState = lyricsState,
                        preferences = preferences,
                        menuState = menuState,
                        onTogglePlayPause = zuneViewModel::togglePlayPause,
                        onSkipPrevious = zuneViewModel::skipToPrevious,
                        onSkipNext = zuneViewModel::skipToNext,
                        onSeekTo = zuneViewModel::seekTo,
                        onToggleShuffle = zuneViewModel::toggleShuffle,
                        onCycleRepeatMode = zuneViewModel::cycleRepeatMode,
                        onToggleFavorite = zuneViewModel::toggleFavorite,
                        onSelectQueueIndex = zuneViewModel::playFromQueue,
                        onRemoveQueueIndex = zuneViewModel::removeFromQueue,
                        onMoveQueueItem = zuneViewModel::moveQueueItem,
                        onDismiss = {
                            if (sessionTracker.sessionId == activeSessionId) {
                                onDismiss()
                            }
                        },
                        onRequestLyricsRefresh = zuneViewModel::refreshActiveTrackLyrics,
                        onEnqueueTrack = zuneViewModel::enqueueTrack,
                        onPlayNextTrack = zuneViewModel::playNextTrack,
                        onStartCastDiscovery = zuneViewModel::startCastDiscovery,
                        onStopCastDiscovery = zuneViewModel::stopCastDiscovery,
                        onSelectOutputDevice = zuneViewModel::selectAudioOutputDevice,
                        onSelectCastRoute = zuneViewModel::selectCastRoute,
                        onDisconnectCast = zuneViewModel::disconnectCast,
                        onSkipBackward15s = zuneViewModel::skipBackward15s,
                        onSkipForward30s = zuneViewModel::skipForward30s,
                        onCyclePlaybackSpeed = zuneViewModel::cyclePlaybackSpeed,
                        onSetPodcastVideoMode = zuneViewModel::setPodcastVideoMode,
                        onAttachVideoTextureView = zuneViewModel::attachVideoTextureView,
                        onClearVideoTextureView = zuneViewModel::clearVideoTextureView,
                        onSetPodcastVideoForeground = zuneViewModel::setPodcastVideoForeground
                    )
                } else {
                    NowPlayingScreen(
                        playback = playback,
                        audioOutputState = audioOutputState,
                        lyricsState = lyricsState,
                        preferences = preferences,
                        onTogglePlayPause = zuneViewModel::togglePlayPause,
                        onSkipPrevious = zuneViewModel::skipToPrevious,
                        onSkipNext = zuneViewModel::skipToNext,
                        onSeekTo = zuneViewModel::seekTo,
                        onToggleShuffle = zuneViewModel::toggleShuffle,
                        onCycleRepeatMode = zuneViewModel::cycleRepeatMode,
                        onToggleFavorite = zuneViewModel::toggleFavorite,
                        onSelectQueueIndex = zuneViewModel::playFromQueue,
                        onRemoveQueueIndex = zuneViewModel::removeFromQueue,
                        onDismiss = {
                            if (sessionTracker.sessionId == activeSessionId) {
                                onDismiss()
                            }
                        },
                        onRequestLyricsRefresh = zuneViewModel::refreshActiveTrackLyrics,
                        playlists = playlists,
                        onEnqueueTrack = zuneViewModel::enqueueTrack,
                        onPlayNextTrack = zuneViewModel::playNextTrack,
                        onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                        onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                        onStartCastDiscovery = zuneViewModel::startCastDiscovery,
                        onStopCastDiscovery = zuneViewModel::stopCastDiscovery,
                        onSelectOutputDevice = zuneViewModel::selectAudioOutputDevice,
                        onSelectCastRoute = zuneViewModel::selectCastRoute,
                        onDisconnectCast = zuneViewModel::disconnectCast,
                        onSkipBackward15s = zuneViewModel::skipBackward15s,
                        onSkipForward30s = zuneViewModel::skipForward30s,
                        onCyclePlaybackSpeed = zuneViewModel::cyclePlaybackSpeed,
                        onSetPodcastVideoMode = zuneViewModel::setPodcastVideoMode,
                        onAttachVideoTextureView = zuneViewModel::attachVideoTextureView,
                        onClearVideoTextureView = zuneViewModel::clearVideoTextureView,
                        onSetPodcastVideoForeground = zuneViewModel::setPodcastVideoForeground
                    )
                }
            }
        }
    }
}

/**
 * Solicita los permisos en tiempo de ejecución estrictamente necesarios al entrar a la app:
 * - `READ_MEDIA_AUDIO` (Android 13+) o `READ_EXTERNAL_STORAGE` (Android <= 12) para la biblioteca local.
 * - `POST_NOTIFICATIONS` (Android 13+) para controles multimedia persistentes de [com.example.playback.ZunePlaybackService].
 */
@Composable
private fun RequestZuneRuntimePermissions(
    onAudioPermissionResult: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var alreadyRequested by rememberSaveable { mutableStateOf(false) }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permissionsToRequest = remember(audioPermission) {
        buildList {
            add(audioPermission)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioGranted = grants[audioPermission] == true ||
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        onAudioPermissionResult(audioGranted)
    }

    LaunchedEffect(alreadyRequested) {
        if (alreadyRequested) return@LaunchedEffect
        val missing = permissionsToRequest.filter { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            alreadyRequested = true
            launcher.launch(missing.toTypedArray())
        } else {
            alreadyRequested = true
            onAudioPermissionResult(true)
        }
    }
}

@Composable
private fun ForceSystemBarIcons(useLightIcons: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view, useLightIcons) {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useLightIcons
                controller.isAppearanceLightNavigationBars = !useLightIcons
            }
            onDispose {}
        }
    }
}
