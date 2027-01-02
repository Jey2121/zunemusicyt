package com.example.ui.skins

import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.example.R
import com.example.audio.AudioOutputDeviceInfo
import com.example.audio.AudioOutputState
import com.example.audio.AudioOutputType
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.domain.model.Track
import com.example.playback.LocalPlaybackPositionFlow
import com.example.ui.components.LocalTrackOptionsOpener
import com.example.ui.components.PodcastAudioVideoToggle
import com.example.ui.components.PodcastVideoSurface
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.LyricsUiState
import com.example.ui.home.PlaybackUiState
import com.example.ui.home.ZuneRepeatMode
import com.example.ui.nowplaying.AudioOutputSheet
import com.example.ui.nowplaying.ZuneSyncedLyricsPanel
import com.example.ui.nowplaying.audioOutputCompactIconFor
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.ZuneBodyFontFamily
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Acciones adicionales del menú de tres puntos del reproductor Noche Verde,
 * delegadas directamente al [com.example.ui.home.ZuneViewModel] existente.
 */
@Immutable
data class NocheVerdePlayerMenuState(
    val isDownloaded: Boolean = false,
    val isDownloading: Boolean = false,
    val onShareTrack: (Track) -> Unit = {},
    val onDownloadTrack: (Track) -> Unit = {},
    val onDeleteDownload: (Track) -> Unit = {},
    val onAddToPlaylistClick: (Track) -> Unit = {}
)

/**
 * Reproductor a pantalla completa del skin Noche Verde:
 * portada edge-to-edge, degradado inferior, título/artista/favorito, progreso arrastrable,
 * transporte (aleatorio, anterior, play/pausa blanco circular, siguiente, repetir o controles de podcast),
 * salida de audio, cola y menú de tres puntos con letras, compartir, descargar y demás opciones.
 */
