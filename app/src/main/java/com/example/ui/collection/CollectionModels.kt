package com.example.ui.collection

import androidx.compose.runtime.Immutable
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodMoment
import com.example.domain.model.Track
import com.example.ui.home.HomeArtistItem
import com.example.ui.home.HomeUiState
import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * Categorías funcionales de la pestaña "Colección" y su pantalla de detalle unificada.
 */
@Serializable
enum class CollectionCategory {
    SONGS,
    PLAYLISTS,
    ALBUMS,
    ARTISTS,
    FOLLOWED_ARTISTS,
    RECENTLY_ADDED,
    LIKED_SONGS,
    HISTORY,
    GENRES
}

/**
 * Opciones del selector de ordenamiento compacto en la vista de detalle de Colección.
 */
enum class CollectionSortOption {
    DATE_ADDED,
    TITLE,
    ARTIST,
    DURATION
}

/**
 * Álbum guardado online (YouTube Music) o agrupado a partir de pistas locales/descargadas.
 */
@Immutable
data class CollectionAlbumItem(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUri: String?,
    val tracks: List<Track>,
    val browseId: String? = null,
    val subtitle: String = ""
) {
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
}

/**
 * Artista unificado en Colección:
 * - En modo Online: artistas seguidos/suscritos en la cuenta de YouTube Music.
 * - En modo Offline: artistas extraídos de metadatos de canciones locales/descargadas.
 */
@Immutable
data class CollectionArtistSummary(
    val id: String,
    val name: String,
    val genre: String,
    val avatarUrl: String?,
    val accentHex: Long,
    val tracks: List<Track>,
    val homeArtist: HomeArtistItem? = null
) {
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
}

/**
 * Género funcional:
 * - En modo Online: categorías oficiales de YouTube Music (`moodMoments`).
 * - En modo Offline: géneros derivados estrictamente de metadatos locales/descargados.
 */
@Immutable
data class CollectionGenreSummary(
    val id: String,
    val title: String,
    val tracks: List<Track>,
    val moodMoment: MoodMoment? = null,
    val accentHex: Long = 0xFFEC008C,
    val artworkUri: String? = null
) {
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
}

/**
 * Instantánea consolidada y reactiva de todos los apartados y contadores reales de "Colección",
 * con separación estricta entre modo Online (YouTube Music) y modo Offline (local/descargado).
 */
@Immutable
data class CollectionOverviewData(
    val isOnline: Boolean = true,
    val hasYouTubeSession: Boolean = false,
    val isLoadingOnline: Boolean = false,
    val allSongs: List<Track>,
    val playlists: List<HybridPlaylist>,
    val albums: List<CollectionAlbumItem>,
    val artists: List<CollectionArtistSummary>,
    val recentlyAdded: List<Track>,
    val likedSongs: List<Track>,
    val historyTracks: List<Track>,
    val genres: List<CollectionGenreSummary>
)

private val COLLECTION_ACCENT_HEXES = longArrayOf(
    0xFFEC008C,
    0xFFF7941D,
    0xFFF15A59,
    0xFFD81B60,
    0xFFE65100,
    0xFFAD1457
)

/**
 * Construye los datos y contadores reales de la pestaña "Colección" respetando la separación estricta:
 * - Modo Online (`uiState.isOnline == true`): exclusivamente datos online de la cuenta de YouTube Music
 *   (cero canciones, álbumes, artistas ni playlists locales mezclados).
 * - Modo Offline (`uiState.isOnline == false`): exclusivamente canciones/metadatos locales y descargados
 *   junto con las playlists locales de Room (`accountKey = "shared"`).
 */
fun buildCollectionOverviewData(
    uiState: HomeUiState
): CollectionOverviewData {
    return if (uiState.isOnline) {
        buildOnlineCollectionOverview(uiState)
    } else {
        buildOfflineCollectionOverview(uiState)
    }
}

