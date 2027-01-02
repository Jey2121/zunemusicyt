package com.example.ui.moods

import com.example.ui.skins.ZuneAdaptiveBottomBar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.MoodPlaylistItem
import com.example.data.repository.MoodPlaylistSection
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.components.withOccurrenceKeys
import com.example.ui.home.FloatingZuneMiniPlayer
import com.example.ui.home.MoodDetailUiState
import com.example.ui.home.PlaybackUiState
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.skins.skinFontFamily
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Pantalla de detalle de un estado de ánimo ("Momentos" -> playlists curadas de YouTube Music).
 * Muestra la cabecera editorial con el nombre del estado de ánimo (ej. "Calma"), estado de carga,
 * manejo de errores con botón Reintentar y todas las playlists y mezclas curadas agrupadas por sección.
 */
@Composable
fun MoodCategoryDetailScreen(
    state: MoodDetailUiState,
    playback: PlaybackUiState,
    preferences: ZuneUserPreferences,
    onNavigateBack: () -> Unit,
    onRetry: () -> Unit,
    onPlaylistClick: (MoodPlaylistItem) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSkipPrevious: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val moodTint = remember(state.mood, zuneColors.isDark, isNocheVerde) {
        val mood = state.mood
        when {
            isNocheVerde -> NocheVerdePalette.Accent
            mood?.stripeColorArgb != null && mood.stripeColorArgb != 0L -> {
                Color((0xFF000000L or (mood.stripeColorArgb and 0x00FFFFFFL)))
            }
            mood != null -> Color(if (zuneColors.isDark) mood.pastelDarkHex else mood.pastelLightHex)
            else -> ZunePalette.Magenta
        }
    }
    val topGlowBrush = remember(moodTint, zuneColors.isDark, isNocheVerde) {
        Brush.verticalGradient(
            colors = listOf(
                if (isNocheVerde) Color.Transparent else moodTint.copy(alpha = if (zuneColors.isDark) 0.24f else 0.16f),
                Color.Transparent
            )
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("mood_category_detail_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            ZuneAdaptiveBottomBar(
                track = playback.currentTrack,
                playback = playback,
                swipeUpEnabled = preferences.swipeUpMiniPlayerToOpen,
                onOpenNowPlaying = onOpenNowPlaying,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Sutil aura editorial superior teñida con el color del momento (compatible con Light y AMOLED)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(topGlowBrush)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "mood_detail_header", contentType = "mood_header") {
                    MoodDetailEditorialHeader(
                        title = state.title.ifBlank { state.mood?.title.orEmpty() },
                        totalPlaylists = state.totalPlaylists,
                        isLoading = state.isLoading,
                        onNavigateBack = onNavigateBack
                    )
                }

                when {
                    state.isLoading -> {
                        item(key = "mood_detail_loading", contentType = "mood_loading") {
                            MoodDetailLoadingCard(
                                moodTitle = state.title.ifBlank { state.mood?.title.orEmpty() }
                            )
                        }
                    }

                    !state.errorMessage.isNullOrBlank() && state.sections.isEmpty() -> {
                        item(key = "mood_detail_error", contentType = "mood_error") {
                            MoodDetailErrorCard(
                                message = state.errorMessage,
                                onRetry = onRetry
                            )
                        }
                    }

                    state.sections.isEmpty() -> {
                        item(key = "mood_detail_empty", contentType = "mood_empty") {
                            MoodDetailErrorCard(
                                message = stringResource(R.string.mood_detail_empty),
                                onRetry = onRetry
                            )
                        }
                    }

                    else -> {
                        state.sections.forEachIndexed { sectionIndex, section ->
                            moodCuratedPlaylistSectionItems(
                                section = section,
                                sectionIndex = sectionIndex,
                                onPlaylistClick = onPlaylistClick
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoodDetailEditorialHeader(
    title: String,
    totalPlaylists: Int,
    isLoading: Boolean,
    onNavigateBack: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, zuneColors.hairlineDivider)
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mood_detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.content_desc_back),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.mood_detail_eyebrow),
                    fontFamily = skinFontFamily(ZuneMonoFontFamily),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    letterSpacing = if (isNocheVerdeSkin()) 0.8.sp else 1.4.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = title.ifBlank { stringResource(R.string.home_tab_moments) },
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    letterSpacing = (-0.8).sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("mood_detail_title")
                )
            }
        }

        if (!isLoading && totalPlaylists > 0) {
            Text(
                text = stringResource(R.string.mood_detail_playlists_count, totalPlaylists),
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.sp,
                color = zuneColors.mutedMeta,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = zuneColors.hairlineDivider.copy(alpha = 0.75f)
        )
    }
}

private fun LazyListScope.moodCuratedPlaylistSectionItems(
    section: MoodPlaylistSection,
    sectionIndex: Int,
    onPlaylistClick: (MoodPlaylistItem) -> Unit
) {
    val sectionKeyPrefix = "mood_sec_${sectionIndex}_${section.title}"
    val keyedRows = section.playlists.chunked(2).withOccurrenceKeys("${sectionKeyPrefix}_row") { rowItems ->
        rowItems.joinToString("|") { it.browseId.ifBlank { it.title } }
    }

    item(
        key = "${sectionKeyPrefix}_header",
        contentType = "mood_playlist_section_header"
    ) {
        Text(
            text = section.title,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 19.sp,
            letterSpacing = (-0.3).sp,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = 8.dp
                )
        )
    }

    itemsIndexed(
        items = keyedRows,
        key = { _, entry -> entry.key },
        contentType = { _, _ -> "mood_playlist_grid_row" }
    ) { rowIndex, entry ->
        val rowItems = entry.item
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            rowItems.forEachIndexed { colIndex, playlist ->
                MoodCuratedPlaylistCard(
                    playlist = playlist,
                    fallbackIndex = sectionIndex * 7 + rowIndex * 2 + colIndex,
                    onClick = { onPlaylistClick(playlist) },
                    modifier = Modifier.weight(1f)
                )
            }
            if (rowItems.size == 1) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MoodCuratedPlaylistCard(
    playlist: MoodPlaylistItem,
    fallbackIndex: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val cardShape = RoundedCornerShape(if (isNocheVerde) 12.dp else 20.dp)
    val fallbackBrush = remember(fallbackIndex, isNocheVerde) {
        val palettes = if (isNocheVerde) {
            listOf(
                listOf(Color(0xFF1F3D2B), Color(0xFF121212)),
                listOf(Color(0xFF233845), Color(0xFF1A1A1A)),
                listOf(Color(0xFF2A2A2A), Color(0xFF181818)),
                listOf(Color(0xFF1B3A34), Color(0xFF121212))
            )
        } else {
            listOf(
                listOf(Color(0xFFB8006D), Color(0xFFFF6B35)),
                listOf(Color(0xFF3E4EB8), Color(0xFF00B4D8)),
                listOf(Color(0xFF1F7A6E), Color(0xFF72C472)),
                listOf(Color(0xFF7B2CBF), Color(0xFFE040FB)),
                listOf(Color(0xFFC85A17), Color(0xFFF4B942)),
                listOf(Color(0xFF283845), Color(0xFF6B8E9B))
            )
        }
        Brush.linearGradient(palettes[fallbackIndex % palettes.size])
    }

    Surface(
        shape = cardShape,
        color = if (isNocheVerde) NocheVerdePalette.Pill else MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (isNocheVerde) null else BorderStroke(1.dp, zuneColors.hairlineDivider.copy(alpha = 0.7f)),
        modifier = modifier
            .clip(cardShape)
            .clickable(onClick = onClick)
            .testTag("mood_playlist_card_${playlist.browseId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(fallbackBrush),
                contentAlignment = Alignment.Center
            ) {
                if (!playlist.artworkUri.isNullOrBlank()) {
                    val artworkRequest = rememberZuneImageRequest(
                        data = playlist.artworkUri,
                        width = 180.dp,
                        crossfadeMs = 140
                    )
                    AsyncImage(
                        model = artworkRequest,
                        contentDescription = playlist.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(38.dp)
                    )
                }

                // Insignia táctil discreta de reproducción en esquina inferior derecha
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (isNocheVerde) NocheVerdePalette.Accent else Color.Black.copy(alpha = 0.62f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = playlist.title,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (playlist.subtitle.isNotBlank()) {
                    Text(
                        text = playlist.subtitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = zuneColors.mutedMeta,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MoodDetailLoadingCard(moodTitle: String) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, ZuneTheme.colors.hairlineDivider),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("mood_detail_loading_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(34.dp),
                strokeWidth = 3.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = stringResource(R.string.mood_detail_loading, moodTitle.ifBlank { "este momento" }),
                fontFamily = ZuneBodyFontFamily,
                fontSize = 14.sp,
                color = ZuneTheme.colors.mutedMeta,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun MoodDetailErrorCard(
    message: String,
    onRetry: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, ZuneTheme.colors.hairlineDivider),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("mood_detail_error_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WifiOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = stringResource(R.string.mood_detail_error_title),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.sp,
                color = ZuneTheme.colors.mutedMeta,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onRetry,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("mood_detail_retry_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.moments_retry_cta),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }
    }
}
