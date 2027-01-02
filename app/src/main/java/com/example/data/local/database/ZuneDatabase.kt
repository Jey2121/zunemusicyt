package com.example.data.local.database

import androidx.compose.runtime.Immutable
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Entidad Room para playlists híbridas creadas por el usuario y playlists guardadas localmente.
 */
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val accountKey: String = "local",
    val coverArtworkUri: String? = null,
    val sourceBrowseId: String? = null,
    val isSyncedWithAccount: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

/**
 * Pista perteneciente a una playlist híbrida (puede provenir de MediaStore local o YouTube Music).
 */
@Entity(
    tableName = "playlist_tracks",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["playlistId"]),
        Index(value = ["playlistId", "trackId"], unique = true)
    ]
)
data class PlaylistTrackEntity(
    @PrimaryKey(autoGenerate = true) val entryId: Long = 0L,
    val playlistId: Long,
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val source: String,
    val mediaUri: String,
    val artworkUri: String? = null,
    val videoId: String? = null,
    val mimeType: String? = null,
    val audioFormat: String = "UNKNOWN",
    val bitrateKbps: Int? = null,
    val positionIndex: Int = 0,
    val addedAtEpochMs: Long = System.currentTimeMillis()
)

/**
 * Relación 1-a-N entre una playlist y sus pistas ordenadas.
 */
data class PlaylistWithTracks(
    @Embedded val playlist: PlaylistEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "playlistId"
    )
    val tracks: List<PlaylistTrackEntity>
)

/**
 * Entidad Room para pistas descargadas offline desde YouTube Music, visibles en la pestaña Local.
 */
@Entity(tableName = "downloaded_tracks")
data class DownloadedTrackEntity(
    @PrimaryKey val trackId: String,
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val localFilePath: String,
    val artworkUri: String? = null,
    val mimeType: String? = null,
    val audioFormat: String = "OPUS",
    val bitrateKbps: Int? = null,
    val sizeBytes: Long? = null,
    val downloadedAtEpochMs: Long = System.currentTimeMillis()
)

@Dao
interface PlaylistDao {
    @Transaction
    @Query("SELECT * FROM playlists WHERE accountKey = :accountKey OR accountKey = 'shared' ORDER BY updatedAtEpochMs DESC")
    fun observePlaylistsForAccount(accountKey: String): Flow<List<PlaylistWithTracks>>

    @Transaction
    @Query("SELECT * FROM playlists WHERE accountKey = :accountKey ORDER BY updatedAtEpochMs DESC")
    suspend fun getPlaylistsForAccountOnce(accountKey: String): List<PlaylistWithTracks>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query(
        "UPDATE playlists SET coverArtworkUri = COALESCE(:coverUri, coverArtworkUri), " +
            "updatedAtEpochMs = :updatedAt WHERE id = :playlistId"
    )
    suspend fun updatePlaylistMeta(playlistId: Long, coverUri: String?, updatedAt: Long)

    @Query(
        "UPDATE playlists SET name = :name, description = :description, " +
            "coverArtworkUri = COALESCE(:coverUri, coverArtworkUri), " +
            "isSyncedWithAccount = :isSyncedWithAccount, updatedAtEpochMs = :updatedAt " +
            "WHERE id = :playlistId"
    )
    suspend fun updatePlaylistDetails(
        playlistId: Long,
        name: String,
        description: String,
        coverUri: String?,
        isSyncedWithAccount: Boolean,
        updatedAt: Long
    )

    @Transaction
    @Query("SELECT * FROM playlists WHERE sourceBrowseId = :sourceBrowseId LIMIT 1")
    suspend fun getBySourceBrowseId(sourceBrowseId: String): PlaylistWithTracks?

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylistById(playlistId: Long)

