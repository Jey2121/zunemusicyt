package com.example.ui.podcasts

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.PodcastRepository
import com.example.domain.model.PodcastEpisode
import com.example.domain.model.PodcastEpisodeProgress
import com.example.domain.model.PodcastHomeSection
import com.example.domain.model.PodcastShow
import com.example.playback.ZunePlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Estado compartido para la pestaña Inicio -> Podcasts (independiente del skin).
 */
@Immutable
data class PodcastsHomeUiState(
    val continueListening: List<PodcastEpisodeProgress> = emptyList(),
    val followedShows: List<PodcastShow> = emptyList(),
    val progressByEpisodeId: Map<String, PodcastEpisodeProgress> = emptyMap(),
    val suggestedSections: List<PodcastHomeSection> = emptyList(),
    val isLoadingSuggestions: Boolean = false,
    val suggestionsError: String? = null
)

/**
 * Estado compartido para la pestaña Buscador -> Podcasts.
 */
@Immutable
data class PodcastsSearchUiState(
    val query: String = "",
    val shows: List<PodcastShow> = emptyList(),
    val episodes: List<PodcastEpisode> = emptyList(),
    val isSearching: Boolean = false,
    val hasError: Boolean = false
)

/**
 * Estado compartido para la pantalla de detalle de un programa de podcast.
 */
