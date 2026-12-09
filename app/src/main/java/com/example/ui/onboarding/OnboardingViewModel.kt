package com.example.ui.onboarding

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.preferences.FavoriteArtistPreference
import com.example.data.local.preferences.ZunePreferencesDataStore
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.data.remote.ytmusic.YtMusicArtist
import com.example.ui.theme.ZuneThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Elemento seleccionable de artista en el onboarding con soporte de búsqueda y sugerencias
 * dinámicas en YouTube Music.
 */
@Immutable
data class SelectableArtist(
    val id: String,
    val name: String,
    val genre: String,
    val avatarUrl: String? = null,
    val accentHex: Long = 0xFFEC008C
)

@Immutable
data class ArtistSelectionUiState(
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val isLoadingSuggestions: Boolean = false,
    val catalogArtists: List<SelectableArtist> = OnboardingViewModel.DEFAULT_CURATED_ARTISTS,
    val searchResults: List<SelectableArtist> = emptyList(),
    val dynamicSuggestedArtists: List<SelectableArtist> = emptyList(),
    val selectedArtists: Map<String, SelectableArtist> = emptyMap(),
    val searchError: String? = null,
    val isSaving: Boolean = false
) {
    val displayedArtists: List<SelectableArtist>
        get() = if (searchQuery.isBlank()) catalogArtists else searchResults

    /**
     * Primeras 2 filas × 3 columnas = exactamente 6 artistas principales debajo del buscador.
     */
    val primaryArtists: List<SelectableArtist>
        get() = displayedArtists.take(PRIMARY_GRID_COUNT)

    val selectedCount: Int
        get() = selectedArtists.size

    val canContinue: Boolean
        get() = selectedCount >= MIN_REQUIRED_ARTISTS && !isSaving

    /**
     * Tercera fila en carrusel horizontal ("Sugeridos para ti"):
     * Combina artistas relacionados obtenidos dinámicamente de YouTubeMusicClient según la
     * selección o búsqueda actual + el resto del catálogo fuera de las 2 filas principales.
     */
    val suggestedArtists: List<SelectableArtist>
        get() {
            val primaryKeys = primaryArtists.map { it.name.lowercase().trim() }.toSet()
            val overflowFromActive = displayedArtists.drop(PRIMARY_GRID_COUNT)
            val overflowFromCatalog = catalogArtists.drop(PRIMARY_GRID_COUNT)
            val combined = buildList {
                addAll(dynamicSuggestedArtists)
                addAll(overflowFromActive)
                addAll(overflowFromCatalog)
            }
            return combined
                .distinctBy { it.name.lowercase().trim() }
                .filterNot { it.name.lowercase().trim() in primaryKeys }
                .take(MAX_SUGGESTED_CAROUSEL_COUNT)
        }

    companion object {
        const val MIN_REQUIRED_ARTISTS = 3
        const val PRIMARY_GRID_COUNT = 6
        const val MAX_SUGGESTED_CAROUSEL_COUNT = 18
    }
}

