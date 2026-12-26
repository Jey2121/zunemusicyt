package com.example.data.local.mediastore

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Escáner de biblioteca local offline sobre MediaStore.
 * Filtra terminantemente audios de voz y notas de WhatsApp (por ruta de carpeta, patrón de nombre,
 * formato `.opus` / `.ogg` de notas de voz y duración mínima de 30 segundos) para mostrar únicamente
 * canciones reales (MP3, FLAC, WAV, M4A y OGG musical válido).
 */
@Singleton
class LocalMediaScanner @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    private val audioCollectionUri: Uri
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

    /**
     * Observa cambios del MediaStore de forma reactiva y re-escanea la biblioteca local automáticamente.
     */
    fun observeLocalTracks(minDurationMs: Long = DEFAULT_MIN_DURATION_MS): Flow<List<Track>> =
        callbackFlow {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    launch {
                        trySend(scanTracks(minDurationMs))
                    }
                }
            }

            trySend(scanTracks(minDurationMs))

            context.contentResolver.registerContentObserver(
                audioCollectionUri,
                true,
                observer
            )

            awaitClose {
                context.contentResolver.unregisterContentObserver(observer)
            }
        }.flowOn(ioDispatcher)

    /**
     * Escanea únicamente canciones locales reales desde MediaStore, excluyendo notas de voz,
     * carpetas de WhatsApp/grabaciones, formatos `.opus` / `.ogg` de voz y pistas menores a 30 s.
     */
    suspend fun scanTracks(minDurationMs: Long = DEFAULT_MIN_DURATION_MS): List<Track> =
        withContext(ioDispatcher) {
            val effectiveMinDurationMs = minDurationMs.coerceAtLeast(DEFAULT_MIN_DURATION_MS)
            val tracks = mutableListOf<Track>()
            val projection = buildProjection()
            val (selection, selectionArgs) = buildSelection(effectiveMinDurationMs)
            val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

            context.contentResolver.query(
                audioCollectionUri,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val displayNameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val isMusicCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.IS_MUSIC)
                val isRingtoneCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_RINGTONE)
                val isAlarmCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_ALARM)
                val isNotificationCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_NOTIFICATION)
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val relativePathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
                } else {
                    -1
                }
                val isRecordingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.IS_RECORDING)
                } else {
                    -1
                }
                val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val mimeType = cursor.getString(mimeCol)
                    val displayName = cursor.getString(displayNameCol)
                    val rawTitle = cursor.getString(titleCol)?.trim().orEmpty()
                    val rawArtist = cursor.getString(artistCol)
                    val rawAlbum = cursor.getString(albumCol)
                    val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L)
                    val sizeBytes = cursor.getLong(sizeCol).takeIf { it > 0L }
                    val isMusic = cursor.getInt(isMusicCol) != 0
                    val isRingtone = isRingtoneCol >= 0 && cursor.getInt(isRingtoneCol) != 0
                    val isAlarm = isAlarmCol >= 0 && cursor.getInt(isAlarmCol) != 0
                    val isNotification = isNotificationCol >= 0 && cursor.getInt(isNotificationCol) != 0
                    val isRecording = isRecordingCol >= 0 && cursor.getInt(isRecordingCol) != 0
                    val filePath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val relativePath = if (relativePathCol >= 0) cursor.getString(relativePathCol) else null
                    val bucketName = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                    val bitrateKbps = extractBitrateKbps(
                        bitrateColumnIndex = bitrateCol,
                        rawBitrateBps = if (bitrateCol >= 0) cursor.getInt(bitrateCol) else 0,
                        sizeBytes = sizeBytes,
                        durationMs = durationMs
                    )

                    val format = resolveFilteredFormat(
                        mimeType = mimeType,
                        displayName = displayName,
                        title = rawTitle,
                        artist = rawArtist,
                        album = rawAlbum,
                        filePath = filePath,
                        relativePath = relativePath,
                        bucketName = bucketName,
                        durationMs = durationMs,
                        minDurationMs = effectiveMinDurationMs,
                        bitrateKbps = bitrateKbps,
                        isMusic = isMusic,
                        isRingtone = isRingtone,
                        isAlarm = isAlarm,
                        isNotification = isNotification,
                        isRecording = isRecording
                    ) ?: continue

                    val mediaId = cursor.getLong(idCol)
                    val albumId = cursor.getLong(albumIdCol)
                    val contentUri = ContentUris.withAppendedId(audioCollectionUri, mediaId)
                    val artworkUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(ALBUM_ART_URI, albumId).toString()
                    } else {
                        null
                    }

                    val title = rawTitle.ifEmpty {
                        displayName?.substringBeforeLast('.')?.trim().orEmpty().ifEmpty { UNKNOWN_TITLE }
                    }
                    val artist = normalizeMetadata(rawArtist, UNKNOWN_ARTIST)
                    val album = normalizeMetadata(rawAlbum, UNKNOWN_ALBUM)
                    val rawTrack = cursor.getInt(trackCol)
                    val trackNumber = (rawTrack % 1000).takeIf { it > 0 }
                    val year = cursor.getInt(yearCol).takeIf { it > 0 }
                    val dateAdded = cursor.getLong(dateAddedCol)

                    tracks += Track(
                        id = Track.localId(mediaId),
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = durationMs,
                        source = TrackSource.LOCAL,
                        mediaUri = contentUri.toString(),
                        artworkUri = artworkUri,
                        albumId = albumId.takeIf { it > 0L },
                        trackNumber = trackNumber,
                        year = year,
                        mimeType = mimeType,
                        audioFormat = format,
                        bitrateKbps = bitrateKbps,
                        sizeBytes = sizeBytes,
                        dateAddedSeconds = dateAdded
                    )
                }
            }

            tracks
        }

    /**
     * Busca una pista local puntual a partir de su ID de MediaStore aplicando los mismos filtros
     * de exclusión de notas de voz, WhatsApp y duración mínima.
     */
    suspend fun scanTrackById(mediaStoreId: Long): Track? = withContext(ioDispatcher) {
        val projection = buildProjection()
        val selection = "${MediaStore.Audio.Media._ID} = ?"
        val selectionArgs = arrayOf(mediaStoreId.toString())

        context.contentResolver.query(
            audioCollectionUri,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@withContext null

            val mimeType = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE))
            val displayName = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME))
            val rawTitle = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE))?.trim().orEmpty()
            val rawArtist = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST))
            val rawAlbum = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM))
            val durationMs = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)).coerceAtLeast(0L)
            val sizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)).takeIf { it > 0L }
            val isMusic = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.IS_MUSIC)) != 0
            val isRingtoneCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_RINGTONE)
            val isAlarmCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_ALARM)
            val isNotificationCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_NOTIFICATION)
            @Suppress("DEPRECATION")
            val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            val relativePathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                -1
            }
            val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
            } else {
                -1
            }
            val isRecordingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                cursor.getColumnIndex(MediaStore.Audio.Media.IS_RECORDING)
            } else {
                -1
            }
            val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else {
                -1
            }
            val bitrateKbps = extractBitrateKbps(
                bitrateColumnIndex = bitrateCol,
                rawBitrateBps = if (bitrateCol >= 0) cursor.getInt(bitrateCol) else 0,
                sizeBytes = sizeBytes,
                durationMs = durationMs
            )

            val format = resolveFilteredFormat(
                mimeType = mimeType,
                displayName = displayName,
                title = rawTitle,
                artist = rawArtist,
                album = rawAlbum,
                filePath = if (dataCol >= 0) cursor.getString(dataCol) else null,
                relativePath = if (relativePathCol >= 0) cursor.getString(relativePathCol) else null,
                bucketName = if (bucketCol >= 0) cursor.getString(bucketCol) else null,
                durationMs = durationMs,
                minDurationMs = DEFAULT_MIN_DURATION_MS,
                bitrateKbps = bitrateKbps,
                isMusic = isMusic,
                isRingtone = isRingtoneCol >= 0 && cursor.getInt(isRingtoneCol) != 0,
                isAlarm = isAlarmCol >= 0 && cursor.getInt(isAlarmCol) != 0,
                isNotification = isNotificationCol >= 0 && cursor.getInt(isNotificationCol) != 0,
                isRecording = isRecordingCol >= 0 && cursor.getInt(isRecordingCol) != 0
            ) ?: return@withContext null

            val albumId = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID))
            val contentUri = ContentUris.withAppendedId(audioCollectionUri, mediaStoreId)

            Track(
                id = Track.localId(mediaStoreId),
                title = rawTitle.ifEmpty { displayName?.substringBeforeLast('.') ?: UNKNOWN_TITLE },
                artist = normalizeMetadata(rawArtist, UNKNOWN_ARTIST),
                album = normalizeMetadata(rawAlbum, UNKNOWN_ALBUM),
                durationMs = durationMs,
                source = TrackSource.LOCAL,
                mediaUri = contentUri.toString(),
                artworkUri = if (albumId > 0L) ContentUris.withAppendedId(ALBUM_ART_URI, albumId).toString() else null,
                albumId = albumId.takeIf { it > 0L },
                trackNumber = (cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)) % 1000)
                    .takeIf { it > 0 },
                year = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)).takeIf { it > 0 },
                mimeType = mimeType,
                audioFormat = format,
                bitrateKbps = bitrateKbps,
                sizeBytes = sizeBytes,
                dateAddedSeconds = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED))
            )
        }
    }

    private fun buildSelection(minDurationMs: Long): Pair<String, Array<String>> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()

        clauses += "${MediaStore.Audio.Media.DURATION} >= ?"
        args += minDurationMs.toString()

        clauses += "(${MediaStore.Audio.Media.IS_RINGTONE} IS NULL OR ${MediaStore.Audio.Media.IS_RINGTONE} = 0)"
        clauses += "(${MediaStore.Audio.Media.IS_ALARM} IS NULL OR ${MediaStore.Audio.Media.IS_ALARM} = 0)"
        clauses += "(${MediaStore.Audio.Media.IS_NOTIFICATION} IS NULL OR ${MediaStore.Audio.Media.IS_NOTIFICATION} = 0)"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            clauses += "(${MediaStore.Audio.Media.IS_RECORDING} IS NULL OR ${MediaStore.Audio.Media.IS_RECORDING} = 0)"
        }

        // Filtro SQL temprano por formato .opus y patrones de notas de voz WhatsApp
        clauses += "(${MediaStore.Audio.Media.DISPLAY_NAME} IS NULL OR LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) NOT LIKE ?)"
        args += "%.opus"
        clauses += "(${MediaStore.Audio.Media.DISPLAY_NAME} IS NULL OR LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) NOT LIKE ?)"
        args += "ptt-%-wa%"
        clauses += "(${MediaStore.Audio.Media.DISPLAY_NAME} IS NULL OR LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) NOT LIKE ?)"
        args += "aud-%-wa%"

        // Filtro SQL temprano por ruta física (_data) excluyendo WhatsApp y notas de voz
        @Suppress("DEPRECATION")
        val dataCol = MediaStore.Audio.Media.DATA
        clauses += "($dataCol IS NULL OR LOWER($dataCol) NOT LIKE ?)"
        args += "%whatsapp%"
        clauses += "($dataCol IS NULL OR LOWER($dataCol) NOT LIKE ?)"
        args += "%voice notes%"
        clauses += "($dataCol IS NULL OR LOWER($dataCol) NOT LIKE ?)"
        args += "%com.whatsapp%"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relCol = MediaStore.Audio.Media.RELATIVE_PATH
            clauses += "($relCol IS NULL OR LOWER($relCol) NOT LIKE ?)"
            args += "%whatsapp%"
            clauses += "($relCol IS NULL OR LOWER($relCol) NOT LIKE ?)"
            args += "%voice notes%"
            clauses += "($relCol IS NULL OR LOWER($relCol) NOT LIKE ?)"
            args += "%com.whatsapp%"
        }

        return clauses.joinToString(" AND ") to args.toTypedArray()
    }

    private fun buildProjection(): Array<String> {
        val columns = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.IS_MUSIC,
            MediaStore.Audio.Media.IS_RINGTONE,
            MediaStore.Audio.Media.IS_ALARM,
            MediaStore.Audio.Media.IS_NOTIFICATION
        )
        @Suppress("DEPRECATION")
        columns += MediaStore.Audio.Media.DATA
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            columns += MediaStore.Audio.Media.RELATIVE_PATH
            columns += MediaStore.Audio.Media.BUCKET_DISPLAY_NAME
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            columns += MediaStore.Audio.Media.BITRATE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            columns += MediaStore.Audio.Media.IS_RECORDING
        }
        return columns.toTypedArray()
    }

    private fun normalizeMetadata(raw: String?, fallback: String): String {
        val cleaned = raw?.trim().orEmpty()
        return if (cleaned.isEmpty() || cleaned.equals("<unknown>", ignoreCase = true)) {
            fallback
        } else {
            cleaned
        }
    }

    private fun extractBitrateKbps(
        bitrateColumnIndex: Int,
        rawBitrateBps: Int,
        sizeBytes: Long?,
        durationMs: Long
    ): Int? {
        if (bitrateColumnIndex >= 0 && rawBitrateBps > 0) {
            return (rawBitrateBps / 1000).coerceAtLeast(1)
        }
        if (sizeBytes != null && sizeBytes > 0L && durationMs > 0L) {
            // Estimación aproximada en kbps: (bytes * 8) / ms
            return ((sizeBytes * 8L) / durationMs).toInt().coerceAtLeast(1)
        }
        return null
    }

    companion object {
        const val DEFAULT_MIN_DURATION_MS = 30_000L
        private const val MIN_OGG_MUSIC_BITRATE_KBPS = 64
        private const val UNKNOWN_TITLE = "Sin título"
        private const val UNKNOWN_ARTIST = "Artista desconocido"
        private const val UNKNOWN_ALBUM = "Álbum desconocido"

        private val ALBUM_ART_URI: Uri by lazy {
            Uri.parse("content://media/external/audio/albumart")
        }

        private val ALLOWED_LOCAL_FORMATS: Set<AudioFormat> = setOf(
            AudioFormat.MP3,
            AudioFormat.FLAC,
            AudioFormat.WAV,
            AudioFormat.M4A,
            AudioFormat.OGG
        )

        /**
         * Solo formatos lossless musicales genuinos pueden saltarse el flag `IS_MUSIC` en OEMs
         * antiguos; nunca `.opus` ni `.ogg` para evitar notas de voz o sonidos del sistema.
         */
        private val NON_MUSIC_FLAG_FALLBACK_FORMATS: Set<AudioFormat> = setOf(
            AudioFormat.FLAC,
            AudioFormat.WAV
        )

        private val EXCLUDED_VOICE_EXTENSIONS: Set<String> = setOf(
            "opus",
            "amr",
            "awb",
            "3gp",
            "3gpp",
            "spx",
            "qcp"
        )

        private val EXCLUDED_PATH_FRAGMENTS: List<String> = listOf(
            "whatsapp",
            "whatsapp audio",
            "whatsapp voice notes",
            "android/media/com.whatsapp",
            "com.whatsapp",
            "com.whatsapp.w4b",
            "voice notes",
            "voicenotes",
            "voice_notes",
            "voice recorder",
            "voicerecorder",
            "soundrecorder",
            "sound recorder",
            "call recordings",
            "callrecordings",
            "call_recordings",
            "/recordings/",
            "recordings/",
            "grabaciones",
            "notas de voz",
            "telegram audio",
            "telegram voice",
            "org.telegram.messenger",
            "android/media/com.facebook.orca",
            "android/data/",
            "/ringtones/",
            "ringtones/",
            "/notifications/",
            "notifications/",
            "/alarms/",
            "alarms/"
        )

        private val WHATSAPP_AND_VOICE_NAME_PATTERNS: List<Regex> = listOf(
            Regex("^ptt[-_]?\\d{6,8}[-_]?wa\\d+", RegexOption.IGNORE_CASE),
            Regex("^aud[-_]?\\d{6,8}[-_]?wa\\d+", RegexOption.IGNORE_CASE),
            Regex("^audio[-_]\\d{4}[-_]\\d{2}[-_]\\d{2}", RegexOption.IGNORE_CASE),
            Regex("^wa\\d{4,}", RegexOption.IGNORE_CASE),
            Regex("^voice[-_\\s]?note", RegexOption.IGNORE_CASE),
            Regex("^nota[-_\\s]?de[-_\\s]?voz", RegexOption.IGNORE_CASE),
            Regex("^(voice|audio|call)[-_\\s]?(rec|record|recording)", RegexOption.IGNORE_CASE),
            Regex("^grabaci[oó]n[-_\\s]?\\d*", RegexOption.IGNORE_CASE)
        )

        private val UNKNOWN_META_TOKENS: Set<String> = setOf(
            "",
            "<unknown>",
            "unknown",
            "unknown artist",
            "unknown album",
            "artista desconocido",
            "álbum desconocido",
            "desconocido",
            "none"
        )

        /**
         * Regla central de filtrado para pistas del MediaStore:
         * Devuelve el [AudioFormat] si el archivo es una canción local real, o `null` si debe
         * excluirse por duración (< 30 s), ruta/carpeta de WhatsApp o grabaciones, patrón de nota
         * de voz, extensión `.opus`, `.ogg` de nota de voz o flag del sistema.
         */
        internal fun resolveFilteredFormat(
            mimeType: String?,
            displayName: String?,
            title: String?,
            artist: String?,
            album: String?,
            filePath: String?,
            relativePath: String?,
            bucketName: String?,
            durationMs: Long,
            minDurationMs: Long = DEFAULT_MIN_DURATION_MS,
            bitrateKbps: Int? = null,
            isMusic: Boolean = true,
            isRingtone: Boolean = false,
            isAlarm: Boolean = false,
            isNotification: Boolean = false,
            isRecording: Boolean = false
        ): AudioFormat? {
            // 1. Duración mínima estricta (mínimo 30 segundos)
            val thresholdMs = minDurationMs.coerceAtLeast(DEFAULT_MIN_DURATION_MS)
            if (durationMs < thresholdMs) return null

            // 2. Excluir tonos, alarmas, notificaciones y grabaciones marcadas por el sistema
            if (isRingtone || isAlarm || isNotification || isRecording) return null

            // 3. Excluir terminantemente carpetas de WhatsApp, Voice Notes, Grabaciones y sistema
            if (isExcludedFolderOrPath(filePath, relativePath, bucketName, album)) return null

            // 4. Excluir patrones de nombre de notas de voz de WhatsApp (PTT-*, AUD-*-WA*, etc.)
            if (isVoiceNoteName(displayName, title)) return null

            // 5. Filtrar formato de archivo: excluir .opus y códecs de voz
            val ext = displayName
                ?.substringAfterLast('.', missingDelimiterValue = "")
                ?.lowercase(Locale.ROOT)
                ?.trim()
                .orEmpty()
            val normalizedMime = mimeType?.lowercase(Locale.ROOT)?.trim().orEmpty()

            if (ext in EXCLUDED_VOICE_EXTENSIONS ||
                "opus" in normalizedMime ||
                "amr" in normalizedMime ||
                "3gpp" in normalizedMime
            ) {
                return null
            }

            val parsedFormat = AudioFormat.fromMimeOrExtension(mimeType, displayName)
            if (parsedFormat !in ALLOWED_LOCAL_FORMATS) return null

            // 6. Trato estricto para .ogg: excluir notas de voz en contenedor OGG
            if (parsedFormat == AudioFormat.OGG || ext == "ogg" || ext == "oga") {
                if (!isMusic) return null
                if (bitrateKbps != null && bitrateKbps < MIN_OGG_MUSIC_BITRATE_KBPS) return null
                val hasRealArtist = !isUnknownMetadata(artist)
                val hasRealAlbum = !isUnknownMetadata(album) && !isLikelyFolderAlbumName(album, bucketName)
                if (!hasRealArtist && !hasRealAlbum) return null
            }

            // 7. Verificar flag IS_MUSIC (solo FLAC/WAV lossless pueden omitirlo en OEMs antiguos)
            if (!isMusic && parsedFormat !in NON_MUSIC_FLAG_FALLBACK_FORMATS) {
                return null
            }

            return parsedFormat
        }

        private fun isExcludedFolderOrPath(
            filePath: String?,
            relativePath: String?,
            bucketName: String?,
            album: String?
        ): Boolean {
            val candidates = listOfNotNull(filePath, relativePath, bucketName, album)
                .map { it.replace('\\', '/').lowercase(Locale.ROOT).trim() }
                .filter { it.isNotEmpty() }

            return candidates.any { value ->
                EXCLUDED_PATH_FRAGMENTS.any { forbidden -> value.contains(forbidden) }
            }
        }

        private fun isVoiceNoteName(displayName: String?, title: String?): Boolean {
            val names = listOfNotNull(displayName, title)
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            return names.any { raw ->
                val lower = raw.lowercase(Locale.ROOT)
                lower.contains("whatsapp") ||
                    lower.contains("voice note") ||
                    lower.contains("nota de voz") ||
                    WHATSAPP_AND_VOICE_NAME_PATTERNS.any { regex -> regex.containsMatchIn(raw) }
            }
        }

        private fun isUnknownMetadata(raw: String?): Boolean {
            val cleaned = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return cleaned in UNKNOWN_META_TOKENS
        }

        private fun isLikelyFolderAlbumName(album: String?, bucketName: String?): Boolean {
            val cleanAlbum = album?.trim()?.lowercase(Locale.ROOT).orEmpty()
            if (cleanAlbum.isEmpty()) return true
            val cleanBucket = bucketName?.trim()?.lowercase(Locale.ROOT).orEmpty()
            if (cleanBucket.isNotEmpty() && cleanAlbum == cleanBucket) return true
            return cleanAlbum in setOf(
                "download",
                "downloads",
                "descargas",
                "audio",
                "media",
                "record",
                "recordings",
                "voice",
                "sent",
                "private"
            )
        }
    }
}
