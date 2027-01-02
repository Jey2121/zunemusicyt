package com.example.ui.skins

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.example.R
import com.example.audio.AudioOutputState
import com.example.audio.AudioOutputType
import com.example.domain.model.Track
import com.example.playback.LocalPlaybackPositionFlow
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.FloatingZuneMiniPlayer
import com.example.ui.home.PlaybackUiState
import com.example.ui.nowplaying.audioOutputCompactIconFor
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.LocalIsObscuredByPlayer
import com.example.ui.theme.LocalNavAnimatedVisibilityScope
import com.example.ui.theme.LocalNowPlayingSharedScopeTag
import com.example.ui.theme.LocalSharedTransitionScope
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.nowPlayingSharedArtworkKey
import com.example.ui.theme.sharedArtworkBoundsTransform
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Envoltorio de barra inferior adaptativo según el skin activo:
 * - En [ZuneSkin.CLASSIC] delega directamente a [FloatingZuneMiniPlayer] sin alterar ningún píxel.
 * - En [ZuneSkin.NOCHE_VERDE] muestra la barra inferior (Inicio / Buscar / Tu biblioteca) y,
 *   cuando hay pista activa, el mini reproductor flotante sobre ella.
 */
@Composable
fun ZuneAdaptiveBottomBar(
    track: Track?,
    playback: PlaybackUiState,
    swipeUpEnabled: Boolean,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit
) {
    val activeSkin = LocalZuneSkin.current
    val chromeController = LocalZuneSkinChrome.current
    if (activeSkin == ZuneSkin.NOCHE_VERDE && chromeController != null) {
        NocheVerdeBottomChrome(
            track = track,
            playback = playback,
            swipeUpEnabled = swipeUpEnabled,
            chromeController = chromeController,
            onOpenNowPlaying = onOpenNowPlaying,
            onTogglePlayPause = onTogglePlayPause
        )
    } else if (track != null) {
        FloatingZuneMiniPlayer(
            track = track,
            playback = playback,
            swipeUpEnabled = swipeUpEnabled,
            onOpenNowPlaying = onOpenNowPlaying,
            onTogglePlayPause = onTogglePlayPause,
            onSkipNext = onSkipNext
        )
    }
}