@Composable
fun NocheVerdeNowPlayingScreen(
    playback: PlaybackUiState,
    audioOutputState: AudioOutputState,
    lyricsState: LyricsUiState,
    preferences: ZuneUserPreferences,
    menuState: NocheVerdePlayerMenuState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (fromIndex: Int, toIndex: Int, toShufflePosition: Int?) -> Unit = { _, _, _ -> },
    onDismiss: () -> Unit,
    onRequestLyricsRefresh: (Boolean) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onStartCastDiscovery: () -> Unit,
    onStopCastDiscovery: () -> Unit,
    onSelectOutputDevice: (AudioOutputDeviceInfo) -> Unit,
    onSelectCastRoute: (String) -> Unit,
    onDisconnectCast: () -> Unit,
    onSkipBackward15s: () -> Unit,
    onSkipForward30s: () -> Unit,
    onCyclePlaybackSpeed: () -> Unit,
    onSetPodcastVideoMode: (Boolean) -> Unit = {},
    onAttachVideoTextureView: (TextureView) -> Unit = {},
    onClearVideoTextureView: (TextureView) -> Unit = {},
    onSetPodcastVideoForeground: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val track = playback.currentTrack ?: return
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val animConfig = LocalAnimationConfig.current
    val openTrackOptions = LocalTrackOptionsOpener.current

    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showAudioOutputSheet by rememberSaveable { mutableStateOf(false) }
    var showMoreMenuSheet by rememberSaveable { mutableStateOf(false) }
    var showLyricsOverlay by remember { mutableStateOf(false) }
    var showDeleteDownloadConfirm by remember(track.id) { mutableStateOf(false) }

    val latestOnRequestLyricsRefresh by rememberUpdatedState(onRequestLyricsRefresh)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestSwipeDownEnabled by rememberUpdatedState(preferences.swipeDownToDismissPlayer)

    LaunchedEffect(preferences.syncedLyricsEnabled, track.isPodcastEpisode) {
        if (!preferences.syncedLyricsEnabled || track.isPodcastEpisode) {
            showLyricsOverlay = false
        }
    }

    LaunchedEffect(showLyricsOverlay, track.id, preferences.syncedLyricsEnabled) {
        if (showLyricsOverlay && preferences.syncedLyricsEnabled && !track.isPodcastEpisode) {
            val hasLoadedForTrack = lyricsState.trackId == track.id &&
                (lyricsState.lines.isNotEmpty() || lyricsState.isInstrumental || lyricsState.isLoading)
            if (!hasLoadedForTrack) {
                latestOnRequestLyricsRefresh(true)
            }
        }
    }

    val effectiveLyricsState = remember(lyricsState, track.id) {
        if (lyricsState.trackId == track.id) {
            lyricsState
        } else {
            LyricsUiState(trackId = track.id, isLoading = true)
        }
    }

    BackHandler {
        when {
            showMoreMenuSheet -> showMoreMenuSheet = false
            showLyricsOverlay -> showLyricsOverlay = false
            else -> onDismiss()
        }
    }

    // Gesto vertical deslizar hacia abajo para cerrar (respetando preferencia de gestos)
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var containerHeightPx by remember { mutableFloatStateOf(with(density) { 800.dp.toPx() }) }
    val dismissThresholdPx = with(density) { 112.dp.toPx() }
    val dismissVelocityPx = with(density) { 680.dp.toPx() }
    val velocityTracker = remember { VelocityTracker() }

    LaunchedEffect(preferences.swipeDownToDismissPlayer) {
        if (!preferences.swipeDownToDismissPlayer && dragOffsetY != 0f) {
            settleJob?.cancel()
            dragOffsetY = 0f
        }
    }

    val effectiveOutputDevice = remember(
        audioOutputState,
        playback.isRemotePlayback,
        playback.activeOutputLabel
    ) {
        if (playback.isRemotePlayback && audioOutputState.activeDevice.type != AudioOutputType.CAST) {
            AudioOutputDeviceInfo(
                id = -9901,
                name = playback.activeOutputLabel?.takeIf { it.isNotBlank() } ?: "Cast",
                type = AudioOutputType.CAST,
                isActive = true,
                isRemoteCast = true
            )
        } else {
            audioOutputState.activeDevice
        }
    }

    val isExternalOutputActive = audioOutputState.isCasting ||
        playback.isRemotePlayback ||
        (effectiveOutputDevice.type != AudioOutputType.PHONE &&
            effectiveOutputDevice.type != AudioOutputType.SPEAKER)

    val topScrimBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.Black.copy(alpha = 0.44f),
                0.60f to Color.Black.copy(alpha = 0.14f),
                1.0f to Color.Transparent
            )
        )
    }
    val bottomGradientBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.Transparent,
                0.42f to Color.Transparent,
                0.62f to Color(0x7A121212),
                0.78f to Color(0xCC121212),
                0.90f to Color(0xEB121212),
                1.0f to Color(0xFA121212)
            )
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                if (size.height > 0) containerHeightPx = size.height.toFloat()
            }
            .graphicsLayer {
                translationY = dragOffsetY
            }
            .background(NocheVerdePalette.Background)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = {
                        settleJob?.cancel()
                        velocityTracker.resetTracking()
                    },
                    onVerticalDrag = { change, dragAmount ->
                        if (!latestSwipeDownEnabled || showLyricsOverlay) return@detectVerticalDragGestures
                        val next = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                        if (next > 0f || dragOffsetY > 0f) {
                            velocityTracker.addPointerInputChange(change)
                            change.consume()
                            dragOffsetY = next
                        }
                    },
                    onDragEnd = {
                        if (!latestSwipeDownEnabled || showLyricsOverlay) {
                            dragOffsetY = 0f
                            return@detectVerticalDragGestures
                        }
                        val velocityY = velocityTracker.calculateVelocity().y
                        val shouldDismiss = dragOffsetY >= dismissThresholdPx ||
                            (dragOffsetY >= dismissThresholdPx * 0.35f && velocityY >= dismissVelocityPx)
                        if (shouldDismiss) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            settleJob?.cancel()
                            settleJob = coroutineScope.launch {
                                if (animConfig.enabled) {
                                    animate(
                                        initialValue = dragOffsetY,
                                        targetValue = containerHeightPx,
                                        animationSpec = animConfig.scaledSpring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    ) { value, _ -> dragOffsetY = value }
                                }
                                latestOnDismiss()
                            }
                        } else if (dragOffsetY != 0f) {
                            settleJob?.cancel()
                            settleJob = coroutineScope.launch {
                                if (animConfig.enabled) {
                                    animate(
                                        initialValue = dragOffsetY,
                                        targetValue = 0f,
                                        animationSpec = animConfig.scaledSpring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    ) { value, _ -> dragOffsetY = value }
                                } else {
                                    dragOffsetY = 0f
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        settleJob?.cancel()
                        settleJob = coroutineScope.launch {
                            if (animConfig.enabled) {
                                animate(
                                    initialValue = dragOffsetY,
                                    targetValue = 0f,
                                    animationSpec = animConfig.scaledSpring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                ) { value, _ -> dragOffsetY = value }
                            } else {
                                dragOffsetY = 0f
                            }
                        }
                    }
                )
            }
            .testTag("noche_verde_now_playing_screen")
    ) {
        val lyricsZoneHeight = (maxHeight * 0.50f).coerceIn(240.dp, 460.dp)
        val showPodcastVideoToggle = track.isPodcastEpisode && playback.podcastHasVideo
        val showPodcastVideoSurface = showPodcastVideoToggle && playback.isPodcastVideoMode

        // 1. Portada a pantalla completa edge-to-edge o superficie de video para podcast
        if (showPodcastVideoSurface) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NocheVerdePalette.Background)
                    .statusBarsPadding()
                    .padding(top = 64.dp, bottom = 276.dp, start = 16.dp, end = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                PodcastVideoSurface(
                    aspectRatio = playback.podcastVideoAspectRatio,
                    onAttachTextureView = onAttachVideoTextureView,
                    onClearTextureView = onClearVideoTextureView,
                    onForegroundChanged = onSetPodcastVideoForeground,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                )
            }
        } else {
            NocheVerdeFullBleedArtwork(
                track = track,
                modifier = Modifier.fillMaxSize()
            )

            // 2. Degradado inferior para alto contraste
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bottomGradientBrush)
            )
        }

        // 3. Degradado superior sutil para legibilidad de chevron y menú
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .align(Alignment.TopCenter)
                .background(topScrimBrush)
        )

        // 4. Superposición de letras sincronizadas (activada desde el menú de tres puntos)
        AnimatedVisibility(
            visible = showLyricsOverlay && preferences.syncedLyricsEnabled && !track.isPodcastEpisode,
            enter = if (animConfig.enabled) fadeIn(animConfig.scaledTween(220)) else EnterTransition.None,
            exit = if (animConfig.enabled) fadeOut(animConfig.scaledTween(180)) else ExitTransition.None,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NocheVerdePalette.Background.copy(alpha = 0.84f))
                    .statusBarsPadding()
                    .padding(top = 60.dp, bottom = 260.dp),
                contentAlignment = Alignment.Center
            ) {
                ZuneSyncedLyricsPanel(
                    track = track,
                    lyricsState = effectiveLyricsState,
                    preferences = preferences,
                    zoneHeight = lyricsZoneHeight,
                    onSeekTo = onSeekTo,
                    onRetryLyrics = { latestOnRequestLyricsRefresh(true) }
                )
            }
        }

        // 5. Barra superior minimalista: cerrar (izquierda), Audio/Video opcional (centro) y tres puntos (derecha)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("noche_verde_player_close")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.skin_nv_player_close),
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
            if (showPodcastVideoToggle) {
                PodcastAudioVideoToggle(
                    isVideoMode = playback.isPodcastVideoMode,
                    onSelectVideoMode = onSetPodcastVideoMode
                )
            }
            IconButton(
                onClick = { showMoreMenuSheet = true },
                modifier = Modifier.testTag("noche_verde_player_more")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.skin_nv_player_more_options),
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        // 6. Bloque inferior: título/artista/favorito, progreso, transporte, salida de audio y cola
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Título, artista y corazón favorito
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = track.title,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 23.sp,
                        lineHeight = 28.sp,
                        letterSpacing = (-0.3).sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("now_playing_title")
                    )
                    Text(
                        text = track.artist,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 14.5.sp,
                        lineHeight = 19.sp,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("now_playing_subtitle")
                    )
                }

                IconButton(
                    onClick = { onToggleFavorite(track.id) },
                    modifier = Modifier.testTag("now_playing_favorite_button")
                ) {
                    Icon(
                        imageVector = if (track.isFavorite) {
                            Icons.Rounded.Favorite
                        } else {
                            Icons.Rounded.FavoriteBorder
                        },
                        contentDescription = stringResource(R.string.content_desc_favorite_toggle),
                        tint = if (track.isFavorite) NocheVerdePalette.Accent else Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            // Barra de progreso interactiva arrastrable con tiempo transcurrido y restante
            NocheVerdeInteractiveProgressBar(
                durationMs = playback.durationMs.coerceAtLeast(track.durationMs),
                onSeekTo = onSeekTo
            )

            // Controles de transporte principales (música o podcast)
            if (track.isPodcastEpisode) {
                NocheVerdePodcastTransportControls(
                    playWhenReady = playback.playWhenReady,
                    playbackSpeed = playback.playbackSpeed,
                    onSkipBackward15s = onSkipBackward15s,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipForward30s = onSkipForward30s,
                    onCycleSpeed = onCyclePlaybackSpeed
                )
            } else {
                NocheVerdeTransportControls(
                    playWhenReady = playback.playWhenReady,
                    isShuffleEnabled = playback.isShuffleEnabled,
                    repeatMode = playback.repeatMode,
                    onToggleShuffle = onToggleShuffle,
                    onSkipPrevious = onSkipPrevious,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onCycleRepeatMode = onCycleRepeatMode
                )
            }

            // Fila inferior: salida de audio (izquierda) y cola (derecha)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val outputTint = if (isExternalOutputActive) {
                    NocheVerdePalette.Accent
                } else {
                    Color.White.copy(alpha = 0.78f)
                }
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable { showAudioOutputSheet = true }
                        .padding(horizontal = 6.dp, vertical = 10.dp)
                        .testTag("noche_verde_player_audio_output"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = audioOutputCompactIconFor(effectiveOutputDevice.type),
                        contentDescription = stringResource(R.string.content_desc_audio_output),
                        tint = outputTint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = effectiveOutputDevice.name.ifBlank {
                            stringResource(R.string.skin_nv_player_audio_output)
                        },
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = if (isExternalOutputActive) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 12.5.sp,
                        color = outputTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = { showQueueSheet = true },
                    modifier = Modifier.testTag("now_playing_queue_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = stringResource(R.string.content_desc_queue),
                        tint = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }

    if (showQueueSheet) {
        NocheVerdeQueueSheet(
            queue = playback.queue,
            currentIndex = playback.currentIndex,
            isPlaying = playback.playWhenReady,
            isShuffleEnabled = playback.isShuffleEnabled,
            contextTitle = playback.playbackContextTitle,
            shuffledOrderIndices = playback.shuffledOrderIndices,
            onTogglePlayPause = onTogglePlayPause,
            onToggleShuffle = onToggleShuffle,
            onSelectIndex = onSelectQueueIndex,
            onRemoveIndex = onRemoveQueueIndex,
            onMoveQueueItem = onMoveQueueItem,
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showAudioOutputSheet) {
        AudioOutputSheet(
            outputState = audioOutputState,
            onSelectOutputDevice = onSelectOutputDevice,
            onStartCastDiscovery = onStartCastDiscovery,
            onStopCastDiscovery = onStopCastDiscovery,
            onSelectCastRoute = onSelectCastRoute,
            onDisconnectCast = onDisconnectCast,
            onDismiss = { showAudioOutputSheet = false }
        )
    }

    if (showMoreMenuSheet) {
        NocheVerdePlayerOptionsSheet(
            track = track,
            isLyricsVisible = showLyricsOverlay,
            showLyricsAction = preferences.syncedLyricsEnabled && !track.isPodcastEpisode,
            isDownloaded = menuState.isDownloaded,
            isDownloading = menuState.isDownloading,
            onToggleFavorite = { onToggleFavorite(track.id) },
            onToggleLyrics = {
                showMoreMenuSheet = false
                showLyricsOverlay = !showLyricsOverlay
            },
            onShare = {
                showMoreMenuSheet = false
                menuState.onShareTrack(track)
            },
            onDownloadClick = {
                showMoreMenuSheet = false
                when {
                    menuState.isDownloaded -> showDeleteDownloadConfirm = true
                    track.isRemote && !menuState.isDownloading -> menuState.onDownloadTrack(track)
                }
            },
            onAddToPlaylist = {
                showMoreMenuSheet = false
                menuState.onAddToPlaylistClick(track)
            },
            onPlayNext = {
                showMoreMenuSheet = false
                onPlayNextTrack(track)
            },
            onAddToQueue = {
                showMoreMenuSheet = false
                onEnqueueTrack(track)
            },
            onOpenAudioOutput = {
                showMoreMenuSheet = false
                showAudioOutputSheet = true
            },
            onOpenFullTrackOptions = {
                showMoreMenuSheet = false
                openTrackOptions(track)
            },
            onDismiss = { showMoreMenuSheet = false }
        )
    }

    if (showDeleteDownloadConfirm) {
        NocheVerdeConfirmDialog(
            title = stringResource(R.string.skin_nv_player_download_delete_title),
            message = stringResource(R.string.skin_nv_player_download_delete_body, track.title),
            confirmLabel = stringResource(R.string.skin_nv_player_download_delete_confirm),
            dismissLabel = stringResource(R.string.skin_nv_player_download_delete_cancel),
            isDestructive = true,
            onConfirm = {
                showDeleteDownloadConfirm = false
                menuState.onDeleteDownload(track)
            },
            onDismiss = { showDeleteDownloadConfirm = false }
        )
    }
}

@Composable
private fun NocheVerdeFullBleedArtwork(
    track: Track,
    modifier: Modifier = Modifier
) {
    var hasError by remember(track.id, track.artworkUri) { mutableStateOf(false) }
    BoxWithConstraints(
        modifier = modifier.background(NocheVerdePalette.Background),
        contentAlignment = Alignment.Center
    ) {
        val requestWidth = maxWidth.coerceAtLeast(360.dp)
        val requestHeight = maxHeight.coerceAtLeast(640.dp)
        val artworkRequest = rememberZuneImageRequest(
            data = track.artworkUri,
            width = requestWidth,
            height = requestHeight,
            crossfadeMs = 180,
            reuseMemoryCachePlaceholder = true
        )
        if (artworkRequest != null && !hasError) {
            AsyncImage(
                model = artworkRequest,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Error) {
                        hasError = true
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = track.title,
                tint = NocheVerdePalette.MutedMeta.copy(alpha = 0.4f),
                modifier = Modifier.size(96.dp)
            )
        }
    }
}

@Composable
private fun NocheVerdeInteractiveProgressBar(
    durationMs: Long,
    onSeekTo: (Long) -> Unit
) {
    val positionState = LocalPlaybackPositionFlow.current.collectAsStateWithLifecycle()
    val safeDuration = durationMs.coerceAtLeast(1L)

    val isDraggingState = remember { mutableStateOf(false) }
    val dragFractionState = remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val animConfig = LocalAnimationConfig.current
    val thumbRadiusState = animateDpAsState(
        targetValue = if (isDraggingState.value) 7.dp else 0.dp,
        animationSpec = animConfig.scaledSpring(stiffness = Spring.StiffnessMedium),
        label = "nv_progress_thumb_radius"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_progress_bar"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .onSizeChanged { size ->
                    trackWidthPx = size.width.toFloat().coerceAtLeast(1f)
                }
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        val fraction = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        onSeekTo((fraction * safeDuration).toLong())
                    }
                }
                .pointerInput(safeDuration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragFractionState.floatValue = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                            isDraggingState.value = true
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFractionState.floatValue = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val targetMs = (dragFractionState.floatValue * safeDuration).toLong()
                            isDraggingState.value = false
                            onSeekTo(targetMs)
                        },
                        onDragCancel = {
                            isDraggingState.value = false
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .drawWithCache {
                        val baseHeight = 3.5.dp.toPx()
                        val dragHeight = 5.dp.toPx()
                        val centerY = size.height / 2f
                        val inactiveColor = Color.White.copy(alpha = 0.30f)

                        onDrawBehind {
                            val dragging = isDraggingState.value
                            val trackHeight = if (dragging) dragHeight else baseHeight
                            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                            val trackTop = centerY - trackHeight / 2f
                            val fraction = if (dragging) {
                                dragFractionState.floatValue
                            } else {
                                (positionState.value.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                            }
                            val fillWidth = (size.width * fraction).coerceIn(0f, size.width)
                            val activeColor = if (dragging) NocheVerdePalette.Accent else Color.White

                            drawRoundRect(
                                color = inactiveColor,
                                topLeft = Offset(0f, trackTop),
                                size = Size(size.width, trackHeight),
                                cornerRadius = corner
                            )
                            if (fillWidth > 0f) {
                                drawRoundRect(
                                    color = activeColor,
                                    topLeft = Offset(0f, trackTop),
                                    size = Size(fillWidth, trackHeight),
                                    cornerRadius = corner
                                )
                            }
                            val thumbPx = thumbRadiusState.value.toPx()
                            if (thumbPx > 0.5f) {
                                drawCircle(
                                    color = Color.White,
                                    radius = thumbPx,
                                    center = Offset(
                                        x = fillWidth.coerceIn(thumbPx, (size.width - thumbPx).coerceAtLeast(thumbPx)),
                                        y = centerY
                                    )
                                )
                            }
                        }
                    }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NocheVerdeElapsedTimeText(
                positionState = positionState,
                isDraggingState = isDraggingState,
                dragFractionState = dragFractionState,
                safeDuration = safeDuration
            )
            NocheVerdeRemainingTimeText(
                positionState = positionState,
                isDraggingState = isDraggingState,
                dragFractionState = dragFractionState,
                safeDuration = safeDuration
            )
        }
    }
}

