package com.example.ui.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioOutputDeviceInfo
import com.example.audio.AudioOutputMonitor
import com.example.audio.AudioOutputState
import com.example.audio.AudioSpectrumSnapshot
import com.example.audio.ZuneFftAudioProcessor
import com.example.data.local.database.FollowedArtistEntity
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.DownloadedPlaylistGroupPreference
import com.example.data.local.preferences.FavoriteArtistPreference
import com.example.data.local.preferences.ZunePreferencesDataStore
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.lyrics.LyricLine
import com.example.data.lyrics.ZuneLyricsRepository
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.example.data.remote.metadata.MetadataChartBundle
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
import com.example.di.runCatchingCancellable
import com.example.domain.model.ArtistNameNormalizer
import com.example.domain.model.Track
import com.example.playback.ZuneCastManager
import com.example.playback.ZunePlaybackCache
import com.example.playback.ZunePlayerController
import com.example.ui.collection.CollectionAlbumItem
import com.example.ui.collection.CollectionArtistSummary
import com.example.ui.collection.PlaylistOrigin
import com.example.ui.collection.buildCollectionAlbumRemovalKeys
import com.example.ui.collection.buildCollectionArtistRemovalKeys
import com.example.ui.collection.buildCollectionHistoryRemovalKey
import com.example.ui.collection.buildCollectionRemotePlaylistRemovalKeys
import com.example.ui.collection.buildPlaylistOriginTokens
import com.example.ui.collection.classifyPlaylistOrigin
import com.example.ui.collection.hasExplicitPlaylistOrigin
import com.example.ui.onboarding.CapturedGoogleSession
import com.example.ui.search.SearchArtistResult
import com.example.ui.search.SearchSourceFilter
import com.example.ui.share.ShareSheetUiState
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.text.Normalizer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import com.example.data.remote.catalog.CatalogIds
import com.example.diagnostics.ZuneDiagnosticLog
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Pestañas de categoría principales de la pantalla Home.
 */
enum class HomeTab {
    MUSIC,
    MOMENTOS,
    PODCASTS,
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
data class ZuneThemePrefs(
    val skin: com.example.ui.skins.ZuneSkin = com.example.ui.skins.ZuneSkin.CLASSIC,
    val themeMode: ZuneThemeMode = ZuneThemeMode.AMOLED,
    val accentColor: ZuneAccentColor = ZuneAccentColor.MAGENTA,
    val animationsEnabled: Boolean = true,
    val animationSpeedMultiplier: Float = 1.0f
)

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
    val playWhenReady: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: ZuneRepeatMode = ZuneRepeatMode.OFF,
    val playbackError: String? = null,
    val isRemotePlayback: Boolean = false,
    val activeOutputLabel: String? = null,
    val playbackContextType: String? = null,
    val playbackContextId: String? = null,
    val playbackContextTitle: String? = null,
    val playbackSpeed: Float = 1.0f,
    val shuffledOrderIndices: List<Int> = emptyList(),
    val podcastHasVideo: Boolean = false,
    val isPodcastVideoMode: Boolean = false,
    val podcastVideoAspectRatio: Float = 16f / 9f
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

/**
 * Estado reactivo de descarga secuencial para una playlist completa.
 */
@Immutable
data class PlaylistDownloadProgressState(
    val playlistKey: String = "",
    val playlistTitle: String = "",
    val isDownloading: Boolean = false,
    val completedCount: Int = 0,
    val totalCount: Int = 0
)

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
    val channelId: String? = null,
    val isSubscribed: Boolean? = null,
    val errorMessage: String? = null
)

/**
 * Estado unificado de la pantalla principal Zune (`HomeScreen` — Pestañas Music, Momentos, Colección y Local).
 */
