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
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.HybridPlaylist
import com.example.playback.LocalPlaybackPositionFlow
import com.example.playback.LocalSpectrumFlow
import com.example.ui.collection.CollectionCategory
import com.example.ui.collection.CollectionDetailScreen
import com.example.ui.home.HomeScreen
import com.example.ui.home.PlaybackUiState
import com.example.ui.home.ZuneViewModel
import com.example.ui.moods.MoodCategoryDetailScreen
import com.example.ui.moods.MoodPlaylistDetailScreen
import com.example.ui.nowplaying.NowPlayingScreen
import com.example.ui.onboarding.GoogleYtMusicWebViewOverlay
import com.example.ui.onboarding.buildGoogleSignInUrl
import com.example.ui.search.ArtistDetailScreen
import com.example.ui.search.SearchScreen
import com.example.ui.settings.SettingsCallbacks
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode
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

@Immutable
private data class ZuneThemePrefs(
    val themeMode: ZuneThemeMode = ZuneThemeMode.LIGHT,
    val accentColor: ZuneAccentColor = ZuneAccentColor.MAGENTA,
    val animationsEnabled: Boolean = true,
    val animationSpeedMultiplier: Float = 1.0f
)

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
    zuneViewModel: ZuneViewModel = hiltViewModel()
) {
    // Observamos únicamente los 4 campos de tema/animación para que cualquier otro ajuste
    // (calidad de audio, letras, cuenta, etc.) nunca recomponga el árbol completo de ZuneTheme.
    val themePrefsFlow = remember(zuneViewModel) {
        zuneViewModel.userPreferences
            .map { prefs ->
                ZuneThemePrefs(
                    themeMode = prefs.themeMode,
                    accentColor = prefs.accentColor,
                    animationsEnabled = prefs.animationsEnabled,
                    animationSpeedMultiplier = prefs.animationSpeedMultiplier
                )
            }
            .distinctUntilChanged()
    }
    val initialThemePrefs = remember(zuneViewModel) {
        val current = zuneViewModel.userPreferences.value
        ZuneThemePrefs(
            themeMode = current.themeMode,
            accentColor = current.accentColor,
            animationsEnabled = current.animationsEnabled,
            animationSpeedMultiplier = current.animationSpeedMultiplier
        )
    }
    val themePrefs by themePrefsFlow.collectAsStateWithLifecycle(initialValue = initialThemePrefs)

    ZuneTheme(
        themeMode = themePrefs.themeMode,
        accentColor = themePrefs.accentColor,
        animationsEnabled = themePrefs.animationsEnabled,
        animationSpeedMultiplier = themePrefs.animationSpeedMultiplier
    ) {
        // Proveemos las referencias estables de los StateFlows de alta frecuencia sin colectarlos aquí.
        CompositionLocalProvider(
            LocalPlaybackPositionFlow provides zuneViewModel.playbackPositionMs,
            LocalSpectrumFlow provides zuneViewModel.spectrumState
        ) {
            val navController = rememberNavController()

            NavHost(
                navController = navController,
                startDestination = HomeRoute
            ) {
                composable<HomeRoute> {
                    val homeUiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                    val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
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
                            onRetryMostPlayed = zuneViewModel::retryLoadMostPlayed,
                            onRetryMoodCategories = { zuneViewModel.loadMoodCategories(forceRefresh = true) },
                            onOpenCollectionCategory = { category ->
                                navController.navigate(CollectionDetailRoute(category)) {
                                    launchSingleTop = true
                                }
                            }
                        )

                        ZuneNowPlayingHostOverlay(
                            visible = isNowPlayingOpen && homeUiState.playback.currentTrack != null,
                            zuneViewModel = zuneViewModel,
                            playback = homeUiState.playback,
                            playlists = homeUiState.playlists,
                            preferences = homePrefs,
                            onDismiss = { isNowPlayingOpen = false }
                        )
                    }
                }

                composable<SearchRoute> {
                    val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                    val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                    var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }

                    ForceSystemBarIcons(useLightIcons = isNowPlayingOpen || ZuneTheme.colors.isDark)

                    Box(modifier = Modifier.fillMaxSize()) {
                        SearchScreen(
                            query = uiState.searchQuery,
                            selectedFilter = uiState.searchFilter,
                            isSearching = uiState.isSearching,
                            songResults = uiState.searchResults,
                            remotePlaylistResults = uiState.searchRemotePlaylists,
                            localPlaylistResults = uiState.searchLocalPlaylists,
                            artistResults = uiState.searchArtists,
                            localTrackResults = uiState.searchLocalResults,
                            quickSuggestions = uiState.artists,
                            playback = uiState.playback,
                            swipeUpMiniPlayerEnabled = homePrefs.swipeUpMiniPlayerToOpen,
                            isOfflineMode = homePrefs.isOfflineMode,
                            swipeRightAction = homePrefs.swipeRightAction,
                            swipeLeftAction = homePrefs.swipeLeftAction,
                            playlists = uiState.playlists,
                            statusMessage = uiState.statusMessage,
                            onQueryChange = zuneViewModel::onSearchQueryChanged,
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
                            onBack = { navController.popBackStack() }
                        )

                        ZuneNowPlayingHostOverlay(
                            visible = isNowPlayingOpen && uiState.playback.currentTrack != null,
                            zuneViewModel = zuneViewModel,
                            playback = uiState.playback,
                            playlists = uiState.playlists,
                            preferences = homePrefs,
                            onDismiss = { isNowPlayingOpen = false }
                        )
                    }
                }

                composable<ArtistDetailRoute> {
                    val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                    val artistState by zuneViewModel.artistDetailState.collectAsStateWithLifecycle()
                    val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                    var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }

                    ForceSystemBarIcons(useLightIcons = isNowPlayingOpen || ZuneTheme.colors.isDark)

                    Box(modifier = Modifier.fillMaxSize()) {
                        ArtistDetailScreen(
                            state = artistState,
                            playback = uiState.playback,
                            swipeUpMiniPlayerEnabled = homePrefs.swipeUpMiniPlayerToOpen,
                            swipeRightAction = homePrefs.swipeRightAction,
                            swipeLeftAction = homePrefs.swipeLeftAction,
                            playlists = uiState.playlists,
                            statusMessage = uiState.statusMessage,
                            onNavigateBack = { navController.popBackStack() },
                            onRetry = zuneViewModel::retryArtistDetail,
                            onPlayTrack = zuneViewModel::playTrack,
                            onOpenPlaylist = { playlist ->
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

                        ZuneNowPlayingHostOverlay(
                            visible = isNowPlayingOpen && uiState.playback.currentTrack != null,
                            zuneViewModel = zuneViewModel,
                            playback = uiState.playback,
                            playlists = uiState.playlists,
                            preferences = homePrefs,
                            onDismiss = { isNowPlayingOpen = false }
                        )
                    }
                }

                composable<SettingsRoute> {
                    val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                    var activeAuthUrl by rememberSaveable { mutableStateOf<String?>(null) }

                    ForceSystemBarIcons(useLightIcons = activeAuthUrl != null || ZuneTheme.colors.isDark)

                    Box(modifier = Modifier.fillMaxSize()) {
                        SettingsScreen(
                            preferences = homePrefs,
                            callbacks = SettingsCallbacks(
                                onBack = { navController.popBackStack() },
                                onSignIn = {
                                    activeAuthUrl = buildGoogleSignInUrl()
                                },
                                onSwitchAccount = {
                                    zuneViewModel.prepareAccountSwitch {
                                        activeAuthUrl = buildGoogleSignInUrl(forceAccountPicker = true)
                                    }
                                },
                                onSignOut = {
                                    zuneViewModel.signOutAccount()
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
                                onSetAnimationsEnabled = zuneViewModel::setAnimationsEnabled,
                                onSetAnimationSpeedMultiplier = zuneViewModel::setAnimationSpeedMultiplier,
                                onSetFloatingLyrics = zuneViewModel::setFloatingLyricsEnabled,
                                onSetCanvasVisuals = zuneViewModel::setCanvasVisualsEnabled,
                                onSetShowPlayerTopBar = zuneViewModel::setShowPlayerTopBar,
                                onSetShowPlayerBottomBar = zuneViewModel::setShowPlayerBottomBar,
                                onSetSwipeRightAction = zuneViewModel::setSwipeRightAction,
                                onSetSwipeLeftAction = zuneViewModel::setSwipeLeftAction,
                                onSetSwipeDownToDismiss = zuneViewModel::setSwipeDownToDismissPlayer,
                                onSetSwipeUpToOpen = zuneViewModel::setSwipeUpMiniPlayerToOpen
                            )
                        )

                        activeAuthUrl?.let { authUrl ->
                            GoogleYtMusicWebViewOverlay(
                                initialUrl = authUrl,
                                onDismiss = { activeAuthUrl = null },
                                onSessionCaptured = { session ->
                                    zuneViewModel.saveCapturedGoogleSession(session) {
                                        activeAuthUrl = null
                                    }
                                }
                            )
                        }
                    }
                }

                composable<MoodDetailRoute> {
                    val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                    val moodDetailState by zuneViewModel.moodDetailState.collectAsStateWithLifecycle()
                    val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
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

                        ZuneNowPlayingHostOverlay(
                            visible = isNowPlayingOpen && uiState.playback.currentTrack != null,
                            zuneViewModel = zuneViewModel,
                            playback = uiState.playback,
                            playlists = uiState.playlists,
                            preferences = homePrefs,
                            onDismiss = { isNowPlayingOpen = false }
                        )
                    }
                }

                composable<MoodPlaylistDetailRoute> {
                    val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                    val playlistState by zuneViewModel.moodPlaylistDetailState.collectAsStateWithLifecycle()
                    val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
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

                        ZuneNowPlayingHostOverlay(
                            visible = isNowPlayingOpen && uiState.playback.currentTrack != null,
                            zuneViewModel = zuneViewModel,
                            playback = uiState.playback,
                            playlists = uiState.playlists,
                            preferences = homePrefs,
                            onDismiss = { isNowPlayingOpen = false }
                        )
                    }
                }

                composable<CollectionDetailRoute> { backStackEntry ->
                    val route = backStackEntry.toRoute<CollectionDetailRoute>()
                    val uiState by zuneViewModel.uiState.collectAsStateWithLifecycle()
                    val homePrefs by zuneViewModel.userPreferences.collectAsStateWithLifecycle()
                    var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }

                    ForceSystemBarIcons(useLightIcons = isNowPlayingOpen || ZuneTheme.colors.isDark)

                    Box(modifier = Modifier.fillMaxSize()) {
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
                            onDownloadTrackOffline = zuneViewModel::downloadTrackOffline,
                            onToggleFavorite = zuneViewModel::toggleFavorite,
                            onArtistClick = zuneViewModel::playArtistTopTracks,
                            onMoodClick = { mood ->
                                zuneViewModel.openMoodCategory(mood)
                                navController.navigate(MoodDetailRoute) {
                                    launchSingleTop = true
                                }
                            },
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

                        ZuneNowPlayingHostOverlay(
                            visible = isNowPlayingOpen && uiState.playback.currentTrack != null,
                            zuneViewModel = zuneViewModel,
                            playback = uiState.playback,
                            playlists = uiState.playlists,
                            preferences = homePrefs,
                            onDismiss = { isNowPlayingOpen = false }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Contenedor diferido del reproductor expandido: únicamente colecta `audioOutputState` y `lyricsState`
 * mientras el reproductor está visible, evitando trabajo y recomposiciones cuando el usuario navega
 * por Home, Búsqueda, Momentos o Colección.
 */
@Composable
private fun ZuneNowPlayingHostOverlay(
    visible: Boolean,
    zuneViewModel: ZuneViewModel,
    playback: PlaybackUiState,
    playlists: List<HybridPlaylist>,
    preferences: ZuneUserPreferences,
    onDismiss: () -> Unit
) {
    val animConfig = LocalAnimationConfig.current
    AnimatedVisibility(
        visible = visible,
        enter = if (animConfig.enabled) {
            slideInVertically(
                animationSpec = animConfig.scaledTween(320),
                initialOffsetY = { it }
            ) + fadeIn(animationSpec = animConfig.scaledTween(220))
        } else {
            EnterTransition.None
        },
        exit = if (animConfig.enabled) {
            slideOutVertically(
                animationSpec = animConfig.scaledTween(260),
                targetOffsetY = { it }
            ) + fadeOut(animationSpec = animConfig.scaledTween(180))
        } else {
            ExitTransition.None
        }
    ) {
        val audioOutputState by zuneViewModel.audioOutputState.collectAsStateWithLifecycle()
        val lyricsState by zuneViewModel.lyricsState.collectAsStateWithLifecycle()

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
            onDismiss = onDismiss,
            onRequestLyricsRefresh = zuneViewModel::refreshActiveTrackLyrics,
            playlists = playlists,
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
