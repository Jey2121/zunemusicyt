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
 * Origen exclusivo de una playlist persistida en Room para mantener separación estricta
 * entre **Modo Online** y **Modo Offline** sin modificar el esquema de `ZuneDatabase`.
 */
enum class PlaylistOrigin {
    ONLINE,
    OFFLINE
}

/**
 * Tokens estables usados en `online_playlist_ids` y `offline_playlist_ids` de DataStore.
 */
fun buildPlaylistOriginTokens(playlist: HybridPlaylist): Set<String> = buildSet {
    if (playlist.id > 0L) add(playlist.id.toString())
    val cleanBrowse = playlist.sourceBrowseId?.trim().orEmpty()
    if (cleanBrowse.isNotEmpty()) add("browse:$cleanBrowse")
}

fun buildCollectionAlbumRemovalKeys(album: CollectionAlbumItem): Set<String> = buildSet {
    val cleanId = album.id.trim()
    if (cleanId.isNotEmpty()) add("id:${cleanId.lowercase(Locale.ROOT)}")
    val cleanBrowse = album.browseId?.trim().orEmpty()
    if (cleanBrowse.isNotEmpty()) add("browse:${cleanBrowse.lowercase(Locale.ROOT)}")
    val cleanTitle = album.title.trim().lowercase(Locale.ROOT)
    if (cleanTitle.isNotEmpty()) add("title:$cleanTitle")
}

fun buildCollectionArtistRemovalKeys(artistId: String, artistName: String): Set<String> = buildSet {
    val cleanId = artistId.trim().removePrefix("MPLA").lowercase(Locale.ROOT)
    if (cleanId.isNotEmpty()) add("id:$cleanId")
    val normalizedName = normalizeArtistKey(artistName)
    if (normalizedName.isNotEmpty()) add("name:$normalizedName")
    val rawName = artistName.trim().lowercase(Locale.ROOT)
    if (rawName.isNotEmpty()) add("raw:$rawName")
}

fun buildCollectionArtistRemovalKeys(artist: CollectionArtistSummary): Set<String> =
    buildCollectionArtistRemovalKeys(artistId = artist.id, artistName = artist.name)

fun buildCollectionRemotePlaylistRemovalKeys(playlist: HybridPlaylist): Set<String> = buildSet {
    if (playlist.id != 0L) add("id:${playlist.id}")
    val browseKey = normalizePlaylistBrowseDedupKey(playlist.sourceBrowseId)
    if (browseKey.isNotEmpty()) add("browse:$browseKey")
    val normalizedTitle = playlist.name.trim().lowercase(Locale.ROOT)
    if (normalizedTitle.isNotEmpty()) add("title:$normalizedTitle")
}

fun buildCollectionHistoryRemovalKey(trackId: String): String = "history:${trackId.trim()}"

/**
 * Indica si [playlist] ya cuenta con un origen explícito persistido en DataStore.
 */
fun hasExplicitPlaylistOrigin(
    playlist: HybridPlaylist,
    onlinePlaylistIds: Set<String>,
    offlinePlaylistIds: Set<String>
): Boolean {
    val tokens = buildPlaylistOriginTokens(playlist)
    return tokens.any { it in onlinePlaylistIds || it in offlinePlaylistIds }
}

/**
 * Determina de forma determinista el origen (**Online** vs. **Offline**) de [playlist]:
 * 1. Respeta siempre el registro explícito en `onlinePlaylistIds` / `offlinePlaylistIds`.
 * 2. Para playlists guardadas antes de esta corrección, reclasifica automáticamente como **Online**
 *    cualquier playlist con indicadores de YouTube Music o pistas online (browseId de YouTube
 *    `VL`/`PL`/`RDCLAK`/`OLAK`/`MPREb`, portadas `http(s)`, pistas remotas o `accountKey` remoto).
 */
fun classifyPlaylistOrigin(
    playlist: HybridPlaylist,
    onlinePlaylistIds: Set<String>,
    offlinePlaylistIds: Set<String>
): PlaylistOrigin {
    val tokens = buildPlaylistOriginTokens(playlist)
    if (tokens.any { it in onlinePlaylistIds }) return PlaylistOrigin.ONLINE
    if (tokens.any { it in offlinePlaylistIds }) return PlaylistOrigin.OFFLINE
    return if (hasLegacyOnlinePlaylistIndicators(playlist)) {
        PlaylistOrigin.ONLINE
    } else {
        PlaylistOrigin.OFFLINE
    }
}

