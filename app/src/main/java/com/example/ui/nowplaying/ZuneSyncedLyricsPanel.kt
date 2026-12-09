package com.example.ui.nowplaying

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.R
import com.example.data.local.preferences.LyricsAnimationStyle
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.lyrics.LyricLine
import com.example.domain.model.Track
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.home.LyricsUiState
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneEditorialTitleFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Panel editorial de letras sincronizadas en tiempo real para `NowPlayingScreen`.
 *
 * Respeta automáticamente todas las preferencias visuales de Ajustes:
 * - [LyricsAnimationStyle.SIMPLE], [LyricsAnimationStyle.FADE] y [LyricsAnimationStyle.FLUID]
 * - Resaltado en píldora flotante suave (`floatingLyricsEnabled`)
 * - Línea secundaria de romanización (`lyricsRomanizationEnabled`) y traducción (`lyricsTranslationEnabled`)
 * - Toque en cualquier línea para saltar al instante (`onSeekTo(line.timestampMs)`)
 */
@Composable
internal fun ZuneSyncedLyricsPanel(
    track: Track,
    lyricsState: LyricsUiState,
    positionMs: Long,
    preferences: ZuneUserPreferences,
    fallbackStyleIndex: Int,
    onSeekTo: (Long) -> Unit,
    onCloseLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val backgroundColor = MaterialTheme.colorScheme.background
    val zuneColors = ZuneTheme.colors
    val listState = rememberLazyListState()
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var userHoldUntilResume by remember { mutableStateOf(false) }

    val activeLineIndex by remember(lyricsState.lines, positionMs) {
        derivedStateOf {
            findActiveLyricIndex(lyricsState.lines, positionMs)
        }
    }

    // Pausa temporal del auto-scroll si el usuario desplaza manualmente para leer adelante/atrás
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            userHoldUntilResume = true
        } else if (userHoldUntilResume) {
            delay(2_400L)
            userHoldUntilResume = false
        }
    }

    // Reiniciar scroll al cambiar de canción
    LaunchedEffect(track.id) {
        userHoldUntilResume = false
        if (listState.firstVisibleItemIndex > 0) {
            listState.scrollToItem(0)
        }
    }

    // Auto-scroll suave sincronizado con positionMs manteniendo la línea activa centrada
    LaunchedEffect(activeLineIndex, lyricsState.lines.size, userHoldUntilResume, viewportHeightPx) {
        if (userHoldUntilResume) return@LaunchedEffect
        if (activeLineIndex < 0 || activeLineIndex >= lyricsState.lines.size) return@LaunchedEffect
        val targetOffset = if (viewportHeightPx > 0) -(viewportHeightPx / 3) else -120
        listState.animateScrollToItem(
            index = activeLineIndex,
            scrollOffset = targetOffset
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor)
            .onSizeChanged { viewportHeightPx = it.height }
            .testTag("now_playing_lyrics_panel")
    ) {
        // Fondo atmosférico sutil derivado de la carátula para mantener coherencia visual sin restar legibilidad
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (zuneColors.isDark) 0.16f else 0.11f }
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleIndex.coerceAtLeast(0),
                modifier = Modifier.fillMaxSize()
            )
            if (!track.artworkUri.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(track.artworkUri)
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Velo de contraste sobre la carátula tenue
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    backgroundColor.copy(alpha = if (zuneColors.isDark) 0.72f else 0.78f)
                )
        )

        when {
            lyricsState.isLoading -> {
                LyricsStatusPlaceholder(
                    icon = {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.6.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    message = stringResource(R.string.lyrics_loading),
                    hint = stringResource(R.string.lyrics_tap_hint),
                    onClick = onCloseLyrics
                )
            }

            lyricsState.isInstrumental -> {
                LyricsStatusPlaceholder(
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                    },
                    message = stringResource(R.string.lyrics_instrumental),
                    hint = stringResource(R.string.lyrics_tap_hint),
                    onClick = onCloseLyrics
                )
            }

            lyricsState.lines.isEmpty() -> {
                LyricsStatusPlaceholder(
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = null,
                            tint = zuneColors.mutedMeta,
                            modifier = Modifier.size(30.dp)
                        )
                    },
                    message = stringResource(R.string.lyrics_unavailable),
                    hint = stringResource(R.string.lyrics_tap_hint),
                    onClick = onCloseLyrics
                )
            }

            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .testTag("now_playing_lyrics_list"),
                    contentPadding = PaddingValues(
                        start = 22.dp,
                        end = 22.dp,
                        top = 56.dp,
                        bottom = 72.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = lyricsState.lines,
                        key = { index, line -> "${index}_${line.timestampMs}" }
                    ) { index, line ->
                        val distance = if (activeLineIndex >= 0) abs(index - activeLineIndex) else index
                        val isActive = index == activeLineIndex
                        val isPast = activeLineIndex >= 0 && index < activeLineIndex

                        ZuneLyricLineItem(
                            index = index,
                            line = line,
                            isActive = isActive,
                            isPast = isPast,
                            distanceFromActive = distance,
                            animationStyle = preferences.lyricsAnimationStyle,
                            floatingPillEnabled = preferences.floatingLyricsEnabled,
                            showTranslation = preferences.lyricsTranslationEnabled,
                            showRomanization = preferences.lyricsRomanizationEnabled,
                            onClick = {
                                userHoldUntilResume = false
                                onSeekTo(line.timestampMs)
                            }
                        )
                    }
                }
            }
        }

        // Fundido superior sutil para entrada orgánica de las líneas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            backgroundColor,
                            backgroundColor.copy(alpha = 0.72f),
                            Color.Transparent
                        )
                    )
                )
        )

        // Fundido inferior hacia el fondo para enlazarse limpiamente con el título de la pista
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            backgroundColor.copy(alpha = 0.76f),
                            backgroundColor
                        )
                    )
                )
        )
    }
}

