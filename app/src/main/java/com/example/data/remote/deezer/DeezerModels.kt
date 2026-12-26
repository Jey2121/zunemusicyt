package com.example.data.remote.deezer

import androidx.compose.runtime.Immutable
import com.example.data.remote.ytmusic.RemoteArtistAlbum
import com.example.data.remote.ytmusic.RemoteArtistDetail
import com.example.data.remote.ytmusic.RemotePlaylistDetail
import com.example.data.remote.ytmusic.RemoteSearchArtist
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * Prefijos estables para distinguir entidades de catálogo Deezer dentro de los flujos de navegación
 * y reproducción híbrida sin alterar el esquema de `ZuneDatabase`.
 */
object DeezerCatalogIds {
    const val TRACK_PREFIX = "dz:"
    const val TRACK_ITEM_PREFIX = "dz_track:"
    const val PLAYLIST_PREFIX = "dz_playlist:"
    const val ALBUM_PREFIX = "dz_album:"
    const val ARTIST_PREFIX = "dz_artist:"
    const val MOOD_CHARTS_BROWSE_ID = "dz_mood:global_charts"

    fun trackId(deezerId: Long): String = "$TRACK_PREFIX$deezerId"
    fun trackItemBrowseId(deezerId: Long): String = "$TRACK_ITEM_PREFIX$deezerId"
    fun trackItemBrowseId(rawId: String): String = "$TRACK_ITEM_PREFIX${rawId.removePrefix(TRACK_PREFIX)}"
    fun playlistBrowseId(deezerId: Long): String = "$PLAYLIST_PREFIX$deezerId"
    fun albumBrowseId(deezerId: Long): String = "$ALBUM_PREFIX$deezerId"
    fun artistBrowseId(deezerId: Long): String = "$ARTIST_PREFIX$deezerId"

    fun extractTrackItemId(browseId: String?): Long? =
        browseId?.trim()?.takeIf { it.startsWith(TRACK_ITEM_PREFIX) }
            ?.removePrefix(TRACK_ITEM_PREFIX)
            ?.toLongOrNull()

    fun extractPlaylistId(browseId: String?): Long? =
        browseId?.trim()?.takeIf { it.startsWith(PLAYLIST_PREFIX) }
            ?.removePrefix(PLAYLIST_PREFIX)
            ?.toLongOrNull()

    fun extractAlbumId(browseId: String?): Long? =
        browseId?.trim()?.takeIf { it.startsWith(ALBUM_PREFIX) }
            ?.removePrefix(ALBUM_PREFIX)
            ?.toLongOrNull()

    fun extractArtistId(browseId: String?): Long? =
        browseId?.trim()?.takeIf { it.startsWith(ARTIST_PREFIX) }
            ?.removePrefix(ARTIST_PREFIX)
            ?.toLongOrNull()
}

/**
 * Error estándar devuelto por la API pública de Deezer dentro de respuestas HTTP 200.
 */
@Serializable
data class DeezerApiError(
    val type: String? = null,
    val message: String? = null,
    val code: Int? = null
)

class DeezerApiException(
    val errorCode: Int?,
    val errorType: String?,
    override val message: String
) : Exception(message)

@Serializable
data class DeezerArtistDto(
    val id: Long? = null,
    val name: String? = null,
    val picture: String? = null,
    @SerialName("picture_small")
    val pictureSmall: String? = null,
    @SerialName("picture_medium")
    val pictureMedium: String? = null,
    @SerialName("picture_big")
    val pictureBig: String? = null,
    @SerialName("picture_xl")
    val pictureXl: String? = null,
    @SerialName("nb_album")
    val nbAlbum: Int? = null,
    @SerialName("nb_fan")
    val nbFan: Int? = null,
    val error: DeezerApiError? = null
) {
    val bestArtworkUrl: String?
        get() = listOf(pictureXl, pictureBig, pictureMedium, picture, pictureSmall)
            .firstNotNullOfOrNull { it?.trim()?.takeIf { url -> url.startsWith("http") } }
            ?.let(::upgradeDeezerImageToXl)
}

@Serializable
data class DeezerTrackListWrapperDto(
    val data: List<DeezerTrackDto>? = null
)