private fun hasLegacyOnlinePlaylistIndicators(playlist: HybridPlaylist): Boolean {
    if (playlist.isSyncedWithAccount) return true

    val browseId = playlist.sourceBrowseId?.trim().orEmpty()
    if (browseId.isNotEmpty() && !browseId.startsWith("local_playlist:", ignoreCase = true)) {
        val upper = browseId.uppercase(Locale.ROOT)
        if (
            upper.startsWith("VL") ||
            upper.startsWith("PL") ||
            upper.startsWith("RDCLAK") ||
            upper.startsWith("OLAK") ||
            upper.startsWith("MPREB") ||
            upper.startsWith("FEMUSIC") ||
            upper.startsWith("UU") ||
            upper.startsWith("LL") ||
            upper.startsWith("DZ_PLAYLIST:") ||
            upper.startsWith("DZ_ALBUM:") ||
            upper.startsWith("SP_PLAYLIST:") ||
            browseId.length >= 6
        ) {
            return true
        }
    }

    val cover = playlist.coverArtworkUri?.trim().orEmpty()
    if (cover.startsWith("http://", ignoreCase = true) || cover.startsWith("https://", ignoreCase = true)) {
        return true
    }

    if (
        playlist.tracks.any { track ->
            track.isRemote ||
                !track.videoId.isNullOrBlank() ||
                track.mediaUri.startsWith("http://", ignoreCase = true) ||
                track.mediaUri.startsWith("https://", ignoreCase = true) ||
                track.mediaUri.startsWith("zune-dz://", ignoreCase = true) ||
                track.mediaUri.startsWith("zune-sp://", ignoreCase = true) ||
                track.artworkUri?.startsWith("http://", ignoreCase = true) == true ||
                track.artworkUri?.startsWith("https://", ignoreCase = true) == true
        }
    ) {
        return true
    }

    val account = playlist.accountKey.trim()
    if (
        account.isNotEmpty() &&
        !account.equals("local", ignoreCase = true) &&
        !account.equals(com.example.data.local.database.ZuneDatabase.SHARED_ACCOUNT_KEY, ignoreCase = true)
    ) {
        return true
    }

    if (
        playlist.description.contains("YouTube Music", ignoreCase = true) ||
        playlist.description.contains("Deezer", ignoreCase = true) ||
        playlist.description.contains("Spotify", ignoreCase = true)
    ) {
        return true
    }

    return false
}

private fun normalizePlaylistBrowseDedupKey(rawBrowseId: String?): String {
    val clean = rawBrowseId?.trim().orEmpty()
    if (clean.isEmpty() || clean.startsWith("local_playlist:", ignoreCase = true)) return ""
    val normalized = if (clean.startsWith("VL", ignoreCase = true) && clean.length > 2) {
        clean.substring(2)
    } else {
        clean
    }
    return normalized.lowercase(Locale.ROOT)
}

/**
 * Resuelve exclusivamente las playlists de **Modo Online** (guardadas/creadas por el usuario en
 * Modo Online combinadas sin duplicados con las listas remotas de YouTube Music).
 */
