package com.example.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * Origen de reproducción de una pista dentro del reproductor híbrido.
 */
@Serializable
enum class TrackSource {
    LOCAL,
    YOUTUBE_MUSIC
}

/**
 * Formatos de audio soportados tanto por MediaStore offline como por streams directos de YouTube Music.
 */
@Serializable
enum class AudioFormat(
    val displayName: String,
    val isLossless: Boolean = false
) {
    MP3("MP3"),
    FLAC("FLAC", isLossless = true),
    WAV("WAV", isLossless = true),
    M4A("M4A"),
    OGG("OGG"),
    OPUS("OPUS"),
    AAC("AAC"),
    UNKNOWN("AUDIO");

    companion object {
        val LOCAL_SUPPORTED_EXTENSIONS: Set<String> = setOf(
            "mp3", "flac", "wav", "m4a", "ogg", "opus"
        )

        val LOCAL_SUPPORTED_MIME_TYPES: Set<String> = setOf(
            "audio/mpeg",
            "audio/mp3",
            "audio/flac",
            "audio/x-flac",
            "audio/wav",
            "audio/x-wav",
            "audio/vnd.wave",
            "audio/mp4",
            "audio/m4a",
            "audio/x-m4a",
            "audio/mp4a-latm",
            "audio/ogg",
            "audio/vorbis",
            "audio/opus",
            "audio/ogg; codecs=opus",
            "audio/webm"
        )

        fun fromMimeOrExtension(mimeType: String?, fileNameOrPath: String?): AudioFormat {
            val ext = fileNameOrPath
                ?.substringAfterLast('.', missingDelimiterValue = "")
                ?.lowercase(Locale.ROOT)
                ?.trim()

            when (ext) {
                "flac" -> return FLAC
                "wav", "wave" -> return WAV
                "opus" -> return OPUS
                "ogg", "oga" -> return OGG
                "m4a", "mp4" -> return M4A
                "mp3" -> return MP3
                "aac" -> return AAC
            }

            val normalizedMime = mimeType?.lowercase(Locale.ROOT)?.trim().orEmpty()
            return when {
                "flac" in normalizedMime -> FLAC
                "wav" in normalizedMime || "wave" in normalizedMime -> WAV
                "opus" in normalizedMime -> OPUS
                "ogg" in normalizedMime || "vorbis" in normalizedMime -> OGG
                "m4a" in normalizedMime || "mp4" in normalizedMime -> M4A
                "mpeg" in normalizedMime || "mp3" in normalizedMime -> MP3
                "aac" in normalizedMime -> AAC
                else -> UNKNOWN
            }
        }
    }
}

/**
 * Segmento no musical o promocional (patrocinios, autopromoción, intros/outros ajenos a la canción)
 * obtenido para salto automático durante la reproducción en Media3.
 */
@Immutable
@Serializable
data class SponsorSegment(
    val startMs: Long,
    val endMs: Long,
    val category: String,
    val uuid: String = ""
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

/**
 * Stream de audio directo resuelto desde YouTube Music (libre de anuncios pre/mid/post-roll)
 * junto con metadatos técnicos y segmentos publicitarios/no-musicales para saltar.
 */
@Immutable
@Serializable
data class ResolvedAudioStream(
    val videoId: String,
    val streamUrl: String,
    val mimeType: String,
    val audioFormat: AudioFormat,
    val bitrateKbps: Int,
    val codec: String? = null,
    val durationMs: Long = 0L,
    val expiresAtEpochMs: Long? = null,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val userAgent: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val clientName: String? = null,
    val contentLengthBytes: Long? = null,
    val useRangeChunks: Boolean = false,
    val rangeChunkSizeBytes: Long = 0L,
    val requireBoundedRange: Boolean = false
) {
    fun isExpired(nowEpochMs: Long = System.currentTimeMillis(), safetyBufferMs: Long = 3 * 60_000L): Boolean {
        val expiry = expiresAtEpochMs ?: return false
        return nowEpochMs + safetyBufferMs >= expiry
    }
}

/**
 * Stream progresivo muxed (video + audio, priorizando 360p MP4 / itag=18) para episodios de podcast
 * que dispongan de video en YouTube. Nunca se utiliza para pistas de música.
 */
@Immutable
data class ResolvedPodcastVideoStream(
    val videoId: String,
    val streamUrl: String,
    val mimeType: String,
    val width: Int = 640,
    val height: Int = 360,
    val durationMs: Long = 0L,
    val expiresAtEpochMs: Long? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val contentLengthBytes: Long? = null
) {
    fun isExpired(nowEpochMs: Long = System.currentTimeMillis(), safetyBufferMs: Long = 3 * 60_000L): Boolean {
        val expiry = expiresAtEpochMs ?: return false
        return nowEpochMs + safetyBufferMs >= expiry
    }

    fun toResolvedAudioStream(): ResolvedAudioStream = ResolvedAudioStream(
        videoId = videoId,
        streamUrl = streamUrl,
        mimeType = mimeType,
        audioFormat = AudioFormat.M4A,
        bitrateKbps = 128,
        codec = "mp4a.40.2",
        durationMs = durationMs,
        expiresAtEpochMs = expiresAtEpochMs,
        requestHeaders = requestHeaders,
        clientName = "NEWPIPE_PODCAST_VIDEO",
        contentLengthBytes = contentLengthBytes,
        useRangeChunks = streamUrl.contains("googlevideo.com", ignoreCase = true),
        rangeChunkSizeBytes = 1_024L * 1024L,
        requireBoundedRange = false
    )
}

/**
 * Modelo de dominio unificado para pistas locales offline y canciones de YouTube Music.
 */
@Immutable
@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val source: TrackSource,
    val mediaUri: String,
    val artworkUri: String? = null,
    val streamUrl: String? = null,
    val videoId: String? = null,
    val albumId: Long? = null,
    val trackNumber: Int? = null,
    val year: Int? = null,
    val mimeType: String? = null,
    val audioFormat: AudioFormat = AudioFormat.UNKNOWN,
    val bitrateKbps: Int? = null,
    val sizeBytes: Long? = null,
    val dateAddedSeconds: Long = 0L,
    val isFavorite: Boolean = false,
    val isPodcastEpisode: Boolean = false,
    val podcastShowId: String? = null,
    val podcastShowTitle: String? = null
) {
    val isLocal: Boolean get() = source == TrackSource.LOCAL
    val isRemote: Boolean get() = source == TrackSource.YOUTUBE_MUSIC
    val isLegacyCatalog: Boolean get() = id.startsWith("dz:")
    val isSpotifyCatalog: Boolean get() = id.startsWith("sp_")

    val formattedDuration: String
        get() = formatDurationMs(durationMs)

    val technicalBadge: String
        get() = buildString {
            append(audioFormat.displayName)
            bitrateKbps?.takeIf { it > 0 }?.let { kbps ->
                append(" · ")
                append(kbps)
                append(" kbps")
            }
        }

    companion object {
        fun localId(mediaStoreId: Long): String = "local:$mediaStoreId"
        fun youtubeId(videoId: String): String = "ytm:$videoId"

        fun formatDurationMs(durationMs: Long): String {
            if (durationMs <= 0L) return "00:00"
            val totalSeconds = durationMs / 1000L
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }
    }
}
