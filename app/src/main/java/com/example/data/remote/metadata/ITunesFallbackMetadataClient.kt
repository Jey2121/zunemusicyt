package com.example.data.remote.metadata

import android.util.Log
import com.example.data.cache.BoundedLruCache
import com.example.di.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

/**
 * Metadatos puntuales devueltos por iTunes Search API cuando la fuente principal no trae
 * álbum, duración o carátula en alta resolución.
 */
data class ITunesFallbackTrackMetadata(
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
    val artworkUrl600: String?
)

@Serializable
private data class ITunesSearchResponse(
    val resultCount: Int = 0,
    val results: List<ITunesTrackItem> = emptyList()
)

@Serializable
private data class ITunesTrackItem(
    val trackName: String? = null,
    val artistName: String? = null,
    val collectionName: String? = null,
    val trackTimeMillis: Long? = null,
    @SerialName("artworkUrl100")
    val artworkUrl100: String? = null
)

/**
 * Respaldo puntual de metadatos usando iTunes Search API (`https://itunes.apple.com/search`).
 *
 * Restricciones estrictas:
 * - Máximo 20 consultas por minuto (ventana deslizante de 60 s). Si se alcanza el tope, devuelve
 *   `null` de inmediato sin bloquear ni reintentar.
 * - Nunca debe invocarse en bucle sobre toda una playlist.
 * - Amplía `artworkUrl100` a `600x600`.
 * - Acepta un candidato únicamente si coinciden título, artista y duración (±5 s).
 */