fun resolveOnlineCollectionPlaylists(uiState: HomeUiState): List<HybridPlaylist> {
    val savedOnline = uiState.playlists
        .filter { playlist ->
            classifyPlaylistOrigin(
                playlist = playlist,
                onlinePlaylistIds = uiState.onlinePlaylistIds,
                offlinePlaylistIds = uiState.offlinePlaylistIds
            ) == PlaylistOrigin.ONLINE
        }
        .sortedByDescending { it.updatedAtEpochMs }

    val removedRemoteKeys = uiState.removedCollectionRemotePlaylistKeys
    val remoteOnline = if (uiState.hasYouTubeSession) {
        uiState.onlinePlaylists.filterNot { remote ->
            removedRemoteKeys.isNotEmpty() &&
                buildCollectionRemotePlaylistRemovalKeys(remote).any { it in removedRemoteKeys }
        }
    } else {
        emptyList()
    }
    if (remoteOnline.isEmpty()) {
        return savedOnline.distinctBy { it.id }
    }
    if (savedOnline.isEmpty()) {
        return remoteOnline.distinctBy { it.id }
    }

    val remoteByBrowseKey = LinkedHashMap<String, HybridPlaylist>()
    remoteOnline.forEach { remote ->
        val key = normalizePlaylistBrowseDedupKey(remote.sourceBrowseId)
        if (key.isNotEmpty() && key !in remoteByBrowseKey) {
            remoteByBrowseKey[key] = remote
        }
    }

    val seenIds = HashSet<Long>(savedOnline.size + remoteOnline.size)
    val seenBrowseKeys = HashSet<String>(savedOnline.size + remoteOnline.size)
    val seenSyncedTitles = HashSet<String>()
    val merged = ArrayList<HybridPlaylist>(savedOnline.size + remoteOnline.size)

    savedOnline.forEach { saved ->
        val browseKey = normalizePlaylistBrowseDedupKey(saved.sourceBrowseId)
        val remoteMatch = browseKey.takeIf { it.isNotEmpty() }?.let { remoteByBrowseKey[it] }
        val enriched = if (saved.tracks.isEmpty() && remoteMatch != null && remoteMatch.tracks.isNotEmpty()) {
            saved.copy(
                tracks = remoteMatch.tracks,
                coverArtworkUri = saved.coverArtworkUri ?: remoteMatch.coverArtworkUri
            )
        } else {
            saved
        }
        if (seenIds.add(enriched.id)) {
            if (browseKey.isNotEmpty()) seenBrowseKeys.add(browseKey)
            if (enriched.isSyncedWithAccount) {
                seenSyncedTitles.add(enriched.name.trim().lowercase(Locale.ROOT))
            }
            merged.add(enriched)
        }
    }

    remoteOnline.forEach { remote ->
        val browseKey = normalizePlaylistBrowseDedupKey(remote.sourceBrowseId)
        val normalizedTitle = remote.name.trim().lowercase(Locale.ROOT)
        val duplicateById = remote.id in seenIds
        val duplicateByBrowse = browseKey.isNotEmpty() && browseKey in seenBrowseKeys
        val duplicateBySyncedTitle = normalizedTitle.isNotEmpty() && normalizedTitle in seenSyncedTitles
        if (!duplicateById && !duplicateByBrowse && !duplicateBySyncedTitle) {
            seenIds.add(remote.id)
            if (browseKey.isNotEmpty()) seenBrowseKeys.add(browseKey)
            merged.add(remote)
        }
    }

    return merged
}

/**
 * Resuelve las playlists descargadas disponibles sin conexión combinando:
 * 1. Las agrupaciones explícitas persistidas al descargar una playlist (`downloadedPlaylistGroups`),
 *    conservando título, carátula y orden exacto de pistas resueltas al archivo local descargado.
 * 2. Cualquier playlist guardada en Room que contenga pistas presentes en `downloadedEntries`,
 *    reemplazando las pistas remotas por su copia local reproducible sin conexión.
 */
