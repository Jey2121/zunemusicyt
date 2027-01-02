package com.example.ui.skins

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.example.R
import com.example.domain.model.PodcastEpisode
import com.example.domain.model.PodcastEpisodeProgress
import com.example.domain.model.PodcastHomeSection
import com.example.domain.model.PodcastShow
import com.example.domain.model.Track
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.podcasts.PodcastsHomeUiState
import com.example.ui.theme.ZuneBodyFontFamily
import java.util.Locale

private val NocheVerdeHeroTopGreen = Color(0xFF135C33)
private val NocheVerdeHeroMidDark = Color(0xFF16241C)
private val NocheVerdeHeroBottomDark = Color(0xFF181818)
private val NocheVerdeSubPillSelected = Color(0xFFFFFFFF)
private val NocheVerdeSubPillSelectedText = Color(0xFF000000)
private val NocheVerdeCardPlaceholder = Color(0xFF282828)
private val NocheVerdeHeroShape = RoundedCornerShape(16.dp)
private val NocheVerdeShowArtShape = RoundedCornerShape(10.dp)
private val NocheVerdeRankedArtShape = RoundedCornerShape(6.dp)

internal const val NV_PODCAST_FILTER_FOR_YOU = "nv_pod_for_you"
internal const val NV_PODCAST_FILTER_EPISODES = "nv_pod_episodes"
internal const val NV_PODCAST_FILTER_SHOWS = "nv_pod_shows"
private const val NV_PODCAST_FILTER_SECTION_PREFIX = "nv_pod_sec_"
private const val NV_PODCAST_RANKED_MAX_ITEMS = 5

@Immutable
internal data class NocheVerdePodcastFilterChip(
    val key: String,
    val label: String
)

@Immutable
internal data class NocheVerdeFeaturedEpisode(
    val episode: PodcastEpisode,
    val progress: PodcastEpisodeProgress?,
    val queue: List<PodcastEpisode>,
    val isResume: Boolean
)

@Immutable
internal data class NocheVerdePodcastsDerivedState(
    val filterChips: List<NocheVerdePodcastFilterChip>,
    val activeFilterKey: String,
    val followedIds: Set<String>,
    val featured: NocheVerdeFeaturedEpisode?,
    val remainingContinue: List<PodcastEpisodeProgress>,
    val allEpisodes: List<PodcastEpisode>,
    val rankedSection: PodcastHomeSection?,
    val remainingSections: List<PodcastHomeSection>,
    val showFollowedSection: Boolean,
    val hasAnyContent: Boolean
)

