package com.example.data.remote.catalog

/**
 * Prefijos estables para distinguir entidades de catálogo y reconocer registros antiguos
 * pendientes de migración a YouTube Music sin alterar el esquema de `ZuneDatabase`.
 */
object CatalogIds {
    const val TRACK_ITEM_PREFIX = "catalog_track:"
    const val PLAYLIST_PREFIX = "catalog_playlist:"
    const val ALBUM_PREFIX = "catalog_album:"
    const val ARTIST_PREFIX = "catalog_artist:"
    const val MOOD_CHARTS_BROWSE_ID = "catalog_mood:global_charts"

    // Prefijos heredados solo para lectura/migración silenciosa de registros ya guardados en Room
    const val LEGACY_TRACK_PREFIX = "dz:"
    const val LEGACY_TRACK_ITEM_PREFIX = "dz_track:"
    const val LEGACY_PLAYLIST_PREFIX = "dz_playlist:"
    const val LEGACY_ALBUM_PREFIX = "dz_album:"
    const val LEGACY_ARTIST_PREFIX = "dz_artist:"
    const val LEGACY_MOOD_CHARTS_BROWSE_ID = "dz_mood:global_charts"

    fun isLegacyTrackId(id: String?): Boolean =
        id?.trim()?.startsWith(LEGACY_TRACK_PREFIX) == true

    fun extractLegacyTrackItemId(browseId: String?): Long? =
        browseId?.trim()?.takeIf { it.startsWith(LEGACY_TRACK_ITEM_PREFIX) }
            ?.removePrefix(LEGACY_TRACK_ITEM_PREFIX)
            ?.toLongOrNull()

    fun extractLegacyPlaylistId(browseId: String?): Long? =
        browseId?.trim()?.takeIf { it.startsWith(LEGACY_PLAYLIST_PREFIX) }
            ?.removePrefix(LEGACY_PLAYLIST_PREFIX)
            ?.toLongOrNull()

    fun extractLegacyAlbumId(browseId: String?): Long? =
        browseId?.trim()?.takeIf { it.startsWith(LEGACY_ALBUM_PREFIX) }
            ?.removePrefix(LEGACY_ALBUM_PREFIX)
            ?.toLongOrNull()

    fun extractLegacyArtistId(browseId: String?): Long? =
        browseId?.trim()?.takeIf { it.startsWith(LEGACY_ARTIST_PREFIX) }
            ?.removePrefix(LEGACY_ARTIST_PREFIX)
            ?.toLongOrNull()

    fun isChartsMoodId(browseId: String?): Boolean {
        val clean = browseId?.trim() ?: return false
        return clean == MOOD_CHARTS_BROWSE_ID || clean == LEGACY_MOOD_CHARTS_BROWSE_ID
    }
}