@Composable
private fun NocheVerdeElapsedTimeText(
    positionState: State<Long>,
    isDraggingState: State<Boolean>,
    dragFractionState: FloatState,
    safeDuration: Long
) {
    val formatted by remember(safeDuration) {
        derivedStateOf {
            val ms = if (isDraggingState.value) {
                (dragFractionState.floatValue * safeDuration).toLong()
            } else {
                positionState.value.coerceIn(0L, safeDuration)
            }
            Track.formatDurationMs(ms)
        }
    }
    Text(
        text = formatted,
        fontFamily = ZuneBodyFontFamily,
        fontSize = 11.5.sp,
        color = Color.White.copy(alpha = 0.74f),
        modifier = Modifier.testTag("now_playing_elapsed_time")
    )
}

@Composable
private fun NocheVerdeRemainingTimeText(
    positionState: State<Long>,
    isDraggingState: State<Boolean>,
    dragFractionState: FloatState,
    safeDuration: Long
) {
    val formatted by remember(safeDuration) {
        derivedStateOf {
            val currentMs = if (isDraggingState.value) {
                (dragFractionState.floatValue * safeDuration).toLong()
            } else {
                positionState.value.coerceIn(0L, safeDuration)
            }
            val remainingMs = (safeDuration - currentMs).coerceAtLeast(0L)
            "-${Track.formatDurationMs(remainingMs)}"
        }
    }
    Text(
        text = formatted,
        fontFamily = ZuneBodyFontFamily,
        fontSize = 11.5.sp,
        color = Color.White.copy(alpha = 0.74f),
        modifier = Modifier.testTag("now_playing_total_time")
    )
}

