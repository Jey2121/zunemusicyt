package com.example.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import com.example.data.cache.BoundedLruCache
import com.example.domain.model.ArtistNameNormalizer
import com.example.domain.model.AudioFormat
import com.example.domain.model.ResolvedAudioStream
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Utilidad de conversión bidireccional entre el modelo de dominio [Track] y [MediaItem] de Media3,
 * preservando metadatos técnicos (origen, videoId, formato, duración, bitrate) para reproducción
 * en segundo plano, notificaciones y Android Auto.
 */
object TrackMediaMapper {
    const val EXTRA_SOURCE = "zune_source"
    const val EXTRA_TRACK_ID = "zune_track_id"
    const val EXTRA_VIDEO_ID = "zune_video_id"
    const val EXTRA_MEDIA_URI = "zune_media_uri"
    const val EXTRA_ARTWORK_URI = "zune_artwork_uri"
    const val EXTRA_DURATION_MS = "zune_duration_ms"
    const val EXTRA_AUDIO_FORMAT = "zune_audio_format"
    const val EXTRA_BITRATE_KBPS = "zune_bitrate_kbps"
    const val EXTRA_IS_FAVORITE = "zune_is_favorite"
    const val EXTRA_CONTEXT_TYPE = "zune_context_type"
    const val EXTRA_CONTEXT_ID = "zune_context_id"
    const val EXTRA_CONTEXT_TITLE = "zune_context_title"
    const val EXTRA_DIRECT_SINGLE_START = "zune_direct_single_start"
    const val EXTRA_SKIP_NETWORK_RESOLUTION = "zune_skip_network_resolution"
    const val EXTRA_QUEUE_LOAD_TOKEN = "zune_queue_load_token"
    const val EXTRA_IS_PODCAST_EPISODE = "zune_is_podcast_episode"
    const val EXTRA_PODCAST_SHOW_ID = "zune_podcast_show_id"
    const val EXTRA_PODCAST_SHOW_TITLE = "zune_podcast_show_title"

