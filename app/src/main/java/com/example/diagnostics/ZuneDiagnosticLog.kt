package com.example.diagnostics

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Categoría de entrada guardada en el registro local de diagnóstico.
 */
enum class DiagnosticCategory(val label: String) {
    SEARCH("Búsqueda"),
    PLAYBACK("Reproducción"),
    CRASH("Cierre inesperado")
}

/**
 * Entrada individual sanitizada (sin cookies, claves, tokens ni URLs firmadas).
 */
data class DiagnosticEntry(
    val timestamp: String,
    val category: DiagnosticCategory,
    val summary: String
) {
    fun formatLine(): String = "[$timestamp] [${category.label}] $summary"
}

/**
 * Registro local y persistente de los últimos errores de búsqueda, reproducción y cierres
 * inesperados de la app.
 *
 * - No muestra mensajes, toasts ni diálogos al usuario.
 * - Sanitiza automáticamente cookies, tokens, claves, cabeceras de autorización y URLs.
 * - Conserva únicamente las últimas [MAX_ENTRIES] entradas en disco (límite fijo [MAX_FILE_BYTES]).
 */
object ZuneDiagnosticLog {

    private const val LOG_TAG = "ZuneDiagLog"
    private const val FILE_NAME = "zune_diagnostics.log"
    private const val MAX_ENTRIES = 60
    private const val MAX_FILE_BYTES = 64 * 1024
    private const val MAX_SUMMARY_LENGTH = 360
    private const val MAX_CRASH_LENGTH = 1_100
    private const val MAX_STACK_FRAMES = 8

    private val lock = Any()
    private val memoryEntries = CopyOnWriteArrayList<DiagnosticEntry>()

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var crashHandlerInstalled: Boolean = false

    @Volatile
    private var previousUncaughtHandler: Thread.UncaughtExceptionHandler? = null

    private val urlRegex = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val secretKeyValueRegex = Regex(
        """(?i)(cookie|set-cookie|authorization|sapisid|sapisidhash|bearer|token|access_token|refresh_token|api[_-]?key|apikey|key|secret|password|passwd|visitor[_-]?data|x-goog-[a-z0-9-]+|sig|signature|n|lsig)\s*([=:])\s*([^\s;,&"'}\]]+)"""
    )
    private val bearerHeaderRegex = Regex("""(?i)bearer\s+[A-Za-z0-9._\-]+""")
    private val sapisidHashRegex = Regex("""(?i)sapisidhash\s+[A-Za-z0-9_:\-]+""")

    fun init(context: Context) {
        synchronized(lock) {
            val target = File(context.applicationContext.filesDir, FILE_NAME)
            if (logFile?.absolutePath == target.absolutePath && memoryEntries.isNotEmpty()) {
                return
            }
            logFile = target
            memoryEntries.clear()
            memoryEntries.addAll(loadFromDiskLocked(target))
        }
    }

    /**
     * Configura un archivo personalizado (útil en pruebas unitarias/Robolectric).
     */
    internal fun initForTesting(file: File) {
        synchronized(lock) {
            logFile = file
            memoryEntries.clear()
            memoryEntries.addAll(loadFromDiskLocked(file))
        }
    }