@Immutable
data class HomeUiState(
    val selectedTab: HomeTab = HomeTab.MUSIC,
    val isOnline: Boolean = true,
    val hasYouTubeSession: Boolean = false,
    val isLoadingOnlineLibrary: Boolean = false,
    val heroSlides: List<HeroSlide> = listOf(HeroSlide.CoverWall()),
    val recentlyPlayed: List<Track> = emptyList(),
    val listeningHistory: List<Track> = emptyList(),
    val favoriteTracks: List<Track> = emptyList(),
    val mostPlayedTracks: List<Track> = emptyList(),
    val isLoadingMostPlayed: Boolean = true,
    val localTracks: List<Track> = emptyList(),
    val downloadedEntries: List<OfflineLibraryEntry> = emptyList(),
    val localFilter: LocalLibraryFilter = LocalLibraryFilter.ALL,
    val artists: List<HomeArtistItem> = emptyList(),
    val followedArtists: List<FollowedArtistEntity> = emptyList(),
    val onlinePlaylists: List<HybridPlaylist> = emptyList(),
    val onlineLibrarySongs: List<Track> = emptyList(),
    val onlineLikedSongs: List<Track> = emptyList(),
    val onlineHistoryTracks: List<Track> = emptyList(),
    val onlineSavedAlbums: List<ArtistAlbumItem> = emptyList(),
    val onlineSubscribedArtists: List<HomeArtistItem> = emptyList(),
    val moodMoments: List<MoodMoment> = emptyList(),
    val isLoadingMoodCategories: Boolean = false,
    val moodCategoriesError: String? = null,
    val globalChartPlaylists: List<MoodPlaylistItem> = emptyList(),
    val isLoadingGlobalCharts: Boolean = false,
    val globalChartsError: String? = null,
    val loadingMoodId: String? = null,
    val activeMoodTitle: String? = null,
    val activeMoodTracks: List<Track> = emptyList(),
    val playlists: List<HybridPlaylist> = emptyList(),
    val onlinePlaylistIds: Set<String> = emptySet(),
    val offlinePlaylistIds: Set<String> = emptySet(),
    val removedCollectionAlbumKeys: Set<String> = emptySet(),
    val removedCollectionArtistKeys: Set<String> = emptySet(),
    val removedCollectionRemotePlaylistKeys: Set<String> = emptySet(),
    val removedCollectionSongIds: Set<String> = emptySet(),
    val downloadedPlaylistGroups: List<DownloadedPlaylistGroupPreference> = emptyList(),
    val downloadingTrackIds: Set<String> = emptySet(),
    val isLoadingFeed: Boolean = true,
    val hasAudioPermission: Boolean = false,
    val searchQuery: String = "",
    val lastSubmittedSearchQuery: String = "",
    val searchFilter: SearchSourceFilter = SearchSourceFilter.SONGS,
    val isSearching: Boolean = false,
    val isLoadingSecondarySearch: Boolean = false,
    val searchFailed: Boolean = false,
    val isShowingSearchSuggestions: Boolean = false,
    val isLoadingSuggestions: Boolean = false,
    val searchSuggestionsFailed: Boolean = false,
    val searchTextSuggestions: List<String> = emptyList(),
    val searchSuggestedSong: Track? = null,
    val searchSuggestedArtists: List<SearchArtistResult> = emptyList(),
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
    /** Playlists persistidas en Room cuyo origen exclusivo es Modo Online. */
    val onlineSavedPlaylists: List<HybridPlaylist>
        get() = playlists.filter { playlist ->
            classifyPlaylistOrigin(
                playlist = playlist,
                onlinePlaylistIds = onlinePlaylistIds,
                offlinePlaylistIds = offlinePlaylistIds
            ) == PlaylistOrigin.ONLINE
        }

    /** Playlists persistidas en Room cuyo origen exclusivo es Modo Offline/Local. */
    val offlineSavedPlaylists: List<HybridPlaylist>
        get() = playlists.filter { playlist ->
            classifyPlaylistOrigin(
                playlist = playlist,
                onlinePlaylistIds = onlinePlaylistIds,
                offlinePlaylistIds = offlinePlaylistIds
            ) == PlaylistOrigin.OFFLINE
        }

    /** Playlists editables visibles para el modo activo (Online vs. Offline sin mezcla). */
    val activeModeEditablePlaylists: List<HybridPlaylist>
        get() = if (isOnline) onlineSavedPlaylists else offlineSavedPlaylists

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
 * Acción contextual de eliminación disponible **exclusivamente** al abrir el menú inferior
 * (`ZuneTrackOptionsSheet`) desde la pestaña **Colección**.
 */
@Immutable
data class CollectionTrackDeleteAction(
    val label: String,
    val dialogTitle: String,
    val dialogMessage: String,
    val confirmLabel: String,
    val onConfirm: () -> Unit
)

/**
 * Estado ligero y aislado del `ModalBottomSheet` contextual unificado de pistas,
 * desacoplado de [HomeUiState] para evitar recomposiciones en `HomeScreen`.
 */
@Immutable
data class TrackOptionsSheetUiState(
    val optionsTrack: Track? = null,
    val pendingPlaylistTrack: Track? = null,
    val collectionDeleteAction: CollectionTrackDeleteAction? = null
)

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

    /**
     * Preferencias hidratadas de UI expuestas con `WhileSubscribed(5_000L)` para detener
     * transformaciones innecesarias cuando la aplicación pasa a segundo plano.
     */
    val activeUserPreferences: StateFlow<ZuneUserPreferences> = _resolvedUserPreferences
        .filterNotNull()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = ZuneUserPreferences()
        )

    /**
     * Subconjunto mínimo de preferencias de tema/animación para evitar recomposiciones globales
     * en `ZuneTheme` al modificar ajustes de audio, letras o cuenta.
     */
    val themePrefs: StateFlow<ZuneThemePrefs> = _resolvedUserPreferences
        .filterNotNull()
        .map { prefs ->
            ZuneThemePrefs(
                skin = prefs.skin,
                themeMode = prefs.themeMode,
                accentColor = prefs.accentColor,
                animationsEnabled = prefs.animationsEnabled,
                animationSpeedMultiplier = prefs.animationSpeedMultiplier
            )
        }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = ZuneThemePrefs()
        )

    val spectrumState: StateFlow<AudioSpectrumSnapshot> = fftAudioProcessor.spectrumFlow

    val playbackPositionMs: StateFlow<Long> = playerController.playbackPositionMs

    val audioOutputState: StateFlow<AudioOutputState> = audioOutputMonitor.observeOutputState()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = AudioOutputState()
        )

    val isNetworkOnline: StateFlow<Boolean> = repository.observeNetworkOnline()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = repository.isNetworkCurrentlyOnline()
        )

    val followedArtists: StateFlow<List<FollowedArtistEntity>> = repository.observeFollowedArtists()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _uiState = MutableStateFlow(
        HomeUiState(
            isOnline = repository.isNetworkCurrentlyOnline(),
            hasAudioPermission = checkAudioPermission()
        )
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _lyricsState = MutableStateFlow(LyricsUiState())
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    private val _moodDetailState = MutableStateFlow(MoodDetailUiState())
    val moodDetailState: StateFlow<MoodDetailUiState> = _moodDetailState.asStateFlow()

    private val _moodPlaylistDetailState = MutableStateFlow(MoodPlaylistDetailUiState())
    val moodPlaylistDetailState: StateFlow<MoodPlaylistDetailUiState> = _moodPlaylistDetailState.asStateFlow()

    private val _playlistDownloadState = MutableStateFlow(PlaylistDownloadProgressState())
    val playlistDownloadState: StateFlow<PlaylistDownloadProgressState> = _playlistDownloadState.asStateFlow()

    private val _artistDetailState = MutableStateFlow(ArtistDetailUiState())
    val artistDetailState: StateFlow<ArtistDetailUiState> = _artistDetailState.asStateFlow()

    private val _trackOptionsState = MutableStateFlow(TrackOptionsSheetUiState())
    val trackOptionsState: StateFlow<TrackOptionsSheetUiState> = _trackOptionsState.asStateFlow()

    private val _shareSheetState = MutableStateFlow(ShareSheetUiState())
    val shareSheetState: StateFlow<ShareSheetUiState> = _shareSheetState.asStateFlow()

    private val searchQueryFlow = MutableStateFlow("")
    private val roomRecentHistoryFlow = MutableStateFlow<List<Track>>(emptyList())
    private val onlineAccountHistoryFlow = MutableStateFlow<List<Track>>(emptyList())
    private val onlineRecentFallbackPool = MutableStateFlow<List<Track>>(emptyList())
    private val offlineShuffledFallbackPool = MutableStateFlow<List<Track>>(emptyList())
    private val pendingUnlikedTrackKeys = ConcurrentHashMap<String, Long>()
    private val pendingLikedTrackKeys = ConcurrentHashMap<String, Long>()
    private val audioPermissionGrantedFlow = MutableStateFlow(checkAudioPermission())
    private val offlineTracksByArtistKey = MutableStateFlow<Map<String, List<Track>>>(emptyMap())
    private var lastLoadedSignature: String? = null
    private var lastSyncedAccountKey: String? = null
    private var lastRecordedPlaybackTrackId: String? = null
    private var secondaryPlayHistoryJob: Job? = null
    private var moodCategoriesJob: Job? = null
    private var globalChartsJob: Job? = null
    private var moodDetailJob: Job? = null
    private var moodPlaylistJob: Job? = null
    private var playlistDownloadJob: Job? = null
    private var activeSearchJob: Job? = null
    private val activeSearchGeneration = AtomicLong(0L)
    private var activeSuggestionsJob: Job? = null
    private val activeSuggestionsGeneration = AtomicLong(0L)
    private var triggerSecondarySearchCallback: (() -> Unit)? = null
    private var artistDetailJob: Job? = null
    private var shareLyricsJob: Job? = null
    private var songRadioJob: Job? = null
    private var artistAvatarEnrichJob: Job? = null
    private val artistDetailBackStack = ArrayDeque<ArtistDetailUiState>()

    private fun isLocalOnlyMode(
        prefs: ZuneUserPreferences = _resolvedUserPreferences.value ?: userPreferences.value,
        networkOnline: Boolean = isNetworkOnline.value
    ): Boolean {
        return prefs.isOfflineMode || !networkOnline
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

            // Mantenemos `_resolvedUserPreferences` y los registros de elementos eliminados de Colección sincronizados
            launch {
                preferencesDataStore.preferencesFlow.collectLatest { updated ->
                    _resolvedUserPreferences.value = updated
                    _uiState.update { state ->
                        if (
                            state.removedCollectionAlbumKeys == updated.removedCollectionAlbumKeys &&
                            state.removedCollectionArtistKeys == updated.removedCollectionArtistKeys &&
                            state.removedCollectionRemotePlaylistKeys == updated.removedCollectionRemotePlaylistKeys &&
                            state.removedCollectionSongIds == updated.removedCollectionSongIds &&
                            state.downloadedPlaylistGroups == updated.downloadedPlaylistGroups
                        ) {
                            state
                        } else {
                            state.copy(
                                removedCollectionAlbumKeys = updated.removedCollectionAlbumKeys,
                                removedCollectionArtistKeys = updated.removedCollectionArtistKeys,
                                removedCollectionRemotePlaylistKeys = updated.removedCollectionRemotePlaylistKeys,
                                removedCollectionSongIds = updated.removedCollectionSongIds,
                                downloadedPlaylistGroups = updated.downloadedPlaylistGroups
                            )
                        }
                    }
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
            if (!isLocalOnlyMode(initialPrefs, isNetworkOnline.value)) {
                repository.scheduleLegacyCatalogMigrationIfNeeded()
            }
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
            loadGlobalChartsPlaylists(forceRefresh = false)
            if (checkAudioPermission() && _uiState.value.localTracks.isEmpty()) {
                refreshLocalLibrary()
            }
        }
    }

    private fun observeRoomFollowedArtists() {
        viewModelScope.launch {
            repository.observeFollowedArtists().collectLatest { followed ->
                val stateBefore = _uiState.value
                if (stateBefore.followedArtists == followed) return@collectLatest
                if (stateBefore.isOnline && stateBefore.hasYouTubeSession) {
                    val cachedAvatars = runCatchingCancellable {
                        repository.getCachedArtistAvatarsMap()
                    }.getOrDefault(emptyMap())
                    _uiState.update { state ->
                        val existingAvatars = buildExistingArtistAvatarsMap(state.artists + state.onlineSubscribedArtists) + cachedAvatars
                        val refreshed = buildOnlineHomeArtists(
                            subscribedArtists = state.onlineSubscribedArtists,
                            historyTracks = (roomRecentHistoryFlow.value.filter { it.isRemote } + state.onlineHistoryTracks),
                            likedSongs = state.onlineLikedSongs,
                            librarySongs = state.onlineLibrarySongs,
                            followedArtists = followed,
                            cachedAvatars = existingAvatars
                        )
                        state.copy(
                            followedArtists = followed,
                            artists = refreshed
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(followedArtists = followed)
                    }
                    val allOffline = _uiState.value.allOfflineEntries.map { it.track }
                    val refreshed = resolveArtistsForCurrentMode(
                        allOfflineTracks = allOffline,
                        prefs = userPreferences.value,
                        recentHistory = roomRecentHistoryFlow.value.filter { it.isLocal }
                    )
                    _uiState.update { state ->
                        state.copy(artists = refreshed)
                    }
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
            (snapshot.onlineRecommendations + snapshot.recentlyPlayed)
                .filter { it.isRemote }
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
                realHistory = roomRecent.filter { it.isLocal },
                fallbackPool = offlineShuffledFallbackPool.value.ifEmpty { allOfflineTracks },
                isOfflineMode = true,
                targetSize = 15
            )
        } else {
            val cachedRemoteRecent = (
                snapshot?.recentlyPlayed.orEmpty().filter { it.isRemote } +
                    cachedOnlineRecs
                ).filterIndividualRecentTracks().distinctBy { it.id }
            repository.mergeRecentlyPlayedWithFallback(
                realHistory = roomRecent.filter { it.isRemote },
                fallbackPool = cachedRemoteRecent,
                isOfflineMode = false,
                targetSize = 15
            )
        }.filterIndividualRecentTracks().map { track ->
            if (track.id in favIds) track.copy(isFavorite = true) else track
        }

        val hydratedMostPlayed = if (localOnly) {
            (roomRecent.filter { it.isLocal } + allOfflineTracks)
                .filterIndividualRecentTracks()
                .distinctBy { it.id }
                .take(18)
        } else {
            (
                snapshot?.mostPlayedTracks.orEmpty().filter { it.isRemote } +
                    cachedOnlineRecs +
                    roomRecent.filter { it.isRemote }
                ).filterIndividualRecentTracks()
                .distinctBy { it.id }
                .take(24)
        }.map { track ->
            if (track.id in favIds) track.copy(isFavorite = true) else track
        }

        // Agrupación síncrona rápida de artistas locales (usada en modo Offline o sin sesión de YouTube Music)
        val cachedAvatars = repository.getCachedArtistAvatarsMap()
        val quickLocalArtistGroups = repository.groupLocalArtists(allOfflineTracks, roomRecent.filter { it.isLocal })
        offlineTracksByArtistKey.value = quickLocalArtistGroups.associate { group ->
            (ArtistNameNormalizer.normalizationKey(group.name) ?: group.name.trim().lowercase(Locale.ROOT)) to group.tracks
        }
        val mappedOfflineArtists = mapLocalArtistGroups(quickLocalArtistGroups, cachedAvatars)
        // Separación estricta: con sesión online se construyen desde la cuenta de YouTube Music;
        // en modo Offline o sin sesión se muestran artistas extraídos de la biblioteca local.
        val hydratedArtists = if (localOnly || !initialPrefs.hasPersistedYouTubeSession) {
            mappedOfflineArtists
        } else {
            emptyList()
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
            val suggestionSource = (cachedOnlineRecs + hydratedMostPlayed + hydratedRecent)
                .filter { it.isRemote }
                .filterIndividualRecentTracks()
                .distinctBy { it.id }
            val builtSlides = buildSlidesFromTracks(
                recent = hydratedRecent,
                local = emptyList(),
                suggestionsSource = suggestionSource,
                artists = hydratedArtists,
                favoriteGenres = initialPrefs.favoriteGenres
            )
            val snapshotWallCovers = snapshot?.coverWallArtworkUris.orEmpty()
                .filter { it.startsWith("http", ignoreCase = true) }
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

        val previewList = if (localOnly) {
            hydratedRecent.ifEmpty { allOfflineTracks }
        } else {
            hydratedRecent
        }
        if (previewList.isNotEmpty()) {
            playbackCache.seedRecentTracksIfEmpty(previewList)
            previewList.firstOrNull()?.let { lead ->
                playerController.seedInitialPreview(lead, previewList)
            }
        }

        _uiState.update { state ->
            state.copy(
                selectedTab = initialTab,
                isOnline = !localOnly,
                hasYouTubeSession = initialPrefs.hasPersistedYouTubeSession,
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
                onlinePlaylistIds = initialPrefs.onlinePlaylistIds,
                offlinePlaylistIds = initialPrefs.offlinePlaylistIds,
                removedCollectionAlbumKeys = initialPrefs.removedCollectionAlbumKeys,
                removedCollectionArtistKeys = initialPrefs.removedCollectionArtistKeys,
                removedCollectionRemotePlaylistKeys = initialPrefs.removedCollectionRemotePlaylistKeys,
                removedCollectionSongIds = initialPrefs.removedCollectionSongIds,
                downloadedPlaylistGroups = initialPrefs.downloadedPlaylistGroups,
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
        return runCatching { HomeTab.valueOf(prefs.initialHomeTab) }.getOrDefault(HomeTab.MUSIC)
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
                    .size(256)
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
                    .distinctUntilChanged(),
                isNetworkOnline
            ) { track, config, netOnline ->
                Triple(track, config.first, config.second || !netOnline)
            }.collectLatest { (track, syncedEnabled, localOnly) ->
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
                        allowNetwork = !localOnly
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
                    allowNetwork = !isLocalOnlyMode(prefs),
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
                if (isLocalOnlyMode()) {
                    val allOffline = _uiState.value.allOfflineEntries.map { it.track }
                    if (allOffline.isNotEmpty()) {
                        val refreshedArtists = resolveArtistsForCurrentMode(
                            allOfflineTracks = allOffline,
                            prefs = userPreferences.value,
                            recentHistory = cleanHistory.filter { it.isLocal }
                        )
                        _uiState.update { state -> state.copy(artists = refreshedArtists) }
                    }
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
                pruneExpiredLikeOverrides()
                val cleanFavorites = favorites
                    .filterIndividualRecentTracks()
                    .filterNot { isPendingUnliked(it) }
                val favIds = cleanFavorites.map { it.id }.toSet()
                val currentOnlineLikedIds = _uiState.value.onlineLikedSongs
                    .filterNot { isPendingUnliked(it) }
                    .map { it.id }
                    .toSet()
                val effectiveFavIds = favIds + currentOnlineLikedIds

                val activePlaybackTrack = playerController.playbackState.value.currentTrack
                if (activePlaybackTrack != null) {
                    val shouldBeFav = activePlaybackTrack.id in effectiveFavIds
                    if (activePlaybackTrack.isFavorite != shouldBeFav) {
                        playerController.updateTrackFavoriteState(activePlaybackTrack.id, shouldBeFav)
                    }
                }

                _artistDetailState.update { detail ->
                    detail.copy(
                        topTracks = detail.topTracks.map {
                            it.copy(isFavorite = it.id in effectiveFavIds)
                        }
                    )
                }
                _moodPlaylistDetailState.update { detail ->
                    detail.copy(
                        tracks = detail.tracks.map {
                            it.copy(isFavorite = it.id in effectiveFavIds)
                        }
                    )
                }
                _uiState.update { state ->
                    state.copy(
                        favoriteTracks = cleanFavorites,
                        recentlyPlayed = state.recentlyPlayed.map {
                            it.copy(isFavorite = it.id in effectiveFavIds)
                        },
                        mostPlayedTracks = state.mostPlayedTracks.map {
                            it.copy(isFavorite = it.id in effectiveFavIds)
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
                        searchSuggestedSong = state.searchSuggestedSong?.let {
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
     * Combina en tiempo real respetando separación estricta Online vs. Offline:
     * - Modo Online: exclusivamente historial online de la cuenta + historial remoto reciente +
     *   recomendaciones online de YouTube Music (cero archivos locales).
     * - Modo Offline: exclusivamente historial local en Room + pistas locales/descargadas.
     */
    private fun observeRecentlyPlayedPriority() {
        viewModelScope.launch {
            combine(
                roomRecentHistoryFlow,
                onlineAccountHistoryFlow,
                onlineRecentFallbackPool,
                offlineShuffledFallbackPool,
                combine(
                    preferencesDataStore.preferencesFlow.map { it.isOfflineMode }.distinctUntilChanged(),
                    isNetworkOnline
                ) { offlinePref, netOnline -> offlinePref || !netOnline }.distinctUntilChanged()
            ) { realHistory, onlineAcctHistory, onlineFallback, offlineFallback, localOnly ->
                if (localOnly) {
                    repository.mergeRecentlyPlayedWithFallback(
                        realHistory = realHistory.filter { it.isLocal }.filterIndividualRecentTracks(),
                        fallbackPool = offlineFallback.filter { it.isLocal }.filterIndividualRecentTracks(),
                        isOfflineMode = true,
                        targetSize = 15
                    ).filterIndividualRecentTracks()
                } else {
                    val combinedOnlineHistory = (
                        realHistory.filter { it.isRemote } + onlineAcctHistory.filter { it.isRemote }
                        ).distinctBy { it.id }
                    repository.mergeRecentlyPlayedWithFallback(
                        realHistory = combinedOnlineHistory.filterIndividualRecentTracks(),
                        fallbackPool = onlineFallback.filter { it.isRemote }.filterIndividualRecentTracks(),
                        isOfflineMode = false,
                        targetSize = 15
                    ).filterIndividualRecentTracks()
                }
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
        var lastShownPlaybackErrorKey: String? = null
        viewModelScope.launch {
            playerController.playbackState.collectLatest { playback ->
                val activeTrack = playback.currentTrack
                val trackChangedWhilePlaying =
                    activeTrack != null && playback.isPlaying && activeTrack.id != lastRecordedPlaybackTrackId
                if (trackChangedWhilePlaying) {
                    lastRecordedPlaybackTrackId = activeTrack.id
                    launch {
                        repository.recordRecentlyPlayed(activeTrack)
                    }
                }
                val errorText = playback.playbackError?.takeIf { it.isNotBlank() }
                val errorKey = if (errorText != null) "${activeTrack?.id.orEmpty()}:$errorText" else null
                val newErrorStatusMessage = if (errorKey != null && errorKey != lastShownPlaybackErrorKey) {
                    lastShownPlaybackErrorKey = errorKey
                    errorText
                } else {
                    if (errorKey == null) {
                        lastShownPlaybackErrorKey = null
                    }
                    null
                }
                _uiState.update { state ->
                    val localOnly = isLocalOnlyMode()
                    val trackMatchesMode = activeTrack != null &&
                        if (localOnly) activeTrack.isLocal else activeTrack.isRemote
                    val updatedRecent = if (trackChangedWhilePlaying && trackMatchesMode) {
                        val baseHistory = if (localOnly) {
                            roomRecentHistoryFlow.value.filter { it.isLocal }
                        } else {
                            (roomRecentHistoryFlow.value.filter { it.isRemote } +
                                onlineAccountHistoryFlow.value.filter { it.isRemote }).distinctBy { it.id }
                        }
                        repository.mergeRecentlyPlayedWithFallback(
                            realHistory = (listOf(activeTrack) + baseHistory.filterNot { it.id == activeTrack.id })
                                .filterIndividualRecentTracks(),
                            fallbackPool = state.recentlyPlayed.filterIndividualRecentTracks(),
                            isOfflineMode = localOnly,
                            targetSize = 15
                        ).filterIndividualRecentTracks()
                    } else {
                        state.recentlyPlayed
                    }
                    state.copy(
                        recentlyPlayed = updatedRecent,
                        playback = playback,
                        statusMessage = newErrorStatusMessage ?: state.statusMessage
                    )
                }
            }
        }
    }

    fun selectTab(tab: HomeTab) {
        val effectiveTab = if (
            tab == HomeTab.MOMENTOS &&
            userPreferences.value.skin == com.example.ui.skins.ZuneSkin.NOCHE_VERDE
        ) {
            HomeTab.MUSIC
        } else {
            tab
        }
        _uiState.update { it.copy(selectedTab = effectiveTab) }
        viewModelScope.launch {
            preferencesDataStore.setInitialHomeTab(effectiveTab.name)
        }
        if (effectiveTab == HomeTab.MUSIC) {
            val current = _uiState.value
            if (current.isOnline &&
                current.globalChartPlaylists.isEmpty() &&
                !current.isLoadingGlobalCharts
            ) {
                loadGlobalChartsPlaylists(forceRefresh = true)
            }
        } else if (effectiveTab == HomeTab.LOCAL && checkAudioPermission()) {
            refreshLocalLibrary()
        } else if (effectiveTab == HomeTab.MOMENTOS) {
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

        // En modo Online mantenemos el inventario local actualizado únicamente para la pestaña Local
        // sin mezclar archivos locales en Home, Momentos, Artistas > ni Colección.
        _uiState.update { state ->
            state.copy(
                localTracks = scanned,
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
            loadPersonalizedFeed(prefs, isNetworkOnline.value)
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
        if (isLocalOnlyMode()) {
            _uiState.update { state ->
                state.copy(
                    isLoadingMoodCategories = false,
                    moodCategoriesError = null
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
                    _uiState.update { state ->
                        state.copy(
                            moodMoments = categories,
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
     * Carga los elementos de "Éxitos Globales" desde el proveedor principal (YouTube Music)
     * con respaldo en la última lista persistida en DataStore.
     */
    fun loadGlobalChartsPlaylists(forceRefresh: Boolean = false) {
        val current = _uiState.value
        if (isLocalOnlyMode()) {
            globalChartsJob?.cancel()
            _uiState.update { state ->
                state.copy(
                    globalChartPlaylists = emptyList(),
                    isLoadingGlobalCharts = false,
                    globalChartsError = null
                )
            }
            return
        }
        if (!forceRefresh && (current.isLoadingGlobalCharts || current.globalChartPlaylists.isNotEmpty())) {
            return
        }

        globalChartsJob?.cancel()
        globalChartsJob = viewModelScope.launch {
            if (_uiState.value.globalChartPlaylists.isEmpty()) {
                val cachedCards = repository.getCachedGlobalHitsCards()
                if (cachedCards.isNotEmpty()) {
                    _uiState.update { state ->
                        state.copy(
                            globalChartPlaylists = cachedCards,
                            globalChartsError = null
                        )
                    }
                }
            }
            _uiState.update { state ->
                state.copy(
                    isLoadingGlobalCharts = true,
                    globalChartsError = null
                )
            }
            repository.fetchGlobalChartsPlaylists(
                limit = 25,
                forceRefresh = forceRefresh
            ).fold(
                onSuccess = { playlists ->
                    _uiState.update { state ->
                        state.copy(
                            globalChartPlaylists = playlists,
                            isLoadingGlobalCharts = false,
                            globalChartsError = null
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { state ->
                        state.copy(
                            isLoadingGlobalCharts = false,
                            globalChartsError = error.localizedMessage?.takeIf { it.isNotBlank() }
                                ?: "No se pudieron cargar las canciones de Éxitos Globales."
                        )
                    }
                }
            )
        }
    }

    // --- Estado solo en memoria exclusivo para Noche Verde (sin caché nueva en disco ni impacto en Clásico) ---
    private val _nvHomeChartBundle = MutableStateFlow(MetadataChartBundle())
    val nvHomeChartBundle: StateFlow<MetadataChartBundle> = _nvHomeChartBundle.asStateFlow()
    private var nvHomeChartJob: Job? = null
    private var hasLoadedNvHomeChart = false

    private val _nvCategoryCoverUrls = MutableStateFlow<Map<String, String>>(emptyMap())
    val nvCategoryCoverUrls: StateFlow<Map<String, String>> = _nvCategoryCoverUrls.asStateFlow()
    private val nvCategoryCoverAttempted = mutableSetOf<String>()
    private val nvUsedCategoryCoverUrls = mutableSetOf<String>()
    private val nvCategoryCoverSemaphore = Semaphore(permits = 2)

    fun ensureNocheVerdeHomeSuggestionsLoaded() {
        val current = _uiState.value
        if (isLocalOnlyMode()) {
            nvHomeChartJob?.cancel()
            return
        }
        if (current.globalChartPlaylists.isEmpty() && !current.isLoadingGlobalCharts) {
            loadGlobalChartsPlaylists(forceRefresh = false)
        }
        if (hasLoadedNvHomeChart || nvHomeChartJob?.isActive == true) {
            return
        }
        nvHomeChartJob = viewModelScope.launch {
            repository.fetchMetadataChart(limit = 20).onSuccess { bundle ->
                hasLoadedNvHomeChart = true
                _nvHomeChartBundle.value = bundle
            }
        }
    }

    fun requestNocheVerdeCategoryCover(
        mood: MoodMoment,
        reservedUrls: Set<String> = emptySet()
    ) {
        if (isLocalOnlyMode()) return
        val moodId = mood.id.trim()
        if (moodId.isEmpty() || mood.browseId.isBlank() || CatalogIds.isChartsMoodId(mood.browseId)) return
        if (!mood.primaryArtworkUri.isNullOrBlank()) return
        synchronized(nvCategoryCoverAttempted) {
            if (reservedUrls.isNotEmpty()) {
                reservedUrls.forEach { raw ->
                    normalizeCategoryCoverUrl(raw)?.let { nvUsedCategoryCoverUrls.add(it) }
                }
            }
            if (moodId in nvCategoryCoverAttempted || _nvCategoryCoverUrls.value.containsKey(moodId)) {
                return
            }
            nvCategoryCoverAttempted.add(moodId)
        }
        viewModelScope.launch(Dispatchers.IO) {
            nvCategoryCoverSemaphore.withPermit {
                val content = repository.fetchMoodCategoryPlaylists(mood).getOrNull() ?: return@withPermit
                val candidateUrls = content.sections
                    .flatMap { it.playlists }
                    .mapNotNull { it.artworkUri?.trim()?.takeIf { uri -> uri.isNotBlank() } }
                if (candidateUrls.isEmpty()) return@withPermit

                val chosenUrl = synchronized(nvCategoryCoverAttempted) {
                    val picked = candidateUrls.firstOrNull { url ->
                        val norm = normalizeCategoryCoverUrl(url)
                        norm != null && norm !in nvUsedCategoryCoverUrls
                    }
                    if (picked != null) {
                        normalizeCategoryCoverUrl(picked)?.let { nvUsedCategoryCoverUrls.add(it) }
                    }
                    picked
                }
                if (chosenUrl != null) {
                    _nvCategoryCoverUrls.update { current ->
                        if (current.containsKey(moodId)) current else current + (moodId to chosenUrl)
                    }
                }
            }
        }
    }

    private fun normalizeCategoryCoverUrl(url: String): String? {
        val clean = url.trim()
        if (clean.isEmpty()) return null
        return clean.substringBefore('?').lowercase(Locale.ROOT)
    }

    /**
     * Reproduce una pista seleccionada del carrusel «Éxitos Globales» manteniendo la lista
     * completa (hasta 25 pistas) como cola de reproducción.
     */
    fun playGlobalHitTrack(item: MoodPlaylistItem) {
        val expectedId = when {
            item.browseId.startsWith(HybridMusicRepository.CATALOG_TRACK_ITEM_PREFIX) ->
                item.browseId.removePrefix(HybridMusicRepository.CATALOG_TRACK_ITEM_PREFIX)
            else -> CatalogIds.extractLegacyTrackItemId(item.browseId)
                ?.let { "${CatalogIds.LEGACY_TRACK_PREFIX}$it" }
                ?: return
        }
        viewModelScope.launch {
            val cachedTracks = repository.getCachedGlobalHitsTracks()
            val selected = cachedTracks.firstOrNull { it.id == expectedId }
            if (selected != null) {
                playTrack(track = selected, queue = cachedTracks)
            } else {
                openMoodPlaylist(item)
            }
        }
    }

    /**
     * Abre la vista completa de "Éxitos Globales" con todas las listas oficiales disponibles.
     */
    fun openGlobalChartsCatalog() {
        val existingMood = _uiState.value.moodMoments.firstOrNull {
            CatalogIds.isChartsMoodId(it.browseId)
        }
        val targetMood = existingMood ?: MoodMoment(
            id = "catalog_mood_global_charts",
            title = "Éxitos Globales",
            ytMusicQuery = "Top Hits",
            pastelLightHex = 0xFFFCEEF5,
            pastelDarkHex = 0xFF2D1A26,
            primaryStyleIndex = 0,
            secondaryStyleIndex = 1,
            primaryArtworkUri = _uiState.value.globalChartPlaylists.firstOrNull()?.artworkUri,
            secondaryArtworkUri = _uiState.value.globalChartPlaylists.getOrNull(1)?.artworkUri,
            browseId = CatalogIds.MOOD_CHARTS_BROWSE_ID,
            params = "",
            sectionTitle = "Éxitos Globales",
            stripeColorArgb = 0xFFEC008CL
        )
        openMoodCategory(targetMood)
    }

    /**
     * Abre la pantalla de detalle de un estado de ánimo seleccionado y consulta en YouTube Music
     * todas las playlists oficiales, mezclas curadas y selecciones asociadas a ese momento.
     */
    fun openMoodCategory(mood: MoodMoment) {
        if (isLocalOnlyMode()) {
            _moodDetailState.value = MoodDetailUiState(
                mood = mood,
                title = mood.title,
                isLoading = false,
                sections = emptyList(),
                errorMessage = "Sin conexión activa. Conéctate a internet para explorar playlists online de ${mood.title}."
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

        if (isLocalOnlyMode()) {
            val offlinePool = _uiState.value.allOfflineEntries.map { it.track }
            val localTracksOnly = localSavedCopy?.tracks?.mapNotNull { savedTrack ->
                if (savedTrack.isLocal) {
                    savedTrack
                } else {
                    val targetSig = repository.buildTrackMatchSignature(savedTrack.title, savedTrack.artist)
                    if (targetSig.isEmpty()) {
                        null
                    } else {
                        offlinePool.firstOrNull { localCandidate ->
                            repository.buildTrackMatchSignature(localCandidate.title, localCandidate.artist) == targetSig
                        }?.let { matchedLocal ->
                            matchedLocal.copy(
                                artworkUri = savedTrack.artworkUri?.takeIf { it.isNotBlank() } ?: matchedLocal.artworkUri
                            )
                        }
                    }
                }
            }.orEmpty().distinctBy { it.id }

            if (localSavedCopy != null && localTracksOnly.isNotEmpty()) {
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
                    tracks = localTracksOnly,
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
                errorMessage = "Sin conexión activa. Conéctate a internet para abrir esta playlist."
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
                preferencesDataStore.unregisterPlaylistOrigin(
                    playlistId = existingMatch.id,
                    sourceBrowseId = sourceIdToDelete
                )
                val removedTokens = buildPlaylistOriginTokens(existingMatch) + buildSet {
                    sourceIdToDelete?.trim()?.takeIf { it.isNotEmpty() }?.let { add("browse:$it") }
                }
                _uiState.update { state ->
                    state.copy(
                        onlinePlaylistIds = state.onlinePlaylistIds - removedTokens,
                        offlinePlaylistIds = state.offlinePlaylistIds - removedTokens,
                        statusMessage = "Playlist \"$title\" quitada de tu biblioteca"
                    )
                }
            } else {
                val prefs = userPreferences.value
                val sourceBrowseId = currentBrowseId
                    .takeIf { it.isNotEmpty() && !it.startsWith(LOCAL_PLAYLIST_BROWSE_PREFIX) }
                    .orEmpty()
                val isOnlineOrigin = !prefs.isOfflineMode && (
                    _uiState.value.isOnline ||
                        sourceBrowseId.isNotEmpty() ||
                        detailState.tracks.any { it.isRemote }
                    )
                val fallbackProviderLabel = "YouTube Music"
                val description = detailState.subtitle.trim().ifBlank {
                    playlistItem?.sectionTitle?.trim().orEmpty().ifBlank { fallbackProviderLabel }
                }
                val savedId = repository.savePlaylistToLibrary(
                    sourceBrowseId = sourceBrowseId,
                    title = title,
                    description = description,
                    coverArtworkUri = detailState.artworkUri ?: playlistItem?.artworkUri,
                    tracks = detailState.tracks
                )
                preferencesDataStore.registerPlaylistOrigin(
                    playlistId = savedId,
                    isOnlineOrigin = isOnlineOrigin,
                    sourceBrowseId = sourceBrowseId.takeIf { it.isNotEmpty() }
                )
                val addedTokens = buildSet {
                    if (savedId > 0L) add(savedId.toString())
                    if (sourceBrowseId.isNotEmpty()) add("browse:$sourceBrowseId")
                }
                if (currentBrowseId.startsWith(LOCAL_PLAYLIST_BROWSE_PREFIX)) {
                    _moodPlaylistDetailState.update { current ->
                        current.copy(
                            playlist = current.playlist?.copy(
                                browseId = "$LOCAL_PLAYLIST_BROWSE_PREFIX$savedId"
                            )
                        )
                    }
                }
                _uiState.update { state ->
                    state.copy(
                        onlinePlaylistIds = if (isOnlineOrigin) {
                            state.onlinePlaylistIds + addedTokens
                        } else {
                            state.onlinePlaylistIds - addedTokens
                        },
                        offlinePlaylistIds = if (isOnlineOrigin) {
                            state.offlinePlaylistIds - addedTokens
                        } else {
                            state.offlinePlaylistIds + addedTokens
                        },
                        statusMessage = "Playlist \"$title\" guardada en tu biblioteca"
                    )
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
     * Alterna el seguimiento de un artista de forma híbrida (local-first en Room + sincronización
     * opcional en YouTube Music):
     * - Actualiza la UI y `followed_artists` al instante (optimista y persistente).
     * - Funciona sin errores tanto sin sesión de YouTube Music, en modo offline o con artistas de catálogo.
     * - Si hay sesión activa online, resuelve el `channelId` (`UC...`) cuando haga falta, lo guarda
     *   en Room y sincroniza `subscription/subscribe` / `unsubscribe` tolerando fallos de red/API.
     */
    fun toggleFollowArtist(
        artistId: String,
        name: String,
        thumbnailUrl: String?,
        browseId: String?
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val prefs = userPreferences.value
        val detailState = _artistDetailState.value
        val previousLocalFollowed = _uiState.value.followedArtists
        val previousSubscribed = _uiState.value.onlineSubscribedArtists

        val cleanBrowseId = browseId?.trim()?.removePrefix("MPLA")?.takeIf { it.isNotBlank() }
        val cleanArtistId = artistId.trim().removePrefix("MPLA").takeIf { it.isNotBlank() }
        val matchingLocalEntry = previousLocalFollowed.firstOrNull { entry ->
            (cleanArtistId != null && entry.artistId.removePrefix("MPLA").equals(cleanArtistId, ignoreCase = true)) ||
                (cleanBrowseId != null && entry.browseId?.removePrefix("MPLA")?.equals(cleanBrowseId, ignoreCase = true) == true) ||
                entry.name.trim().equals(cleanName, ignoreCase = true)
        }

        val knownChannelId = listOfNotNull(
            detailState.channelId?.takeIf { it.isNotBlank() },
            cleanBrowseId,
            cleanArtistId,
            matchingLocalEntry?.browseId?.takeIf { it.isNotBlank() }
        ).map { it.removePrefix("MPLA") }
            .firstOrNull { it.startsWith("UC", ignoreCase = true) }

        val effectiveLocalId = knownChannelId
            ?: cleanBrowseId
            ?: cleanArtistId
            ?: matchingLocalEntry?.artistId
            ?: "artist_${cleanName.lowercase(Locale.ROOT)}"

        val effectiveAvatar = thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: detailState.avatarUrl?.takeIf { it.isNotBlank() }
            ?: matchingLocalEntry?.thumbnailUrl

        val alreadyFollowed = matchingLocalEntry != null ||
            previousSubscribed.any { item ->
                val itemId = item.id.removePrefix("MPLA")
                (knownChannelId != null && itemId.equals(knownChannelId, ignoreCase = true)) ||
                    (cleanBrowseId != null && itemId.equals(cleanBrowseId, ignoreCase = true)) ||
                    item.name.trim().equals(cleanName, ignoreCase = true)
            } ||
            (detailState.name.equals(cleanName, ignoreCase = true) && detailState.isSubscribed == true)
        val nextFollowed = !alreadyFollowed

        val optimisticLocalFollowed = if (nextFollowed) {
            val newEntity = FollowedArtistEntity(
                artistId = matchingLocalEntry?.artistId ?: effectiveLocalId,
                name = cleanName,
                thumbnailUrl = effectiveAvatar,
                browseId = knownChannelId ?: cleanBrowseId ?: matchingLocalEntry?.browseId,
                followedAt = matchingLocalEntry?.followedAt ?: System.currentTimeMillis()
            )
            listOf(newEntity) + previousLocalFollowed.filterNot { entry ->
                entry.artistId.equals(newEntity.artistId, ignoreCase = true) ||
                    entry.name.trim().equals(cleanName, ignoreCase = true)
            }
        } else {
            previousLocalFollowed.filterNot { entry ->
                entry.artistId.removePrefix("MPLA").equals(effectiveLocalId, ignoreCase = true) ||
                    (knownChannelId != null && entry.browseId?.removePrefix("MPLA")?.equals(knownChannelId, ignoreCase = true) == true) ||
                    entry.name.trim().equals(cleanName, ignoreCase = true)
            }
        }

        val optimisticOnlineList = if (nextFollowed) {
            val accents = listOf(0xFFEC008C, 0xFF3949AB, 0xFFF7941D, 0xFF00695C, 0xFF5E35B1, 0xFFD81B60)
            val newArtist = HomeArtistItem(
                id = knownChannelId ?: effectiveLocalId,
                name = cleanName,
                genre = detailState.subtitle.ifBlank { "Artista" },
                avatarUrl = effectiveAvatar,
                accentHex = accents[previousSubscribed.size % accents.size]
            )
            listOf(newArtist) + previousSubscribed.filterNot { item ->
                val itemId = item.id.removePrefix("MPLA")
                (knownChannelId != null && itemId.equals(knownChannelId, ignoreCase = true)) ||
                    item.name.trim().equals(cleanName, ignoreCase = true)
            }
        } else {
            previousSubscribed.filterNot { item ->
                val itemId = item.id.removePrefix("MPLA")
                (knownChannelId != null && itemId.equals(knownChannelId, ignoreCase = true)) ||
                    (cleanBrowseId != null && itemId.equals(cleanBrowseId, ignoreCase = true)) ||
                    item.name.trim().equals(cleanName, ignoreCase = true)
            }
        }

        _artistDetailState.update { current ->
            if (current.name.equals(cleanName, ignoreCase = true) ||
                (knownChannelId != null && current.channelId?.removePrefix("MPLA")?.equals(knownChannelId, ignoreCase = true) == true)
            ) {
                current.copy(
                    channelId = knownChannelId ?: current.channelId,
                    isSubscribed = nextFollowed
                )
            } else {
                current
            }
        }
        _uiState.update { state ->
            state.copy(
                followedArtists = optimisticLocalFollowed,
                onlineSubscribedArtists = if (state.isOnline && prefs.hasPersistedYouTubeSession) {
                    optimisticOnlineList
                } else {
                    state.onlineSubscribedArtists
                },
                artists = if (state.isOnline && prefs.hasPersistedYouTubeSession) {
                    optimisticOnlineList
                } else {
                    state.artists
                },
                statusMessage = if (nextFollowed) {
                    "Siguiendo a $cleanName"
                } else {
                    "Dejaste de seguir a $cleanName"
                }
            )
        }

        viewModelScope.launch {
            if (nextFollowed) {
                val restoreKeys = buildCollectionArtistRemovalKeys(
                    artistId = effectiveLocalId,
                    artistName = cleanName
                )
                preferencesDataStore.unmarkCollectionArtistRemoved(restoreKeys)
            }
            // Persistencia local garantizada primero (sin errores para modo sin sesión/offline)
            runCatching {
                repository.setArtistFollowed(
                    artistId = effectiveLocalId,
                    name = cleanName,
                    thumbnailUrl = effectiveAvatar,
                    browseId = knownChannelId ?: cleanBrowseId ?: matchingLocalEntry?.browseId,
                    followed = nextFollowed
                )
            }.onFailure { localErr ->
                Log.w("ZuneFollow", "Error al guardar seguimiento local de $cleanName", localErr)
            }

            // Sincronización opcional con YouTube Music solo si hay red y sesión vinculada
            if (isLocalOnlyMode(prefs) || !prefs.hasPersistedYouTubeSession) {
                return@launch
            }

            val resolvedChannelId = knownChannelId ?: runCatching {
                repository.resolveYouTubeArtistChannelId(cleanName)
            }.getOrNull()

            if (resolvedChannelId.isNullOrBlank()) {
                return@launch
            }

            if (resolvedChannelId != knownChannelId) {
                if (nextFollowed) {
                    runCatching {
                        repository.updateFollowedArtistChannelId(
                            artistId = effectiveLocalId,
                            name = cleanName,
                            channelId = resolvedChannelId
                        )
                    }
                }
                _artistDetailState.update { current ->
                    if (current.name.equals(cleanName, ignoreCase = true)) {
                        current.copy(channelId = resolvedChannelId)
                    } else {
                        current
                    }
                }
            }

            val result = repository.setOnlineArtistSubscription(
                channelId = resolvedChannelId,
                subscribe = nextFollowed
            )
            result.fold(
                onSuccess = {
                    val refreshedRemote = repository.fetchOnlineSubscribedArtists(limit = 80).getOrNull()
                    if (refreshedRemote != null) {
                        val refreshedMapped = mapRemoteSubscribedArtists(refreshedRemote)
                        val ensuredList = if (nextFollowed && refreshedMapped.none {
                                it.id.removePrefix("MPLA").equals(resolvedChannelId, ignoreCase = true) ||
                                    it.name.trim().equals(cleanName, ignoreCase = true)
                            }
                        ) {
                            (optimisticOnlineList.take(1) + refreshedMapped).distinctBy { it.id }
                        } else if (!nextFollowed) {
                            refreshedMapped.filterNot {
                                it.id.removePrefix("MPLA").equals(resolvedChannelId, ignoreCase = true) ||
                                    it.name.trim().equals(cleanName, ignoreCase = true)
                            }
                        } else {
                            refreshedMapped
                        }
                        _uiState.update { state ->
                            state.copy(
                                onlineSubscribedArtists = ensuredList,
                                artists = if (state.isOnline) ensuredList else state.artists
                            )
                        }
                    }
                },
                onFailure = { remoteErr ->
                    // Tolerancia total a fallos de red/HTTP (400/401/403): se mantiene el estado local
                    Log.w(
                        "ZuneFollow",
                        "No se pudo sincronizar suscripción de '$cleanName' ($resolvedChannelId) en YouTube Music; se conserva el estado local: ${remoteErr.message}"
                    )
                }
            )
        }
    }

    /**
     * Abre la pantalla editorial de detalle de un perfil de artista:
     * - En modo Online: carga exclusivamente datos oficiales de YouTube Music (sin mezclar pistas locales).
     * - En modo Offline: carga exclusivamente canciones y álbumes extraídos de archivos locales/descargados.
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
        val localOnly = isLocalOnlyMode()

        val matchingLocalFollow = _uiState.value.followedArtists.firstOrNull { entry ->
            entry.artistId.removePrefix("MPLA").equals(artist.browseId.removePrefix("MPLA"), ignoreCase = true) ||
                (entry.browseId != null && entry.browseId.removePrefix("MPLA").equals(artist.browseId.removePrefix("MPLA"), ignoreCase = true)) ||
                entry.name.trim().equals(artist.name.trim(), ignoreCase = true)
        }
        val cachedLocalChannelId = matchingLocalFollow?.browseId
            ?.removePrefix("MPLA")
            ?.takeIf { it.startsWith("UC", ignoreCase = true) }

        if (localOnly) {
            val localMatches = findLocalTracksForArtist(artist.name).map { track ->
                if (track.id in favoriteIds) track.copy(isFavorite = true) else track
            }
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
                ?: matchingLocalFollow?.thumbnailUrl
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
                    "Sin conexión activa. No hay canciones locales de ${artist.name}."
                } else {
                    null
                },
                channelId = cachedLocalChannelId,
                isSubscribed = matchingLocalFollow != null
            )
            return
        }

        val alreadyInOnlineList = _uiState.value.onlineSubscribedArtists.any { item ->
            item.id.removePrefix("MPLA").equals(artist.browseId.removePrefix("MPLA"), ignoreCase = true) ||
                item.name.trim().equals(artist.name.trim(), ignoreCase = true)
        }
        val alreadyFollowed = matchingLocalFollow != null || alreadyInOnlineList

        _artistDetailState.value = ArtistDetailUiState(
            artist = artist,
            name = artist.name,
            subtitle = artist.subtitle.ifBlank { "Artista" },
            avatarUrl = artist.avatarUrl ?: matchingLocalFollow?.thumbnailUrl,
            heroBannerUrl = artist.avatarUrl ?: matchingLocalFollow?.thumbnailUrl,
            isLoading = true,
            topTracks = emptyList(),
            albums = emptyList(),
            relatedArtists = emptyList(),
            playlists = emptyList(),
            errorMessage = null,
            channelId = artist.browseId.removePrefix("MPLA").takeIf { it.startsWith("UC", ignoreCase = true) }
                ?: cachedLocalChannelId,
            isSubscribed = alreadyFollowed
        )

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
                    val remoteTracks = detail.topTracks
                        .filter { it.isRemote }
                        .map { track ->
                            if (track.id in currentFavIds) track.copy(isFavorite = true) else track
                        }
                        .distinctBy { it.id }

                    val mappedAlbums = detail.albums.map { remoteAlbum ->
                        ArtistAlbumItem(
                            browseId = remoteAlbum.browseId,
                            title = remoteAlbum.title,
                            year = remoteAlbum.year,
                            subtitle = remoteAlbum.subtitle,
                            artworkUri = remoteAlbum.artworkUri
                        )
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
                        ?: remoteTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                    val resolvedBanner = detail.heroBannerUrl ?: resolvedAvatar
                    val resolvedChannelId = detail.channelId?.removePrefix("MPLA")
                        ?: detail.browseId.removePrefix("MPLA").takeIf { it.startsWith("UC", ignoreCase = true) }
                        ?: artist.browseId.removePrefix("MPLA").takeIf { it.startsWith("UC", ignoreCase = true) }
                        ?: cachedLocalChannelId
                    val isLocallyFollowed = _uiState.value.followedArtists.any { entry ->
                        (resolvedChannelId != null && entry.browseId?.removePrefix("MPLA")?.equals(resolvedChannelId, ignoreCase = true) == true) ||
                            entry.artistId.removePrefix("MPLA").equals(artist.browseId.removePrefix("MPLA"), ignoreCase = true) ||
                            entry.name.trim().equals(detail.name.trim(), ignoreCase = true)
                    }
                    val resolvedIsSubscribed = (detail.isSubscribed == true) || isLocallyFollowed || _uiState.value.onlineSubscribedArtists.any { item ->
                        (resolvedChannelId != null && item.id.removePrefix("MPLA").equals(resolvedChannelId, ignoreCase = true)) ||
                            item.name.trim().equals(detail.name.trim(), ignoreCase = true)
                    }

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
                        topTracks = remoteTracks,
                        albums = mappedAlbums,
                        relatedArtists = mappedRelatedArtists,
                        playlists = mappedPlaylists,
                        errorMessage = if (remoteTracks.isEmpty() && mappedAlbums.isEmpty()) {
                            "No se encontraron canciones oficiales disponibles para ${detail.name}."
                        } else {
                            null
                        },
                        channelId = resolvedChannelId,
                        isSubscribed = resolvedIsSubscribed
                    )

                    if (detail.isSubscribed == true && userPreferences.value.hasPersistedYouTubeSession && !resolvedChannelId.isNullOrBlank()) {
                        _uiState.update { state ->
                            val exists = state.onlineSubscribedArtists.any { item ->
                                item.id.removePrefix("MPLA").equals(resolvedChannelId, ignoreCase = true) ||
                                    item.name.trim().equals(detail.name.trim(), ignoreCase = true)
                            }
                            if (exists) {
                                state
                            } else {
                                val updated = listOf(
                                    HomeArtistItem(
                                        id = resolvedChannelId,
                                        name = detail.name,
                                        genre = detail.subtitle.ifBlank { "YouTube Music" },
                                        avatarUrl = resolvedAvatar
                                    )
                                ) + state.onlineSubscribedArtists
                                state.copy(
                                    onlineSubscribedArtists = updated,
                                    artists = if (state.isOnline) updated else state.artists
                                )
                            }
                        }
                    }
                },
                onFailure = { error ->
                    _artistDetailState.value = ArtistDetailUiState(
                        artist = artist,
                        name = artist.name,
                        subtitle = artist.subtitle.ifBlank { "Artista" },
                        avatarUrl = artist.avatarUrl,
                        heroBannerUrl = artist.avatarUrl,
                        isLoading = false,
                        topTracks = emptyList(),
                        albums = emptyList(),
                        relatedArtists = emptyList(),
                        playlists = emptyList(),
                        errorMessage = error.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "No se pudo cargar el perfil online de ${artist.name}. Revisa tu conexión.",
                        channelId = artist.browseId.removePrefix("MPLA").takeIf { it.startsWith("UC", ignoreCase = true) }
                            ?: cachedLocalChannelId,
                        isSubscribed = alreadyFollowed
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

    /**
     * Abre un álbum guardado de YouTube Music (`MPREb...`) desde `Colección -> Álbumes` en la
     * vista de detalle de canciones/playlist (`MoodPlaylistDetailScreen`).
     */
    fun openOnlineAlbum(
        browseId: String,
        title: String,
        artistName: String,
        artworkUri: String?
    ) {
        if (browseId.isBlank()) return
        openMoodPlaylist(
            MoodPlaylistItem(
                browseId = browseId,
                title = title,
                subtitle = artistName.ifBlank { "Álbum · YouTube Music" },
                artworkUri = artworkUri,
                sectionTitle = artistName.ifBlank { "Álbumes" }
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
            val isOnlineOrigin = !isLocalOnlyMode(prefs)
            val createdId = repository.createHybridPlaylist(
                name = cleanName,
                description = description,
                accountKey = com.example.data.local.database.ZuneDatabase.SHARED_ACCOUNT_KEY,
                isSignedInAccount = false,
                initialTracks = selectedTracks
            )
            preferencesDataStore.registerPlaylistOrigin(
                playlistId = createdId,
                isOnlineOrigin = isOnlineOrigin
            )
            val token = createdId.toString()
            _uiState.update { state ->
                state.copy(
                    onlinePlaylistIds = if (isOnlineOrigin) {
                        state.onlinePlaylistIds + token
                    } else {
                        state.onlinePlaylistIds - token
                    },
                    offlinePlaylistIds = if (isOnlineOrigin) {
                        state.offlinePlaylistIds - token
                    } else {
                        state.offlinePlaylistIds + token
                    },
                    statusMessage = "Playlist \"$cleanName\" guardada en tu colección"
                )
            }
        }
    }

    fun addTrackToPlaylist(playlist: HybridPlaylist, track: Track) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(playlist.id, track)
            val currentState = _uiState.value
            if (
                playlist.id > 0L &&
                !hasExplicitPlaylistOrigin(
                    playlist = playlist,
                    onlinePlaylistIds = currentState.onlinePlaylistIds,
                    offlinePlaylistIds = currentState.offlinePlaylistIds
                )
            ) {
                val isOnlineOrigin = !isLocalOnlyMode() || track.isRemote
                preferencesDataStore.registerPlaylistOrigin(
                    playlistId = playlist.id,
                    isOnlineOrigin = isOnlineOrigin,
                    sourceBrowseId = playlist.sourceBrowseId
                )
            }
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

    fun updatePlaylistDetails(
        playlist: HybridPlaylist,
        name: String,
        description: String
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || playlist.id <= 0L) return
        val cleanDescription = description.trim()
        viewModelScope.launch {
            repository.updatePlaylistDetails(
                playlistId = playlist.id,
                name = cleanName,
                description = cleanDescription,
                isSyncedWithAccount = playlist.isSyncedWithAccount
            )
            _uiState.update { state ->
                state.copy(
                    onlinePlaylists = state.onlinePlaylists.map { candidate ->
                        if (candidate.id == playlist.id) {
                            candidate.copy(
                                name = cleanName,
                                description = cleanDescription,
                                updatedAtEpochMs = System.currentTimeMillis()
                            )
                        } else {
                            candidate
                        }
                    },
                    statusMessage = "Lista \"$cleanName\" actualizada"
                )
            }
        }
    }

    fun deletePlaylist(playlist: HybridPlaylist) {
        viewModelScope.launch {
            if (playlist.id > 0L) {
                repository.deletePlaylist(playlist.id)
                preferencesDataStore.unregisterPlaylistOrigin(
                    playlistId = playlist.id,
                    sourceBrowseId = playlist.sourceBrowseId
                )
            }
            val remoteKeys = buildCollectionRemotePlaylistRemovalKeys(playlist)
            if (playlist.id <= 0L || !playlist.sourceBrowseId.isNullOrBlank()) {
                preferencesDataStore.markCollectionRemotePlaylistRemoved(remoteKeys)
            }
            preferencesDataStore.removeDownloadedPlaylistGroup(
                playlistKey = playlist.sourceBrowseId,
                playlistTitle = playlist.name
            )
            val removedTokens = buildPlaylistOriginTokens(playlist)
            _uiState.update { state ->
                state.copy(
                    onlinePlaylists = state.onlinePlaylists.filterNot { candidate ->
                        candidate.id == playlist.id ||
                            (remoteKeys.isNotEmpty() && buildCollectionRemotePlaylistRemovalKeys(candidate).any { it in remoteKeys })
                    },
                    onlinePlaylistIds = state.onlinePlaylistIds - removedTokens,
                    offlinePlaylistIds = state.offlinePlaylistIds - removedTokens,
                    removedCollectionRemotePlaylistKeys = if (playlist.id <= 0L || !playlist.sourceBrowseId.isNullOrBlank()) {
                        state.removedCollectionRemotePlaylistKeys + remoteKeys
                    } else {
                        state.removedCollectionRemotePlaylistKeys
                    },
                    statusMessage = "Playlist \"${playlist.name}\" eliminada de la colección"
                )
            }
        }
    }

    /**
     * Quita una pista de "Tus me gusta" (favoritos en Room y colección online) desde Colección.
     */
    fun removeTrackFromLikedCollection(track: Track) {
        val trackId = track.id
        if (trackId.isBlank()) return
        markTrackPendingFavoriteState(trackId = trackId, videoId = track.videoId, liked = false)
        playerController.updateTrackFavoriteState(trackId, false)
        val prefs = userPreferences.value
        viewModelScope.launch {
            repository.setTrackFavorite(track, false)
            if (track.isRemote && !isLocalOnlyMode(prefs) && prefs.hasPersistedYouTubeSession) {
                repository.syncTrackLikeWithYouTubeMusic(track = track, liked = false)
                    .onFailure { remoteErr ->
                        Log.w(
                            "ZuneLikeSync",
                            "No se pudo quitar Me gusta en YouTube Music para '${track.title}'; se conserva estado local: ${remoteErr.message}"
                        )
                    }
            }
        }
        _artistDetailState.update { detail ->
            detail.copy(
                topTracks = detail.topTracks.map {
                    if (it.id == trackId) it.copy(isFavorite = false) else it
                }
            )
        }
        _moodPlaylistDetailState.update { detail ->
            detail.copy(
                tracks = detail.tracks.map {
                    if (it.id == trackId) it.copy(isFavorite = false) else it
                }
            )
        }
        _uiState.update { state ->
            state.copy(
                favoriteTracks = state.favoriteTracks.filterNot { it.id == trackId },
                onlineLikedSongs = state.onlineLikedSongs.filterNot { it.id == trackId },
                onlineLibrarySongs = state.onlineLibrarySongs.map {
                    if (it.id == trackId) it.copy(isFavorite = false) else it
                },
                onlineHistoryTracks = state.onlineHistoryTracks.map {
                    if (it.id == trackId) it.copy(isFavorite = false) else it
                },
                listeningHistory = state.listeningHistory.map {
                    if (it.id == trackId) it.copy(isFavorite = false) else it
                },
                recentlyPlayed = state.recentlyPlayed.map {
                    if (it.id == trackId) it.copy(isFavorite = false) else it
                },
                localTracks = state.localTracks.map {
                    if (it.id == trackId) it.copy(isFavorite = false) else it
                },
                downloadedEntries = state.downloadedEntries.map { entry ->
                    if (entry.track.id == trackId) entry.copy(track = entry.track.copy(isFavorite = false)) else entry
                },
                statusMessage = "\"${track.title}\" eliminada de Tus \"me gusta\""
            ).withRecomputedOfflineEntries()
        }
    }

    /**
     * Quita una pista de las vistas de Canciones, Añadido recientemente o Historial en Colección.
     */
    fun removeTrackFromCollectionLibrary(
        track: Track,
        isHistoryCategory: Boolean = false
    ) {
        val trackId = track.id
        if (trackId.isBlank()) return
        viewModelScope.launch {
            if (isHistoryCategory) {
                val historyKey = buildCollectionHistoryRemovalKey(trackId)
                preferencesDataStore.markCollectionSongRemoved(historyKey)
                _uiState.update { state ->
                    state.copy(
                        onlineHistoryTracks = state.onlineHistoryTracks.filterNot { it.id == trackId },
                        listeningHistory = state.listeningHistory.filterNot { it.id == trackId },
                        removedCollectionSongIds = state.removedCollectionSongIds + historyKey,
                        statusMessage = "\"${track.title}\" eliminada del historial"
                    )
                }
            } else {
                val matchedDownload = _uiState.value.downloadedEntries.firstOrNull { entry ->
                    entry.track.id == trackId ||
                        (!track.videoId.isNullOrBlank() && entry.track.videoId == track.videoId)
                }
                if (matchedDownload != null) {
                    repository.deleteDownloadedTrack(matchedDownload.track.id)
                }
                preferencesDataStore.markCollectionSongRemoved(trackId)
                _uiState.update { state ->
                    state.copy(
                        onlineLibrarySongs = state.onlineLibrarySongs.filterNot { it.id == trackId },
                        downloadedEntries = if (matchedDownload != null) {
                            state.downloadedEntries.filterNot { it.track.id == matchedDownload.track.id }
                        } else {
                            state.downloadedEntries
                        },
                        removedCollectionSongIds = state.removedCollectionSongIds + trackId,
                        statusMessage = "\"${track.title}\" eliminada de la colección"
                    ).withRecomputedOfflineEntries()
                }
            }
        }
    }

    /**
     * Quita un álbum guardado de la pestaña Colección (tanto en modo Online como Offline).
     */
    fun removeAlbumFromCollection(album: CollectionAlbumItem) {
        val keys = buildCollectionAlbumRemovalKeys(album)
        if (keys.isEmpty()) return
        viewModelScope.launch {
            preferencesDataStore.markCollectionAlbumRemoved(keys)
            _uiState.update { state ->
                val filteredSavedAlbums = state.onlineSavedAlbums.filterNot { saved ->
                    val savedBrowse = saved.browseId.trim().lowercase(Locale.ROOT)
                    val savedTitle = saved.title.trim().lowercase(Locale.ROOT)
                    (savedBrowse.isNotEmpty() && "browse:$savedBrowse" in keys) ||
                        (savedTitle.isNotEmpty() && "title:$savedTitle" in keys)
                }
                state.copy(
                    onlineSavedAlbums = filteredSavedAlbums,
                    removedCollectionAlbumKeys = state.removedCollectionAlbumKeys + keys,
                    statusMessage = "Álbum \"${album.title}\" quitado de la colección"
                )
            }
        }
    }

    /**
     * Quita un artista guardado/seguido de la pestaña Colección (en Room, cuenta YouTube Music
     * online y caché local de Colección).
     */
    fun removeArtistFromCollection(artist: CollectionArtistSummary) {
        val cleanName = artist.name.trim()
        val keys = buildCollectionArtistRemovalKeys(artist)
        if (keys.isEmpty()) return

        val candidateChannelId = artist.id.trim().removePrefix("MPLA")
        val shouldSyncUnsubscribeOnline = _uiState.value.isOnline &&
            userPreferences.value.hasPersistedYouTubeSession &&
            candidateChannelId.startsWith("UC", ignoreCase = true)

        _artistDetailState.update { detail ->
            if (
                detail.name.trim().equals(cleanName, ignoreCase = true) ||
                detail.channelId?.removePrefix("MPLA")?.equals(candidateChannelId, ignoreCase = true) == true
            ) {
                detail.copy(isSubscribed = false)
            } else {
                detail
            }
        }

        _uiState.update { state ->
            val filteredOnlineArtists = state.onlineSubscribedArtists.filterNot { entry ->
                buildCollectionArtistRemovalKeys(entry.id, entry.name).any { it in keys }
            }
            val filteredFollowedArtists = state.followedArtists.filterNot { entry ->
                buildCollectionArtistRemovalKeys(entry.artistId, entry.name).any { it in keys }
            }
            state.copy(
                followedArtists = filteredFollowedArtists,
                onlineSubscribedArtists = filteredOnlineArtists,
                artists = if (state.isOnline) filteredOnlineArtists else state.artists,
                removedCollectionArtistKeys = state.removedCollectionArtistKeys + keys,
                statusMessage = "Artista \"$cleanName\" quitado de la colección"
            )
        }

        viewModelScope.launch {
            preferencesDataStore.markCollectionArtistRemoved(keys)
            repository.unfollowArtistIfPresent(
                artistId = artist.id,
                name = cleanName,
                browseId = candidateChannelId.takeIf { it.startsWith("UC", ignoreCase = true) }
            )
            if (shouldSyncUnsubscribeOnline) {
                runCatching {
                    repository.setOnlineArtistSubscription(
                        channelId = candidateChannelId,
                        subscribe = false
                    )
                }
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

    /**
     * Cancela de inmediato la descarga masiva de playlist en curso, deteniendo el [Job] activo
     * y restaurando el botón al estado listo/parcial conservando las canciones ya descargadas.
     */
    fun cancelPlaylistDownload() {
        val activeJob = playlistDownloadJob
        val currentProgress = _playlistDownloadState.value
        if (activeJob?.isActive != true && !currentProgress.isDownloading) return

        playlistDownloadJob = null
        activeJob?.cancel(CancellationException("Descarga masiva cancelada por el usuario"))

        val savedCount = currentProgress.completedCount
        val titleSuffix = currentProgress.playlistTitle
            .takeIf { it.isNotBlank() }
            ?.let { " de \"$it\"" }
            .orEmpty()
        val statusText = if (savedCount > 0) {
            val label = if (savedCount == 1) "1 canción descargada" else "$savedCount canciones descargadas"
            "Descarga cancelada$titleSuffix · Se conservaron $label"
        } else {
            "Descarga cancelada$titleSuffix"
        }

        _playlistDownloadState.value = PlaylistDownloadProgressState()
        _uiState.update { state ->
            state.copy(
                downloadingTrackIds = emptySet(),
                statusMessage = statusText
            )
        }
    }

    /**
     * Descarga secuencialmente todas las pistas remotas de una playlist que aún no están
     * almacenadas localmente, actualizando el progreso (X/Y) en tiempo real y vinculando las
     * canciones descargadas a la agrupación offline de esa misma playlist en Local / Modo Offline.
     */
    fun downloadPlaylistOffline(
        playlistKey: String,
        playlistTitle: String,
        tracks: List<Track>,
        playlistArtworkUri: String? = null
    ) {
        if (tracks.isEmpty()) return
        val activeProgress = _playlistDownloadState.value
        if (playlistDownloadJob?.isActive == true) {
            if (activeProgress.playlistKey == playlistKey) {
                cancelPlaylistDownload()
            } else {
                _uiState.update { state ->
                    state.copy(statusMessage = "Ya hay una descarga de playlist en curso")
                }
            }
            return
        }

        val cleanKey = playlistKey.trim().ifBlank { playlistTitle.trim() }
        val cleanTitle = playlistTitle.trim().ifBlank { "Playlist sin conexión" }
        val resolvedArtwork = playlistArtworkUri?.takeIf { it.isNotBlank() }
            ?: tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
        val orderedTrackIds = tracks.map { it.id }
        val orderedVideoIds = tracks.map { it.videoId.orEmpty() }

        val existingEntries = _uiState.value.downloadedEntries
        val downloadedIds = existingEntries.mapTo(HashSet(existingEntries.size)) { it.track.id }
        val downloadedVideoIds = existingEntries.mapNotNullTo(HashSet(existingEntries.size)) { it.track.videoId }

        val pendingTracks = tracks
            .filter { track ->
                track.isRemote &&
                    track.id !in downloadedIds &&
                    (track.videoId == null || track.videoId !in downloadedVideoIds)
            }
            .distinctBy { it.videoId ?: it.id }

        if (pendingTracks.isEmpty()) {
            viewModelScope.launch {
                preferencesDataStore.upsertDownloadedPlaylistGroup(
                    DownloadedPlaylistGroupPreference(
                        playlistKey = cleanKey,
                        title = cleanTitle,
                        artworkUri = resolvedArtwork,
                        orderedTrackIds = orderedTrackIds,
                        orderedVideoIds = orderedVideoIds,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
            }
            _uiState.update { state ->
                state.copy(statusMessage = "Todas las canciones disponibles ya están descargadas")
            }
            return
        }

        val total = pendingTracks.size
        var launchedJob: Job? = null
        launchedJob = viewModelScope.launch {
            var successCount = 0
            var groupPersisted = false
            val touchedIds = mutableSetOf<String>()
            val resolvedIdsForGroup = orderedTrackIds.toMutableList()
            val resolvedVideoIdsForGroup = orderedVideoIds.toMutableList()

            _playlistDownloadState.value = PlaylistDownloadProgressState(
                playlistKey = cleanKey,
                playlistTitle = cleanTitle,
                isDownloading = true,
                completedCount = 0,
                totalCount = total
            )
            try {
                pendingTracks.forEachIndexed { index, track ->
                    ensureActive()
                    touchedIds += track.id
                    _uiState.update { state ->
                        state.copy(downloadingTrackIds = state.downloadingTrackIds + track.id)
                    }
                    val prefs = userPreferences.value
                    val result = repository.downloadYouTubeTrackOffline(
                        track = track,
                        preferOpus = prefs.preferOpusAudio,
                        qualityPreset = prefs.audioQuality
                    )
                    ensureActive()
                    result.onSuccess { localTrack ->
                        successCount++
                        val slot = resolvedIdsForGroup.indexOf(track.id)
                        if (slot >= 0) {
                            resolvedIdsForGroup[slot] = localTrack.id
                            if (!localTrack.videoId.isNullOrBlank()) {
                                resolvedVideoIdsForGroup[slot] = localTrack.videoId
                            }
                        }
                        if (!groupPersisted || successCount == 1) {
                            groupPersisted = true
                            preferencesDataStore.upsertDownloadedPlaylistGroup(
                                DownloadedPlaylistGroupPreference(
                                    playlistKey = cleanKey,
                                    title = cleanTitle,
                                    artworkUri = resolvedArtwork ?: localTrack.artworkUri,
                                    orderedTrackIds = resolvedIdsForGroup.toList(),
                                    orderedVideoIds = resolvedVideoIdsForGroup.toList(),
                                    updatedAtEpochMs = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                    _uiState.update { state ->
                        state.copy(downloadingTrackIds = state.downloadingTrackIds - track.id)
                    }
                    _playlistDownloadState.value = PlaylistDownloadProgressState(
                        playlistKey = cleanKey,
                        playlistTitle = cleanTitle,
                        isDownloading = true,
                        completedCount = index + 1,
                        totalCount = total
                    )
                }

                if (successCount > 0) {
                    preferencesDataStore.upsertDownloadedPlaylistGroup(
                        DownloadedPlaylistGroupPreference(
                            playlistKey = cleanKey,
                            title = cleanTitle,
                            artworkUri = resolvedArtwork,
                            orderedTrackIds = resolvedIdsForGroup.toList(),
                            orderedVideoIds = resolvedVideoIdsForGroup.toList(),
                            updatedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }

                val summaryMessage = when {
                    successCount == total -> {
                        val songsLabel = if (successCount == 1) "1 canción" else "$successCount canciones"
                        "\"$cleanTitle\" descargada ($songsLabel)"
                    }
                    successCount > 0 -> {
                        "Descargadas $successCount de $total canciones de \"$cleanTitle\""
                    }
                    else -> {
                        "No se pudieron descargar las canciones de \"$cleanTitle\""
                    }
                }
                _uiState.update { state ->
                    state.copy(statusMessage = summaryMessage)
                }
            } catch (cancelled: CancellationException) {
                if (successCount > 0) {
                    runCatching {
                        preferencesDataStore.upsertDownloadedPlaylistGroup(
                            DownloadedPlaylistGroupPreference(
                                playlistKey = cleanKey,
                                title = cleanTitle,
                                artworkUri = resolvedArtwork,
                                orderedTrackIds = resolvedIdsForGroup.toList(),
                                orderedVideoIds = resolvedVideoIdsForGroup.toList(),
                                updatedAtEpochMs = System.currentTimeMillis()
                            )
                        )
                    }
                }
                throw cancelled
            } finally {
                if (playlistDownloadJob === launchedJob) {
                    playlistDownloadJob = null
                }
                if (_playlistDownloadState.value.playlistKey == cleanKey) {
                    _playlistDownloadState.value = PlaylistDownloadProgressState()
                }
                if (touchedIds.isNotEmpty()) {
                    _uiState.update { state ->
                        state.copy(downloadingTrackIds = state.downloadingTrackIds - touchedIds)
                    }
                }
            }
        }
        playlistDownloadJob = launchedJob
    }

    fun deleteDownloadedTrack(track: Track) {
        viewModelScope.launch {
            repository.deleteDownloadedTrack(track.id)
            _uiState.update { state ->
                state.copy(
                    downloadedEntries = state.downloadedEntries.filterNot { it.track.id == track.id },
                    statusMessage = "Descarga eliminada · Espacio liberado (${track.title})"
                ).withRecomputedOfflineEntries()
            }
        }
    }

    fun deleteDownloadedTracksForPlaylist(
        playlistTitle: String,
        trackIds: List<String>
    ) {
        if (trackIds.isEmpty()) return
        viewModelScope.launch {
            val deletedCount = repository.deleteDownloadedTracksForPlaylist(trackIds)
            preferencesDataStore.removeDownloadedPlaylistGroup(playlistTitle = playlistTitle)
            val idSet = trackIds.toSet()
            _uiState.update { state ->
                val message = if (deletedCount > 0) {
                    val countLabel = if (deletedCount == 1) {
                        "1 archivo eliminado"
                    } else {
                        "$deletedCount archivos eliminados"
                    }
                    "Descargas eliminadas de \"$playlistTitle\" ($countLabel · Espacio liberado)"
                } else {
                    "No había archivos descargados en \"$playlistTitle\""
                }
                state.copy(
                    downloadedEntries = state.downloadedEntries.filterNot { it.track.id in idSet },
                    statusMessage = message
                ).withRecomputedOfflineEntries()
            }
        }
    }

    /**
     * Abre el `ModalBottomSheet` contextual unificado para [track], sincronizando su estado real
     * de favorito para reflejar el ícono de corazón actualizado.
     */
    fun openTrackOptions(track: Track) {
        val currentState = _uiState.value
        val isFav = track.isFavorite ||
            currentState.favoriteTracks.any { it.id == track.id } ||
            currentState.onlineLikedSongs.any { it.id == track.id }
        _trackOptionsState.update { state ->
            state.copy(
                optionsTrack = track.copy(isFavorite = isFav),
                collectionDeleteAction = null
            )
        }
    }

    /**
     * Abre el mismo `ModalBottomSheet` contextual unificado desde la pestaña **Colección**,
     * habilitando de forma exclusiva la acción destructiva [deleteAction] ("Eliminar").
     */
    fun openCollectionTrackOptions(
        track: Track,
        deleteAction: CollectionTrackDeleteAction
    ) {
        val currentState = _uiState.value
        val isFav = track.isFavorite ||
            currentState.favoriteTracks.any { it.id == track.id } ||
            currentState.onlineLikedSongs.any { it.id == track.id }
        _trackOptionsState.update { state ->
            state.copy(
                optionsTrack = track.copy(isFavorite = isFav),
                collectionDeleteAction = deleteAction
            )
        }
    }

    fun dismissTrackOptions() {
        _trackOptionsState.update { state ->
            state.copy(
                optionsTrack = null,
                collectionDeleteAction = null
            )
        }
    }

    fun openPlaylistPickerForTrack(track: Track) {
        _trackOptionsState.update { state ->
            state.copy(
                optionsTrack = null,
                collectionDeleteAction = null,
                pendingPlaylistTrack = track
            )
        }
    }

    fun dismissPlaylistPickerForTrack() {
        _trackOptionsState.update { state ->
            state.copy(pendingPlaylistTrack = null)
        }
    }

    /**
     * Abre el panel unificado de **Compartir** (`ZuneShareSheet`) para [track], reutilizando las
     * letras ya cargadas si coinciden o resolviéndolas con 0 llamadas de red para pistas locales
     * o cuando la app está en modo Offline.
     */
    fun openShareSheet(track: Track) {
        shareLyricsJob?.cancel()
        _trackOptionsState.update { it.copy(optionsTrack = null) }

        val prefs = userPreferences.value
        val localOnly = isLocalOnlyMode(prefs)
        val isOnlineTrack = track.isRemote && !track.videoId.isNullOrBlank()
        val allowNetwork = !track.isLocal && !localOnly

        val playback = playerController.playbackState.value
        val isCurrentTrack = playback.currentTrack?.id == track.id
        val currentPositionMs = if (isCurrentTrack) {
            playerController.playbackPositionMs.value.coerceAtLeast(0L)
        } else {
            0L
        }
        val effectiveDurationMs = if (isCurrentTrack && playback.durationMs > 0L) {
            playback.durationMs
        } else {
            track.durationMs.coerceAtLeast(0L)
        }
        val collageUris = buildList {
            val seen = HashSet<String>()
            fun addIfValid(uri: String?) {
                val clean = uri?.trim()?.takeIf { it.isNotBlank() } ?: return
                if (localOnly && (clean.startsWith("http://") || clean.startsWith("https://"))) {
                    return
                }
                if (seen.add(clean) && size < 12) add(clean)
            }
            addIfValid(track.artworkUri)
            val snapshot = _uiState.value
            snapshot.recentlyPlayed.forEach { addIfValid(it.artworkUri) }
            snapshot.favoriteTracks.forEach { addIfValid(it.artworkUri) }
            snapshot.allOfflineEntries.forEach { addIfValid(it.track.artworkUri) }
        }

        val warmLyrics = _lyricsState.value
            .takeIf { it.trackId == track.id && !it.isLoading && it.lines.isNotEmpty() }

        if (warmLyrics != null) {
            _shareSheetState.value = ShareSheetUiState(
                track = track,
                isOnlineTrack = isOnlineTrack,
                allowNetworkForAssets = allowNetwork,
                lyrics = warmLyrics.lines,
                isLyricsSynced = warmLyrics.isSynced,
                isLoadingLyrics = false,
                selectedLyricIndices = computeDefaultSelectedLyricIndices(
                    lines = warmLyrics.lines,
                    isSynced = warmLyrics.isSynced,
                    positionMs = currentPositionMs
                ),
                collageArtworkUris = collageUris,
                playbackPositionMs = currentPositionMs,
                durationMs = effectiveDurationMs
            )
            return
        }

        _shareSheetState.value = ShareSheetUiState(
            track = track,
            isOnlineTrack = isOnlineTrack,
            allowNetworkForAssets = allowNetwork,
            isLoadingLyrics = true,
            collageArtworkUris = collageUris,
            playbackPositionMs = currentPositionMs,
            durationMs = effectiveDurationMs
        )

        shareLyricsJob = viewModelScope.launch {
            val resolved = runCatching {
                lyricsRepository.resolveLyricsForTrack(
                    track = track,
                    allowNetwork = allowNetwork
                )
            }.getOrNull()

            _shareSheetState.update { current ->
                if (current.track?.id != track.id) return@update current
                val lines = resolved?.lines.orEmpty()
                val synced = resolved?.isSynced ?: false
                current.copy(
                    lyrics = lines,
                    isLyricsSynced = synced,
                    isLoadingLyrics = false,
                    selectedLyricIndices = computeDefaultSelectedLyricIndices(
                        lines = lines,
                        isSynced = synced,
                        positionMs = currentPositionMs
                    )
                )
            }
        }
    }

    fun dismissShareSheet() {
        shareLyricsJob?.cancel()
        shareLyricsJob = null
        _shareSheetState.value = ShareSheetUiState()
    }

    fun toggleShareLyricLine(index: Int) {
        _shareSheetState.update { current ->
            if (index !in current.lyrics.indices) return@update current
            val existing = current.selectedLyricIndices
            val updated = if (index in existing) {
                existing.filterNot { it == index }
            } else if (existing.size < ShareSheetUiState.MAX_SELECTED_LYRIC_LINES) {
                (existing + index).sorted()
            } else {
                // Mantiene siempre un máximo de 4 líneas reemplazando la más antigua
                (existing.drop(1) + index).sorted()
            }
            current.copy(selectedLyricIndices = updated, exportError = null)
        }
    }

    fun setShareExportState(isExporting: Boolean, error: String? = null) {
        _shareSheetState.update { current ->
            if (current.track == null) return@update current
            current.copy(isExporting = isExporting, exportError = error)
        }
    }

    private fun computeDefaultSelectedLyricIndices(
        lines: List<LyricLine>,
        isSynced: Boolean,
        positionMs: Long
    ): List<Int> {
        val validIndices = lines.indices.filter { lines[it].text.isNotBlank() }
        if (validIndices.isEmpty()) return emptyList()
        if (isSynced && positionMs > 0L) {
            val anchorPos = validIndices.indexOfLast { lines[it].timestampMs <= positionMs }
                .takeIf { it >= 0 } ?: 0
            return validIndices.drop(anchorPos).take(3)
        }
        return validIndices.take(3)
    }

    /**
     * Abre la pantalla `ArtistDetailScreen` del artista principal de [track], buscando primero si ya
     * existe un `browseId` conocido en los artistas online o locales del estado actual.
     */
    fun openArtistFromTrack(track: Track) {
        val rawArtist = track.artist.trim()
        val primaryName = rawArtist
            .split(",", "•", "·", " feat. ", " ft. ", " & ", ignoreCase = true)
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
            .ifBlank { rawArtist.ifBlank { "Artista" } }

        val state = _uiState.value
        val knownArtist = (state.onlineSubscribedArtists + state.artists).firstOrNull { item ->
            item.name.trim().equals(primaryName, ignoreCase = true)
        }
        val browseId = knownArtist?.id?.takeIf { it.isNotBlank() }
            ?: "artist_track_${primaryName.lowercase(Locale.ROOT)}"
        openSearchArtistDetail(
            artist = SearchArtistResult(
                browseId = browseId,
                name = knownArtist?.name ?: primaryName,
                subtitle = knownArtist?.genre?.ifBlank { "Artista" } ?: "Artista",
                avatarUrl = knownArtist?.avatarUrl ?: track.artworkUri
            ),
            pushCurrentToHistory = false
        )
    }

    /**
     * Inicia una cola de radio relacionada a partir de [track] (YouTube Music `RDAMVM` en modo
     * Online o radio 100 % local en modo Offline / pistas locales).
     */
    fun startTrackRadio(track: Track) {
        songRadioJob?.cancel()
        val isOnlineMode = !isLocalOnlyMode()
        _uiState.update {
            it.copy(statusMessage = "Iniciando radio de \"${track.title}\"…")
        }
        songRadioJob = viewModelScope.launch {
            val localPool = _uiState.value.allOfflineEntries.map { it.track }
            val radioQueue = repository.fetchSongRadioTracks(
                seedTrack = track,
                isOnline = isOnlineMode,
                localPool = localPool
            )
            val effectiveQueue = radioQueue.ifEmpty { listOf(track) }
            val favIds = _uiState.value.favoriteTracks.map { it.id }.toSet()
            val normalizedQueue = effectiveQueue.map { item ->
                if (item.id in favIds) item.copy(isFavorite = true) else item
            }
            val lead = normalizedQueue.firstOrNull() ?: track
            playTrack(lead, normalizedQueue)
            _uiState.update {
                it.copy(statusMessage = "Radio de \"${track.title}\" (${normalizedQueue.size} pistas)")
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        // Evita reabrir la tarjeta si el teclado emite el mismo texto tras cerrarla con Atrás/tocar fuera.
        if (query == _uiState.value.searchQuery && !_uiState.value.isShowingSearchSuggestions) {
            return
        }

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

        // Cancela de inmediato búsquedas/sugerencias previas (incluidas llamadas de NewPipe) y pausa Spotify
        activeSuggestionsJob?.cancel()
        activeSuggestionsJob = null
        activeSuggestionsGeneration.incrementAndGet()
        activeSearchJob?.cancel()
        activeSearchJob = null
        activeSearchGeneration.incrementAndGet()
        triggerSecondarySearchCallback = null
        repository.cancelActiveSearches()
        if (trimmed.isNotEmpty()) {
            repository.notifyUserActivityForBackgroundMatching("search_input")
        }

        val offlineArtists = if (offlineMode && trimmed.isNotEmpty()) {
            buildLocalSearchArtists(instantLocalTracks)
        } else {
            emptyList()
        }

        _uiState.update { state ->
            if (trimmed.isEmpty()) {
                state.copy(
                    searchQuery = query,
                    lastSubmittedSearchQuery = "",
                    isSearching = false,
                    isLoadingSecondarySearch = false,
                    searchFailed = false,
                    isShowingSearchSuggestions = false,
                    isLoadingSuggestions = false,
                    searchSuggestionsFailed = false,
                    searchTextSuggestions = emptyList(),
                    searchSuggestedSong = null,
                    searchSuggestedArtists = emptyList(),
                    searchLocalResults = emptyList(),
                    searchLocalPlaylists = emptyList(),
                    searchResults = emptyList(),
                    searchRemotePlaylists = emptyList(),
                    searchArtists = emptyList()
                )
            } else {
                // Mientras se escribe, conserva el contenido actual visible (sin reemplazar por spinner)
                // y mantiene abierta la tarjeta flotante de sugerencias.
                state.copy(
                    searchQuery = query,
                    isSearching = false,
                    isLoadingSecondarySearch = false,
                    searchFailed = false,
                    isShowingSearchSuggestions = !offlineMode,
                    isLoadingSuggestions = !offlineMode,
                    searchSuggestionsFailed = false,
                    searchSuggestedSong = null,
                    searchSuggestedArtists = emptyList(),
                    searchLocalResults = instantLocalTracks,
                    searchLocalPlaylists = instantLocalPlaylists,
                    searchArtists = if (offlineMode) offlineArtists else state.searchArtists
                )
            }
        }
        searchQueryFlow.value = query
    }

    /**
     * Cierra la tarjeta flotante de sugerencias y cancela cualquier petición en curso
     * para que no reaparezca hasta que el usuario vuelva a editar el texto.
     * Si el texto actual es distinto a la última búsqueda realizada, ejecuta la búsqueda de inmediato.
     */
    fun dismissSearchSuggestions() {
        activeSuggestionsJob?.cancel()
        activeSuggestionsJob = null
        activeSuggestionsGeneration.incrementAndGet()

        val currentState = _uiState.value
        val trimmed = currentState.searchQuery.trim()
        val shouldSearch = trimmed.isNotEmpty() && trimmed != currentState.lastSubmittedSearchQuery

        _uiState.update { state ->
            if (!state.isShowingSearchSuggestions && !state.isLoadingSuggestions && !state.searchSuggestionsFailed) {
                state
            } else {
                state.copy(
                    isShowingSearchSuggestions = false,
                    isLoadingSuggestions = false,
                    searchSuggestionsFailed = false
                )
            }
        }

        if (shouldSearch) {
            submitSearch(trimmed)
        }
    }

    /**
     * Ejecuta la búsqueda completa al tocar una sugerencia o presionar Enter, ocultando el panel
     * de sugerencias y mostrando las pestañas progresivas (canciones primero, resto después).
     */
    fun submitSearch(rawQuery: String = _uiState.value.searchQuery) {
        val query = rawQuery.trim()
        activeSuggestionsJob?.cancel()
        activeSuggestionsJob = null
        activeSuggestionsGeneration.incrementAndGet()

        if (query.isEmpty()) {
            onSearchQueryChanged("")
            return
        }

        repository.notifyUserActivityForBackgroundMatching("search_submit")
        searchQueryFlow.value = query
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                isShowingSearchSuggestions = false,
                isLoadingSuggestions = false,
                searchSuggestionsFailed = false
            )
        }
        launchIncrementalSearch(query)
    }

    /**
     * Reintenta inmediatamente la carga de sugerencias en vivo tras un fallo o timeout.
     */
    fun retrySuggestions() {
        val query = _uiState.value.searchQuery.trim()
        if (query.isEmpty() || isLocalOnlyMode()) return
        fetchLiveSuggestions(query)
    }

    /**
     * Reintenta inmediatamente la búsqueda actual tras un fallo o tiempo de espera agotado.
     */
    fun retrySearch() {
        val query = _uiState.value.searchQuery.trim()
        if (query.isEmpty()) return
        if (_uiState.value.isShowingSearchSuggestions && !isLocalOnlyMode()) {
            fetchLiveSuggestions(query)
        } else {
            launchIncrementalSearch(query)
        }
    }

    /**
     * Cambia la pestaña de categoría activa en búsqueda de forma instantánea.
     * Si la carga secundaria (playlists/álbumes/artistas) aún no comenzó, la inicia de inmediato.
     */
    fun onSearchFilterChanged(filter: SearchSourceFilter) {
        _uiState.update { state ->
            state.copy(searchFilter = filter)
        }
        if (filter == SearchSourceFilter.PLAYLISTS || filter == SearchSourceFilter.ARTISTS) {
            triggerSecondarySearchCallback?.invoke()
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

        // Prioridad absoluta: cancela cualquier resolución previa/emparejamiento de fondo y dispara setMediaItems + prepare() + play()
        // Para pistas sp_, ZunePlaybackService realiza una sola búsqueda y aplica el mismo videoId a audio, carátula y metadatos.
        repository.cancelPendingStreamResolution()
        playerController.playTrack(track, effectiveQueue)

        lastRecordedPlaybackTrackId = track.id
        secondaryPlayHistoryJob?.cancel()
        val localOnly = isLocalOnlyMode()
        val trackMatchesMode = if (localOnly) track.isLocal else track.isRemote
        secondaryPlayHistoryJob = viewModelScope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(250L)
            repository.recordRecentlyPlayed(track)
            if (!trackMatchesMode) return@launch
            val activeFallback = if (localOnly) {
                offlineShuffledFallbackPool.value.filter { it.isLocal }
            } else {
                onlineRecentFallbackPool.value.filter { it.isRemote }
            }
            val baseHistory = if (localOnly) {
                roomRecentHistoryFlow.value.filter { it.isLocal }
            } else {
                (roomRecentHistoryFlow.value.filter { it.isRemote } +
                    onlineAccountHistoryFlow.value.filter { it.isRemote }).distinctBy { it.id }
            }
            val optimisticHistory = listOf(track) + baseHistory.filterNot { it.id == track.id }
            val updatedRecent = repository.mergeRecentlyPlayedWithFallback(
                realHistory = optimisticHistory,
                fallbackPool = (activeFallback + _uiState.value.recentlyPlayed).distinctBy { it.id },
                isOfflineMode = localOnly,
                targetSize = 15
            )
            _uiState.update { state ->
                state.copy(recentlyPlayed = updatedRecent)
            }
        }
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
        if (isLocalOnlyMode()) {
            val artistKey = ArtistNameNormalizer.normalizationKey(artist.name)
                ?: artist.name.trim().lowercase(Locale.ROOT)
            val metadataMatches = offlineTracksByArtistKey.value[artistKey]
                ?: offlineTracksByArtistKey.value[artist.name.trim().lowercase(Locale.ROOT)].orEmpty()
            val directOfflineMatches = _uiState.value.allOfflineEntries
                .map { it.track }
                .filter {
                    it.artist.equals(artist.name, ignoreCase = true) ||
                        it.artist.contains(artist.name, ignoreCase = true)
                }
            val localMatches = (metadataMatches + directOfflineMatches).distinctBy { it.id }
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
                .filter { it.isRemote }
            if (remoteTracks.isNotEmpty()) {
                playTrack(remoteTracks.first(), remoteTracks)
            } else {
                _uiState.update {
                    it.copy(statusMessage = "No se encontraron canciones online para ${artist.name}")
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

    fun skipBackward15s() {
        playerController.seekBy(-15_000L)
    }

    fun skipForward30s() {
        playerController.seekBy(30_000L)
    }

    fun cyclePlaybackSpeed() {
        val currentSpeed = _uiState.value.playback.playbackSpeed
        val steps = listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val currentIdx = steps.indexOfFirst { kotlin.math.abs(it - currentSpeed) < 0.05f }
        val nextSpeed = if (currentIdx == -1 || currentIdx == steps.lastIndex) {
            steps.first()
        } else {
            steps[currentIdx + 1]
        }
        playerController.setPlaybackSpeed(nextSpeed)
    }

    fun setPodcastVideoMode(enabled: Boolean) {
        playerController.setPodcastVideoMode(enabled)
    }

    fun setPodcastVideoForeground(isForeground: Boolean) {
        playerController.setPodcastVideoForeground(isForeground)
    }

    fun attachVideoTextureView(textureView: android.view.TextureView) {
        playerController.attachVideoTextureView(textureView)
    }

    fun clearVideoTextureView(textureView: android.view.TextureView) {
        playerController.clearVideoTextureView(textureView)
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

    fun moveQueueItem(fromIndex: Int, toIndex: Int, toShufflePosition: Int? = null) {
        playerController.moveQueueItem(fromIndex, toIndex, toShufflePosition)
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

    fun selectAudioOutputDevice(device: AudioOutputDeviceInfo) {
        if (device.isRemoteCast) return
        val wasCasting = audioOutputState.value.isCasting || audioOutputState.value.isCastConnecting
        val selected = audioOutputMonitor.selectOutputDevice(device)
        val effectiveId = if (selected) audioOutputMonitor.preferredDeviceId.value else null
        playerController.setPreferredAudioOutputDevice(effectiveId)
        if (wasCasting) {
            castManager.disconnectCast()
        }
    }

    fun isCatalogTrackItem(browseId: String): Boolean {
        return CatalogIds.extractLegacyTrackItemId(browseId) != null ||
            browseId.startsWith(HybridMusicRepository.CATALOG_TRACK_ITEM_PREFIX)
    }

    fun isArtistCurrentlyFollowed(
        uiState: HomeUiState,
        artistState: ArtistDetailUiState
    ): Boolean {
        val activeArtistBrowseId = artistState.artist?.browseId?.trim()?.takeIf { it.isNotBlank() }
        val activeChannelId = artistState.channelId?.trim()?.removePrefix("MPLA")?.takeIf { it.isNotBlank() }
            ?: activeArtistBrowseId?.removePrefix("MPLA")
        val activeArtistName = artistState.name.trim()
        if (activeArtistName.isEmpty()) return false
        if (artistState.isSubscribed == true) return true
        val matchedLocal = uiState.followedArtists.any { entry ->
            val entryId = entry.artistId.removePrefix("MPLA")
            val entryBrowse = entry.browseId?.removePrefix("MPLA")
            (activeChannelId != null && (entryId.equals(activeChannelId, ignoreCase = true) || entryBrowse?.equals(activeChannelId, ignoreCase = true) == true)) ||
                (activeArtistBrowseId != null && (entryId.equals(activeArtistBrowseId, ignoreCase = true) || entryBrowse?.equals(activeArtistBrowseId, ignoreCase = true) == true)) ||
                entry.name.trim().equals(activeArtistName, ignoreCase = true)
        }
        if (matchedLocal) return true
        return uiState.isOnline && uiState.onlineSubscribedArtists.any { entry ->
            (activeChannelId != null && entry.id.removePrefix("MPLA").equals(activeChannelId, ignoreCase = true)) ||
                entry.name.trim().equals(activeArtistName, ignoreCase = true)
        }
    }

    fun buildCreatePlaylistAvailableTracks(uiState: HomeUiState): List<Track> {
        return if (uiState.isOnline) {
            (uiState.recentlyPlayed.filter { it.isRemote } + uiState.onlineLibrarySongs.filter { it.isRemote })
                .distinctBy { it.id }
        } else {
            uiState.allOfflineEntries.map { it.track }.filter { it.isLocal }.distinctBy { it.id }
        }
    }

    fun toggleFavorite(trackId: String) {
        val currentState = _uiState.value
        val candidateTrack = currentState.playback.currentTrack?.takeIf { it.id == trackId }
            ?: currentState.favoriteTracks.firstOrNull { it.id == trackId }
            ?: currentState.onlineLikedSongs.firstOrNull { it.id == trackId }
            ?: currentState.onlineLibrarySongs.firstOrNull { it.id == trackId }
            ?: currentState.onlineHistoryTracks.firstOrNull { it.id == trackId }
            ?: currentState.listeningHistory.firstOrNull { it.id == trackId }
            ?: currentState.recentlyPlayed.firstOrNull { it.id == trackId }
            ?: currentState.mostPlayedTracks.firstOrNull { it.id == trackId }
            ?: currentState.localTracks.firstOrNull { it.id == trackId }
            ?: currentState.downloadedEntries.firstOrNull { it.track.id == trackId }?.track
            ?: currentState.activeMoodTracks.firstOrNull { it.id == trackId }
            ?: currentState.searchResults.firstOrNull { it.id == trackId }
            ?: currentState.searchSuggestedSong?.takeIf { it.id == trackId }
            ?: currentState.searchLocalResults.firstOrNull { it.id == trackId }
            ?: _artistDetailState.value.topTracks.firstOrNull { it.id == trackId }
            ?: _moodPlaylistDetailState.value.tracks.firstOrNull { it.id == trackId }
            ?: currentState.playlists.flatMap { it.tracks }.firstOrNull { it.id == trackId }
            ?: currentState.onlinePlaylists.flatMap { it.tracks }.firstOrNull { it.id == trackId }

        val currentlyFav = candidateTrack?.isFavorite == true ||
            currentState.favoriteTracks.any { it.id == trackId } ||
            currentState.onlineLikedSongs.any { it.id == trackId }
        val nextFav = !currentlyFav

        markTrackPendingFavoriteState(
            trackId = trackId,
            videoId = candidateTrack?.videoId,
            liked = nextFav
        )
        playerController.updateTrackFavoriteState(trackId, nextFav)
        val prefs = userPreferences.value
        viewModelScope.launch {
            if (nextFav) {
                preferencesDataStore.unmarkCollectionSongRemoved(trackId)
            }
            if (candidateTrack != null) {
                repository.setTrackFavorite(candidateTrack, nextFav)
                if (candidateTrack.isRemote && !isLocalOnlyMode(prefs) && prefs.hasPersistedYouTubeSession) {
                    repository.syncTrackLikeWithYouTubeMusic(track = candidateTrack, liked = nextFav)
                        .onFailure { remoteErr ->
                            Log.w(
                                "ZuneLikeSync",
                                "No se pudo sincronizar like=$nextFav en YouTube Music para '${candidateTrack.title}'; se conserva estado local: ${remoteErr.message}"
                            )
                        }
                }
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
        _trackOptionsState.update { sheetState ->
            val updatedOptionsTrack = sheetState.optionsTrack?.let { current ->
                if (current.id == trackId) current.copy(isFavorite = nextFav) else current
            }
            sheetState.copy(optionsTrack = updatedOptionsTrack)
        }
        _uiState.update { state ->
            val updatedFavorites = if (nextFav && candidateTrack != null) {
                (listOf(candidateTrack.copy(isFavorite = true)) + state.favoriteTracks.filterNot { it.id == trackId })
            } else {
                state.favoriteTracks.filterNot { it.id == trackId }
            }
            val updatedOnlineLiked = if (candidateTrack?.isRemote == true) {
                if (nextFav) {
                    listOf(candidateTrack.copy(isFavorite = true)) + state.onlineLikedSongs.filterNot { it.id == trackId }
                } else {
                    state.onlineLikedSongs.filterNot { it.id == trackId }
                }
            } else {
                state.onlineLikedSongs
            }
            state.copy(
                favoriteTracks = updatedFavorites,
                onlineLikedSongs = updatedOnlineLiked,
                onlineLibrarySongs = state.onlineLibrarySongs.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                },
                onlineHistoryTracks = state.onlineHistoryTracks.map {
                    if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                },
                onlinePlaylists = state.onlinePlaylists.map { playlist ->
                    playlist.copy(
                        tracks = playlist.tracks.map {
                            if (it.id == trackId) it.copy(isFavorite = nextFav) else it
                        }
                    )
                },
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
                searchSuggestedSong = state.searchSuggestedSong?.let {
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

    fun setSkin(skin: com.example.ui.skins.ZuneSkin) {
        viewModelScope.launch { preferencesDataStore.setSkin(skin) }
        if (skin == com.example.ui.skins.ZuneSkin.NOCHE_VERDE && _uiState.value.selectedTab == HomeTab.MOMENTOS) {
            selectTab(HomeTab.MUSIC)
        }
    }

    fun setThemeMode(mode: ZuneThemeMode) {
        viewModelScope.launch { preferencesDataStore.setThemeMode(mode) }
    }

    fun setAccentColor(accent: ZuneAccentColor) {
        viewModelScope.launch { preferencesDataStore.setAccentColor(accent) }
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

    fun setShowPlayerTopBar(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setShowPlayerTopBar(enabled) }
    }

    fun setShowPlayerBottomBar(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setShowPlayerBottomBar(enabled) }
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
            artistAvatarEnrichJob?.cancel()
            lastSyncedAccountKey = null
            lastLoadedSignature = null
            onlineAccountHistoryFlow.value = emptyList()
            repository.clearYouTubeSessionCookies()
            preferencesDataStore.clearSession()
            val localFallbackArtists = runCatchingCancellable {
                val allOffline = _uiState.value.allOfflineEntries.map { it.track }
                if (allOffline.isEmpty()) {
                    emptyList()
                } else {
                    resolveArtistsForCurrentMode(
                        allOfflineTracks = allOffline,
                        prefs = userPreferences.value.copy(isSignedIn = false),
                        recentHistory = roomRecentHistoryFlow.value.filter { it.isLocal },
                        networkOnline = isNetworkOnline.value
                    )
                }
            }.getOrDefault(emptyList())
            _uiState.update { state ->
                state.copy(
                    hasYouTubeSession = false,
                    isLoadingOnlineLibrary = false,
                    onlinePlaylists = emptyList(),
                    onlineLibrarySongs = emptyList(),
                    onlineLikedSongs = emptyList(),
                    onlineHistoryTracks = emptyList(),
                    onlineSavedAlbums = emptyList(),
                    onlineSubscribedArtists = emptyList(),
                    artists = localFallbackArtists,
                    statusMessage = "Sesión cerrada"
                )
            }
        }
    }

    /**
     * Importa una playlist pública de **Spotify** (por enlace `open.spotify.com/playlist/…` o
     * `spotify.link/…`) sin login ni API keys, guardándola localmente en Room (`accountKey = "shared"`).
     * La reproducción de cada pista se resuelve dinámicamente mediante YouTube Music.
     */
    fun importSpotifyPlaylist(
        rawUrl: String,
        onResult: (success: Boolean, message: String) -> Unit = { _, _ -> }
    ) {
        val cleanInput = rawUrl.trim()
        if (cleanInput.isEmpty()) {
            onResult(false, "Ingresa un enlace público de playlist de Spotify.")
            return
        }
        viewModelScope.launch {
            if (isLocalOnlyMode()) {
                onResult(
                    false,
                    "Desactiva el modo sin conexión y verifica tu red para importar desde Spotify."
                )
                return@launch
            }

            repository.importSpotifyPublicPlaylist(cleanInput).fold(
                onSuccess = { summary ->
                    val ref = summary.playlist
                    preferencesDataStore.registerPlaylistOrigin(
                        playlistId = ref.savedPlaylistId,
                        isOnlineOrigin = true,
                        sourceBrowseId = ref.sourceBrowseId
                    )
                    val addedTokens = buildSet {
                        if (ref.savedPlaylistId > 0L) add(ref.savedPlaylistId.toString())
                        if (ref.sourceBrowseId.isNotBlank()) add("browse:${ref.sourceBrowseId}")
                    }
                    val message = "\"${ref.title}\" (${ref.trackCount} pistas) guardada en tu colección"
                    _uiState.update { state ->
                        state.copy(
                            onlinePlaylistIds = state.onlinePlaylistIds + addedTokens,
                            offlinePlaylistIds = state.offlinePlaylistIds - addedTokens,
                            statusMessage = message
                        )
                    }
                    onResult(true, message)
                },
                onFailure = { error ->
                    val errMsg = error.message?.takeIf { it.isNotBlank() }
                        ?: "No se pudo importar. Solo se admiten listas públicas de Spotify."
                    onResult(false, errMsg)
                }
            )
        }
    }

    fun resetSession(onReset: () -> Unit) {
        viewModelScope.launch {
            artistAvatarEnrichJob?.cancel()
            playerController.stopAndClear()
            lastSyncedAccountKey = null
            lastLoadedSignature = null
            onlineAccountHistoryFlow.value = emptyList()
            repository.clearYouTubeSessionCookies()
            preferencesDataStore.clearSession()
            _uiState.update { state ->
                state.copy(
                    hasYouTubeSession = false,
                    isLoadingOnlineLibrary = false,
                    onlinePlaylists = emptyList(),
                    onlineLibrarySongs = emptyList(),
                    onlineLikedSongs = emptyList(),
                    onlineHistoryTracks = emptyList(),
                    onlineSavedAlbums = emptyList(),
                    onlineSubscribedArtists = emptyList(),
                    artists = if (state.isOnline) emptyList() else state.artists
                )
            }
            onReset()
        }
    }

    private fun observeRoomPlaylists() {
        viewModelScope.launch {
            val playlistsFlow = preferencesDataStore.preferencesFlow
                .map { resolveAccountKey(it) }
                .distinctUntilChanged()
                .flatMapLatest { accountKey ->
                    repository.observePlaylists(accountKey)
                }

            val originsFlow = preferencesDataStore.preferencesFlow
                .map { it.onlinePlaylistIds to it.offlinePlaylistIds }
                .distinctUntilChanged()

            combine(playlistsFlow, originsFlow) { playlists, (onlineIds, offlineIds) ->
                Triple(playlists, onlineIds, offlineIds)
            }.collectLatest { (playlists, onlineIds, offlineIds) ->
                // Reclasificación automática y persistente de playlists previas sin origen registrado
                val newOnlineTokens = LinkedHashSet<String>()
                val newOfflineTokens = LinkedHashSet<String>()
                playlists.forEach { playlist ->
                    if (
                        playlist.id > 0L &&
                        !hasExplicitPlaylistOrigin(playlist, onlineIds, offlineIds)
                    ) {
                        val origin = classifyPlaylistOrigin(
                            playlist = playlist,
                            onlinePlaylistIds = onlineIds,
                            offlinePlaylistIds = offlineIds
                        )
                        val tokens = buildPlaylistOriginTokens(playlist)
                        if (origin == PlaylistOrigin.ONLINE) {
                            newOnlineTokens.addAll(tokens)
                        } else {
                            newOfflineTokens.addAll(tokens)
                        }
                    }
                }

                val effectiveOnlineIds = if (newOnlineTokens.isEmpty()) onlineIds else onlineIds + newOnlineTokens
                val effectiveOfflineIds = if (newOfflineTokens.isEmpty()) offlineIds else offlineIds + newOfflineTokens

                _uiState.update { state ->
                    state.copy(
                        playlists = playlists,
                        onlinePlaylistIds = effectiveOnlineIds,
                        offlinePlaylistIds = effectiveOfflineIds
                    )
                }

                // UI reactiva: si la playlist abierta en detalle proviene de Room (ej. sp_playlist:...),
                // actualiza al instante las carátulas y metadatos conforme YouTube Music los devuelve.
                val currentDetailBrowseId = _moodPlaylistDetailState.value.playlist?.browseId
                if (!currentDetailBrowseId.isNullOrBlank()) {
                    val matchedRoomPlaylist = playlists.firstOrNull { roomPlaylist ->
                        val roomBrowse = roomPlaylist.sourceBrowseId?.takeIf { it.isNotBlank() }
                        (roomBrowse != null && roomBrowse == currentDetailBrowseId) ||
                            "$LOCAL_PLAYLIST_BROWSE_PREFIX${roomPlaylist.id}" == currentDetailBrowseId
                    }
                    if (matchedRoomPlaylist != null) {
                        _moodPlaylistDetailState.update { detail ->
                            if (detail.playlist?.browseId != currentDetailBrowseId) return@update detail
                            if (detail.tracks == matchedRoomPlaylist.tracks) return@update detail
                            detail.copy(
                                tracks = matchedRoomPlaylist.tracks,
                                artworkUri = detail.artworkUri?.takeIf { it.isNotBlank() }
                                    ?: matchedRoomPlaylist.coverUris.firstOrNull()
                            )
                        }
                    }
                }

                if (newOnlineTokens.isNotEmpty() || newOfflineTokens.isNotEmpty()) {
                    preferencesDataStore.registerPlaylistOriginsBatch(
                        onlineTokens = newOnlineTokens,
                        offlineTokens = newOfflineTokens
                    )
                }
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

    private fun buildFeedPreferenceKey(
        prefs: ZuneUserPreferences,
        networkOnline: Boolean
    ): String {
        val localOnly = isLocalOnlyMode(prefs, networkOnline)
        return buildString {
            append(localOnly)
            append("|")
            append(networkOnline)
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
            combine(
                preferencesDataStore.preferencesFlow,
                isNetworkOnline
            ) { prefs, netOnline -> prefs to netOnline }
                .distinctUntilChangedBy { (prefs, netOnline) -> buildFeedPreferenceKey(prefs, netOnline) }
                .collectLatest { (prefs, netOnline) ->
                    val localOnly = isLocalOnlyMode(prefs, netOnline)
                    val onlineActive = !localOnly
                    val signature = buildString {
                        append(localOnly)
                        append("|")
                        append(netOnline)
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
                    val immediateArtists = if (localOnly || !prefs.hasPersistedYouTubeSession) {
                        resolveArtistsForCurrentMode(
                            allOfflineTracks = currentOfflineTracks,
                            prefs = prefs,
                            recentHistory = roomRecentHistoryFlow.value.filter { it.isLocal },
                            networkOnline = netOnline
                        )
                    } else {
                        val snapshotState = _uiState.value
                        val existingAvatars = buildExistingArtistAvatarsMap(
                            snapshotState.artists + snapshotState.onlineSubscribedArtists
                        ) + repository.getCachedArtistAvatarsMap()
                        buildOnlineHomeArtists(
                            subscribedArtists = snapshotState.onlineSubscribedArtists,
                            historyTracks = (roomRecentHistoryFlow.value.filter { it.isRemote } + snapshotState.onlineHistoryTracks),
                            likedSongs = snapshotState.onlineLikedSongs,
                            librarySongs = snapshotState.onlineLibrarySongs,
                            followedArtists = snapshotState.followedArtists,
                            cachedAvatars = existingAvatars
                        )
                    }
                    _uiState.update { state ->
                        state.copy(
                            isOnline = onlineActive,
                            hasYouTubeSession = prefs.hasPersistedYouTubeSession,
                            artists = immediateArtists
                        )
                    }

                    if (onlineActive && _uiState.value.moodMoments.isEmpty() && !_uiState.value.isLoadingMoodCategories) {
                        loadMoodCategories(forceRefresh = false)
                    }
                    if (onlineActive) {
                        repository.scheduleLegacyCatalogMigrationIfNeeded()
                        if (_uiState.value.globalChartPlaylists.isEmpty() && !_uiState.value.isLoadingGlobalCharts) {
                            loadGlobalChartsPlaylists(forceRefresh = false)
                        }
                    } else if (_uiState.value.globalChartPlaylists.isNotEmpty() || _uiState.value.isLoadingGlobalCharts) {
                        globalChartsJob?.cancel()
                        _uiState.update { state ->
                            state.copy(
                                globalChartPlaylists = emptyList(),
                                isLoadingGlobalCharts = false,
                                globalChartsError = null
                            )
                        }
                    }

                    if (signature == lastLoadedSignature) return@collectLatest
                    lastLoadedSignature = signature

                    loadPersonalizedFeed(prefs, netOnline)
                }
        }
    }

    private suspend fun loadPersonalizedFeed(
        prefs: ZuneUserPreferences,
        networkOnline: Boolean = isNetworkOnline.value
    ) {
        val localOnly = isLocalOnlyMode(prefs, networkOnline)
        _uiState.update { state ->
            state.copy(
                isOnline = !localOnly,
                hasYouTubeSession = prefs.hasPersistedYouTubeSession,
                isLoadingFeed = state.recentlyPlayed.isEmpty(),
                isLoadingMostPlayed = state.mostPlayedTracks.isEmpty(),
                isLoadingOnlineLibrary = !localOnly && prefs.hasPersistedYouTubeSession &&
                    state.onlineSubscribedArtists.isEmpty() && state.onlineLibrarySongs.isEmpty()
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

        // Modo Offline (sin red o isOfflineMode == true):
        // Exclusivamente metadatos y pistas locales/descargadas (cero YouTube Music).
        if (localOnly) {
            applyOfflineLocalFeed(
                deviceTracks = localTracks,
                allOfflineTracks = allOfflineTracks
            )
            return
        }

        // Modo Online (con red y isOfflineMode == false):
        // Exclusivamente datos online de YouTube Music (cero archivos locales mezclados).
        val accountKey = resolveAccountKey(prefs)
        val hasSession = prefs.hasPersistedYouTubeSession

        val (onlineBundle, recommendationBundle, regionalTopTracks) = coroutineScope {
            val onlineLibraryDeferred = async {
                if (hasSession) {
                    val result = repository.fetchOnlineAccountLibrary(accountKey).getOrNull()
                    if (result != null && (result.playlists.isNotEmpty() || result.librarySongs.isNotEmpty())) {
                        lastSyncedAccountKey = accountKey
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
            Triple(
                onlineLibraryDeferred.await(),
                recommendationsDeferred.await(),
                regionalTopDeferred.await()
            )
        }

        pruneExpiredLikeOverrides()
        val favIds = _uiState.value.favoriteTracks
            .filterNot { isPendingUnliked(it) }
            .map { it.id }
            .toSet()
        val resolvedOnlinePlaylists = when {
            !hasSession -> emptyList()
            onlineBundle != null -> onlineBundle.playlists
            else -> _uiState.value.onlinePlaylists
        }
        val resolvedOnlineLiked = when {
            !hasSession -> emptyList()
            onlineBundle != null -> {
                val remoteLiked = onlineBundle.likedSongs
                    .filter { it.isRemote && !isPendingUnliked(it) }
                    .filterIndividualRecentTracks()
                val preservedLocalLiked = _uiState.value.onlineLikedSongs
                    .filter { it.isRemote && isPendingLiked(it) && !isPendingUnliked(it) }
                (preservedLocalLiked + remoteLiked).distinctBy { it.id }
            }
            else -> _uiState.value.onlineLikedSongs.filterNot { isPendingUnliked(it) }
        }
        val effectiveLikedIds = favIds + resolvedOnlineLiked.map { it.id }.toSet()
        val resolvedOnlineHistory = when {
            !hasSession -> emptyList()
            onlineBundle != null -> onlineBundle.historyTracks.filter { it.isRemote }.filterIndividualRecentTracks()
            else -> _uiState.value.onlineHistoryTracks
        }
        val resolvedOnlineLibrarySongs = when {
            !hasSession -> emptyList()
            onlineBundle != null -> onlineBundle.librarySongs
                .filter { it.isRemote }
                .filterIndividualRecentTracks()
                .map { track ->
                    when {
                        isPendingUnliked(track) -> track.copy(isFavorite = false)
                        track.id in effectiveLikedIds || isPendingLiked(track) -> track.copy(isFavorite = true)
                        else -> track
                    }
                }
            else -> _uiState.value.onlineLibrarySongs
        }
        val resolvedOnlineAlbums: List<ArtistAlbumItem> = when {
            !hasSession -> emptyList()
            onlineBundle != null -> onlineBundle.savedAlbums.map { album ->
                ArtistAlbumItem(
                    browseId = album.browseId,
                    title = album.title,
                    year = album.year,
                    subtitle = album.subtitle,
                    artworkUri = album.artworkUri
                )
            }
            else -> _uiState.value.onlineSavedAlbums
        }
        val resolvedOnlineArtists = when {
            !hasSession -> emptyList()
            onlineBundle != null -> mapRemoteSubscribedArtists(onlineBundle.subscribedArtists)
            else -> _uiState.value.onlineSubscribedArtists
        }

        onlineAccountHistoryFlow.value = resolvedOnlineHistory

        _uiState.update { state ->
            state.copy(
                isOnline = true,
                hasYouTubeSession = hasSession,
                isLoadingOnlineLibrary = false,
                onlinePlaylists = resolvedOnlinePlaylists,
                onlineLibrarySongs = resolvedOnlineLibrarySongs,
                onlineLikedSongs = resolvedOnlineLiked,
                onlineHistoryTracks = resolvedOnlineHistory,
                onlineSavedAlbums = resolvedOnlineAlbums,
                onlineSubscribedArtists = resolvedOnlineArtists
            )
        }

        val onlineRecommendations = (resolvedOnlineLibrarySongs + recommendationBundle.interleavedTracks)
            .filter { it.isRemote }
            .filterIndividualRecentTracks()
            .distinctBy { it.id }
            .ifEmpty { onlineRecentFallbackPool.value.filter { it.isRemote } }
        if (onlineRecommendations.isNotEmpty()) {
            onlineRecentFallbackPool.value = onlineRecommendations
        }

        val combinedOnlineHistory = (
            roomRecentHistoryFlow.value.filter { it.isRemote } + resolvedOnlineHistory
            ).filterIndividualRecentTracks().distinctBy { it.id }

        val mergedRecentlyPlayed = repository.mergeRecentlyPlayedWithFallback(
            realHistory = combinedOnlineHistory,
            fallbackPool = onlineRecommendations,
            isOfflineMode = false,
            targetSize = 15
        ).filterIndividualRecentTracks()

        val resolvedMostPlayed = (
            regionalTopTracks.filter { it.isRemote }.filterIndividualRecentTracks() + onlineRecommendations
            ).distinctBy { it.id }.take(24)

        val cachedAvatars = repository.getCachedArtistAvatarsMap()
        val resolvedHomeArtists: List<HomeArtistItem> = if (hasSession) {
            val fromUserAccount = buildOnlineHomeArtists(
                subscribedArtists = resolvedOnlineArtists,
                historyTracks = combinedOnlineHistory,
                likedSongs = resolvedOnlineLiked,
                librarySongs = resolvedOnlineLibrarySongs,
                followedArtists = _uiState.value.followedArtists,
                cachedAvatars = cachedAvatars
            )
            if (fromUserAccount.isNotEmpty()) {
                fromUserAccount
            } else {
                buildOnlineHomeArtists(
                    subscribedArtists = emptyList(),
                    historyTracks = emptyList(),
                    likedSongs = emptyList(),
                    librarySongs = emptyList(),
                    followedArtists = emptyList(),
                    fallbackTracks = resolvedMostPlayed,
                    cachedAvatars = cachedAvatars
                )
            }
        } else {
            resolveArtistsForCurrentMode(
                allOfflineTracks = allOfflineTracks.filter { it.isLocal },
                prefs = prefs.copy(isSignedIn = false),
                recentHistory = roomRecentHistoryFlow.value.filter { it.isLocal },
                networkOnline = networkOnline
            )
        }

        val allRemoteTracks = (
            resolvedOnlineLibrarySongs + recommendationBundle.groupedBySeed.flatMap { it.second }.filter { it.isRemote }
            ).filterIndividualRecentTracks().distinctBy { it.id }

        val slides = buildSlidesFromTracks(
            recent = mergedRecentlyPlayed,
            local = emptyList(),
            suggestionsSource = allRemoteTracks.ifEmpty {
                mergedRecentlyPlayed.ifEmpty { resolvedMostPlayed }
            },
            artists = resolvedHomeArtists,
            favoriteGenres = prefs.favoriteGenres,
            groupedBySeed = recommendationBundle.groupedBySeed
        )

        applyLoadedFeed(
            localTracks = localTracks,
            recentTracks = mergedRecentlyPlayed,
            mostPlayedTracks = resolvedMostPlayed,
            slides = slides,
            artists = resolvedHomeArtists,
            isOnlineMode = true
        )

        enrichHomeArtistsAvatarsAsync(
            artists = resolvedHomeArtists,
            allowNetwork = networkOnline
        )
    }

    /**
     * Construye el feed completo de `HomeScreen` en Modo sin conexión / Local:
     * 1. "Escuchado recientemente": historial real local en Room + relleno con canciones locales/descargadas.
     * 2. Carrusel Hero: exclusivamente carátulas y pistas locales/descargadas.
     * 3. "Artistas": exclusivamente artistas extraídos de metadatos offline/locales (MediaStore + Room).
     */
    private suspend fun applyOfflineLocalFeed(
        deviceTracks: List<Track>,
        allOfflineTracks: List<Track>
    ) {
        artistAvatarEnrichJob?.cancel()
        val localOnlyTracks = allOfflineTracks.filter { it.isLocal }
        val localOnlyHistory = roomRecentHistoryFlow.value.filter { it.isLocal }
        updateOfflineFallbackPool(localOnlyTracks)
        val localRecentFilled = repository.mergeRecentlyPlayedWithFallback(
            realHistory = localOnlyHistory,
            fallbackPool = offlineShuffledFallbackPool.value.ifEmpty { localOnlyTracks.shuffled() },
            isOfflineMode = true,
            targetSize = 15
        )
        val mappedLocalArtists = resolveArtistsForCurrentMode(
            allOfflineTracks = localOnlyTracks,
            prefs = userPreferences.value.copy(isOfflineMode = true),
            recentHistory = localOnlyHistory,
            networkOnline = false
        )
        val randomHeroSeeds = repository.buildRandomLocalHeroSuggestions(
            recentLocal = localRecentFilled,
            allLocalTracks = localOnlyTracks,
            maxCount = 10
        )

        val offlineSlides = buildOfflineHeroSlides(
            recentLocal = localRecentFilled,
            allOfflineTracks = localOnlyTracks,
            localArtists = mappedLocalArtists,
            suggestionSeeds = randomHeroSeeds
        )

        val offlineMostPlayed = (localOnlyHistory + localOnlyTracks)
            .filterIndividualRecentTracks()
            .distinctBy { it.id }
            .take(18)

        applyLoadedFeed(
            localTracks = deviceTracks,
            recentTracks = localRecentFilled.filterIndividualRecentTracks(),
            mostPlayedTracks = offlineMostPlayed,
            slides = offlineSlides,
            artists = mappedLocalArtists,
            isOnlineMode = false
        )
    }

    /**
     * Resuelve los artistas visibles en "Artistas >" según el estado de sesión y conectividad:
     * - Modo Offline o sin sesión de YouTube Music: exclusivamente artistas extraídos de pistas
     *   locales (`MediaStore` / caché local), normalizados y con fotos en caché.
     * - Modo Online con sesión de YouTube Music: prioriza artistas reales del historial de
     *   reproducción, biblioteca, me gusta y suscripciones del usuario, ordenados por frecuencia
     *   y recencia, evitando duplicados y relleno genérico cuando existen datos reales.
     */
    private suspend fun resolveArtistsForCurrentMode(
        allOfflineTracks: List<Track>,
        prefs: ZuneUserPreferences,
        recentHistory: List<Track>,
        networkOnline: Boolean = isNetworkOnline.value
    ): List<HomeArtistItem> {
        val localOnlyTracks = allOfflineTracks.filter { it.isLocal }
        val localArtistGroups = repository.extractOfflineArtists(
            allOfflineTracks = localOnlyTracks,
            recentHistory = recentHistory.filter { it.isLocal }
        )
        offlineTracksByArtistKey.value = localArtistGroups.associate { group ->
            (ArtistNameNormalizer.normalizationKey(group.name) ?: group.name.trim().lowercase(Locale.ROOT)) to group.tracks
        }
        val cachedAvatars = repository.getCachedArtistAvatarsMap()
        val mappedOfflineArtists = mapLocalArtistGroups(localArtistGroups, cachedAvatars)

        if (isLocalOnlyMode(prefs, networkOnline) || !prefs.hasPersistedYouTubeSession) {
            return mergeFollowedArtistsWithLocal(
                localArtists = mappedOfflineArtists,
                followedArtists = _uiState.value.followedArtists,
                cachedAvatars = cachedAvatars
            )
        }

        val stateSnapshot = _uiState.value
        val existingAvatars = buildExistingArtistAvatarsMap(
            stateSnapshot.artists + stateSnapshot.onlineSubscribedArtists
        ) + cachedAvatars
        return buildOnlineHomeArtists(
            subscribedArtists = stateSnapshot.onlineSubscribedArtists,
            historyTracks = (roomRecentHistoryFlow.value.filter { it.isRemote } + stateSnapshot.onlineHistoryTracks),
            likedSongs = stateSnapshot.onlineLikedSongs,
            librarySongs = stateSnapshot.onlineLibrarySongs,
            followedArtists = stateSnapshot.followedArtists,
            cachedAvatars = existingAvatars
        )
    }

    private fun mergeFollowedArtistsWithLocal(
        localArtists: List<HomeArtistItem>,
        followedArtists: List<FollowedArtistEntity>,
        cachedAvatars: Map<String, String>
    ): List<HomeArtistItem> {
        if (followedArtists.isEmpty()) return localArtists
        val accents = listOf(0xFFEC008C, 0xFF3949AB, 0xFFF7941D, 0xFF00695C, 0xFF5E35B1, 0xFFD81B60)
        val seenKeys = HashSet<String>(followedArtists.size + localArtists.size)
        val merged = ArrayList<HomeArtistItem>(followedArtists.size + localArtists.size)
        followedArtists.forEachIndexed { idx, followed ->
            val key = ArtistNameNormalizer.normalizationKey(followed.name) ?: return@forEachIndexed
            if (!seenKeys.add(key)) return@forEachIndexed
            val effectiveId = followed.browseId?.takeIf { it.isNotBlank() } ?: followed.artistId
            val avatar = followed.thumbnailUrl?.takeIf { it.startsWith("http") } ?: cachedAvatars[key]
            merged.add(
                HomeArtistItem(
                    id = effectiveId,
                    name = followed.name,
                    genre = "Siguiendo",
                    avatarUrl = avatar,
                    accentHex = accents[idx % accents.size]
                )
            )
        }
        localArtists.forEach { local ->
            val key = ArtistNameNormalizer.normalizationKey(local.name)
            if (key == null || seenKeys.add(key)) {
                merged.add(local)
            }
        }
        return merged.take(MAX_HOME_ARTISTS_COUNT)
    }

    private fun buildExistingArtistAvatarsMap(artists: List<HomeArtistItem>): Map<String, String> {
        if (artists.isEmpty()) return emptyMap()
        val result = HashMap<String, String>(artists.size)
        for (artist in artists) {
            val url = artist.avatarUrl?.takeIf { it.startsWith("http") } ?: continue
            val key = ArtistNameNormalizer.normalizationKey(artist.name) ?: continue
            result.putIfAbsent(key, url)
        }
        return result
    }

    private fun buildOnlineHomeArtists(
        subscribedArtists: List<HomeArtistItem>,
        historyTracks: List<Track>,
        likedSongs: List<Track>,
        librarySongs: List<Track>,
        followedArtists: List<FollowedArtistEntity>,
        fallbackTracks: List<Track> = emptyList(),
        cachedAvatars: Map<String, String> = emptyMap()
    ): List<HomeArtistItem> {
        data class MutableArtistCandidate(
            val key: String,
            var displayName: String,
            var hasOfficialName: Boolean,
            var browseId: String?,
            var genre: String,
            var avatarUrl: String?,
            var score: Double,
            var playCount: Int,
            var isSubscribedOrFollowed: Boolean
        )

        val candidates = LinkedHashMap<String, MutableArtistCandidate>()

        fun upsert(
            rawName: String?,
            weight: Double,
            browseId: String? = null,
            genre: String? = null,
            avatarUrl: String? = null,
            isOfficialSource: Boolean = false,
            countAsPlay: Boolean = false
        ) {
            val cleanName = ArtistNameNormalizer.extractPrimaryDisplayName(rawName) ?: return
            val key = ArtistNameNormalizer.normalizationKey(cleanName) ?: return
            val cleanBrowseId = browseId?.removePrefix("MPLA")?.takeIf { it.isNotBlank() }
            val validAvatar = avatarUrl?.takeIf { it.startsWith("http") } ?: cachedAvatars[key]

            val existing = candidates[key]
            if (existing == null) {
                candidates[key] = MutableArtistCandidate(
                    key = key,
                    displayName = cleanName,
                    hasOfficialName = isOfficialSource,
                    browseId = cleanBrowseId,
                    genre = genre?.takeIf { it.isNotBlank() } ?: "YouTube Music",
                    avatarUrl = validAvatar,
                    score = weight,
                    playCount = if (countAsPlay) 1 else 0,
                    isSubscribedOrFollowed = isOfficialSource
                )
            } else {
                existing.score += weight
                if (countAsPlay) existing.playCount += 1
                if (isOfficialSource && !existing.hasOfficialName) {
                    existing.displayName = cleanName
                    existing.hasOfficialName = true
                }
                if (isOfficialSource) {
                    existing.isSubscribedOrFollowed = true
                }
                if (existing.browseId.isNullOrBlank() && cleanBrowseId != null) {
                    existing.browseId = cleanBrowseId
                }
                if (existing.avatarUrl.isNullOrBlank() && validAvatar != null) {
                    existing.avatarUrl = validAvatar
                }
                if (isOfficialSource && !genre.isNullOrBlank()) {
                    existing.genre = genre
                }
            }
        }

        // 1. Historial real de reproducción (mayor peso a los más recientes y frecuentes)
        historyTracks.forEachIndexed { index, track ->
            val recencyBonus = (12 - index).coerceAtLeast(0) * 0.5
            upsert(
                rawName = track.artist,
                weight = 3.0 + recencyBonus,
                genre = "Escuchado recientemente",
                countAsPlay = true
            )
        }

        // 2. Canciones marcadas con Me gusta en YouTube Music
        likedSongs.forEach { track ->
            upsert(
                rawName = track.artist,
                weight = 4.0,
                genre = "De tus Me gusta",
                countAsPlay = true
            )
        }

        // 3. Biblioteca sincronizada de YouTube Music
        librarySongs.forEach { track ->
            upsert(
                rawName = track.artist,
                weight = 2.5,
                genre = "Tu biblioteca",
                countAsPlay = true
            )
        }

        // 4. Artistas suscritos en YouTube Music
        subscribedArtists.forEachIndexed { index, artist ->
            val orderBonus = (10 - index).coerceAtLeast(0) * 0.15
            upsert(
                rawName = artist.name,
                weight = 5.0 + orderBonus,
                browseId = artist.id,
                genre = artist.genre.ifBlank { "Suscrito" },
                avatarUrl = artist.avatarUrl,
                isOfficialSource = true
            )
        }

        // 5. Artistas seguidos en Room
        followedArtists.forEach { followed ->
            upsert(
                rawName = followed.name,
                weight = 4.5,
                browseId = followed.browseId?.takeIf { it.isNotBlank() } ?: followed.artistId,
                genre = "Siguiendo",
                avatarUrl = followed.thumbnailUrl,
                isOfficialSource = true
            )
        }

        // Solo si todas las fuentes reales del usuario están vacías, usar pistas populares cacheadas/locales
        if (candidates.isEmpty() && fallbackTracks.isNotEmpty()) {
            fallbackTracks.forEachIndexed { index, track ->
                val bonus = (8 - index).coerceAtLeast(0) * 0.25
                upsert(
                    rawName = track.artist,
                    weight = 1.0 + bonus,
                    genre = "Destacado"
                )
            }
        }

        val accents = listOf(0xFFEC008C, 0xFF3949AB, 0xFFF7941D, 0xFF00695C, 0xFF5E35B1, 0xFFD81B60)
        return candidates.values
            .sortedWith(
                compareByDescending<MutableArtistCandidate> { it.score }
                    .thenByDescending { it.playCount }
                    .thenByDescending { it.isSubscribedOrFollowed }
                    .thenBy { it.displayName.lowercase(Locale.ROOT) }
            )
            .take(MAX_HOME_ARTISTS_COUNT)
            .mapIndexed { index, candidate ->
                val stableId = candidate.browseId?.takeIf { it.isNotBlank() }
                    ?: "artist_${candidate.key.replace(' ', '_')}"
                val subtitle = when {
                    candidate.playCount >= 2 && candidate.isSubscribedOrFollowed -> "Siguiendo · ${candidate.playCount} pistas"
                    candidate.playCount >= 2 -> "${candidate.playCount} pistas"
                    else -> candidate.genre
                }
                HomeArtistItem(
                    id = stableId,
                    name = candidate.displayName,
                    genre = subtitle,
                    avatarUrl = candidate.avatarUrl,
                    accentHex = accents[index % accents.size]
                )
            }
    }

    private fun enrichHomeArtistsAvatarsAsync(
        artists: List<HomeArtistItem>,
        allowNetwork: Boolean
    ) {
        artistAvatarEnrichJob?.cancel()
        if (!allowNetwork || artists.isEmpty()) return

        val missing = artists
            .filter { it.avatarUrl.isNullOrBlank() || !it.avatarUrl.startsWith("http") }
            .take(MAX_HOME_ARTISTS_COUNT)
        if (missing.isEmpty()) return

        artistAvatarEnrichJob = viewModelScope.launch(Dispatchers.IO) {
            val resolvedMap = HashMap<String, String>()
            for (batch in missing.chunked(2)) {
                ensureActive()
                val batchResults = coroutineScope {
                    batch.map { artist ->
                        async {
                            val key = ArtistNameNormalizer.normalizationKey(artist.name) ?: return@async null
                            val url = repository.resolveArtistAvatarUrl(
                                rawArtistName = artist.name,
                                allowNetwork = true
                            )
                            if (!url.isNullOrBlank()) key to url else null
                        }
                    }.awaitAll().filterNotNull()
                }
                if (batchResults.isNotEmpty()) {
                    for ((key, url) in batchResults) {
                        resolvedMap[key] = url
                    }
                    _uiState.update { state ->
                        var changed = false
                        val updatedArtists = state.artists.map { item ->
                            val key = ArtistNameNormalizer.normalizationKey(item.name)
                            val newUrl = if (key != null) resolvedMap[key] else null
                            if (newUrl != null && (item.avatarUrl.isNullOrBlank() || !item.avatarUrl.startsWith("http"))) {
                                changed = true
                                item.copy(avatarUrl = newUrl)
                            } else {
                                item
                            }
                        }
                        val updatedSubscribed = state.onlineSubscribedArtists.map { item ->
                            val key = ArtistNameNormalizer.normalizationKey(item.name)
                            val newUrl = if (key != null) resolvedMap[key] else null
                            if (newUrl != null && (item.avatarUrl.isNullOrBlank() || !item.avatarUrl.startsWith("http"))) {
                                changed = true
                                item.copy(avatarUrl = newUrl)
                            } else {
                                item
                            }
                        }
                        if (changed) {
                            state.copy(
                                artists = updatedArtists,
                                onlineSubscribedArtists = updatedSubscribed
                            )
                        } else {
                            state
                        }
                    }
                }
            }
        }
    }

    private fun mapRemoteSubscribedArtists(
        artists: List<com.example.data.remote.ytmusic.RemoteSearchArtist>
    ): List<HomeArtistItem> {
        if (artists.isEmpty()) return emptyList()
        val accents = listOf(0xFFEC008C, 0xFF3949AB, 0xFFF7941D, 0xFF00695C, 0xFF5E35B1, 0xFFD81B60)
        val seenKeys = HashSet<String>(artists.size)
        return artists.mapIndexedNotNull { index, remote ->
            val cleanName = ArtistNameNormalizer.extractPrimaryDisplayName(remote.name) ?: return@mapIndexedNotNull null
            val key = ArtistNameNormalizer.normalizationKey(cleanName) ?: return@mapIndexedNotNull null
            if (!seenKeys.add(key)) return@mapIndexedNotNull null
            HomeArtistItem(
                id = remote.browseId.removePrefix("MPLA").ifBlank { "yt_artist_${key.replace(' ', '_')}" },
                name = cleanName,
                genre = remote.subtitle.ifBlank { "YouTube Music" },
                avatarUrl = remote.avatarUrl?.takeIf { it.startsWith("http") },
                accentHex = accents[index % accents.size]
            )
        }
    }

    private fun mapLocalArtistGroups(
        groups: List<LocalArtistGroup>,
        cachedAvatars: Map<String, String> = emptyMap()
    ): List<HomeArtistItem> {
        val accents = listOf(0xFFEC008C, 0xFF3949AB, 0xFFF7941D, 0xFF00695C, 0xFF5E35B1, 0xFFD81B60)
        return groups.mapIndexed { index, group ->
            val key = ArtistNameNormalizer.normalizationKey(group.name)
            val resolvedAvatar = (if (key != null) cachedAvatars[key] else null)
                ?: group.artworkUri?.takeIf { it.isNotBlank() }
            HomeArtistItem(
                id = group.id,
                name = group.name,
                genre = group.genre,
                avatarUrl = resolvedAvatar,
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
        artists: List<HomeArtistItem>,
        isOnlineMode: Boolean = !isLocalOnlyMode()
    ) {
        val cleanRecent = recentTracks.filterIndividualRecentTracks()
        val cleanMostPlayed = mostPlayedTracks.filterIndividualRecentTracks()
        val seedPool = if (isOnlineMode) cleanRecent else cleanRecent.ifEmpty { localTracks }
        playbackCache.seedRecentTracksIfEmpty(seedPool)
        val initialTrack = seedPool.firstOrNull()
        if (initialTrack != null) {
            playerController.seedInitialPreview(initialTrack, seedPool)
        }

        val availableCovers = if (isOnlineMode) {
            buildCoverWallUris(cleanRecent, emptyList(), artists)
        } else {
            buildCoverWallUris(cleanRecent, localTracks, artists)
        }
        _uiState.update { state ->
            state.copy(
                isOnline = isOnlineMode,
                localTracks = localTracks,
                recentlyPlayed = cleanRecent,
                mostPlayedTracks = cleanMostPlayed,
                isLoadingMostPlayed = false,
                heroSlides = slides,
                artists = artists,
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

    private fun normalizeSearchWords(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
            .split(NON_WORD_SPLIT_REGEX)
            .filter { it.isNotEmpty() }
    }

    private fun matchesWordPrefix(queryTokens: List<String>, candidateText: String): Boolean {
        if (queryTokens.isEmpty() || candidateText.isBlank()) return false
        val words = normalizeSearchWords(candidateText)
        if (words.isEmpty()) return false
        return queryTokens.all { token -> words.any { word -> word.startsWith(token) } }
    }

    private fun buildLocalSearchArtists(localTracks: List<Track>): List<SearchArtistResult> {
        return localTracks
            .groupBy { it.artist.trim().lowercase(Locale.ROOT) }
            .values
            .mapNotNull { group ->
                val lead = group.firstOrNull() ?: return@mapNotNull null
                SearchArtistResult(
                    browseId = "local_artist_${lead.artist.lowercase(Locale.ROOT)}",
                    name = lead.artist,
                    subtitle = "${group.size} canciones en dispositivo",
                    avatarUrl = group.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                )
            }
    }

    private fun filterLocalTracksForQuery(query: String, favoriteIds: Set<String>): List<Track> {
        val queryTokens = normalizeSearchWords(query)
        if (queryTokens.isEmpty()) return emptyList()
        return _uiState.value.allOfflineEntries
            .map { it.track }
            .filter { track ->
                matchesWordPrefix(queryTokens, "${track.title} ${track.artist} ${track.album}")
            }
            .distinctBy { it.id }
            .map { track -> if (track.id in favoriteIds) track.copy(isFavorite = true) else track }
    }

    private fun filterLocalPlaylistsForQuery(query: String): List<HybridPlaylist> {
        val queryTokens = normalizeSearchWords(query)
        if (queryTokens.isEmpty()) return emptyList()
        return _uiState.value.activeModeEditablePlaylists.filter { playlist ->
            matchesWordPrefix(queryTokens, "${playlist.name} ${playlist.description}") ||
                playlist.tracks.any { track ->
                    matchesWordPrefix(queryTokens, "${track.title} ${track.artist}")
                }
        }
    }

    private fun observeSearchQueries() {
        viewModelScope.launch {
            searchQueryFlow
                .debounce(SEARCH_SUGGESTIONS_DEBOUNCE_MS)
                .map { it.trim() }
                .distinctUntilChanged()
                .collectLatest { query ->
                    if (query.isEmpty()) {
                        activeSuggestionsJob?.cancel()
                        activeSuggestionsJob = null
                        activeSuggestionsGeneration.incrementAndGet()
                        activeSearchJob?.cancel()
                        activeSearchJob = null
                        activeSearchGeneration.incrementAndGet()
                        triggerSecondarySearchCallback = null
                        _uiState.update {
                            it.copy(
                                lastSubmittedSearchQuery = "",
                                isSearching = false,
                                isLoadingSecondarySearch = false,
                                searchFailed = false,
                                isShowingSearchSuggestions = false,
                                isLoadingSuggestions = false,
                                searchSuggestionsFailed = false,
                                searchTextSuggestions = emptyList(),
                                searchSuggestedSong = null,
                                searchSuggestedArtists = emptyList(),
                                searchResults = emptyList(),
                                searchRemotePlaylists = emptyList(),
                                searchLocalPlaylists = emptyList(),
                                searchArtists = emptyList(),
                                searchLocalResults = emptyList()
                            )
                        }
                        return@collectLatest
                    }

                    // Mientras el usuario escribe (y no ha enviado Enter ni tocado sugerencia),
                    // consultamos `music/get_search_suggestions` con espera de 150 ms.
                    if (_uiState.value.isShowingSearchSuggestions && !isLocalOnlyMode(userPreferences.value)) {
                        fetchLiveSuggestions(query)
                    }
                }
        }
    }

    private fun fetchLiveSuggestions(query: String) {
        activeSuggestionsJob?.cancel()
        val generation = activeSuggestionsGeneration.incrementAndGet()
        val favoriteIds = _uiState.value.favoriteTracks.map { it.id }.toSet()

        _uiState.update { state ->
            state.copy(
                isLoadingSuggestions = true,
                searchSuggestionsFailed = false
            )
        }

        activeSuggestionsJob = viewModelScope.launch {
            val outcome = runTimedSearchSource(
                sourceName = "ytm_suggestions",
                query = query
            ) {
                repository.fetchSearchSuggestions(query)
            }
            if (generation != activeSuggestionsGeneration.get()) return@launch
            if (!_uiState.value.isShowingSearchSuggestions) return@launch

            if (outcome == null) {
                _uiState.update { state ->
                    if (generation != activeSuggestionsGeneration.get() || !state.isShowingSearchSuggestions) state
                    else state.copy(
                        isLoadingSuggestions = false,
                        searchSuggestionsFailed = true,
                        searchTextSuggestions = emptyList(),
                        searchSuggestedSong = null,
                        searchSuggestedArtists = emptyList()
                    )
                }
                return@launch
            }

            _uiState.update { state ->
                if (generation != activeSuggestionsGeneration.get() || !state.isShowingSearchSuggestions) state
                else state.copy(
                    isLoadingSuggestions = false,
                    searchSuggestionsFailed = false,
                    searchTextSuggestions = outcome.textSuggestions.take(5),
                    searchSuggestedSong = null,
                    searchSuggestedArtists = emptyList()
                )
            }
        }
    }

    private fun launchIncrementalSearch(query: String) {
        activeSearchJob?.cancel()
        repository.cancelActiveSearches()
        triggerSecondarySearchCallback = null
        val generation = activeSearchGeneration.incrementAndGet()

        val favoriteIds = _uiState.value.favoriteTracks.map { it.id }.toSet()
        val localMatches = filterLocalTracksForQuery(query, favoriteIds)
        val localPlaylistMatches = filterLocalPlaylistsForQuery(query)
        val offlineOnly = isLocalOnlyMode(userPreferences.value)

        if (offlineOnly) {
            _uiState.update { state ->
                state.copy(
                    lastSubmittedSearchQuery = query,
                    isSearching = false,
                    isLoadingSecondarySearch = false,
                    searchFailed = false,
                    isShowingSearchSuggestions = false,
                    searchResults = emptyList(),
                    searchRemotePlaylists = emptyList(),
                    searchLocalPlaylists = localPlaylistMatches,
                    searchArtists = buildLocalSearchArtists(localMatches),
                    searchLocalResults = localMatches
                )
            }
            return
        }

        // Los resultados locales permanecen estrictamente en searchLocalResults, nunca como Resultado principal.
        _uiState.update { state ->
            state.copy(
                lastSubmittedSearchQuery = query,
                isSearching = true,
                isLoadingSecondarySearch = true,
                searchFailed = false,
                isShowingSearchSuggestions = false,
                searchResults = emptyList(),
                searchRemotePlaylists = emptyList(),
                searchLocalPlaylists = localPlaylistMatches,
                searchArtists = emptyList(),
                searchLocalResults = localMatches
            )
        }

        val secondaryStarted = AtomicBoolean(false)
        val remainingSecondary = AtomicInteger(3)
        val failedSecondary = AtomicInteger(0)
        val songsFailed = AtomicBoolean(false)
        val playlistsLock = Any()
        var loadedPlaylists: List<MoodPlaylistItem> = emptyList()
        var loadedAlbums: List<MoodPlaylistItem> = emptyList()

        fun mergeAndPublishPlaylists() {
            val combined = synchronized(playlistsLock) {
                (loadedPlaylists + loadedAlbums).distinctBy { it.browseId }
            }
            if (generation != activeSearchGeneration.get()) return
            _uiState.update { state ->
                if (generation != activeSearchGeneration.get()) state
                else state.copy(searchRemotePlaylists = combined)
            }
        }

        fun markSecondaryFinished(failed: Boolean) {
            if (failed) failedSecondary.incrementAndGet()
            val left = remainingSecondary.decrementAndGet()
            if (left == 0 && generation == activeSearchGeneration.get()) {
                val allFailed = songsFailed.get() && failedSecondary.get() >= 3
                _uiState.update { state ->
                    if (generation != activeSearchGeneration.get()) state
                    else state.copy(
                        isLoadingSecondarySearch = false,
                        searchFailed = state.searchFailed || allFailed
                    )
                }
            }
        }

        fun startSecondarySourcesIfNeeded(scope: kotlinx.coroutines.CoroutineScope) {
            if (!secondaryStarted.compareAndSet(false, true)) return
            if (generation != activeSearchGeneration.get()) return

            // Playlists (YouTube Music)
            scope.launch {
                val outcome = runTimedSearchSource(
                    sourceName = "ytm_playlists",
                    query = query
                ) {
                    repository.searchYouTubePlaylists(query = query, limit = 12)
                }
                if (generation != activeSearchGeneration.get()) return@launch
                if (outcome != null) {
                    synchronized(playlistsLock) { loadedPlaylists = outcome }
                    mergeAndPublishPlaylists()
                }
                markSecondaryFinished(failed = outcome == null)
            }

            // Álbumes (YouTube Music)
            scope.launch {
                val outcome = runTimedSearchSource(
                    sourceName = "ytm_albums",
                    query = query
                ) {
                    repository.searchAlbums(query = query, limit = 8)
                }
                if (generation != activeSearchGeneration.get()) return@launch
                if (outcome != null) {
                    synchronized(playlistsLock) { loadedAlbums = outcome }
                    mergeAndPublishPlaylists()
                }
                markSecondaryFinished(failed = outcome == null)
            }

            // Artistas (YouTube Music)
            scope.launch {
                val outcome = runTimedSearchSource(
                    sourceName = "ytm_artists",
                    query = query
                ) {
                    repository.searchYouTubeArtists(query = query, limit = 12)
                }
                if (generation != activeSearchGeneration.get()) return@launch
                outcome?.let { ytArtists ->
                    val seenArtistNames = HashSet<String>(ytArtists.size)
                    val mappedArtists = buildList {
                        ytArtists.forEach { artist ->
                            val key = artist.name.trim().lowercase(Locale.ROOT)
                            if (key.isNotEmpty() && seenArtistNames.add(key)) {
                                add(
                                    SearchArtistResult(
                                        browseId = artist.browseId,
                                        name = artist.name,
                                        subtitle = artist.subtitle,
                                        avatarUrl = artist.avatarUrl
                                    )
                                )
                            }
                        }
                    }
                    _uiState.update { state ->
                        if (generation != activeSearchGeneration.get()) state
                        else state.copy(searchArtists = mappedArtists)
                    }
                }
                markSecondaryFinished(failed = outcome == null)
            }
        }

        activeSearchJob = viewModelScope.launch {
            val searchScope = this
            triggerSecondarySearchCallback = { startSecondarySourcesIfNeeded(searchScope) }

            // Si el usuario ya está viendo Playlists o Artistas al enviar, arrancamos también las secundarias.
            val currentFilter = _uiState.value.searchFilter
            if (currentFilter == SearchSourceFilter.PLAYLISTS || currentFilter == SearchSourceFilter.ARTISTS) {
                startSecondarySourcesIfNeeded(searchScope)
            }

            // Fase 1: Canciones primero (emisión progresiva al llegar la primera respuesta)
            val songsOutcome = runTimedSearchSource(
                sourceName = "ytm_songs",
                query = query
            ) {
                repository.searchYouTubeTracksProgressive(
                    query = query,
                    limit = 24
                ) { partialTracks ->
                    if (generation != activeSearchGeneration.get()) return@searchYouTubeTracksProgressive
                    val hydrated = partialTracks
                        .distinctBy { it.id }
                        .map { track -> if (track.id in favoriteIds) track.copy(isFavorite = true) else track }
                    _uiState.update { state ->
                        if (generation != activeSearchGeneration.get()) state
                        else state.copy(
                            searchResults = hydrated,
                            isSearching = false
                        )
                    }
                    startSecondarySourcesIfNeeded(searchScope)
                }
            }
            if (generation != activeSearchGeneration.get()) return@launch

            if (songsOutcome != null) {
                val hydratedFinal = songsOutcome
                    .distinctBy { it.id }
                    .map { track -> if (track.id in favoriteIds) track.copy(isFavorite = true) else track }
                _uiState.update { state ->
                    if (generation != activeSearchGeneration.get()) state
                    else state.copy(
                        searchResults = if (state.searchResults.isNotEmpty()) {
                            (state.searchResults + hydratedFinal).distinctBy { it.id }
                        } else {
                            hydratedFinal
                        },
                        isSearching = false,
                        searchFailed = false
                    )
                }
            } else {
                songsFailed.set(true)
                _uiState.update { state ->
                    if (generation != activeSearchGeneration.get()) state
                    else state.copy(
                        isSearching = false,
                        searchFailed = state.searchResults.isEmpty()
                    )
                }
            }

            // Fase 2: Playlists, álbumes y artistas (si aún no arrancaron)
            startSecondarySourcesIfNeeded(searchScope)
        }
    }

    private suspend fun <T> runTimedSearchSource(
        sourceName: String,
        query: String,
        fetcher: suspend () -> Result<T>
    ): T? {
        val startNs = System.nanoTime()
        return try {
            val result = withTimeout(SEARCH_SOURCE_TIMEOUT_MS) {
                fetcher()
            }
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            result.fold(
                onSuccess = { value ->
                    val count = (value as? Collection<*>)?.size ?: -1
                    Log.d(
                        SEARCH_LOG_TAG,
                        "Fuente '$sourceName' OK (${elapsedMs}ms, items=$count, query='$query')"
                    )
                    value
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    val reason = "${err.javaClass.simpleName}: ${err.message.orEmpty()}"
                    Log.w(
                        SEARCH_LOG_TAG,
                        "Fuente '$sourceName' falló (${elapsedMs}ms, query='$query'): $reason"
                    )
                    ZuneDiagnosticLog.recordSearchError(sourceName, elapsedMs, reason)
                    null
                }
            )
        } catch (timeout: TimeoutCancellationException) {
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            Log.w(
                SEARCH_LOG_TAG,
                "Fuente '$sourceName' agotó límite de ${SEARCH_SOURCE_TIMEOUT_MS}ms (${elapsedMs}ms, query='$query')"
            )
            ZuneDiagnosticLog.recordSearchError(
                sourceName,
                elapsedMs,
                "Timeout (${SEARCH_SOURCE_TIMEOUT_MS}ms)"
            )
            null
        } catch (ce: CancellationException) {
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            Log.d(
                SEARCH_LOG_TAG,
                "Fuente '$sourceName' cancelada (${elapsedMs}ms, query='$query')"
            )
            throw ce
        } catch (err: Throwable) {
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            val reason = "${err.javaClass.simpleName}: ${err.message.orEmpty()}"
            Log.w(
                SEARCH_LOG_TAG,
                "Fuente '$sourceName' falló (${elapsedMs}ms, query='$query'): $reason"
            )
            ZuneDiagnosticLog.recordSearchError(sourceName, elapsedMs, reason)
            null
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

    private fun favoriteSyncKeysFor(trackId: String, videoId: String?): List<String> = buildList {
        val cleanId = trackId.trim()
        if (cleanId.isNotEmpty()) {
            add(cleanId)
            val stripped = cleanId.removePrefix("ytm:")
            if (stripped.isNotEmpty() && stripped != cleanId) {
                add(stripped)
            }
        }
        val cleanVideo = videoId?.trim().orEmpty()
        if (cleanVideo.isNotEmpty()) {
            add(cleanVideo)
            add("ytm:$cleanVideo")
        }
    }

    private fun markTrackPendingFavoriteState(trackId: String, videoId: String?, liked: Boolean) {
        val expiresAt = System.currentTimeMillis() + PENDING_LIKE_OVERRIDE_TTL_MS
        val keys = favoriteSyncKeysFor(trackId, videoId)
        if (liked) {
            keys.forEach {
                pendingUnlikedTrackKeys.remove(it)
                pendingLikedTrackKeys[it] = expiresAt
            }
        } else {
            keys.forEach {
                pendingLikedTrackKeys.remove(it)
                pendingUnlikedTrackKeys[it] = expiresAt
            }
        }
    }

    private fun isPendingUnliked(track: Track): Boolean {
        val now = System.currentTimeMillis()
        return favoriteSyncKeysFor(track.id, track.videoId).any { key ->
            val expires = pendingUnlikedTrackKeys[key] ?: return@any false
            if (expires > now) true else {
                pendingUnlikedTrackKeys.remove(key)
                false
            }
        }
    }

    private fun isPendingLiked(track: Track): Boolean {
        val now = System.currentTimeMillis()
        return favoriteSyncKeysFor(track.id, track.videoId).any { key ->
            val expires = pendingLikedTrackKeys[key] ?: return@any false
            if (expires > now) true else {
                pendingLikedTrackKeys.remove(key)
                false
            }
        }
    }

    private fun pruneExpiredLikeOverrides() {
        val now = System.currentTimeMillis()
        pendingUnlikedTrackKeys.entries.removeIf { it.value <= now }
        pendingLikedTrackKeys.entries.removeIf { it.value <= now }
    }

    private companion object {
        private const val PENDING_LIKE_OVERRIDE_TTL_MS = 60_000L
        private const val MAX_HOME_ARTISTS_COUNT = 20
        private const val SEARCH_SOURCE_TIMEOUT_MS = 4_000L
        private const val SEARCH_SUGGESTIONS_DEBOUNCE_MS = 150L
        private const val SEARCH_LOG_TAG = "ZuneSearch"
        private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val NON_WORD_SPLIT_REGEX = Regex("[^\\p{L}\\p{N}]+")
    }
}