@Serializable
data class DeezerAlbumDto(
    val id: Long? = null,
    val title: String? = null,
    val cover: String? = null,
    @SerialName("cover_small")
    val coverSmall: String? = null,
    @SerialName("cover_medium")
    val coverMedium: String? = null,
    @SerialName("cover_big")
    val coverBig: String? = null,
    @SerialName("cover_xl")
    val coverXl: String? = null,
    @SerialName("md5_image")
    val md5Image: String? = null,
    @SerialName("release_date")
    val releaseDate: String? = null,
    @SerialName("nb_tracks")
    val nbTracks: Int? = null,
    @SerialName("record_type")
    val recordType: String? = null,
    val artist: DeezerArtistDto? = null,
    val tracks: DeezerTrackListWrapperDto? = null,
    val error: DeezerApiError? = null
) {
    val bestCoverUrl: String?
        get() = listOf(coverXl, coverBig, coverMedium, cover, coverSmall)
            .firstNotNullOfOrNull { it?.trim()?.takeIf { url -> url.startsWith("http") } }
            ?.let(::upgradeDeezerImageToXl)
            ?: md5Image?.trim()?.takeIf { it.isNotEmpty() }?.let { md5 ->
                "https://e-cdns-images.dzcdn.net/images/cover/$md5/1000x1000-000000-80-0-0.jpg"
            }
}

@Serializable
data class DeezerTrackDto(
    val id: Long? = null,
    val title: String? = null,
    @SerialName("title_short")
    val titleShort: String? = null,
    val duration: Long? = null,
    val rank: Long? = null,
    @SerialName("explicit_lyrics")
    val explicitLyrics: Boolean? = null,
    val preview: String? = null,
    @SerialName("md5_image")
    val md5Image: String? = null,
    val artist: DeezerArtistDto? = null,
    val album: DeezerAlbumDto? = null,
    @SerialName("track_position")
    val trackPosition: Int? = null,
    val error: DeezerApiError? = null
) {
    val bestArtworkUrl: String?
        get() = album?.bestCoverUrl
            ?: md5Image?.trim()?.takeIf { it.isNotEmpty() }?.let { md5 ->
                "https://e-cdns-images.dzcdn.net/images/cover/$md5/1000x1000-000000-80-0-0.jpg"
            }
            ?: artist?.bestArtworkUrl
}

@Serializable
data class DeezerPlaylistCreatorDto(
    val id: Long? = null,
    val name: String? = null
)

@Serializable
data class DeezerPlaylistDto(
    val id: Long? = null,
    val title: String? = null,
    val description: String? = null,
    @SerialName("nb_tracks")
    val nbTracks: Int? = null,
    val fans: Int? = null,
    val picture: String? = null,
    @SerialName("picture_small")
    val pictureSmall: String? = null,
    @SerialName("picture_medium")
    val pictureMedium: String? = null,
    @SerialName("picture_big")
    val pictureBig: String? = null,
    @SerialName("picture_xl")
    val pictureXl: String? = null,
    @SerialName("md5_image")
    val md5Image: String? = null,
    val creator: DeezerPlaylistCreatorDto? = null,
    val user: DeezerPlaylistCreatorDto? = null,
    val tracks: DeezerTrackListWrapperDto? = null,
    val error: DeezerApiError? = null
) {
    val bestCoverUrl: String?
        get() = listOf(pictureXl, pictureBig, pictureMedium, picture, pictureSmall)
            .firstNotNullOfOrNull { it?.trim()?.takeIf { url -> url.startsWith("http") } }
            ?.let(::upgradeDeezerImageToXl)
            ?: md5Image?.trim()?.takeIf { it.isNotEmpty() }?.let { md5 ->
                "https://e-cdns-images.dzcdn.net/images/playlist/$md5/1000x1000-000000-80-0-0.jpg"
            }

    val ownerName: String
        get() = creator?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: user?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Deezer"
}

@Serializable
data class DeezerSearchTrackResponse(
    val data: List<DeezerTrackDto>? = null,
    val total: Int? = null,
    val error: DeezerApiError? = null
)

@Serializable
data class DeezerSearchAlbumResponse(
    val data: List<DeezerAlbumDto>? = null,
    val total: Int? = null,
    val error: DeezerApiError? = null
)

@Serializable
data class DeezerSearchArtistResponse(
    val data: List<DeezerArtistDto>? = null,
    val total: Int? = null,
    val error: DeezerApiError? = null
)

@Serializable
data class DeezerSearchPlaylistResponse(
    val data: List<DeezerPlaylistDto>? = null,
    val total: Int? = null,
    val error: DeezerApiError? = null
)

