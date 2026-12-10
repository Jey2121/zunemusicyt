package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.text.Html
import androidx.compose.runtime.Immutable
import com.example.data.local.database.LyricsCacheDao
import com.example.data.local.database.LyricsCacheEntity
import com.example.data.local.preferences.ZunePreferencesDataStore
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Línea individual de letra sincronizada o plana con soporte opcional para traducción y romanización.
 */
@Immutable
@Serializable
data class LyricLine(
    val timestampMs: Long,
    val text: String,
    val translatedText: String? = null,
    val romanizedText: String? = null,
    val translatedLang: String? = null
)

/**
 * Resultado resuelto por el motor interno de letras para una pista concreta.
 */
@Immutable
data class TrackLyrics(
    val trackId: String,
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val isInstrumental: Boolean = false
) {
    val hasLyrics: Boolean get() = lines.isNotEmpty()
}

/**
 * Motor interno y silencioso de letras sincronizadas para Zune Music.
 *
 * Cascada automática completamente transparente (sin intervención ni configuración de fuentes
 * por parte del usuario) con caché persistente en Room:
 * 1. Caché local en Room (`lyrics_cache`).
 * 2. Local: archivo `.lrc` hermano del audio y metadatos embebidos en MP3 (ID3v2 USLT/SYLT)
 *    o FLAC (Vorbis Comment LYRICS/UNSYNCEDLYRICS).
 * 3. LRCLIB API (`https://lrclib.net/api/get` con respaldo `/api/search`) vía `OkHttpClient`.
 * 4. YouTube Music (subtítulos/letras cronometradas vía `YouTubeMusicClient` / NewPipeExtractor).
 *
 * Además, conecta silenciosamente los interruptores de preferencias:
 * - `lyricsRomanizationEnabled`: genera y cachea en Room la transliteración fonética (`romanizedText`)
 *   para versos con escritura no latina (japonés, coreano, chino, cirílico, árabe, hebreo, griego, etc.).
 * - `lyricsTranslationEnabled`: traduce silenciosamente en segundo plano los versos cuyo idioma difiere
 *   del idioma del dispositivo (`Locale.getDefault().language`) y guarda el resultado en Room.
 */