    @Query("DELETE FROM playlists WHERE sourceBrowseId = :sourceBrowseId")
    suspend fun deleteBySourceBrowseId(sourceBrowseId: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrack(entry: PlaylistTrackEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTracks(entries: List<PlaylistTrackEntity>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun deleteTracksForPlaylist(playlistId: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String)

    @Query("SELECT COALESCE(MAX(positionIndex), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getNextPositionIndex(playlistId: Long): Int

    @Query("UPDATE playlist_tracks SET videoId = :videoId WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun updateTrackVideoId(playlistId: Long, trackId: String, videoId: String)

    @Query("UPDATE playlist_tracks SET videoId = :videoId WHERE trackId = :trackId AND (videoId IS NULL OR videoId = '')")
    suspend fun backfillMissingTrackVideoId(trackId: String, videoId: String)

    @Query(
        "UPDATE playlist_tracks SET videoId = NULL " +
            "WHERE trackId = :trackId AND (trackId LIKE 'dz:%' OR trackId LIKE 'sp\\_%' ESCAPE '\\')"
    )
    suspend fun clearCatalogTrackVideoId(trackId: String)

    @Transaction
    @Query(
        "SELECT * FROM playlists WHERE sourceBrowseId LIKE 'dz\\_%' ESCAPE '\\' " +
            "OR id IN (SELECT DISTINCT playlistId FROM playlist_tracks WHERE trackId LIKE 'dz:%')"
    )
    suspend fun getLegacyCatalogPlaylistsOnce(): List<PlaylistWithTracks>

    @Transaction
    @Query(
        "SELECT * FROM playlists WHERE sourceBrowseId LIKE 'sp\\_playlist:%' ESCAPE '\\' " +
            "AND id IN (" +
            "SELECT DISTINCT playlistId FROM playlist_tracks " +
            "WHERE trackId LIKE 'sp\\_%' ESCAPE '\\' AND (videoId IS NULL OR videoId = '')" +
            ") ORDER BY updatedAtEpochMs DESC LIMIT 5"
    )
    suspend fun getSpotifyPlaylistsWithMissingVideoIdOnce(): List<PlaylistWithTracks>

    @Transaction
    @Query(
        "SELECT * FROM playlists WHERE sourceBrowseId LIKE 'sp\\_playlist:%' ESCAPE '\\' " +
            "AND id IN (" +
            "SELECT DISTINCT playlistId FROM playlist_tracks " +
            "WHERE trackId LIKE 'sp\\_%' ESCAPE '\\' " +
            "AND (videoId IS NULL OR videoId = '' OR artworkUri IS NULL OR artworkUri = '')" +
            ") ORDER BY updatedAtEpochMs DESC LIMIT 5"
    )
    suspend fun getSpotifyPlaylistsNeedingEnrichmentOnce(): List<PlaylistWithTracks>

    @Query("SELECT * FROM playlist_tracks WHERE trackId = :trackId")
    suspend fun getEntriesByTrackId(trackId: String): List<PlaylistTrackEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId)")
    suspend fun hasTrackInPlaylist(playlistId: Long, trackId: String): Boolean

    @Query("DELETE FROM playlist_tracks WHERE entryId = :entryId")
    suspend fun deleteEntryById(entryId: Long)

    @Transaction
    suspend fun migrateTrackIdToYouTube(
        oldTrackId: String,
        newTrackId: String,
        videoId: String,
        album: String,
        durationMs: Long,
        artworkUri: String?
    ): Int {
        if (oldTrackId == newTrackId || videoId.isBlank()) return 0
        val entries = getEntriesByTrackId(oldTrackId)
        var migratedCount = 0
        for (entry in entries) {
            val alreadyPresent = hasTrackInPlaylist(entry.playlistId, newTrackId)
            if (!alreadyPresent) {
                val safeAlbum = album.takeIf { it.isNotBlank() } ?: entry.album
                val safeDuration = if (durationMs > 0L) durationMs else entry.durationMs
                val safeArtwork = artworkUri?.takeIf { it.isNotBlank() } ?: entry.artworkUri
                val insertedId = insertPlaylistTrack(
                    entry.copy(
                        entryId = 0L,
                        trackId = newTrackId,
                        title = entry.title,
                        artist = entry.artist,
                        album = safeAlbum,
                        durationMs = safeDuration,
                        source = "YOUTUBE_MUSIC",
                        mediaUri = "zune-ytm://$videoId",
                        artworkUri = safeArtwork,
                        videoId = videoId
                    )
                )
                if (insertedId <= 0L && !hasTrackInPlaylist(entry.playlistId, newTrackId)) {
                    continue
                }
            }
            deleteEntryById(entry.entryId)
            migratedCount++
        }
        return migratedCount
    }

    @Query(
        "UPDATE playlist_tracks SET " +
            "album = :album, " +
            "durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END, " +
            "artworkUri = CASE WHEN (:artworkUri IS NOT NULL AND :artworkUri != '') THEN :artworkUri ELSE artworkUri END, " +
            "videoId = CASE WHEN (:videoId IS NOT NULL AND :videoId != '') THEN :videoId ELSE videoId END " +
            "WHERE trackId = :trackId"
    )
    suspend fun updateTrackMetadataInPlace(
        trackId: String,
        album: String,
        durationMs: Long,
        artworkUri: String?,
        videoId: String?
    )

    @Query(
        "UPDATE playlist_tracks SET " +
            "title = CASE WHEN :title != '' THEN :title ELSE title END, " +
            "artist = CASE WHEN :artist != '' THEN :artist ELSE artist END, " +
            "album = CASE WHEN :album != '' THEN :album ELSE album END, " +
            "durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END, " +
            "artworkUri = CASE WHEN (:artworkUri IS NOT NULL AND :artworkUri != '') THEN :artworkUri ELSE artworkUri END, " +
            "videoId = CASE WHEN (:videoId IS NOT NULL AND :videoId != '') THEN :videoId ELSE videoId END " +
            "WHERE trackId = :trackId"
    )
    suspend fun updateEnrichedSpotifyTrackMetadata(
        trackId: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        artworkUri: String?,
        videoId: String?
    )

    @Query(
        "UPDATE playlists SET coverArtworkUri = :coverUri, updatedAtEpochMs = :updatedAt " +
            "WHERE id = :playlistId AND (coverArtworkUri IS NULL OR coverArtworkUri = '')"
    )
    suspend fun updatePlaylistCoverIfBlank(playlistId: Long, coverUri: String, updatedAt: Long)

    @Query("SELECT * FROM playlist_tracks WHERE trackId LIKE 'sp\\_%' ESCAPE '\\'")
    suspend fun getAllSpotifyTrackEntriesOnce(): List<PlaylistTrackEntity>

    @Query("UPDATE playlist_tracks SET videoId = NULL WHERE trackId LIKE 'sp\\_%' ESCAPE '\\'")
    suspend fun clearAllSpotifyTrackVideoIds(): Int
}

/**
 * Entidad Room para el historial real de canciones escuchadas recientemente por el usuario.
 */
@Entity(tableName = "recently_played_history")
data class RecentlyPlayedEntity(
    @PrimaryKey val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val source: String,
    val mediaUri: String,
    val artworkUri: String? = null,
    val videoId: String? = null,
    val mimeType: String? = null,
    val audioFormat: String = "UNKNOWN",
    val bitrateKbps: Int? = null,
    val sizeBytes: Long? = null,
    val isFavorite: Boolean = false,
    val playedAtEpochMs: Long = System.currentTimeMillis(),
    val likedAtEpochMs: Long = 0L
)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM recently_played_history WHERE playedAtEpochMs > 0 ORDER BY playedAtEpochMs DESC LIMIT :limit")
    fun observeRecentlyPlayed(limit: Int = 30): Flow<List<RecentlyPlayedEntity>>

    @Query("SELECT * FROM recently_played_history WHERE isFavorite = 1 ORDER BY likedAtEpochMs DESC, playedAtEpochMs DESC")
    fun observeFavoriteTracks(): Flow<List<RecentlyPlayedEntity>>

    @Query("SELECT * FROM recently_played_history WHERE trackId = :trackId LIMIT 1")
    suspend fun getById(trackId: String): RecentlyPlayedEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentlyPlayed(entity: RecentlyPlayedEntity)

    @Query("UPDATE recently_played_history SET isFavorite = :isFavorite, likedAtEpochMs = :likedAtEpochMs WHERE trackId = :trackId")
    suspend fun updateFavorite(
        trackId: String,
        isFavorite: Boolean,
        likedAtEpochMs: Long = if (isFavorite) System.currentTimeMillis() else 0L
    ): Int

    @Query(
        "DELETE FROM recently_played_history WHERE isFavorite = 0 AND trackId NOT IN (" +
            "SELECT trackId FROM recently_played_history WHERE playedAtEpochMs > 0 ORDER BY playedAtEpochMs DESC LIMIT :keepCount" +
            ")"
    )
    suspend fun trimHistory(keepCount: Int = 60)

    @Query("SELECT * FROM recently_played_history WHERE trackId LIKE 'dz:%' ORDER BY isFavorite DESC, playedAtEpochMs DESC")
    suspend fun getLegacyCatalogTracksOnce(): List<RecentlyPlayedEntity>

    @Query("DELETE FROM recently_played_history WHERE trackId = :trackId")
    suspend fun deleteById(trackId: String)

    @Transaction
    suspend fun migrateTrackIdToYouTube(
        oldTrackId: String,
        newTrackId: String,
        videoId: String,
        album: String,
        durationMs: Long,
        artworkUri: String?
    ): Boolean {
        if (oldTrackId == newTrackId || videoId.isBlank()) return false
        val legacy = getById(oldTrackId) ?: return false
        val existingTarget = getById(newTrackId)
        val mergedFavorite = legacy.isFavorite || (existingTarget?.isFavorite == true)
        val mergedLikedAt = maxOf(legacy.likedAtEpochMs, existingTarget?.likedAtEpochMs ?: 0L)
        val mergedPlayedAt = maxOf(legacy.playedAtEpochMs, existingTarget?.playedAtEpochMs ?: 0L)
        val safeAlbum = album.takeIf { it.isNotBlank() }
            ?: existingTarget?.album?.takeIf { it.isNotBlank() }
            ?: legacy.album
        val safeDuration = when {
            durationMs > 0L -> durationMs
            (existingTarget?.durationMs ?: 0L) > 0L -> existingTarget!!.durationMs
            else -> legacy.durationMs
        }
        val safeArtwork = artworkUri?.takeIf { it.isNotBlank() }
            ?: existingTarget?.artworkUri?.takeIf { it.isNotBlank() }
            ?: legacy.artworkUri

        upsertRecentlyPlayed(
            legacy.copy(
                trackId = newTrackId,
                title = legacy.title.ifBlank { existingTarget?.title.orEmpty() },
                artist = legacy.artist.ifBlank { existingTarget?.artist.orEmpty() },
                album = safeAlbum,
                durationMs = safeDuration,
                source = "YOUTUBE_MUSIC",
                mediaUri = "zune-ytm://$videoId",
                artworkUri = safeArtwork,
                videoId = videoId,
                isFavorite = mergedFavorite,
                playedAtEpochMs = mergedPlayedAt,
                likedAtEpochMs = if (mergedFavorite) mergedLikedAt.takeIf { it > 0L } ?: mergedPlayedAt else 0L
            )
        )
        if (getById(newTrackId) != null) {
            deleteById(oldTrackId)
            return true
        }
        return false
    }

    @Query(
        "UPDATE recently_played_history SET " +
            "album = :album, " +
            "durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END, " +
            "artworkUri = CASE WHEN (:artworkUri IS NOT NULL AND :artworkUri != '') THEN :artworkUri ELSE artworkUri END, " +
            "videoId = CASE WHEN (:videoId IS NOT NULL AND :videoId != '') THEN :videoId ELSE videoId END " +
            "WHERE trackId = :trackId"
    )
    suspend fun updateTrackMetadataInPlace(
        trackId: String,
        album: String,
        durationMs: Long,
        artworkUri: String?,
        videoId: String?
    )

    @Query(
        "UPDATE recently_played_history SET " +
            "title = CASE WHEN :title != '' THEN :title ELSE title END, " +
            "artist = CASE WHEN :artist != '' THEN :artist ELSE artist END, " +
            "album = CASE WHEN :album != '' THEN :album ELSE album END, " +
            "durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END, " +
            "artworkUri = CASE WHEN (:artworkUri IS NOT NULL AND :artworkUri != '') THEN :artworkUri ELSE artworkUri END, " +
            "videoId = CASE WHEN (:videoId IS NOT NULL AND :videoId != '') THEN :videoId ELSE videoId END " +
            "WHERE trackId = :trackId"
    )
    suspend fun updateEnrichedSpotifyTrackMetadata(
        trackId: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        artworkUri: String?,
        videoId: String?
    )

    @Query("SELECT * FROM recently_played_history WHERE trackId LIKE 'sp\\_%' ESCAPE '\\'")
    suspend fun getAllSpotifyTracksOnce(): List<RecentlyPlayedEntity>

    @Query("UPDATE recently_played_history SET videoId = NULL WHERE trackId LIKE 'sp\\_%' ESCAPE '\\'")
    suspend fun clearAllSpotifyTrackVideoIds(): Int
}

/**
 * Caché local en Room para letras sincronizadas o planas resueltas por el motor interno de letras.
 */
@Entity(tableName = "lyrics_cache")
data class LyricsCacheEntity(
    @PrimaryKey val trackKey: String,
    val linesJson: String,
    val isSynced: Boolean,
    val isInstrumental: Boolean = false,
    val cachedAtEpochMs: Long = System.currentTimeMillis()
)

@Dao
interface LyricsCacheDao {
    @Query("SELECT * FROM lyrics_cache WHERE trackKey = :trackKey LIMIT 1")
    suspend fun getByTrackKey(trackKey: String): LyricsCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LyricsCacheEntity)

    @Query("DELETE FROM lyrics_cache WHERE trackKey = :trackKey")
    suspend fun deleteByTrackKey(trackKey: String)
}

@Dao
interface DownloadedTrackDao {
    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAtEpochMs DESC")
    fun observeDownloadedTracks(): Flow<List<DownloadedTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownloadedTrack(entity: DownloadedTrackEntity)

    @Query("SELECT * FROM downloaded_tracks WHERE trackId = :trackId LIMIT 1")
    suspend fun getById(trackId: String): DownloadedTrackEntity?

    @Query("DELETE FROM downloaded_tracks WHERE trackId = :trackId")
    suspend fun deleteById(trackId: String)
}

/**
 * Entidad Room para artistas seguidos por el usuario dentro de su Colección local.
 * Usa `accountKey = "shared"` como patrón por defecto (igual que las playlists guardadas)
 * para conservar los artistas seguidos entre reinicios y cambios de modo offline/online.
 */
@Immutable
@Entity(
    tableName = "followed_artists",
    primaryKeys = ["accountKey", "artistId"]
)
data class FollowedArtistEntity(
    val artistId: String,
    val accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY,
    val name: String,
    val thumbnailUrl: String? = null,
    val browseId: String? = null,
    val followedAt: Long = System.currentTimeMillis()
)

@Dao
interface FollowedArtistDao {
    @Query("SELECT * FROM followed_artists WHERE accountKey = :accountKey ORDER BY followedAt DESC")
    fun observeFollowedArtists(
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ): Flow<List<FollowedArtistEntity>>

    @Query("SELECT * FROM followed_artists WHERE accountKey = :accountKey ORDER BY followedAt DESC")
    suspend fun getFollowedArtistsOnce(
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ): List<FollowedArtistEntity>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM followed_artists WHERE artistId = :artistId AND accountKey = :accountKey)"
    )
    fun observeIsArtistFollowed(
        artistId: String,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: FollowedArtistEntity)