@Serializable
data class DeezerChartTracksDto(
    val data: List<DeezerTrackDto>? = null
)

@Serializable
data class DeezerChartAlbumsDto(
    val data: List<DeezerAlbumDto>? = null
)

@Serializable
data class DeezerChartArtistsDto(
    val data: List<DeezerArtistDto>? = null
)

@Serializable
data class DeezerChartPlaylistsDto(
    val data: List<DeezerPlaylistDto>? = null
)

@Serializable
data class DeezerChartResponse(
    val tracks: DeezerChartTracksDto? = null,
    val albums: DeezerChartAlbumsDto? = null,
    val artists: DeezerChartArtistsDto? = null,
    val playlists: DeezerChartPlaylistsDto? = null,
    val error: DeezerApiError? = null
)

@Serializable
data class DeezerGenreDto(
    val id: Long? = null,
    val name: String? = null,
    val picture: String? = null,
    @SerialName("picture_small")
    val pictureSmall: String? = null,
    @SerialName("picture_medium")
    val pictureMedium: String? = null,
    @SerialName("picture_big")
    val pictureBig: String? = null,
    @SerialName("picture_xl")
    val pictureXl: String? = null,
    val error: DeezerApiError? = null
) {
    val bestArtworkUrl: String?
        get() = listOf(pictureXl, pictureBig, pictureMedium, picture, pictureSmall)
            .firstNotNullOfOrNull { it?.trim()?.takeIf { url -> url.startsWith("http") } }
            ?.let(::upgradeDeezerImageToXl)
}

@Serializable
data class DeezerGenreResponse(
    val data: List<DeezerGenreDto>? = null,
    val error: DeezerApiError? = null
)

@Serializable
data class DeezerUserDto(
    val id: Long? = null,
    val name: String? = null,
    val picture: String? = null,
    @SerialName("picture_small")
    val pictureSmall: String? = null,
    @SerialName("picture_medium")
    val pictureMedium: String? = null,
    @SerialName("picture_big")
    val pictureBig: String? = null,
    @SerialName("picture_xl")
    val pictureXl: String? = null,
    val error: DeezerApiError? = null
) {
    val bestAvatarUrl: String?
        get() = listOf(pictureXl, pictureBig, pictureMedium, picture, pictureSmall)
            .firstNotNullOfOrNull { it?.trim()?.takeIf { url -> url.startsWith("http") } }
            ?.let(::upgradeDeezerImageToXl)
}

@Immutable
data class DeezerPublicUserProfile(
    val userId: Long,
    val displayName: String,
    val avatarUrl: String? = null
)

sealed interface DeezerPublicImportTarget {
    data class PlaylistId(val id: Long) : DeezerPublicImportTarget
    data class UserId(val id: Long) : DeezerPublicImportTarget
    data class AutoNumericId(val id: Long) : DeezerPublicImportTarget
}

/**
 * Paquete global de rankings y tendencias obtenido desde `GET https://api.deezer.com/chart`.
 */
@Immutable
data class DeezerChartBundle(
    val tracks: List<Track> = emptyList(),
    val albums: List<MoodPlaylistItem> = emptyList(),
    val artists: List<RemoteSearchArtist> = emptyList(),
    val playlists: List<MoodPlaylistItem> = emptyList()
)

/**
 * Convierte cualquier imagen estándar de Deezer (`250x250`, `500x500`, etc.) a `1000x1000`
 * (`cover_xl` / `picture_xl`) cuando proviene de los CDN oficiales de Deezer.
 */
internal fun upgradeDeezerImageToXl(url: String): String {
    val trimmed = url.trim()
    if (!trimmed.contains("dzcdn.net", ignoreCase = true) &&
        !trimmed.contains("deezer.com", ignoreCase = true)
    ) {
        return trimmed
    }
    return trimmed
        .replace(Regex("/\\d{2,4}x\\d{2,4}-"), "/1000x1000-")
        .replace("size=medium", "size=xl", ignoreCase = true)
        .replace("size=big", "size=xl", ignoreCase = true)
        .replace("size=small", "size=xl", ignoreCase = true)
}

