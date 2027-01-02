package com.example.data.repository

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.data.cache.BoundedLruCache
import com.example.data.cache.pruneDiskCacheDirectoryLru
import com.example.di.runCatchingCancellable
import com.example.data.local.database.DownloadedTrackDao
import com.example.data.local.database.DownloadedTrackEntity
import com.example.data.local.database.FollowedArtistDao
import com.example.data.local.database.FollowedArtistEntity
import com.example.data.local.database.HistoryDao
import com.example.data.local.database.PlaylistDao
import com.example.data.local.database.PlaylistEntity
import com.example.data.local.database.PlaylistTrackEntity
import com.example.data.local.database.PlaylistWithTracks
import com.example.data.local.database.RecentlyPlayedEntity
import com.example.data.local.database.VideoIdMappingDao
import com.example.data.local.database.VideoIdMappingEntity
import com.example.data.local.database.ZuneDatabase
import com.example.data.local.mediastore.LocalMediaScanner
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.CachedGlobalHitItem
import com.example.data.local.preferences.FavoriteArtistPreference
import com.example.data.local.preferences.ZunePreferencesDataStore
import com.example.data.remote.catalog.CatalogIds
import com.example.data.remote.metadata.MetadataChartBundle
import com.example.data.remote.metadata.MetadataProvider
import com.example.data.remote.spotify.SpotifyCatalogIds
import com.example.data.remote.spotify.SpotifyImportedPlaylistRef
import com.example.data.remote.spotify.SpotifyPublicClient
import com.example.data.remote.spotify.SpotifyPublicImportSummary
import com.example.data.remote.ytmusic.InnerTubeOfficialSearchParser
import com.example.data.remote.ytmusic.RemoteArtistAlbum
import com.example.data.remote.ytmusic.RemotePlaylistDetail
import com.example.data.remote.ytmusic.RemoteSearchArtist
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.data.remote.ytmusic.YtMusicSearchFilter
import com.example.domain.model.ArtistNameNormalizer
import com.example.domain.model.AudioFormat
import com.example.domain.model.ResolvedAudioStream
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import com.example.playback.TrackMediaMapper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.absoluteValue

/**
 * Estado de ánimo / momento o género oficial obtenido desde YouTube Music (`FEmusic_moods_and_genres`).
 */
@Immutable
data class MoodMoment(
    val id: String,
    val title: String,
    val ytMusicQuery: String,
    val pastelLightHex: Long,
    val pastelDarkHex: Long,
    val primaryStyleIndex: Int,
    val secondaryStyleIndex: Int,
    val primaryArtworkUri: String? = null,
    val secondaryArtworkUri: String? = null,
    val browseId: String = "",
    val params: String = "",
    val sectionTitle: String = "",
    val stripeColorArgb: Long? = null
)

/**
 * Playlist oficial o mezcla curada de YouTube Music asociada a un estado de ánimo.
 */
@Immutable
data class MoodPlaylistItem(
    val browseId: String,
    val title: String,
    val subtitle: String = "",
    val artworkUri: String? = null,
    val sectionTitle: String = ""
)

/**
 * Sección de playlists curadas devuelta por YouTube Music dentro de un estado de ánimo.
 */
@Immutable
data class MoodPlaylistSection(
    val title: String,
    val playlists: List<MoodPlaylistItem>
)

/**
 * Contenido completo del detalle de un estado de ánimo en YouTube Music.
 */
@Immutable
data class MoodCategoryContent(
    val title: String,
    val sections: List<MoodPlaylistSection>
)

/**
 * Playlist híbrida persistida en Room que combina pistas locales y pistas de YouTube Music.
 */
@Immutable
data class HybridPlaylist(
    val id: Long,
    val name: String,
    val description: String,
    val accountKey: String,
    val isSyncedWithAccount: Boolean,
    val tracks: List<Track>,
    val updatedAtEpochMs: Long,
    val coverArtworkUri: String? = null,
    val sourceBrowseId: String? = null
) {
    val trackCount: Int get() = tracks.size
    val localTrackCount: Int get() = tracks.count { it.isLocal }
    val remoteTrackCount: Int get() = tracks.count { it.isRemote }
    val isHybrid: Boolean get() = localTrackCount > 0 && remoteTrackCount > 0
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
    val formattedTotalDuration: String get() = Track.formatDurationMs(totalDurationMs)
    val coverUris: List<String>
        get() = (listOfNotNull(coverArtworkUri?.takeIf { it.isNotBlank() }) +
            tracks.mapNotNull { it.artworkUri?.takeIf { uri -> uri.isNotBlank() } })
            .distinct()
            .take(4)
}

/**
 * Clasificación de pistas dentro de la pestaña Local (MediaStore vs descargas offline de YouTube Music).
 */
enum class OfflineTrackOrigin {
    MEDIA_STORE,
    YOUTUBE_DOWNLOAD
}

/**
 * Pista disponible sin conexión dentro de la pestaña Local con metadatos de origen y formato.
 */
@Immutable
data class OfflineLibraryEntry(
    val track: Track,
    val origin: OfflineTrackOrigin
)

/**
 * Artista agrupado directamente desde los metadatos (`artist` / `albumArtist`, género y carátula embebida)
 * de la música local del dispositivo y las pistas descargadas offline en Room.
 */
@Immutable
data class LocalArtistGroup(
    val id: String,
    val name: String,
    val genre: String,
    val trackCount: Int,
    val artworkUri: String?,
    val tracks: List<Track>
)

/**
 * Sugerencia local aleatoria (canción o álbum/playlist local) para los Slides 2..11 del Hero en modo offline.
 */
@Immutable
data class LocalHeroSuggestionSeed(
    val id: String,
    val isPlaylist: Boolean,
    val badgeMeta: String,
    val title: String,
    val subtitle: String,
    val artworkUri: String?,
    val tracks: List<Track>
)

/**
 * Resultado de recomendaciones online obtenidas desde YouTube Music para poblar "Escuchado recientemente"
 * y el carrusel Hero cuando aún no hay historial suficiente.
 */
@Immutable
data class OnlineRecommendationBundle(
    val interleavedTracks: List<Track>,
    val groupedBySeed: List<Pair<String, List<Track>>>
)

/**
 * Resultado de la sincronización automática de playlists y biblioteca online desde YouTube Music.
 */
@Immutable
data class SyncedYouTubeLibraryResult(
    val syncedPlaylistsCount: Int = 0,
    val syncedPlaylistTracksCount: Int = 0,
    val libraryTracks: List<Track> = emptyList()
)

/**
 * Paquete completo y estrictamente online de la biblioteca de la cuenta autenticada de YouTube Music
 * (playlists, canciones, "Me gusta", historial, álbumes guardados y artistas suscritos).
 * Nunca mezcla archivos locales de `MediaStore` ni descargas offline.
 */
@Immutable
data class OnlineAccountLibraryBundle(
    val playlists: List<HybridPlaylist> = emptyList(),
    val librarySongs: List<Track> = emptyList(),
    val likedSongs: List<Track> = emptyList(),
    val historyTracks: List<Track> = emptyList(),
    val savedAlbums: List<RemoteArtistAlbum> = emptyList(),
    val subscribedArtists: List<RemoteSearchArtist> = emptyList()
)

/**
 * Instantánea local en disco del contenido principal de Home ("Escuchado recientemente",
 * "Más escuchadas", recomendaciones y carátulas del Hero wall) para pintar el primer fotograma
 * con contenido real sin bloquear el arranque esperando la red.
 */
@Immutable
@Serializable
data class HomeFeedCacheSnapshot(
    val accountKey: String = "local",
    val isOfflineMode: Boolean = false,
    val recentlyPlayed: List<Track> = emptyList(),
    val mostPlayedTracks: List<Track> = emptyList(),
    val onlineRecommendations: List<Track> = emptyList(),
    val coverWallArtworkUris: List<String> = emptyList(),
    val savedAtEpochMs: Long = 0L
)

/**
 * Repositorio central híbrido de Zune Music:
 * - Unifica MediaStore offline, descargas offline de YouTube Music (Room) y streaming directo YouTube Music.
 * - Persiste y observa el historial real de reproducción en Room (`historyDao.observeRecentlyPlayed()`).
 * - Gestiona playlists híbridas en Room sincronizadas con la cuenta activa.
 * - Busca y reproduce playlists temáticas para la pestaña "Estados de ánimo y momentos".
 */