@Composable
internal fun NocheVerdeBottomChrome(
    track: Track?,
    playback: PlaybackUiState,
    swipeUpEnabled: Boolean,
    chromeController: ZuneSkinChromeController,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit
) {
    val fadeBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                NocheVerdePalette.Background.copy(alpha = 0.88f),
                NocheVerdePalette.Background
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(fadeBrush),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (track != null) {
            NocheVerdeFloatingMiniPlayer(
                track = track,
                playback = playback,
                swipeUpEnabled = swipeUpEnabled,
                audioOutputStateFlow = chromeController.audioOutputStateFlow,
                onOpenAudioOutput = chromeController.onOpenAudioOutput,
                onToggleFavorite = { chromeController.onToggleFavorite(track.id) },
                onOpenNowPlaying = onOpenNowPlaying,
                onTogglePlayPause = onTogglePlayPause
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        NocheVerdeBottomNavBar(
            activeTab = chromeController.activeNavTab,
            onSelectTab = chromeController.onSelectNavTab
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NocheVerdeFloatingMiniPlayer(
    track: Track,
    playback: PlaybackUiState,
    swipeUpEnabled: Boolean,
    audioOutputStateFlow: StateFlow<AudioOutputState>,
    onOpenAudioOutput: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val latestOnOpenNowPlaying by rememberUpdatedState(onOpenNowPlaying)
    val latestSwipeUpEnabled by rememberUpdatedState(swipeUpEnabled)
    val latestAnimConfig by rememberUpdatedState(LocalAnimationConfig.current)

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
    val cardShape = RoundedCornerShape(10.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 620.dp)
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
                                if (!hasTriggered) animateBackY()
                                activePointerId = null
                                hasTriggered = false
                                continue
                            }

                            if (hasTriggered) {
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
                .clip(cardShape)
                .testTag("noche_verde_mini_player"),
            shape = cardShape,
            color = NocheVerdePalette.MiniPlayerSurface,
            shadowElevation = 8.dp,
            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.08f))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                onClickLabel = openPlayerLabel,
                                onClick = onOpenNowPlaying
                            )
                            .padding(vertical = 8.dp, horizontal = 2.dp)
                            .testTag("mini_player_track_area"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        NocheVerdeMiniArtwork(track = track)

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = track.title,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp,
                                lineHeight = 17.sp,
                                color = NocheVerdePalette.OnBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = 12.sp,
                                lineHeight = 15.sp,
                                color = NocheVerdePalette.MutedMeta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    NocheVerdeAudioOutputButton(
                        audioOutputStateFlow = audioOutputStateFlow,
                        onClick = onOpenAudioOutput
                    )

                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.testTag("noche_verde_mini_player_favorite")
                    ) {
                        Icon(
                            imageVector = if (track.isFavorite) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = stringResource(
                                if (track.isFavorite) R.string.auto_action_favorite_remove else R.string.auto_action_favorite_add
                            ),
                            tint = if (track.isFavorite) {
                                NocheVerdePalette.Accent
                            } else {
                                NocheVerdePalette.OnBackground
                            },
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.testTag("mini_player_play_pause")
                    ) {
                        Icon(
                            imageVector = if (playback.playWhenReady) {
                                Icons.Rounded.Pause
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = stringResource(
                                if (playback.playWhenReady) R.string.content_desc_pause else R.string.content_desc_play
                            ),
                            tint = NocheVerdePalette.OnBackground,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                NocheVerdeMiniProgressBar(
                    durationMs = playback.durationMs.coerceAtLeast(track.durationMs),
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NocheVerdeMiniArtwork(track: Track) {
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
    var hasArtworkLoadError by remember(track.id, track.artworkUri) { mutableStateOf(false) }
    val artworkShape = RoundedCornerShape(6.dp)
    val canShareArtwork = animConfig.enabled &&
        sharedTransitionScope != null &&
        navAnimatedVisibilityScope != null &&
        navAnimatedVisibilityScope.transition.targetState == EnterExitState.Visible

    Box(
        modifier = Modifier
            .size(44.dp)
            .aspectRatio(1f)
            .clip(artworkShape)
            .background(NocheVerdePalette.MiniPlayerSurface),
        contentAlignment = Alignment.Center
    ) {
        if (canShareArtwork) {
            AnimatedVisibility(
                visible = !isObscuredByPlayer,
                enter = fadeIn(animationSpec = animConfig.scaledTween(140, FastOutSlowInEasing)),
                exit = fadeOut(animationSpec = animConfig.scaledTween(120, FastOutSlowInEasing)),
                modifier = Modifier.fillMaxSize()
            ) {
                with(sharedTransitionScope) {
                    Box(
                        modifier = Modifier
                            .sharedElement(
                                sharedContentState = rememberSharedContentState(key = sharedArtworkKey),
                                animatedVisibilityScope = this@AnimatedVisibility,
                                boundsTransform = sharedBoundsTransform,
                                clipInOverlayDuringTransition = OverlayClip(artworkShape)
                            )
                            .fillMaxSize()
                            .aspectRatio(1f)
                            .clip(artworkShape)
                            .background(NocheVerdePalette.Pill),
                        contentAlignment = Alignment.Center
                    ) {
                        NocheVerdeArtworkImage(
                            artworkRequest = artworkRequest,
                            title = track.title,
                            hasError = hasArtworkLoadError,
                            onError = { hasArtworkLoadError = true }
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(artworkShape)
                    .background(NocheVerdePalette.Pill),
                contentAlignment = Alignment.Center
            ) {
                NocheVerdeArtworkImage(
                    artworkRequest = artworkRequest,
                    title = track.title,
                    hasError = hasArtworkLoadError,
                    onError = { hasArtworkLoadError = true }
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeArtworkImage(
    artworkRequest: Any?,
    title: String,
    hasError: Boolean,
    onError: () -> Unit
) {
    if (artworkRequest != null && !hasError) {
        AsyncImage(
            model = artworkRequest,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            onState = { state ->
                if (state is AsyncImagePainter.State.Error) {
                    onError()
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    } else {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = title,
            tint = NocheVerdePalette.MutedMeta,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun NocheVerdeAudioOutputButton(
    audioOutputStateFlow: StateFlow<AudioOutputState>,
    onClick: () -> Unit
) {
    val outputState by audioOutputStateFlow.collectAsStateWithLifecycle()
    val isExternalActive = outputState.isCasting ||
        (outputState.activeDevice.type != AudioOutputType.PHONE &&
            outputState.activeDevice.type != AudioOutputType.SPEAKER)
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag("noche_verde_mini_player_audio_output")
    ) {
        Icon(
            imageVector = audioOutputCompactIconFor(outputState.activeDevice.type),
            contentDescription = stringResource(R.string.content_desc_audio_output),
            tint = if (isExternalActive) {
                NocheVerdePalette.Accent
            } else {
                NocheVerdePalette.MutedMeta
            },
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun NocheVerdeMiniProgressBar(
    durationMs: Long,
    modifier: Modifier = Modifier
) {
    val positionState = LocalPlaybackPositionFlow.current.collectAsStateWithLifecycle()
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .drawBehind {
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(
                    color = NocheVerdePalette.ProgressTrack,
                    size = size,
                    cornerRadius = radius
                )
                val fraction = if (durationMs > 0L) {
                    (positionState.value.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                if (fraction > 0f) {
                    drawRoundRect(
                        color = NocheVerdePalette.Accent,
                        size = Size(width = size.width * fraction, height = size.height),
                        cornerRadius = radius
                    )
                }
            }
    )
}

@Composable
private fun NocheVerdeBottomNavBar(
    activeTab: NocheVerdeNavTab,
    onSelectTab: (NocheVerdeNavTab) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NocheVerdePalette.NavBarBackground)
            .navigationBarsPadding()
            .testTag("noche_verde_bottom_nav")
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = NocheVerdePalette.Divider.copy(alpha = 0.7f)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NocheVerdeNavBarItem(
                label = stringResource(R.string.skin_nv_nav_home),
                selectedIcon = Icons.Rounded.Home,
                unselectedIcon = Icons.Outlined.Home,
                selected = activeTab == NocheVerdeNavTab.INICIO,
                testTag = "noche_verde_nav_inicio",
                onClick = { onSelectTab(NocheVerdeNavTab.INICIO) },
                modifier = Modifier.weight(1f)
            )
            NocheVerdeNavBarItem(
                label = stringResource(R.string.skin_nv_nav_search),
                selectedIcon = Icons.Rounded.Search,
                unselectedIcon = Icons.Outlined.Search,
                selected = activeTab == NocheVerdeNavTab.BUSCAR,
                testTag = "noche_verde_nav_buscar",
                onClick = { onSelectTab(NocheVerdeNavTab.BUSCAR) },
                modifier = Modifier.weight(1f)
            )
            NocheVerdeNavBarItem(
                label = stringResource(R.string.skin_nv_nav_library),
                selectedIcon = Icons.Rounded.LibraryMusic,
                unselectedIcon = Icons.Outlined.LibraryMusic,
                selected = activeTab == NocheVerdeNavTab.BIBLIOTECA,
                testTag = "noche_verde_nav_biblioteca",
                onClick = { onSelectTab(NocheVerdeNavTab.BIBLIOTECA) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun NocheVerdeNavBarItem(
    label: String,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentColor = if (selected) NocheVerdePalette.OnBackground else NocheVerdePalette.MutedMeta
    val iconTint = if (selected) NocheVerdePalette.Accent else NocheVerdePalette.MutedMeta
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = NocheVerdePalette.Accent.copy(alpha = 0.3f)),
                onClick = onClick
            )
            .padding(vertical = 6.dp, horizontal = 4.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
    ) {
        Icon(
            imageVector = if (selected) selectedIcon else unselectedIcon,
            contentDescription = label,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