internal fun DeezerTrackDto.toDomainTrack(
    fallbackAlbumTitle: String? = null,
    fallbackAlbumArtwork: String? = null,
    fallbackArtistName: String? = null
): Track? {
    val deezerId = id?.takeIf { it > 0L } ?: return null
    val cleanTitle = title?.trim()?.ifBlank { titleShort?.trim().orEmpty() }.orEmpty()
    if (cleanTitle.isEmpty()) return null

    val cleanArtist = artist?.name?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackArtistName?.trim()?.takeIf { it.isNotEmpty() }
        ?: "Artista desconocido"
    val cleanAlbum = album?.title?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackAlbumTitle?.trim()?.takeIf { it.isNotEmpty() }
        ?: "Deezer"
    val durationMs = (duration ?: 0L).coerceAtLeast(0L) * 1_000L
    val artwork = bestArtworkUrl ?: fallbackAlbumArtwork?.let(::upgradeDeezerImageToXl)

    return Track(
        id = DeezerCatalogIds.trackId(deezerId),
        title = cleanTitle,
        artist = cleanArtist,
        album = cleanAlbum,
        durationMs = durationMs,
        source = TrackSource.YOUTUBE_MUSIC,
        mediaUri = "zune-dz://$deezerId",
        artworkUri = artwork,
        videoId = null,
        albumId = album?.id,
        trackNumber = trackPosition,
        audioFormat = AudioFormat.OPUS
    )
}

internal fun DeezerPlaylistDto.toMoodPlaylistItem(
    sectionTitle: String = "Deezer"
): MoodPlaylistItem? {
    val playlistId = id?.takeIf { it > 0L } ?: return null
    val cleanTitle = title?.trim().orEmpty()
    if (cleanTitle.isEmpty()) return null

    val countLabel = nbTracks?.takeIf { it > 0 }?.let { count ->
        if (count == 1) "1 canción" else "$count canciones"
    }
    val subtitle = listOfNotNull(
        ownerName.takeIf { it.isNotBlank() },
        countLabel
    ).joinToString(" · ").ifBlank { "Playlist pública · Deezer" }

    return MoodPlaylistItem(
        browseId = DeezerCatalogIds.playlistBrowseId(playlistId),
        title = cleanTitle,
        subtitle = subtitle,
        artworkUri = bestCoverUrl,
        sectionTitle = sectionTitle
    )
}

internal fun DeezerAlbumDto.toMoodPlaylistItem(
    sectionTitle: String = "Álbumes"
): MoodPlaylistItem? {
    val albumId = id?.takeIf { it > 0L } ?: return null
    val cleanTitle = title?.trim().orEmpty()
    if (cleanTitle.isEmpty()) return null

    val artistName = artist?.name?.trim().orEmpty()
    val countLabel = nbTracks?.takeIf { it > 0 }?.let { "$it canciones" }
    val subtitle = listOfNotNull(
        artistName.takeIf { it.isNotEmpty() },
        countLabel ?: "Álbum"
    ).joinToString(" · ")

    return MoodPlaylistItem(
        browseId = DeezerCatalogIds.albumBrowseId(albumId),
        title = cleanTitle,
        subtitle = subtitle,
        artworkUri = bestCoverUrl,
        sectionTitle = sectionTitle
    )
}

internal fun DeezerAlbumDto.toRemoteArtistAlbum(): RemoteArtistAlbum? {
    val albumId = id?.takeIf { it > 0L } ?: return null
    val cleanTitle = title?.trim().orEmpty()
    if (cleanTitle.isEmpty()) return null

    val releaseYear = releaseDate?.trim()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty()
    val typeLabel = when (recordType?.lowercase(Locale.ROOT)) {
        "single" -> "Sencillo"
        "ep" -> "EP"
        "compile" -> "Recopilación"
        else -> "Álbum"
    }
    val sub = artist?.name?.trim()?.takeIf { it.isNotEmpty() } ?: typeLabel

    return RemoteArtistAlbum(
        browseId = DeezerCatalogIds.albumBrowseId(albumId),
        title = cleanTitle,
        year = releaseYear,
        subtitle = sub,
        artworkUri = bestCoverUrl
    )
}

internal fun DeezerArtistDto.toRemoteSearchArtist(): RemoteSearchArtist? {
    val artistId = id?.takeIf { it > 0L } ?: return null
    val cleanName = name?.trim().orEmpty()
    if (cleanName.isEmpty()) return null

    val fansLabel = nbFan?.takeIf { it > 0 }?.let { fans ->
        when {
            fans >= 1_000_000 -> String.format(Locale.US, "%.1f M fans", fans / 1_000_000.0)
            fans >= 1_000 -> String.format(Locale.US, "%.1f K fans", fans / 1_000.0)
            else -> "$fans fans"
        }
    }

    return RemoteSearchArtist(
        browseId = DeezerCatalogIds.artistBrowseId(artistId),
        name = cleanName,
        subtitle = fansLabel ?: "Artista · Deezer",
        avatarUrl = bestArtworkUrl
    )
}

