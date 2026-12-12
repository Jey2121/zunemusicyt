package com.example.data.repository

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.compose.runtime.Immutable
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
import com.example.data.local.database.ZuneDatabase
import com.example.data.local.mediastore.LocalMediaScanner
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.FavoriteArtistPreference
import com.example.data.remote.ytmusic.RemoteArtistAlbum
import com.example.data.remote.ytmusic.RemoteSearchArtist
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.domain.model.AudioFormat
import com.example.domain.model.ResolvedAudioStream
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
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
    private val playlistDao: PlaylistDao,
    private val downloadedTrackDao: DownloadedTrackDao,
    private val historyDao: HistoryDao,
    private val followedArtistDao: FollowedArtistDao,
    private val baseOkHttpClient: OkHttpClient
) {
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

    private val offlineMetaCache = ConcurrentHashMap<String, CachedOfflineTrackMeta>()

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
                playlistDao.deleteTracksForPlaylist(existing.playlist.id)
                val entries = tracks.distinctBy { it.id }.mapIndexed { index, track ->
                    track.toPlaylistEntity(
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
        runCatching {
            val restored = youTubeMusicClient.restorePersistedSession()
            if (!restored) {
                return@runCatching SyncedYouTubeLibraryResult()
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
        runCatching {
            val restored = youTubeMusicClient.restorePersistedSession()
            if (!restored) return@runCatching OnlineAccountLibraryBundle()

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
        runCatching { localMediaScanner.scanTracks() }.getOrDefault(emptyList())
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
        val existingFav = historyDao.getById(track.id)?.isFavorite == true
        val trackToSave = if (existingFav && !track.isFavorite) {
            track.copy(isFavorite = true)
        } else {
            track
        }
        historyDao.upsertRecentlyPlayed(
            trackToSave.toRecentlyPlayedEntity(playedAtEpochMs = System.currentTimeMillis())
        )
        historyDao.trimHistory(keepCount = 60)
    }

    /**
     * Sincroniza el estado de favorito de una pista dentro de Room. Si la pista aún no existe
     * en el historial y se marca como favorita, se inserta con `playedAtEpochMs = 0L` para
     * persistir en "Tus me gusta" sin contaminar el historial de reproducción.
     */
    suspend fun setTrackFavorite(track: Track, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        if (track.id.isBlank()) return@withContext
        val updatedRows = historyDao.updateFavorite(track.id, isFavorite)
        if (updatedRows == 0 && isFavorite) {
            historyDao.upsertRecentlyPlayed(
                track.copy(isFavorite = true).toRecentlyPlayedEntity(playedAtEpochMs = 0L)
            )
        }
    }

    /**
     * Sincroniza el estado de favorito de una pista dentro del historial almacenado en Room.
     */
    suspend fun updateHistoryFavorite(trackId: String, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        historyDao.updateFavorite(trackId, isFavorite)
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

        val initialGroups: List<Pair<String, List<Track>>> = coroutineScope {
            seedPairs.map { (label, query) ->
                async {
                    val tracks = youTubeMusicClient.searchTracks(query = query, limit = 10)
                        .getOrDefault(emptyList())
                    label to tracks
                }
            }.awaitAll()
        }

        var interleaved = interleaveTrackGroups(initialGroups)
        val combinedGroups = initialGroups.toMutableList()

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

        val enriched = allOfflineTracks.map { track ->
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

            val finalArtist = normalizeOfflineArtistName(meta.resolvedArtist)
                ?: normalizeOfflineArtistName(track.artist)
                ?: DEFAULT_UNKNOWN_ARTIST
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
     * Agrupa los artistas de forma síncrona directamente desde la lista de pistas locales/offline.
     */
    fun groupLocalArtists(
        allLocalTracks: List<Track>,
        recentHistory: List<Track> = emptyList()
    ): List<LocalArtistGroup> {
        if (allLocalTracks.isEmpty()) return emptyList()
        val recentRankByArtistKey = mutableMapOf<String, Int>()
        recentHistory.forEachIndexed { index, track ->
            normalizeOfflineArtistName(track.artist)?.let { name ->
                recentRankByArtistKey.putIfAbsent(name.lowercase(Locale.ROOT), index)
            }
        }

        return allLocalTracks
            .groupBy { track ->
                (normalizeOfflineArtistName(track.artist) ?: DEFAULT_UNKNOWN_ARTIST).lowercase(Locale.ROOT)
            }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<Track>>> { it.value.size }
                    .thenBy { recentRankByArtistKey[it.key] ?: Int.MAX_VALUE }
                    .thenBy { it.key }
            )
            .map { (artistKey, artistTracks) ->
                val displayName = normalizeOfflineArtistName(artistTracks.first().artist) ?: DEFAULT_UNKNOWN_ARTIST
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
        } catch (_: Throwable) {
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
            }
            Uri.fromFile(outFile).toString()
        }.getOrNull()
    }

    private fun normalizeOfflineArtistName(raw: String?): String? {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase(Locale.ROOT)
        if (lower in UNKNOWN_ARTIST_TOKENS) return null
        return cleaned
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
        runCatching {
            val resolved = youTubeMusicClient.resolveTrackForPlayback(
                track = track,
                preferOpus = preferOpus,
                qualityPreset = qualityPreset
            ).getOrThrow()
            val (enrichedTrack, stream) = resolved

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
     * Obtiene las categorías reales de "Estados de ánimo y géneros" directamente desde YouTube Music
     * (`FEmusic_moods_and_genres`), mapeándolas al modelo visual [MoodMoment] con su `browseId` y `params`.
     */
    suspend fun fetchYouTubeMoodCategories(): Result<List<MoodMoment>> {
        return youTubeMusicClient.fetchMoodsAndGenresCategories().map { remoteCategories ->
            remoteCategories.mapIndexed { index, category ->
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
        }
    }

    /**
     * Consulta las playlists oficiales, mezclas curadas y selecciones de YouTube Music para un
     * estado de ánimo específico usando su `browseId` y `params`.
     */
    suspend fun fetchMoodCategoryPlaylists(mood: MoodMoment): Result<MoodCategoryContent> {
        var targetBrowseId = mood.browseId
        var targetParams = mood.params

        if (targetBrowseId.isBlank()) {
            val refreshed = fetchYouTubeMoodCategories().getOrNull().orEmpty()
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

        if (targetBrowseId.isBlank()) {
            return Result.failure(
                IllegalStateException("No se pudo resolver el identificador de YouTube Music para ${mood.title}")
            )
        }

        return youTubeMusicClient.fetchMoodCategoryPlaylists(
            browseId = targetBrowseId,
            params = targetParams,
            fallbackTitle = mood.title
        ).map { detail ->
            MoodCategoryContent(
                title = detail.title.ifBlank { mood.title },
                sections = detail.sections.map { section ->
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
            )
        }
    }

    /**
     * Recupera cabecera y listado completo de pistas de una playlist curada de YouTube Music.
     */
    suspend fun fetchCuratedPlaylistDetail(
        playlist: MoodPlaylistItem,
        maxTracks: Int = 60
    ): Result<com.example.data.remote.ytmusic.RemotePlaylistDetail> {
        return youTubeMusicClient.fetchCuratedPlaylistDetail(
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
        return youTubeMusicClient.searchTracks(query = mood.ytMusicQuery, limit = limit)
    }

    /**
     * Búsqueda directa de canciones oficiales en YouTube Music delegada al cliente extractor.
     */
    suspend fun searchYouTubeTracks(query: String, limit: Int = 15): Result<List<Track>> {
        return youTubeMusicClient.searchTracks(query = query, limit = limit)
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
     * Recupera el detalle de un artista (cabecera, top canciones y playlists relacionadas).
     */
    suspend fun fetchArtistDetail(
        browseId: String,
        artistName: String,
        fallbackSubtitle: String = "",
        fallbackAvatarUrl: String? = null,
        maxTracks: Int = 25
    ): Result<com.example.data.remote.ytmusic.RemoteArtistDetail> {
        return youTubeMusicClient.fetchArtistDetail(
            browseId = browseId,
            fallbackName = artistName,
            fallbackSubtitle = fallbackSubtitle,
            fallbackAvatarUrl = fallbackAvatarUrl,
            maxTracks = maxTracks
        )
    }

    /**
     * Obtiene los Top Tracks y canciones populares correspondientes a la región (`gl`) del usuario
     * en YouTube Music para poblar la sección "Más escuchadas".
     */
    suspend fun fetchRegionalTopTracks(limit: Int = 24): Result<List<Track>> {
        return youTubeMusicClient.fetchRegionalTopTracks(limit = limit)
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
     * Resuelve el stream directo sin anuncios ni segmentos publicitarios para Media3.
     */
    suspend fun resolveStreamForPlayback(
        track: Track,
        preferOpus: Boolean = true,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH
    ): Result<Pair<Track, ResolvedAudioStream>> {
        // Si ya existe descarga local offline para esta pista, usar directamente el archivo local
        val downloaded = withContext(Dispatchers.IO) { downloadedTrackDao.getById(track.id) }
        if (downloaded != null) {
            val file = File(downloaded.localFilePath)
            if (file.exists() && file.length() > 0L) {
                val localTrack = downloaded.toLocalPlayableTrack(file)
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
        return youTubeMusicClient.resolveTrackForPlayback(
            track = track,
            preferOpus = preferOpus,
            qualityPreset = qualityPreset
        )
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

    private fun Track.toRecentlyPlayedEntity(playedAtEpochMs: Long): RecentlyPlayedEntity =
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
            playedAtEpochMs = playedAtEpochMs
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
            ?: seedTrack.id.removePrefix("ytm:").takeIf { it.isNotBlank() && it != seedTrack.id }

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
            val fallbackSearch = youTubeMusicClient.searchTracks(query = query, limit = 20)
                .getOrDefault(emptyList())
                .filter { it.isRemote }
            (radioFromNext + fallbackSearch).distinctBy { it.id }
        }

        (listOf(seedTrack) + resolvedRemote.filterNot { it.id == seedTrack.id })
            .distinctBy { it.id }
            .take(30)
    }

    companion object {
        private const val OFFLINE_AUDIO_DIR = "zune_offline_audio"
        private const val HOME_FEED_SNAPSHOT_FILE = "zune_home_feed_snapshot_v1.json"
        private const val EMBEDDED_ART_CACHE_DIR = "zune_embedded_art"
        private const val DEFAULT_UNKNOWN_ARTIST = "Artista desconocido"
        private const val MAX_METADATA_PROBE_PER_PASS = 80
        private const val DOWNLOAD_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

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
