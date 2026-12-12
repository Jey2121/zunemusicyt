package com.example.data.remote.ytmusic

import android.net.Uri
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.YouTubeAuthCookies
import com.example.domain.model.AudioFormat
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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

    /** Registro thread-safe de cabeceras exactas por URL/firma y por videoId. */
    private val headersByUrlKey = ConcurrentHashMap<String, Map<String, String>>()
    private val headersByVideoId = ConcurrentHashMap<String, Map<String, String>>()

    private val probeOkHttpClient: OkHttpClient by lazy {
        sharedOkHttpClient.newBuilder()
            .connectTimeout(4_000, TimeUnit.MILLISECONDS)
            .readTimeout(4_500, TimeUnit.MILLISECONDS)
            .writeTimeout(4_000, TimeUnit.MILLISECONDS)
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
            innerTube.cookie = null
            innerTube.visitorData = null
            innerTube.dataSyncId = null
            innerTube.useLoginForBrowse = false
            headersByUrlKey.clear()
            headersByVideoId.clear()
        }
    }

    fun hasAuthenticatedSession(): Boolean {
        return syncedCookie.isNotBlank() && syncedSapisid.isNotBlank()
    }

    fun getActiveVisitorData(): String = syncedVisitorData

    /**
     * Precalienta la configuración del reproductor y caché de cifrado de InnerTubeX en segundo plano,
     * devolviendo el `visitorData` vigente para persistirlo cifrado si aún no estaba guardado.
     */
    suspend fun prewarmIfNeeded(): String {
        val visitor = withContext(Dispatchers.IO) {
            runCatching { ensureVisitorData() }.getOrDefault(syncedVisitorData)
        }
        if (prewarmed.compareAndSet(false, true)) {
            withContext(Dispatchers.IO) {
                runCatching { extractor.prewarm() }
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
        limit: Int = 20
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanedQuery = query.trim()
            if (cleanedQuery.isEmpty()) return@runCatching emptyList()

            val (strictSongs, topResults) = coroutineScope {
                val strictDeferred = async {
                    executeSearchWithFallback(
                        query = cleanedQuery,
                        params = SEARCH_PARAMS_SONGS,
                        isStrictSongsFilter = true
                    ).ifEmpty {
                        executeSearchWithFallback(
                            query = cleanedQuery,
                            params = SEARCH_PARAMS_SONGS_ALT,
                            isStrictSongsFilter = true
                        )
                    }
                }
                val topResultDeferred = async {
                    executeSearchWithFallback(
                        query = cleanedQuery,
                        params = null,
                        isStrictSongsFilter = false
                    )
                }
                strictDeferred.await() to topResultDeferred.await()
            }

            InnerTubeOfficialSearchParser.mergeAndRankOfficialTracks(
                query = cleanedQuery,
                strictSongsCandidates = strictSongs,
                topResultCandidates = topResults,
                limit = limit
            )
        }
    }

    private fun executeSearchWithFallback(
        query: String,
        params: String?,
        isStrictSongsFilter: Boolean
    ): List<ParsedOfficialSearchTrack> {
        val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
        for (useAuth in loginAttempts) {
            val parsed = runCatching {
                val rawJson = executeWebRemixSearch(
                    query = query,
                    params = params,
                    authenticated = useAuth
                )
                InnerTubeOfficialSearchParser.parseSearchResponse(
                    rawJson = rawJson,
                    isStrictSongsFilter = isStrictSongsFilter
                )
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                return parsed
            }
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
        runCatching {
            val cleanedQuery = query.trim()
            if (cleanedQuery.isEmpty()) return@runCatching emptyList()

            val (featured, community) = coroutineScope {
                val featuredDeferred = async {
                    executeRawSearchWithFallback(cleanedQuery, SEARCH_PARAMS_FEATURED_PLAYLISTS) { raw ->
                        InnerTubeCategorySearchParser.parsePlaylistSearchResponse(raw, limit)
                    }
                }
                val communityDeferred = async {
                    executeRawSearchWithFallback(cleanedQuery, SEARCH_PARAMS_PLAYLISTS) { raw ->
                        InnerTubeCategorySearchParser.parsePlaylistSearchResponse(raw, limit)
                    }
                }
                featuredDeferred.await() to communityDeferred.await()
            }

            val merged = LinkedHashMap<String, RemoteYouTubePlaylist>()
            (featured + community).forEach { playlist ->
                val key = playlist.browseId.removePrefix("VL").lowercase(Locale.ROOT)
                if (key.isNotBlank()) merged.putIfAbsent(key, playlist)
            }

            if (merged.isEmpty()) {
                val general = executeRawSearchWithFallback(cleanedQuery, null) { raw ->
                    InnerTubeCategorySearchParser.parsePlaylistSearchResponse(raw, limit)
                }
                general.forEach { playlist ->
                    val key = playlist.browseId.removePrefix("VL").lowercase(Locale.ROOT)
                    if (key.isNotBlank()) merged.putIfAbsent(key, playlist)
                }
            }

            merged.values.take(limit)
        }
    }

    /**
     * Busca perfiles oficiales de artistas en YouTube Music (`WEB_REMIX`).
     */
    suspend fun searchOfficialArtists(
        query: String,
        limit: Int = 18
    ): Result<List<RemoteSearchArtist>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanedQuery = query.trim()
            if (cleanedQuery.isEmpty()) return@runCatching emptyList()

            val strictArtists = executeRawSearchWithFallback(cleanedQuery, SEARCH_PARAMS_ARTISTS) { raw ->
                InnerTubeCategorySearchParser.parseArtistSearchResponse(raw, limit)
            }.ifEmpty {
                executeRawSearchWithFallback(cleanedQuery, SEARCH_PARAMS_ARTISTS_ALT) { raw ->
                    InnerTubeCategorySearchParser.parseArtistSearchResponse(raw, limit)
                }
            }.ifEmpty {
                executeRawSearchWithFallback(cleanedQuery, null) { raw ->
                    InnerTubeCategorySearchParser.parseArtistSearchResponse(raw, limit)
                }
            }

            strictArtists.take(limit)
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

    private fun <T> executeRawSearchWithFallback(
        query: String,
        params: String?,
        parser: (String) -> List<T>
    ): List<T> {
        val loginAttempts = if (hasAuthenticatedSession()) listOf(true, false) else listOf(false)
        for (useAuth in loginAttempts) {
            val parsed = runCatching {
                val rawJson = executeWebRemixSearch(
                    query = query,
                    params = params,
                    authenticated = useAuth
                )
                parser(rawJson)
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                return parsed
            }
        }
        return emptyList()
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
            val sapisid = syncedSapisid.ifBlank { extractCookieValue(cookies, "SAPISID") }
            if (cookies.isNotBlank()) {
                requestBuilder.header("Cookie", cookies)
            }
            if (sapisid.isNotBlank()) {
                buildSapisidHash(sapisid, YT_MUSIC_ORIGIN)?.let { authHeader ->
                    requestBuilder.header("Authorization", authHeader)
                    requestBuilder.header("X-Origin", YT_MUSIC_ORIGIN)
                    requestBuilder.header("X-Goog-AuthUser", "0")
                }
            }
            val visitor = syncedVisitorData.trim()
            if (visitor.isNotBlank()) {
                requestBuilder.header("X-Goog-Visitor-Id", visitor)
            }
        }

        sharedOkHttpClient.newCall(requestBuilder.build()).execute().use { response ->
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
     * - Valida la accesibilidad real con sonda HTTP de rango (`bytes=0-2047`) usando exactamente los
     *   encabezados del cliente elegido.
     * - Si un cliente devuelve HTTP 403/410 o cuerpo vacío, excluye su `profileId` y reintenta
     *   inmediatamente con el siguiente cliente sano de `ContentAwareFallbackStrategy`.
     */
    suspend fun extractDirectAudioStream(
        videoId: String,
        preferOpus: Boolean = true,
        qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH,
        forceAlternateFormat: Boolean = false
    ): Result<ResolvedAudioStream> = withContext(Dispatchers.IO) {
        runCatching {
            ensureVisitorData()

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

            val excludedProfiles = LinkedHashSet<String>()
            var lastError: Throwable? = null

            for (attempt in 0 until MAX_EXTRACTION_ATTEMPTS) {
                val targetQuality = qualityPlan[attempt.coerceAtMost(qualityPlan.lastIndex)]
                val extracted = try {
                    extractor.extract(
                        videoId,
                        baseHints,
                        excludedProfiles.toSet(),
                        targetQuality
                    )
                } catch (t: Throwable) {
                    lastError = t
                    continue
                } ?: continue

                val streamUrl = extracted.audioUrl.trim()
                if (streamUrl.isBlank()) {
                    extracted.profileId?.takeIf { it.isNotBlank() }?.let { excludedProfiles += it }
                    continue
                }

                val effectiveHeaders = buildFinalHeadersForExtractedStream(
                    extracted = extracted,
                    streamUrl = streamUrl
                )

                // Comprueba que la URL y encabezados entregan audio real sin HTTP 403/410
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
                    return@runCatching resolved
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

            throw lastError
                ?: IllegalStateException("InnerTubeX no pudo resolver un stream reproducible para $videoId")
        }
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
        if (urlKey.isNotBlank()) {
            if (headersByUrlKey.size >= MAX_HEADER_CACHE_ENTRIES) {
                headersByUrlKey.clear()
            }
            headersByUrlKey[urlKey] = snapshot
        }
        headersByUrlKey[streamUrl] = snapshot
    }

    /**
     * Busca las cabeceras exactas emitidas por InnerTubeX para una URL o `videoId` dado.
     */
    fun lookupResolvedHeaders(url: String, videoId: String? = null): Map<String, String>? {
        headersByUrlKey[url]?.let { return it }
        val key = computeUrlLookupKey(url)
        if (key.isNotBlank()) {
            headersByUrlKey[key]?.let { return it }
        }
        if (!videoId.isNullOrBlank()) {
            headersByVideoId[videoId]?.let { return it }
        }
        return null
    }

    fun clearCachedHeadersForVideo(videoId: String) {
        headersByVideoId.remove(videoId)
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
            val fetched = runCatching {
                innerTube.fetchFreshVisitorData()
            }.getOrNull()?.trim().orEmpty()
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
            // Alta: prioriza el mayor bitrate disponible (OPUS 160k / AAC 256k según códec preferido)
            AudioQualityPreset.HIGH -> if (preferOpus) {
                listOf(AudioQuality.HIGH, AudioQuality.AUTO, AudioQuality.MP4)
            } else {
                listOf(AudioQuality.MP4, AudioQuality.HIGH, AudioQuality.AUTO)
            }
        }
    }

    private fun buildFinalHeadersForExtractedStream(
        extracted: ExtractedStream,
        streamUrl: String
    ): Map<String, String> {
        val merged = LinkedHashMap<String, String>()
        // 1. Preserva íntegras todas las cabeceras generadas por InnerTubeX para este cliente exacto
        extracted.headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                merged[k] = v
            }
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

        // Adjunta visitorData si está disponible y no fue establecido ya por el extractor
        val visitor = syncedVisitorData
        if (visitor.isNotBlank() &&
            (isYouTubeHost || isGoogleVideo) &&
            !merged.keys.any { it.equals("X-Goog-Visitor-Id", ignoreCase = true) }
        ) {
            merged["X-Goog-Visitor-Id"] = visitor
        }

        // Adjunta Cookie + SAPISIDHASH en peticiones de sesión web de YouTube / YouTube Music
        if (isWebClient && isYouTubeHost) {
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
        val sapisid = syncedSapisid.ifBlank { extractCookieValue(cookies, "SAPISID") }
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

    private fun probeStreamUrl(
        url: String,
        headers: Map<String, String>,
        isHls: Boolean
    ): Boolean {
        return runCatching {
            val reqBuilder = Request.Builder()
                .url(url)
                .get()

            if (!isHls) {
                reqBuilder.header("Range", "bytes=0-2047")
            }

            headers.forEach { (name, value) ->
                reqBuilder.header(name, value)
            }

            probeOkHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                val statusOk = response.code == 200 || response.code == 206
                if (!statusOk) return@runCatching false
                val contentLength = response.body.contentLength()
                if (contentLength == 0L) return@runCatching false
                val firstByte = response.body.byteStream().read()
                firstByte >= 0
            }
        }.getOrDefault(false)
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
        private const val MAX_EXTRACTION_ATTEMPTS = 3
        private const val MAX_HEADER_CACHE_ENTRIES = 128
        private const val YT_WEB_ORIGIN = "https://www.youtube.com"
        private const val YT_MUSIC_ORIGIN = "https://music.youtube.com"
        private const val YT_MUSIC_BROWSE_URL = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false"
        private const val YT_MUSIC_SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
        private const val YT_MUSIC_NEXT_URL = "https://music.youtube.com/youtubei/v1/next?prettyPrint=false"
        private const val YT_MUSIC_SUBSCRIBE_URL = "https://music.youtube.com/youtubei/v1/subscription/subscribe?prettyPrint=false"
        private const val YT_MUSIC_UNSUBSCRIBE_URL = "https://music.youtube.com/youtubei/v1/subscription/unsubscribe?prettyPrint=false"
        private const val SEARCH_PARAMS_SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="
        private const val SEARCH_PARAMS_SONGS_ALT = "EgWKAQIIAQ=="
        private const val SEARCH_PARAMS_PLAYLISTS = "EgWKAQIoAWoKEAkQBRAKEAMQBA=="
        private const val SEARCH_PARAMS_FEATURED_PLAYLISTS = "EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ="
        private const val SEARCH_PARAMS_ARTISTS = "EgWKAQIgAWoKEAkQBRAKEAMQBA=="
        private const val SEARCH_PARAMS_ARTISTS_ALT = "EgWKAQIgAQ=="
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
    }
}