@Singleton
class ZuneLyricsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lyricsCacheDao: LyricsCacheDao,
    private val youTubeMusicClient: YouTubeMusicClient,
    private val preferencesDataStore: ZunePreferencesDataStore
) {
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private val backgroundScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    @Volatile
    private var lastActiveTrack: Track? = null

    @Volatile
    private var lastAllowNetwork: Boolean = true

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    init {
        observeLyricEnrichmentPreferences()
    }

    /**
     * Observa cambios en `lyricsTranslationEnabled` y `lyricsRomanizationEnabled` para enriquecer
     * automáticamente en segundo plano la pista activa si el usuario activa alguno de los interruptores
     * mientras la canción ya está cargada.
     */
    private fun observeLyricEnrichmentPreferences() {
        backgroundScope.launch {
            preferencesDataStore.preferencesFlow
                .map { prefs ->
                    Triple(
                        prefs.lyricsTranslationEnabled,
                        prefs.lyricsRomanizationEnabled,
                        prefs.isOfflineMode
                    )
                }
                .distinctUntilChanged()
                .collectLatest { (translationEnabled, romanizationEnabled, offlineOnly) ->
                    val track = lastActiveTrack ?: return@collectLatest
                    if (!translationEnabled && !romanizationEnabled) return@collectLatest
                    val allowNet = lastAllowNetwork && !offlineOnly
                    runCatching {
                        val enriched = resolveLyricsForTrack(
                            track = track,
                            allowNetwork = allowNet,
                            enableTranslation = translationEnabled,
                            enableRomanization = romanizationEnabled
                        )
                        _liveEnrichedLyricsFlow.value = enriched
                    }
                }
        }
    }

    /**
     * Resuelve las letras de [track] siguiendo la cascada automática silenciosa, aplicando
     * romanización y traducción automática según `ZunePreferencesDataStore` y almacenando todo
     * en la caché de Room.
     */
    suspend fun resolveLyricsForTrack(
        track: Track,
        allowNetwork: Boolean = true,
        enableTranslation: Boolean? = null,
        enableRomanization: Boolean? = null,
        forceRefresh: Boolean = false
    ): TrackLyrics = withContext(ioDispatcher) {
        lastActiveTrack = track
        lastAllowNetwork = allowNetwork

        val prefs = runCatching { preferencesDataStore.preferencesFlow.first() }.getOrNull()
        val wantsTranslation = enableTranslation ?: (prefs?.lyricsTranslationEnabled ?: false)
        val wantsRomanization = enableRomanization ?: (prefs?.lyricsRomanizationEnabled ?: false)
        val targetLang = resolveDeviceLanguageCode()
        val cacheKey = buildCacheKey(track)

        // 0. Caché en Room (si forceRefresh es true, omite entradas vacías negativas para reintentar)
        val cached = runCatching { lyricsCacheDao.getByTrackKey(cacheKey) }.getOrNull()
        if (cached != null && isCacheFresh(cached)) {
            val cachedLines = runCatching {
                json.decodeFromString<List<LyricLine>>(cached.linesJson)
            }.getOrDefault(emptyList())

            if (cachedLines.isNotEmpty() || cached.isInstrumental) {
                val baseLyrics = TrackLyrics(
                    trackId = track.id,
                    lines = cachedLines,
                    isSynced = cached.isSynced,
                    isInstrumental = cached.isInstrumental
                )
                val (enrichedLines, didMutate) = enrichLinesIfRequested(
                    lines = baseLyrics.lines,
                    wantsRomanization = wantsRomanization,
                    wantsTranslation = wantsTranslation,
                    targetLang = targetLang,
                    allowNetwork = allowNetwork
                )
                val finalLyrics = baseLyrics.copy(lines = enrichedLines)
                if (didMutate) {
                    persistCache(cacheKey, finalLyrics)
                }
                _liveEnrichedLyricsFlow.value = finalLyrics
                return@withContext finalLyrics
            }

            if (!allowNetwork || !forceRefresh) {
                val emptyCached = TrackLyrics(
                    trackId = track.id,
                    lines = emptyList(),
                    isSynced = false,
                    isInstrumental = false
                )
                _liveEnrichedLyricsFlow.value = emptyCached
                return@withContext emptyCached
            }
        }

        // 1. Local: archivo .lrc hermano o letras embebidas en MP3/FLAC
        val localResult = resolveLocalLyrics(track)
        if (localResult != null && localResult.lines.isNotEmpty()) {
            val (enrichedLines, _) = enrichLinesIfRequested(
                lines = localResult.lines,
                wantsRomanization = wantsRomanization,
                wantsTranslation = wantsTranslation,
                targetLang = targetLang,
                allowNetwork = allowNetwork
            )
            val finalLyrics = localResult.copy(lines = enrichedLines)
            persistCache(cacheKey, finalLyrics)
            _liveEnrichedLyricsFlow.value = finalLyrics
            return@withContext finalLyrics
        }

        if (!allowNetwork) {
            val emptyOffline = TrackLyrics(
                trackId = track.id,
                lines = emptyList(),
                isSynced = false,
                isInstrumental = false
            )
            _liveEnrichedLyricsFlow.value = emptyOffline
            return@withContext emptyOffline
        }

        // 2. LRCLIB API (https://lrclib.net/api/get -> fallback /api/search)
        val lrclibResult = resolveFromLrclib(track)
        if (lrclibResult != null && (lrclibResult.lines.isNotEmpty() || lrclibResult.isInstrumental)) {
            val (enrichedLines, _) = enrichLinesIfRequested(
                lines = lrclibResult.lines,
                wantsRomanization = wantsRomanization,
                wantsTranslation = wantsTranslation,
                targetLang = targetLang,
                allowNetwork = allowNetwork
            )
            val finalLyrics = lrclibResult.copy(lines = enrichedLines)
            persistCache(cacheKey, finalLyrics)
            _liveEnrichedLyricsFlow.value = finalLyrics
            return@withContext finalLyrics
        }

        // 3. YouTube Music (subtítulos/letras cronometradas)
        val ytResult = resolveFromYouTubeMusic(track)
        if (ytResult != null && ytResult.lines.isNotEmpty()) {
            val (enrichedLines, _) = enrichLinesIfRequested(
                lines = ytResult.lines,
                wantsRomanization = wantsRomanization,
                wantsTranslation = wantsTranslation,
                targetLang = targetLang,
                allowNetwork = allowNetwork
            )
            val finalLyrics = ytResult.copy(lines = enrichedLines)
            persistCache(cacheKey, finalLyrics)
            _liveEnrichedLyricsFlow.value = finalLyrics
            return@withContext finalLyrics
        }

        val empty = TrackLyrics(
            trackId = track.id,
            lines = emptyList(),
            isSynced = false,
            isInstrumental = false
        )
        persistCache(cacheKey, empty)
        _liveEnrichedLyricsFlow.value = empty
        empty
    }

    // -------------------------------------------------------------------------
    // Enriquecimiento silencioso: Romanización y Traducción con caché en Room
    // -------------------------------------------------------------------------

    private fun enrichLinesIfRequested(
        lines: List<LyricLine>,
        wantsRomanization: Boolean,
        wantsTranslation: Boolean,
        targetLang: String,
        allowNetwork: Boolean
    ): Pair<List<LyricLine>, Boolean> {
        if (lines.isEmpty()) return lines to false

        var current = lines
        var mutated = false

        // 1. Romanización automática para caracteres no latinos
        if (wantsRomanization) {
            val (romanized, romChanged) = applyRomanization(current, allowNetwork = allowNetwork)
            if (romChanged) {
                current = romanized
                mutated = true
            }
        }

        // 2. Traducción silenciosa si el idioma difiere del idioma del dispositivo
        if (wantsTranslation && allowNetwork) {
            val (translated, transChanged) = applySilentTranslation(current, targetLang = targetLang)
            if (transChanged) {
                current = translated
                mutated = true
            }
        }

        return current to mutated
    }

    private fun applyRomanization(
        lines: List<LyricLine>,
        allowNetwork: Boolean
    ): Pair<List<LyricLine>, Boolean> {
        var changed = false
        val localPass = lines.map { line ->
            if (!line.romanizedText.isNullOrBlank()) {
                line
            } else if (!containsNonLatinScript(line.text)) {
                line
            } else {
                val localTranslit = romanizeOnDevice(line.text)
                if (!localTranslit.isNullOrBlank() && !containsComplexIdeographicScript(localTranslit)) {
                    changed = true
                    line.copy(romanizedText = localTranslit)
                } else {
                    line
                }
            }
        }

        // Para Kanji japonés, Hanzi chino, tailandés o devanagari, completa silenciosamente vía red
        if (!allowNetwork) return localPass to changed

        val indicesNeedingRemoteRom = localPass.indices.filter { idx ->
            val line = localPass[idx]
            line.romanizedText.isNullOrBlank() && containsNonLatinScript(line.text)
        }
        if (indicesNeedingRemoteRom.isEmpty()) return localPass to changed

        val updated = localPass.toMutableList()
        val batches = indicesNeedingRemoteRom.chunked(ROMANIZE_BATCH_SIZE)
        for (batchIndices in batches) {
            val sourceTexts = batchIndices.map { updated[it].text }
            val remoteResults = fetchRemoteRomanizationBatch(sourceTexts)
            if (remoteResults != null) {
                batchIndices.forEachIndexed { localIdx, lineIdx ->
                    val rom = remoteResults.getOrNull(localIdx)?.trim()
                    if (!rom.isNullOrBlank() && !rom.equals(updated[lineIdx].text, ignoreCase = true)) {
                        updated[lineIdx] = updated[lineIdx].copy(romanizedText = rom)
                        changed = true
                    }
                }
            } else {
                // Respaldo local parcial si la red falla
                for (lineIdx in batchIndices) {
                    val fallback = romanizeOnDevice(updated[lineIdx].text)
                    if (!fallback.isNullOrBlank()) {
                        updated[lineIdx] = updated[lineIdx].copy(romanizedText = fallback)
                        changed = true
                    }
                }
            }
        }

        return updated to changed
    }

    private fun applySilentTranslation(
        lines: List<LyricLine>,
        targetLang: String
    ): Pair<List<LyricLine>, Boolean> {
        val cleanTargetLang = normalizeLanguageCode(targetLang)
        if (cleanTargetLang.isBlank()) return lines to false

        val indicesNeedingTranslation = lines.indices.filter { idx ->
            val line = lines[idx]
            val alreadyCachedForLang = !line.translatedText.isNullOrBlank() &&
                (line.translatedLang == null || line.translatedLang.equals(cleanTargetLang, ignoreCase = true))
            !alreadyCachedForLang && line.text.any { it.isLetter() }
        }

        if (indicesNeedingTranslation.isEmpty()) return lines to false

        // Comprueba rápidamente el idioma de la letra con una muestra antes de traducir todos los lotes
        val sampleText = indicesNeedingTranslation
            .take(5)
            .joinToString("\n") { lines[it].text }
        val sampleProbe = fetchRemoteTranslationBatch(
            sourceLines = listOf(sampleText),
            targetLang = cleanTargetLang
        )
        val detectedLang = sampleProbe?.detectedSourceLang?.let(::normalizeLanguageCode)
        if (detectedLang != null && detectedLang.equals(cleanTargetLang, ignoreCase = true)) {
            return lines to false
        }

        val updated = lines.toMutableList()
        var changed = false

        val batches = buildCharLimitedBatches(indicesNeedingTranslation, updated, MAX_TRANSLATE_BATCH_CHARS, TRANSLATE_BATCH_SIZE)
        for (batchIndices in batches) {
            val batchTexts = batchIndices.map { updated[it].text }
            val batchResult = fetchRemoteTranslationBatch(batchTexts, cleanTargetLang) ?: continue
            val batchDetected = batchResult.detectedSourceLang?.let(::normalizeLanguageCode)
            if (batchDetected != null && batchDetected.equals(cleanTargetLang, ignoreCase = true)) {
                continue
            }

            batchIndices.forEachIndexed { localIdx, lineIdx ->
                val translated = batchResult.translatedLines.getOrNull(localIdx)?.trim()
                val original = updated[lineIdx].text.trim()
                if (!translated.isNullOrBlank() && !isEffectivelySameText(original, translated)) {
                    updated[lineIdx] = updated[lineIdx].copy(
                        translatedText = translated,
                        translatedLang = cleanTargetLang
                    )
                    changed = true
                }
            }
        }

        return updated to changed
    }

    private fun buildCharLimitedBatches(
        indices: List<Int>,
        lines: List<LyricLine>,
        maxChars: Int,
        maxLines: Int
    ): List<List<Int>> {
        val result = mutableListOf<List<Int>>()
        var currentBatch = mutableListOf<Int>()
        var currentChars = 0

        for (idx in indices) {
            val lineLen = lines[idx].text.length + 2
            if (currentBatch.isNotEmpty() && (currentBatch.size >= maxLines || currentChars + lineLen > maxChars)) {
                result += currentBatch
                currentBatch = mutableListOf()
                currentChars = 0
            }
            currentBatch += idx
            currentChars += lineLen
        }
        if (currentBatch.isNotEmpty()) {
            result += currentBatch
        }
        return result
    }

    private data class RemoteTranslationBatch(
        val detectedSourceLang: String?,
        val translatedLines: List<String>
    )

    /**
     * Traduce silenciosamente un lote de versos usando el endpoint gratuito de traducción
     * (`translate.googleapis.com/translate_a/single`), preservando la alineación línea por línea.
     */
    private fun fetchRemoteTranslationBatch(
        sourceLines: List<String>,
        targetLang: String
    ): RemoteTranslationBatch? {
        if (sourceLines.isEmpty()) return null
        return runCatching {
            val payload = sourceLines.joinToString("\n")
            val url = TRANSLATE_ENDPOINT.toHttpUrl().newBuilder()
                .addQueryParameter("client", "gtx")
                .addQueryParameter("sl", "auto")
                .addQueryParameter("tl", targetLang)
                .addQueryParameter("dt", "t")
                .addQueryParameter("q", payload)
                .build()

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body.string()
                if (body.isBlank()) return@runCatching null

                val root = json.parseToJsonElement(body).jsonArray
                val detectedLang = root.getOrNull(2)?.let { elem ->
                    (elem as? JsonPrimitive)?.contentOrNull
                }
                val sentences = root.getOrNull(0)?.jsonArray ?: return@runCatching null
                val combined = StringBuilder()
                for (entry in sentences) {
                    val arr = entry as? JsonArray ?: continue
                    val chunk = arr.getOrNull(0)?.jsonPrimitive?.contentOrNull
                    if (!chunk.isNullOrEmpty()) {
                        combined.append(chunk)
                    }
                }
                val splitLines = combined.toString().split("\n")
                val aligned = if (splitLines.size == sourceLines.size) {
                    splitLines
                } else {
                    sourceLines.indices.map { i -> splitLines.getOrNull(i).orEmpty() }
                }
                RemoteTranslationBatch(
                    detectedSourceLang = detectedLang,
                    translatedLines = aligned
                )
            }
        }.getOrNull()
    }

    /**
     * Obtiene silenciosamente la romanización fonética (`dt=rm`) para versos en escrituras
     * ideográficas o complejas (japonés con kanji, chino, tailandés, devanagari, etc.).
     */
    private fun fetchRemoteRomanizationBatch(sourceLines: List<String>): List<String>? {
        if (sourceLines.isEmpty()) return null
        return runCatching {
            val payload = sourceLines.joinToString("\n")
            val url = TRANSLATE_ENDPOINT.toHttpUrl().newBuilder()
                .addQueryParameter("client", "gtx")
                .addQueryParameter("sl", "auto")
                .addQueryParameter("tl", "en")
                .addQueryParameter("dt", "rm")
                .addQueryParameter("q", payload)
                .build()

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body.string()
                if (body.isBlank()) return@runCatching null

                val root = json.parseToJsonElement(body).jsonArray
                val sentences = root.getOrNull(0)?.jsonArray ?: return@runCatching null
                val combined = StringBuilder()
                for (entry in sentences) {
                    val arr = entry as? JsonArray ?: continue
                    val rom = arr.getOrNull(3)?.jsonPrimitive?.contentOrNull
                        ?: arr.getOrNull(2)?.jsonPrimitive?.contentOrNull
                    if (!rom.isNullOrBlank()) {
                        if (combined.isNotEmpty() && !combined.endsWith("\n")) {
                            combined.append("\n")
                        }
                        combined.append(rom)
                    }
                }
                val rawRom = combined.toString().trim()
                if (rawRom.isEmpty()) return@runCatching null

                val splitLines = rawRom.split("\n")
                if (splitLines.size == sourceLines.size) {
                    splitLines
                } else {
                    sourceLines.indices.map { i -> splitLines.getOrNull(i).orEmpty() }
                }
            }
        }.getOrNull()
    }

    private fun resolveDeviceLanguageCode(): String {
        val raw = Locale.getDefault().language.orEmpty()
        return normalizeLanguageCode(raw).ifBlank { "es" }
    }

    private fun normalizeLanguageCode(raw: String): String {
        return raw.trim()
            .lowercase(Locale.ROOT)
            .substringBefore('-')
            .substringBefore('_')
    }

    private fun isEffectivelySameText(original: String, translated: String): Boolean {
        val cleanA = original.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]"), "")
        val cleanB = translated.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]"), "")
        return cleanA.isNotEmpty() && cleanA == cleanB
    }

    private suspend fun persistCache(cacheKey: String, result: TrackLyrics) {
        runCatching {
            lyricsCacheDao.upsert(
                LyricsCacheEntity(
                    trackKey = cacheKey,
                    linesJson = json.encodeToString(result.lines),
                    isSynced = result.isSynced,
                    isInstrumental = result.isInstrumental,
                    cachedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
    }

    private fun isCacheFresh(entity: LyricsCacheEntity): Boolean {
        val ageMs = System.currentTimeMillis() - entity.cachedAtEpochMs
        val hasContent = entity.isInstrumental || entity.linesJson.length > 4
        return if (hasContent) {
            ageMs < POSITIVE_CACHE_TTL_MS
        } else {
            ageMs < NEGATIVE_CACHE_TTL_MS
        }
    }

    private fun buildCacheKey(track: Track): String {
        return track.id.ifBlank {
            "${track.artist.lowercase(Locale.ROOT)}|${track.title.lowercase(Locale.ROOT)}"
        }
    }

    // -------------------------------------------------------------------------
    // Paso 1 de cascada: Local (.lrc hermano + metadatos embebidos MP3 / FLAC)
    // -------------------------------------------------------------------------

    private fun resolveLocalLyrics(track: Track): TrackLyrics? {
        if (!track.isLocal && !track.mediaUri.startsWith("file://") && !track.mediaUri.startsWith("content://")) {
            return null
        }

        val audioFile = resolveLocalAudioFile(track.mediaUri)

        // 1A. Archivo hermano .lrc con el mismo nombre del audio
        if (audioFile != null && audioFile.exists() && audioFile.isFile) {
            val lrcCandidate = findSiblingLrcFile(audioFile)
            if (lrcCandidate != null) {
                val rawLrc = runCatching { lrcCandidate.readText(Charsets.UTF_8) }.getOrNull()
                if (!rawLrc.isNullOrBlank()) {
                    val parsed = parseLrcOrPlain(rawLrc, track.durationMs)
                    if (parsed.first.isNotEmpty()) {
                        return TrackLyrics(
                            trackId = track.id,
                            lines = parsed.first,
                            isSynced = parsed.second
                        )
                    }
                }
            }
        }

        // 1B. Letras embebidas en pistas MP3 (ID3v2 USLT/SYLT) o FLAC (Vorbis Comment LYRICS)
        val embeddedRaw = extractEmbeddedLyrics(track, audioFile)
        if (!embeddedRaw.isNullOrBlank()) {
            val parsed = parseLrcOrPlain(embeddedRaw, track.durationMs)
            if (parsed.first.isNotEmpty()) {
                return TrackLyrics(
                    trackId = track.id,
                    lines = parsed.first,
                    isSynced = parsed.second
                )
            }
        }

        return null
    }

    private fun resolveLocalAudioFile(mediaUri: String): File? {
        if (mediaUri.isBlank()) return null
        return runCatching {
            val uri = Uri.parse(mediaUri)
            when (uri.scheme?.lowercase(Locale.ROOT)) {
                "file" -> uri.path?.let { File(it) }
                "content" -> {
                    context.contentResolver.query(
                        uri,
                        arrayOf(MediaStore.Audio.Media.DATA),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                            if (idx >= 0) {
                                cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { File(it) }
                            } else {
                                null
                            }
                        } else {
                            null
                        }
                    }
                }
                else -> {
                    val file = File(mediaUri)
                    if (file.exists()) file else null
                }
            }
        }.getOrNull()
    }

    private fun findSiblingLrcFile(audioFile: File): File? {
        val parent = audioFile.parentFile ?: return null
        val baseName = audioFile.nameWithoutExtension
        if (baseName.isBlank()) return null

        val canonicalParent = runCatching { parent.canonicalPath }.getOrNull() ?: return null
        val candidates = listOf(
            File(parent, "$baseName.lrc"),
            File(parent, "$baseName.LRC")
        )
        return candidates.firstOrNull { candidate ->
            val canonicalCandidate = runCatching { candidate.canonicalPath }.getOrNull()
            canonicalCandidate != null &&
                canonicalCandidate.startsWith(canonicalParent) &&
                candidate.exists() &&
                candidate.isFile &&
                candidate.canRead()
        }
    }

    private fun extractEmbeddedLyrics(track: Track, audioFile: File?): String? {
        val streamProvider: () -> InputStream? = {
            runCatching {
                when {
                    audioFile != null && audioFile.exists() && audioFile.canRead() -> audioFile.inputStream()
                    track.mediaUri.startsWith("content://") ->
                        context.contentResolver.openInputStream(Uri.parse(track.mediaUri))
                    else -> null
                }
            }.getOrNull()
        }

        val format = track.audioFormat
        if (format == AudioFormat.MP3 || audioFile?.extension.equals("mp3", ignoreCase = true)) {
            streamProvider()?.use { input ->
                val mp3Lyrics = parseId3v2Lyrics(input)
                if (!mp3Lyrics.isNullOrBlank()) return mp3Lyrics
            }
        }

        if (format == AudioFormat.FLAC || audioFile?.extension.equals("flac", ignoreCase = true)) {
            streamProvider()?.use { input ->
                val flacLyrics = parseFlacVorbisLyrics(input)
                if (!flacLyrics.isNullOrBlank()) return flacLyrics
            }
        }

        if (format == AudioFormat.UNKNOWN) {
            streamProvider()?.use { input ->
                val head = ByteArray(4)
                val read = input.read(head)
                if (read == 4) {
                    val magic = String(head, Charsets.ISO_8859_1)
                    if (magic.startsWith("ID3")) {
                        streamProvider()?.use { fresh -> return parseId3v2Lyrics(fresh) }
                    } else if (magic == "fLaC") {
                        streamProvider()?.use { fresh -> return parseFlacVorbisLyrics(fresh) }
                    }
                }
            }
        }

        return null
    }

    /**
     * Lector ligero de etiquetas ID3v2 (v2.3 y v2.4) para frames `SYLT` (sincronizadas) y `USLT`.
     */
    private fun parseId3v2Lyrics(input: InputStream): String? {
        val header = ByteArray(10)
        if (input.readFullySafe(header) < 10) return null
        if (header[0].toInt().toChar() != 'I' ||
            header[1].toInt().toChar() != 'D' ||
            header[2].toInt().toChar() != '3'
        ) {
            return null
        }

        val majorVersion = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = decodeSynchsafeInt(header, 6).coerceAtMost(MAX_TAG_READ_BYTES)
        if (tagSize <= 0) return null

        val tagBytes = ByteArray(tagSize)
        val bytesRead = input.readFullySafe(tagBytes)
        if (bytesRead <= 0) return null

        var offset = 0
        if ((flags and 0x40) != 0 && offset + 4 <= bytesRead) {
            val extSize = if (majorVersion >= 4) {
                decodeSynchsafeInt(tagBytes, offset)
            } else {
                decodeBigEndianInt(tagBytes, offset) + 4
            }
            offset += extSize.coerceAtLeast(0)
        }

        var unsyncedFallback: String? = null

        while (offset + 10 <= bytesRead) {
            val frameId = String(tagBytes, offset, 4, Charsets.ISO_8859_1)
            if (frameId.all { it == '\u0000' }) break

            val frameSize = if (majorVersion >= 4) {
                decodeSynchsafeInt(tagBytes, offset + 4)
            } else {
                decodeBigEndianInt(tagBytes, offset + 4)
            }
            offset += 10
            if (frameSize <= 0 || offset + frameSize > bytesRead) break

            when (frameId) {
                "SYLT" -> {
                    val syncedLrc = decodeId3SyltFrame(tagBytes, offset, frameSize)
                    if (!syncedLrc.isNullOrBlank()) return syncedLrc
                }
                "USLT" -> {
                    val text = decodeId3UsltFrame(tagBytes, offset, frameSize)
                    if (!text.isNullOrBlank()) {
                        if (LRC_LINE_REGEX.containsMatchIn(text)) {
                            return text
                        }
                        if (unsyncedFallback == null) {
                            unsyncedFallback = text
                        }
                    }
                }
            }
            offset += frameSize
        }

        return unsyncedFallback
    }

    private fun decodeId3UsltFrame(data: ByteArray, start: Int, length: Int): String? {
        if (length <= 5) return null
        val encoding = data[start].toInt() and 0xFF
        val charset = id3Charset(encoding)
        val isTwoByteNull = encoding == 1 || encoding == 2

        var cursor = start + 4
        val end = start + length

        cursor = skipNullTerminated(data, cursor, end, isTwoByteNull)
        if (cursor >= end) return null

        return decodeId3String(data, cursor, end - cursor, encoding, charset).trim()
    }

    private fun decodeId3SyltFrame(data: ByteArray, start: Int, length: Int): String? {
        if (length <= 8) return null
        val encoding = data[start].toInt() and 0xFF
        val charset = id3Charset(encoding)
        val isTwoByteNull = encoding == 1 || encoding == 2
        val timestampFormat = data[start + 4].toInt() and 0xFF
        if (timestampFormat != 2) return null

        var cursor = start + 6
        val end = start + length
        cursor = skipNullTerminated(data, cursor, end, isTwoByteNull)

        val lrcBuilder = StringBuilder()
        while (cursor < end) {
            val textStart = cursor
            val textEnd = findNullTerminator(data, cursor, end, isTwoByteNull)
            val nextAfterNull = if (isTwoByteNull) textEnd + 2 else textEnd + 1
            if (nextAfterNull + 4 > end) break

            val lyricText = decodeId3String(data, textStart, textEnd - textStart, encoding, charset)
                .replace('\r', ' ')
                .replace('\n', ' ')
                .trim()
            val timestampMs = decodeBigEndianInt(data, nextAfterNull).toLong() and 0xFFFFFFFFL
            cursor = nextAfterNull + 4

            if (lyricText.isNotEmpty()) {
                val mins = timestampMs / 60_000L
                val secs = (timestampMs % 60_000L) / 1000L
                val hundredths = (timestampMs % 1000L) / 10L
                lrcBuilder.append(
                    String.format(Locale.US, "[%02d:%02d.%02d]%s\n", mins, secs, hundredths, lyricText)
                )
            }
        }
        return lrcBuilder.toString().takeIf { it.isNotBlank() }
    }

    /**
     * Lector ligero de bloques Vorbis Comment en archivos FLAC buscando `LYRICS` o `UNSYNCEDLYRICS`.
     */
    private fun parseFlacVorbisLyrics(input: InputStream): String? {
        val signature = ByteArray(4)
        if (input.readFullySafe(signature) < 4) return null
        if (String(signature, Charsets.ISO_8859_1) != "fLaC") return null

        var isLast = false
        while (!isLast) {
            val blockHeader = ByteArray(4)
            if (input.readFullySafe(blockHeader) < 4) break
            val firstByte = blockHeader[0].toInt() and 0xFF
            isLast = (firstByte and 0x80) != 0
            val blockType = firstByte and 0x7F
            val blockLength = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)

            if (blockType == 4 && blockLength in 8..MAX_TAG_READ_BYTES) {
                val payload = ByteArray(blockLength)
                if (input.readFullySafe(payload) < blockLength) break
                val found = extractLyricsFromVorbisComment(payload)
                if (!found.isNullOrBlank()) return found
            } else {
                var remaining = blockLength.toLong()
                while (remaining > 0L) {
                    val skipped = input.skip(remaining)
                    if (skipped <= 0L) break
                    remaining -= skipped
                }
            }
        }
        return null
    }

    private fun extractLyricsFromVorbisComment(payload: ByteArray): String? {
        val buffer = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        if (buffer.remaining() < 8) return null
        val vendorLength = buffer.int
        if (vendorLength < 0 || vendorLength > buffer.remaining()) return null
        buffer.position(buffer.position() + vendorLength)

        if (buffer.remaining() < 4) return null
        val commentCount = buffer.int.coerceAtMost(512)
        var fallback: String? = null

        repeat(commentCount) {
            if (buffer.remaining() < 4) return fallback
            val commentLen = buffer.int
            if (commentLen < 0 || commentLen > buffer.remaining()) return fallback
            val bytes = ByteArray(commentLen)
            buffer.get(bytes)
            val entry = String(bytes, Charsets.UTF_8)
            val sep = entry.indexOf('=')
            if (sep > 0) {
                val key = entry.substring(0, sep).uppercase(Locale.ROOT)
                val value = entry.substring(sep + 1).trim()
                if (value.isNotBlank() && (key == "LYRICS" || key == "SYNCEDLYRICS" || key == "UNSYNCEDLYRICS")) {
                    if (LRC_LINE_REGEX.containsMatchIn(value)) return value
                    if (fallback == null) fallback = value
                }
            }
        }
        return fallback
    }

    // -------------------------------------------------------------------------
    // Paso 2 de cascada: LRCLIB API (https://lrclib.net/api/get y /api/search)
    // -------------------------------------------------------------------------

    private fun resolveFromLrclib(track: Track): TrackLyrics? {
        val cleanTitle = sanitizeQueryComponent(track.title)
        val cleanArtist = sanitizeQueryComponent(track.artist)
            .takeUnless(::isPlaceholderArtist)
            .orEmpty()
        val primaryArtist = extractPrimaryArtist(cleanArtist)
        if (cleanTitle.isBlank()) return null

        val cleanAlbum = sanitizeQueryComponent(track.album)
            .takeUnless {
                it.equals("YouTube Music", ignoreCase = true) ||
                    it.equals("Álbum desconocido", ignoreCase = true) ||
                    it.equals("Unknown", ignoreCase = true) ||
                    it.equals("Unknown Album", ignoreCase = true)
            }
            .orEmpty()
        val durationSec = (track.durationMs / 1000L).takeIf { it in 10L..3600L }

        // 2A. Búsqueda exacta /api/get con título + artista
        if (cleanArtist.isNotBlank()) {
            val directMatch = fetchLrclibGet(
                trackName = cleanTitle,
                artistName = cleanArtist,
                albumName = cleanAlbum,
                durationSec = durationSec
            )
            if (directMatch != null) {
                val mapped = mapLrclibDtoToTrackLyrics(track, directMatch)
                if (mapped != null) return mapped
            }

            if (primaryArtist.isNotBlank() && !primaryArtist.equals(cleanArtist, ignoreCase = true)) {
                val primaryDirect = fetchLrclibGet(
                    trackName = cleanTitle,
                    artistName = primaryArtist,
                    albumName = cleanAlbum,
                    durationSec = durationSec
                )
                if (primaryDirect != null) {
                    val mapped = mapLrclibDtoToTrackLyrics(track, primaryDirect)
                    if (mapped != null) return mapped
                }
            }
        }

        // 2B. Búsqueda estructurada /api/search?track_name=&artist_name=
        val structuredCandidates = fetchLrclibSearch(
            trackName = cleanTitle,
            artistName = primaryArtist.ifBlank { cleanArtist }
        )
        selectBestLrclibCandidate(
            candidates = structuredCandidates,
            expectedTitle = cleanTitle,
            expectedArtist = primaryArtist.ifBlank { cleanArtist },
            expectedDurationSec = durationSec
        )?.let { candidate ->
            mapLrclibDtoToTrackLyrics(track, candidate)?.let { return it }
        }

        // 2C. Respaldo por consulta libre ?q= (cubre colaboraciones, guiones o metadatos parciales)
        val broadQuery = listOf(primaryArtist.ifBlank { cleanArtist }, cleanTitle)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val broadCandidates = fetchLrclibQuerySearch(broadQuery)
        selectBestLrclibCandidate(
            candidates = broadCandidates,
            expectedTitle = cleanTitle,
            expectedArtist = primaryArtist.ifBlank { cleanArtist },
            expectedDurationSec = durationSec
        )?.let { candidate ->
            mapLrclibDtoToTrackLyrics(track, candidate)?.let { return it }
        }

        // 2D. Último respaldo solo por título cuando el artista difiere (ej. remixes o canales Topic)
        if (primaryArtist.isNotBlank()) {
            val titleOnlyCandidates = fetchLrclibQuerySearch(cleanTitle)
            selectBestLrclibCandidate(
                candidates = titleOnlyCandidates,
                expectedTitle = cleanTitle,
                expectedArtist = primaryArtist,
                expectedDurationSec = durationSec
            )?.let { candidate ->
                mapLrclibDtoToTrackLyrics(track, candidate)?.let { return it }
            }
        }

        return null
    }

    private fun isPlaceholderArtist(artist: String): Boolean {
        val normalized = artist.trim().lowercase(Locale.ROOT)
        return normalized.isBlank() ||
            normalized == "artista desconocido" ||
            normalized == "unknown artist" ||
            normalized == "unknown" ||
            normalized == "<unknown>" ||
            normalized == "various artists"
    }

    private fun extractPrimaryArtist(artist: String): String {
        if (artist.isBlank()) return ""
        return artist
            .split(Regex("\\s*(?:,|&|/|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bwith\\b|\\bx\\b)\\s*", RegexOption.IGNORE_CASE))
            .firstOrNull()
            ?.trim()
            .orEmpty()
    }

    private fun fetchLrclibGet(
        trackName: String,
        artistName: String,
        albumName: String,
        durationSec: Long?
    ): LrcLibResponseDto? {
        return runCatching {
            val urlBuilder = LRCLIB_GET_URL.toHttpUrl().newBuilder()
                .addQueryParameter("track_name", trackName)
                .addQueryParameter("artist_name", artistName)
            if (albumName.isNotBlank()) {
                urlBuilder.addQueryParameter("album_name", albumName)
            }
            if (durationSec != null) {
                urlBuilder.addQueryParameter("duration", durationSec.toString())
            }

            val request = Request.Builder()
                .url(urlBuilder.build())
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body.string()
                if (body.isBlank()) return@runCatching null
                json.decodeFromString<LrcLibResponseDto>(body)
            }
        }.getOrNull()
    }

    private fun fetchLrclibSearch(
        trackName: String,
        artistName: String
    ): List<LrcLibResponseDto> {
        return runCatching {
            val urlBuilder = LRCLIB_SEARCH_URL.toHttpUrl().newBuilder()
                .addQueryParameter("track_name", trackName)
            if (artistName.isNotBlank() && !isPlaceholderArtist(artistName)) {
                urlBuilder.addQueryParameter("artist_name", artistName)
            }

            val request = Request.Builder()
                .url(urlBuilder.build())
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching emptyList()
                val body = response.body.string()
                if (body.isBlank()) return@runCatching emptyList()
                json.decodeFromString<List<LrcLibResponseDto>>(body)
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchLrclibQuerySearch(query: String): List<LrcLibResponseDto> {
        val clean = query.trim()
        if (clean.isBlank()) return emptyList()
        return runCatching {
            val url = LRCLIB_SEARCH_URL.toHttpUrl().newBuilder()
                .addQueryParameter("q", clean)
                .build()

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching emptyList()
                val body = response.body.string()
                if (body.isBlank()) return@runCatching emptyList()
                json.decodeFromString<List<LrcLibResponseDto>>(body)
            }
        }.getOrDefault(emptyList())
    }

    private fun selectBestLrclibCandidate(
        candidates: List<LrcLibResponseDto>,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Long?
    ): LrcLibResponseDto? {
        if (candidates.isEmpty()) return null
        val normTitle = normalizeMatchToken(expectedTitle)
        val normArtist = normalizeMatchToken(expectedArtist)

        val validCandidates = candidates.filter { item ->
            !item.syncedLyrics.isNullOrBlank() ||
                !item.plainLyrics.isNullOrBlank() ||
                item.instrumental
        }
        if (validCandidates.isEmpty()) return null

        return validCandidates.maxByOrNull { item ->
            val syncedScore = if (!item.syncedLyrics.isNullOrBlank()) 200 else 0
            val plainScore = if (!item.plainLyrics.isNullOrBlank()) 90 else 0
            val instrumentalScore = if (item.instrumental && item.syncedLyrics.isNullOrBlank() && item.plainLyrics.isNullOrBlank()) 35 else 0

            val itemTitle = normalizeMatchToken(item.trackName.orEmpty())
            val titleScore = when {
                normTitle.isNotEmpty() && itemTitle == normTitle -> 90
                normTitle.isNotEmpty() && (itemTitle.contains(normTitle) || normTitle.contains(itemTitle)) -> 55
                else -> -20
            }

            val itemArtist = normalizeMatchToken(item.artistName.orEmpty())
            val artistScore = when {
                normArtist.isBlank() -> 0
                itemArtist == normArtist -> 80
                itemArtist.contains(normArtist) || normArtist.contains(itemArtist) -> 50
                else -> -15
            }

            val durationScore = if (expectedDurationSec != null && item.duration != null) {
                val diff = abs(item.duration - expectedDurationSec.toDouble())
                when {
                    diff <= 3.0 -> 55
                    diff <= 8.0 -> 35
                    diff <= 20.0 -> 15
                    else -> -25
                }
            } else {
                0
            }

            syncedScore + plainScore + instrumentalScore + titleScore + artistScore + durationScore
        }
    }

    private fun normalizeMatchToken(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
    }

    private fun mapLrclibDtoToTrackLyrics(
        track: Track,
        dto: LrcLibResponseDto
    ): TrackLyrics? {
        if (dto.instrumental && dto.syncedLyrics.isNullOrBlank() && dto.plainLyrics.isNullOrBlank()) {
            return TrackLyrics(
                trackId = track.id,
                lines = emptyList(),
                isSynced = true,
                isInstrumental = true
            )
        }

        val syncedRaw = dto.syncedLyrics?.trim().orEmpty()
        if (syncedRaw.isNotEmpty()) {
            val parsedSynced = parseLrcSyncedLines(syncedRaw)
            if (parsedSynced.isNotEmpty()) {
                return TrackLyrics(
                    trackId = track.id,
                    lines = parsedSynced,
                    isSynced = true,
                    isInstrumental = false
                )
            }
        }

        val plainRaw = dto.plainLyrics?.trim().orEmpty()
        if (plainRaw.isNotEmpty()) {
            val plainLines = buildEstimatedPlainLines(plainRaw, track.durationMs)
            if (plainLines.isNotEmpty()) {
                return TrackLyrics(
                    trackId = track.id,
                    lines = plainLines,
                    isSynced = false,
                    isInstrumental = false
                )
            }
        }

        return null
    }

    // -------------------------------------------------------------------------
    // Paso 3 de cascada: YouTube Music (subtítulos/letras cronometradas)
    // -------------------------------------------------------------------------

    private suspend fun resolveFromYouTubeMusic(track: Track): TrackLyrics? {
        val targetVideoId = track.videoId
            ?.takeIf { it.isNotBlank() }
            ?: run {
                val query = "${sanitizeQueryComponent(track.artist)} ${sanitizeQueryComponent(track.title)}".trim()
                if (query.isBlank()) null
                else youTubeMusicClient.searchTracks(query = query, limit = 1)
                    .getOrNull()
                    ?.firstOrNull()
                    ?.videoId
            }
            ?: return null

        val payload = youTubeMusicClient.fetchBestSubtitlePayload(targetVideoId) ?: return null
        val parsed = parseYouTubeSubtitles(payload.rawContent, payload.formatExtension)
        if (parsed.isEmpty()) return null

        return TrackLyrics(
            trackId = track.id,
            lines = parsed,
            isSynced = true,
            isInstrumental = false
        )
    }

    private fun parseYouTubeSubtitles(raw: String, formatExtension: String): List<LyricLine> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()

        val result = mutableListOf<LyricLine>()

        if (formatExtension == "vtt" || trimmed.startsWith("WEBVTT", ignoreCase = true)) {
            val blocks = trimmed.split(Regex("\\r?\\n\\r?\\n"))
            for (block in blocks) {
                val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
                val timeIdx = lines.indexOfFirst { "-->" in it }
                if (timeIdx >= 0 && timeIdx + 1 < lines.size) {
                    val startToken = lines[timeIdx].substringBefore("-->").trim()
                    val startMs = parseClockTimestampMs(startToken) ?: continue
                    val captionText = lines.drop(timeIdx + 1)
                        .joinToString(" ")
                        .replace(HTML_TAG_REGEX, "")
                        .let(::decodeHtmlEntities)
                        .trim()
                    if (captionText.isNotEmpty() && !isNoiseCaption(captionText)) {
                        result += LyricLine(timestampMs = startMs, text = captionText)
                    }
                }
            }
            if (result.isNotEmpty()) return deduplicateTimedLines(result)
        }

        YT_P_MILLIS_REGEX.findAll(trimmed).forEach { match ->
            val startMs = match.groupValues[1].toLongOrNull() ?: return@forEach
            val cleaned = cleanXmlCaptionText(match.groupValues[2])
            if (cleaned.isNotEmpty() && !isNoiseCaption(cleaned)) {
                result += LyricLine(timestampMs = startMs, text = cleaned)
            }
        }
        if (result.isNotEmpty()) return deduplicateTimedLines(result)

        YT_TEXT_SEC_REGEX.findAll(trimmed).forEach { match ->
            val startSec = match.groupValues[1].toDoubleOrNull() ?: return@forEach
            val cleaned = cleanXmlCaptionText(match.groupValues[2])
            if (cleaned.isNotEmpty() && !isNoiseCaption(cleaned)) {
                result += LyricLine(timestampMs = (startSec * 1000.0).toLong(), text = cleaned)
            }
        }
        if (result.isNotEmpty()) return deduplicateTimedLines(result)

        TTML_BEGIN_REGEX.findAll(trimmed).forEach { match ->
            val startMs = parseClockTimestampMs(match.groupValues[1]) ?: return@forEach
            val cleaned = cleanXmlCaptionText(match.groupValues[2])
            if (cleaned.isNotEmpty() && !isNoiseCaption(cleaned)) {
                result += LyricLine(timestampMs = startMs, text = cleaned)
            }
        }
        return deduplicateTimedLines(result)
    }

    private fun cleanXmlCaptionText(rawFragment: String): String {
        return rawFragment
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
            .replace(HTML_TAG_REGEX, "")
            .let(::decodeHtmlEntities)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        return runCatching {
            Html.fromHtml(input, Html.FROM_HTML_MODE_LEGACY).toString()
        }.getOrDefault(
            input
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        )
    }

    private fun isNoiseCaption(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT).trim()
        return lower == "[music]" ||
            lower == "[música]" ||
            lower == "(music)" ||
            lower == "(música)" ||
            lower == "♪" ||
            lower == "♪♪"
    }

    private fun deduplicateTimedLines(lines: List<LyricLine>): List<LyricLine> {
        val sorted = lines.sortedBy { it.timestampMs }
        val merged = mutableListOf<LyricLine>()
        for (line in sorted) {
            val previous = merged.lastOrNull()
            if (previous != null && previous.text.equals(line.text, ignoreCase = true) &&
                abs(line.timestampMs - previous.timestampMs) < 600L
            ) {
                continue
            }
            merged += line
        }
        return merged
    }

    // -------------------------------------------------------------------------
    // Parser LRC / Texto plano + Transliteración fonética en dispositivo
    // -------------------------------------------------------------------------

    private fun parseLrcOrPlain(raw: String, durationMs: Long): Pair<List<LyricLine>, Boolean> {
        val synced = parseLrcSyncedLines(raw)
        if (synced.isNotEmpty()) {
            return synced to true
        }
        val plain = buildEstimatedPlainLines(raw, durationMs)
        return plain to false
    }

    private fun parseLrcSyncedLines(rawLrc: String): List<LyricLine> {
        var offsetMs = 0L
        val entries = mutableListOf<Pair<Long, String>>()

        rawLrc.lines().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach

            val offsetMatch = LRC_OFFSET_REGEX.find(trimmed)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }

            val timeMatches = LRC_TIMESTAMP_REGEX.findAll(trimmed).toList()
            if (timeMatches.isEmpty()) return@forEach

            val lyricText = LRC_TIMESTAMP_REGEX.replace(trimmed, "")
                .replace(ENHANCED_WORD_TAG_REGEX, "")
                .replace(Regex("\\s+"), " ")
                .trim()

            if (lyricText.isEmpty()) return@forEach

            for (match in timeMatches) {
                val mins = match.groupValues[1].toLongOrNull() ?: continue
                val secs = match.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = match.groupValues[3]
                val fracMs = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val ts = (mins * 60_000L + secs * 1000L + fracMs - offsetMs).coerceAtLeast(0L)
                entries += ts to lyricText
            }
        }

        if (entries.isEmpty()) return emptyList()

        val sorted = entries.sortedBy { it.first }
        val collapsed = mutableListOf<LyricLine>()
        for ((ts, text) in sorted) {
            val prev = collapsed.lastOrNull()
            if (prev != null && prev.timestampMs == ts && prev.translatedText == null && !prev.text.equals(text, ignoreCase = true)) {
                collapsed[collapsed.lastIndex] = prev.copy(translatedText = text)
            } else {
                collapsed += LyricLine(timestampMs = ts, text = text)
            }
        }
        return collapsed
    }

    private fun buildEstimatedPlainLines(rawPlain: String, durationMs: Long): List<LyricLine> {
        val cleanedLines = rawPlain.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !LRC_META_TAG_REGEX.matches(it) }

        if (cleanedLines.isEmpty()) return emptyList()

        val effectiveDuration = durationMs.takeIf { it > 15_000L } ?: (cleanedLines.size * 3_500L)
        val stepMs = (effectiveDuration / cleanedLines.size.coerceAtLeast(1)).coerceAtLeast(1_500L)

        return cleanedLines.mapIndexed { index, text ->
            LyricLine(
                timestampMs = index * stepMs,
                text = text
            )
        }
    }

    private fun parseClockTimestampMs(token: String): Long? {
        val clean = token.trim().replace(',', '.')
        if (clean.endsWith("s", ignoreCase = true) && !clean.contains(':')) {
            val secs = clean.dropLast(1).toDoubleOrNull() ?: return null
            return (secs * 1000.0).toLong().coerceAtLeast(0L)
        }
        val parts = clean.split(':')
        return when (parts.size) {
            2 -> {
                val mins = parts[0].toLongOrNull() ?: return null
                val secs = parts[1].toDoubleOrNull() ?: return null
                (mins * 60_000L + (secs * 1000.0).toLong()).coerceAtLeast(0L)
            }
            3 -> {
                val hrs = parts[0].toLongOrNull() ?: return null
                val mins = parts[1].toLongOrNull() ?: return null
                val secs = parts[2].toDoubleOrNull() ?: return null
                (hrs * 3_600_000L + mins * 60_000L + (secs * 1000.0).toLong()).coerceAtLeast(0L)
            }
            else -> null
        }
    }

    private fun sanitizeQueryComponent(raw: String): String {
        return raw
            .replace(Regex("\\((official|lyric|lyrics|audio|video|hd|4k|visualizer|remaster|live|feat\\.?|ft\\.?).*?\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[(official|lyric|lyrics|audio|video|hd|4k|visualizer|remaster|live).*?]", RegexOption.IGNORE_CASE), "")
            .removeSuffix(" - Topic")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Detecta si el texto contiene caracteres de sistemas de escritura no latinos
     * (japonés, coreano, chino, cirílico, árabe, hebreo, griego, tailandés, devanagari, etc.).
     */
    private fun containsNonLatinScript(text: String): Boolean {
        return text.any { ch ->
            ch in '\uAC00'..'\uD7A3' || // Coreano Hangul
                ch in '\u3040'..'\u30FF' || // Japonés Hiragana / Katakana
                ch in '\u4E00'..'\u9FFF' || // Chino / Kanji CJK
                ch in '\u0400'..'\u04FF' || // Cirílico
                ch in '\u0600'..'\u06FF' || // Árabe
                ch in '\u0590'..'\u05FF' || // Hebreo
                ch in '\u0370'..'\u03FF' || // Griego
                ch in '\u0E00'..'\u0E7F' || // Tailandés
                ch in '\u0900'..'\u097F' // Devanagari
        }
    }

    private fun containsComplexIdeographicScript(text: String): Boolean {
        return text.any { ch ->
            ch in '\u4E00'..'\u9FFF' || // CJK Kanji / Hanzi
                ch in '\u0E00'..'\u0E7F' || // Tailandés
                ch in '\u0900'..'\u097F' // Devanagari
        }
    }

    /**
     * Transliterador fonético ligero en dispositivo para coreano (Hangul), japonés (Hiragana/Katakana),
     * cirílico, griego, árabe y hebreo.
     */
    private fun romanizeOnDevice(text: String): String? {
        var hasTransliterableScript = false
        val out = StringBuilder(text.length * 2)

        for (ch in text) {
            when {
                ch in '\uAC00'..'\uD7A3' -> {
                    hasTransliterableScript = true
                    val code = ch.code - 0xAC00
                    val lead = code / (21 * 28)
                    val vowel = (code % (21 * 28)) / 28
                    val tail = code % 28
                    out.append(HANGUL_LEADS[lead])
                    out.append(HANGUL_VOWELS[vowel])
                    out.append(HANGUL_TAILS[tail])
                }
                ch in '\u3040'..'\u309F' || ch in '\u30A0'..'\u30FF' -> {
                    hasTransliterableScript = true
                    val normalized = if (ch in '\u30A1'..'\u30F6') (ch.code - 0x60).toChar() else ch
                    val mapped = HIRAGANA_MAP[normalized]
                    if (mapped != null) out.append(mapped) else out.append(ch)
                }
                ch in '\u0400'..'\u04FF' -> {
                    hasTransliterableScript = true
                    val lower = ch.lowercaseChar()
                    val mapped = CYRILLIC_MAP[lower]
                    if (mapped != null) {
                        out.append(if (ch.isUpperCase()) mapped.replaceFirstChar { it.uppercase() } else mapped)
                    } else {
                        out.append(ch)
                    }
                }
                ch in '\u0370'..'\u03FF' -> {
                    hasTransliterableScript = true
                    val lower = ch.lowercaseChar()
                    val mapped = GREEK_MAP[lower]
                    if (mapped != null) {
                        out.append(if (ch.isUpperCase()) mapped.replaceFirstChar { it.uppercase() } else mapped)
                    } else {
                        out.append(ch)
                    }
                }
                ch in '\u0600'..'\u06FF' -> {
                    hasTransliterableScript = true
                    val mapped = ARABIC_MAP[ch]
                    if (mapped != null) out.append(mapped) else out.append(ch)
                }
                ch in '\u0590'..'\u05FF' -> {
                    hasTransliterableScript = true
                    val mapped = HEBREW_MAP[ch]
                    if (mapped != null) out.append(mapped) else out.append(ch)
                }
                else -> out.append(ch)
            }
        }

        if (!hasTransliterableScript) return null
        val normalized = out.toString().replace(Regex("\\s+"), " ").trim()
        return normalized.takeIf { it.isNotBlank() && !it.equals(text, ignoreCase = true) }
    }

    // -------------------------------------------------------------------------
    // Utilidades binarias para ID3v2
    // -------------------------------------------------------------------------

    private fun InputStream.readFullySafe(buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val count = read(buffer, total, buffer.size - total)
            if (count <= 0) break
            total += count
        }
        return total
    }

    private fun decodeSynchsafeInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun decodeBigEndianInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun id3Charset(encoding: Int): Charset = when (encoding) {
        0 -> Charsets.ISO_8859_1
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.UTF_8
    }

    private fun findNullTerminator(data: ByteArray, start: Int, end: Int, twoBytes: Boolean): Int {
        var idx = start
        if (twoBytes) {
            while (idx + 1 < end) {
                if (data[idx].toInt() == 0 && data[idx + 1].toInt() == 0) return idx
                idx += 2
            }
        } else {
            while (idx < end) {
                if (data[idx].toInt() == 0) return idx
                idx++
            }
        }
        return end
    }

    private fun skipNullTerminated(data: ByteArray, start: Int, end: Int, twoBytes: Boolean): Int {
        val term = findNullTerminator(data, start, end, twoBytes)
        return if (term >= end) end else term + if (twoBytes) 2 else 1
    }

    private fun decodeId3String(
        data: ByteArray,
        offset: Int,
        length: Int,
        encoding: Int,
        charset: Charset
    ): String {
        if (length <= 0) return ""
        return runCatching {
            val raw = String(data, offset, length, charset)
            if (encoding == 1) raw.removePrefix("\uFEFF") else raw
        }.getOrDefault("")
    }

    @Serializable
    private data class LrcLibResponseDto(
        @SerialName("id") val id: Long? = null,
        @SerialName("trackName") val trackName: String? = null,
        @SerialName("artistName") val artistName: String? = null,
        @SerialName("albumName") val albumName: String? = null,
        @SerialName("duration") val duration: Double? = null,
        @SerialName("instrumental") val instrumental: Boolean = false,
        @SerialName("plainLyrics") val plainLyrics: String? = null,
        @SerialName("syncedLyrics") val syncedLyrics: String? = null
    )

    companion object {
        private val _liveEnrichedLyricsFlow = MutableStateFlow<TrackLyrics?>(null)

        /**
         * Flujo reactivo interno con la versión más reciente (traducida y/o romanizada) de las
         * letras de la pista activa, permitiendo actualizaciones instantáneas en `NowPlayingScreen`
         * al activar los interruptores de Ajustes sin recargar la canción.
         */
        val liveEnrichedLyricsFlow: StateFlow<TrackLyrics?> = _liveEnrichedLyricsFlow.asStateFlow()

        private const val LRCLIB_GET_URL = "https://lrclib.net/api/get"
        private const val LRCLIB_SEARCH_URL = "https://lrclib.net/api/search"
        private const val TRANSLATE_ENDPOINT = "https://translate.googleapis.com/translate_a/single"
        private const val LRCLIB_USER_AGENT = "ZuneMusicAndroid/1.0"

        private const val TRANSLATE_BATCH_SIZE = 14
        private const val MAX_TRANSLATE_BATCH_CHARS = 750
        private const val ROMANIZE_BATCH_SIZE = 12

        private const val MAX_TAG_READ_BYTES = 1_048_576 // 1 MB
        private const val POSITIVE_CACHE_TTL_MS = 14L * 24L * 60L * 60L * 1000L // 14 días
        private const val NEGATIVE_CACHE_TTL_MS = 15L * 60L * 1000L // 15 minutos

        private val LRC_TIMESTAMP_REGEX = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        private val LRC_LINE_REGEX = Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?]")
        private val LRC_OFFSET_REGEX = Regex("\\[offset:([+-]?\\d+)]", RegexOption.IGNORE_CASE)
        private val LRC_META_TAG_REGEX = Regex("^\\[[a-zA-Z]+:.*]$")
        private val ENHANCED_WORD_TAG_REGEX = Regex("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>")
        private val HTML_TAG_REGEX = Regex("<[^>]+>")

        private val YT_P_MILLIS_REGEX = Regex("<p\\b[^>]*\\bt=\"(\\d+)\"[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val YT_TEXT_SEC_REGEX = Regex("<text\\b[^>]*\\bstart=\"([\\d.]+)\"[^>]*>(.*?)</text>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val TTML_BEGIN_REGEX = Regex("<p\\b[^>]*\\bbegin=\"([^\"]+)\"[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

        private val HANGUL_LEADS = arrayOf(
            "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h"
        )
        private val HANGUL_VOWELS = arrayOf(
            "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i"
        )
        private val HANGUL_TAILS = arrayOf(
            "", "k", "k", "k", "n", "n", "n", "t", "l", "l", "l", "l", "l", "l", "l", "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t"
        )

        private val HIRAGANA_MAP = mapOf(
            'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
            'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
            'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
            'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
            'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
            'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
            'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
            'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
            'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
            'わ' to "wa", 'を' to "o", 'ん' to "n",
            'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
            'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
            'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
            'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
            'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
            'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
            'ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo", 'っ' to "", 'ー' to "-"
        )

        private val CYRILLIC_MAP = mapOf(
            'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d",
            'е' to "e", 'ё' to "yo", 'ж' to "zh", 'з' to "z", 'и' to "i",
            'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n",
            'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
            'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch",
            'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "",
            'э' to "e", 'ю' to "yu", 'я' to "ya"
        )

        private val GREEK_MAP = mapOf(
            'α' to "a", 'ά' to "a", 'β' to "v", 'γ' to "g", 'δ' to "d",
            'ε' to "e", 'έ' to "e", 'ζ' to "z", 'η' to "i", 'ή' to "i",
            'θ' to "th", 'ι' to "i", 'ί' to "i", 'κ' to "k", 'λ' to "l",
            'μ' to "m", 'ν' to "n", 'ξ' to "x", 'ο' to "o", 'ό' to "o",
            'π' to "p", 'ρ' to "r", 'σ' to "s", 'ς' to "s", 'τ' to "t",
            'υ' to "y", 'ύ' to "y", 'φ' to "f", 'χ' to "ch", 'ψ' to "ps",
            'ω' to "o", 'ώ' to "o"
        )

        private val ARABIC_MAP = mapOf(
            'ا' to "a", 'أ' to "a", 'إ' to "i", 'آ' to "aa", 'ب' to "b",
            'ت' to "t", 'ث' to "th", 'ج' to "j", 'ح' to "h", 'خ' to "kh",
            'د' to "d", 'ذ' to "dh", 'ر' to "r", 'ز' to "z", 'س' to "s",
            'ش' to "sh", 'ص' to "s", 'ض' to "d", 'ط' to "t", 'ظ' to "z",
            'ع' to "a", 'غ' to "gh", 'ف' to "f", 'ق' to "q", 'ك' to "k",
            'ل' to "l", 'م' to "m", 'ن' to "n", 'ه' to "h", 'ة' to "a",
            'و' to "w", 'ي' to "y", 'ى' to "a", 'ء' to "'", 'ئ' to "y", 'ؤ' to "w"
        )

        private val HEBREW_MAP = mapOf(
            'א' to "a", 'ב' to "b", 'ג' to "g", 'ד' to "d", 'ה' to "h",
            'ו' to "v", 'ז' to "z", 'ח' to "ch", 'ט' to "t", 'י' to "y",
            'כ' to "k", 'ך' to "kh", 'ל' to "l", 'מ' to "m", 'ם' to "m",
            'נ' to "n", 'ן' to "n", 'ס' to "s", 'ע' to "a", 'פ' to "p",
            'ף' to "f", 'צ' to "ts", 'ץ' to "ts", 'ק' to "k", 'ר' to "r",
            'ש' to "sh", 'ת' to "t"
        )
    }
}
