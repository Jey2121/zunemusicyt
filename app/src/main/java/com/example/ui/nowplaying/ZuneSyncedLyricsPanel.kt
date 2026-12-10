package com.example.ui.nowplaying

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.lyrics.LyricLine
import com.example.domain.model.Track
import com.example.ui.home.LyricsUiState
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Componente editorial de letras integrado en el tercio inferior de la carátula en `NowPlayingScreen`.
 *
 * - Degradado vertical suave desde transparente (dejando intacta la parte superior de la portada)
 *   hasta el color sólido de fondo (`#FFFFFF` en tema Claro, `#000000` en tema AMOLED).
 * - Bloque centrado de 3 líneas para letras sincronizadas (anterior atenuada, actual grande en negrita
 *   y siguiente atenuada) con transición vertical suave al avanzar.
 * - Scroll vertical suave dentro de la misma zona para letras estáticas sin marcas de tiempo.
 * - Barra separadora horizontal de acento (36dp x 3dp, degradado magenta -> naranja) justo encima
 *   del título y artista de la pista.
 */
@Composable
internal fun ZuneSyncedLyricsPanel(
    track: Track,
    lyricsState: LyricsUiState,
    positionMs: Long,
    preferences: ZuneUserPreferences,
    zoneHeight: Dp,
    onSeekTo: (Long) -> Unit,
    onRetryLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val backgroundColor = MaterialTheme.colorScheme.background
    val zuneColors = ZuneTheme.colors
    val isDark = zuneColors.isDark

    val isTrackMismatch = lyricsState.trackId != null && lyricsState.trackId != track.id
    val isEffectivelyLoading = lyricsState.isLoading || isTrackMismatch || lyricsState.trackId == null
    val isSyncedMode = lyricsState.isSynced && lyricsState.lines.isNotEmpty()

    val activeLineIndex by remember(lyricsState.lines, positionMs, isSyncedMode) {
        derivedStateOf {
            if (isSyncedMode) findActiveLyricIndex(lyricsState.lines, positionMs) else -1
        }
    }

    val activeLineColor = if (isDark) Color.White else Color(0xFF0E0E12)
    val adjacentLineColor = if (isDark) Color(0xFF9E9EA8) else Color(0xFF6F6B70)
    val accentColor = if (isDark) Color(0xFFFF82C0) else ZunePalette.DeepMagenta

    // Degradado vertical suave en la zona inferior: transparente arriba -> fondo sólido abajo
    val bottomFadeGradient = remember(backgroundColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.Transparent,
                0.24f to backgroundColor.copy(alpha = 0.56f),
                0.50f to backgroundColor.copy(alpha = 0.88f),
                0.74f to backgroundColor.copy(alpha = 0.98f),
                1.0f to backgroundColor
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = zoneHeight)
            .background(bottomFadeGradient)
            .padding(top = 34.dp, bottom = 6.dp, start = 22.dp, end = 22.dp)
            .testTag("now_playing_lyrics_panel"),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom
        ) {
            when {
                isEffectivelyLoading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(92.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.2.dp,
                            color = accentColor
                        )
                        Text(
                            text = stringResource(R.string.lyrics_loading),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.5.sp,
                            color = adjacentLineColor,
                            modifier = Modifier.testTag("now_playing_lyrics_status_message")
                        )
                    }
                }

                lyricsState.isInstrumental -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(92.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.lyrics_instrumental),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = activeLineColor,
                            modifier = Modifier.testTag("now_playing_lyrics_status_message")
                        )
                    }
                }

                lyricsState.lines.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 92.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_unavailable),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.5.sp,
                            textAlign = TextAlign.Center,
                            color = adjacentLineColor,
                            modifier = Modifier.testTag("now_playing_lyrics_status_message")
                        )
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRetryLyrics)
                                .testTag("now_playing_lyrics_retry_button"),
                            shape = CircleShape,
                            color = accentColor.copy(alpha = if (isDark) 0.20f else 0.10f),
                            border = BorderStroke(0.8.dp, accentColor.copy(alpha = 0.36f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.lyrics_retry),
                                    tint = accentColor,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = stringResource(R.string.lyrics_retry),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.5.sp,
                                    color = accentColor
                                )
                            }
                        }
                    }
                }

                isSyncedMode -> {
                    SyncedThreeLineFocusBlock(
                        lines = lyricsState.lines,
                        activeIndex = activeLineIndex.coerceIn(0, lyricsState.lines.lastIndex),
                        activeLineColor = activeLineColor,
                        adjacentLineColor = adjacentLineColor,
                        showTranslation = preferences.lyricsTranslationEnabled,
                        showRomanization = preferences.lyricsRomanizationEnabled,
                        onSeekTo = onSeekTo
                    )
                }

                else -> {
                    StaticPlainLyricsScrollBlock(
                        trackId = track.id,
                        lines = lyricsState.lines,
                        primaryColor = activeLineColor,
                        secondaryColor = adjacentLineColor,
                        showTranslation = preferences.lyricsTranslationEnabled,
                        showRomanization = preferences.lyricsRomanizationEnabled,
                        scrollHeight = (zoneHeight - 54.dp).coerceIn(96.dp, 132.dp)
                    )
                }
            }

            // Indicador de acento inferior (36dp x 3dp, degradado magenta -> naranja)
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(36.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(ZunePalette.Magenta, ZunePalette.Orange)
                        )
                    )
                    .testTag("now_playing_lyrics_accent_bar")
            )
        }
    }
}