@Composable
private fun NocheVerdeTransportControls(
    playWhenReady: Boolean,
    isShuffleEnabled: Boolean,
    repeatMode: ZuneRepeatMode,
    onToggleShuffle: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onCycleRepeatMode: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_transport_row"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Aleatorio
        IconButton(
            onClick = onToggleShuffle,
            modifier = Modifier.testTag("now_playing_shuffle_button")
        ) {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = stringResource(R.string.skin_nv_player_shuffle),
                    tint = if (isShuffleEnabled) NocheVerdePalette.Accent else Color.White,
                    modifier = Modifier.size(24.dp)
                )
                if (isShuffleEnabled) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 6.dp)
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(NocheVerdePalette.Accent)
                    )
                }
            }
        }

        // Anterior
        IconButton(
            onClick = onSkipPrevious,
            modifier = Modifier.testTag("now_playing_previous_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = stringResource(R.string.skin_nv_player_previous),
                tint = Color.White,
                modifier = Modifier.size(38.dp)
            )
        }

        // Play / Pausa central blanco circular con ícono negro
        Surface(
            onClick = onTogglePlayPause,
            shape = CircleShape,
            color = Color.White,
            shadowElevation = 6.dp,
            modifier = Modifier
                .size(68.dp)
                .testTag("now_playing_play_pause_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (playWhenReady) R.string.content_desc_pause else R.string.content_desc_play
                    ),
                    tint = Color.Black,
                    modifier = Modifier.size(38.dp)
                )
            }
        }

        // Siguiente
        IconButton(
            onClick = onSkipNext,
            modifier = Modifier.testTag("now_playing_next_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = stringResource(R.string.skin_nv_player_next),
                tint = Color.White,
                modifier = Modifier.size(38.dp)
            )
        }

        // Repetir
        val isRepeatActive = repeatMode != ZuneRepeatMode.OFF
        IconButton(
            onClick = onCycleRepeatMode,
            modifier = Modifier.testTag("now_playing_repeat_button")
        ) {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (repeatMode == ZuneRepeatMode.ONE) {
                        Icons.Rounded.RepeatOne
                    } else {
                        Icons.Rounded.Repeat
                    },
                    contentDescription = stringResource(R.string.skin_nv_player_repeat),
                    tint = if (isRepeatActive) NocheVerdePalette.Accent else Color.White,
                    modifier = Modifier.size(24.dp)
                )
                if (isRepeatActive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 6.dp)
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(NocheVerdePalette.Accent)
                    )
                }
            }
        }
    }
}

