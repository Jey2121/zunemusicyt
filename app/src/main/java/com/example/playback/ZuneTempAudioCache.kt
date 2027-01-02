package com.example.playback

import android.content.Context
import android.util.Log
import com.example.data.local.preferences.AudioQualityPreset
import com.example.domain.model.ResolvedAudioStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException

/**
 * Excepción lanzada cuando no hay red y el archivo temporal aún no contiene los bytes solicitados,
 * para que ExoPlayer falle rápido sin reintentos en bucle y el servicio pause conservando la posición.
 */
class OfflineIncompleteStreamException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * Caché temporal en disco dedicada exclusivamente a streaming online:
 * - Máximo [MAX_TEMP_TRACKS] canciones simultáneas (actual y siguiente).
 * - Límite estricto de [MAX_TEMP_FILE_BYTES] (20 MB) por archivo temporal.
 * - Escritor único secuencial con reanudación por `Range: bytes=<offset>-` y lectores concurrentes
 *   vía [RandomAccessFile] para reproducir mientras descarga sin duplicar peticiones.
 * - Completamente aislada de las descargas permanentes en Room.
 */
class ZuneTempAudioCache(
    context: Context,
    private val httpClient: OkHttpClient,
    private val resolveStreamBlocking: (key: String, forceFresh: Boolean) -> ResolvedAudioStream?,
    private val isNetworkOnline: () -> Boolean,
    private val shouldFailFastOnOffline: (key: String) -> Boolean,
    private val onDownloadComplete: (key: String) -> Unit,
    private val onDownloadInterruptedByNetwork: (key: String, error: Throwable?) -> Unit
) {

    class Entry(
        val key: String,
        val file: File,
        @Volatile var qualityPreset: AudioQualityPreset
    ) {
        val lock = Object()

        @Volatile
        var downloadedBytes: Long = 0L

        @Volatile
        var totalBytes: Long = UNKNOWN_LENGTH

        @Volatile
        var isComplete: Boolean = false

        @Volatile
        var isReachedCap: Boolean = false

        @Volatile
        var isDownloading: Boolean = false

        @Volatile
        var lastError: Throwable? = null

        @Volatile
        var lastErrorWasNetwork: Boolean = false

        @Volatile
        var streamUrl: String? = null

        @Volatile
        var mimeType: String? = null

        @Volatile
        var requestHeaders: Map<String, String> = emptyMap()

        @Volatile
        var activeJob: Job? = null

        @Volatile
        var activeCall: Call? = null

        @Volatile
        var lastAccessNs: Long = System.nanoTime()

        @Volatile
        var isDeleted: Boolean = false
    }

    private val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME).apply {
        if (!exists()) mkdirs()
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val entries = ConcurrentHashMap<String, Entry>()
    private val slotLock = Any()

    @Volatile
    private var currentKey: String? = null

    @Volatile
    private var nextKey: String? = null

    @Volatile
    private var isReleased: Boolean = false

    init {
        pruneOrphanedFiles()
    }

    fun getCurrentKey(): String? = currentKey

    fun getNextKey(): String? = nextKey

    fun getEntry(key: String): Entry? = entries[sanitizeKey(key)]?.takeUnless { it.isDeleted }

    fun isTrackComplete(key: String): Boolean {
        val entry = getEntry(key) ?: return false
        return entry.isComplete && entry.file.exists() && entry.downloadedBytes > 0L
    }

    fun hasIncompleteEntry(key: String): Boolean {
        val entry = getEntry(key) ?: return false
        return !entry.isComplete && !entry.isReachedCap && entry.file.exists()
    }

    /**
     * Conserva únicamente los archivos temporales de [current] y [next], cancelando y eliminando
     * de inmediato cualquier otro archivo que ya no corresponda.
     */
    fun retainOnly(current: String?, next: String?) {
        val cleanCurrent = current?.let(::sanitizeKey)?.takeIf { it.isNotBlank() }
        val cleanNext = next?.let(::sanitizeKey)?.takeIf { it.isNotBlank() && it != cleanCurrent }
        val allowed = buildSet {
            cleanCurrent?.let(::add)
            cleanNext?.let(::add)
        }
        val toDelete = mutableListOf<Entry>()
        synchronized(slotLock) {
            currentKey = cleanCurrent
            nextKey = cleanNext
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val (key, entry) = iterator.next()
                if (key !in allowed) {
                    iterator.remove()
                    toDelete += entry
                }
            }
        }
        toDelete.forEach(::cancelAndDeleteEntry)
        cleanupDiskNotIn(allowed)
    }

    /**
     * Si cambia la calidad configurada, descarta únicamente la pista *siguiente* precargada con
     * otra calidad sin interrumpir ni reiniciar la canción actual.
     */
    fun invalidateNextIfQualityDiffers(newQuality: AudioQualityPreset) {
        val toDelete = synchronized(slotLock) {
            val nKey = nextKey ?: return
            if (nKey == currentKey) return
            val nextEntry = entries[nKey] ?: return
            if (nextEntry.qualityPreset == newQuality) return
            entries.remove(nKey)
            nextEntry
        }
        cancelAndDeleteEntry(toDelete)
    }

    /**
     * Garantiza que la descarga temporal de [key] esté completa o en curso.
     * Reutiliza bytes ya descargados y respeta estrictamente el máximo de 2 pistas y 20 MB c/u.
     */
    fun ensureDownloadStarted(
        key: String,
        qualityPreset: AudioQualityPreset,
        initialStream: ResolvedAudioStream? = null,
        forceFreshStream: Boolean = false,
        isCurrentSlot: Boolean = true
    ): Entry {
        val cleanKey = sanitizeKey(key)
        val entry = synchronized(slotLock) {
            if (isCurrentSlot) {
                currentKey = cleanKey
                if (nextKey == cleanKey) nextKey = null
            } else if (cleanKey != currentKey) {
                nextKey = cleanKey
            }

            val existing = entries[cleanKey]?.takeUnless { it.isDeleted }
            val resolved = if (existing != null) {
                if (existing.downloadedBytes == 0L && !existing.isDownloading && !existing.isComplete) {
                    existing.qualityPreset = qualityPreset
                }
                existing
            } else {
                evictIfOverLimitLocked(incomingKey = cleanKey)
                val file = File(cacheDir, "$cleanKey$PART_SUFFIX")
                if (file.exists()) {
                    // Limpia posibles restos previos no rastreados con el mismo ID
                    runCatching { file.delete() }
                }
                Entry(
                    key = cleanKey,
                    file = file,
                    qualityPreset = qualityPreset
                ).also { entries[cleanKey] = it }
            }
            resolved.lastAccessNs = System.nanoTime()
            resolved
        }

        val shouldStart = synchronized(entry.lock) {
            if (initialStream != null && initialStream.streamUrl.isNotBlank()) {
                entry.streamUrl = initialStream.streamUrl
                entry.mimeType = initialStream.mimeType
                entry.requestHeaders = initialStream.requestHeaders
                val declaredLen = initialStream.contentLengthBytes?.takeIf { it > 0L } ?: UNKNOWN_LENGTH
                if (entry.totalBytes == UNKNOWN_LENGTH && declaredLen > 0L) {
                    entry.totalBytes = declaredLen
                }
            }
            if (entry.isDeleted || isReleased || entry.isComplete || entry.isReachedCap) {
                return entry
            }
            if (entry.isDownloading) {
                return entry
            }
            if (!isNetworkOnline()) {
                return entry
            }
            entry.isDownloading = true
            entry.lastError = null
            entry.lastErrorWasNetwork = false
            true
        }

        if (!shouldStart) return entry

        val job = scope.launch {
            runDownloadLoop(
                entry = entry,
                initialStream = initialStream,
                forceFreshOnFirstAttempt = forceFreshStream
            )
        }
        synchronized(entry.lock) {
            if (entry.isDeleted || isReleased) {
                job.cancel()
            } else {
                entry.activeJob = job
            }
        }
        return entry
    }

    /**
     * Lee bytes desde el archivo temporal compartido con el escritor único.
     * - Devuelve cantidad de bytes leídos (`> 0`).
     * - Devuelve [READ_EOF] si la descarga completó y no quedan más bytes.
     * - Devuelve [READ_BEYOND_CAP] si el archivo llegó al tope de 20 MB y el lector debe continuar
     *   el tramo restante directamente por HTTP sin ampliar el archivo temporal.
     * - Lanza [OfflineIncompleteStreamException] si no hay red y no quedan bytes locales reproducibles.
     */
    @Throws(IOException::class)
    fun readAt(
        entry: Entry,
        raf: RandomAccessFile,
        position: Long,
        buffer: ByteArray,
        offset: Int,
        length: Int
    ): Int {
        if (length <= 0) return 0
        if (position >= MAX_TEMP_FILE_BYTES) {
            return READ_BEYOND_CAP
        }
        entry.lastAccessNs = System.nanoTime()

        while (true) {
            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException("Lectura temporal interrumpida")
            }

            val snapshotDownloaded: Long
            val snapshotTotal: Long
            val snapshotComplete: Boolean
            val snapshotReachedCap: Boolean
            val snapshotDownloading: Boolean
            val snapshotDeleted: Boolean
            val snapshotError: Throwable?
            val snapshotWasNetwork: Boolean

            synchronized(entry.lock) {
                snapshotDownloaded = entry.downloadedBytes
                snapshotTotal = entry.totalBytes
                snapshotComplete = entry.isComplete
                snapshotReachedCap = entry.isReachedCap
                snapshotDownloading = entry.isDownloading
                snapshotDeleted = entry.isDeleted
                snapshotError = entry.lastError
                snapshotWasNetwork = entry.lastErrorWasNetwork
            }

            if (snapshotDeleted) {
                throw OfflineIncompleteStreamException("Archivo temporal descartado para ${entry.key}")
            }

            val available = snapshotDownloaded - position
            if (available > 0L) {
                val maxToRead = minOf(length.toLong(), available).toInt()
                raf.seek(position)
                val read = raf.read(buffer, offset, maxToRead)
                if (read > 0) return read
                if (read == -1) {
                    if (snapshotComplete) return READ_EOF
                    if (snapshotReachedCap) return READ_BEYOND_CAP
                }
            }

            if (snapshotComplete) {
                return READ_EOF
            }
            if (snapshotReachedCap && position >= snapshotDownloaded) {
                return READ_BEYOND_CAP
            }

            if (!snapshotDownloading) {
                if (!isNetworkOnline() || snapshotWasNetwork) {
                    // Sin red: espera brevemente solo si ExoPlayer aún tiene buffer pendiente de reproducir
                    if (snapshotDownloaded > 0L && !shouldFailFastOnOffline(entry.key)) {
                        try {
                            synchronized(entry.lock) {
                                entry.lock.wait(OFFLINE_WAIT_POLL_MS)
                            }
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw InterruptedIOException("Espera temporal interrumpida")
                        }
                        continue
                    }
                    throw OfflineIncompleteStreamException(
                        "Sin conexión y descarga incompleta (${snapshotDownloaded}/${snapshotTotal})",
                        snapshotError
                    )
                }
                if (snapshotError != null) {
                    throw if (snapshotError is IOException) {
                        snapshotError
                    } else {
                        IOException(snapshotError.message ?: "Error descargando archivo temporal", snapshotError)
                    }
                }
                // Reintento limpio si aún hay red y el escritor se detuvo inesperadamente
                ensureDownloadStarted(
                    key = entry.key,
                    qualityPreset = entry.qualityPreset,
                    forceFreshStream = true,
                    isCurrentSlot = (entry.key == currentKey)
                )
            }

            try {
                synchronized(entry.lock) {
                    entry.lock.wait(DOWNLOAD_WAIT_POLL_MS)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Espera de buffer temporal interrumpida")
            }
        }
    }

    fun release() {
        isReleased = true
        val snapshot = synchronized(slotLock) {
            entries.values.toList().also { entries.clear() }
        }
        snapshot.forEach { entry ->
            synchronized(entry.lock) {
                entry.isDeleted = true
                entry.isDownloading = false
                entry.activeCall?.cancel()
                entry.activeJob?.cancel()
                entry.activeCall = null
                entry.activeJob = null
                entry.lock.notifyAll()
            }
        }
        scope.cancel()
    }

    private fun runDownloadLoop(
        entry: Entry,
        initialStream: ResolvedAudioStream?,
        forceFreshOnFirstAttempt: Boolean
    ) {
        var stream: ResolvedAudioStream? = if (forceFreshOnFirstAttempt) null else initialStream
        var forceFresh = forceFreshOnFirstAttempt
        var attempts = 0
        var shouldNotifyComplete = false
        var networkInterruptedError: Throwable? = null

        try {
            if (!cacheDir.exists()) cacheDir.mkdirs()

            while (scope.isActive && !entry.isDeleted && !isReleased) {
                if (!isNetworkOnline()) {
                    networkInterruptedError = OfflineIncompleteStreamException("Red no disponible")
                    break
                }

                val currentOffset = synchronized(entry.lock) { entry.downloadedBytes }
                if (currentOffset >= MAX_TEMP_FILE_BYTES) {
                    synchronized(entry.lock) {
                        entry.isReachedCap = true
                        entry.lock.notifyAll()
                    }
                    break
                }

                if (stream == null || forceFresh || stream.isExpired()) {
                    stream = resolveStreamBlocking(entry.key, forceFresh)
                    forceFresh = false
                    if (stream == null || stream.streamUrl.isBlank()) {
                        attempts++
                        val onlineNow = isNetworkOnline()
                        if (!onlineNow) {
                            networkInterruptedError = OfflineIncompleteStreamException("Sin conexión al resolver stream")
                            break
                        }
                        if (attempts >= MAX_DOWNLOAD_RETRIES) {
                            throw IOException("No se pudo obtener enlace de audio para ${entry.key}")
                        }
                        continue
                    }
                    synchronized(entry.lock) {
                        entry.streamUrl = stream.streamUrl
                        entry.mimeType = stream.mimeType
                        entry.requestHeaders = stream.requestHeaders
                        val declared = stream.contentLengthBytes?.takeIf { it > 0L } ?: UNKNOWN_LENGTH
                        if (entry.totalBytes == UNKNOWN_LENGTH && declared > 0L) {
                            entry.totalBytes = declared
                        }
                    }
                }

                val activeStream = stream
                val requestBuilder = Request.Builder().url(activeStream.streamUrl)
                activeStream.requestHeaders.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank() && !k.equals("Range", ignoreCase = true)) {
                        requestBuilder.header(k, v)
                    }
                }
                requestBuilder.header("Accept-Encoding", "identity")
                val rangeEnd = minOf(
                    currentOffset + DOWNLOAD_CHUNK_BYTES - 1L,
                    MAX_TEMP_FILE_BYTES - 1L
                )
                requestBuilder.header("Range", "bytes=$currentOffset-$rangeEnd")

                val call = httpClient.newCall(requestBuilder.build())
                synchronized(entry.lock) {
                    if (entry.isDeleted || isReleased) {
                        call.cancel()
                        return
                    }
                    entry.activeCall = call
                }

                val response = try {
                    call.execute()
                } catch (e: IOException) {
                    synchronized(entry.lock) { entry.activeCall = null }
                    if (entry.isDeleted || isReleased || call.isCanceled()) return
                    if (!isNetworkOnline() || isNetworkError(e)) {
                        networkInterruptedError = e
                        break
                    }
                    attempts++
                    if (attempts >= MAX_DOWNLOAD_RETRIES) throw e
                    forceFresh = true
                    continue
                }

                response.use { res ->
                    val code = res.code
                    if (code == 403 || code == 410) {
                        attempts++
                        if (attempts >= MAX_DOWNLOAD_RETRIES) {
                            throw IOException("HTTP $code descargando ${entry.key}")
                        }
                        forceFresh = true
                        return@use
                    }
                    if (code == 416) {
                        val rangeTotal = parseTotalLengthFromContentRange(res.header("Content-Range"))
                        val done = synchronized(entry.lock) {
                            val expected = if (rangeTotal > 0L) rangeTotal else entry.totalBytes
                            if (expected > 0L && entry.downloadedBytes >= expected) {
                                entry.totalBytes = expected
                                entry.isComplete = true
                                entry.lock.notifyAll()
                                true
                            } else {
                                // Offset desfasado: reinicia desde 0
                                entry.downloadedBytes = 0L
                                entry.totalBytes = UNKNOWN_LENGTH
                                runCatching { entry.file.delete() }
                                false
                            }
                        }
                        if (done) {
                            shouldNotifyComplete = true
                            return
                        }
                        attempts++
                        if (attempts >= MAX_DOWNLOAD_RETRIES) {
                            throw IOException("HTTP 416 descargando ${entry.key}")
                        }
                        forceFresh = true
                        return@use
                    }
                    if (code != 200 && code != 206) {
                        attempts++
                        if (attempts >= MAX_DOWNLOAD_RETRIES) {
                            throw IOException("HTTP $code inesperado descargando ${entry.key}")
                        }
                        forceFresh = true
                        return@use
                    }

                    val body = res.body ?: throw IOException("Respuesta vacía para ${entry.key}")
                    val headerTotal = if (code == 206) {
                        parseTotalLengthFromContentRange(res.header("Content-Range"))
                    } else {
                        res.header("Content-Length")?.trim()?.toLongOrNull()?.takeIf { it > 0L } ?: UNKNOWN_LENGTH
                    }

                    var writeOffset = currentOffset
                    if (code == 200 && currentOffset > 0L) {
                        // El servidor ignoró Range: reinicia archivo desde 0 con el stream fresco
                        writeOffset = 0L
                        synchronized(entry.lock) {
                            entry.downloadedBytes = 0L
                            entry.totalBytes = headerTotal
                            entry.lock.notifyAll()
                        }
                    } else if (code == 206 && headerTotal > 0L) {
                        val mismatch = synchronized(entry.lock) {
                            val previousTotal = entry.totalBytes
                            if (previousTotal > 0L && previousTotal != headerTotal && currentOffset > 0L) {
                                true
                            } else {
                                entry.totalBytes = headerTotal
                                false
                            }
                        }
                        if (mismatch) {
                            // El formato/longitud cambió al renovar el enlace: reinicia para no corromper audio
                            synchronized(entry.lock) {
                                entry.downloadedBytes = 0L
                                entry.totalBytes = headerTotal
                                runCatching { entry.file.delete() }
                                entry.lock.notifyAll()
                            }
                            attempts++
                            if (attempts >= MAX_DOWNLOAD_RETRIES) {
                                throw IOException("Longitud cambió tras renovar enlace de ${entry.key}")
                            }
                            return@use
                        }
                    }

                    RandomAccessFile(entry.file, "rw").use { raf ->
                        if (writeOffset == 0L) {
                            raf.setLength(0L)
                        }
                        raf.seek(writeOffset)
                        val buf = ByteArray(IO_BUFFER_BYTES)
                        val input = body.byteStream()
                        var bytesWritten = writeOffset
                        while (!entry.isDeleted && !isReleased) {
                            val read = input.read(buf)
                            if (read == -1) break
                            val remainingCap = (MAX_TEMP_FILE_BYTES - bytesWritten).coerceAtLeast(0L)
                            if (remainingCap == 0L) {
                                synchronized(entry.lock) {
                                    entry.isReachedCap = true
                                    entry.downloadedBytes = bytesWritten
                                    entry.lock.notifyAll()
                                }
                                return
                            }
                            val toWrite = minOf(read.toLong(), remainingCap).toInt()
                            raf.write(buf, 0, toWrite)
                            bytesWritten += toWrite.toLong()
                            synchronized(entry.lock) {
                                entry.downloadedBytes = bytesWritten
                                entry.lock.notifyAll()
                            }
                            if (bytesWritten >= MAX_TEMP_FILE_BYTES) {
                                val exactTotal = synchronized(entry.lock) { entry.totalBytes }
                                synchronized(entry.lock) {
                                    if (exactTotal in 1L..MAX_TEMP_FILE_BYTES && bytesWritten >= exactTotal) {
                                        entry.isComplete = true
                                    } else {
                                        entry.isReachedCap = true
                                    }
                                    entry.lock.notifyAll()
                                }
                                shouldNotifyComplete = entry.isComplete
                                return
                            }
                        }

                        if (entry.isDeleted || isReleased) return

                        // Comprueba si ya alcanzamos el tamaño total o si recibimos EOF real
                        val currentTotal = synchronized(entry.lock) { entry.totalBytes }
                        val chunkEndedShort = (bytesWritten - writeOffset) < (rangeEnd - currentOffset + 1L)
                        val isNowComplete = when {
                            currentTotal > 0L && bytesWritten >= currentTotal -> true
                            code == 200 -> true
                            chunkEndedShort && currentTotal == UNKNOWN_LENGTH -> true
                            else -> false
                        }
                        if (isNowComplete) {
                            synchronized(entry.lock) {
                                if (entry.totalBytes == UNKNOWN_LENGTH) {
                                    entry.totalBytes = bytesWritten
                                }
                                entry.isComplete = true
                                entry.lock.notifyAll()
                            }
                            shouldNotifyComplete = true
                            return
                        }
                    }
                    attempts = 0
                }
                synchronized(entry.lock) { entry.activeCall = null }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (entry.isDeleted || isReleased) return
            if (!isNetworkOnline() || isNetworkError(t)) {
                networkInterruptedError = t
            } else {
                Log.w(LOG_TAG, "Error en descarga temporal [${entry.key}]: ${t.message}")
                synchronized(entry.lock) {
                    entry.lastError = t
                    entry.lastErrorWasNetwork = false
                    entry.lock.notifyAll()
                }
            }
        } finally {
            synchronized(entry.lock) {
                entry.isDownloading = false
                entry.activeCall = null
                entry.activeJob = null
                if (networkInterruptedError != null && !entry.isComplete && !entry.isDeleted) {
                    entry.lastError = networkInterruptedError
                    entry.lastErrorWasNetwork = true
                }
                entry.lock.notifyAll()
            }
            if (shouldNotifyComplete && !entry.isDeleted && !isReleased) {
                Log.d(LOG_TAG, "Temporal completa [${entry.key}] (${entry.downloadedBytes} bytes)")
                onDownloadComplete(entry.key)
            } else if (networkInterruptedError != null && !entry.isDeleted && !isReleased) {
                Log.w(
                    LOG_TAG,
                    "Descarga temporal pausada por red [${entry.key}] (${entry.downloadedBytes}/${entry.totalBytes} bytes)"
                )
                onDownloadInterruptedByNetwork(entry.key, networkInterruptedError)
            }
        }
    }

    private fun evictIfOverLimitLocked(incomingKey: String) {
        while (entries.size >= MAX_TEMP_TRACKS) {
            val victim = entries.values
                .filter { it.key != incomingKey && it.key != currentKey }
                .minByOrNull { it.lastAccessNs }
                ?: entries.values
                    .filter { it.key != incomingKey }
                    .minByOrNull { it.lastAccessNs }
                ?: break
            entries.remove(victim.key)
            cancelAndDeleteEntry(victim)
        }
    }

    private fun cancelAndDeleteEntry(entry: Entry) {
        synchronized(entry.lock) {
            entry.isDeleted = true
            entry.isDownloading = false
            entry.activeCall?.cancel()
            entry.activeJob?.cancel()
            entry.activeCall = null
            entry.activeJob = null
            entry.lock.notifyAll()
        }
        runCatching {
            if (entry.file.exists()) {
                entry.file.delete()
            }
        }
    }

    private fun pruneOrphanedFiles() {
        runCatching {
            cacheDir.listFiles()?.forEach { file ->
                runCatching { file.delete() }
            }
        }
    }

    private fun cleanupDiskNotIn(allowedKeys: Set<String>) {
        val allowedNames = allowedKeys.map { "$it$PART_SUFFIX" }.toSet()
        runCatching {
            cacheDir.listFiles()?.forEach { file ->
                if (file.name !in allowedNames) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    private fun parseTotalLengthFromContentRange(header: String?): Long {
        if (header.isNullOrBlank()) return UNKNOWN_LENGTH
        val slash = header.lastIndexOf('/')
        if (slash !in 0 until header.lastIndex) return UNKNOWN_LENGTH
        return header.substring(slash + 1).trim().toLongOrNull()?.takeIf { it > 0L } ?: UNKNOWN_LENGTH
    }

    private fun sanitizeKey(raw: String): String =
        raw.trim().replace(UNSAFE_KEY_REGEX, "_")

    companion object {
        private const val LOG_TAG = "ZuneTempAudioCache"
        private const val CACHE_DIR_NAME = "zune_temp_audio"
        private const val PART_SUFFIX = ".part"
        private const val UNKNOWN_LENGTH = -1L

        const val MAX_TEMP_TRACKS = 2
        const val MAX_TEMP_FILE_BYTES = 20L * 1024L * 1024L // 20 MB por canción temporal

        private const val DOWNLOAD_CHUNK_BYTES = 512L * 1024L
        private const val IO_BUFFER_BYTES = 32 * 1024
        private const val DOWNLOAD_WAIT_POLL_MS = 100L
        private const val OFFLINE_WAIT_POLL_MS = 150L
        private const val MAX_DOWNLOAD_RETRIES = 3

        const val READ_EOF = -1
        const val READ_BEYOND_CAP = -2

        private val UNSAFE_KEY_REGEX = Regex("[^a-zA-Z0-9._-]")

        fun isNetworkError(error: Throwable?): Boolean {
            var current = error
            var depth = 0
            while (current != null && depth < 10) {
                when (current) {
                    is OfflineIncompleteStreamException,
                    is UnknownHostException,
                    is ConnectException,
                    is NoRouteToHostException,
                    is SocketException,
                    is SocketTimeoutException,
                    is SSLException -> return true
                    is EOFException -> return true
                }
                val msg = current.message?.lowercase(Locale.ROOT).orEmpty()
                if ("unable to resolve host" in msg ||
                    "failed to connect" in msg ||
                    "network is unreachable" in msg ||
                    "software caused connection abort" in msg ||
                    "connection reset" in msg ||
                    "stream was reset" in msg
                ) {
                    return true
                }
                current = current.cause
                depth++
            }
            return false
        }
    }
}
