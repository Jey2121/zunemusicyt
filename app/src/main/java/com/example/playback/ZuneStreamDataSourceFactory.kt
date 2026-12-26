package com.example.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.example.domain.model.ResolvedAudioStream
import java.io.IOException
import java.util.Locale

/**
 * Excepción específica cuando la resolución de una URL de audio falla para que ExoPlayer no
 * repita la misma petición en bucle dentro de `DefaultLoadErrorHandlingPolicy`.
 */
class StreamResolutionException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Datos mínimos codificados en un URI virtual `zune-dz://` para resolver bajo demanda una pista
 * proveniente del catálogo de Deezer (primero en biblioteca local/offline y luego en YouTube Music).
 */
data class DeezerVirtualLookup(
    val trackId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val album: String = ""
)

/**
 * Esquema virtual interno para pistas online de YouTube Music (`zune-ytm://`) y pistas de catálogo
 * Deezer (`zune-dz://`) que delegan la extracción justa-a-tiempo de URL directa + cabeceras de
 * sesión a [ZuneDynamicAudioDataSource].
 */
object ZuneStreamUri {
    const val SCHEME = "zune-ytm"
    const val SCHEME_DEEZER = "zune-dz"
    const val SCHEME_SPOTIFY = "zune-sp"

    fun buildVirtualUri(videoId: String): String = "$SCHEME://${videoId.trim()}"

    fun isVirtualUri(uri: Uri?): Boolean =
        uri?.scheme.equals(SCHEME, ignoreCase = true)

    fun extractVideoId(uri: Uri?): String? {
        if (!isVirtualUri(uri)) return null
        return uri?.host?.takeIf { it.isNotBlank() }
            ?: uri?.path?.trim('/')?.takeIf { it.isNotBlank() }
    }

    fun buildDeezerVirtualUri(
        trackId: String,
        title: String,
        artist: String,
        durationMs: Long,
        album: String = ""
    ): String {
        val rawId = trackId.removePrefix("dz:").trim().ifBlank { "track" }
        val builder = Uri.Builder()
            .scheme(SCHEME_DEEZER)
            .authority(rawId)
            .appendQueryParameter("t", title.trim())
            .appendQueryParameter("a", artist.trim())
            .appendQueryParameter("d", durationMs.coerceAtLeast(0L).toString())
        album.trim().takeIf { it.isNotEmpty() }?.let {
            builder.appendQueryParameter("b", it)
        }
        return builder.build().toString()
    }

    fun buildSpotifyVirtualUri(
        trackId: String,
        title: String,
        artist: String,
        durationMs: Long,
        album: String = ""
    ): String {
        val rawId = trackId.removePrefix("sp_").trim().ifBlank { "track" }
        val builder = Uri.Builder()
            .scheme(SCHEME_SPOTIFY)
            .authority(rawId)
            .appendQueryParameter("t", title.trim())
            .appendQueryParameter("a", artist.trim())
            .appendQueryParameter("d", durationMs.coerceAtLeast(0L).toString())
        album.trim().takeIf { it.isNotEmpty() }?.let {
            builder.appendQueryParameter("b", it)
        }
        return builder.build().toString()
    }

    fun isDeezerVirtualUri(uri: Uri?): Boolean =
        uri?.scheme.equals(SCHEME_DEEZER, ignoreCase = true)

    fun isSpotifyVirtualUri(uri: Uri?): Boolean =
        uri?.scheme.equals(SCHEME_SPOTIFY, ignoreCase = true)

    fun extractDeezerLookup(uri: Uri?): DeezerVirtualLookup? {
        val isSpotify = isSpotifyVirtualUri(uri)
        if (!isDeezerVirtualUri(uri) && !isSpotify) return null
        val rawId = uri?.host?.takeIf { it.isNotBlank() }
            ?: uri?.path?.trim('/')?.takeIf { it.isNotBlank() }
            ?: return null
        val trackId = when {
            isSpotify -> if (rawId.startsWith("sp_")) rawId else "sp_$rawId"
            rawId.startsWith("dz:") -> rawId
            else -> "dz:$rawId"
        }
        return DeezerVirtualLookup(
            trackId = trackId,
            title = uri?.getQueryParameter("t").orEmpty(),
            artist = uri?.getQueryParameter("a").orEmpty(),
            durationMs = uri?.getQueryParameter("d")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            album = uri?.getQueryParameter("b").orEmpty()
        )
    }
}

