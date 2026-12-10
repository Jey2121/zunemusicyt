package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.ZuneLogoMark
import com.example.ui.home.HomeScreen
import com.example.ui.home.ZuneViewModel
import com.example.ui.moods.MoodCategoryDetailScreen
import com.example.ui.moods.MoodPlaylistDetailScreen
import com.example.ui.nowplaying.NowPlayingScreen
import com.example.ui.onboarding.ArtistSelectionScreen
import com.example.ui.onboarding.LoginScreen
import com.example.ui.onboarding.OnboardingViewModel
import com.example.ui.search.SearchScreen
import com.example.ui.settings.SettingsCallbacks
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.serialization.Serializable

@Serializable
private data object LoginRoute

@Serializable
private data object ArtistSelectionRoute

@Serializable
private data object HomeRoute

@Serializable
private data object SearchRoute

@Serializable
private data object SettingsRoute

@Serializable
private data object MoodDetailRoute

@Serializable
private data object MoodPlaylistDetailRoute

/**
 * Actividad principal de Zune Music (`@AndroidEntryPoint`):
 * - Activa diseño edge-to-edge y tema reactivo (Claro, Pizarra, AMOLED + 4 acentos).
 * - Solicita permisos en tiempo de ejecución (`READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` y `POST_NOTIFICATIONS`).
 * - Orquesta la navegación completa entre `LoginScreen`, `ArtistSelectionScreen`, `HomeScreen`,
 *   `NowPlayingScreen`, `SearchScreen` y `SettingsScreen`.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ZuneAppRoot()
        }
    }
}

@Composable
private fun ZuneAppRoot(
    onboardingViewModel: OnboardingViewModel = hiltViewModel()
) {
    val prefs by onboardingViewModel.userPreferences.collectAsStateWithLifecycle()
    val artistUiState by onboardingViewModel.artistUiState.collectAsStateWithLifecycle()
    val activeTheme = prefs?.themeMode ?: ZuneThemeMode.LIGHT
    val activeAccent = prefs?.accentColor ?: ZuneAccentColor.MAGENTA

    ZuneTheme(
        themeMode = activeTheme,
        accentColor = activeAccent
    ) {
        val loadedPrefs = prefs
        if (loadedPrefs == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                ZuneLogoMark(size = 80.dp)
            }
            return@ZuneTheme
        }

        val navController = rememberNavController()
        val startDestination: Any = when {
            loadedPrefs.isOfflineMode -> HomeRoute
            loadedPrefs.hasPersistedYouTubeSession && !loadedPrefs.onboardingCompleted -> ArtistSelectionRoute
            loadedPrefs.hasPersistedYouTubeSession && loadedPrefs.onboardingCompleted -> HomeRoute
            else -> LoginRoute
        }

        NavHost(
            navController = navController,
            startDestination = startDestination
        ) {
            composable<LoginRoute> {
                ForceSystemBarIcons(useLightIcons = true)
                LoginScreen(
                    onGoogleSessionCaptured = { session ->
                        onboardingViewModel.onGoogleSessionCaptured(session) {
                            val destination: Any = if (loadedPrefs.onboardingCompleted) {
                                HomeRoute
                            } else {
                                ArtistSelectionRoute
                            }
                            navController.navigate(destination) {
                                popUpTo(LoginRoute) { inclusive = true }
                            }
                        }
                    },
                    onEnterOfflineMode = {
                        onboardingViewModel.onEnterOfflineMode {
                            navController.navigate(HomeRoute) {
                                popUpTo(LoginRoute) { inclusive = true }
                            }
                        }
                    }
                )
            }

            composable<ArtistSelectionRoute> {
                // Exclusivo para inicio de sesión online (YouTube Music / Google) sin onboarding previo
                LaunchedEffect(
                    loadedPrefs.hasPersistedYouTubeSession,
                    loadedPrefs.isOfflineMode,
                    loadedPrefs.onboardingCompleted
                ) {
                    when {
                        loadedPrefs.isOfflineMode ||
                            (loadedPrefs.hasPersistedYouTubeSession && loadedPrefs.onboardingCompleted) -> {
                            navController.navigate(HomeRoute) {
                                popUpTo(ArtistSelectionRoute) { inclusive = true }
                            }
                        }
                        !loadedPrefs.hasPersistedYouTubeSession -> {
                            navController.navigate(LoginRoute) {
                                popUpTo(ArtistSelectionRoute) { inclusive = true }
                            }
                        }
                        else -> {
                            onboardingViewModel.ensureOnlineCatalogEnriched()
                        }
                    }
                }

                if (loadedPrefs.hasPersistedYouTubeSession && !loadedPrefs.isOfflineMode && !loadedPrefs.onboardingCompleted) {
                    ForceSystemBarIcons(useLightIcons = ZuneTheme.colors.isDark)
                    ArtistSelectionScreen(
                        uiState = artistUiState,
                        onSearchQueryChange = onboardingViewModel::onSearchQueryChanged,
                        onToggleArtist = onboardingViewModel::toggleArtistSelection,
                        onContinueClick = {
                            onboardingViewModel.saveSelectedArtistsAndContinue {
                                navController.navigate(HomeRoute) {
                                    popUpTo(ArtistSelectionRoute) { inclusive = true }
                                }
                            }
                        }
                    )
                }
            }

            composable<HomeRoute> {
                val zuneViewModel: ZuneViewModel = hiltViewModel()
                val homeUiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                val spectrumState by zuneViewModel.spectrumState.collectAsStateWithLifecycle()
                val audioOutputState by zuneViewModel.audioOutputState.collectAsStateWithLifecycle()
                val lyricsState by zuneViewModel.lyricsState.collectAsStateWithLifecycle()
                var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }

                // Solicitud de permisos en tiempo de ejecución: audio local + notificaciones del servicio Media3
                RequestZuneRuntimePermissions(
                    onAudioPermissionResult = zuneViewModel::onAudioPermissionResult
                )

                ForceSystemBarIcons(
                    useLightIcons = isNowPlayingOpen || ZuneTheme.colors.isDark
                )

                Box(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(
                        uiState = homeUiState,
                        preferences = homePrefs,
                        onSelectTab = zuneViewModel::selectTab,
                        onPlayTrack = zuneViewModel::playTrack,
                        onPlayHeroSuggestion = zuneViewModel::playHeroSuggestion,
                        onCoverWallTileClick = zuneViewModel::playCoverWallTile,
                        onArtistClick = zuneViewModel::playArtistTopTracks,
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
                        onSelectLocalFilter = zuneViewModel::selectLocalFilter,
                        onRefreshLocalLibrary = zuneViewModel::refreshLocalLibrary,
                        onDownloadTrackOffline = zuneViewModel::downloadTrackOffline,
                        onDeleteDownloadedTrack = zuneViewModel::deleteDownloadedTrack,
                        onTogglePlayPause = zuneViewModel::togglePlayPause,
                        onSkipNext = zuneViewModel::skipToNext,
                        onSkipPrevious = zuneViewModel::skipToPrevious,
                        onOpenNowPlaying = {
                            if (homeUiState.playback.currentTrack != null) {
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
                        onRetryMoodCategories = { zuneViewModel.loadMoodCategories(forceRefresh = true) }
                    )

                    AnimatedVisibility(
                        visible = isNowPlayingOpen && homeUiState.playback.currentTrack != null,
                        enter = slideInVertically(
                            animationSpec = tween(durationMillis = 320),
                            initialOffsetY = { it }
                        ) + fadeIn(animationSpec = tween(durationMillis = 220)),
                        exit = slideOutVertically(
                            animationSpec = tween(durationMillis = 260),
                            targetOffsetY = { it }
                        ) + fadeOut(animationSpec = tween(durationMillis = 180))
                    ) {
                        NowPlayingScreen(
                            playback = homeUiState.playback,
                            spectrum = spectrumState,
                            audioOutputState = audioOutputState,
                            lyricsState = lyricsState,
                            preferences = homePrefs,
                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                            onSkipPrevious = zuneViewModel::skipToPrevious,
                            onSkipNext = zuneViewModel::skipToNext,
                            onSeekTo = zuneViewModel::seekTo,
                            onToggleShuffle = zuneViewModel::toggleShuffle,
                            onCycleRepeatMode = zuneViewModel::cycleRepeatMode,
                            onToggleFavorite = zuneViewModel::toggleFavorite,
                            onSelectQueueIndex = zuneViewModel::playFromQueue,
                            onRemoveQueueIndex = zuneViewModel::removeFromQueue,
                            onDismiss = { isNowPlayingOpen = false },
                            onRequestLyricsRefresh = zuneViewModel::refreshActiveTrackLyrics,
                            playlists = homeUiState.playlists,
                            onEnqueueTrack = zuneViewModel::enqueueTrack,
                            onPlayNextTrack = zuneViewModel::playNextTrack,
                            onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                            onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                            onStartCastDiscovery = zuneViewModel::startCastDiscovery,
                            onStopCastDiscovery = zuneViewModel::stopCastDiscovery,
                            onSelectCastRoute = zuneViewModel::selectCastRoute,
                            onDisconnectCast = zuneViewModel::disconnectCast
                        )
                    }
                }
            }

            composable<SearchRoute> { backStackEntry ->
                ForceSystemBarIcons(useLightIcons = ZuneTheme.colors.isDark)
                val homeEntry = remember(backStackEntry) {
                    navController.getBackStackEntry(HomeRoute)
                }
                val zuneViewModel: ZuneViewModel = hiltViewModel(homeEntry)
                val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()

                SearchScreen(
                    query = uiState.searchQuery,
                    selectedFilter = uiState.searchFilter,
                    isSearching = uiState.isSearching,
                    results = uiState.searchResults,
                    quickSuggestions = uiState.artists,
                    activeTrackId = uiState.playback.currentTrack?.id,
                    isPlaying = uiState.playback.isPlaying,
                    isOfflineMode = homePrefs.isOfflineMode,
                    swipeRightAction = homePrefs.swipeRightAction,
                    swipeLeftAction = homePrefs.swipeLeftAction,
                    playlists = uiState.playlists,
                    statusMessage = uiState.statusMessage,
                    onQueryChange = zuneViewModel::onSearchQueryChanged,
                    onSelectFilter = zuneViewModel::onSearchFilterChanged,
                    onPlayTrack = zuneViewModel::playTrack,
                    onEnqueueTrack = zuneViewModel::enqueueTrack,
                    onPlayNextTrack = zuneViewModel::playNextTrack,
                    onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                    onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                    onDownloadOffline = zuneViewModel::downloadTrackOffline,
                    onToggleFavorite = zuneViewModel::toggleFavorite,
                    onNotifyMessage = zuneViewModel::notifyStatusMessage,
                    onClearStatusMessage = zuneViewModel::clearStatusMessage,
                    onBack = { navController.popBackStack() }
                )
            }

            composable<SettingsRoute> { backStackEntry ->
                ForceSystemBarIcons(useLightIcons = ZuneTheme.colors.isDark)
                val homeEntry = remember(backStackEntry) {
                    navController.getBackStackEntry(HomeRoute)
                }
                val zuneViewModel: ZuneViewModel = hiltViewModel(homeEntry)
                val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()

                SettingsScreen(
                    preferences = homePrefs,
                    callbacks = SettingsCallbacks(
                        onBack = { navController.popBackStack() },
                        onAccountAction = {
                            zuneViewModel.resetSession {
                                navController.navigate(LoginRoute) {
                                    popUpTo(HomeRoute) { inclusive = true }
                                }
                            }
                        },
                        onSetOfflineMode = zuneViewModel::setOfflineMode,
                        onSetAccentColor = zuneViewModel::setAccentColor,
                        onSetThemeMode = zuneViewModel::setThemeMode,
                        onSetCoverGradient = zuneViewModel::setCoverGradientEnabled,
                        onSetReactiveVisualizer = zuneViewModel::setReactiveVisualizerEnabled,
                        onSetCrossfadeSeconds = zuneViewModel::setCrossfadeSeconds,
                        onSetAudioQuality = zuneViewModel::setAudioQuality,
                        onSetGaplessPlayback = zuneViewModel::setGaplessPlayback,
                        onSetSyncedLyrics = zuneViewModel::setSyncedLyricsEnabled,
                        onSetLyricsAnimationStyle = zuneViewModel::setLyricsAnimationStyle,
                        onSetFloatingLyrics = zuneViewModel::setFloatingLyricsEnabled,
                        onSetLyricsTranslation = zuneViewModel::setLyricsTranslationEnabled,
                        onSetLyricsRomanization = zuneViewModel::setLyricsRomanizationEnabled,
                        onSetCanvasVisuals = zuneViewModel::setCanvasVisualsEnabled,
                        onSetShowPlayerTopBar = zuneViewModel::setShowPlayerTopBar,
                        onSetShowPlayerBottomBar = zuneViewModel::setShowPlayerBottomBar,
                        onSetSwipeRightAction = zuneViewModel::setSwipeRightAction,
                        onSetSwipeLeftAction = zuneViewModel::setSwipeLeftAction,
                        onSetSwipeDownToDismiss = zuneViewModel::setSwipeDownToDismissPlayer,
                        onSetSwipeUpToOpen = zuneViewModel::setSwipeUpMiniPlayerToOpen,
                        onSetMiniPlayerSwipeGestures = zuneViewModel::setMiniPlayerSwipeGesturesEnabled
                    )
                )
            }

            composable<MoodDetailRoute> { backStackEntry ->
                val homeEntry = remember(backStackEntry) {
                    navController.getBackStackEntry(HomeRoute)
                }
                val zuneViewModel: ZuneViewModel = hiltViewModel(homeEntry)
                val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                val moodDetailState by zuneViewModel.moodDetailState.collectAsStateWithLifecycle()
                val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                val spectrumState by zuneViewModel.spectrumState.collectAsStateWithLifecycle()
                val audioOutputState by zuneViewModel.audioOutputState.collectAsStateWithLifecycle()
                val lyricsState by zuneViewModel.lyricsState.collectAsStateWithLifecycle()
                var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }

                ForceSystemBarIcons(useLightIcons = isNowPlayingOpen || ZuneTheme.colors.isDark)

                Box(modifier = Modifier.fillMaxSize()) {
                    MoodCategoryDetailScreen(
                        state = moodDetailState,
                        playback = uiState.playback,
                        preferences = homePrefs,
                        onNavigateBack = { navController.popBackStack() },
                        onRetry = zuneViewModel::retryMoodCategory,
                        onPlaylistClick = { playlist ->
                            zuneViewModel.openMoodPlaylist(playlist)
                            navController.navigate(MoodPlaylistDetailRoute) {
                                launchSingleTop = true
                            }
                        },
                        onOpenNowPlaying = {
                            if (uiState.playback.currentTrack != null) {
                                isNowPlayingOpen = true
                            }
                        },
                        onTogglePlayPause = zuneViewModel::togglePlayPause,
                        onSkipNext = zuneViewModel::skipToNext,
                        onSkipPrevious = zuneViewModel::skipToPrevious
                    )

                    AnimatedVisibility(
                        visible = isNowPlayingOpen && uiState.playback.currentTrack != null,
                        enter = slideInVertically(
                            animationSpec = tween(durationMillis = 320),
                            initialOffsetY = { it }
                        ) + fadeIn(animationSpec = tween(durationMillis = 220)),
                        exit = slideOutVertically(
                            animationSpec = tween(durationMillis = 260),
                            targetOffsetY = { it }
                        ) + fadeOut(animationSpec = tween(durationMillis = 180))
                    ) {
                        NowPlayingScreen(
                            playback = uiState.playback,
                            spectrum = spectrumState,
                            audioOutputState = audioOutputState,
                            lyricsState = lyricsState,
                            preferences = homePrefs,
                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                            onSkipPrevious = zuneViewModel::skipToPrevious,
                            onSkipNext = zuneViewModel::skipToNext,
                            onSeekTo = zuneViewModel::seekTo,
                            onToggleShuffle = zuneViewModel::toggleShuffle,
                            onCycleRepeatMode = zuneViewModel::cycleRepeatMode,
                            onToggleFavorite = zuneViewModel::toggleFavorite,
                            onSelectQueueIndex = zuneViewModel::playFromQueue,
                            onRemoveQueueIndex = zuneViewModel::removeFromQueue,
                            onDismiss = { isNowPlayingOpen = false },
                            onRequestLyricsRefresh = zuneViewModel::refreshActiveTrackLyrics,
                            playlists = uiState.playlists,
                            onEnqueueTrack = zuneViewModel::enqueueTrack,
                            onPlayNextTrack = zuneViewModel::playNextTrack,
                            onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                            onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                            onStartCastDiscovery = zuneViewModel::startCastDiscovery,
                            onStopCastDiscovery = zuneViewModel::stopCastDiscovery,
                            onSelectCastRoute = zuneViewModel::selectCastRoute,
                            onDisconnectCast = zuneViewModel::disconnectCast
                        )
                    }
                }
            }

            composable<MoodPlaylistDetailRoute> { backStackEntry ->
                val homeEntry = remember(backStackEntry) {
                    navController.getBackStackEntry(HomeRoute)
                }
                val zuneViewModel: ZuneViewModel = hiltViewModel(homeEntry)
                val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                val playlistState by zuneViewModel.moodPlaylistDetailState.collectAsStateWithLifecycle()
                val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                val spectrumState by zuneViewModel.spectrumState.collectAsStateWithLifecycle()
                val audioOutputState by zuneViewModel.audioOutputState.collectAsStateWithLifecycle()
                val lyricsState by zuneViewModel.lyricsState.collectAsStateWithLifecycle()
                var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }

                ForceSystemBarIcons(useLightIcons = isNowPlayingOpen || ZuneTheme.colors.isDark)

                Box(modifier = Modifier.fillMaxSize()) {
                    MoodPlaylistDetailScreen(
                        state = playlistState,
                        playback = uiState.playback,
                        preferences = homePrefs,
                        playlists = uiState.playlists,
                        statusMessage = uiState.statusMessage,
                        onNavigateBack = { navController.popBackStack() },
                        onRetry = zuneViewModel::retryMoodPlaylist,
                        onPlayTrack = zuneViewModel::playTrack,
                        onEnqueueTrack = zuneViewModel::enqueueTrack,
                        onEnqueueAllTracks = zuneViewModel::enqueueTracks,
                        onPlayNextTrack = zuneViewModel::playNextTrack,
                        onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                        onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                        onDownloadTrackOffline = zuneViewModel::downloadTrackOffline,
                        onToggleFavorite = zuneViewModel::toggleFavorite,
                        onNotifyMessage = zuneViewModel::notifyStatusMessage,
                        onClearStatusMessage = zuneViewModel::clearStatusMessage,
                        onOpenNowPlaying = {
                            if (uiState.playback.currentTrack != null) {
                                isNowPlayingOpen = true
                            }
                        },
                        onTogglePlayPause = zuneViewModel::togglePlayPause,
                        onSkipNext = zuneViewModel::skipToNext,
                        onSkipPrevious = zuneViewModel::skipToPrevious
                    )

                    AnimatedVisibility(
                        visible = isNowPlayingOpen && uiState.playback.currentTrack != null,
                        enter = slideInVertically(
                            animationSpec = tween(durationMillis = 320),
                            initialOffsetY = { it }
                        ) + fadeIn(animationSpec = tween(durationMillis = 220)),
                        exit = slideOutVertically(
                            animationSpec = tween(durationMillis = 260),
                            targetOffsetY = { it }
                        ) + fadeOut(animationSpec = tween(durationMillis = 180))
                    ) {
                        NowPlayingScreen(
                            playback = uiState.playback,
                            spectrum = spectrumState,
                            audioOutputState = audioOutputState,
                            lyricsState = lyricsState,
                            preferences = homePrefs,
                            onTogglePlayPause = zuneViewModel::togglePlayPause,
                            onSkipPrevious = zuneViewModel::skipToPrevious,
                            onSkipNext = zuneViewModel::skipToNext,
                            onSeekTo = zuneViewModel::seekTo,
                            onToggleShuffle = zuneViewModel::toggleShuffle,
                            onCycleRepeatMode = zuneViewModel::cycleRepeatMode,
                            onToggleFavorite = zuneViewModel::toggleFavorite,
                            onSelectQueueIndex = zuneViewModel::playFromQueue,
                            onRemoveQueueIndex = zuneViewModel::removeFromQueue,
                            onDismiss = { isNowPlayingOpen = false },
                            onRequestLyricsRefresh = zuneViewModel::refreshActiveTrackLyrics,
                            playlists = uiState.playlists,
                            onEnqueueTrack = zuneViewModel::enqueueTrack,
                            onPlayNextTrack = zuneViewModel::playNextTrack,
                            onAddTrackToPlaylist = zuneViewModel::addTrackToPlaylist,
                            onCreateHybridPlaylist = zuneViewModel::createHybridPlaylist,
                            onStartCastDiscovery = zuneViewModel::startCastDiscovery,
                            onStopCastDiscovery = zuneViewModel::stopCastDiscovery,
                            onSelectCastRoute = zuneViewModel::selectCastRoute,
                            onDisconnectCast = zuneViewModel::disconnectCast
                        )
                    }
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
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !useLightIcons
            controller.isAppearanceLightNavigationBars = !useLightIcons
        }
    }
}