private fun buildOnlineCollectionOverview(uiState: HomeUiState): CollectionOverviewData {
    val hasSession = uiState.hasYouTubeSession

    // Géneros/momentos oficiales de YouTube Music disponibles siempre en modo Online
    val onlineMoodGenres = uiState.moodMoments.mapIndexed { idx, mood ->
        CollectionGenreSummary(
            id = "genre_mood_${mood.id}",
            title = mood.title,
            tracks = emptyList(),
            moodMoment = mood,
            accentHex = mood.stripeColorArgb ?: COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size],
            artworkUri = mood.primaryArtworkUri
        )
    }

    if (!hasSession) {
        return CollectionOverviewData(
            isOnline = true,
            hasYouTubeSession = false,
            isLoadingOnline = false,
            allSongs = emptyList(),
            playlists = emptyList(),
            albums = emptyList(),
            artists = emptyList(),
            recentlyAdded = emptyList(),
            likedSongs = emptyList(),
            historyTracks = emptyList(),
            genres = onlineMoodGenres
        )
    }

    val remoteFavIds = buildSet {
        uiState.onlineLikedSongs.filter { it.isRemote }.forEach { add(it.id) }
        uiState.favoriteTracks.filter { it.isRemote }.forEach { add(it.id) }
        uiState.playback.currentTrack?.takeIf { it.isRemote && it.isFavorite }?.let { add(it.id) }
    }

    val onlineSongs = uiState.onlineLibrarySongs
        .filter { it.isRemote && it.title.isNotBlank() }
        .distinctBy { it.id }
        .map { track ->
            if (track.id in remoteFavIds && !track.isFavorite) track.copy(isFavorite = true) else track
        }

    val onlinePlaylists = uiState.onlinePlaylists

    // Álbumes guardados online en YouTube Music (MPREb...) o, si el endpoint no devolvió ninguno,
    // agrupados estrictamente desde pistas remotas de la cuenta.
    val remoteTracksByAlbumKey = onlineSongs.groupBy {
        it.album.trim().lowercase(Locale.ROOT)
    }
    val onlineAlbums = if (uiState.onlineSavedAlbums.isNotEmpty()) {
        uiState.onlineSavedAlbums.mapIndexed { idx, remoteAlbum ->
            val albumKey = remoteAlbum.title.trim().lowercase(Locale.ROOT)
            val matchedTracks = remoteTracksByAlbumKey[albumKey].orEmpty()
            val subtitleMeta = listOf(remoteAlbum.subtitle, remoteAlbum.year)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "Álbum · YouTube Music" }
            CollectionAlbumItem(
                id = "yt_album_${remoteAlbum.browseId.ifBlank { "${albumKey}_$idx" }}",
                title = remoteAlbum.title,
                artist = remoteAlbum.subtitle.ifBlank { "YouTube Music" },
                artworkUri = remoteAlbum.artworkUri ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                tracks = matchedTracks,
                browseId = remoteAlbum.browseId.takeIf { it.isNotBlank() },
                subtitle = subtitleMeta
            )
        }
    } else {
        onlineSongs
            .filter { it.album.isNotBlank() && !it.album.equals("YouTube Music", ignoreCase = true) }
            .groupBy { it.album.trim().lowercase(Locale.ROOT) }
            .entries
            .map { (key, tracks) ->
                CollectionAlbumItem(
                    id = "yt_album_grouped_$key",
                    title = tracks.first().album.trim(),
                    artist = tracks.first().artist.trim().ifBlank { "Artista" },
                    artworkUri = tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                    tracks = tracks
                )
            }
            .sortedByDescending { it.tracks.size }
    }

    // Artistas unificados: exclusivamente artistas seguidos/suscritos online de YouTube Music
    val remoteTracksByArtistKey = onlineSongs.groupBy { normalizeArtistKey(it.artist) }
    val onlineArtists = uiState.onlineSubscribedArtists.map { homeArtist ->
        val matchedTracks = remoteTracksByArtistKey[normalizeArtistKey(homeArtist.name)].orEmpty()
        CollectionArtistSummary(
            id = homeArtist.id,
            name = homeArtist.name,
            genre = homeArtist.genre.ifBlank { "YouTube Music" },
            avatarUrl = homeArtist.avatarUrl
                ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
            accentHex = homeArtist.accentHex,
            tracks = matchedTracks,
            homeArtist = homeArtist
        )
    }

    val onlineLikedSongs = (
        uiState.onlineLikedSongs.filter { it.isRemote } +
            uiState.favoriteTracks.filter { it.isRemote }
        )
        .filter { it.title.isNotBlank() }
        .distinctBy { it.id }
        .map { it.copy(isFavorite = true) }

    val onlineHistoryTracks = (
        uiState.onlineHistoryTracks.filter { it.isRemote } +
            uiState.listeningHistory.filter { it.isRemote }
        )
        .filter { it.title.isNotBlank() }
        .distinctBy { it.id }
        .map { track ->
            if (track.id in remoteFavIds && !track.isFavorite) track.copy(isFavorite = true) else track
        }

    val enrichedGenres = uiState.moodMoments.mapIndexed { idx, mood ->
        val matchingArtistKeys = uiState.onlineSubscribedArtists
            .filter {
                it.genre.contains(mood.title, ignoreCase = true) ||
                    mood.title.contains(it.genre, ignoreCase = true)
            }
            .map { normalizeArtistKey(it.name) }
            .toSet()
        val matchedTracks = if (matchingArtistKeys.isEmpty()) {
            emptyList()
        } else {
            onlineSongs.filter { normalizeArtistKey(it.artist) in matchingArtistKeys }
        }
        CollectionGenreSummary(
            id = "genre_mood_${mood.id}",
            title = mood.title,
            tracks = matchedTracks,
            moodMoment = mood,
            accentHex = mood.stripeColorArgb ?: COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size],
            artworkUri = mood.primaryArtworkUri ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
        )
    }

    return CollectionOverviewData(
        isOnline = true,
        hasYouTubeSession = true,
        isLoadingOnline = uiState.isLoadingOnlineLibrary,
        allSongs = onlineSongs,
        playlists = onlinePlaylists,
        albums = onlineAlbums,
        artists = onlineArtists,
        recentlyAdded = onlineSongs,
        likedSongs = onlineLikedSongs,
        historyTracks = onlineHistoryTracks,
        genres = enrichedGenres
    )
}