/**
 * Fábrica Media3 que combina:
 * - Resolución dinámica just-in-time de streams online de YouTube Music (vía InnerTubeX + respaldo)
 *   con inyección exacta de cabeceras de autenticación/sesión y `User-Agent`.
 * - Lectura continua por rangos HTTP acotados (`Range: bytes=start-end`) para evitar estrangulamiento
 *   o cortes 403 en `googlevideo.com` sin que ExoPlayer perciba pausas.
 * - Recuperación transparente en caliente ante HTTP 403 / 410 reabriendo en el mismo offset de bytes.
 * - Paso directo sin sobrecarga para pistas locales (`content://`, `file://`).
 */
@OptIn(UnstableApi::class)
class ZuneStreamDataSourceFactory(
    private val context: Context,
    private val httpDataSourceFactory: HttpDataSource.Factory,
    private val resolveStreamBlocking: (
        videoId: String,
        forceRefresh: Boolean,
        alternateFormat: Boolean
    ) -> ResolvedAudioStream?,
    private val resolveDeezerStreamBlocking: (
        lookup: DeezerVirtualLookup
    ) -> ResolvedAudioStream? = { null }
) : DataSource.Factory {

    private val baseDataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)

    override fun createDataSource(): DataSource {
        return ZuneDynamicAudioDataSource(
            localDelegate = baseDataSourceFactory.createDataSource(),
            httpDelegate = httpDataSourceFactory.createDataSource(),
            resolveStreamBlocking = resolveStreamBlocking,
            resolveDeezerStreamBlocking = resolveDeezerStreamBlocking
        )
    }
}

/**
 * [DataSource] híbrido y resiliente para ExoPlayer:
 * - Para pistas locales (`content://`, `file://`), delega directamente en [DefaultDataSource].
 * - Para pistas online (`zune-ytm://<videoId>`, `zune-dz://<deezerId>` o URL `googlevideo.com`),
 *   resuelve dinámicamente la URL directa y sus encabezados de sesión/cliente, gestiona rangos HTTP
 *   acotados de forma continua y renueva automáticamente el enlace ante un HTTP 403/410 sin perder
 *   sonido ni posición.
 */
