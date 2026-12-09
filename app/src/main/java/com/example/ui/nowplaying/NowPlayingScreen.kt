package com.example.ui.nowplaying

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.R
import com.example.audio.AudioOutputDeviceInfo
import com.example.audio.AudioOutputState
import com.example.audio.AudioOutputType
import com.example.audio.AudioSpectrumSnapshot
import com.example.data.local.preferences.TrackSwipeAction
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.lyrics.ZuneLyricsRepository
import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.home.LyricsUiState
import com.example.ui.home.PlaybackUiState
import com.example.ui.home.ZuneRepeatMode
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneEditorialTitleFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import kotlinx.coroutines.launch
import kotlin.math.abs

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
@Composable
fun NowPlayingScreen(
    playback: PlaybackUiState,
    spectrum: AudioSpectrumSnapshot,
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
    modifier: Modifier = Modifier,
    onEnqueueTrack: (Track) -> Unit = {}
) {
    val track = playback.currentTrack ?: return
    val backgroundColor = MaterialTheme.colorScheme.background
    val zuneColors = ZuneTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    var showQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showAudioOutputSheet by rememberSaveable { mutableStateOf(false) }
    var showLyricsView by rememberSaveable { mutableStateOf(false) }

    // Combina las letras recibidas del ViewModel con cualquier enriquecimiento reactivo
    // (traducción / romanización) completado silenciosamente por ZuneLyricsRepository
    val liveEnrichedLyrics by ZuneLyricsRepository.liveEnrichedLyricsFlow.collectAsStateWithLifecycle()
    val effectiveLyricsState = remember(lyricsState, liveEnrichedLyrics, track.id) {
        val enriched = liveEnrichedLyrics
        if (enriched != null && enriched.trackId == track.id && enriched.lines.isNotEmpty()) {
            lyricsState.copy(
                trackId = enriched.trackId,
                lines = enriched.lines,
                isSynced = enriched.isSynced,
                isInstrumental = enriched.isInstrumental,
                isLoading = false
            )
        } else {
            lyricsState
        }
    }

    LaunchedEffect(preferences.syncedLyricsEnabled) {
        if (!preferences.syncedLyricsEnabled) {
            showLyricsView = false
        }
    }

    // Cierre natural con el gesto Atrás del sistema
    BackHandler(onBack = onDismiss)

    // Gesto vertical hacia abajo para descartar (activo únicamente cuando swipeDownToDismissPlayer == true)
    val dragOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 128.dp.toPx() }

    LaunchedEffect(preferences.swipeDownToDismissPlayer) {
        if (!preferences.swipeDownToDismissPlayer && dragOffsetY.value != 0f) {
            dragOffsetY.snapTo(0f)
        }
    }

    // Gesto horizontal sobre la carátula (swipeRightAction / swipeLeftAction)
    val artworkSwipeOffsetX = remember { Animatable(0f) }
    val horizontalThresholdPx = with(density) { 74.dp.toPx() }
    val maxHorizontalDragPx = with(density) { 112.dp.toPx() }

    val executeArtworkSwipeAction: (TrackSwipeAction, Boolean) -> Unit = { action, isRightSwipe ->
        when (action) {
            TrackSwipeAction.TOGGLE_FAVORITE,
            TrackSwipeAction.LIBRARY_TOGGLE -> onToggleFavorite(track.id)
            TrackSwipeAction.ADD_TO_QUEUE -> {
                onEnqueueTrack(track)
                showQueueSheet = true
            }
            TrackSwipeAction.PLAY_NEXT -> {
                if (isRightSwipe) onSkipPrevious() else onSkipNext()
            }
            TrackSwipeAction.NONE -> Unit
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = if (preferences.swipeDownToDismissPlayer) {
                    dragOffsetY.value.coerceAtLeast(0f)
                } else {
                    0f
                }
                val progress = (dragOffsetY.value / (dismissThresholdPx * 3f)).coerceIn(0f, 1f)
                alpha = if (preferences.swipeDownToDismissPlayer) 1f - progress * 0.22f else 1f
            }
            .background(backgroundColor)
            .then(
                if (preferences.swipeDownToDismissPlayer) {
                    Modifier.pointerInput(preferences.swipeDownToDismissPlayer) {
                        detectVerticalDragGestures(
                            onVerticalDrag = { _, dragAmount ->
                                val nextOffset = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                coroutineScope.launch {
                                    dragOffsetY.snapTo(nextOffset)
                                }
                            },
                            onDragEnd = {
                                if (dragOffsetY.value >= dismissThresholdPx) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onDismiss()
                                } else {
                                    coroutineScope.launch {
                                        dragOffsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                }
                            },
                            onDragCancel = {
                                coroutineScope.launch {
                                    dragOffsetY.animateTo(0f)
                                }
                            }
                        )
                    }
                } else {
                    Modifier
                }
            )
            .testTag("now_playing_screen")
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            val heroHeight = (maxHeight * 0.47f).coerceIn(250.dp, 460.dp)
            val visualizerHeight = (maxHeight * 0.11f).coerceIn(66.dp, 96.dp)

            // Visualizador reactivo en capas difuminadas anclado al borde inferior (controlado desde Ajustes)
            if (preferences.reactiveVisualizerEnabled) {
                ZuneReactiveVisualizer(
                    spectrum = spectrum,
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
                // 1. Carátula limpia edge-to-edge (tocar para alternar letras si están activas; sin botones en esquinas superiores)
                val isLyricsVisible = showLyricsView && preferences.syncedLyricsEnabled
                AnimatedContent(
                    targetState = isLyricsVisible,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(durationMillis = 260)) togetherWith
                            fadeOut(animationSpec = tween(durationMillis = 200))
                    },
                    label = "now_playing_hero_lyrics_switch",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroHeight)
                ) { showingLyrics ->
                    if (showingLyrics) {
                        ZuneSyncedLyricsPanel(
                            track = track,
                            lyricsState = effectiveLyricsState,
                            positionMs = playback.positionMs,
                            preferences = preferences,
                            fallbackStyleIndex = playback.currentIndex.coerceAtLeast(0),
                            onSeekTo = onSeekTo,
                            onCloseLyrics = { showLyricsView = false },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        val canSwipeRight = preferences.swipeRightAction != TrackSwipeAction.NONE
                        val canSwipeLeft = preferences.swipeLeftAction != TrackSwipeAction.NONE
                        val swipeOffset = artworkSwipeOffsetX.value
                        val swipeProgress = (abs(swipeOffset) / horizontalThresholdPx).coerceIn(0f, 1f)
                        val isThresholdReached = abs(swipeOffset) >= horizontalThresholdPx

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (canSwipeRight || canSwipeLeft) {
                                        Modifier.pointerInput(
                                            track.id,
                                            preferences.swipeRightAction,
                                            preferences.swipeLeftAction
                                        ) {
                                            var crossedThresholdHaptic = false
                                            detectHorizontalDragGestures(
                                                onDragStart = {
                                                    crossedThresholdHaptic = false
                                                },
                                                onHorizontalDrag = { change, dragAmount ->
                                                    val candidate = artworkSwipeOffsetX.value + dragAmount * 0.72f
                                                    val clamped = when {
                                                        candidate > 0f && !canSwipeRight -> 0f
                                                        candidate < 0f && !canSwipeLeft -> 0f
                                                        else -> candidate.coerceIn(-maxHorizontalDragPx, maxHorizontalDragPx)
                                                    }
                                                    if (clamped != 0f) {
                                                        change.consume()
                                                    }
                                                    if (!crossedThresholdHaptic && abs(clamped) >= horizontalThresholdPx) {
                                                        crossedThresholdHaptic = true
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    } else if (crossedThresholdHaptic && abs(clamped) < horizontalThresholdPx * 0.7f) {
                                                        crossedThresholdHaptic = false
                                                    }
                                                    coroutineScope.launch {
                                                        artworkSwipeOffsetX.snapTo(clamped)
                                                    }
                                                },
                                                onDragEnd = {
                                                    val finalOffset = artworkSwipeOffsetX.value
                                                    when {
                                                        finalOffset >= horizontalThresholdPx && canSwipeRight -> {
                                                            if (!crossedThresholdHaptic) {
                                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            }
                                                            executeArtworkSwipeAction(preferences.swipeRightAction, true)
                                                        }
                                                        finalOffset <= -horizontalThresholdPx && canSwipeLeft -> {
                                                            if (!crossedThresholdHaptic) {
                                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            }
                                                            executeArtworkSwipeAction(preferences.swipeLeftAction, false)
                                                        }
                                                    }
                                                    coroutineScope.launch {
                                                        artworkSwipeOffsetX.animateTo(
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
                                                        artworkSwipeOffsetX.animateTo(
                                                            targetValue = 0f,
                                                            animationSpec = spring(
                                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                                stiffness = Spring.StiffnessMedium
                                                            )
                                                        )
                                                    }
                                                }
                                            )
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                                .then(
                                    if (preferences.syncedLyricsEnabled) {
                                        Modifier.clickable { showLyricsView = true }
                                    } else {
                                        Modifier
                                    }
                                )
                                .testTag("now_playing_artwork")
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        translationX = swipeOffset
                                        rotationZ = (swipeOffset / maxHorizontalDragPx) * 2.2f
                                    }
                            ) {
                                EditorialArtworkCanvas(
                                    styleIndex = playback.currentIndex.coerceAtLeast(0),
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

                            // Degradado suave hacia el color de fondo (70% de portada o transición sutil)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(
                                        if (preferences.coverGradientEnabled) heroHeight * 0.62f
                                        else heroHeight * 0.24f
                                    )
                                    .align(Alignment.BottomCenter)
                                    .background(
                                        Brush.verticalGradient(
                                            colorStops = arrayOf(
                                                0.0f to Color.Transparent,
                                                0.38f to backgroundColor.copy(
                                                    alpha = if (preferences.coverGradientEnabled) 0.34f else 0.15f
                                                ),
                                                0.74f to backgroundColor.copy(alpha = 0.85f),
                                                1.0f to backgroundColor
                                            )
                                        )
                                    )
                            )

                            // Indicador visual sutil durante el deslizamiento horizontal de la carátula
                            if (abs(swipeOffset) > 10f) {
                                val isRight = swipeOffset > 0f
                                val activeAction = if (isRight) {
                                    preferences.swipeRightAction
                                } else {
                                    preferences.swipeLeftAction
                                }
                                if (activeAction != TrackSwipeAction.NONE) {
                                    ArtworkSwipeFeedbackBadge(
                                        action = activeAction,
                                        isRightSwipe = isRight,
                                        isFavorite = track.isFavorite,
                                        progress = swipeProgress,
                                        isArmed = isThresholdReached,
                                        modifier = Modifier
                                            .align(if (isRight) Alignment.CenterStart else Alignment.CenterEnd)
                                            .padding(horizontal = 20.dp)
                                    )
                                }
                            }
                        }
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
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = track.title,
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
                                text = "${track.artist} · ${track.album}",
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = 15.sp,
                                color = zuneColors.mutedMeta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("now_playing_subtitle")
                            )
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
                        positionMs = playback.positionMs,
                        durationMs = playback.durationMs.coerceAtLeast(track.durationMs),
                        onSeekTo = onSeekTo
                    )

                    // Controles de transporte principales
                    NowPlayingTransportControls(
                        isPlaying = playback.isPlaying,
                        isBuffering = playback.isBuffering,
                        isShuffleEnabled = playback.isShuffleEnabled,
                        repeatMode = playback.repeatMode,
                        onToggleShuffle = onToggleShuffle,
                        onSkipPrevious = onSkipPrevious,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipNext = onSkipNext,
                        onCycleRepeatMode = onCycleRepeatMode
                    )

                    // Fila inferior: píldora de salida de audio (Bluetooth/Altavoz) + botón discreto Letras + botón circular Cola
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AudioOutputPill(
                            device = audioOutputState.activeDevice,
                            onClick = { showAudioOutputSheet = true }
                        )

                        val queueSurfaceColor = if (zuneColors.isDark) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            Color(0xFFF3F3F6)
                        }
                        val activeLyricsTint = if (zuneColors.isDark) {
                            Color(0xFFFF79B8)
                        } else {
                            ZunePalette.DeepMagenta
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (preferences.syncedLyricsEnabled) {
                                Surface(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickable { showLyricsView = !showLyricsView }
                                        .testTag("now_playing_lyrics_button"),
                                    shape = CircleShape,
                                    color = if (isLyricsVisible) zuneColors.softPink else queueSurfaceColor
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lyrics,
                                            contentDescription = stringResource(R.string.content_desc_lyrics),
                                            tint = if (isLyricsVisible) {
                                                activeLyricsTint
                                            } else {
                                                MaterialTheme.colorScheme.onBackground
                                            },
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                            }

                            Surface(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { showQueueSheet = true }
                                    .testTag("now_playing_queue_button"),
                                shape = CircleShape,
                                color = queueSurfaceColor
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
    positionMs: Long,
    durationMs: Long,
    onSeekTo: (Long) -> Unit
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val liveFraction = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(liveFraction) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }

    val displayedFraction = if (isDragging) dragFraction else liveFraction
    val displayedPositionMs = if (isDragging) {
        (dragFraction * safeDuration).toLong()
    } else {
        positionMs
    }

    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 10.dp else 8.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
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
                            isDragging = true
                            dragFraction = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val targetMs = (dragFraction * safeDuration).toLong()
                            isDragging = false
                            onSeekTo(targetMs)
                        },
                        onDragCancel = {
                            isDragging = false
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
            ) {
                val trackHeight = 4.5.dp.toPx()
                val centerY = size.height / 2f
                val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                val thumbPx = thumbRadius.toPx()
                val thumbX = (size.width * displayedFraction).coerceIn(thumbPx, size.width - thumbPx)

                // Pista inactiva
                drawRoundRect(
                    color = inactiveTrackColor,
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(size.width, trackHeight),
                    cornerRadius = corner
                )

                // Pista activa con gradiente Zune (#EC008C -> #F7941D)
                if (thumbX > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(ZunePalette.Magenta, ZunePalette.Orange),
                            startX = 0f,
                            endX = thumbX.coerceAtLeast(1f)
                        ),
                        topLeft = Offset(0f, centerY - trackHeight / 2f),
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
                    style = Stroke(width = 2.8.dp.toPx())
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = Track.formatDurationMs(displayedPositionMs),
                fontFamily = ZuneMonoFontFamily,
                fontSize = 12.5.sp,
                color = ZuneTheme.colors.mutedMeta,
                modifier = Modifier.testTag("now_playing_elapsed_time")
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

/**
 * Fila central de controles: Aleatorio, Anterior, botón Play/Pausa circular con gradiente y sombra,
 * Siguiente y Repetir.
 */
@Composable
private fun NowPlayingTransportControls(
    isPlaying: Boolean,
    isBuffering: Boolean,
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
            if (isBuffering) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.8.dp,
                    color = Color.White
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.content_desc_pause else R.string.content_desc_play
                    ),
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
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

/**
 * Píldora de salida de audio (`AudioManager`) con insignia gradiente Zune + nombre del dispositivo
 * Bluetooth/Audífonos/Altavoz conectado.
 */
@Composable
private fun AudioOutputPill(
    device: AudioOutputDeviceInfo,
    onClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val pillColor = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFFF3F3F6)
    }

    Surface(
        modifier = Modifier
            .height(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("now_playing_audio_output_pill"),
        shape = CircleShape,
        color = pillColor
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(zuneColors.accentDiagonalGradient),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = audioOutputCompactIconFor(device.type),
                    contentDescription = stringResource(R.string.content_desc_audio_output),
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }

            Text(
                text = device.name,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.5.sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 175.dp)
            )
        }
    }
}

