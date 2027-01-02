package com.example.ui.podcasts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.domain.model.PodcastEpisode
import com.example.domain.model.PodcastEpisodeProgress
import com.example.domain.model.PodcastShow
import com.example.domain.model.Track
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.skins.skinFontFamily
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneEditorialTitleFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZuneTheme

/**
 * Contenido reutilizable de la pestaña Inicio -> Podcasts para el skin Clásico
 * (y reutilizable por otros skins en fases futuras).
 * No fabrica datos falsos: muestra progreso real, programas seguidos y sugerencias reales de YouTube Music.
 */
fun LazyListScope.podcastsHomeTabItems(
    state: PodcastsHomeUiState,
    activeTrackId: String?,
    isPlaying: Boolean,
    onResumeProgress: (PodcastEpisodeProgress) -> Unit,
    onRemoveProgress: (String) -> Unit,
    onOpenShow: (PodcastShow) -> Unit,
    onPlayEpisode: (PodcastEpisode, List<PodcastEpisode>) -> Unit,
    onRetrySuggestions: () -> Unit
) {
    if (state.continueListening.isNotEmpty()) {
        item(key = "podcasts_continue_header", contentType = "podcast_header") {
            PodcastSectionTitle(
                title = stringResource(R.string.podcasts_continue_listening),
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
        item(key = "podcasts_continue_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(10.dp))
        }
        item(key = "podcasts_continue_carousel", contentType = "podcast_continue_row") {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = state.continueListening,
                    key = { "continue_${it.episodeId}" }
                ) { progress ->
                    val isCurrent = activeTrackId == Track.youtubeId(progress.episodeId)
                    PodcastContinueCard(
                        progress = progress,
                        isActive = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        onClick = { onResumeProgress(progress) },
                        onDismiss = { onRemoveProgress(progress.episodeId) }
                    )
                }
            }
        }
        item(key = "podcasts_continue_bottom_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (state.followedShows.isNotEmpty()) {
        item(key = "podcasts_my_shows_header", contentType = "podcast_header") {
            PodcastSectionTitle(
                title = stringResource(R.string.podcasts_my_shows),
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
        item(key = "podcasts_my_shows_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(10.dp))
        }
        item(key = "podcasts_my_shows_carousel", contentType = "podcast_shows_row") {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = state.followedShows,
                    key = { "followed_${it.browseId}" }
                ) { show ->
                    PodcastShowCard(
                        show = show,
                        onClick = { onOpenShow(show) }
                    )
                }
            }
        }
        item(key = "podcasts_my_shows_bottom_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (state.isLoadingSuggestions && state.suggestedSections.isEmpty()) {
        item(key = "podcasts_suggestions_loading", contentType = "loading") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 36.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.4.dp,
                    color = if (isNocheVerdeSkin()) NocheVerdePalette.Accent else ZuneTheme.colors.accentColor.deepColor
                )
            }
        }
    } else if (state.suggestionsError != null && state.suggestedSections.isEmpty()) {
        item(key = "podcasts_suggestions_error", contentType = "error") {
            PodcastRetryCard(
                message = state.suggestionsError,
                onRetry = onRetrySuggestions,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
            )
        }
    }

    state.suggestedSections.forEachIndexed { sectionIndex, section ->
        item(key = "podcast_sec_header_$sectionIndex", contentType = "podcast_header") {
            PodcastSectionTitle(
                title = section.title,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
        item(key = "podcast_sec_gap_$sectionIndex", contentType = "spacer") {
            Spacer(modifier = Modifier.height(10.dp))
        }
        if (section.shows.isNotEmpty()) {
            item(key = "podcast_sec_shows_$sectionIndex", contentType = "podcast_shows_row") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = section.shows,
                        key = { "sec_${sectionIndex}_show_${it.browseId}" }
                    ) { show ->
                        PodcastShowCard(
                            show = show,
                            onClick = { onOpenShow(show) }
                        )
                    }
                }
            }
        }
        if (section.episodes.isNotEmpty()) {
            val sectionEpisodes = section.episodes.take(6)
            items(
                items = sectionEpisodes,
                key = { "sec_${sectionIndex}_ep_${it.videoId}" },
                contentType = { "podcast_episode_row" }
            ) { episode ->
                val isCurrent = activeTrackId == episode.trackId
                val progress = state.progressByEpisodeId[episode.videoId]
                PodcastEpisodeRow(
                    episode = episode,
                    progress = progress,
                    isActive = isCurrent,
                    isPlaying = isCurrent && isPlaying,
                    onClick = { onPlayEpisode(episode, sectionEpisodes) },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
            }
        }
        item(key = "podcast_sec_bottom_$sectionIndex", contentType = "spacer") {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    val hasAnyContent = state.continueListening.isNotEmpty() ||
        state.followedShows.isNotEmpty() ||
        state.suggestedSections.isNotEmpty()
    if (!hasAnyContent && !state.isLoadingSuggestions && state.suggestionsError == null) {
        item(key = "podcasts_empty_state", contentType = "empty") {
            PodcastEmptyState(
                title = stringResource(R.string.podcasts_empty_title),
                subtitle = stringResource(R.string.podcasts_empty_subtitle),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 32.dp)
            )
        }
    }
}

