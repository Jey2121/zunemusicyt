package com.example.data.remote.metadata

import com.example.data.remote.ytmusic.RemoteArtistDetail
import com.example.data.remote.ytmusic.RemoteMoodCategory
import com.example.data.remote.ytmusic.RemoteMoodCategoryDetail
import com.example.data.remote.ytmusic.RemotePlaylistDetail
import com.example.data.remote.ytmusic.RemoteSearchArtist
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.Track

/**
 * Paquete de listas de éxitos y tendencias independiente del proveedor de metadatos.
 */
data class MetadataChartBundle(
    val tracks: List<Track> = emptyList(),
    val albums: List<MoodPlaylistItem> = emptyList(),
    val artists: List<RemoteSearchArtist> = emptyList(),
    val playlists: List<MoodPlaylistItem> = emptyList()
)

/**
 * Abstracción desacoplada para proveedores de metadatos musicales (búsqueda de canciones,
 * álbumes, artistas, playlists, sugerencias, listas de éxitos y enriquecimiento puntual).
 *
 * Permite intercambiar la fuente principal sin acoplar repositorios, servicios ni vistas.
 */
interface MetadataProvider {

    suspend fun searchTracks(
        query: String,
        limit: Int = 20,
        preserveOriginalOrderOnLyricsMatch: Boolean = false
    ): Result<List<Track>>

    suspend fun searchAlbums(
        query: String,
        limit: Int = 15
    ): Result<List<MoodPlaylistItem>>

    suspend fun searchArtists(
        query: String,
        limit: Int = 18
    ): Result<List<RemoteSearchArtist>>

    suspend fun searchPlaylists(
        query: String,
        limit: Int = 18
    ): Result<List<MoodPlaylistItem>>

    suspend fun fetchTrackSuggestions(
        seedTrack: Track,
        limit: Int = 20
    ): Result<List<Track>>

    suspend fun fetchChart(
        limit: Int = 24,
        bypassCache: Boolean = false
    ): Result<MetadataChartBundle>

    suspend fun fetchGlobalHitsTracks(
        limit: Int = 25,
        bypassCache: Boolean = false
    ): Result<List<Track>>

    suspend fun fetchChartPlaylists(
        limit: Int = 24,
        bypassCache: Boolean = false
    ): Result<List<MoodPlaylistItem>>

    suspend fun fetchChartAlbums(
        limit: Int = 15,
        bypassCache: Boolean = false
    ): Result<List<MoodPlaylistItem>>

    suspend fun fetchEditorialReleases(
        limit: Int = 15,
        bypassCache: Boolean = false
    ): Result<List<MoodPlaylistItem>>

    suspend fun fetchMoodCategories(): Result<List<RemoteMoodCategory>>

    suspend fun fetchMoodCategoryPlaylists(
        browseId: String,
        params: String,
        fallbackTitle: String
    ): Result<RemoteMoodCategoryDetail>

    suspend fun fetchPlaylistDetail(
        browseId: String,
        fallbackTitle: String = "",
        fallbackSubtitle: String = "",
        fallbackArtworkUri: String? = null,
        maxTracks: Int = 60
    ): Result<RemotePlaylistDetail>

    suspend fun fetchAlbumDetail(
        browseId: String,
        fallbackTitle: String = "",
        fallbackSubtitle: String = "",
        fallbackArtworkUri: String? = null,
        maxTracks: Int = 60
    ): Result<RemotePlaylistDetail>

    suspend fun fetchArtistDetail(
        browseId: String,
        fallbackName: String = "",
        fallbackSubtitle: String = "",
        fallbackAvatarUrl: String? = null,
        maxTracks: Int = 25
    ): Result<RemoteArtistDetail>

    /**
     * Enriquecimiento puntual de una sola pista cuando faltan metadatos o carátula.
     * Nunca debe llamarse en bucle sobre toda una playlist.
     */
    suspend fun enrichSingleTrackMetadata(
        track: Track,
        allowFallback: Boolean = true
    ): Track

    fun trimMemory(aggressive: Boolean = false)
}
