package com.example.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.example.domain.model.AudioFormat
import com.example.domain.model.ResolvedAudioStream
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Utilidad de conversión bidireccional entre el modelo de dominio [Track] y [MediaItem] de Media3,
 * preservando metadatos técnicos (origen, videoId, formato, duración, bitrate) para reproducción
 * en segundo plano, notificaciones y Android Auto.
 */
object TrackMediaMapper {
    const val EXTRA_SOURCE = "zune_source"
    const val EXTRA_VIDEO_ID = "zune_video_id"
    const val EXTRA_MEDIA_URI = "zune_media_uri"
    const val EXTRA_ARTWORK_URI = "zune_artwork_uri"
    const val EXTRA_DURATION_MS = "zune_duration_ms"
    const val EXTRA_AUDIO_FORMAT = "zune_audio_format"
    const val EXTRA_BITRATE_KBPS = "zune_bitrate_kbps"
    const val EXTRA_IS_FAVORITE = "zune_is_favorite"

    fun Track.toMediaItem(
        resolvedUri: String? = null,
        resolvedMimeType: String? = null
    ): MediaItem {
        val extras = Bundle().apply {
            putString(EXTRA_SOURCE, source.name)
            putString(EXTRA_VIDEO_ID, videoId)
            putString(EXTRA_MEDIA_URI, mediaUri)
            putString(EXTRA_ARTWORK_URI, artworkUri)
            putLong(EXTRA_DURATION_MS, durationMs)
            putString(EXTRA_AUDIO_FORMAT, audioFormat.name)
            putInt(EXTRA_BITRATE_KBPS, bitrateKbps ?: -1)
            putBoolean(EXTRA_IS_FAVORITE, isFavorite)
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)

        artworkUri?.takeIf { it.isNotBlank() }?.let { art ->
            runCatching { Uri.parse(art) }.getOrNull()?.let { metadataBuilder.setArtworkUri(it) }
        }

        val effectiveUri = resolvedUri
            ?: streamUrl?.takeIf { it.isNotBlank() }
            ?: if (isLocal) mediaUri else ""

        val itemBuilder = MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(metadataBuilder.build())

        if (effectiveUri.isNotBlank()) {
            itemBuilder.setUri(effectiveUri)
            val cleanMime = (resolvedMimeType ?: mimeType)
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { mime ->
                    mime.startsWith("audio/") || mime.equals("application/x-mpegURL", ignoreCase = true)
                }
            if (cleanMime != null && effectiveUri.startsWith("http")) {
                itemBuilder.setMimeType(cleanMime)
            }
        }

        return itemBuilder.build()
    }

    fun MediaItem.toTrack(): Track {
        val meta = mediaMetadata
        val extras = meta.extras
        val sourceName = extras?.getString(EXTRA_SOURCE)
        val source = when {
            !sourceName.isNullOrBlank() -> runCatching { TrackSource.valueOf(sourceName) }
                .getOrDefault(if (mediaId.startsWith("local:")) TrackSource.LOCAL else TrackSource.YOUTUBE_MUSIC)
            mediaId.startsWith("local:") -> TrackSource.LOCAL
            else -> TrackSource.YOUTUBE_MUSIC
        }

        val videoId = extras?.getString(EXTRA_VIDEO_ID)
            ?: mediaId.removePrefix("ytm:").takeIf { mediaId.startsWith("ytm:") }
        val localUri = localConfiguration?.uri?.toString().orEmpty()
        val storedMediaUri = extras?.getString(EXTRA_MEDIA_URI).orEmpty()
        val formatName = extras?.getString(EXTRA_AUDIO_FORMAT)
        val audioFormat = formatName?.let {
            runCatching { AudioFormat.valueOf(it) }.getOrDefault(AudioFormat.UNKNOWN)
        } ?: AudioFormat.UNKNOWN
        val bitrate = extras?.getInt(EXTRA_BITRATE_KBPS, -1)?.takeIf { it > 0 }

        return Track(
            id = mediaId.ifBlank { "zune:${System.identityHashCode(this)}" },
            title = meta.title?.toString()?.ifBlank { "Pista sin título" } ?: "Pista sin título",
            artist = meta.artist?.toString()?.ifBlank { "Artista desconocido" } ?: "Artista desconocido",
            album = meta.albumTitle?.toString()?.ifBlank { "Álbum desconocido" } ?: "Álbum desconocido",
            durationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
            source = source,
            mediaUri = storedMediaUri.ifBlank { localUri },
            artworkUri = extras?.getString(EXTRA_ARTWORK_URI) ?: meta.artworkUri?.toString(),
            streamUrl = localUri.takeIf { it.startsWith("http") },
            videoId = videoId,
            audioFormat = audioFormat,
            bitrateKbps = bitrate,
            isFavorite = extras?.getBoolean(EXTRA_IS_FAVORITE, false) ?: false
        )
    }

    fun buildBrowsableFolder(
        mediaId: String,
        title: String,
        subtitle: String? = null,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        artworkUri: String? = null
    ): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .apply {
                artworkUri?.takeIf { it.isNotBlank() }?.let { art ->
                    runCatching { Uri.parse(art) }.getOrNull()?.let { setArtworkUri(it) }
                }
            }
            .build()

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(meta)
            .build()
    }
}

/**
 * Caché compartida en memoria entre [ZunePlaybackService], [ZunePlayerController] y `ZuneViewModel`
 * para mantener sincronizados los streams resueltos (con segmentos SponsorBlock) y el historial
 * "Escuchado recientemente" expuesto en Android Auto.
 */
@Singleton
class ZunePlaybackCache @Inject constructor() {
    private val resolvedStreams = ConcurrentHashMap<String, ResolvedAudioStream>()
    private val _recentTracks = MutableStateFlow<List<Track>>(emptyList())
    val recentTracks: StateFlow<List<Track>> = _recentTracks.asStateFlow()

    fun getValidStream(videoId: String): ResolvedAudioStream? {
        val stream = resolvedStreams[videoId] ?: return null
        return stream.takeUnless { it.isExpired() }
    }

    fun putStream(stream: ResolvedAudioStream) {
        resolvedStreams[stream.videoId] = stream
    }

    fun invalidateStream(videoId: String) {
        resolvedStreams.remove(videoId)
    }

    fun recordPlayedTrack(track: Track) {
        val updated = (listOf(track) + _recentTracks.value.filterNot { it.id == track.id }).take(25)
        _recentTracks.value = updated
    }

    fun seedRecentTracksIfEmpty(tracks: List<Track>) {
        if (_recentTracks.value.isEmpty() && tracks.isNotEmpty()) {
            _recentTracks.value = tracks.take(25)
        }
    }
}
