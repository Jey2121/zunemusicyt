package com.example.ui.collection

import androidx.compose.runtime.Immutable
import com.example.data.local.database.FollowedArtistEntity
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
 * Álbum agrupado a partir de las pistas reales de la colección del usuario.
 */
@Immutable
data class CollectionAlbumItem(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUri: String?,
    val tracks: List<Track>
) {
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
}

/**
 * Artista agregado desde la biblioteca y los artistas seguidos/en rotación de `ZuneViewModel`.
 */
@Immutable
data class CollectionArtistSummary(
    val id: String,
    val name: String,
    val genre: String,
    val avatarUrl: String?,
    val accentHex: Long,
    val tracks: List<Track>,
    val homeArtist: HomeArtistItem? = null,
    val followedArtist: FollowedArtistEntity? = null
) {
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
}

/**
 * Género funcional derivado de categorías de YouTube Music (`moodMoments`) y metadatos de biblioteca.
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
 * Instantánea consolidada y reactiva de todos los apartados y contadores reales de "Colección".
 */
@Immutable
data class CollectionOverviewData(
    val allSongs: List<Track>,
    val playlists: List<HybridPlaylist>,
    val albums: List<CollectionAlbumItem>,
    val artists: List<CollectionArtistSummary>,
    val followedArtists: List<FollowedArtistEntity> = emptyList(),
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
 * Construye los datos y contadores reales de la pestaña "Colección" directamente a partir de [HomeUiState].
 */
fun buildCollectionOverviewData(
    uiState: HomeUiState,
    isOfflineMode: Boolean
): CollectionOverviewData {
    val offlineTracks = uiState.allOfflineEntries.map { it.track }
    val playlistTracks = uiState.playlists.flatMap { it.tracks }
    val favoriteTracks = uiState.favoriteTracks
    val historyPool = uiState.listeningHistory.ifEmpty { uiState.recentlyPlayed }

    val favoriteIds = buildSet {
        favoriteTracks.forEach { add(it.id) }
        offlineTracks.filter { it.isFavorite }.forEach { add(it.id) }
        playlistTracks.filter { it.isFavorite }.forEach { add(it.id) }
        historyPool.filter { it.isFavorite }.forEach { add(it.id) }
        uiState.playback.currentTrack?.takeIf { it.isFavorite }?.let { add(it.id) }
    }

    val rawSongs = if (isOfflineMode) {
        (offlineTracks +
            playlistTracks.filter { it.isLocal } +
            favoriteTracks.filter { it.isLocal } +
            historyPool.filter { it.isLocal })
    } else {
        (offlineTracks +
            playlistTracks +
            favoriteTracks +
            historyPool +
            uiState.recentlyPlayed)
    }
        .filter { it.title.isNotBlank() }
        .distinctBy { it.id }
        .map { track ->
            if (track.id in favoriteIds && !track.isFavorite) track.copy(isFavorite = true) else track
        }

    // 1. Álbumes reales agrupados por nombre de álbum
    val albums = rawSongs
        .groupBy { track ->
            track.album.trim().ifBlank { "Sencillos" }.lowercase(Locale.ROOT)
        }
        .entries
        .map { (key, tracks) ->
            val displayAlbum = tracks.first().album.trim().ifBlank { "Sencillos" }
            val primaryArtist = tracks.first().artist.trim().ifBlank { "Artista desconocido" }
            val cover = tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
            CollectionAlbumItem(
                id = "album_$key",
                title = displayAlbum,
                artist = primaryArtist,
                artworkUri = cover,
                tracks = tracks
            )
        }
        .sortedByDescending { it.tracks.size }

    // 2. Artistas combinando artistas seguidos en Room + artistas en catálogo + biblioteca local
    val tracksByArtistKey = rawSongs.groupBy { normalizeArtistKey(it.artist) }
    val seenArtists = LinkedHashMap<String, CollectionArtistSummary>()

    uiState.followedArtists.forEachIndexed { idx, followed ->
        val key = normalizeArtistKey(followed.name)
        if (key.isEmpty()) return@forEachIndexed
        val matchedTracks = tracksByArtistKey[key].orEmpty()
        seenArtists[key] = CollectionArtistSummary(
            id = followed.artistId,
            name = followed.name,
            genre = "Siguiendo",
            avatarUrl = followed.thumbnailUrl
                ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
            accentHex = COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size],
            tracks = matchedTracks,
            homeArtist = null,
            followedArtist = followed
        )
    }

    uiState.artists.forEachIndexed { _, homeArtist ->
        val key = normalizeArtistKey(homeArtist.name)
        if (key.isEmpty()) return@forEachIndexed
        val existing = seenArtists[key]
        val matchedTracks = tracksByArtistKey[key].orEmpty()
        if (existing != null) {
            seenArtists[key] = existing.copy(
                avatarUrl = existing.avatarUrl ?: homeArtist.avatarUrl,
                homeArtist = homeArtist
            )
        } else {
            seenArtists[key] = CollectionArtistSummary(
                id = homeArtist.id,
                name = homeArtist.name,
                genre = homeArtist.genre.ifBlank { "Música" },
                avatarUrl = homeArtist.avatarUrl
                    ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                accentHex = homeArtist.accentHex,
                tracks = matchedTracks,
                homeArtist = homeArtist
            )
        }
    }

    tracksByArtistKey.entries.forEachIndexed { idx, (key, artistTracks) ->
        if (key.isEmpty() || key in seenArtists) return@forEachIndexed
        val displayName = artistTracks.first().artist.trim().ifBlank { return@forEachIndexed }
        seenArtists[key] = CollectionArtistSummary(
            id = "lib_artist_$key",
            name = displayName,
            genre = "${artistTracks.size} ${if (artistTracks.size == 1) "canción" else "canciones"}",
            avatarUrl = artistTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
            accentHex = COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size],
            tracks = artistTracks,
            homeArtist = null
        )
    }

    val artists = seenArtists.values
        .sortedWith(
            compareByDescending<CollectionArtistSummary> { it.followedArtist != null }
                .thenByDescending { it.tracks.size }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )

    // 3. Añadido recientemente (ordenado por fecha de adición descendente, preservando orden reciente)
    val recentlyAdded = rawSongs
        .withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<Track>> { it.value.dateAddedSeconds }
                .thenBy { it.index }
        )
        .map { it.value }

    // 4. Tus "me gusta" (favoritas persistidas en Room + marcadas en sesión)
    val likedSongs = (favoriteTracks + rawSongs.filter { it.isFavorite })
        .distinctBy { it.id }
        .map { it.copy(isFavorite = true) }

    // 5. Historial real de reproducción
    val historyTracks = historyPool
        .distinctBy { it.id }
        .map { track ->
            if (track.id in favoriteIds && !track.isFavorite) track.copy(isFavorite = true) else track
        }

    // 6. Géneros reales (desde YouTube Music `moodMoments` + géneros de artistas en biblioteca)
    val genreMap = LinkedHashMap<String, CollectionGenreSummary>()
    uiState.moodMoments.forEachIndexed { idx, mood ->
        val key = mood.title.trim().lowercase(Locale.ROOT)
        if (key.isNotEmpty() && key !in genreMap) {
            val matchingArtistKeys = uiState.artists
                .filter { it.genre.contains(mood.title, ignoreCase = true) || mood.title.contains(it.genre, ignoreCase = true) }
                .map { normalizeArtistKey(it.name) }
                .toSet()
            val matchedTracks = rawSongs.filter { track ->
                normalizeArtistKey(track.artist) in matchingArtistKeys
            }
            genreMap[key] = CollectionGenreSummary(
                id = "genre_mood_${mood.id}",
                title = mood.title,
                tracks = matchedTracks,
                moodMoment = mood,
                accentHex = mood.stripeColorArgb ?: COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size],
                artworkUri = mood.primaryArtworkUri ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
            )
        }
    }

    uiState.artists.forEachIndexed { idx, artist ->
        val genreTitle = artist.genre.trim()
        val key = genreTitle.lowercase(Locale.ROOT)
        if (genreTitle.isNotEmpty() &&
            !genreTitle.equals("Artista local", ignoreCase = true) &&
            !genreTitle.equals("En biblioteca", ignoreCase = true) &&
            key !in genreMap
        ) {
            val matchedTracks = rawSongs.filter {
                normalizeArtistKey(it.artist) == normalizeArtistKey(artist.name)
            }
            genreMap[key] = CollectionGenreSummary(
                id = "genre_artist_$key",
                title = genreTitle,
                tracks = matchedTracks,
                moodMoment = null,
                accentHex = artist.accentHex,
                artworkUri = artist.avatarUrl ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
            )
        }
    }

    return CollectionOverviewData(
        allSongs = rawSongs,
        playlists = uiState.playlists,
        albums = albums,
        artists = artists,
        followedArtists = uiState.followedArtists,
        recentlyAdded = recentlyAdded,
        likedSongs = likedSongs,
        historyTracks = historyTracks,
        genres = genreMap.values.toList()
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