@Immutable
data class PodcastShowDetailUiState(
    val show: PodcastShow? = null,
    val episodes: List<PodcastEpisode> = emptyList(),
    val isFollowed: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Capa ViewModel compartida e independiente del skin para gestionar podcasts de YouTube Music:
 * - Inicio (Continuar escuchando, Mis programas, sugerencias reales)
 * - Búsqueda de programas y episodios
 * - Detalle de programa y seguimiento
 * - Reproducción reanudando posición guardada y controles (-15 s, +30 s, velocidad 1x–2x)
 */
@HiltViewModel
class PodcastsViewModel @Inject constructor(
    private val podcastRepository: PodcastRepository,
    private val playerController: ZunePlayerController
) : ViewModel() {

    private val _suggestions = MutableStateFlow<List<PodcastHomeSection>>(emptyList())
    private val _isLoadingSuggestions = MutableStateFlow(false)
    private val _suggestionsError = MutableStateFlow<String?>(null)
    private var hasLoadedSuggestionsOnce = false
    private var homeLoadJob: Job? = null

    val homeState: StateFlow<PodcastsHomeUiState> = combine(
        podcastRepository.observeContinueListening(limit = 20),
        podcastRepository.observeFollowedPodcasts(),
        podcastRepository.observeAllEpisodeProgress(),
        _suggestions,
        combine(_isLoadingSuggestions, _suggestionsError) { loading, error -> loading to error }
    ) { continueListening, followedShows, progressMap, suggestions, loadingAndError ->
        PodcastsHomeUiState(
            continueListening = continueListening,
            followedShows = followedShows,
            progressByEpisodeId = progressMap,
            suggestedSections = suggestions,
            isLoadingSuggestions = loadingAndError.first,
            suggestionsError = loadingAndError.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PodcastsHomeUiState()
    )

    private val _searchState = MutableStateFlow(PodcastsSearchUiState())
    val searchState: StateFlow<PodcastsSearchUiState> = _searchState.asStateFlow()
    private var searchJob: Job? = null

    private val _detailState = MutableStateFlow(PodcastShowDetailUiState())
    val detailState: StateFlow<PodcastShowDetailUiState> = _detailState.asStateFlow()
    private var detailJob: Job? = null
    private var followObserveJob: Job? = null

    fun ensureHomeSuggestionsLoaded(forceRefresh: Boolean = false) {
        if (!forceRefresh && (hasLoadedSuggestionsOnce || _isLoadingSuggestions.value)) return
        homeLoadJob?.cancel()
        homeLoadJob = viewModelScope.launch {
            _isLoadingSuggestions.value = true
            _suggestionsError.value = null
            try {
                podcastRepository.fetchPodcastHomeSections()
                    .onSuccess { sections ->
                        hasLoadedSuggestionsOnce = true
                        _suggestions.value = sections
                    }
                    .onFailure { err ->
                        _suggestionsError.value = err.message ?: "No se pudieron cargar los podcasts"
                    }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _isLoadingSuggestions.value = false
            }
        }
    }

    fun searchPodcasts(query: String, forceRefresh: Boolean = false) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) {
            searchJob?.cancel()
            _searchState.value = PodcastsSearchUiState()
            return
        }
        val current = _searchState.value
        if (!forceRefresh && current.query.equals(cleaned, ignoreCase = true) && !current.hasError) {
            if (current.isSearching || current.shows.isNotEmpty() || current.episodes.isNotEmpty()) {
                return
            }
        }
        searchJob?.cancel()
        _searchState.value = PodcastsSearchUiState(query = cleaned, isSearching = true)
        searchJob = viewModelScope.launch {
            try {
                podcastRepository.searchPodcastsAndEpisodes(cleaned)
                    .onSuccess { (shows, episodes) ->
                        _searchState.value = PodcastsSearchUiState(
                            query = cleaned,
                            shows = shows,
                            episodes = episodes,
                            isSearching = false,
                            hasError = false
                        )
                    }
                    .onFailure {
                        _searchState.value = PodcastsSearchUiState(
                            query = cleaned,
                            isSearching = false,
                            hasError = true
                        )
                    }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchState.value = PodcastsSearchUiState()
    }

    fun openShow(show: PodcastShow) {
        detailJob?.cancel()
        followObserveJob?.cancel()
        _detailState.value = PodcastShowDetailUiState(
            show = show,
            isFollowed = show.isFollowed,
            isLoading = true,
            errorMessage = null
        )

        followObserveJob = viewModelScope.launch {
            podcastRepository.observeIsFollowed(show.browseId).collect { followed ->
                _detailState.update { state ->
                    state.copy(isFollowed = followed)
                }
            }
        }

        detailJob = viewModelScope.launch {
            try {
                podcastRepository.fetchPodcastShowDetail(show)
                    .onSuccess { detail ->
                        _detailState.update { state ->
                            state.copy(
                                show = detail.show,
                                episodes = detail.episodes,
                                isFollowed = detail.isFollowed,
                                isLoading = false,
                                errorMessage = null
                            )
                        }
                    }
                    .onFailure { err ->
                        _detailState.update { state ->
                            state.copy(
                                isLoading = false,
                                errorMessage = err.message ?: "No se pudo cargar el programa"
                            )
                        }
                    }
            } catch (ce: CancellationException) {
                throw ce
            }
        }
    }

    fun retryOpenShow() {
        val current = _detailState.value.show ?: return
        openShow(current)
    }

    fun toggleFollowShow(show: PodcastShow) {
        viewModelScope.launch {
            val nowFollowed = podcastRepository.toggleFollowPodcast(show)
            if (_detailState.value.show?.browseId == show.browseId) {
                _detailState.update { state ->
                    state.copy(
                        isFollowed = nowFollowed,
                        show = state.show?.copy(isFollowed = nowFollowed)
                    )
                }
            }
        }
    }

    fun playEpisode(
        episode: PodcastEpisode,
        queueEpisodes: List<PodcastEpisode> = listOf(episode)
    ) {
        viewModelScope.launch {
            val savedPositionMs = podcastRepository.getSavedPositionMs(episode.videoId)
            val effectiveQueue = queueEpisodes
                .ifEmpty { listOf(episode) }
                .map { it.toTrack() }
            val targetTrack = episode.toTrack()
            playerController.playTrack(
                track = targetTrack,
                queue = effectiveQueue,
                startPositionMs = savedPositionMs
            )
        }
    }

    fun resumeProgress(progress: PodcastEpisodeProgress) {
        playEpisode(
            episode = progress.toEpisode(),
            queueEpisodes = listOf(progress.toEpisode())
        )
    }

    fun removeFromContinueListening(episodeId: String) {
        viewModelScope.launch {
            podcastRepository.clearEpisodeProgress(episodeId)
        }
    }

    fun skipBackward15s() {
        playerController.seekBy(-15_000L)
    }

    fun skipForward30s() {
        playerController.seekBy(30_000L)
    }

    fun setPlaybackSpeed(speed: Float) {
        playerController.setPlaybackSpeed(speed.coerceIn(1.0f, 2.0f))
    }

    fun cyclePlaybackSpeed(currentSpeed: Float) {
        val steps = listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val currentIndex = steps.indexOfFirst { kotlin.math.abs(it - currentSpeed) < 0.05f }
        val nextSpeed = if (currentIndex == -1 || currentIndex == steps.lastIndex) {
            steps.first()
        } else {
            steps[currentIndex + 1]
        }
        setPlaybackSpeed(nextSpeed)
    }
}