    /**
     * Instala una sola vez el manejador global para registrar cierres inesperados antes de
     * delegar en el manejador previo del sistema.
     */
    fun installCrashHandler() {
        if (crashHandlerInstalled) return
        synchronized(lock) {
            if (crashHandlerInstalled) return
            val existing = Thread.getDefaultUncaughtExceptionHandler()
            previousUncaughtHandler = existing
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    recordCrash(threadName = thread.name, throwable = throwable)
                }
                existing?.uncaughtException(thread, throwable)
            }
            crashHandlerInstalled = true
        }
    }

    fun recordSearchError(source: String, elapsedMs: Long, reason: String) {
        val cleanSource = sanitize(source).ifBlank { "fuente" }
        val cleanReason = sanitize(reason).ifBlank { "error" }
        append(
            category = DiagnosticCategory.SEARCH,
            rawSummary = "$cleanSource (${elapsedMs}ms): $cleanReason",
            maxLength = MAX_SUMMARY_LENGTH
        )
    }

    fun recordPlaybackError(trackTitle: String?, reason: String) {
        val label = trackTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { "\"${sanitize(it)}\"" } ?: "pista"
        val cleanReason = sanitize(reason).ifBlank { "error" }
        append(
            category = DiagnosticCategory.PLAYBACK,
            rawSummary = "$label: $cleanReason",
            maxLength = MAX_SUMMARY_LENGTH
        )
    }

    fun recordCrash(threadName: String, throwable: Throwable) {
        val type = throwable.javaClass.name
        val message = throwable.message?.let(::sanitize)?.takeIf { it.isNotBlank() } ?: "sin mensaje"
        val frames = throwable.stackTrace
            .take(MAX_STACK_FRAMES)
            .joinToString(" | ") { frame ->
                "${frame.className.substringAfterLast('.')}.${frame.methodName}:${frame.lineNumber}"
            }
        val causeLine = throwable.cause?.let { cause ->
            val causeMsg = cause.message?.let(::sanitize)?.takeIf { it.isNotBlank() }
            if (causeMsg != null) " causa=${cause.javaClass.simpleName}: $causeMsg" else " causa=${cause.javaClass.simpleName}"
        }.orEmpty()
        append(
            category = DiagnosticCategory.CRASH,
            rawSummary = "hilo=${sanitize(threadName)} $type: $message$causeLine [$frames]",
            maxLength = MAX_CRASH_LENGTH
        )
    }

    fun getEntries(): List<DiagnosticEntry> = memoryEntries.toList()

    fun readAllFormatted(): String {
        val snapshot = memoryEntries.toList()
        if (snapshot.isEmpty()) return ""
        return snapshot.asReversed().joinToString("\n") { it.formatLine() }
    }

    fun clear() {
        synchronized(lock) {
            memoryEntries.clear()
            runCatching {
                logFile?.takeIf { it.exists() }?.delete()
            }
        }
    }

    /**
     * Elimina cookies, claves, tokens, cabeceras de autorización y URLs del texto antes de
     * almacenarlo o copiarlo.
     */
    fun sanitize(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.replace('\n', ' ').replace('\r', ' ').trim()
        text = urlRegex.replace(text, "[url]")
        text = sapisidHashRegex.replace(text, "SAPISIDHASH [oculto]")
        text = bearerHeaderRegex.replace(text, "Bearer [oculto]")
        text = secretKeyValueRegex.replace(text) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}[oculto]"
        }
        return text.replace(Regex("""\s{2,}"""), " ").trim()
    }

    private fun append(category: DiagnosticCategory, rawSummary: String, maxLength: Int) {
        val cleanSummary = sanitize(rawSummary).take(maxLength)
        if (cleanSummary.isBlank()) return
        val entry = DiagnosticEntry(
            timestamp = currentTimestamp(),
            category = category,
            summary = cleanSummary
        )
        synchronized(lock) {
            memoryEntries.add(entry)
            while (memoryEntries.size > MAX_ENTRIES) {
                memoryEntries.removeAt(0)
            }
            val file = logFile
            if (file != null) {
                writeToDiskLocked(file, memoryEntries)
            }
        }
        runCatching {
            Log.d(LOG_TAG, entry.formatLine())
        }
    }

    private fun writeToDiskLocked(file: File, entries: List<DiagnosticEntry>) {
        runCatching {
            file.parentFile?.mkdirs()
            val lines = entries.map { entry ->
                "${entry.timestamp}\t${entry.category.name}\t${entry.summary}"
            }
            var payload = lines.joinToString("\n")
            if (payload.toByteArray(Charsets.UTF_8).size > MAX_FILE_BYTES) {
                val trimmed = lines.toMutableList()
                while (trimmed.size > 1 && trimmed.joinToString("\n").toByteArray(Charsets.UTF_8).size > MAX_FILE_BYTES) {
                    trimmed.removeAt(0)
                }
                payload = trimmed.joinToString("\n")
            }
            file.writeText(payload, Charsets.UTF_8)
        }
    }

    private fun loadFromDiskLocked(file: File): List<DiagnosticEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            file.readLines(Charsets.UTF_8)
                .mapNotNull { line ->
                    val parts = line.split('\t', limit = 3)
                    if (parts.size < 3) return@mapNotNull null
                    val category = runCatching { DiagnosticCategory.valueOf(parts[1]) }
                        .getOrDefault(DiagnosticCategory.PLAYBACK)
                    DiagnosticEntry(
                        timestamp = parts[0],
                        category = category,
                        summary = sanitize(parts[2]).take(MAX_CRASH_LENGTH)
                    )
                }
                .takeLast(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }

    private fun currentTimestamp(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        fmt.timeZone = TimeZone.getDefault()
        return fmt.format(Date())
    }
}
