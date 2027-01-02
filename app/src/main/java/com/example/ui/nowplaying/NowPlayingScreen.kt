package com.example.ui.nowplaying

import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapTo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.example.R
import com.example.audio.AudioOutputDeviceInfo
import com.example.audio.AudioOutputState
import com.example.ui.components.PodcastAudioVideoToggle
import com.example.ui.components.PodcastVideoSurface
import com.example.ui.components.rememberZuneImageRequest
import com.example.audio.AudioOutputType
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.HybridPlaylist
import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import com.example.playback.LocalPlaybackPositionFlow
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.home.LyricsUiState
import com.example.ui.home.PlaybackUiState
import com.example.ui.home.ZuneRepeatMode
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.LocalNowPlayingAnimatedVisibilityScope
import com.example.ui.theme.LocalNowPlayingSharedScopeTag
import com.example.ui.theme.LocalSharedTransitionScope
import com.example.ui.theme.ZuneAnimationConfig
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneEditorialTitleFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.nowPlayingSharedArtworkKey
import com.example.ui.theme.sharedArtworkBoundsTransform
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlin.math.abs

private enum class NowPlayingSheetAnchor {
    Expanded,
    Dismissed
}

private data class DismissProgressSnapshot(
    val settledValue: NowPlayingSheetAnchor,
    val targetValue: NowPlayingSheetAnchor,
    val offset: Float
)