    @Query("DELETE FROM followed_artists WHERE artistId = :artistId AND accountKey = :accountKey")
    suspend fun delete(
        artistId: String,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    )

    @Query("UPDATE followed_artists SET browseId = :browseId WHERE artistId = :artistId AND accountKey = :accountKey")
    suspend fun updateBrowseId(
        artistId: String,
        browseId: String,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    )

    @Query(
        "SELECT * FROM followed_artists WHERE " +
            "artistId LIKE 'dz\\_artist:%' ESCAPE '\\' OR browseId LIKE 'dz\\_artist:%' ESCAPE '\\'"
    )
    suspend fun getLegacyCatalogArtistsOnce(): List<FollowedArtistEntity>

    @Query("SELECT * FROM followed_artists WHERE accountKey = :accountKey AND artistId = :artistId LIMIT 1")
    suspend fun getArtistOnce(accountKey: String, artistId: String): FollowedArtistEntity?

    @Query(
        "UPDATE followed_artists SET " +
            "browseId = CASE WHEN (:browseId IS NOT NULL AND :browseId != '') THEN :browseId ELSE browseId END, " +
            "thumbnailUrl = CASE WHEN (:thumbnailUrl IS NOT NULL AND :thumbnailUrl != '') THEN :thumbnailUrl ELSE thumbnailUrl END " +
            "WHERE accountKey = :accountKey AND artistId = :artistId"
    )
    suspend fun updateArtistMetadataInPlace(
        accountKey: String,
        artistId: String,
        browseId: String?,
        thumbnailUrl: String?
    )