private fun buildOfflineCollectionOverview(uiState: HomeUiState): CollectionOverviewData {
    val offlineTracks = uiState.allOfflineEntries
        .map { it.track }
        .filter { it.isLocal && it.title.isNotBlank() }
        .distinctBy { it.id }

    val localFavoriteIds = buildSet {
        uiState.favoriteTracks.filter { it.isLocal }.forEach { add(it.id) }
        offlineTracks.filter { it.isFavorite }.forEach { add(it.id) }
        uiState.playback.currentTrack?.takeIf { it.isLocal && it.isFavorite }?.let { add(it.id) }
    }

    val allLocalSongs = offlineTracks.map { track ->
        if (track.id in localFavoriteIds && !track.isFavorite) track.copy(isFavorite = true) else track
    }

    // Playlists locales persistidas en Room (filtradas a pistas reproducibles sin conexión)
    val localPlaylists = uiState.playlists.map { playlist ->
        val localTracksOnly = playlist.tracks
            .filter { it.isLocal }
            .map { track ->
                if (track.id in localFavoriteIds && !track.isFavorite) track.copy(isFavorite = true) else track
            }
        playlist.copy(tracks = localTracksOnly)
    }

    // Álbumes agrupados estrictamente desde metadatos de pistas locales/descargadas
    val localAlbums = allLocalSongs
        .groupBy { track ->
            track.album.trim().ifBlank { "Sencillos" }.lowercase(Locale.ROOT)
        }
        .entries
        .map { (key, tracks) ->
            val displayAlbum = tracks.first().album.trim().ifBlank { "Sencillos" }
            val primaryArtist = tracks.first().artist.trim().ifBlank { "Artista desconocido" }
            val cover = tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
            CollectionAlbumItem(
                id = "local_album_$key",
                title = displayAlbum,
                artist = primaryArtist,
                artworkUri = cover,
                tracks = tracks
            )
        }
        .sortedByDescending { it.tracks.size }

    // Artistas extraídos estrictamente de metadatos de canciones locales/descargadas
    val tracksByArtistKey = allLocalSongs.groupBy { normalizeArtistKey(it.artist) }
    val seenLocalArtists = LinkedHashMap<String, CollectionArtistSummary>()

    uiState.artists.forEach { homeArtist ->
        val key = normalizeArtistKey(homeArtist.name)
        val matchedTracks = tracksByArtistKey[key].orEmpty()
        if (key.isNotEmpty() && matchedTracks.isNotEmpty()) {
            seenLocalArtists[key] = CollectionArtistSummary(
                id = homeArtist.id,
                name = homeArtist.name,
                genre = homeArtist.genre.ifBlank {
                    "${matchedTracks.size} ${if (matchedTracks.size == 1) "canción" else "canciones"} · Local"
                },
                avatarUrl = homeArtist.avatarUrl
                    ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                accentHex = homeArtist.accentHex,
                tracks = matchedTracks,
                homeArtist = homeArtist
            )
        }
    }

    tracksByArtistKey.entries.forEachIndexed { idx, (key, artistTracks) ->
        if (key.isEmpty() || key in seenLocalArtists) return@forEachIndexed
        val displayName = artistTracks.first().artist.trim().ifBlank { return@forEachIndexed }
        val accent = COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size]
        val cover = artistTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
        val summaryGenre = "${artistTracks.size} ${if (artistTracks.size == 1) "canción" else "canciones"} · Local"
        seenLocalArtists[key] = CollectionArtistSummary(
            id = "local_artist_$key",
            name = displayName,
            genre = summaryGenre,
            avatarUrl = cover,
            accentHex = accent,
            tracks = artistTracks,
            homeArtist = HomeArtistItem(
                id = "local_artist_$key",
                name = displayName,
                genre = summaryGenre,
                avatarUrl = cover,
                accentHex = accent
            )
        )
    }

    val localArtists = seenLocalArtists.values
        .sortedWith(
            compareByDescending<CollectionArtistSummary> { it.tracks.size }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )

    val recentlyAdded = allLocalSongs
        .withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<Track>> { it.value.dateAddedSeconds }
                .thenBy { it.index }
        )
        .map { it.value }

    val localLikedSongs = (
        uiState.favoriteTracks.filter { it.isLocal } +
            allLocalSongs.filter { it.isFavorite }
        )
        .distinctBy { it.id }
        .map { it.copy(isFavorite = true) }

    val localHistoryTracks = uiState.listeningHistory
        .filter { it.isLocal && it.title.isNotBlank() }
        .distinctBy { it.id }
        .map { track ->
            if (track.id in localFavoriteIds && !track.isFavorite) track.copy(isFavorite = true) else track
        }

    // Géneros/carpetas locales derivados exclusivamente de metadatos del dispositivo (cero moodMoments online)
    val localGenres = allLocalSongs
        .filter { it.album.isNotBlank() && !it.album.equals("Desconocido", ignoreCase = true) }
        .groupBy { it.album.trim().lowercase(Locale.ROOT) }
        .entries
        .mapIndexed { idx, (key, tracks) ->
            CollectionGenreSummary(
                id = "local_genre_$key",
                title = tracks.first().album.trim(),
                tracks = tracks,
                moodMoment = null,
                accentHex = COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size],
                artworkUri = tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
            )
        }
        .sortedByDescending { it.tracks.size }

    return CollectionOverviewData(
        isOnline = false,
        hasYouTubeSession = uiState.hasYouTubeSession,
        isLoadingOnline = false,
        allSongs = allLocalSongs,
        playlists = localPlaylists,
        albums = localAlbums,
        artists = localArtists,
        recentlyAdded = recentlyAdded,
        likedSongs = localLikedSongs,
        historyTracks = localHistoryTracks,
        genres = localGenres
    )
}

/**
 * Formatea una duración total al estilo editorial compacto (ej. `12m`, `1h 24m`, `<1m`).
 */
fun formatCollectionTotalDuration(totalDurationMs: Long): String {
    if (totalDurationMs <= 0L) return ""
    val totalMinutes = totalDurationMs / 60_000L
    if (totalMinutes < 1L) return "<1m"
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
        hours > 0L -> "${hours}h"
        else -> "${minutes}m"
    }
}

private fun normalizeArtistKey(rawArtist: String): String {
    return rawArtist
        .split(",", "&", "feat.", "ft.", "·", "•")
        .firstOrNull()
        ?.trim()
        ?.lowercase(Locale.ROOT)
        .orEmpty()
}