/**
 * Pantalla de Reproducción a pantalla completa (`NowPlayingScreen`) con estética editorial Zune:
 * 1. Carátula limpia edge-to-edge en la mitad superior con fundido suave hacia el fondo y
 *    **sin botones en las esquinas superiores** (se cierra deslizando hacia abajo o con gesto Atrás).
 * 2. Metadatos en tipografía Thin + corazón circular + barra de progreso interactiva con gradiente Zune
 *    (`#EC008C` -> `#F7941D`) y tiempos monospace.
 * 3. Controles de transporte (Aleatorio, Anterior, Play/Pausa con gradiente y sombra, Siguiente, Repetir)
 *    + píldora de salida de audio (`AudioManager`) + botón circular de Cola.
 * 4. Visualizador reactivo estilo Zune ([ZuneReactiveVisualizer]) en el borde inferior conectado a Media3.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun NowPlayingScreen(
    playback: PlaybackUiState,
    audioOutputState: AudioOutputState,
    lyricsState: LyricsUiState = LyricsUiState(),
    preferences: ZuneUserPreferences = ZuneUserPreferences(),
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onDismiss: () -> Unit,
    onRequestLyricsRefresh: (Boolean) -> Unit = {},
    playlists: List<HybridPlaylist> = emptyList(),
    onEnqueueTrack: (Track) -> Unit = {},
    onPlayNextTrack: (Track) -> Unit = {},
    onAddTrackToPlaylist: (HybridPlaylist, Track) -> Unit = { _, _ -> },
    onCreateHybridPlaylist: (name: String, description: String, tracks: List<Track>) -> Unit = { _, _, _ -> },
    onStartCastDiscovery: () -> Unit = {},
    onStopCastDiscovery: () -> Unit = {},
    onSelectOutputDevice: (AudioOutputDeviceInfo) -> Unit = {},
    onSelectCastRoute: (String) -> Unit = {},
    onDisconnectCast: () -> Unit = {},
    onSkipBackward15s: () -> Unit = { onSeekTo((playback.positionMs - 15_000L).coerceAtLeast(0L)) },
    onSkipForward30s: () -> Unit = { onSeekTo(playback.positionMs + 30_000L) },
    onCyclePlaybackSpeed: () -> Unit = {},
    onSetPodcastVideoMode: (Boolean) -> Unit = {},
    onAttachVideoTextureView: (TextureView) -> Unit = {},
    onClearVideoTextureView: (TextureView) -> Unit = {},
    onSetPodcastVideoForeground: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val track = playback.currentTrack ?: return
    val backgroundColor = MaterialTheme.colorScheme.background
    val zuneColors = ZuneTheme.colors
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showAudioOutputSheet by rememberSaveable { mutableStateOf(false) }
    // Ocultas por defecto al abrir el reproductor; se activan/ocultan únicamente con el botón de Letras
    var showLyricsView by remember { mutableStateOf(false) }

    val effectiveLyricsState = remember(lyricsState, track.id) {
        if (lyricsState.trackId == track.id) {
            lyricsState
        } else {
            LyricsUiState(
                trackId = track.id,
                isLoading = true
            )
        }
    }

    val latestOnRequestLyricsRefresh by rememberUpdatedState(onRequestLyricsRefresh)

    LaunchedEffect(preferences.syncedLyricsEnabled) {
        if (!preferences.syncedLyricsEnabled) {
            showLyricsView = false
        }
    }

    // Al abrir el panel de letras, garantiza la obtención o reintento si la pista aún no tiene letra cargada
    LaunchedEffect(showLyricsView, track.id, preferences.syncedLyricsEnabled) {
        if (showLyricsView && preferences.syncedLyricsEnabled) {
            val hasLoadedForTrack = lyricsState.trackId == track.id &&
                (lyricsState.lines.isNotEmpty() || lyricsState.isInstrumental || lyricsState.isLoading)
            if (!hasLoadedForTrack) {
                latestOnRequestLyricsRefresh(true)
            }
        }
    }

    // Cierre natural con el gesto Atrás del sistema
    BackHandler(onBack = onDismiss)

    // Gesto vertical hacia abajo migrado a AnchoredDraggableState + NestedScrollConnection:
    // usa física nativa de resorte, 0 recomposiciones por frame y cooperación fluida con listas internas.
    val animConfig = LocalAnimationConfig.current
    val latestAnimConfig by rememberUpdatedState(animConfig)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestSwipeDownEnabled by rememberUpdatedState(preferences.swipeDownToDismissPlayer)
    val initialContainerHeightPx = with(density) { 800.dp.toPx() }
    var containerHeightPx by remember { mutableFloatStateOf(initialContainerHeightPx) }
    val dismissThresholdPx = with(density) { 112.dp.toPx() }
    val dismissVelocityPx = with(density) { 680.dp.toPx() }

    val dismissDragState = remember {
        AnchoredDraggableState(
            initialValue = NowPlayingSheetAnchor.Expanded,
            anchors = DraggableAnchors {
                NowPlayingSheetAnchor.Expanded at 0f
                NowPlayingSheetAnchor.Dismissed at initialContainerHeightPx
            }
        )
    }

    val dismissFlingBehavior = AnchoredDraggableDefaults.flingBehavior(
        state = dismissDragState,
        positionalThreshold = { totalDistance ->
            minOf(totalDistance * 0.24f, dismissThresholdPx)
        },
        animationSpec = dismissSpringSpec(animConfig)
    )

    val minValidDismissHeightPx = with(density) { 240.dp.toPx() }
    val nowPlayingVisibilityScope = LocalNowPlayingAnimatedVisibilityScope.current
    val latestVisibilityTargetState by rememberUpdatedState(
        nowPlayingVisibilityScope?.transition?.targetState
    )

    var hasNotifiedDismiss by remember { mutableStateOf(false) }
    var hasUserDraggedDown by remember { mutableStateOf(false) }
    LaunchedEffect(dismissDragState) {
        var lastSettledValue = dismissDragState.settledValue
        var sawNonZeroOffset = false
        snapshotFlow {
            DismissProgressSnapshot(
                settledValue = dismissDragState.settledValue,
                targetValue = dismissDragState.targetValue,
                offset = dismissDragState.offset
            )
        }
            .distinctUntilChanged()
            .collect { snapshot ->
                val dismissedAnchorOffset = dismissDragState.anchors
                    .positionOf(NowPlayingSheetAnchor.Dismissed)
                val hasValidDismissAnchor = !dismissedAnchorOffset.isNaN() && dismissedAnchorOffset > 0f
                val isStillVisibleTarget = latestVisibilityTargetState != EnterExitState.PostExit
                val offset = snapshot.offset
                if (!offset.isNaN() && offset > 1f) {
                    sawNonZeroOffset = true
                }

                val reachedSettledDismissed = snapshot.settledValue == NowPlayingSheetAnchor.Dismissed
                val reachedEarlyDismissThreshold =
                    hasUserDraggedDown &&
                        snapshot.targetValue == NowPlayingSheetAnchor.Dismissed &&
                        hasValidDismissAnchor &&
                        !offset.isNaN() &&
                        offset >= dismissedAnchorOffset * 0.80f

                when {
                    reachedSettledDismissed && !hasUserDraggedDown -> {
                        // Jamás permitir un cierre fantasma sin arrastre real del usuario hacia abajo
                        dismissDragState.snapTo(NowPlayingSheetAnchor.Expanded)
                    }
                    (reachedSettledDismissed || reachedEarlyDismissThreshold) &&
                        hasUserDraggedDown &&
                        hasValidDismissAnchor &&
                        isStillVisibleTarget &&
                        !hasNotifiedDismiss -> {
                        hasNotifiedDismiss = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestOnDismiss()
                    }
                    snapshot.settledValue == NowPlayingSheetAnchor.Expanded &&
                        snapshot.targetValue == NowPlayingSheetAnchor.Expanded &&
                        !offset.isNaN() &&
                        offset <= 0.5f &&
                        (sawNonZeroOffset || lastSettledValue != NowPlayingSheetAnchor.Expanded) -> {
                        sawNonZeroOffset = false
                        hasNotifiedDismiss = false
                        hasUserDraggedDown = false
                    }
                }
                lastSettledValue = snapshot.settledValue
            }
    }

    val dismissNestedScrollConnection = remember(dismissDragState, dismissThresholdPx, dismissVelocityPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!latestSwipeDownEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
                val deltaY = available.y
                val currentOffset = dismissDragState.offset
                return if (deltaY < 0f && !currentOffset.isNaN() && currentOffset > 0f) {
                    val consumedY = dismissDragState.dispatchRawDelta(deltaY)
                    Offset(0f, consumedY)
                } else {
                    Offset.Zero
                }
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (!latestSwipeDownEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
                val deltaY = available.y
                return if (deltaY > 0f) {
                    val consumedY = dismissDragState.dispatchRawDelta(deltaY)
                    if (consumedY > 0f) {
                        hasUserDraggedDown = true
                    }
                    Offset(0f, consumedY)
                } else {
                    Offset.Zero
                }
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!latestSwipeDownEnabled) return Velocity.Zero
                val currentOffset = dismissDragState.offset
                if (available.y < 0f && !currentOffset.isNaN() && currentOffset > 0f) {
                    settleDismissStateFromNestedFling(
                        state = dismissDragState,
                        velocityY = available.y,
                        positionalThresholdPx = minOf(containerHeightPx * 0.24f, dismissThresholdPx),
                        velocityThresholdPx = dismissVelocityPx,
                        animConfig = latestAnimConfig
                    )
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (!latestSwipeDownEnabled) return Velocity.Zero
                val currentOffset = dismissDragState.offset
                if (!currentOffset.isNaN() && currentOffset > 0f) {
                    settleDismissStateFromNestedFling(
                        state = dismissDragState,
                        velocityY = available.y,
                        positionalThresholdPx = minOf(containerHeightPx * 0.24f, dismissThresholdPx),
                        velocityThresholdPx = dismissVelocityPx,
                        animConfig = latestAnimConfig
                    )
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(nowPlayingVisibilityScope?.transition?.targetState) {
        if (nowPlayingVisibilityScope?.transition?.targetState == EnterExitState.Visible) {
            hasUserDraggedDown = false
            val currentOffset = dismissDragState.offset
            if (
                dismissDragState.settledValue != NowPlayingSheetAnchor.Expanded ||
                dismissDragState.currentValue != NowPlayingSheetAnchor.Expanded ||
                dismissDragState.targetValue != NowPlayingSheetAnchor.Expanded ||
                (!currentOffset.isNaN() && currentOffset > 0f)
            ) {
                dismissDragState.snapTo(NowPlayingSheetAnchor.Expanded)
            }
            hasNotifiedDismiss = false
        }
    }

    LaunchedEffect(preferences.swipeDownToDismissPlayer) {
        if (!preferences.swipeDownToDismissPlayer &&
            dismissDragState.settledValue != NowPlayingSheetAnchor.Expanded
        ) {
            dismissDragState.snapTo(NowPlayingSheetAnchor.Expanded)
        }
    }

    // Carrusel fluido de carátulas en dirección natural (derecha -> izquierda = siguiente pista,
    // izquierda -> derecha = pista anterior). Las acciones configurables de Configuración están
    // completamente desactivadas en el reproductor expandido.
    val effectiveQueue = remember(playback.queue, track) {
        playback.queue.ifEmpty { listOf(track) }
    }
    val queueSize = effectiveQueue.size
    val activeQueueIndex = remember(effectiveQueue, playback.currentIndex, track.id) {
        if (playback.currentIndex in effectiveQueue.indices &&
            effectiveQueue[playback.currentIndex].id == track.id
        ) {
            playback.currentIndex
        } else {
            effectiveQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        }
    }

    var coverTransitionDirection by remember { mutableIntStateOf(1) }
    val artworkPagerState = rememberPagerState(
        initialPage = centerVirtualPageFor(activeQueueIndex, queueSize),
        pageCount = { if (effectiveQueue.size > 1) VIRTUAL_PAGER_COUNT else 1 }
    )

    var isProgrammaticPagerSync by remember { mutableStateOf(false) }
    var pendingSwipeTargetIndex by remember { mutableStateOf<Int?>(null) }
    var lastSettledPage by remember { mutableIntStateOf(artworkPagerState.currentPage) }
    var previousQueueSize by remember { mutableIntStateOf(queueSize) }

    val latestOnSkipNext by rememberUpdatedState(onSkipNext)
    val latestOnSkipPrevious by rememberUpdatedState(onSkipPrevious)
    val latestOnSelectQueueIndex by rememberUpdatedState(onSelectQueueIndex)
    val latestQueueSize by rememberUpdatedState(queueSize)
    val latestActiveQueueIndex by rememberUpdatedState(activeQueueIndex)

    // Sincronización del gesto del usuario en el carrusel -> cambio inmediato de pista en cola
    LaunchedEffect(artworkPagerState) {
        snapshotFlow { artworkPagerState.settledPage to artworkPagerState.isScrollInProgress }
            .filter { (_, isScrolling) -> !isScrolling }
            .distinctUntilChanged()
            .collect { (settledPage, _) ->
                val currentSize = latestQueueSize
                if (currentSize <= 1) {
                    lastSettledPage = settledPage
                    return@collect
                }
                if (isProgrammaticPagerSync) {
                    lastSettledPage = settledPage
                    return@collect
                }
                if (settledPage != lastSettledPage) {
                    coverTransitionDirection = if (settledPage > lastSettledPage) 1 else -1
                }
                lastSettledPage = settledPage

                val settledQueueIndex = mapPageToQueueIndex(settledPage, currentSize)
                if (settledQueueIndex != latestActiveQueueIndex) {
                    pendingSwipeTargetIndex = settledQueueIndex
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnSelectQueueIndex(settledQueueIndex)
                }
            }
    }

    // Sincronización de cambios externos de pista (botones Siguiente/Anterior, fin de canción o Cola) -> carrusel
    LaunchedEffect(activeQueueIndex, queueSize) {
        if (queueSize != previousQueueSize) {
            previousQueueSize = queueSize
            pendingSwipeTargetIndex = null
            isProgrammaticPagerSync = true
            try {
                val reanchoredPage = centerVirtualPageFor(activeQueueIndex, queueSize)
                artworkPagerState.scrollToPage(reanchoredPage)
                lastSettledPage = reanchoredPage
            } finally {
                isProgrammaticPagerSync = false
            }
            return@LaunchedEffect
        }

        if (pendingSwipeTargetIndex == activeQueueIndex) {
            pendingSwipeTargetIndex = null
            return@LaunchedEffect
        }

        if (artworkPagerState.isScrollInProgress) {
            return@LaunchedEffect
        }

        pendingSwipeTargetIndex = null
        val currentMappedIndex = mapPageToQueueIndex(artworkPagerState.currentPage, queueSize)
        if (currentMappedIndex != activeQueueIndex) {
            val targetPage = nearestVirtualPageFor(
                currentPage = artworkPagerState.currentPage,
                targetQueueIndex = activeQueueIndex,
                queueSize = queueSize,
                preferredDirection = coverTransitionDirection
            )
            isProgrammaticPagerSync = true
            try {
                if (animConfig.enabled && abs(targetPage - artworkPagerState.currentPage) <= 2) {
                    artworkPagerState.animateScrollToPage(
                        page = targetPage,
                        animationSpec = animConfig.scaledTween(
                            baseMs = 320,
                            easing = FastOutSlowInEasing
                        )
                    )
                } else {
                    artworkPagerState.scrollToPage(targetPage)
                }
                lastSettledPage = artworkPagerState.currentPage
            } finally {
                isProgrammaticPagerSync = false
            }
        }
    }

    val triggerSkipNext: () -> Unit = {
        coverTransitionDirection = 1
        latestOnSkipNext()
    }
    val triggerSkipPrevious: () -> Unit = {
        coverTransitionDirection = -1
        latestOnSkipPrevious()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { intSize ->
                if (intSize.height > 0) {
                    val heightPx = intSize.height.toFloat().coerceAtLeast(minValidDismissHeightPx)
                    containerHeightPx = heightPx
                    val preservedTarget = when {
                        !hasUserDraggedDown -> NowPlayingSheetAnchor.Expanded
                        latestVisibilityTargetState == EnterExitState.Visible && hasNotifiedDismiss ->
                            NowPlayingSheetAnchor.Expanded
                        latestVisibilityTargetState == EnterExitState.Visible ->
                            dismissDragState.targetValue
                        else ->
                            dismissDragState.settledValue
                    }
                    dismissDragState.updateAnchors(
                        newAnchors = DraggableAnchors {
                            NowPlayingSheetAnchor.Expanded at 0f
                            NowPlayingSheetAnchor.Dismissed at heightPx
                        },
                        newTarget = preservedTarget
                    )
                }
            }
            .pointerInput(Unit) {
                val dragActivationPx = 6.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial
                    )
                    if (!latestSwipeDownEnabled || latestVisibilityTargetState == EnterExitState.PostExit) {
                        return@awaitEachGesture
                    }
                    val downPos = down.position
                    val activePointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == activePointerId } ?: break
                        val dy = change.position.y - downPos.y
                        val dx = change.position.x - downPos.x
                        if (dy >= dragActivationPx && dy > abs(dx) * 0.85f) {
                            hasUserDraggedDown = true
                        }
                        if (!change.pressed) break
                    }
                }
            }
            .graphicsLayer {
                val rawOffset = dismissDragState.offset
                val activeOffset = if (preferences.swipeDownToDismissPlayer && !rawOffset.isNaN()) {
                    rawOffset.coerceAtLeast(0f)
                } else {
                    0f
                }
                translationY = activeOffset
                val progress = (activeOffset / containerHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                alpha = if (preferences.swipeDownToDismissPlayer) 1f - progress * 0.24f else 1f
            }
            .background(backgroundColor)
            .nestedScroll(dismissNestedScrollConnection)
            .anchoredDraggable(
                state = dismissDragState,
                orientation = Orientation.Vertical,
                enabled = preferences.swipeDownToDismissPlayer,
                flingBehavior = dismissFlingBehavior
            )
            .testTag("now_playing_screen")
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            val heroWidth = maxWidth.coerceAtMost(600.dp)
            val heroHeight = (maxHeight * 0.47f).coerceIn(250.dp, 460.dp)
            val heroArtworkSize = minOf(heroWidth, heroHeight)
            val visualizerHeight = (maxHeight * 0.11f).coerceIn(66.dp, 96.dp)

            // Visualizador reactivo en capas difuminadas anclado al borde inferior (controlado desde Ajustes)
            if (preferences.reactiveVisualizerEnabled) {
                ZuneReactiveVisualizer(
                    isPlaying = playback.isPlaying,
                    height = visualizerHeight,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .then(if (preferences.showPlayerTopBar) Modifier.statusBarsPadding() else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. Carátula limpia 1:1 (sin disparadores táctiles de letras) + bloque inferior de letras solo al pulsar su botón
                val isLyricsVisible = showLyricsView && preferences.syncedLyricsEnabled
                val lyricsZoneHeight = (heroArtworkSize * 0.44f).coerceIn(146.dp, 204.dp)
                val sharedTransitionScope = LocalSharedTransitionScope.current
                val sharedScopeTag = LocalNowPlayingSharedScopeTag.current
                val sharedArtworkKey = remember(track.id, sharedScopeTag) {
                    nowPlayingSharedArtworkKey(track.id, sharedScopeTag)
                }
                val sharedBoundsTransform = remember(animConfig.enabled, animConfig.speedMultiplier) {
                    sharedArtworkBoundsTransform(animConfig)
                }
                val heroArtworkOverlayShape = RoundedCornerShape(12.dp)
                val neutralArtworkBg = MaterialTheme.colorScheme.surfaceContainerHighest
                val isSheetIdleForSharedElement by remember {
                    derivedStateOf {
                        !hasUserDraggedDown &&
                            dismissDragState.settledValue == NowPlayingSheetAnchor.Expanded &&
                            dismissDragState.targetValue == NowPlayingSheetAnchor.Expanded
                    }
                }
                val showPodcastVideoToggle = track.isPodcastEpisode && playback.podcastHasVideo
                val showPodcastVideoSurface = showPodcastVideoToggle && playback.isPodcastVideoMode
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroArtworkSize)
                        .background(if (showPodcastVideoSurface) Color.Black else backgroundColor)
                        .testTag("now_playing_artwork")
                ) {
                    if (showPodcastVideoSurface) {
                        PodcastVideoSurface(
                            aspectRatio = playback.podcastVideoAspectRatio,
                            onAttachTextureView = onAttachVideoTextureView,
                            onClearTextureView = onClearVideoTextureView,
                            onForegroundChanged = onSetPodcastVideoForeground,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = if (preferences.showPlayerTopBar) 60.dp else 64.dp)
                        )
                    } else {
                    HorizontalPager(
                        state = artworkPagerState,
                        beyondViewportPageCount = 1,
                        userScrollEnabled = effectiveQueue.size > 1,
                        key = { page -> page },
                        flingBehavior = PagerDefaults.flingBehavior(
                            state = artworkPagerState,
                            pagerSnapDistance = PagerSnapDistance.atMost(1),
                            snapPositionalThreshold = 0.28f,
                            snapAnimationSpec = animConfig.scaledSpring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        ),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("now_playing_artwork_pager")
                    ) { page ->
                        val pageQueueIndex = mapPageToQueueIndex(page, effectiveQueue.size)
                        val pageTrack = effectiveQueue.getOrNull(pageQueueIndex) ?: track
                        val artworkRequest = rememberZuneImageRequest(
                            data = pageTrack.artworkUri,
                            width = heroArtworkSize,
                            height = heroArtworkSize,
                            crossfadeMs = 0,
                            reuseMemoryCachePlaceholder = true
                        )
                        var hasArtworkLoadError by remember(pageTrack.id, pageTrack.artworkUri) {
                            mutableStateOf(false)
                        }
                        val artworkContainerSharedModifier = if (
                            animConfig.enabled &&
                            sharedTransitionScope != null &&
                            nowPlayingVisibilityScope != null &&
                            isSheetIdleForSharedElement &&
                            page == artworkPagerState.currentPage &&
                            pageTrack.id == track.id &&
                            !artworkPagerState.isScrollInProgress
                        ) {
                            with(sharedTransitionScope) {
                                Modifier.sharedElement(
                                    sharedContentState = rememberSharedContentState(key = sharedArtworkKey),
                                    animatedVisibilityScope = nowPlayingVisibilityScope,
                                    boundsTransform = sharedBoundsTransform,
                                    clipInOverlayDuringTransition = OverlayClip(heroArtworkOverlayShape)
                                )
                            }
                        } else {
                            Modifier
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val pageOffset = (
                                        (artworkPagerState.currentPage - page) +
                                            artworkPagerState.currentPageOffsetFraction
                                        ).coerceIn(-1f, 1f)
                                    val absOffset = abs(pageOffset)
                                    val scale = 1f - absOffset * 0.04f
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = 1f - absOffset * 0.14f
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .then(artworkContainerSharedModifier)
                                    .fillMaxHeight()
                                    .aspectRatio(1f)
                                    .background(neutralArtworkBg)
                            ) {
                                if (artworkRequest != null && !hasArtworkLoadError) {
                                    AsyncImage(
                                        model = artworkRequest,
                                        contentDescription = pageTrack.title,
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
                                        styleIndex = pageQueueIndex,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }

                    // Degradado suave hacia el color de fondo (70% de portada siempre activo)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(heroArtworkSize * 0.62f)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Transparent,
                                        0.38f to backgroundColor.copy(alpha = 0.34f),
                                        0.74f to backgroundColor.copy(alpha = 0.85f),
                                        1.0f to backgroundColor
                                    )
                                )
                            )
                    )
                    }

                    if (showPodcastVideoToggle) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .then(
                                    if (!preferences.showPlayerTopBar) Modifier.statusBarsPadding()
                                    else Modifier
                                )
                                .padding(top = 8.dp)
                        ) {
                            PodcastAudioVideoToggle(
                                isVideoMode = playback.isPodcastVideoMode,
                                onSelectVideoMode = onSetPodcastVideoMode
                            )
                        }
                    }

                    // Bloque de letras integrado en el tercio inferior de la carátula (solo visible vía botón de Letras)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isLyricsVisible,
                        enter = if (animConfig.enabled) {
                            fadeIn(animationSpec = animConfig.scaledTween(240))
                        } else {
                            EnterTransition.None
                        },
                        exit = if (animConfig.enabled) {
                            fadeOut(animationSpec = animConfig.scaledTween(190))
                        } else {
                            ExitTransition.None
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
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

                // 2 y 3. Metadatos editoriales, barra de progreso Zune, controles y salida de audio
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .then(if (preferences.showPlayerBottomBar) Modifier.navigationBarsPadding() else Modifier)
                        .padding(horizontal = 26.dp)
                        .padding(
                            bottom = if (preferences.reactiveVisualizerEnabled) {
                                (visualizerHeight * 0.56f).coerceAtLeast(36.dp)
                            } else {
                                if (preferences.showPlayerBottomBar) 24.dp else 14.dp
                            }
                        ),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Bloque de metadatos: Título Thin + Artista · Álbum + Corazón circular
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AnimatedContent(
                            targetState = track,
                            contentKey = { it.id },
                            transitionSpec = {
                                if (!animConfig.enabled) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    val goingNext = coverTransitionDirection >= 0
                                    val enter = slideInHorizontally(
                                        animationSpec = animConfig.scaledTween(280, FastOutSlowInEasing),
                                        initialOffsetX = { width ->
                                            if (goingNext) (width / 6) else -(width / 6)
                                        }
                                    ) + fadeIn(animConfig.scaledTween(240, FastOutSlowInEasing))
                                    val exit = slideOutHorizontally(
                                        animationSpec = animConfig.scaledTween(200, FastOutSlowInEasing),
                                        targetOffsetX = { width ->
                                            if (goingNext) -(width / 6) else (width / 6)
                                        }
                                    ) + fadeOut(animConfig.scaledTween(160, FastOutSlowInEasing))
                                    enter togetherWith exit
                                }
                            },
                            label = "now_playing_metadata_transition",
                            modifier = Modifier.weight(1f)
                        ) { animatedMetaTrack ->
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = animatedMetaTrack.title,
                                    fontFamily = ZuneEditorialTitleFamily,
                                    fontWeight = FontWeight.Thin,
                                    fontSize = 36.sp,
                                    lineHeight = 40.sp,
                                    letterSpacing = (-0.8).sp,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("now_playing_title")
                                )
                                Text(
                                    text = "${animatedMetaTrack.artist} · ${animatedMetaTrack.album}",
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 15.sp,
                                    color = zuneColors.mutedMeta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("now_playing_subtitle")
                                )
                            }
                        }

                        val favoriteSurfaceColor = if (zuneColors.isDark) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            Color.White
                        }
                        Surface(
                            modifier = Modifier
                                .size(48.dp)
                                .shadow(
                                    elevation = if (zuneColors.isDark) 4.dp else 8.dp,
                                    shape = CircleShape,
                                    ambientColor = Color.Black.copy(alpha = 0.14f),
                                    spotColor = Color.Black.copy(alpha = 0.14f)
                                )
                                .clip(CircleShape)
                                .clickable { onToggleFavorite(track.id) }
                                .testTag("now_playing_favorite_button"),
                            shape = CircleShape,
                            color = favoriteSurfaceColor,
                            border = BorderStroke(
                                0.6.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (track.isFavorite) {
                                        Icons.Rounded.Favorite
                                    } else {
                                        Icons.Rounded.FavoriteBorder
                                    },
                                    contentDescription = stringResource(R.string.content_desc_favorite_toggle),
                                    tint = if (track.isFavorite) {
                                        ZunePalette.DeepMagenta
                                    } else {
                                        ZunePalette.DeepMagenta.copy(alpha = 0.85f)
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    // Barra de progreso interactiva con gradiente Zune y tiempos monospace
                    ZuneInteractiveProgressBar(
                        durationMs = playback.durationMs.coerceAtLeast(track.durationMs),
                        onSeekTo = onSeekTo
                    )

                    // Controles de transporte principales (música o podcast)
                    if (track.isPodcastEpisode) {
                        PodcastTransportControls(
                            playWhenReady = playback.playWhenReady,
                            playbackSpeed = playback.playbackSpeed,
                            onSkipBackward15s = onSkipBackward15s,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipForward30s = onSkipForward30s,
                            onCycleSpeed = onCyclePlaybackSpeed
                        )
                    } else {
                        NowPlayingTransportControls(
                            playWhenReady = playback.playWhenReady,
                            isShuffleEnabled = playback.isShuffleEnabled,
                            repeatMode = playback.repeatMode,
                            onToggleShuffle = onToggleShuffle,
                            onSkipPrevious = triggerSkipPrevious,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipNext = triggerSkipNext,
                            onCycleRepeatMode = onCycleRepeatMode
                        )
                    }

                    // Fila inferior simétrica de 3 botones circulares: Salida de audio (Izq) · Letras (Centro) · Cola (Der)
                    val bottomActionSurfaceColor = if (zuneColors.isDark) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        Color(0xFFF3F3F6)
                    }
                    val activeActionTint = if (zuneColors.isDark) {
                        Color(0xFFFF79B8)
                    } else {
                        ZunePalette.DeepMagenta
                    }
                    val effectiveOutputDevice = remember(audioOutputState, playback.isRemotePlayback, playback.activeOutputLabel) {
                        if (playback.isRemotePlayback && audioOutputState.activeDevice.type != AudioOutputType.CAST) {
                            AudioOutputDeviceInfo(
                                id = -9901,
                                name = playback.activeOutputLabel?.takeIf { it.isNotBlank() } ?: "Chromecast",
                                type = AudioOutputType.CAST,
                                isActive = true,
                                isRemoteCast = true
                            )
                        } else {
                            audioOutputState.activeDevice
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1. Izquierda: Ícono dinámico de salida de audio (solo ícono, sin texto)
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            AudioOutputIconButton(
                                device = effectiveOutputDevice,
                                surfaceColor = bottomActionSurfaceColor,
                                activeTint = activeActionTint,
                                onClick = { showAudioOutputSheet = true }
                            )
                        }

                        // 2. Centro: Botón de Letras (Lyrics) centrado simétricamente
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            if (preferences.syncedLyricsEnabled) {
                                Surface(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickable { showLyricsView = !showLyricsView }
                                        .testTag("now_playing_lyrics_button"),
                                    shape = CircleShape,
                                    color = if (isLyricsVisible) zuneColors.softPink else bottomActionSurfaceColor
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lyrics,
                                            contentDescription = stringResource(R.string.content_desc_lyrics),
                                            tint = if (isLyricsVisible) {
                                                activeActionTint
                                            } else {
                                                MaterialTheme.colorScheme.onBackground
                                            },
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // 3. Derecha: Botón de Cola de reproducción
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Surface(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { showQueueSheet = true }
                                    .testTag("now_playing_queue_button"),
                                shape = CircleShape,
                                color = bottomActionSurfaceColor
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = stringResource(R.string.content_desc_queue),
                                        tint = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQueueSheet) {
        PlaybackQueueSheet(
            queue = playback.queue,
            currentIndex = playback.currentIndex,
            isPlaying = playback.isPlaying,
            onSelectIndex = onSelectQueueIndex,
            onRemoveIndex = onRemoveQueueIndex,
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
}

/**
 * Barra de progreso interactiva con pista gradiente Zune (`#EC008C` -> `#F7941D`),
 * selector circular blanco con borde magenta y tiempos en tipografía monospace.
 */
