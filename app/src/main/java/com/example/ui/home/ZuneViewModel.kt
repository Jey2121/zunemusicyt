package com.example.ui.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioOutputMonitor
import com.example.audio.AudioOutputState
import com.example.audio.AudioSpectrumSnapshot
import com.example.audio.ZuneFftAudioProcessor
import com.example.data.local.database.FollowedArtistEntity
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.FavoriteArtistPreference
import com.example.data.local.preferences.TrackSwipeAction
import com.example.data.local.preferences.ZunePreferencesDataStore
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.lyrics.LyricLine
import com.example.data.lyrics.ZuneLyricsRepository
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.example.data.repository.HomeFeedCacheSnapshot
import com.example.data.repository.HybridMusicRepository
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.LocalArtistGroup
import com.example.data.repository.LocalHeroSuggestionSeed
import com.example.data.repository.MoodMoment
import com.example.data.repository.MoodPlaylistItem
import com.example.data.repository.MoodPlaylistSection
import com.example.data.repository.OfflineLibraryEntry
import com.example.data.repository.OfflineTrackOrigin
import com.example.domain.model.Track
import com.example.playback.ZuneCastManager
import com.example.playback.ZunePlaybackCache
import com.example.playback.ZunePlayerController
import com.example.ui.onboarding.CapturedGoogleSession
import com.example.ui.search.SearchArtistResult
import com.example.ui.search.SearchSourceFilter
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Pestañas de categoría principales de la pantalla Home.
 */
enum class HomeTab {
    MUSIC,
    MOMENTOS,
    PLAYLISTS,
    LOCAL
}

/**
 * Filtro de origen dentro de la pestaña Local (MediaStore vs Descargas offline de YouTube Music).
 */
enum class LocalLibraryFilter {
    ALL,
    DEVICE,
    DOWNLOADS
}

/**
 * Tipo de contenido sugerido en los slides del carrusel Hero superior.
 */
enum class HeroSuggestionType {
    PLAYLIST,
    SONG
}

/**
 * Elemento interactivo del muro mosaico animado del Slide 1 ("Carátulas en rotación").
 * Vincula cada portada (álbum local, artista favorito o sugerencia de YouTube Music) con su
 * pista o cola reproducible en `ZunePlayerController`.
 */
@Immutable
data class CoverWallTileItem(
    val id: String,
    val title: String,
    val artworkUri: String?,
    val fallbackStyleIndex: Int = 0,
    val track: Track? = null,
    val queue: List<Track> = emptyList(),
    val artistName: String? = null
)

/**
 * Slide individual del carrusel automático superior:
 * - Slide 1 (índice 0): Muro diagonal de carátulas (4 segundos).
 * - Slides 2..11 (índices 1..10): Hasta 10 sugerencias personalizadas de canciones o playlists
 *   de YouTube Music (3 segundos cada una).
 */
@Immutable
sealed interface HeroSlide {
    val id: String
    val durationMs: Long

    @Immutable
    data class CoverWall(
        override val id: String = "hero_cover_wall",
        val artworkUris: List<String> = emptyList(),
        val tiles: List<CoverWallTileItem> = emptyList(),
        override val durationMs: Long = 4_000L
    ) : HeroSlide

    @Immutable
    data class Suggestion(
        override val id: String,
        val type: HeroSuggestionType,
        val badgeMeta: String,
        val title: String,
        val subtitle: String,
        val artworkUri: String?,
        val accentIndex: Int = 0,
        val tracks: List<Track> = emptyList(),
        override val durationMs: Long = 3_000L
    ) : HeroSlide
}

/**
 * Artista mostrado en el carrusel horizontal "Artistas >".
 */
@Immutable
data class HomeArtistItem(
    val id: String,
    val name: String,
    val genre: String,
    val avatarUrl: String?,
    val accentHex: Long = 0xFFEC008C
)

/**
 * Artistas recomendados de respaldo para garantizar que la sección "Artistas >"
 * nunca aparezca vacía cuando aún no hay canciones locales escaneadas ni permisos concedidos.
 */
val DEFAULT_FALLBACK_HOME_ARTISTS: List<HomeArtistItem> = listOf(
    HomeArtistItem(
        id = "fallback_artist_tame_impala",
        name = "Tame Impala",
        genre = "Indie Pop",
        avatarUrl = null,
        accentHex = 0xFFEC008C
    ),
    HomeArtistItem(
        id = "fallback_artist_daft_punk",
        name = "Daft Punk",
        genre = "Electrónica",
        avatarUrl = null,
        accentHex = 0xFF3949AB
    ),
    HomeArtistItem(
        id = "fallback_artist_frank_ocean",
        name = "Frank Ocean",
        genre = "Neo-Soul",
        avatarUrl = null,
        accentHex = 0xFFF7941D
    ),
    HomeArtistItem(
        id = "fallback_artist_radiohead",
        name = "Radiohead",
        genre = "Alt-Rock",
        avatarUrl = null,
        accentHex = 0xFF00695C
    ),
    HomeArtistItem(
        id = "fallback_artist_soda_stereo",
        name = "Soda Stereo",
        genre = "Rock en Español",
        avatarUrl = null,
        accentHex = 0xFF5E35B1
    ),
    HomeArtistItem(
        id = "fallback_artist_rosalia",
        name = "Rosalía",
        genre = "Pop Experimental",
        avatarUrl = null,
        accentHex = 0xFFD81B60
    )
)

/**
 * Modos de repetición de reproducción para el reproductor a pantalla completa.
 */
enum class ZuneRepeatMode {
    OFF,
    ALL,
    ONE
}

/**
 * Estado de reproducción en vivo para el mini-reproductor flotante, NowPlayingScreen y el ecualizador.
 */