/**
 * ViewModel del flujo de bienvenida (LoginScreen + ArtistSelectionScreen).
 * Conecta la captura de sesión Google/Local, búsqueda y sugerencias dinámicas en YouTubeMusicClient
 * y persistencia reactiva en ZunePreferencesDataStore.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val preferencesDataStore: ZunePreferencesDataStore,
    private val youTubeMusicClient: YouTubeMusicClient
) : ViewModel() {

    val userPreferences: StateFlow<ZuneUserPreferences?> = preferencesDataStore.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null
        )

    private val _artistUiState = MutableStateFlow(ArtistSelectionUiState())
    val artistUiState: StateFlow<ArtistSelectionUiState> = _artistUiState.asStateFlow()

    private val searchQueryFlow = MutableStateFlow("")
    private var hasEnrichedOnlineCatalog = false
    private var relatedSuggestionsJob: Job? = null

    init {
        observeLiveArtistSearch()
    }

    /**
     * Enriquecimiento online invocado únicamente cuando `ArtistSelectionScreen` se abre con sesión
     * online activa (nunca se ejecuta en Modo sin conexión / Local).
     */
    fun ensureOnlineCatalogEnriched() {
        if (hasEnrichedOnlineCatalog) return
        hasEnrichedOnlineCatalog = true
        enrichCuratedArtistAvatars()
    }

    fun onGoogleSessionCaptured(
        session: CapturedGoogleSession,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            preferencesDataStore.saveGoogleSession(
                sapisid = session.sapisid,
                rawCookies = session.rawCookies,
                userName = session.userName,
                userEmail = session.userEmail,
                userAvatarUrl = session.userAvatarUrl
            )
            onSaved()
        }
    }

    fun onEnterOfflineMode(onSaved: () -> Unit) {
        viewModelScope.launch {
            preferencesDataStore.enterOfflineMode()
            onSaved()
        }
    }

    fun onSearchQueryChanged(query: String) {
        _artistUiState.update { state ->
            state.copy(
                searchQuery = query,
                searchError = null,
                isSearching = query.isNotBlank()
            )
        }
        searchQueryFlow.value = query
    }

    fun toggleArtistSelection(artist: SelectableArtist) {
        var wasAdded = false
        _artistUiState.update { state ->
            val updated = state.selectedArtists.toMutableMap()
            if (updated.containsKey(artist.id)) {
                updated.remove(artist.id)
            } else {
                updated[artist.id] = artist
                wasAdded = true
            }
            state.copy(selectedArtists = updated)
        }

        // Al añadir un artista, actualiza dinámicamente el carrusel "Sugeridos para ti" desde YouTubeMusicClient
        if (wasAdded) {
            fetchDynamicSuggestionsForSeed(
                seedQuery = "${artist.name} ${artist.genre}",
                fallbackGenre = artist.genre,
                excludeName = artist.name
            )
        }
    }

    fun saveSelectedArtistsAndContinue(onCompleted: () -> Unit) {
        val current = _artistUiState.value
        if (!current.canContinue) return

        viewModelScope.launch {
            _artistUiState.update { it.copy(isSaving = true) }
            val chosen = current.selectedArtists.values.toList()
            val prefsArtists = chosen.map { artist ->
                FavoriteArtistPreference(
                    id = artist.id,
                    name = artist.name,
                    genre = artist.genre,
                    avatarUrl = artist.avatarUrl
                )
            }
            val derivedGenres = chosen.map { it.genre }.toSet()

            preferencesDataStore.saveFavoriteArtistsAndGenres(
                artists = prefsArtists,
                genres = derivedGenres
            )
            _artistUiState.update { it.copy(isSaving = false) }
            onCompleted()
        }
    }

    fun setThemeMode(mode: ZuneThemeMode) {
        viewModelScope.launch {
            preferencesDataStore.setThemeMode(mode)
        }
    }

    fun resetOnboarding() {
        viewModelScope.launch {
            preferencesDataStore.clearSession()
            hasEnrichedOnlineCatalog = false
            _artistUiState.update {
                it.copy(
                    searchQuery = "",
                    searchResults = emptyList(),
                    dynamicSuggestedArtists = emptyList(),
                    selectedArtists = emptyMap(),
                    searchError = null,
                    isSaving = false,
                    isLoadingSuggestions = false
                )
            }
            searchQueryFlow.value = ""
        }
    }

    private fun fetchDynamicSuggestionsForSeed(
        seedQuery: String,
        fallbackGenre: String,
        excludeName: String
    ) {
        relatedSuggestionsJob?.cancel()
        relatedSuggestionsJob = viewModelScope.launch {
            _artistUiState.update { it.copy(isLoadingSuggestions = true) }
            val remote = youTubeMusicClient
                .searchArtists(query = seedQuery, fallbackGenre = fallbackGenre, limit = 10)
                .getOrDefault(emptyList())
                .mapIndexed { idx, ytArtist -> ytArtist.toSelectableArtist(idx) }
                .filterNot { it.name.equals(excludeName, ignoreCase = true) }

            _artistUiState.update { state ->
                val mergedSuggestions = (remote + state.dynamicSuggestedArtists)
                    .distinctBy { it.name.lowercase().trim() }
                    .take(ArtistSelectionUiState.MAX_SUGGESTED_CAROUSEL_COUNT)
                state.copy(
                    isLoadingSuggestions = false,
                    dynamicSuggestedArtists = mergedSuggestions
                )
            }
        }
    }

    private fun observeLiveArtistSearch() {
        viewModelScope.launch {
            searchQueryFlow
                .debounce(350L)
                .distinctUntilChanged()
                .collectLatest { rawQuery ->
                    val query = rawQuery.trim()
                    if (query.isEmpty()) {
                        _artistUiState.update {
                            it.copy(
                                isSearching = false,
                                searchResults = emptyList(),
                                searchError = null
                            )
                        }
                        return@collectLatest
                    }

                    val localMatches = _artistUiState.value.catalogArtists.filter { artist ->
                        artist.name.contains(query, ignoreCase = true) ||
                            artist.genre.contains(query, ignoreCase = true)
                    }

                    val inferredGenre = inferGenreForQuery(query)
                    val remoteResult = youTubeMusicClient.searchArtists(
                        query = query,
                        fallbackGenre = inferredGenre,
                        limit = 18
                    )

                    remoteResult.fold(
                        onSuccess = { remoteArtists ->
                            val mapped = remoteArtists.mapIndexed { idx, ytArtist ->
                                ytArtist.toSelectableArtist(idx)
                            }
                            val combined = (mapped + localMatches)
                                .distinctBy { it.name.lowercase().trim() }
                            val extraSuggestions = combined.drop(ArtistSelectionUiState.PRIMARY_GRID_COUNT)
                            _artistUiState.update { state ->
                                state.copy(
                                    isSearching = false,
                                    searchResults = combined,
                                    dynamicSuggestedArtists = (extraSuggestions + state.dynamicSuggestedArtists)
                                        .distinctBy { it.name.lowercase().trim() }
                                        .take(ArtistSelectionUiState.MAX_SUGGESTED_CAROUSEL_COUNT),
                                    searchError = null
                                )
                            }
                        },
                        onFailure = {
                            _artistUiState.update { state ->
                                state.copy(
                                    isSearching = false,
                                    searchResults = localMatches,
                                    searchError = null
                                )
                            }
                        }
                    )
                }
        }
    }

    /**
     * Enriquece en segundo plano los avatares reales de los artistas curados usando YouTubeMusicClient
     * cuando el usuario inicia sesión online.
     */
    private fun enrichCuratedArtistAvatars() {
        viewModelScope.launch {
            val baseArtists = _artistUiState.value.catalogArtists
            val enriched = coroutineScope {
                baseArtists.map { artist ->
                    async {
                        val match = youTubeMusicClient
                            .searchArtists(query = artist.name, fallbackGenre = artist.genre, limit = 1)
                            .getOrNull()
                            ?.firstOrNull()
                        if (match?.avatarUrl != null) {
                            artist.copy(avatarUrl = match.avatarUrl)
                        } else {
                            artist
                        }
                    }
                }.awaitAll()
            }
            _artistUiState.update { state ->
                val updatedSelected = state.selectedArtists.mapValues { (_, selected) ->
                    enriched.firstOrNull { it.id == selected.id } ?: selected
                }
                state.copy(
                    catalogArtists = enriched,
                    selectedArtists = updatedSelected
                )
            }
        }
    }

    private fun YtMusicArtist.toSelectableArtist(index: Int): SelectableArtist {
        val palette = ARTIST_FALLBACK_ACCENTS
        return SelectableArtist(
            id = id,
            name = name,
            genre = genre,
            avatarUrl = avatarUrl,
            accentHex = palette[index % palette.size]
        )
    }

    private fun inferGenreForQuery(query: String): String {
        val lower = query.lowercase()
        return when {
            "rock" in lower || "metal" in lower -> "Alt-Rock"
            "pop" in lower -> "Indie Pop"
            "jazz" in lower || "soul" in lower -> "Neo-Soul"
            "electro" in lower || "house" in lower || "techno" in lower -> "Electrónica"
            "ambient" in lower -> "Ambient"
            "lofi" in lower || "lo-fi" in lower -> "Lo-Fi"
            "synth" in lower -> "Synthwave"
            "r&b" in lower || "rnb" in lower -> "R&B"
            "hip" in lower || "rap" in lower -> "Hip-Hop"
            "latin" in lower || "reggaeton" in lower -> "Latino"
            else -> "YouTube Music"
        }
    }

    companion object {
        private val ARTIST_FALLBACK_ACCENTS = listOf(
            0xFFEC008C,
            0xFF6A1B9A,
            0xFFF7941D,
            0xFF283593,
            0xFF00695C,
            0xFFC2185B,
            0xFF37474F,
            0xFF4527A0,
            0xFFD84315
        )

        /**
         * Catálogo inicial de 14 artistas reales:
         * - Primeros 6 en la cuadrícula principal (2 filas × 3 columnas).
         * - 8 adicionales listos para explorar en el carrusel horizontal "Sugeridos para ti",
         *   enriquecidos dinámicamente desde YouTubeMusicClient al seleccionar o buscar artistas.
         */
        val DEFAULT_CURATED_ARTISTS: List<SelectableArtist> = listOf(
            SelectableArtist(
                id = "curated_tame_impala",
                name = "Tame Impala",
                genre = "Indie Pop",
                accentHex = 0xFFEC008C
            ),
            SelectableArtist(
                id = "curated_daft_punk",
                name = "Daft Punk",
                genre = "Electrónica",
                accentHex = 0xFF3949AB
            ),
            SelectableArtist(
                id = "curated_frank_ocean",
                name = "Frank Ocean",
                genre = "Neo-Soul",
                accentHex = 0xFFF7941D
            ),
            SelectableArtist(
                id = "curated_radiohead",
                name = "Radiohead",
                genre = "Alt-Rock",
                accentHex = 0xFF37474F
            ),
            SelectableArtist(
                id = "curated_brian_eno",
                name = "Brian Eno",
                genre = "Ambient",
                accentHex = 0xFF00695C
            ),
            SelectableArtist(
                id = "curated_the_weeknd",
                name = "The Weeknd",
                genre = "R&B",
                accentHex = 0xFFB8006D
            ),
            SelectableArtist(
                id = "curated_beach_house",
                name = "Beach House",
                genre = "Dream Pop",
                accentHex = 0xFF5E35B1
            ),
            SelectableArtist(
                id = "curated_nujabes",
                name = "Nujabes",
                genre = "Lo-Fi",
                accentHex = 0xFF6D4C41
            ),
            SelectableArtist(
                id = "curated_kavinsky",
                name = "Kavinsky",
                genre = "Synthwave",
                accentHex = 0xFFD81B60
            ),
            SelectableArtist(
                id = "curated_khruangbin",
                name = "Khruangbin",
                genre = "Psychedelic Funk",
                accentHex = 0xFFE65100
            ),
            SelectableArtist(
                id = "curated_fred_again",
                name = "Fred again..",
                genre = "House",
                accentHex = 0xFF00838F
            ),
            SelectableArtist(
                id = "curated_sza",
                name = "SZA",
                genre = "R&B",
                accentHex = 0xFFC2185B
            ),
            SelectableArtist(
                id = "curated_gorillaz",
                name = "Gorillaz",
                genre = "Alt-Pop",
                accentHex = 0xFF2E7D32
            ),
            SelectableArtist(
                id = "curated_bonobo",
                name = "Bonobo",
                genre = "Downtempo",
                accentHex = 0xFF4527A0
            )
        )
    }
}