fun resolveDownloadedOfflinePlaylists(
    uiState: HomeUiState,
    localFavoriteIds: Set<String> = emptySet()
): List<HybridPlaylist> {
    if (uiState.downloadedEntries.isEmpty()) return emptyList()

    val downloadedById = HashMap<String, Track>(uiState.downloadedEntries.size * 2)
    val downloadedByVideoId = HashMap<String, Track>(uiState.downloadedEntries.size * 2)
    uiState.downloadedEntries.forEach { entry ->
        val localTrack = if (entry.track.id in localFavoriteIds && !entry.track.isFavorite) {
            entry.track.copy(isFavorite = true)
        } else {
            entry.track
        }
        downloadedById[localTrack.id] = localTrack
        localTrack.videoId?.takeIf { it.isNotBlank() }?.let { vid ->
            downloadedByVideoId[vid] = localTrack
        }
    }

    val result = ArrayList<HybridPlaylist>()
    val seenBrowseKeys = HashSet<String>()
    val seenNormalizedTitles = HashSet<String>()

    uiState.downloadedPlaylistGroups
        .sortedByDescending { it.updatedAtEpochMs }
        .forEach { group ->
            val maxSize = maxOf(group.orderedTrackIds.size, group.orderedVideoIds.size)
            val seenTrackIds = HashSet<String>()
            val matchedTracks = ArrayList<Track>()
            for (i in 0 until maxSize) {
                val trackId = group.orderedTrackIds.getOrNull(i).orEmpty()
                val videoId = group.orderedVideoIds.getOrNull(i).orEmpty()
                val localMatch = downloadedById[trackId]
                    ?: videoId.takeIf { it.isNotBlank() }?.let { downloadedByVideoId[it] }
                if (localMatch != null && seenTrackIds.add(localMatch.id)) {
                    matchedTracks.add(localMatch)
                }
            }
            if (matchedTracks.isNotEmpty()) {
                val browseKey = normalizePlaylistBrowseDedupKey(group.playlistKey)
                val titleKey = group.title.trim().lowercase(Locale.ROOT)
                val stableId = -((group.playlistKey.hashCode().toLong() and 0x7FFFFFFFL) + 10_000L)
                val resolvedCover = group.artworkUri?.takeIf { it.isNotBlank() }
                    ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                if (browseKey.isNotEmpty()) seenBrowseKeys.add(browseKey)
                if (titleKey.isNotEmpty()) seenNormalizedTitles.add(titleKey)
                result.add(
                    HybridPlaylist(
                        id = stableId,
                        name = group.title.ifBlank { "Playlist descargada" },
                        description = "Playlist descargada sin conexión",
                        accountKey = com.example.data.local.database.ZuneDatabase.SHARED_ACCOUNT_KEY,
                        coverArtworkUri = resolvedCover,
                        sourceBrowseId = group.playlistKey,
                        isSyncedWithAccount = false,
                        updatedAtEpochMs = group.updatedAtEpochMs,
                        tracks = matchedTracks
                    )
                )
            }
        }

    // Fallback para playlists ya guardadas en Room que tengan pistas descargadas localmente
    uiState.playlists
        .sortedByDescending { it.updatedAtEpochMs }
        .forEach { playlist ->
            val browseKey = normalizePlaylistBrowseDedupKey(playlist.sourceBrowseId)
            val titleKey = playlist.name.trim().lowercase(Locale.ROOT)
            if (
                (browseKey.isNotEmpty() && browseKey in seenBrowseKeys) ||
                (titleKey.isNotEmpty() && titleKey in seenNormalizedTitles)
            ) {
                return@forEach
            }
            val seenTrackIds = HashSet<String>()
            val matchedLocalTracks = ArrayList<Track>()
            playlist.tracks.forEach { track ->
                val localMatch = downloadedById[track.id]
                    ?: track.videoId?.takeIf { it.isNotBlank() }?.let { downloadedByVideoId[it] }
                if (localMatch != null && seenTrackIds.add(localMatch.id)) {
                    matchedLocalTracks.add(localMatch)
                }
            }
            if (matchedLocalTracks.isNotEmpty()) {
                if (browseKey.isNotEmpty()) seenBrowseKeys.add(browseKey)
                if (titleKey.isNotEmpty()) seenNormalizedTitles.add(titleKey)
                result.add(
                    playlist.copy(
                        coverArtworkUri = playlist.coverArtworkUri
                            ?: matchedLocalTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                        tracks = matchedLocalTracks
                    )
                )
            }
        }

    return result
}

/**
 * Devuelve el conjunto de IDs y `videoId`s de pistas descargadas que ya están agrupadas dentro de
 * alguna playlist offline, para evitar mostrarlas duplicadas como pistas sueltas en la pestaña Local.
 */
fun collectGroupedDownloadedTrackKeys(downloadedPlaylists: List<HybridPlaylist>): Set<String> {
    if (downloadedPlaylists.isEmpty()) return emptySet()
    val keys = HashSet<String>()
    downloadedPlaylists.forEach { playlist ->
        playlist.tracks.forEach { track ->
            if (track.id.isNotBlank()) keys.add(track.id)
            track.videoId?.takeIf { it.isNotBlank() }?.let { keys.add(it) }
        }
    }
    return keys
}