    @Transaction
    suspend fun migrateLegacyArtistToYouTube(
        accountKey: String,
        oldArtistId: String,
        newBrowseId: String,
        thumbnailUrl: String?
    ) {
        if (newBrowseId.isBlank()) return
        val existing = getArtistOnce(accountKey, oldArtistId) ?: return
        val targetAlreadyExists = oldArtistId != newBrowseId && getArtistOnce(accountKey, newBrowseId) != null
        val safeThumb = thumbnailUrl?.takeIf { it.isNotBlank() } ?: existing.thumbnailUrl
        if (targetAlreadyExists) {
            updateArtistMetadataInPlace(accountKey, newBrowseId, newBrowseId, safeThumb)
            delete(oldArtistId, accountKey)
        } else {
            insert(
                existing.copy(
                    artistId = newBrowseId,
                    browseId = newBrowseId,
                    thumbnailUrl = safeThumb
                )
            )
            if (oldArtistId != newBrowseId) {
                delete(oldArtistId, accountKey)
            }
        }
    }
}

/**
 * Mapeo persistente mínimo entre claves de catálogo / firma normalizada y `videoId` de YouTube Music.
 * No almacena audio, imágenes ni URLs de stream.
 */
@Entity(tableName = "video_id_mapping")
data class VideoIdMappingEntity(
    @PrimaryKey val key: String,
    val videoId: String,
    val lastUsedAt: Long
)