@Composable
private fun ZuneLyricLineItem(
    index: Int,
    line: LyricLine,
    isActive: Boolean,
    isPast: Boolean,
    distanceFromActive: Int,
    animationStyle: LyricsAnimationStyle,
    floatingPillEnabled: Boolean,
    showTranslation: Boolean,
    showRomanization: Boolean,
    onClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val onBackground = MaterialTheme.colorScheme.onBackground
    val activeAccent = if (zuneColors.isDark) Color(0xFFFF79B8) else ZunePalette.DeepMagenta

    val targetAlpha = when (animationStyle) {
        LyricsAnimationStyle.SIMPLE -> if (isActive) 1f else if (isPast) 0.42f else 0.56f
        LyricsAnimationStyle.FADE -> when {
            isActive -> 1f
            distanceFromActive == 1 -> 0.46f
            distanceFromActive == 2 -> 0.30f
            else -> 0.18f
        }
        LyricsAnimationStyle.FLUID -> when {
            isActive -> 1f
            distanceFromActive == 1 -> 0.48f
            distanceFromActive == 2 -> 0.28f
            else -> 0.16f
        }
    }

    val animatedAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = when (animationStyle) {
            LyricsAnimationStyle.SIMPLE -> tween(durationMillis = 120)
            LyricsAnimationStyle.FADE -> tween(durationMillis = 380)
            LyricsAnimationStyle.FLUID -> spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessLow
            )
        },
        label = "lyric_line_alpha"
    )

    val animatedScale by animateFloatAsState(
        targetValue = when {
            animationStyle == LyricsAnimationStyle.FLUID && isActive -> 1.035f
            animationStyle == LyricsAnimationStyle.FLUID -> 0.965f
            animationStyle == LyricsAnimationStyle.FADE && isActive -> 1.015f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "lyric_line_scale"
    )

    val animatedTranslationY by animateFloatAsState(
        targetValue = if (animationStyle == LyricsAnimationStyle.FLUID) {
            when {
                isActive -> 0f
                isPast -> -4f
                else -> 4f
            }
        } else {
            0f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "lyric_line_translation"
    )

    val textColor by animateColorAsState(
        targetValue = when {
            isActive && floatingPillEnabled -> activeAccent
            isActive -> onBackground
            else -> onBackground
        },
        animationSpec = tween(durationMillis = if (animationStyle == LyricsAnimationStyle.SIMPLE) 140 else 280),
        label = "lyric_line_color"
    )

    val pillColor by animateColorAsState(
        targetValue = if (isActive && floatingPillEnabled) zuneColors.softPink else Color.Transparent,
        animationSpec = tween(durationMillis = 240),
        label = "lyric_pill_bg"
    )

    val pillBorderColor = if (isActive && floatingPillEnabled) {
        activeAccent.copy(alpha = if (zuneColors.isDark) 0.28f else 0.16f)
    } else {
        Color.Transparent
    }

    val shape = RoundedCornerShape(18.dp)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .graphicsLayer {
                alpha = animatedAlpha
                scaleX = animatedScale
                scaleY = animatedScale
                translationY = animatedTranslationY
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("now_playing_lyric_line_$index"),
        shape = shape,
        color = pillColor,
        border = BorderStroke(0.8.dp, pillBorderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (isActive && floatingPillEnabled) 14.dp else 4.dp,
                    vertical = if (isActive && floatingPillEnabled) 10.dp else 6.dp
                ),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = line.text,
                fontFamily = if (isActive) ZuneEditorialTitleFamily else ZuneBodyFontFamily,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = if (isActive) 21.sp else 18.sp,
                lineHeight = if (isActive) 27.sp else 24.sp,
                letterSpacing = if (isActive) (-0.3).sp else 0.sp,
                color = textColor
            )

            if (showRomanization && !line.romanizedText.isNullOrBlank()) {
                Text(
                    text = line.romanizedText,
                    fontFamily = ZuneBodyFontFamily,
                    fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = zuneColors.mutedMeta
                )
            }

            if (showTranslation && !line.translatedText.isNullOrBlank()) {
                Text(
                    text = line.translatedText,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.5.sp,
                    lineHeight = 18.sp,
                    color = if (isActive) {
                        onBackground.copy(alpha = 0.78f)
                    } else {
                        zuneColors.mutedMeta
                    }
                )
            }
        }
    }
}

@Composable
private fun LyricsStatusPlaceholder(
    icon: @Composable () -> Unit,
    message: String,
    hint: String,
    onClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon()
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = message,
            fontFamily = ZuneEditorialTitleFamily,
            fontWeight = FontWeight.Light,
            fontSize = 20.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = hint,
            fontFamily = ZuneBodyFontFamily,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            color = zuneColors.mutedMeta
        )
    }
}

/**
 * Encuentra el índice de la línea activa para [positionMs] aplicando un pequeño adelanto visual
 * de 180 ms para que la transición acompañe naturalmente la voz.
 */
internal fun findActiveLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    if (lines.isEmpty()) return -1
    val effectiveMs = positionMs + 180L
    if (effectiveMs < lines.first().timestampMs) return 0

    var low = 0
    var high = lines.lastIndex
    var best = 0
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lines[mid].timestampMs <= effectiveMs) {
            best = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return best
}