/**
 * Resuelve exclusivamente las playlists de **Modo Offline** (listas creadas/agregadas en Offline,
 * listas puramente locales del dispositivo y playlists descargadas con archivos locales reproducibles;
 * nunca incluye pistas remotas sin descargar).
 */
fun resolveOfflineCollectionPlaylists(
    uiState: HomeUiState,
    localFavoriteIds: Set<String>
): List<HybridPlaylist> {
    val downloadedById = uiState.downloadedEntries.associate { it.track.id to it.track }
    val downloadedByVideoId = uiState.downloadedEntries.mapNotNull { entry ->
        entry.track.videoId?.takeIf { it.isNotBlank() }?.let { it to entry.track }
    }.toMap()

    val offlineRoomPlaylists = uiState.playlists
        .filter { playlist ->
            classifyPlaylistOrigin(
                playlist = playlist,
                onlinePlaylistIds = uiState.onlinePlaylistIds,
                offlinePlaylistIds = uiState.offlinePlaylistIds
            ) == PlaylistOrigin.OFFLINE
        }
        .map { playlist ->
            val localTracksOnly = playlist.tracks
                .mapNotNull { track ->
                    val resolved = when {
                        track.isLocal -> track
                        track.id in downloadedById -> downloadedById[track.id]
                        track.videoId != null && track.videoId in downloadedByVideoId -> downloadedByVideoId[track.videoId]
                        else -> null
                    }
                    resolved?.let { local ->
                        if (local.id in localFavoriteIds && !local.isFavorite) {
                            local.copy(isFavorite = true)
                        } else {
                            local
                        }
                    }
                }
                .distinctBy { it.id }
            playlist.copy(tracks = localTracksOnly)
        }
        .sortedByDescending { it.updatedAtEpochMs }

    val downloadedOfflinePlaylists = resolveDownloadedOfflinePlaylists(
        uiState = uiState,
        localFavoriteIds = localFavoriteIds
    )
    if (downloadedOfflinePlaylists.isEmpty()) {
        return offlineRoomPlaylists
    }

    val seenIds = HashSet<Long>()
    val seenBrowseKeys = HashSet<String>()
    val seenTitles = HashSet<String>()
    val merged = ArrayList<HybridPlaylist>(offlineRoomPlaylists.size + downloadedOfflinePlaylists.size)

    // Priorizamos las playlists descargadas con archivos locales ordenados
    downloadedOfflinePlaylists.forEach { playlist ->
        val browseKey = normalizePlaylistBrowseDedupKey(playlist.sourceBrowseId)
        val titleKey = playlist.name.trim().lowercase(Locale.ROOT)
        seenIds.add(playlist.id)
        if (browseKey.isNotEmpty()) seenBrowseKeys.add(browseKey)
        if (titleKey.isNotEmpty()) seenTitles.add(titleKey)
        merged.add(playlist)
    }

    offlineRoomPlaylists.forEach { playlist ->
        val browseKey = normalizePlaylistBrowseDedupKey(playlist.sourceBrowseId)
        val titleKey = playlist.name.trim().lowercase(Locale.ROOT)
        val duplicate = playlist.id in seenIds ||
            (browseKey.isNotEmpty() && browseKey in seenBrowseKeys) ||
            (titleKey.isNotEmpty() && titleKey in seenTitles)
        if (!duplicate) {
            seenIds.add(playlist.id)
            if (browseKey.isNotEmpty()) seenBrowseKeys.add(browseKey)
            if (titleKey.isNotEmpty()) seenTitles.add(titleKey)
            merged.add(playlist)
        }
    }

    return merged.sortedByDescending { it.updatedAtEpochMs }
}