internal fun DeezerPlaylistDto.toRemotePlaylistDetail(
    fallbackTitle: String = "",
    fallbackSubtitle: String = "",
    fallbackArtworkUri: String? = null,
    maxTracks: Int = 60
): RemotePlaylistDetail {
    val playlistId = id ?: 0L
    val cover = bestCoverUrl ?: fallbackArtworkUri
    val cleanTitle = title?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackTitle.ifBlank { "Playlist de Deezer" }
    val cleanDescription = description?.trim()?.takeIf { it.isNotEmpty() }
    val countLabel = nbTracks?.takeIf { it > 0 }?.let { "$it canciones" }
    val cleanSubtitle = cleanDescription
        ?: listOfNotNull(ownerName.takeIf { it.isNotBlank() }, countLabel)
            .joinToString(" · ")
            .ifBlank { fallbackSubtitle.ifBlank { "Deezer" } }

    val mappedTracks = tracks?.data.orEmpty()
        .mapNotNull { dto -> dto.toDomainTrack(fallbackAlbumArtwork = cover) }
        .distinctBy { it.id }
        .take(maxTracks)

    return RemotePlaylistDetail(
        browseId = DeezerCatalogIds.playlistBrowseId(playlistId),
        title = cleanTitle,
        subtitle = cleanSubtitle,
        artworkUri = cover ?: mappedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
        tracks = mappedTracks
    )
}

internal fun DeezerAlbumDto.toRemotePlaylistDetail(
    fallbackTitle: String = "",
    fallbackSubtitle: String = "",
    fallbackArtworkUri: String? = null,
    maxTracks: Int = 60
): RemotePlaylistDetail {
    val albumId = id ?: 0L
    val cover = bestCoverUrl ?: fallbackArtworkUri
    val cleanTitle = title?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackTitle.ifBlank { "Álbum de Deezer" }
    val artistName = artist?.name?.trim()?.takeIf { it.isNotEmpty() }
    val releaseYear = releaseDate?.trim()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
    val cleanSubtitle = listOfNotNull(artistName, releaseYear)
        .joinToString(" · ")
        .ifBlank { fallbackSubtitle.ifBlank { "Álbum · Deezer" } }

    val mappedTracks = tracks?.data.orEmpty()
        .mapNotNull { dto ->
            dto.toDomainTrack(
                fallbackAlbumTitle = cleanTitle,
                fallbackAlbumArtwork = cover,
                fallbackArtistName = artistName
            )
        }
        .distinctBy { it.id }
        .take(maxTracks)

    return RemotePlaylistDetail(
        browseId = DeezerCatalogIds.albumBrowseId(albumId),
        title = cleanTitle,
        subtitle = cleanSubtitle,
        artworkUri = cover ?: mappedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
        tracks = mappedTracks
    )
}

internal fun buildDeezerRemoteArtistDetail(
    artist: DeezerArtistDto?,
    artistId: Long,
    fallbackName: String,
    fallbackSubtitle: String,
    fallbackAvatarUrl: String?,
    topTracks: List<Track>,
    albums: List<RemoteArtistAlbum>,
    relatedArtists: List<RemoteSearchArtist>
): RemoteArtistDetail {
    val resolvedName = artist?.name?.trim()?.takeIf { it.isNotEmpty() }
        ?: fallbackName.ifBlank { "Artista" }
    val resolvedAvatar = artist?.bestArtworkUrl
        ?: fallbackAvatarUrl
        ?: topTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
    val resolvedSubtitle = artist?.toRemoteSearchArtist()?.subtitle
        ?: fallbackSubtitle.ifBlank { "Artista · Deezer" }

    return RemoteArtistDetail(
        browseId = DeezerCatalogIds.artistBrowseId(artistId),
        name = resolvedName,
        subtitle = resolvedSubtitle,
        avatarUrl = resolvedAvatar,
        heroBannerUrl = resolvedAvatar,
        topTracks = topTracks,
        albums = albums,
        relatedArtists = relatedArtists
    )
}
