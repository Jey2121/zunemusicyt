package com.example.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * Programa de podcast obtenido desde YouTube Music.
 */
@Immutable
@Serializable
data class PodcastShow(
    val browseId: String,
    val title: String,
    val author: String = "",
    val description: String = "",
    val artworkUrl: String? = null,
    val episodeCountText: String = "",
    val isFollowed: Boolean = false
)

/**
 * Episodio individual de un podcast reproducible en el mismo motor Media3 de la app.
 */
@Immutable
@Serializable
data class PodcastEpisode(
    val videoId: String,
    val title: String,
    val showTitle: String = "",
    val showBrowseId: String = "",
    val description: String = "",
    val artworkUrl: String? = null,
    val durationMs: Long = 0L,
    val publishedText: String = ""
) {
    val trackId: String get() = Track.youtubeId(videoId)

    fun toTrack(): Track {
        return Track(
            id = trackId,
            title = title.ifBlank { "Episodio sin título" },
            artist = showTitle.ifBlank { "Podcast" },
            album = showTitle.ifBlank { "Podcast" },
            durationMs = durationMs.coerceAtLeast(0L),
            source = TrackSource.YOUTUBE_MUSIC,
            mediaUri = "",
            artworkUri = artworkUrl,
            videoId = videoId,
            isPodcastEpisode = true,
            podcastShowId = showBrowseId.takeIf { it.isNotBlank() },
            podcastShowTitle = showTitle.takeIf { it.isNotBlank() }
        )
    }
}

/**
 * Progreso persistido de reproducción de un episodio para "Continuar escuchando".
 */
@Immutable
@Serializable
data class PodcastEpisodeProgress(
    val episodeId: String,
    val showBrowseId: String = "",
    val showTitle: String = "",
    val title: String,
    val artworkUrl: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    val isCompleted: Boolean = false
) {
    val remainingMs: Long
        get() = if (durationMs > 0L) (durationMs - positionMs).coerceAtLeast(0L) else 0L

    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun toEpisode(): PodcastEpisode {
        return PodcastEpisode(
            videoId = episodeId,
            title = title,
            showTitle = showTitle,
            showBrowseId = showBrowseId,
            artworkUrl = artworkUrl,
            durationMs = durationMs
        )
    }

    fun toTrack(): Track = toEpisode().toTrack()
}

/**
 * Sección real de sugerencias de podcasts devuelta por YouTube Music (`FEmusic_podcasts`).
 */
@Immutable
@Serializable
data class PodcastHomeSection(
    val title: String,
    val shows: List<PodcastShow> = emptyList(),
    val episodes: List<PodcastEpisode> = emptyList()
)

/**
 * Detalle completo de un programa de podcast junto con sus episodios.
 */
@Immutable
data class PodcastShowDetail(
    val show: PodcastShow,
    val episodes: List<PodcastEpisode> = emptyList(),
    val isFollowed: Boolean = false
)