@Composable
internal fun SearchPodcastsTabContent(
    query: String,
    state: PodcastsSearchUiState,
    progressByEpisodeId: Map<String, PodcastEpisodeProgress>,
    activeTrackId: String?,
    isPlaying: Boolean,
    onOpenShow: (PodcastShow) -> Unit,
    onPlayEpisode: (PodcastEpisode, List<PodcastEpisode>) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        query.isBlank() -> {
            Box(
                modifier = modifier.padding(horizontal = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                PodcastEmptyState(
                    title = stringResource(R.string.search_filter_podcasts),
                    subtitle = stringResource(R.string.podcasts_search_hint)
                )
            }
        }

        state.isSearching && state.shows.isEmpty() && state.episodes.isEmpty() -> {
            Box(
                modifier = modifier,
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(30.dp),
                    strokeWidth = 2.6.dp,
                    color = if (isNocheVerdeSkin()) NocheVerdePalette.Accent else ZuneTheme.colors.accentColor.deepColor
                )
            }
        }

        state.hasError && state.shows.isEmpty() && state.episodes.isEmpty() -> {
            Box(
                modifier = modifier.padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                PodcastRetryCard(
                    message = stringResource(R.string.podcasts_no_results),
                    onRetry = onRetry
                )
            }
        }

        state.shows.isEmpty() && state.episodes.isEmpty() -> {
            Box(
                modifier = modifier.padding(horizontal = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                PodcastEmptyState(
                    title = stringResource(R.string.search_filter_podcasts),
                    subtitle = stringResource(R.string.podcasts_no_results)
                )
            }
        }

        else -> {
            LazyColumn(
                modifier = modifier.testTag("search_podcasts_results_list"),
                contentPadding = PaddingValues(top = 8.dp, bottom = 120.dp)
            ) {
                if (state.shows.isNotEmpty()) {
                    item(key = "search_podcasts_shows_header") {
                        PodcastSectionTitle(
                            title = stringResource(R.string.podcasts_shows_heading),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        )
                    }
                    item(key = "search_podcasts_shows_row") {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(
                                items = state.shows,
                                key = { "search_show_${it.browseId}" }
                            ) { show ->
                                PodcastShowCard(
                                    show = show,
                                    onClick = { onOpenShow(show) }
                                )
                            }
                        }
                    }
                    item(key = "search_podcasts_shows_gap") {
                        Spacer(modifier = Modifier.height(18.dp))
                    }
                }

                if (state.episodes.isNotEmpty()) {
                    item(key = "search_podcasts_episodes_header") {
                        PodcastSectionTitle(
                            title = stringResource(R.string.podcasts_episodes_heading),
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        )
                    }
                    items(
                        items = state.episodes,
                        key = { "search_ep_${it.videoId}" }
                    ) { episode ->
                        val isCurrent = activeTrackId == episode.trackId
                        val progress = progressByEpisodeId[episode.videoId]
                        PodcastEpisodeRow(
                            episode = episode,
                            progress = progress,
                            isActive = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            onClick = { onPlayEpisode(episode, state.episodes) },
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PodcastSectionTitle(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        fontFamily = ZuneEditorialTitleFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 24.sp,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
internal fun PodcastShowCard(
    show: PodcastShow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val request = rememberZuneImageRequest(
        data = show.artworkUrl,
        width = 148.dp,
        height = 148.dp
    )
    Column(
        modifier = modifier
            .width(148.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 4.dp)
            .testTag("podcast_show_card_${show.browseId}")
    ) {
        Box(
            modifier = Modifier
                .size(148.dp)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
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
                    modifier = Modifier.size(38.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = show.title,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (show.author.isNotBlank()) {
            Text(
                text = show.author,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = ZuneTheme.colors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun PodcastContinueCard(
    progress: PodcastEpisodeProgress,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else zuneColors.accentColor.deepColor
    val request = rememberZuneImageRequest(
        data = progress.artworkUrl,
        width = 64.dp,
        height = 64.dp
    )
    Column(
        modifier = modifier
            .width(264.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                width = 0.75.dp,
                color = if (isActive) accent.copy(alpha = 0.65f) else zuneColors.hairlineDivider,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(12.dp)
            .testTag("podcast_continue_card_${progress.episodeId}"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (request != null) {
                    AsyncImage(
                        model = request,
                        contentDescription = progress.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Podcasts,
                        contentDescription = progress.title,
                        tint = zuneColors.mutedMeta,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = progress.title,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (progress.showTitle.isNotBlank()) {
                    Text(
                        text = progress.showTitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 11.5.sp,
                        color = zuneColors.mutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("podcast_continue_dismiss_${progress.episodeId}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.content_desc_remove_progress),
                    tint = zuneColors.mutedMeta,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (progress.durationMs > 0L) {
                LinearProgressIndicator(
                    progress = { progress.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                    color = accent,
                    trackColor = zuneColors.hairlineDivider
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val timeText = if (progress.remainingMs > 0L) {
                    "Quedan ${Track.formatDurationMs(progress.remainingMs)}"
                } else {
                    "${stringResource(R.string.podcasts_resume_label)} · ${Track.formatDurationMs(progress.positionMs)}"
                }
                Text(
                    text = timeText,
                    fontFamily = skinFontFamily(ZuneMonoFontFamily),
                    fontSize = 11.sp,
                    color = zuneColors.mutedMeta,
                    maxLines = 1
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (isPlaying) R.string.content_desc_pause else R.string.content_desc_play
                        ),
                        tint = if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun PodcastEpisodeRow(
    episode: PodcastEpisode,
    progress: PodcastEpisodeProgress?,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else zuneColors.accentColor.deepColor
    val request = rememberZuneImageRequest(
        data = episode.artworkUrl,
        width = 56.dp,
        height = 56.dp
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isActive && !isNocheVerde) accent.copy(alpha = 0.08f) else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag("podcast_episode_row_${episode.videoId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (request != null) {
                AsyncImage(
                    model = request,
                    contentDescription = episode.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Podcasts,
                    contentDescription = episode.title,
                    tint = zuneColors.mutedMeta,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = episode.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                color = if (isActive) accent else MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val metaLine = buildList {
                if (episode.showTitle.isNotBlank()) add(episode.showTitle)
                if (episode.publishedText.isNotBlank()) add(episode.publishedText)
                if (episode.durationMs > 0L) add(Track.formatDurationMs(episode.durationMs))
            }.joinToString(" · ")
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 12.sp,
                    color = zuneColors.mutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (progress != null && !progress.isCompleted && progress.positionMs > 0L) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (progress.durationMs > 0L) {
                        LinearProgressIndicator(
                            progress = { progress.progressFraction },
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(CircleShape),
                            color = accent,
                            trackColor = zuneColors.hairlineDivider
                        )
                    }
                    Text(
                        text = stringResource(R.string.podcasts_resume_label),
                        fontFamily = skinFontFamily(ZuneMonoFontFamily),
                        fontSize = 10.sp,
                        color = accent
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (isActive) accent else MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(
                    if (isPlaying) R.string.content_desc_pause else R.string.content_desc_play
                ),
                tint = if (isActive) {
                    if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White
                } else {
                    MaterialTheme.colorScheme.onBackground
                },
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
internal fun PodcastEmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Podcasts,
            contentDescription = null,
            tint = ZuneTheme.colors.mutedMeta.copy(alpha = 0.7f),
            modifier = Modifier.size(40.dp)
        )
        Text(
            text = title,
            fontFamily = ZuneEditorialTitleFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            fontFamily = ZuneBodyFontFamily,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            color = ZuneTheme.colors.mutedMeta,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun PodcastRetryCard(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else ZuneTheme.colors.accentColor.deepColor
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = message,
            fontFamily = ZuneBodyFontFamily,
            fontSize = 13.5.sp,
            color = ZuneTheme.colors.mutedMeta,
            textAlign = TextAlign.Center
        )
        Button(
            onClick = onRetry,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White
            ),
            modifier = Modifier.testTag("podcasts_retry_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.podcasts_retry),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