@Composable
private fun NocheVerdePodcastTransportControls(
    playWhenReady: Boolean,
    playbackSpeed: Float,
    onSkipBackward15s: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipForward30s: () -> Unit,
    onCycleSpeed: () -> Unit
) {
    val formattedSpeed = if (playbackSpeed % 1f == 0f) {
        "${playbackSpeed.toInt()}x"
    } else {
        "${String.format(Locale.US, "%.2f", playbackSpeed).trimEnd('0').trimEnd('.')}x"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_podcast_transport_row"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(50))
                .background(if (playbackSpeed > 1.01f) NocheVerdePalette.Accent else NocheVerdePalette.Pill)
                .clickable(onClick = onCycleSpeed)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("now_playing_podcast_speed_button"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = formattedSpeed,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                color = if (playbackSpeed > 1.01f) NocheVerdePalette.OnAccent else Color.White
            )
        }

        IconButton(
            onClick = onSkipBackward15s,
            modifier = Modifier.testTag("now_playing_replay_15_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Replay,
                    contentDescription = stringResource(R.string.skin_nv_player_rewind_15),
                    tint = Color.White,
                    modifier = Modifier.size(32.dp)
                )
                Text(
                    text = "15",
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.5.sp,
                    color = Color.White,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        Surface(
            onClick = onTogglePlayPause,
            shape = CircleShape,
            color = Color.White,
            shadowElevation = 6.dp,
            modifier = Modifier
                .size(68.dp)
                .testTag("now_playing_play_pause_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (playWhenReady) R.string.content_desc_pause else R.string.content_desc_play
                    ),
                    tint = Color.Black,
                    modifier = Modifier.size(38.dp)
                )
            }
        }

        IconButton(
            onClick = onSkipForward30s,
            modifier = Modifier.testTag("now_playing_forward_30_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Forward30,
                contentDescription = stringResource(R.string.skin_nv_player_forward_30),
                tint = Color.White,
                modifier = Modifier.size(32.dp)
            )
        }

        Spacer(modifier = Modifier.size(48.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NocheVerdePlayerOptionsSheet(
    track: Track,
    isLyricsVisible: Boolean,
    showLyricsAction: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    onToggleFavorite: () -> Unit,
    onToggleLyrics: () -> Unit,
    onShare: () -> Unit,
    onDownloadClick: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onOpenAudioOutput: () -> Unit,
    onOpenFullTrackOptions: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val artworkRequest = rememberZuneImageRequest(data = track.artworkUri, width = 48.dp, height = 48.dp)
    var hasImageError by remember(track.id, track.artworkUri) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = NocheVerdePalette.MiniPlayerSurface,
        contentColor = NocheVerdePalette.OnBackground,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = NocheVerdePalette.MutedMeta.copy(alpha = 0.5f))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
                .testTag("noche_verde_player_options_sheet")
        ) {
            // Cabecera con pista actual
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(NocheVerdePalette.Pill),
                    contentAlignment = Alignment.Center
                ) {
                    if (artworkRequest != null && !hasImageError) {
                        AsyncImage(
                            model = artworkRequest,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            onState = { state ->
                                if (state is AsyncImagePainter.State.Error) hasImageError = true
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
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = track.title,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.5.sp,
                        color = NocheVerdePalette.OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.sp,
                        color = NocheVerdePalette.MutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (track.isFavorite) {
                            Icons.Rounded.Favorite
                        } else {
                            Icons.Rounded.FavoriteBorder
                        },
                        contentDescription = stringResource(R.string.content_desc_favorite_toggle),
                        tint = if (track.isFavorite) NocheVerdePalette.Accent else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = NocheVerdePalette.Divider)

            Spacer(modifier = Modifier.height(6.dp))

            if (showLyricsAction) {
                NocheVerdeOptionRow(
                    icon = Icons.Rounded.Lyrics,
                    label = stringResource(
                        if (isLyricsVisible) R.string.skin_nv_player_lyrics_hide else R.string.skin_nv_player_lyrics_show
                    ),
                    accentTint = if (isLyricsVisible) NocheVerdePalette.Accent else Color.White,
                    testTag = "noche_verde_menu_lyrics",
                    onClick = onToggleLyrics
                )
            }

            NocheVerdeOptionRow(
                icon = Icons.Rounded.Share,
                label = stringResource(R.string.skin_nv_player_share),
                testTag = "noche_verde_menu_share",
                onClick = onShare
            )

            val downloadLabel = when {
                isDownloading -> stringResource(R.string.skin_nv_player_downloading)
                track.isLocal && !isDownloaded -> stringResource(R.string.skin_nv_player_local_saved)
                isDownloaded -> stringResource(R.string.skin_nv_player_downloaded)
                else -> stringResource(R.string.skin_nv_player_download)
            }
            val downloadIcon = when {
                track.isLocal && !isDownloaded -> Icons.Rounded.OfflinePin
                isDownloaded -> Icons.Rounded.DownloadDone
                else -> Icons.Rounded.Download
            }
            val downloadTint = if (isDownloaded || track.isLocal) NocheVerdePalette.Accent else Color.White
            NocheVerdeOptionRow(
                icon = downloadIcon,
                label = downloadLabel,
                accentTint = downloadTint,
                isLoading = isDownloading,
                enabled = isDownloaded || (track.isRemote && !isDownloading),
                testTag = "noche_verde_menu_download",
                onClick = onDownloadClick
            )

            NocheVerdeOptionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = stringResource(R.string.skin_nv_player_add_to_playlist),
                testTag = "noche_verde_menu_add_playlist",
                onClick = onAddToPlaylist
            )

            NocheVerdeOptionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                label = stringResource(R.string.skin_nv_player_play_next),
                testTag = "noche_verde_menu_play_next",
                onClick = onPlayNext
            )

            NocheVerdeOptionRow(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = stringResource(R.string.skin_nv_player_add_to_queue),
                testTag = "noche_verde_menu_add_queue",
                onClick = onAddToQueue
            )

            NocheVerdeOptionRow(
                icon = Icons.Rounded.Tune,
                label = stringResource(R.string.skin_nv_player_audio_output),
                testTag = "noche_verde_menu_audio_output",
                onClick = onOpenAudioOutput
            )

            NocheVerdeOptionRow(
                icon = Icons.Rounded.MoreHoriz,
                label = stringResource(R.string.skin_nv_player_more_track_actions),
                testTag = "noche_verde_menu_more_track_actions",
                onClick = onOpenFullTrackOptions
            )
        }
    }
}

@Composable
private fun NocheVerdeOptionRow(
    icon: ImageVector,
    label: String,
    accentTint: Color = Color.White,
    isLoading: Boolean = false,
    enabled: Boolean = true,
    testTag: String,
    onClick: () -> Unit
) {
    val contentAlpha = if (enabled || isLoading) 1f else 0.55f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = NocheVerdePalette.Accent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(22.dp)
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentTint.copy(alpha = contentAlpha),
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = label,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
            color = NocheVerdePalette.OnBackground.copy(alpha = contentAlpha),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