/**
 * Construye los datos y contadores reales de la pestaña "Colección" respetando la separación estricta:
 * - Modo Online (`uiState.isOnline == true`): exclusivamente datos online de la cuenta de YouTube Music
 *   y playlists agregadas/guardadas en Modo Online (cero playlists locales/Offline mezcladas).
 * - Modo Offline (`uiState.isOnline == false`): exclusivamente canciones/metadatos locales y descargados
 *   junto con las playlists creadas/agregadas en Modo Offline (cero playlists Online mezcladas).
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

    // Playlists agregadas/guardadas en Modo Online + listas remotas de YouTube Music (deduplicadas)
    val onlinePlaylists = resolveOnlineCollectionPlaylists(uiState)

    if (!hasSession) {
        val removedSongIds = uiState.removedCollectionSongIds
        val removedAlbumKeys = uiState.removedCollectionAlbumKeys
        val removedArtistKeys = uiState.removedCollectionArtistKeys

        val localFavoriteIds = buildSet {
            uiState.favoriteTracks.forEach { add(it.id) }
            uiState.playback.currentTrack?.takeIf { it.isFavorite }?.let { add(it.id) }
        }

        val localLikedSongs = uiState.favoriteTracks
            .filter { it.title.isNotBlank() && it.id !in removedSongIds }
            .distinctBy { it.id }
            .map { it.copy(isFavorite = true) }

        val localHistoryTracks = uiState.listeningHistory
            .filter { it.title.isNotBlank() && buildCollectionHistoryRemovalKey(it.id) !in removedSongIds }
            .distinctBy { it.id }
            .map { track ->
                if (track.id in localFavoriteIds && !track.isFavorite) track.copy(isFavorite = true) else track
            }

        val allLocalCollectionSongs = (localLikedSongs + localHistoryTracks)
            .distinctBy { it.id }

        val tracksByAlbumKey = allLocalCollectionSongs
            .filter {
                it.album.isNotBlank() &&
                    !it.album.equals("YouTube Music", ignoreCase = true) &&
                    !it.album.equals("Desconocido", ignoreCase = true)
            }
            .groupBy { it.album.trim().lowercase(Locale.ROOT) }
        val localAlbums = tracksByAlbumKey.entries
            .map { (key, tracks) ->
                CollectionAlbumItem(
                    id = "local_room_album_$key",
                    title = tracks.first().album.trim(),
                    artist = tracks.first().artist.trim().ifBlank { "Artista" },
                    artworkUri = tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                    tracks = tracks
                )
            }
            .sortedByDescending { it.tracks.size }
            .filterNot { album ->
                removedAlbumKeys.isNotEmpty() &&
                    buildCollectionAlbumRemovalKeys(album).any { it in removedAlbumKeys }
            }

        val tracksByArtistKey = allLocalCollectionSongs.groupBy { normalizeArtistKey(it.artist) }
        val localFollowedOnly = uiState.followedArtists
            .mapIndexed { idx, followed ->
                val effectiveId = followed.browseId?.takeIf { it.isNotBlank() } ?: followed.artistId
                val artistKey = normalizeArtistKey(followed.name)
                val matchedTracks = tracksByArtistKey[artistKey].orEmpty()
                val accent = COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size]
                val avatar = followed.thumbnailUrl
                    ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                val homeArtist = HomeArtistItem(
                    id = effectiveId,
                    name = followed.name,
                    genre = "Siguiendo",
                    avatarUrl = avatar,
                    accentHex = accent
                )
                CollectionArtistSummary(
                    id = effectiveId,
                    name = followed.name,
                    genre = "Siguiendo",
                    avatarUrl = avatar,
                    accentHex = accent,
                    tracks = matchedTracks,
                    homeArtist = homeArtist
                )
            }
            .distinctBy { normalizeArtistKey(it.name).ifBlank { it.id } }
            .filterNot { artist ->
                removedArtistKeys.isNotEmpty() &&
                    buildCollectionArtistRemovalKeys(artist).any { it in removedArtistKeys }
            }

        val allRoomPlaylists = (onlinePlaylists + uiState.playlists)
            .distinctBy { it.id }
            .sortedByDescending { it.updatedAtEpochMs }

        return CollectionOverviewData(
            isOnline = true,
            hasYouTubeSession = false,
            isLoadingOnline = false,
            allSongs = localLikedSongs,
            playlists = allRoomPlaylists,
            albums = localAlbums,
            artists = localFollowedOnly,
            recentlyAdded = allLocalCollectionSongs,
            likedSongs = localLikedSongs,
            historyTracks = localHistoryTracks,
            genres = onlineMoodGenres
        )
    }

    val remoteFavIds = buildSet {
        uiState.onlineLikedSongs.filter { it.isRemote }.forEach { add(it.id) }
        uiState.favoriteTracks.filter { it.isRemote }.forEach { add(it.id) }
        uiState.playback.currentTrack?.takeIf { it.isRemote && it.isFavorite }?.let { add(it.id) }
    }

    val removedSongIds = uiState.removedCollectionSongIds
    val removedAlbumKeys = uiState.removedCollectionAlbumKeys
    val removedArtistKeys = uiState.removedCollectionArtistKeys

    val onlineLibraryPool = uiState.onlineLibrarySongs
        .filter { it.isRemote && it.title.isNotBlank() && it.id !in removedSongIds }
        .distinctBy { it.id }
        .map { track ->
            if (track.id in remoteFavIds && !track.isFavorite) track.copy(isFavorite = true) else track
        }

    // Colección → Canciones y "Tus me gusta": exclusivamente favoritas (isFavorite = true),
    // priorizando el orden descendente por likedAtEpochMs proveniente de Room.
    val onlineLikedSongs = (
        uiState.favoriteTracks.filter { it.isRemote } +
            uiState.onlineLikedSongs.filter { it.isRemote }
        )
        .filter { it.title.isNotBlank() }
        .distinctBy { it.id }
        .map { it.copy(isFavorite = true) }

    val onlineSongs = onlineLikedSongs

    // Álbumes guardados online en YouTube Music (MPREb...) o, si el endpoint no devolvió ninguno,
    // agrupados estrictamente desde pistas remotas de la cuenta.
    val remoteTracksByAlbumKey = onlineLibraryPool.groupBy {
        it.album.trim().lowercase(Locale.ROOT)
    }
    val rawOnlineAlbums = if (uiState.onlineSavedAlbums.isNotEmpty()) {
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
    val onlineAlbums = if (removedAlbumKeys.isEmpty()) {
        rawOnlineAlbums
    } else {
        rawOnlineAlbums.filterNot { album ->
            buildCollectionAlbumRemovalKeys(album).any { it in removedAlbumKeys }
        }
    }

    // Artistas unificados: artistas seguidos/suscritos en YouTube Music + guardados localmente en Room
    val remoteTracksByArtistKey = onlineLibraryPool.groupBy { normalizeArtistKey(it.artist) }
    val seenOnlineArtistKeys = HashSet<String>()
    val mergedOnlineArtists = ArrayList<CollectionArtistSummary>(
        uiState.onlineSubscribedArtists.size + uiState.followedArtists.size
    )
    uiState.onlineSubscribedArtists.forEach { homeArtist ->
        val artistKey = normalizeArtistKey(homeArtist.name)
        if (artistKey.isNotEmpty()) seenOnlineArtistKeys.add(artistKey)
        val matchedTracks = remoteTracksByArtistKey[artistKey].orEmpty()
        mergedOnlineArtists.add(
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
        )
    }
    uiState.followedArtists.forEachIndexed { idx, followed ->
        val artistKey = normalizeArtistKey(followed.name)
        if (artistKey.isEmpty() || artistKey in seenOnlineArtistKeys) return@forEachIndexed
        seenOnlineArtistKeys.add(artistKey)
        val effectiveId = followed.browseId?.takeIf { it.isNotBlank() } ?: followed.artistId
        val matchedTracks = remoteTracksByArtistKey[artistKey].orEmpty()
        val accent = COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size]
        val avatar = followed.thumbnailUrl
            ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
        val homeArtist = HomeArtistItem(
            id = effectiveId,
            name = followed.name,
            genre = "Siguiendo",
            avatarUrl = avatar,
            accentHex = accent
        )
        mergedOnlineArtists.add(
            CollectionArtistSummary(
                id = effectiveId,
                name = followed.name,
                genre = "Siguiendo",
                avatarUrl = avatar,
                accentHex = accent,
                tracks = matchedTracks,
                homeArtist = homeArtist
            )
        )
    }
    val onlineArtists = if (removedArtistKeys.isEmpty()) {
        mergedOnlineArtists
    } else {
        mergedOnlineArtists.filterNot { artist ->
            buildCollectionArtistRemovalKeys(artist).any { it in removedArtistKeys }
        }
    }

    val onlineHistoryTracks = (
        uiState.onlineHistoryTracks.filter { it.isRemote } +
            uiState.listeningHistory.filter { it.isRemote }
        )
        .filter { it.title.isNotBlank() && buildCollectionHistoryRemovalKey(it.id) !in removedSongIds }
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
            onlineLibraryPool.filter { normalizeArtistKey(it.artist) in matchingArtistKeys }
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
        recentlyAdded = onlineLibraryPool,
        likedSongs = onlineLikedSongs,
        historyTracks = onlineHistoryTracks,
        genres = enrichedGenres
    )
}

private fun buildOfflineCollectionOverview(uiState: HomeUiState): CollectionOverviewData {
    val removedSongIds = uiState.removedCollectionSongIds
    val removedAlbumKeys = uiState.removedCollectionAlbumKeys
    val removedArtistKeys = uiState.removedCollectionArtistKeys

    val offlineTracks = uiState.allOfflineEntries
        .map { it.track }
        .filter { it.isLocal && it.title.isNotBlank() && it.id !in removedSongIds }
        .distinctBy { it.id }

    val localFavoriteIds = buildSet {
        uiState.favoriteTracks.filter { it.isLocal }.forEach { add(it.id) }
        offlineTracks.filter { it.isFavorite }.forEach { add(it.id) }
        uiState.playback.currentTrack?.takeIf { it.isLocal && it.isFavorite }?.let { add(it.id) }
    }

    val allLocalSongs = offlineTracks.map { track ->
        if (track.id in localFavoriteIds && !track.isFavorite) track.copy(isFavorite = true) else track
    }

    // Playlists estrictamente de origen Offline/Local (cero playlists agregadas en Modo Online)
    val localPlaylists = resolveOfflineCollectionPlaylists(
        uiState = uiState,
        localFavoriteIds = localFavoriteIds
    )

    // Álbumes agrupados estrictamente desde metadatos de pistas locales/descargadas
    val rawLocalAlbums = allLocalSongs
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
    val localAlbums = if (removedAlbumKeys.isEmpty()) {
        rawLocalAlbums
    } else {
        rawLocalAlbums.filterNot { album ->
            buildCollectionAlbumRemovalKeys(album).any { it in removedAlbumKeys }
        }
    }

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

    uiState.followedArtists.forEachIndexed { idx, followed ->
        val key = normalizeArtistKey(followed.name)
        if (key.isEmpty() || key in seenLocalArtists) return@forEachIndexed
        val matchedTracks = tracksByArtistKey[key].orEmpty()
        val effectiveId = followed.browseId?.takeIf { it.isNotBlank() } ?: followed.artistId
        val accent = COLLECTION_ACCENT_HEXES[idx % COLLECTION_ACCENT_HEXES.size]
        val cover = followed.thumbnailUrl
            ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
        val summaryGenre = if (matchedTracks.isNotEmpty()) {
            "${matchedTracks.size} ${if (matchedTracks.size == 1) "canción" else "canciones"} · Siguiendo"
        } else {
            "Siguiendo"
        }
        seenLocalArtists[key] = CollectionArtistSummary(
            id = effectiveId,
            name = followed.name,
            genre = summaryGenre,
            avatarUrl = cover,
            accentHex = accent,
            tracks = matchedTracks,
            homeArtist = HomeArtistItem(
                id = effectiveId,
                name = followed.name,
                genre = summaryGenre,
                avatarUrl = cover,
                accentHex = accent
            )
        )
    }

    val rawLocalArtists = seenLocalArtists.values
        .sortedWith(
            compareByDescending<CollectionArtistSummary> { it.tracks.size }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    val localArtists = if (removedArtistKeys.isEmpty()) {
        rawLocalArtists
    } else {
        rawLocalArtists.filterNot { artist ->
            buildCollectionArtistRemovalKeys(artist).any { it in removedArtistKeys }
        }
    }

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
        .filter { it.isLocal && it.title.isNotBlank() && buildCollectionHistoryRemovalKey(it.id) !in removedSongIds }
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