@Composable
private fun ZuneInteractiveProgressBar(
    durationMs: Long,
    onSeekTo: (Long) -> Unit
) {
    // Aislamiento total: mantenemos las referencias State sin desestructurar en composición
    // para que el track solo invalide fase Draw (0 recomposiciones por tick ni durante drag).
    val positionState = LocalPlaybackPositionFlow.current.collectAsStateWithLifecycle()
    val safeDuration = durationMs.coerceAtLeast(1L)

    val isDraggingState = remember { mutableStateOf(false) }
    val dragFractionState = remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }

    val animConfig = LocalAnimationConfig.current
    val thumbRadiusState = animateDpAsState(
        targetValue = if (isDraggingState.value) 10.dp else 8.dp,
        animationSpec = animConfig.scaledSpring(stiffness = Spring.StiffnessMedium),
        label = "zune_progress_thumb_radius"
    )
    val inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(
        alpha = if (ZuneTheme.colors.isDark) 0.65f else 0.9f
    )
    val thumbCenterColor = MaterialTheme.colorScheme.background

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_progress_bar"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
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
                    .height(24.dp)
                    .drawWithCache {
                        val trackHeight = 4.5.dp.toPx()
                        val centerY = size.height / 2f
                        val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                        val trackTop = centerY - trackHeight / 2f
                        val thumbStroke = Stroke(width = 2.8.dp.toPx())
                        // Brush cacheado por ancho del contenedor (0 asignaciones por tick o drag)
                        val activeTrackBrush = Brush.horizontalGradient(
                            colors = listOf(ZunePalette.Magenta, ZunePalette.Orange),
                            startX = 0f,
                            endX = size.width.coerceAtLeast(1f)
                        )

                        onDrawBehind {
                            val displayedFraction = if (isDraggingState.value) {
                                dragFractionState.floatValue
                            } else {
                                (positionState.value.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                            }
                            val thumbPx = thumbRadiusState.value.toPx()
                            val maxX = (size.width - thumbPx).coerceAtLeast(thumbPx)
                            val thumbX = (size.width * displayedFraction).coerceIn(thumbPx, maxX)

                            // Pista inactiva
                            drawRoundRect(
                                color = inactiveTrackColor,
                                topLeft = Offset(0f, trackTop),
                                size = Size(size.width, trackHeight),
                                cornerRadius = corner
                            )

                            // Pista activa con gradiente Zune (#EC008C -> #F7941D) cacheado
                            if (thumbX > 0f) {
                                drawRoundRect(
                                    brush = activeTrackBrush,
                                    topLeft = Offset(0f, trackTop),
                                    size = Size(thumbX, trackHeight),
                                    cornerRadius = corner
                                )
                            }

                            // Selector circular blanco con borde magenta
                            drawCircle(
                                color = thumbCenterColor,
                                radius = thumbPx,
                                center = Offset(thumbX, centerY)
                            )
                            drawCircle(
                                color = ZunePalette.DeepMagenta,
                                radius = thumbPx,
                                center = Offset(thumbX, centerY),
                                style = thumbStroke
                            )
                        }
                    }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ZuneElapsedTimeText(
                positionState = positionState,
                isDraggingState = isDraggingState,
                dragFractionState = dragFractionState,
                safeDuration = safeDuration
            )
            Text(
                text = Track.formatDurationMs(durationMs),
                fontFamily = ZuneMonoFontFamily,
                fontSize = 12.5.sp,
                color = ZuneTheme.colors.mutedMeta,
                modifier = Modifier.testTag("now_playing_total_time")
            )
        }
    }
}

