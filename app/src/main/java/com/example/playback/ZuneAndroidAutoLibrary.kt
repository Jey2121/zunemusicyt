package com.example.playback

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import com.example.R
import com.example.data.local.database.ZuneDatabase
import com.example.data.local.preferences.ZunePreferencesDataStore
import com.example.data.repository.HybridMusicRepository
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodMoment
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.Track
import com.example.playback.TrackMediaMapper.toMediaItem
import com.example.data.cache.BoundedLruCache
import kotlinx.coroutines.flow.first
import java.util.Locale

/**
 * Proveedor modular del árbol de navegación y búsqueda nativa de **Android Auto** para Media3
 * (`MediaLibraryService`), exponiendo exactamente 4 pestañas raíz con íconos vectoriales y
 * estilos `CONTENT_STYLE`:
 *
 * 1. `root_music` ("Music"): "Escuchado recientemente" (cuadrícula compacta) + "Más escuchadas" (cuadrícula).
 * 2. `root_moments` ("Momentos"): Categorías y playlists de momentos en cuadrícula (o momentos offline).
 * 3. `root_collection` ("Colección"): Playlists guardadas (`accountKey = "shared"`) en cuadrícula +
 *    canciones favoritas con corazón en formato lista.
 * 4. `root_local` ("Local"): Playlists y canciones descargadas/locales en formato lista con prioridad
 *    de reproducción sin conexión (offline).
 *
 * Respeta estrictamente la separación Online/Offline y el almacenamiento local `accountKey = "shared"`.
 */
