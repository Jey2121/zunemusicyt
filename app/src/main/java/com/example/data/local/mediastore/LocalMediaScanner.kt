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
 * Soporta MP3, FLAC, WAV, M4A, OGG y Opus, preservando metadatos de álbum, carátula y bitrate.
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
     * Escanea todas las pistas locales válidas (MP3, FLAC, WAV, M4A, OGG, Opus) desde MediaStore.
     */
    suspend fun scanTracks(minDurationMs: Long = DEFAULT_MIN_DURATION_MS): List<Track> =
        withContext(ioDispatcher) {
            val tracks = mutableListOf<Track>()
            val projection = buildProjection()
            val selection = "${MediaStore.Audio.Media.DURATION} >= ?"
            val selectionArgs = arrayOf(minDurationMs.toString())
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
                val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val mimeType = cursor.getString(mimeCol)
                    val displayName = cursor.getString(displayNameCol)
                    val isMusic = cursor.getInt(isMusicCol) != 0

                    val format = resolveSupportedFormat(mimeType, displayName) ?: continue

                    // Algunos escáneres OEM no marcan FLAC/Opus/WAV como IS_MUSIC=1; permitimos esos formatos
                    if (!isMusic && format !in NON_MUSIC_FLAG_FALLBACK_FORMATS) {
                        continue
                    }

                    val mediaId = cursor.getLong(idCol)
                    val albumId = cursor.getLong(albumIdCol)
                    val contentUri = ContentUris.withAppendedId(audioCollectionUri, mediaId)
                    val artworkUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(ALBUM_ART_URI, albumId).toString()
                    } else {
                        null
                    }

                    val rawTitle = cursor.getString(titleCol)?.trim().orEmpty()
                    val title = rawTitle.ifEmpty {
                        displayName?.substringBeforeLast('.')?.trim().orEmpty().ifEmpty { UNKNOWN_TITLE }
                    }
                    val artist = normalizeMetadata(cursor.getString(artistCol), UNKNOWN_ARTIST)
                    val album = normalizeMetadata(cursor.getString(albumCol), UNKNOWN_ALBUM)
                    val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L)
                    val sizeBytes = cursor.getLong(sizeCol).takeIf { it > 0L }
                    val rawTrack = cursor.getInt(trackCol)
                    val trackNumber = (rawTrack % 1000).takeIf { it > 0 }
                    val year = cursor.getInt(yearCol).takeIf { it > 0 }
                    val dateAdded = cursor.getLong(dateAddedCol)
                    val bitrateKbps = extractBitrateKbps(
                        bitrateColumnIndex = bitrateCol,
                        rawBitrateBps = if (bitrateCol >= 0) cursor.getInt(bitrateCol) else 0,
                        sizeBytes = sizeBytes,
                        durationMs = durationMs
                    )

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
     * Busca una pista local puntual a partir de su ID de MediaStore.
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
            val format = resolveSupportedFormat(mimeType, displayName) ?: return@withContext null
            val albumId = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID))
            val contentUri = ContentUris.withAppendedId(audioCollectionUri, mediaStoreId)
            val durationMs = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)).coerceAtLeast(0L)
            val sizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)).takeIf { it > 0L }
            val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else {
                -1
            }

            Track(
                id = Track.localId(mediaStoreId),
                title = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE))
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { displayName?.substringBeforeLast('.') ?: UNKNOWN_TITLE },
                artist = normalizeMetadata(
                    cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)),
                    UNKNOWN_ARTIST
                ),
                album = normalizeMetadata(
                    cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)),
                    UNKNOWN_ALBUM
                ),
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
                bitrateKbps = extractBitrateKbps(
                    bitrateColumnIndex = bitrateCol,
                    rawBitrateBps = if (bitrateCol >= 0) cursor.getInt(bitrateCol) else 0,
                    sizeBytes = sizeBytes,
                    durationMs = durationMs
                ),
                sizeBytes = sizeBytes,
                dateAddedSeconds = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED))
            )
        }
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
            MediaStore.Audio.Media.IS_MUSIC
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            columns += MediaStore.Audio.Media.BITRATE
        }
        return columns.toTypedArray()
    }

    private fun resolveSupportedFormat(mimeType: String?, displayName: String?): AudioFormat? {
        val ext = displayName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase(Locale.ROOT)
            ?.trim()
            .orEmpty()

        val normalizedMime = mimeType?.lowercase(Locale.ROOT)?.trim().orEmpty()

        val isSupported = ext in AudioFormat.LOCAL_SUPPORTED_EXTENSIONS ||
            normalizedMime in AudioFormat.LOCAL_SUPPORTED_MIME_TYPES ||
            "opus" in normalizedMime ||
            "flac" in normalizedMime

        if (!isSupported) return null

        val parsed = AudioFormat.fromMimeOrExtension(mimeType, displayName)
        return parsed.takeIf { it in ALLOWED_LOCAL_FORMATS }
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
        private const val DEFAULT_MIN_DURATION_MS = 15_000L
        private const val UNKNOWN_TITLE = "Sin título"
        private const val UNKNOWN_ARTIST = "Artista desconocido"
        private const val UNKNOWN_ALBUM = "Álbum desconocido"

        private val ALBUM_ART_URI: Uri = Uri.parse("content://media/external/audio/albumart")

        private val ALLOWED_LOCAL_FORMATS: Set<AudioFormat> = setOf(
            AudioFormat.MP3,
            AudioFormat.FLAC,
            AudioFormat.WAV,
            AudioFormat.M4A,
            AudioFormat.OGG,
            AudioFormat.OPUS
        )

        private val NON_MUSIC_FLAG_FALLBACK_FORMATS: Set<AudioFormat> = setOf(
            AudioFormat.FLAC,
            AudioFormat.WAV,
            AudioFormat.OPUS,
            AudioFormat.OGG
        )
    }
}