@Singleton
class HybridMusicRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val localMediaScanner: LocalMediaScanner,
    private val youTubeMusicClient: YouTubeMusicClient,
    private val metadataProvider: MetadataProvider,
    private val spotifyPublicClient: SpotifyPublicClient,
    private val preferencesDataStore: ZunePreferencesDataStore,
    private val playlistDao: PlaylistDao,
    private val downloadedTrackDao: DownloadedTrackDao,
    private val historyDao: HistoryDao,
    private val followedArtistDao: FollowedArtistDao,
    private val videoIdMappingDao: VideoIdMappingDao,
    private val baseOkHttpClient: OkHttpClient
) {
    private val repositoryRaceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val backgroundPlaylistMatchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private data class PendingPlaylistMatch(
        val playlistId: Long,
        val sourceBrowseId: String
    )
    private val spotifyMatchPrefs by lazy {
        context.getSharedPreferences(SPOTIFY_MATCH_PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val activeBackgroundMatchJob = AtomicReference<Job?>(null)
    private val idleResumeJob = AtomicReference<Job?>(null)
    private val pendingMatchRequest = AtomicReference<PendingPlaylistMatch?>(null)
    private val lastUserActivityAtMs = AtomicLong(0L)
    private val hasCheckedPersistedPendingOnce = AtomicBoolean(false)
    private val unmatchedTrackIdsLock = Any()
    @Volatile
    private var unmatchedTrackIdsCache: LinkedHashSet<String>? = null
    private val spotifyVideoIdResetMutex = Mutex()
    @Volatile
    private var spotifyVideoIdResetChecked = false
    private val legacyMigrationJob = AtomicReference<Job?>(null)
    @Volatile
    private var legacyMigrationAttempted = false
    private val downloadClient: OkHttpClient by lazy {
        baseOkHttpClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private data class CachedOfflineTrackMeta(
        val resolvedArtist: String,
        val genre: String?,
        val embeddedArtworkUri: String?
    )

    private val offlineMetaCache = BoundedLruCache<String, CachedOfflineTrackMeta>(MAX_OFFLINE_META_CACHE)
    private val catalogToYouTubeVideoCache = BoundedLruCache<String, String>(MAX_CATALOG_VIDEO_MAP_CACHE)
    private val catalogSignatureToYouTubeVideoCache = BoundedLruCache<String, String>(MAX_CATALOG_VIDEO_MAP_CACHE)
    private val activePlaybackResolutionJob = AtomicReference<Job?>(null)
    private val activePlaybackSearchCount = AtomicInteger(0)
    @Volatile
    private var isUserPlaybackActive: Boolean = false

    /**
     * Indica al emparejador de playlists en segundo plano si la canción elegida por el usuario
     * está reproduciéndose o cargando para cancelarlo de inmediato y reanudarlo solo tras
     * 10 segundos de inactividad.
     */
    fun setPlaybackActiveForBackgroundMatching(active: Boolean) {
        val changed = isUserPlaybackActive != active
        isUserPlaybackActive = active
        if (!active && changed) {
            scheduleIdleResumeIfPending()
        }
    }

    /**
     * Cancela de inmediato el emparejamiento en segundo plano ante actividad del usuario
     * (play o búsqueda) y programa su reanudación tras 10 segundos de inactividad.
     */
    fun notifyUserActivityForBackgroundMatching(reason: String = "user_activity") {
        lastUserActivityAtMs.set(System.currentTimeMillis())
        activeBackgroundMatchJob.getAndSet(null)?.cancel(
            CancellationException("Emparejamiento pausado por $reason")
        )
        idleResumeJob.getAndSet(null)?.cancel()
        scheduleIdleResumeIfPending()
    }

    private fun isBackgroundMatchRateLimited(): Boolean {
        val untilMs = spotifyMatchPrefs.getLong(KEY_RATE_LIMIT_UNTIL_MS, 0L)
        return untilMs > System.currentTimeMillis()
    }

    private fun recordBackgroundMatchRateLimit(error: Throwable?) {
        val untilMs = System.currentTimeMillis() + BACKGROUND_MATCH_RATE_LIMIT_COOLDOWN_MS
        spotifyMatchPrefs.edit().putLong(KEY_RATE_LIMIT_UNTIL_MS, untilMs).apply()
        idleResumeJob.getAndSet(null)?.cancel()
        activeBackgroundMatchJob.getAndSet(null)?.cancel(
            CancellationException("Detenido por límite 429/reCaptcha")
        )
        Log.w(
            "HybridMusicRepo",
            "Emparejamiento Spotify detenido 15 min por 429/reCaptcha: ${error?.message ?: "rate limit"}"
        )
    }

    private fun isRateLimitOrCaptchaError(error: Throwable?): Boolean {
        if (error == null) return false
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 6) {
            val className = current.javaClass.simpleName.lowercase(Locale.US)
            if (className.contains("recaptcha") || className.contains("captcha")) {
                return true
            }
            val msg = current.message.orEmpty().lowercase(Locale.US)
            if (msg.contains("429") ||
                msg.contains("too many requests") ||
                msg.contains("recaptcha") ||
                msg.contains("captcha") ||
                msg.contains("unusual traffic") ||
                msg.contains("rate limit")
            ) {
                return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    private fun loadUnmatchedTrackIdsLocked(): LinkedHashSet<String> {
        unmatchedTrackIdsCache?.let { return it }
        val stored = spotifyMatchPrefs.getStringSet(KEY_UNMATCHED_TRACK_IDS, emptySet()).orEmpty()
        val set = LinkedHashSet<String>(stored.size.coerceAtMost(MAX_UNMATCHED_TRACK_IDS))
        stored.take(MAX_UNMATCHED_TRACK_IDS).forEach { id ->
            val clean = id.trim()
            if (clean.isNotEmpty()) set.add(clean)
        }
        unmatchedTrackIdsCache = set
        return set
    }

    private fun isTrackMarkedUnmatched(trackId: String): Boolean = synchronized(unmatchedTrackIdsLock) {
        loadUnmatchedTrackIdsLocked().contains(trackId.trim())
    }

    private fun markTrackUnmatched(trackId: String) {
        val clean = trackId.trim()
        if (clean.isEmpty()) return
        synchronized(unmatchedTrackIdsLock) {
            val set = loadUnmatchedTrackIdsLocked()
            if (!set.add(clean)) return
            while (set.size > MAX_UNMATCHED_TRACK_IDS) {
                val iterator = set.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
            spotifyMatchPrefs.edit().putStringSet(KEY_UNMATCHED_TRACK_IDS, HashSet(set)).apply()
        }
    }

    private fun clearTrackUnmatched(trackId: String) {
        val clean = trackId.trim()
        if (clean.isEmpty()) return
        synchronized(unmatchedTrackIdsLock) {
            val set = loadUnmatchedTrackIdsLocked()
            if (!set.remove(clean)) return
            spotifyMatchPrefs.edit().putStringSet(KEY_UNMATCHED_TRACK_IDS, HashSet(set)).apply()
        }
    }

    private fun isBackgroundMatchEnvironmentBusy(): Boolean {
        return activePlaybackSearchCount.get() > 0 ||
            (activePlaybackResolutionJob.get()?.isActive == true)
    }

    private fun scheduleIdleResumeIfPending() {
        if (isBackgroundMatchRateLimited()) return
        if (pendingMatchRequest.get() == null && hasCheckedPersistedPendingOnce.get()) return
        if (activeBackgroundMatchJob.get()?.isActive == true) return
        val resumeJob = backgroundPlaylistMatchScope.launch {
            delay(BACKGROUND_MATCH_IDLE_RESUME_DELAY_MS)
            if (isBackgroundMatchRateLimited() || isBackgroundMatchEnvironmentBusy()) return@launch
            val idleMs = System.currentTimeMillis() - lastUserActivityAtMs.get()
            if (idleMs < BACKGROUND_MATCH_IDLE_RESUME_DELAY_MS) {
                scheduleIdleResumeIfPending()
                return@launch
            }
            if (!isNetworkCurrentlyOnline()) return@launch
            val pending = pendingMatchRequest.get()
            if (pending != null) {
                startSequentialPlaylistVideoIdMatching(pending)
            } else if (hasCheckedPersistedPendingOnce.compareAndSet(false, true)) {
                tryStartPersistedPendingSpotifyPlaylist()
            }
        }
        val previous = idleResumeJob.getAndSet(resumeJob)
        previous?.cancel()
        resumeJob.invokeOnCompletion {
            idleResumeJob.compareAndSet(resumeJob, null)
        }
    }

    private suspend fun ensureOneTimeSpotifyVideoIdReset(): Boolean = withContext(Dispatchers.IO) {
        if (spotifyVideoIdResetChecked) return@withContext false
        if (spotifyMatchPrefs.getBoolean(KEY_SPOTIFY_VIDEO_IDS_RESET_V1, false)) {
            spotifyVideoIdResetChecked = true
            return@withContext false
        }
        spotifyVideoIdResetMutex.withLock {
            if (spotifyVideoIdResetChecked) return@withContext false
            if (spotifyMatchPrefs.getBoolean(KEY_SPOTIFY_VIDEO_IDS_RESET_V1, false)) {
                spotifyVideoIdResetChecked = true
                return@withContext false
            }
            var playlistTracksCleared = 0
            var historyTracksCleared = 0
            var mappingRowsDeleted = 0
            runCatchingCancellable {
                val playlistSpotifyEntries = playlistDao.getAllSpotifyTrackEntriesOnce()
                val historySpotifyEntries = historyDao.getAllSpotifyTracksOnce()
                val keysToDelete = LinkedHashSet<String>()
                playlistSpotifyEntries.forEach { entry ->
                    catalogToYouTubeVideoCache.remove(entry.trackId)
                    val sig = ArtistNameNormalizer.buildStreamMatchSignature(entry.artist, entry.title)
                    if (sig.isNotEmpty()) catalogSignatureToYouTubeVideoCache.remove(sig)
                    keysToDelete.addAll(buildMappingKeys(entry.trackId, entry.title, entry.artist))
                }
                historySpotifyEntries.forEach { entry ->
                    catalogToYouTubeVideoCache.remove(entry.trackId)
                    val sig = ArtistNameNormalizer.buildStreamMatchSignature(entry.artist, entry.title)
                    if (sig.isNotEmpty()) catalogSignatureToYouTubeVideoCache.remove(sig)
                    keysToDelete.addAll(buildMappingKeys(entry.trackId, entry.title, entry.artist))
                }
                keysToDelete.chunked(400).forEach { chunk ->
                    videoIdMappingDao.deleteByKeys(chunk)
                }
                mappingRowsDeleted = videoIdMappingDao.deleteAllSpotifyPrefixedMappings()
                playlistTracksCleared = playlistDao.clearAllSpotifyTrackVideoIds()
                historyTracksCleared = historyDao.clearAllSpotifyTrackVideoIds()
                synchronized(unmatchedTrackIdsLock) {
                    val set = loadUnmatchedTrackIdsLocked()
                    val removed = set.removeAll { it.startsWith(SpotifyCatalogIds.TRACK_PREFIX) }
                    if (removed) {
                        spotifyMatchPrefs.edit()
                            .putStringSet(KEY_UNMATCHED_TRACK_IDS, HashSet(set))
                            .apply()
                    }
                }
                spotifyMatchPrefs.edit()
                    .putBoolean(KEY_SPOTIFY_VIDEO_IDS_RESET_V1, true)
                    .apply()
                spotifyVideoIdResetChecked = true
                Log.i(
                    "HybridMusicRepo",
                    "Limpieza única sp_ completada: playlistTracks=$playlistTracksCleared, historyTracks=$historyTracksCleared, mappingPrefixedDeleted=$mappingRowsDeleted, mappingKeys=${keysToDelete.size}"
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w("HybridMusicRepo", "No se pudo completar la limpieza única sp_: ${err.message}")
            }
            spotifyVideoIdResetChecked
        }
    }

    private suspend fun tryStartPersistedPendingSpotifyPlaylist() {
        ensureOneTimeSpotifyVideoIdReset()
        if (isBackgroundMatchRateLimited() || isBackgroundMatchEnvironmentBusy()) return
        val candidates = runCatchingCancellable {
            playlistDao.getSpotifyPlaylistsNeedingEnrichmentOnce()
        }.getOrDefault(emptyList())
        if (candidates.isEmpty()) return
        val nextPlaylist = candidates.firstOrNull { withTracks ->
            val browseId = withTracks.playlist.sourceBrowseId?.trim().orEmpty()
            if (browseId.isEmpty()) return@firstOrNull false
            withTracks.tracks.any { entry ->
                entry.trackId.startsWith(SpotifyCatalogIds.TRACK_PREFIX) &&
                    (entry.videoId.isNullOrBlank() || entry.artworkUri.isNullOrBlank()) &&
                    !isTrackMarkedUnmatched(entry.trackId)
            }
        } ?: return
        val browseId = nextPlaylist.playlist.sourceBrowseId?.trim().orEmpty()
        val request = PendingPlaylistMatch(
            playlistId = nextPlaylist.playlist.id,
            sourceBrowseId = browseId
        )
        pendingMatchRequest.set(request)
        startSequentialPlaylistVideoIdMatching(request)
    }

    /**
     * Cancela de inmediato cualquier resolución de stream prioritaria en curso y el
     * emparejamiento de fondo para que la nueva pista seleccionada no compita con peticiones
     * obsoletas en el pool de conexiones.
     */
    fun cancelPendingStreamResolution() {
        activePlaybackResolutionJob.getAndSet(null)?.cancel(
            CancellationException("Cancelado por nueva selección de pista")
        )
        notifyUserActivityForBackgroundMatching("play_selection")
    }
    @Volatile
    private var cachedGlobalHitsTracks: List<Track> = emptyList()
    @Volatile
    private var cachedChartPlaylists: List<MoodPlaylistItem> = emptyList()
    @Volatile
    private var cachedChartAlbums: List<MoodPlaylistItem> = emptyList()
    @Volatile
    private var cachedEditorialReleases: List<MoodPlaylistItem> = emptyList()
    private data class CachedArtistAvatar(
        val url: String?,
        val fetchedAtMs: Long
    )
    private val artistAvatarCache = BoundedLruCache<String, CachedArtistAvatar>(MAX_ARTIST_AVATAR_CACHE)
    private val artistAvatarDiskMutex = Mutex()
    @Volatile
    private var artistAvatarDiskLoaded = false
    @Volatile
    private var cachedLocalScanTracks: List<Track> = emptyList()
    @Volatile
    private var cachedLocalScanAtMs: Long = 0L

    /**
     * Libera cachés no esenciales en memoria ante presión del sistema (`onTrimMemory`/`onLowMemory`)
     * sin afectar descargas en curso ni el stream activo.
     */
    fun trimMemory(aggressive: Boolean = false) {
        if (aggressive) {
            offlineMetaCache.clear()
            artistAvatarCache.clear()
            artistAvatarDiskLoaded = false
            cachedGlobalHitsTracks = emptyList()
            cachedChartPlaylists = emptyList()
            cachedChartAlbums = emptyList()
            cachedEditorialReleases = emptyList()
            cachedLocalScanTracks = emptyList()
            cachedLocalScanAtMs = 0L
            catalogToYouTubeVideoCache.trimToSize(64)
            catalogSignatureToYouTubeVideoCache.trimToSize(64)
        } else {
            offlineMetaCache.trimToSize(MAX_OFFLINE_META_CACHE / 2)
            artistAvatarCache.trimToSize(MAX_ARTIST_AVATAR_CACHE / 2)
            catalogToYouTubeVideoCache.trimToSize(MAX_CATALOG_VIDEO_MAP_CACHE / 2)
            catalogSignatureToYouTubeVideoCache.trimToSize(MAX_CATALOG_VIDEO_MAP_CACHE / 2)
        }
    }

    /**
     * Ejecuta poda LRU por fecha de último acceso (cuota 50 MB / antigüedad máxima 7 días)
     * sobre el directorio de carátulas embebidas extraídas de archivos locales.
     */
    fun pruneEmbeddedArtworkCache(): Int {
        val artDir = File(context.cacheDir, EMBEDDED_ART_CACHE_DIR)
        return pruneDiskCacheDirectoryLru(artDir)
    }

    private val snapshotJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Comprueba de forma síncrona si el dispositivo dispone actualmente de conectividad a internet
     * validada mediante [ConnectivityManager].
     */
    fun isNetworkCurrentlyOnline(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    /**
     * Observa en tiempo real los cambios de conectividad de red del sistema (Modo Avión, Wi-Fi,
     * datos móviles) mediante [ConnectivityManager.registerDefaultNetworkCallback] para alternar
     * automáticamente entre modo Online y modo Offline sin reiniciar la app.
     */
    fun observeNetworkOnline(): Flow<Boolean> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend(false)
            close()
            return@callbackFlow
        }

        trySend(isNetworkCurrentlyOnline())

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(isNetworkCurrentlyOnline())
            }

            override fun onLost(network: Network) {
                trySend(isNetworkCurrentlyOnline())
            }

            override fun onUnavailable() {
                trySend(false)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                trySend(hasInternet || isNetworkCurrentlyOnline())
            }
        }

        val registered = runCatching {
            cm.registerDefaultNetworkCallback(callback)
            true
        }.getOrDefault(false)

        awaitClose {
            if (registered) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }.distinctUntilChanged()

    /**
     * Lee desde almacenamiento interno la última instantánea en caché del feed de Home.
     * Operación estrictamente local (sin red) diseñada para hidratar el cold start antes del primer fotograma.
     */
    suspend fun loadHomeFeedSnapshot(): HomeFeedCacheSnapshot? = withContext(Dispatchers.IO) {
        val file = File(context.filesDir, HOME_FEED_SNAPSHOT_FILE)
        if (!file.exists() || file.length() <= 0L) return@withContext null
        runCatching {
            snapshotJson.decodeFromString<HomeFeedCacheSnapshot>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    /**
     * Guarda de forma atómica en disco la instantánea más reciente del feed de Home
     * (recientes, más escuchadas, recomendaciones y carátulas del Hero wall).
     */
    suspend fun saveHomeFeedSnapshot(snapshot: HomeFeedCacheSnapshot) = withContext(Dispatchers.IO) {
        runCatching {
            val target = File(context.filesDir, HOME_FEED_SNAPSHOT_FILE)
            val tmp = File(context.filesDir, "$HOME_FEED_SNAPSHOT_FILE.tmp")
            val trimmed = snapshot.copy(
                recentlyPlayed = snapshot.recentlyPlayed.distinctBy { it.id }.take(20),
                mostPlayedTracks = snapshot.mostPlayedTracks.distinctBy { it.id }.take(24),
                onlineRecommendations = snapshot.onlineRecommendations.distinctBy { it.id }.take(24),
                coverWallArtworkUris = snapshot.coverWallArtworkUris.filter { it.isNotBlank() }.distinct().take(24),
                savedAtEpochMs = System.currentTimeMillis()
            )
            tmp.writeText(snapshotJson.encodeToString(trimmed), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    /**
     * Lecturas rápidas de una sola emisión desde Room para hidratar el estado inicial sin red.
     */
    suspend fun getRecentlyPlayedOnce(limit: Int = 60): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            historyDao.observeRecentlyPlayed(limit).first().map { it.toDomain() }
        }.getOrDefault(emptyList())
    }

    suspend fun getFavoriteTracksOnce(): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            historyDao.observeFavoriteTracks().first().map { it.toDomain() }
        }.getOrDefault(emptyList())
    }

    suspend fun getDownloadedYouTubeTracksOnce(): List<OfflineLibraryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            observeDownloadedYouTubeTracks().first()
        }.getOrDefault(emptyList())
    }

    suspend fun getPlaylistsOnce(accountKey: String): List<HybridPlaylist> = withContext(Dispatchers.IO) {
        runCatching {
            observePlaylists(accountKey).first()
        }.getOrDefault(emptyList())
    }

    /**
     * Observa las playlists híbridas del usuario almacenadas en Room para la cuenta activa.
     */
    fun observePlaylists(accountKey: String): Flow<List<HybridPlaylist>> {
        val normalizedKey = accountKey.trim().ifEmpty { "local" }
        if (!hasCheckedPersistedPendingOnce.get() && idleResumeJob.get()?.isActive != true) {
            scheduleIdleResumeIfPending()
        }
        return playlistDao.observePlaylistsForAccount(normalizedKey).map { rows ->
            rows.map { it.toDomain() }
        }
    }

    /**
     * Crea una playlist híbrida nueva en Room con pistas locales y/o de YouTube Music.
     */
    suspend fun createHybridPlaylist(
        name: String,
        description: String,
        accountKey: String,
        isSignedInAccount: Boolean,
        initialTracks: List<Track>
    ): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val normalizedKey = accountKey.trim().ifEmpty { "local" }
        val coverUri = initialTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri

        val playlistId = playlistDao.insertPlaylist(
            PlaylistEntity(
                name = name.trim(),
                description = description.trim(),
                accountKey = normalizedKey,
                coverArtworkUri = coverUri,
                isSyncedWithAccount = isSignedInAccount,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )

        if (initialTracks.isNotEmpty()) {
            val entries = initialTracks.distinctBy { it.id }.mapIndexed { index, track ->
                track.toPlaylistEntity(playlistId = playlistId, positionIndex = index, addedAt = now)
            }
            playlistDao.insertPlaylistTracks(entries)
        }

        playlistId
    }

    /**
     * Añade una pista (local o YouTube Music) a una playlist híbrida existente en Room.
     */
    suspend fun addTrackToPlaylist(playlistId: Long, track: Track) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val nextPos = playlistDao.getNextPositionIndex(playlistId)
        playlistDao.insertPlaylistTrack(
            track.toPlaylistEntity(playlistId = playlistId, positionIndex = nextPos, addedAt = now)
        )
        playlistDao.updatePlaylistMeta(
            playlistId = playlistId,
            coverUri = track.artworkUri?.takeIf { it.isNotBlank() },
            updatedAt = now
        )
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String) = withContext(Dispatchers.IO) {
        playlistDao.removeTrackFromPlaylist(playlistId, trackId)
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        playlistDao.deletePlaylistById(playlistId)
    }

    suspend fun updatePlaylistDetails(
        playlistId: Long,
        name: String,
        description: String,
        isSyncedWithAccount: Boolean
    ) = withContext(Dispatchers.IO) {
        playlistDao.updatePlaylistDetails(
            playlistId = playlistId,
            name = name.trim(),
            description = description.trim(),
            coverUri = null,
            isSyncedWithAccount = isSyncedWithAccount,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * Guarda una playlist (curada, de búsqueda o compartida) en Room usando `accountKey = "shared"`,
     * garantizando persistencia local independiente de la cuenta activa o del modo sin conexión.
     * Almacena metadatos esenciales (ID de origen, título, portada, autor/fuente y pistas).
     */
    suspend fun savePlaylistToLibrary(
        sourceBrowseId: String,
        title: String,
        description: String,
        coverArtworkUri: String?,
        tracks: List<Track>
    ): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cleanBrowseId = sourceBrowseId.trim().takeIf { it.isNotEmpty() }
        val cleanTitle = title.trim().ifBlank { "Playlist guardada" }
        val cleanDescription = description.trim()
        val resolvedCover = coverArtworkUri?.takeIf { it.isNotBlank() }
            ?: tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri

        val existing = cleanBrowseId?.let { playlistDao.getBySourceBrowseId(it) }
        val playlistId = if (existing != null) {
            playlistDao.updatePlaylistDetails(
                playlistId = existing.playlist.id,
                name = cleanTitle,
                description = cleanDescription,
                coverUri = resolvedCover,
                isSyncedWithAccount = existing.playlist.isSyncedWithAccount,
                updatedAt = now
            )
            if (tracks.isNotEmpty()) {
                val existingByTrackId = existing.tracks.associateBy { it.trackId }
                playlistDao.deleteTracksForPlaylist(existing.playlist.id)
                val entries = tracks.distinctBy { it.id }.mapIndexed { index, track ->
                    val prev = existingByTrackId[track.id]
                    val prevValidVideoId = prev?.videoId?.trim()
                        ?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
                    val preservedVideoId = track.videoId?.trim()
                        ?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
                        ?: prevValidVideoId
                    val effective = if (track.isSpotifyCatalog && prev != null && prevValidVideoId != null) {
                        track.copy(
                            title = prev.title.ifBlank { track.title },
                            artist = prev.artist.ifBlank { track.artist },
                            album = prev.album.ifBlank { track.album },
                            durationMs = if (prev.durationMs > 0L) prev.durationMs else track.durationMs,
                            artworkUri = track.artworkUri?.takeIf { it.isNotBlank() }
                                ?: prev.artworkUri?.takeIf { it.isNotBlank() },
                            videoId = preservedVideoId
                        )
                    } else if (preservedVideoId != null && track.videoId.isNullOrBlank()) {
                        track.copy(videoId = preservedVideoId)
                    } else {
                        track
                    }
                    effective.toPlaylistEntity(
                        playlistId = existing.playlist.id,
                        positionIndex = index,
                        addedAt = now
                    )
                }
                playlistDao.insertPlaylistTracks(entries)
            }
            existing.playlist.id
        } else {
            val newId = playlistDao.insertPlaylist(
                PlaylistEntity(
                    name = cleanTitle,
                    description = cleanDescription,
                    accountKey = com.example.data.local.database.ZuneDatabase.SHARED_ACCOUNT_KEY,
                    coverArtworkUri = resolvedCover,
                    sourceBrowseId = cleanBrowseId,
                    isSyncedWithAccount = false,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
            if (tracks.isNotEmpty()) {
                val entries = tracks.distinctBy { it.id }.mapIndexed { index, track ->
                    track.toPlaylistEntity(
                        playlistId = newId,
                        positionIndex = index,
                        addedAt = now
                    )
                }
                playlistDao.insertPlaylistTracks(entries)
            }
            newId
        }
        playlistId
    }

    /**
     * Elimina de la biblioteca local una playlist previamente guardada por su ID local o su `sourceBrowseId`.
     */
    suspend fun removeSavedPlaylistFromLibrary(
        playlistId: Long? = null,
        sourceBrowseId: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        var removed = false
        if (playlistId != null && playlistId > 0L) {
            playlistDao.deletePlaylistById(playlistId)
            removed = true
        }
        val cleanBrowseId = sourceBrowseId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanBrowseId != null) {
            val rowsDeleted = playlistDao.deleteBySourceBrowseId(cleanBrowseId)
            if (rowsDeleted > 0) removed = true
        }
        removed
    }

    suspend fun getSavedPlaylistBySourceBrowseId(sourceBrowseId: String): HybridPlaylist? =
        withContext(Dispatchers.IO) {
            val cleanBrowseId = sourceBrowseId.trim().takeIf { it.isNotEmpty() } ?: return@withContext null
            playlistDao.getBySourceBrowseId(cleanBrowseId)?.toDomain()
        }

    /**
     * Restaura las cookies de sesión cifradas (`SAPISID`, `SID`, `HSID`, `SSID`) y `visitorData`
     * hacia [YouTubeMusicClient] / InnerTubeX.
     */
    suspend fun restorePersistedYouTubeSession(): Boolean {
        return youTubeMusicClient.restorePersistedSession()
    }

    /**
     * Limpia las cookies de sesión en WebView e InnerTubeX al cerrar sesión.
     */
    suspend fun clearYouTubeSessionCookies() {
        youTubeMusicClient.clearWebSessionCookies()
    }

    /**
     * Sincroniza automáticamente las listas de reproducción y canciones de la biblioteca online
     * de la cuenta autenticada de YouTube Music hacia Room, evitando duplicados entre reinicios
     * y preservando las pistas locales agregadas manualmente por el usuario a playlists híbridas.
     */
    suspend fun syncAuthenticatedYouTubeLibrary(
        accountKey: String
    ): Result<SyncedYouTubeLibraryResult> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val restored = youTubeMusicClient.restorePersistedSession()
            if (!restored) {
                return@runCatchingCancellable SyncedYouTubeLibraryResult()
            }

            val normalizedKey = accountKey.trim().ifEmpty { "ytm_account" }

            val (remotePlaylists, remoteLibraryTracks) = coroutineScope {
                val playlistsDeferred = async {
                    youTubeMusicClient.fetchAuthenticatedUserPlaylists(
                        maxPlaylists = 10,
                        maxTracksPerPlaylist = 40
                    ).getOrDefault(emptyList())
                }
                val libraryDeferred = async {
                    youTubeMusicClient.fetchAuthenticatedLibraryTracks(limit = 30)
                        .getOrDefault(emptyList())
                }
                playlistsDeferred.await() to libraryDeferred.await()
            }

            val existingAccountPlaylists = playlistDao.getPlaylistsForAccountOnce(normalizedKey)
            val existingSyncedByName = existingAccountPlaylists
                .filter { it.playlist.isSyncedWithAccount }
                .associateBy { it.playlist.name.trim().lowercase(Locale.ROOT) }

            val now = System.currentTimeMillis()
            var syncedCount = 0
            var syncedTracksCount = 0

            remotePlaylists.forEachIndexed { idx, remote ->
                val cleanTitle = remote.title.trim()
                if (cleanTitle.isEmpty()) return@forEachIndexed

                val matchKey = cleanTitle.lowercase(Locale.ROOT)
                val existing = existingSyncedByName[matchKey]
                val description = remote.subtitle.trim()
                    .ifBlank { "Sincronizada con YouTube Music" }
                val coverUri = remote.artworkUri
                    ?: remote.tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                val updatedAt = now - idx * 10L

                val playlistId = if (existing != null) {
                    playlistDao.updatePlaylistDetails(
                        playlistId = existing.playlist.id,
                        name = cleanTitle,
                        description = description,
                        coverUri = coverUri,
                        isSyncedWithAccount = true,
                        updatedAt = updatedAt
                    )
                    existing.playlist.id
                } else {
                    playlistDao.insertPlaylist(
                        PlaylistEntity(
                            name = cleanTitle,
                            description = description,
                            accountKey = normalizedKey,
                            coverArtworkUri = coverUri,
                            isSyncedWithAccount = true,
                            createdAtEpochMs = updatedAt,
                            updatedAtEpochMs = updatedAt
                        )
                    )
                }

                if (remote.tracks.isNotEmpty()) {
                    // Preserva pistas locales que el usuario pudiera haber añadido a una playlist híbrida
                    val preservedLocalEntries = existing?.tracks
                        ?.filter { it.source == TrackSource.LOCAL.name }
                        .orEmpty()
                    val remoteEntries = remote.tracks.distinctBy { it.id }.mapIndexed { pos, track ->
                        track.toPlaylistEntity(
                            playlistId = playlistId,
                            positionIndex = pos,
                            addedAt = now
                        )
                    }
                    val remoteTrackIds = remoteEntries.map { it.trackId }.toSet()
                    val reindexedLocals = preservedLocalEntries
                        .filterNot { it.trackId in remoteTrackIds }
                        .mapIndexed { offset, localEntry ->
                            localEntry.copy(
                                entryId = 0L,
                                playlistId = playlistId,
                                positionIndex = remoteEntries.size + offset
                            )
                        }

                    playlistDao.deleteTracksForPlaylist(playlistId)
                    playlistDao.insertPlaylistTracks(remoteEntries + reindexedLocals)
                    syncedTracksCount += remoteEntries.size
                }
                syncedCount++
            }

            val combinedLibraryTracks = (
                remoteLibraryTracks + remotePlaylists.flatMap { it.tracks.take(6) }
                ).distinctBy { it.id }

            SyncedYouTubeLibraryResult(
                syncedPlaylistsCount = syncedCount,
                syncedPlaylistTracksCount = syncedTracksCount,
                libraryTracks = combinedLibraryTracks
            )
        }
    }

    /**
     * Obtiene en paralelo todos los datos estrictamente online de la cuenta autenticada de YouTube Music
     * (`FEmusic_liked_playlists`, `FEmusic_liked_videos`, `FEmusic_history`, `FEmusic_liked_albums`,
     * `FEmusic_library_corpus_artists`) sin mezclar jamás archivos locales ni descargas offline.
     */
    suspend fun fetchOnlineAccountLibrary(
        accountKey: String
    ): Result<OnlineAccountLibraryBundle> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val restored = youTubeMusicClient.restorePersistedSession()
            if (!restored) return@runCatchingCancellable OnlineAccountLibraryBundle()

            val now = System.currentTimeMillis()
            val (remotePlaylists, likedSongs, historyTracks, savedAlbums, subscribedArtists) = coroutineScope {
                val playlistsDeferred = async {
                    youTubeMusicClient.fetchAuthenticatedUserPlaylists(
                        maxPlaylists = 15,
                        maxTracksPerPlaylist = 50
                    ).getOrDefault(emptyList())
                }
                val likedDeferred = async {
                    youTubeMusicClient.fetchAuthenticatedLikedSongs(limit = 100)
                        .getOrDefault(emptyList())
                }
                val historyDeferred = async {
                    youTubeMusicClient.fetchAuthenticatedHistoryTracks(limit = 60)
                        .getOrDefault(emptyList())
                }
                val albumsDeferred = async {
                    youTubeMusicClient.fetchAuthenticatedLikedAlbums(limit = 60)
                        .getOrDefault(emptyList())
                }
                val artistsDeferred = async {
                    youTubeMusicClient.fetchAuthenticatedSubscribedArtists(limit = 80)
                        .getOrDefault(emptyList())
                }
                OnlineFetchTuple(
                    playlists = playlistsDeferred.await(),
                    likedSongs = likedDeferred.await(),
                    historyTracks = historyDeferred.await(),
                    savedAlbums = albumsDeferred.await(),
                    subscribedArtists = artistsDeferred.await()
                )
            }

            val mappedPlaylists = remotePlaylists.mapIndexed { idx, remote ->
                val cleanRemoteTracks = remote.tracks.filter { it.isRemote }.distinctBy { it.id }
                val stableNegativeId = -((remote.browseId.hashCode().toLong().absoluteValue).coerceAtLeast(1L) + idx)
                HybridPlaylist(
                    id = stableNegativeId,
                    name = remote.title.trim().ifEmpty { "Playlist YouTube Music" },
                    description = remote.subtitle.ifBlank { "Sincronizada con YouTube Music" },
                    accountKey = accountKey,
                    isSyncedWithAccount = true,
                    tracks = cleanRemoteTracks,
                    updatedAtEpochMs = now - idx,
                    coverArtworkUri = remote.artworkUri ?: cleanRemoteTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                    sourceBrowseId = remote.browseId
                )
            }

            val cleanLiked = likedSongs.filter { it.isRemote }.distinctBy { it.id }.map { it.copy(isFavorite = true) }
            val cleanHistory = historyTracks.filter { it.isRemote }.distinctBy { it.id }
            val likedIds = cleanLiked.map { it.id }.toSet()
            val librarySongs = (cleanLiked + mappedPlaylists.flatMap { it.tracks } + cleanHistory)
                .filter { it.isRemote }
                .distinctBy { it.id }
                .map { if (it.id in likedIds && !it.isFavorite) it.copy(isFavorite = true) else it }

            OnlineAccountLibraryBundle(
                playlists = mappedPlaylists,
                librarySongs = librarySongs,
                likedSongs = cleanLiked,
                historyTracks = cleanHistory,
                savedAlbums = savedAlbums,
                subscribedArtists = subscribedArtists
            )
        }
    }

    private data class OnlineFetchTuple(
        val playlists: List<com.example.data.remote.ytmusic.RemoteYouTubePlaylist>,
        val likedSongs: List<Track>,
        val historyTracks: List<Track>,
        val savedAlbums: List<RemoteArtistAlbum>,
        val subscribedArtists: List<RemoteSearchArtist>
    )

    /**
     * Obtiene los artistas seguidos/suscritos directamente desde la cuenta de YouTube Music.
     */
    suspend fun fetchOnlineSubscribedArtists(limit: Int = 80): Result<List<RemoteSearchArtist>> =
        withContext(Dispatchers.IO) {
            youTubeMusicClient.fetchAuthenticatedSubscribedArtists(limit = limit)
        }

    /**
     * Suscribe o deja de seguir un artista en la cuenta autenticada de YouTube Music.
     */
    suspend fun setOnlineArtistSubscription(
        channelId: String,
        subscribe: Boolean
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        youTubeMusicClient.setArtistSubscription(channelId = channelId, subscribe = subscribe)
    }

    /**
     * Escanea las pistas del almacenamiento local (MediaStore: MP3, FLAC, WAV, M4A, OGG, Opus).
     */
    suspend fun scanDeviceTracks(): List<Track> = withContext(Dispatchers.IO) {
        val scanned = runCatching { localMediaScanner.scanTracks() }.getOrNull()
        if (!scanned.isNullOrEmpty()) {
            cachedLocalScanTracks = scanned
            cachedLocalScanAtMs = System.currentTimeMillis()
            scanned
        } else {
            cachedLocalScanTracks
        }
    }

    /**
     * Observa en tiempo real los cambios del MediaStore para actualizar canciones y artistas
     * locales automáticamente en cuanto se detecten archivos de audio en el dispositivo.
     */
    fun observeDeviceTracks(): Flow<List<Track>> {
        return localMediaScanner.observeLocalTracks()
    }

    /**
     * Devuelve el catálogo completo disponible sin conexión combinando MediaStore (si hay permiso)
     * y las pistas descargadas offline registradas en Room, sin realizar ninguna petición a red.
     */
    suspend fun getOfflineLibraryTracks(includeMediaStore: Boolean): List<Track> = withContext(Dispatchers.IO) {
        val deviceTracks = if (includeMediaStore) {
            runCatching { localMediaScanner.scanTracks() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val downloadedTracks = runCatching {
            observeDownloadedYouTubeTracks().first().map { it.track }
        }.getOrDefault(emptyList())

        (deviceTracks + downloadedTracks).distinctBy { it.id }
    }

    /**
     * Prioridad 1 — Observa en tiempo real el historial real del usuario en Room
     * (`historyDao.observeRecentlyPlayed()`), ordenado desde la pista reproducida más recientemente.
     */
    fun observeRecentlyPlayed(limit: Int = 60): Flow<List<Track>> {
        return historyDao.observeRecentlyPlayed(limit).map { entities ->
            entities.map { it.toDomain() }
        }
    }

    /**
     * Observa todas las canciones marcadas como "Tus me gusta" (favoritas) en Room.
     */
    fun observeFavoriteTracks(): Flow<List<Track>> {
        return historyDao.observeFavoriteTracks().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    /**
     * Registra en Room una pista reproducida para que pase inmediatamente al primer lugar
     * de "Escuchado recientemente" y persista entre reinicios de la app, preservando su estado favorito.
     */
    suspend fun recordRecentlyPlayed(track: Track) = withContext(Dispatchers.IO) {
        if (track.id.isBlank()) return@withContext
        val existingEntry = historyDao.getById(track.id)
        val existingFav = existingEntry?.isFavorite == true
        val trackToSave = if (existingFav && !track.isFavorite) {
            track.copy(isFavorite = true)
        } else {
            track
        }
        val preservedLikedAt = if (trackToSave.isFavorite) {
            existingEntry?.likedAtEpochMs?.takeIf { it > 0L } ?: System.currentTimeMillis()
        } else {
            0L
        }
        historyDao.upsertRecentlyPlayed(
            trackToSave.toRecentlyPlayedEntity(
                playedAtEpochMs = System.currentTimeMillis(),
                likedAtEpochMs = preservedLikedAt
            )
        )
        historyDao.trimHistory(keepCount = 60)

        val missingMeta = trackToSave.artworkUri.isNullOrBlank() ||
            trackToSave.album.isBlank() ||
            trackToSave.album.equals("YouTube Music", ignoreCase = true) ||
            trackToSave.album.equals("Desconocido", ignoreCase = true) ||
            trackToSave.durationMs <= 0L
        if (missingMeta && trackToSave.source == TrackSource.YOUTUBE_MUSIC && trackToSave.durationMs > 0L) {
            backgroundPlaylistMatchScope.launch {
                runCatchingCancellable {
                    enrichAndPersistSingleTrackMetadata(trackToSave, allowFallback = true)
                }
            }
        }
    }

    /**
     * Sincroniza el estado de favorito de una pista dentro de Room. Si la pista aún no existe
     * en el historial y se marca como favorita, se inserta con `playedAtEpochMs = 0L` y
     * `likedAtEpochMs = now` para persistir arriba en "Canciones" / "Tus me gusta" sin contaminar
     * el historial de reproducción.
     */
    suspend fun setTrackFavorite(track: Track, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        if (track.id.isBlank()) return@withContext
        val likedAt = if (isFavorite) System.currentTimeMillis() else 0L
        val updatedRows = historyDao.updateFavorite(track.id, isFavorite, likedAt)
        if (updatedRows == 0 && isFavorite) {
            historyDao.upsertRecentlyPlayed(
                track.copy(isFavorite = true).toRecentlyPlayedEntity(
                    playedAtEpochMs = 0L,
                    likedAtEpochMs = likedAt
                )
            )
        }
    }

    /**
     * Sincroniza el estado de favorito de una pista dentro del historial almacenado en Room.
     */
    suspend fun updateHistoryFavorite(trackId: String, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        val likedAt = if (isFavorite) System.currentTimeMillis() else 0L
        historyDao.updateFavorite(trackId, isFavorite, likedAt)
    }

    /**
     * Sincroniza "Me gusta" (`like/like`) o "Ya no me gusta" (`like/removelike`) con la cuenta
     * autenticada de YouTube Music. Si la pista es de catálogo heredado o importado sin `videoId`
     * asociado, resuelve primero el `videoId` real de 11 caracteres por título y artista.
     */
    suspend fun syncTrackLikeWithYouTubeMusic(
        track: Track,
        liked: Boolean
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val resolvedVideoId = resolveValidYouTubeVideoId(track)
            ?: return@withContext Result.failure(
                IllegalStateException("No se encontró videoId de YouTube Music para '${track.title}'")
            )
        youTubeMusicClient.setVideoLikeStatus(videoId = resolvedVideoId, liked = liked)
    }

    private suspend fun resolveValidYouTubeVideoId(track: Track): String? {
        val directCandidates = listOfNotNull(
            track.videoId?.trim(),
            track.id.removePrefix("ytm:").trim().takeIf {
                it.isNotBlank() && it != track.id && !track.isLegacyCatalog && !track.isSpotifyCatalog
            },
            track.id.trim().takeIf { !track.isLegacyCatalog && !track.isSpotifyCatalog }
        )
        directCandidates.firstOrNull { it.matches(YOUTUBE_VIDEO_ID_PATTERN) }?.let { return it }
        return resolveYouTubeVideoIdForCatalogTrack(track)
            ?.trim()
            ?.takeIf { it.matches(YOUTUBE_VIDEO_ID_PATTERN) }
    }

    /**
     * Observa de forma reactiva los artistas seguidos persistidos en Room (`accountKey = "shared"`),
     * ordenados del más reciente al más antiguo.
     */
    fun observeFollowedArtists(
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ): Flow<List<FollowedArtistEntity>> = followedArtistDao.observeFollowedArtists(accountKey)

    /**
     * Lectura única rápida de artistas seguidos desde Room para hidratar el estado inicial.
     */
    suspend fun getFollowedArtistsOnce(
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ): List<FollowedArtistEntity> = withContext(Dispatchers.IO) {
        followedArtistDao.getFollowedArtistsOnce(accountKey)
    }

    /**
     * Observa si un artista concreto está seguido en Room (`accountKey = "shared"`).
     */
    fun observeIsArtistFollowed(
        artistId: String,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ): Flow<Boolean> = followedArtistDao.observeIsArtistFollowed(artistId, accountKey)

    /**
     * Alterna el estado de seguimiento de un artista en Room bajo `accountKey = "shared"`.
     * Devuelve `true` si el artista pasó a estar seguido o `false` si dejó de seguirse.
     */
    suspend fun toggleFollowArtist(
        artistId: String,
        name: String,
        thumbnailUrl: String?,
        browseId: String?,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return@withContext false
        val cleanBrowseId = browseId?.trim()?.takeIf { it.isNotBlank() }
        val normalizedId = artistId.trim().ifBlank {
            cleanBrowseId ?: "artist_${cleanName.lowercase(Locale.ROOT)}"
        }
        val existing = followedArtistDao.getFollowedArtistsOnce(accountKey).firstOrNull { entry ->
            entry.artistId == normalizedId ||
                (cleanBrowseId != null && entry.browseId == cleanBrowseId) ||
                entry.name.trim().equals(cleanName, ignoreCase = true)
        }
        if (existing != null) {
            followedArtistDao.delete(artistId = existing.artistId, accountKey = accountKey)
            false
        } else {
            followedArtistDao.insert(
                FollowedArtistEntity(
                    artistId = normalizedId,
                    accountKey = accountKey,
                    name = cleanName,
                    thumbnailUrl = thumbnailUrl?.takeIf { it.isNotBlank() },
                    browseId = cleanBrowseId,
                    followedAt = System.currentTimeMillis()
                )
            )
            true
        }
    }

    /**
     * Elimina un artista de `followed_artists` en Room si existe coincidencia por ID, `browseId`
     * o nombre normalizado (utilizado al quitar un artista desde la pestaña Colección).
     */
    suspend fun unfollowArtistIfPresent(
        artistId: String,
        name: String,
        browseId: String? = null,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ) = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        val cleanId = artistId.trim()
        val cleanBrowseId = browseId?.trim()?.takeIf { it.isNotBlank() }
        val matches = followedArtistDao.getFollowedArtistsOnce(accountKey).filter { entry ->
            (cleanId.isNotEmpty() && entry.artistId.equals(cleanId, ignoreCase = true)) ||
                (cleanBrowseId != null && entry.browseId?.equals(cleanBrowseId, ignoreCase = true) == true) ||
                (cleanName.isNotEmpty() && entry.name.trim().equals(cleanName, ignoreCase = true))
        }
        matches.forEach { entry ->
            followedArtistDao.delete(artistId = entry.artistId, accountKey = accountKey)
        }
    }

    /**
     * Persiste explícitamente (idempotente) el seguimiento o desuscripción de un artista en Room
     * bajo `accountKey = "shared"`, evitando condiciones de carrera en pulsaciones rápidas.
     */
    suspend fun setArtistFollowed(
        artistId: String,
        name: String,
        thumbnailUrl: String?,
        browseId: String?,
        followed: Boolean,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ) = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return@withContext
        val cleanBrowseId = browseId?.trim()?.removePrefix("MPLA")?.takeIf { it.isNotBlank() }
        val normalizedId = artistId.trim().removePrefix("MPLA").ifBlank {
            cleanBrowseId ?: "artist_${cleanName.lowercase(Locale.ROOT)}"
        }
        val existingMatches = followedArtistDao.getFollowedArtistsOnce(accountKey).filter { entry ->
            entry.artistId.equals(normalizedId, ignoreCase = true) ||
                (cleanBrowseId != null && entry.browseId?.removePrefix("MPLA")?.equals(cleanBrowseId, ignoreCase = true) == true) ||
                entry.name.trim().equals(cleanName, ignoreCase = true)
        }
        if (followed) {
            val target = existingMatches.firstOrNull()
            val mergedBrowseId = cleanBrowseId?.takeIf { it.startsWith("UC", ignoreCase = true) }
                ?: target?.browseId?.removePrefix("MPLA")?.takeIf { it.startsWith("UC", ignoreCase = true) }
                ?: cleanBrowseId
                ?: target?.browseId
            val mergedThumbnail = thumbnailUrl?.takeIf { it.isNotBlank() } ?: target?.thumbnailUrl
            val targetId = target?.artistId ?: normalizedId
            followedArtistDao.insert(
                FollowedArtistEntity(
                    artistId = targetId,
                    accountKey = accountKey,
                    name = cleanName,
                    thumbnailUrl = mergedThumbnail,
                    browseId = mergedBrowseId,
                    followedAt = target?.followedAt ?: System.currentTimeMillis()
                )
            )
        } else {
            existingMatches.forEach { entry ->
                followedArtistDao.delete(artistId = entry.artistId, accountKey = accountKey)
            }
        }
    }

    /**
     * Almacena en Room el `channelId` oficial de YouTube Music (`UC...`) resuelto para un artista
     * proveniente de catálogo heredado o de la biblioteca local, reutilizándolo en futuras sincronizaciones.
     */
    suspend fun updateFollowedArtistChannelId(
        artistId: String,
        name: String,
        channelId: String,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ) = withContext(Dispatchers.IO) {
        val cleanChannelId = channelId.trim().removePrefix("MPLA")
        if (!cleanChannelId.startsWith("UC", ignoreCase = true)) return@withContext
        val cleanName = name.trim()
        val cleanId = artistId.trim().removePrefix("MPLA")
        val target = followedArtistDao.getFollowedArtistsOnce(accountKey).firstOrNull { entry ->
            (cleanId.isNotEmpty() && entry.artistId.equals(cleanId, ignoreCase = true)) ||
                (cleanName.isNotEmpty() && entry.name.trim().equals(cleanName, ignoreCase = true))
        } ?: return@withContext
        followedArtistDao.updateBrowseId(
            artistId = target.artistId,
            browseId = cleanChannelId,
            accountKey = accountKey
        )
    }

    /**
     * Resuelve el `channelId` oficial (`UC...`) de YouTube Music buscando el nombre exacto del
     * artista. Devuelve `null` si no existe coincidencia válida o falla la consulta.
     */
    suspend fun resolveYouTubeArtistChannelId(artistName: String): String? = withContext(Dispatchers.IO) {
        val cleanName = artistName.trim()
        if (cleanName.isEmpty()) return@withContext null
        val candidates = youTubeMusicClient.searchOfficialArtists(query = cleanName, limit = 8)
            .getOrNull()
            .orEmpty()
        val normalizedTarget = cleanName.lowercase(Locale.ROOT)
        val validCandidates = candidates.mapNotNull { candidate ->
            val cid = candidate.browseId.trim().removePrefix("MPLA")
            if (cid.startsWith("UC", ignoreCase = true)) candidate to cid else null
        }
        val exactMatch = validCandidates.firstOrNull { (candidate, _) ->
            candidate.name.trim().lowercase(Locale.ROOT) == normalizedTarget
        }
        (exactMatch ?: validCandidates.firstOrNull())?.second
    }

    /**
     * Prioridad 2 (Online) — Obtiene canciones recomendadas desde [YouTubeMusicClient] usando:
     * 1. Los artistas y géneros favoritos elegidos en el onboarding (`favoriteArtists` y `favoriteGenres`).
     * 2. Si no hay artistas/géneros seleccionados (o si faltan pistas para completar las columnas),
     *    carga automáticamente sugerencias musicales populares desde YouTube Music.
     */
    suspend fun fetchOnlineRecentRecommendations(
        favoriteArtists: List<FavoriteArtistPreference>,
        favoriteGenres: Set<String>,
        targetSize: Int = 15
    ): OnlineRecommendationBundle = withContext(Dispatchers.IO) {
        val seedPairs = buildList {
            favoriteArtists
                .map { it.name.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .take(4)
                .forEach { artistName -> add(artistName to artistName) }

            favoriteGenres
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .take(2)
                .forEach { genre -> add(genre to "$genre popular music hits") }

            if (isEmpty()) {
                POPULAR_ONLINE_SEEDS.forEach { (label, query) -> add(label to query) }
            }
        }

        val (initialGroups, chartBundle) = coroutineScope {
            val seedsDeferred = async {
                seedPairs.map { (label, query) ->
                    async {
                        val tracks = metadataProvider.searchTracks(query = query, limit = 10)
                            .getOrDefault(emptyList())
                        label to tracks
                    }
                }.awaitAll()
            }
            val chartDeferred = async {
                metadataProvider.fetchChart(limit = 20).getOrNull()
            }
            seedsDeferred.await() to chartDeferred.await()
        }

        val combinedGroups = initialGroups.toMutableList()
        val chartTracks = chartBundle?.tracks.orEmpty()
        if (chartTracks.isNotEmpty()) {
            combinedGroups.add(0, "Tendencias Globales" to chartTracks)
        }
        var interleaved = interleaveTrackGroups(combinedGroups)

        // Si las búsquedas iniciales arrojaron pocas pistas, completar con éxitos populares de YouTube Music
        if (interleaved.size < targetSize) {
            val existingLabels = combinedGroups.map { it.first.lowercase() }.toSet()
            val fallbackQueries = POPULAR_FALLBACK_QUERIES.filterNot { it.first.lowercase() in existingLabels }
            val fallbackGroups = coroutineScope {
                fallbackQueries.map { (label, query) ->
                    async {
                        val tracks = youTubeMusicClient.searchTracks(query = query, limit = 12)
                            .getOrDefault(emptyList())
                        label to tracks
                    }
                }.awaitAll()
            }
            combinedGroups.addAll(fallbackGroups)
            interleaved = interleaveTrackGroups(combinedGroups)
        }

        OnlineRecommendationBundle(
            interleavedTracks = interleaved,
            groupedBySeed = combinedGroups.filter { it.second.isNotEmpty() }
        )
    }

    /**
     * Combina Prioridad 1 (historial real de Room) + Prioridad 2 (respaldo online o local)
     * para garantizar que el carrusel horizontal de 3 filas en "Escuchado recientemente"
     * nunca quede vacío y mantenga intacto el relleno al reproducir nuevas pistas.
     */
    fun mergeRecentlyPlayedWithFallback(
        realHistory: List<Track>,
        fallbackPool: List<Track>,
        isOfflineMode: Boolean,
        targetSize: Int = 15
    ): List<Track> {
        val eligibleHistory = if (isOfflineMode) {
            realHistory.filter { it.isLocal }
        } else {
            realHistory.filter { it.isRemote }
        }.distinctBy { it.id }

        val historyIds = eligibleHistory.map { it.id }.toSet()
        val eligibleFallback = fallbackPool
            .asSequence()
            .filter { if (isOfflineMode) it.isLocal else it.isRemote }
            .filterNot { it.id in historyIds }
            .distinctBy { it.id }
            .toList()

        val desiredCount = maxOf(targetSize, eligibleHistory.size.coerceAtMost(24))
        return (eligibleHistory + eligibleFallback).take(desiredCount)
    }

    /**
     * Construye el listado "Escuchado recientemente" en modo sin conexión / local:
     * conserva primero las pistas escuchadas recientemente en local y rellena el resto de columnas
     * de forma aleatoria (`shuffled()`) con las canciones disponibles en la biblioteca local.
     */
    fun buildShuffledLocalRecentlyPlayed(
        recentLocal: List<Track>,
        allLocalTracks: List<Track>,
        targetSize: Int = 15
    ): List<Track> {
        val cleanPool = allLocalTracks.distinctBy { it.id }
        val cleanRecent = recentLocal
            .filter { recent -> recent.isLocal && (cleanPool.isEmpty() || cleanPool.any { it.id == recent.id }) }
            .distinctBy { it.id }
        val recentIds = cleanRecent.map { it.id }.toSet()
        val randomFill = cleanPool
            .filterNot { it.id in recentIds }
            .shuffled()

        return (cleanRecent + randomFill).take(targetSize)
    }

    private fun interleaveTrackGroups(groups: List<Pair<String, List<Track>>>): List<Track> {
        val result = mutableListOf<Track>()
        val maxLen = groups.maxOfOrNull { it.second.size } ?: 0
        for (i in 0 until maxLen) {
            groups.forEach { (_, tracks) ->
                tracks.getOrNull(i)?.let { result += it }
            }
        }
        return result.distinctBy { it.id }
    }

    /**
     * Genera hasta 10 sugerencias locales aleatorias (`shuffled().take(10)`) mezclando canciones y
     * álbumes/playlists locales extraídos de las pistas recientes locales y la biblioteca del dispositivo.
     */
    fun buildRandomLocalHeroSuggestions(
        recentLocal: List<Track>,
        allLocalTracks: List<Track>,
        maxCount: Int = 10
    ): List<LocalHeroSuggestionSeed> {
        val combinedPool = (recentLocal + allLocalTracks).distinctBy { it.id }
        if (combinedPool.isEmpty()) return emptyList()

        val candidates = mutableListOf<LocalHeroSuggestionSeed>()

        // 1. Álbumes locales (con 2 o más pistas) como playlists reproducibles
        val localAlbums = combinedPool
            .groupBy { it.album.trim() }
            .filter { (albumName, tracks) ->
                albumName.isNotBlank() &&
                    !albumName.equals("Unknown", ignoreCase = true) &&
                    !albumName.equals("Desconocido", ignoreCase = true) &&
                    tracks.size >= 2
            }

        localAlbums.forEach { (albumName, albumTracks) ->
            val cover = albumTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
            val leadArtist = albumTracks.first().artist.ifBlank { "Biblioteca local" }
            candidates += LocalHeroSuggestionSeed(
                id = "local_album_${albumName.lowercase().hashCode()}",
                isPlaylist = true,
                badgeMeta = "${albumTracks.size} pistas",
                title = albumName,
                subtitle = "$leadArtist · ${albumTracks.size} pistas locales",
                artworkUri = cover,
                tracks = albumTracks
            )
        }

        // 2. Mix aleatorio local de la biblioteca completa si hay al menos 3 canciones
        if (combinedPool.size >= 3) {
            val shuffledMix = combinedPool.shuffled().take(18)
            val cover = shuffledMix.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
            candidates += LocalHeroSuggestionSeed(
                id = "local_mix_random",
                isPlaylist = true,
                badgeMeta = "${shuffledMix.size} pistas",
                title = "Mix Local Aleatorio",
                subtitle = "Playlist · ${shuffledMix.size} pistas en tu teléfono",
                artworkUri = cover,
                tracks = shuffledMix
            )
        }

        // 3. Canciones individuales de las escuchadas recientemente y biblioteca local
        combinedPool.shuffled().forEach { track ->
            val restQueue = combinedPool.filterNot { it.id == track.id }.shuffled().take(14)
            candidates += LocalHeroSuggestionSeed(
                id = "local_song_${track.id}",
                isPlaylist = false,
                badgeMeta = track.formattedDuration,
                title = track.title,
                subtitle = "${track.artist.ifBlank { "Artista local" }} · En tu dispositivo",
                artworkUri = track.artworkUri,
                tracks = listOf(track) + restQueue
            )
        }

        return candidates.shuffled().take(maxCount)
    }

    /**
     * Extrae y agrupa automáticamente los artistas únicos leyendo metadatos reales
     * (`artist` / `albumArtist`, género y carátula embebida) de todas las canciones locales
     * (`MediaStore`) y pistas descargadas offline en Room, ordenados por cantidad de pistas
     * y reproducción reciente.
     */
    suspend fun extractOfflineArtists(
        allOfflineTracks: List<Track>,
        recentHistory: List<Track> = emptyList()
    ): List<LocalArtistGroup> = withContext(Dispatchers.IO) {
        if (allOfflineTracks.isEmpty()) return@withContext emptyList()

        // Índice de recencia por pista y por nombre de artista (menor índice = escuchado más recientemente)
        val recentRankByTrackId = mutableMapOf<String, Int>()
        val recentRankByArtistKey = mutableMapOf<String, Int>()
        recentHistory.forEachIndexed { index, track ->
            recentRankByTrackId.putIfAbsent(track.id, index)
            val normalized = normalizeOfflineArtistName(track.artist)
            if (normalized != null) {
                recentRankByArtistKey.putIfAbsent(normalized.lowercase(Locale.ROOT), index)
            }
        }

        // Inspeccionamos metadatos embebidos (albumArtist, genre, embeddedPicture) una sola vez por grupo de álbum/pista
        val representativeCache = HashMap<String, CachedOfflineTrackMeta>()
        var inspectedFilesCount = 0

        data class EnrichedOfflineEntry(
            val track: Track,
            val artistDisplayName: String,
            val genre: String?,
            val artworkUri: String?
        )

        val enriched = allOfflineTracks.mapNotNull { track ->
            val groupCacheKey = track.albumId?.let { "album:$it" } ?: "track:${track.id}"
            val meta = offlineMetaCache[track.id]
                ?: representativeCache[groupCacheKey]
                ?: if (inspectedFilesCount < MAX_METADATA_PROBE_PER_PASS) {
                    inspectedFilesCount++
                    probeOfflineTrackMetadata(track).also { probed ->
                        offlineMetaCache[track.id] = probed
                        representativeCache[groupCacheKey] = probed
                    }
                } else {
                    CachedOfflineTrackMeta(
                        resolvedArtist = normalizeOfflineArtistName(track.artist) ?: DEFAULT_UNKNOWN_ARTIST,
                        genre = null,
                        embeddedArtworkUri = null
                    )
                }

            val finalArtist = ArtistNameNormalizer.extractPrimaryDisplayName(meta.resolvedArtist)
                ?: ArtistNameNormalizer.extractPrimaryDisplayName(track.artist)
                ?: return@mapNotNull null
            val finalArtwork = track.artworkUri?.takeIf { it.isNotBlank() } ?: meta.embeddedArtworkUri

            EnrichedOfflineEntry(
                track = track,
                artistDisplayName = finalArtist,
                genre = meta.genre,
                artworkUri = finalArtwork
            )
        }

        val grouped = enriched.groupBy { it.artistDisplayName.lowercase(Locale.ROOT) }

        grouped.entries
            .map { (artistKey, items) ->
                val displayName = items
                    .groupingBy { it.artistDisplayName }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?: items.first().artistDisplayName

                val tracks = items.map { it.track }.distinctBy { it.id }
                val bestGenre = items
                    .mapNotNull { it.genre?.takeIf { g -> g.isNotBlank() } }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?: if (tracks.size == 1) "1 pista · Local" else "${tracks.size} pistas · Local"

                val bestArtwork = items.firstNotNullOfOrNull { it.artworkUri?.takeIf { uri -> uri.isNotBlank() } }

                val minTrackRecentRank = tracks.minOfOrNull { recentRankByTrackId[it.id] ?: Int.MAX_VALUE }
                    ?: Int.MAX_VALUE
                val artistRecentRank = recentRankByArtistKey[artistKey] ?: Int.MAX_VALUE
                val bestRecentRank = minOf(minTrackRecentRank, artistRecentRank)

                Triple(
                    LocalArtistGroup(
                        id = "local_artist_${artistKey.hashCode()}",
                        name = displayName,
                        genre = bestGenre,
                        trackCount = tracks.size,
                        artworkUri = bestArtwork,
                        tracks = tracks
                    ),
                    bestRecentRank,
                    artistKey
                )
            }
            .sortedWith(
                compareByDescending<Triple<LocalArtistGroup, Int, String>> { it.first.trackCount }
                    .thenBy { it.second }
                    .thenBy { it.third }
            )
            .map { it.first }
    }

    /**
     * Agrupa los artistas de forma síncrona directamente desde la lista de pistas locales/offline,
     * normalizando colaboraciones, sufijos de canal y filtrando marcadores inválidos.
     */
    fun groupLocalArtists(
        allLocalTracks: List<Track>,
        recentHistory: List<Track> = emptyList()
    ): List<LocalArtistGroup> {
        if (allLocalTracks.isEmpty()) return emptyList()
        val recentRankByArtistKey = mutableMapOf<String, Int>()
        recentHistory.forEachIndexed { index, track ->
            ArtistNameNormalizer.normalizationKey(track.artist)?.let { key ->
                recentRankByArtistKey.putIfAbsent(key, index)
            }
        }

        val normalizedEntries = allLocalTracks.mapNotNull { track ->
            val display = ArtistNameNormalizer.extractPrimaryDisplayName(track.artist)
                ?: return@mapNotNull null
            display to track
        }
        if (normalizedEntries.isEmpty()) return emptyList()

        return normalizedEntries
            .groupBy { (display, _) -> display.lowercase(Locale.ROOT) }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<Pair<String, Track>>>> { it.value.size }
                    .thenBy { recentRankByArtistKey[it.key] ?: Int.MAX_VALUE }
                    .thenBy { it.key }
            )
            .map { (artistKey, pairs) ->
                val displayName = pairs
                    .groupingBy { it.first }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?: pairs.first().first
                val artistTracks = pairs.map { it.second }.distinctBy { it.id }
                val artwork = artistTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                val trackLabel = if (artistTracks.size == 1) {
                    "1 pista · Local"
                } else {
                    "${artistTracks.size} pistas · Local"
                }
                LocalArtistGroup(
                    id = "local_artist_${artistKey.hashCode()}",
                    name = displayName,
                    genre = trackLabel,
                    trackCount = artistTracks.size,
                    artworkUri = artwork,
                    tracks = artistTracks
                )
            }
    }

    private fun probeOfflineTrackMetadata(track: Track): CachedOfflineTrackMeta {
        val fallbackArtist = normalizeOfflineArtistName(track.artist) ?: DEFAULT_UNKNOWN_ARTIST
        if (track.mediaUri.isBlank()) {
            return CachedOfflineTrackMeta(fallbackArtist, null, null)
        }

        val retriever = MediaMetadataRetriever()
        return try {
            val parsedUri = Uri.parse(track.mediaUri)
            when (parsedUri.scheme) {
                "content" -> retriever.setDataSource(context, parsedUri)
                "file" -> {
                    val path = parsedUri.path
                    if (!path.isNullOrBlank() && File(path).exists()) {
                        retriever.setDataSource(path)
                    } else {
                        return CachedOfflineTrackMeta(fallbackArtist, null, null)
                    }
                }
                else -> return CachedOfflineTrackMeta(fallbackArtist, null, null)
            }

            val rawAlbumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            val rawArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val rawGenre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)

            val cleanedAlbumArtist = normalizeOfflineArtistName(rawAlbumArtist)
                ?.takeUnless { isCompilationArtistPlaceholder(it) }
            val cleanedArtist = normalizeOfflineArtistName(rawArtist)
            val resolvedArtist = cleanedAlbumArtist ?: cleanedArtist ?: fallbackArtist
            val resolvedGenre = normalizeGenreMetadata(rawGenre)

            val embeddedArtUri = if (track.artworkUri.isNullOrBlank()) {
                extractAndCacheEmbeddedArtwork(track.id, retriever)
            } else {
                null
            }

            CachedOfflineTrackMeta(
                resolvedArtist = resolvedArtist,
                genre = resolvedGenre,
                embeddedArtworkUri = embeddedArtUri
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w("HybridMusicRepo", "Error leyendo metadatos offline de ${track.id}: ${e.message}")
            CachedOfflineTrackMeta(fallbackArtist, null, null)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractAndCacheEmbeddedArtwork(
        trackId: String,
        retriever: MediaMetadataRetriever
    ): String? {
        val bytes = runCatching { retriever.embeddedPicture }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        return runCatching {
            val artDir = File(context.cacheDir, EMBEDDED_ART_CACHE_DIR).apply {
                if (!exists()) mkdirs()
            }
            val safeKey = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val outFile = File(artDir, "art_${safeKey}.jpg")
            if (!outFile.exists() || outFile.length() <= 0L) {
                FileOutputStream(outFile).use { it.write(bytes) }
            } else {
                outFile.setLastModified(System.currentTimeMillis())
            }
            Uri.fromFile(outFile).toString()
        }.getOrNull()
    }

    private fun normalizeOfflineArtistName(raw: String?): String? {
        return ArtistNameNormalizer.extractPrimaryDisplayName(raw)
    }

    private fun isCompilationArtistPlaceholder(artistName: String): Boolean {
        val lower = artistName.lowercase(Locale.ROOT)
        return lower == "various artists" ||
            lower == "varios artistas" ||
            lower == "various" ||
            lower == "compilation"
    }

    private fun normalizeGenreMetadata(rawGenre: String?): String? {
        val trimmed = rawGenre?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val numericOnly = Regex("^\\(?(\\d{1,3})\\)?$").matchEntire(trimmed)
        if (numericOnly != null) {
            val code = numericOnly.groupValues[1].toIntOrNull()
            return code?.let { ID3V1_GENRE_MAP[it] }
        }
        val stripped = trimmed.replace(Regex("^\\(\\d{1,3}\\)\\s*"), "").trim()
        return stripped.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
    }

    /**
     * Observa las pistas descargadas offline desde YouTube Music y registradas en Room.
     */
    fun observeDownloadedYouTubeTracks(): Flow<List<OfflineLibraryEntry>> {
        return downloadedTrackDao.observeDownloadedTracks().map { entities ->
            entities.mapNotNull { entity ->
                val audioFile = File(entity.localFilePath)
                if (!audioFile.exists() || audioFile.length() <= 0L) {
                    null
                } else {
                    OfflineLibraryEntry(
                        track = entity.toLocalPlayableTrack(audioFile),
                        origin = OfflineTrackOrigin.YOUTUBE_DOWNLOAD
                    )
                }
            }
        }
    }

    /**
     * Descarga el stream directo sin anuncios de una pista de YouTube Music al almacenamiento privado
     * de la app y la registra en Room para que aparezca de inmediato en la pestaña Local.
     */
    suspend fun downloadYouTubeTrackOffline(
        track: Track,
        preferOpus: Boolean = true,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH
    ): Result<Track> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val trackForResolution = if (track.videoId.isNullOrBlank()) {
                val matchedVideoId = resolveYouTubeVideoIdForCatalogTrack(track)
                    ?: throw IllegalStateException("No se encontró audio en YouTube Music para ${track.title}")
                track.copy(videoId = matchedVideoId)
            } else {
                track
            }
            val resolved = youTubeMusicClient.resolveTrackForPlayback(
                track = trackForResolution,
                preferOpus = preferOpus,
                qualityPreset = qualityPreset
            ).getOrThrow()
            val (ytEnriched, stream) = resolved
            val enrichedTrack = if (track.isLegacyCatalog) {
                ytEnriched.copy(
                    id = track.id,
                    title = track.title.ifBlank { ytEnriched.title },
                    artist = track.artist.ifBlank { ytEnriched.artist },
                    album = track.album.ifBlank { ytEnriched.album },
                    artworkUri = track.artworkUri?.takeIf { it.isNotBlank() } ?: ytEnriched.artworkUri,
                    durationMs = track.durationMs.takeIf { it > 0L } ?: ytEnriched.durationMs
                )
            } else {
                ytEnriched
            }

            val offlineDir = File(context.filesDir, OFFLINE_AUDIO_DIR).apply {
                if (!exists()) mkdirs()
            }
            val safeVideoId = stream.videoId.replace(Regex("[^a-zA-Z0-9_-]"), "")
            require(safeVideoId.isNotEmpty()) { "ID de pista inválido" }

            val extension = when (stream.audioFormat) {
                AudioFormat.OPUS -> "opus"
                AudioFormat.M4A, AudioFormat.AAC -> "m4a"
                AudioFormat.MP3 -> "mp3"
                AudioFormat.OGG -> "ogg"
                else -> "m4a"
            }

            val targetFile = File(offlineDir, "ytm_${safeVideoId}.$extension")
            val canonicalBase = offlineDir.canonicalPath + File.separator
            check(targetFile.canonicalPath.startsWith(canonicalBase)) {
                "Ruta de descarga fuera del directorio offline"
            }

            val downloadHeaders = stream.requestHeaders.ifEmpty {
                youTubeMusicClient.buildPlaybackHeadersForUrl(stream.streamUrl, videoId = stream.videoId)
            }
            val downloader = ChunkedFileDownloader(downloadClient)
            val downloaded = downloader.downloadFileChunked(
                url = stream.streamUrl,
                outputFile = targetFile,
                headers = downloadHeaders
            )
            if (!downloaded) {
                throw IllegalStateException("Error al descargar audio offline por bloques")
            }

            val fileSize = targetFile.length()
            val entity = DownloadedTrackEntity(
                trackId = enrichedTrack.id,
                videoId = stream.videoId,
                title = enrichedTrack.title,
                artist = enrichedTrack.artist,
                album = enrichedTrack.album.ifBlank { "YouTube Music Offline" },
                durationMs = enrichedTrack.durationMs,
                localFilePath = targetFile.absolutePath,
                artworkUri = enrichedTrack.artworkUri,
                mimeType = stream.mimeType,
                audioFormat = stream.audioFormat.name,
                bitrateKbps = stream.bitrateKbps,
                sizeBytes = fileSize
            )
            downloadedTrackDao.upsertDownloadedTrack(entity)
            entity.toLocalPlayableTrack(targetFile)
        }.onFailure { error ->
            if (error is kotlinx.coroutines.CancellationException) throw error
        }
    }

    suspend fun deleteDownloadedTrack(trackId: String) = withContext(Dispatchers.IO) {
        val existing = downloadedTrackDao.getById(trackId)
        if (existing != null) {
            runCatching { File(existing.localFilePath).delete() }
            downloadedTrackDao.deleteById(trackId)
        }
    }

    /**
     * Elimina los archivos locales descargados correspondientes a las pistas de una playlist,
     * manteniendo la playlist en la biblioteca. Devuelve cuántos archivos fueron eliminados.
     */
    suspend fun deleteDownloadedTracksForPlaylist(trackIds: List<String>): Int = withContext(Dispatchers.IO) {
        var deletedCount = 0
        trackIds.distinct().forEach { trackId ->
            if (downloadedTrackDao.getById(trackId) != null) {
                deleteDownloadedTrack(trackId)
                deletedCount += 1
            }
        }
        deletedCount
    }

    /**
     * Obtiene las categorías reales de "Estados de ánimo y géneros" desde el proveedor principal
     * (YouTube Music), incluyendo la sección editorial de Éxitos Globales.
     */
    suspend fun fetchYouTubeMoodCategories(): Result<List<MoodMoment>> = coroutineScope {
        val ytDeferred = async { metadataProvider.fetchMoodCategories() }
        val chartDeferred = async { metadataProvider.fetchChart(limit = 16).getOrNull() }

        val ytResult = ytDeferred.await()
        val chartBundle = chartDeferred.await()
        val chartCoverPrimary = chartBundle?.playlists?.firstOrNull()?.artworkUri
            ?: chartBundle?.tracks?.firstOrNull()?.artworkUri
        val chartCoverSecondary = chartBundle?.playlists?.getOrNull(1)?.artworkUri
            ?: chartBundle?.tracks?.getOrNull(1)?.artworkUri

        val trendingMoment = if (chartBundle != null &&
            (chartBundle.playlists.isNotEmpty() || chartBundle.albums.isNotEmpty() || chartBundle.tracks.isNotEmpty())
        ) {
            MoodMoment(
                id = "yt_mood_global_charts",
                title = "Éxitos Globales",
                ytMusicQuery = "Top Hits",
                pastelLightHex = 0xFFFCEEF5,
                pastelDarkHex = 0xFF2D1A26,
                primaryStyleIndex = 0,
                secondaryStyleIndex = 1,
                primaryArtworkUri = chartCoverPrimary,
                secondaryArtworkUri = chartCoverSecondary,
                browseId = CatalogIds.MOOD_CHARTS_BROWSE_ID,
                params = "",
                sectionTitle = "Éxitos Globales",
                stripeColorArgb = 0xFFEC008CL
            )
        } else {
            null
        }

        ytResult.fold(
            onSuccess = { remoteCategories ->
                val mapped = remoteCategories.mapIndexed { index, category ->
                    val (lightHex, darkHex) = resolveMoodPastelColors(
                        stripeColorArgb = category.stripeColorArgb,
                        index = index
                    )
                    val normalizedId = buildMoodCategoryId(category.title, category.params, index)
                    MoodMoment(
                        id = normalizedId,
                        title = category.title,
                        ytMusicQuery = category.title,
                        pastelLightHex = lightHex,
                        pastelDarkHex = darkHex,
                        primaryStyleIndex = index % 6,
                        secondaryStyleIndex = (index + 2) % 6,
                        browseId = category.browseId,
                        params = category.params,
                        sectionTitle = category.sectionTitle,
                        stripeColorArgb = category.stripeColorArgb
                    )
                }
                val combined = buildList {
                    trendingMoment?.let { add(it) }
                    addAll(mapped)
                }
                Result.success(combined)
            },
            onFailure = { error ->
                if (trendingMoment != null) {
                    Result.success(listOf(trendingMoment) + DEFAULT_MOOD_MOMENTS)
                } else {
                    Result.failure(error)
                }
            }
        )
    }

    /**
     * Consulta las playlists oficiales de YouTube Music para un estado de ánimo o momento específico.
     */
    suspend fun fetchMoodCategoryPlaylists(mood: MoodMoment): Result<MoodCategoryContent> = coroutineScope {
        if (CatalogIds.isChartsMoodId(mood.browseId)) {
            val playlistsDeferred = async { metadataProvider.fetchChartPlaylists(limit = 30) }
            val chartDeferred = async { metadataProvider.fetchChart(limit = 24) }
            val playlistsResult = playlistsDeferred.await()
            val chartResult = chartDeferred.await()

            val chartBundle = chartResult.getOrNull()
            val resolvedPlaylists = playlistsResult.getOrNull().orEmpty()
                .ifEmpty { chartBundle?.playlists.orEmpty() }
                .ifEmpty {
                    fetchGlobalHitsTracks(limit = 25, forceRefresh = false)
                        .getOrDefault(emptyList())
                        .map { it.toGlobalHitCardItem() }
                }
            val resolvedAlbums = chartBundle?.albums.orEmpty()

            if (resolvedPlaylists.isEmpty() && resolvedAlbums.isEmpty()) {
                val failure = playlistsResult.exceptionOrNull() ?: chartResult.exceptionOrNull()
                if (failure != null) {
                    return@coroutineScope Result.failure(failure)
                }
            }

            val sections = buildList {
                if (resolvedPlaylists.isNotEmpty()) {
                    add(
                        MoodPlaylistSection(
                            title = "Playlists en tendencia",
                            playlists = resolvedPlaylists
                        )
                    )
                }
                if (resolvedAlbums.isNotEmpty()) {
                    add(
                        MoodPlaylistSection(
                            title = "Álbumes destacados",
                            playlists = resolvedAlbums
                        )
                    )
                }
            }
            return@coroutineScope Result.success(
                MoodCategoryContent(
                    title = mood.title.ifBlank { "Éxitos Globales" },
                    sections = sections
                )
            )
        }

        var targetBrowseId = mood.browseId
        var targetParams = mood.params

        if (targetBrowseId.isBlank()) {
            val refreshed = metadataProvider.fetchMoodCategories().getOrNull().orEmpty()
            val normalizedTarget = normalizeMoodKey(mood.title)
            val matched = refreshed.firstOrNull { normalizeMoodKey(it.title) == normalizedTarget }
                ?: refreshed.firstOrNull {
                    normalizeMoodKey(it.title).contains(normalizedTarget) ||
                        normalizedTarget.contains(normalizeMoodKey(it.title))
                }
            if (matched != null) {
                targetBrowseId = matched.browseId
                targetParams = matched.params
            }
        }

        val ytResult = if (targetBrowseId.isNotBlank()) {
            metadataProvider.fetchMoodCategoryPlaylists(
                browseId = targetBrowseId,
                params = targetParams,
                fallbackTitle = mood.title
            )
        } else {
            Result.failure(
                IllegalStateException("No se pudo cargar la categoría ${mood.title}")
            )
        }

        ytResult.fold(
            onSuccess = { detail ->
                val ytSections = detail.sections.map { section ->
                    MoodPlaylistSection(
                        title = section.title,
                        playlists = section.playlists.map { playlist ->
                            MoodPlaylistItem(
                                browseId = playlist.browseId,
                                title = playlist.title,
                                subtitle = playlist.subtitle,
                                artworkUri = playlist.artworkUri,
                                sectionTitle = section.title
                            )
                        }
                    )
                }
                Result.success(
                    MoodCategoryContent(
                        title = detail.title.ifBlank { mood.title },
                        sections = ytSections
                    )
                )
            },
            onFailure = { error ->
                val fallbackPlaylists = metadataProvider.searchPlaylists(
                    query = mood.title.ifBlank { mood.ytMusicQuery },
                    limit = 14
                ).getOrDefault(emptyList())
                if (fallbackPlaylists.isNotEmpty()) {
                    Result.success(
                        MoodCategoryContent(
                            title = mood.title,
                            sections = listOf(
                                MoodPlaylistSection(
                                    title = "Playlists recomendadas",
                                    playlists = fallbackPlaylists
                                )
                            )
                        )
                    )
                } else {
                    Result.failure(error)
                }
            }
        )
    }

    /**
     * Recupera cabecera y listado completo de pistas de una playlist o álbum curado.
     * Las referencias legadas pendientes de migración se resuelven sin errores contra playlists
     * guardadas o búsqueda en YouTube Music.
     */
    suspend fun fetchCuratedPlaylistDetail(
        playlist: MoodPlaylistItem,
        maxTracks: Int = 60
    ): Result<com.example.data.remote.ytmusic.RemotePlaylistDetail> {
        if (playlist.browseId.startsWith(CatalogIds.LEGACY_TRACK_ITEM_PREFIX) ||
            playlist.browseId.startsWith(CATALOG_TRACK_ITEM_PREFIX)
        ) {
            val cachedTracks = getCachedGlobalHitsTracks()
            if (cachedTracks.isNotEmpty()) {
                return Result.success(
                    com.example.data.remote.ytmusic.RemotePlaylistDetail(
                        browseId = playlist.browseId,
                        title = "Éxitos Globales",
                        subtitle = "${cachedTracks.size} pistas",
                        artworkUri = playlist.artworkUri ?: cachedTracks.firstOrNull()?.artworkUri,
                        tracks = cachedTracks
                    )
                )
            }
        }
        if (CatalogIds.extractLegacyPlaylistId(playlist.browseId) != null ||
            CatalogIds.extractLegacyAlbumId(playlist.browseId) != null
        ) {
            val saved = playlistDao.getBySourceBrowseId(playlist.browseId)
            if (saved != null && saved.tracks.isNotEmpty()) {
                return Result.success(
                    RemotePlaylistDetail(
                        browseId = playlist.browseId,
                        title = saved.playlist.name.ifBlank { playlist.title },
                        subtitle = saved.playlist.description.ifBlank { playlist.subtitle },
                        artworkUri = saved.playlist.coverArtworkUri ?: playlist.artworkUri,
                        tracks = saved.toDomain().tracks
                    )
                )
            }
            val fallbackQuery = listOf(playlist.title, playlist.subtitle)
                .filter { it.isNotBlank() && ArtistNameNormalizer.cleanAlbumForSearch(it) != null }
                .joinToString(" ")
                .trim()
            if (fallbackQuery.isNotBlank()) {
                val foundTracks = metadataProvider.searchTracks(fallbackQuery, limit = maxTracks)
                    .getOrDefault(emptyList())
                if (foundTracks.isNotEmpty()) {
                    return Result.success(
                        RemotePlaylistDetail(
                            browseId = playlist.browseId,
                            title = playlist.title,
                            subtitle = playlist.subtitle,
                            artworkUri = playlist.artworkUri ?: foundTracks.firstOrNull()?.artworkUri,
                            tracks = foundTracks
                        )
                    )
                }
            }
            return Result.failure(IllegalStateException("Contenido no disponible"))
        }
        return metadataProvider.fetchPlaylistDetail(
            browseId = playlist.browseId,
            fallbackTitle = playlist.title,
            fallbackSubtitle = playlist.subtitle,
            fallbackArtworkUri = playlist.artworkUri,
            maxTracks = maxTracks
        )
    }

    /**
     * Busca en YouTube Music canciones y mezclas para el estado de ánimo/momento seleccionado.
     */
    suspend fun searchMoodTracks(mood: MoodMoment, limit: Int = 18): Result<List<Track>> {
        return metadataProvider.searchTracks(query = mood.ytMusicQuery, limit = limit)
    }

    /**
     * Búsqueda directa de canciones oficiales en YouTube Music mediante [MetadataProvider].
     */
    suspend fun searchYouTubeTracks(
        query: String,
        limit: Int = 15,
        preserveOriginalOrderOnLyricsMatch: Boolean = false
    ): Result<List<Track>> {
        return metadataProvider.searchTracks(
            query = query,
            limit = limit,
            preserveOriginalOrderOnLyricsMatch = preserveOriginalOrderOnLyricsMatch
        )
    }

    /**
     * Sugerencias en vivo desde `music/get_search_suggestions` de YouTube Music (sin caché).
     */
    suspend fun fetchSearchSuggestions(
        query: String
    ): Result<com.example.data.remote.ytmusic.SearchSuggestionsResult> {
        return youTubeMusicClient.fetchSearchSuggestions(query)
    }

    /**
     * Búsqueda progresiva de canciones oficiales en YouTube Music que emite tan pronto llega
     * la primera respuesta.
     */
    suspend fun searchYouTubeTracksProgressive(
        query: String,
        limit: Int = 24,
        onPartialResult: (List<Track>) -> Unit
    ): Result<List<Track>> {
        return youTubeMusicClient.searchTracksProgressive(
            query = query,
            limit = limit,
            onPartialResult = onPartialResult
        )
    }

    /**
     * Cancela de inmediato las búsquedas de respaldo en curso sobre NewPipe/OkHttp.
     */
    fun cancelActiveSearches() {
        youTubeMusicClient.cancelActiveSearches()
    }

    /**
     * Búsqueda de canciones delegada al [MetadataProvider] principal (YouTube Music).
     */
    suspend fun searchCatalogTracks(query: String, limit: Int = 20): Result<List<Track>> {
        return metadataProvider.searchTracks(query = query, limit = limit)
    }

    /**
     * Búsqueda híbrida online de canciones vía [MetadataProvider] (YouTube Music).
     */
    suspend fun searchHybridOnlineTracks(query: String, limit: Int = 24): Result<List<Track>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())
        return metadataProvider.searchTracks(query = cleanQuery, limit = limit)
            .map { it.distinctBy { track -> track.id }.take(limit) }
    }

    /**
     * Búsqueda de playlists y álbumes delegada al [MetadataProvider] principal (YouTube Music).
     */
    suspend fun searchPlaylists(query: String, limit: Int = 16): Result<List<MoodPlaylistItem>> {
        return metadataProvider.searchPlaylists(query = query, limit = limit)
    }

    suspend fun searchAlbums(query: String, limit: Int = 12): Result<List<MoodPlaylistItem>> {
        return metadataProvider.searchAlbums(query = query, limit = limit)
    }

    /**
     * Devuelve el mapa en caché (memoria LRU + archivo persistente en disco) de fotos de artistas,
     * sin realizar peticiones de red. Seguro para usarse tanto online como offline.
     */
    suspend fun getCachedArtistAvatarsMap(): Map<String, String> = withContext(Dispatchers.IO) {
        ensureArtistAvatarDiskCacheLoaded()
        val now = System.currentTimeMillis()
        buildMap {
            for ((key, entry) in artistAvatarCache.entriesSnapshot()) {
                val url = entry.url?.takeIf { it.isNotBlank() } ?: continue
                if (now - entry.fetchedAtMs <= ARTIST_AVATAR_POSITIVE_TTL_MS) {
                    put(key, url)
                }
            }
        }
    }

    /**
     * Resuelve la foto circular de un artista usando el [MetadataProvider] principal (YouTube Music)
     * con caché LRU en memoria y persistencia en disco para no repetir peticiones.
     */
    suspend fun resolveArtistAvatarUrl(
        rawArtistName: String,
        allowNetwork: Boolean = true
    ): String? = withContext(Dispatchers.IO) {
        val cleanName = ArtistNameNormalizer.extractPrimaryDisplayName(rawArtistName) ?: return@withContext null
        val key = cleanName.lowercase(Locale.ROOT)
        ensureArtistAvatarDiskCacheLoaded()

        val now = System.currentTimeMillis()
        artistAvatarCache[key]?.let { cached ->
            val ttl = if (cached.url.isNullOrBlank()) ARTIST_AVATAR_NEGATIVE_TTL_MS else ARTIST_AVATAR_POSITIVE_TTL_MS
            if (now - cached.fetchedAtMs <= ttl) {
                return@withContext cached.url?.takeIf { it.isNotBlank() }
            }
            artistAvatarCache.remove(key)
        }

        if (!allowNetwork) return@withContext null

        val searchResult = runCatchingCancellable {
            metadataProvider.searchArtists(query = cleanName, limit = 1)
        }.getOrElse { return@withContext null }

        if (searchResult.isFailure) {
            return@withContext null
        }

        val match = searchResult.getOrNull()?.firstOrNull()

        val candidateUrl = match?.let { found ->
            val foundKey = ArtistNameNormalizer.normalizationKey(found.name)
            val isExactOrPrefixMatch = foundKey != null && (
                foundKey == key ||
                    foundKey.startsWith("$key ") ||
                    key.startsWith("$foundKey ")
                )
            if (isExactOrPrefixMatch) {
                found.avatarUrl?.takeIf { it.startsWith("http") }
            } else {
                null
            }
        }

        artistAvatarCache[key] = CachedArtistAvatar(
            url = candidateUrl,
            fetchedAtMs = System.currentTimeMillis()
        )
        persistArtistAvatarDiskCache()
        candidateUrl
    }

    private suspend fun ensureArtistAvatarDiskCacheLoaded() {
        if (artistAvatarDiskLoaded) return
        artistAvatarDiskMutex.withLock {
            if (artistAvatarDiskLoaded) return
            val file = File(context.cacheDir, ARTIST_AVATAR_DISK_CACHE_FILE)
            if (file.exists() && file.length() > 0L) {
                runCatchingCancellable {
                    val root = JSONObject(file.readText())
                    val now = System.currentTimeMillis()
                    val keys = root.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val entryObj = root.optJSONObject(key) ?: continue
                        val fetchedAt = entryObj.optLong("t", 0L)
                        val url = entryObj.optString("u").takeIf { it.isNotBlank() }
                        val ttl = if (url == null) ARTIST_AVATAR_NEGATIVE_TTL_MS else ARTIST_AVATAR_POSITIVE_TTL_MS
                        if (now - fetchedAt <= ttl) {
                            artistAvatarCache[key] = CachedArtistAvatar(url = url, fetchedAtMs = fetchedAt)
                        }
                    }
                }
            }
            artistAvatarDiskLoaded = true
        }
    }

    private suspend fun persistArtistAvatarDiskCache() {
        artistAvatarDiskMutex.withLock {
            runCatchingCancellable {
                val root = JSONObject()
                val snapshot = artistAvatarCache.entriesSnapshot().takeLast(MAX_ARTIST_AVATAR_CACHE)
                for ((key, value) in snapshot) {
                    val entryObj = JSONObject().apply {
                        put("t", value.fetchedAtMs)
                        if (!value.url.isNullOrBlank()) {
                            put("u", value.url)
                        }
                    }
                    root.put(key, entryObj)
                }
                val file = File(context.cacheDir, ARTIST_AVATAR_DISK_CACHE_FILE)
                file.writeText(root.toString())
            }
        }
    }

    suspend fun searchArtists(
        query: String,
        limit: Int = 18
    ): Result<List<com.example.data.remote.ytmusic.RemoteSearchArtist>> {
        return metadataProvider.searchArtists(query = query, limit = limit)
    }

    suspend fun fetchMetadataChart(limit: Int = 24): Result<MetadataChartBundle> {
        return metadataProvider.fetchChart(limit = limit)
    }

    suspend fun fetchChartPlaylists(limit: Int = 15): Result<List<MoodPlaylistItem>> {
        val remote = metadataProvider.fetchChartPlaylists(limit = limit)
        val list = remote.getOrNull().orEmpty()
        if (list.isNotEmpty()) {
            cachedChartPlaylists = list
            return Result.success(list)
        }
        val cached = cachedChartPlaylists
        if (cached.isNotEmpty()) return Result.success(cached.take(limit))
        return remote
    }

    suspend fun fetchChartAlbums(limit: Int = 15): Result<List<MoodPlaylistItem>> {
        val remote = metadataProvider.fetchChartAlbums(limit = limit)
        val list = remote.getOrNull().orEmpty()
        if (list.isNotEmpty()) {
            cachedChartAlbums = list
            return Result.success(list)
        }
        val cached = cachedChartAlbums
        if (cached.isNotEmpty()) return Result.success(cached.take(limit))
        return remote
    }

    suspend fun fetchEditorialReleases(limit: Int = 15): Result<List<MoodPlaylistItem>> {
        val remote = metadataProvider.fetchEditorialReleases(limit = limit)
        val list = remote.getOrNull().orEmpty()
        if (list.isNotEmpty()) {
            cachedEditorialReleases = list
            return Result.success(list)
        }
        val cached = cachedEditorialReleases
        if (cached.isNotEmpty()) return Result.success(cached.take(limit))
        val chartFallback = cachedChartAlbums
        if (chartFallback.isNotEmpty()) return Result.success(chartFallback.take(limit))
        return remote
    }

    suspend fun fetchRemotePlaylistTracks(
        browseId: String,
        limit: Int = 50
    ): Result<List<Track>> {
        return metadataProvider.fetchPlaylistDetail(browseId = browseId, maxTracks = limit)
            .map { it.tracks.take(limit) }
    }

    suspend fun fetchRemoteAlbumDetail(
        browseId: String,
        maxTracks: Int = 50
    ): Result<RemotePlaylistDetail> {
        return metadataProvider.fetchAlbumDetail(browseId = browseId, maxTracks = maxTracks)
    }

    suspend fun fetchPlaylistsForQuery(
        query: String,
        limit: Int = 15
    ): Result<List<MoodPlaylistItem>> {
        return metadataProvider.searchPlaylists(query = query, limit = limit)
    }

    suspend fun fetchArtistTopTracksForAuto(
        artistName: String,
        limit: Int = 20
    ): List<Track> {
        val cleanName = artistName.trim()
        if (cleanName.isEmpty()) return emptyList()
        val artistMatch = metadataProvider.searchArtists(cleanName, limit = 3)
            .getOrNull()
            .orEmpty()
            .firstOrNull()
        val resolvedBrowseId = artistMatch?.browseId?.takeIf { it.isNotBlank() }
        if (resolvedBrowseId != null) {
            val detail = metadataProvider.fetchArtistDetail(
                browseId = resolvedBrowseId,
                fallbackName = artistMatch.name.ifBlank { cleanName },
                maxTracks = limit
            ).getOrNull()
            if (detail != null && detail.topTracks.isNotEmpty()) {
                return detail.topTracks
            }
        }
        return metadataProvider.searchTracks(cleanName, limit = limit).getOrDefault(emptyList())
    }

    /**
     * Obtiene las pistas de «Éxitos Globales» desde el [MetadataProvider] principal (YouTube Music)
     * con respaldo en la última lista persistida en DataStore.
     */
    suspend fun fetchGlobalHitsTracks(
        limit: Int = 25,
        forceRefresh: Boolean = false
    ): Result<List<Track>> {
        val remoteResult = metadataProvider.fetchGlobalHitsTracks(
            limit = limit,
            bypassCache = forceRefresh
        )
        val remoteTracks = remoteResult.getOrNull().orEmpty()
        if (remoteTracks.isNotEmpty()) {
            cachedGlobalHitsTracks = remoteTracks
            runCatching {
                preferencesDataStore.saveCachedGlobalHits(
                    remoteTracks.map { track -> track.toCachedGlobalHitItem() }
                )
            }
            return Result.success(remoteTracks)
        }

        val cachedFallback = getCachedGlobalHitsTracks()
        if (cachedFallback.isNotEmpty()) {
            return Result.success(cachedFallback)
        }

        return remoteResult.exceptionOrNull()?.let { Result.failure(it) }
            ?: Result.success(emptyList())
    }

    /**
     * Devuelve la última lista exitosa de «Éxitos Globales» almacenada en memoria o DataStore.
     */
    suspend fun getCachedGlobalHitsTracks(): List<Track> {
        val inMemory = cachedGlobalHitsTracks
        if (inMemory.isNotEmpty()) return inMemory
        val restored = preferencesDataStore.getCachedGlobalHits()
            .mapNotNull { it.toDomainTrackOrNull() }
        if (restored.isNotEmpty()) {
            cachedGlobalHitsTracks = restored
        }
        return restored
    }

    /**
     * Devuelve la última lista válida de «Éxitos Globales» mapeada a tarjetas para mostrarla
     * de inmediato mientras se actualiza en segundo plano.
     */
    suspend fun getCachedGlobalHitsCards(): List<MoodPlaylistItem> {
        return getCachedGlobalHitsTracks().map { it.toGlobalHitCardItem() }
    }

    /**
     * Obtiene las tarjetas de «Éxitos Globales» desde el proveedor principal (YouTube Music).
     */
    suspend fun fetchGlobalChartsPlaylists(
        limit: Int = 25,
        forceRefresh: Boolean = false
    ): Result<List<MoodPlaylistItem>> {
        return fetchGlobalHitsTracks(
            limit = limit,
            forceRefresh = forceRefresh
        ).map { tracks ->
            tracks.map { it.toGlobalHitCardItem() }
        }
    }

    private fun Track.toGlobalHitCardItem(): MoodPlaylistItem {
        val browseId = "$CATALOG_TRACK_ITEM_PREFIX$id"
        return MoodPlaylistItem(
            browseId = browseId,
            title = title,
            subtitle = artist,
            artworkUri = artworkUri,
            sectionTitle = "Éxitos Globales"
        )
    }

    private fun Track.toCachedGlobalHitItem(): CachedGlobalHitItem {
        return CachedGlobalHitItem(
            id = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUri = artworkUri,
            albumId = albumId,
            trackNumber = trackNumber
        )
    }

    private fun CachedGlobalHitItem.toDomainTrackOrNull(): Track? {
        val cleanId = id.trim()
        val cleanTitle = title.trim()
        if (cleanId.isEmpty() || cleanTitle.isEmpty()) return null
        val legacyNumericId = cleanId.removePrefix(CatalogIds.LEGACY_TRACK_PREFIX)
            .takeIf { cleanId.startsWith(CatalogIds.LEGACY_TRACK_PREFIX) }
            ?.toLongOrNull()
        return if (legacyNumericId != null) {
            Track(
                id = "${CatalogIds.LEGACY_TRACK_PREFIX}$legacyNumericId",
                title = cleanTitle,
                artist = artist.trim().ifBlank { "Artista desconocido" },
                album = album.trim().ifBlank { "Éxitos Globales" },
                durationMs = durationMs.coerceAtLeast(0L),
                source = TrackSource.YOUTUBE_MUSIC,
                mediaUri = "zune-dz://$legacyNumericId",
                artworkUri = artworkUri?.trim()?.takeIf { it.isNotBlank() },
                videoId = null,
                albumId = albumId,
                trackNumber = trackNumber,
                audioFormat = AudioFormat.OPUS
            )
        } else {
            val videoId = cleanId.removePrefix("ytm:").trim().takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
                ?: return null
            Track(
                id = cleanId,
                title = cleanTitle,
                artist = artist.trim().ifBlank { "Artista desconocido" },
                album = album.trim().ifBlank { "Éxitos Globales" },
                durationMs = durationMs.coerceAtLeast(0L),
                source = TrackSource.YOUTUBE_MUSIC,
                mediaUri = "zune-ytm://$videoId",
                artworkUri = artworkUri?.trim()?.takeIf { it.isNotBlank() },
                videoId = videoId,
                albumId = albumId,
                trackNumber = trackNumber,
                audioFormat = AudioFormat.OPUS
            )
        }
    }

    /**
     * Enriquecimiento puntual de una sola pista (usa respaldo iTunes con límite 20/min solo si faltan
     * datos o carátula) y persistencia en las tablas existentes de Room para no repetir consultas.
     */
    suspend fun enrichAndPersistSingleTrackMetadata(
        track: Track,
        allowFallback: Boolean = true
    ): Track = withContext(Dispatchers.IO) {
        val enriched = metadataProvider.enrichSingleTrackMetadata(
            track = track,
            allowFallback = allowFallback
        )
        if (enriched.album != track.album ||
            enriched.artworkUri != track.artworkUri ||
            enriched.durationMs != track.durationMs
        ) {
            runCatchingCancellable {
                historyDao.updateTrackMetadataInPlace(
                    trackId = enriched.id,
                    album = enriched.album,
                    durationMs = enriched.durationMs,
                    artworkUri = enriched.artworkUri,
                    videoId = enriched.videoId
                )
                playlistDao.updateTrackMetadataInPlace(
                    trackId = enriched.id,
                    album = enriched.album,
                    durationMs = enriched.durationMs,
                    artworkUri = enriched.artworkUri,
                    videoId = enriched.videoId
                )
            }
        }
        enriched
    }

    /**
     * Migra en segundo plano favoritos, playlists, historial y artistas seguidos antiguos
     * hacia IDs y metadatos de YouTube Music (`ytm:<videoId>`) conservando título, artista y
     * sin borrar ningún registro si alguna búsqueda falla.
     */
    fun scheduleLegacyCatalogMigrationIfNeeded() {
        if (legacyMigrationAttempted) return
        val existing = legacyMigrationJob.get()
        if (existing?.isActive == true) return
        legacyMigrationAttempted = true
        val job = backgroundPlaylistMatchScope.launch {
            runCatchingCancellable {
                migrateLegacyCatalogLibraryInternal()
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w("HybridMusicRepo", "Migración silenciosa pendiente: ${err.javaClass.simpleName}")
            }
        }
        legacyMigrationJob.set(job)
    }

    internal suspend fun migrateLegacyCatalogLibraryInternal() = withContext(Dispatchers.IO) {
        val legacyHistory = runCatchingCancellable {
            historyDao.getLegacyCatalogTracksOnce()
        }.getOrDefault(emptyList())
        val legacyPlaylists = runCatchingCancellable {
            playlistDao.getLegacyCatalogPlaylistsOnce()
        }.getOrDefault(emptyList())
        val legacyArtists = runCatchingCancellable {
            followedArtistDao.getLegacyCatalogArtistsOnce()
        }.getOrDefault(emptyList())

        if (legacyHistory.isEmpty() && legacyPlaylists.isEmpty() && legacyArtists.isEmpty()) {
            return@withContext
        }

        val pendingTracks = LinkedHashMap<String, Track>()
        legacyHistory.forEach { entity ->
            if (CatalogIds.isLegacyTrackId(entity.trackId)) {
                pendingTracks.putIfAbsent(entity.trackId, entity.toDomain())
            }
        }
        legacyPlaylists.forEach { plWithTracks ->
            plWithTracks.toDomain().tracks.forEach { track ->
                if (CatalogIds.isLegacyTrackId(track.id)) {
                    pendingTracks.putIfAbsent(track.id, track)
                }
            }
        }

        // 1. Migrar IDs antiguos a ytm:<videoId> en Room conservando título, artista y datos
        for ((trackId, track) in pendingTracks) {
            while (isBackgroundMatchEnvironmentBusy()) delay(500L)
            val existingVideoId = track.videoId?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
            val match = if (existingVideoId == null) {
                val cleanQuery = "${track.title} ${track.artist}".trim()
                if (cleanQuery.isBlank()) continue
                runCatchingCancellable {
                    val candidates = metadataProvider.searchTracks(query = cleanQuery, limit = 5)
                        .getOrDefault(emptyList())
                    pickStrictYouTubeMigrationMatch(track, candidates)
                }.getOrNull() ?: continue
            } else {
                null
            }

            val resolvedVideoId = existingVideoId
                ?: match?.videoId?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
                ?: continue
            val newTrackId = "ytm:$resolvedVideoId"
            val resolvedArtwork = match?.artworkUri?.takeIf { it.startsWith("http") } ?: track.artworkUri
            val resolvedAlbum = ArtistNameNormalizer.cleanAlbumForSearch(track.album)
                ?: match?.album?.takeIf { it.isNotBlank() }
                ?: track.album
            val resolvedDuration = if (track.durationMs > 0L) track.durationMs else (match?.durationMs ?: 0L)

            runCatchingCancellable {
                historyDao.migrateTrackIdToYouTube(
                    oldTrackId = trackId,
                    newTrackId = newTrackId,
                    videoId = resolvedVideoId,
                    album = resolvedAlbum,
                    durationMs = resolvedDuration,
                    artworkUri = resolvedArtwork
                )
                playlistDao.migrateTrackIdToYouTube(
                    oldTrackId = trackId,
                    newTrackId = newTrackId,
                    videoId = resolvedVideoId,
                    album = resolvedAlbum,
                    durationMs = resolvedDuration,
                    artworkUri = resolvedArtwork
                )
                cacheMappedVideoId(
                    sourceTrack = track,
                    effectiveTrack = track.copy(id = newTrackId, videoId = resolvedVideoId),
                    videoId = resolvedVideoId
                )
            }
        }

        // 2. Completar carátula de playlists legadas vacías sin borrar ni alterar sus pistas
        legacyPlaylists.forEach { plWithTracks ->
            if (plWithTracks.playlist.coverArtworkUri.isNullOrBlank()) {
                val firstCover = plWithTracks.tracks
                    .firstOrNull { !it.artworkUri.isNullOrBlank() }
                    ?.artworkUri
                if (!firstCover.isNullOrBlank()) {
                    runCatchingCancellable {
                        playlistDao.updatePlaylistCoverIfBlank(
                            playlistId = plWithTracks.playlist.id,
                            coverUri = firstCover,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                }
            }
        }

        // 3. Migrar artistas seguidos antiguos hacia su browseId de YouTube Music sin borrar ninguno
        legacyArtists.forEach { entity ->
            while (isBackgroundMatchEnvironmentBusy()) delay(500L)
            val cleanName = entity.name.trim()
            if (cleanName.isBlank()) return@forEach
            val found = runCatchingCancellable {
                metadataProvider.searchArtists(query = cleanName, limit = 3)
                    .getOrDefault(emptyList())
                    .firstOrNull { it.browseId.startsWith("UC") && it.name.equals(cleanName, ignoreCase = true) }
            }.getOrNull() ?: return@forEach

            runCatchingCancellable {
                followedArtistDao.migrateLegacyArtistToYouTube(
                    accountKey = entity.accountKey,
                    oldArtistId = entity.artistId,
                    newBrowseId = found.browseId,
                    thumbnailUrl = found.avatarUrl?.takeIf { it.startsWith("http") }
                )
            }
        }
    }

    private fun pickStrictYouTubeMigrationMatch(source: Track, candidates: List<Track>): Track? {
        val targetSig = buildTrackMatchSignature(source.title, source.artist)
        if (targetSig.isEmpty()) return null
        return candidates.firstOrNull { cand ->
            val candVideo = cand.videoId?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) } ?: return@firstOrNull false
            val candSig = buildTrackMatchSignature(cand.title, cand.artist)
            if (candSig != targetSig) return@firstOrNull false
            if (source.durationMs > 0L && cand.durationMs > 0L) {
                kotlin.math.abs(cand.durationMs - source.durationMs) <= 5_000L
            } else {
                candVideo.isNotEmpty()
            }
        }
    }

    /**
     * Importa una playlist pública de **Spotify** (sin login ni API keys) usando `oEmbed` +
     * `embed` HTML y la guarda localmente en Room (`accountKey = "shared"`) con prefijo `sp_`.
     */
    suspend fun importSpotifyPublicPlaylist(rawInput: String): Result<SpotifyPublicImportSummary> =
        withContext(Dispatchers.IO) {
            val detail = spotifyPublicClient.fetchPublicPlaylist(rawInput)
                .getOrElse { return@withContext Result.failure(it) }
            val browseId = SpotifyCatalogIds.playlistBrowseId(detail.playlistId)
            val savedId = savePlaylistToLibrary(
                sourceBrowseId = browseId,
                title = detail.title,
                description = detail.description,
                coverArtworkUri = detail.artworkUri,
                tracks = detail.tracks
            )
            schedulePlaylistVideoIdMatching(
                playlistId = savedId,
                sourceBrowseId = browseId,
                fallbackTracks = detail.tracks,
                startImmediately = true
            )
            Result.success(
                SpotifyPublicImportSummary(
                    playlist = SpotifyImportedPlaylistRef(
                        savedPlaylistId = savedId,
                        sourceBrowseId = browseId,
                        title = detail.title,
                        trackCount = detail.tracks.size
                    )
                )
            )
        }

    /**
     * Inicia el auto-enriquecimiento en segundo plano de pistas `sp_` usando exclusivamente
     * YouTube Music (`youtubei/v1/search`, anónimo, filtro de canciones), una canción a la vez
     * con 2 segundos de espera entre cada una sobre `Dispatchers.IO`. Actualiza carátula cuadrada
     * en alta resolución (`=w544-h544-l90-rj`), título oficial, artista(s), álbum, duración y
     * `videoId` en Room solo cuando hay coincidencia real de título y artista.
     */
    private fun schedulePlaylistVideoIdMatching(
        playlistId: Long,
        sourceBrowseId: String,
        fallbackTracks: List<Track>,
        startImmediately: Boolean = false
    ) {
        if (playlistId <= 0L || fallbackTracks.isEmpty()) return
        val request = PendingPlaylistMatch(
            playlistId = playlistId,
            sourceBrowseId = sourceBrowseId
        )
        pendingMatchRequest.set(request)
        if (isBackgroundMatchRateLimited()) return
        if (!startImmediately && isBackgroundMatchEnvironmentBusy()) {
            scheduleIdleResumeIfPending()
            return
        }
        startSequentialPlaylistVideoIdMatching(request)
    }

    private fun startSequentialPlaylistVideoIdMatching(request: PendingPlaylistMatch) {
        if (isBackgroundMatchRateLimited()) return
        if (isBackgroundMatchEnvironmentBusy()) {
            scheduleIdleResumeIfPending()
            return
        }
        idleResumeJob.getAndSet(null)?.cancel()
        val newJob = backgroundPlaylistMatchScope.launch {
            var completedNormally = false
            var stoppedByRateLimit = false
            var stoppedByActivity = false
            try {
                ensureOneTimeSpotifyVideoIdReset()
                val persisted = runCatchingCancellable {
                    playlistDao.getBySourceBrowseId(request.sourceBrowseId)
                }.getOrNull() ?: run {
                    completedNormally = true
                    return@launch
                }
                val tracksToEnrich = persisted.toDomain().tracks
                    .distinctBy { it.id }
                    .filter { track ->
                        val hasValidVideoId = track.videoId?.trim()
                            ?.let { YOUTUBE_VIDEO_ID_PATTERN.matches(it) } == true
                        val hasArtwork = !track.artworkUri.isNullOrBlank()
                        track.isSpotifyCatalog &&
                            (!hasValidVideoId || !hasArtwork) &&
                            !isTrackMarkedUnmatched(track.id)
                    }
                if (tracksToEnrich.isEmpty()) {
                    completedNormally = true
                    return@launch
                }

                for (index in tracksToEnrich.indices) {
                    if (isBackgroundMatchRateLimited()) {
                        stoppedByRateLimit = true
                        return@launch
                    }
                    if (isBackgroundMatchEnvironmentBusy() || !isNetworkCurrentlyOnline()) {
                        stoppedByActivity = true
                        return@launch
                    }

                    val track = tracksToEnrich[index]
                    var hitRateLimit = false
                    var hadTransientError = false
                    val enriched = runCatchingCancellable {
                        enrichSpotifyTrackFromYouTubeMusic(
                            sourceTrack = track,
                            onRateLimitDetected = { err ->
                                hitRateLimit = true
                                recordBackgroundMatchRateLimit(err)
                            },
                            onTransientError = {
                                hadTransientError = true
                            }
                        )
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        if (isRateLimitOrCaptchaError(err)) {
                            hitRateLimit = true
                            recordBackgroundMatchRateLimit(err)
                        } else {
                            hadTransientError = true
                            Log.w(
                                "HybridMusicRepo",
                                "Error enriqueciendo '${track.title}' en YT Music: ${err.message}"
                            )
                        }
                    }.getOrNull()

                    if (hitRateLimit || isBackgroundMatchRateLimited()) {
                        stoppedByRateLimit = true
                        return@launch
                    }
                    if (enriched != null) {
                        clearTrackUnmatched(track.id)
                    } else if (!hadTransientError) {
                        // Sin coincidencia real: no repetir en cada arranque.
                        markTrackUnmatched(track.id)
                    }

                    if (index < tracksToEnrich.lastIndex) {
                        delay(SPOTIFY_ENRICH_ITEM_DELAY_MS)
                    }
                }
                completedNormally = true
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                stoppedByActivity = true
                Log.w("HybridMusicRepo", "Enriquecimiento de playlist #${request.playlistId} interrumpido: ${t.message}")
            } finally {
                if (completedNormally && !stoppedByRateLimit) {
                    pendingMatchRequest.compareAndSet(request, null)
                }
                if (stoppedByActivity && !stoppedByRateLimit) {
                    scheduleIdleResumeIfPending()
                }
            }
        }
        val previous = activeBackgroundMatchJob.getAndSet(newJob)
        previous?.cancel(CancellationException("Reemplazado por nuevo enriquecimiento"))
        newJob.invokeOnCompletion {
            activeBackgroundMatchJob.compareAndSet(newJob, null)
        }
    }

    /**
     * Prioriza bajo demanda el enriquecimiento de una sola pista `sp_` desde YouTube Music
     * (por ejemplo, cuando el usuario pulsa Play antes de que el lote llegue a ella).
     * Persiste carátula oficial cuadrada (`=w544-h544-l90-rj`), título, artista, álbum, duración
     * y `videoId` en Room.
     */
    suspend fun enrichSpotifyTrackOnDemand(track: Track): Track? = withContext(Dispatchers.IO) {
        if (!track.isSpotifyCatalog) return@withContext null
        if (!isNetworkCurrentlyOnline()) return@withContext null
        enrichSpotifyTrackFromYouTubeMusic(
            sourceTrack = track,
            onRateLimitDetected = { err -> recordBackgroundMatchRateLimit(err) },
            onTransientError = {}
        )
    }

    private suspend fun findBestSpotifyYouTubeMatch(
        sourceTrack: Track,
        excludeVideoIds: Set<String> = emptySet(),
        onRateLimitDetected: ((Throwable) -> Unit)? = null,
        onTransientError: (() -> Unit)? = null
    ): Track? {
        val cleanTitle = cleanTitleForAudioSearch(sourceTrack.title)
        val cleanArtist = ArtistNameNormalizer.extractPrimaryDisplayName(sourceTrack.artist)
            ?: stripChannelSuffixes(sourceTrack.artist).replace(WHITESPACE_REGEX, " ").trim()
        if (isInvalidTrackTitle(cleanTitle, sourceTrack.id) || isInvalidArtistPlaceholder(cleanArtist)) {
            return null
        }

        val query = "$cleanTitle $cleanArtist".replace(WHITESPACE_REGEX, " ").trim()
        if (query.length < 3) return null

        val searchResult = youTubeMusicClient.searchSongForEnrichment(
            query = query,
            limit = 6
        )
        val searchErr = searchResult.exceptionOrNull()
        if (searchErr is CancellationException) throw searchErr
        if (searchErr != null) {
            if (isRateLimitOrCaptchaError(searchErr)) {
                onRateLimitDetected?.invoke(searchErr)
                return null
            }
            onTransientError?.invoke()
            return null
        }

        val candidates = searchResult.getOrNull().orEmpty().filter { cand ->
            val vid = cand.videoId?.trim()
            !vid.isNullOrBlank() &&
                YOUTUBE_VIDEO_ID_PATTERN.matches(vid) &&
                vid !in excludeVideoIds
        }
        if (candidates.isEmpty()) return null

        return selectBestYouTubeMatch(sourceTrack = sourceTrack, candidates = candidates)
            ?: selectSafeRelaxedYouTubeMatch(sourceTrack = sourceTrack, candidates = candidates)
    }

    private suspend fun enrichSpotifyTrackFromYouTubeMusic(
        sourceTrack: Track,
        onRateLimitDetected: ((Throwable) -> Unit)? = null,
        onTransientError: (() -> Unit)? = null
    ): Track? {
        val matched = findBestSpotifyYouTubeMatch(
            sourceTrack = sourceTrack,
            onRateLimitDetected = onRateLimitDetected,
            onTransientError = onTransientError
        ) ?: return null

        val enriched = mergeSpotifyTrackWithYouTubeMetadata(
            sourceTrack = sourceTrack,
            matched = matched,
            resolvedVideoId = matched.videoId
        )
        persistEnrichedSpotifyTrackMetadata(sourceTrack = sourceTrack, enriched = enriched)
        return enriched
    }

    private fun cleanYouTubeAlbumLabel(rawAlbum: String?): String {
        val cleaned = rawAlbum?.trim().orEmpty()
        if (cleaned.isEmpty()) return ""
        return if (
            cleaned.equals("YouTube Music", ignoreCase = true) ||
            cleaned.equals("Spotify", ignoreCase = true)
        ) {
            ""
        } else {
            cleaned
        }
    }

    private fun mergeSpotifyTrackWithYouTubeMetadata(
        sourceTrack: Track,
        matched: Track,
        resolvedVideoId: String?
    ): Track {
        val highResArtwork = InnerTubeOfficialSearchParser
            .upgradeThumbnailUrlToHighRes(matched.artworkUri)
            ?.takeIf { it.isNotBlank() }
            ?: matched.artworkUri?.takeIf { it.isNotBlank() }
            ?: sourceTrack.artworkUri?.takeIf { it.isNotBlank() }

        val officialTitle = matched.title.trim()
            .takeIf { it.isNotEmpty() && !isInvalidTrackTitle(it, matched.id) }
            ?: sourceTrack.title

        val officialArtist = matched.artist.trim()
            .takeIf { it.isNotEmpty() && !isInvalidArtistPlaceholder(it) }
            ?: sourceTrack.artist

        val officialAlbum = cleanYouTubeAlbumLabel(matched.album)
            .ifBlank { cleanYouTubeAlbumLabel(sourceTrack.album) }

        val officialDurationMs = if (matched.durationMs > 0L) matched.durationMs else sourceTrack.durationMs
        val validVideoId = resolvedVideoId?.trim()
            ?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
            ?: matched.videoId?.trim()?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
            ?: sourceTrack.videoId?.trim()?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }

        return sourceTrack.copy(
            title = officialTitle,
            artist = officialArtist,
            album = officialAlbum,
            durationMs = officialDurationMs,
            artworkUri = highResArtwork,
            videoId = validVideoId
        )
    }

    private suspend fun persistEnrichedSpotifyTrackMetadata(
        sourceTrack: Track,
        enriched: Track
    ) {
        val videoId = enriched.videoId?.trim()?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
        val artwork = enriched.artworkUri?.trim()?.takeIf { it.isNotBlank() }
        val title = enriched.title.trim()
        val artist = enriched.artist.trim()
        val album = cleanYouTubeAlbumLabel(enriched.album)
        val durationMs = enriched.durationMs.coerceAtLeast(0L)

        runCatchingCancellable {
            playlistDao.updateEnrichedSpotifyTrackMetadata(
                trackId = sourceTrack.id,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                artworkUri = artwork,
                videoId = videoId
            )
        }
        runCatchingCancellable {
            historyDao.updateEnrichedSpotifyTrackMetadata(
                trackId = sourceTrack.id,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                artworkUri = artwork,
                videoId = videoId
            )
        }
        if (videoId != null) {
            clearTrackUnmatched(sourceTrack.id)
            cacheMappedVideoId(sourceTrack = sourceTrack, effectiveTrack = enriched, videoId = videoId)
        }
    }

    /**
     * Búsqueda directa de playlists oficiales y de la comunidad en YouTube Music.
     */
    suspend fun searchYouTubePlaylists(query: String, limit: Int = 18): Result<List<MoodPlaylistItem>> {
        return youTubeMusicClient.searchPlaylists(query = query, limit = limit).map { playlists ->
            playlists.map { remote ->
                MoodPlaylistItem(
                    browseId = remote.browseId,
                    title = remote.title,
                    subtitle = remote.subtitle,
                    artworkUri = remote.artworkUri,
                    sectionTitle = "YouTube Music"
                )
            }
        }
    }

    /**
     * Búsqueda directa de perfiles oficiales de artistas en YouTube Music.
     */
    suspend fun searchYouTubeArtists(
        query: String,
        limit: Int = 18
    ): Result<List<com.example.data.remote.ytmusic.RemoteSearchArtist>> {
        return youTubeMusicClient.searchOfficialArtists(query = query, limit = limit)
    }

    /**
     * Recupera el detalle de un artista (cabecera, top canciones, álbumes, relacionados y playlists)
     * mediante [MetadataProvider] (YouTube Music). Para artistas legados pendientes de migración,
     * resuelve el canal oficial por nombre.
     */
    suspend fun fetchArtistDetail(
        browseId: String,
        artistName: String,
        fallbackSubtitle: String = "",
        fallbackAvatarUrl: String? = null,
        maxTracks: Int = 25
    ): Result<com.example.data.remote.ytmusic.RemoteArtistDetail> {
        val effectiveBrowseId = if (CatalogIds.extractLegacyArtistId(browseId) != null) {
            val matched = metadataProvider.searchArtists(query = artistName, limit = 3)
                .getOrNull()
                .orEmpty()
                .firstOrNull { it.browseId.startsWith("UC") }
            matched?.browseId ?: artistName
        } else {
            browseId
        }
        return metadataProvider.fetchArtistDetail(
            browseId = effectiveBrowseId,
            fallbackName = artistName,
            fallbackSubtitle = fallbackSubtitle,
            fallbackAvatarUrl = fallbackAvatarUrl,
            maxTracks = maxTracks
        )
    }

    /**
     * Obtiene los Top Tracks y tendencias globales desde el proveedor principal (YouTube Music).
     */
    suspend fun fetchRegionalTopTracks(limit: Int = 24): Result<List<Track>> {
        val tracksResult = metadataProvider.fetchGlobalHitsTracks(limit = limit)
        val tracks = tracksResult.getOrDefault(emptyList())
        return if (tracks.isNotEmpty()) {
            Result.success(tracks.distinctBy { it.id }.take(limit))
        } else {
            tracksResult.exceptionOrNull()?.let { Result.failure(it) }
                ?: Result.failure(IllegalStateException("No se pudieron cargar las tendencias globales"))
        }
    }

    private fun buildMoodCategoryId(title: String, params: String, index: Int): String {
        val slug = normalizeMoodKey(title).replace(Regex("[^a-z0-9]+"), "_").trim('_')
        val suffix = params.takeLast(6).ifBlank { index.toString() }
        return "yt_mood_${slug.ifBlank { "cat_$index" }}_$suffix"
    }

    private fun normalizeMoodKey(raw: String): String {
        return java.text.Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun resolveMoodPastelColors(stripeColorArgb: Long?, index: Int): Pair<Long, Long> {
        if (stripeColorArgb != null && stripeColorArgb != 0L) {
            val rgb = stripeColorArgb and 0x00FFFFFFL
            val r = ((rgb shr 16) and 0xFF).toInt()
            val g = ((rgb shr 8) and 0xFF).toInt()
            val b = (rgb and 0xFF).toInt()
            val lightR = (255 * 0.88f + r * 0.12f).toInt().coerceIn(0, 255)
            val lightG = (255 * 0.88f + g * 0.12f).toInt().coerceIn(0, 255)
            val lightB = (255 * 0.88f + b * 0.12f).toInt().coerceIn(0, 255)
            val darkR = (20 * 0.82f + r * 0.18f).toInt().coerceIn(0, 255)
            val darkG = (20 * 0.82f + g * 0.18f).toInt().coerceIn(0, 255)
            val darkB = (26 * 0.82f + b * 0.18f).toInt().coerceIn(0, 255)
            val lightHex = (0xFFL shl 24) or (lightR.toLong() shl 16) or (lightG.toLong() shl 8) or lightB.toLong()
            val darkHex = (0xFFL shl 24) or (darkR.toLong() shl 16) or (darkG.toLong() shl 8) or darkB.toLong()
            return lightHex to darkHex
        }
        val fallback = DEFAULT_MOOD_MOMENTS[index % DEFAULT_MOOD_MOMENTS.size]
        return fallback.pastelLightHex to fallback.pastelDarkHex
    }

    /**
     * Busca si una canción ya existe localmente en el dispositivo (descargas offline en Room o
     * biblioteca local MediaStore) mediante coincidencia normalizada de título y artista, para
     * reproducirla sin consumir datos móviles.
     */
    suspend fun findMatchingLocalTrack(
        title: String,
        artist: String
    ): Track? = withContext(Dispatchers.IO) {
        val targetTitle = normalizeMatchToken(title)
        val targetArtist = normalizeMatchArtist(artist)
        if (targetTitle.isEmpty()) return@withContext null

        val downloadedTracks = runCatching {
            observeDownloadedYouTubeTracks().first().map { it.track }
        }.getOrDefault(emptyList())

        val now = System.currentTimeMillis()
        val deviceTracks = if (cachedLocalScanTracks.isNotEmpty() && now - cachedLocalScanAtMs < LOCAL_MATCH_CACHE_TTL_MS) {
            cachedLocalScanTracks
        } else {
            runCatching { localMediaScanner.scanTracks() }
                .getOrDefault(emptyList())
                .also { scanned ->
                    cachedLocalScanTracks = scanned
                    cachedLocalScanAtMs = now
                }
        }

        val candidates = (downloadedTracks + deviceTracks).distinctBy { it.id }
        candidates.firstOrNull { candidate ->
            val candTitle = normalizeMatchToken(candidate.title)
            val candArtist = normalizeMatchArtist(candidate.artist)
            val titleMatch = candTitle == targetTitle ||
                (targetTitle.length >= 4 && (candTitle.startsWith(targetTitle) || targetTitle.startsWith(candTitle)))
            if (!titleMatch) return@firstOrNull false
            if (targetArtist.isEmpty() || candArtist.isEmpty()) {
                candTitle == targetTitle
            } else {
                candArtist == targetArtist ||
                    candArtist.contains(targetArtist) ||
                    targetArtist.contains(candArtist)
            }
        }
    }

    /**
     * Consulta únicamente la caché local/en memoria para una pista legada pendiente de migración.
     */
    suspend fun getCachedCatalogTrackById(rawTrackId: String): Result<Track> {
        val cleanId = rawTrackId.trim()
            .removePrefix(CatalogIds.LEGACY_TRACK_PREFIX)
            .removePrefix("ytm:")
            .trim()
        val localHit = cachedGlobalHitsTracks.firstOrNull {
            it.id == rawTrackId.trim() || it.id == "${CatalogIds.LEGACY_TRACK_PREFIX}$cleanId"
        }
        if (localHit != null) return Result.success(localHit)
        val historyHit: Track? = runCatchingCancellable {
            historyDao.getById("${CatalogIds.LEGACY_TRACK_PREFIX}$cleanId")?.toDomain()
        }.getOrNull()
        if (historyHit != null) return Result.success(historyHit)
        return Result.failure(NoSuchElementException("Metadatos legados no disponibles en caché"))
    }

    private fun isInvalidTrackTitle(title: String, rawId: String): Boolean {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return true
        val lower = cleanTitle.lowercase(Locale.ROOT)
        if (lower == "pista sin título" ||
            lower == "pista sin titulo" ||
            lower == "unknown" ||
            lower == "unknown track" ||
            lower == "untitled" ||
            lower == "null" ||
            lower == "none"
        ) {
            return true
        }
        val cleanId = rawId.trim().removePrefix(CatalogIds.LEGACY_TRACK_PREFIX).removePrefix("ytm:").trim()
        return cleanTitle == rawId.trim() || (cleanId.isNotEmpty() && cleanTitle == cleanId)
    }

    private fun isInvalidArtistPlaceholder(artist: String): Boolean {
        val clean = artist.trim()
        if (clean.isEmpty()) return true
        val lower = clean.lowercase(Locale.ROOT)
        return lower == "artista desconocido" ||
            lower == "unknown" ||
            lower == "unknown artist" ||
            lower == "null" ||
            lower == "none"
    }

    /**
     * Construye una consulta limpia `"Artista Principal Título Limpio"` para YouTube Music.
     * Elimina IDs internos, sufijos de canal, ediciones y etiquetas `feat.` / `with`.
     */
    private fun buildStrictYouTubeSearchQuery(
        track: Track,
        includeAlbum: Boolean = true
    ): String? {
        val cleanTitle = cleanTitleForAudioSearch(track.title)
        val cleanArtist = ArtistNameNormalizer.extractPrimaryDisplayName(track.artist)
            ?: stripChannelSuffixes(track.artist).replace(WHITESPACE_REGEX, " ").trim()
        if (isInvalidTrackTitle(cleanTitle, track.id)) return null
        if (isInvalidArtistPlaceholder(cleanArtist)) return null
        if (EXTERNAL_ID_QUERY_REGEX.matches(cleanTitle) || EXTERNAL_ID_QUERY_REGEX.matches(cleanArtist)) {
            return null
        }
        val cleanAlbum = if (includeAlbum && !track.isSpotifyCatalog) {
            ArtistNameNormalizer.cleanAlbumForSearch(track.album)
                ?.takeUnless { normalizeMatchToken(it) == normalizeMatchToken(cleanTitle) }
        } else {
            null
        }
        val baseQuery = "$cleanArtist - $cleanTitle".replace(WHITESPACE_REGEX, " ").trim()
        val query = if (cleanAlbum != null) {
            "$baseQuery $cleanAlbum".replace(WHITESPACE_REGEX, " ").trim()
        } else {
            baseQuery
        }
        if (query.length < 3 || EXTERNAL_ID_QUERY_REGEX.matches(query)) return null
        return query
    }

    private fun cleanTitleForAudioSearch(rawTitle: String): String {
        return rawTitle
            .replace(EXTERNAL_ID_QUERY_REGEX, "")
            .let { STRIP_PAREN_OFFICIAL_REGEX.replace(it, "") }
            .let { STRIP_BRACKET_OFFICIAL_REGEX.replace(it, "") }
            .let { STRIP_TRAILING_EDITION_REGEX.replace(it, "") }
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun buildMappingKeys(
        trackId: String,
        title: String,
        artist: String
    ): List<String> = buildList {
        val cleanId = trackId.trim()
        if (cleanId.isNotEmpty()) add(cleanId)
        val signature = ArtistNameNormalizer.buildStreamMatchSignature(artist, title)
        if (signature.isNotEmpty() && signature != cleanId) add(signature)
    }

    private suspend fun lookupPersistedVideoId(track: Track): String? = withContext(Dispatchers.IO) {
        getCachedMappedYouTubeVideoId(track)?.let { return@withContext it }
        val keys = buildMappingKeys(track.id, track.title, track.artist)
        if (keys.isEmpty()) return@withContext null
        val row = runCatchingCancellable {
            videoIdMappingDao.getLatestByKeys(keys)
        }.getOrNull() ?: return@withContext null
        val candidate = row.videoId.trim()
        if (!YOUTUBE_VIDEO_ID_PATTERN.matches(candidate)) {
            repositoryRaceScope.launch {
                runCatchingCancellable { videoIdMappingDao.deleteByKeys(keys) }
            }
            return@withContext null
        }
        val cleanId = track.id.trim()
        if (cleanId.isNotEmpty()) {
            catalogToYouTubeVideoCache[cleanId] = candidate
        }
        val signature = ArtistNameNormalizer.buildStreamMatchSignature(track.artist, track.title)
        if (signature.isNotEmpty()) {
            catalogSignatureToYouTubeVideoCache[signature] = candidate
        }
        val now = System.currentTimeMillis()
        repositoryRaceScope.launch {
            runCatchingCancellable { videoIdMappingDao.touchKeys(keys, now) }
            if (cleanId.isNotEmpty()) {
                runCatchingCancellable { playlistDao.backfillMissingTrackVideoId(cleanId, candidate) }
            }
        }
        candidate
    }

    fun getCachedMappedYouTubeVideoId(track: Track): String? {
        track.videoId?.trim()?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }?.let { return it }
        catalogToYouTubeVideoCache[track.id]?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }?.let { return it }
        val signature = ArtistNameNormalizer.buildStreamMatchSignature(track.artist, track.title)
        if (signature.isNotEmpty()) {
            catalogSignatureToYouTubeVideoCache[signature]
                ?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
                ?.let { return it }
        }
        return null
    }

    private fun isCatalogTrackId(trackId: String): Boolean {
        val clean = trackId.trim()
        return clean.startsWith(CatalogIds.LEGACY_TRACK_PREFIX) ||
            clean.startsWith(SpotifyCatalogIds.TRACK_PREFIX)
    }

    fun invalidateMappedYouTubeVideoId(
        catalogTrackId: String,
        title: String = "",
        artist: String = ""
    ) {
        val cleanId = catalogTrackId.trim()
        if (cleanId.isNotEmpty()) {
            catalogToYouTubeVideoCache.remove(cleanId)
        }
        val signature = ArtistNameNormalizer.buildStreamMatchSignature(artist, title)
        if (signature.isNotEmpty()) {
            catalogSignatureToYouTubeVideoCache.remove(signature)
        }
        val keys = buildMappingKeys(cleanId, title, artist)
        val shouldClearPlaylistVideoId = isCatalogTrackId(cleanId)
        if (keys.isNotEmpty() || shouldClearPlaylistVideoId) {
            repositoryRaceScope.launch {
                if (keys.isNotEmpty()) {
                    runCatchingCancellable { videoIdMappingDao.deleteByKeys(keys) }
                }
                if (shouldClearPlaylistVideoId) {
                    runCatchingCancellable { playlistDao.clearCatalogTrackVideoId(cleanId) }
                }
            }
        }
    }

    private fun cacheMappedVideoId(
        sourceTrack: Track,
        effectiveTrack: Track,
        videoId: String
    ) {
        catalogToYouTubeVideoCache[sourceTrack.id] = videoId
        catalogToYouTubeVideoCache[effectiveTrack.id] = videoId
        val sigSource = ArtistNameNormalizer.buildStreamMatchSignature(sourceTrack.artist, sourceTrack.title)
        if (sigSource.isNotEmpty()) {
            catalogSignatureToYouTubeVideoCache[sigSource] = videoId
        }
        val sigEffective = ArtistNameNormalizer.buildStreamMatchSignature(effectiveTrack.artist, effectiveTrack.title)
        if (sigEffective.isNotEmpty()) {
            catalogSignatureToYouTubeVideoCache[sigEffective] = videoId
        }
        val now = System.currentTimeMillis()
        val keys = buildSet {
            addAll(buildMappingKeys(sourceTrack.id, sourceTrack.title, sourceTrack.artist))
            addAll(buildMappingKeys(effectiveTrack.id, effectiveTrack.title, effectiveTrack.artist))
        }
        if (keys.isNotEmpty()) {
            val entities = keys.map { key ->
                VideoIdMappingEntity(key = key, videoId = videoId, lastUsedAt = now)
            }
            val playlistTrackIds = buildSet {
                sourceTrack.id.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                effectiveTrack.id.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            }
            repositoryRaceScope.launch {
                runCatchingCancellable {
                    videoIdMappingDao.upsertAndPrune(entities, VideoIdMappingDao.MAX_ROWS)
                }
                playlistTrackIds.forEach { trackId ->
                    runCatchingCancellable {
                        playlistDao.backfillMissingTrackVideoId(trackId, videoId)
                    }
                }
            }
        }
    }

    /**
     * Resuelve el `videoId` de YouTube Music para una pista de catálogo/Spotify:
     * 1. Consulta primero el índice en memoria por `track.id` y por firma normalizada `artista::título`.
     * 2. Busca estrictamente `"{Artista} - {Título} {Álbum?}"` priorizando resultados oficiales de
     *    tipo **Canción / álbum oficial**.
     * 3. Descarta automáticamente resultados sin el artista original o con etiquetas de cover,
     *    tributo, karaoke, instrumental, remix, en vivo, slowed o nightcore no presentes en la original.
     */
    suspend fun resolveYouTubeVideoIdForCatalogTrack(
        track: Track,
        excludeVideoIds: Set<String> = emptySet(),
        strictOfficialAlbumFallback: Boolean = false,
        onSearchDiagnostic: ((String) -> Unit)? = null,
        onRateLimitDetected: ((Throwable) -> Unit)? = null,
        onTransientError: (() -> Unit)? = null
    ): String? = withContext(Dispatchers.IO) {
        if (excludeVideoIds.isEmpty()) {
            (getCachedMappedYouTubeVideoId(track) ?: lookupPersistedVideoId(track))
                ?.let {
                    onSearchDiagnostic?.invoke("cache")
                    return@withContext it
                }
        } else {
            track.videoId?.trim()
                ?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) && it !in excludeVideoIds }
                ?.let {
                    onSearchDiagnostic?.invoke("track.videoId")
                    return@withContext it
                }
        }

        val needsHydration = track.isLegacyCatalog && (
            isInvalidTrackTitle(track.title, track.id) ||
                isInvalidArtistPlaceholder(track.artist)
            )
        val effectiveTrack = if (needsHydration) {
            val hydrated = getCachedCatalogTrackById(track.id).getOrNull()
            if (hydrated == null ||
                isInvalidTrackTitle(hydrated.title, hydrated.id) ||
                isInvalidArtistPlaceholder(hydrated.artist)
            ) {
                onSearchDiagnostic?.invoke("metadatos inválidos")
                return@withContext null
            }
            hydrated
        } else {
            track
        }

        val useAlbumInPrimaryQuery = !effectiveTrack.isSpotifyCatalog
        val primaryQuery = buildStrictYouTubeSearchQuery(
            effectiveTrack,
            includeAlbum = useAlbumInPrimaryQuery
        ) ?: run {
            onSearchDiagnostic?.invoke("query vacía")
            return@withContext null
        }

        val diagParts = mutableListOf<String>()
        val primarySearchResult = youTubeMusicClient.searchTracks(
            query = primaryQuery,
            filter = YtMusicSearchFilter.SONGS,
            limit = STRICT_MATCH_SEARCH_LIMIT
        )
        val primaryErr = primarySearchResult.exceptionOrNull()
        if (primaryErr is CancellationException) throw primaryErr
        if (primaryErr != null) {
            if (isRateLimitOrCaptchaError(primaryErr)) {
                onRateLimitDetected?.invoke(primaryErr)
                onSearchDiagnostic?.invoke("q1:429/captcha")
                return@withContext null
            }
            onTransientError?.invoke()
        }
        val primaryRaw = primarySearchResult.getOrNull().orEmpty()
        val primaryCandidates = primaryRaw.filter { cand ->
            val vid = cand.videoId?.trim()
            !vid.isNullOrBlank() &&
                YOUTUBE_VIDEO_ID_PATTERN.matches(vid) &&
                vid !in excludeVideoIds
        }

        var best = selectBestYouTubeMatch(sourceTrack = effectiveTrack, candidates = primaryCandidates)
            ?: if (!strictOfficialAlbumFallback) {
                selectSafeRelaxedYouTubeMatch(sourceTrack = effectiveTrack, candidates = primaryCandidates)
            } else {
                null
            }
        if (primaryErr != null) {
            diagParts += "q1:err=${YouTubeMusicClient.summarizeStreamError(primaryErr)}"
        } else {
            diagParts += "q1:${primaryRaw.size}->${primaryCandidates.size}->${if (best != null) 1 else 0}"
        }

        // Si la consulta incluía álbum y no hubo coincidencia exacta, reintenta una vez con
        // "Artista - Título" manteniendo filtro estricto de artista y cero covers.
        if (best == null && useAlbumInPrimaryQuery) {
            val queryWithoutAlbum = buildStrictYouTubeSearchQuery(effectiveTrack, includeAlbum = false)
            if (queryWithoutAlbum != null && !queryWithoutAlbum.equals(primaryQuery, ignoreCase = true)) {
                val fallbackSearchResult = youTubeMusicClient.searchTracks(
                    query = queryWithoutAlbum,
                    filter = YtMusicSearchFilter.SONGS,
                    limit = STRICT_MATCH_SEARCH_LIMIT
                )
                val fallbackErr = fallbackSearchResult.exceptionOrNull()
                if (fallbackErr is CancellationException) throw fallbackErr
                if (fallbackErr != null) {
                    if (isRateLimitOrCaptchaError(fallbackErr)) {
                        onRateLimitDetected?.invoke(fallbackErr)
                        onSearchDiagnostic?.invoke("q2:429/captcha")
                        return@withContext null
                    }
                    onTransientError?.invoke()
                }
                val fallbackRaw = fallbackSearchResult.getOrNull().orEmpty()
                val fallbackCandidates = fallbackRaw.filter { cand ->
                    val vid = cand.videoId?.trim()
                    !vid.isNullOrBlank() &&
                        YOUTUBE_VIDEO_ID_PATTERN.matches(vid) &&
                        vid !in excludeVideoIds
                }
                best = selectBestYouTubeMatch(sourceTrack = effectiveTrack, candidates = fallbackCandidates)
                    ?: if (!strictOfficialAlbumFallback) {
                        selectSafeRelaxedYouTubeMatch(sourceTrack = effectiveTrack, candidates = fallbackCandidates)
                    } else {
                        null
                    }
                if (fallbackErr != null) {
                    diagParts += "q2:err=${YouTubeMusicClient.summarizeStreamError(fallbackErr)}"
                } else {
                    diagParts += "q2:${fallbackRaw.size}->${fallbackCandidates.size}->${if (best != null) 1 else 0}"
                }
            }
        }

        onSearchDiagnostic?.invoke(diagParts.joinToString("/"))
        val resolvedVideoId = best?.videoId?.trim()?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
        if (resolvedVideoId != null) {
            if (track.isSpotifyCatalog) clearTrackUnmatched(track.id)
            cacheMappedVideoId(sourceTrack = track, effectiveTrack = effectiveTrack, videoId = resolvedVideoId)
        }
        resolvedVideoId
    }

    /**
     * Carrera concurrente en paralelo de los 3 niveles de resolución de YouTube Music sobre
     * `Dispatchers.IO` bajo un techo máximo de `3000 ms` (`withTimeoutOrNull(3000L)`):
     * - **Nivel 1:** Pista oficial de álbum (`MusicSong` / Topic).
     * - **Nivel 2:** Audio oficial o video musical oficial (`Official Audio`).
     * - **Nivel 3:** Enlace público alternativo de YouTube sin inicio de sesión (NewPipe).
     *
     * El primer stream válido que supera el filtro estricto (mismo artista y título, sin covers,
     * remixes, karaoke ni versiones en vivo) gana de inmediato y cancela las demás corrutinas.
     */
    private data class TierSearchOutcome(
        val rawCount: Int,
        val tracks: List<Track>,
        val error: Throwable? = null
    )

    suspend fun resolveYouTubeStreamParallelRace(
        track: Track,
        preferOpus: Boolean = true,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH,
        excludeVideoIds: Set<String> = emptySet(),
        timeoutMs: Long = PARALLEL_RESOLUTION_TIMEOUT_MS
    ): Result<Pair<Track, ResolvedAudioStream>> = withContext(Dispatchers.IO) {
        activePlaybackSearchCount.incrementAndGet()
        notifyUserActivityForBackgroundMatching("playback_search")
        try {
            val cleanTitle = cleanTitleForAudioSearch(track.title)
            val cleanArtist = ArtistNameNormalizer.extractPrimaryDisplayName(track.artist)
                ?: stripChannelSuffixes(track.artist).replace(WHITESPACE_REGEX, " ").trim()
            if (isInvalidTrackTitle(cleanTitle, track.id) || isInvalidArtistPlaceholder(cleanArtist)) {
                return@withContext Result.failure(
                    IllegalStateException("Metadatos insuficientes para resolver en vivo: ${track.title}")
                )
            }

            val albumQuery = buildStrictYouTubeSearchQuery(track, includeAlbum = true)
                ?: "$cleanArtist - $cleanTitle"
            val baseQuery = buildStrictYouTubeSearchQuery(track, includeAlbum = false)
                ?: "$cleanArtist - $cleanTitle"
            val officialAudioQuery = "$baseQuery Official Audio"

            val raceStartNs = System.nanoTime()
            val tierFailures = ConcurrentHashMap<String, String>()
            val winnerDeferred = CompletableDeferred<Pair<Track, ResolvedAudioStream>?>()
            val remainingBranches = AtomicInteger(3)
            val tier1StreamToken = YouTubeMusicClient.OkHttpCallCancelToken()
            val tier2StreamToken = YouTubeMusicClient.OkHttpCallCancelToken()
            val tier3SearchToken = YouTubeMusicClient.OkHttpCallCancelToken()
            val tier3StreamToken = YouTubeMusicClient.OkHttpCallCancelToken()

            fun markBranchComplete() {
                if (remainingBranches.decrementAndGet() == 0) {
                    winnerDeferred.complete(null)
                }
            }

            suspend fun runTierBranch(
                tierLabel: String,
                streamCancelToken: YouTubeMusicClient.OkHttpCallCancelToken,
                searchCandidates: suspend () -> TierSearchOutcome
            ) {
                val branchStartNs = System.nanoTime()
                try {
                    if (streamCancelToken.isCancelled()) return
                    val outcome = searchCandidates()
                    if (outcome.error != null) {
                        if (!streamCancelToken.isCancelled()) {
                            val ms = (System.nanoTime() - branchStartNs) / 1_000_000L
                            val reason = "err=${YouTubeMusicClient.summarizeStreamError(outcome.error)} (${ms}ms)"
                            tierFailures[tierLabel] = reason
                            Log.w("ZuneStreamDiag", "$tierLabel [${track.title}]: $reason")
                        }
                        return
                    }
                    val candidates = outcome.tracks.filter { cand ->
                        val vid = cand.videoId?.trim()
                        !vid.isNullOrBlank() &&
                            YOUTUBE_VIDEO_ID_PATTERN.matches(vid) &&
                            vid !in excludeVideoIds
                    }
                    val matched = selectBestYouTubeMatch(
                        sourceTrack = track,
                        candidates = candidates
                    ) ?: run {
                        if (!streamCancelToken.isCancelled()) {
                            val ms = (System.nanoTime() - branchStartNs) / 1_000_000L
                            val reason = "sin match (raw=${outcome.rawCount}->${candidates.size} cand->0, ${ms}ms)"
                            tierFailures[tierLabel] = reason
                            Log.w("ZuneStreamDiag", "$tierLabel [${track.title}]: $reason")
                        }
                        return
                    }
                    val matchedVideoId = matched.videoId?.trim()
                        ?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) }
                        ?: run {
                            if (!streamCancelToken.isCancelled()) {
                                tierFailures[tierLabel] = "videoId inválido"
                            }
                            return
                        }
                    if (streamCancelToken.isCancelled()) return

                    val streamResult = youTubeMusicClient.resolveDirectAudioStream(
                        videoIdOrUrl = matchedVideoId,
                        preferOpus = preferOpus,
                        includeSponsorSegments = false,
                        qualityPreset = qualityPreset,
                        timeoutMs = timeoutMs,
                        externalCancelToken = streamCancelToken
                    )
                    val streamErr = streamResult.exceptionOrNull()
                    if (streamErr is CancellationException) throw streamErr
                    if (isRateLimitOrCaptchaError(streamErr)) {
                        recordBackgroundMatchRateLimit(streamErr)
                    }
                    val stream = streamResult.getOrNull() ?: run {
                        if (!streamCancelToken.isCancelled()) {
                            val ms = (System.nanoTime() - branchStartNs) / 1_000_000L
                            val reason = "raw=${outcome.rawCount}->${candidates.size} cand->1 [${YouTubeMusicClient.summarizeStreamError(streamErr)}] (${ms}ms)"
                            tierFailures[tierLabel] = reason
                            Log.w("ZuneStreamDiag", "$tierLabel [$matchedVideoId]: $reason")
                        }
                        return
                    }

                    if (stream.streamUrl.isBlank() ||
                        TrackMediaMapper.isBlockedPreviewAudioUrl(stream.streamUrl)
                    ) {
                        if (!streamCancelToken.isCancelled()) {
                            tierFailures[tierLabel] = "URL vacía o bloqueada"
                        }
                        return
                    }

                    val resolvedTrack = if (track.isSpotifyCatalog) {
                        mergeSpotifyTrackWithYouTubeMetadata(
                            sourceTrack = track,
                            matched = matched,
                            resolvedVideoId = stream.videoId
                        ).copy(
                            streamUrl = stream.streamUrl,
                            mimeType = stream.mimeType,
                            audioFormat = stream.audioFormat,
                            bitrateKbps = stream.bitrateKbps,
                            durationMs = matched.durationMs.takeIf { it > 0L }
                                ?: stream.durationMs.takeIf { it > 0L }
                                ?: track.durationMs
                        )
                    } else if (track.isLegacyCatalog) {
                        track.copy(
                            videoId = stream.videoId,
                            streamUrl = stream.streamUrl,
                            mimeType = stream.mimeType,
                            audioFormat = stream.audioFormat,
                            bitrateKbps = stream.bitrateKbps,
                            artworkUri = track.artworkUri?.takeIf { it.isNotBlank() } ?: matched.artworkUri,
                            durationMs = track.durationMs.takeIf { it > 0L } ?: stream.durationMs
                        )
                    } else {
                        matched.copy(
                            videoId = stream.videoId,
                            streamUrl = stream.streamUrl,
                            mimeType = stream.mimeType,
                            audioFormat = stream.audioFormat,
                            bitrateKbps = stream.bitrateKbps,
                            artworkUri = track.artworkUri?.takeIf { it.isNotBlank() } ?: matched.artworkUri,
                            durationMs = track.durationMs.takeIf { it > 0L } ?: stream.durationMs
                        )
                    }
                    if (winnerDeferred.complete(resolvedTrack to stream)) {
                        if (track.isSpotifyCatalog) {
                            repositoryRaceScope.launch {
                                persistEnrichedSpotifyTrackMetadata(
                                    sourceTrack = track,
                                    enriched = resolvedTrack
                                )
                            }
                        }
                        val ms = (System.nanoTime() - branchStartNs) / 1_000_000L
                        Log.i(
                            "ZuneStreamDiag",
                            "WINNER $tierLabel [${track.title}] vid=${stream.videoId} (raw=${outcome.rawCount}->${candidates.size} cand, ${ms}ms)"
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    if (!streamCancelToken.isCancelled()) {
                        val ms = (System.nanoTime() - branchStartNs) / 1_000_000L
                        val reason = "${YouTubeMusicClient.summarizeStreamError(t)} (${ms}ms)"
                        tierFailures[tierLabel] = reason
                        Log.w("ZuneStreamDiag", "$tierLabel excepción [${track.title}]: $reason")
                    }
                } finally {
                    markBranchComplete()
                }
            }

            // Lanza simultáneamente los 3 niveles en paralelo sobre repositoryRaceScope (Dispatchers.IO)
            val tier1AlbumJob = repositoryRaceScope.launch {
                runTierBranch(tierLabel = "T1", streamCancelToken = tier1StreamToken) {
                    val res = youTubeMusicClient.searchTier1AlbumSongs(
                        query = albumQuery,
                        limit = STRICT_MATCH_SEARCH_LIMIT
                    )
                    val err = res.exceptionOrNull()
                    if (err is CancellationException) throw err
                    val outcome = res.getOrNull()
                    TierSearchOutcome(
                        rawCount = outcome?.rawCount ?: 0,
                        tracks = outcome?.tracks.orEmpty(),
                        error = err
                    )
                }
            }
            val tier2OfficialAudioJob = repositoryRaceScope.launch {
                runTierBranch(tierLabel = "T2", streamCancelToken = tier2StreamToken) {
                    val res = youTubeMusicClient.searchTier2OfficialAudio(
                        query = officialAudioQuery,
                        limit = STRICT_MATCH_SEARCH_LIMIT
                    )
                    val err = res.exceptionOrNull()
                    if (err is CancellationException) throw err
                    val outcome = res.getOrNull()
                    TierSearchOutcome(
                        rawCount = outcome?.rawCount ?: 0,
                        tracks = outcome?.tracks.orEmpty(),
                        error = err
                    )
                }
            }
            val tier3PublicYouTubeJob = repositoryRaceScope.launch {
                runTierBranch(tierLabel = "T3", streamCancelToken = tier3StreamToken) {
                    val t3RawRef = AtomicInteger(0)
                    val t3ErrRef = AtomicReference<Throwable?>(null)
                    val tracks = youTubeMusicClient.searchTier3PublicYouTube(
                        query = baseQuery,
                        limit = STRICT_MATCH_SEARCH_LIMIT,
                        timeoutMs = timeoutMs,
                        externalCancelToken = tier3SearchToken,
                        onDiagnostics = { rawCount, err ->
                            t3RawRef.set(rawCount)
                            if (err != null) t3ErrRef.set(err)
                        }
                    )
                    TierSearchOutcome(
                        rawCount = t3RawRef.get(),
                        tracks = tracks,
                        error = t3ErrRef.get()
                    )
                }
            }

            val winner = try {
                withTimeoutOrNull(timeoutMs) {
                    winnerDeferred.await()
                }
            } finally {
                // Primer stream válido gana (o expira el timeout): cancela OkHttp y ramas restantes
                tier1StreamToken.cancelAll()
                tier2StreamToken.cancelAll()
                tier3SearchToken.cancelAll()
                tier3StreamToken.cancelAll()
                tier1AlbumJob.cancel()
                tier2OfficialAudioJob.cancel()
                tier3PublicYouTubeJob.cancel()
            }

            if (winner != null) {
                val (resolvedTrack, stream) = winner
                cacheMappedVideoId(sourceTrack = track, effectiveTrack = resolvedTrack, videoId = stream.videoId)
                return@withContext Result.success(winner)
            }

            val raceSummary = listOf("T1", "T2", "T3").mapNotNull { label ->
                tierFailures[label]?.let { "$label: $it" }
            }.joinToString(" ; ").ifBlank { "timeout/sin respuesta" }
            val raceMs = (System.nanoTime() - raceStartNs) / 1_000_000L
            Log.w("ZuneStreamDiag", "Carrera sin ganador [${track.title}]: $raceSummary | ${raceMs}ms -> intentando FB searchTracks")

            // Último intento usando la misma búsqueda de la pestaña Buscar (searchTracks)
            val fbStartNs = System.nanoTime()
            val fbDiagRef = AtomicReference("")
            val fbVideoId = runCatchingCancellable {
                resolveYouTubeVideoIdForCatalogTrack(
                    track = track,
                    excludeVideoIds = excludeVideoIds,
                    strictOfficialAlbumFallback = false,
                    onSearchDiagnostic = { diag -> fbDiagRef.set(diag) }
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                fbDiagRef.set("err=${YouTubeMusicClient.summarizeStreamError(err)}")
            }.getOrNull()

            if (!fbVideoId.isNullOrBlank() &&
                YOUTUBE_VIDEO_ID_PATTERN.matches(fbVideoId) &&
                fbVideoId !in excludeVideoIds
            ) {
                val fbStreamResult = youTubeMusicClient.resolveDirectAudioStream(
                    videoIdOrUrl = fbVideoId,
                    preferOpus = preferOpus,
                    includeSponsorSegments = false,
                    qualityPreset = qualityPreset,
                    timeoutMs = timeoutMs
                )
                val fbStreamErr = fbStreamResult.exceptionOrNull()
                if (fbStreamErr is CancellationException) throw fbStreamErr
                val fbStream = fbStreamResult.getOrNull()
                if (fbStream != null &&
                    fbStream.streamUrl.isNotBlank() &&
                    !TrackMediaMapper.isBlockedPreviewAudioUrl(fbStream.streamUrl)
                ) {
                    val resolvedTrack = track.copy(
                        videoId = fbStream.videoId,
                        streamUrl = fbStream.streamUrl,
                        mimeType = fbStream.mimeType,
                        audioFormat = fbStream.audioFormat,
                        bitrateKbps = fbStream.bitrateKbps,
                        durationMs = track.durationMs.takeIf { it > 0L } ?: fbStream.durationMs
                    )
                    cacheMappedVideoId(sourceTrack = track, effectiveTrack = resolvedTrack, videoId = fbStream.videoId)
                    val fbMs = (System.nanoTime() - fbStartNs) / 1_000_000L
                    val totalMs = (System.nanoTime() - raceStartNs) / 1_000_000L
                    Log.i(
                        "ZuneStreamDiag",
                        "WINNER FB [${track.title}] vid=${fbStream.videoId} (${fbDiagRef.get()}, fb=${fbMs}ms, total=${totalMs}ms)"
                    )
                    return@withContext Result.success(resolvedTrack to fbStream)
                } else {
                    val fbMs = (System.nanoTime() - fbStartNs) / 1_000_000L
                    val totalMs = (System.nanoTime() - raceStartNs) / 1_000_000L
                    val fbErrText = if (fbStream != null) {
                        "URL vacía o bloqueada"
                    } else {
                        YouTubeMusicClient.summarizeStreamError(fbStreamErr)
                    }
                    val diag = "$raceSummary ; FB(${fbDiagRef.get()}): $fbErrText (${fbMs}ms) | ${totalMs}ms"
                    Log.e("ZuneStreamDiag", "Carrera+FB fallida [${track.title}]: $diag")
                    return@withContext Result.failure(IllegalStateException(diag))
                }
            }

            val fbMs = (System.nanoTime() - fbStartNs) / 1_000_000L
            val totalMs = (System.nanoTime() - raceStartNs) / 1_000_000L
            val fbDetail = fbDiagRef.get().ifBlank { "sin match" }
            val diag = "$raceSummary ; FB: sin match ($fbDetail, ${fbMs}ms) | ${totalMs}ms"
            Log.e("ZuneStreamDiag", "Carrera+FB fallida [${track.title}]: $diag")
            Result.failure(IllegalStateException(diag))
        } finally {
            activePlaybackSearchCount.decrementAndGet()
            scheduleIdleResumeIfPending()
        }
    }

    /**
     * Respaldo concurrente excluyendo el `videoId` fallido mediante la misma carrera de 3 niveles.
     */
    suspend fun resolveAlternativeOfficialStream(
        track: Track,
        failedVideoId: String?,
        preferOpus: Boolean = true,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH
    ): Result<Pair<Track, ResolvedAudioStream>> = withContext(Dispatchers.IO) {
        val excluded = buildSet {
            failedVideoId?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            track.videoId?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        invalidateMappedYouTubeVideoId(track.id, track.title, track.artist)
        val cleanTrackId = track.id.trim()
        val keysToDelete = buildMappingKeys(cleanTrackId, track.title, track.artist)
        if (keysToDelete.isNotEmpty()) {
            runCatchingCancellable { videoIdMappingDao.deleteByKeys(keysToDelete) }
        }
        if (isCatalogTrackId(cleanTrackId)) {
            runCatchingCancellable { playlistDao.clearCatalogTrackVideoId(cleanTrackId) }
        }
        if (track.isSpotifyCatalog) {
            return@withContext resolveSpotifyTrackSingleSearchStream(
                track = track.copy(videoId = null, streamUrl = null),
                preferOpus = preferOpus,
                qualityPreset = qualityPreset,
                excludeVideoIds = excluded,
                timeoutMs = PARALLEL_RESOLUTION_TIMEOUT_MS
            )
        }
        resolveYouTubeStreamParallelRace(
            track = track.copy(videoId = null, streamUrl = null),
            preferOpus = preferOpus,
            qualityPreset = qualityPreset,
            excludeVideoIds = excluded,
            timeoutMs = PARALLEL_RESOLUTION_TIMEOUT_MS
        )
    }

    /**
     * Para pistas de catálogo de Spotify (`sp_`), realiza una **única** búsqueda en YouTube Music
     * exigiendo coincidencia real de título y artista (sin respaldo `firstOrNull`) y utiliza el
     * mismo `videoId` ganador para audio, carátula y metadatos.
     */
    private suspend fun resolveSpotifyTrackSingleSearchStream(
        track: Track,
        preferOpus: Boolean = true,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH,
        excludeVideoIds: Set<String> = emptySet(),
        timeoutMs: Long = PARALLEL_RESOLUTION_TIMEOUT_MS
    ): Result<Pair<Track, ResolvedAudioStream>> = withContext(Dispatchers.IO) {
        activePlaybackSearchCount.incrementAndGet()
        notifyUserActivityForBackgroundMatching("playback_search")
        try {
            var rateLimitErr: Throwable? = null
            var hadTransientError = false
            val matched = findBestSpotifyYouTubeMatch(
                sourceTrack = track,
                excludeVideoIds = excludeVideoIds,
                onRateLimitDetected = { err ->
                    rateLimitErr = err
                    recordBackgroundMatchRateLimit(err)
                },
                onTransientError = { hadTransientError = true }
            )
            if (rateLimitErr != null) {
                return@withContext Result.failure(
                    IllegalStateException("Límite 429/reCaptcha al buscar '${track.title}'", rateLimitErr)
                )
            }
            val matchedVideoId = matched?.videoId?.trim()
                ?.takeIf { YOUTUBE_VIDEO_ID_PATTERN.matches(it) && it !in excludeVideoIds }
                ?: run {
                    if (!hadTransientError && excludeVideoIds.isEmpty()) {
                        markTrackUnmatched(track.id)
                    }
                    return@withContext Result.failure(
                        IllegalStateException("Sin coincidencia de título y artista para '${track.title}'")
                    )
                }

            val streamResult = youTubeMusicClient.resolveDirectAudioStream(
                videoIdOrUrl = matchedVideoId,
                preferOpus = preferOpus,
                includeSponsorSegments = false,
                qualityPreset = qualityPreset,
                timeoutMs = timeoutMs
            )
            val streamErr = streamResult.exceptionOrNull()
            if (streamErr is CancellationException) throw streamErr
            if (isRateLimitOrCaptchaError(streamErr)) {
                recordBackgroundMatchRateLimit(streamErr)
            }
            val stream = streamResult.getOrNull()
            if (stream == null ||
                stream.streamUrl.isBlank() ||
                TrackMediaMapper.isBlockedPreviewAudioUrl(stream.streamUrl)
            ) {
                val errSummary = if (stream != null) {
                    "URL vacía o bloqueada"
                } else {
                    YouTubeMusicClient.summarizeStreamError(streamErr)
                }
                return@withContext Result.failure(
                    IllegalStateException("Stream no disponible para $matchedVideoId: $errSummary")
                )
            }

            val enriched = mergeSpotifyTrackWithYouTubeMetadata(
                sourceTrack = track,
                matched = matched,
                resolvedVideoId = stream.videoId
            ).copy(
                streamUrl = stream.streamUrl,
                mimeType = stream.mimeType,
                audioFormat = stream.audioFormat,
                bitrateKbps = stream.bitrateKbps,
                durationMs = matched.durationMs.takeIf { it > 0L }
                    ?: stream.durationMs.takeIf { it > 0L }
                    ?: track.durationMs
            )
            clearTrackUnmatched(track.id)
            persistEnrichedSpotifyTrackMetadata(
                sourceTrack = track,
                enriched = enriched
            )
            Log.i(
                "ZuneStreamDiag",
                "SPOTIFY single-search [${track.title}] vid=${stream.videoId}"
            )
            Result.success(enriched to stream)
        } finally {
            activePlaybackSearchCount.decrementAndGet()
            scheduleIdleResumeIfPending()
        }
    }

    private fun selectSafeRelaxedYouTubeMatch(sourceTrack: Track, candidates: List<Track>): Track? {
        if (candidates.isEmpty()) return null
        val targetTitle = normalizeMatchToken(sourceTrack.title)
        val sourceArtists = extractNormalizedArtists(sourceTrack.artist)
        if (targetTitle.length < 2 || sourceArtists.isEmpty()) return null
        val primaryArtist = sourceArtists.first()
        val sourceTitleNorm = normalizeDiacriticsOnly(sourceTrack.title)
        val sourceArtistNorm = normalizeDiacriticsOnly(sourceTrack.artist)
        val ignoreSourceAlbum = sourceTrack.isSpotifyCatalog
        val sourceAlbumNorm = if (ignoreSourceAlbum) "" else normalizeDiacriticsOnly(sourceTrack.album)
        val cleanSourceAlbum = if (ignoreSourceAlbum) {
            null
        } else {
            ArtistNameNormalizer.cleanAlbumForSearch(sourceTrack.album)
                ?.let { normalizeMatchToken(it) }
        }
        val sourceCombinedForVersionCheck = if (ignoreSourceAlbum) {
            "$sourceTitleNorm $sourceArtistNorm"
        } else {
            "$sourceTitleNorm $sourceAlbumNorm $sourceArtistNorm"
        }
        val targetDurationMs = sourceTrack.durationMs

        var bestCandidate: Track? = null
        var bestScore = Int.MIN_VALUE
        for (candidate in candidates) {
            if (candidate.videoId.isNullOrBlank()) continue
            if (isInvalidTrackTitle(candidate.title, candidate.id)) continue
            if (isInvalidArtistPlaceholder(candidate.artist)) continue
            if (hasDisallowedUnofficialVersion(
                    sourceCombinedNorm = sourceCombinedForVersionCheck,
                    sourceArtistNorm = sourceArtistNorm,
                    candidateTitleRaw = candidate.title,
                    candidateArtistRaw = candidate.artist,
                    candidateAlbumRaw = candidate.album
                )
            ) {
                continue
            }
            val candTitleNorm = normalizeMatchToken(candidate.title)
            val candArtistNorm = normalizeMatchToken(stripChannelSuffixes(candidate.artist))
            val titleOk = candTitleNorm == targetTitle ||
                candTitleNorm.startsWith("$targetTitle ") ||
                targetTitle.startsWith("$candTitleNorm ")
            // Nunca aceptar candidatos cuyo artista/canal no contenga al artista original (evita covers).
            val artistOk = sourceArtists.any { src ->
                src.length >= 2 && (candArtistNorm.contains(src) || isExactOrCollapsedArtistMatch(src, candArtistNorm))
            } || (primaryArtist.length >= 2 && candArtistNorm.contains(primaryArtist))
            if (!titleOk || !artistOk) continue

            if (targetDurationMs > 0L && candidate.durationMs > 0L) {
                val diffSec = kotlin.math.abs(candidate.durationMs - targetDurationMs) / 1000L
                val maxAllowed = maxOf(45L, (targetDurationMs / 1000L) / 3L)
                if (diffSec > maxAllowed) continue
            }

            val candAlbumNorm = ArtistNameNormalizer.cleanAlbumForSearch(candidate.album)
                ?.let { normalizeMatchToken(it) }
            val albumBonus = when {
                !cleanSourceAlbum.isNullOrEmpty() && !candAlbumNorm.isNullOrEmpty() &&
                    (candAlbumNorm == cleanSourceAlbum || candAlbumNorm.contains(cleanSourceAlbum)) -> 55
                !candAlbumNorm.isNullOrEmpty() -> 18
                else -> 0
            }

            var score = albumBonus
            if (candTitleNorm == targetTitle) score += 80 else if (candTitleNorm.startsWith(targetTitle)) score += 40
            if (candArtistNorm.contains(primaryArtist)) score += 60
            if (isOfficialChannelLabel(candidate.artist)) score += 25
            if (targetDurationMs > 0L && candidate.durationMs > 0L) {
                val diffSec = kotlin.math.abs(candidate.durationMs - targetDurationMs) / 1000L
                if (diffSec <= 8L) score += 40 else if (diffSec <= 20L) score += 20
            }
            if (score > bestScore) {
                bestScore = score
                bestCandidate = candidate
            }
        }
        return bestCandidate
    }

    /**
     * Resuelve el stream directo sin anuncios ni segmentos publicitarios para Media3:
     * 1. Verifica primero si existe una descarga offline registrada por ID o una coincidencia en
     *    la biblioteca Local/Offline (título + artista) para reproducir sin gastar datos.
     * 2. Si no está en Local y `allowOnlineResolution` está activo, resuelve automáticamente el
     *    stream mediante el motor de YouTube Music (buscando `"{título} {artista}"` para pistas
     *    catálogo), preservando los metadatos y la carátula en alta resolución.
     */
    suspend fun resolveStreamForPlayback(
        track: Track,
        preferOpus: Boolean = true,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH,
        allowOnlineResolution: Boolean = true,
        isPrioritySelection: Boolean = true
    ): Result<Pair<Track, ResolvedAudioStream>> {
        if (!isPrioritySelection) {
            return resolveStreamForPlaybackInternal(
                track = track,
                preferOpus = preferOpus,
                qualityPreset = qualityPreset,
                allowOnlineResolution = allowOnlineResolution
            )
        }

        return coroutineScope {
            val deferred = async {
                resolveStreamForPlaybackInternal(
                    track = track,
                    preferOpus = preferOpus,
                    qualityPreset = qualityPreset,
                    allowOnlineResolution = allowOnlineResolution
                )
            }
            val previous = activePlaybackResolutionJob.getAndSet(deferred)
            if (previous != null && previous !== deferred) {
                previous.cancel(
                    CancellationException("Reemplazado por nueva selección de pista: ${track.id}")
                )
            }
            try {
                deferred.await()
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                activePlaybackResolutionJob.compareAndSet(deferred, null)
                scheduleIdleResumeIfPending()
            }
        }
    }

    private suspend fun resolveStreamForPlaybackInternal(
        track: Track,
        preferOpus: Boolean = true,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH,
        allowOnlineResolution: Boolean = true
    ): Result<Pair<Track, ResolvedAudioStream>> {
        // Solo consulta descargas offline o biblioteca local cuando la pista es local o estamos en modo offline
        if (track.isLocal || !allowOnlineResolution) {
            val downloaded = withContext(Dispatchers.IO) { downloadedTrackDao.getById(track.id) }
            if (downloaded != null) {
                val file = File(downloaded.localFilePath)
                if (file.exists() && file.length() > 0L) {
                    val baseLocal = downloaded.toLocalPlayableTrack(file)
                    val preservedArtwork = track.artworkUri?.takeIf { it.isNotBlank() } ?: baseLocal.artworkUri
                    val localTrack = baseLocal.copy(artworkUri = preservedArtwork)
                    val localStream = ResolvedAudioStream(
                        videoId = downloaded.videoId,
                        streamUrl = localTrack.mediaUri,
                        mimeType = downloaded.mimeType ?: "audio/mp4",
                        audioFormat = runCatching { AudioFormat.valueOf(downloaded.audioFormat) }
                            .getOrDefault(AudioFormat.OPUS),
                        bitrateKbps = downloaded.bitrateKbps ?: 160,
                        durationMs = downloaded.durationMs
                    )
                    return Result.success(localTrack to localStream)
                }
            }
            if ((track.isLegacyCatalog || track.isSpotifyCatalog || track.videoId.isNullOrBlank()) &&
                !isInvalidTrackTitle(track.title, track.id)
            ) {
                val localMatch = findMatchingLocalTrack(title = track.title, artist = track.artist)
                if (localMatch != null && localMatch.mediaUri.isNotBlank()) {
                    val mergedTrack = track.copy(
                        source = TrackSource.LOCAL,
                        mediaUri = localMatch.mediaUri,
                        artworkUri = track.artworkUri?.takeIf { it.isNotBlank() } ?: localMatch.artworkUri,
                        mimeType = localMatch.mimeType,
                        audioFormat = localMatch.audioFormat,
                        bitrateKbps = localMatch.bitrateKbps,
                        durationMs = localMatch.durationMs.takeIf { it > 0L } ?: track.durationMs
                    )
                    val localStream = ResolvedAudioStream(
                        videoId = localMatch.videoId ?: localMatch.id,
                        streamUrl = localMatch.mediaUri,
                        mimeType = localMatch.mimeType ?: "audio/mp4",
                        audioFormat = localMatch.audioFormat,
                        bitrateKbps = localMatch.bitrateKbps ?: 256,
                        durationMs = mergedTrack.durationMs
                    )
                    return Result.success(mergedTrack to localStream)
                }
            }
            if (!allowOnlineResolution) {
                return Result.failure(
                    IllegalStateException("Modo sin conexión activo y pista no disponible localmente")
                )
            }
        }

        // Blindaje anti-placeholders: si una pista remota llega sin título o artista real,
        // intenta hidratarla desde caché antes de lanzar la carrera en paralelo.
        val needsRemoteHydration = !track.isLocal && (
            isInvalidTrackTitle(track.title, track.id) ||
                (track.isLegacyCatalog && isInvalidArtistPlaceholder(track.artist))
            )
        val baseEffectiveTrack = if (needsRemoteHydration) {
            val hydrated = withTimeoutOrNull(PARALLEL_RESOLUTION_TIMEOUT_MS) {
                getCachedCatalogTrackById(track.id).getOrNull()
            }
            if (hydrated != null && !isInvalidTrackTitle(hydrated.title, hydrated.id)) {
                hydrated.copy(
                    videoId = track.videoId?.takeIf { it.isNotBlank() } ?: hydrated.videoId,
                    artworkUri = hydrated.artworkUri?.takeIf { it.isNotBlank() } ?: track.artworkUri,
                    isFavorite = track.isFavorite
                )
            } else if (track.videoId.isNullOrBlank() && isInvalidTrackTitle(track.title, track.id)) {
                return Result.failure(
                    IllegalStateException("Resolución bloqueada: metadatos inválidos para ${track.id}")
                )
            } else {
                track
            }
        } else {
            track
        }

        val didResetSpotifyIds = if (track.isSpotifyCatalog) {
            ensureOneTimeSpotifyVideoIdReset()
        } else {
            false
        }
        val effectiveTrack = if (didResetSpotifyIds) {
            baseEffectiveTrack.copy(videoId = null)
        } else {
            baseEffectiveTrack
        }

        // Orden de búsqueda: memoria -> Room (Dispatchers.IO) -> internet.
        // Para pistas sp_, una sola búsqueda estricta alimenta audio, carátula y metadatos.
        val trackToResolve = if (effectiveTrack.videoId.isNullOrBlank()) {
            val mappedVideoId = getCachedMappedYouTubeVideoId(effectiveTrack)
                ?: lookupPersistedVideoId(effectiveTrack)
            if (!mappedVideoId.isNullOrBlank()) {
                val cleanId = effectiveTrack.id.trim()
                if (cleanId.isNotEmpty()) {
                    repositoryRaceScope.launch {
                        runCatchingCancellable {
                            playlistDao.backfillMissingTrackVideoId(cleanId, mappedVideoId)
                        }
                    }
                }
                effectiveTrack.copy(videoId = mappedVideoId)
            } else if (effectiveTrack.isSpotifyCatalog) {
                return resolveSpotifyTrackSingleSearchStream(
                    track = effectiveTrack,
                    preferOpus = preferOpus,
                    qualityPreset = qualityPreset,
                    timeoutMs = PARALLEL_RESOLUTION_TIMEOUT_MS
                )
            } else {
                return resolveYouTubeStreamParallelRace(
                    track = effectiveTrack,
                    preferOpus = preferOpus,
                    qualityPreset = qualityPreset,
                    timeoutMs = PARALLEL_RESOLUTION_TIMEOUT_MS
                )
            }
        } else {
            effectiveTrack
        }

        val primaryResult = youTubeMusicClient.resolveTrackForPlayback(
            track = trackToResolve,
            preferOpus = preferOpus,
            qualityPreset = qualityPreset
        ).onFailure { error ->
            if (error is CancellationException) throw error
        }

        if (primaryResult.isSuccess) {
            if (effectiveTrack.isSpotifyCatalog) {
                clearTrackUnmatched(effectiveTrack.id)
            }
            return primaryResult.map { (ytTrack, stream) ->
                if (effectiveTrack.isSpotifyCatalog) {
                    val enriched = mergeSpotifyTrackWithYouTubeMetadata(
                        sourceTrack = effectiveTrack,
                        matched = ytTrack,
                        resolvedVideoId = stream.videoId
                    ).copy(
                        streamUrl = stream.streamUrl,
                        mimeType = stream.mimeType,
                        audioFormat = stream.audioFormat,
                        bitrateKbps = stream.bitrateKbps,
                        durationMs = ytTrack.durationMs.takeIf { it > 0L }
                            ?: stream.durationMs.takeIf { it > 0L }
                            ?: effectiveTrack.durationMs
                    )
                    repositoryRaceScope.launch {
                        persistEnrichedSpotifyTrackMetadata(
                            sourceTrack = effectiveTrack,
                            enriched = enriched
                        )
                    }
                    enriched to stream
                } else if (effectiveTrack.isLegacyCatalog) {
                    effectiveTrack.copy(
                        videoId = stream.videoId,
                        streamUrl = stream.streamUrl,
                        mimeType = stream.mimeType,
                        audioFormat = stream.audioFormat,
                        bitrateKbps = stream.bitrateKbps,
                        artworkUri = effectiveTrack.artworkUri?.takeIf { it.isNotBlank() } ?: ytTrack.artworkUri,
                        durationMs = effectiveTrack.durationMs.takeIf { it > 0L } ?: ytTrack.durationMs
                    ) to stream
                } else {
                    ytTrack to stream
                }
            }
        }

        // Solo para pistas de catálogo heredado o Spotify con videoId guardado y conexión activa:
        // invalida el ID fallido (memoria, video_id_mapping y playlist_tracks) y reintenta una sola vez excluyéndolo.
        val isCatalogTrack = !effectiveTrack.isLocal &&
            (effectiveTrack.isLegacyCatalog || effectiveTrack.isSpotifyCatalog)
        val failedVideoId = trackToResolve.videoId?.trim()?.takeIf { it.isNotEmpty() }
        if (isCatalogTrack && failedVideoId != null && allowOnlineResolution && isNetworkCurrentlyOnline()) {
            val cleanId = effectiveTrack.id.trim()
            invalidateMappedYouTubeVideoId(cleanId, effectiveTrack.title, effectiveTrack.artist)
            withContext(Dispatchers.IO) {
                val keysToDelete = buildMappingKeys(cleanId, effectiveTrack.title, effectiveTrack.artist)
                if (keysToDelete.isNotEmpty()) {
                    runCatchingCancellable { videoIdMappingDao.deleteByKeys(keysToDelete) }
                }
                if (isCatalogTrackId(cleanId)) {
                    runCatchingCancellable { playlistDao.clearCatalogTrackVideoId(cleanId) }
                }
            }
            return if (effectiveTrack.isSpotifyCatalog) {
                resolveSpotifyTrackSingleSearchStream(
                    track = effectiveTrack.copy(videoId = null, streamUrl = null),
                    preferOpus = preferOpus,
                    qualityPreset = qualityPreset,
                    excludeVideoIds = setOf(failedVideoId),
                    timeoutMs = PARALLEL_RESOLUTION_TIMEOUT_MS
                )
            } else {
                resolveYouTubeStreamParallelRace(
                    track = effectiveTrack.copy(videoId = null, streamUrl = null),
                    preferOpus = preferOpus,
                    qualityPreset = qualityPreset,
                    excludeVideoIds = setOf(failedVideoId),
                    timeoutMs = PARALLEL_RESOLUTION_TIMEOUT_MS
                )
            }
        }

        return primaryResult.map { (ytTrack, stream) -> ytTrack to stream }
    }

    /**
     * Evalúa candidatos en memoria (sub-milisegundo por lote) descartando automáticamente:
     * - Covers, tributos, karaoke, instrumentales, remixes, en vivo, slowed o nightcore no pedidos.
     * - Pistas cuyo título no coincida con el título oficial buscado.
     * - Pistas cuyo artista/canal no corresponda al artista oficial (o canal Topic/VEVO/Oficial).
     * - Diferencias extremas de duración cuando ambas pistas informan duración.
     */
    private fun selectBestYouTubeMatch(sourceTrack: Track, candidates: List<Track>): Track? {
        if (candidates.isEmpty()) return null
        val targetTitle = normalizeMatchToken(sourceTrack.title)
        val sourceArtists = extractNormalizedArtists(sourceTrack.artist)
        if (targetTitle.isEmpty() || sourceArtists.isEmpty()) return null

        val sourceTitleNorm = normalizeDiacriticsOnly(sourceTrack.title)
        val sourceArtistNorm = normalizeDiacriticsOnly(sourceTrack.artist)
        val ignoreSourceAlbum = sourceTrack.isSpotifyCatalog
        val sourceAlbumNorm = if (ignoreSourceAlbum) "" else normalizeDiacriticsOnly(sourceTrack.album)
        val sourceCombinedForVersionCheck = if (ignoreSourceAlbum) {
            "$sourceTitleNorm $sourceArtistNorm"
        } else {
            "$sourceTitleNorm $sourceAlbumNorm $sourceArtistNorm"
        }
        val targetDurationMs = sourceTrack.durationMs

        var bestCandidate: Track? = null
        var bestScore = Int.MIN_VALUE

        for (candidate in candidates) {
            if (candidate.videoId.isNullOrBlank()) continue
            if (isInvalidTrackTitle(candidate.title, candidate.id)) continue
            if (isInvalidArtistPlaceholder(candidate.artist)) continue

            // 1. Exclusión automática de covers y versiones no oficiales (si no están en la original)
            if (hasDisallowedUnofficialVersion(
                    sourceCombinedNorm = sourceCombinedForVersionCheck,
                    sourceArtistNorm = sourceArtistNorm,
                    candidateTitleRaw = candidate.title,
                    candidateArtistRaw = candidate.artist,
                    candidateAlbumRaw = candidate.album
                )
            ) {
                continue
            }

            // 2. Validación obligatoria de artista/canal oficial (o Topic / VEVO / Official)
            val artistScore = evaluateOfficialArtistMatch(
                sourceArtists = sourceArtists,
                candidateArtistRaw = candidate.artist
            )
            if (artistScore <= 0) continue

            // 3. Validación obligatoria de título oficial (permite prefijo "Artista - Título")
            val titleScore = evaluateOfficialTitleMatch(
                targetTitle = targetTitle,
                sourceArtists = sourceArtists,
                candidateTitleRaw = candidate.title
            )
            if (titleScore <= 0) continue

            // 4. Validación de duración razonable (descarta clips, previews o mixes largos)
            var durationScore = 0
            if (targetDurationMs > 0L && candidate.durationMs > 0L) {
                val diffSec = kotlin.math.abs(candidate.durationMs - targetDurationMs) / 1000L
                val maxAllowedDiffSec = maxOf(45L, (targetDurationMs / 1000L) / 3L)
                if (diffSec > maxAllowedDiffSec) continue
                durationScore = when {
                    diffSec <= 3L -> 60
                    diffSec <= 8L -> 45
                    diffSec <= 15L -> 25
                    diffSec <= 30L -> 5
                    else -> -25
                }
            }

            val cleanSourceAlbum = if (ignoreSourceAlbum) {
                null
            } else {
                ArtistNameNormalizer.cleanAlbumForSearch(sourceTrack.album)
                    ?.let { normalizeMatchToken(it) }
            }
            val candAlbumNorm = ArtistNameNormalizer.cleanAlbumForSearch(candidate.album)
                ?.let { normalizeMatchToken(it) }
            val albumScore = when {
                !cleanSourceAlbum.isNullOrEmpty() && !candAlbumNorm.isNullOrEmpty() &&
                    (candAlbumNorm == cleanSourceAlbum || candAlbumNorm.contains(cleanSourceAlbum) || cleanSourceAlbum.contains(candAlbumNorm)) -> 60
                // Prioriza pistas oficiales de tipo Song (incluyen metadato de álbum) frente a videos subidos por usuarios
                !candAlbumNorm.isNullOrEmpty() -> 20
                else -> 0
            }
            val officialChannelBonus = if (isOfficialChannelLabel(candidate.artist)) 35 else 0
            val totalScore = titleScore + artistScore + durationScore + albumScore + officialChannelBonus
            if (totalScore > bestScore) {
                bestScore = totalScore
                bestCandidate = candidate
            }
        }

        return bestCandidate
    }

    private fun hasDisallowedUnofficialVersion(
        sourceCombinedNorm: String,
        sourceArtistNorm: String,
        candidateTitleRaw: String,
        candidateArtistRaw: String,
        candidateAlbumRaw: String
    ): Boolean {
        val candTitleNorm = normalizeDiacriticsOnly(candidateTitleRaw)
        val candArtistNorm = normalizeDiacriticsOnly(candidateArtistRaw)
        val candAlbumNorm = normalizeDiacriticsOnly(candidateAlbumRaw)

        for (pattern in UNOFFICIAL_VERSION_REGEXES) {
            val inSource = pattern.containsMatchIn(sourceCombinedNorm)
            if (!inSource) {
                if (pattern.containsMatchIn(candTitleNorm) || pattern.containsMatchIn(candAlbumNorm)) {
                    return true
                }
            }
        }

        if (UNOFFICIAL_CHANNEL_REGEX.containsMatchIn(candArtistNorm) &&
            !UNOFFICIAL_CHANNEL_REGEX.containsMatchIn(sourceArtistNorm)
        ) {
            return true
        }

        for (pattern in UNOFFICIAL_EXTRA_TITLE_REGEXES) {
            if (pattern.containsMatchIn(candTitleNorm) && !pattern.containsMatchIn(sourceCombinedNorm)) {
                return true
            }
        }

        return false
    }

    private fun evaluateOfficialTitleMatch(
        targetTitle: String,
        sourceArtists: List<String>,
        candidateTitleRaw: String
    ): Int {
        val normalizedCandidate = normalizeMatchToken(candidateTitleRaw)
        if (normalizedCandidate.isEmpty()) return 0
        if (normalizedCandidate == targetTitle) return 120

        // Maneja títulos de video con formato "Artista - Título" verificando que el prefijo sea el artista
        val separatorMatch = TITLE_DASH_SPLIT_REGEX.split(candidateTitleRaw, limit = 2)
        if (separatorMatch.size == 2) {
            val prefixArtists = extractNormalizedArtists(separatorMatch[0])
            val prefixMatchesSource = prefixArtists.any { prefix ->
                sourceArtists.any { src -> isExactOrCollapsedArtistMatch(src, prefix) }
            }
            if (prefixMatchesSource) {
                val strippedCandTitle = normalizeMatchToken(separatorMatch[1])
                if (strippedCandTitle == targetTitle) return 110
                if (hasOnlySafeTitleSuffixTokens(targetTitle, strippedCandTitle)) return 90
            }
        }

        if (hasOnlySafeTitleSuffixTokens(targetTitle, normalizedCandidate)) return 95
        return 0
    }

    private fun hasOnlySafeTitleSuffixTokens(targetTitle: String, candidateTitle: String): Boolean {
        if (targetTitle.isEmpty() || candidateTitle.isEmpty()) return false
        val targetTokens = targetTitle.split(' ').filter { it.isNotEmpty() }
        val candTokens = candidateTitle.split(' ').filter { it.isNotEmpty() }
        if (candTokens.size <= targetTokens.size) return false
        if (candTokens.subList(0, targetTokens.size) != targetTokens) return false
        val extraTokens = candTokens.subList(targetTokens.size, candTokens.size)
        return extraTokens.all { token ->
            token in SAFE_OFFICIAL_TITLE_TOKENS || YEAR_TOKEN_REGEX.matches(token)
        }
    }

    private fun evaluateOfficialArtistMatch(
        sourceArtists: List<String>,
        candidateArtistRaw: String
    ): Int {
        val candidateArtists = extractNormalizedArtists(candidateArtistRaw)
        if (candidateArtists.isEmpty()) return 0

        var best = 0
        for (src in sourceArtists) {
            val srcTokens = src.split(' ').filter { it.isNotEmpty() }
            for (cand in candidateArtists) {
                if (isExactOrCollapsedArtistMatch(src, cand)) {
                    best = maxOf(best, 100)
                    continue
                }
                val candTokens = cand.split(' ').filter { it.isNotEmpty() }
                if (srcTokens.isNotEmpty() &&
                    candTokens.size > srcTokens.size &&
                    candTokens.subList(0, srcTokens.size) == srcTokens
                ) {
                    val extras = candTokens.subList(srcTokens.size, candTokens.size)
                    if (extras.all { it in SAFE_CHANNEL_SUFFIX_TOKENS }) {
                        best = maxOf(best, 90)
                    }
                }
            }
        }
        return best
    }

    private fun isExactOrCollapsedArtistMatch(src: String, cand: String): Boolean {
        if (src == cand) return true
        val srcNoArticle = src.removePrefix("the ").trim()
        val candNoArticle = cand.removePrefix("the ").trim()
        if (srcNoArticle.length >= 4 && srcNoArticle == candNoArticle) return true
        val srcCollapsed = src.replace(" ", "")
        val candCollapsed = cand.replace(" ", "")
        return srcCollapsed.length >= 5 && srcCollapsed == candCollapsed
    }

    private fun isOfficialChannelLabel(rawArtist: String): Boolean {
        return OFFICIAL_CHANNEL_INDICATOR_REGEX.containsMatchIn(rawArtist.trim())
    }

    private fun stripChannelSuffixes(raw: String): String {
        return OFFICIAL_CHANNEL_SUFFIX_REGEX.replace(raw.trim(), "").trim()
    }

    private fun extractNormalizedArtists(raw: String): List<String> {
        val cleaned = stripChannelSuffixes(raw)
        if (cleaned.isEmpty()) return emptyList()
        return ARTIST_SPLIT_REGEX.split(cleaned)
            .map { part -> normalizeMatchToken(stripChannelSuffixes(part)) }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun normalizeDiacriticsOnly(raw: String): String {
        if (raw.isBlank()) return ""
        return java.text.Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    fun buildTrackMatchSignature(title: String, artist: String): String {
        val normTitle = normalizeMatchToken(title)
        val normArtist = normalizeMatchArtist(artist)
        if (normTitle.isEmpty()) return ""
        return "$normTitle::$normArtist"
    }

    private fun normalizeMatchToken(raw: String): String {
        val stripped = raw
            .let { STRIP_PAREN_OFFICIAL_REGEX.replace(it, "") }
            .let { STRIP_BRACKET_OFFICIAL_REGEX.replace(it, "") }
            .let { STRIP_TRAILING_EDITION_REGEX.replace(it, "") }
        return java.text.Normalizer.normalize(stripped.trim().lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
            .replace(NON_ALNUM_REGEX, " ")
            .trim()
    }

    private fun normalizeMatchArtist(raw: String): String {
        val primary = ARTIST_SPLIT_REGEX.split(stripChannelSuffixes(raw))
            .firstOrNull()
            .orEmpty()
        return normalizeMatchToken(primary)
    }

    private fun PlaylistWithTracks.toDomain(): HybridPlaylist {
        val sortedTracks = tracks.sortedBy { it.positionIndex }.map { entity ->
            Track(
                id = entity.trackId,
                title = entity.title,
                artist = entity.artist,
                album = entity.album,
                durationMs = entity.durationMs,
                source = runCatching { TrackSource.valueOf(entity.source) }
                    .getOrDefault(TrackSource.YOUTUBE_MUSIC),
                mediaUri = entity.mediaUri,
                artworkUri = entity.artworkUri,
                videoId = entity.videoId,
                mimeType = entity.mimeType,
                audioFormat = runCatching { AudioFormat.valueOf(entity.audioFormat) }
                    .getOrDefault(AudioFormat.UNKNOWN),
                bitrateKbps = entity.bitrateKbps
            )
        }
        return HybridPlaylist(
            id = playlist.id,
            name = playlist.name,
            description = playlist.description,
            accountKey = playlist.accountKey,
            isSyncedWithAccount = playlist.isSyncedWithAccount,
            tracks = sortedTracks,
            updatedAtEpochMs = playlist.updatedAtEpochMs,
            coverArtworkUri = playlist.coverArtworkUri,
            sourceBrowseId = playlist.sourceBrowseId
        )
    }

    private fun Track.toPlaylistEntity(
        playlistId: Long,
        positionIndex: Int,
        addedAt: Long
    ): PlaylistTrackEntity = PlaylistTrackEntity(
        playlistId = playlistId,
        trackId = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        source = source.name,
        mediaUri = mediaUri,
        artworkUri = artworkUri,
        videoId = videoId,
        mimeType = mimeType,
        audioFormat = audioFormat.name,
        bitrateKbps = bitrateKbps,
        positionIndex = positionIndex,
        addedAtEpochMs = addedAt
    )

    private fun DownloadedTrackEntity.toLocalPlayableTrack(file: File): Track = Track(
        id = trackId,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        source = TrackSource.LOCAL,
        mediaUri = Uri.fromFile(file).toString(),
        artworkUri = artworkUri,
        videoId = videoId,
        mimeType = mimeType,
        audioFormat = runCatching { AudioFormat.valueOf(audioFormat) }
            .getOrDefault(AudioFormat.OPUS),
        bitrateKbps = bitrateKbps,
        sizeBytes = sizeBytes ?: file.length(),
        dateAddedSeconds = downloadedAtEpochMs / 1000L
    )

    private fun RecentlyPlayedEntity.toDomain(): Track = Track(
        id = trackId,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        source = runCatching { TrackSource.valueOf(source) }.getOrDefault(TrackSource.YOUTUBE_MUSIC),
        mediaUri = mediaUri,
        artworkUri = artworkUri,
        videoId = videoId,
        mimeType = mimeType,
        audioFormat = runCatching { AudioFormat.valueOf(audioFormat) }.getOrDefault(AudioFormat.UNKNOWN),
        bitrateKbps = bitrateKbps,
        sizeBytes = sizeBytes,
        isFavorite = isFavorite
    )

    private fun Track.toRecentlyPlayedEntity(
        playedAtEpochMs: Long,
        likedAtEpochMs: Long = 0L
    ): RecentlyPlayedEntity =
        RecentlyPlayedEntity(
            trackId = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            source = source.name,
            mediaUri = mediaUri,
            artworkUri = artworkUri,
            videoId = videoId,
            mimeType = mimeType,
            audioFormat = audioFormat.name,
            bitrateKbps = bitrateKbps,
            sizeBytes = sizeBytes,
            isFavorite = isFavorite,
            playedAtEpochMs = playedAtEpochMs,
            likedAtEpochMs = likedAtEpochMs
        )

    /**
     * Genera una cola de radio relacionada para **Iniciar radio**:
     * - En modo Online (pista remota): consulta `RDAMVM<videoId>` en YouTube Music y, si hiciera falta,
     *   complementa con búsqueda del artista.
     * - En modo Offline (o pista local): arma una radio 100 % local priorizando pistas del mismo artista.
     */
    suspend fun fetchSongRadioTracks(
        seedTrack: Track,
        isOnline: Boolean,
        localPool: List<Track>
    ): List<Track> = withContext(Dispatchers.IO) {
        if (seedTrack.isLocal || !isOnline) {
            val seedArtistKey = seedTrack.artist.trim().lowercase(Locale.ROOT)
            val others = localPool.filter { it.isLocal && it.id != seedTrack.id }
            val sameArtist = others.filter {
                it.artist.trim().lowercase(Locale.ROOT) == seedArtistKey ||
                    it.artist.contains(seedTrack.artist.trim(), ignoreCase = true)
            }.shuffled()
            val remaining = others.filterNot { candidate -> sameArtist.any { it.id == candidate.id } }
                .shuffled()
            return@withContext (listOf(seedTrack) + sameArtist + remaining)
                .distinctBy { it.id }
                .take(30)
        }

        val videoId = seedTrack.videoId?.takeIf { it.isNotBlank() }
            ?: seedTrack.id.removePrefix("ytm:").takeIf { it.isNotBlank() && it != seedTrack.id && !seedTrack.isLegacyCatalog }
            ?: resolveYouTubeVideoIdForCatalogTrack(seedTrack)

        val radioFromNext = if (!videoId.isNullOrBlank()) {
            youTubeMusicClient.fetchSongRadioTracks(videoId = videoId, limit = 25)
                .getOrDefault(emptyList())
                .filter { it.isRemote }
        } else {
            emptyList()
        }

        val resolvedRemote = if (radioFromNext.size >= 4) {
            radioFromNext
        } else {
            val query = seedTrack.artist.trim().ifBlank { seedTrack.title.trim() }
            val fallbackSearch = searchHybridOnlineTracks(query = query, limit = 20)
                .getOrDefault(emptyList())
                .filter { it.isRemote }
            (radioFromNext + fallbackSearch).distinctBy { it.id }
        }

        (listOf(seedTrack) + resolvedRemote.filterNot { it.id == seedTrack.id })
            .distinctBy { it.id }
            .take(30)
    }

    companion object {
        const val CATALOG_TRACK_ITEM_PREFIX = "catalog_track:"
        private val YOUTUBE_VIDEO_ID_PATTERN = Regex("^[A-Za-z0-9_-]{11}$")
        private const val STRICT_MATCH_SEARCH_LIMIT = 12
        private const val PARALLEL_RESOLUTION_TIMEOUT_MS = 12_000L
        private const val LOCAL_MATCH_CACHE_TTL_MS = 30_000L
        private const val OFFLINE_AUDIO_DIR = "zune_offline_audio"
        private const val HOME_FEED_SNAPSHOT_FILE = "zune_home_feed_snapshot_v1.json"
        private const val EMBEDDED_ART_CACHE_DIR = "zune_embedded_art"
        private const val MAX_OFFLINE_META_CACHE = 256
        private const val MAX_CATALOG_VIDEO_MAP_CACHE = 512
        private const val SPOTIFY_ENRICH_ITEM_DELAY_MS = 2_000L
        private const val BACKGROUND_MATCH_IDLE_RESUME_DELAY_MS = 10_000L
        private const val BACKGROUND_MATCH_RATE_LIMIT_COOLDOWN_MS = 15L * 60L * 1000L
        private const val SPOTIFY_MATCH_PREFS_NAME = "zune_spotify_match_prefs"
        private const val KEY_RATE_LIMIT_UNTIL_MS = "rate_limit_until_epoch_ms"
        private const val KEY_UNMATCHED_TRACK_IDS = "unmatched_track_ids"
        private const val KEY_SPOTIFY_VIDEO_IDS_RESET_V1 = "spotify_video_ids_reset_v1"
        private const val MAX_UNMATCHED_TRACK_IDS = 500
        private const val MAX_ARTIST_AVATAR_CACHE = 128
        private const val ARTIST_AVATAR_DISK_CACHE_FILE = "artist_avatars_cache.json"
        private const val ARTIST_AVATAR_POSITIVE_TTL_MS = 14L * 24L * 60L * 60L * 1000L // 14 días
        private const val ARTIST_AVATAR_NEGATIVE_TTL_MS = 24L * 60L * 60L * 1000L // 24 horas
        private const val DEFAULT_UNKNOWN_ARTIST = "Artista desconocido"
        private const val MAX_METADATA_PROBE_PER_PASS = 80
        private const val DOWNLOAD_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

        private val EXTERNAL_ID_QUERY_REGEX = Regex("^(?:dz|ytm|local|spotify|isrc):\\S+$|^\\d+$", RegexOption.IGNORE_CASE)
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
        private val YEAR_TOKEN_REGEX = Regex("^(?:19|20)\\d{2}$")
        private val TITLE_DASH_SPLIT_REGEX = Regex("\\s+[-–—]\\s+")
        private val ARTIST_SPLIT_REGEX = Regex(
            "\\s*(?:,|&|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bwith\\b|·|•|/|;)\\s*|\\s+x\\s+",
            RegexOption.IGNORE_CASE
        )
        private val OFFICIAL_CHANNEL_SUFFIX_REGEX = Regex(
            "(?:\\s*[-–—]\\s*(?:topic|tema|auto[-\\s]?generated)|\\s+(?:official(?:\\s+artist)?\\s+channel|official|oficial)|\\s*vevo)\\s*$",
            RegexOption.IGNORE_CASE
        )
        private val OFFICIAL_CHANNEL_INDICATOR_REGEX = Regex(
            "(?:[-–—]\\s*(?:topic|tema)|\\b(?:vevo|official|oficial)\\b|vevo$)",
            RegexOption.IGNORE_CASE
        )
        private val STRIP_PAREN_OFFICIAL_REGEX = Regex(
            "\\((?:feat\\.?|ft\\.?|with|official|oficial|video|music\\s+video|audio|lyric(?:s)?|remaster(?:ed)?|hd|hq|4k|explicit|clean|radio\\s+edit|album\\s+version|single\\s+version|mono|stereo)[^)]*\\)",
            RegexOption.IGNORE_CASE
        )
        private val STRIP_BRACKET_OFFICIAL_REGEX = Regex(
            "\\[(?:feat\\.?|ft\\.?|with|official|oficial|video|music\\s+video|audio|lyric(?:s)?|remaster(?:ed)?|hd|hq|4k|explicit|clean|radio\\s+edit|album\\s+version|single\\s+version|mono|stereo)[^]]*]",
            RegexOption.IGNORE_CASE
        )
        private val STRIP_TRAILING_EDITION_REGEX = Regex(
            "\\s*[-–—]\\s*(?:remaster(?:ed)?(?:\\s+\\d{4})?|\\d{4}\\s+remaster(?:ed)?|official\\s+(?:audio|video|music\\s+video|lyric\\s+video)|lyrics?|single\\s+version|album\\s+version|radio\\s+edit|explicit|clean|mono|stereo)\\s*$",
            RegexOption.IGNORE_CASE
        )
        private val UNOFFICIAL_VERSION_REGEXES = listOf(
            Regex("\\b(?:cover|covers|covered\\s+by)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(?:tribute|tributo)\\b", RegexOption.IGNORE_CASE),
            Regex("\\bkaraoke\\b", RegexOption.IGNORE_CASE),
            Regex("\\binstrumentals?\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(?:remix|remixed|rmx|bootleg)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(?:live|en\\s+vivo|ao\\s+vivo|in\\s+concert|en\\s+concierto|mtv\\s+unplugged|tiny\\s+desk)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(?:slowed|sped\\s+up|speed\\s+up|reverb)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(?:nightcore|daycore)\\b", RegexOption.IGNORE_CASE)
        )
        private val UNOFFICIAL_CHANNEL_REGEX = Regex(
            "\\b(?:cover|covers|tribute|tributo|karaoke|instrumental|backing\\s+track|soundalike|made\\s+famous|originally\\s+performed|slowed|nightcore|8d\\s+audio)\\b",
            RegexOption.IGNORE_CASE
        )
        private val UNOFFICIAL_EXTRA_TITLE_REGEXES = listOf(
            Regex("\\b(?:parody|parodia|tutorial|reaction|reaccion|ringtone|mashup|8d\\s+audio|8d|1\\s*hour|one\\s*hour|loop)\\b", RegexOption.IGNORE_CASE)
        )
        private val SAFE_OFFICIAL_TITLE_TOKENS = setOf(
            "official", "oficial", "audio", "video", "music", "lyric", "lyrics",
            "visualizer", "hd", "hq", "4k", "remaster", "remastered", "explicit",
            "clean", "single", "album", "version", "radio", "edit", "original",
            "mono", "stereo"
        )
        private val SAFE_CHANNEL_SUFFIX_TOKENS = setOf(
            "official", "oficial", "music", "vevo", "topic", "tema",
            "channel", "canal", "records", "entertainment"
        )

        private val UNKNOWN_ARTIST_TOKENS = setOf(
            "<unknown>",
            "unknown",
            "unknown artist",
            "artista desconocido",
            "desconocido",
            "none"
        )

        private val ID3V1_GENRE_MAP: Map<Int, String> = mapOf(
            0 to "Blues",
            1 to "Classic Rock",
            2 to "Country",
            3 to "Dance",
            4 to "Disco",
            5 to "Funk",
            6 to "Grunge",
            7 to "Hip-Hop",
            8 to "Jazz",
            9 to "Metal",
            13 to "Pop",
            14 to "R&B",
            15 to "Rap",
            16 to "Reggae",
            17 to "Rock",
            18 to "Techno",
            20 to "Alternativo",
            24 to "Soundtrack",
            26 to "Ambient",
            32 to "Clásica",
            40 to "Alt-Rock",
            42 to "Soul",
            52 to "Electrónica",
            86 to "Latino",
            131 to "Indie"
        )

        private val POPULAR_ONLINE_SEEDS: List<Pair<String, String>> = listOf(
            "Éxitos Globales" to "Top Hits 2025 popular songs",
            "Tame Impala" to "Tame Impala",
            "Daft Punk" to "Daft Punk",
            "Frank Ocean" to "Frank Ocean",
            "Radiohead" to "Radiohead"
        )

        private val POPULAR_FALLBACK_QUERIES: List<Pair<String, String>> = listOf(
            "Tendencias YouTube Music" to "popular music hits playlist",
            "Esenciales Indie & Pop" to "indie pop electronic essentials"
        )

        /**
         * Catálogo oficial de los 12 estados de ánimo y momentos con su paleta pastel exacta.
         */
        val DEFAULT_MOOD_MOMENTS: List<MoodMoment> = listOf(
            MoodMoment(
                id = "mood_calma",
                title = "Calma",
                ytMusicQuery = "calm chill ambient acoustic relax playlist",
                pastelLightHex = 0xFFEFF1F8,
                pastelDarkHex = 0xFF202432,
                primaryStyleIndex = 3,
                secondaryStyleIndex = 2
            ),
            MoodMoment(
                id = "mood_concentracion",
                title = "Concentración",
                ytMusicQuery = "deep focus instrumental study lo-fi music",
                pastelLightHex = 0xFFEEF0F6,
                pastelDarkHex = 0xFF212430,
                primaryStyleIndex = 1,
                secondaryStyleIndex = 5
            ),
            MoodMoment(
                id = "mood_dormir",
                title = "Dormir",
                ytMusicQuery = "sleep ambient piano peaceful night music",
                pastelLightHex = 0xFFF3EEF8,
                pastelDarkHex = 0xFF272133,
                primaryStyleIndex = 5,
                secondaryStyleIndex = 3
            ),
            MoodMoment(
                id = "mood_ejercicio",
                title = "Ejercicio",
                ytMusicQuery = "workout gym motivation high energy electronic hits",
                pastelLightHex = 0xFFF8F0EB,
                pastelDarkHex = 0xFF31241E,
                primaryStyleIndex = 0,
                secondaryStyleIndex = 1
            ),
            MoodMoment(
                id = "mood_energia",
                title = "Energía",
                ytMusicQuery = "upbeat energetic pop electronic boost playlist",
                pastelLightHex = 0xFFF6F3E4,
                pastelDarkHex = 0xFF2F2B1D,
                primaryStyleIndex = 4,
                secondaryStyleIndex = 0
            ),
            MoodMoment(
                id = "mood_fiesta",
                title = "Fiesta",
                ytMusicQuery = "party dance club hits electronic pop mix",
                pastelLightHex = 0xFFF8EEF4,
                pastelDarkHex = 0xFF32202C,
                primaryStyleIndex = 5,
                secondaryStyleIndex = 1
            ),
            MoodMoment(
                id = "mood_gaming",
                title = "Gaming",
                ytMusicQuery = "gaming synthwave cyberpunk electronic soundtrack",
                pastelLightHex = 0xFFEDF0F7,
                pastelDarkHex = 0xFF1F2433,
                primaryStyleIndex = 1,
                secondaryStyleIndex = 0
            ),
            MoodMoment(
                id = "mood_hanukkah",
                title = "Hanukkah",
                ytMusicQuery = "hanukkah traditional festive instrumental songs",
                pastelLightHex = 0xFFEDF3FA,
                pastelDarkHex = 0xFF1D2835,
                primaryStyleIndex = 5,
                secondaryStyleIndex = 4
            ),
            MoodMoment(
                id = "mood_navidad",
                title = "Navidad",
                ytMusicQuery = "christmas holiday acoustic jazz classics",
                pastelLightHex = 0xFFEDF5EE,
                pastelDarkHex = 0xFF1E2D22,
                primaryStyleIndex = 2,
                secondaryStyleIndex = 4
            ),
            MoodMoment(
                id = "mood_romance",
                title = "Romance",
                ytMusicQuery = "romantic soul r&b indie love ballads",
                pastelLightHex = 0xFFF8ECEE,
                pastelDarkHex = 0xFF332024,
                primaryStyleIndex = 5,
                secondaryStyleIndex = 1
            ),
            MoodMoment(
                id = "mood_sentirse_bien",
                title = "Sentirse bien",
                ytMusicQuery = "feel good indie pop happy sunshine music",
                pastelLightHex = 0xFFEDF6F0,
                pastelDarkHex = 0xFF1D2E25,
                primaryStyleIndex = 1,
                secondaryStyleIndex = 3
            ),
            MoodMoment(
                id = "mood_transporte",
                title = "Transporte",
                ytMusicQuery = "road trip commute driving synthpop indie playlist",
                pastelLightHex = 0xFFF7F2E8,
                pastelDarkHex = 0xFF302A1F,
                primaryStyleIndex = 1,
                secondaryStyleIndex = 2
            )
        )
    }
}