@Dao
interface VideoIdMappingDao {
    @Query("SELECT * FROM video_id_mapping WHERE `key` IN (:keys) ORDER BY lastUsedAt DESC LIMIT 1")
    suspend fun getLatestByKeys(keys: List<String>): VideoIdMappingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<VideoIdMappingEntity>)

    @Query("UPDATE video_id_mapping SET lastUsedAt = :lastUsedAt WHERE `key` IN (:keys)")
    suspend fun touchKeys(keys: List<String>, lastUsedAt: Long)

    @Query("DELETE FROM video_id_mapping WHERE `key` IN (:keys)")
    suspend fun deleteByKeys(keys: List<String>)

    @Query("DELETE FROM video_id_mapping WHERE `key` LIKE 'sp\\_%' ESCAPE '\\'")
    suspend fun deleteAllSpotifyPrefixedMappings(): Int

    @Query(
        """
        DELETE FROM video_id_mapping
        WHERE `key` NOT IN (
            SELECT `key` FROM video_id_mapping
            ORDER BY lastUsedAt DESC
            LIMIT :maxRows
        )
        """
    )
    suspend fun pruneToMaxRows(maxRows: Int)

    @Transaction
    suspend fun upsertAndPrune(entities: List<VideoIdMappingEntity>, maxRows: Int = MAX_ROWS) {
        if (entities.isEmpty()) return
        upsertAll(entities)
        pruneToMaxRows(maxRows)
    }

    companion object {
        const val MAX_ROWS = 1_000
    }
}

