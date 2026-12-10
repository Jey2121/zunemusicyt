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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
 * Elemento seleccionable de artista en el onboarding con reemplazo dinámico por género
 * y búsqueda en vivo contra YouTube Music.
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
    /**
     * Exactamente los 6 huecos visibles de la cuadrícula de 2 filas × 3 columnas en vista inicial.
     * Al seleccionar un artista en la posición `i`, se reemplaza en ese mismo índice por otro
     * artista recomendado del mismo género musical.
     */
    val gridSlots: List<SelectableArtist> = OnboardingViewModel.INITIAL_GRID_ARTISTS,
    val searchResults: List<SelectableArtist> = emptyList(),
    val selectedArtists: Map<String, SelectableArtist> = emptyMap(),
    /**
     * IDs de artistas actualmente ejecutando la transición de selección antes de desaparecer
     * y ser reemplazados en su hueco.
     */
    val transitioningArtistIds: Set<String> = emptySet(),
    val searchError: String? = null,
    val isSaving: Boolean = false
) {
    /**
     * Lista efectiva mostrada en la cuadrícula de 2 filas × 3 columnas (máximo 6 artistas):
     * - Sin búsqueda: los 6 huecos dinámicos `gridSlots`.
     * - Con búsqueda: únicamente los artistas coincidentes en tiempo real.
     */
    val primaryArtists: List<SelectableArtist>
        get() = if (searchQuery.isBlank()) {
            gridSlots.take(PRIMARY_GRID_COUNT)
        } else {
            searchResults.take(PRIMARY_GRID_COUNT)
        }

    val selectedCount: Int
        get() = selectedArtists.size

    val canContinue: Boolean
        get() = selectedCount >= MIN_REQUIRED_ARTISTS && !isSaving

    companion object {
        const val MIN_REQUIRED_ARTISTS = 3
        const val PRIMARY_GRID_COUNT = 6
    }
}

