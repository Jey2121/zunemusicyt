package com.example.ui.home

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.R
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodMoment
import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import com.example.playback.LocalPlaybackPositionFlow
import com.example.ui.collection.CollectionCategory
import com.example.ui.collection.CollectionTabContent
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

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
    onSelectLocalFilter: (LocalLibraryFilter) -> Unit,
    onRefreshLocalLibrary: () -> Unit,
    onDownloadTrackOffline: (Track) -> Unit,
    onDeleteDownloadedTrack: (Track) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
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
    onOpenCollectionCategory: (CollectionCategory) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showCreatePlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var pendingTrackForPlaylist by remember { mutableStateOf<Track?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    LaunchedEffect(preferences.isOfflineMode, uiState.selectedTab) {
        if (preferences.isOfflineMode && uiState.selectedTab == HomeTab.MOMENTOS) {
            onSelectTab(HomeTab.MUSIC)
        }
    }

    val activeTab = if (preferences.isOfflineMode && uiState.selectedTab == HomeTab.MOMENTOS) {
        HomeTab.MUSIC
    } else {
        uiState.selectedTab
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
        uiState.allOfflineEntries,
        uiState.recentlyPlayed,
        uiState.mostPlayedTracks,
        uiState.activeMoodTracks
    ) {
        (uiState.allOfflineEntries.map { it.track } +
            uiState.recentlyPlayed +
            uiState.mostPlayedTracks +
            uiState.activeMoodTracks).distinctBy { it.id }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            uiState.playback.currentTrack?.let { activeTrack ->
                FloatingZuneMiniPlayer(
                    track = activeTrack,
                    playback = uiState.playback,
                    swipeUpEnabled = preferences.swipeUpMiniPlayerToOpen,
                    horizontalSwipeEnabled = preferences.miniPlayerSwipeGesturesEnabled,
                    onOpenNowPlaying = onOpenNowPlaying,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious
                )
            }
        }
    ) { innerPadding ->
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
                        isViewportVisible = isHeroVisible,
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
                                isOfflineMode = preferences.isOfflineMode,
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
                        item(key = "recently_played_section", contentType = "recent_carousel") {
                            val effectiveRecentTracks = remember(
                                uiState.recentlyPlayed,
                                uiState.allOfflineEntries
                            ) {
                                uiState.recentlyPlayed
                                    .ifEmpty { uiState.allOfflineEntries.map { it.track }.take(15) }
                                    .filter(::isIndividualRecentTrack)
                            }
                            RecentlyPlayedSection(
                                tracks = effectiveRecentTracks,
                                activeTrackId = uiState.playback.currentTrack?.id,
                                isPlaying = uiState.playback.isPlaying,
                                isLoading = uiState.isLoadingFeed && effectiveRecentTracks.isEmpty(),
                                isLocalOnlyMode = preferences.isOfflineMode,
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

                        item(key = "most_played_spacer", contentType = "spacer") {
                            Spacer(modifier = Modifier.height(24.dp))
                        }

                        item(key = "most_played_section", contentType = "most_played_columns") {
                            val effectiveMostPlayed = remember(
                                uiState.mostPlayedTracks,
                                uiState.allOfflineEntries,
                                preferences.isOfflineMode
                            ) {
                                val primary = uiState.mostPlayedTracks.filter(::isIndividualRecentTrack)
                                if (primary.isNotEmpty() || !preferences.isOfflineMode) {
                                    primary
                                } else {
                                    uiState.allOfflineEntries
                                        .map { it.track }
                                        .filter(::isIndividualRecentTrack)
                                        .take(18)
                                }
                            }
                            MostPlayedRegionalSection(
                                tracks = effectiveMostPlayed,
                                activeTrackId = uiState.playback.currentTrack?.id,
                                isPlaying = uiState.playback.isPlaying,
                                isLoading = (uiState.isLoadingMostPlayed || uiState.isLoadingFeed) && effectiveMostPlayed.isEmpty(),
                                isOfflineMode = preferences.isOfflineMode,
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
                            val displayedArtists = remember(uiState.artists) {
                                uiState.artists.ifEmpty { DEFAULT_FALLBACK_HOME_ARTISTS }
                            }
                            HomeArtistsSection(
                                artists = displayedArtists,
                                onArtistClick = onArtistClick
                            )
                        }
                    }

                    HomeTab.MOMENTOS -> {
                        item(key = "moments_tab", contentType = "moments_tab") {
                            MomentsTabContent(
                                moods = uiState.moodMoments,
                                isLoadingCategories = uiState.isLoadingMoodCategories,
                                categoriesError = uiState.moodCategoriesError,
                                onMoodClick = onMoodClick,
                                onRetryCategories = onRetryMoodCategories
                            )
                        }
                    }

                    HomeTab.PLAYLISTS -> {
                        item(key = "collection_tab", contentType = "collection_tab") {
                            CollectionTabContent(
                                uiState = uiState,
                                isOfflineMode = preferences.isOfflineMode,
                                onOpenCategory = onOpenCollectionCategory
                            )
                        }
                    }

                    HomeTab.LOCAL -> {
                        item(key = "local_tab", contentType = "local_tab") {
                            LocalTabContent(
                                entries = uiState.filteredOfflineEntries,
                                totalDeviceCount = uiState.localTracks.size,
                                totalDownloadCount = uiState.downloadedEntries.size,
                                selectedFilter = uiState.localFilter,
                                hasAudioPermission = uiState.hasAudioPermission,
                                activeTrackId = uiState.playback.currentTrack?.id,
                                isPlaying = uiState.playback.isPlaying,
                                swipeRightAction = preferences.swipeRightAction,
                                swipeLeftAction = preferences.swipeLeftAction,
                                onSelectFilter = onSelectLocalFilter,
                                onRefreshClick = onRefreshLocalLibrary,
                                onRequestPermission = { permissionLauncher.launch(audioPermission) },
                                onPlayTrack = onPlayTrack,
                                onEnqueueTrack = onEnqueueTrack,
                                onPlayNextTrack = onPlayNextTrack,
                                onRequestAddToPlaylist = { track -> pendingTrackForPlaylist = track },
                                onToggleFavorite = onToggleFavorite,
                                onDeleteDownload = onDeleteDownloadedTrack,
                                onNotifyMessage = onNotifyMessage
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
            playlists = uiState.playlists,
            onSelectPlaylist = { playlist -> onAddTrackToPlaylist(playlist, targetTrack) },
            onCreateNewPlaylist = { showCreatePlaylistSheet = true },
            onDismiss = { pendingTrackForPlaylist = null }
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
    isOfflineMode: Boolean,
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
        if (!isOfflineMode) {
            HomePillChip(
                label = stringResource(R.string.home_tab_moments),
                selected = selectedTab == HomeTab.MOMENTOS,
                onClick = { onSelectTab(HomeTab.MOMENTOS) },
                testTag = "home_tab_momentos"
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
    val activeFill = ZuneTheme.colors.accentColor.deepColor
    val inactiveFill = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val containerColor by animateColorAsState(
        targetValue = if (selected) activeFill else inactiveFill,
        animationSpec = animConfig.scaledTween(180),
        label = "home_pill_chip_bg"
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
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
                color = labelColor
            )
        }
    }
}

private fun isIndividualRecentTrack(track: Track): Boolean {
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
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }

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

    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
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
            if (!track.artworkUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(track.artworkUri)
                        .crossfade(true)
                        .build(),
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Botón sutil de opciones en esquina superior derecha
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                        .testTag("recent_card_menu_${track.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = stringResource(R.string.content_desc_more_options),
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }

                TrackOptionsDropdownMenu(
                    expanded = menuExpanded,
                    track = track,
                    onDismiss = { menuExpanded = false },
                    onPlayNow = onClick,
                    onEnqueue = onEnqueue,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    onDownloadOffline = onDownloadOffline,
                    onToggleFavorite = onToggleFavorite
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
    val shimmerAlpha = if (animConfig.enabled) {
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
        items(3) {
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
            key = { colIndex -> columnKey(colIndex, columns[colIndex]) },
            modifier = Modifier.fillMaxWidth()
        ) { colIndex ->
            columnContent(colIndex, columns[colIndex])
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
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }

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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MOST_PLAYED_ROW_MIN_HEIGHT)
            .clip(RoundedCornerShape(16.dp))
            .background(rowBackground)
            .clickable(onClick = onClick)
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
            if (!track.artworkUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(track.artworkUri)
                        .crossfade(true)
                        .build(),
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

        Box {
            IconButton(
                onClick = { menuExpanded = true },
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

            TrackOptionsDropdownMenu(
                expanded = menuExpanded,
                track = track,
                onDismiss = { menuExpanded = false },
                onPlayNow = onClick,
                onEnqueue = onEnqueue,
                onPlayNext = onPlayNext,
                onAddToPlaylist = onAddToPlaylist,
                onDownloadOffline = onDownloadOffline,
                onToggleFavorite = onToggleFavorite
            )
        }
    }
}

@Composable
private fun MostPlayedSkeletonColumns() {
    val animConfig = LocalAnimationConfig.current
    val shimmerAlpha = if (animConfig.enabled) {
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
private fun TrackOptionsDropdownMenu(
    expanded: Boolean,
    track: Track,
    onDismiss: () -> Unit,
    onPlayNow: () -> Unit,
    onEnqueue: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadOffline: (() -> Unit)?,
    onToggleFavorite: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.home_menu_play_now)) },
            onClick = {
                onDismiss()
                onPlayNow()
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.home_menu_add_queue)) },
            onClick = {
                onDismiss()
                onEnqueue()
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.settings_swipe_action_play_next)) },
            onClick = {
                onDismiss()
                onPlayNext()
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.home_menu_add_to_playlist)) },
            leadingIcon = {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
            },
            onClick = {
                onDismiss()
                onAddToPlaylist()
            }
        )
        if (onDownloadOffline != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_menu_download_offline)) },
                onClick = {
                    onDismiss()
                    onDownloadOffline()
                }
            )
        }
        DropdownMenuItem(
            text = {
                Text(
                    if (track.isFavorite) "★ ${stringResource(R.string.home_menu_favorite)}"
                    else stringResource(R.string.home_menu_favorite)
                )
            },
            onClick = {
                onDismiss()
                onToggleFavorite()
            }
        )
    }
}