@Composable
private fun ZuneElapsedTimeText(
    positionState: State<Long>,
    isDraggingState: State<Boolean>,
    dragFractionState: FloatState,
    safeDuration: Long
) {
    val formattedElapsed by remember(safeDuration) {
        derivedStateOf {
            val ms = if (isDraggingState.value) {
                (dragFractionState.floatValue * safeDuration).toLong()
            } else {
                positionState.value
            }
            Track.formatDurationMs(ms)
        }
    }
    Text(
        text = formattedElapsed,
        fontFamily = ZuneMonoFontFamily,
        fontSize = 12.5.sp,
        color = ZuneTheme.colors.mutedMeta,
        modifier = Modifier.testTag("now_playing_elapsed_time")
    )
}

/**
 * Fila central de controles: Aleatorio, Anterior, botón Play/Pausa circular con gradiente y sombra,
 * Siguiente y Repetir.
 */
@Composable
private fun NowPlayingTransportControls(
    playWhenReady: Boolean,
    isShuffleEnabled: Boolean,
    repeatMode: ZuneRepeatMode,
    onToggleShuffle: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onCycleRepeatMode: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val activePillBg = zuneColors.softPink
    val activeTint = if (zuneColors.isDark) Color(0xFFFF79B8) else ZunePalette.DeepMagenta

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_transport_row"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Aleatorio
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (isShuffleEnabled) activePillBg else Color.Transparent)
                .clickable(onClick = onToggleShuffle)
                .testTag("now_playing_shuffle_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = stringResource(R.string.content_desc_shuffle),
                tint = if (isShuffleEnabled) activeTint else MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp)
            )
        }

        // Anterior
        IconButton(
            onClick = onSkipPrevious,
            modifier = Modifier
                .size(48.dp)
                .testTag("now_playing_previous_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = stringResource(R.string.content_desc_previous),
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(32.dp)
            )
        }

        // Botón central circular grande Play/Pausa con gradiente Zune y sombra luminosa
        Box(
            modifier = Modifier
                .size(74.dp)
                .shadow(
                    elevation = 16.dp,
                    shape = CircleShape,
                    ambientColor = ZunePalette.Magenta.copy(alpha = 0.55f),
                    spotColor = ZunePalette.Orange.copy(alpha = 0.55f)
                )
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFFD60A7B),
                            ZunePalette.Magenta,
                            ZunePalette.Orange
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(190f, 210f)
                    )
                )
                .clickable(onClick = onTogglePlayPause)
                .testTag("now_playing_play_pause_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(
                    if (playWhenReady) R.string.content_desc_pause else R.string.content_desc_play
                ),
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }

        // Siguiente
        IconButton(
            onClick = onSkipNext,
            modifier = Modifier
                .size(48.dp)
                .testTag("now_playing_next_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = stringResource(R.string.content_desc_next),
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(32.dp)
            )
        }

        // Repetir (OFF / ALL / ONE)
        val isRepeatActive = repeatMode != ZuneRepeatMode.OFF
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (isRepeatActive) activePillBg else Color.Transparent)
                .clickable(onClick = onCycleRepeatMode)
                .testTag("now_playing_repeat_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (repeatMode == ZuneRepeatMode.ONE) {
                    Icons.Rounded.RepeatOne
                } else {
                    Icons.Rounded.Repeat
                },
                contentDescription = stringResource(R.string.content_desc_repeat),
                tint = if (isRepeatActive) activeTint else MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun PodcastTransportControls(
    playWhenReady: Boolean,
    playbackSpeed: Float,
    onSkipBackward15s: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipForward30s: () -> Unit,
    onCycleSpeed: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val activeTint = if (zuneColors.isDark) Color(0xFFFF79B8) else ZunePalette.DeepMagenta
    val formattedSpeed = if (playbackSpeed % 1f == 0f) {
        "${playbackSpeed.toInt()}x"
    } else {
        "${String.format(java.util.Locale.US, "%.2f", playbackSpeed).trimEnd('0').trimEnd('.')}x"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_podcast_transport_row"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Velocidad de reproducción (1x a 2x)
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (playbackSpeed > 1.01f) zuneColors.softPink else Color.Transparent)
                .clickable(onClick = onCycleSpeed)
                .testTag("now_playing_podcast_speed_button"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = formattedSpeed,
                fontFamily = ZuneMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = if (playbackSpeed > 1.01f) activeTint else MaterialTheme.colorScheme.onBackground
            )
        }

        // Retroceder 15 s
        IconButton(
            onClick = onSkipBackward15s,
            modifier = Modifier
                .size(48.dp)
                .testTag("now_playing_replay_15_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Replay,
                    contentDescription = stringResource(R.string.content_desc_replay_15),
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(32.dp)
                )
                Text(
                    text = "15",
                    fontFamily = ZuneMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.5.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        // Botón central circular grande Play/Pausa con gradiente Zune
        Box(
            modifier = Modifier
                .size(74.dp)
                .shadow(
                    elevation = 16.dp,
                    shape = CircleShape,
                    ambientColor = ZunePalette.Magenta.copy(alpha = 0.55f),
                    spotColor = ZunePalette.Orange.copy(alpha = 0.55f)
                )
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFFD60A7B),
                            ZunePalette.Magenta,
                            ZunePalette.Orange
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(190f, 210f)
                    )
                )
                .clickable(onClick = onTogglePlayPause)
                .testTag("now_playing_play_pause_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(
                    if (playWhenReady) R.string.content_desc_pause else R.string.content_desc_play
                ),
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }

        // Adelantar 30 s
        IconButton(
            onClick = onSkipForward30s,
            modifier = Modifier
                .size(48.dp)
                .testTag("now_playing_forward_30_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Forward30,
                contentDescription = stringResource(R.string.content_desc_forward_30),
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(32.dp)
            )
        }

        // Espaciador simétrico para mantener Play/Pausa perfectamente centrado
        Spacer(modifier = Modifier.size(48.dp))
    }
}