@OptIn(UnstableApi::class)
internal class ZuneAndroidAutoLibrary(
    private val context: Context,
    private val repository: HybridMusicRepository,
    private val preferencesDataStore: ZunePreferencesDataStore,
    private val playbackCache: ZunePlaybackCache
) {
    private val knownTracksById = BoundedLruCache<String, Track>(MAX_KNOWN_TRACKS)
    private val cachedSearchResults = BoundedLruCache<String, List<MediaItem>>(MAX_SEARCH_CACHE)
    private val cachedMoodsById = BoundedLruCache<String, MoodMoment>(MAX_MOODS_CACHE)
    private val cachedMoodPlaylistsByBrowseId = BoundedLruCache<String, MoodPlaylistItem>(MAX_MOOD_PLAYLISTS_CACHE)
    private val cachedOfflineMomentTracks = BoundedLruCache<String, List<Track>>(MAX_OFFLINE_MOMENT_CACHE)

    @Volatile
    private var cachedMoodList: List<MoodMoment> = emptyList()

    fun trimMemory(aggressive: Boolean = false) {
        if (aggressive) {
            knownTracksById.clear()
            cachedSearchResults.clear()
            cachedMoodsById.clear()
            cachedMoodPlaylistsByBrowseId.clear()
            cachedOfflineMomentTracks.clear()
            cachedMoodList = emptyList()
        } else {
            knownTracksById.trimToSize(MAX_KNOWN_TRACKS / 2)
            cachedSearchResults.trimToSize(MAX_SEARCH_CACHE / 2)
        }
    }

    fun buildLibraryRoot(): Pair<MediaItem, LibraryParams> {
        val rootExtras = Bundle().apply {
            putBoolean(EXTRA_CONTENT_STYLE_SUPPORTED, true)
            putBoolean(EXTRA_SEARCH_SUPPORTED, true)
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
        }

        val rootItem = TrackMediaMapper.buildBrowsableFolder(
            mediaId = NODE_ROOT,
            title = context.getString(R.string.app_name),
            subtitle = context.getString(R.string.auto_tab_music_subtitle),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        )

        val params = LibraryParams.Builder()
            .setExtras(rootExtras)
            .build()

        return rootItem to params
    }

    /**
     * Exposición exacta de las 4 pestañas raíz de Android Auto con íconos vectoriales y
     * sugerencias de estilo (`GRID` / `LIST`).
     */
    fun buildRootTabs(): List<MediaItem> = listOf(
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = ROOT_MUSIC,
            title = context.getString(R.string.auto_tab_music),
            subtitle = context.getString(R.string.auto_tab_music_subtitle),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            artworkUri = drawableUri(R.drawable.ic_auto_tab_music),
            browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
        ),
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = ROOT_MOMENTS,
            title = context.getString(R.string.auto_tab_moments),
            subtitle = context.getString(R.string.auto_tab_moments_subtitle),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_GENRES,
            artworkUri = drawableUri(R.drawable.ic_auto_tab_moments),
            browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
        ),
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = ROOT_COLLECTION,
            title = context.getString(R.string.auto_tab_collection),
            subtitle = context.getString(R.string.auto_tab_collection_subtitle),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
            artworkUri = drawableUri(R.drawable.ic_auto_tab_collection),
            browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        ),
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = ROOT_LOCAL,
            title = context.getString(R.string.auto_tab_local),
            subtitle = context.getString(R.string.auto_tab_local_subtitle),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS,
            artworkUri = drawableUri(R.drawable.ic_auto_tab_local),
            browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
            playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        )
    )

    suspend fun getChildren(parentId: String): List<MediaItem> = when {
        parentId == NODE_ROOT -> buildRootTabs()
        parentId == ROOT_MUSIC -> loadMusicTabChildren()
        parentId == ROOT_MOMENTS -> loadMomentsTabChildren()
        parentId == ROOT_COLLECTION -> loadCollectionTabChildren()
        parentId == ROOT_LOCAL -> loadLocalTabChildren()
        parentId.startsWith(NODE_MOMENT_CATEGORY_PREFIX) -> {
            val moodId = parentId.removePrefix(NODE_MOMENT_CATEGORY_PREFIX)
            loadMomentCategoryChildren(moodId)
        }
        parentId.startsWith(NODE_MOMENT_PLAYLIST_PREFIX) -> {
            val browseId = parentId.removePrefix(NODE_MOMENT_PLAYLIST_PREFIX)
            loadMomentPlaylistTracks(browseId)
        }
        parentId.startsWith(NODE_OFFLINE_MOMENT_PREFIX) -> {
            val momentKey = parentId.removePrefix(NODE_OFFLINE_MOMENT_PREFIX)
            loadOfflineMomentTracks(momentKey)
        }
        parentId.startsWith(NODE_SHARED_PLAYLIST_PREFIX) -> {
            val playlistId = parentId.removePrefix(NODE_SHARED_PLAYLIST_PREFIX).toLongOrNull()
            loadSharedPlaylistTracks(playlistId, offlineOnly = false)
        }
        parentId.startsWith(NODE_LOCAL_PLAYLIST_PREFIX) -> {
            val playlistId = parentId.removePrefix(NODE_LOCAL_PLAYLIST_PREFIX).toLongOrNull()
            loadSharedPlaylistTracks(playlistId, offlineOnly = true)
        }
        else -> emptyList()
    }

    /**
     * Pestaña **Music** (`root_music`):
     * - Grupo 1: "Escuchado recientemente" (cuadrícula compacta de acceso rápido)
     * - Grupo 2: "Más escuchadas" (tarjetas de carátulas)
     */
    private suspend fun loadMusicTabChildren(): List<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val isOfflineMode = prefs.isOfflineMode
        val downloadedMap = loadDownloadedTrackLookup()
        val qualityBadge = context.getString(R.string.auto_quality_badge)

        val snapshot = runCatching { repository.loadHomeFeedSnapshot() }.getOrNull()
        val dbRecent = repository.getRecentlyPlayedOnce(limit = 30)
        val rawRecent = (playbackCache.recentTracks.value + dbRecent + snapshot?.recentlyPlayed.orEmpty())
            .distinctBy { it.id }

        val recentTracks = if (isOfflineMode) {
            val offlinePool = loadOfflineTracksOnly()
            rawRecent
                .mapNotNull { resolveOfflinePreferredOrNull(it, downloadedMap) }
                .ifEmpty { offlinePool.take(12) }
                .take(12)
        } else {
            rawRecent
                .filter { it.isRemote }
                .map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }
                .ifEmpty {
                    snapshot?.onlineRecommendations.orEmpty()
                        .filter { it.isRemote }
                        .map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }
                }
                .take(12)
        }

        val rawMostPlayed = snapshot?.mostPlayedTracks.orEmpty()
        val mostPlayedTracks = if (isOfflineMode) {
            val offlinePool = loadOfflineTracksOnly()
            rawMostPlayed
                .mapNotNull { resolveOfflinePreferredOrNull(it, downloadedMap) }
                .ifEmpty { offlinePool.drop(recentTracks.size.coerceAtMost(offlinePool.size)).ifEmpty { offlinePool } }
                .distinctBy { it.id }
                .take(16)
        } else {
            rawMostPlayed
                .filter { it.isRemote }
                .map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }
                .ifEmpty {
                    val favorites = repository.getFavoriteTracksOnce().filter { it.isRemote }
                    (favorites + snapshot?.onlineRecommendations.orEmpty().filter { it.isRemote })
                        .distinctBy { it.id }
                        .map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }
                }
                .take(16)
        }

        val recentGroupTitle = context.getString(R.string.auto_group_recently_played)
        val mostPlayedGroupTitle = context.getString(R.string.auto_group_most_played)

        val items = mutableListOf<MediaItem>()
        recentTracks.forEach { track ->
            registerKnownTrack(track)
            items += track.toMediaItem(
                resolvedUri = track.localFileUriOrNull(),
                groupTitle = recentGroupTitle,
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                qualityBadge = qualityBadge
            )
        }
        mostPlayedTracks.forEach { track ->
            registerKnownTrack(track)
            items += track.toMediaItem(
                resolvedUri = track.localFileUriOrNull(),
                groupTitle = mostPlayedGroupTitle,
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                qualityBadge = qualityBadge
            )
        }
        return items
    }

    /**
     * Pestaña **Momentos** (`root_moments`):
     * - En modo Online: categorías y playlists de momentos en cuadrícula desde YouTube Music.
     * - En modo Offline: momentos locales sin red (Más escuchadas sin conexión y artistas en dispositivo).
     */
    private suspend fun loadMomentsTabChildren(): List<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        if (prefs.isOfflineMode) {
            return buildOfflineMomentFolders()
        }

        val moods = cachedMoodList.ifEmpty {
            repository.fetchYouTubeMoodCategories()
                .getOrDefault(emptyList())
                .also { fetched ->
                    if (fetched.isNotEmpty()) {
                        cachedMoodList = fetched
                        fetched.forEach { cachedMoodsById[it.id] = it }
                    }
                }
        }

        if (moods.isEmpty()) {
            return buildOfflineMomentFolders()
        }

        val tabIcon = drawableUri(R.drawable.ic_auto_tab_moments)
        return moods.take(24).map { mood ->
            cachedMoodsById[mood.id] = mood
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$NODE_MOMENT_CATEGORY_PREFIX${mood.id}",
                title = mood.title,
                subtitle = mood.sectionTitle.ifBlank { context.getString(R.string.auto_tab_moments) },
                mediaType = MediaMetadata.MEDIA_TYPE_GENRE,
                artworkUri = tabIcon,
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }
    }

    private suspend fun loadMomentCategoryChildren(moodId: String): List<MediaItem> {
        val mood = cachedMoodsById[moodId]
            ?: cachedMoodList.firstOrNull { it.id == moodId }
            ?: return emptyList()

        val downloadedMap = loadDownloadedTrackLookup()
        val qualityBadge = context.getString(R.string.auto_quality_badge)

        val categoryContent = repository.fetchMoodCategoryPlaylists(mood).getOrNull()
        val playlists = categoryContent?.sections
            ?.flatMap { section ->
                section.playlists.map { playlist ->
                    section.title.ifBlank { mood.title } to playlist
                }
            }
            .orEmpty()

        if (playlists.isNotEmpty()) {
            return playlists.take(24).map { (sectionTitle, playlist) ->
                cachedMoodPlaylistsByBrowseId[playlist.browseId] = playlist
                TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$NODE_MOMENT_PLAYLIST_PREFIX${playlist.browseId}",
                    title = playlist.title,
                    subtitle = playlist.subtitle.ifBlank { sectionTitle },
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = playlist.artworkUri ?: drawableUri(R.drawable.ic_auto_tab_moments),
                    groupTitle = sectionTitle,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        }

        val fallbackTracks = repository.searchMoodTracks(mood, limit = 18)
            .getOrDefault(emptyList())
            .map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }
        return fallbackTracks.map { track ->
            registerKnownTrack(track)
            track.toMediaItem(
                resolvedUri = track.localFileUriOrNull(),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                qualityBadge = qualityBadge
            )
        }
    }

    private suspend fun loadMomentPlaylistTracks(browseId: String): List<MediaItem> {
        val playlist = cachedMoodPlaylistsByBrowseId[browseId]
            ?: MoodPlaylistItem(browseId = browseId, title = context.getString(R.string.auto_tab_moments))
        val downloadedMap = loadDownloadedTrackLookup()
        val qualityBadge = context.getString(R.string.auto_quality_badge)

        val tracks = repository.fetchCuratedPlaylistDetail(playlist, maxTracks = 40)
            .getOrNull()
            ?.tracks
            .orEmpty()
            .map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }

        return tracks.map { track ->
            registerKnownTrack(track)
            track.toMediaItem(
                resolvedUri = track.localFileUriOrNull(),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                qualityBadge = qualityBadge
            )
        }
    }

    private suspend fun buildOfflineMomentFolders(): List<MediaItem> {
        val offlineTracks = loadOfflineTracksOnly()
        if (offlineTracks.isEmpty()) return emptyList()

        val folders = mutableListOf<MediaItem>()
        val topKey = "top_offline"
        cachedOfflineMomentTracks[topKey] = offlineTracks.take(25)
        folders += TrackMediaMapper.buildBrowsableFolder(
            mediaId = "$NODE_OFFLINE_MOMENT_PREFIX$topKey",
            title = context.getString(R.string.moments_offline_most_played_title),
            subtitle = "${offlineTracks.size} canciones",
            mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
            artworkUri = offlineTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                ?: drawableUri(R.drawable.ic_auto_tab_local),
            playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
            singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
        )

        val artistGroups = offlineTracks
            .filter { it.artist.isNotBlank() && !it.artist.equals("Artista desconocido", ignoreCase = true) }
            .groupBy { it.artist.trim() }
            .entries
            .sortedByDescending { it.value.size }
            .take(10)

        artistGroups.forEach { (artistName, artistTracks) ->
            val key = "artist_${artistName.lowercase(Locale.ROOT).hashCode()}"
            cachedOfflineMomentTracks[key] = artistTracks
            folders += TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$NODE_OFFLINE_MOMENT_PREFIX$key",
                title = artistName,
                subtitle = "${artistTracks.size} canciones sin conexión",
                mediaType = MediaMetadata.MEDIA_TYPE_ARTIST,
                artworkUri = artistTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                    ?: drawableUri(R.drawable.ic_auto_tab_local),
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }

        return folders
    }

    private suspend fun loadOfflineMomentTracks(momentKey: String): List<MediaItem> {
        val tracks = cachedOfflineMomentTracks[momentKey] ?: loadOfflineTracksOnly().take(25)
        val qualityBadge = context.getString(R.string.auto_quality_badge)
        return tracks.map { track ->
            registerKnownTrack(track)
            track.toMediaItem(
                resolvedUri = track.localFileUriOrNull(),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                qualityBadge = qualityBadge
            )
        }
    }

    /**
     * Pestaña **Colección** (`root_collection`):
     * - Playlists guardadas en biblioteca (`accountKey = "shared"`) en cuadrícula (`GRID`).
     * - Canciones favoritas (con corazón `♥`) en formato lista (`LIST`).
     */
    private suspend fun loadCollectionTabChildren(): List<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val isOfflineMode = prefs.isOfflineMode
        val downloadedMap = loadDownloadedTrackLookup()
        val qualityBadge = context.getString(R.string.auto_quality_badge)

        val sharedPlaylists = repository.getPlaylistsOnce(ZuneDatabase.SHARED_ACCOUNT_KEY)
        val visiblePlaylists = if (isOfflineMode) {
            sharedPlaylists.filter { playlist ->
                playlist.tracks.any { resolveOfflinePreferredOrNull(it, downloadedMap) != null }
            }
        } else {
            sharedPlaylists
        }

        val playlistsGroupTitle = context.getString(R.string.auto_group_saved_playlists)
        val favoritesGroupTitle = context.getString(R.string.auto_group_favorites)
        val items = mutableListOf<MediaItem>()

        visiblePlaylists.forEach { playlist ->
            val trackCount = if (isOfflineMode) {
                playlist.tracks.count { resolveOfflinePreferredOrNull(it, downloadedMap) != null }
            } else {
                playlist.trackCount
            }
            items += TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$NODE_SHARED_PLAYLIST_PREFIX${playlist.id}",
                title = playlist.name,
                subtitle = "$trackCount canciones",
                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = playlist.coverUris.firstOrNull()
                    ?: drawableUri(R.drawable.ic_auto_tab_collection),
                groupTitle = playlistsGroupTitle,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }

        val rawFavorites = repository.getFavoriteTracksOnce()
        val favoriteTracks = if (isOfflineMode) {
            rawFavorites.mapNotNull { resolveOfflinePreferredOrNull(it, downloadedMap) }
        } else {
            rawFavorites.map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }
        }

        favoriteTracks.forEach { track ->
            registerKnownTrack(track)
            items += track.toMediaItem(
                resolvedUri = track.localFileUriOrNull(),
                groupTitle = favoritesGroupTitle,
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                subtitleOverride = "♥ ${track.artist} · $qualityBadge",
                qualityBadge = qualityBadge
            )
        }

        return items
    }

    /**
     * Pestaña **Local** (`root_local`):
     * Muestra playlists y canciones descargadas/locales en formato lista (`LIST`) con prioridad
     * absoluta de reproducción sin conexión (offline).
     */
    private suspend fun loadLocalTabChildren(): List<MediaItem> {
        val downloadedEntries = repository.getDownloadedYouTubeTracksOnce()
        val downloadedTracks = downloadedEntries.map { it.track }
        val downloadedMap = buildDownloadedLookup(downloadedTracks)
        val deviceTracks = runCatching { repository.scanDeviceTracks() }.getOrDefault(emptyList())
        val sharedPlaylists = repository.getPlaylistsOnce(ZuneDatabase.SHARED_ACCOUNT_KEY)
        val qualityBadge = context.getString(R.string.auto_quality_badge)

        val offlinePlaylistsGroup = context.getString(R.string.auto_group_offline_playlists)
        val downloadsGroup = context.getString(R.string.auto_group_downloaded_tracks)
        val deviceGroup = context.getString(R.string.auto_group_device_tracks)

        val items = mutableListOf<MediaItem>()

        // 1. Playlists descargadas / disponibles sin conexión
        sharedPlaylists.forEach { playlist ->
            val offlineReadyTracks = playlist.tracks.mapNotNull { track ->
                resolveOfflinePreferredOrNull(track, downloadedMap)
            }
            if (offlineReadyTracks.isNotEmpty()) {
                items += TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$NODE_LOCAL_PLAYLIST_PREFIX${playlist.id}",
                    title = playlist.name,
                    subtitle = "${offlineReadyTracks.size} sin conexión",
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = playlist.coverUris.firstOrNull()
                        ?: offlineReadyTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                        ?: drawableUri(R.drawable.ic_auto_tab_local),
                    groupTitle = offlinePlaylistsGroup,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
            }
        }

        // 2. Canciones descargadas (prioridad offline)
        val seenIds = HashSet<String>(downloadedTracks.size + deviceTracks.size)
        downloadedTracks.forEach { track ->
            if (seenIds.add(track.id)) {
                registerKnownTrack(track)
                items += track.toMediaItem(
                    resolvedUri = track.mediaUri,
                    groupTitle = downloadsGroup,
                    contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    qualityBadge = qualityBadge
                )
            }
        }

        // 3. Música almacenada en el dispositivo
        deviceTracks.forEach { track ->
            if (seenIds.add(track.id)) {
                registerKnownTrack(track)
                items += track.toMediaItem(
                    resolvedUri = track.mediaUri,
                    groupTitle = deviceGroup,
                    contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    qualityBadge = qualityBadge
                )
            }
        }

        return items
    }

    private suspend fun loadSharedPlaylistTracks(
        playlistId: Long?,
        offlineOnly: Boolean
    ): List<MediaItem> {
        if (playlistId == null) return emptyList()
        val prefs = preferencesDataStore.preferencesFlow.first()
        val enforceOffline = offlineOnly || prefs.isOfflineMode
        val downloadedMap = loadDownloadedTrackLookup()
        val qualityBadge = context.getString(R.string.auto_quality_badge)

        val playlist: HybridPlaylist = repository.getPlaylistsOnce(ZuneDatabase.SHARED_ACCOUNT_KEY)
            .firstOrNull { it.id == playlistId }
            ?: return emptyList()

        val resolvedTracks = if (enforceOffline) {
            playlist.tracks.mapNotNull { resolveOfflinePreferredOrNull(it, downloadedMap) }
        } else {
            playlist.tracks.map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }
        }

        return resolvedTracks.map { track ->
            registerKnownTrack(track)
            track.toMediaItem(
                resolvedUri = track.localFileUriOrNull(),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                qualityBadge = qualityBadge
            )
        }
    }

    /**
     * Búsqueda nativa de Android Auto (lupa y dictado por voz):
     * - Prioriza pistas locales/descargadas y coincidencias en biblioteca (`accountKey = "shared"`).
     * - En modo Online, consulta además YouTube Music vía `HybridMusicRepository`.
     * - En modo Offline, permanece 100 % local sin tráfico de red.
     */
    suspend fun search(query: String): List<MediaItem> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            cachedSearchResults[""] = emptyList()
            return emptyList()
        }

        val prefs = preferencesDataStore.preferencesFlow.first()
        val downloadedMap = loadDownloadedTrackLookup()
        val qualityBadge = context.getString(R.string.auto_quality_badge)

        val offlineTracks = loadOfflineTracksOnly()
        val sharedPlaylistTracks = repository.getPlaylistsOnce(ZuneDatabase.SHARED_ACCOUNT_KEY)
            .flatMap { it.tracks }
            .let { tracks ->
                if (prefs.isOfflineMode) {
                    tracks.mapNotNull { resolveOfflinePreferredOrNull(it, downloadedMap) }
                } else {
                    tracks.map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }
                }
            }

        val localAndSavedMatches = (offlineTracks + sharedPlaylistTracks)
            .distinctBy { it.id }
            .filter { track ->
                track.title.contains(cleanQuery, ignoreCase = true) ||
                    track.artist.contains(cleanQuery, ignoreCase = true) ||
                    track.album.contains(cleanQuery, ignoreCase = true)
            }

        val remoteMatches = if (!prefs.isOfflineMode) {
            repository.searchYouTubeTracks(cleanQuery, limit = 18)
                .getOrDefault(emptyList())
                .map { upgradeWithLocalDownloadIfAvailable(it, downloadedMap) }
        } else {
            emptyList()
        }

        val combined = (localAndSavedMatches + remoteMatches)
            .distinctBy { it.id }
            .map { track ->
                registerKnownTrack(track)
                track.toMediaItem(
                    resolvedUri = track.localFileUriOrNull(),
                    contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    qualityBadge = qualityBadge
                )
            }

        cachedSearchResults[cleanQuery.lowercase(Locale.ROOT)] = combined
        return combined
    }

    fun getCachedSearchResults(query: String): List<MediaItem> {
        return cachedSearchResults[query.trim().lowercase(Locale.ROOT)].orEmpty()
    }

    suspend fun findTrackByMediaId(mediaId: String, activeQueueTracks: List<Track>): Track? {
        knownTracksById[mediaId]?.let { return it }
        activeQueueTracks.firstOrNull { it.id == mediaId }?.let { return it }
        playbackCache.recentTracks.value.firstOrNull { it.id == mediaId }?.let { return it }
        return loadOfflineTracksOnly().firstOrNull { it.id == mediaId }
    }

    fun getKnownTrackSync(mediaId: String): Track? = knownTracksById[mediaId]

    suspend fun loadOfflineTracksOnly(): List<Track> {
        val downloaded = repository.getDownloadedYouTubeTracksOnce().map { it.track }
        val device = runCatching { repository.scanDeviceTracks() }.getOrDefault(emptyList())
        return (downloaded + device).distinctBy { it.id }
    }

    private suspend fun loadDownloadedTrackLookup(): DownloadedLookup {
        val downloaded = repository.getDownloadedYouTubeTracksOnce().map { it.track }
        return buildDownloadedLookup(downloaded)
    }

    private fun buildDownloadedLookup(downloadedTracks: List<Track>): DownloadedLookup {
        val byId = HashMap<String, Track>(downloadedTracks.size)
        val byVideoId = HashMap<String, Track>(downloadedTracks.size)
        downloadedTracks.forEach { track ->
            byId[track.id] = track
            track.videoId?.takeIf { it.isNotBlank() }?.let { vid ->
                byVideoId[vid] = track
            }
        }
        return DownloadedLookup(byId = byId, byVideoId = byVideoId)
    }

    private fun upgradeWithLocalDownloadIfAvailable(
        track: Track,
        lookup: DownloadedLookup
    ): Track {
        if (track.isLocal && track.mediaUri.isNotBlank()) return track
        val localDownload = lookup.byId[track.id]
            ?: track.videoId?.let { lookup.byVideoId[it] }
            ?: return track
        return localDownload.copy(
            isFavorite = track.isFavorite || localDownload.isFavorite
        )
    }

    private fun resolveOfflinePreferredOrNull(
        track: Track,
        lookup: DownloadedLookup
    ): Track? {
        if (track.isLocal && track.mediaUri.isNotBlank()) return track
        val localDownload = lookup.byId[track.id]
            ?: track.videoId?.let { lookup.byVideoId[it] }
            ?: return null
        return localDownload.copy(
            isFavorite = track.isFavorite || localDownload.isFavorite
        )
    }

    private fun Track.localFileUriOrNull(): String? {
        return mediaUri.takeIf { isLocal && it.isNotBlank() }
    }

    private fun registerKnownTrack(track: Track) {
        knownTracksById[track.id] = track
    }

    private fun drawableUri(@DrawableRes resId: Int): String {
        return Uri.Builder()
            .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
            .authority(context.packageName)
            .appendPath(context.resources.getResourceTypeName(resId))
            .appendPath(context.resources.getResourceEntryName(resId))
            .build()
            .toString()
    }

    private data class DownloadedLookup(
        val byId: Map<String, Track>,
        val byVideoId: Map<String, Track>
    )

    companion object {
        const val NODE_ROOT = "zune_root"
        const val ROOT_MUSIC = "root_music"
        const val ROOT_MOMENTS = "root_moments"
        const val ROOT_COLLECTION = "root_collection"
        const val ROOT_LOCAL = "root_local"

        const val NODE_MOMENT_CATEGORY_PREFIX = "moment_cat:"
        const val NODE_MOMENT_PLAYLIST_PREFIX = "moment_pl:"
        const val NODE_OFFLINE_MOMENT_PREFIX = "offline_moment:"
        const val NODE_SHARED_PLAYLIST_PREFIX = "shared_playlist:"
        const val NODE_LOCAL_PLAYLIST_PREFIX = "local_playlist:"

        private const val EXTRA_CONTENT_STYLE_SUPPORTED =
            "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val EXTRA_SEARCH_SUPPORTED =
            "android.media.browse.SEARCH_SUPPORTED"
        private const val MAX_KNOWN_TRACKS = 300
        private const val MAX_SEARCH_CACHE = 16
        private const val MAX_MOODS_CACHE = 48
        private const val MAX_MOOD_PLAYLISTS_CACHE = 64
        private const val MAX_OFFLINE_MOMENT_CACHE = 24
    }
}