    @OptIn(UnstableApi::class)
    fun Track.toMediaItem(
        resolvedUri: String? = null,
        resolvedMimeType: String? = null,
        forCastRemote: Boolean = false,
        groupTitle: String? = null,
        contentStyleHint: Int? = null,
        subtitleOverride: String? = null,
        qualityBadge: String? = null,
        mediaIdOverride: String? = null,
        artworkUriOverride: String? = null,
        playbackContextType: String? = null,
        playbackContextId: String? = null,
        playbackContextTitle: String? = null
    ): MediaItem {
        val effectiveArtworkUri = artworkUriOverride ?: artworkUri
        val extras = Bundle().apply {
            putString(EXTRA_SOURCE, source.name)
            putString(EXTRA_TRACK_ID, id)
            putString(EXTRA_VIDEO_ID, videoId)
            putString(EXTRA_MEDIA_URI, mediaUri)
            putString(EXTRA_ARTWORK_URI, effectiveArtworkUri)
            putLong(EXTRA_DURATION_MS, durationMs)
            putString(EXTRA_AUDIO_FORMAT, audioFormat.name)
            putInt(EXTRA_BITRATE_KBPS, bitrateKbps ?: -1)
            putBoolean(EXTRA_IS_FAVORITE, isFavorite)
            putBoolean(EXTRA_IS_PODCAST_EPISODE, isPodcastEpisode)
            podcastShowId?.takeIf { it.isNotBlank() }?.let {
                putString(EXTRA_PODCAST_SHOW_ID, it)
            }
            podcastShowTitle?.takeIf { it.isNotBlank() }?.let {
                putString(EXTRA_PODCAST_SHOW_TITLE, it)
            }
            playbackContextType?.takeIf { it.isNotBlank() }?.let {
                putString(EXTRA_CONTEXT_TYPE, it)
            }
            playbackContextId?.takeIf { it.isNotBlank() }?.let {
                putString(EXTRA_CONTEXT_ID, it)
            }
            playbackContextTitle?.takeIf { it.isNotBlank() }?.let {
                putString(EXTRA_CONTEXT_TITLE, it)
            }
            groupTitle?.takeIf { it.isNotBlank() }?.let {
                putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it)
            }
            contentStyleHint?.let {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, it)
            }
        }

        val effectiveSubtitle = subtitleOverride?.takeIf { it.isNotBlank() }
            ?: if (!qualityBadge.isNullOrBlank()) "$artist · $qualityBadge" else artist

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setDisplayTitle(title)
            .setSubtitle(effectiveSubtitle)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(
                if (isPodcastEpisode) MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
                else MediaMetadata.MEDIA_TYPE_MUSIC
            )
            .setExtras(extras)

        effectiveArtworkUri?.takeIf { it.isNotBlank() }?.let { art ->
            runCatching { Uri.parse(art) }.getOrNull()?.let { metadataBuilder.setArtworkUri(it) }
        }

        val safeResolvedUri = resolvedUri?.takeUnless { isBlockedPreviewAudioUrl(it) }
        val safeStreamUrl = streamUrl?.takeUnless { isBlockedPreviewAudioUrl(it) }
        val isResolvedLocalFile = safeResolvedUri != null &&
            (safeResolvedUri.startsWith("file://") || safeResolvedUri.startsWith("content://"))
        val effectiveUri = when {
            forCastRemote -> safeResolvedUri?.takeIf { it.startsWith("http") }
                ?: safeStreamUrl?.takeIf { it.startsWith("http") }
                ?: ""
            isResolvedLocalFile -> safeResolvedUri
            isLocal -> safeResolvedUri?.takeIf { it.isNotBlank() } ?: mediaUri
            !videoId.isNullOrBlank() -> ZuneStreamUri.buildVirtualUri(videoId)
            isLegacyCatalog -> ZuneStreamUri.buildCatalogVirtualUri(
                trackId = id,
                title = title,
                artist = artist,
                durationMs = durationMs,
                album = album
            )
            isSpotifyCatalog -> ZuneStreamUri.buildSpotifyVirtualUri(
                trackId = id,
                title = title,
                artist = artist,
                durationMs = durationMs,
                album = album
            )
            else -> safeResolvedUri
                ?: safeStreamUrl?.takeIf { it.isNotBlank() }
                ?: ""
        }

        val effectiveMediaId = mediaIdOverride?.takeIf { it.isNotBlank() } ?: id
        val itemBuilder = MediaItem.Builder()
            .setMediaId(effectiveMediaId)
            .setMediaMetadata(metadataBuilder.build())

        if (effectiveUri.isNotBlank()) {
            itemBuilder.setUri(effectiveUri)
            if (!forCastRemote && !videoId.isNullOrBlank() && effectiveUri.startsWith(ZuneStreamUri.SCHEME)) {
                itemBuilder.setCustomCacheKey(videoId)
            } else if (
                !forCastRemote &&
                (effectiveUri.startsWith(ZuneStreamUri.SCHEME_LEGACY_CATALOG) || effectiveUri.startsWith(ZuneStreamUri.SCHEME_SPOTIFY))
            ) {
                itemBuilder.setCustomCacheKey(id)
            }
            val rawMime = (resolvedMimeType ?: mimeType)
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotBlank() }

            if (forCastRemote) {
                // Media3 DefaultMediaItemConverter exige un mimeType explícito para crear MediaQueueItem en CastPlayer
                val castMime = when {
                    rawMime != null -> rawMime
                    effectiveUri.contains(".m3u8", ignoreCase = true) -> "application/x-mpegURL"
                    effectiveUri.contains("mime=audio%2Fwebm", ignoreCase = true) -> "audio/webm"
                    else -> "audio/mp4"
                }
                itemBuilder.setMimeType(castMime)
            } else {
                val hlsMime = rawMime?.takeIf { it.equals("application/x-mpegURL", ignoreCase = true) }
                // Solo fijamos MIME explícito para manifiestos HLS localmente; para audio progresivo/adaptativo
                // dejamos que DefaultExtractorsFactory detecte el contenedor dinámicamente.
                if (hlsMime != null && !isLocal && !isResolvedLocalFile) {
                    itemBuilder.setMimeType(hlsMime)
                }
            }
        }

        return itemBuilder.build()
    }

    fun MediaItem.toTrack(): Track {
        val meta = mediaMetadata
        val extras = meta.extras
        val resolvedTrackId = extras?.getString(EXTRA_TRACK_ID)?.takeIf { it.isNotBlank() }
            ?: mediaId.ifBlank { "zune:${System.identityHashCode(this)}" }
        val sourceName = extras?.getString(EXTRA_SOURCE)
        val source = when {
            !sourceName.isNullOrBlank() -> runCatching { TrackSource.valueOf(sourceName) }
                .getOrDefault(if (resolvedTrackId.startsWith("local:")) TrackSource.LOCAL else TrackSource.YOUTUBE_MUSIC)
            resolvedTrackId.startsWith("local:") -> TrackSource.LOCAL
            else -> TrackSource.YOUTUBE_MUSIC
        }

        val videoId = extras?.getString(EXTRA_VIDEO_ID)?.takeIf { it.isNotBlank() }
            ?: resolvedTrackId.removePrefix("ytm:").takeIf { resolvedTrackId.startsWith("ytm:") }
        val localUri = localConfiguration?.uri?.toString().orEmpty()
        val storedMediaUri = extras?.getString(EXTRA_MEDIA_URI).orEmpty()
        val formatName = extras?.getString(EXTRA_AUDIO_FORMAT)
        val audioFormat = formatName?.let {
            runCatching { AudioFormat.valueOf(it) }.getOrDefault(AudioFormat.UNKNOWN)
        } ?: AudioFormat.UNKNOWN
        val bitrate = extras?.getInt(EXTRA_BITRATE_KBPS, -1)?.takeIf { it > 0 }

        return Track(
            id = resolvedTrackId,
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
            isFavorite = extras?.getBoolean(EXTRA_IS_FAVORITE, false) ?: false,
            isPodcastEpisode = extras?.getBoolean(EXTRA_IS_PODCAST_EPISODE, false)
                ?: (meta.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE),
            podcastShowId = extras?.getString(EXTRA_PODCAST_SHOW_ID)?.takeIf { it.isNotBlank() },
            podcastShowTitle = extras?.getString(EXTRA_PODCAST_SHOW_TITLE)?.takeIf { it.isNotBlank() }
        )
    }

    @OptIn(UnstableApi::class)
    fun buildBrowsableFolder(
        mediaId: String,
        title: String,
        subtitle: String? = null,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        artworkUri: String? = null,
        groupTitle: String? = null,
        browsableContentStyle: Int? = null,
        playableContentStyle: Int? = null,
        singleItemContentStyle: Int? = null
    ): MediaItem {
        val extras = Bundle().apply {
            groupTitle?.takeIf { it.isNotBlank() }?.let {
                putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it)
            }
            browsableContentStyle?.let {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, it)
            }
            playableContentStyle?.let {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, it)
            }
            singleItemContentStyle?.let {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, it)
            }
        }
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .apply {
                if (!extras.isEmpty) setExtras(extras)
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

    /**
     * Detecta URLs de vista previa de 30s que nunca deben pasarse a ExoPlayer en lugar
     * del stream completo resuelto.
     */
    fun isBlockedPreviewAudioUrl(url: String?): Boolean {
        val clean = url?.trim()?.lowercase() ?: return false
        if (clean.isEmpty()) return false
        return clean.contains("cdns-preview") ||
            clean.contains("dzcdn.net/audio") ||
            clean.contains("dzcdn.net/stream")
    }
}