/**
 * Retroalimentación visual discreta mostrada únicamente mientras el usuario desliza horizontalmente
 * la carátula en `NowPlayingScreen` según `swipeRightAction` / `swipeLeftAction`.
 */
@Composable
private fun ArtworkSwipeFeedbackBadge(
    action: TrackSwipeAction,
    isRightSwipe: Boolean,
    isFavorite: Boolean,
    progress: Float,
    isArmed: Boolean,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val icon: ImageVector = when (action) {
        TrackSwipeAction.TOGGLE_FAVORITE -> if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
        TrackSwipeAction.LIBRARY_TOGGLE -> if (isFavorite) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd
        TrackSwipeAction.ADD_TO_QUEUE -> Icons.AutoMirrored.Rounded.QueueMusic
        TrackSwipeAction.PLAY_NEXT -> if (isRightSwipe) Icons.Rounded.SkipPrevious else Icons.Rounded.SkipNext
        TrackSwipeAction.NONE -> Icons.Rounded.FavoriteBorder
    }
    val label: String = when (action) {
        TrackSwipeAction.TOGGLE_FAVORITE -> stringResource(R.string.settings_swipe_action_favorite)
        TrackSwipeAction.LIBRARY_TOGGLE -> stringResource(R.string.settings_swipe_action_library)
        TrackSwipeAction.ADD_TO_QUEUE -> stringResource(R.string.settings_swipe_action_queue)
        TrackSwipeAction.PLAY_NEXT -> stringResource(
            if (isRightSwipe) R.string.content_desc_previous else R.string.content_desc_next
        )
        TrackSwipeAction.NONE -> ""
    }

    val containerColor = if (isArmed) {
        MaterialTheme.colorScheme.primary
    } else if (zuneColors.isDark) {
        Color.Black.copy(alpha = 0.72f)
    } else {
        Color.White.copy(alpha = 0.90f)
    }
    val contentColor = if (isArmed) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onBackground
    }

    Surface(
        modifier = modifier
            .graphicsLayer {
                alpha = (0.25f + progress * 0.75f).coerceIn(0f, 1f)
                val scale = if (isArmed) 1.06f else 0.92f + progress * 0.08f
                scaleX = scale
                scaleY = scale
            }
            .testTag(if (isRightSwipe) "now_playing_swipe_right_feedback" else "now_playing_swipe_left_feedback"),
        shape = RoundedCornerShape(22.dp),
        color = containerColor,
        shadowElevation = if (isArmed) 10.dp else 4.dp,
        border = BorderStroke(
            width = 0.8.dp,
            color = if (isArmed) Color.Transparent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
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
            spectrum = AudioSpectrumSnapshot(
                bass = 0.72f,
                lowMid = 0.58f,
                mid = 0.64f,
                highMid = 0.41f,
                overall = 0.62f,
                bands = listOf(0.75f, 0.68f, 0.55f, 0.62f, 0.70f, 0.50f, 0.40f, 0.32f),
                isReceivingAudio = true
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
