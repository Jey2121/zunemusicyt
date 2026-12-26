package com.example.data.remote.deezer

import android.content.Context
import android.util.Log
import com.example.data.cache.BoundedLruCache
import com.example.data.remote.ytmusic.RemoteArtistDetail
import com.example.data.remote.ytmusic.RemotePlaylistDetail
import com.example.data.remote.ytmusic.RemoteSearchArtist
import com.example.data.repository.MoodPlaylistItem
import com.example.di.runCatchingCancellable
import com.example.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Cliente singleton de la API pública de metadatos de Deezer (`https://api.deezer.com/`):
 * - No requiere API keys ni OAuth.
 * - Reutiliza el [OkHttpClient] base de `NetworkModule` añadiendo caché HTTP en disco (12 MB),
 *   caché en memoria con TTL, deduplicación de consultas simultáneas en vuelo y limitador de tasa
 *   (respetando el límite público de Deezer sin provocar errores de cuota).
 * - Maneja de forma defensiva respuestas con objeto `error` o campos nulos.
 */
@Singleton
class DeezerApiClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val baseOkHttpClient: OkHttpClient
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private class DeezerHttpException(
        val statusCode: Int,
        override val message: String
    ) : IOException(message)

    /**
     * Interceptor dedicado exclusivamente a las peticiones públicas de Deezer:
     * - Estandariza `User-Agent`, `Accept` y `Accept-Language`.
     * - Elimina cabeceras de sesión o cookies heredadas que provocan rechazos `HTTP 403`.
     */
    private val deezerPublicHeadersInterceptor = Interceptor { chain ->
        val original = chain.request()
        if (isDeezerApiHost(original.url.host)) {
            val updated = original.newBuilder()
                .removeHeader("Cookie")
                .removeHeader("Authorization")
                .removeHeader("X-Goog-AuthUser")
                .removeHeader("X-Requested-With")
                .header("User-Agent", DEEZER_USER_AGENT)
                .header("Accept", DEEZER_ACCEPT_HEADER)
                .header("Accept-Language", DEEZER_ACCEPT_LANGUAGE_HEADER)
                .build()
            chain.proceed(updated)
        } else {
            chain.proceed(original)
        }
    }

    private val httpClient: OkHttpClient by lazy {
        val cacheDir = File(context.cacheDir, DEEZER_HTTP_CACHE_DIR).apply {
            if (!exists()) mkdirs()
        }
        val diskCache = Cache(cacheDir, DEEZER_HTTP_CACHE_SIZE_BYTES)
        baseOkHttpClient.newBuilder()
            .cache(diskCache)
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(deezerPublicHeadersInterceptor)
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                if (response.isSuccessful) {
                    val cacheControl = CacheControl.Builder()
                        .maxAge(10, TimeUnit.MINUTES)
                        .build()
                    response.newBuilder()
                        .removeHeader("Pragma")
                        .header("Cache-Control", cacheControl.toString())
                        .build()
                } else {
                    response
                }
            }
            .build()
    }

    /**
     * Cliente de respaldo HTTP/1.1 limpio que comparte pool, caché y cabeceras con [httpClient];
     * se utiliza únicamente en el reintento único cuando el endpoint público responde `HTTP 403`.
     */
    private val http1FallbackClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    private data class CachedPayload(
        val body: String,
        val expiresAtEpochMs: Long
    )

    private class InFlightEntry(
        val deferred: Deferred<Result<String>>,
        val subscribers: AtomicInteger = AtomicInteger(1)
    )

    private val requestScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val memoryCache = BoundedLruCache<String, CachedPayload>(MAX_MEMORY_CACHE_ENTRIES)
    private val staleMemoryCache = BoundedLruCache<String, String>(MAX_STALE_CACHE_ENTRIES)
    private val inFlightRequests = ConcurrentHashMap<String, InFlightEntry>()
    private val rateLimitMutex = Mutex()
    private var lastRequestTimestampMs: Long = 0L

    /**
     * `GET https://api.deezer.com/search?q={query}&limit={limit}`
     * Búsqueda de pistas con título, artista, álbum, duración y carátula `cover_xl` (1000x1000 px).
     */
    suspend fun searchTracks(
        query: String,
        limit: Int = 20
    ): Result<List<Track>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())

        val url = buildUrl(
            segments = listOf("search"),
            params = mapOf(
                "q" to cleanQuery,
                "limit" to limit.coerceIn(1, 50).toString()
            )
        )
        return executeJson(
            url = url,
            ttlMs = SEARCH_CACHE_TTL_MS,
            deserializer = DeezerSearchTrackResponse.serializer(),
            errorExtractor = { it.error }
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toDomainTrack() }
                .distinctBy { it.id }
                .take(limit)
        }
    }

    /**
     * `GET https://api.deezer.com/search/album?q={query}&limit={limit}`
     * Búsqueda de álbumes con carátula `cover_xl`.
     */
    suspend fun searchAlbums(
        query: String,
        limit: Int = 15
    ): Result<List<MoodPlaylistItem>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())

        val url = buildUrl(
            segments = listOf("search", "album"),
            params = mapOf(
                "q" to cleanQuery,
                "limit" to limit.coerceIn(1, 40).toString()
            )
        )
        return executeJson(
            url = url,
            ttlMs = SEARCH_CACHE_TTL_MS,
            deserializer = DeezerSearchAlbumResponse.serializer(),
            errorExtractor = { it.error }
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toMoodPlaylistItem(sectionTitle = "Álbumes · Deezer") }
                .distinctBy { it.browseId }
                .take(limit)
        }
    }

    /**
     * `GET https://api.deezer.com/search/artist?q={query}&limit={limit}`
     * Búsqueda de artistas con retrato `picture_xl`.
     */
    suspend fun searchArtists(
        query: String,
        limit: Int = 18
    ): Result<List<RemoteSearchArtist>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())

        val url = buildUrl(
            segments = listOf("search", "artist"),
            params = mapOf(
                "q" to cleanQuery,
                "limit" to limit.coerceIn(1, 40).toString()
            )
        )
        return executeJson(
            url = url,
            ttlMs = SEARCH_CACHE_TTL_MS,
            deserializer = DeezerSearchArtistResponse.serializer(),
            errorExtractor = { it.error }
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toRemoteSearchArtist() }
                .distinctBy { it.browseId }
                .take(limit)
        }
    }

    /**
     * `GET https://api.deezer.com/search/playlist?q={query}&limit={limit}`
     * Búsqueda de playlists públicas y curadas de Deezer.
     */
    suspend fun searchPlaylists(
        query: String,
        limit: Int = 18
    ): Result<List<MoodPlaylistItem>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())

        val url = buildUrl(
            segments = listOf("search", "playlist"),
            params = mapOf(
                "q" to cleanQuery,
                "limit" to limit.coerceIn(1, 40).toString()
            )
        )
        return executeJson(
            url = url,
            ttlMs = SEARCH_CACHE_TTL_MS,
            deserializer = DeezerSearchPlaylistResponse.serializer(),
            errorExtractor = { it.error }
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toMoodPlaylistItem(sectionTitle = "Deezer") }
                .distinctBy { it.browseId }
                .take(limit)
        }
    }

    /**
     * `GET https://api.deezer.com/chart?limit={limit}`
     * Rankings y tendencias globales para nutrir **Music** y **Momentos**.
     */
    suspend fun fetchChart(
        limit: Int = 24,
        bypassCache: Boolean = false
    ): Result<DeezerChartBundle> {
        val url = buildUrl(
            segments = listOf("chart"),
            params = mapOf("limit" to limit.coerceIn(1, 50).toString())
        )
        return executeJson(
            url = url,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerChartResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            DeezerChartBundle(
                tracks = response.tracks?.data.orEmpty()
                    .mapNotNull { it.toDomainTrack() }
                    .distinctBy { it.id },
                albums = response.albums?.data.orEmpty()
                    .mapNotNull { it.toMoodPlaylistItem(sectionTitle = "Álbumes en tendencia · Deezer") }
                    .distinctBy { it.browseId },
                artists = response.artists?.data.orEmpty()
                    .mapNotNull { it.toRemoteSearchArtist() }
                    .distinctBy { it.browseId },
                playlists = response.playlists?.data.orEmpty()
                    .mapNotNull { it.toMoodPlaylistItem(sectionTitle = "Tendencias globales · Deezer") }
                    .distinctBy { it.browseId }
            )
        }
    }

    /**
     * Obtiene las pistas de «Éxitos Globales» consultando:
     * 1) `GET https://api.deezer.com/chart/0/tracks?limit=25`
     * 2) Respaldo automático en `GET https://api.deezer.com/playlist/3155776842/tracks?limit=25`
     *    (Top Global editorial) si el endpoint principal devuelve HTTP 403, falla o responde vacío.
     * 3) Segundo respaldo automático en búsqueda pública `GET https://api.deezer.com/search?q=top%20hits`
     *    antes de devolver error.
     */
    suspend fun fetchGlobalHitsTracks(
        limit: Int = GLOBAL_HITS_DEFAULT_LIMIT,
        bypassCache: Boolean = false
    ): Result<List<Track>> {
        val safeLimit = limit.coerceIn(1, 50)
        val primaryUrl = buildUrl(
            segments = listOf("chart", "0", "tracks"),
            params = mapOf("limit" to safeLimit.toString())
        )
        val primaryResult = executeJson(
            url = primaryUrl,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerSearchTrackResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toDomainTrack() }
                .distinctBy { it.id }
                .take(safeLimit)
        }

        val primaryTracks = primaryResult.getOrNull().orEmpty()
        if (primaryTracks.isNotEmpty()) {
            return Result.success(primaryTracks)
        }

        val playlistFallbackUrl = buildUrl(
            segments = listOf("playlist", DEEZER_GLOBAL_HITS_FALLBACK_PLAYLIST_ID.toString(), "tracks"),
            params = mapOf("limit" to safeLimit.toString())
        )
        val playlistFallbackResult = executeJson(
            url = playlistFallbackUrl,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerSearchTrackResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toDomainTrack() }
                .distinctBy { it.id }
                .take(safeLimit)
        }

        val playlistFallbackTracks = playlistFallbackResult.getOrNull().orEmpty()
        if (playlistFallbackTracks.isNotEmpty()) {
            return Result.success(playlistFallbackTracks)
        }

        val searchFallbackUrl = buildUrl(
            segments = listOf("search"),
            params = mapOf(
                "q" to DEEZER_GLOBAL_HITS_SEARCH_QUERY,
                "limit" to safeLimit.toString()
            )
        )
        val searchFallbackResult = executeJson(
            url = searchFallbackUrl,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerSearchTrackResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toDomainTrack() }
                .distinctBy { it.id }
                .take(safeLimit)
        }

        val searchFallbackTracks = searchFallbackResult.getOrNull().orEmpty()
        if (searchFallbackTracks.isNotEmpty()) {
            return Result.success(searchFallbackTracks)
        }

        val rootError = searchFallbackResult.exceptionOrNull()
            ?: playlistFallbackResult.exceptionOrNull()
            ?: primaryResult.exceptionOrNull()
        return if (rootError != null) {
            Result.failure(rootError)
        } else {
            Result.success(emptyList())
        }
    }

    /**
     * `GET https://api.deezer.com/chart/0/playlists?limit={limit}`
     * Playlists oficiales de Éxitos Globales de Deezer Charts con respaldo automático a `/chart`
     * y a las pistas públicas de Éxitos Globales (`/chart/0/tracks` -> `/playlist/3155776842/tracks`).
     */
    suspend fun fetchChartPlaylists(
        limit: Int = 24,
        bypassCache: Boolean = false
    ): Result<List<MoodPlaylistItem>> {
        val safeLimit = limit.coerceIn(1, 50)
        val url = buildUrl(
            segments = listOf("chart", "0", "playlists"),
            params = mapOf("limit" to safeLimit.toString())
        )
        val directResult = executeJson(
            url = url,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerSearchPlaylistResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toMoodPlaylistItem(sectionTitle = "Éxitos Globales · Deezer") }
                .distinctBy { it.browseId }
                .take(safeLimit)
        }

        val directPlaylists = directResult.getOrNull().orEmpty()
        if (directPlaylists.isNotEmpty()) {
            return Result.success(directPlaylists)
        }

        val chartFallback = fetchChart(limit = safeLimit, bypassCache = bypassCache).map { bundle ->
            bundle.playlists.distinctBy { it.browseId }.take(safeLimit)
        }
        val chartPlaylists = chartFallback.getOrNull().orEmpty()
        if (chartPlaylists.isNotEmpty()) {
            return Result.success(chartPlaylists)
        }

        return fetchGlobalHitsTracks(
            limit = GLOBAL_HITS_DEFAULT_LIMIT,
            bypassCache = bypassCache
        ).map { tracks ->
            tracks.map { track ->
                MoodPlaylistItem(
                    browseId = DeezerCatalogIds.trackItemBrowseId(track.id),
                    title = track.title,
                    subtitle = track.artist,
                    artworkUri = track.artworkUri,
                    sectionTitle = "Éxitos Globales · Deezer"
                )
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { fallbackError ->
                if (directResult.isSuccess && chartFallback.isSuccess) {
                    Result.success(emptyList())
                } else {
                    Result.failure(fallbackError)
                }
            }
        )
    }

    /**
     * `GET https://api.deezer.com/chart/0/playlists?limit={limit}`
     * Devuelve los DTOs completos de playlists en tendencia (incluyendo `nb_tracks`)
     * con respaldo a `/chart`.
     */
    suspend fun fetchChartPlaylistItems(
        limit: Int = 15,
        bypassCache: Boolean = false
    ): Result<List<DeezerPlaylistDto>> {
        val safeLimit = limit.coerceIn(1, 50)
        val url = buildUrl(
            segments = listOf("chart", "0", "playlists"),
            params = mapOf("limit" to safeLimit.toString())
        )
        val directResult = executeJson(
            url = url,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerSearchPlaylistResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.data.orEmpty()
                .filter { (it.id ?: 0L) > 0L && !it.title.isNullOrBlank() }
                .distinctBy { it.id }
                .take(safeLimit)
        }
        val directList = directResult.getOrNull().orEmpty()
        if (directList.isNotEmpty()) {
            return Result.success(directList)
        }

        val fallbackUrl = buildUrl(
            segments = listOf("chart"),
            params = mapOf("limit" to safeLimit.toString())
        )
        val fallbackResult = executeJson(
            url = fallbackUrl,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerChartResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.playlists?.data.orEmpty()
                .filter { (it.id ?: 0L) > 0L && !it.title.isNullOrBlank() }
                .distinctBy { it.id }
                .take(safeLimit)
        }
        val fallbackList = fallbackResult.getOrNull().orEmpty()
        if (fallbackList.isNotEmpty()) {
            return Result.success(fallbackList)
        }

        val rootError = fallbackResult.exceptionOrNull() ?: directResult.exceptionOrNull()
        return if (rootError != null) Result.failure(rootError) else Result.success(emptyList())
    }

    /**
     * `GET https://api.deezer.com/chart/0/albums?limit={limit}`
     * Álbumes destacados globales de Deezer con respaldo a `/chart`.
     */
    suspend fun fetchChartAlbums(
        limit: Int = 15,
        bypassCache: Boolean = false
    ): Result<List<DeezerAlbumDto>> {
        val safeLimit = limit.coerceIn(1, 50)
        val url = buildUrl(
            segments = listOf("chart", "0", "albums"),
            params = mapOf("limit" to safeLimit.toString())
        )
        val directResult = executeJson(
            url = url,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerSearchAlbumResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.data.orEmpty()
                .filter { (it.id ?: 0L) > 0L && !it.title.isNullOrBlank() }
                .distinctBy { it.id }
                .take(safeLimit)
        }
        val directList = directResult.getOrNull().orEmpty()
        if (directList.isNotEmpty()) {
            return Result.success(directList)
        }

        val fallbackUrl = buildUrl(
            segments = listOf("chart"),
            params = mapOf("limit" to safeLimit.toString())
        )
        val fallbackResult = executeJson(
            url = fallbackUrl,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerChartResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.albums?.data.orEmpty()
                .filter { (it.id ?: 0L) > 0L && !it.title.isNullOrBlank() }
                .distinctBy { it.id }
                .take(safeLimit)
        }
        val fallbackList = fallbackResult.getOrNull().orEmpty()
        if (fallbackList.isNotEmpty()) {
            return Result.success(fallbackList)
        }

        val rootError = fallbackResult.exceptionOrNull() ?: directResult.exceptionOrNull()
        return if (rootError != null) Result.failure(rootError) else Result.success(emptyList())
    }

    /**
     * `GET https://api.deezer.com/editorial/0/releases?limit={limit}`
     * Lanzamientos y novedades editoriales de Deezer con respaldo a `/chart/0/albums`.
     */
    suspend fun fetchEditorialReleases(
        limit: Int = 15,
        bypassCache: Boolean = false
    ): Result<List<DeezerAlbumDto>> {
        val safeLimit = limit.coerceIn(1, 50)
        val url = buildUrl(
            segments = listOf("editorial", "0", "releases"),
            params = mapOf("limit" to safeLimit.toString())
        )
        val releasesResult = executeJson(
            url = url,
            ttlMs = CHART_CACHE_TTL_MS,
            deserializer = DeezerSearchAlbumResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.data.orEmpty()
                .filter { (it.id ?: 0L) > 0L && !it.title.isNullOrBlank() }
                .distinctBy { it.id }
                .take(safeLimit)
        }
        val releases = releasesResult.getOrNull().orEmpty()
        if (releases.isNotEmpty()) {
            return Result.success(releases)
        }
        return fetchChartAlbums(limit = safeLimit, bypassCache = bypassCache)
    }

    /**
     * `GET https://api.deezer.com/genre`
     * Catálogo público de géneros musicales de Deezer con carátulas de alta resolución.
     */
    suspend fun fetchGenres(
        limit: Int = 24,
        bypassCache: Boolean = false
    ): Result<List<DeezerGenreDto>> {
        val url = buildUrl(segments = listOf("genre"))
        return executeJson(
            url = url,
            ttlMs = GENRE_CACHE_TTL_MS,
            deserializer = DeezerGenreResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.data.orEmpty()
                .filter { (it.id ?: 0L) > 0L && !it.name.isNullOrBlank() }
                .distinctBy { it.id }
                .take(limit.coerceIn(1, 50))
        }
    }

    /**
     * `GET https://api.deezer.com/playlist/{id}/tracks?limit={limit}`
     * Obtiene las pistas de una playlist pública de Deezer con respaldo a `/playlist/{id}`.
     */
    suspend fun fetchPlaylistTracks(
        playlistId: Long,
        limit: Int = 50,
        bypassCache: Boolean = false
    ): Result<List<Track>> {
        if (playlistId <= 0L) {
            return Result.failure(IllegalArgumentException("ID de playlist Deezer inválido"))
        }
        val safeLimit = limit.coerceIn(1, 100)
        val url = buildUrl(
            segments = listOf("playlist", playlistId.toString(), "tracks"),
            params = mapOf("limit" to safeLimit.toString())
        )
        val directResult = executeJson(
            url = url,
            ttlMs = DETAIL_CACHE_TTL_MS,
            deserializer = DeezerSearchTrackResponse.serializer(),
            errorExtractor = { it.error },
            bypassCache = bypassCache
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toDomainTrack() }
                .distinctBy { it.id }
                .take(safeLimit)
        }
        val directTracks = directResult.getOrNull().orEmpty()
        if (directTracks.isNotEmpty()) {
            return Result.success(directTracks)
        }

        val detailResult = fetchPlaylistDetail(
            playlistId = playlistId,
            maxTracks = safeLimit
        ).map { it.tracks }
        val detailTracks = detailResult.getOrNull().orEmpty()
        if (detailTracks.isNotEmpty()) {
            return Result.success(detailTracks)
        }

        val rootError = detailResult.exceptionOrNull() ?: directResult.exceptionOrNull()
        return if (rootError != null) Result.failure(rootError) else Result.success(emptyList())
    }

    /**
     * `GET https://api.deezer.com/track/{id}`
     * Consulta los metadatos reales de una pista individual de Deezer cuando el cliente solo
     * envía su identificador numérico sin título ni artista.
     */
    suspend fun fetchTrackById(trackId: Long): Result<Track> {
        if (trackId <= 0L) {
            return Result.failure(IllegalArgumentException("ID de pista Deezer inválido"))
        }
        val url = buildUrl(segments = listOf("track", trackId.toString()))
        return executeJson(
            url = url,
            ttlMs = DETAIL_CACHE_TTL_MS,
            deserializer = DeezerTrackDto.serializer(),
            errorExtractor = { it.error }
        ).mapCatching { dto ->
            dto.toDomainTrack()
                ?: throw IllegalStateException("Metadatos vacíos para pista Deezer $trackId")
        }
    }

    /**
     * `GET https://api.deezer.com/playlist/{id}?limit={maxTracks}`
     * Detalle completo y pistas de una playlist pública de Deezer.
     */
    suspend fun fetchPlaylistDetail(
        playlistId: Long,
        fallbackTitle: String = "",
        fallbackSubtitle: String = "",
        fallbackArtworkUri: String? = null,
        maxTracks: Int = 60
    ): Result<RemotePlaylistDetail> {
        if (playlistId <= 0L) {
            return Result.failure(IllegalArgumentException("ID de playlist Deezer inválido"))
        }
        val url = buildUrl(
            segments = listOf("playlist", playlistId.toString()),
            params = mapOf("limit" to maxTracks.coerceIn(1, 100).toString())
        )
        return executeJson(
            url = url,
            ttlMs = DETAIL_CACHE_TTL_MS,
            deserializer = DeezerPlaylistDto.serializer(),
            errorExtractor = { it.error }
        ).map { dto ->
            dto.toRemotePlaylistDetail(
                fallbackTitle = fallbackTitle,
                fallbackSubtitle = fallbackSubtitle,
                fallbackArtworkUri = fallbackArtworkUri,
                maxTracks = maxTracks
            )
        }
    }

    /**
     * `GET https://api.deezer.com/album/{id}`
     * Detalle completo y pistas de un álbum en Deezer.
     */
    suspend fun fetchAlbumDetail(
        albumId: Long,
        fallbackTitle: String = "",
        fallbackSubtitle: String = "",
        fallbackArtworkUri: String? = null,
        maxTracks: Int = 60
    ): Result<RemotePlaylistDetail> {
        if (albumId <= 0L) {
            return Result.failure(IllegalArgumentException("ID de álbum Deezer inválido"))
        }
        val url = buildUrl(segments = listOf("album", albumId.toString()))
        return executeJson(
            url = url,
            ttlMs = DETAIL_CACHE_TTL_MS,
            deserializer = DeezerAlbumDto.serializer(),
            errorExtractor = { it.error }
        ).map { dto ->
            dto.toRemotePlaylistDetail(
                fallbackTitle = fallbackTitle,
                fallbackSubtitle = fallbackSubtitle,
                fallbackArtworkUri = fallbackArtworkUri,
                maxTracks = maxTracks
            )
        }
    }

    /**
     * Carga el perfil editorial de un artista de Deezer combinando en paralelo:
     * `/artist/{id}`, `/artist/{id}/top`, `/artist/{id}/albums` y `/artist/{id}/related`.
     */
    suspend fun fetchArtistDetail(
        artistId: Long,
        fallbackName: String = "",
        fallbackSubtitle: String = "",
        fallbackAvatarUrl: String? = null,
        maxTracks: Int = 25
    ): Result<RemoteArtistDetail> = coroutineScope {
        if (artistId <= 0L) {
            return@coroutineScope Result.failure(IllegalArgumentException("ID de artista Deezer inválido"))
        }
        val artistDeferred = async {
            executeJson(
                url = buildUrl(segments = listOf("artist", artistId.toString())),
                ttlMs = DETAIL_CACHE_TTL_MS,
                deserializer = DeezerArtistDto.serializer(),
                errorExtractor = { it.error }
            ).getOrNull()
        }
        val topDeferred = async {
            executeJson(
                url = buildUrl(
                    segments = listOf("artist", artistId.toString(), "top"),
                    params = mapOf("limit" to maxTracks.coerceIn(1, 50).toString())
                ),
                ttlMs = DETAIL_CACHE_TTL_MS,
                deserializer = DeezerSearchTrackResponse.serializer(),
                errorExtractor = { it.error }
            ).map { resp ->
                resp.data.orEmpty().mapNotNull { it.toDomainTrack(fallbackArtistName = fallbackName) }
            }.getOrDefault(emptyList())
        }
        val albumsDeferred = async {
            executeJson(
                url = buildUrl(
                    segments = listOf("artist", artistId.toString(), "albums"),
                    params = mapOf("limit" to "24")
                ),
                ttlMs = DETAIL_CACHE_TTL_MS,
                deserializer = DeezerSearchAlbumResponse.serializer(),
                errorExtractor = { it.error }
            ).map { resp ->
                resp.data.orEmpty().mapNotNull { it.toRemoteArtistAlbum() }
            }.getOrDefault(emptyList())
        }
        val relatedDeferred = async {
            executeJson(
                url = buildUrl(
                    segments = listOf("artist", artistId.toString(), "related"),
                    params = mapOf("limit" to "12")
                ),
                ttlMs = DETAIL_CACHE_TTL_MS,
                deserializer = DeezerSearchArtistResponse.serializer(),
                errorExtractor = { it.error }
            ).map { resp ->
                resp.data.orEmpty().mapNotNull { it.toRemoteSearchArtist() }
            }.getOrDefault(emptyList())
        }

        val artistDto = artistDeferred.await()
        val topTracks = topDeferred.await().distinctBy { it.id }
        val albums = albumsDeferred.await().distinctBy { it.browseId }
        val related = relatedDeferred.await().distinctBy { it.browseId }

        if (artistDto == null && topTracks.isEmpty() && albums.isEmpty()) {
            Result.failure(IllegalStateException("No se pudo cargar el perfil del artista en Deezer"))
        } else {
            Result.success(
                buildDeezerRemoteArtistDetail(
                    artist = artistDto,
                    artistId = artistId,
                    fallbackName = fallbackName,
                    fallbackSubtitle = fallbackSubtitle,
                    fallbackAvatarUrl = fallbackAvatarUrl,
                    topTracks = topTracks,
                    albums = albums,
                    relatedArtists = related
                )
            )
        }
    }

    /**
     * `GET https://api.deezer.com/user/{id}`
     * Obtiene el perfil público de un usuario de Deezer (sin OAuth).
     */
    suspend fun fetchUserProfile(userId: Long): Result<DeezerPublicUserProfile> {
        if (userId <= 0L) {
            return Result.failure(IllegalArgumentException("ID de usuario Deezer inválido"))
        }
        val url = buildUrl(segments = listOf("user", userId.toString()))
        return executeJson(
            url = url,
            ttlMs = DETAIL_CACHE_TTL_MS,
            deserializer = DeezerUserDto.serializer(),
            errorExtractor = { it.error }
        ).mapCatching { dto ->
            val resolvedId = dto.id ?: userId
            val displayName = dto.name?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException("Perfil público de Deezer no encontrado")
            DeezerPublicUserProfile(
                userId = resolvedId,
                displayName = displayName,
                avatarUrl = dto.bestAvatarUrl
            )
        }
    }

    /**
     * `GET https://api.deezer.com/user/{id}/playlists?limit={limit}`
     * Obtiene las playlists públicas de un usuario de Deezer (sin OAuth).
     */
    suspend fun fetchUserPlaylists(
        userId: Long,
        limit: Int = 15
    ): Result<List<MoodPlaylistItem>> {
        if (userId <= 0L) {
            return Result.failure(IllegalArgumentException("ID de usuario Deezer inválido"))
        }
        val url = buildUrl(
            segments = listOf("user", userId.toString(), "playlists"),
            params = mapOf("limit" to limit.coerceIn(1, 30).toString())
        )
        return executeJson(
            url = url,
            ttlMs = SEARCH_CACHE_TTL_MS,
            deserializer = DeezerSearchPlaylistResponse.serializer(),
            errorExtractor = { it.error }
        ).map { response ->
            response.data.orEmpty()
                .mapNotNull { it.toMoodPlaylistItem(sectionTitle = "Deezer") }
                .distinctBy { it.browseId }
                .take(limit)
        }
    }

    /**
     * Valida y extrae un ID público de playlist o usuario desde un enlace de Deezer o un ID numérico.
     */
    fun parsePublicImportInput(rawInput: String): DeezerPublicImportTarget? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty() || trimmed.length > 240) return null

        val plainDigits = trimmed.takeIf { it.length in 1..18 && it.all(Char::isDigit) }
        if (plainDigits != null) {
            val id = plainDigits.toLongOrNull()?.takeIf { it > 0L } ?: return null
            return DeezerPublicImportTarget.AutoNumericId(id)
        }

        val playlistMatch = DEEZER_PLAYLIST_URL_REGEX.find(trimmed)
        if (playlistMatch != null) {
            val id = playlistMatch.groupValues.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
                ?: return null
            return DeezerPublicImportTarget.PlaylistId(id)
        }

        val userMatch = DEEZER_USER_URL_REGEX.find(trimmed)
        if (userMatch != null) {
            val id = userMatch.groupValues.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
                ?: return null
            return DeezerPublicImportTarget.UserId(id)
        }

        return null
    }

    private fun buildUrl(
        segments: List<String>,
        params: Map<String, String> = emptyMap()
    ): HttpUrl {
        val builder = DEEZER_BASE_URL.toHttpUrl().newBuilder()
        segments.forEach { builder.addPathSegment(it) }
        params.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build()
    }

    private suspend fun <T> executeJson(
        url: HttpUrl,
        ttlMs: Long,
        deserializer: DeserializationStrategy<T>,
        errorExtractor: (T) -> DeezerApiError?,
        bypassCache: Boolean = false
    ): Result<T> {
        val bodyResult = fetchRawBodyWithCacheAndDedup(
            url = url,
            ttlMs = ttlMs,
            bypassCache = bypassCache
        )
        return bodyResult.fold(
            onSuccess = { body ->
                runCatchingCancellable {
                    val decoded = json.decodeFromString(deserializer, body)
                    val apiError = errorExtractor(decoded)
                    if (apiError != null) {
                        memoryCache.remove(url.toString())
                        throw DeezerApiException(
                            errorCode = apiError.code,
                            errorType = apiError.type,
                            message = apiError.message?.takeIf { it.isNotBlank() }
                                ?: "Error de la API pública de Deezer (${apiError.code ?: -1})"
                        )
                    }
                    decoded
                }
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                Result.failure(err)
            }
        )
    }

    private suspend fun fetchRawBodyWithCacheAndDedup(
        url: HttpUrl,
        ttlMs: Long,
        bypassCache: Boolean = false
    ): Result<String> {
        val cacheKey = url.toString()
        val now = System.currentTimeMillis()
        if (!bypassCache) {
            memoryCache[cacheKey]?.let { entry ->
                if (entry.expiresAtEpochMs > now) {
                    return Result.success(entry.body)
                } else {
                    memoryCache.remove(cacheKey)
                }
            }

            // Deduplica peticiones idénticas concurrentes sin acoplar cancelaciones entre llamadores
            tryAcquireInFlight(cacheKey)?.let { existing ->
                return awaitInFlightEntry(cacheKey, existing)
            }
        } else {
            memoryCache.remove(cacheKey)
        }

        val flightKey = if (bypassCache) "$cacheKey#refresh" else cacheKey
        tryAcquireInFlight(flightKey)?.let { existing ->
            return awaitInFlightEntry(flightKey, existing)
        }

        val newDeferred = requestScope.async(start = CoroutineStart.LAZY) {
            fetchFromNetworkWithRateLimit(
                url = url,
                cacheKey = cacheKey,
                ttlMs = ttlMs,
                bypassCache = bypassCache
            )
        }
        val newEntry = InFlightEntry(newDeferred)
        newDeferred.invokeOnCompletion {
            inFlightRequests.remove(flightKey, newEntry)
        }

        val raceWinner = inFlightRequests.putIfAbsent(flightKey, newEntry)
        if (raceWinner != null) {
            newDeferred.cancel()
            tryAcquireInFlight(flightKey)?.let { acquired ->
                return awaitInFlightEntry(flightKey, acquired)
            }
            return fetchFromNetworkWithRateLimit(
                url = url,
                cacheKey = cacheKey,
                ttlMs = ttlMs,
                bypassCache = bypassCache
            )
        }

        newDeferred.start()
        return awaitInFlightEntry(flightKey, newEntry)
    }

    private fun tryAcquireInFlight(flightKey: String): InFlightEntry? {
        while (true) {
            val existing = inFlightRequests[flightKey] ?: return null
            val current = existing.subscribers.get()
            if (current <= 0 || existing.deferred.isCancelled) {
                inFlightRequests.remove(flightKey, existing)
                return null
            }
            if (existing.subscribers.compareAndSet(current, current + 1)) {
                if (inFlightRequests[flightKey] === existing) {
                    return existing
                }
                existing.subscribers.decrementAndGet()
            }
        }
    }

    private suspend fun awaitInFlightEntry(
        flightKey: String,
        entry: InFlightEntry
    ): Result<String> {
        return try {
            entry.deferred.await()
        } finally {
            val remaining = entry.subscribers.decrementAndGet()
            if (remaining <= 0 && !entry.deferred.isCompleted) {
                if (inFlightRequests.remove(flightKey, entry)) {
                    entry.deferred.cancel()
                }
            }
        }
    }

    private suspend fun fetchFromNetworkWithRateLimit(
        url: HttpUrl,
        cacheKey: String,
        ttlMs: Long,
        retryOnQuota: Boolean = true,
        retryOnForbidden: Boolean = true,
        bypassCache: Boolean = false,
        useHttp1Fallback: Boolean = false
    ): Result<String> {
        acquireRateLimitSlot()

        val requestBuilder = Request.Builder()
            .url(url)
            .get()
        if (bypassCache) {
            requestBuilder.cacheControl(CacheControl.FORCE_NETWORK)
        }
        val request = requestBuilder.build()
        val client = if (useHttp1Fallback) http1FallbackClient else httpClient

        val networkResult = runCatchingCancellable {
            executeCancellableHttpCall(request, client)
        }

        return networkResult.fold(
            onSuccess = { body ->
                // Si un proxy/WAF devuelve una página HTML inesperada con HTTP 200, la tratamos como rechazo
                if (isHtmlChallengePayload(body)) {
                    if (retryOnForbidden) {
                        delay(FORBIDDEN_BACKOFF_MS)
                        return fetchFromNetworkWithRateLimit(
                            url = url,
                            cacheKey = cacheKey,
                            ttlMs = ttlMs,
                            retryOnQuota = retryOnQuota,
                            retryOnForbidden = false,
                            bypassCache = true,
                            useHttp1Fallback = true
                        )
                    }
                    val challengeError = DeezerHttpException(
                        statusCode = HTTP_FORBIDDEN,
                        message = "HTTP 403 al consultar Deezer"
                    )
                    return staleMemoryCache[cacheKey]?.let { Result.success(it) }
                        ?: Result.failure(challengeError)
                }
                // Si Deezer devuelve quota limit (code: 4), espera brevemente y reintenta una sola vez
                if (retryOnQuota && isQuotaErrorPayload(body)) {
                    delay(QUOTA_BACKOFF_MS)
                    return fetchFromNetworkWithRateLimit(
                        url = url,
                        cacheKey = cacheKey,
                        ttlMs = ttlMs,
                        retryOnQuota = false,
                        retryOnForbidden = retryOnForbidden,
                        bypassCache = true,
                        useHttp1Fallback = useHttp1Fallback
                    )
                }
                if (!isErrorPayload(body)) {
                    trimMemoryCacheIfNeeded()
                    memoryCache[cacheKey] = CachedPayload(
                        body = body,
                        expiresAtEpochMs = System.currentTimeMillis() + ttlMs
                    )
                    staleMemoryCache[cacheKey] = body
                }
                Result.success(body)
            },
            onFailure = { error ->
                if (error is CancellationException) throw error
                if (retryOnForbidden && error is DeezerHttpException && error.statusCode == HTTP_FORBIDDEN) {
                    delay(FORBIDDEN_BACKOFF_MS)
                    return fetchFromNetworkWithRateLimit(
                        url = url,
                        cacheKey = cacheKey,
                        ttlMs = ttlMs,
                        retryOnQuota = retryOnQuota,
                        retryOnForbidden = false,
                        bypassCache = true,
                        useHttp1Fallback = true
                    )
                }
                Log.w(DEEZER_LOG_TAG, "Fallo consultando Deezer (${url.encodedPath}): ${error.message}")
                staleMemoryCache[cacheKey]?.let { staleBody ->
                    Result.success(staleBody)
                } ?: Result.failure(error)
            }
        )
    }

    private suspend fun executeCancellableHttpCall(
        request: Request,
        client: OkHttpClient
    ): String =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isCancelled) return
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { res ->
                            val rawBody = res.body.string()
                            if (!res.isSuccessful) {
                                continuation.resumeWithException(
                                    DeezerHttpException(
                                        statusCode = res.code,
                                        message = "HTTP ${res.code} al consultar Deezer"
                                    )
                                )
                                return
                            }
                            if (rawBody.isBlank()) {
                                continuation.resumeWithException(
                                    IllegalStateException("Respuesta vacía desde Deezer")
                                )
                                return
                            }
                            continuation.resume(rawBody)
                        }
                    } catch (e: Exception) {
                        if (continuation.isCancelled) return
                        continuation.resumeWithException(e)
                    }
                }
            })
        }

    private suspend fun acquireRateLimitSlot() {
        rateLimitMutex.withLock {
            val now = System.currentTimeMillis()
            val elapsed = now - lastRequestTimestampMs
            if (elapsed in 0 until MIN_REQUEST_INTERVAL_MS) {
                delay(MIN_REQUEST_INTERVAL_MS - elapsed)
            }
            lastRequestTimestampMs = System.currentTimeMillis()
        }
    }

    private fun trimMemoryCacheIfNeeded() {
        val now = System.currentTimeMillis()
        memoryCache.removeIf { _, value -> value.expiresAtEpochMs <= now }
    }

    /**
     * Libera entradas expiradas o toda la caché en memoria no esencial ante eventos de baja memoria.
     */
    fun trimMemory(aggressive: Boolean = false) {
        trimMemoryCacheIfNeeded()
        if (aggressive) {
            memoryCache.clear()
            staleMemoryCache.clear()
        } else {
            memoryCache.trimToSize(MAX_MEMORY_CACHE_ENTRIES / 2)
            staleMemoryCache.trimToSize(MAX_STALE_CACHE_ENTRIES / 2)
        }
    }

    private fun isQuotaErrorPayload(body: String): Boolean {
        return body.contains("\"error\"") &&
            (body.contains("\"code\":4") || body.contains("Quota limit", ignoreCase = true))
    }

    private fun isHtmlChallengePayload(body: String): Boolean {
        val trimmed = body.trimStart()
        return trimmed.startsWith("<")
    }

    private fun isErrorPayload(body: String): Boolean {
        val trimmed = body.trimStart()
        return trimmed.startsWith("{\"error\"") || trimmed.startsWith("{ \"error\"")
    }

    private fun isDeezerApiHost(host: String): Boolean {
        return host.equals(DEEZER_API_HOST, ignoreCase = true) ||
            host.endsWith(".$DEEZER_API_HOST", ignoreCase = true)
    }

    companion object {
        private const val DEEZER_LOG_TAG = "DeezerApiClient"
        private const val DEEZER_API_HOST = "api.deezer.com"
        private const val DEEZER_BASE_URL = "https://api.deezer.com/"
        private const val DEEZER_HTTP_CACHE_DIR = "zune_deezer_http_cache"
        private const val DEEZER_HTTP_CACHE_SIZE_BYTES = 12L * 1024L * 1024L // 12 MB
        private const val DEEZER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Xiaomi 17) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val DEEZER_ACCEPT_HEADER = "application/json"
        private const val DEEZER_ACCEPT_LANGUAGE_HEADER = "es-PE,es;q=0.9,en;q=0.8"
        private const val HTTP_FORBIDDEN = 403
        private const val FORBIDDEN_BACKOFF_MS = 300L
        private const val GLOBAL_HITS_DEFAULT_LIMIT = 25
        private const val DEEZER_GLOBAL_HITS_FALLBACK_PLAYLIST_ID = 3155776842L
        private const val DEEZER_GLOBAL_HITS_SEARCH_QUERY = "top hits"
        private const val MIN_REQUEST_INTERVAL_MS = 115L // <= ~8.6 req/s (seguro bajo el límite 50/5s)
        private const val QUOTA_BACKOFF_MS = 650L
        private const val SEARCH_CACHE_TTL_MS = 10 * 60_000L
        private const val DETAIL_CACHE_TTL_MS = 15 * 60_000L
        private const val CHART_CACHE_TTL_MS = 20 * 60_000L
        private const val GENRE_CACHE_TTL_MS = 60 * 60_000L
        private const val MAX_MEMORY_CACHE_ENTRIES = 128
        private const val MAX_STALE_CACHE_ENTRIES = 64
        private val DEEZER_PLAYLIST_URL_REGEX = Regex(
            """(?:https?://)?(?:www\.)?deezer\.com/(?:[a-z]{2}/)?playlist/(\d{1,18})""",
            RegexOption.IGNORE_CASE
        )
        private val DEEZER_USER_URL_REGEX = Regex(
            """(?:https?://)?(?:www\.)?deezer\.com/(?:[a-z]{2}/)?(?:profile|user)/(\d{1,18})""",
            RegexOption.IGNORE_CASE
        )
    }
}
