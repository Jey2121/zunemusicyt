package com.example.data.remote.ytmusic

import com.example.domain.model.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.util.Locale

/**
 * Perfil oficial de artista devuelto por la búsqueda de YouTube Music (`WEB_REMIX`).
 */
data class RemoteSearchArtist(
    val browseId: String,
    val name: String,
    val subtitle: String = "",
    val avatarUrl: String? = null
)

/**
 * Detalle completo de un artista (cabecera, canciones populares y playlists relacionadas).
 */
data class RemoteArtistDetail(
    val browseId: String,
    val name: String,
    val subtitle: String,
    val avatarUrl: String?,
    val topTracks: List<Track>,
    val playlists: List<RemoteYouTubePlaylist> = emptyList()
)

/**
 * Parser especializado para resultados categóricos de YouTube Music (`WEB_REMIX`):
 * - Búsqueda de Playlists oficiales y de la comunidad (`parsePlaylistSearchResponse`).
 * - Búsqueda de Artistas oficiales verificados (`parseArtistSearchResponse`).
 * - Página de detalle de Artista (`parseArtistDetailResponse`).
 */
internal object InnerTubeCategorySearchParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parsePlaylistSearchResponse(
        rawJson: String,
        limit: Int
    ): List<RemoteYouTubePlaylist> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val results = LinkedHashMap<String, RemoteYouTubePlaylist>()

        walkJson(root) { obj ->
            if (results.size >= limit) return@walkJson

            obj["musicCardShelfRenderer"]?.asObjectOrNull()?.let { card ->
                parsePlaylistFromCard(card)?.let { playlist ->
                    val key = normalizePlaylistKey(playlist.browseId)
                    if (key.isNotBlank()) results.putIfAbsent(key, playlist)
                }
            }

            obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { item ->
                parsePlaylistFromResponsiveItem(item)?.let { playlist ->
                    val key = normalizePlaylistKey(playlist.browseId)
                    if (key.isNotBlank()) results.putIfAbsent(key, playlist)
                }
            }

            obj["musicTwoRowItemRenderer"]?.asObjectOrNull()?.let { twoRow ->
                parsePlaylistFromTwoRow(twoRow)?.let { playlist ->
                    val key = normalizePlaylistKey(playlist.browseId)
                    if (key.isNotBlank()) results.putIfAbsent(key, playlist)
                }
            }
        }

        return results.values.take(limit)
    }

    fun parseArtistSearchResponse(
        rawJson: String,
        limit: Int
    ): List<RemoteSearchArtist> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val resultsByBrowseId = LinkedHashMap<String, RemoteSearchArtist>()
        val seenNames = HashSet<String>()

        walkJson(root) { obj ->
            if (resultsByBrowseId.size >= limit) return@walkJson

            obj["musicCardShelfRenderer"]?.asObjectOrNull()?.let { card ->
                parseArtistFromCard(card)?.let { artist ->
                    val normName = artist.name.trim().lowercase(Locale.ROOT)
                    if (normName.isNotBlank() && seenNames.add(normName)) {
                        resultsByBrowseId.putIfAbsent(artist.browseId, artist)
                    }
                }
            }

            obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { item ->
                parseArtistFromResponsiveItem(item)?.let { artist ->
                    val normName = artist.name.trim().lowercase(Locale.ROOT)
                    if (normName.isNotBlank() && seenNames.add(normName)) {
                        resultsByBrowseId.putIfAbsent(artist.browseId, artist)
                    }
                }
            }
        }

        return resultsByBrowseId.values.take(limit)
    }

    fun parseArtistDetailResponse(
        rawJson: String,
        browseId: String,
        fallbackName: String,
        fallbackSubtitle: String,
        fallbackAvatarUrl: String?,
        maxTracks: Int
    ): RemoteArtistDetail {
        if (rawJson.isBlank()) {
            return RemoteArtistDetail(
                browseId = browseId,
                name = fallbackName,
                subtitle = fallbackSubtitle,
                avatarUrl = fallbackAvatarUrl,
                topTracks = emptyList(),
                playlists = emptyList()
            )
        }

        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull()
        var resolvedName = fallbackName
        var resolvedSubtitle = fallbackSubtitle
        var resolvedAvatar = fallbackAvatarUrl
        val playlists = LinkedHashMap<String, RemoteYouTubePlaylist>()

        if (root != null) {
            walkJson(root) { obj ->
                val header = obj["musicImmersiveHeaderRenderer"]?.asObjectOrNull()
                    ?: obj["musicVisualHeaderRenderer"]?.asObjectOrNull()
                    ?: obj["musicDetailHeaderRenderer"]?.asObjectOrNull()
                if (header != null) {
                    val headerTitle = extractRunsText(header["title"]).trim()
                    if (headerTitle.isNotBlank()) {
                        resolvedName = cleanArtistName(headerTitle)
                    }
                    val monthlyAudience = extractRunsText(header["monthlyListenerCount"]).trim()
                    val subCount = extractRunsText(
                        header["subscriptionButton"]
                            ?.asObjectOrNull()
                            ?.get("subscribeButtonRenderer")
                            ?.asObjectOrNull()
                            ?.get("subscriberCountText")
                    ).trim()
                    val headerSubtitle = listOf(monthlyAudience, subCount)
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                    if (headerSubtitle.isNotBlank()) {
                        resolvedSubtitle = headerSubtitle
                    }
                    val headerThumb = extractBestThumbnailUrl(header["foregroundThumbnail"])
                        ?: extractBestThumbnailUrl(header["thumbnail"])
                    val upgraded = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(headerThumb)
                    if (!upgraded.isNullOrBlank()) {
                        resolvedAvatar = upgraded
                    }
                }

                obj["musicTwoRowItemRenderer"]?.asObjectOrNull()?.let { twoRow ->
                    if (playlists.size < 10) {
                        parsePlaylistFromTwoRow(twoRow)?.let { playlist ->
                            val key = normalizePlaylistKey(playlist.browseId)
                            if (key.isNotBlank()) playlists.putIfAbsent(key, playlist)
                        }
                    }
                }
            }
        }

        val parsedTracks = InnerTubeLibraryParser.parseTracksFromBrowseResponse(
            rawJson = rawJson,
            fallbackAlbum = resolvedName
        ).map { track ->
            val upgradedArt = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(track.artworkUri)
                ?: track.artworkUri
            val normalizedArtist = if (
                track.artist.isBlank() || track.artist.equals("YouTube Music", ignoreCase = true)
            ) {
                resolvedName
            } else {
                track.artist
            }
            track.copy(artist = normalizedArtist, artworkUri = upgradedArt)
        }.take(maxTracks)

        return RemoteArtistDetail(
            browseId = browseId,
            name = resolvedName,
            subtitle = resolvedSubtitle,
            avatarUrl = resolvedAvatar,
            topTracks = parsedTracks,
            playlists = playlists.values.toList()
        )
    }

    private fun parsePlaylistFromCard(card: JsonObject): RemoteYouTubePlaylist? {
        val nav = extractBrowseEndpoint(card["title"])
            ?: extractBrowseEndpoint(card["onTap"])
            ?: return null
        if (!isPlaylistBrowseEndpoint(nav.browseId, nav.pageType)) return null

        val title = extractRunsText(card["title"]).trim()
        if (title.isBlank()) return null

        val subtitle = cleanSubtitleTokens(extractRunsText(card["subtitle"]))
        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(card["thumbnail"])
        )
        return RemoteYouTubePlaylist(
            browseId = ensurePlaylistBrowseId(nav.browseId),
            title = title,
            subtitle = subtitle,
            artworkUri = artwork
        )
    }

    private fun parsePlaylistFromResponsiveItem(renderer: JsonObject): RemoteYouTubePlaylist? {
        val nav = extractBrowseEndpoint(renderer["navigationEndpoint"])
            ?: extractBrowseEndpoint(renderer["flexColumns"])
            ?: extractBrowseEndpoint(renderer["overlay"])
            ?: return null
        if (!isPlaylistBrowseEndpoint(nav.browseId, nav.pageType)) return null

        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val title = extractFlexColumnText(flexColumns.getOrNull(0)).trim()
        if (title.isBlank()) return null

        val subtitleParts = flexColumns.drop(1)
            .map { extractFlexColumnText(it).trim() }
            .filter { it.isNotBlank() }
        val subtitle = cleanSubtitleTokens(subtitleParts.joinToString(" • "))
        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(renderer["thumbnail"])
        )

        return RemoteYouTubePlaylist(
            browseId = ensurePlaylistBrowseId(nav.browseId),
            title = title,
            subtitle = subtitle,
            artworkUri = artwork
        )
    }

    private fun parsePlaylistFromTwoRow(renderer: JsonObject): RemoteYouTubePlaylist? {
        val nav = extractBrowseEndpoint(renderer["navigationEndpoint"])
            ?: extractBrowseEndpoint(renderer["title"])
            ?: return null
        if (!isPlaylistBrowseEndpoint(nav.browseId, nav.pageType)) return null

        val title = extractRunsText(renderer["title"]).trim()
        if (title.isBlank()) return null

        val subtitle = cleanSubtitleTokens(extractRunsText(renderer["subtitle"]))
        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(renderer["thumbnailRenderer"])
        )
        return RemoteYouTubePlaylist(
            browseId = ensurePlaylistBrowseId(nav.browseId),
            title = title,
            subtitle = subtitle,
            artworkUri = artwork
        )
    }

    private fun parseArtistFromCard(card: JsonObject): RemoteSearchArtist? {
        val nav = extractBrowseEndpoint(card["title"])
            ?: extractBrowseEndpoint(card["onTap"])
            ?: return null
        if (!isArtistBrowseEndpoint(nav.browseId, nav.pageType)) return null

        val name = cleanArtistName(extractRunsText(card["title"]))
        if (name.isBlank()) return null

        val subtitle = cleanArtistSubtitle(extractRunsText(card["subtitle"]))
        val avatar = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(card["thumbnail"])
        )
        return RemoteSearchArtist(
            browseId = nav.browseId,
            name = name,
            subtitle = subtitle,
            avatarUrl = avatar
        )
    }

    private fun parseArtistFromResponsiveItem(renderer: JsonObject): RemoteSearchArtist? {
        val nav = extractBrowseEndpoint(renderer["navigationEndpoint"])
            ?: extractBrowseEndpoint(renderer["flexColumns"])
            ?: return null
        if (!isArtistBrowseEndpoint(nav.browseId, nav.pageType)) return null

        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val name = cleanArtistName(extractFlexColumnText(flexColumns.getOrNull(0)))
        if (name.isBlank()) return null

        val subtitleRaw = flexColumns.drop(1)
            .map { extractFlexColumnText(it).trim() }
            .filter { it.isNotBlank() }
            .joinToString(" • ")
        val subtitle = cleanArtistSubtitle(subtitleRaw)
        val avatar = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(renderer["thumbnail"])
        )
        return RemoteSearchArtist(
            browseId = nav.browseId,
            name = name,
            subtitle = subtitle,
            avatarUrl = avatar
        )
    }

    private fun isPlaylistBrowseEndpoint(browseId: String, pageType: String): Boolean {
        val id = browseId.trim()
        if (id.isBlank()) return false
        if (id == "VLLM" || id.startsWith("FE") || id.startsWith("UC") || id.startsWith("MPREb")) {
            return false
        }
        return pageType == "MUSIC_PAGE_TYPE_PLAYLIST" ||
            id.startsWith("VL") ||
            id.startsWith("PL") ||
            id.startsWith("RDCLAK") ||
            id.startsWith("RDAMPL") ||
            id.startsWith("OLAK")
    }

    private fun isArtistBrowseEndpoint(browseId: String, pageType: String): Boolean {
        val id = browseId.trim()
        if (id.isBlank()) return false
        return pageType == "MUSIC_PAGE_TYPE_ARTIST" || id.startsWith("UC")
    }

    private fun ensurePlaylistBrowseId(rawId: String): String {
        val clean = rawId.trim()
        return if (
            clean.startsWith("PL") ||
            clean.startsWith("RDCLAK") ||
            clean.startsWith("RDAMPL") ||
            clean.startsWith("OLAK")
        ) {
            "VL$clean"
        } else {
            clean
        }
    }

    private fun normalizePlaylistKey(browseId: String): String {
        return browseId.trim().removePrefix("VL").lowercase(Locale.ROOT)
    }

    private fun cleanArtistName(raw: String): String {
        return raw.trim()
            .removeSuffix(" - Topic")
            .removeSuffix(" - Tema")
            .trim()
    }

    private fun cleanSubtitleTokens(raw: String): String {
        val tokens = raw.split("•", "·")
            .map { it.trim() }
            .filter { token ->
                token.isNotBlank() &&
                    !token.equals("Playlist", ignoreCase = true) &&
                    !token.equals("Lista de reproducción", ignoreCase = true) &&
                    !token.equals("Community playlist", ignoreCase = true) &&
                    !token.equals("Playlist de la comunidad", ignoreCase = true)
            }
        return tokens.joinToString(" • ").ifBlank { "YouTube Music" }
    }

    private fun cleanArtistSubtitle(raw: String): String {
        val tokens = raw.split("•", "·")
            .map { it.trim() }
            .filter { token ->
                token.isNotBlank() &&
                    !token.equals("Artist", ignoreCase = true) &&
                    !token.equals("Artista", ignoreCase = true)
            }
        return tokens.joinToString(" • ").ifBlank { "Artista" }
    }

    private fun extractFlexColumnText(colEl: JsonElement?): String {
        val textObj = colEl?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
        return extractRunsText(textObj)
    }

    private fun extractBrowseEndpoint(element: JsonElement?): BrowseEndpointMeta? {
        if (element == null) return null
        var found: BrowseEndpointMeta? = null
        walkJson(element) { obj ->
            if (found != null) return@walkJson
            obj["browseEndpoint"]?.asObjectOrNull()?.let { endpoint ->
                val browseId = endpoint["browseId"]?.asStringOrNull()?.trim().orEmpty()
                if (browseId.isNotBlank()) {
                    val pageType = endpoint["browseEndpointContextSupportedConfigs"]
                        ?.asObjectOrNull()
                        ?.get("browseEndpointContextMusicConfig")
                        ?.asObjectOrNull()
                        ?.get("pageType")
                        ?.asStringOrNull()
                        ?.trim()
                        .orEmpty()
                    found = BrowseEndpointMeta(browseId = browseId, pageType = pageType)
                }
            }
        }
        return found
    }

    private fun extractRunsText(element: JsonElement?): String {
        val obj = element?.asObjectOrNull() ?: return ""
        obj["simpleText"]?.asStringOrNull()?.let { return it }
        val runs = obj["runs"]?.asArrayOrNull() ?: return ""
        return runs.mapNotNull { it.asObjectOrNull()?.get("text")?.asStringOrNull() }
            .joinToString("")
    }

    private fun extractBestThumbnailUrl(element: JsonElement?): String? {
        if (element == null) return null
        var bestUrl: String? = null
        var bestArea = -1
        walkJson(element) { obj ->
            val thumbs = obj["thumbnails"]?.asArrayOrNull() ?: return@walkJson
            thumbs.forEach { thumbEl ->
                val thumbObj = thumbEl.asObjectOrNull() ?: return@forEach
                val url = thumbObj["url"]?.asStringOrNull()?.trim().orEmpty()
                if (!url.startsWith("https://")) return@forEach
                val w = thumbObj["width"]?.asIntOrZero() ?: 0
                val h = thumbObj["height"]?.asIntOrZero() ?: 0
                val area = w * h
                if (area >= bestArea) {
                    bestArea = area
                    bestUrl = url
                }
            }
        }
        return bestUrl
    }

    private fun walkJson(element: JsonElement, visitor: (JsonObject) -> Unit) {
        when (element) {
            is JsonObject -> {
                visitor(element)
                element.values.forEach { child -> walkJson(child, visitor) }
            }
            is JsonArray -> {
                element.forEach { child -> walkJson(child, visitor) }
            }
            else -> Unit
        }
    }

    private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray
    private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.asIntOrZero(): Int? = (this as? JsonPrimitive)?.intOrNull

    private data class BrowseEndpointMeta(
        val browseId: String,
        val pageType: String
    )
}
