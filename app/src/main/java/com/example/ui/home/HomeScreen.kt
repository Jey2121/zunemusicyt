package com.example.ui.home

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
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
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode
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
    onSelectLocalFilter: (LocalLibraryFilter) -> Unit,
    onRefreshLocalLibrary: () -> Unit,
    onDownloadTrackOffline: (Track) -> Unit,
    onDeleteDownloadedTrack: (Track) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onAudioPermissionResult: (Boolean) -> Unit,
    onClearStatusMessage: () -> Unit,
    onRetryRecentlyPlayed: () -> Unit = onRefreshLocalLibrary,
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
        uiState.activeMoodTracks
    ) {
        (uiState.allOfflineEntries.map { it.track } +
            uiState.recentlyPlayed +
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
                    onOpenNowPlaying = onOpenNowPlaying,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(
                    bottom = innerPadding.calculateBottomPadding() + 18.dp
                )
            ) {
                // 1 y 2. Carrusel Hero automático + Header flotante + Bloque "Tu música" y Chips (intactos)
                item(key = "hero_and_editorial") {
                    HomeHeroCarousel(
                        slides = uiState.heroSlides,
                        onSearchClick = onOpenSearch,
                        onSettingsClick = onOpenSettings,
                        onPlaySuggestion = onPlayHeroSuggestion,
                        onCoverWallTileClick = onCoverWallTileClick,
                        editorialFooterOverlay = {
                            EditorialHeaderAndChips(
                                selectedTab = activeTab,
                                isOfflineMode = preferences.isOfflineMode,
                                onSelectTab = onSelectTab
                            )
                        }
                    )
                }

                item(key = "editorial_divider") {
                    HorizontalDivider(
                        modifier = Modifier.padding(top = 12.dp, bottom = 14.dp),
                        thickness = 0.75.dp,
                        color = ZuneTheme.colors.hairlineDivider.copy(alpha = 0.75f)
                    )
                }

                // Contenido dinámico según la pestaña activa
                when (activeTab) {
                    HomeTab.MUSIC -> {
                        item(key = "recently_played_section") {
                            val effectiveRecentTracks = remember(
                                uiState.recentlyPlayed,
                                uiState.allOfflineEntries
                            ) {
                                uiState.recentlyPlayed.ifEmpty {
                                    uiState.allOfflineEntries.map { it.track }.take(15)
                                }
                            }
                            RecentlyPlayedSection(
                                tracks = effectiveRecentTracks,
                                activeTrackId = uiState.playback.currentTrack?.id,
                                isPlaying = uiState.playback.isPlaying,
                                isLoading = uiState.isLoadingFeed && effectiveRecentTracks.isEmpty(),
                                isLocalOnlyMode = preferences.isOfflineMode || !preferences.isSignedIn,
                                hasAudioPermission = uiState.hasAudioPermission,
                                onTrackClick = { track -> onPlayTrack(track, effectiveRecentTracks) },
                                onEnqueueTrack = onEnqueueTrack,
                                onAddToPlaylist = { track -> pendingTrackForPlaylist = track },
                                onDownloadOffline = onDownloadTrackOffline,
                                onToggleFavorite = onToggleFavorite,
                                onRequestAudioPermission = { permissionLauncher.launch(audioPermission) },
                                onRetryLoad = onRetryRecentlyPlayed
                            )
                        }

                        item(key = "section_spacer") {
                            Spacer(modifier = Modifier.height(22.dp))
                        }

                        item(key = "artists_section") {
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
                        item(key = "moments_tab") {
                            MomentsTabContent(
                                moods = uiState.moodMoments,
                                loadingMoodId = uiState.loadingMoodId,
                                activeMoodTitle = uiState.activeMoodTitle,
                                activeMoodTracks = uiState.activeMoodTracks,
                                activeTrackId = uiState.playback.currentTrack?.id,
                                isPlaying = uiState.playback.isPlaying,
                                onMoodClick = onMoodClick,
                                onPlayMoodTrack = onPlayTrack,
                                onRequestAddToPlaylist = { track -> pendingTrackForPlaylist = track },
                                onDownloadOffline = onDownloadTrackOffline
                            )
                        }
                    }

                    HomeTab.PLAYLISTS -> {
                        item(key = "playlists_tab") {
                            PlaylistsTabContent(
                                playlists = uiState.playlists,
                                preferences = preferences,
                                activeTrackId = uiState.playback.currentTrack?.id,
                                isPlaying = uiState.playback.isPlaying,
                                onOpenCreateDialog = { showCreatePlaylistSheet = true },
                                onPlayPlaylist = onPlayPlaylist,
                                onPlayTrackFromPlaylist = { track, playlist ->
                                    onPlayTrack(track, playlist.tracks)
                                },
                                onRemoveTrackFromPlaylist = onRemoveTrackFromPlaylist,
                                onDeletePlaylist = onDeletePlaylist
                            )
                        }
                    }

                    HomeTab.LOCAL -> {
                        item(key = "local_tab") {
                            LocalTabContent(
                                entries = uiState.filteredOfflineEntries,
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
                                onDeleteDownload = onDeleteDownloadedTrack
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
private fun EditorialHeaderAndChips(
    selectedTab: HomeTab,
    isOfflineMode: Boolean,
    onSelectTab: (HomeTab) -> Unit
) {
    val zuneColors = ZuneTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 4.dp),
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

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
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
}

@Composable
private fun HomePillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val activeFill = Color(0xFFB8006D)
    val inactiveFill = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    Surface(
        modifier = Modifier
            .height(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = CircleShape,
        color = if (selected) activeFill else inactiveFill,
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
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
            )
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
    onAddToPlaylist: (Track) -> Unit,
    onDownloadOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRetryLoad: () -> Unit
) {
    val columns = remember(tracks) { tracks.chunked(3) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_recently_played_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val columnWidth = (maxWidth * 0.84f).coerceIn(272.dp, 360.dp)
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = columns,
                            key = { colIndex, columnTracks ->
                                "col_${colIndex}_${columnTracks.joinToString("_") { it.id }}"
                            }
                        ) { colIndex, columnTracks ->
                            Column(
                                modifier = Modifier.width(columnWidth),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                columnTracks.forEachIndexed { rowIndex, track ->
                                    val isCurrent = track.id == activeTrackId
                                    RecentTrackRow(
                                        track = track,
                                        fallbackStyleIndex = colIndex * 3 + rowIndex,
                                        isActive = isCurrent,
                                        isPlaying = isCurrent && isPlaying,
                                        onClick = { onTrackClick(track) },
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
    }
}

@Composable
private fun RecentlyPlayedSkeletonCarousel() {
    val transition = rememberInfiniteTransition(label = "recent_skeleton_pulse")
    val shimmerAlpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.62f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recent_skeleton_alpha"
    )
    val placeholderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = shimmerAlpha)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val columnWidth = (maxWidth * 0.84f).coerceIn(272.dp, 360.dp)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("home_recently_played_loading"),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false
        ) {
            items(2) {
                Column(
                    modifier = Modifier.width(columnWidth),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    repeat(3) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(placeholderColor)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.68f)
                                        .height(14.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(placeholderColor)
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.48f)
                                        .height(11.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(placeholderColor)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(11.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(placeholderColor)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentTrackRow(
    track: Track,
    fallbackStyleIndex: Int,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onEnqueue: () -> Unit,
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(rowBackground)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = if (isActive) 14.dp else 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("recent_track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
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
                fontSize = 15.sp,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${track.artist} · ${track.album}",
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 12.5.sp,
                color = zuneColors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isActive) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedZuneEqualizer(isPlaying = isPlaying)
                Text(
                    text = track.formattedDuration,
                    fontFamily = ZuneMonoFontFamily,
                    fontSize = 12.5.sp,
                    color = zuneColors.mutedMeta
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.formattedDuration,
                    fontFamily = ZuneMonoFontFamily,
                    fontSize = 12.5.sp,
                    color = zuneColors.mutedMeta
                )
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.content_desc_more_options),
                            tint = zuneColors.mutedMeta,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_menu_play_now)) },
                            onClick = {
                                menuExpanded = false
                                onClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_menu_add_queue)) },
                            onClick = {
                                menuExpanded = false
                                onEnqueue()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_menu_add_to_playlist)) },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            }
                        )
                        if (onDownloadOffline != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.home_menu_download_offline)) },
                                onClick = {
                                    menuExpanded = false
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
                                menuExpanded = false
                                onToggleFavorite()
                            }
                        )
                    }
                }
            }
        }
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
                key = { _, artist -> artist.id }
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
private fun FloatingZuneMiniPlayer(
    track: Track,
    playback: PlaybackUiState,
    swipeUpEnabled: Boolean,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val zuneColors = ZuneTheme.colors
    val progressFraction = playback.progress.coerceIn(0f, 1f)
    val surfaceColor = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFFF7F5F8)
    }

    val miniDragOffsetY = remember { Animatable(0f) }
    val swipeUpThresholdPx = with(density) { 40.dp.toPx() }
    val maxMiniLiftPx = with(density) { 58.dp.toPx() }

    LaunchedEffect(swipeUpEnabled) {
        if (!swipeUpEnabled && miniDragOffsetY.value != 0f) {
            miniDragOffsetY.snapTo(0f)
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
                    translationY = if (swipeUpEnabled) miniDragOffsetY.value else 0f
                }
                .clip(RoundedCornerShape(18.dp))
                .clickable(
                    onClickLabel = stringResource(R.string.content_desc_open_now_playing),
                    onClick = onOpenNowPlaying
                )
                .then(
                    if (swipeUpEnabled) {
                        Modifier.pointerInput(swipeUpEnabled, onOpenNowPlaying) {
                            var triggeredInGesture = false
                            detectVerticalDragGestures(
                                onDragStart = {
                                    triggeredInGesture = false
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    val next = (miniDragOffsetY.value + dragAmount * 0.75f)
                                        .coerceIn(-maxMiniLiftPx, 0f)
                                    if (next < 0f) {
                                        change.consume()
                                    }
                                    coroutineScope.launch {
                                        miniDragOffsetY.snapTo(next)
                                    }
                                    if (!triggeredInGesture && next <= -swipeUpThresholdPx) {
                                        triggeredInGesture = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onOpenNowPlaying()
                                        coroutineScope.launch {
                                            miniDragOffsetY.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMedium
                                                )
                                            )
                                        }
                                    }
                                },
                                onDragEnd = {
                                    if (!triggeredInGesture && miniDragOffsetY.value <= -swipeUpThresholdPx * 0.8f) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onOpenNowPlaying()
                                    }
                                    coroutineScope.launch {
                                        miniDragOffsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                },
                                onDragCancel = {
                                    coroutineScope.launch {
                                        miniDragOffsetY.animateTo(0f)
                                    }
                                }
                            )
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
                            .background(zuneColors.accentHorizontalGradient)
                    )
                }
            }
        }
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