/**
 * Caché compartida en memoria entre [ZunePlaybackService], [ZunePlayerController] y `ZuneViewModel`
 * para mantener sincronizados los streams resueltos (con segmentos SponsorBlock) y el historial
 * "Escuchado recientemente" expuesto en Android Auto.
 */
@Singleton
class ZunePlaybackCache @Inject constructor() {
    private val resolvedStreams = BoundedLruCache<String, ResolvedAudioStream>(MAX_RESOLVED_STREAMS)
    private val catalogToYouTubeVideoIds = BoundedLruCache<String, String>(MAX_MAPPED_VIDEO_IDS)
    private val signatureToYouTubeVideoIds = BoundedLruCache<String, String>(MAX_MAPPED_VIDEO_IDS)
    private val streamDiagnostics = BoundedLruCache<String, String>(MAX_RESOLVED_STREAMS)
    private val playAttemptStartNs = AtomicLong(0L)
    private val playAttemptTrackId = AtomicReference<String?>(null)
    private val autoSkipLock = Any()
    private var consecutiveAutoSkipCount = 0
    private var lastAutoSkippedKey: String? = null
    private val _recentTracks = MutableStateFlow<List<Track>>(emptyList())
    val recentTracks: StateFlow<List<Track>> = _recentTracks.asStateFlow()
    private val _playbackNotice = MutableSharedFlow<String>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val playbackNotice: SharedFlow<String> = _playbackNotice.asSharedFlow()

    sealed interface AutoSkipDecision {
        data class Skip(val skipNumber: Int, val maxSkips: Int) : AutoSkipDecision
        data object AlreadyHandled : AutoSkipDecision
        data object LimitReached : AutoSkipDecision
    }

    fun claimAutoSkip(trackId: String, mediaItemIndex: Int): AutoSkipDecision {
        val key = "$mediaItemIndex:${trackId.trim()}"
        synchronized(autoSkipLock) {
            if (lastAutoSkippedKey == key) {
                return AutoSkipDecision.AlreadyHandled
            }
            if (consecutiveAutoSkipCount >= MAX_CONSECUTIVE_AUTO_SKIPS) {
                return AutoSkipDecision.LimitReached
            }
            consecutiveAutoSkipCount += 1
            lastAutoSkippedKey = key
            return AutoSkipDecision.Skip(
                skipNumber = consecutiveAutoSkipCount,
                maxSkips = MAX_CONSECUTIVE_AUTO_SKIPS
            )
        }
    }

    fun resetAutoSkipCounter() {
        synchronized(autoSkipLock) {
            consecutiveAutoSkipCount = 0
            lastAutoSkippedKey = null
        }
    }

