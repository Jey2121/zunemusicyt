package com.example.ui.podcasts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.domain.model.PodcastEpisode
import com.example.domain.model.PodcastEpisodeProgress
import com.example.domain.model.PodcastShow
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.PlaybackUiState
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.ZuneAdaptiveBottomBar
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneEditorialTitleFamily
import com.example.ui.theme.ZuneTheme

/**
 * Pantalla compartida de detalle de un programa de podcast (cabecera, botón Seguir/Siguiendo y episodios).
 */
@Composable
fun PodcastShowDetailScreen(
    state: PodcastShowDetailUiState,
    progressByEpisodeId: Map<String, PodcastEpisodeProgress>,
    playback: PlaybackUiState,
    swipeUpMiniPlayerEnabled: Boolean,
    onBack: () -> Unit,
    onToggleFollow: (PodcastShow) -> Unit,
    onPlayEpisode: (PodcastEpisode, List<PodcastEpisode>) -> Unit,
    onRetry: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val show = state.show
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else zuneColors.accentColor.deepColor
    val activeTrackId = playback.currentTrack?.id
    val isPlaying = playback.isPlaying

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("podcast_show_detail_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            ZuneAdaptiveBottomBar(
                track = playback.currentTrack,
                playback = playback,
                swipeUpEnabled = swipeUpMiniPlayerEnabled,
                onOpenNowPlaying = onOpenNowPlaying,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("podcast_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.content_desc_back),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        text = show?.title.orEmpty(),
                        fontFamily = if (isNocheVerde) ZuneBodyFontFamily else ZuneEditorialTitleFamily,
                        fontWeight = if (isNocheVerde) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 120.dp)
                ) {
                    if (show != null) {
                        item(key = "podcast_detail_header") {
                            PodcastShowHeader(
                                show = show,
                                isFollowed = state.isFollowed,
                                onToggleFollow = { onToggleFollow(show) }
                            )
                        }

                        if (show.description.isNotBlank()) {
                            item(key = "podcast_detail_description") {
                                Text(
                                    text = show.description,
                                    fontFamily = ZuneBodyFontFamily,
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp,
                                    color = zuneColors.mutedMeta,
                                    maxLines = 5,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                                )
                            }
                        }

                        item(key = "podcast_detail_divider") {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                                thickness = 0.75.dp,
                                color = zuneColors.hairlineDivider
                            )
                        }
                    }

                    item(key = "podcast_detail_episodes_title") {
                        PodcastSectionTitle(
                            title = stringResource(R.string.podcasts_episodes_heading),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                    }

                    when {
                        state.isLoading && state.episodes.isEmpty() -> {
                            item(key = "podcast_detail_loading") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(30.dp),
                                        strokeWidth = 2.6.dp,
                                        color = accent
                                    )
                                }
                            }
                        }

                        state.errorMessage != null && state.episodes.isEmpty() -> {
                            item(key = "podcast_detail_error") {
                                PodcastRetryCard(
                                    message = state.errorMessage,
                                    onRetry = onRetry,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                                )
                            }
                        }

                        state.episodes.isEmpty() -> {
                            item(key = "podcast_detail_empty") {
                                PodcastEmptyState(
                                    title = stringResource(R.string.podcasts_episodes_heading),
                                    subtitle = stringResource(R.string.podcasts_show_empty_episodes),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 32.dp)
                                )
                            }
                        }

                        else -> {
                            items(
                                items = state.episodes,
                                key = { it.videoId }
                            ) { episode ->
                                val isCurrent = activeTrackId == episode.trackId
                                val progress = progressByEpisodeId[episode.videoId]
                                PodcastEpisodeRow(
                                    episode = episode,
                                    progress = progress,
                                    isActive = isCurrent,
                                    isPlaying = isCurrent && isPlaying,
                                    onClick = { onPlayEpisode(episode, state.episodes) },
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PodcastShowHeader(
    show: PodcastShow,
    isFollowed: Boolean,
    onToggleFollow: () -> Unit
) {
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else ZuneTheme.colors.accentColor.deepColor
    val request = rememberZuneImageRequest(
        data = show.artworkUrl,
        width = 128.dp,
        height = 128.dp
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(116.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (request != null) {
                AsyncImage(
                    model = request,
                    contentDescription = show.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Podcasts,
                    contentDescription = show.title,
                    tint = ZuneTheme.colors.mutedMeta,
                    modifier = Modifier.size(40.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = show.title,
                fontFamily = ZuneEditorialTitleFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp,
                lineHeight = 25.sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (show.author.isNotBlank()) {
                Text(
                    text = show.author,
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 13.5.sp,
                    color = ZuneTheme.colors.mutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (show.episodeCountText.isNotBlank()) {
                Text(
                    text = show.episodeCountText,
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 12.sp,
                    color = ZuneTheme.colors.mutedMeta,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            if (isFollowed) {
                OutlinedButton(
                    onClick = onToggleFollow,
                    shape = CircleShape,
                    modifier = Modifier.testTag("podcast_follow_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = " ${stringResource(R.string.podcasts_following)}",
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                }
            } else {
                Button(
                    onClick = onToggleFollow,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White
                    ),
                    modifier = Modifier.testTag("podcast_follow_button")
                ) {
                    Text(
                        text = stringResource(R.string.podcasts_follow),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White
                    )
                }
            }
        }
    }
}
