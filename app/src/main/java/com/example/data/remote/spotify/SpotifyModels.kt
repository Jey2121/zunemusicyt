package com.example.data.remote.spotify

import com.example.domain.model.Track

/**
 * Identificadores prefijados (`sp_`) para evitar colisiones con pistas o playlists de Deezer (`dz:`).
 */
object SpotifyCatalogIds {
    const val TRACK_PREFIX = "sp_"
    const val PLAYLIST_BROWSE_PREFIX = "sp_playlist:"

    fun trackId(rawTrackId: String): String {
        val clean = rawTrackId.trim()
        return if (clean.startsWith(TRACK_PREFIX)) clean else "$TRACK_PREFIX$clean"
    }

    fun playlistBrowseId(rawPlaylistId: String): String {
        val clean = rawPlaylistId.trim()
        return if (clean.startsWith(PLAYLIST_BROWSE_PREFIX)) clean else "$PLAYLIST_BROWSE_PREFIX$clean"
    }
}

/**
 * Detalle público extraído desde `oEmbed` + `embed` HTML de Spotify (sin login ni API keys).
 */
data class SpotifyPublicPlaylistDetail(
    val playlistId: String,
    val title: String,
    val description: String,
    val artworkUri: String?,
    val tracks: List<Track>
)

data class SpotifyImportedPlaylistRef(
    val savedPlaylistId: Long,
    val sourceBrowseId: String,
    val title: String,
    val trackCount: Int
)

data class SpotifyPublicImportSummary(
    val playlist: SpotifyImportedPlaylistRef
)