@Immutable
data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: ZuneRepeatMode = ZuneRepeatMode.OFF,
    val playbackError: String? = null,
    val isRemotePlayback: Boolean = false,
    val activeOutputLabel: String? = null
) {
    val progress: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

/**
 * Estado reactivo de letras sincronizadas para la pista actualmente cargada en el reproductor.
 */
@Immutable
data class LyricsUiState(
    val trackId: String? = null,
    val lines: List<LyricLine> = emptyList(),
    val isSynced: Boolean = false,
    val isInstrumental: Boolean = false,
    val isLoading: Boolean = false
)

/**
 * Estado reactivo de la pantalla de detalle de un estado de ánimo ("Momentos" -> playlists curadas).
 */
@Immutable
data class MoodDetailUiState(
    val mood: MoodMoment? = null,
    val title: String = "",
    val isLoading: Boolean = false,
    val sections: List<MoodPlaylistSection> = emptyList(),
    val errorMessage: String? = null
) {
    val totalPlaylists: Int get() = sections.sumOf { it.playlists.size }
}

/**
 * Estado reactivo de la pantalla de detalle de una playlist curada de YouTube Music.
 */
@Immutable
data class MoodPlaylistDetailUiState(
    val playlist: MoodPlaylistItem? = null,
    val title: String = "",
    val subtitle: String = "",
    val artworkUri: String? = null,
    val isLoading: Boolean = false,
    val tracks: List<Track> = emptyList(),
    val errorMessage: String? = null
) {
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
}

const val LOCAL_PLAYLIST_BROWSE_PREFIX = "local_playlist_"
const val LOCAL_ALBUM_BROWSE_PREFIX = "local_album_"

/**
 * Busca si la playlist actualmente abierta en [MoodPlaylistDetailUiState] ya existe en la biblioteca
 * local persistida en Room (`savedPlaylists`), independientemente de la cuenta activa.
 */
fun findSavedPlaylistInLibrary(
    state: MoodPlaylistDetailUiState,
    savedPlaylists: List<HybridPlaylist>
): HybridPlaylist? {
    val browseId = state.playlist?.browseId?.trim().orEmpty()
    if (browseId.startsWith(LOCAL_PLAYLIST_BROWSE_PREFIX)) {
        val localId = browseId.removePrefix(LOCAL_PLAYLIST_BROWSE_PREFIX).toLongOrNull()
        if (localId != null) {
            savedPlaylists.firstOrNull { it.id == localId }?.let { return it }
        }
    }
    if (browseId.isNotEmpty() && !browseId.startsWith(LOCAL_PLAYLIST_BROWSE_PREFIX)) {
        savedPlaylists.firstOrNull {
            !it.sourceBrowseId.isNullOrBlank() && it.sourceBrowseId == browseId
        }?.let { return it }
    }
    val normalizedTitle = state.title.trim()
    if (normalizedTitle.isNotEmpty()) {
        savedPlaylists.firstOrNull {
            it.accountKey == com.example.data.local.database.ZuneDatabase.SHARED_ACCOUNT_KEY &&
                it.name.equals(normalizedTitle, ignoreCase = true)
        }?.let { return it }
    }
    return null
}

/**
 * Álbum o sencillo destacado dentro de la pantalla de detalle de un artista.
 */
@Immutable
data class ArtistAlbumItem(
    val browseId: String,
    val title: String,
    val year: String = "",
    val subtitle: String = "",
    val artworkUri: String? = null
)

/**
 * Estado reactivo de la pantalla editorial de detalle de un artista.
 */
@Immutable
data class ArtistDetailUiState(
    val artist: SearchArtistResult? = null,
    val name: String = "",
    val subtitle: String = "",
    val avatarUrl: String? = null,
    val heroBannerUrl: String? = null,
    val isLoading: Boolean = false,
    val topTracks: List<Track> = emptyList(),
    val albums: List<ArtistAlbumItem> = emptyList(),
    val relatedArtists: List<SearchArtistResult> = emptyList(),
    val playlists: List<MoodPlaylistItem> = emptyList(),
    val errorMessage: String? = null
)

/**
 * Estado unificado de la pantalla principal Zune (`HomeScreen` — Pestañas Music, Momentos, Colección y Local).
 */
@Immutable
data class HomeUiState(
    val selectedTab: HomeTab = HomeTab.MUSIC,
    val heroSlides: List<HeroSlide> = listOf(HeroSlide.CoverWall()),
    val recentlyPlayed: List<Track> = emptyList(),
    val listeningHistory: List<Track> = emptyList(),
    val favoriteTracks: List<Track> = emptyList(),
    val mostPlayedTracks: List<Track> = emptyList(),
    val isLoadingMostPlayed: Boolean = true,
    val localTracks: List<Track> = emptyList(),
    val downloadedEntries: List<OfflineLibraryEntry> = emptyList(),
    val localFilter: LocalLibraryFilter = LocalLibraryFilter.ALL,
    val artists: List<HomeArtistItem> = DEFAULT_FALLBACK_HOME_ARTISTS,
    val followedArtists: List<FollowedArtistEntity> = emptyList(),
    val moodMoments: List<MoodMoment> = emptyList(),
    val isLoadingMoodCategories: Boolean = false,
    val moodCategoriesError: String? = null,
    val loadingMoodId: String? = null,
    val activeMoodTitle: String? = null,
    val activeMoodTracks: List<Track> = emptyList(),
    val playlists: List<HybridPlaylist> = emptyList(),
    val downloadingTrackIds: Set<String> = emptySet(),
    val isLoadingFeed: Boolean = true,
    val hasAudioPermission: Boolean = false,
    val searchQuery: String = "",
    val searchFilter: SearchSourceFilter = SearchSourceFilter.SONGS,
    val isSearching: Boolean = false,
    val searchResults: List<Track> = emptyList(),
    val searchRemotePlaylists: List<MoodPlaylistItem> = emptyList(),
    val searchLocalPlaylists: List<HybridPlaylist> = emptyList(),
    val searchArtists: List<SearchArtistResult> = emptyList(),
    val searchLocalResults: List<Track> = emptyList(),
    val statusMessage: String? = null,
    val playback: PlaybackUiState = PlaybackUiState(),
    val allOfflineEntries: List<OfflineLibraryEntry> = computeAllOfflineEntries(
        localTracks = localTracks,
        downloadedEntries = downloadedEntries
    ),
    val filteredOfflineEntries: List<OfflineLibraryEntry> = computeFilteredOfflineEntries(
        allOfflineEntries = allOfflineEntries,
        downloadedEntries = downloadedEntries,
        localFilter = localFilter
    )
) {
    fun withRecomputedOfflineEntries(): HomeUiState {
        val merged = computeAllOfflineEntries(
            localTracks = localTracks,
            downloadedEntries = downloadedEntries
        )
        return copy(
            allOfflineEntries = merged,
            filteredOfflineEntries = computeFilteredOfflineEntries(
                allOfflineEntries = merged,
                downloadedEntries = downloadedEntries,
                localFilter = localFilter
            )
        )
    }

    fun withLocalFilter(filter: LocalLibraryFilter): HomeUiState {
        if (filter == localFilter) return this
        return copy(
            localFilter = filter,
            filteredOfflineEntries = computeFilteredOfflineEntries(
                allOfflineEntries = allOfflineEntries,
                downloadedEntries = downloadedEntries,
                localFilter = filter
            )
        )
    }
}

private fun computeAllOfflineEntries(
    localTracks: List<Track>,
    downloadedEntries: List<OfflineLibraryEntry>
): List<OfflineLibraryEntry> {
    if (localTracks.isEmpty()) return downloadedEntries
    if (downloadedEntries.isEmpty()) {
        return localTracks.map {
            OfflineLibraryEntry(track = it, origin = OfflineTrackOrigin.MEDIA_STORE)
        }
    }
    val downloadedIds = HashSet<String>(downloadedEntries.size)
    downloadedEntries.forEach { downloadedIds.add(it.track.id) }
    val result = ArrayList<OfflineLibraryEntry>(downloadedEntries.size + localTracks.size)
    result.addAll(downloadedEntries)
    localTracks.forEach { track ->
        if (track.id !in downloadedIds) {
            result.add(OfflineLibraryEntry(track = track, origin = OfflineTrackOrigin.MEDIA_STORE))
        }
    }
    return result
}

private fun computeFilteredOfflineEntries(
    allOfflineEntries: List<OfflineLibraryEntry>,
    downloadedEntries: List<OfflineLibraryEntry>,
    localFilter: LocalLibraryFilter
): List<OfflineLibraryEntry> = when (localFilter) {
    LocalLibraryFilter.ALL -> allOfflineEntries
    LocalLibraryFilter.DEVICE -> allOfflineEntries.filter { it.origin == OfflineTrackOrigin.MEDIA_STORE }
    LocalLibraryFilter.DOWNLOADS -> downloadedEntries
}

/**
 * ViewModel principal de Zune Music respaldado por [HybridMusicRepository] y Media3 [ExoPlayer].
 */
@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class ZuneViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesDataStore: ZunePreferencesDataStore,
    private val repository: HybridMusicRepository,
    private val fftAudioProcessor: ZuneFftAudioProcessor,
    private val audioOutputMonitor: AudioOutputMonitor,
    private val castManager: ZuneCastManager,
    private val playerController: ZunePlayerController,
    private val playbackCache: ZunePlaybackCache,
    private val lyricsRepository: ZuneLyricsRepository
) : ViewModel() {

    private val _isAppReady = MutableStateFlow(false)
    val isAppReady: StateFlow<Boolean> = _isAppReady.asStateFlow()

    private val _resolvedUserPreferences = MutableStateFlow<ZuneUserPreferences?>(null)
    val resolvedUserPreferences: StateFlow<ZuneUserPreferences?> = _resolvedUserPreferences.asStateFlow()

    val userPreferences: StateFlow<ZuneUserPreferences> = preferencesDataStore.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = ZuneUserPreferences()
        )

    val spectrumState: StateFlow<AudioSpectrumSnapshot> = fftAudioProcessor.spectrumFlow

    val playbackPositionMs: StateFlow<Long> = playerController.playbackPositionMs

    val audioOutputState: StateFlow<AudioOutputState> = audioOutputMonitor.observeOutputState()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = AudioOutputState()
        )

    val followedArtists: StateFlow<List<FollowedArtistEntity>> = repository.observeFollowedArtists()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _uiState = MutableStateFlow(
        HomeUiState(hasAudioPermission = checkAudioPermission())
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _lyricsState = MutableStateFlow(LyricsUiState())
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    private val _moodDetailState = MutableStateFlow(MoodDetailUiState())
    val moodDetailState: StateFlow<MoodDetailUiState> = _moodDetailState.asStateFlow()

    private val _moodPlaylistDetailState = MutableStateFlow(MoodPlaylistDetailUiState())
    val moodPlaylistDetailState: StateFlow<MoodPlaylistDetailUiState> = _moodPlaylistDetailState.asStateFlow()

    private val _artistDetailState = MutableStateFlow(ArtistDetailUiState())
    val artistDetailState: StateFlow<ArtistDetailUiState> = _artistDetailState.asStateFlow()

    private val searchQueryFlow = MutableStateFlow("")
    private val roomRecentHistoryFlow = MutableStateFlow<List<Track>>(emptyList())
    private val onlineRecentFallbackPool = MutableStateFlow<List<Track>>(emptyList())
    private val offlineShuffledFallbackPool = MutableStateFlow<List<Track>>(emptyList())
    private val audioPermissionGrantedFlow = MutableStateFlow(checkAudioPermission())
    private val offlineTracksByArtistKey = MutableStateFlow<Map<String, List<Track>>>(emptyMap())
    private var lastLoadedSignature: String? = null
    private var lastSyncedAccountKey: String? = null
    private var lastRecordedPlaybackTrackId: String? = null
    private var moodCategoriesJob: Job? = null
    private var moodDetailJob: Job? = null
    private var moodPlaylistJob: Job? = null
    private var artistDetailJob: Job? = null
    private val artistDetailBackStack = ArrayDeque<ArtistDetailUiState>()

    private fun isLocalOnlyMode(prefs: ZuneUserPreferences = _resolvedUserPreferences.value ?: userPreferences.value): Boolean {
        return prefs.isOfflineMode
    }

    init {
        playerController.connect()
        bootstrapInitialAppState()
    }

    /**
     * Sincroniza la carga inicial antes del primer fotograma visible:
     * 1. Espera la primera emisión real de [ZunePreferencesDataStore] (tema Claro/Pizarra/AMOLED,
     *    acento, pestaña inicial y configuraciones).
     * 2. Precarga en paralelo desde almacenamiento local (Room, caché en disco y MediaStore si hay
     *    permiso) las listas de "Escuchado recientemente", "Más escuchadas", artistas y carátulas
     *    del Hero wall — sin bloquearse jamás esperando red.
     * 3. Marca [isAppReady] en `true` y a continuación inicia los observadores reactivos y el
     *    refresco online en segundo plano.
     */
    private fun bootstrapInitialAppState() {
        viewModelScope.launch {
            var initialPrefs = ZuneUserPreferences()
            try {
                // 1. Lectura rápida en IO de preferencias (tema Claro/Pizarra/AMOLED, acento y pestaña inicial)
                // acotada a 250 ms para liberar SplashScreen muy por debajo del límite de 1000 ms de SurfaceSyncGroup.
                initialPrefs = withTimeoutOrNull(250L) {
                    withContext(Dispatchers.IO) {
                        preferencesDataStore.preferencesFlow.first()
                    }
                } ?: ZuneUserPreferences()
                _resolvedUserPreferences.value = initialPrefs
                _uiState.update { state ->
                    state.copy(selectedTab = resolveInitialHomeTab(initialPrefs))
                }
            } finally {
                if (_resolvedUserPreferences.value == null) {
                    _resolvedUserPreferences.value = initialPrefs
                }
                // Liberamos el primer fotograma de MainActivity inmediatamente tras resolver el tema
                _isAppReady.value = true
            }

            // Mantenemos `_resolvedUserPreferences` sincronizado de forma continua tras el primer fotograma
            launch {
                preferencesDataStore.preferencesFlow.collectLatest { updated ->
                    _resolvedUserPreferences.value = updated
                }
            }

            // 2. Precarga local paralela en segundo plano (Room + snapshot en disco + MediaStore, 0 bloqueo de UI)
            val hasPermission = checkAudioPermission()
            audioPermissionGrantedFlow.value = hasPermission
            val accountKey = resolveAccountKey(initialPrefs)

            withTimeoutOrNull(1_200L) {
                withContext(Dispatchers.Default) {
                    hydrateLocalCacheBeforeFirstFrame(
                        initialPrefs = initialPrefs,
                        accountKey = accountKey,
                        hasPermission = hasPermission
                    )
                }
            }

            // 3. Activamos observadores reactivos y refresco online en segundo plano
            observeRoomRecentlyPlayed()
            observeRoomFavoriteTracks()
            observeRecentlyPlayedPriority()
            observePlayerControllerState()
            observeActiveTrackLyrics()
            observePreferencesAndBuildFeed()
            observeRoomPlaylists()
            observeRoomFollowedArtists()
            observeDownloadedTracks()
            observeLocalMediaStoreRealtime()
            observeSearchQueries()
            loadMoodCategories(forceRefresh = false)
            if (checkAudioPermission() && _uiState.value.localTracks.isEmpty()) {
                refreshLocalLibrary()
            }
        }
    }

    private fun observeRoomFollowedArtists() {
        viewModelScope.launch {
            repository.observeFollowedArtists().collectLatest { followed ->
                _uiState.update { state ->
                    if (state.followedArtists == followed) state else state.copy(followedArtists = followed)
                }
            }
        }
    }

    private suspend fun hydrateLocalCacheBeforeFirstFrame(
        initialPrefs: ZuneUserPreferences,
        accountKey: String,
        hasPermission: Boolean
    ) = coroutineScope {
        val roomRecentDeferred = async(Dispatchers.IO) {
            repository.getRecentlyPlayedOnce(limit = 60)
        }
        val roomFavoritesDeferred = async(Dispatchers.IO) {
            repository.getFavoriteTracksOnce()
        }
        val downloadedDeferred = async(Dispatchers.IO) {
            repository.getDownloadedYouTubeTracksOnce()
        }
        val playlistsDeferred = async(Dispatchers.IO) {
            repository.getPlaylistsOnce(accountKey)
        }
        val followedArtistsDeferred = async(Dispatchers.IO) {
            repository.getFollowedArtistsOnce()
        }
        val snapshotDeferred = async(Dispatchers.IO) {
            repository.loadHomeFeedSnapshot()
        }
        val localTracksDeferred = async(Dispatchers.IO) {
            if (hasPermission) {
                withTimeoutOrNull(450L) {
                    runCatching { repository.scanDeviceTracks() }.getOrDefault(emptyList())
                }.orEmpty()
            } else {
                emptyList()
            }
        }

        val roomRecent = roomRecentDeferred.await().filterIndividualRecentTracks()
        val roomFavorites = roomFavoritesDeferred.await().filterIndividualRecentTracks()
        val downloadedEntries = downloadedDeferred.await()
        val playlists = playlistsDeferred.await()
        val followedArtists = followedArtistsDeferred.await()
        val snapshot = snapshotDeferred.await()
        val localTracks = localTracksDeferred.await()

        val allOfflineTracks = (localTracks + downloadedEntries.map { it.track }).distinctBy { it.id }
        roomRecentHistoryFlow.value = roomRecent
        updateOfflineFallbackPool(allOfflineTracks)

        val localOnly = isLocalOnlyMode(initialPrefs)
        val cachedOnlineRecs = if (!localOnly && snapshot != null) {
            (snapshot.onlineRecommendations + snapshot.recentlyPlayed.filter { it.isRemote })
                .filterIndividualRecentTracks()
                .distinctBy { it.id }
        } else {
            emptyList()
        }
        if (cachedOnlineRecs.isNotEmpty()) {
            onlineRecentFallbackPool.value = cachedOnlineRecs
        }

        val favIds = roomFavorites.map { it.id }.toSet()
        val hydratedRecent = if (localOnly) {
            repository.mergeRecentlyPlayedWithFallback(
                realHistory = roomRecent,
                fallbackPool = offlineShuffledFallbackPool.value.ifEmpty { allOfflineTracks },
                isOfflineMode = true,
                targetSize = 15
            )
        } else {
            val cachedRecentPool = (
                snapshot?.recentlyPlayed.orEmpty() +
                    cachedOnlineRecs +
                    offlineShuffledFallbackPool.value
                ).filterIndividualRecentTracks().distinctBy { it.id }
            repository.mergeRecentlyPlayedWithFallback(
                realHistory = roomRecent,
                fallbackPool = cachedRecentPool,
                isOfflineMode = false,
                targetSize = 15
            )
        }.filterIndividualRecentTracks().map { track ->
            if (track.id in favIds) track.copy(isFavorite = true) else track
        }

        val hydratedMostPlayed = if (localOnly) {
            (roomRecent + allOfflineTracks)
                .filterIndividualRecentTracks()
                .distinctBy { it.id }
                .take(18)
        } else {
            (
                snapshot?.mostPlayedTracks.orEmpty() +
                    cachedOnlineRecs +
                    roomRecent +
                    allOfflineTracks
                ).filterIndividualRecentTracks()
                .distinctBy { it.id }
                .take(24)
        }.map { track ->
            if (track.id in favIds) track.copy(isFavorite = true) else track
        }

        // Agrupación síncrona rápida de artistas para el primer fotograma (sin leer metadatos pesados en disco)
        val quickLocalArtistGroups = repository.groupLocalArtists(allOfflineTracks, roomRecent)
        offlineTracksByArtistKey.value = quickLocalArtistGroups.associate { group ->
            group.name.trim().lowercase() to group.tracks
        }
        val mappedOfflineArtists = mapLocalArtistGroups(quickLocalArtistGroups)
        val hydratedArtists = if (localOnly) {
            mappedOfflineArtists.ifEmpty { DEFAULT_FALLBACK_HOME_ARTISTS }
        } else {
            mergeArtistsWithoutMetadataProbe(
                offlineArtists = mappedOfflineArtists,
                onlineFavorites = buildFavoriteArtistItems(initialPrefs.favoriteArtists)
            )
        }

        val initialSlides = if (localOnly) {
            val localSeeds = repository.buildRandomLocalHeroSuggestions(
                recentLocal = hydratedRecent,
                allLocalTracks = allOfflineTracks,
                maxCount = 10
            )
            buildOfflineHeroSlides(
                recentLocal = hydratedRecent,
                allOfflineTracks = allOfflineTracks,
                localArtists = hydratedArtists,
                suggestionSeeds = localSeeds
            )
        } else {
            val suggestionSource = (cachedOnlineRecs + hydratedMostPlayed + hydratedRecent + allOfflineTracks)
                .filterIndividualRecentTracks()
                .distinctBy { it.id }
            val builtSlides = buildSlidesFromTracks(
                recent = hydratedRecent,
                local = localTracks,
                suggestionsSource = suggestionSource,
                artists = hydratedArtists,
                favoriteGenres = initialPrefs.favoriteGenres
            )
            val snapshotWallCovers = snapshot?.coverWallArtworkUris.orEmpty()
            if (snapshotWallCovers.isNotEmpty()) {
                builtSlides.map { slide ->
                    if (slide is HeroSlide.CoverWall) {
                        val mergedUris = (slide.artworkUris + snapshotWallCovers).distinct().take(24)
                        val mergedTiles = if (slide.tiles.isNotEmpty()) {
                            slide.tiles
                        } else {
                            mergedUris.mapIndexed { idx, uri ->
                                CoverWallTileItem(
                                    id = "cached_wall_$idx",
                                    title = "En rotación ${idx + 1}",
                                    artworkUri = uri,
                                    fallbackStyleIndex = idx
                                )
                            }
                        }
                        slide.copy(artworkUris = mergedUris, tiles = mergedTiles)
                    } else {
                        slide
                    }
                }
            } else {
                builtSlides
            }
        }

        val initialTab = resolveInitialHomeTab(initialPrefs)

        if (hydratedRecent.isNotEmpty() || allOfflineTracks.isNotEmpty()) {
            val previewList = hydratedRecent.ifEmpty { allOfflineTracks }
            playbackCache.seedRecentTracksIfEmpty(previewList)
            previewList.firstOrNull()?.let { lead ->
                playerController.seedInitialPreview(lead, previewList)
            }
        }

        _uiState.update { state ->
            state.copy(
                selectedTab = initialTab,
                heroSlides = initialSlides,
                recentlyPlayed = hydratedRecent,
                listeningHistory = roomRecent,
                favoriteTracks = roomFavorites,
                mostPlayedTracks = hydratedMostPlayed,
                isLoadingMostPlayed = hydratedMostPlayed.isEmpty(),
                localTracks = localTracks.map { if (it.id in favIds) it.copy(isFavorite = true) else it },
                downloadedEntries = downloadedEntries,
                artists = hydratedArtists,
                followedArtists = followedArtists,
                playlists = playlists,
                isLoadingFeed = hydratedRecent.isEmpty(),
                hasAudioPermission = hasPermission
            ).withRecomputedOfflineEntries()
        }

        // Precalienta en memoria desde la caché en disco de Coil las carátulas visibles del primer fotograma
        val wallUris = initialSlides.filterIsInstance<HeroSlide.CoverWall>()
            .firstOrNull()?.artworkUris.orEmpty()
        prewarmDiskCachedArtworks(
            coverWallUris = wallUris,
            trackUris = (hydratedRecent.take(8) + hydratedMostPlayed.take(6)).mapNotNull { it.artworkUri }
        )
    }

    private fun resolveInitialHomeTab(prefs: ZuneUserPreferences): HomeTab {
        val parsed = runCatching { HomeTab.valueOf(prefs.initialHomeTab) }.getOrDefault(HomeTab.MUSIC)
        return if (prefs.isOfflineMode && parsed == HomeTab.MOMENTOS) {
            HomeTab.MUSIC
        } else {
            parsed
        }
    }

    private fun mergeArtistsWithoutMetadataProbe(
        offlineArtists: List<HomeArtistItem>,
        onlineFavorites: List<HomeArtistItem>
    ): List<HomeArtistItem> {
        val mergedByKey = LinkedHashMap<String, HomeArtistItem>()
        offlineArtists.forEach { localArtist ->
            mergedByKey[localArtist.name.trim().lowercase()] = localArtist
        }
        onlineFavorites.forEach { onlineArtist ->
            val key = onlineArtist.name.trim().lowercase()
            val existing = mergedByKey[key]
            if (existing == null) {
                mergedByKey[key] = onlineArtist
            } else {
                mergedByKey[key] = existing.copy(
                    avatarUrl = existing.avatarUrl ?: onlineArtist.avatarUrl
                )
            }
        }
        return mergedByKey.values.toList().ifEmpty { DEFAULT_FALLBACK_HOME_ARTISTS }
    }

    private fun prewarmDiskCachedArtworks(
        coverWallUris: List<String>,
        trackUris: List<String>
    ) {
        runCatching {
            val imageLoader = SingletonImageLoader.get(context)
            coverWallUris.filter { it.isNotBlank() }.distinct().take(12).forEach { uri ->
                val request = ImageRequest.Builder(context)
                    .data(uri)
                    .size(256)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.READ_ONLY)
                    .networkCachePolicy(CachePolicy.DISABLED)
                    .build()
                imageLoader.enqueue(request)
            }
            trackUris.filter { it.isNotBlank() }.distinct().take(12).forEach { uri ->
                val request = ImageRequest.Builder(context)
                    .data(uri)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.READ_ONLY)
                    .networkCachePolicy(CachePolicy.DISABLED)
                    .build()
                imageLoader.enqueue(request)
            }
        }
    }

    private fun persistHomeFeedSnapshotAsync(
        recentTracks: List<Track>,
        mostPlayedTracks: List<Track>,
        coverWallUris: List<String>
    ) {
        val prefs = _resolvedUserPreferences.value ?: userPreferences.value
        val onlineRecs = onlineRecentFallbackPool.value
        if (recentTracks.isEmpty() && mostPlayedTracks.isEmpty() && onlineRecs.isEmpty() && coverWallUris.isEmpty()) {
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveHomeFeedSnapshot(
                HomeFeedCacheSnapshot(
                    accountKey = resolveAccountKey(prefs),
                    isOfflineMode = prefs.isOfflineMode,
                    recentlyPlayed = recentTracks,
                    mostPlayedTracks = mostPlayedTracks,
                    onlineRecommendations = onlineRecs,
                    coverWallArtworkUris = coverWallUris
                )
            )
        }
    }

    private var manualLyricsJob: Job? = null

    /**
     * Resuelve silenciosamente las letras sincronizadas o estáticas cada vez que cambia la pista activa
     * o el ajuste de letras sincronizadas / modo sin conexión.
     * LRCLIB es un servicio público que funciona incluso sin sesión iniciada en YouTube Music,
     * por lo que solo el modo explícito sin conexión (`isOfflineMode`) deshabilita la consulta de red.
     */
    private fun observeActiveTrackLyrics() {
        viewModelScope.launch {
            combine(
                playerController.playbackState
                    .map { it.currentTrack }
                    .distinctUntilChangedBy { it?.id },
                preferencesDataStore.preferencesFlow
                    .map { it.syncedLyricsEnabled to it.isOfflineMode }
                    .distinctUntilChanged()
            ) { track, config ->
                track to config
            }.collectLatest { (track, config) ->
                val (syncedEnabled, offlineMode) = config
                if (track == null || !syncedEnabled) {
                    _lyricsState.value = LyricsUiState(trackId = track?.id)
                    return@collectLatest
                }

                _lyricsState.value = LyricsUiState(
                    trackId = track.id,
                    isLoading = true
                )

                val resolved = runCatching {
                    lyricsRepository.resolveLyricsForTrack(
                        track = track,
                        allowNetwork = !offlineMode
                    )
                }.getOrNull()

                _lyricsState.value = LyricsUiState(
                    trackId = track.id,
                    lines = resolved?.lines.orEmpty(),
                    isSynced = resolved?.isSynced ?: false,
                    isInstrumental = resolved?.isInstrumental ?: false,
                    isLoading = false
                )
            }
        }
    }

    /**
     * Fuerza o reintenta la obtención de letras (sincronizadas o texto plano de respaldo) para la
     * pista en reproducción actual al abrir el panel de letras o pulsar «Reintentar».
     */
    fun refreshActiveTrackLyrics(forceRefresh: Boolean = true) {
        val track = playerController.playbackState.value.currentTrack ?: return
        val prefs = userPreferences.value
        if (!prefs.syncedLyricsEnabled) return

        val current = _lyricsState.value
        if (!forceRefresh && current.trackId == track.id && (current.lines.isNotEmpty() || current.isInstrumental || current.isLoading)) {
            return
        }

        manualLyricsJob?.cancel()
        manualLyricsJob = viewModelScope.launch {
            _lyricsState.value = LyricsUiState(
                trackId = track.id,
                isLoading = true
            )

            val resolved = runCatching {
                lyricsRepository.resolveLyricsForTrack(
                    track = track,
                    allowNetwork = !prefs.isOfflineMode,
                    forceRefresh = forceRefresh
                )
            }.getOrNull()

            if (playerController.playbackState.value.currentTrack?.id == track.id) {
                _lyricsState.value = LyricsUiState(
                    trackId = track.id,
                    lines = resolved?.lines.orEmpty(),
                    isSynced = resolved?.isSynced ?: false,
                    isInstrumental = resolved?.isInstrumental ?: false,
                    isLoading = false
                )
            }
        }
    }

    /**
     * Prioridad 1 — Observa en tiempo real el historial real de canciones escuchadas en Room
     * (`historyDao.observeRecentlyPlayed()`).
     */
    private fun observeRoomRecentlyPlayed() {
        viewModelScope.launch {
            repository.observeRecentlyPlayed(limit = 60).collectLatest { historyTracks ->
                val cleanHistory = historyTracks.filterIndividualRecentTracks()
                roomRecentHistoryFlow.value = cleanHistory
                _uiState.update { state ->
                    state.copy(listeningHistory = cleanHistory)
                }
                val allOffline = _uiState.value.allOfflineEntries.map { it.track }
                if (allOffline.isNotEmpty()) {
                    val refreshedArtists = resolveArtistsForCurrentMode(
                        allOfflineTracks = allOffline,
                        prefs = userPreferences.value,
                        recentHistory = cleanHistory
                    )
                    _uiState.update { state -> state.copy(artists = refreshedArtists) }
                }
            }
        }
    }

    /**
     * Observa en tiempo real las canciones marcadas como "Tus me gusta" (favoritas) en Room.
     */
    private fun observeRoomFavoriteTracks() {
        viewModelScope.launch {
            repository.observeFavoriteTracks().collectLatest { favorites ->
                val cleanFavorites = favorites.filterIndividualRecentTracks()
                val favIds = cleanFavorites.map { it.id }.toSet()

                val activePlaybackTrack = playerController.playbackState.value.currentTrack
                if (activePlaybackTrack != null) {
                    val shouldBeFav = activePlaybackTrack.id in favIds
                    if (activePlaybackTrack.isFavorite != shouldBeFav) {
                        playerController.updateTrackFavoriteState(activePlaybackTrack.id, shouldBeFav)
                    }
                }

                _artistDetailState.update { detail ->
                    detail.copy(
                        topTracks = detail.topTracks.map {
                            it.copy(isFavorite = it.id in favIds)
                        }
                    )
                }
                _moodPlaylistDetailState.update { detail ->
                    detail.copy(
                        tracks = detail.tracks.map {
                            it.copy(isFavorite = it.id in favIds)
                        }
                    )
                }
                _uiState.update { state ->
                    state.copy(
                        favoriteTracks = cleanFavorites,
                        recentlyPlayed = state.recentlyPlayed.map {
                            it.copy(isFavorite = it.id in favIds)
                        },
                        mostPlayedTracks = state.mostPlayedTracks.map {
                            it.copy(isFavorite = it.id in favIds)
                        },
                        localTracks = state.localTracks.map {
                            it.copy(isFavorite = it.id in favIds)
                        },
                        downloadedEntries = state.downloadedEntries.map { entry ->
                            entry.copy(track = entry.track.copy(isFavorite = entry.track.id in favIds))
                        },
                        activeMoodTracks = state.activeMoodTracks.map {
                            it.copy(isFavorite = it.id in favIds)
                        },
                        searchResults = state.searchResults.map {
                            it.copy(isFavorite = it.id in favIds)
                        },
                        searchLocalResults = state.searchLocalResults.map {
                            it.copy(isFavorite = it.id in favIds)
                        },
                        playlists = state.playlists.map { playlist ->
                            playlist.copy(
                                tracks = playlist.tracks.map {
                                    it.copy(isFavorite = it.id in favIds)
                                }
                            )
                        }
                    ).withRecomputedOfflineEntries()
                }
            }
        }
    }

    /**
     * Combina en tiempo real:
     * - Prioridad 1: Historial real del usuario en Room (`roomRecentHistoryFlow`).
     * - Prioridad 2: Recomendaciones online de YouTube Music (artistas/géneros favoritos o éxitos)
     *   en modo online, o biblioteca local + descargas mezcladas con `shuffled()` en modo offline/local.
     */
    private fun observeRecentlyPlayedPriority() {
        viewModelScope.launch {
            combine(
                roomRecentHistoryFlow,
                onlineRecentFallbackPool,
                offlineShuffledFallbackPool,
                preferencesDataStore.preferencesFlow
                    .map { isLocalOnlyMode(it) }
                    .distinctUntilChanged()
            ) { realHistory, onlineFallback, offlineFallback, localOnly ->
                val fallbackPool = if (localOnly) {
                    offlineFallback
                } else {
                    (onlineFallback + offlineFallback).distinctBy { it.id }
                }
                repository.mergeRecentlyPlayedWithFallback(
                    realHistory = realHistory.filterIndividualRecentTracks(),
                    fallbackPool = fallbackPool.filterIndividualRecentTracks(),
                    isOfflineMode = localOnly,
                    targetSize = 15
                ).filterIndividualRecentTracks()
            }.collectLatest { mergedRecent ->
                val isStillBootstrapping = mergedRecent.isEmpty() && _uiState.value.isLoadingFeed
                if (isStillBootstrapping) return@collectLatest
                if (mergedRecent.isNotEmpty()) {
                    playbackCache.seedRecentTracksIfEmpty(mergedRecent)
                    if (_uiState.value.playback.currentTrack == null) {
                        playerController.seedInitialPreview(mergedRecent.first(), mergedRecent)
                    }
                }
                _uiState.update { state ->
                    state.copy(recentlyPlayed = mergedRecent)
                }
            }
        }
    }

    private fun observePlayerControllerState() {
        viewModelScope.launch {
            playerController.playbackState.collectLatest { playback ->
                val activeTrack = playback.currentTrack
                val trackChangedWhilePlaying =
                    activeTrack != null && playback.isPlaying && activeTrack.id != lastRecordedPlaybackTrackId
                if (trackChangedWhilePlaying) {
                    lastRecordedPlaybackTrackId = activeTrack!!.id
                    launch {
                        repository.recordRecentlyPlayed(activeTrack)
                    }
                }
                _uiState.update { state ->
                    val updatedRecent = if (trackChangedWhilePlaying && activeTrack != null) {
                        repository.mergeRecentlyPlayedWithFallback(
                            realHistory = (listOf(activeTrack) + roomRecentHistoryFlow.value.filterNot { it.id == activeTrack.id })
                                .filterIndividualRecentTracks(),
                            fallbackPool = state.recentlyPlayed.filterIndividualRecentTracks(),
                            isOfflineMode = isLocalOnlyMode(),
                            targetSize = 15
                        ).filterIndividualRecentTracks()
                    } else {
                        state.recentlyPlayed
                    }
                    state.copy(
                        recentlyPlayed = updatedRecent,
                        playback = playback
                    )
                }
            }
        }
    }

    fun selectTab(tab: HomeTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        viewModelScope.launch {
            preferencesDataStore.setInitialHomeTab(tab.name)
        }
        if (tab == HomeTab.LOCAL && checkAudioPermission()) {
            refreshLocalLibrary()
        } else if (tab == HomeTab.MOMENTOS) {
            val current = _uiState.value
            if (current.moodMoments.isEmpty() && !current.isLoadingMoodCategories) {
                loadMoodCategories(forceRefresh = true)
            }
        }
    }

    fun selectLocalFilter(filter: LocalLibraryFilter) {
        _uiState.update { it.withLocalFilter(filter) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun onAudioPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(hasAudioPermission = granted) }
        audioPermissionGrantedFlow.value = granted
        if (granted) {
            refreshLocalLibrary()
        }
    }

    fun refreshLocalLibrary() {
        if (!checkAudioPermission()) return
        audioPermissionGrantedFlow.value = true
        viewModelScope.launch {
            val scanned = repository.scanDeviceTracks()
            applyScannedLocalTracks(scanned)
        }
    }

    private suspend fun applyScannedLocalTracks(scanned: List<Track>) {
        val downloaded = _uiState.value.downloadedEntries.map { it.track }
        val allOffline = (scanned + downloaded).distinctBy { it.id }
        updateOfflineFallbackPool(allOffline)

        val prefs = userPreferences.value
        if (isLocalOnlyMode(prefs)) {
            applyOfflineLocalFeed(
                deviceTracks = scanned,
                allOfflineTracks = allOffline
            )
            return
        }

        val resolvedArtists = resolveArtistsForCurrentMode(
            allOfflineTracks = allOffline,
            prefs = prefs,
            recentHistory = roomRecentHistoryFlow.value
        )

        _uiState.update { state ->
            val mergedRecent = repository.mergeRecentlyPlayedWithFallback(
                realHistory = roomRecentHistoryFlow.value,
                fallbackPool = (onlineRecentFallbackPool.value + offlineShuffledFallbackPool.value).distinctBy { it.id },
                isOfflineMode = false,
                targetSize = 15
            ).ifEmpty { state.recentlyPlayed }
            val mergedWall = buildCoverWallUris(
                recent = mergedRecent,
                local = scanned,
                artists = resolvedArtists
            )
            val mergedTiles = buildCoverWallTiles(
                recent = mergedRecent,
                local = scanned,
                suggestionsSource = state.heroSlides
                    .filterIsInstance<HeroSlide.Suggestion>()
                    .flatMap { it.tracks }
                    .distinctBy { it.id },
                artists = resolvedArtists
            )
            val updatedSlides = updateCoverWallInSlides(
                slides = state.heroSlides,
                artworkUris = mergedWall,
                tiles = mergedTiles
            )
            val updatedMoods = enrichMoodCovers(state.moodMoments, mergedWall)
            val updatedPlayback = if (state.playback.currentTrack == null && mergedRecent.isNotEmpty()) {
                state.playback.copy(
                    currentTrack = mergedRecent.first(),
                    queue = mergedRecent,
                    currentIndex = 0,
                    durationMs = mergedRecent.first().durationMs
                )
            } else {
                state.playback
            }

            state.copy(
                localTracks = scanned,
                recentlyPlayed = mergedRecent,
                artists = resolvedArtists,
                heroSlides = updatedSlides,
                moodMoments = updatedMoods,
                playback = updatedPlayback,
                hasAudioPermission = true
            ).withRecomputedOfflineEntries()
        }
    }

    /**
     * Observa cambios en tiempo real del MediaStore en cuanto el usuario concede permisos de audio
     * para actualizar automáticamente los artistas extraídos de canciones locales y la sección Home.
     */
    private fun observeLocalMediaStoreRealtime() {
        viewModelScope.launch {
            audioPermissionGrantedFlow.collectLatest { granted ->
                if (!granted) return@collectLatest
                repository.observeDeviceTracks().collectLatest { scanned ->
                    applyScannedLocalTracks(scanned)
                }
            }
        }
    }

    /**
     * Reintenta cargar el feed personalizado y recomendaciones para "Escuchado recientemente".
     */
    fun retryLoadRecentlyPlayed() {
        viewModelScope.launch {
            val prefs = userPreferences.value
            val allOffline = _uiState.value.allOfflineEntries.map { it.track }
            val artists = resolveArtistsForCurrentMode(
                allOfflineTracks = allOffline,
                prefs = prefs,
                recentHistory = roomRecentHistoryFlow.value
            )
            loadPersonalizedFeed(prefs, artists)
        }
    }

    /**
     * Reintenta cargar los éxitos regionales ("Más escuchadas") desde YouTube Music según la
     * configuración regional del dispositivo (`gl`), o desde descargas locales en modo sin conexión.
     */
    fun retryLoadMostPlayed() {
        viewModelScope.launch {
            val prefs = userPreferences.value
            if (isLocalOnlyMode(prefs)) {
                val offlineTop = _uiState.value.allOfflineEntries
                    .map { it.track }
                    .filterIndividualRecentTracks()
                    .take(18)
                _uiState.update {
                    it.copy(mostPlayedTracks = offlineTop, isLoadingMostPlayed = false)
                }
                return@launch
            }
            _uiState.update { it.copy(isLoadingMostPlayed = true) }
            val regional = repository.fetchRegionalTopTracks(limit = 24)
                .getOrDefault(emptyList())
                .filterIndividualRecentTracks()
            val fallback = regional.ifEmpty {
                onlineRecentFallbackPool.value.filterIndividualRecentTracks().take(18)
            }.ifEmpty {
                _uiState.value.mostPlayedTracks
            }
            _uiState.update {
                it.copy(
                    mostPlayedTracks = fallback,
                    isLoadingMostPlayed = false
                )
            }
            if (fallback.isNotEmpty()) {
                val wallUris = _uiState.value.heroSlides
                    .filterIsInstance<HeroSlide.CoverWall>()
                    .firstOrNull()?.artworkUris.orEmpty()
                persistHomeFeedSnapshotAsync(
                    recentTracks = _uiState.value.recentlyPlayed,
                    mostPlayedTracks = fallback,
                    coverWallUris = wallUris
                )
            }
        }
    }

    private fun updateOfflineFallbackPool(allOfflineTracks: List<Track>) {
        if (allOfflineTracks.isEmpty()) {
            offlineShuffledFallbackPool.value = emptyList()
            return
        }
        val existing = offlineShuffledFallbackPool.value
        val existingIds = existing.map { it.id }.toSet()
        val incomingIds = allOfflineTracks.map { it.id }.toSet()
        if (existing.isEmpty() || existingIds != incomingIds) {
            offlineShuffledFallbackPool.value = allOfflineTracks.shuffled()
        }
    }

    /**
     * Consulta en YouTube Music (`FEmusic_moods_and_genres`) las categorías oficiales de
     * "Estados de ánimo y géneros" con sus parámetros de navegación (`browseId`, `params`).
     */
    fun loadMoodCategories(forceRefresh: Boolean = false) {
        val current = _uiState.value
        if (!forceRefresh && (current.isLoadingMoodCategories || current.moodMoments.any { it.browseId.isNotBlank() })) {
            return
        }
        if (userPreferences.value.isOfflineMode) {
            _uiState.update { state ->
                state.copy(
                    isLoadingMoodCategories = false,
                    moodCategoriesError = "El modo sin conexión está activado. Desactívalo para explorar estados de ánimo de YouTube Music."
                )
            }
            return
        }

        moodCategoriesJob?.cancel()
        moodCategoriesJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isLoadingMoodCategories = true,
                    moodCategoriesError = null
                )
            }
            repository.fetchYouTubeMoodCategories().fold(
                onSuccess = { categories ->
                    val availableCovers = (_uiState.value.recentlyPlayed + _uiState.value.localTracks)
                        .mapNotNull { it.artworkUri }
                        .distinct()
                    val enriched = enrichMoodCovers(categories, availableCovers)
                    _uiState.update { state ->
                        state.copy(
                            moodMoments = enriched,
                            isLoadingMoodCategories = false,
                            moodCategoriesError = null
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { state ->
                        state.copy(
                            isLoadingMoodCategories = false,
                            moodCategoriesError = error.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "No se pudieron cargar los estados de ánimo desde YouTube Music."
                        )
                    }
                }
            )
        }
    }

    /**
     * Abre la pantalla de detalle de un estado de ánimo seleccionado y consulta en YouTube Music
     * todas las playlists oficiales, mezclas curadas y selecciones asociadas a ese momento.
     */
    fun openMoodCategory(mood: MoodMoment) {
        if (userPreferences.value.isOfflineMode) {
            _moodDetailState.value = MoodDetailUiState(
                mood = mood,
                title = mood.title,
                isLoading = false,
                sections = emptyList(),
                errorMessage = "El modo sin conexión está activado. Desactívalo en Configuración para explorar playlists de ${mood.title}."
            )
            return
        }

        moodDetailJob?.cancel()
        _moodDetailState.value = MoodDetailUiState(
            mood = mood,
            title = mood.title,
            isLoading = true,
            sections = emptyList(),
            errorMessage = null
        )

        moodDetailJob = viewModelScope.launch {
            repository.fetchMoodCategoryPlaylists(mood).fold(
                onSuccess = { content ->
                    val topCovers = content.sections
                        .flatMap { it.playlists }
                        .mapNotNull { it.artworkUri }
                        .distinct()
                    if (topCovers.isNotEmpty()) {
                        _uiState.update { state ->
                            state.copy(
                                moodMoments = state.moodMoments.map { item ->
                                    if (item.id == mood.id) {
                                        item.copy(
                                            primaryArtworkUri = topCovers.getOrNull(0) ?: item.primaryArtworkUri,
                                            secondaryArtworkUri = topCovers.getOrNull(1) ?: item.secondaryArtworkUri
                                        )
                                    } else {
                                        item
                                    }
                                }
                            )
                        }
                    }
                    _moodDetailState.value = MoodDetailUiState(
                        mood = mood,
                        title = content.title.ifBlank { mood.title },
                        isLoading = false,
                        sections = content.sections,
                        errorMessage = if (content.sections.isEmpty()) {
                            "YouTube Music no devolvió playlists curadas para ${mood.title}."
                        } else {
                            null
                        }
                    )
                },
                onFailure = { error ->
                    _moodDetailState.value = MoodDetailUiState(
                        mood = mood,
                        title = mood.title,
                        isLoading = false,
                        sections = emptyList(),
                        errorMessage = error.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "No se pudieron cargar las playlists de ${mood.title}. Revisa tu conexión e inténtalo de nuevo."
                    )
                }
            )
        }
    }

    /**
     * Reintenta cargar las playlists curadas del estado de ánimo actualmente abierto.
     */
    fun retryMoodCategory() {
        val currentMood = _moodDetailState.value.mood ?: return
        openMoodCategory(currentMood)
    }

    /**
     * Abre el detalle de una playlist curada dentro de un estado de ánimo y consulta en YouTube Music
     * su cabecera enriquecida y listado completo de canciones reproducibles.
     */
    fun openMoodPlaylist(playlist: MoodPlaylistItem) {
        val localSavedCopy = _uiState.value.playlists.firstOrNull {
            !it.sourceBrowseId.isNullOrBlank() && it.sourceBrowseId == playlist.browseId
        }

        if (userPreferences.value.isOfflineMode) {
            if (localSavedCopy != null && localSavedCopy.tracks.isNotEmpty()) {
                _moodPlaylistDetailState.value = MoodPlaylistDetailUiState(
                    playlist = playlist.copy(
                        title = localSavedCopy.name,
                        subtitle = localSavedCopy.description.ifBlank { playlist.subtitle },
                        artworkUri = localSavedCopy.coverUris.firstOrNull() ?: playlist.artworkUri
                    ),
                    title = localSavedCopy.name,
                    subtitle = localSavedCopy.description.ifBlank { playlist.subtitle },
                    artworkUri = localSavedCopy.coverUris.firstOrNull() ?: playlist.artworkUri,
                    isLoading = false,
                    tracks = localSavedCopy.tracks,
                    errorMessage = null
                )
                return
            }
            _moodPlaylistDetailState.value = MoodPlaylistDetailUiState(
                playlist = playlist,
                title = playlist.title,
                subtitle = playlist.subtitle,
                artworkUri = playlist.artworkUri,
                isLoading = false,
                tracks = emptyList(),
                errorMessage = "El modo sin conexión está activado. Desactívalo para abrir esta playlist de YouTube Music."
            )
            return
        }

        moodPlaylistJob?.cancel()
        _moodPlaylistDetailState.value = MoodPlaylistDetailUiState(
            playlist = playlist,
            title = playlist.title,
            subtitle = playlist.subtitle,
            artworkUri = playlist.artworkUri,
            isLoading = true,
            tracks = emptyList(),
            errorMessage = null
        )

        moodPlaylistJob = viewModelScope.launch {
            repository.fetchCuratedPlaylistDetail(playlist, maxTracks = 60).fold(
                onSuccess = { detail ->
                    _moodPlaylistDetailState.value = MoodPlaylistDetailUiState(
                        playlist = playlist.copy(
                            title = detail.title,
                            subtitle = detail.subtitle,
                            artworkUri = detail.artworkUri ?: playlist.artworkUri
                        ),
                        title = detail.title,
                        subtitle = detail.subtitle,
                        artworkUri = detail.artworkUri ?: playlist.artworkUri,
                        isLoading = false,
                        tracks = detail.tracks,
                        errorMessage = if (detail.tracks.isEmpty()) {
                            "Esta playlist no contiene canciones disponibles en este momento."
                        } else {
                            null
                        }
                    )
                },
                onFailure = { error ->
                    val fallbackSaved = localSavedCopy
                        ?: repository.getSavedPlaylistBySourceBrowseId(playlist.browseId)
                    if (fallbackSaved != null && fallbackSaved.tracks.isNotEmpty()) {
                        _moodPlaylistDetailState.value = MoodPlaylistDetailUiState(
                            playlist = playlist.copy(
                                title = fallbackSaved.name,
                                subtitle = fallbackSaved.description.ifBlank { playlist.subtitle },
                                artworkUri = fallbackSaved.coverUris.firstOrNull() ?: playlist.artworkUri
                            ),
                            title = fallbackSaved.name,
                            subtitle = fallbackSaved.description.ifBlank { playlist.subtitle },
                            artworkUri = fallbackSaved.coverUris.firstOrNull() ?: playlist.artworkUri,
                            isLoading = false,
                            tracks = fallbackSaved.tracks,
                            errorMessage = null
                        )
                    } else {
                        _moodPlaylistDetailState.value = MoodPlaylistDetailUiState(
                            playlist = playlist,
                            title = playlist.title,
                            subtitle = playlist.subtitle,
                            artworkUri = playlist.artworkUri,
                            isLoading = false,
                            tracks = emptyList(),
                            errorMessage = error.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "No se pudieron cargar las canciones de esta playlist. Revisa tu conexión e inténtalo de nuevo."
                        )
                    }
                }
            )
        }
    }

    /**
     * Reintenta cargar las pistas de la playlist curada actualmente abierta.
     */
    fun retryMoodPlaylist() {
        val currentPlaylist = _moodPlaylistDetailState.value.playlist ?: return
        openMoodPlaylist(currentPlaylist)
    }

    /**
     * Guarda o quita de la biblioteca local (Room, independiente de cuenta) la playlist
     * actualmente abierta en `MoodPlaylistDetailScreen`, actualizando al instante "Colección".
     */
    fun toggleSaveCurrentMoodPlaylist() {
        val detailState = _moodPlaylistDetailState.value
        val playlistItem = detailState.playlist
        val title = detailState.title.trim().ifBlank { playlistItem?.title?.trim().orEmpty() }
        if (title.isEmpty()) return

        val currentBrowseId = playlistItem?.browseId?.trim().orEmpty()
        val existingMatch = findSavedPlaylistInLibrary(detailState, _uiState.value.playlists)

        viewModelScope.launch {
            if (existingMatch != null) {
                val sourceIdToDelete = existingMatch.sourceBrowseId
                    ?: currentBrowseId.takeIf {
                        it.isNotEmpty() && !it.startsWith(LOCAL_PLAYLIST_BROWSE_PREFIX)
                    }
                repository.removeSavedPlaylistFromLibrary(
                    playlistId = existingMatch.id,
                    sourceBrowseId = sourceIdToDelete
                )
                _uiState.update {
                    it.copy(statusMessage = "Playlist \"$title\" quitada de tu biblioteca")
                }
            } else {
                val sourceBrowseId = currentBrowseId
                    .takeIf { it.isNotEmpty() && !it.startsWith(LOCAL_PLAYLIST_BROWSE_PREFIX) }
                    .orEmpty()
                val description = detailState.subtitle.trim().ifBlank {
                    playlistItem?.sectionTitle?.trim().orEmpty().ifBlank { "YouTube Music" }
                }
                val savedId = repository.savePlaylistToLibrary(
                    sourceBrowseId = sourceBrowseId,
                    title = title,
                    description = description,
                    coverArtworkUri = detailState.artworkUri ?: playlistItem?.artworkUri,
                    tracks = detailState.tracks
                )
                if (currentBrowseId.startsWith(LOCAL_PLAYLIST_BROWSE_PREFIX)) {
                    _moodPlaylistDetailState.update { current ->
                        current.copy(
                            playlist = current.playlist?.copy(
                                browseId = "$LOCAL_PLAYLIST_BROWSE_PREFIX$savedId"
                            )
                        )
                    }
                }
                _uiState.update {
                    it.copy(statusMessage = "Playlist \"$title\" guardada en tu biblioteca")
                }
            }
        }
    }

    /**
     * Abre una playlist local/guardada del usuario dentro de la vista de detalle de playlist
     * de forma instantánea (sin consultas de red).
     */
    fun openHybridPlaylistDetail(playlist: HybridPlaylist) {
        moodPlaylistJob?.cancel()
        val subtitle = playlist.description.trim().ifBlank {
            "${playlist.trackCount} canciones · Tu biblioteca"
        }
        val coverUri = playlist.coverUris.firstOrNull()
        val effectiveBrowseId = playlist.sourceBrowseId?.takeIf { it.isNotBlank() }
            ?: "$LOCAL_PLAYLIST_BROWSE_PREFIX${playlist.id}"
        _moodPlaylistDetailState.value = MoodPlaylistDetailUiState(
            playlist = MoodPlaylistItem(
                browseId = effectiveBrowseId,
                title = playlist.name,
                subtitle = subtitle,
                artworkUri = coverUri,
                sectionTitle = "Tus playlists"
            ),
            title = playlist.name,
            subtitle = subtitle,
            artworkUri = coverUri,
            isLoading = false,
            tracks = playlist.tracks,
            errorMessage = if (playlist.tracks.isEmpty()) {
                "Esta playlist todavía no contiene canciones."
            } else {
                null
            }
        )
    }

    /**
     * Abre la pantalla editorial de detalle de un artista seleccionado desde la pantalla principal
     * (`Artistas >`) o desde `Colección`, resolviendo automáticamente su perfil oficial en YouTube Music
     * y combinándolo con sus coincidencias locales.
     */
    fun openHomeArtistDetail(artist: HomeArtistItem) {
        val searchArtist = SearchArtistResult(
            browseId = artist.id,
            name = artist.name,
            subtitle = artist.genre.ifBlank { "Artista" },
            avatarUrl = artist.avatarUrl
        )
        openSearchArtistDetail(artist = searchArtist, pushCurrentToHistory = false)
    }

    /**
     * Abre la pantalla editorial de detalle de un artista seguido desde `Colección`.
     */
    fun openFollowedArtistDetail(artist: FollowedArtistEntity) {
        val effectiveBrowseId = artist.browseId?.takeIf { it.isNotBlank() } ?: artist.artistId
        openSearchArtistDetail(
            artist = SearchArtistResult(
                browseId = effectiveBrowseId,
                name = artist.name,
                subtitle = "Artista",
                avatarUrl = artist.thumbnailUrl
            ),
            pushCurrentToHistory = false
        )
    }

    /**
     * Alterna el seguimiento persistente en Room (`accountKey = "shared"`) de un artista,
     * reflejando el cambio de inmediato en `ArtistDetailScreen` y en la sección `Colección`.
     */
    fun toggleFollowArtist(
        artistId: String,
        name: String,
        thumbnailUrl: String?,
        browseId: String?
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val cleanBrowseId = browseId?.trim()?.takeIf { it.isNotBlank() }
        val resolvedId = artistId.trim().ifBlank {
            cleanBrowseId ?: "artist_${cleanName.lowercase(Locale.ROOT)}"
        }
        viewModelScope.launch {
            repository.toggleFollowArtist(
                artistId = resolvedId,
                name = cleanName,
                thumbnailUrl = thumbnailUrl,
                browseId = cleanBrowseId
            )
        }
    }

    /**
     * Abre la pantalla editorial de detalle de un perfil de artista (desde Búsqueda, Home o
     * "Artistas relacionados"), cargando su cabecera, canciones populares (InnerTube + locales),
     * álbumes, artistas relacionados y playlists.
     */
    fun openSearchArtistDetail(
        artist: SearchArtistResult,
        pushCurrentToHistory: Boolean = false
    ) {
        artistDetailJob?.cancel()
        if (pushCurrentToHistory) {
            val current = _artistDetailState.value
            if (current.name.isNotBlank()) {
                if (artistDetailBackStack.size >= 12) {
                    artistDetailBackStack.removeFirst()
                }
                artistDetailBackStack.addLast(current)
            }
        } else {
            artistDetailBackStack.clear()
        }

        val favoriteIds = _uiState.value.favoriteTracks.map { it.id }.toSet()
        val localMatches = findLocalTracksForArtist(artist.name).map { track ->
            if (track.id in favoriteIds) track.copy(isFavorite = true) else track
        }

        _artistDetailState.value = ArtistDetailUiState(
            artist = artist,
            name = artist.name,
            subtitle = artist.subtitle.ifBlank { "Artista" },
            avatarUrl = artist.avatarUrl ?: localMatches.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
            heroBannerUrl = artist.avatarUrl ?: localMatches.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
            isLoading = !isLocalOnlyMode(),
            topTracks = localMatches,
            albums = buildLocalAlbumsForArtist(artist.name, localMatches),
            relatedArtists = emptyList(),
            playlists = emptyList(),
            errorMessage = null
        )

        if (isLocalOnlyMode()) {
            val localAlbums = buildLocalAlbumsForArtist(artist.name, localMatches)
            val localRelated = _uiState.value.artists
                .filter { !it.name.equals(artist.name, ignoreCase = true) }
                .take(10)
                .map { item ->
                    SearchArtistResult(
                        browseId = item.id,
                        name = item.name,
                        subtitle = item.genre.ifBlank { "Artista local" },
                        avatarUrl = item.avatarUrl
                    )
                }
            val resolvedCover = artist.avatarUrl
                ?: localMatches.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
            _artistDetailState.value = ArtistDetailUiState(
                artist = artist,
                name = artist.name,
                subtitle = if (localMatches.isNotEmpty()) {
                    "${localMatches.size} ${if (localMatches.size == 1) "canción" else "canciones"} en tu dispositivo"
                } else {
                    artist.subtitle.ifBlank { "Artista" }
                },
                avatarUrl = resolvedCover,
                heroBannerUrl = resolvedCover,
                isLoading = false,
                topTracks = localMatches,
                albums = localAlbums,
                relatedArtists = localRelated,
                playlists = emptyList(),
                errorMessage = if (localMatches.isEmpty()) {
                    "Modo sin conexión activo. No hay canciones locales de ${artist.name}."
                } else {
                    null
                }
            )
            return
        }

        artistDetailJob = viewModelScope.launch {
            repository.fetchArtistDetail(
                browseId = artist.browseId,
                artistName = artist.name,
                fallbackSubtitle = artist.subtitle,
                fallbackAvatarUrl = artist.avatarUrl,
                maxTracks = 25
            ).fold(
                onSuccess = { detail ->
                    val currentFavIds = _uiState.value.favoriteTracks.map { it.id }.toSet()
                    val remoteTracks = detail.topTracks.map { track ->
                        if (track.id in currentFavIds) track.copy(isFavorite = true) else track
                    }
                    val seenTitleKeys = remoteTracks
                        .map { it.title.trim().lowercase(Locale.ROOT) }
                        .toHashSet()
                    val extraLocalMatches = findLocalTracksForArtist(detail.name)
                        .filter { it.title.trim().lowercase(Locale.ROOT) !in seenTitleKeys }
                        .map { track ->
                            if (track.id in currentFavIds) track.copy(isFavorite = true) else track
                        }
                    val combinedTracks = (remoteTracks + extraLocalMatches).distinctBy { it.id }

                    val mappedAlbums = detail.albums.map { remoteAlbum ->
                        ArtistAlbumItem(
                            browseId = remoteAlbum.browseId,
                            title = remoteAlbum.title,
                            year = remoteAlbum.year,
                            subtitle = remoteAlbum.subtitle,
                            artworkUri = remoteAlbum.artworkUri
                        )
                    }.ifEmpty {
                        buildLocalAlbumsForArtist(detail.name, extraLocalMatches)
                    }

                    val mappedRelatedArtists = detail.relatedArtists.map { remoteArtist ->
                        SearchArtistResult(
                            browseId = remoteArtist.browseId,
                            name = remoteArtist.name,
                            subtitle = remoteArtist.subtitle,
                            avatarUrl = remoteArtist.avatarUrl
                        )
                    }

                    val mappedPlaylists = detail.playlists.map { remote ->
                        MoodPlaylistItem(
                            browseId = remote.browseId,
                            title = remote.title,
                            subtitle = remote.subtitle,
                            artworkUri = remote.artworkUri,
                            sectionTitle = detail.name
                        )
                    }

                    val resolvedAvatar = detail.avatarUrl ?: artist.avatarUrl
                        ?: combinedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                    val resolvedBanner = detail.heroBannerUrl ?: resolvedAvatar

                    _artistDetailState.value = ArtistDetailUiState(
                        artist = artist.copy(
                            browseId = detail.browseId.ifBlank { artist.browseId },
                            name = detail.name,
                            subtitle = detail.subtitle,
                            avatarUrl = resolvedAvatar
                        ),
                        name = detail.name,
                        subtitle = detail.subtitle.ifBlank { artist.subtitle.ifBlank { "Artista" } },
                        avatarUrl = resolvedAvatar,
                        heroBannerUrl = resolvedBanner,
                        isLoading = false,
                        topTracks = combinedTracks,
                        albums = mappedAlbums,
                        relatedArtists = mappedRelatedArtists,
                        playlists = mappedPlaylists,
                        errorMessage = if (combinedTracks.isEmpty() && mappedAlbums.isEmpty()) {
                            "No se encontraron canciones oficiales disponibles para ${detail.name}."
                        } else {
                            null
                        }
                    )
                },
                onFailure = { error ->
                    val fallbackTracks = findLocalTracksForArtist(artist.name)
                    val fallbackAlbums = buildLocalAlbumsForArtist(artist.name, fallbackTracks)
                    val resolvedCover = artist.avatarUrl
                        ?: fallbackTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                    _artistDetailState.value = ArtistDetailUiState(
                        artist = artist,
                        name = artist.name,
                        subtitle = artist.subtitle.ifBlank { "Artista" },
                        avatarUrl = resolvedCover,
                        heroBannerUrl = resolvedCover,
                        isLoading = false,
                        topTracks = fallbackTracks,
                        albums = fallbackAlbums,
                        relatedArtists = emptyList(),
                        playlists = emptyList(),
                        errorMessage = if (fallbackTracks.isEmpty()) {
                            error.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "No se pudo cargar el perfil de ${artist.name}. Revisa tu conexión."
                        } else {
                            null
                        }
                    )
                }
            )
        }
    }

    /**
     * Retrocede al artista anterior en la pila interna de "Artistas relacionados", o ejecuta
     * [onExitScreen] para salir de `ArtistDetailScreen` si no hay historial previo.
     */
    fun navigateBackFromArtistDetail(onExitScreen: () -> Unit) {
        if (artistDetailBackStack.isNotEmpty()) {
            artistDetailJob?.cancel()
            _artistDetailState.value = artistDetailBackStack.removeLast()
        } else {
            onExitScreen()
        }
    }

    /**
     * Abre un álbum o sencillo del artista dentro de la vista de detalle de canciones/playlist
     * (`MoodPlaylistDetailScreen`), soportando tanto álbumes oficiales de YouTube Music (`MPREb...`)
     * como álbumes locales del dispositivo.
     */
    fun openArtistAlbum(album: ArtistAlbumItem) {
        val currentArtistName = _artistDetailState.value.name.ifBlank { "Artista" }
        val metaSubtitle = listOf(album.subtitle, album.year)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifBlank { currentArtistName }

        if (album.browseId.startsWith(LOCAL_ALBUM_BROWSE_PREFIX)) {
            moodPlaylistJob?.cancel()
            val localTracks = findLocalTracksForArtist(currentArtistName).filter { track ->
                track.album.trim().equals(album.title.trim(), ignoreCase = true)
            }
            _moodPlaylistDetailState.value = MoodPlaylistDetailUiState(
                playlist = MoodPlaylistItem(
                    browseId = album.browseId,
                    title = album.title,
                    subtitle = "$currentArtistName · $metaSubtitle",
                    artworkUri = album.artworkUri,
                    sectionTitle = currentArtistName
                ),
                title = album.title,
                subtitle = "$currentArtistName · $metaSubtitle",
                artworkUri = album.artworkUri,
                isLoading = false,
                tracks = localTracks,
                errorMessage = if (localTracks.isEmpty()) {
                    "No se encontraron pistas locales para este álbum."
                } else {
                    null
                }
            )
            return
        }

        openMoodPlaylist(
            MoodPlaylistItem(
                browseId = album.browseId,
                title = album.title,
                subtitle = "$currentArtistName · $metaSubtitle",
                artworkUri = album.artworkUri,
                sectionTitle = currentArtistName
            )
        )
    }

    private fun findLocalTracksForArtist(artistName: String): List<Track> {
        val cleanName = artistName.trim()
        if (cleanName.isEmpty()) return emptyList()
        return _uiState.value.allOfflineEntries
            .map { it.track }
            .filter { track ->
                track.artist.equals(cleanName, ignoreCase = true) ||
                    track.artist.contains(cleanName, ignoreCase = true)
            }
            .distinctBy { it.id }
    }

    private fun buildLocalAlbumsForArtist(
        artistName: String,
        localTracks: List<Track>
    ): List<ArtistAlbumItem> {
        if (localTracks.isEmpty()) return emptyList()
        return localTracks
            .filter { it.album.isNotBlank() && !it.album.equals("Desconocido", ignoreCase = true) }
            .groupBy { it.album.trim().lowercase(Locale.ROOT) }
            .values
            .map { albumTracks ->
                val title = albumTracks.first().album.trim()
                val cover = albumTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                ArtistAlbumItem(
                    browseId = "$LOCAL_ALBUM_BROWSE_PREFIX${artistName.lowercase(Locale.ROOT)}_${title.lowercase(Locale.ROOT)}",
                    title = title,
                    year = "",
                    subtitle = "${albumTracks.size} ${if (albumTracks.size == 1) "pista" else "pistas"} · Local",
                    artworkUri = cover
                )
            }
            .sortedByDescending { it.title }
    }

    /**
     * Reintenta cargar el detalle del artista actualmente abierto.
     */
    fun retryArtistDetail() {
        val currentArtist = _artistDetailState.value.artist ?: return
        openSearchArtistDetail(currentArtist, pushCurrentToHistory = false)
    }

    /**
     * Añade una lista completa de pistas (por ejemplo, una playlist curada de Momentos) al final
     * de la cola activa del servicio de reproducción.
     */
    fun enqueueTracks(tracks: List<Track>, label: String = "Playlist") {
        if (tracks.isEmpty()) return
        tracks.forEach { track ->
            playerController.enqueueTrack(track)
        }
        _uiState.update { state ->
            state.copy(statusMessage = "${tracks.size} canciones de \"$label\" añadidas a la cola")
        }
    }

    /**
     * Alias de compatibilidad: delega la selección de estado de ánimo al flujo de detalle de YouTube Music.
     */
    fun onMoodClick(mood: MoodMoment) {
        openMoodCategory(mood)
    }

    /**
     * Pestaña Playlists: crea una playlist híbrida (pistas locales + YouTube Music) en Room.
     */
    fun createHybridPlaylist(
        name: String,
        description: String,
        selectedTracks: List<Track>
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return

        viewModelScope.launch {
            val prefs = userPreferences.value
            val accountKey = resolveAccountKey(prefs)
            repository.createHybridPlaylist(
                name = cleanName,
                description = description,
                accountKey = accountKey,
                isSignedInAccount = prefs.isSignedIn,
                initialTracks = selectedTracks
            )
            _uiState.update {
                it.copy(statusMessage = "Playlist \"$cleanName\" guardada en Room")
            }
        }
    }

    fun addTrackToPlaylist(playlist: HybridPlaylist, track: Track) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(playlist.id, track)
            _uiState.update {
                it.copy(statusMessage = "Añadida a \"${playlist.name}\"")
            }
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackId: String) {
        viewModelScope.launch {
            repository.removeTrackFromPlaylist(playlistId, trackId)
            _uiState.update {
                it.copy(statusMessage = "Pista eliminada de la playlist")
            }
        }
    }

    fun deletePlaylist(playlist: HybridPlaylist) {
        viewModelScope.launch {
            repository.deletePlaylist(playlist.id)
            _uiState.update {
                it.copy(statusMessage = "Playlist \"${playlist.name}\" eliminada")
            }
        }
    }

    fun playPlaylist(playlist: HybridPlaylist) {
        val first = playlist.tracks.firstOrNull() ?: return
        playTrack(first, playlist.tracks)
    }

    /**
     * Descarga una pista de YouTube Music sin conexión y la registra en Room para la pestaña Local.
     */
    fun downloadTrackOffline(track: Track) {
        if (track.isLocal) return
        if (track.id in _uiState.value.downloadingTrackIds) return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    downloadingTrackIds = state.downloadingTrackIds + track.id,
                    statusMessage = "Descargando \"${track.title}\" para uso sin conexión…"
                )
            }
            val result = repository.downloadYouTubeTrackOffline(
                track = track,
                preferOpus = userPreferences.value.preferOpusAudio,
                qualityPreset = userPreferences.value.audioQuality
            )
            _uiState.update { state ->
                state.copy(
                    downloadingTrackIds = state.downloadingTrackIds - track.id,
                    statusMessage = result.fold(
                        onSuccess = { "\"${track.title}\" disponible en Local" },
                        onFailure = { "No se pudo descargar \"${track.title}\"" }
                    )
                )
            }
        }
    }

    fun deleteDownloadedTrack(track: Track) {
        viewModelScope.launch {
            repository.deleteDownloadedTrack(track.id)
            _uiState.update {
                it.copy(statusMessage = "Descarga eliminada: ${track.title}")
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        val trimmed = query.trim()
        val offlineMode = isLocalOnlyMode()
        val favoriteIds = _uiState.value.favoriteTracks.map { it.id }.toSet()
        val instantLocalTracks = if (trimmed.isEmpty()) {
            emptyList()
        } else {
            filterLocalTracksForQuery(trimmed, favoriteIds)
        }
        val instantLocalPlaylists = if (trimmed.isEmpty()) {
            emptyList()
        } else {
            filterLocalPlaylistsForQuery(trimmed)
        }

        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                isSearching = trimmed.isNotEmpty() && !offlineMode,
                searchLocalResults = instantLocalTracks,
                searchLocalPlaylists = instantLocalPlaylists,
                searchResults = if (trimmed.isEmpty()) emptyList() else state.searchResults,
                searchRemotePlaylists = if (trimmed.isEmpty()) emptyList() else state.searchRemotePlaylists,
                searchArtists = if (trimmed.isEmpty()) emptyList() else state.searchArtists
            )
        }
        searchQueryFlow.value = query
    }

    /**
     * Cambia la pestaña de categoría activa en búsqueda de forma instantánea
     * utilizando los resultados ya precargados en paralelo.
     */
    fun onSearchFilterChanged(filter: SearchSourceFilter) {
        _uiState.update { state ->
            state.copy(searchFilter = filter)
        }
    }

    /**
     * Inicia la reproducción de una pista a través del servicio Media3 ([ZunePlaybackService])
     * y la registra de inmediato en Room (`historyDao`) para que pase al primer lugar sin perder
     * el relleno de sugerencias.
     */
    fun playTrack(track: Track, queue: List<Track> = emptyList()) {
        val effectiveQueue = when {
            queue.isNotEmpty() -> queue
            _uiState.value.recentlyPlayed.any { it.id == track.id } -> _uiState.value.recentlyPlayed
            else -> listOf(track) + _uiState.value.recentlyPlayed
        }

        lastRecordedPlaybackTrackId = track.id
        viewModelScope.launch {
            repository.recordRecentlyPlayed(track)
        }

        val localOnly = isLocalOnlyMode()
        val activeFallback = if (localOnly) {
            offlineShuffledFallbackPool.value
        } else {
            (onlineRecentFallbackPool.value + offlineShuffledFallbackPool.value).distinctBy { it.id }
        }
        val optimisticHistory = listOf(track) + roomRecentHistoryFlow.value.filterNot { it.id == track.id }
        val updatedRecent = repository.mergeRecentlyPlayedWithFallback(
            realHistory = optimisticHistory,
            fallbackPool = (activeFallback + _uiState.value.recentlyPlayed).distinctBy { it.id },
            isOfflineMode = localOnly,
            targetSize = 15
        )

        _uiState.update { state ->
            state.copy(recentlyPlayed = updatedRecent)
        }
        playerController.playTrack(track, effectiveQueue)
    }

    fun playHeroSuggestion(suggestion: HeroSlide.Suggestion) {
        val firstTrack = suggestion.tracks.firstOrNull()
        if (firstTrack != null) {
            playTrack(firstTrack, suggestion.tracks)
        } else if (isLocalOnlyMode()) {
            val offlineQueue = _uiState.value.allOfflineEntries.map { it.track }.shuffled()
            offlineQueue.firstOrNull()?.let { playTrack(it, offlineQueue) }
        } else {
            viewModelScope.launch {
                val found = repository.searchYouTubeTracks(suggestion.title, limit = 10)
                    .getOrDefault(emptyList())
                found.firstOrNull()?.let { playTrack(it, found) }
            }
        }
    }

    fun playArtistTopTracks(artist: HomeArtistItem) {
        val artistKey = artist.name.trim().lowercase()
        val metadataMatches = offlineTracksByArtistKey.value[artistKey].orEmpty()
        val directOfflineMatches = _uiState.value.allOfflineEntries
            .map { it.track }
            .filter {
                it.artist.equals(artist.name, ignoreCase = true) ||
                    it.artist.contains(artist.name, ignoreCase = true)
            }
        val localMatches = (metadataMatches + directOfflineMatches).distinctBy { it.id }

        if (isLocalOnlyMode()) {
            if (localMatches.isNotEmpty()) {
                _uiState.update {
                    it.copy(statusMessage = "Reproduciendo ${artist.name} (${localMatches.size})")
                }
                playTrack(localMatches.first(), localMatches)
            } else {
                val fallback = _uiState.value.allOfflineEntries.map { it.track }.shuffled()
                if (fallback.isNotEmpty()) {
                    _uiState.update {
                        it.copy(statusMessage = "Reproduciendo biblioteca local disponible")
                    }
                    playTrack(fallback.first(), fallback)
                } else {
                    _uiState.update {
                        it.copy(
                            selectedTab = HomeTab.LOCAL,
                            statusMessage = "Sin canciones locales de ${artist.name} todavía"
                        )
                    }
                }
            }
            return
        }

        viewModelScope.launch {
            val remoteTracks = repository.searchYouTubeTracks(artist.name, limit = 12)
                .getOrDefault(emptyList())
            val combined = (localMatches + remoteTracks).distinctBy { it.id }
            if (combined.isNotEmpty()) {
                playTrack(combined.first(), combined)
            } else {
                _uiState.update {
                    it.copy(statusMessage = "No se encontraron canciones para ${artist.name}")
                }
            }
        }
    }

    /**
     * Reproduce inmediatamente el álbum, pista o artista asociado a una carátula tocada en el
     * muro mosaico animado del Slide 1 mediante `ZunePlayerController`.
     */
    fun playCoverWallTile(tile: CoverWallTileItem) {
        when {
            tile.track != null -> {
                val queue = tile.queue.ifEmpty { listOf(tile.track) }
                playTrack(tile.track, queue)
            }
            tile.queue.isNotEmpty() -> {
                playTrack(tile.queue.first(), tile.queue)
            }
            !tile.artistName.isNullOrBlank() -> {
                val existingArtist = _uiState.value.artists.firstOrNull {
                    it.name.equals(tile.artistName, ignoreCase = true)
                }
                playArtistTopTracks(
                    existingArtist ?: HomeArtistItem(
                        id = tile.id,
                        name = tile.artistName,
                        genre = "",
                        avatarUrl = tile.artworkUri
                    )
                )
            }
            else -> {
                val fallbackQueue = _uiState.value.recentlyPlayed.ifEmpty { _uiState.value.localTracks }
                fallbackQueue.firstOrNull()?.let { playTrack(it, fallbackQueue) }
            }
        }
    }

    fun togglePlayPause() {
        val playback = _uiState.value.playback
        if (playback.currentTrack == null) {
            val fallback = _uiState.value.recentlyPlayed.firstOrNull() ?: return
            playTrack(fallback, _uiState.value.recentlyPlayed)
            return
        }
        playerController.togglePlayPause()
    }

    fun skipToNext() {
        playerController.skipToNext()
    }

    fun skipToPrevious() {
        playerController.skipToPrevious()
    }

    fun seekTo(positionMs: Long) {
        playerController.seekTo(positionMs)
    }

    fun toggleShuffle() {
        playerController.toggleShuffle()
    }

    fun cycleRepeatMode() {
        playerController.cycleRepeatMode()
    }

    fun playFromQueue(index: Int) {
        playerController.playFromQueue(index)
    }

    fun removeFromQueue(index: Int) {
        playerController.removeFromQueue(index)
    }

    fun enqueueTrack(track: Track) {
        playerController.enqueueTrack(track)
        _uiState.update { state ->
            state.copy(statusMessage = "Añadida a la cola: ${track.title}")
        }
    }

    fun playNextTrack(track: Track) {
        playerController.playNextTrack(track)
        _uiState.update { state ->
            state.copy(statusMessage = "Reproducir siguiente: ${track.title}")
        }
    }

    fun notifyStatusMessage(message: String) {
        _uiState.update { state ->
            state.copy(statusMessage = message)
        }
    }

    fun startCastDiscovery() {
        castManager.startActiveDiscovery()
    }

    fun stopCastDiscovery() {
        castManager.stopActiveDiscovery()
    }

    fun selectCastRoute(routeId: String) {
        castManager.selectRoute(routeId)
    }

    fun disconnectCast() {
        castManager.disconnectCast()
    }

    fun toggleFavorite(trackId: String) {
        val currentState = _uiState.value
        val candidateTrack = currentState.playback.currentTrack?.takeIf { it.id == trackId }
            ?: currentState.favoriteTracks.firstOrNull { it.id == trackId }
            ?: currentState.listeningHistory.firstOrNull { it.id == trackId }
            ?: currentState.recentlyPlayed.firstOrNull { it.id == trackId }
            ?: currentState.mostPlayedTracks.firstOrNull { it.id == trackId }
            ?: currentState.localTracks.firstOrNull { it.id == trackId }
            ?: currentState.downloadedEntries.firstOrNull { it.track.id == trackId }?.track
            ?: currentState.activeMoodTracks.firstOrNull { it.id == trackId }
            ?: currentState.searchResults.firstOrNull { it.id == trackId }
            ?: currentState.searchLocalResults.firstOrNull { it.id == trackId }
            ?: _artistDetailState.value.topTracks.firstOrNull { it.id == trackId }
            ?: _moodPlaylistDetailState.value.tracks.firstOrNull { it.id == trackId }
            ?: currentState.playlists.flatMap { it.tracks }.firstOrNull { it.id == trackId }

        val currentlyFav = candidateTrack?.isFavorite == true ||
            currentState.favoriteTracks.any { it.id == trackId }
        val nextFav = !currentlyFav

        playerController.updateTrackFavoriteState(trackId, nextFav)
        viewModelScope.launch {
            if (candidateTrack != null) {
                repository.setTrackFavorite(candidateTrack, nextFav)
            } else {
                repository.updateHistoryFavorite(trackId, nextFav)
            }
        }
        _artistDetailState.update { detail ->
            detail.copy(
                topTracks = detail.topTracks.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                }
            )
        }
        _moodPlaylistDetailState.update { detail ->
            detail.copy(
                tracks = detail.tracks.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                }
            )
        }
        _uiState.update { state ->
            val updatedFavorites = if (nextFav && candidateTrack != null) {
                (listOf(candidateTrack.copy(isFavorite = true)) + state.favoriteTracks.filterNot { it.id == trackId })
            } else {
                state.favoriteTracks.filterNot { it.id == trackId }
            }
            state.copy(
                favoriteTracks = updatedFavorites,
                listeningHistory = state.listeningHistory.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                },
                recentlyPlayed = state.recentlyPlayed.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                },
                mostPlayedTracks = state.mostPlayedTracks.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                },
                localTracks = state.localTracks.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                },
                downloadedEntries = state.downloadedEntries.map { entry ->
                    if (entry.track.id == trackId) entry.copy(track = entry.track.copy(isFavorite = nextFav)) else entry
                },
                activeMoodTracks = state.activeMoodTracks.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                },
                searchResults = state.searchResults.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                },
                searchLocalResults = state.searchLocalResults.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                },
                playlists = state.playlists.map { playlist ->
                    playlist.copy(
                        tracks = playlist.tracks.map {
                            if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                        }
                    )
                },
                statusMessage = if (nextFav) "Añadida a Tus \"me gusta\"" else "Quitada de Tus \"me gusta\""
            ).withRecomputedOfflineEntries()
        }
    }

    fun setOfflineMode(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setOfflineMode(enabled) }
    }

    fun setThemeMode(mode: ZuneThemeMode) {
        viewModelScope.launch { preferencesDataStore.setThemeMode(mode) }
    }

    fun setAccentColor(accent: ZuneAccentColor) {
        viewModelScope.launch { preferencesDataStore.setAccentColor(accent) }
    }

    fun setCoverGradientEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setCoverGradientEnabled(enabled) }
    }

    fun setReactiveVisualizerEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setReactiveVisualizerEnabled(enabled) }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch { preferencesDataStore.setCrossfadeSeconds(seconds) }
    }

    fun setAudioQuality(quality: AudioQualityPreset) {
        viewModelScope.launch { preferencesDataStore.setAudioQuality(quality) }
    }

    fun setGaplessPlayback(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setGaplessPlayback(enabled) }
    }

    fun setSyncedLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setSyncedLyricsEnabled(enabled) }
    }

    fun setAnimationsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setAnimationsEnabled(enabled) }
    }

    fun setAnimationSpeedMultiplier(multiplier: Float) {
        viewModelScope.launch { preferencesDataStore.setAnimationSpeedMultiplier(multiplier) }
    }

    fun setFloatingLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setFloatingLyricsEnabled(enabled) }
    }

    fun setCanvasVisualsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setCanvasVisualsEnabled(enabled) }
    }

    fun setShowPlayerTopBar(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setShowPlayerTopBar(enabled) }
    }

    fun setShowPlayerBottomBar(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setShowPlayerBottomBar(enabled) }
    }

    fun setSwipeRightAction(action: TrackSwipeAction) {
        viewModelScope.launch { preferencesDataStore.setSwipeRightAction(action) }
    }

    fun setSwipeLeftAction(action: TrackSwipeAction) {
        viewModelScope.launch { preferencesDataStore.setSwipeLeftAction(action) }
    }

    fun setSwipeDownToDismissPlayer(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setSwipeDownToDismissPlayer(enabled) }
    }

    fun setSwipeUpMiniPlayerToOpen(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setSwipeUpMiniPlayerToOpen(enabled) }
    }

    fun setAudioPreferences(preferOpus: Boolean, skipSponsorSegments: Boolean) {
        viewModelScope.launch {
            preferencesDataStore.setAudioPreferences(preferOpus, skipSponsorSegments)
        }
    }

    fun saveCapturedGoogleSession(
        session: CapturedGoogleSession,
        onSaved: () -> Unit = {}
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
            repository.restorePersistedYouTubeSession()
            lastSyncedAccountKey = null
            lastLoadedSignature = null
            _uiState.update {
                val label = session.userName.ifBlank { session.userEmail }.ifBlank { "YouTube Music" }
                it.copy(statusMessage = "Sesión conectada: $label")
            }
            onSaved()
        }
    }

    fun prepareAccountSwitch(onReady: () -> Unit) {
        viewModelScope.launch {
            repository.clearYouTubeSessionCookies()
            onReady()
        }
    }

    fun signOutAccount() {
        viewModelScope.launch {
            lastSyncedAccountKey = null
            lastLoadedSignature = null
            repository.clearYouTubeSessionCookies()
            preferencesDataStore.clearSession()
            _uiState.update {
                it.copy(statusMessage = "Sesión cerrada")
            }
        }
    }

    fun resetSession(onReset: () -> Unit) {
        viewModelScope.launch {
            playerController.stopAndClear()
            lastSyncedAccountKey = null
            lastLoadedSignature = null
            repository.clearYouTubeSessionCookies()
            preferencesDataStore.clearSession()
            onReset()
        }
    }

    private fun observeRoomPlaylists() {
        viewModelScope.launch {
            preferencesDataStore.preferencesFlow
                .map { resolveAccountKey(it) }
                .distinctUntilChanged()
                .flatMapLatest { accountKey ->
                    repository.observePlaylists(accountKey)
                }
                .collectLatest { playlists ->
                    _uiState.update { it.copy(playlists = playlists) }
                }
        }
    }

    private fun observeDownloadedTracks() {
        viewModelScope.launch {
            repository.observeDownloadedYouTubeTracks().collectLatest { downloaded ->
                _uiState.update { state ->
                    state.copy(downloadedEntries = downloaded).withRecomputedOfflineEntries()
                }
                val currentLocal = _uiState.value.localTracks
                val combinedOffline = (currentLocal + downloaded.map { it.track }).distinctBy { it.id }
                updateOfflineFallbackPool(combinedOffline)

                val prefs = userPreferences.value
                if (isLocalOnlyMode(prefs)) {
                    applyOfflineLocalFeed(
                        deviceTracks = currentLocal,
                        allOfflineTracks = combinedOffline
                    )
                } else {
                    val combinedArtists = resolveArtistsForCurrentMode(
                        allOfflineTracks = combinedOffline,
                        prefs = prefs,
                        recentHistory = roomRecentHistoryFlow.value
                    )
                    _uiState.update { state -> state.copy(artists = combinedArtists) }
                }
            }
        }
    }

    private fun resolveAccountKey(prefs: ZuneUserPreferences): String {
        return when {
            prefs.hasPersistedYouTubeSession && prefs.userEmail.isNotBlank() -> prefs.userEmail.lowercase()
            prefs.hasPersistedYouTubeSession -> "ytm_account"
            else -> "local"
        }
    }

    private fun buildFeedPreferenceKey(prefs: ZuneUserPreferences): String {
        val localOnly = isLocalOnlyMode(prefs)
        return buildString {
            append(localOnly)
            append("|")
            append(prefs.isOfflineMode)
            append("|")
            append(prefs.hasPersistedYouTubeSession)
            append("|")
            append(resolveAccountKey(prefs))
            append("|")
            append(prefs.favoriteArtists.joinToString(",") { "${it.id}:${it.name}:${it.avatarUrl.orEmpty()}" })
            append("|")
            append(prefs.favoriteArtistNames.sorted().joinToString(","))
            append("|")
            append(prefs.favoriteGenres.sorted().joinToString(","))
        }
    }

    private fun observePreferencesAndBuildFeed() {
        viewModelScope.launch {
            preferencesDataStore.preferencesFlow
                .distinctUntilChangedBy { prefs -> buildFeedPreferenceKey(prefs) }
                .collectLatest { prefs ->
                    val localOnly = isLocalOnlyMode(prefs)
                    val signature = buildString {
                        append(localOnly)
                        append("|")
                        append(prefs.isOfflineMode)
                        append("|")
                        append(prefs.hasPersistedYouTubeSession)
                        append("|")
                        append(resolveAccountKey(prefs))
                        append("|")
                        append(prefs.favoriteArtists.joinToString(",") { it.id })
                        append("|")
                        append(prefs.favoriteGenres.sorted().joinToString(","))
                    }

                    val currentOfflineTracks = _uiState.value.allOfflineEntries.map { it.track }
                    val mappedArtists = resolveArtistsForCurrentMode(
                        allOfflineTracks = currentOfflineTracks,
                        prefs = prefs,
                        recentHistory = roomRecentHistoryFlow.value
                    )
                    _uiState.update { state -> state.copy(artists = mappedArtists) }

                    if (signature == lastLoadedSignature) return@collectLatest
                    lastLoadedSignature = signature

                    loadPersonalizedFeed(prefs, mappedArtists)
                }
        }
    }

    private suspend fun loadPersonalizedFeed(
        prefs: ZuneUserPreferences,
        initialArtists: List<HomeArtistItem>
    ) {
        _uiState.update { state ->
            state.copy(
                isLoadingFeed = state.recentlyPlayed.isEmpty(),
                isLoadingMostPlayed = state.mostPlayedTracks.isEmpty()
            )
        }

        val hasPermission = checkAudioPermission()
        audioPermissionGrantedFlow.value = hasPermission
        val localTracks = if (hasPermission) {
            repository.scanDeviceTracks()
        } else {
            emptyList()
        }
        val allOfflineTracks = repository.getOfflineLibraryTracks(includeMediaStore = hasPermission)
        updateOfflineFallbackPool(allOfflineTracks)

        // Modo sin conexión o sin sesión online de YouTube Music:
        // Prioridad 1 = historial real local en Room, Prioridad 2 = canciones locales + descargas con shuffled()
        // Artistas = metadatos offline (MediaStore + Room) o artistas recomendados de respaldo si aún está vacío.
        if (isLocalOnlyMode(prefs)) {
            applyOfflineLocalFeed(
                deviceTracks = localTracks,
                allOfflineTracks = allOfflineTracks
            )
            return
        }

        // Modo Online con sesión persistida de YouTube Music:
        // 1. Restaura la sesión y sincroniza automáticamente playlists y biblioteca online.
        // 2. En paralelo obtiene recomendaciones personalizadas según artistas/géneros favoritos.
        val artists = resolveArtistsForCurrentMode(
            allOfflineTracks = allOfflineTracks,
            prefs = prefs,
            recentHistory = roomRecentHistoryFlow.value
        ).ifEmpty { initialArtists.ifEmpty { DEFAULT_FALLBACK_HOME_ARTISTS } }

        _uiState.update { state ->
            state.copy(isLoadingMostPlayed = state.mostPlayedTracks.isEmpty())
        }

        val accountKey = resolveAccountKey(prefs)
        val shouldSyncAccountLibrary = prefs.hasPersistedYouTubeSession && lastSyncedAccountKey != accountKey

        val (syncedLibrary, recommendationBundle, regionalTopTracks) = coroutineScope {
            val syncDeferred = async {
                if (shouldSyncAccountLibrary) {
                    lastSyncedAccountKey = accountKey
                    val result = repository.syncAuthenticatedYouTubeLibrary(accountKey).getOrNull()
                    if (result != null && (result.syncedPlaylistsCount > 0 || result.libraryTracks.isNotEmpty())) {
                        preferencesDataStore.markLibrarySynced()
                    }
                    result
                } else {
                    null
                }
            }
            val recommendationsDeferred = async {
                repository.fetchOnlineRecentRecommendations(
                    favoriteArtists = prefs.favoriteArtists,
                    favoriteGenres = prefs.favoriteGenres,
                    targetSize = 15
                )
            }
            val regionalTopDeferred = async {
                repository.fetchRegionalTopTracks(limit = 24).getOrDefault(emptyList())
            }
            Triple(syncDeferred.await(), recommendationsDeferred.await(), regionalTopDeferred.await())
        }

        val syncedAccountTracks = syncedLibrary?.libraryTracks.orEmpty().filterIndividualRecentTracks()
        val onlineRecommendations = (syncedAccountTracks + recommendationBundle.interleavedTracks)
            .filterIndividualRecentTracks()
            .distinctBy { it.id }
            .ifEmpty { onlineRecentFallbackPool.value }
        if (onlineRecommendations.isNotEmpty()) {
            onlineRecentFallbackPool.value = onlineRecommendations
        }

        val mergedRecentlyPlayed = repository.mergeRecentlyPlayedWithFallback(
            realHistory = roomRecentHistoryFlow.value.filterIndividualRecentTracks(),
            fallbackPool = (onlineRecommendations + offlineShuffledFallbackPool.value)
                .filterIndividualRecentTracks()
                .distinctBy { it.id },
            isOfflineMode = false,
            targetSize = 15
        ).filterIndividualRecentTracks().ifEmpty { _uiState.value.recentlyPlayed }

        val resolvedMostPlayed = (regionalTopTracks.filterIndividualRecentTracks() + onlineRecommendations)
            .distinctBy { it.id }
            .take(24)
            .ifEmpty { _uiState.value.mostPlayedTracks }

        val allRemoteTracks = (
            syncedAccountTracks + recommendationBundle.groupedBySeed.flatMap { it.second }
            ).filterIndividualRecentTracks().distinctBy { it.id }

        val slides = buildSlidesFromTracks(
            recent = mergedRecentlyPlayed,
            local = localTracks,
            suggestionsSource = allRemoteTracks.ifEmpty {
                mergedRecentlyPlayed.ifEmpty { resolvedMostPlayed.ifEmpty { localTracks } }
            },
            artists = artists,
            favoriteGenres = prefs.favoriteGenres,
            groupedBySeed = recommendationBundle.groupedBySeed
        )

        applyLoadedFeed(
            localTracks = localTracks,
            recentTracks = mergedRecentlyPlayed,
            mostPlayedTracks = resolvedMostPlayed,
            slides = slides,
            artists = artists
        )
    }

    /**
     * Construye el feed completo de `HomeScreen` en Modo sin conexión / Local:
     * 1. "Escuchado recientemente": Prioridad 1 (historial real local en Room) + Prioridad 2
     *    (relleno automático con canciones locales + descargas offline mezcladas con `shuffled()`).
     * 2. Carrusel Hero: Slide 1 mosaico animado (4 s) + 10 sugerencias aleatorias locales (3 s c/u).
     * 3. "Artistas": artistas extraídos de metadatos offline/locales (MediaStore + Room) o
     *    artistas recomendados de respaldo si aún no hay canciones escaneadas.
     */
    private suspend fun applyOfflineLocalFeed(
        deviceTracks: List<Track>,
        allOfflineTracks: List<Track>
    ) {
        updateOfflineFallbackPool(allOfflineTracks)
        val localRecentFilled = repository.mergeRecentlyPlayedWithFallback(
            realHistory = roomRecentHistoryFlow.value,
            fallbackPool = offlineShuffledFallbackPool.value.ifEmpty { allOfflineTracks.shuffled() },
            isOfflineMode = true,
            targetSize = 15
        )
        val mappedLocalArtists = resolveArtistsForCurrentMode(
            allOfflineTracks = allOfflineTracks,
            prefs = userPreferences.value.copy(isOfflineMode = true),
            recentHistory = roomRecentHistoryFlow.value
        )
        val randomHeroSeeds = repository.buildRandomLocalHeroSuggestions(
            recentLocal = localRecentFilled,
            allLocalTracks = allOfflineTracks,
            maxCount = 10
        )

        val offlineSlides = buildOfflineHeroSlides(
            recentLocal = localRecentFilled,
            allOfflineTracks = allOfflineTracks,
            localArtists = mappedLocalArtists,
            suggestionSeeds = randomHeroSeeds
        )

        val offlineMostPlayed = (roomRecentHistoryFlow.value + allOfflineTracks)
            .filterIndividualRecentTracks()
            .distinctBy { it.id }
            .take(18)

        applyLoadedFeed(
            localTracks = deviceTracks,
            recentTracks = localRecentFilled.filterIndividualRecentTracks(),
            mostPlayedTracks = offlineMostPlayed,
            slides = offlineSlides,
            artists = mappedLocalArtists
        )
    }

    /**
     * Resuelve los artistas visibles en la sección "Artistas >" aplicando la prioridad según conexión:
     * - Modo sin conexión (`isOfflineMode == true` o sin sesión online): muestra los artistas
     *   extraídos directamente de metadatos offline (MediaStore + Room) ordenados por cantidad
     *   de pistas y reproducción reciente.
     * - Modo Online: combina los artistas extraídos de metadatos offline con los artistas
     *   favoritos seleccionados en YouTube Music.
     * - Regla "Nunca mostrar vacío": si aún no hay canciones escaneadas ni favoritos, rellena con
     *   [DEFAULT_FALLBACK_HOME_ARTISTS] y actualiza en tiempo real al detectarse pistas offline.
     */
    private suspend fun resolveArtistsForCurrentMode(
        allOfflineTracks: List<Track>,
        prefs: ZuneUserPreferences,
        recentHistory: List<Track>
    ): List<HomeArtistItem> {
        val localArtistGroups = repository.extractOfflineArtists(
            allOfflineTracks = allOfflineTracks,
            recentHistory = recentHistory
        )
        offlineTracksByArtistKey.value = localArtistGroups.associate { group ->
            group.name.trim().lowercase() to group.tracks
        }
        val mappedOfflineArtists = mapLocalArtistGroups(localArtistGroups)

        if (isLocalOnlyMode(prefs)) {
            return mappedOfflineArtists.ifEmpty { DEFAULT_FALLBACK_HOME_ARTISTS }
        }

        val onlineFavorites = buildFavoriteArtistItems(prefs.favoriteArtists)
        val mergedByKey = LinkedHashMap<String, HomeArtistItem>()

        // Combinamos artistas extraídos de metadatos offline + favoritos de YouTube Music sin duplicados
        mappedOfflineArtists.forEach { localArtist ->
            val key = localArtist.name.trim().lowercase()
            mergedByKey[key] = localArtist
        }
        onlineFavorites.forEach { onlineArtist ->
            val key = onlineArtist.name.trim().lowercase()
            val existing = mergedByKey[key]
            if (existing == null) {
                mergedByKey[key] = onlineArtist
            } else {
                mergedByKey[key] = existing.copy(
                    avatarUrl = existing.avatarUrl ?: onlineArtist.avatarUrl,
                    genre = if (existing.genre.contains("pista", ignoreCase = true) && onlineArtist.genre.isNotBlank()) {
                        onlineArtist.genre
                    } else {
                        existing.genre
                    }
                )
            }
        }

        return mergedByKey.values.toList().ifEmpty { DEFAULT_FALLBACK_HOME_ARTISTS }
    }

    private fun mapLocalArtistGroups(groups: List<LocalArtistGroup>): List<HomeArtistItem> {
        val accents = listOf(0xFFEC008C, 0xFF3949AB, 0xFFF7941D, 0xFF00695C, 0xFF5E35B1, 0xFFD81B60)
        return groups.mapIndexed { index, group ->
            HomeArtistItem(
                id = group.id,
                name = group.name,
                genre = group.genre,
                avatarUrl = group.artworkUri,
                accentHex = accents[index % accents.size]
            )
        }
    }

    private fun buildOfflineHeroSlides(
        recentLocal: List<Track>,
        allOfflineTracks: List<Track>,
        localArtists: List<HomeArtistItem>,
        suggestionSeeds: List<LocalHeroSuggestionSeed>
    ): List<HeroSlide> {
        val wallArtworks = buildCoverWallUris(recentLocal, allOfflineTracks, localArtists)
        val wallTiles = buildCoverWallTiles(
            recent = recentLocal,
            local = allOfflineTracks,
            suggestionsSource = allOfflineTracks.shuffled(),
            artists = localArtists
        )
        val coverWall = HeroSlide.CoverWall(
            artworkUris = wallArtworks,
            tiles = wallTiles,
            durationMs = 4_000L
        )

        val suggestionSlides = suggestionSeeds.take(10).mapIndexed { index, seed ->
            HeroSlide.Suggestion(
                id = seed.id,
                type = if (seed.isPlaylist) HeroSuggestionType.PLAYLIST else HeroSuggestionType.SONG,
                badgeMeta = seed.badgeMeta,
                title = seed.title,
                subtitle = seed.subtitle,
                artworkUri = seed.artworkUri,
                accentIndex = index,
                tracks = seed.tracks,
                durationMs = 3_000L
            )
        }

        return listOf(coverWall) + suggestionSlides
    }

    private fun applyLoadedFeed(
        localTracks: List<Track>,
        recentTracks: List<Track>,
        mostPlayedTracks: List<Track> = _uiState.value.mostPlayedTracks,
        slides: List<HeroSlide>,
        artists: List<HomeArtistItem>
    ) {
        val cleanRecent = recentTracks.filterIndividualRecentTracks()
        val cleanMostPlayed = mostPlayedTracks.filterIndividualRecentTracks()
        playbackCache.seedRecentTracksIfEmpty(cleanRecent.ifEmpty { localTracks })
        val initialTrack = cleanRecent.firstOrNull() ?: localTracks.firstOrNull()
        if (initialTrack != null) {
            playerController.seedInitialPreview(initialTrack, cleanRecent.ifEmpty { localTracks })
        }

        val availableCovers = buildCoverWallUris(cleanRecent, localTracks, artists)
        _uiState.update { state ->
            val updatedMoods = enrichMoodCovers(state.moodMoments, availableCovers)

            state.copy(
                localTracks = localTracks,
                recentlyPlayed = cleanRecent,
                mostPlayedTracks = cleanMostPlayed,
                isLoadingMostPlayed = false,
                heroSlides = slides,
                artists = artists,
                moodMoments = updatedMoods,
                isLoadingFeed = false
            ).withRecomputedOfflineEntries()
        }

        val wallUris = slides.filterIsInstance<HeroSlide.CoverWall>()
            .firstOrNull()?.artworkUris
            ?.takeIf { it.isNotEmpty() }
            ?: availableCovers
        persistHomeFeedSnapshotAsync(
            recentTracks = cleanRecent,
            mostPlayedTracks = cleanMostPlayed,
            coverWallUris = wallUris
        )
    }

    /**
     * Filtra estrictamente pistas individuales reproducibles y excluye cualquier contenedor o
     * lista de reproducción (especialmente "Tus me gusta" / "Liked Songs" / `VLLM` / `LM`).
     */
    private fun List<Track>.filterIndividualRecentTracks(): List<Track> {
        return filter { track ->
            val titleClean = track.title.trim()
            if (titleClean.isEmpty()) return@filter false
            val normalizedTitle = titleClean.lowercase()
                .replace("\"", "")
                .replace("'", "")
                .replace("á", "a")
                .replace("é", "e")
                .replace("í", "i")
                .replace("ó", "o")
                .replace("ú", "u")
            val isLikedSongsContainer = normalizedTitle == "tus me gusta" ||
                normalizedTitle == "liked songs" ||
                normalizedTitle == "liked music" ||
                normalizedTitle == "musica que me gusta" ||
                normalizedTitle == "your likes"
            if (isLikedSongsContainer) return@filter false

            val idUpper = track.id.trim().uppercase()
            val videoIdUpper = track.videoId?.trim()?.uppercase().orEmpty()
            val isPlaylistContainerId = idUpper.startsWith("PLAYLIST:") ||
                idUpper.startsWith("VLLM") ||
                idUpper.startsWith("VLPL") ||
                idUpper.startsWith("OLAK") ||
                idUpper == "LM" ||
                videoIdUpper == "LM" ||
                videoIdUpper == "VLLM" ||
                (track.mediaUri.contains("/playlist?list=", ignoreCase = true) &&
                    !track.mediaUri.contains("watch?v=", ignoreCase = true))
            !isPlaylistContainerId
        }
    }

    private fun filterLocalTracksForQuery(query: String, favoriteIds: Set<String>): List<Track> {
        return _uiState.value.allOfflineEntries
            .map { it.track }
            .filter { track ->
                track.title.contains(query, ignoreCase = true) ||
                    track.artist.contains(query, ignoreCase = true) ||
                    track.album.contains(query, ignoreCase = true)
            }
            .distinctBy { it.id }
            .map { track -> if (track.id in favoriteIds) track.copy(isFavorite = true) else track }
    }

    private fun filterLocalPlaylistsForQuery(query: String): List<HybridPlaylist> {
        return _uiState.value.playlists.filter { playlist ->
            playlist.name.contains(query, ignoreCase = true) ||
                playlist.description.contains(query, ignoreCase = true) ||
                playlist.tracks.any { track ->
                    track.title.contains(query, ignoreCase = true) ||
                        track.artist.contains(query, ignoreCase = true)
                }
        }
    }

    private fun observeSearchQueries() {
        viewModelScope.launch {
            searchQueryFlow
                .debounce(320L)
                .map { it.trim() }
                .distinctUntilChanged()
                .collectLatest { query ->
                    if (query.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                isSearching = false,
                                searchResults = emptyList(),
                                searchRemotePlaylists = emptyList(),
                                searchLocalPlaylists = emptyList(),
                                searchArtists = emptyList(),
                                searchLocalResults = emptyList()
                            )
                        }
                        return@collectLatest
                    }

                    val favoriteIds = _uiState.value.favoriteTracks.map { it.id }.toSet()
                    val localMatches = filterLocalTracksForQuery(query, favoriteIds)
                    val localPlaylistMatches = filterLocalPlaylistsForQuery(query)
                    val offlineOnly = isLocalOnlyMode(userPreferences.value)

                    if (offlineOnly) {
                        val offlineArtists = localMatches
                            .groupBy { it.artist.trim().lowercase() }
                            .values
                            .mapNotNull { group ->
                                val lead = group.firstOrNull() ?: return@mapNotNull null
                                SearchArtistResult(
                                    browseId = "local_artist_${lead.artist.lowercase()}",
                                    name = lead.artist,
                                    subtitle = "${group.size} canciones en dispositivo",
                                    avatarUrl = group.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                                )
                            }
                        _uiState.update { state ->
                            state.copy(
                                isSearching = false,
                                searchResults = emptyList(),
                                searchRemotePlaylists = emptyList(),
                                searchLocalPlaylists = localPlaylistMatches,
                                searchArtists = offlineArtists,
                                searchLocalResults = localMatches
                            )
                        }
                        return@collectLatest
                    }

                    _uiState.update { state ->
                        state.copy(
                            isSearching = true,
                            searchLocalResults = localMatches,
                            searchLocalPlaylists = localPlaylistMatches
                        )
                    }

                    val (officialSongs, remotePlaylists, remoteArtists) = coroutineScope {
                        val songsDeferred = async {
                            repository.searchYouTubeTracks(query = query, limit = 20)
                                .getOrDefault(emptyList())
                        }
                        val playlistsDeferred = async {
                            repository.searchYouTubePlaylists(query = query, limit = 18)
                                .getOrDefault(emptyList())
                        }
                        val artistsDeferred = async {
                            repository.searchYouTubeArtists(query = query, limit = 18)
                                .getOrDefault(emptyList())
                        }
                        Triple(
                            songsDeferred.await(),
                            playlistsDeferred.await(),
                            artistsDeferred.await()
                        )
                    }

                    val hydratedSongs = officialSongs
                        .distinctBy { it.id }
                        .map { track -> if (track.id in favoriteIds) track.copy(isFavorite = true) else track }

                    val mappedArtists = remoteArtists.map { artist ->
                        SearchArtistResult(
                            browseId = artist.browseId,
                            name = artist.name,
                            subtitle = artist.subtitle,
                            avatarUrl = artist.avatarUrl
                        )
                    }

                    _uiState.update { state ->
                        state.copy(
                            isSearching = false,
                            searchResults = hydratedSongs,
                            searchRemotePlaylists = remotePlaylists,
                            searchLocalPlaylists = localPlaylistMatches,
                            searchArtists = mappedArtists,
                            searchLocalResults = localMatches
                        )
                    }
                }
        }
    }

    private fun buildFavoriteArtistItems(favorites: List<FavoriteArtistPreference>): List<HomeArtistItem> {
        if (favorites.isEmpty()) return emptyList()
        val accents = listOf(0xFFEC008C, 0xFF3949AB, 0xFFF7941D, 0xFF00695C, 0xFF5E35B1, 0xFFD81B60)
        return favorites.mapIndexed { index, fav ->
            HomeArtistItem(
                id = fav.id,
                name = fav.name,
                genre = fav.genre,
                avatarUrl = fav.avatarUrl,
                accentHex = accents[index % accents.size]
            )
        }
    }

    private fun buildSlidesFromTracks(
        recent: List<Track>,
        local: List<Track> = emptyList(),
        suggestionsSource: List<Track>,
        artists: List<HomeArtistItem>,
        favoriteGenres: Set<String>,
        groupedBySeed: List<Pair<String, List<Track>>> = emptyList()
    ): List<HeroSlide> {
        val wallArtworks = buildCoverWallUris(recent, local.ifEmpty { suggestionsSource }, artists)
        val wallTiles = buildCoverWallTiles(
            recent = recent,
            local = local,
            suggestionsSource = suggestionsSource,
            artists = artists
        )
        val coverWall = HeroSlide.CoverWall(
            artworkUris = wallArtworks,
            tiles = wallTiles,
            durationMs = 4_000L
        )

        val primaryGenre = favoriteGenres.firstOrNull() ?: artists.firstOrNull()?.genre ?: "Editorial"
        val suggestions = mutableListOf<HeroSlide.Suggestion>()
        val usedTrackIds = mutableSetOf<String>()

        // 1. Playlist editorial principal basada en géneros y artistas favoritos
        val primaryMixTracks = suggestionsSource.take(18)
        if (primaryMixTracks.isNotEmpty()) {
            val lead = primaryMixTracks.first()
            usedTrackIds += lead.id
            suggestions += HeroSlide.Suggestion(
                id = "hero_mix_genre",
                type = HeroSuggestionType.PLAYLIST,
                badgeMeta = "${primaryMixTracks.size} pistas",
                title = "Mix $primaryGenre",
                subtitle = "Playlist · ${primaryMixTracks.size} pistas en rotación",
                artworkUri = lead.artworkUri,
                accentIndex = 0,
                tracks = primaryMixTracks,
                durationMs = 3_000L
            )
        }

        // 2. Alternancia de canciones y playlists por cada artista semilla
        groupedBySeed.forEachIndexed { index, (seedArtist, seedTracks) ->
            if (seedTracks.isEmpty()) return@forEachIndexed
            val leadTrack = seedTracks.firstOrNull { it.id !in usedTrackIds } ?: seedTracks.first()
            usedTrackIds += leadTrack.id

            if (index % 2 == 0) {
                suggestions += HeroSlide.Suggestion(
                    id = "hero_song_${leadTrack.id}",
                    type = HeroSuggestionType.SONG,
                    badgeMeta = leadTrack.formattedDuration,
                    title = leadTrack.title,
                    subtitle = "${leadTrack.artist} · Sugerencia para ti",
                    artworkUri = leadTrack.artworkUri,
                    accentIndex = suggestions.size,
                    tracks = listOf(leadTrack) + seedTracks.filterNot { it.id == leadTrack.id },
                    durationMs = 3_000L
                )
            } else {
                suggestions += HeroSlide.Suggestion(
                    id = "hero_playlist_${index}_$seedArtist",
                    type = HeroSuggestionType.PLAYLIST,
                    badgeMeta = "${seedTracks.size} pistas",
                    title = "Esenciales: $seedArtist",
                    subtitle = "Playlist · ${seedTracks.size} pistas en rotación",
                    artworkUri = leadTrack.artworkUri,
                    accentIndex = suggestions.size,
                    tracks = seedTracks,
                    durationMs = 3_000L
                )
            }
        }

        // 3. Playlist secundaria de descubrimiento / historial reciente si hay suficientes pistas
        val discoveryTracks = (recent + suggestionsSource).distinctBy { it.id }.drop(2).take(14)
        if (discoveryTracks.size >= 4 && suggestions.size < 10) {
            val lead = discoveryTracks.firstOrNull { it.id !in usedTrackIds } ?: discoveryTracks.first()
            usedTrackIds += lead.id
            val secondaryGenre = favoriteGenres.drop(1).firstOrNull()
                ?: artists.getOrNull(1)?.genre
                ?: "En rotación"
            suggestions += HeroSlide.Suggestion(
                id = "hero_playlist_discovery",
                type = HeroSuggestionType.PLAYLIST,
                badgeMeta = "${discoveryTracks.size} pistas",
                title = "Selección $secondaryGenre",
                subtitle = "Playlist · ${discoveryTracks.size} pistas en rotación",
                artworkUri = lead.artworkUri,
                accentIndex = suggestions.size,
                tracks = discoveryTracks,
                durationMs = 3_000L
            )
        }

        // 4. Completar exactamente hasta 10 sugerencias con pistas recomendadas y playlists por género/artista
        val candidateTracks = (suggestionsSource + recent).distinctBy { it.id }
        var extraIndex = 0
        for (track in candidateTracks) {
            if (suggestions.size >= 10) break
            if (track.id in usedTrackIds) continue
            usedTrackIds += track.id

            val shouldBePlaylist = extraIndex % 3 == 2 && candidateTracks.size >= 6
            if (shouldBePlaylist) {
                val slice = candidateTracks
                    .drop(extraIndex % candidateTracks.size)
                    .take(10)
                    .ifEmpty { candidateTracks.take(10) }
                suggestions += HeroSlide.Suggestion(
                    id = "hero_mix_extra_${track.id}",
                    type = HeroSuggestionType.PLAYLIST,
                    badgeMeta = "${slice.size} pistas",
                    title = "Radio ${track.artist}",
                    subtitle = "Playlist · ${slice.size} pistas en rotación",
                    artworkUri = track.artworkUri,
                    accentIndex = suggestions.size,
                    tracks = slice,
                    durationMs = 3_000L
                )
            } else {
                val queueTail = candidateTracks.filterNot { it.id == track.id }.take(12)
                suggestions += HeroSlide.Suggestion(
                    id = "hero_track_extra_${track.id}",
                    type = HeroSuggestionType.SONG,
                    badgeMeta = track.formattedDuration,
                    title = track.title,
                    subtitle = "${track.artist} · Sugerencia para ti",
                    artworkUri = track.artworkUri,
                    accentIndex = suggestions.size,
                    tracks = listOf(track) + queueTail,
                    durationMs = 3_000L
                )
            }
            extraIndex++
        }

        // Respaldo editorial si aún no hay pistas locales ni remotas disponibles
        if (suggestions.isEmpty() && recent.isNotEmpty()) {
            val lead = recent.first()
            suggestions += HeroSlide.Suggestion(
                id = "hero_local_mix",
                type = HeroSuggestionType.PLAYLIST,
                badgeMeta = "${recent.size} pistas",
                title = "Tu Mix Local",
                subtitle = "Playlist · ${recent.size} pistas en rotación",
                artworkUri = lead.artworkUri,
                accentIndex = 0,
                tracks = recent,
                durationMs = 3_000L
            )
        } else if (suggestions.isEmpty()) {
            suggestions += HeroSlide.Suggestion(
                id = "hero_editorial_fallback",
                type = HeroSuggestionType.PLAYLIST,
                badgeMeta = "En rotación",
                title = "Mix $primaryGenre",
                subtitle = "Sugerencias basadas en tus artistas",
                artworkUri = artists.firstOrNull()?.avatarUrl,
                accentIndex = 0,
                tracks = emptyList(),
                durationMs = 3_000L
            )
        }

        return listOf(coverWall) + suggestions.take(10)
    }

    private fun enrichMoodCovers(
        moods: List<MoodMoment>,
        availableCovers: List<String>
    ): List<MoodMoment> {
        if (availableCovers.isEmpty()) return moods
        return moods.mapIndexed { idx, mood ->
            mood.copy(
                primaryArtworkUri = mood.primaryArtworkUri ?: availableCovers[idx % availableCovers.size],
                secondaryArtworkUri = mood.secondaryArtworkUri
                    ?: availableCovers[(idx + 3) % availableCovers.size]
            )
        }
    }

    private fun buildInterleavedTracks(groups: List<Pair<String, List<Track>>>): List<Track> {
        val result = mutableListOf<Track>()
        val maxLen = groups.maxOfOrNull { it.second.size } ?: 0
        for (i in 0 until maxLen) {
            groups.forEach { (_, tracks) ->
                tracks.getOrNull(i)?.let { result += it }
            }
        }
        return result.distinctBy { it.id }
    }

    private fun buildCoverWallUris(
        recent: List<Track>,
        local: List<Track>,
        artists: List<HomeArtistItem>
    ): List<String> {
        return (recent.mapNotNull { it.artworkUri } +
            local.mapNotNull { it.artworkUri } +
            artists.mapNotNull { it.avatarUrl })
            .distinct()
            .take(24)
    }

    private fun buildCoverWallTiles(
        recent: List<Track>,
        local: List<Track>,
        suggestionsSource: List<Track>,
        artists: List<HomeArtistItem>
    ): List<CoverWallTileItem> {
        val tiles = mutableListOf<CoverWallTileItem>()
        val seenKeys = mutableSetOf<String>()

        // 1. Álbumes locales (tocar reproduce el álbum local completo)
        val localAlbums = local.groupBy { track ->
            track.album.takeIf { it.isNotBlank() } ?: track.title
        }
        localAlbums.forEach { (albumName, albumTracks) ->
            val lead = albumTracks.firstOrNull() ?: return@forEach
            val dedupKey = lead.artworkUri?.takeIf { it.isNotBlank() } ?: "local_album_${lead.id}"
            if (seenKeys.add(dedupKey)) {
                tiles += CoverWallTileItem(
                    id = "wall_local_${lead.id}",
                    title = albumName,
                    artworkUri = lead.artworkUri,
                    fallbackStyleIndex = tiles.size,
                    track = lead,
                    queue = albumTracks,
                    artistName = lead.artist
                )
            }
        }

        // 2. Sugerencias de YouTube Music e historial reciente
        val remoteAndRecent = (suggestionsSource + recent).distinctBy { it.id }
        remoteAndRecent.forEach { track ->
            val dedupKey = track.artworkUri?.takeIf { it.isNotBlank() } ?: "track_${track.id}"
            if (seenKeys.add(dedupKey)) {
                val contextQueue = listOf(track) + remoteAndRecent
                    .filterNot { it.id == track.id }
                    .take(15)
                tiles += CoverWallTileItem(
                    id = "wall_track_${track.id}",
                    title = track.title,
                    artworkUri = track.artworkUri,
                    fallbackStyleIndex = tiles.size,
                    track = track,
                    queue = contextQueue,
                    artistName = track.artist
                )
            }
        }

        // 3. Artistas favoritos del usuario
        artists.forEach { artist ->
            val matchingTracks = remoteAndRecent.filter {
                it.artist.contains(artist.name, ignoreCase = true)
            }
            val dedupKey = artist.avatarUrl?.takeIf { it.isNotBlank() } ?: "artist_${artist.id}"
            if (seenKeys.add(dedupKey)) {
                tiles += CoverWallTileItem(
                    id = "wall_artist_${artist.id}",
                    title = artist.name,
                    artworkUri = artist.avatarUrl ?: matchingTracks.firstOrNull()?.artworkUri,
                    fallbackStyleIndex = tiles.size,
                    track = matchingTracks.firstOrNull(),
                    queue = matchingTracks,
                    artistName = artist.name
                )
            }
        }

        return tiles.take(24)
    }

    private fun updateCoverWallInSlides(
        slides: List<HeroSlide>,
        artworkUris: List<String>,
        tiles: List<CoverWallTileItem>
    ): List<HeroSlide> {
        if (slides.isEmpty()) {
            return listOf(HeroSlide.CoverWall(artworkUris = artworkUris, tiles = tiles))
        }
        return slides.map { slide ->
            if (slide is HeroSlide.CoverWall) {
                slide.copy(artworkUris = artworkUris, tiles = tiles)
            } else {
                slide
            }
        }
    }

    private fun checkAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