/**
 * Bloque centrado de 3 líneas visibles (anterior atenuada, actual grande en negrita y siguiente atenuada)
 * con desplazamiento vertical suave al cambiar de verso.
 */
@Composable
private fun SyncedThreeLineFocusBlock(
    lines: List<LyricLine>,
    activeIndex: Int,
    activeLineColor: Color,
    adjacentLineColor: Color,
    showTranslation: Boolean,
    showRomanization: Boolean,
    onSeekTo: (Long) -> Unit
) {
    AnimatedContent(
        targetState = activeIndex,
        transitionSpec = {
            val movingForward = targetState >= initialState
            val enter = slideInVertically(
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                initialOffsetY = { fullHeight -> if (movingForward) fullHeight / 3 else -fullHeight / 3 }
            ) + fadeIn(animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing))
            val exit = slideOutVertically(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                targetOffsetY = { fullHeight -> if (movingForward) -fullHeight / 3 else fullHeight / 3 }
            ) + fadeOut(animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing))
            enter togetherWith exit
        },
        label = "now_playing_3line_lyrics_transition",
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_lyrics_list")
    ) { index ->
        val previousLine = lines.getOrNull(index - 1)
        val currentLine = lines.getOrNull(index)
        val nextLine = lines.getOrNull(index + 1)

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Línea anterior (atenuada)
            AdjacentLyricText(
                line = previousLine,
                color = adjacentLineColor,
                testTag = "now_playing_lyric_previous",
                onSeekTo = onSeekTo
            )

            // Línea actual activa (grande, negrita, alto contraste)
            if (currentLine != null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = currentLine.text,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.5.sp,
                        lineHeight = 25.sp,
                        letterSpacing = (-0.45).sp,
                        textAlign = TextAlign.Center,
                        color = activeLineColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("now_playing_lyric_active")
                    )

                    if (showRomanization && !currentLine.romanizedText.isNullOrBlank()) {
                        Text(
                            text = currentLine.romanizedText,
                            fontFamily = ZuneBodyFontFamily,
                            fontStyle = FontStyle.Italic,
                            fontWeight = FontWeight.Normal,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            textAlign = TextAlign.Center,
                            color = adjacentLineColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (showTranslation && !currentLine.translatedText.isNullOrBlank()) {
                        Text(
                            text = currentLine.translatedText,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            textAlign = TextAlign.Center,
                            color = adjacentLineColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Línea siguiente (atenuada)
            AdjacentLyricText(
                line = nextLine,
                color = adjacentLineColor,
                testTag = "now_playing_lyric_next",
                onSeekTo = onSeekTo
            )
        }
    }
}

@Composable
private fun AdjacentLyricText(
    line: LyricLine?,
    color: Color,
    testTag: String,
    onSeekTo: (Long) -> Unit
) {
    if (line == null) {
        Spacer(modifier = Modifier.height(20.dp))
    } else {
        val interactionSource = remember { MutableInteractionSource() }
        Text(
            text = line.text,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            letterSpacing = (-0.15).sp,
            textAlign = TextAlign.Center,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = interactionSource,
                    indication = null
                ) {
                    onSeekTo(line.timestampMs)
                }
                .testTag(testTag)
        )
    }
}

/**
 * Respaldo desplazable verticalmente para letras en texto plano (sin marcas de tiempo)
 * dentro de la misma zona inferior con degradado suave.
 */
@Composable
private fun StaticPlainLyricsScrollBlock(
    trackId: String,
    lines: List<LyricLine>,
    primaryColor: Color,
    secondaryColor: Color,
    showTranslation: Boolean,
    showRomanization: Boolean,
    scrollHeight: Dp
) {
    val listState = rememberLazyListState()

    LaunchedEffect(trackId) {
        if (listState.firstVisibleItemIndex > 0) {
            listState.scrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .height(scrollHeight)
            .testTag("now_playing_lyrics_list"),
        contentPadding = PaddingValues(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        itemsIndexed(
            items = lines,
            key = { index, line -> "${index}_${line.text.hashCode()}" }
        ) { index, line ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("now_playing_lyric_line_$index"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = line.text,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.5.sp,
                    lineHeight = 21.sp,
                    textAlign = TextAlign.Center,
                    color = primaryColor.copy(alpha = 0.92f)
                )

                if (showRomanization && !line.romanizedText.isNullOrBlank()) {
                    Text(
                        text = line.romanizedText,
                        fontFamily = ZuneBodyFontFamily,
                        fontStyle = FontStyle.Italic,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.Center,
                        color = secondaryColor
                    )
                }

                if (showTranslation && !line.translatedText.isNullOrBlank()) {
                    Text(
                        text = line.translatedText,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.Center,
                        color = secondaryColor
                    )
                }
            }
        }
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
