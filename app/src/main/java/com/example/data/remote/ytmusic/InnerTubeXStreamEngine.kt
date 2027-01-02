package com.example.data.remote.ytmusic

import android.net.Uri
import android.util.Log
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.YouTubeAuthCookies
import com.example.domain.model.AudioFormat
import com.example.domain.model.PodcastEpisode
import com.example.domain.model.PodcastHomeSection
import com.example.domain.model.PodcastShow
import com.example.domain.model.ResolvedAudioStream
import com.example.domain.model.Track
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.extraction.strategy.ContentAwareFallbackStrategy
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.models.YouTubeLocale
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Motor especializado de extracción dinámica de streams de YouTube Music respaldado por
 * **InnerTubeX** (`com.metrolist.innertubex`) + **QuackJS**:
 * - Sincroniza las cookies autenticadas (`Cookie`, `SAPISID`, `X-Goog-AuthUser`) y `visitorData`
 *   con la sesión interna de `InnerTube`.
 * - Resuelve dinámicamente la URL directa de audio con descifrado de firmas / parámetro `n` en
 *   Kotlin puro (`YouTubeCipherService`) y rotación inteligente de clientes
 *   (`ContentAwareFallbackStrategy` con enfriamiento automático ante HTTP 403).
 * - Conserva y expone los encabezados HTTP exactos (`User-Agent`, `Origin`, `Referer`, `Cookie`,
 *   `Authorization: SAPISIDHASH`, etc.) y parámetros de lectura por rangos acotados
 *   (`useRangeChunks`, `rangeChunkSizeBytes`, `requireBoundedRange`) para que `ExoPlayer`
 *   reproduzca audio continuo sin errores 403 ni cortes.
 */