/**
 * ViewModel del flujo de bienvenida (`LoginScreen` + `ArtistSelectionScreen`).
 * Gestiona:
 * - Persistencia segura de sesión Google / Modo Local.
 * - Cuadrícula dinámica de 2×3 artistas con reemplazo inmediato en el mismo hueco por otro
 *   artista del mismo género musical al seleccionar cualquier artista.
 * - Búsqueda en tiempo real sin barra inferior de sugerencias fijas.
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

    /**
     * Caché en memoria de artistas descubiertos por género (enriquecidos desde YouTubeMusicClient
     * y combinados con el catálogo curado por género) para reemplazos instantáneos sin duplicados.
     */
    private val dynamicGenrePools = mutableMapOf<String, MutableList<SelectableArtist>>()
    private val avatarCacheByNormalizedName = mutableMapOf<String, String>()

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
        enrichInitialGridAvatars()
    }

    fun onGoogleSessionCaptured(
        session: CapturedGoogleSession,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            preferencesDataStore.saveGoogleSession(
                sapisid = session.sapisid,
                sid = session.sid,
                hsid = session.hsid,
                ssid = session.ssid,
                rawCookies = session.rawCookies,
                visitorData = session.visitorData,
                dataSyncId = session.dataSyncId,
                userName = session.userName,
                userEmail = session.userEmail,
                userAvatarUrl = session.userAvatarUrl
            )
            youTubeMusicClient.restorePersistedSession()
            onSaved()
        }
    }

    fun onEnterOfflineMode(onSaved: () -> Unit) {
        viewModelScope.launch {
            youTubeMusicClient.clearWebSessionCookies()
            preferencesDataStore.enterOfflineMode()
            onSaved()
        }
    }

    /**
     * Filtra inmediatamente el catálogo local/en memoria mientras dispara la búsqueda en vivo
     * contra `YouTubeMusicClient`, mostrando únicamente resultados coincidentes en la cuadrícula.
     */
    fun onSearchQueryChanged(query: String) {
        val trimmed = query.trim()
        val instantLocalMatches = if (trimmed.isEmpty()) {
            emptyList()
        } else {
            findLocalSearchMatches(trimmed, _artistUiState.value.selectedArtists.keys)
        }

        _artistUiState.update { state ->
            state.copy(
                searchQuery = query,
                searchError = null,
                isSearching = trimmed.isNotEmpty(),
                searchResults = if (trimmed.isEmpty()) emptyList() else instantLocalMatches
            )
        }
        searchQueryFlow.value = query
    }

    /**
     * Selecciona un artista de la cuadrícula:
     * 1. Lo registra inmediatamente en `selectedArtists` (incrementa contador y activa animación visual).
     * 2. Tras una breve pausa de confirmación táctil, lo reemplaza exactamente en el mismo hueco
     *    por un nuevo artista recomendado perteneciente al mismo género musical.
     * 3. Enriquece su avatar y pre-carga más artistas de ese género desde `YouTubeMusicClient`.
     */
    fun toggleArtistSelection(artist: SelectableArtist) {
        val currentState = _artistUiState.value
        if (artist.id in currentState.transitioningArtistIds) return

        val alreadySelected = artist.id in currentState.selectedArtists
        if (alreadySelected) {
            _artistUiState.update { state ->
                val updated = state.selectedArtists.toMutableMap().apply { remove(artist.id) }
                state.copy(selectedArtists = updated)
            }
            return
        }

        val isInSearchMode = currentState.searchQuery.isNotBlank()

        // 1. Registrar selección y marcar en transición para evitar dobles toques durante la animación
        _artistUiState.update { state ->
            val updatedSelected = state.selectedArtists.toMutableMap().apply {
                put(artist.id, artist)
            }
            state.copy(
                selectedArtists = updatedSelected,
                transitioningArtistIds = state.transitioningArtistIds + artist.id
            )
        }

        // 2. Programar reemplazo inmediato en el mismo hueco con otro artista del mismo género
        viewModelScope.launch {
            delay(SELECTION_FEEDBACK_DELAY_MS)

            val snapshot = _artistUiState.value
            val excludedNames = buildExcludedNames(snapshot, justSelected = artist)
            val instantReplacement = pickNextSameGenreReplacement(
                genre = artist.genre,
                excludedNormalizedNames = excludedNames
            )

            if (instantReplacement != null) {
                replaceArtistInExactSlot(
                    oldArtistId = artist.id,
                    replacement = instantReplacement,
                    wasSearchMode = isInSearchMode
                )
                enrichSingleArtistAvatarAsync(instantReplacement)
                prefetchMoreSameGenreArtistsAsync(
                    seedArtist = artist,
                    excludedNormalizedNames = excludedNames + instantReplacement.name.normalizeKey()
                )
            } else {
                // Si el género es poco común (ej. búsqueda libre), busca dinámicamente en YouTube Music
                val remoteCandidates = fetchSameGenreArtistsFromRemote(
                    seedArtist = artist,
                    excludedNormalizedNames = excludedNames
                )
                val replacement = remoteCandidates.firstOrNull()
                    ?: pickFallbackCatalogArtist(excludedNames, artist.genre)

                if (replacement != null) {
                    replaceArtistInExactSlot(
                        oldArtistId = artist.id,
                        replacement = replacement,
                        wasSearchMode = isInSearchMode
                    )
                    if (replacement.avatarUrl.isNullOrBlank()) {
                        enrichSingleArtistAvatarAsync(replacement)
                    }
                } else {
                    _artistUiState.update { state ->
                        state.copy(transitioningArtistIds = state.transitioningArtistIds - artist.id)
                    }
                }
            }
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
            youTubeMusicClient.clearWebSessionCookies()
            preferencesDataStore.clearSession()
            hasEnrichedOnlineCatalog = false
            dynamicGenrePools.clear()
            _artistUiState.value = ArtistSelectionUiState()
            searchQueryFlow.value = ""
        }
    }

    private fun replaceArtistInExactSlot(
        oldArtistId: String,
        replacement: SelectableArtist,
        wasSearchMode: Boolean
    ) {
        _artistUiState.update { state ->
            val updatedGrid = state.gridSlots.map { slot ->
                if (slot.id == oldArtistId) replacement else slot
            }
            val updatedSearch = if (wasSearchMode && state.searchQuery.isNotBlank()) {
                val index = state.searchResults.indexOfFirst { it.id == oldArtistId }
                if (index >= 0) {
                    state.searchResults.toMutableList().apply {
                        set(index, replacement)
                    }
                } else {
                    state.searchResults
                }
            } else {
                state.searchResults
            }

            state.copy(
                gridSlots = updatedGrid,
                searchResults = updatedSearch,
                transitioningArtistIds = state.transitioningArtistIds - oldArtistId
            )
        }
    }

    private fun buildExcludedNames(
        state: ArtistSelectionUiState,
        justSelected: SelectableArtist
    ): Set<String> {
        return buildSet {
            add(justSelected.name.normalizeKey())
            state.selectedArtists.values.forEach { add(it.name.normalizeKey()) }
            state.gridSlots.forEach { add(it.name.normalizeKey()) }
            if (state.searchQuery.isNotBlank()) {
                state.searchResults.take(ArtistSelectionUiState.PRIMARY_GRID_COUNT)
                    .forEach { add(it.name.normalizeKey()) }
            }
        }
    }

    private fun pickNextSameGenreReplacement(
        genre: String,
        excludedNormalizedNames: Set<String>
    ): SelectableArtist? {
        val canonicalGenre = canonicalGenreKey(genre)

        // 1. Priorizar artistas previamente descubiertos en YouTube Music para ese mismo género
        val remotePool = dynamicGenrePools[canonicalGenre].orEmpty()
        remotePool.firstOrNull { it.name.normalizeKey() !in excludedNormalizedNames }?.let { match ->
            return match.withCachedAvatar()
        }

        // 2. Buscar en el catálogo curado del mismo género
        val curatedPool = GENRE_RECOMMENDATION_POOLS[canonicalGenre].orEmpty()
        curatedPool.firstOrNull { it.name.normalizeKey() !in excludedNormalizedNames }?.let { match ->
            return match.withCachedAvatar()
        }

        // 3. Coincidencia flexible en el resto de pools si el nombre del género contiene subgénero
        val fuzzyMatch = GENRE_RECOMMENDATION_POOLS.entries
            .firstOrNull { (poolGenre, _) ->
                poolGenre.contains(canonicalGenre, ignoreCase = true) ||
                    canonicalGenre.contains(poolGenre, ignoreCase = true)
            }
            ?.value
            ?.firstOrNull { it.name.normalizeKey() !in excludedNormalizedNames }

        return fuzzyMatch?.withCachedAvatar()
    }

    private fun pickFallbackCatalogArtist(
        excludedNormalizedNames: Set<String>,
        preferredGenre: String
    ): SelectableArtist? {
        return ALL_CURATED_ARTISTS
            .firstOrNull { it.name.normalizeKey() !in excludedNormalizedNames }
            ?.copy(genre = preferredGenre.ifBlank { "Indie Pop" })
            ?.withCachedAvatar()
    }

    private fun prefetchMoreSameGenreArtistsAsync(
        seedArtist: SelectableArtist,
        excludedNormalizedNames: Set<String>
    ) {
        viewModelScope.launch {
            fetchSameGenreArtistsFromRemote(
                seedArtist = seedArtist,
                excludedNormalizedNames = excludedNormalizedNames
            )
        }
    }

    private suspend fun fetchSameGenreArtistsFromRemote(
        seedArtist: SelectableArtist,
        excludedNormalizedNames: Set<String>
    ): List<SelectableArtist> {
        val canonicalGenre = canonicalGenreKey(seedArtist.genre)
        val displayGenre = seedArtist.genre.ifBlank { "Indie Pop" }
        val remote = youTubeMusicClient
            .searchArtists(
                query = "${seedArtist.genre} ${seedArtist.name}",
                fallbackGenre = displayGenre,
                limit = 10
            )
            .getOrDefault(emptyList())
            .mapIndexed { idx, ytArtist ->
                ytArtist.toSelectableArtist(idx).copy(genre = displayGenre)
            }
            .filter { candidate ->
                candidate.name.normalizeKey() !in excludedNormalizedNames
            }

        if (remote.isNotEmpty()) {
            remote.forEach { artist ->
                artist.avatarUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    avatarCacheByNormalizedName[artist.name.normalizeKey()] = url
                }
            }
            val bucket = dynamicGenrePools.getOrPut(canonicalGenre) { mutableListOf() }
            val existingKeys = bucket.map { it.name.normalizeKey() }.toMutableSet()
            remote.forEach { artist ->
                if (existingKeys.add(artist.name.normalizeKey())) {
                    bucket.add(artist)
                }
            }
        }
        return remote
    }

    private fun enrichSingleArtistAvatarAsync(artist: SelectableArtist) {
        val key = artist.name.normalizeKey()
        val cached = avatarCacheByNormalizedName[key]
        if (!cached.isNullOrBlank()) {
            applyAvatarToMatchingArtist(artist.id, cached)
            return
        }

        viewModelScope.launch {
            val resolvedUrl = youTubeMusicClient
                .searchArtists(query = artist.name, fallbackGenre = artist.genre, limit = 1)
                .getOrNull()
                ?.firstOrNull()
                ?.avatarUrl
                ?.takeIf { it.isNotBlank() }
                ?: return@launch

            avatarCacheByNormalizedName[key] = resolvedUrl
            applyAvatarToMatchingArtist(artist.id, resolvedUrl)
        }
    }

    private fun applyAvatarToMatchingArtist(artistId: String, avatarUrl: String) {
        _artistUiState.update { state ->
            state.copy(
                gridSlots = state.gridSlots.map { slot ->
                    if (slot.id == artistId && slot.avatarUrl.isNullOrBlank()) {
                        slot.copy(avatarUrl = avatarUrl)
                    } else {
                        slot
                    }
                },
                searchResults = state.searchResults.map { item ->
                    if (item.id == artistId && item.avatarUrl.isNullOrBlank()) {
                        item.copy(avatarUrl = avatarUrl)
                    } else {
                        item
                    }
                },
                selectedArtists = state.selectedArtists.mapValues { (_, selected) ->
                    if (selected.id == artistId && selected.avatarUrl.isNullOrBlank()) {
                        selected.copy(avatarUrl = avatarUrl)
                    } else {
                        selected
                    }
                }
            )
        }
    }

    private fun observeLiveArtistSearch() {
        viewModelScope.launch {
            searchQueryFlow
                .debounce(280L)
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

                    val selectedIds = _artistUiState.value.selectedArtists.keys
                    val localMatches = findLocalSearchMatches(query, selectedIds)
                    val inferredGenre = inferGenreForQuery(query)

                    val remoteResult = youTubeMusicClient.searchArtists(
                        query = query,
                        fallbackGenre = inferredGenre,
                        limit = 12
                    )

                    remoteResult.fold(
                        onSuccess = { remoteArtists ->
                            val mapped = remoteArtists.mapIndexed { idx, ytArtist ->
                                ytArtist.toSelectableArtist(idx)
                            }
                            mapped.forEach { artist ->
                                artist.avatarUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                    avatarCacheByNormalizedName[artist.name.normalizeKey()] = url
                                }
                            }
                            val combined = (mapped + localMatches)
                                .distinctBy { it.name.normalizeKey() }
                                .filterNot { it.id in selectedIds }

                            _artistUiState.update { state ->
                                // Evitar sobreescribir si el usuario ya limpió la búsqueda
                                if (state.searchQuery.trim() != query) {
                                    state
                                } else {
                                    state.copy(
                                        isSearching = false,
                                        searchResults = combined,
                                        searchError = null
                                    )
                                }
                            }
                        },
                        onFailure = {
                            _artistUiState.update { state ->
                                if (state.searchQuery.trim() != query) {
                                    state
                                } else {
                                    state.copy(
                                        isSearching = false,
                                        searchResults = localMatches,
                                        searchError = null
                                    )
                                }
                            }
                        }
                    )
                }
        }
    }

    private fun findLocalSearchMatches(
        query: String,
        excludedSelectedIds: Set<String>
    ): List<SelectableArtist> {
        val cachedRemote = dynamicGenrePools.values.flatten()
        val combinedPool = (_artistUiState.value.gridSlots + cachedRemote + ALL_CURATED_ARTISTS)
            .distinctBy { it.name.normalizeKey() }
            .filterNot { it.id in excludedSelectedIds }

        return combinedPool
            .filter { artist ->
                artist.name.contains(query, ignoreCase = true) ||
                    artist.genre.contains(query, ignoreCase = true)
            }
            .map { it.withCachedAvatar() }
    }

    /**
     * Enriquece en segundo plano los avatares reales de los 6 artistas iniciales usando
     * `YouTubeMusicClient` cuando el usuario inicia sesión online.
     */
    private fun enrichInitialGridAvatars() {
        viewModelScope.launch {
            val baseArtists = _artistUiState.value.gridSlots
            val enriched = coroutineScope {
                baseArtists.map { artist ->
                    async {
                        val match = youTubeMusicClient
                            .searchArtists(query = artist.name, fallbackGenre = artist.genre, limit = 1)
                            .getOrNull()
                            ?.firstOrNull()
                        val resolvedUrl = match?.avatarUrl?.takeIf { it.isNotBlank() }
                        if (resolvedUrl != null) {
                            avatarCacheByNormalizedName[artist.name.normalizeKey()] = resolvedUrl
                            artist.copy(avatarUrl = resolvedUrl)
                        } else {
                            artist
                        }
                    }
                }.awaitAll()
            }
            val enrichedById = enriched.associateBy { it.id }
            _artistUiState.update { state ->
                state.copy(
                    gridSlots = state.gridSlots.map { slot ->
                        enrichedById[slot.id] ?: slot
                    },
                    selectedArtists = state.selectedArtists.mapValues { (_, selected) ->
                        enrichedById[selected.id] ?: selected
                    }
                )
            }
        }
    }

    private fun SelectableArtist.withCachedAvatar(): SelectableArtist {
        if (!avatarUrl.isNullOrBlank()) return this
        val cached = avatarCacheByNormalizedName[name.normalizeKey()]
        return if (!cached.isNullOrBlank()) copy(avatarUrl = cached) else this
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

    private fun String.normalizeKey(): String = lowercase().trim()

    private fun canonicalGenreKey(rawGenre: String): String {
        val lower = rawGenre.lowercase().trim()
        return when {
            "indie" in lower || "dream" in lower || "alt-pop" in lower -> "indie pop"
            "electr" in lower || "house" in lower || "techno" in lower || "synth" in lower -> "electrónica"
            "neo-soul" in lower || "soul" in lower || "funk" in lower -> "neo-soul"
            "alt-rock" in lower || "rock" in lower || "metal" in lower || "punk" in lower -> "alt-rock"
            "ambient" in lower || "downtempo" in lower || "lo-fi" in lower || "lofi" in lower -> "ambient"
            "r&b" in lower || "rnb" in lower -> "r&b"
            "hip" in lower || "rap" in lower || "trap" in lower -> "hip-hop"
            "latin" in lower || "reggaeton" in lower || "urbano" in lower || "español" in lower -> "latino"
            else -> lower
        }
    }

    private fun inferGenreForQuery(query: String): String {
        val lower = query.lowercase()
        return when {
            "rock" in lower || "metal" in lower -> "Alt-Rock"
            "pop" in lower -> "Indie Pop"
            "jazz" in lower || "soul" in lower -> "Neo-Soul"
            "electro" in lower || "house" in lower || "techno" in lower -> "Electrónica"
            "ambient" in lower -> "Ambient"
            "lofi" in lower || "lo-fi" in lower -> "Ambient"
            "synth" in lower -> "Electrónica"
            "r&b" in lower || "rnb" in lower -> "R&B"
            "hip" in lower || "rap" in lower -> "Hip-Hop"
            "latin" in lower || "reggaeton" in lower -> "Latino"
            else -> "Indie Pop"
        }
    }

    companion object {
        private const val SELECTION_FEEDBACK_DELAY_MS = 120L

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
         * 6 artistas iniciales para los 6 huecos de la cuadrícula de 2 filas × 3 columnas.
         */
        val INITIAL_GRID_ARTISTS: List<SelectableArtist> = listOf(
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
            )
        )

        /**
         * Pools curados organizados por género musical para garantizar reemplazos instantáneos
         * del mismo género en el hueco exacto del artista recién seleccionado.
         */
        private val GENRE_RECOMMENDATION_POOLS: Map<String, List<SelectableArtist>> = mapOf(
            "indie pop" to listOf(
                SelectableArtist("pool_mgmt", "MGMT", "Indie Pop", accentHex = 0xFFD81B60),
                SelectableArtist("pool_phoenix", "Phoenix", "Indie Pop", accentHex = 0xFFEC008C),
                SelectableArtist("pool_metronomy", "Metronomy", "Indie Pop", accentHex = 0xFF8E24AA),
                SelectableArtist("pool_beach_house", "Beach House", "Indie Pop", accentHex = 0xFF5E35B1),
                SelectableArtist("pool_clairo", "Clairo", "Indie Pop", accentHex = 0xFFC2185B),
                SelectableArtist("pool_foster", "Foster the People", "Indie Pop", accentHex = 0xFFE91E63),
                SelectableArtist("pool_empire_sun", "Empire of the Sun", "Indie Pop", accentHex = 0xFFAD1457)
            ),
            "electrónica" to listOf(
                SelectableArtist("pool_justice", "Justice", "Electrónica", accentHex = 0xFF3949AB),
                SelectableArtist("pool_disclosure", "Disclosure", "Electrónica", accentHex = 0xFF1E88E5),
                SelectableArtist("pool_fred_again", "Fred again..", "Electrónica", accentHex = 0xFF00838F),
                SelectableArtist("pool_kavinsky", "Kavinsky", "Electrónica", accentHex = 0xFFD81B60),
                SelectableArtist("pool_flume", "Flume", "Electrónica", accentHex = 0xFF5E35B1),
                SelectableArtist("pool_odesza", "ODESZA", "Electrónica", accentHex = 0xFF283593),
                SelectableArtist("pool_rufus", "RÜFÜS DU SOL", "Electrónica", accentHex = 0xFF00695C)
            ),
            "neo-soul" to listOf(
                SelectableArtist("pool_daniel_caesar", "Daniel Caesar", "Neo-Soul", accentHex = 0xFFF7941D),
                SelectableArtist("pool_steve_lacy", "Steve Lacy", "Neo-Soul", accentHex = 0xFFE65100),
                SelectableArtist("pool_anderson_paak", "Anderson .Paak", "Neo-Soul", accentHex = 0xFFEF6C00),
                SelectableArtist("pool_khruangbin", "Khruangbin", "Neo-Soul", accentHex = 0xFFD84315),
                SelectableArtist("pool_kali_uchis", "Kali Uchis", "Neo-Soul", accentHex = 0xFFEC008C),
                SelectableArtist("pool_erykah_badu", "Erykah Badu", "Neo-Soul", accentHex = 0xFF6D4C41),
                SelectableArtist("pool_blood_orange", "Blood Orange", "Neo-Soul", accentHex = 0xFFF4511E)
            ),
            "alt-rock" to listOf(
                SelectableArtist("pool_arctic_monkeys", "Arctic Monkeys", "Alt-Rock", accentHex = 0xFF37474F),
                SelectableArtist("pool_the_strokes", "The Strokes", "Alt-Rock", accentHex = 0xFF455A64),
                SelectableArtist("pool_interpol", "Interpol", "Alt-Rock", accentHex = 0xFF263238),
                SelectableArtist("pool_gorillaz", "Gorillaz", "Alt-Rock", accentHex = 0xFF2E7D32),
                SelectableArtist("pool_muse", "Muse", "Alt-Rock", accentHex = 0xFF283593),
                SelectableArtist("pool_arcade_fire", "Arcade Fire", "Alt-Rock", accentHex = 0xFF5D4037),
                SelectableArtist("pool_soda_stereo", "Soda Stereo", "Alt-Rock", accentHex = 0xFF4527A0)
            ),
            "ambient" to listOf(
                SelectableArtist("pool_tycho", "Tycho", "Ambient", accentHex = 0xFF00695C),
                SelectableArtist("pool_bonobo", "Bonobo", "Ambient", accentHex = 0xFF4527A0),
                SelectableArtist("pool_nujabes", "Nujabes", "Ambient", accentHex = 0xFF6D4C41),
                SelectableArtist("pool_aphex_twin", "Aphex Twin", "Ambient", accentHex = 0xFF00838F),
                SelectableArtist("pool_boards_canada", "Boards of Canada", "Ambient", accentHex = 0xFF2E7D32),
                SelectableArtist("pool_jon_hopkins", "Jon Hopkins", "Ambient", accentHex = 0xFF00796B),
                SelectableArtist("pool_four_tet", "Four Tet", "Ambient", accentHex = 0xFF3949AB)
            ),
            "r&b" to listOf(
                SelectableArtist("pool_sza", "SZA", "R&B", accentHex = 0xFFC2185B),
                SelectableArtist("pool_brent_faiyaz", "Brent Faiyaz", "R&B", accentHex = 0xFFB8006D),
                SelectableArtist("pool_miguel", "Miguel", "R&B", accentHex = 0xFF880E4F),
                SelectableArtist("pool_giveon", "Giveon", "R&B", accentHex = 0xFF6A1B9A),
                SelectableArtist("pool_jorja_smith", "Jorja Smith", "R&B", accentHex = 0xFFAD1457),
                SelectableArtist("pool_bryson_tiller", "Bryson Tiller", "R&B", accentHex = 0xFF9C27B0),
                SelectableArtist("pool_summer_walker", "Summer Walker", "R&B", accentHex = 0xFFD81B60)
            ),
            "hip-hop" to listOf(
                SelectableArtist("pool_kendrick", "Kendrick Lamar", "Hip-Hop", accentHex = 0xFF37474F),
                SelectableArtist("pool_tyler", "Tyler, The Creator", "Hip-Hop", accentHex = 0xFFEC008C),
                SelectableArtist("pool_travis", "Travis Scott", "Hip-Hop", accentHex = 0xFF6D4C41),
                SelectableArtist("pool_jcole", "J. Cole", "Hip-Hop", accentHex = 0xFF283593),
                SelectableArtist("pool_asap", "A\$AP Rocky", "Hip-Hop", accentHex = 0xFF4527A0)
            ),
            "latino" to listOf(
                SelectableArtist("pool_rosalia", "Rosalía", "Latino", accentHex = 0xFFD81B60),
                SelectableArtist("pool_clubz", "Clubz", "Latino", accentHex = 0xFFEC008C),
                SelectableArtist("pool_porter", "Porter", "Latino", accentHex = 0xFF3949AB),
                SelectableArtist("pool_zoe", "Zoé", "Latino", accentHex = 0xFF00695C),
                SelectableArtist("pool_natalia", "Natalia Lafourcade", "Latino", accentHex = 0xFFF7941D)
            )
        )

        val ALL_CURATED_ARTISTS: List<SelectableArtist> =
            INITIAL_GRID_ARTISTS + GENRE_RECOMMENDATION_POOLS.values.flatten()
    }
}