@Composable
internal fun rememberNocheVerdePodcastsDerivedState(
    state: PodcastsHomeUiState,
    selectedFilterKey: String
): NocheVerdePodcastsDerivedState {
    val forYouLabel = stringResource(R.string.skin_nv_podcasts_filter_for_you)
    val episodesLabel = stringResource(R.string.skin_nv_podcasts_filter_episodes)
    val showsLabel = stringResource(R.string.skin_nv_podcasts_filter_shows)

    return remember(state, selectedFilterKey, forYouLabel, episodesLabel, showsLabel) {
        val followedIds = state.followedShows.map { it.browseId }.toSet()
        val allSectionEpisodes = state.suggestedSections
            .flatMap { it.episodes }
            .distinctBy { it.videoId }
        val hasEpisodes = state.continueListening.isNotEmpty() || allSectionEpisodes.isNotEmpty()
        val hasFollowed = state.followedShows.isNotEmpty()

        val chips = buildList {
            add(NocheVerdePodcastFilterChip(NV_PODCAST_FILTER_FOR_YOU, forYouLabel))
            if (hasEpisodes) {
                add(NocheVerdePodcastFilterChip(NV_PODCAST_FILTER_EPISODES, episodesLabel))
            }
            if (hasFollowed) {
                add(NocheVerdePodcastFilterChip(NV_PODCAST_FILTER_SHOWS, showsLabel))
            }
            val seenLabels = mutableSetOf(
                forYouLabel.lowercase(Locale.ROOT),
                episodesLabel.lowercase(Locale.ROOT),
                showsLabel.lowercase(Locale.ROOT)
            )
            state.suggestedSections.forEachIndexed { index, section ->
                val clean = section.title.trim()
                val lower = clean.lowercase(Locale.ROOT)
                if (clean.isNotBlank() && seenLabels.add(lower)) {
                    add(NocheVerdePodcastFilterChip("$NV_PODCAST_FILTER_SECTION_PREFIX$index", clean))
                }
            }
        }

        val activeKey = if (chips.any { it.key == selectedFilterKey }) {
            selectedFilterKey
        } else {
            NV_PODCAST_FILTER_FOR_YOU
        }

        val scopedSections = when {
            activeKey.startsWith(NV_PODCAST_FILTER_SECTION_PREFIX) -> {
                val idx = activeKey.removePrefix(NV_PODCAST_FILTER_SECTION_PREFIX).toIntOrNull()
                listOfNotNull(idx?.let { state.suggestedSections.getOrNull(it) })
            }
            activeKey == NV_PODCAST_FILTER_EPISODES -> {
                state.suggestedSections.filter { it.episodes.isNotEmpty() }
            }
            activeKey == NV_PODCAST_FILTER_SHOWS -> emptyList()
            else -> state.suggestedSections
        }

        val firstResume = if (activeKey == NV_PODCAST_FILTER_FOR_YOU || activeKey == NV_PODCAST_FILTER_EPISODES) {
            state.continueListening.firstOrNull()
        } else {
            null
        }
        val firstScopedEpisodeSection = scopedSections.firstOrNull { it.episodes.isNotEmpty() }
        val firstScopedEpisode = firstScopedEpisodeSection?.episodes?.firstOrNull()

        val featured = when {
            firstResume != null -> {
                val ep = firstResume.toEpisode()
                NocheVerdeFeaturedEpisode(
                    episode = ep,
                    progress = firstResume,
                    queue = listOf(ep),
                    isResume = true
                )
            }
            firstScopedEpisode != null -> {
                NocheVerdeFeaturedEpisode(
                    episode = firstScopedEpisode,
                    progress = state.progressByEpisodeId[firstScopedEpisode.videoId],
                    queue = firstScopedEpisodeSection.episodes,
                    isResume = false
                )
            }
            else -> null
        }

        val remainingContinue = if (
            activeKey == NV_PODCAST_FILTER_FOR_YOU || activeKey == NV_PODCAST_FILTER_EPISODES
        ) {
            if (firstResume != null) state.continueListening.drop(1) else emptyList()
        } else {
            emptyList()
        }

        val rankedSection = if (activeKey != NV_PODCAST_FILTER_EPISODES && activeKey != NV_PODCAST_FILTER_SHOWS) {
            scopedSections.firstOrNull { it.shows.isNotEmpty() }
        } else {
            null
        }
        val remainingSections = if (rankedSection != null) {
            scopedSections.filter { it !== rankedSection }
        } else {
            scopedSections
        }

        val allEpisodes = if (activeKey == NV_PODCAST_FILTER_EPISODES) {
            allSectionEpisodes
        } else {
            emptyList()
        }

        val showFollowed = hasFollowed &&
            (activeKey == NV_PODCAST_FILTER_FOR_YOU || activeKey == NV_PODCAST_FILTER_SHOWS)

        NocheVerdePodcastsDerivedState(
            filterChips = chips,
            activeFilterKey = activeKey,
            followedIds = followedIds,
            featured = featured,
            remainingContinue = remainingContinue,
            allEpisodes = allEpisodes,
            rankedSection = rankedSection,
            remainingSections = remainingSections,
            showFollowedSection = showFollowed,
            hasAnyContent = state.continueListening.isNotEmpty() ||
                state.followedShows.isNotEmpty() ||
                state.suggestedSections.isNotEmpty()
        )
    }
}

/**
 * Contenido visual de la pestaña Podcasts del skin Noche Verde.
 * Usa exclusivamente la capa compartida [PodcastsHomeUiState] y los datos reales de YouTube Music:
 * omite valoraciones, clips, puntos de no leído y vistas previas inexistentes.
 */