/**
 * Botón circular de solo ícono para la salida de audio activa (`AudioManager` / `MediaRouter`),
 * que cambia dinámicamente según el dispositivo conectado (audífonos, parlante, vehículo, Cast o teléfono).
 */
@Composable
private fun AudioOutputIconButton(
    device: AudioOutputDeviceInfo,
    surfaceColor: Color,
    activeTint: Color,
    onClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val animConfig = LocalAnimationConfig.current
    val isHighlightedRoute = device.isRemoteCast || device.type == AudioOutputType.CAST
    val outputDescription = "${stringResource(R.string.content_desc_audio_output)}: ${device.name}"

    Surface(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("now_playing_audio_output_pill"),
        shape = CircleShape,
        color = if (isHighlightedRoute) zuneColors.softPink else surfaceColor
    ) {
        Box(contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = device.type,
                transitionSpec = {
                    if (animConfig.enabled) {
                        fadeIn(animConfig.scaledTween(180)) togetherWith fadeOut(animConfig.scaledTween(140))
                    } else {
                        EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                label = "audio_output_icon_transition"
            ) { outputType ->
                Icon(
                    imageVector = audioOutputCompactIconFor(outputType),
                    contentDescription = outputDescription,
                    tint = if (isHighlightedRoute) activeTint else MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

private const val VIRTUAL_PAGER_HALF = 50_000
private const val VIRTUAL_PAGER_COUNT = VIRTUAL_PAGER_HALF * 2

private fun mapPageToQueueIndex(page: Int, queueSize: Int): Int {
    if (queueSize <= 1) return 0
    return ((page % queueSize) + queueSize) % queueSize
}

private fun centerVirtualPageFor(queueIndex: Int, queueSize: Int): Int {
    if (queueSize <= 1) return 0
    val safeIndex = queueIndex.coerceIn(0, queueSize - 1)
    val base = VIRTUAL_PAGER_HALF - (VIRTUAL_PAGER_HALF % queueSize)
    return base + safeIndex
}

private fun nearestVirtualPageFor(
    currentPage: Int,
    targetQueueIndex: Int,
    queueSize: Int,
    preferredDirection: Int
): Int {
    if (queueSize <= 1) return 0
    val currentQueueIndex = mapPageToQueueIndex(currentPage, queueSize)
    if (currentQueueIndex == targetQueueIndex) return currentPage
    var delta = targetQueueIndex - currentQueueIndex
    val half = queueSize / 2
    if (delta > half) {
        delta -= queueSize
    } else if (delta < -half) {
        delta += queueSize
    } else if (queueSize % 2 == 0 && abs(delta) == half) {
        delta = if (preferredDirection >= 0) half else -half
    }
    val candidate = currentPage + delta
    return if (candidate in 1 until (VIRTUAL_PAGER_COUNT - 1)) {
        candidate
    } else {
        centerVirtualPageFor(targetQueueIndex, queueSize)
    }
}

private fun dismissSpringSpec(animConfig: ZuneAnimationConfig): AnimationSpec<Float> {
    if (!animConfig.enabled) return snap()
    val scaledStiffness = (Spring.StiffnessMedium * animConfig.effectiveMultiplier * animConfig.effectiveMultiplier)
        .coerceIn(50f, 10_000f)
    return spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = scaledStiffness,
        visibilityThreshold = 4f
    )
}

private suspend fun settleDismissStateFromNestedFling(
    state: AnchoredDraggableState<NowPlayingSheetAnchor>,
    velocityY: Float,
    positionalThresholdPx: Float,
    velocityThresholdPx: Float,
    animConfig: ZuneAnimationConfig
) {
    val currentOffset = state.offset
    if (currentOffset.isNaN()) return
    val shouldDismiss = currentOffset >= positionalThresholdPx ||
        (currentOffset > 18f && velocityY >= velocityThresholdPx)
    val target = if (shouldDismiss) {
        NowPlayingSheetAnchor.Dismissed
    } else {
        NowPlayingSheetAnchor.Expanded
    }
    if (!animConfig.enabled) {
        state.snapTo(target)
    } else {
        state.animateTo(
            targetValue = target,
            animationSpec = dismissSpringSpec(animConfig)
        )
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun NowPlayingScreenPreview() {
    val sampleTrack = Track(
        id = "ytm:sample",
        title = "Pulso Solar",
        artist = "Clubz",
        album = "Destellos",
        durationMs = 222_000L,
        source = TrackSource.YOUTUBE_MUSIC,
        mediaUri = "",
        audioFormat = AudioFormat.OPUS,
        isFavorite = true
    )
    ZuneTheme {
        NowPlayingScreen(
            playback = PlaybackUiState(
                currentTrack = sampleTrack,
                queue = listOf(sampleTrack),
                currentIndex = 0,
                isPlaying = true,
                positionMs = 165_000L,
                durationMs = 222_000L,
                repeatMode = ZuneRepeatMode.ALL
            ),
            audioOutputState = AudioOutputState(
                activeDevice = AudioOutputDeviceInfo(
                    id = 1,
                    name = "Pixel Buds Pro",
                    type = AudioOutputType.BLUETOOTH,
                    isActive = true
                )
            ),
            onTogglePlayPause = {},
            onSkipPrevious = {},
            onSkipNext = {},
            onSeekTo = {},
            onToggleShuffle = {},
            onCycleRepeatMode = {},
            onToggleFavorite = {},
            onSelectQueueIndex = {},
            onRemoveQueueIndex = {},
            onDismiss = {}
        )
    }
}