/**
 * Programa de podcast seguido por el usuario (compartido entre skins, persistido sin borrar datos).
 */
@Entity(
    tableName = "followed_podcasts",
    primaryKeys = ["accountKey", "browseId"]
)
data class FollowedPodcastEntity(
    val browseId: String,
    val accountKey: String,
    val title: String,
    val author: String = "",
    val description: String = "",
    val artworkUrl: String? = null,
    val episodeCountText: String = "",
    val followedAt: Long
)

/**
 * Posición guardada de cada episodio de podcast para continuar escuchando donde quedó.
 */
@Entity(tableName = "podcast_episode_progress")
data class PodcastEpisodeProgressEntity(
    @PrimaryKey val episodeId: String,
    val showBrowseId: String = "",
    val showTitle: String = "",
    val title: String,
    val artworkUrl: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    val isCompleted: Boolean = false
)

@Dao
interface PodcastDao {
    @Query("SELECT * FROM followed_podcasts WHERE accountKey = :accountKey ORDER BY followedAt DESC")
    fun observeFollowedPodcasts(accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY): Flow<List<FollowedPodcastEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM followed_podcasts WHERE accountKey = :accountKey AND browseId = :browseId)")
    fun observeIsFollowed(
        browseId: String,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM followed_podcasts WHERE accountKey = :accountKey AND browseId = :browseId)")
    suspend fun isFollowedOnce(
        browseId: String,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    ): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFollowedPodcast(entity: FollowedPodcastEntity)

    @Query("DELETE FROM followed_podcasts WHERE accountKey = :accountKey AND browseId = :browseId")
    suspend fun deleteFollowedPodcast(
        browseId: String,
        accountKey: String = ZuneDatabase.SHARED_ACCOUNT_KEY
    )

    @Query("SELECT * FROM podcast_episode_progress WHERE isCompleted = 0 AND positionMs > 0 ORDER BY updatedAtEpochMs DESC LIMIT :limit")
    fun observeContinueListening(limit: Int = 25): Flow<List<PodcastEpisodeProgressEntity>>

    @Query("SELECT * FROM podcast_episode_progress ORDER BY updatedAtEpochMs DESC")
    fun observeAllEpisodeProgress(): Flow<List<PodcastEpisodeProgressEntity>>

    @Query("SELECT * FROM podcast_episode_progress WHERE episodeId = :episodeId LIMIT 1")
    suspend fun getEpisodeProgress(episodeId: String): PodcastEpisodeProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodeProgress(entity: PodcastEpisodeProgressEntity)

    @Query("DELETE FROM podcast_episode_progress WHERE episodeId = :episodeId")
    suspend fun deleteEpisodeProgress(episodeId: String)
}