internal fun LazyListScope.nocheVerdePodcastsHomeTabItems(
    state: PodcastsHomeUiState,
    derived: NocheVerdePodcastsDerivedState,
    activeTrackId: String?,
    isPlaying: Boolean,
    onSelectFilter: (String) -> Unit,
    onResumeProgress: (PodcastEpisodeProgress) -> Unit,
    onRemoveProgress: (String) -> Unit,
    onOpenShow: (PodcastShow) -> Unit,
    onToggleFollowShow: (PodcastShow) -> Unit,
    onPlayEpisode: (PodcastEpisode, List<PodcastEpisode>) -> Unit,
    onRetrySuggestions: () -> Unit
) {
    if (derived.filterChips.size > 1) {
        item(key = "nv_pod_filters", contentType = "nv_pod_filters") {
            NocheVerdePodcastFilterRow(
                chips = derived.filterChips,
                activeKey = derived.activeFilterKey,
                onSelect = onSelectFilter
            )
        }
        item(key = "nv_pod_filters_gap", contentType = "spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (derived.featured != null) {
        val feat = derived.featured
        val isCurrent = activeTrackId == feat.episode.trackId
        val isShowFollowed = feat.episode.showBrowseId.isNotBlank() &&
            feat.episode.showBrowseId in derived.followedIds
        item(key = "nv_pod_featured_${feat.episode.videoId}", contentType = "nv_pod_featured") {
            NocheVerdeFeaturedPodcastCard(
                featured = feat,
                isActive = isCurrent,
                isPlaying = isCurrent && isPlaying,
                isShowFollowed = isShowFollowed,
                onPlayOrResume = {
                    val resumeProgress = feat.progress
                    if (feat.isResume && resumeProgress != null) {
                        onResumeProgress(resumeProgress)
                    } else {
                        onPlayEpisode(feat.episode, feat.queue)
                    }
                },
                onToggleFollowShow = feat.episode.showBrowseId.takeIf { it.isNotBlank() }?.let { bid ->
                    {
                        onToggleFollowShow(
                            PodcastShow(
                                browseId = bid,
                                title = feat.episode.showTitle.ifBlank { feat.episode.title },
                                artworkUrl = feat.episode.artworkUrl
                            )
                        )
                    }
                },
                onDismissProgress = if (feat.isResume) {
                    { onRemoveProgress(feat.episode.videoId) }
                } else {
                    null
                },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        item(key = "nv_pod_featured_gap", contentType = "spacer") {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (derived.remainingContinue.isNotEmpty()) {
        item(key = "nv_pod_continue_header", contentType = "nv_pod_header") {
            NocheVerdePodcastSectionHeading(
                title = stringResource(R.string.skin_nv_podcasts_more_continue),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        item(key = "nv_pod_continue_gap", contentType = "spacer") {
            Spacer(modifier = Modifier.height(10.dp))
        }
        item(key = "nv_pod_continue_row", contentType = "nv_pod_continue_row") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = derived.remainingContinue,
                    key = { "nv_cont_${it.episodeId}" }
                ) { progress ->
                    val isCurrent = activeTrackId == Track.youtubeId(progress.episodeId)
                    NocheVerdePodcastContinueMiniCard(
                        progress = progress,
                        isPlaying = isCurrent && isPlaying,
                        onClick = { onResumeProgress(progress) },
                        onDismiss = { onRemoveProgress(progress.episodeId) }
                    )
                }
            }
        }
        item(key = "nv_pod_continue_bottom", contentType = "spacer") {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (derived.showFollowedSection) {
        item(key = "nv_pod_my_shows_header", contentType = "nv_pod_header") {
            NocheVerdePodcastSectionHeading(
                title = stringResource(R.string.skin_nv_podcasts_my_shows),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        item(key = "nv_pod_my_shows_gap", contentType = "spacer") {
            Spacer(modifier = Modifier.height(12.dp))
        }
        item(key = "nv_pod_my_shows_row", contentType = "nv_pod_shows_row") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = state.followedShows,
                    key = { "nv_followed_${it.browseId}" }
                ) { show ->
                    NocheVerdePodcastShowCard(
                        show = show,
                        onClick = { onOpenShow(show) }
                    )
                }
            }
        }
        item(key = "nv_pod_my_shows_bottom", contentType = "spacer") {
            Spacer(modifier = Modifier.height(26.dp))
        }
    }

    if (state.isLoadingSuggestions && state.suggestedSections.isEmpty()) {
        item(key = "nv_pod_loading", contentType = "loading") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 44.dp)
                    .testTag("nv_podcasts_loading"),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(30.dp),
                    strokeWidth = 2.6.dp,
                    color = NocheVerdePalette.Accent
                )
            }
        }
    } else if (state.suggestionsError != null && state.suggestedSections.isEmpty()) {
        item(key = "nv_pod_error", contentType = "error") {
            NocheVerdePodcastRetryCard(
                message = state.suggestionsError,
                onRetry = onRetrySuggestions,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }

    derived.rankedSection?.let { ranked ->
        val topShows = ranked.shows.take(NV_PODCAST_RANKED_MAX_ITEMS)
        val extraShows = ranked.shows.drop(NV_PODCAST_RANKED_MAX_ITEMS)

        item(key = "nv_pod_ranked_header", contentType = "nv_pod_header") {
            NocheVerdePodcastSectionHeading(
                title = ranked.title,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        item(key = "nv_pod_ranked_gap", contentType = "spacer") {
            Spacer(modifier = Modifier.height(10.dp))
        }
        items(
            items = topShows.withIndex().toList(),
            key = { (_, show) -> "nv_ranked_${show.browseId}" },
            contentType = { "nv_pod_ranked_row" }
        ) { (index, show) ->
            NocheVerdeRankedPodcastRow(
                rank = index + 1,
                show = show,
                isFollowed = show.browseId in derived.followedIds,
                onClick = { onOpenShow(show) },
                onToggleFollow = { onToggleFollowShow(show) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (extraShows.isNotEmpty()) {
            item(key = "nv_pod_ranked_extra_gap", contentType = "spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
            item(key = "nv_pod_ranked_extra_header", contentType = "nv_pod_header") {
                Text(
                    text = stringResource(R.string.skin_nv_podcasts_more_in_section, ranked.title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            item(key = "nv_pod_ranked_extra_row_gap", contentType = "spacer") {
                Spacer(modifier = Modifier.height(10.dp))
            }
            item(key = "nv_pod_ranked_extra_row", contentType = "nv_pod_shows_row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = extraShows,
                        key = { "nv_ranked_extra_${it.browseId}" }
                    ) { show ->
                        NocheVerdePodcastShowCard(
                            show = show,
                            onClick = { onOpenShow(show) }
                        )
                    }
                }
            }
        }
        if (ranked.episodes.isNotEmpty()) {
            val rankedEps = ranked.episodes.filter { it.videoId != derived.featured?.episode?.videoId }.take(6)
            if (rankedEps.isNotEmpty()) {
                item(key = "nv_pod_ranked_ep_gap", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(14.dp))
                }
                items(
                    items = rankedEps,
                    key = { "nv_ranked_ep_${it.videoId}" },
                    contentType = { "nv_pod_ep_row" }
                ) { episode ->
                    val isCurrent = activeTrackId == episode.trackId
                    NocheVerdePodcastEpisodeRow(
                        episode = episode,
                        progress = state.progressByEpisodeId[episode.videoId],
                        isActive = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        onClick = { onPlayEpisode(episode, ranked.episodes) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }
        }
        item(key = "nv_pod_ranked_bottom", contentType = "spacer") {
            Spacer(modifier = Modifier.height(26.dp))
        }
    }

    if (derived.activeFilterKey == NV_PODCAST_FILTER_EPISODES && derived.allEpisodes.isNotEmpty()) {
        val visibleEps = derived.allEpisodes.filter { it.videoId != derived.featured?.episode?.videoId }
        if (visibleEps.isNotEmpty()) {
            item(key = "nv_pod_all_eps_header", contentType = "nv_pod_header") {
                NocheVerdePodcastSectionHeading(
                    title = stringResource(R.string.podcasts_episodes_heading),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            item(key = "nv_pod_all_eps_gap", contentType = "spacer") {
                Spacer(modifier = Modifier.height(8.dp))
            }
            items(
                items = visibleEps,
                key = { "nv_all_ep_${it.videoId}" },
                contentType = { "nv_pod_ep_row" }
            ) { episode ->
                val isCurrent = activeTrackId == episode.trackId
                NocheVerdePodcastEpisodeRow(
                    episode = episode,
                    progress = state.progressByEpisodeId[episode.videoId],
                    isActive = isCurrent,
                    isPlaying = isCurrent && isPlaying,
                    onClick = { onPlayEpisode(episode, derived.allEpisodes) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            item(key = "nv_pod_all_eps_bottom", contentType = "spacer") {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    } else {
        derived.remainingSections.forEachIndexed { sectionIndex, section ->
            val sectionShows = section.shows
            val sectionEps = section.episodes
                .filter { it.videoId != derived.featured?.episode?.videoId }
                .take(6)
            if (sectionShows.isEmpty() && sectionEps.isEmpty()) return@forEachIndexed

            item(key = "nv_pod_sec_h_$sectionIndex", contentType = "nv_pod_header") {
                NocheVerdePodcastSectionHeading(
                    title = section.title,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            item(key = "nv_pod_sec_gap_$sectionIndex", contentType = "spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
            if (sectionShows.isNotEmpty()) {
                item(key = "nv_pod_sec_shows_$sectionIndex", contentType = "nv_pod_shows_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = sectionShows,
                            key = { "nv_sec_${sectionIndex}_show_${it.browseId}" }
                        ) { show ->
                            NocheVerdePodcastShowCard(
                                show = show,
                                onClick = { onOpenShow(show) }
                            )
                        }
                    }
                }
            }
            if (sectionEps.isNotEmpty()) {
                items(
                    items = sectionEps,
                    key = { "nv_sec_${sectionIndex}_ep_${it.videoId}" },
                    contentType = { "nv_pod_ep_row" }
                ) { episode ->
                    val isCurrent = activeTrackId == episode.trackId
                    NocheVerdePodcastEpisodeRow(
                        episode = episode,
                        progress = state.progressByEpisodeId[episode.videoId],
                        isActive = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        onClick = { onPlayEpisode(episode, section.episodes) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }
            item(key = "nv_pod_sec_bottom_$sectionIndex", contentType = "spacer") {
                Spacer(modifier = Modifier.height(26.dp))
            }
        }
    }

    if (!derived.hasAnyContent && !state.isLoadingSuggestions && state.suggestionsError == null) {
        item(key = "nv_pod_empty", contentType = "empty") {
            NocheVerdePodcastEmptyState(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 56.dp)
            )
        }
    }
}

@Composable
private fun NocheVerdePodcastFilterRow(
    chips: List<NocheVerdePodcastFilterChip>,
    activeKey: String,
    onSelect: (String) -> Unit
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = 16.dp)
            .testTag("nv_podcasts_filter_row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        chips.forEach { chip ->
            val isSelected = chip.key == activeKey
            Surface(
                onClick = { onSelect(chip.key) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 32.dp)
                    .semantics { selected = isSelected }
                    .testTag("nv_pod_filter_${chip.key}"),
                shape = RoundedCornerShape(50),
                color = if (isSelected) NocheVerdeSubPillSelected else NocheVerdePalette.Pill,
                contentColor = if (isSelected) NocheVerdeSubPillSelectedText else NocheVerdePalette.OnBackground
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = chip.label,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 12.5.sp,
                        lineHeight = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun NocheVerdeFeaturedPodcastCard(
    featured: NocheVerdeFeaturedEpisode,
    isActive: Boolean,
    isPlaying: Boolean,
    isShowFollowed: Boolean,
    onPlayOrResume: () -> Unit,
    onToggleFollowShow: (() -> Unit)?,
    onDismissProgress: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val episode = featured.episode
    val progress = featured.progress
    val artRequest = rememberZuneImageRequest(
        data = episode.artworkUrl,
        width = 68.dp,
        height = 68.dp
    )
    var hasArtError by remember(episode.videoId, episode.artworkUrl) { mutableStateOf(false) }

    val heroGradient = remember {
        Brush.verticalGradient(
            colors = listOf(
                NocheVerdeHeroTopGreen,
                NocheVerdeHeroMidDark,
                NocheVerdeHeroBottomDark
            )
        )
    }

    val eyebrowText = stringResource(
        if (featured.isResume) {
            R.string.skin_nv_podcasts_continue_eyebrow
        } else {
            R.string.skin_nv_podcasts_featured_eyebrow
        }
    )

    val metaText = buildList {
        if (featured.isResume && progress != null && progress.remainingMs > 0L) {
            add(stringResource(R.string.skin_nv_podcasts_remaining, Track.formatDurationMs(progress.remainingMs)))
        } else {
            if (episode.publishedText.isNotBlank()) add(episode.publishedText)
            if (episode.durationMs > 0L) add(Track.formatDurationMs(episode.durationMs))
        }
    }.joinToString(" · ")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(NocheVerdeHeroShape)
            .background(heroGradient)
            .border(0.75.dp, Color.White.copy(alpha = 0.08f), NocheVerdeHeroShape)
            .clickable(onClick = onPlayOrResume)
            .padding(start = 14.dp, end = 10.dp, top = 14.dp, bottom = 12.dp)
            .testTag("nv_podcasts_featured_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(NocheVerdeCardPlaceholder),
                contentAlignment = Alignment.Center
            ) {
                if (artRequest != null && !hasArtError) {
                    AsyncImage(
                        model = artRequest,
                        contentDescription = episode.title,
                        contentScale = ContentScale.Crop,
                        onState = { if (it is AsyncImagePainter.State.Error) hasArtError = true },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Podcasts,
                        contentDescription = episode.title,
                        tint = NocheVerdePalette.MutedMeta,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 1.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = eyebrowText,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp,
                    color = NocheVerdePalette.Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = episode.title,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    color = NocheVerdePalette.OnBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (episode.showTitle.isNotBlank()) {
                    Text(
                        text = episode.showTitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.5.sp,
                        color = NocheVerdePalette.MutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (onToggleFollowShow != null) {
                NocheVerdeFollowCircleButton(
                    showTitle = episode.showTitle.ifBlank { episode.title },
                    isFollowed = isShowFollowed,
                    onClick = onToggleFollowShow,
                    testTag = "nv_podcasts_featured_follow"
                )
            } else if (onDismissProgress != null) {
                IconButton(
                    onClick = onDismissProgress,
                    modifier = Modifier.testTag("nv_podcasts_featured_dismiss")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.content_desc_remove_progress),
                        tint = NocheVerdePalette.MutedMeta,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (episode.description.isNotBlank()) {
            Text(
                text = episode.description,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = NocheVerdePalette.OnBackground.copy(alpha = 0.84f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 4.dp)
            )
        }

        if (featured.isResume && progress != null && progress.durationMs > 0L) {
            LinearProgressIndicator(
                progress = { progress.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp)
                    .height(3.dp)
                    .clip(CircleShape),
                color = NocheVerdePalette.Accent,
                trackColor = NocheVerdePalette.ProgressTrack
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = onPlayOrResume,
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.36f),
                border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = if (isActive) NocheVerdePalette.Accent else NocheVerdePalette.OnBackground,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(
                            when {
                                isPlaying -> R.string.skin_nv_podcasts_playing
                                featured.isResume -> R.string.skin_nv_podcasts_resume_episode
                                else -> R.string.skin_nv_podcasts_play_episode
                            }
                        ),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = NocheVerdePalette.OnBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            if (metaText.isNotBlank()) {
                Text(
                    text = metaText,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.5.sp,
                    color = NocheVerdePalette.MutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onPlayOrResume,
                modifier = Modifier.testTag("nv_podcasts_featured_play")
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(NocheVerdePalette.Accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (isPlaying) R.string.content_desc_pause else R.string.content_desc_play
                        ),
                        tint = NocheVerdePalette.OnAccent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NocheVerdePodcastShowCard(
    show: PodcastShow,
    onClick: () -> Unit
) {
    val artRequest = rememberZuneImageRequest(
        data = show.artworkUrl,
        width = 144.dp,
        height = 144.dp
    )
    var hasArtError by remember(show.browseId, show.artworkUrl) { mutableStateOf(false) }
    val subtitle = show.author.trim().ifBlank { show.episodeCountText.trim() }

    Column(
        modifier = Modifier
            .width(144.dp)
            .clip(NocheVerdeShowArtShape)
            .clickable(onClick = onClick)
            .testTag("nv_podcast_show_${show.browseId}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(144.dp)
                .aspectRatio(1f)
                .clip(NocheVerdeShowArtShape)
                .background(NocheVerdeCardPlaceholder),
            contentAlignment = Alignment.Center
        ) {
            if (artRequest != null && !hasArtError) {
                AsyncImage(
                    model = artRequest,
                    contentDescription = show.title,
                    contentScale = ContentScale.Crop,
                    onState = { if (it is AsyncImagePainter.State.Error) hasArtError = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Podcasts,
                    contentDescription = show.title,
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = show.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                color = NocheVerdePalette.OnBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = NocheVerdePalette.MutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeRankedPodcastRow(
    rank: Int,
    show: PodcastShow,
    isFollowed: Boolean,
    onClick: () -> Unit,
    onToggleFollow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val artRequest = rememberZuneImageRequest(
        data = show.artworkUrl,
        width = 54.dp,
        height = 54.dp
    )
    var hasArtError by remember(show.browseId, show.artworkUrl) { mutableStateOf(false) }
    val subtitle = show.author.trim().ifBlank { show.episodeCountText.trim() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag("nv_podcast_ranked_${show.browseId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = rank.toString(),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            color = NocheVerdePalette.OnBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(22.dp)
        )

        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(NocheVerdeRankedArtShape)
                .background(NocheVerdeCardPlaceholder),
            contentAlignment = Alignment.Center
        ) {
            if (artRequest != null && !hasArtError) {
                AsyncImage(
                    model = artRequest,
                    contentDescription = show.title,
                    contentScale = ContentScale.Crop,
                    onState = { if (it is AsyncImagePainter.State.Error) hasArtError = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Podcasts,
                    contentDescription = show.title,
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
                text = show.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                color = NocheVerdePalette.OnBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    color = NocheVerdePalette.MutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        NocheVerdeFollowCircleButton(
            showTitle = show.title,
            isFollowed = isFollowed,
            onClick = onToggleFollow,
            testTag = "nv_podcast_follow_${show.browseId}"
        )
    }
}

@Composable
private fun NocheVerdeFollowCircleButton(
    showTitle: String,
    isFollowed: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val label = stringResource(
        if (isFollowed) R.string.skin_nv_podcasts_unfollow_show else R.string.skin_nv_podcasts_follow_show,
        showTitle
    )
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (isFollowed) NocheVerdePalette.Accent else Color.Transparent)
                .border(
                    width = 1.4.dp,
                    color = if (isFollowed) NocheVerdePalette.Accent else NocheVerdePalette.MutedMeta.copy(alpha = 0.7f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isFollowed) Icons.Rounded.Check else Icons.Rounded.Add,
                contentDescription = null,
                tint = if (isFollowed) NocheVerdePalette.OnAccent else NocheVerdePalette.OnBackground,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun NocheVerdePodcastContinueMiniCard(
    progress: PodcastEpisodeProgress,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val artRequest = rememberZuneImageRequest(
        data = progress.artworkUrl,
        width = 52.dp,
        height = 52.dp
    )
    var hasArtError by remember(progress.episodeId, progress.artworkUrl) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .width(252.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(NocheVerdePalette.ElevatedSurface)
            .border(0.5.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
            .testTag("nv_podcast_continue_${progress.episodeId}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(NocheVerdeCardPlaceholder),
                contentAlignment = Alignment.Center
            ) {
                if (artRequest != null && !hasArtError) {
                    AsyncImage(
                        model = artRequest,
                        contentDescription = progress.title,
                        contentScale = ContentScale.Crop,
                        onState = { if (it is AsyncImagePainter.State.Error) hasArtError = true },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Podcasts,
                        contentDescription = progress.title,
                        tint = NocheVerdePalette.MutedMeta,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = progress.title,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    color = NocheVerdePalette.OnBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (progress.showTitle.isNotBlank()) {
                    Text(
                        text = progress.showTitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 11.5.sp,
                        color = NocheVerdePalette.MutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("nv_podcast_continue_dismiss_${progress.episodeId}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.content_desc_remove_progress),
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (progress.durationMs > 0L) {
            LinearProgressIndicator(
                progress = { progress.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 6.dp)
                    .height(2.5.dp)
                    .clip(CircleShape),
                color = NocheVerdePalette.Accent,
                trackColor = NocheVerdePalette.ProgressTrack
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val timeLabel = if (progress.remainingMs > 0L) {
                stringResource(R.string.skin_nv_podcasts_remaining, Track.formatDurationMs(progress.remainingMs))
            } else {
                Track.formatDurationMs(progress.positionMs)
            }
            Text(
                text = timeLabel,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 11.sp,
                color = NocheVerdePalette.MutedMeta,
                maxLines = 1
            )
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(NocheVerdePalette.Accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = NocheVerdePalette.OnAccent,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun NocheVerdePodcastEpisodeRow(
    episode: PodcastEpisode,
    progress: PodcastEpisodeProgress?,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val artRequest = rememberZuneImageRequest(
        data = episode.artworkUrl,
        width = 56.dp,
        height = 56.dp
    )
    var hasArtError by remember(episode.videoId, episode.artworkUrl) { mutableStateOf(false) }
    val metaLine = buildList {
        if (episode.showTitle.isNotBlank()) add(episode.showTitle)
        if (episode.publishedText.isNotBlank()) add(episode.publishedText)
        if (episode.durationMs > 0L) add(Track.formatDurationMs(episode.durationMs))
    }.joinToString(" · ")

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) NocheVerdePalette.ElevatedSurface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 4.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
            .testTag("nv_podcast_episode_${episode.videoId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(NocheVerdeCardPlaceholder),
            contentAlignment = Alignment.Center
        ) {
            if (artRequest != null && !hasArtError) {
                AsyncImage(
                    model = artRequest,
                    contentDescription = episode.title,
                    contentScale = ContentScale.Crop,
                    onState = { if (it is AsyncImagePainter.State.Error) hasArtError = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Podcasts,
                    contentDescription = episode.title,
                    tint = NocheVerdePalette.MutedMeta,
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
                fontSize = 14.5.sp,
                lineHeight = 18.sp,
                color = if (isActive) NocheVerdePalette.Accent else NocheVerdePalette.OnBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 12.sp,
                    color = NocheVerdePalette.MutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (progress != null && !progress.isCompleted && progress.positionMs > 0L && progress.durationMs > 0L) {
                LinearProgressIndicator(
                    progress = { progress.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                        .height(2.5.dp)
                        .clip(CircleShape),
                    color = NocheVerdePalette.Accent,
                    trackColor = NocheVerdePalette.ProgressTrack
                )
            }
        }

        IconButton(onClick = onClick) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (isActive) NocheVerdePalette.Accent else NocheVerdePalette.Pill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.content_desc_pause else R.string.content_desc_play
                    ),
                    tint = if (isActive) NocheVerdePalette.OnAccent else NocheVerdePalette.OnBackground,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun NocheVerdePodcastSectionHeading(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.2).sp,
        color = NocheVerdePalette.OnBackground,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun NocheVerdePodcastRetryCard(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(NocheVerdePalette.ElevatedSurface)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = message,
            fontFamily = ZuneBodyFontFamily,
            fontSize = 13.5.sp,
            color = NocheVerdePalette.MutedMeta,
            textAlign = TextAlign.Center
        )
        Button(
            onClick = onRetry,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = NocheVerdePalette.Accent,
                contentColor = NocheVerdePalette.OnAccent
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("nv_podcasts_retry_button")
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

@Composable
private fun NocheVerdePodcastEmptyState(
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.testTag("nv_podcasts_empty"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Podcasts,
            contentDescription = null,
            tint = NocheVerdePalette.MutedMeta.copy(alpha = 0.7f),
            modifier = Modifier.size(44.dp)
        )
        Text(
            text = stringResource(R.string.podcasts_empty_title),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = NocheVerdePalette.OnBackground,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.podcasts_empty_subtitle),
            fontFamily = ZuneBodyFontFamily,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = NocheVerdePalette.MutedMeta,
            textAlign = TextAlign.Center
        )
    }
}