@Singleton
class ITunesFallbackMetadataClient @Inject constructor(
    baseOkHttpClient: OkHttpClient
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val httpClient: OkHttpClient by lazy {
        baseOkHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val rateLimitMutex = Mutex()
    private val requestTimestampsMs = ArrayDeque<Long>()

    private data class CachedLookup(
        val value: ITunesFallbackTrackMetadata?,
        val expiresAtMs: Long
    )

    private val memoryCache = BoundedLruCache<String, CachedLookup>(MAX_MEMORY_CACHE_ENTRIES)

    /**
     * Busca metadatos de respaldo para una única pista.
     * Solo acepta un resultado si coinciden título normalizado, artista y duración (±5 s).
     */
    suspend fun lookupTrackMetadata(
        title: String,
        artist: String,
        expectedDurationMs: Long
    ): ITunesFallbackTrackMetadata? = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty() || cleanArtist.isEmpty() || expectedDurationMs <= 0L) {
            return@withContext null
        }

        val normalizedTitle = normalizeMatchText(cleanTitle)
        val normalizedArtist = normalizeMatchText(cleanArtist)
        if (normalizedTitle.isEmpty() || normalizedArtist.isEmpty()) {
            return@withContext null
        }

        val cacheKey = "$normalizedTitle|$normalizedArtist|${expectedDurationMs / 1_000L}"
        val now = System.currentTimeMillis()
        memoryCache[cacheKey]?.let { cached ->
            if (cached.expiresAtMs > now) {
                return@withContext cached.value
            }
            memoryCache.remove(cacheKey)
        }

        if (!tryConsumeRateLimitSlot(now)) {
            return@withContext null
        }

        val searchTerm = "$cleanTitle $cleanArtist"
        val url = ITUNES_SEARCH_URL.toHttpUrl().newBuilder()
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", SEARCH_RESULT_LIMIT.toString())
            .addQueryParameter("term", searchTerm)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        val matched = runCatchingCancellable {
            val body = executeCancellableCall(request)
            val parsed = json.decodeFromString(ITunesSearchResponse.serializer(), body)
            selectStrictMatch(
                candidates = parsed.results,
                expectedTitle = cleanTitle,
                expectedArtist = cleanArtist,
                expectedDurationMs = expectedDurationMs
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            Log.w(LOG_TAG, "Respaldo iTunes no disponible: ${error.javaClass.simpleName}")
        }.getOrNull()

        val ttlMs = if (matched != null) POSITIVE_CACHE_TTL_MS else NEGATIVE_CACHE_TTL_MS
        memoryCache[cacheKey] = CachedLookup(
            value = matched,
            expiresAtMs = System.currentTimeMillis() + ttlMs
        )
        matched
    }

    private suspend fun tryConsumeRateLimitSlot(nowMs: Long): Boolean {
        return rateLimitMutex.withLock {
            val cutoff = nowMs - RATE_LIMIT_WINDOW_MS
            while (requestTimestampsMs.isNotEmpty() && requestTimestampsMs.first() <= cutoff) {
                requestTimestampsMs.removeFirst()
            }
            if (requestTimestampsMs.size >= MAX_REQUESTS_PER_MINUTE) {
                false
            } else {
                requestTimestampsMs.addLast(nowMs)
                true
            }
        }
    }

    private suspend fun executeCancellableCall(request: Request): String =
        suspendCancellableCoroutine { continuation ->
            val call = httpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isCancelled) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { res ->
                            if (!res.isSuccessful) {
                                continuation.resumeWithException(
                                    IOException("HTTP ${res.code} al consultar respaldo")
                                )
                                return
                            }
                            val rawBody = res.body.string()
                            if (rawBody.isBlank()) {
                                continuation.resumeWithException(
                                    IOException("Respuesta vacía en respaldo")
                                )
                                return
                            }
                            continuation.resume(rawBody)
                        }
                    } catch (e: Exception) {
                        if (!continuation.isCancelled) {
                            continuation.resumeWithException(e)
                        }
                    }
                }
            })
        }

    fun trimMemory(aggressive: Boolean = false) {
        val now = System.currentTimeMillis()
        memoryCache.removeIf { _, entry -> entry.expiresAtMs <= now }
        if (aggressive) {
            memoryCache.clear()
        } else {
            memoryCache.trimToSize(MAX_MEMORY_CACHE_ENTRIES / 2)
        }
    }

    companion object {
        private const val LOG_TAG = "ITunesFallback"
        private const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search"
        private const val SEARCH_RESULT_LIMIT = 5
        private const val MAX_REQUESTS_PER_MINUTE = 20
        private const val RATE_LIMIT_WINDOW_MS = 60_000L
        private const val DURATION_TOLERANCE_MS = 5_000L
        private const val MAX_MEMORY_CACHE_ENTRIES = 64
        private const val POSITIVE_CACHE_TTL_MS = 30 * 60_000L
        private const val NEGATIVE_CACHE_TTL_MS = 10 * 60_000L

        private val PAREN_NOISE_REGEX = Regex("""\s*[\(\[][^)\]]*(official|video|audio|lyrics|lyric|hd|4k|remaster|visualizer|mv|topic|tema)[^)\]]*[\)\]]""", RegexOption.IGNORE_CASE)
        private val FEAT_SUFFIX_REGEX = Regex("""\s+(feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
        private val NON_ALNUM_REGEX = Regex("""[^a-z0-9\s]+""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
        private val ARTIST_SPLIT_REGEX = Regex("""\s*(?:,|&|/|\bx\b|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b|\by\b)\s*""", RegexOption.IGNORE_CASE)
        private val ARTWORK_100_BB_REGEX = Regex("""100x100bb""", RegexOption.IGNORE_CASE)
        private val ARTWORK_100_REGEX = Regex("""100x100""", RegexOption.IGNORE_CASE)

        internal fun upgradeArtworkUrl100To600(rawUrl: String?): String? {
            val clean = rawUrl?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                ?: return null
            val upgraded = when {
                ARTWORK_100_BB_REGEX.containsMatchIn(clean) ->
                    clean.replace(ARTWORK_100_BB_REGEX, "600x600bb")
                ARTWORK_100_REGEX.containsMatchIn(clean) ->
                    clean.replace(ARTWORK_100_REGEX, "600x600")
                else -> clean
            }
            return if (upgraded.startsWith("http://")) {
                "https://" + upgraded.removePrefix("http://")
            } else {
                upgraded
            }
        }

        private fun selectStrictMatch(
            candidates: List<ITunesTrackItem>,
            expectedTitle: String,
            expectedArtist: String,
            expectedDurationMs: Long
        ): ITunesFallbackTrackMetadata? {
            if (expectedDurationMs <= 0L) return null
            val normExpectedTitle = normalizeMatchText(expectedTitle)
            val expectedArtists = splitNormalizedArtists(expectedArtist)
            if (normExpectedTitle.isEmpty() || expectedArtists.isEmpty()) return null

            return candidates.firstNotNullOfOrNull { item ->
                val rawTitle = item.trackName?.trim().orEmpty()
                val rawArtist = item.artistName?.trim().orEmpty()
                val durationMs = item.trackTimeMillis ?: 0L
                if (rawTitle.isEmpty() || rawArtist.isEmpty() || durationMs <= 0L) {
                    return@firstNotNullOfOrNull null
                }

                val durationDelta = abs(durationMs - expectedDurationMs)
                if (durationDelta > DURATION_TOLERANCE_MS) {
                    return@firstNotNullOfOrNull null
                }

                val normCandTitle = normalizeMatchText(rawTitle)
                if (normCandTitle != normExpectedTitle) {
                    return@firstNotNullOfOrNull null
                }

                val candArtists = splitNormalizedArtists(rawArtist)
                val artistMatches = expectedArtists.any { exp ->
                    candArtists.any { cand -> cand == exp }
                }
                if (!artistMatches) {
                    return@firstNotNullOfOrNull null
                }

                ITunesFallbackTrackMetadata(
                    title = rawTitle,
                    artist = rawArtist,
                    album = item.collectionName?.trim()?.takeIf { it.isNotBlank() },
                    durationMs = durationMs,
                    artworkUrl600 = upgradeArtworkUrl100To600(item.artworkUrl100)
                )
            }
        }

        internal fun normalizeMatchText(raw: String): String {
            val noAccents = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
                .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            val stripped = noAccents
                .replace(PAREN_NOISE_REGEX, "")
                .replace(FEAT_SUFFIX_REGEX, "")
                .lowercase(Locale.ROOT)
                .replace(NON_ALNUM_REGEX, " ")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
            return stripped
        }

        private fun splitNormalizedArtists(raw: String): Set<String> {
            return raw.split(ARTIST_SPLIT_REGEX)
                .map(::normalizeMatchText)
                .filter { it.isNotEmpty() }
                .toSet()
        }
    }
}
