package com.example.data.remote.spotify

import com.example.di.runCatchingCancellable
import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import com.example.playback.ZuneStreamUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Extractor público de playlists de **Spotify** sin API keys, tokens ni inicio de sesión:
 * 1. Resuelve enlaces cortos `spotify.link/...` (siguiendo redirecciones HTTP).
 * 2. Consulta `oEmbed` público para obtener título y carátula oficial.
 * 3. Descarga `open.spotify.com/embed/playlist/{id}` y parsea el bloque `<script id="__NEXT_DATA__">`
 *    para extraer pistas ordenadas (título, artista(s), álbum y duración).
 *
 * Nunca descarga ni reproduce audio de Spotify; delega la reproducción al motor de YouTube Music.
 */
@Singleton
class SpotifyPublicClient @Inject constructor(
    baseOkHttpClient: OkHttpClient
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient: OkHttpClient by lazy {
        baseOkHttpClient.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun fetchPublicPlaylist(rawInput: String): Result<SpotifyPublicPlaylistDetail> =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                val cleaned = rawInput.trim()
                if (cleaned.isEmpty()) {
                    throw IllegalArgumentException(MSG_INVALID_LINK)
                }

                val playlistId = resolveCanonicalPlaylistId(cleaned)
                    ?: throw IllegalArgumentException(MSG_INVALID_LINK)

                val oEmbed = fetchOEmbedMetadata(playlistId)
                val embedHtml = fetchEmbedHtml(playlistId)
                    ?: throw IllegalStateException(MSG_PRIVATE_OR_MISSING)

                val nextDataJson = extractNextDataJson(embedHtml)
                    ?: throw IllegalStateException(MSG_PRIVATE_OR_MISSING)

                val rootObject = runCatching {
                    json.parseToJsonElement(nextDataJson).jsonObject
                }.getOrNull() ?: throw IllegalStateException(MSG_PRIVATE_OR_MISSING)

                val entityObject = findPlaylistEntityObject(rootObject)
                    ?: throw IllegalStateException(MSG_PRIVATE_OR_MISSING)

                val embedTitle = entityObject.stringField("name")
                    ?: entityObject.stringField("title")
                val embedDescription = entityObject.stringField("subtitle")
                    ?: entityObject.stringField("description")
                    ?: ""
                val embedCoverUrl = extractBestCoverArtUrl(entityObject)

                val resolvedTitle = oEmbed?.title?.takeIf { it.isNotBlank() }
                    ?: embedTitle?.takeIf { it.isNotBlank() }
                    ?: "Playlist de Spotify"
                val resolvedCover = pickBestArtworkUrl(
                    embedCover = embedCoverUrl,
                    oEmbedCover = oEmbed?.thumbnailUrl
                )
                val resolvedDescription = buildPlaylistDescription(embedDescription)

                val rawTrackList = entityObject["trackList"]?.let {
                    runCatching { it.jsonArray }.getOrNull()
                } ?: throw IllegalStateException(MSG_PRIVATE_OR_MISSING)

                val tracks = parseTracks(
                    playlistId = playlistId,
                    playlistTitle = resolvedTitle,
                    playlistCoverUrl = resolvedCover,
                    rawTrackList = rawTrackList
                )

                if (tracks.isEmpty()) {
                    throw IllegalStateException(MSG_EMPTY_OR_PRIVATE)
                }

                SpotifyPublicPlaylistDetail(
                    playlistId = playlistId,
                    title = cleanMetadataText(resolvedTitle).ifBlank { "Playlist de Spotify" },
                    description = resolvedDescription,
                    artworkUri = resolvedCover,
                    tracks = tracks
                )
            }
        }

    internal fun extractPlaylistIdFromText(rawInput: String): String? {
        val candidate = rawInput.trim()
        if (candidate.isEmpty()) return null
        SPOTIFY_URI_PLAYLIST_REGEX.find(candidate)?.groupValues?.getOrNull(1)?.let { return it }
        SPOTIFY_URL_PLAYLIST_REGEX.find(candidate)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun isShortSpotifyLink(rawInput: String): Boolean {
        return SPOTIFY_SHORT_LINK_REGEX.containsMatchIn(rawInput.trim())
    }

    private suspend fun resolveCanonicalPlaylistId(rawInput: String): String? {
        extractPlaylistIdFromText(rawInput)?.let { return it }
        if (!isShortSpotifyLink(rawInput)) return null

        val normalizedUrl = if (
            rawInput.startsWith("http://", ignoreCase = true) ||
            rawInput.startsWith("https://", ignoreCase = true)
        ) {
            rawInput
        } else {
            "https://$rawInput"
        }

        // 1. Intenta resolver la redirección rápidamente mediante HEAD
        val headResolved = executeRequest(
            Request.Builder()
                .url(normalizedUrl)
                .head()
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", HTML_ACCEPT_HEADER)
                .build()
        ) { response ->
            extractPlaylistIdFromText(response.request.url.toString())
        }.getOrNull()
        if (!headResolved.isNullOrBlank()) return headResolved

        // 2. Respaldo mediante GET si HEAD no devuelve la redirección final o la página usa meta/og:url
        return executeRequest(
            Request.Builder()
                .url(normalizedUrl)
                .get()
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", HTML_ACCEPT_HEADER)
                .header("Accept-Language", ACCEPT_LANGUAGE_HEADER)
                .build()
        ) { response ->
            extractPlaylistIdFromText(response.request.url.toString())?.let { return@executeRequest it }
            val body = response.body?.string().orEmpty()
            extractPlaylistIdFromText(body)
        }.getOrNull()
    }

    private data class OEmbedData(
        val title: String?,
        val thumbnailUrl: String?
    )

    private suspend fun fetchOEmbedMetadata(playlistId: String): OEmbedData? {
        val canonicalUrl = "https://open.spotify.com/playlist/$playlistId"
        val encodedUrl = URLEncoder.encode(canonicalUrl, StandardCharsets.UTF_8.name())
        val oEmbedUrl = "https://open.spotify.com/oembed?url=$encodedUrl"
        return executeRequest(
            Request.Builder()
                .url(oEmbedUrl)
                .get()
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "application/json")
                .build()
        ) { response ->
            if (!response.isSuccessful) return@executeRequest null
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) return@executeRequest null
            val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return@executeRequest null
            OEmbedData(
                title = obj.stringField("title"),
                thumbnailUrl = obj.stringField("thumbnail_url")?.takeIf { it.startsWith("http") }
            )
        }.getOrNull()
    }

    private suspend fun fetchEmbedHtml(playlistId: String): String? {
        val embedUrl = "https://open.spotify.com/embed/playlist/$playlistId"
        return executeRequest(
            Request.Builder()
                .url(embedUrl)
                .get()
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", HTML_ACCEPT_HEADER)
                .header("Accept-Language", ACCEPT_LANGUAGE_HEADER)
                .build()
        ) { response ->
            if (!response.isSuccessful) return@executeRequest null
            response.body?.string()?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun extractNextDataJson(html: String): String? {
        NEXT_DATA_SCRIPT_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.startsWith("{") }
            ?.let { return it }
        return null
    }

    private fun findPlaylistEntityObject(root: JsonObject): JsonObject? {
        val directEntity = root["props"]?.asJsonObjectOrNull()
            ?.get("pageProps")?.asJsonObjectOrNull()
            ?.get("state")?.asJsonObjectOrNull()
            ?.get("data")?.asJsonObjectOrNull()
            ?.get("entity")?.asJsonObjectOrNull()
        if (directEntity != null && directEntity.containsKey("trackList")) {
            return directEntity
        }
        return findFirstObjectWithTrackList(root, depth = 0)
    }

    private fun findFirstObjectWithTrackList(element: JsonElement, depth: Int): JsonObject? {
        if (depth > 10) return null
        when (element) {
            is JsonObject -> {
                if (element["trackList"] is JsonArray) {
                    return element
                }
                for (value in element.values) {
                    val found = findFirstObjectWithTrackList(value, depth + 1)
                    if (found != null) return found
                }
            }
            is JsonArray -> {
                for (item in element) {
                    val found = findFirstObjectWithTrackList(item, depth + 1)
                    if (found != null) return found
                }
            }
            else -> Unit
        }
        return null
    }

    private fun parseTracks(
        playlistId: String,
        playlistTitle: String,
        playlistCoverUrl: String?,
        rawTrackList: JsonArray
    ): List<Track> {
        val result = ArrayList<Track>(rawTrackList.size)
        rawTrackList.forEachIndexed { index, element ->
            val obj = element.asJsonObjectOrNull() ?: return@forEachIndexed
            val rawTitle = obj.stringField("title")
                ?: obj.stringField("name")
                ?: return@forEachIndexed
            val cleanTitle = cleanMetadataText(rawTitle)
            if (cleanTitle.isEmpty()) return@forEachIndexed

            val rawArtist = obj.stringField("subtitle")
                ?: extractArtistArrayText(obj)
                ?: ""
            val cleanArtist = cleanArtistText(rawArtist).ifBlank { "Artista desconocido" }

            val rawAlbum = obj["album"]?.asJsonObjectOrNull()?.stringField("name")
                ?: obj.stringField("albumName")
                ?: ""
            val cleanAlbum = cleanMetadataText(rawAlbum)

            val durationMs = obj["duration"]?.asLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val rawTrackUriId = obj.stringField("uri")
                ?.let { SPOTIFY_TRACK_URI_REGEX.find(it)?.groupValues?.getOrNull(1) }
            val fallbackId = obj.stringField("uid")
                ?.replace(NON_ALNUM_REGEX, "")
                ?.takeIf { it.isNotBlank() }
                ?: "${playlistId}_$index"
            val prefixedTrackId = SpotifyCatalogIds.trackId(rawTrackUriId ?: fallbackId)

            // La portada de Spotify pertenece únicamente a la playlist; cada canción inicia sin
            // carátula para que YouTube Music la complete con su arte individual oficial.
            val trackArtwork: String? = null

            result.add(
                Track(
                    id = prefixedTrackId,
                    title = cleanTitle,
                    artist = cleanArtist,
                    album = cleanAlbum,
                    durationMs = durationMs,
                    source = TrackSource.YOUTUBE_MUSIC,
                    mediaUri = ZuneStreamUri.buildSpotifyVirtualUri(
                        trackId = prefixedTrackId,
                        title = cleanTitle,
                        artist = cleanArtist,
                        durationMs = durationMs
                    ),
                    artworkUri = trackArtwork,
                    videoId = null,
                    trackNumber = index + 1,
                    audioFormat = AudioFormat.OPUS
                )
            )
        }
        return result.distinctBy { it.id }
    }

    private fun extractArtistArrayText(obj: JsonObject): String? {
        val artistsArray = obj["artists"]?.let {
            runCatching { it.jsonArray }.getOrNull()
        } ?: return null
        val names = artistsArray.mapNotNull { entry ->
            entry.asJsonObjectOrNull()?.stringField("name")?.let(::cleanArtistText)?.takeIf { it.isNotBlank() }
        }
        return names.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun extractBestCoverArtUrl(obj: JsonObject): String? {
        val sources = obj["coverArt"]?.asJsonObjectOrNull()
            ?.get("sources")?.let { runCatching { it.jsonArray }.getOrNull() }
            ?: return obj.stringField("image")?.takeIf { it.startsWith("http") }

        val ranked = sources.mapNotNull { entry ->
            val srcObj = entry.asJsonObjectOrNull() ?: return@mapNotNull null
            val url = srcObj.stringField("url")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val width = srcObj["width"]?.asIntOrNull()
                ?: srcObj["maxWidth"]?.asIntOrNull()
                ?: 0
            width to url
        }
        return ranked.maxByOrNull { it.first }?.second
    }

    private fun pickBestArtworkUrl(embedCover: String?, oEmbedCover: String?): String? {
        return embedCover?.takeIf { it.startsWith("http") }
            ?: oEmbedCover?.takeIf { it.startsWith("http") }
    }

    private fun buildPlaylistDescription(rawSubtitle: String): String {
        val clean = cleanMetadataText(rawSubtitle)
        return when {
            clean.isBlank() -> "Spotify"
            clean.contains("Spotify", ignoreCase = true) -> clean
            else -> "Spotify · $clean"
        }
    }

    private fun cleanMetadataText(raw: String): String {
        return raw
            .replace('\u00a0', ' ')
            .replace(MULTI_SPACE_REGEX, " ")
            .replace(TOPIC_SUFFIX_REGEX, "")
            .trim()
    }

    private fun cleanArtistText(raw: String): String {
        val normalized = raw
            .replace('\u00a0', ' ')
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        if (normalized.isEmpty()) return ""
        return normalized
            .split(',')
            .map { part ->
                part.replace(TOPIC_SUFFIX_REGEX, "")
                    .trim()
            }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .joinToString(", ")
    }

    private suspend fun <T> executeRequest(
        request: Request,
        block: (Response) -> T
    ): Result<T> {
        val call = httpClient.newCall(request)
        return try {
            val value = suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!continuation.isCancelled) {
                            continuation.resumeWithException(e)
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { res ->
                            try {
                                val parsed = block(res)
                                if (continuation.isActive) {
                                    continuation.resume(parsed)
                                }
                            } catch (ce: CancellationException) {
                                if (continuation.isActive) {
                                    continuation.resumeWithException(ce)
                                }
                            } catch (e: Exception) {
                                if (continuation.isActive) {
                                    continuation.resumeWithException(e)
                                }
                            }
                        }
                    }
                })
            }
            Result.success(value)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun JsonElement.asJsonObjectOrNull(): JsonObject? = this as? JsonObject

    private fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.longOrNull

    private fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull

    private fun JsonObject.stringField(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private const val HTML_ACCEPT_HEADER =
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        private const val ACCEPT_LANGUAGE_HEADER = "es-ES,es;q=0.9,en;q=0.8"

        const val MSG_INVALID_LINK =
            "Enlace inválido. Solo se admiten playlists públicas de Spotify (open.spotify.com/playlist/… o spotify.link/…)."
        const val MSG_PRIVATE_OR_MISSING =
            "No se pudo leer la lista. Solo se admiten listas públicas de Spotify existentes y accesibles."
        const val MSG_EMPTY_OR_PRIVATE =
            "La playlist no contiene canciones visibles o es privada. Solo se admiten listas públicas de Spotify."

        private val SPOTIFY_URI_PLAYLIST_REGEX =
            Regex("""spotify:playlist:([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
        private val SPOTIFY_URL_PLAYLIST_REGEX =
            Regex("""open\.spotify\.com/(?:intl-[a-z-]+/)?(?:embed/)?playlist/([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
        private val SPOTIFY_SHORT_LINK_REGEX =
            Regex("""(?:https?://)?(?:spotify\.link|spotify\.app\.link)/[A-Za-z0-9._-]+""", RegexOption.IGNORE_CASE)
        private val SPOTIFY_TRACK_URI_REGEX =
            Regex("""spotify:track:([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
        private val NEXT_DATA_SCRIPT_REGEX =
            Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
        private val TOPIC_SUFFIX_REGEX = Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE)
        private val NON_ALNUM_REGEX = Regex("""[^A-Za-z0-9_]""")
    }
}