    fun markPlayAttemptStart(trackId: String) {
        val clean = trackId.trim()
        if (clean.isEmpty()) return
        playAttemptTrackId.set(clean)
        playAttemptStartNs.set(System.nanoTime())
    }

    fun consumePlayAttemptElapsedMs(trackId: String?): Long? {
        val clean = trackId?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val tracked = playAttemptTrackId.get() ?: return null
        if (tracked != clean) return null
        if (!playAttemptTrackId.compareAndSet(tracked, null)) return null
        val startNs = playAttemptStartNs.getAndSet(0L)
        if (startNs <= 0L) return null
        return ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
    }

    fun emitPlaybackNotice(message: String) {
        if (message.isNotBlank()) {
            _playbackNotice.tryEmit(message)
        }
    }

    fun recordStreamDiagnostic(key: String, diagnostic: String) {
        val cleanKey = key.trim()
        val cleanDiag = diagnostic.trim()
        if (cleanKey.isNotEmpty() && cleanDiag.isNotEmpty()) {
            streamDiagnostics[cleanKey] = cleanDiag
        }
    }

    fun getStreamDiagnostic(vararg keys: String?): String? {
        for (key in keys) {
            val clean = key?.trim().orEmpty()
            if (clean.isNotEmpty()) {
                streamDiagnostics[clean]?.let { return it }
            }
        }
        return null
    }

    fun clearStreamDiagnostic(vararg keys: String?) {
        for (key in keys) {
            val clean = key?.trim().orEmpty()
            if (clean.isNotEmpty()) {
                streamDiagnostics.remove(clean)
            }
        }
    }

    fun getValidStream(videoId: String): ResolvedAudioStream? {
        val stream = resolvedStreams[videoId] ?: return null
        if (stream.isExpired()) {
            resolvedStreams.remove(videoId)
            return null
        }
        return stream
    }

    fun getValidStreamByTrack(trackId: String, title: String, artist: String): ResolvedAudioStream? {
        val mappedVideoId = getMappedYouTubeVideoId(trackId)
            ?: getMappedYouTubeVideoIdBySignature(title, artist)
            ?: return null
        return getValidStream(mappedVideoId)
    }

    fun putStream(stream: ResolvedAudioStream) {
        resolvedStreams.removeIf { _, existing -> existing.isExpired() }
        resolvedStreams[stream.videoId] = stream
    }

    fun invalidateStream(videoId: String) {
        resolvedStreams.remove(videoId)
    }

    fun clearAllStreams() {
        resolvedStreams.clear()
    }

    fun trimMemory(aggressive: Boolean = false) {
        resolvedStreams.removeIf { _, existing -> existing.isExpired() }
        if (aggressive) {
            resolvedStreams.trimToSize(4)
            catalogToYouTubeVideoIds.trimToSize(64)
            signatureToYouTubeVideoIds.trimToSize(64)
        } else {
            resolvedStreams.trimToSize(MAX_RESOLVED_STREAMS / 2)
            catalogToYouTubeVideoIds.trimToSize(MAX_MAPPED_VIDEO_IDS / 2)
            signatureToYouTubeVideoIds.trimToSize(MAX_MAPPED_VIDEO_IDS / 2)
        }
    }

    fun getMappedYouTubeVideoId(catalogTrackId: String): String? =
        catalogToYouTubeVideoIds[catalogTrackId]

    fun getMappedYouTubeVideoIdBySignature(title: String, artist: String): String? {
        val signature = ArtistNameNormalizer.buildStreamMatchSignature(artist = artist, title = title)
        if (signature.isEmpty()) return null
        return signatureToYouTubeVideoIds[signature]
    }

    fun putMappedYouTubeVideoId(
        catalogTrackId: String,
        videoId: String,
        title: String = "",
        artist: String = ""
    ) {
        if (videoId.isBlank()) return
        if (catalogTrackId.isNotBlank()) {
            catalogToYouTubeVideoIds[catalogTrackId] = videoId
        }
        val signature = ArtistNameNormalizer.buildStreamMatchSignature(artist = artist, title = title)
        if (signature.isNotEmpty()) {
            signatureToYouTubeVideoIds[signature] = videoId
        }
    }

    fun invalidateMappedYouTubeVideoId(
        catalogTrackId: String,
        title: String = "",
        artist: String = ""
    ) {
        if (catalogTrackId.isNotBlank()) {
            catalogToYouTubeVideoIds.remove(catalogTrackId)
        }
        val signature = ArtistNameNormalizer.buildStreamMatchSignature(artist = artist, title = title)
        if (signature.isNotEmpty()) {
            signatureToYouTubeVideoIds.remove(signature)
        }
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

    companion object {
        private const val MAX_RESOLVED_STREAMS = 64
        private const val MAX_MAPPED_VIDEO_IDS = 512
        const val MAX_CONSECUTIVE_AUTO_SKIPS = 3
    }
}
