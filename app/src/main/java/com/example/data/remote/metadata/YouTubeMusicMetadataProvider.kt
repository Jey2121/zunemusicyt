package com.example.data.remote.metadata

import com.example.data.cache.BoundedLruCache
import com.example.data.remote.ytmusic.RemoteArtistAlbum
import com.example.data.remote.ytmusic.RemoteArtistDetail
import com.example.data.remote.ytmusic.RemoteMoodCategory
import com.example.data.remote.ytmusic.RemoteMoodCategoryDetail
import com.example.data.remote.ytmusic.RemotePlaylistDetail
import com.example.data.remote.ytmusic.RemoteSearchArtist
import com.example.data.remote.ytmusic.RemoteYouTubePlaylist
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementación principal de [MetadataProvider] basada en **YouTube Music**.
 *
 * - Fuente principal: YouTube Music (título, artista, álbum, duración, carátula HD,
 *   sugerencias, listas de éxitos, álbumes, artistas y playlists).
 * - Respaldo puntual: [ITunesFallbackMetadataClient], únicamente cuando a una sola pista
 *   le faltan datos o carátula (nunca en bucle sobre toda una playlist).
 */
@Singleton
class YouTubeMusicMetadataProvider @Inject constructor(
    private val youTubeMusicClient: YouTubeMusicClient,
    private val iTunesFallbackClient: ITunesFallbackMetadataClient
) : MetadataProvider {

    private data class CachedChart(
        val bundle: MetadataChartBundle,
        val expiresAtMs: Long
    )

    private val playlistDetailCache = BoundedLruCache<String, RemotePlaylistDetail>(MAX_DETAIL_CACHE_ENTRIES)
    @Volatile
    private var cachedChart: CachedChart? = null

    override suspend fun searchTracks(
        query: String,
        limit: Int,
        preserveOriginalOrderOnLyricsMatch: Boolean
    ): Result<List<Track>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())
        return youTubeMusicClient.searchTracks(
            query = cleanQuery,
            limit = limit,
            preserveOriginalOrderOnLyricsMatch = preserveOriginalOrderOnLyricsMatch
        )
    }

    override suspend fun searchAlbums(
        query: String,
        limit: Int
    ): Result<List<MoodPlaylistItem>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())
        return youTubeMusicClient.searchAlbums(query = cleanQuery, limit = limit).map { albums ->
            albums.map { it.toMoodPlaylistItem(sectionTitle = "Álbumes") }
                .distinctBy { it.browseId }
                .take(limit)
        }
    }

    override suspend fun searchArtists(
        query: String,
        limit: Int
    ): Result<List<RemoteSearchArtist>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())
        return youTubeMusicClient.searchOfficialArtists(query = cleanQuery, limit = limit)
    }

    override suspend fun searchPlaylists(
        query: String,
        limit: Int
    ): Result<List<MoodPlaylistItem>> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return Result.success(emptyList())
        return youTubeMusicClient.searchPlaylists(query = cleanQuery, limit = limit).map { list ->
            list.map { it.toMoodPlaylistItem(sectionTitle = "Playlists") }
                .distinctBy { it.browseId }
                .take(limit)
        }
    }

    override suspend fun fetchTrackSuggestions(
        seedTrack: Track,
        limit: Int
    ): Result<List<Track>> {
        val videoId = seedTrack.videoId?.takeIf { it.isNotBlank() }
            ?: seedTrack.id.removePrefix("ytm:").takeIf { it.length == 11 && !it.contains(':') }
            ?: ""
        if (videoId.isBlank()) {
            return youTubeMusicClient.searchTracks(
                query = "${seedTrack.title} ${seedTrack.artist}".trim(),
                limit = limit
            )
        }
        return youTubeMusicClient.fetchSongRadioTracks(
            videoId = videoId,
            limit = limit
        ).map { tracks ->
            tracks.filterNot { it.id == seedTrack.id }.take(limit)
        }
    }

    override suspend fun fetchChart(
        limit: Int,
        bypassCache: Boolean
    ): Result<MetadataChartBundle> = coroutineScope {
        val now = System.currentTimeMillis()
        if (!bypassCache) {
            cachedChart?.takeIf { it.expiresAtMs > now }?.let { cached ->
                return@coroutineScope Result.success(
                    cached.bundle.copy(
                        tracks = cached.bundle.tracks.take(limit),
                        albums = cached.bundle.albums.take(limit),
                        playlists = cached.bundle.playlists.take(limit)
                    )
                )
            }
        }

        val tracksDeferred = async { youTubeMusicClient.fetchRegionalTopTracks(limit = limit) }
        val shelvesDeferred = async { youTubeMusicClient.fetchChartPlaylistsAndAlbums(limit = limit) }

        val tracksResult = tracksDeferred.await()
        val shelvesResult = shelvesDeferred.await()

        val tracks = tracksResult.getOrDefault(emptyList())
        val (rawPlaylists, rawAlbums) = shelvesResult.getOrDefault(emptyList<RemoteYouTubePlaylist>() to emptyList())

        val playlists = rawPlaylists
            .map { it.toMoodPlaylistItem(sectionTitle = "Éxitos Globales") }
            .distinctBy { it.browseId }
            .take(limit)
        val albums = rawAlbums
            .map { it.toMoodPlaylistItem(sectionTitle = "Álbumes en tendencia") }
            .distinctBy { it.browseId }
            .take(limit)

        if (tracks.isEmpty() && playlists.isEmpty() && albums.isEmpty()) {
            val error = tracksResult.exceptionOrNull() ?: shelvesResult.exceptionOrNull()
            return@coroutineScope if (error != null) {
                Result.failure(error)
            } else {
                Result.success(MetadataChartBundle())
            }
        }

        val artists = tracks
            .map { it.artist.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(12)
            .map { artistName ->
                val sampleTrack = tracks.firstOrNull { it.artist.equals(artistName, ignoreCase = true) }
                RemoteSearchArtist(
                    browseId = artistName,
                    name = artistName,
                    subtitle = "Artista",
                    avatarUrl = sampleTrack?.artworkUri
                )
            }

        val bundle = MetadataChartBundle(
            tracks = tracks,
            albums = albums,
            artists = artists,
            playlists = playlists
        )
        cachedChart = CachedChart(bundle = bundle, expiresAtMs = now + CHART_CACHE_TTL_MS)
        Result.success(bundle)
    }

    override suspend fun fetchGlobalHitsTracks(
        limit: Int,
        bypassCache: Boolean
    ): Result<List<Track>> {
        val chartTracks = fetchChart(limit = limit, bypassCache = bypassCache)
            .map { it.tracks }
        if (chartTracks.getOrNull().orEmpty().isNotEmpty()) {
            return chartTracks
        }
        return youTubeMusicClient.fetchRegionalTopTracks(limit = limit)
    }

    override suspend fun fetchChartPlaylists(
        limit: Int,
        bypassCache: Boolean
    ): Result<List<MoodPlaylistItem>> {
        val bundleResult = fetchChart(limit = limit, bypassCache = bypassCache)
        val playlists = bundleResult.getOrNull()?.playlists.orEmpty()
        if (playlists.isNotEmpty()) {
            return Result.success(playlists.take(limit))
        }
        val searched = youTubeMusicClient.searchPlaylists(
            query = "Top Hits Global",
            limit = limit
        ).getOrDefault(emptyList())
            .map { it.toMoodPlaylistItem(sectionTitle = "Éxitos Globales") }
            .distinctBy { it.browseId }
            .take(limit)
        if (searched.isNotEmpty()) {
            return Result.success(searched)
        }
        return bundleResult.exceptionOrNull()?.let { Result.failure(it) }
            ?: Result.success(emptyList())
    }

    override suspend fun fetchChartAlbums(
        limit: Int,
        bypassCache: Boolean
    ): Result<List<MoodPlaylistItem>> {
        val bundleResult = fetchChart(limit = limit, bypassCache = bypassCache)
        val albums = bundleResult.getOrNull()?.albums.orEmpty()
        if (albums.isNotEmpty()) {
            return Result.success(albums.take(limit))
        }
        return searchAlbums(query = "Top Albums", limit = limit)
    }

    override suspend fun fetchEditorialReleases(
        limit: Int,
        bypassCache: Boolean
    ): Result<List<MoodPlaylistItem>> {
        val albums = fetchChartAlbums(limit = limit, bypassCache = bypassCache).getOrDefault(emptyList())
        if (albums.isNotEmpty()) {
            return Result.success(albums.take(limit))
        }
        return searchAlbums(query = "New Releases", limit = limit)
    }

    override suspend fun fetchMoodCategories(): Result<List<RemoteMoodCategory>> {
        return youTubeMusicClient.fetchMoodsAndGenresCategories()
    }

    override suspend fun fetchMoodCategoryPlaylists(
        browseId: String,
        params: String,
        fallbackTitle: String
    ): Result<RemoteMoodCategoryDetail> {
        return youTubeMusicClient.fetchMoodCategoryPlaylists(
            browseId = browseId,
            params = params,
            fallbackTitle = fallbackTitle
        )
    }

    override suspend fun fetchPlaylistDetail(
        browseId: String,
        fallbackTitle: String,
        fallbackSubtitle: String,
        fallbackArtworkUri: String?,
        maxTracks: Int
    ): Result<RemotePlaylistDetail> {
        val cleanBrowseId = browseId.trim()
        playlistDetailCache[cleanBrowseId]?.takeIf { it.tracks.isNotEmpty() }?.let { cached ->
            return Result.success(cached)
        }
        return youTubeMusicClient.fetchCuratedPlaylistDetail(
            browseId = cleanBrowseId,
            fallbackTitle = fallbackTitle,
            fallbackSubtitle = fallbackSubtitle,
            fallbackArtworkUri = fallbackArtworkUri,
            maxTracks = maxTracks
        ).onSuccess { detail ->
            if (detail.tracks.isNotEmpty()) {
                playlistDetailCache[cleanBrowseId] = detail
            }
        }
    }

    override suspend fun fetchAlbumDetail(
        browseId: String,
        fallbackTitle: String,
        fallbackSubtitle: String,
        fallbackArtworkUri: String?,
        maxTracks: Int
    ): Result<RemotePlaylistDetail> {
        return fetchPlaylistDetail(
            browseId = browseId,
            fallbackTitle = fallbackTitle,
            fallbackSubtitle = fallbackSubtitle,
            fallbackArtworkUri = fallbackArtworkUri,
            maxTracks = maxTracks
        )
    }

    override suspend fun fetchArtistDetail(
        browseId: String,
        fallbackName: String,
        fallbackSubtitle: String,
        fallbackAvatarUrl: String?,
        maxTracks: Int
    ): Result<RemoteArtistDetail> {
        return youTubeMusicClient.fetchArtistDetail(
            browseId = browseId,
            fallbackName = fallbackName,
            fallbackSubtitle = fallbackSubtitle,
            fallbackAvatarUrl = fallbackAvatarUrl,
            maxTracks = maxTracks
        )
    }

    override suspend fun enrichSingleTrackMetadata(
        track: Track,
        allowFallback: Boolean
    ): Track {
        if (!allowFallback) return track
        val missingArtwork = track.artworkUri.isNullOrBlank()
        val missingAlbum = com.example.domain.model.ArtistNameNormalizer
            .cleanAlbumForSearch(track.album) == null
        val missingDuration = track.durationMs <= 0L

        if (!missingArtwork && !missingAlbum && !missingDuration) {
            return track
        }

        val fallback = iTunesFallbackClient.lookupTrackMetadata(
            title = track.title,
            artist = track.artist,
            expectedDurationMs = track.durationMs
        ) ?: return track

        return track.copy(
            album = if (missingAlbum && !fallback.album.isNullOrBlank()) fallback.album else track.album,
            artworkUri = if (missingArtwork && !fallback.artworkUrl600.isNullOrBlank()) {
                fallback.artworkUrl600
            } else {
                track.artworkUri
            },
            durationMs = if (missingDuration && fallback.durationMs > 0L) fallback.durationMs else track.durationMs
        )
    }

    override fun trimMemory(aggressive: Boolean) {
        if (aggressive) {
            playlistDetailCache.clear()
            cachedChart = null
        } else {
            playlistDetailCache.trimToSize(MAX_DETAIL_CACHE_ENTRIES / 2)
        }
        iTunesFallbackClient.trimMemory(aggressive = aggressive)
    }

    private fun RemoteYouTubePlaylist.toMoodPlaylistItem(sectionTitle: String): MoodPlaylistItem {
        return MoodPlaylistItem(
            browseId = browseId,
            title = title,
            subtitle = subtitle,
            artworkUri = artworkUri,
            sectionTitle = sectionTitle
        )
    }

    private fun RemoteArtistAlbum.toMoodPlaylistItem(sectionTitle: String): MoodPlaylistItem {
        val resolvedSubtitle = listOf(subtitle, year)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        return MoodPlaylistItem(
            browseId = browseId,
            title = title,
            subtitle = resolvedSubtitle.ifBlank { "Álbum" },
            artworkUri = artworkUri,
            sectionTitle = sectionTitle
        )
    }

    companion object {
        private const val CHART_CACHE_TTL_MS = 15 * 60_000L
        private const val MAX_DETAIL_CACHE_ENTRIES = 24
    }
}