@OptIn(UnstableApi::class)
private class ZuneDynamicAudioDataSource(
    private val localDelegate: DataSource,
    private val httpDelegate: HttpDataSource,
    private val resolveStreamBlocking: (
        videoId: String,
        forceRefresh: Boolean,
        alternateFormat: Boolean
    ) -> ResolvedAudioStream?,
    private val resolveDeezerStreamBlocking: (
        lookup: DeezerVirtualLookup
    ) -> ResolvedAudioStream?
) : DataSource {

    private val transferListeners = mutableListOf<TransferListener>()
    private var activeDelegate: DataSource? = null
    private var currentUri: Uri? = null

    // Estado de streaming remoto continuo con rangos acotados y autorrecuperación 403/410
    private var remoteMode: Boolean = false
    private var activeVideoId: String? = null
    private var activeStream: ResolvedAudioStream? = null
    private var originalDataSpec: DataSpec? = null
    private var currentStreamPosition: Long = 0L
    private var totalBytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var knownTotalLength: Long = C.LENGTH_UNSET.toLong()
    private var useChunkedRanges: Boolean = false
    private var chunkSizeBytes: Long = DEFAULT_RANGE_CHUNK_BYTES
    private var chunkBytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var recoveryAttempts: Int = 0

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners += transferListener
        localDelegate.addTransferListener(transferListener)
        httpDelegate.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        resetRemoteState()
        val uri = dataSpec.uri
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()

        // 1. Pistas locales (MediaStore / archivos descargados offline): paso directo
        if (scheme == "content" || scheme == "file" || scheme == "android.resource") {
            activeDelegate = localDelegate
            currentUri = uri
            return localDelegate.open(dataSpec)
        }

        // 2. Pista del catálogo Deezer (`zune-dz://<deezerId>`): busca primero en Local/Offline y luego en YT Music
        val deezerLookup = ZuneStreamUri.extractDeezerLookup(uri)
        if (deezerLookup != null) {
            val resolved = resolveDeezerStreamBlocking(deezerLookup)
                ?: throw StreamResolutionException("No se pudo resolver el audio híbrido para ${deezerLookup.title}")
            return openResolvedStream(
                originalSpec = dataSpec,
                videoId = resolved.videoId,
                stream = resolved
            )
        }

        // 3. Pista online identificada mediante esquema virtual `zune-ytm://<videoId>`
        val virtualVideoId = ZuneStreamUri.extractVideoId(uri)
        val fallbackKeyVideoId = dataSpec.key?.takeIf { VIDEO_ID_REGEX.matches(it) }
        val videoId = virtualVideoId ?: fallbackKeyVideoId

        if (virtualVideoId != null) {
            val resolved = resolveStreamBlocking(virtualVideoId, false, false)
                ?: throw StreamResolutionException("No se pudo resolver el stream directo de YouTube Music para $virtualVideoId")
            return openResolvedStream(
                originalSpec = dataSpec,
                videoId = virtualVideoId,
                stream = resolved
            )
        }

        // 3. URL HTTP/HTTPS directa (p.ej. enlace `googlevideo.com` o manifiesto HLS con videoId asociado)
        if ((scheme == "http" || scheme == "https") && videoId != null && isUrlExpired(uri)) {
            val refreshed = resolveStreamBlocking(videoId, true, false)
            if (refreshed != null) {
                return openResolvedStream(
                    originalSpec = dataSpec,
                    videoId = videoId,
                    stream = refreshed
                )
            }
        }

        // 4. Bloquea cualquier URL de preview de 30s de Deezer para evitar bucles de carga
        if (TrackMediaMapper.isBlockedDeezerPreviewUrl(uri.toString())) {
            throw StreamResolutionException("URL de vista previa de Deezer bloqueada")
        }

        // 5. Fallback HTTP estándar (p.ej. segmentos internos de un manifiesto HLS .m3u8)
        activeDelegate = httpDelegate
        currentUri = uri
        return httpDelegate.open(dataSpec)
    }

    private fun openResolvedStream(
        originalSpec: DataSpec,
        videoId: String,
        stream: ResolvedAudioStream
    ): Long {
        if (stream.streamUrl.isBlank() || TrackMediaMapper.isBlockedDeezerPreviewUrl(stream.streamUrl)) {
            throw StreamResolutionException("Stream resuelto inválido o bloqueado para $videoId")
        }
        val targetUri = Uri.parse(stream.streamUrl)
        val targetScheme = targetUri.scheme?.lowercase(Locale.ROOT).orEmpty()

        // Si el repositorio devolvió una descarga local offline (`file://`), delega en localDelegate
        if (targetScheme == "file" || targetScheme == "content") {
            val localSpec = originalSpec.buildUpon()
                .setUri(targetUri)
                .build()
            activeDelegate = localDelegate
            currentUri = targetUri
            return localDelegate.open(localSpec)
        }

        remoteMode = true
        activeVideoId = videoId
        activeStream = stream
        originalDataSpec = originalSpec
        currentStreamPosition = originalSpec.position.coerceAtLeast(0L)
        knownTotalLength = stream.contentLengthBytes?.takeIf { it > 0L } ?: C.LENGTH_UNSET.toLong()

        val isHls = isHlsStream(stream)
        val isGoogleVideo = targetUri.host?.lowercase(Locale.ROOT)?.endsWith("googlevideo.com") == true
        useChunkedRanges = !isHls && (stream.useRangeChunks || stream.requireBoundedRange || isGoogleVideo)
        chunkSizeBytes = stream.rangeChunkSizeBytes
            .takeIf { it in MIN_RANGE_CHUNK_BYTES..MAX_RANGE_CHUNK_BYTES }
            ?: DEFAULT_RANGE_CHUNK_BYTES

        totalBytesRemaining = computeRequestedRemainingBytes(
            originalSpec = originalSpec,
            totalContentLength = knownTotalLength
        )

        return openRemoteAtCurrentPosition(allowRefreshOnForbidden = true)
    }

    private fun openRemoteAtCurrentPosition(allowRefreshOnForbidden: Boolean): Long {
        val stream = activeStream ?: throw IOException("Stream remoto no inicializado")
        val origSpec = originalDataSpec ?: throw IOException("DataSpec original no disponible")

        val requestLength = computeNextChunkLength()
        val chunkSpec = buildHttpChunkSpec(
            originalSpec = origSpec,
            stream = stream,
            position = currentStreamPosition,
            length = requestLength
        )

        return try {
            activeDelegate = httpDelegate
            currentUri = chunkSpec.uri
            val openedLength = httpDelegate.open(chunkSpec)

            // Si el servidor devolvió `Content-Range` (206) o `Content-Length` (200), actualiza longitud real
            val totalFromHeaders = parseTotalLengthFromResponseHeaders(httpDelegate.responseHeaders)
            if (totalFromHeaders != C.LENGTH_UNSET.toLong()) {
                knownTotalLength = totalFromHeaders
                if (origSpec.length == C.LENGTH_UNSET.toLong()) {
                    totalBytesRemaining = (knownTotalLength - currentStreamPosition).coerceAtLeast(0L)
                }
            } else if (!useChunkedRanges && openedLength != C.LENGTH_UNSET.toLong()) {
                totalBytesRemaining = openedLength
                if (knownTotalLength == C.LENGTH_UNSET.toLong()) {
                    knownTotalLength = currentStreamPosition + openedLength
                }
            }

            chunkBytesRemaining = if (openedLength != C.LENGTH_UNSET.toLong()) {
                openedLength
            } else {
                requestLength
            }

            if (origSpec.length != C.LENGTH_UNSET.toLong()) {
                origSpec.length
            } else if (knownTotalLength != C.LENGTH_UNSET.toLong()) {
                (knownTotalLength - currentStreamPosition).coerceAtLeast(0L)
            } else {
                openedLength
            }
        } catch (e: IOException) {
            if (allowRefreshOnForbidden && isForbiddenOrGoneError(e) && tryRefreshActiveStream()) {
                return openRemoteAtCurrentPosition(allowRefreshOnForbidden = false)
            }
            throw e
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val delegate = activeDelegate ?: return C.RESULT_END_OF_INPUT
        if (!remoteMode) {
            return delegate.read(buffer, offset, length)
        }

        if (totalBytesRemaining == 0L) {
            return C.RESULT_END_OF_INPUT
        }

        while (true) {
            val readCount = try {
                val maxToRead = if (totalBytesRemaining != C.LENGTH_UNSET.toLong()) {
                    minOf(length.toLong(), totalBytesRemaining).toInt()
                } else {
                    length
                }
                if (maxToRead <= 0) return C.RESULT_END_OF_INPUT
                delegate.read(buffer, offset, maxToRead)
            } catch (e: IOException) {
                if (isForbiddenOrGoneError(e) && tryRefreshActiveStream()) {
                    closeHttpDelegateQuietly()
                    openRemoteAtCurrentPosition(allowRefreshOnForbidden = false)
                    continue
                }
                throw e
            }

            if (readCount != C.RESULT_END_OF_INPUT) {
                currentStreamPosition += readCount.toLong()
                if (totalBytesRemaining != C.LENGTH_UNSET.toLong()) {
                    totalBytesRemaining = (totalBytesRemaining - readCount.toLong()).coerceAtLeast(0L)
                }
                if (chunkBytesRemaining != C.LENGTH_UNSET.toLong()) {
                    chunkBytesRemaining = (chunkBytesRemaining - readCount.toLong()).coerceAtLeast(0L)
                }
                return readCount
            }

            // Fin del rango acotado actual: si aún quedan bytes del audio, abre el siguiente chunk
            // de forma completamente transparente para que ExoPlayer no perciba cortes ni silencio.
            val hasMoreToRead = useChunkedRanges && (
                (totalBytesRemaining != C.LENGTH_UNSET.toLong() && totalBytesRemaining > 0L) ||
                    (knownTotalLength != C.LENGTH_UNSET.toLong() && currentStreamPosition < knownTotalLength)
                )

            if (!hasMoreToRead) {
                return C.RESULT_END_OF_INPUT
            }

            closeHttpDelegateQuietly()
            // Si la URL está a punto de caducar a mitad de una pista larga, renuévala antes del siguiente chunk
            if (activeStream?.isExpired() == true) {
                tryRefreshActiveStream()
            }
            val nextChunkOpened = openRemoteAtCurrentPosition(allowRefreshOnForbidden = true)
            if (nextChunkOpened == 0L) {
                return C.RESULT_END_OF_INPUT
            }
        }
    }

    private fun tryRefreshActiveStream(): Boolean {
        val videoId = activeVideoId ?: return false
        if (recoveryAttempts >= MAX_IN_STREAM_RECOVERIES) return false
        recoveryAttempts++
        val fresh = resolveStreamBlocking(videoId, true, true) ?: return false
        activeStream = fresh
        val freshLength = fresh.contentLengthBytes?.takeIf { it > 0L }
        if (freshLength != null && knownTotalLength == C.LENGTH_UNSET.toLong()) {
            knownTotalLength = freshLength
        }
        return true
    }

    private fun buildHttpChunkSpec(
        originalSpec: DataSpec,
        stream: ResolvedAudioStream,
        position: Long,
        length: Long
    ): DataSpec {
        val headers = LinkedHashMap<String, String>()
        // Conserva cabeceras exactas emitidas por InnerTubeX (User-Agent, Origin, Referer, Cookie, SAPISIDHASH)
        stream.requestHeaders.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank() && !k.equals("Range", ignoreCase = true)) {
                headers[k] = v
            }
        }
        originalSpec.httpRequestHeaders.forEach { (k, v) ->
            if (!headers.keys.any { it.equals(k, ignoreCase = true) }) {
                headers[k] = v
            }
        }
        if (!headers.keys.any { it.equals("Accept-Encoding", ignoreCase = true) }) {
            headers["Accept-Encoding"] = "identity"
        }

        return originalSpec.buildUpon()
            .setUri(Uri.parse(stream.streamUrl))
            .setPosition(position)
            .setLength(length)
            .setHttpRequestHeaders(headers)
            .setKey(stream.videoId)
            .build()
    }

    private fun computeNextChunkLength(): Long {
        if (!useChunkedRanges) {
            return totalBytesRemaining
        }
        return when {
            totalBytesRemaining != C.LENGTH_UNSET.toLong() && totalBytesRemaining > 0L ->
                minOf(chunkSizeBytes, totalBytesRemaining)
            knownTotalLength != C.LENGTH_UNSET.toLong() -> {
                val remaining = (knownTotalLength - currentStreamPosition).coerceAtLeast(0L)
                if (remaining > 0L) minOf(chunkSizeBytes, remaining) else 0L
            }
            else -> chunkSizeBytes
        }
    }

    private fun computeRequestedRemainingBytes(
        originalSpec: DataSpec,
        totalContentLength: Long
    ): Long {
        if (originalSpec.length != C.LENGTH_UNSET.toLong()) {
            return originalSpec.length
        }
        if (totalContentLength != C.LENGTH_UNSET.toLong()) {
            return (totalContentLength - originalSpec.position).coerceAtLeast(0L)
        }
        return C.LENGTH_UNSET.toLong()
    }

    private fun parseTotalLengthFromResponseHeaders(headers: Map<String, List<String>>): Long {
        val contentRange = headers.entries
            .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
            ?.value
            ?.firstOrNull()
        if (!contentRange.isNullOrBlank()) {
            val slashIdx = contentRange.lastIndexOf('/')
            if (slashIdx in 0 until contentRange.lastIndex) {
                val total = contentRange.substring(slashIdx + 1).trim().toLongOrNull()
                if (total != null && total > 0L) return total
            }
        }
        if (currentStreamPosition == 0L && !useChunkedRanges) {
            val contentLength = headers.entries
                .firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
                ?.trim()
                ?.toLongOrNull()
            if (contentLength != null && contentLength > 0L) return contentLength
        }
        return C.LENGTH_UNSET.toLong()
    }

    private fun isHlsStream(stream: ResolvedAudioStream): Boolean {
        val mime = stream.mimeType.lowercase(Locale.ROOT)
        val url = stream.streamUrl.lowercase(Locale.ROOT)
        return "mpegurl" in mime || url.contains(".m3u8") || url.contains("/manifest/hls")
    }

    private fun isUrlExpired(uri: Uri): Boolean {
        val expireSec = uri.getQueryParameter("expire")?.toLongOrNull() ?: return false
        val expireMs = expireSec * 1000L
        return System.currentTimeMillis() + EXPIRY_SAFETY_BUFFER_MS >= expireMs
    }

    private fun isForbiddenOrGoneError(error: Throwable): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 6) {
            if (current is HttpDataSource.InvalidResponseCodeException) {
                return current.responseCode == 403 || current.responseCode == 410
            }
            current = current.cause
            depth++
        }
        return false
    }

    private fun closeHttpDelegateQuietly() {
        runCatching { httpDelegate.close() }
    }

    private fun resetRemoteState() {
        remoteMode = false
        activeVideoId = null
        activeStream = null
        originalDataSpec = null
        currentStreamPosition = 0L
        totalBytesRemaining = C.LENGTH_UNSET.toLong()
        knownTotalLength = C.LENGTH_UNSET.toLong()
        useChunkedRanges = false
        chunkSizeBytes = DEFAULT_RANGE_CHUNK_BYTES
        chunkBytesRemaining = C.LENGTH_UNSET.toLong()
        recoveryAttempts = 0
    }

    override fun getUri(): Uri? = currentUri ?: activeDelegate?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeDelegate?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            activeDelegate?.close()
        } finally {
            activeDelegate = null
            currentUri = null
            resetRemoteState()
        }
    }

    companion object {
        private val VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
        private const val MIN_RANGE_CHUNK_BYTES = 256L * 1024L      // 256 KB
        private const val DEFAULT_RANGE_CHUNK_BYTES = 1_024L * 1024L // 1 MB (óptimo contra throttling CDN)
        private const val MAX_RANGE_CHUNK_BYTES = 4L * 1024L * 1024L // 4 MB
        private const val EXPIRY_SAFETY_BUFFER_MS = 3 * 60_000L
        private const val MAX_IN_STREAM_RECOVERIES = 1
    }
}