@Singleton
class InnerTubeXStreamEngine @Inject constructor(
    private val sharedOkHttpClient: OkHttpClient
) {

    private val sessionMutex = Mutex()
    private val visitorMutex = Mutex()
    private val prewarmed = AtomicBoolean(false)

    @Volatile
    private var syncedCookie: String = ""

    @Volatile
    private var syncedSapisid: String = ""

    @Volatile
    private var syncedVisitorData: String = ""

    @Volatile
    private var syncedDataSyncId: String = ""

    private val anonymousVisitorMutex = Mutex()

    @Volatile
    private var anonymousVisitorData: String = ""

    /** Registro thread-safe de cabeceras exactas por URL/firma y por videoId. */
    private val headersByUrlKey = ConcurrentHashMap<String, Map<String, String>>()
    private val headersByVideoId = ConcurrentHashMap<String, Map<String, String>>()
    private val urlKeysByVideoId = ConcurrentHashMap<String, MutableSet<String>>()

    private val probeOkHttpClient: OkHttpClient by lazy {
        sharedOkHttpClient.newBuilder()
            .connectTimeout(PLAYER_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(PLAYER_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(PLAYER_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(PLAYER_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    /**
     * Cliente OkHttp dedicado a búsquedas interactivas y sugerencias: comparte pool de conexiones
     * y limita cada petición HTTP a 4 s con cancelación real al cambiar de consulta.
     */
    private val searchOkHttpClient: OkHttpClient by lazy {
        sharedOkHttpClient.newBuilder()
            .connectTimeout(3_500L, TimeUnit.MILLISECONDS)
            .readTimeout(4_000L, TimeUnit.MILLISECONDS)
            .writeTimeout(3_500L, TimeUnit.MILLISECONDS)
            .callTimeout(4_000L, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /**
     * Cliente OkHttp dedicado exclusivamente a la extracción de streams (`/player`):
     * - Comparte el `ConnectionPool` y HTTP/2 del singleton base.
     * - Impone timeouts estrictos (4.5s / 5s) para failover inmediato entre nodos/clientes.
     * - Omite deliberadamente `Cookie`, `Authorization` (`SAPISIDHASH`), `X-Goog-AuthUser`
     *   y `X-Origin` en `/youtubei/v1/player` para evitar bloqueos y demoras de sesión.
     */
    private val playerExtractOkHttpClient: OkHttpClient by lazy {
        sharedOkHttpClient.newBuilder()
            .connectTimeout(PLAYER_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(PLAYER_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(PLAYER_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(PLAYER_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val request = chain.request()
                val isPlayerEndpoint = request.url.encodedPath.contains("/youtubei/v1/player")
                if (isPlayerEndpoint) {
                    val anonymousRequest = request.newBuilder()
                        .removeHeader("Cookie")
                        .removeHeader("Authorization")
                        .removeHeader("X-Goog-AuthUser")
                        .removeHeader("X-Origin")
                        .build()
                    chain.proceed(anonymousRequest)
                } else {
                    chain.proceed(request)
                }
            }
            .build()
    }

    private val jsonConfig: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val innerTubeHttpClient: HttpClient by lazy {
        HttpClient(OkHttp) {
            engine {
                preconfigured = sharedOkHttpClient
            }
            install(ContentNegotiation) {
                json(jsonConfig)
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000L
                requestTimeoutMillis = 25_000L
                socketTimeoutMillis = 20_000L
            }
        }
    }

    private val innerTube: InnerTube by lazy {
        InnerTube(httpClient = innerTubeHttpClient).apply {
            val deviceLocale = Locale.getDefault()
            locale = YouTubeLocale(
                gl = deviceLocale.country.takeIf { it.length == 2 } ?: "US",
                hl = deviceLocale.language.takeIf { it.length == 2 } ?: "es"
            )
            authUser = "0"
        }
    }

    private val cipherService: YouTubeCipherService by lazy {
        YouTubeCipherService(httpClient = innerTubeHttpClient)
    }

    private val configParser: YtConfigParserImpl by lazy {
        YtConfigParserImpl(
            httpClient = innerTubeHttpClient,
            innerTube = innerTube,
            cipherService = cipherService
        )
    }

    private val fallbackStrategy: ContentAwareFallbackStrategy by lazy {
        ContentAwareFallbackStrategy()
    }

    private val extractor: InnerTubeExtractor by lazy {
        InnerTubeExtractor(
            configParser = configParser,
            cipherService = cipherService,
            innerTube = innerTube,
            fallbackStrategy = fallbackStrategy
        )
    }

    // Stack HTTP/InnerTube estrictamente anónimo para `/player` (desacoplado de la sesión del usuario)
    private val playerExtractHttpClient: HttpClient by lazy {
        HttpClient(OkHttp) {
            engine {
                preconfigured = playerExtractOkHttpClient
            }
            install(ContentNegotiation) {
                json(jsonConfig)
            }
            install(HttpTimeout) {
                connectTimeoutMillis = PLAYER_CONNECT_TIMEOUT_MS
                requestTimeoutMillis = PLAYER_CALL_TIMEOUT_MS
                socketTimeoutMillis = PLAYER_READ_TIMEOUT_MS
            }
        }
    }

    private val anonymousInnerTube: InnerTube by lazy {
        InnerTube(httpClient = playerExtractHttpClient).apply {
            val deviceLocale = Locale.getDefault()
            locale = YouTubeLocale(
                gl = deviceLocale.country.takeIf { it.length == 2 } ?: "US",
                hl = deviceLocale.language.takeIf { it.length == 2 } ?: "es"
            )
            cookie = null
            dataSyncId = null
            useLoginForBrowse = false
        }
    }

    private val anonymousCipherService: YouTubeCipherService by lazy {
        YouTubeCipherService(httpClient = playerExtractHttpClient)
    }

    private val anonymousConfigParser: YtConfigParserImpl by lazy {
        YtConfigParserImpl(
            httpClient = playerExtractHttpClient,
            innerTube = anonymousInnerTube,
            cipherService = anonymousCipherService
        )
    }

    private val anonymousFallbackStrategy: ContentAwareFallbackStrategy by lazy {
        ContentAwareFallbackStrategy()
    }

    private val anonymousExtractor: InnerTubeExtractor by lazy {
        InnerTubeExtractor(
            configParser = anonymousConfigParser,
            cipherService = anonymousCipherService,
            innerTube = anonymousInnerTube,
            fallbackStrategy = anonymousFallbackStrategy
        )
    }

    /**
     * Sincroniza la sesión autenticada completa del usuario (`SAPISID`, `SID`, `HSID`, `SSID`,
     * cabecera de cookies completa, `visitorData` y `dataSyncId`) con la instancia interna de
     * [InnerTube].
     */
    suspend fun syncSession(
        rawCookies: String,
        sapisid: String,
        sid: String = "",
        hsid: String = "",
        ssid: String = "",
        visitorData: String = "",
        dataSyncId: String = ""
    ) {
        val composedCookie = YouTubeAuthCookies.composeAuthenticatedCookieHeader(
            rawCookies = rawCookies,
            sapisid = sapisid,
            sid = sid,
            hsid = hsid,
            ssid = ssid
        )
        val cleanSapisid = sapisid.trim()
            .ifBlank { YouTubeAuthCookies.extractCookieValue(composedCookie, YouTubeAuthCookies.COOKIE_SAPISID) }
            .ifBlank { YouTubeAuthCookies.extractCookieValue(composedCookie, YouTubeAuthCookies.COOKIE_SECURE_3PAPISID) }
        val cleanVisitorData = visitorData.trim()
        val cleanDataSyncId = dataSyncId.trim()

        sessionMutex.withLock {
            val cookieChanged = composedCookie != syncedCookie || cleanSapisid != syncedSapisid
            val visitorChanged = cleanVisitorData.isNotBlank() && cleanVisitorData != syncedVisitorData
            val dataSyncChanged = cleanDataSyncId != syncedDataSyncId
            if (!cookieChanged && !visitorChanged && !dataSyncChanged) return

            syncedCookie = composedCookie
            syncedSapisid = cleanSapisid
            if (cleanVisitorData.isNotBlank()) {
                syncedVisitorData = cleanVisitorData
                innerTube.visitorData = cleanVisitorData
            }
            syncedDataSyncId = cleanDataSyncId
            innerTube.dataSyncId = cleanDataSyncId.ifBlank { null }

            val hasSession = composedCookie.isNotBlank()
            innerTube.cookie = composedCookie.ifBlank { null }
            innerTube.authUser = "0"
            innerTube.useLoginForBrowse = hasSession
        }
    }

    /**
     * Limpia las credenciales activas en memoria al cerrar sesión o pasar a modo local.
     */
    suspend fun clearSession() {
        sessionMutex.withLock {
            syncedCookie = ""
            syncedSapisid = ""
            syncedVisitorData = ""
            syncedDataSyncId = ""
            anonymousVisitorData = ""
            innerTube.cookie = null
            innerTube.visitorData = null
            innerTube.dataSyncId = null
            innerTube.useLoginForBrowse = false
            anonymousInnerTube.cookie = null
            anonymousInnerTube.visitorData = null
            anonymousInnerTube.dataSyncId = null
            anonymousInnerTube.useLoginForBrowse = false
            headersByUrlKey.clear()
            headersByVideoId.clear()
            urlKeysByVideoId.clear()
        }
    }

    fun hasAuthenticatedSession(): Boolean {
        return syncedCookie.isNotBlank() && resolveActiveSapisid(syncedCookie).isNotBlank()
    }

    fun getActiveVisitorData(): String = syncedVisitorData

    /**
     * Precalienta la configuración del reproductor y caché de cifrado de InnerTubeX en segundo plano,
     * utilizando el extractor anónimo `/player` para que el primer toque sea instantáneo.
     */
    suspend fun prewarmIfNeeded(): String {
        val visitor = withContext(Dispatchers.IO) {
            runCatching { ensureAnonymousVisitorData() }.getOrDefault(anonymousVisitorData)
        }
        if (prewarmed.compareAndSet(false, true)) {
            withContext(Dispatchers.IO) {
                runCatching { anonymousExtractor.prewarm() }
            }
        }
        return visitor
    }

    /**
     * Obtiene las playlists reales de la cuenta autenticada de YouTube Music (`FEmusic_liked_playlists`
     * + `VLLM` Música que me gusta) junto con sus pistas mediante `InnerTube.browse(WEB_REMIX, setLogin = true)`.
     */
    suspend fun fetchAuthenticatedPlaylists(
        maxPlaylists: Int = 10,
        maxTracksPerPlaylist: Int = 40
    ): Result<List<RemoteYouTubePlaylist>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!hasAuthenticatedSession()) return@runCatching emptyList()
            ensureVisitorData()

            val browseResponse = innerTube.browse(
                client = YouTubeClient.WEB_REMIX,
                browseId = BROWSE_LIKED_PLAYLISTS,
                setLogin = true
            )
            val parsedPlaylists = if (browseResponse.status.isSuccess()) {
                InnerTubeLibraryParser.parsePlaylistsBrowseResponse(browseResponse.bodyAsText())
            } else {
                emptyList()
            }

            // Asegura incluir la playlist oficial "Música que me gusta" (VLLM) si el usuario tiene sesión
            val candidates = LinkedHashMap<String, RemoteYouTubePlaylist>()
            parsedPlaylists.take(maxPlaylists).forEach { playlist ->
                candidates[playlist.browseId] = playlist
            }
            if (!candidates.containsKey(BROWSE_LIKED_MUSIC_PLAYLIST)) {
                candidates[BROWSE_LIKED_MUSIC_PLAYLIST] = RemoteYouTubePlaylist(
                    browseId = BROWSE_LIKED_MUSIC_PLAYLIST,
                    title = "Música que me gusta",
                    subtitle = "Sincronizada con YouTube Music"
                )
            }

            coroutineScope {
                candidates.values.take(maxPlaylists).map { playlist ->
                    async {
                        val tracks = fetchPlaylistTracksInternal(
                            playlistBrowseId = playlist.browseId,
                            fallbackAlbum = playlist.title,
                            maxTracks = maxTracksPerPlaylist
                        )
                        playlist.copy(
                            artworkUri = playlist.artworkUri
                                ?: tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                            tracks = tracks
                        )
                    }
                }.awaitAll()
            }.filter { it.tracks.isNotEmpty() || it.browseId != BROWSE_LIKED_MUSIC_PLAYLIST }
        }
    }

    /**
     * Obtiene canciones recientes / biblioteca online de la cuenta autenticada en YouTube Music
     * consultando historial (`FEmusic_history`) y biblioteca de canciones guardadas (`FEmusic_liked_videos`).
     */
    suspend fun fetchAuthenticatedLibraryTracks(limit: Int = 30): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasAuthenticatedSession()) return@runCatching emptyList()
                ensureVisitorData()

                val combined = LinkedHashMap<String, Track>()
                val endpoints = listOf(
                    BROWSE_HISTORY to "Historial YouTube Music",
                    BROWSE_LIKED_SONGS to "Biblioteca YouTube Music"
                )

                endpoints.forEach { (browseId, albumLabel) ->
                    if (combined.size >= limit) return@forEach
                    runCatching {
                        val response = innerTube.browse(
                            client = YouTubeClient.WEB_REMIX,
                            browseId = browseId,
                            setLogin = true
                        )
                        if (response.status.isSuccess()) {
                            val tracks = InnerTubeLibraryParser.parseTracksFromBrowseResponse(
                                rawJson = response.bodyAsText(),
                                fallbackAlbum = albumLabel
                            )
                            tracks.forEach { track ->
                                if (combined.size < limit) {
                                    combined.putIfAbsent(track.id, track)
                                }
                            }
                        }
                    }
                }

                combined.values.toList()
            }
        }

    /**
     * Obtiene los artistas suscritos/seguidos directamente desde la cuenta autenticada de
     * YouTube Music (`FEmusic_library_corpus_artists` con respaldo en `FEmusic_library_corpus_track_artists`).
     */
    suspend fun fetchAuthenticatedSubscribedArtists(limit: Int = 80): Result<List<RemoteSearchArtist>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasAuthenticatedSession()) return@runCatching emptyList()
                ensureVisitorData()

                val collected = LinkedHashMap<String, RemoteSearchArtist>()
                val endpoints = listOf(BROWSE_SUBSCRIBED_ARTISTS, BROWSE_LIBRARY_TRACK_ARTISTS)
                for (browseId in endpoints) {
                    if (collected.size >= limit) break
                    val rawJson = runCatching {
                        executeWebRemixBrowse(
                            browseId = browseId,
                            params = null,
                            authenticated = true
                        )
                    }.getOrNull() ?: runCatching {
                        val resp = innerTube.browse(
                            client = YouTubeClient.WEB_REMIX,
                            browseId = browseId,
                            setLogin = true
                        )
                        if (resp.status.isSuccess()) resp.bodyAsText() else null
                    }.getOrNull()

                    if (!rawJson.isNullOrBlank()) {
                        val parsed = InnerTubeLibraryParser.parseSubscribedArtistsResponse(
                            rawJson = rawJson,
                            limit = limit
                        )
                        parsed.forEach { artist ->
                            val key = artist.browseId.ifBlank { artist.name.lowercase(Locale.ROOT) }
                            collected.putIfAbsent(key, artist)
                        }
                    }
                    // Si la pestaña oficial de suscripciones devolvió artistas, no mezclar corpus secundario
                    if (browseId == BROWSE_SUBSCRIBED_ARTISTS && collected.isNotEmpty()) {
                        break
                    }
                }
                collected.values.take(limit)
            }
        }

    /**
     * Suscribe o cancela la suscripción de un artista en la cuenta autenticada de YouTube Music
     * mediante `subscription/subscribe` o `subscription/unsubscribe`.
     */
    suspend fun setArtistSubscription(
        channelId: String,
        subscribe: Boolean
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            if (!hasAuthenticatedSession()) {
                error("Inicia sesión con tu cuenta de YouTube Music para seguir artistas.")
            }
            ensureVisitorData()
            val cleanChannelId = channelId.trim().removePrefix("MPLA")
            require(cleanChannelId.startsWith("UC")) {
                "ID de canal de YouTube Music inválido para suscripción: $channelId"
            }
            val (hl, gl) = resolveWebRemixLocale()
            val payloadJson = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", WEB_REMIX_CLIENT_NAME)
                        put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                        put("hl", hl)
                        put("gl", gl)
                        val visitor = syncedVisitorData.trim()
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    }
                }
                put(
                    "channelIds",
                    kotlinx.serialization.json.buildJsonArray {
                        add(kotlinx.serialization.json.JsonPrimitive(cleanChannelId))
                    }
                )
            }.toString()

            executeWebRemixPost(
                url = if (subscribe) YT_MUSIC_SUBSCRIBE_URL else YT_MUSIC_UNSUBSCRIBE_URL,
                payloadJson = payloadJson,
                hl = hl,
                gl = gl,
                authenticated = true,
                operationName = if (subscribe) "subscribe($cleanChannelId)" else "unsubscribe($cleanChannelId)"
            )
            subscribe
        }
    }

    /**
     * Marca o quita "Me gusta" en una pista de la cuenta autenticada de YouTube Music
     * mediante `youtubei/v1/like/like` o `youtubei/v1/like/removelike`.
     */
    suspend fun setVideoLikeStatus(
        videoId: String,
        liked: Boolean
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            if (!hasAuthenticatedSession()) {
                error("Inicia sesión con tu cuenta de YouTube Music para sincronizar Me gusta.")
            }
            ensureVisitorData()
            val cleanVideoId = videoId.trim()
            require(cleanVideoId.matches(YOUTUBE_VIDEO_ID_REGEX)) {
                "videoId de YouTube Music inválido para like/removelike: $videoId"
            }
            val (hl, gl) = resolveWebRemixLocale()
            val payloadJson = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", WEB_REMIX_CLIENT_NAME)
                        put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                        put("hl", hl)
                        put("gl", gl)
                        val visitor = syncedVisitorData.trim()
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    }
                }
                putJsonObject("target") {
                    put("videoId", cleanVideoId)
                }
            }.toString()

            executeWebRemixPost(
                url = if (liked) YT_MUSIC_LIKE_URL else YT_MUSIC_REMOVE_LIKE_URL,
                payloadJson = payloadJson,
                hl = hl,
                gl = gl,
                authenticated = true,
                operationName = if (liked) "like($cleanVideoId)" else "removelike($cleanVideoId)"
            )
            liked
        }
    }

    /**
     * Obtiene exclusivamente las canciones marcadas con "Me gusta" online de la cuenta autenticada
     * (`FEmusic_liked_videos` y respaldo `VLLM`).
     */
    suspend fun fetchAuthenticatedLikedSongs(limit: Int = 100): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasAuthenticatedSession()) return@runCatching emptyList()
                ensureVisitorData()
                val collected = LinkedHashMap<String, Track>()
                val endpoints = listOf(BROWSE_LIKED_SONGS, BROWSE_LIKED_MUSIC_PLAYLIST)
                for (browseId in endpoints) {
                    if (collected.size >= limit) break
                    val rawJson = runCatching {
                        executeWebRemixBrowse(browseId = browseId, params = null, authenticated = true)
                    }.getOrNull() ?: runCatching {
                        val resp = innerTube.browse(
                            client = YouTubeClient.WEB_REMIX,
                            browseId = browseId,
                            setLogin = true
                        )
                        if (resp.status.isSuccess()) resp.bodyAsText() else null
                    }.getOrNull()
                    if (!rawJson.isNullOrBlank()) {
                        InnerTubeLibraryParser.parseTracksFromBrowseResponse(
                            rawJson = rawJson,
                            fallbackAlbum = "Tus \"me gusta\""
                        ).forEach { track ->
                            if (collected.size < limit && isValidIndividualTrack(track)) {
                                collected.putIfAbsent(track.id, track.copy(isFavorite = true))
                            }
                        }
                    }
                    if (collected.isNotEmpty()) break
                }
                collected.values.take(limit)
            }
        }

    /**
     * Obtiene exclusivamente el historial de reproducción online de la cuenta autenticada
     * (`FEmusic_history`).
     */
    suspend fun fetchAuthenticatedHistoryTracks(limit: Int = 60): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasAuthenticatedSession()) return@runCatching emptyList()
                ensureVisitorData()
                val rawJson = runCatching {
                    executeWebRemixBrowse(browseId = BROWSE_HISTORY, params = null, authenticated = true)
                }.getOrNull() ?: runCatching {
                    val resp = innerTube.browse(
                        client = YouTubeClient.WEB_REMIX,
                        browseId = BROWSE_HISTORY,
                        setLogin = true
                    )
                    if (resp.status.isSuccess()) resp.bodyAsText() else null
                }.getOrNull() ?: return@runCatching emptyList()

                InnerTubeLibraryParser.parseTracksFromBrowseResponse(
                    rawJson = rawJson,
                    fallbackAlbum = "Historial YouTube Music"
                ).filter(::isValidIndividualTrack).distinctBy { it.id }.take(limit)
            }
        }

    /**
     * Obtiene exclusivamente los álbumes guardados en la biblioteca online de la cuenta autenticada
     * (`FEmusic_liked_albums`).
     */
    suspend fun fetchAuthenticatedLikedAlbums(limit: Int = 60): Result<List<RemoteArtistAlbum>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasAuthenticatedSession()) return@runCatching emptyList()
                ensureVisitorData()
                val rawJson = runCatching {
                    executeWebRemixBrowse(browseId = BROWSE_LIKED_ALBUMS, params = null, authenticated = true)
                }.getOrNull() ?: runCatching {
                    val resp = innerTube.browse(
                        client = YouTubeClient.WEB_REMIX,
                        browseId = BROWSE_LIKED_ALBUMS,
                        setLogin = true
                    )
                    if (resp.status.isSuccess()) resp.bodyAsText() else null
                }.getOrNull() ?: return@runCatching emptyList()

                InnerTubeLibraryParser.parseSavedAlbumsResponse(rawJson = rawJson, limit = limit)
            }
        }

    /**
     * Obtiene nombre, correo y avatar reales desde `account_menu` para completar el perfil
     * si el WebView capturó las cookies antes de terminar de hidratar el DOM.
     */
    suspend fun fetchAuthenticatedAccountProfile(): Result<RemoteYouTubeAccountProfile?> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasAuthenticatedSession()) return@runCatching null
                ensureVisitorData()
                val response = innerTube.accountMenu(YouTubeClient.WEB_REMIX)
                if (!response.status.isSuccess()) return@runCatching null
                InnerTubeLibraryParser.parseAccountMenuProfile(response.bodyAsText())
            }
        }

    /**
     * Obtiene las categorías reales de "Estados de ánimo y géneros" (`FEmusic_moods_and_genres`)
     * directamente desde YouTube Music (`WEB_REMIX`):
     * 1. Construye un payload `browse` limpio omitiendo por completo el campo `params` al ser nulo/vacío.
     * 2. Si la llamada autenticada devuelve HTTP 500 o error, reintenta automáticamente en modo
     *    anónimo puro (`WEB_REMIX` sin cookies ni `Authorization`) sin alterar la sesión del usuario.
     * 3. Como segundo respaldo, consulta `browseId = "FEmusic_explore"` y extrae el estante de
     *    "Estados de ánimo y géneros" desde esa respuesta.
     */
    suspend fun fetchMoodsAndGenresCategories(): Result<List<RemoteMoodCategory>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
                var lastError: Throwable? = null
                var authenticatedHitServerError = false

                // 1. Endpoint principal: FEmusic_moods_and_genres (sin campo `params` en el JSON)
                for (useAuth in loginAttempts) {
                    val result = runCatching {
                        val rawJson = executeWebRemixBrowse(
                            browseId = BROWSE_MOODS_AND_GENRES,
                            params = null,
                            authenticated = useAuth
                        )
                        InnerTubeLibraryParser.parseMoodsAndGenresResponse(rawJson)
                    }
                    result.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@runCatching it }
                    result.exceptionOrNull()?.let { err ->
                        lastError = err
                        if (useAuth && isServerOrAuthConflictError(err)) {
                            authenticatedHitServerError = true
                        }
                    }
                }

                // 2. Segundo respaldo: FEmusic_explore -> extraer estante "Estados de ánimo y géneros"
                val exploreAttempts = when {
                    !hasAuthenticatedSession() || authenticatedHitServerError -> listOf(false)
                    else -> listOf(true, false)
                }
                for (useAuth in exploreAttempts) {
                    val exploreResult = runCatching {
                        val rawJson = executeWebRemixBrowse(
                            browseId = BROWSE_EXPLORE,
                            params = null,
                            authenticated = useAuth
                        )
                        InnerTubeLibraryParser.parseMoodsAndGenresFromExploreResponse(rawJson)
                    }
                    exploreResult.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return@runCatching it }
                    exploreResult.exceptionOrNull()?.let { lastError = it }
                }

                if (lastError != null) throw lastError
                error("YouTube Music no devolvió categorías de estados de ánimo")
            }
        }

    /**
     * Obtiene todas las playlists oficiales, mezclas curadas y selecciones de YouTube Music
     * asociadas a un estado de ánimo específico enviando tanto su `browseId` (ej.
     * `FEmusic_moods_and_genres_category`) como su `params` exacto, con respaldo automático
     * en modo anónimo ante HTTP 500 o conflictos de sesión.
     */
    suspend fun fetchMoodCategoryPlaylists(
        browseId: String,
        params: String,
        fallbackTitle: String
    ): Result<RemoteMoodCategoryDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBrowseId = browseId.trim()
            require(cleanBrowseId.isNotBlank()) { "browseId de estado de ánimo vacío" }
            val normalizedParams = params.trim().ifBlank { null }
            val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
            var lastError: Throwable? = null

            for (useAuth in loginAttempts) {
                val result = runCatching {
                    val rawJson = executeWebRemixBrowse(
                        browseId = cleanBrowseId,
                        params = normalizedParams,
                        authenticated = useAuth
                    )
                    InnerTubeLibraryParser.parseMoodCategoryPlaylistsResponse(
                        rawJson = rawJson,
                        fallbackTitle = fallbackTitle
                    )
                }
                result.getOrNull()?.takeIf { it.sections.isNotEmpty() }?.let { return@runCatching it }
                result.exceptionOrNull()?.let { lastError = it }
            }

            if (lastError != null) throw lastError
            error("No se encontraron playlists curadas para $fallbackTitle")
        }
    }

    /**
     * Obtiene la cabecera y la lista completa de canciones de una playlist curada de YouTube Music
     * (`browse` directo con respaldo automático anónimo ante HTTP 500 y respaldo a `next(playlistId)`
     * para mezclas dinámicas `RDCLAK`/`RDAMPL`).
     */
    suspend fun fetchCuratedPlaylistDetail(
        browseId: String,
        fallbackTitle: String,
        fallbackSubtitle: String = "",
        fallbackArtworkUri: String? = null,
        maxTracks: Int = 60
    ): Result<RemotePlaylistDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBrowseId = browseId.trim()
            require(cleanBrowseId.isNotBlank()) { "browseId de playlist vacío" }
            val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
            var lastError: Throwable? = null

            for (useAuth in loginAttempts) {
                val result = runCatching {
                    val rawJson = executeWebRemixBrowse(
                        browseId = cleanBrowseId,
                        params = null,
                        authenticated = useAuth
                    )
                    val detail = InnerTubeLibraryParser.parsePlaylistDetailResponse(
                        rawJson = rawJson,
                        browseId = cleanBrowseId,
                        fallbackTitle = fallbackTitle,
                        fallbackSubtitle = fallbackSubtitle,
                        fallbackArtworkUri = fallbackArtworkUri
                    )
                    detail.copy(tracks = detail.tracks.take(maxTracks))
                }
                result.getOrNull()?.takeIf { it.tracks.isNotEmpty() }?.let { return@runCatching it }
                result.exceptionOrNull()?.let { lastError = it }
            }

            // Respaldo para mezclas dinámicas (RDCLAK / RDAMPL) que exponen sus pistas vía endpoint `next`
            val rawPlaylistId = cleanBrowseId.removePrefix("VL").trim()
            if (rawPlaylistId.isNotBlank() && !rawPlaylistId.startsWith("MPREb")) {
                for (useAuth in loginAttempts) {
                    val nextResult = runCatching {
                        val rawJson = executeWebRemixNext(
                            playlistId = rawPlaylistId,
                            authenticated = useAuth
                        )
                        val tracks = InnerTubeLibraryParser.parseTracksFromBrowseResponse(
                            rawJson = rawJson,
                            fallbackAlbum = fallbackTitle
                        ).take(maxTracks)
                        RemotePlaylistDetail(
                            browseId = cleanBrowseId,
                            title = fallbackTitle,
                            subtitle = fallbackSubtitle,
                            artworkUri = fallbackArtworkUri
                                ?: tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                            tracks = tracks
                        )
                    }
                    nextResult.getOrNull()?.takeIf { it.tracks.isNotEmpty() }?.let { return@runCatching it }
                    nextResult.exceptionOrNull()?.let { lastError = it }
                }
            }

            if (lastError != null) throw lastError
            error("Esta playlist no contiene pistas reproducibles en YouTube Music")
        }
    }

    /**
     * Busca estrictamente contenido musical oficial en YouTube Music mediante `youtubei/v1/search`
     * (`WEB_REMIX`), combinando en paralelo:
     * 1. Filtro estricto de canciones (`params = SEARCH_PARAMS_SONGS` -> `filter = "songs"`),
     *    evitando covers aficionados y videos generales no musicales.
     * 2. Consulta general acotada al bloque "Resultado principal" (`musicCardShelfRenderer`) y
     *    estante oficial de "Canciones" para destacar canciones oficiales de artistas verificados
     *    y bandas sonoras en las primeras posiciones.
     * Incluye respaldo automático anónimo ante HTTP 500/401/403 sin alterar la sesión del usuario.
     */
    suspend fun searchOfficialSongs(
        query: String,
        limit: Int = 20,
        preserveOriginalOrderOnLyricsMatch: Boolean = false
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) return@withContext Result.success(emptyList())

        try {
            var lastError: Throwable? = null
            val (strictSongs, topResults) = coroutineScope {
                val strictDeferred = async {
                    val primary = executeSearchWithFallbackCancellable(
                        query = cleanedQuery,
                        params = SEARCH_PARAMS_SONGS,
                        isStrictSongsFilter = true
                    )
                    if (primary.isNotEmpty()) {
                        primary
                    } else {
                        executeSearchWithFallbackCancellable(
                            query = cleanedQuery,
                            params = SEARCH_PARAMS_SONGS_ALT,
                            isStrictSongsFilter = true
                        )
                    }
                }
                val topResultDeferred = async {
                    executeSearchWithFallbackCancellable(
                        query = cleanedQuery,
                        params = null,
                        isStrictSongsFilter = false
                    )
                }
                val strictRes = runCatching { strictDeferred.await() }
                    .onFailure { if (it is CancellationException) throw it; lastError = it }
                    .getOrDefault(emptyList())
                val topRes = runCatching { topResultDeferred.await() }
                    .onFailure { if (it is CancellationException) throw it; lastError = lastError ?: it }
                    .getOrDefault(emptyList())
                strictRes to topRes
            }

            val merged = InnerTubeOfficialSearchParser.mergeAndRankOfficialTracks(
                query = cleanedQuery,
                strictSongsCandidates = strictSongs,
                topResultCandidates = topResults,
                limit = limit,
                preserveOriginalOrderOnLyricsMatch = preserveOriginalOrderOnLyricsMatch
            )
            if (merged.isEmpty() && lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(merged)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    /**
     * Búsqueda progresiva de canciones oficiales: emite resultados vía [onPartialResult] en cuanto
     * llega la primera respuesta (general con "Resultado principal" o filtro de canciones), y al
     * llegar la segunda agrega las nuevas sin reordenar lo que ya se muestra.
     */
    suspend fun searchOfficialSongsProgressive(
        query: String,
        limit: Int = 24,
        onPartialResult: (List<Track>) -> Unit
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) return@withContext Result.success(emptyList())

        try {
            val emitLock = Any()
            var emittedTracks: List<Track> = emptyList()
            val emittedIds = HashSet<String>(limit)
            var lastError: Throwable? = null

            fun publishIncremental(candidates: List<Track>) {
                if (candidates.isEmpty()) return
                val updated = synchronized(emitLock) {
                    var changed = false
                    val nextList = ArrayList<Track>(emittedTracks.size + candidates.size)
                    nextList.addAll(emittedTracks)
                    for (track in candidates) {
                        if (nextList.size >= limit) break
                        if (emittedIds.add(track.id)) {
                            nextList.add(track)
                            changed = true
                        }
                    }
                    if (!changed) null else nextList.also { emittedTracks = it }
                }
                if (updated != null) {
                    onPartialResult(updated)
                }
            }

            val (strictSongs, topResults) = coroutineScope {
                val strictDeferred = async {
                    val primary = executeSearchWithFallbackCancellable(
                        query = cleanedQuery,
                        params = SEARCH_PARAMS_SONGS,
                        isStrictSongsFilter = true
                    )
                    val resolved = if (primary.isNotEmpty()) {
                        primary
                    } else {
                        executeSearchWithFallbackCancellable(
                            query = cleanedQuery,
                            params = SEARCH_PARAMS_SONGS_ALT,
                            isStrictSongsFilter = true
                        )
                    }
                    if (resolved.isNotEmpty()) {
                        val merged = InnerTubeOfficialSearchParser.mergeAndRankOfficialTracks(
                            query = cleanedQuery,
                            strictSongsCandidates = resolved,
                            topResultCandidates = emptyList(),
                            limit = limit,
                            preserveOriginalOrderOnLyricsMatch = true
                        )
                        publishIncremental(merged)
                    }
                    resolved
                }
                val topResultDeferred = async {
                    val resolved = executeSearchWithFallbackCancellable(
                        query = cleanedQuery,
                        params = null,
                        isStrictSongsFilter = false
                    )
                    if (resolved.isNotEmpty()) {
                        val merged = InnerTubeOfficialSearchParser.mergeAndRankOfficialTracks(
                            query = cleanedQuery,
                            strictSongsCandidates = emptyList(),
                            topResultCandidates = resolved,
                            limit = limit,
                            preserveOriginalOrderOnLyricsMatch = true
                        )
                        publishIncremental(merged)
                    }
                    resolved
                }
                val strictRes = runCatching { strictDeferred.await() }
                    .onFailure { if (it is CancellationException) throw it; lastError = it }
                    .getOrDefault(emptyList())
                val topRes = runCatching { topResultDeferred.await() }
                    .onFailure { if (it is CancellationException) throw it; lastError = lastError ?: it }
                    .getOrDefault(emptyList())
                strictRes to topRes
            }

            val finalMerged = synchronized(emitLock) { emittedTracks }.ifEmpty {
                InnerTubeOfficialSearchParser.mergeAndRankOfficialTracks(
                    query = cleanedQuery,
                    strictSongsCandidates = strictSongs,
                    topResultCandidates = topResults,
                    limit = limit,
                    preserveOriginalOrderOnLyricsMatch = true
                )
            }
            if (finalMerged.isEmpty() && lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(finalMerged)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    /**
     * Consulta sugerencias en vivo en YouTube Music (`music/get_search_suggestions`) de forma
     * anónima y cancelable: hasta 4 textos, la mejor canción y hasta 2 artistas.
     */
    suspend fun fetchSearchSuggestions(
        input: String
    ): Result<SearchSuggestionsResult> = withContext(Dispatchers.IO) {
        val cleanedInput = input.trim()
        if (cleanedInput.isEmpty()) return@withContext Result.success(SearchSuggestionsResult())

        try {
            val (hl, gl) = resolveWebRemixLocale()
            val payloadJson = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", WEB_REMIX_CLIENT_NAME)
                        put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                        put("hl", hl)
                        put("gl", gl)
                    }
                }
                put("input", cleanedInput)
            }.toString()

            val request = buildWebRemixPostRequest(
                url = YT_MUSIC_SEARCH_SUGGESTIONS_URL,
                payloadJson = payloadJson,
                hl = hl,
                gl = gl,
                authenticated = false
            )

            val bodyText = suspendCancellableCoroutine<String> { continuation ->
                val call = searchOkHttpClient.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(e)
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { res ->
                            val text = try {
                                res.body.string()
                            } catch (e: Throwable) {
                                if (continuation.isActive) continuation.resumeWithException(e)
                                return
                            }
                            if (!continuation.isActive) return
                            if (!res.isSuccessful) {
                                continuation.resumeWithException(
                                    InnerTubeBrowseHttpException(
                                        statusCode = res.code,
                                        operation = "get_search_suggestions($cleanedInput)",
                                        authenticated = false
                                    )
                                )
                                return
                            }
                            continuation.resume(text)
                        }
                    }
                })
            }

            Result.success(
                InnerTubeOfficialSearchParser.parseSearchSuggestionsResponse(
                    rawJson = bodyText,
                    maxTexts = 5,
                    maxArtists = 0
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    data class SinglePassSearchOutcome(
        val rawCount: Int,
        val tracks: List<Track>
    )

    /**
     * Búsqueda rápida de una sola pasada (100% anónima, sin reintentos secuenciales) pensada para
     * carreras concurrentes de resolución en paralelo (techo máximo 3000 ms):
     * - `strictSongsOnly = true`: Nivel 1 (`MusicSong` / Topic, filtro oficial de canciones).
     * - `strictSongsOnly = false`: Nivel 2 (audio oficial / video musical oficial).
     */
    suspend fun searchTracksSinglePass(
        query: String,
        strictSongsOnly: Boolean,
        limit: Int = 10
    ): Result<SinglePassSearchOutcome> = withContext(Dispatchers.IO) {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) {
            return@withContext Result.success(SinglePassSearchOutcome(rawCount = 0, tracks = emptyList()))
        }
        val startNs = System.nanoTime()
        runCatching {
            val rawJson = executeWebRemixSearch(
                query = cleanedQuery,
                params = if (strictSongsOnly) SEARCH_PARAMS_SONGS else null,
                authenticated = false
            )
            val parsed = InnerTubeOfficialSearchParser.parseSearchResponse(
                rawJson = rawJson,
                isStrictSongsFilter = strictSongsOnly
            )
            val ranked = if (strictSongsOnly) {
                InnerTubeOfficialSearchParser.mergeAndRankOfficialTracks(
                    query = cleanedQuery,
                    strictSongsCandidates = parsed,
                    topResultCandidates = emptyList(),
                    limit = limit
                )
            } else {
                InnerTubeOfficialSearchParser.mergeAndRankOfficialTracks(
                    query = cleanedQuery,
                    strictSongsCandidates = emptyList(),
                    topResultCandidates = parsed,
                    limit = limit
                )
            }
            SinglePassSearchOutcome(rawCount = parsed.size, tracks = ranked)
        }.onFailure { err ->
            if (err is CancellationException) throw err
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            Log.w(
                "ZuneStreamDiag",
                "searchTracksSinglePass(strict=$strictSongsOnly) falló (${elapsedMs}ms): ${YouTubeMusicClient.summarizeStreamError(err)}"
            )
        }
    }

    /**
     * Consulta anónima (sin cuenta) a `youtubei/v1/search` con el filtro oficial de canciones
     * `EgWKAQIIAWoKEAMQBBAJEAoQBQ==` (respaldo a `SEARCH_PARAMS_SONGS` si vuelve vacío) para
     * enriquecer carátula cuadrada en alta resolución (`=w544-h544-l90-rj`) y metadatos oficiales.
     */
    suspend fun searchOfficialSongForEnrichment(
        query: String,
        limit: Int = 6
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) return@withContext Result.success(emptyList())
        runCatching {
            val primaryJson = executeWebRemixSearch(
                query = cleanedQuery,
                params = SEARCH_PARAMS_SONGS_ENRICH,
                authenticated = false
            )
            var parsed = InnerTubeOfficialSearchParser.parseSearchResponse(
                rawJson = primaryJson,
                isStrictSongsFilter = true
            )
            if (parsed.isEmpty()) {
                val fallbackJson = executeWebRemixSearch(
                    query = cleanedQuery,
                    params = SEARCH_PARAMS_SONGS,
                    authenticated = false
                )
                parsed = InnerTubeOfficialSearchParser.parseSearchResponse(
                    rawJson = fallbackJson,
                    isStrictSongsFilter = true
                )
            }
            InnerTubeOfficialSearchParser.mergeAndRankOfficialTracks(
                query = cleanedQuery,
                strictSongsCandidates = parsed,
                topResultCandidates = emptyList(),
                limit = limit
            )
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }
    }

    private suspend fun executeSearchWithFallbackCancellable(
        query: String,
        params: String?,
        isStrictSongsFilter: Boolean
    ): List<ParsedOfficialSearchTrack> {
        val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
        var lastError: Throwable? = null
        var anySucceeded = false
        for (useAuth in loginAttempts) {
            currentCoroutineContext().ensureActive()
            val parsed = try {
                val rawJson = executeWebRemixSearchCancellable(
                    query = query,
                    params = params,
                    authenticated = useAuth
                )
                anySucceeded = true
                InnerTubeOfficialSearchParser.parseSearchResponse(
                    rawJson = rawJson,
                    isStrictSongsFilter = isStrictSongsFilter
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                lastError = err
                null
            }
            if (!parsed.isNullOrEmpty()) {
                return parsed
            }
        }
        if (!anySucceeded && lastError != null) {
            throw lastError
        }
        return emptyList()
    }

    /**
     * Busca playlists oficiales destacadas y de la comunidad en YouTube Music (`WEB_REMIX`).
     */
    suspend fun searchPlaylists(
        query: String,
        limit: Int = 18
    ): Result<List<RemoteYouTubePlaylist>> = withContext(Dispatchers.IO) {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) return@withContext Result.success(emptyList())

        try {
            var lastError: Throwable? = null
            val (featured, community) = coroutineScope {
                val featuredDeferred = async {
                    executeRawSearchWithFallbackCancellable(cleanedQuery, SEARCH_PARAMS_FEATURED_PLAYLISTS) { raw ->
                        InnerTubeCategorySearchParser.parsePlaylistSearchResponse(raw, limit)
                    }
                }
                val communityDeferred = async {
                    executeRawSearchWithFallbackCancellable(cleanedQuery, SEARCH_PARAMS_PLAYLISTS) { raw ->
                        InnerTubeCategorySearchParser.parsePlaylistSearchResponse(raw, limit)
                    }
                }
                val feat = runCatching { featuredDeferred.await() }
                    .onFailure { if (it is CancellationException) throw it; lastError = it }
                    .getOrDefault(emptyList())
                val comm = runCatching { communityDeferred.await() }
                    .onFailure { if (it is CancellationException) throw it; lastError = lastError ?: it }
                    .getOrDefault(emptyList())
                feat to comm
            }

            val merged = LinkedHashMap<String, RemoteYouTubePlaylist>()
            (featured + community).forEach { playlist ->
                val key = playlist.browseId.removePrefix("VL").lowercase(Locale.ROOT)
                if (key.isNotBlank()) merged.putIfAbsent(key, playlist)
            }

            if (merged.isEmpty()) {
                val general = runCatching {
                    executeRawSearchWithFallbackCancellable(cleanedQuery, null) { raw ->
                        InnerTubeCategorySearchParser.parsePlaylistSearchResponse(raw, limit)
                    }
                }.onFailure {
                    if (it is CancellationException) throw it
                    lastError = lastError ?: it
                }.getOrDefault(emptyList())
                general.forEach { playlist ->
                    val key = playlist.browseId.removePrefix("VL").lowercase(Locale.ROOT)
                    if (key.isNotBlank()) merged.putIfAbsent(key, playlist)
                }
            }

            if (merged.isEmpty() && lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(merged.values.take(limit))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    /**
     * Busca perfiles oficiales de artistas en YouTube Music (`WEB_REMIX`).
     */
    suspend fun searchOfficialArtists(
        query: String,
        limit: Int = 18
    ): Result<List<RemoteSearchArtist>> = withContext(Dispatchers.IO) {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) return@withContext Result.success(emptyList())

        try {
            var lastError: Throwable? = null
            suspend fun runPass(params: String?): List<RemoteSearchArtist> {
                return try {
                    executeRawSearchWithFallbackCancellable(cleanedQuery, params) { raw ->
                        InnerTubeCategorySearchParser.parseArtistSearchResponse(raw, limit)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    lastError = lastError ?: err
                    emptyList()
                }
            }

            val strictArtists = runPass(SEARCH_PARAMS_ARTISTS)
                .ifEmpty { runPass(SEARCH_PARAMS_ARTISTS_ALT) }
                .ifEmpty { runPass(null) }

            if (strictArtists.isEmpty() && lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(strictArtists.take(limit))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    /**
     * Busca álbumes oficiales en YouTube Music (`WEB_REMIX`).
     */
    suspend fun searchAlbums(
        query: String,
        limit: Int = 15
    ): Result<List<RemoteArtistAlbum>> = withContext(Dispatchers.IO) {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) return@withContext Result.success(emptyList())

        try {
            var lastError: Throwable? = null
            suspend fun runPass(params: String?): List<RemoteArtistAlbum> {
                return try {
                    executeRawSearchWithFallbackCancellable(cleanedQuery, params) { raw ->
                        InnerTubeCategorySearchParser.parseAlbumSearchResponse(raw, limit)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    lastError = lastError ?: err
                    emptyList()
                }
            }

            val albums = runPass(SEARCH_PARAMS_ALBUMS)
                .ifEmpty { runPass(SEARCH_PARAMS_ALBUMS_ALT) }
                .ifEmpty { runPass(null) }

            if (albums.isEmpty() && lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(albums.distinctBy { it.browseId }.take(limit))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    /**
     * Busca programas de podcast oficiales en YouTube Music (`WEB_REMIX`).
     */
    suspend fun searchPodcastShows(
        query: String,
        limit: Int = 18
    ): Result<List<PodcastShow>> = withContext(Dispatchers.IO) {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) return@withContext Result.success(emptyList())

        try {
            var lastError: Throwable? = null
            suspend fun runPass(params: String?): List<PodcastShow> {
                return try {
                    executeRawSearchWithFallbackCancellable(cleanedQuery, params) { raw ->
                        InnerTubePodcastParser.parsePodcastShowsSearch(raw, limit)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    lastError = lastError ?: err
                    emptyList()
                }
            }

            val shows = runPass(SEARCH_PARAMS_PODCASTS)
                .ifEmpty { runPass(SEARCH_PARAMS_PODCASTS_ALT) }
                .ifEmpty { runPass(null) }

            if (shows.isEmpty() && lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(shows.distinctBy { it.browseId }.take(limit))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    /**
     * Busca episodios de podcast en YouTube Music (`WEB_REMIX`).
     */
    suspend fun searchPodcastEpisodes(
        query: String,
        limit: Int = 20
    ): Result<List<PodcastEpisode>> = withContext(Dispatchers.IO) {
        val cleanedQuery = query.trim()
        if (cleanedQuery.isEmpty()) return@withContext Result.success(emptyList())

        try {
            var lastError: Throwable? = null
            suspend fun runPass(params: String?): List<PodcastEpisode> {
                return try {
                    executeRawSearchWithFallbackCancellable(cleanedQuery, params) { raw ->
                        InnerTubePodcastParser.parsePodcastEpisodesSearch(raw, limit)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    lastError = lastError ?: err
                    emptyList()
                }
            }

            val episodes = runPass(SEARCH_PARAMS_EPISODES)
                .ifEmpty { runPass(SEARCH_PARAMS_EPISODES_ALT) }

            if (episodes.isEmpty() && lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(episodes.distinctBy { it.videoId }.take(limit))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    /**
     * Obtiene sugerencias reales de podcasts desde `FEmusic_podcasts` de YouTube Music.
     * Si el endpoint no devuelve secciones, retorna lista vacía sin fabricar datos.
     */
    suspend fun fetchPodcastHomeSections(): Result<List<PodcastHomeSection>> = withContext(Dispatchers.IO) {
        try {
            val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
            var lastError: Throwable? = null
            for (useAuth in loginAttempts) {
                currentCoroutineContext().ensureActive()
                val raw = try {
                    executeWebRemixBrowse(
                        browseId = BROWSE_PODCASTS,
                        params = null,
                        authenticated = useAuth
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    lastError = err
                    null
                }
                if (!raw.isNullOrBlank()) {
                    val sections = InnerTubePodcastParser.parsePodcastHomeSections(raw)
                    if (sections.isNotEmpty()) {
                        return@withContext Result.success(sections)
                    }
                }
            }
            if (lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(emptyList())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    /**
     * Obtiene los metadatos y episodios de un programa de podcast desde YouTube Music.
     */
    suspend fun fetchPodcastShowDetail(
        fallbackShow: PodcastShow
    ): Result<Pair<PodcastShow, List<PodcastEpisode>>> = withContext(Dispatchers.IO) {
        val rawBrowseId = fallbackShow.browseId.trim()
        if (rawBrowseId.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("ID de podcast vacío"))
        }
        val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
        val candidateIds = buildList {
            add(rawBrowseId)
            if (rawBrowseId.startsWith("VL")) add(rawBrowseId.removePrefix("VL"))
        }.distinct()

        try {
            var lastError: Throwable? = null
            for (browseId in candidateIds) {
                for (useAuth in loginAttempts) {
                    currentCoroutineContext().ensureActive()
                    val raw = try {
                        executeWebRemixBrowse(
                            browseId = browseId,
                            params = null,
                            authenticated = useAuth
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (err: Throwable) {
                        lastError = err
                        null
                    }
                    if (!raw.isNullOrBlank()) {
                        val detail = InnerTubePodcastParser.parsePodcastShowDetail(raw, fallbackShow)
                        if (detail.second.isNotEmpty() || detail.first.description.isNotBlank()) {
                            return@withContext Result.success(detail)
                        }
                    }
                }
            }
            if (lastError != null) {
                Result.failure(lastError!!)
            } else {
                Result.success(fallbackShow to emptyList())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    /**
     * Obtiene playlists y álbumes en tendencia desde `FEmusic_charts` (con respaldo a `FEmusic_explore`).
     */
    suspend fun fetchChartPlaylistsAndAlbums(
        limit: Int = 20
    ): Result<Pair<List<RemoteYouTubePlaylist>, List<RemoteArtistAlbum>>> = withContext(Dispatchers.IO) {
        runCatching {
            val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
            val playlists = LinkedHashMap<String, RemoteYouTubePlaylist>()
            val albums = LinkedHashMap<String, RemoteArtistAlbum>()

            for (browseId in listOf(BROWSE_CHARTS, BROWSE_EXPLORE)) {
                var rawJson: String? = null
                for (useAuth in loginAttempts) {
                    val candidate = runCatching {
                        executeWebRemixBrowse(
                            browseId = browseId,
                            params = null,
                            authenticated = useAuth
                        )
                    }.getOrNull()
                    if (!candidate.isNullOrBlank()) {
                        rawJson = candidate
                        break
                    }
                }
                if (!rawJson.isNullOrBlank()) {
                    if (playlists.size < limit) {
                        InnerTubeLibraryParser.parsePlaylistsBrowseResponse(rawJson).forEach { pl ->
                            if (playlists.size < limit) {
                                playlists.putIfAbsent(pl.browseId, pl)
                            }
                        }
                    }
                    if (albums.size < limit) {
                        InnerTubeCategorySearchParser.parseAlbumSearchResponse(rawJson, limit).forEach { album ->
                            if (albums.size < limit) {
                                albums.putIfAbsent(album.browseId, album)
                            }
                        }
                    }
                }
                if (playlists.isNotEmpty() && albums.isNotEmpty()) break
            }

            playlists.values.take(limit) to albums.values.take(limit)
        }
    }

    /**
     * Obtiene el perfil completo de un artista (`browse(UC...)`) con cabecera/banner,
     * canciones populares, álbumes, artistas relacionados y playlists. Si no se dispone
     * de un `browseId` oficial (`UC...`), lo resuelve automáticamente por nombre mediante
     * `searchOfficialArtists`.
     */
    suspend fun fetchArtistDetail(
        browseId: String,
        fallbackName: String,
        fallbackSubtitle: String = "",
        fallbackAvatarUrl: String? = null,
        maxTracks: Int = 25
    ): Result<RemoteArtistDetail> = withContext(Dispatchers.IO) {
        runCatching {
            var cleanBrowseId = browseId.trim()
            var resolvedFallbackAvatar = fallbackAvatarUrl
            var resolvedFallbackSubtitle = fallbackSubtitle

            // Si el artista viene de Home/Local sin browseId UC..., resolver canal oficial primero
            if (!cleanBrowseId.startsWith("UC") && fallbackName.isNotBlank()) {
                val matchedArtist = searchOfficialArtists(query = fallbackName, limit = 5)
                    .getOrDefault(emptyList())
                    .let { candidates ->
                        candidates.firstOrNull {
                            it.browseId.startsWith("UC") &&
                                it.name.equals(fallbackName.trim(), ignoreCase = true)
                        } ?: candidates.firstOrNull { it.browseId.startsWith("UC") }
                    }
                if (matchedArtist != null) {
                    cleanBrowseId = matchedArtist.browseId
                    if (resolvedFallbackAvatar.isNullOrBlank()) {
                        resolvedFallbackAvatar = matchedArtist.avatarUrl
                    }
                    if (resolvedFallbackSubtitle.isBlank() && matchedArtist.subtitle.isNotBlank()) {
                        resolvedFallbackSubtitle = matchedArtist.subtitle
                    }
                }
            }

            var detail: RemoteArtistDetail? = null

            if (cleanBrowseId.startsWith("UC")) {
                val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
                for (useAuth in loginAttempts) {
                    val parsed = runCatching {
                        val rawJson = executeWebRemixBrowse(
                            browseId = cleanBrowseId,
                            params = null,
                            authenticated = useAuth
                        )
                        InnerTubeCategorySearchParser.parseArtistDetailResponse(
                            rawJson = rawJson,
                            browseId = cleanBrowseId,
                            fallbackName = fallbackName,
                            fallbackSubtitle = resolvedFallbackSubtitle,
                            fallbackAvatarUrl = resolvedFallbackAvatar,
                            maxTracks = maxTracks
                        )
                    }.getOrNull()
                    if (
                        parsed != null && (
                            parsed.topTracks.isNotEmpty() ||
                                parsed.albums.isNotEmpty() ||
                                parsed.relatedArtists.isNotEmpty() ||
                                parsed.playlists.isNotEmpty()
                            )
                    ) {
                        detail = parsed
                        break
                    }
                }
            }

            val base = detail ?: RemoteArtistDetail(
                browseId = cleanBrowseId,
                name = fallbackName,
                subtitle = resolvedFallbackSubtitle.ifBlank { "Artista" },
                avatarUrl = resolvedFallbackAvatar,
                heroBannerUrl = resolvedFallbackAvatar,
                topTracks = emptyList(),
                albums = emptyList(),
                relatedArtists = emptyList(),
                playlists = emptyList()
            )

            val mergedTracks = if (base.topTracks.size >= 8) {
                base.topTracks
            } else {
                val searchedSongs = searchOfficialSongs(query = base.name, limit = maxTracks)
                    .getOrDefault(emptyList())
                (base.topTracks + searchedSongs)
                    .distinctBy { it.videoId ?: it.id }
                    .take(maxTracks)
            }

            val resolvedArtwork = base.avatarUrl
                ?: mergedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri

            base.copy(
                avatarUrl = resolvedArtwork,
                heroBannerUrl = base.heroBannerUrl ?: resolvedArtwork,
                topTracks = mergedTracks
            )
        }
    }

    private suspend fun <T> executeRawSearchWithFallbackCancellable(
        query: String,
        params: String?,
        parser: (String) -> List<T>
    ): List<T> {
        val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
        var lastError: Throwable? = null
        var anySucceeded = false
        for (useAuth in loginAttempts) {
            currentCoroutineContext().ensureActive()
            val parsed = try {
                val rawJson = executeWebRemixSearchCancellable(
                    query = query,
                    params = params,
                    authenticated = useAuth
                )
                anySucceeded = true
                parser(rawJson)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                lastError = err
                null
            }
            if (!parsed.isNullOrEmpty()) {
                return parsed
            }
        }
        if (!anySucceeded && lastError != null) {
            throw lastError
        }
        return emptyList()
    }

    private suspend fun executeWebRemixSearchCancellable(
        query: String,
        params: String?,
        authenticated: Boolean
    ): String {
        val (hl, gl) = resolveWebRemixLocale()
        val cleanParams = params?.trim()?.takeIf { it.isNotEmpty() }
        val payloadJson = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", WEB_REMIX_CLIENT_NAME)
                    put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                    put("hl", hl)
                    put("gl", gl)
                    if (authenticated) {
                        val visitor = syncedVisitorData.trim()
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    }
                }
            }
            put("query", query)
            if (cleanParams != null) {
                put("params", cleanParams)
            }
        }.toString()

        val operationName = "search($query)"
        val request = buildWebRemixPostRequest(
            url = YT_MUSIC_SEARCH_URL,
            payloadJson = payloadJson,
            hl = hl,
            gl = gl,
            authenticated = authenticated
        )

        return suspendCancellableCoroutine { continuation ->
            val call = searchOkHttpClient.newCall(request)
            continuation.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        val bodyText = try {
                            res.body.string()
                        } catch (e: Throwable) {
                            if (continuation.isActive) continuation.resumeWithException(e)
                            return
                        }
                        if (!continuation.isActive) return
                        if (!res.isSuccessful) {
                            continuation.resumeWithException(
                                InnerTubeBrowseHttpException(
                                    statusCode = res.code,
                                    operation = operationName,
                                    authenticated = authenticated
                                )
                            )
                            return
                        }
                        if (bodyText.isBlank()) {
                            continuation.resumeWithException(
                                IllegalStateException("Respuesta vacía de YouTube Music en $operationName")
                            )
                            return
                        }
                        continuation.resume(bodyText)
                    }
                }
            })
        }
    }

    /**
     * Ejecuta una petición InnerTube `search` directa sobre `music.youtube.com/youtubei/v1/search`
     * con `context.client` en `WEB_REMIX`, aplicando el filtro oficial de canciones cuando `params`
     * está presente y omitiéndolo por completo cuando es nulo o vacío.
     */
    private fun executeWebRemixSearch(
        query: String,
        params: String?,
        authenticated: Boolean
    ): String {
        val (hl, gl) = resolveWebRemixLocale()
        val cleanParams = params?.trim()?.takeIf { it.isNotEmpty() }
        val payloadJson = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", WEB_REMIX_CLIENT_NAME)
                    put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                    put("hl", hl)
                    put("gl", gl)
                    if (authenticated) {
                        val visitor = syncedVisitorData.trim()
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    }
                }
            }
            put("query", query)
            if (cleanParams != null) {
                put("params", cleanParams)
            }
        }.toString()

        return executeWebRemixPost(
            url = YT_MUSIC_SEARCH_URL,
            payloadJson = payloadJson,
            hl = hl,
            gl = gl,
            authenticated = authenticated,
            operationName = "search($query)"
        )
    }

    /**
     * Obtiene los éxitos musicales y "Top Tracks" populares correspondientes a la región del usuario
     * (`gl` / `hl` del dispositivo) desde YouTube Music (`WEB_REMIX`):
     * 1. Consulta el endpoint oficial de listas de éxitos `FEmusic_charts` (directo + playlist Top Songs regional).
     * 2. Complementa con tendencias regionales en `FEmusic_explore` si faltan pistas.
     * 3. Como respaldo final, busca canciones oficiales populares de la región (`Top 50 <País>`).
     * Incluye respaldo automático anónimo ante HTTP 500/401/403 sin alterar la sesión del usuario.
     */
    suspend fun fetchRegionalTopTracks(
        limit: Int = 24
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            val collected = LinkedHashMap<String, Track>()
            val (hl, gl) = resolveWebRemixLocale()
            val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)

            // 1. Endpoint oficial de listas de éxitos regionales: FEmusic_charts
            var chartsRawJson: String? = null
            for (useAuth in loginAttempts) {
                val raw = runCatching {
                    executeWebRemixBrowse(
                        browseId = BROWSE_CHARTS,
                        params = null,
                        authenticated = useAuth
                    )
                }.getOrNull()
                if (!raw.isNullOrBlank()) {
                    chartsRawJson = raw
                    break
                }
            }

            if (!chartsRawJson.isNullOrBlank()) {
                val directTracks = InnerTubeLibraryParser.parseTracksFromBrowseResponse(
                    rawJson = chartsRawJson,
                    fallbackAlbum = "Éxitos $gl"
                )
                directTracks.forEach { track ->
                    if (collected.size < limit && isValidIndividualTrack(track)) {
                        collected.putIfAbsent(track.id, track)
                    }
                }

                // Si FEmusic_charts expone playlists de "Top 100 / Canciones más escuchadas", extraer sus pistas
                if (collected.size < limit) {
                    val chartPlaylists = InnerTubeLibraryParser.parsePlaylistsBrowseResponse(chartsRawJson)
                    val prioritizedChartPlaylist = chartPlaylists.firstOrNull { playlist ->
                        val titleLower = playlist.title.lowercase(Locale.ROOT)
                        "top" in titleLower ||
                            "canciones" in titleLower ||
                            "songs" in titleLower ||
                            "éxitos" in titleLower ||
                            "exitos" in titleLower ||
                            "trending" in titleLower ||
                            "tendencias" in titleLower
                    } ?: chartPlaylists.firstOrNull()

                    if (prioritizedChartPlaylist != null) {
                        val chartDetail = fetchCuratedPlaylistDetail(
                            browseId = prioritizedChartPlaylist.browseId,
                            fallbackTitle = prioritizedChartPlaylist.title,
                            maxTracks = limit
                        ).getOrNull()
                        chartDetail?.tracks.orEmpty().forEach { track ->
                            if (collected.size < limit && isValidIndividualTrack(track)) {
                                collected.putIfAbsent(track.id, track)
                            }
                        }
                    }
                }
            }

            // 2. Respaldo regional desde FEmusic_explore (tendencias y canciones del momento para `gl`)
            if (collected.size < limit) {
                for (useAuth in loginAttempts) {
                    val exploreRaw = runCatching {
                        executeWebRemixBrowse(
                            browseId = BROWSE_EXPLORE,
                            params = null,
                            authenticated = useAuth
                        )
                    }.getOrNull()
                    if (!exploreRaw.isNullOrBlank()) {
                        val exploreTracks = InnerTubeLibraryParser.parseTracksFromBrowseResponse(
                            rawJson = exploreRaw,
                            fallbackAlbum = "Tendencias $gl"
                        )
                        exploreTracks.forEach { track ->
                            if (collected.size < limit && isValidIndividualTrack(track)) {
                                collected.putIfAbsent(track.id, track)
                            }
                        }
                        if (collected.size >= limit) break
                    }
                }
            }

            // 3. Respaldo garantizado: búsqueda oficial de éxitos de la región del dispositivo
            if (collected.size < 9) {
                val countryDisplay = Locale("", gl)
                    .getDisplayCountry(Locale.getDefault())
                    .takeIf { it.isNotBlank() && !it.equals(gl, ignoreCase = true) }
                    ?: gl
                val regionalQuery = if (hl == "es") {
                    "Top 50 éxitos $countryDisplay"
                } else {
                    "Top 50 songs $countryDisplay"
                }
                val searched = searchOfficialSongs(query = regionalQuery, limit = limit)
                    .getOrDefault(emptyList())
                searched.forEach { track ->
                    if (collected.size < limit && isValidIndividualTrack(track)) {
                        collected.putIfAbsent(track.id, track)
                    }
                }
            }

            collected.values.take(limit)
        }
    }

    private fun isValidIndividualTrack(track: Track): Boolean {
        if (track.title.isBlank()) return false
        val normalizedTitle = track.title.trim().lowercase(Locale.ROOT)
        if (normalizedTitle == "tus me gusta" ||
            normalizedTitle == "tus \"me gusta\"" ||
            normalizedTitle == "música que me gusta" ||
            normalizedTitle == "musica que me gusta" ||
            normalizedTitle == "liked songs" ||
            normalizedTitle == "liked music"
        ) {
            return false
        }
        return !track.videoId.isNullOrBlank() || track.mediaUri.isNotBlank()
    }

    /**
     * Ejecuta una petición InnerTube `browse` directa sobre `music.youtube.com/youtubei/v1/browse`
     * con `context.client` configurado en `WEB_REMIX` y un `clientVersion` vigente:
     * - Omite por completo la clave `params` del JSON cuando es nula o está vacía.
     * - Cuando `authenticated = false` envía una petición 100% anónima sin `Cookie`, sin
     *   `Authorization` y sin modificar ni limpiar la sesión autenticada del usuario.
     */
    private fun executeWebRemixBrowse(
        browseId: String,
        params: String?,
        authenticated: Boolean
    ): String {
        val (hl, gl) = resolveWebRemixLocale()
        val cleanParams = params?.trim()?.takeIf { it.isNotEmpty() }
        val payloadJson = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", WEB_REMIX_CLIENT_NAME)
                    put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                    put("hl", hl)
                    put("gl", gl)
                    if (authenticated) {
                        val visitor = syncedVisitorData.trim()
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    }
                }
            }
            put("browseId", browseId)
            if (cleanParams != null) {
                put("params", cleanParams)
            }
        }.toString()

        return executeWebRemixPost(
            url = YT_MUSIC_BROWSE_URL,
            payloadJson = payloadJson,
            hl = hl,
            gl = gl,
            authenticated = authenticated,
            operationName = "browse($browseId)"
        )
    }

    /**
     * Ejecuta una petición InnerTube `next` directa para resolver pistas de mezclas dinámicas
     * (`RDCLAK` / `RDAMPL`) respetando el mismo modo autenticado/anónimo sin afectar la sesión.
     */
    private fun executeWebRemixNext(
        playlistId: String,
        authenticated: Boolean
    ): String {
        val (hl, gl) = resolveWebRemixLocale()
        val payloadJson = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", WEB_REMIX_CLIENT_NAME)
                    put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                    put("hl", hl)
                    put("gl", gl)
                    if (authenticated) {
                        val visitor = syncedVisitorData.trim()
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    }
                }
            }
            put("playlistId", playlistId)
            put("isAudioOnly", true)
        }.toString()

        return executeWebRemixPost(
            url = YT_MUSIC_NEXT_URL,
            payloadJson = payloadJson,
            hl = hl,
            gl = gl,
            authenticated = authenticated,
            operationName = "next($playlistId)"
        )
    }

    /**
     * Obtiene una cola de radio relacionada (`RDAMVM<videoId>`) desde InnerTube `/next`
     * para la acción contextual **Iniciar radio** en modo Online.
     */
    suspend fun fetchSongRadioTracks(
        videoId: String,
        limit: Int = 25
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return@withContext Result.success(emptyList())
        runCatching {
            val hasAuth = syncedCookie.isNotBlank()
            val (hl, gl) = resolveWebRemixLocale()
            val payloadJson = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", WEB_REMIX_CLIENT_NAME)
                        put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                        put("hl", hl)
                        put("gl", gl)
                        val visitor = syncedVisitorData.trim()
                        if (visitor.isNotBlank()) {
                            put("visitorData", visitor)
                        }
                    }
                }
                put("videoId", cleanId)
                put("playlistId", "RDAMVM$cleanId")
                put("isAudioOnly", true)
            }.toString()

            val rawNext = executeWebRemixPost(
                url = YT_MUSIC_NEXT_URL,
                payloadJson = payloadJson,
                hl = hl,
                gl = gl,
                authenticated = hasAuth,
                operationName = "radio($cleanId)"
            )
            InnerTubeLibraryParser.parseTracksFromBrowseResponse(rawNext)
                .distinctBy { it.id }
                .take(limit)
        }
    }

    private fun executeWebRemixPost(
        url: String,
        payloadJson: String,
        hl: String,
        gl: String,
        authenticated: Boolean,
        operationName: String
    ): String {
        val request = buildWebRemixPostRequest(
            url = url,
            payloadJson = payloadJson,
            hl = hl,
            gl = gl,
            authenticated = authenticated
        )

        sharedOkHttpClient.newCall(request).execute().use { response ->
            val bodyText = response.body.string()
            if (!response.isSuccessful) {
                throw InnerTubeBrowseHttpException(
                    statusCode = response.code,
                    operation = operationName,
                    authenticated = authenticated
                )
            }
            if (bodyText.isBlank()) {
                error("Respuesta vacía de YouTube Music en $operationName")
            }
            return bodyText
        }
    }

    private fun buildWebRemixPostRequest(
        url: String,
        payloadJson: String,
        hl: String,
        gl: String,
        authenticated: Boolean
    ): Request {
        val requestBuilder = Request.Builder()
            .url(url)
            .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", WEB_REMIX_USER_AGENT)
            .header("Accept", "*/*")
            .header("Accept-Language", "$hl-$gl,$hl;q=0.9,en;q=0.8")
            .header("Content-Type", "application/json")
            .header("Origin", YT_MUSIC_ORIGIN)
            .header("Referer", "$YT_MUSIC_ORIGIN/")
            .header("X-YouTube-Client-Name", WEB_REMIX_CLIENT_ID)
            .header("X-YouTube-Client-Version", WEB_REMIX_CLIENT_VERSION)

        if (authenticated) {
            val cookies = syncedCookie.trim()
            val sapisid = resolveActiveSapisid(cookies)
            if (cookies.isNotBlank()) {
                requestBuilder.header("Cookie", cookies)
            }
            requestBuilder.header("X-Origin", YT_MUSIC_ORIGIN)
            if (sapisid.isNotBlank()) {
                buildSapisidHash(sapisid, YT_MUSIC_ORIGIN)?.let { authHeader ->
                    requestBuilder.header("Authorization", authHeader)
                    requestBuilder.header("X-Goog-AuthUser", "0")
                }
            }
            val visitor = syncedVisitorData.trim()
            if (visitor.isNotBlank()) {
                requestBuilder.header("X-Goog-Visitor-Id", visitor)
            }
        }
        return requestBuilder.build()
    }

    private fun resolveWebRemixLocale(): Pair<String, String> {
        val deviceLocale = Locale.getDefault()
        val hl = deviceLocale.language
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.length == 2 && it.all(Char::isLetter) }
            ?: "es"
        val gl = deviceLocale.country
            ?.uppercase(Locale.ROOT)
            ?.takeIf { it.length == 2 && it.all(Char::isLetter) }
            ?: "US"
        return hl to gl
    }

    private fun isServerOrAuthConflictError(error: Throwable): Boolean {
        return when (error) {
            is InnerTubeBrowseHttpException -> error.statusCode >= 500 || error.statusCode == 401 || error.statusCode == 403
            else -> error.message?.contains("500") == true
        }
    }

    private class InnerTubeBrowseHttpException(
        val statusCode: Int,
        val operation: String,
        val authenticated: Boolean
    ) : IllegalStateException(
        "$operation falló con HTTP $statusCode (${if (authenticated) "autenticado" else "anónimo"})"
    )

    private suspend fun fetchPlaylistTracksInternal(
        playlistBrowseId: String,
        fallbackAlbum: String,
        maxTracks: Int
    ): List<Track> {
        return runCatching {
            val response = innerTube.browse(
                client = YouTubeClient.WEB_REMIX,
                browseId = playlistBrowseId,
                setLogin = true
            )
            if (!response.status.isSuccess()) return@runCatching emptyList()
            InnerTubeLibraryParser.parseTracksFromBrowseResponse(
                rawJson = response.bodyAsText(),
                fallbackAlbum = fallbackAlbum
            ).take(maxTracks)
        }.getOrDefault(emptyList())
    }

    /**
     * Resuelve dinámicamente el stream de audio directo para [videoId] utilizando InnerTubeX:
     * 1. **Siempre anónimo primero (`anonymousExtractor`)**: omite deliberadamente cookies,
     *    `Authorization` (`SAPISIDHASH`) y `X-Goog-AuthUser` en `/player`, usando `visitorData`
     *    limpio y timeouts estrictos (4.5s / 5s).
     * 2. **Último recurso autenticado**: solo adjunta credenciales de sesión en `/player` si la
     *    pista falla explícitamente por restricción de edad o contenido privado y existe sesión.
     */
    suspend fun extractDirectAudioStream(
        videoId: String,
        preferOpus: Boolean = true,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH,
        forceAlternateFormat: Boolean = false
    ): Result<ResolvedAudioStream> = withContext(Dispatchers.IO) {
        try {
            ensureAnonymousVisitorData()

            val qualityPlan = buildQualityPlan(
                preferOpus = preferOpus,
                qualityPreset = qualityPreset,
                forceAlternateFormat = forceAlternateFormat
            )
            val baseHints = ContentHints().withStreamCapabilities(
                allowSabr = false,
                allowHls = true,
                allowBoundedRange = true,
                allowProgressive = true
            )

            // 1. Extracción primaria 100% anónima (rápida, sin cookies ni SAPISIDHASH)
            val anonymousResult = runExtractionAttempts(
                targetExtractor = anonymousExtractor,
                videoId = videoId,
                qualityPlan = qualityPlan,
                baseHints = baseHints,
                includeSessionAuth = false
            )
            anonymousResult.getOrNull()?.let { return@withContext Result.success(it) }

            val anonymousError = anonymousResult.exceptionOrNull()
            if (anonymousError is CancellationException) throw anonymousError

            // 2. Último recurso: adjunta credenciales si falla por edad/privado o pista no disponible anónimamente
            if (hasAuthenticatedSession() && shouldRetryWithAuthenticatedSession(anonymousError)) {
                ensureVisitorData()
                val authFallbackResult = runExtractionAttempts(
                    targetExtractor = extractor,
                    videoId = videoId,
                    qualityPlan = qualityPlan,
                    baseHints = baseHints,
                    includeSessionAuth = true
                )
                authFallbackResult.getOrNull()?.let { return@withContext Result.success(it) }
                val authError = authFallbackResult.exceptionOrNull()
                if (authError is CancellationException) throw authError
                return@withContext Result.failure(
                    authError ?: anonymousError
                        ?: IllegalStateException("InnerTubeX no pudo resolver un stream reproducible para $videoId")
                )
            }

            Result.failure(
                anonymousError
                    ?: IllegalStateException("InnerTubeX no pudo resolver un stream reproducible para $videoId")
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private suspend fun runExtractionAttempts(
        targetExtractor: InnerTubeExtractor,
        videoId: String,
        qualityPlan: List<AudioQuality>,
        baseHints: ContentHints,
        includeSessionAuth: Boolean
    ): Result<ResolvedAudioStream> {
        val excludedProfiles = LinkedHashSet<String>()
        var lastError: Throwable? = null

        for (attempt in 0 until MAX_EXTRACTION_ATTEMPTS) {
            currentCoroutineContext().ensureActive()
            val targetQuality = qualityPlan[attempt.coerceAtMost(qualityPlan.lastIndex)]
            val extracted = try {
                withTimeoutOrNull(PLAYER_CALL_TIMEOUT_MS + 500L) {
                    targetExtractor.extract(
                        videoId,
                        baseHints,
                        excludedProfiles.toSet(),
                        targetQuality
                    )
                } ?: run {
                    lastError = IllegalStateException(
                        "Timeout (${PLAYER_CALL_TIMEOUT_MS}ms) extrayendo stream de $videoId"
                    )
                    continue
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                if (!includeSessionAuth && shouldRetryWithAuthenticatedSession(t)) {
                    // Evita desperdiciar intentos anónimos idénticos cuando la pista no está disponible anónimamente
                    break
                }
                continue
            }

            val streamUrl = extracted.audioUrl.trim()
            if (streamUrl.isBlank()) {
                extracted.profileId?.takeIf { it.isNotBlank() }?.let { excludedProfiles += it }
                continue
            }

            val effectiveHeaders = buildFinalHeadersForExtractedStream(
                extracted = extracted,
                streamUrl = streamUrl,
                includeSessionAuth = includeSessionAuth
            )

            // Comprueba de forma cancelable que la URL y encabezados entreguen audio real sin 403/410
            val probeOk = probeStreamUrl(
                url = streamUrl,
                headers = effectiveHeaders,
                isHls = isHlsStream(streamUrl, extracted.mimeType)
            )

            if (probeOk) {
                val resolved = mapToResolvedAudioStream(
                    videoId = videoId,
                    extracted = extracted,
                    effectiveHeaders = effectiveHeaders
                )
                registerResolvedHeaders(
                    videoId = videoId,
                    streamUrl = resolved.streamUrl,
                    headers = effectiveHeaders
                )
                return Result.success(resolved)
            }

            // Cliente bloqueado o URL no alcanzable -> excluir este perfil y rotar al siguiente
            val profile = extracted.profileId?.takeIf { it.isNotBlank() }
            if (profile != null) {
                excludedProfiles += profile
            }
            lastError = IllegalStateException(
                "Stream candidato rechazado en sonda HTTP (cliente=${extracted.clientName})"
            )
        }

        return Result.failure(
            lastError
                ?: IllegalStateException("InnerTubeX no pudo resolver un stream reproducible para $videoId")
        )
    }

    private fun shouldRetryWithAuthenticatedSession(error: Throwable?): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 5) {
            val message = current.message?.lowercase(Locale.ROOT).orEmpty()
            if (message.isNotBlank() && AUTH_FALLBACK_MARKERS.any { marker -> marker in message }) {
                return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    /**
     * Registra en memoria las cabeceras exactas asociadas a una URL de reproducción resuelta para
     * que cualquier petición (o redirección) de `OkHttpDataSource` conserve autenticación y UA.
     */
    fun registerResolvedHeaders(
        videoId: String?,
        streamUrl: String,
        headers: Map<String, String>
    ) {
        if (headers.isEmpty()) return
        val snapshot = LinkedHashMap(headers)
        if (!videoId.isNullOrBlank()) {
            headersByVideoId[videoId] = snapshot
        }
        val urlKey = computeUrlLookupKey(streamUrl)
        val trackedKeys = if (!videoId.isNullOrBlank()) {
            urlKeysByVideoId.computeIfAbsent(videoId) { ConcurrentHashMap.newKeySet() }
        } else {
            null
        }
        if (urlKey.isNotBlank()) {
            if (headersByUrlKey.size >= MAX_HEADER_CACHE_ENTRIES) {
                headersByUrlKey.clear()
                urlKeysByVideoId.clear()
            }
            headersByUrlKey[urlKey] = snapshot
            trackedKeys?.add(urlKey)
        }
        headersByUrlKey[streamUrl] = snapshot
        trackedKeys?.add(streamUrl)
    }

    /**
     * Busca las cabeceras exactas emitidas por InnerTubeX para una URL o `videoId` dado.
     * Si [includeSessionAuth] es `false`, elimina cualquier credencial de sesión almacenada
     * previamente (por ejemplo tras un respaldo puntual por restricción de edad).
     */
    fun lookupResolvedHeaders(
        url: String,
        videoId: String? = null,
        includeSessionAuth: Boolean = false
    ): Map<String, String>? {
        val raw = headersByUrlKey[url]
            ?: computeUrlLookupKey(url).takeIf { it.isNotBlank() }?.let { headersByUrlKey[it] }
            ?: videoId?.takeIf { it.isNotBlank() }?.let { headersByVideoId[it] }
            ?: return null
        if (includeSessionAuth) return raw
        return LinkedHashMap(raw).also(::stripSessionAuthHeaders)
    }

    fun clearCachedHeadersForVideo(videoId: String) {
        headersByVideoId.remove(videoId)
        urlKeysByVideoId.remove(videoId)?.forEach { key ->
            headersByUrlKey.remove(key)
        }
    }

    /**
     * Descarta todo `visitorData` y las cabeceras de streams cacheadas (conservando cookies de
     * sesión autenticadas) para forzar enlaces completamente nuevos al recuperar la conexión.
     */
    fun invalidateVisitorDataAndAllHeaders() {
        anonymousVisitorData = ""
        syncedVisitorData = ""
        runCatching { anonymousInnerTube.visitorData = null }
        runCatching { innerTube.visitorData = null }
        headersByUrlKey.clear()
        headersByVideoId.clear()
        urlKeysByVideoId.clear()
    }

    private fun stripSessionAuthHeaders(headers: MutableMap<String, String>) {
        headers.keys.removeAll { key ->
            key.equals("Cookie", ignoreCase = true) ||
                key.equals("Authorization", ignoreCase = true) ||
                key.equals("X-Goog-AuthUser", ignoreCase = true) ||
                key.equals("X-Origin", ignoreCase = true)
        }
    }

    private suspend fun ensureAnonymousVisitorData(): String {
        if (anonymousVisitorData.isNotBlank()) return anonymousVisitorData
        return anonymousVisitorMutex.withLock {
            if (anonymousVisitorData.isNotBlank()) return@withLock anonymousVisitorData
            val existing = anonymousInnerTube.visitorData?.trim().orEmpty()
            if (existing.isNotBlank()) {
                anonymousVisitorData = existing
                return@withLock existing
            }
            val fetched = withTimeoutOrNull(PLAYER_CALL_TIMEOUT_MS) {
                runCatching {
                    anonymousInnerTube.fetchFreshVisitorData()
                }.getOrNull()?.trim().orEmpty()
            }.orEmpty()
            if (fetched.isNotBlank()) {
                anonymousVisitorData = fetched
                anonymousInnerTube.visitorData = fetched
            }
            anonymousVisitorData
        }
    }

    private suspend fun ensureVisitorData(): String {
        if (syncedVisitorData.isNotBlank()) return syncedVisitorData
        return visitorMutex.withLock {
            if (syncedVisitorData.isNotBlank()) return@withLock syncedVisitorData
            val existing = innerTube.visitorData?.trim().orEmpty()
            if (existing.isNotBlank()) {
                syncedVisitorData = existing
                return@withLock existing
            }
            val fetched = withTimeoutOrNull(PLAYER_CALL_TIMEOUT_MS) {
                runCatching {
                    innerTube.fetchFreshVisitorData()
                }.getOrNull()?.trim().orEmpty()
            }.orEmpty()
            if (fetched.isNotBlank()) {
                syncedVisitorData = fetched
                innerTube.visitorData = fetched
            }
            syncedVisitorData
        }
    }

    private fun buildQualityPlan(
        preferOpus: Boolean,
        qualityPreset: AudioQualityPreset,
        forceAlternateFormat: Boolean
    ): List<AudioQuality> {
        if (forceAlternateFormat) {
            return when (qualityPreset) {
                AudioQualityPreset.LOW -> listOf(AudioQuality.MP4, AudioQuality.LOW, AudioQuality.AUTO)
                AudioQualityPreset.NORMAL -> listOf(AudioQuality.AUTO, AudioQuality.MP4, AudioQuality.LOW)
                AudioQualityPreset.HIGH -> if (preferOpus) {
                    listOf(AudioQuality.MP4, AudioQuality.AUTO, AudioQuality.HIGH)
                } else {
                    listOf(AudioQuality.HIGH, AudioQuality.AUTO, AudioQuality.MP4)
                }
            }
        }
        return when (qualityPreset) {
            // Baja (~48-64 kbps): prioriza el stream de menor bitrate para ahorro de datos
            AudioQualityPreset.LOW -> listOf(AudioQuality.LOW, AudioQuality.MP4, AudioQuality.AUTO)
            // Normal (~128 kbps): prioriza M4A/AAC estándar (itag 140 ~128 kbps) antes de escalar
            AudioQualityPreset.NORMAL -> listOf(AudioQuality.MP4, AudioQuality.AUTO, AudioQuality.LOW)
            // Alta equilibrada de bajo retardo: prioriza stream-friendly Opus/WebM (~128-160k) o AAC/M4A (~128k)
            AudioQualityPreset.HIGH -> if (preferOpus) {
                listOf(AudioQuality.AUTO, AudioQuality.HIGH, AudioQuality.MP4)
            } else {
                listOf(AudioQuality.MP4, AudioQuality.AUTO, AudioQuality.HIGH)
            }
        }
    }

    private fun buildFinalHeadersForExtractedStream(
        extracted: ExtractedStream,
        streamUrl: String,
        includeSessionAuth: Boolean = false
    ): Map<String, String> {
        val merged = LinkedHashMap<String, String>()
        // 1. Preserva íntegras las cabeceras técnicas emitidas por InnerTubeX
        extracted.headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                merged[k] = v
            }
        }

        // 2. Desacoplamiento estricto: elimina credenciales de sesión salvo último recurso edad/privado
        if (!includeSessionAuth) {
            stripSessionAuthHeaders(merged)
        }

        val parsed = runCatching { Uri.parse(streamUrl) }.getOrNull()
        val host = parsed?.host?.lowercase(Locale.ROOT).orEmpty()
        val clientParam = parsed?.getQueryParameter("c")?.uppercase(Locale.ROOT)
            ?: extracted.clientName.uppercase(Locale.ROOT)

        if (!merged.keys.any { it.equals("User-Agent", ignoreCase = true) }) {
            merged["User-Agent"] = defaultUserAgentForClient(clientParam)
        }
        if (!merged.keys.any { it.equals("Accept", ignoreCase = true) }) {
            merged["Accept"] = "*/*"
        }
        if (!merged.keys.any { it.equals("Accept-Encoding", ignoreCase = true) }) {
            merged["Accept-Encoding"] = "identity"
        }
        if (!merged.keys.any { it.equals("Accept-Language", ignoreCase = true) }) {
            merged["Accept-Language"] = "es-ES,es;q=0.9,en;q=0.8"
        }

        val isWebClient = clientParam.isBlank() ||
            clientParam.startsWith("WEB") ||
            clientParam == "MWEB"
        val isGoogleVideo = host.endsWith("googlevideo.com")
        val isYouTubeHost = host.endsWith("youtube.com") || host.endsWith("googleapis.com")

        if (isWebClient && (isGoogleVideo || isYouTubeHost)) {
            val origin = if (clientParam == "WEB_REMIX" || host.contains("music.youtube.com")) {
                YT_MUSIC_ORIGIN
            } else {
                YT_WEB_ORIGIN
            }
            if (!merged.keys.any { it.equals("Origin", ignoreCase = true) }) {
                merged["Origin"] = origin
            }
            if (!merged.keys.any { it.equals("Referer", ignoreCase = true) }) {
                merged["Referer"] = "$origin/"
            }
        }

        // Adjunta visitorData limpio (anónimo por defecto) si está disponible
        val visitor = if (includeSessionAuth) syncedVisitorData else anonymousVisitorData
        if (visitor.isNotBlank() &&
            (isYouTubeHost || isGoogleVideo) &&
            !merged.keys.any { it.equals("X-Goog-Visitor-Id", ignoreCase = true) }
        ) {
            merged["X-Goog-Visitor-Id"] = visitor
        }

        // Adjunta Cookie + SAPISIDHASH únicamente cuando includeSessionAuth = true (edad/privado)
        if (includeSessionAuth && isWebClient && isYouTubeHost) {
            val origin = if (host.contains("music.youtube.com")) YT_MUSIC_ORIGIN else YT_WEB_ORIGIN
            attachSessionAuthHeadersIfMissing(merged, origin)
        }

        return merged
    }

    private fun attachSessionAuthHeadersIfMissing(
        headers: MutableMap<String, String>,
        origin: String
    ) {
        val cookies = syncedCookie
        if (cookies.isNotBlank() && !headers.keys.any { it.equals("Cookie", ignoreCase = true) }) {
            headers["Cookie"] = cookies
        }
        val sapisid = resolveActiveSapisid(cookies)
        if (sapisid.isNotBlank() && !headers.keys.any { it.equals("Authorization", ignoreCase = true) }) {
            buildSapisidHash(sapisid, origin)?.let { auth ->
                headers["Authorization"] = auth
                headers.putIfAbsent("X-Origin", origin)
                headers.putIfAbsent("X-Goog-AuthUser", "0")
            }
        }
    }

    private fun mapToResolvedAudioStream(
        videoId: String,
        extracted: ExtractedStream,
        effectiveHeaders: Map<String, String>
    ): ResolvedAudioStream {
        val rawMime = extracted.mimeType
        val isHls = isHlsStream(extracted.audioUrl, rawMime)
        val audioFormat = resolveAudioFormat(rawMime, extracted.codecs, isHls)
        val cleanMime = resolveCleanMimeType(rawMime, audioFormat, isHls)
        val rawBitrate = extracted.bitrate ?: 0
        val bitrateKbps = when {
            rawBitrate > 2_000 -> rawBitrate / 1000
            rawBitrate > 0 -> rawBitrate
            else -> 128
        }
        val expiresAtMs = extractExpiryEpochMs(extracted.audioUrl)
            ?: extracted.expiresAt?.let { instant ->
                runCatching { instant.toEpochMilliseconds() }.getOrNull()
            }
        val durationMs = runCatching {
            val seconds = extracted.mediaMetadata?.durationSeconds ?: 0L
            (seconds * 1000L).coerceAtLeast(0L)
        }.getOrDefault(0L)

        val matchedUa = effectiveHeaders.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value

        return ResolvedAudioStream(
            videoId = videoId,
            streamUrl = extracted.audioUrl,
            mimeType = cleanMime,
            audioFormat = audioFormat,
            bitrateKbps = bitrateKbps,
            codec = extracted.codecs,
            durationMs = durationMs,
            expiresAtEpochMs = expiresAtMs,
            userAgent = matchedUa,
            requestHeaders = effectiveHeaders,
            clientName = extracted.clientName,
            contentLengthBytes = extracted.contentLengthBytes?.takeIf { it > 0L },
            useRangeChunks = extracted.useRangeChunks,
            rangeChunkSizeBytes = extracted.rangeChunkSizeBytes.coerceAtLeast(0L),
            requireBoundedRange = extracted.requireBoundedRange
        )
    }

    private suspend fun probeStreamUrl(
        url: String,
        headers: Map<String, String>,
        isHls: Boolean
    ): Boolean = suspendCancellableCoroutine { cont ->
        val reqBuilder = Request.Builder()
            .url(url)
            .get()

        if (!isHls) {
            reqBuilder.header("Range", "bytes=0-2047")
        }

        headers.forEach { (name, value) ->
            reqBuilder.header(name, value)
        }

        val call = probeOkHttpClient.newCall(reqBuilder.build())
        cont.invokeOnCancellation { call.cancel() }

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(false)
            }

            override fun onResponse(call: Call, response: Response) {
                val ok = response.use { res ->
                    val statusOk = res.code == 200 || res.code == 206
                    if (!statusOk) return@use false
                    val contentLength = res.body.contentLength()
                    if (contentLength == 0L) return@use false
                    runCatching { res.body.byteStream().read() >= 0 }.getOrDefault(false)
                }
                if (cont.isActive) cont.resume(ok)
            }
        })
    }

    private fun isHlsStream(url: String, mimeType: String?): Boolean {
        val lowerMime = mimeType?.lowercase(Locale.ROOT).orEmpty()
        val lowerUrl = url.lowercase(Locale.ROOT)
        return "mpegurl" in lowerMime ||
            lowerUrl.contains(".m3u8") ||
            lowerUrl.contains("/manifest/hls")
    }

    private fun resolveAudioFormat(mimeType: String?, codecs: String?, isHls: Boolean): AudioFormat {
        if (isHls) return AudioFormat.AAC
        val codecLower = codecs?.lowercase(Locale.ROOT).orEmpty()
        if ("opus" in codecLower) return AudioFormat.OPUS
        if ("mp4a" in codecLower || "aac" in codecLower) return AudioFormat.M4A
        return AudioFormat.fromMimeOrExtension(mimeType, null).let {
            if (it == AudioFormat.UNKNOWN) AudioFormat.M4A else it
        }
    }

    private fun resolveCleanMimeType(
        rawMime: String?,
        audioFormat: AudioFormat,
        isHls: Boolean
    ): String {
        if (isHls) return "application/x-mpegURL"
        val stripped = rawMime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (stripped.startsWith("audio/")) return stripped
        return when (audioFormat) {
            AudioFormat.OPUS -> "audio/webm"
            AudioFormat.M4A, AudioFormat.AAC -> "audio/mp4"
            AudioFormat.MP3 -> "audio/mpeg"
            AudioFormat.OGG -> "audio/ogg"
            else -> "audio/mp4"
        }
    }

    private fun extractExpiryEpochMs(streamUrl: String): Long? {
        return runCatching {
            Uri.parse(streamUrl)
                .getQueryParameter("expire")
                ?.toLongOrNull()
                ?.times(1000L)
        }.getOrNull()
    }

    private fun computeUrlLookupKey(url: String): String {
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return ""
        val host = parsed.host?.lowercase(Locale.ROOT).orEmpty()
        val id = parsed.getQueryParameter("id").orEmpty()
        val expire = parsed.getQueryParameter("expire").orEmpty()
        val itag = parsed.getQueryParameter("itag").orEmpty()
        return if (id.isNotBlank() && expire.isNotBlank()) {
            "$id:$itag:$expire"
        } else if (host.isNotBlank()) {
            "$host:${parsed.path.orEmpty()}"
        } else {
            ""
        }
    }

    private fun defaultUserAgentForClient(clientParam: String): String = when (clientParam) {
        "ANDROID" -> "com.google.android.youtube/19.45.38 (Linux; U; Android 14) gzip"
        "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        "ANDROID_MUSIC" -> "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14) gzip"
        "IOS", "IOS_PRODUCER" -> "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1 like Mac OS X;)"
        "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
        else -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:132.0) Gecko/20100101 Firefox/132.0"
    }

    private fun resolveActiveSapisid(rawCookies: String): String {
        return syncedSapisid
            .ifBlank { extractCookieValue(rawCookies, "SAPISID") }
            .ifBlank { extractCookieValue(rawCookies, "__Secure-3PAPISID") }
            .ifBlank { extractCookieValue(rawCookies, "__Secure-1PAPISID") }
    }

    private fun extractCookieValue(rawCookies: String, key: String): String {
        if (rawCookies.isBlank()) return ""
        return rawCookies.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')
            ?.trim()
            .orEmpty()
    }

    private fun buildSapisidHash(sapisid: String, origin: String): String? {
        if (sapisid.isBlank()) return null
        return runCatching {
            val timestamp = System.currentTimeMillis() / 1000L
            val input = "$timestamp $sapisid $origin"
            val digest = MessageDigest.getInstance("SHA-1")
                .digest(input.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            "SAPISIDHASH ${timestamp}_$hex"
        }.getOrNull()
    }

    companion object {
        private const val MAX_EXTRACTION_ATTEMPTS = 2
        private const val MAX_HEADER_CACHE_ENTRIES = 128
        private const val PLAYER_CONNECT_TIMEOUT_MS = 4_000L
        private const val PLAYER_READ_TIMEOUT_MS = 4_500L
        private const val PLAYER_WRITE_TIMEOUT_MS = 4_000L
        private const val PLAYER_CALL_TIMEOUT_MS = 4_800L
        private val AUTH_FALLBACK_MARKERS = listOf(
            "age_check",
            "age-restricted",
            "age restricted",
            "confirm your age",
            "login_required",
            "sign in to confirm",
            "private video",
            "this video is private",
            "members-only",
            "members only",
            "contenido privado",
            "restriccion de edad",
            "restricción de edad",
            "inicia sesion para confirmar",
            "this track is unavailable",
            "track is unavailable",
            "video unavailable",
            "this video is unavailable",
            "unplayable",
            "not available",
            "no disponible"
        )
        private const val YT_WEB_ORIGIN = "https://www.youtube.com"
        private const val YT_MUSIC_ORIGIN = "https://music.youtube.com"
        private const val YT_MUSIC_BROWSE_URL = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false"
        private const val YT_MUSIC_SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
        private const val YT_MUSIC_SEARCH_SUGGESTIONS_URL = "https://music.youtube.com/youtubei/v1/music/get_search_suggestions?prettyPrint=false"
        private const val YT_MUSIC_NEXT_URL = "https://music.youtube.com/youtubei/v1/next?prettyPrint=false"
        private const val YT_MUSIC_SUBSCRIBE_URL = "https://music.youtube.com/youtubei/v1/subscription/subscribe?prettyPrint=false"
        private const val YT_MUSIC_UNSUBSCRIBE_URL = "https://music.youtube.com/youtubei/v1/subscription/unsubscribe?prettyPrint=false"
        private const val YT_MUSIC_LIKE_URL = "https://music.youtube.com/youtubei/v1/like/like?prettyPrint=false"
        private const val YT_MUSIC_REMOVE_LIKE_URL = "https://music.youtube.com/youtubei/v1/like/removelike?prettyPrint=false"
        private val YOUTUBE_VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
        private const val SEARCH_PARAMS_SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="
        private const val SEARCH_PARAMS_SONGS_ENRICH = "EgWKAQIIAWoKEAMQBBAJEAoQBQ=="
        private const val SEARCH_PARAMS_SONGS_ALT = "EgWKAQIIAQ=="
        private const val SEARCH_PARAMS_PLAYLISTS = "EgWKAQIoAWoKEAkQBRAKEAMQBA=="
        private const val SEARCH_PARAMS_FEATURED_PLAYLISTS = "EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ="
        private const val SEARCH_PARAMS_ARTISTS = "EgWKAQIgAWoKEAkQBRAKEAMQBA=="
        private const val SEARCH_PARAMS_ARTISTS_ALT = "EgWKAQIgAQ=="
        private const val SEARCH_PARAMS_ALBUMS = "EgWKAQIYAWoKEAkQBRAKEAMQBA=="
        private const val SEARCH_PARAMS_ALBUMS_ALT = "EgWKAQIYAQ=="
        private const val SEARCH_PARAMS_PODCASTS = "EgWKAQJQAWoKEAkQBRAKEAMQBA=="
        private const val SEARCH_PARAMS_PODCASTS_ALT = "EgWKAQJQAQ=="
        private const val SEARCH_PARAMS_EPISODES = "EgWKAQJIAWoKEAkQBRAKEAMQBA=="
        private const val SEARCH_PARAMS_EPISODES_ALT = "EgWKAQJIAQ=="
        private const val WEB_REMIX_CLIENT_NAME = "WEB_REMIX"
        private const val WEB_REMIX_CLIENT_ID = "67"
        private const val WEB_REMIX_CLIENT_VERSION = "1.20250514.01.00"
        private const val WEB_REMIX_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val BROWSE_LIKED_PLAYLISTS = "FEmusic_liked_playlists"
        private const val BROWSE_LIKED_MUSIC_PLAYLIST = "VLLM"
        private const val BROWSE_LIKED_SONGS = "FEmusic_liked_videos"
        private const val BROWSE_LIKED_ALBUMS = "FEmusic_liked_albums"
        private const val BROWSE_SUBSCRIBED_ARTISTS = "FEmusic_library_corpus_artists"
        private const val BROWSE_LIBRARY_TRACK_ARTISTS = "FEmusic_library_corpus_track_artists"
        private const val BROWSE_HISTORY = "FEmusic_history"
        private const val BROWSE_MOODS_AND_GENRES = "FEmusic_moods_and_genres"
        private const val BROWSE_EXPLORE = "FEmusic_explore"
        private const val BROWSE_CHARTS = "FEmusic_charts"
        private const val BROWSE_PODCASTS = "FEmusic_podcasts"
    }
}