@Composable
private fun HomeArtistsSection(
    artists: List<HomeArtistItem>,
    onArtistClick: (HomeArtistItem) -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_artists_section"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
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
                val initials = remember(artist.name) {
                    artist.name
                        .split(" ")
                        .filter { it.isNotBlank() }
                        .take(2)
                        .joinToString("") { it.first().uppercaseChar().toString() }
                        .ifEmpty { "Z" }
                }
                val fallbackBrush = remember(artist.accentHex) {
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF1D1423),
                            Color(artist.accentHex).copy(alpha = 0.80f),
                            Color(0xFF120B16)
                        )
                    )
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
                            color = Color.White.copy(alpha = 0.92f)
                        )
                        if (!artist.avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(artist.avatarUrl)
                                    .crossfade(true)
                                    .build(),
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

@Composable
internal fun FloatingZuneMiniPlayer(
    track: Track,
    playback: PlaybackUiState,
    swipeUpEnabled: Boolean,
    horizontalSwipeEnabled: Boolean = true,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val zuneColors = ZuneTheme.colors
    val surfaceColor = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFFF7F5F8)
    }

    val latestOnOpenNowPlaying by rememberUpdatedState(onOpenNowPlaying)
    val latestOnSkipNext by rememberUpdatedState(onSkipNext)
    val latestOnSkipPrevious by rememberUpdatedState(onSkipPrevious)
    val latestAnimConfig by rememberUpdatedState(LocalAnimationConfig.current)

    // Estado de arrastre síncrono sin lanzar corrutinas por evento táctil (seguimiento 1:1)
    var miniDragOffsetY by remember { mutableFloatStateOf(0f) }
    var miniDragOffsetX by remember { mutableFloatStateOf(0f) }
    var settleJobY by remember { mutableStateOf<Job?>(null) }
    var settleJobX by remember { mutableStateOf<Job?>(null) }

    val swipeUpThresholdPx = with(density) { 36.dp.toPx() }
    val maxMiniLiftPx = with(density) { 58.dp.toPx() }
    val swipeUpVelocityPx = with(density) { 480.dp.toPx() }
    val swipeHorizontalThresholdPx = with(density) { 54.dp.toPx() }
    val maxHorizontalDragPx = with(density) { 88.dp.toPx() }
    val swipeHorizontalVelocityPx = with(density) { 520.dp.toPx() }

    LaunchedEffect(swipeUpEnabled) {
        if (!swipeUpEnabled && miniDragOffsetY != 0f) {
            settleJobY?.cancel()
            miniDragOffsetY = 0f
        }
    }

    LaunchedEffect(horizontalSwipeEnabled) {
        if (!horizontalSwipeEnabled && miniDragOffsetX != 0f) {
            settleJobX?.cancel()
            miniDragOffsetX = 0f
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
                                dampingRatio = Spring.DampingRatioMediumBouncy,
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

    val animateBackX: () -> Unit = remember {
        {
            val start = miniDragOffsetX
            if (start != 0f) {
                settleJobX?.cancel()
                settleJobX = coroutineScope.launch {
                    val cfg = latestAnimConfig
                    if (!cfg.enabled) {
                        miniDragOffsetX = 0f
                    } else {
                        animate(
                            initialValue = start,
                            targetValue = 0f,
                            animationSpec = cfg.scaledSpring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        ) { value, _ ->
                            miniDragOffsetX = value
                        }
                    }
                }
            }
        }
    }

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
                .graphicsLayer {
                    val ty = if (swipeUpEnabled) miniDragOffsetY else 0f
                    val tx = if (horizontalSwipeEnabled) miniDragOffsetX else 0f
                    translationY = ty
                    translationX = tx
                    if (horizontalSwipeEnabled && tx != 0f) {
                        val dragProgress = (abs(tx) / maxHorizontalDragPx).coerceIn(0f, 1f)
                        alpha = 1f - (dragProgress * 0.12f)
                    }
                }
                .clip(RoundedCornerShape(18.dp))
                .clickable(
                    onClickLabel = stringResource(R.string.content_desc_open_now_playing),
                    onClick = onOpenNowPlaying
                )
                .then(
                    if (swipeUpEnabled || horizontalSwipeEnabled) {
                        // Detector único con bloqueo direccional y VelocityTracker: elimina conflictos
                        // entre gestos verticales (abrir reproductor) y horizontales (siguiente/anterior).
                        Modifier.pointerInput(swipeUpEnabled, horizontalSwipeEnabled) {
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val velocityTracker = VelocityTracker()
                                velocityTracker.addPosition(down.uptimeMillis, down.position)

                                var totalDx = 0f
                                var totalDy = 0f
                                var lockedAxis = 0 // 0 = libre, 1 = vertical, 2 = horizontal
                                var triggeredUp = false
                                var thresholdTickTriggered = false

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break

                                    val delta = change.positionChange()
                                    if (delta == Offset.Zero) continue
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)

                                    if (lockedAxis == 0) {
                                        totalDx += delta.x
                                        totalDy += delta.y
                                        val absX = abs(totalDx)
                                        val absY = abs(totalDy)
                                        if (swipeUpEnabled && totalDy < -touchSlop && absY >= absX * 0.85f) {
                                            lockedAxis = 1
                                            settleJobY?.cancel()
                                        } else if (horizontalSwipeEnabled && absX > touchSlop && absX > absY) {
                                            lockedAxis = 2
                                            settleJobX?.cancel()
                                        }
                                    }

                                    when (lockedAxis) {
                                        1 -> {
                                            change.consume()
                                            val nextY = (miniDragOffsetY + delta.y * 0.82f)
                                                .coerceIn(-maxMiniLiftPx, 0f)
                                            miniDragOffsetY = nextY
                                            if (!triggeredUp && nextY <= -swipeUpThresholdPx) {
                                                triggeredUp = true
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                latestOnOpenNowPlaying()
                                            }
                                        }
                                        2 -> {
                                            change.consume()
                                            val resistance = if (abs(miniDragOffsetX) >= swipeHorizontalThresholdPx) {
                                                0.32f
                                            } else {
                                                0.76f
                                            }
                                            val nextX = (miniDragOffsetX + delta.x * resistance)
                                                .coerceIn(-maxHorizontalDragPx, maxHorizontalDragPx)
                                            miniDragOffsetX = nextX
                                            if (!thresholdTickTriggered && abs(nextX) >= swipeHorizontalThresholdPx) {
                                                thresholdTickTriggered = true
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    }
                                }

                                val velocity = velocityTracker.calculateVelocity()
                                when (lockedAxis) {
                                    1 -> {
                                        if (!triggeredUp && (
                                                miniDragOffsetY <= -swipeUpThresholdPx * 0.72f ||
                                                    (miniDragOffsetY < -8f && velocity.y <= -swipeUpVelocityPx)
                                                )
                                        ) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            latestOnOpenNowPlaying()
                                        }
                                        animateBackY()
                                    }
                                    2 -> {
                                        val finalOffset = miniDragOffsetX
                                        when {
                                            finalOffset <= -swipeHorizontalThresholdPx ||
                                                (finalOffset < -16f && velocity.x <= -swipeHorizontalVelocityPx) -> {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                latestOnSkipNext()
                                            }
                                            finalOffset >= swipeHorizontalThresholdPx ||
                                                (finalOffset > 16f && velocity.x >= swipeHorizontalVelocityPx) -> {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                latestOnSkipPrevious()
                                            }
                                        }
                                        animateBackX()
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                )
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
                        .padding(start = 12.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(11.dp))
                    ) {
                        EditorialArtworkCanvas(
                            styleIndex = 0,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (!track.artworkUri.isNullOrBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(track.artworkUri)
                                    .size(160)
                                    .crossfade(120)
                                    .build(),
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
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
                            if (playback.isBuffering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(
                                        if (playback.isPlaying) R.string.content_desc_pause else R.string.content_desc_play
                                    ),
                                    tint = Color.White,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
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
    val positionMs by LocalPlaybackPositionFlow.current.collectAsStateWithLifecycle()
    val progressFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        val displayedFraction = if (progressFraction > 0f) progressFraction else 0.04f
        Box(
            modifier = Modifier
                .fillMaxWidth(displayedFraction)
                .fillMaxHeight()
                .background(accentBrush)
        )
    }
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
