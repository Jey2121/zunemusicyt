package com.example.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class ChunkedFileDownloader(
    sharedClient: OkHttpClient
) {
    private val client: OkHttpClient = sharedClient.newBuilder()
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    companion object {
        private const val CHUNK_SIZE_BYTES = 1024L * 1024L // 1 MB por bloque
        private const val BUFFER_SIZE_BYTES = 64 * 1024    // 64 KB de buffer I/O
        private const val CALL_TIMEOUT_SECONDS = 90L
        private const val UNKNOWN_LENGTH_HEADROOM_BYTES = 2L * 1024L * 1024L
        private const val UNKNOWN_LENGTH_REPORT_STEP_BYTES = 128L * 1024L
    }

    suspend fun downloadFileChunked(
        url: String,
        outputFile: File,
        headers: Map<String, String> = emptyMap(),
        onProgress: (Float) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        val tempFile = File(outputFile.parentFile, "${outputFile.name}.tmp")
        tempFile.parentFile?.mkdirs()
        if (tempFile.exists()) tempFile.delete()

        try {
            var downloadedBytes = 0L
            var totalBytes = -1L
            var lastReportedUnknownBytes = 0L

            BufferedOutputStream(FileOutputStream(tempFile), BUFFER_SIZE_BYTES).use { out ->
                val buffer = ByteArray(BUFFER_SIZE_BYTES)
                var start = 0L

                while (true) {
                    coroutineContext.ensureActive()

                    val end = if (totalBytes > 0) {
                        minOf(start + CHUNK_SIZE_BYTES - 1, totalBytes - 1)
                    } else {
                        start + CHUNK_SIZE_BYTES - 1
                    }

                    val requestBuilder = Request.Builder()
                        .url(url)
                        .header("Range", "bytes=$start-$end")

                    headers.forEach { (k, v) -> requestBuilder.header(k, v) }

                    val call = client.newCall(requestBuilder.build())
                    val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                        if (cause != null) {
                            call.cancel()
                        }
                    }
                    var completedSingleResponse = false
                    try {
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                return@withContext false
                            }

                            val body = response.body
                            val isPartial = response.code == 206

                            if (isPartial && totalBytes < 0) {
                                totalBytes = parseTotalFromContentRange(response.header("Content-Range"))
                            } else if (!isPartial && totalBytes < 0) {
                                totalBytes = body.contentLength()
                            }

                            var chunkReadBytes = 0L
                            body.byteStream().use { input ->
                                var read: Int
                                while (input.read(buffer).also { read = it } != -1) {
                                    coroutineContext.ensureActive()
                                    out.write(buffer, 0, read)
                                    downloadedBytes += read
                                    chunkReadBytes += read
                                    if (totalBytes > 0) {
                                        onProgress((downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                                    } else if (downloadedBytes - lastReportedUnknownBytes >= UNKNOWN_LENGTH_REPORT_STEP_BYTES) {
                                        lastReportedUnknownBytes = downloadedBytes
                                        val estimatedProgress = (
                                            downloadedBytes.toFloat() /
                                                (downloadedBytes + UNKNOWN_LENGTH_HEADROOM_BYTES).toFloat()
                                            ).coerceIn(0f, 0.95f)
                                        onProgress(estimatedProgress)
                                    }
                                }
                            }

                            // Si el servidor devolvió 200 OK (archivo completo), ya terminamos
                            if (!isPartial) {
                                completedSingleResponse = true
                                return@use
                            }

                            // Si el bloque parcial vino vacío sin Content-Range total, salir para evitar bucle infinito
                            if (totalBytes < 0 && chunkReadBytes == 0L) {
                                completedSingleResponse = true
                                return@use
                            }

                            start = downloadedBytes
                        }
                        if (completedSingleResponse) {
                            break
                        }
                        if (totalBytes > 0 && downloadedBytes >= totalBytes) {
                            break
                        }
                        if (totalBytes < 0 && downloadedBytes == 0L) {
                            break
                        }
                    } finally {
                        cancelHandle?.dispose()
                    }
                }
                out.flush()
            }

            if (tempFile.length() > 0L) {
                if (outputFile.exists()) outputFile.delete()
                val renamed = tempFile.renameTo(outputFile)
                if (renamed) {
                    onProgress(1f)
                    return@withContext true
                }
            }

            tempFile.delete()
            false
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    private fun parseTotalFromContentRange(contentRange: String?): Long {
        // Formato esperado: "bytes 0-1048575/4567890"
        val totalPart = contentRange?.substringAfter('/', missingDelimiterValue = "") ?: return -1L
        return totalPart.toLongOrNull() ?: -1L
    }
}