@Database(
    entities = [
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        DownloadedTrackEntity::class,
        RecentlyPlayedEntity::class,
        LyricsCacheEntity::class,
        FollowedArtistEntity::class,
        VideoIdMappingEntity::class,
        FollowedPodcastEntity::class,
        PodcastEpisodeProgressEntity::class
    ],
    version = 8,
    exportSchema = false
)
abstract class ZuneDatabase : RoomDatabase() {
    abstract fun playlistDao(): PlaylistDao
    abstract fun downloadedTrackDao(): DownloadedTrackDao
    abstract fun historyDao(): HistoryDao
    abstract fun lyricsCacheDao(): LyricsCacheDao
    abstract fun followedArtistDao(): FollowedArtistDao
    abstract fun videoIdMappingDao(): VideoIdMappingDao
    abstract fun podcastDao(): PodcastDao

    companion object {
        const val SHARED_ACCOUNT_KEY = "shared"

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN sourceBrowseId TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `followed_artists` (
                        `artistId` TEXT NOT NULL,
                        `accountKey` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `thumbnailUrl` TEXT,
                        `browseId` TEXT,
                        `followedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`accountKey`, `artistId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recently_played_history ADD COLUMN likedAtEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE recently_played_history SET likedAtEpochMs = playedAtEpochMs WHERE isFavorite = 1 AND playedAtEpochMs > 0")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `video_id_mapping` (
                        `key` TEXT NOT NULL,
                        `videoId` TEXT NOT NULL,
                        `lastUsedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`key`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `followed_podcasts` (
                        `browseId` TEXT NOT NULL,
                        `accountKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT NOT NULL DEFAULT '',
                        `description` TEXT NOT NULL DEFAULT '',
                        `artworkUrl` TEXT,
                        `episodeCountText` TEXT NOT NULL DEFAULT '',
                        `followedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`accountKey`, `browseId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `podcast_episode_progress` (
                        `episodeId` TEXT NOT NULL,
                        `showBrowseId` TEXT NOT NULL DEFAULT '',
                        `showTitle` TEXT NOT NULL DEFAULT '',
                        `title` TEXT NOT NULL,
                        `artworkUrl` TEXT,
                        `positionMs` INTEGER NOT NULL DEFAULT 0,
                        `durationMs` INTEGER NOT NULL DEFAULT 0,
                        `updatedAtEpochMs` INTEGER NOT NULL DEFAULT 0,
                        `isCompleted` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`episodeId`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}
