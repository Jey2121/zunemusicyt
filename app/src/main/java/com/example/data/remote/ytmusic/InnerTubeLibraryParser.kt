package com.example.data.remote.ytmusic

import com.example.domain.model.AudioFormat
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Playlist sincronizada o curada desde YouTube Music.
 */
data class RemoteYouTubePlaylist(
    val browseId: String,
    val title: String,
    val subtitle: String = "",
    val artworkUri: String? = null,
    val tracks: List<Track> = emptyList()
)

/**
 * Categoría oficial de "Estados de ánimo y géneros" (`FEmusic_moods_and_genres`) de YouTube Music.
 */
data class RemoteMoodCategory(
    val title: String,
    val browseId: String,
    val params: String,
    val sectionTitle: String = "",
    val stripeColorArgb: Long? = null
)

/**
 * Sección de playlists curadas dentro del detalle de un estado de ánimo en YouTube Music.
 */
data class RemoteMoodPlaylistSection(
    val title: String,
    val playlists: List<RemoteYouTubePlaylist>
)

/**
 * Respuesta estructurada del endpoint de detalle de una categoría de estado de ánimo.
 */
data class RemoteMoodCategoryDetail(
    val title: String,
    val sections: List<RemoteMoodPlaylistSection>
)

/**
 * Detalle completo de una playlist curada (cabecera + canciones) obtenido desde YouTube Music.
 */
data class RemotePlaylistDetail(
    val browseId: String,
    val title: String,
    val subtitle: String,
    val artworkUri: String?,
    val tracks: List<Track>
)

/**
 * Perfil autenticado extraído desde el endpoint `account/account_menu` de InnerTube.
 */
data class RemoteYouTubeAccountProfile(
    val name: String,
    val email: String,
    val avatarUrl: String
)

/**
 * Parser puro en Kotlin para respuestas JSON de InnerTube (`WEB_REMIX`):
 * - Extrae playlists de la biblioteca del usuario (`FEmusic_liked_playlists`).
 * - Extrae categorías oficiales de estados de ánimo y géneros (`FEmusic_moods_and_genres`).
 * - Extrae playlists y mezclas curadas por estado de ánimo (`browseId` + `params`).
 * - Extrae canciones de playlists, mezclas (`playlistPanelVideoRenderer`), "Música que me gusta" (`VLLM`) e historial (`FEmusic_history`).
 * - Extrae metadatos del perfil (`account_menu`).
 */
object InnerTubeLibraryParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
    private val DURATION_TOKEN_REGEX = Regex("^(\\d{1,2}:)?\\d{1,2}:\\d{2}$")

    /**
     * Parsea la respuesta de `browse("FEmusic_moods_and_genres")` extrayendo las categorías reales
     * (Estados de ánimo / Momentos y Géneros) junto con su `browseId`, `params` y color de acento.
     */
    fun parseMoodsAndGenresResponse(rawJson: String): List<RemoteMoodCategory> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val results = LinkedHashMap<String, RemoteMoodCategory>()

        walkJson(root) { obj ->
            obj["gridRenderer"]?.asObjectOrNull()?.let { grid ->
                val sectionTitle = extractRunsText(
                    grid["header"]
                        ?.asObjectOrNull()
                        ?.get("gridHeaderRenderer")
                        ?.asObjectOrNull()
                        ?.get("title")
                ).trim()
                val items = grid["items"]?.asArrayOrNull().orEmpty()
                items.forEach { itemEl ->
                    val btn = itemEl.asObjectOrNull()
                        ?.get("musicNavigationButtonRenderer")
                        ?.asObjectOrNull()
                        ?: return@forEach
                    val category = parseMoodNavigationButton(btn, sectionTitle) ?: return@forEach
                    if (!isMoodOrGenreCategoryEndpoint(category)) return@forEach
                    val key = "${category.browseId}::${category.params}"
                    results.putIfAbsent(key, category)
                }
            }

            obj["musicCarouselShelfRenderer"]?.asObjectOrNull()?.let { carousel ->
                val sectionTitle = extractRunsText(
                    carousel["header"]
                        ?.asObjectOrNull()
                        ?.get("musicCarouselShelfBasicHeaderRenderer")
                        ?.asObjectOrNull()
                        ?.get("title")
                ).trim()
                val contents = carousel["contents"]?.asArrayOrNull().orEmpty()
                contents.forEach { itemEl ->
                    val btn = itemEl.asObjectOrNull()
                        ?.get("musicNavigationButtonRenderer")
                        ?.asObjectOrNull()
                        ?: return@forEach
                    val category = parseMoodNavigationButton(btn, sectionTitle) ?: return@forEach
                    if (!isMoodOrGenreCategoryEndpoint(category)) return@forEach
                    val key = "${category.browseId}::${category.params}"
                    results.putIfAbsent(key, category)
                }
            }
        }

        // Respaldo por si YouTube Music renderiza botones fuera de gridRenderer o carousel
        if (results.isEmpty()) {
            walkJson(root) { obj ->
                val btn = obj["musicNavigationButtonRenderer"]?.asObjectOrNull() ?: return@walkJson
                val category = parseMoodNavigationButton(btn, sectionTitle = "") ?: return@walkJson
                if (!isMoodOrGenreCategoryEndpoint(category)) return@walkJson
                val key = "${category.browseId}::${category.params}"
                results.putIfAbsent(key, category)
            }
        }

        return results.values.toList()
    }

    /**
     * Respaldo sobre `browse("FEmusic_explore")`: extrae exclusivamente el estante de
     * "Estados de ánimo y géneros" (ignorando los accesos superiores de Explorar como
     * Novedades, Éxitos o Podcasts) devolviendo las categorías con su `browseId` y `params`.
     */
    fun parseMoodsAndGenresFromExploreResponse(rawJson: String): List<RemoteMoodCategory> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val results = LinkedHashMap<String, RemoteMoodCategory>()

        walkJson(root) { obj ->
            obj["musicCarouselShelfRenderer"]?.asObjectOrNull()?.let { carousel ->
                val sectionTitle = extractRunsText(
                    carousel["header"]
                        ?.asObjectOrNull()
                        ?.get("musicCarouselShelfBasicHeaderRenderer")
                        ?.asObjectOrNull()
                        ?.get("title")
                ).trim()
                val contents = carousel["contents"]?.asArrayOrNull().orEmpty()
                contents.forEach { itemEl ->
                    val btn = itemEl.asObjectOrNull()
                        ?.get("musicNavigationButtonRenderer")
                        ?.asObjectOrNull()
                        ?: return@forEach
                    val category = parseMoodNavigationButton(btn, sectionTitle) ?: return@forEach
                    if (!isStrictExploreMoodCategory(category)) return@forEach
                    val key = "${category.browseId}::${category.params}"
                    results.putIfAbsent(key, category)
                }
            }

            obj["gridRenderer"]?.asObjectOrNull()?.let { grid ->
                val sectionTitle = extractRunsText(
                    grid["header"]
                        ?.asObjectOrNull()
                        ?.get("gridHeaderRenderer")
                        ?.asObjectOrNull()
                        ?.get("title")
                ).trim()
                val items = grid["items"]?.asArrayOrNull().orEmpty()
                items.forEach { itemEl ->
                    val btn = itemEl.asObjectOrNull()
                        ?.get("musicNavigationButtonRenderer")
                        ?.asObjectOrNull()
                        ?: return@forEach
                    val category = parseMoodNavigationButton(btn, sectionTitle) ?: return@forEach
                    if (!isStrictExploreMoodCategory(category)) return@forEach
                    val key = "${category.browseId}::${category.params}"
                    results.putIfAbsent(key, category)
                }
            }
        }

        if (results.isEmpty()) {
            walkJson(root) { obj ->
                val btn = obj["musicNavigationButtonRenderer"]?.asObjectOrNull() ?: return@walkJson
                val category = parseMoodNavigationButton(btn, sectionTitle = "") ?: return@walkJson
                if (!isStrictExploreMoodCategory(category)) return@walkJson
                val key = "${category.browseId}::${category.params}"
                results.putIfAbsent(key, category)
            }
        }

        return results.values.toList()
    }

    /**
     * Parsea el detalle de un estado de ánimo (`browse(browseId, params)`) devolviendo todas las
     * secciones y playlists/mezclas curadas disponibles en YouTube Music.
     */
    fun parseMoodCategoryPlaylistsResponse(
        rawJson: String,
        fallbackTitle: String
    ): RemoteMoodCategoryDetail {
        if (rawJson.isBlank()) {
            return RemoteMoodCategoryDetail(title = fallbackTitle, sections = emptyList())
        }
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull()
            ?: return RemoteMoodCategoryDetail(title = fallbackTitle, sections = emptyList())

        var headerTitle = fallbackTitle
        walkJson(root) { obj ->
            if (headerTitle == fallbackTitle) {
                val musicHeader = obj["musicHeaderRenderer"]?.asObjectOrNull()
                    ?: obj["musicVisualHeaderRenderer"]?.asObjectOrNull()
                val parsed = extractRunsText(musicHeader?.get("title")).trim()
                if (parsed.isNotBlank()) {
                    headerTitle = parsed
                }
            }
        }

        val sections = mutableListOf<RemoteMoodPlaylistSection>()
        val globalSeenIds = HashSet<String>()

        walkJson(root) { obj ->
            obj["musicCarouselShelfRenderer"]?.asObjectOrNull()?.let { carousel ->
                val sectionTitle = extractRunsText(
                    carousel["header"]
                        ?.asObjectOrNull()
                        ?.get("musicCarouselShelfBasicHeaderRenderer")
                        ?.asObjectOrNull()
                        ?.get("title")
                ).trim().ifBlank { "Selecciones curadas" }

                val playlists = extractPlaylistsFromItemList(
                    items = carousel["contents"]?.asArrayOrNull().orEmpty(),
                    globalSeenIds = globalSeenIds
                )
                if (playlists.isNotEmpty()) {
                    sections += RemoteMoodPlaylistSection(
                        title = sectionTitle,
                        playlists = playlists
                    )
                }
            }

            obj["gridRenderer"]?.asObjectOrNull()?.let { grid ->
                val sectionTitle = extractRunsText(
                    grid["header"]
                        ?.asObjectOrNull()
                        ?.get("gridHeaderRenderer")
                        ?.asObjectOrNull()
                        ?.get("title")
                ).trim().ifBlank { "Playlists destacadas" }

                val playlists = extractPlaylistsFromItemList(
                    items = grid["items"]?.asArrayOrNull().orEmpty(),
                    globalSeenIds = globalSeenIds
                )
                if (playlists.isNotEmpty()) {
                    sections += RemoteMoodPlaylistSection(
                        title = sectionTitle,
                        playlists = playlists
                    )
                }
            }

            obj["musicShelfRenderer"]?.asObjectOrNull()?.let { shelf ->
                val sectionTitle = extractRunsText(shelf["title"]).trim()
                    .ifBlank { "Playlists recomendadas" }
                val playlists = extractPlaylistsFromItemList(
                    items = shelf["contents"]?.asArrayOrNull().orEmpty(),
                    globalSeenIds = globalSeenIds
                )
                if (playlists.isNotEmpty()) {
                    sections += RemoteMoodPlaylistSection(
                        title = sectionTitle,
                        playlists = playlists
                    )
                }
            }
        }

        if (sections.isEmpty()) {
            val flat = parsePlaylistsBrowseResponse(rawJson)
            if (flat.isNotEmpty()) {
                sections += RemoteMoodPlaylistSection(
                    title = "Playlists curadas",
                    playlists = flat
                )
            }
        }

        return RemoteMoodCategoryDetail(
            title = headerTitle,
            sections = sections
        )
    }

    /**
     * Parsea cabecera + listado completo de pistas de una playlist curada de YouTube Music.
     */
    fun parsePlaylistDetailResponse(
        rawJson: String,
        browseId: String,
        fallbackTitle: String,
        fallbackSubtitle: String = "",
        fallbackArtworkUri: String? = null
    ): RemotePlaylistDetail {
        if (rawJson.isBlank()) {
            return RemotePlaylistDetail(
                browseId = browseId,
                title = fallbackTitle,
                subtitle = fallbackSubtitle,
                artworkUri = fallbackArtworkUri,
                tracks = emptyList()
            )
        }
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull()
            ?: return RemotePlaylistDetail(
                browseId = browseId,
                title = fallbackTitle,
                subtitle = fallbackSubtitle,
                artworkUri = fallbackArtworkUri,
                tracks = emptyList()
            )

        var parsedTitle = fallbackTitle
        var parsedSubtitle = fallbackSubtitle
        var parsedArtwork = fallbackArtworkUri
        var parsedHeaderArtist = ""

        walkJson(root) { obj ->
            val header = obj["musicResponsiveHeaderRenderer"]?.asObjectOrNull()
                ?: obj["musicDetailHeaderRenderer"]?.asObjectOrNull()
                ?: return@walkJson

            val titleCandidate = extractRunsText(header["title"]).trim()
            if (titleCandidate.isNotBlank()) {
                parsedTitle = titleCandidate
            }

            val straplineArtist = extractRunsText(header["straplineTextOne"]).trim()
            if (straplineArtist.isNotBlank()) {
                parsedHeaderArtist = straplineArtist
            }

            val descriptionCandidate = extractRunsText(
                header["description"]
                    ?.asObjectOrNull()
                    ?.get("musicDescriptionShelfRenderer")
                    ?.asObjectOrNull()
                    ?.get("description")
                    ?: header["description"]
            ).trim()
            val subtitleCandidate = extractRunsText(header["subtitle"]).trim()
            val secondSubtitle = extractRunsText(header["secondSubtitle"]).trim()
            val resolvedSubtitle = listOf(descriptionCandidate, subtitleCandidate, secondSubtitle)
                .firstOrNull { it.isNotBlank() }
            if (!resolvedSubtitle.isNullOrBlank()) {
                parsedSubtitle = resolvedSubtitle
            }

            val artworkCandidate = extractBestThumbnailUrl(header["thumbnail"])
            if (!artworkCandidate.isNullOrBlank()) {
                parsedArtwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(artworkCandidate)
                    ?: artworkCandidate
            }
        }

        val rawTracks = parseTracksFromBrowseResponse(
            rawJson = rawJson,
            fallbackAlbum = parsedTitle.ifBlank { fallbackTitle }
        )

        val finalArtwork = parsedArtwork
            ?: rawTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri

        val tracks = rawTracks.map { track ->
            val resolvedTrackArt = track.artworkUri?.takeIf { it.isNotBlank() } ?: finalArtwork
            val resolvedTrackArtist = if (
                (track.artist.isBlank() || track.artist.equals("YouTube Music", ignoreCase = true)) &&
                parsedHeaderArtist.isNotBlank()
            ) {
                parsedHeaderArtist
            } else {
                track.artist
            }
            track.copy(
                artist = resolvedTrackArtist,
                artworkUri = resolvedTrackArt
            )
        }

        return RemotePlaylistDetail(
            browseId = browseId,
            title = parsedTitle.ifBlank { fallbackTitle },
            subtitle = parsedSubtitle,
            artworkUri = finalArtwork,
            tracks = tracks
        )
    }

    fun parsePlaylistsBrowseResponse(rawJson: String): List<RemoteYouTubePlaylist> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val results = LinkedHashMap<String, RemoteYouTubePlaylist>()

        walkJson(root) { obj ->
            obj["musicTwoRowItemRenderer"]?.asObjectOrNull()?.let { renderer ->
                parsePlaylistTwoRowRenderer(renderer)?.let { playlist ->
                    results.putIfAbsent(playlist.browseId, playlist)
                }
            }
            obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { renderer ->
                parsePlaylistListItemRenderer(renderer)?.let { playlist ->
                    results.putIfAbsent(playlist.browseId, playlist)
                }
            }
        }

        return results.values.toList()
    }

    fun parseTracksFromBrowseResponse(
        rawJson: String,
        fallbackAlbum: String = "YouTube Music"
    ): List<Track> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val tracksById = LinkedHashMap<String, Track>()

        walkJson(root) { obj ->
            obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { renderer ->
                parseTrackFromResponsiveListItem(renderer, fallbackAlbum)?.let { track ->
                    tracksById.putIfAbsent(track.id, track)
                }
            }
            obj["playlistPanelVideoRenderer"]?.asObjectOrNull()?.let { renderer ->
                parseTrackFromPlaylistPanelVideo(renderer, fallbackAlbum)?.let { track ->
                    tracksById.putIfAbsent(track.id, track)
                }
            }
            obj["musicTwoRowItemRenderer"]?.asObjectOrNull()?.let { renderer ->
                parseTrackFromTwoRowItem(renderer, fallbackAlbum)?.let { track ->
                    tracksById.putIfAbsent(track.id, track)
                }
            }
        }

        return tracksById.values.toList()
    }

    fun parseAccountMenuProfile(rawJson: String): RemoteYouTubeAccountProfile? {
        if (rawJson.isBlank()) return null
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return null
        var header: JsonObject? = null
        walkJson(root) { obj ->
            if (header == null) {
                header = obj["activeAccountHeaderRenderer"]?.asObjectOrNull()
            }
        }
        val active = header ?: return null
        val name = extractRunsText(active["accountName"]).trim()
        val rawEmail = extractRunsText(active["email"]).trim()
            .ifBlank { extractRunsText(active["channelHandle"]).trim() }
        val email = rawEmail.takeIf { it.contains("@") && !it.startsWith("@") }.orEmpty()
        val avatarUrl = extractBestThumbnailUrl(active["accountPhoto"]).orEmpty()

        if (name.isBlank() && email.isBlank() && avatarUrl.isBlank()) return null
        return RemoteYouTubeAccountProfile(
            name = name,
            email = email,
            avatarUrl = avatarUrl
        )
    }

    /**
     * Parsea los artistas seguidos/suscritos de la cuenta autenticada de YouTube Music
     * (`FEmusic_library_corpus_artists` / `FEmusic_library_corpus_track_artists`).
     */
    fun parseSubscribedArtistsResponse(
        rawJson: String,
        limit: Int = 80
    ): List<RemoteSearchArtist> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val artistsByKey = LinkedHashMap<String, RemoteSearchArtist>()

        walkJson(root) { obj ->
            if (artistsByKey.size >= limit) return@walkJson

            obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { renderer ->
                parseSubscribedArtistFromResponsiveItem(renderer)?.let { artist ->
                    val dedupKey = artist.browseId.ifBlank { artist.name.lowercase(java.util.Locale.ROOT) }
                    artistsByKey.putIfAbsent(dedupKey, artist)
                }
            }
            obj["musicTwoRowItemRenderer"]?.asObjectOrNull()?.let { renderer ->
                parseSubscribedArtistFromTwoRowItem(renderer)?.let { artist ->
                    val dedupKey = artist.browseId.ifBlank { artist.name.lowercase(java.util.Locale.ROOT) }
                    artistsByKey.putIfAbsent(dedupKey, artist)
                }
            }
        }

        return artistsByKey.values.take(limit)
    }

    /**
     * Parsea los álbumes guardados en la biblioteca online de la cuenta autenticada de YouTube Music
     * (`FEmusic_liked_albums`).
     */
    fun parseSavedAlbumsResponse(
        rawJson: String,
        limit: Int = 60
    ): List<RemoteArtistAlbum> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val albumsById = LinkedHashMap<String, RemoteArtistAlbum>()

        walkJson(root) { obj ->
            if (albumsById.size >= limit) return@walkJson

            obj["musicTwoRowItemRenderer"]?.asObjectOrNull()?.let { renderer ->
                parseSavedAlbumFromTwoRowItem(renderer)?.let { album ->
                    albumsById.putIfAbsent(album.browseId, album)
                }
            }
            obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { renderer ->
                parseSavedAlbumFromResponsiveItem(renderer)?.let { album ->
                    albumsById.putIfAbsent(album.browseId, album)
                }
            }
        }

        return albumsById.values.take(limit)
    }

    private fun parseSubscribedArtistFromResponsiveItem(renderer: JsonObject): RemoteSearchArtist? {
        val rawBrowseId = renderer["navigationEndpoint"]
            ?.asObjectOrNull()
            ?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?.get("browseId")
            ?.asStringOrNull()
            ?.trim()
            .orEmpty()
        val pageType = renderer["navigationEndpoint"]
            ?.asObjectOrNull()
            ?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?.get("browseEndpointContextSupportedConfigs")
            ?.asObjectOrNull()
            ?.get("browseEndpointContextMusicConfig")
            ?.asObjectOrNull()
            ?.get("pageType")
            ?.asStringOrNull()
            .orEmpty()

        val normalizedId = normalizeSubscribedArtistBrowseId(rawBrowseId, pageType) ?: return null
        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val name = extractColumnTextRuns(flexColumns.getOrNull(0)).joinToString("").trim()
        if (name.isBlank()) return null

        val subtitle = extractColumnTextRuns(flexColumns.getOrNull(1))
            .joinToString("")
            .trim()
            .ifBlank { "Suscrito en YouTube Music" }
        val avatarUrl = extractBestThumbnailUrl(renderer["thumbnail"])

        return RemoteSearchArtist(
            browseId = normalizedId,
            name = name,
            subtitle = subtitle,
            avatarUrl = avatarUrl
        )
    }

    private fun parseSubscribedArtistFromTwoRowItem(renderer: JsonObject): RemoteSearchArtist? {
        val browseEndpoint = renderer["navigationEndpoint"]
            ?.asObjectOrNull()
            ?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?: return null
        val rawBrowseId = browseEndpoint["browseId"]?.asStringOrNull()?.trim().orEmpty()
        val pageType = browseEndpoint["browseEndpointContextSupportedConfigs"]
            ?.asObjectOrNull()
            ?.get("browseEndpointContextMusicConfig")
            ?.asObjectOrNull()
            ?.get("pageType")
            ?.asStringOrNull()
            .orEmpty()

        val normalizedId = normalizeSubscribedArtistBrowseId(rawBrowseId, pageType) ?: return null
        val name = extractRunsText(renderer["title"]).trim()
        if (name.isBlank()) return null

        val subtitle = extractRunsText(renderer["subtitle"]).trim()
            .ifBlank { "Suscrito en YouTube Music" }
        val avatarUrl = extractBestThumbnailUrl(renderer["thumbnailRenderer"])

        return RemoteSearchArtist(
            browseId = normalizedId,
            name = name,
            subtitle = subtitle,
            avatarUrl = avatarUrl
        )
    }

    private fun normalizeSubscribedArtistBrowseId(rawBrowseId: String, pageType: String): String? {
        if (rawBrowseId.isBlank()) return null
        val isArtistType = pageType.contains("ARTIST", ignoreCase = true) ||
            pageType.contains("USER_CHANNEL", ignoreCase = true)
        return when {
            rawBrowseId.startsWith("MPLAUC") -> rawBrowseId.removePrefix("MPLA")
            rawBrowseId.startsWith("UC") -> rawBrowseId
            isArtistType && !rawBrowseId.startsWith("FEmusic_") -> rawBrowseId
            else -> null
        }
    }

    private fun parseSavedAlbumFromTwoRowItem(renderer: JsonObject): RemoteArtistAlbum? {
        val browseEndpoint = renderer["navigationEndpoint"]
            ?.asObjectOrNull()
            ?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?: return null
        val rawBrowseId = browseEndpoint["browseId"]?.asStringOrNull()?.trim().orEmpty()
        val pageType = browseEndpoint["browseEndpointContextSupportedConfigs"]
            ?.asObjectOrNull()
            ?.get("browseEndpointContextMusicConfig")
            ?.asObjectOrNull()
            ?.get("pageType")
            ?.asStringOrNull()
            .orEmpty()
        val isAlbum = rawBrowseId.startsWith("MPREb") ||
            rawBrowseId.startsWith("OLAK") ||
            pageType.equals("MUSIC_PAGE_TYPE_ALBUM", ignoreCase = true)
        if (!isAlbum || rawBrowseId.isBlank()) return null

        val title = extractRunsText(renderer["title"]).trim()
        if (title.isBlank()) return null

        val rawSubtitle = extractRunsText(renderer["subtitle"]).trim()
        val year = Regex("\\b(19|20)\\d{2}\\b").find(rawSubtitle)?.value.orEmpty()
        val artistPart = rawSubtitle
            .split("•", "·")
            .map { it.trim() }
            .filter { token ->
                token.isNotBlank() &&
                    token != year &&
                    !token.equals("Album", ignoreCase = true) &&
                    !token.equals("Álbum", ignoreCase = true) &&
                    !token.equals("EP", ignoreCase = true) &&
                    !token.equals("Single", ignoreCase = true) &&
                    !token.equals("Sencillo", ignoreCase = true)
            }
            .firstOrNull()
            .orEmpty()
            .ifBlank { "YouTube Music" }

        return RemoteArtistAlbum(
            browseId = rawBrowseId,
            title = title,
            year = year,
            subtitle = artistPart,
            artworkUri = extractBestThumbnailUrl(renderer["thumbnailRenderer"])
        )
    }

    private fun parseSavedAlbumFromResponsiveItem(renderer: JsonObject): RemoteArtistAlbum? {
        val browseEndpoint = renderer["navigationEndpoint"]
            ?.asObjectOrNull()
            ?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?: return null
        val rawBrowseId = browseEndpoint["browseId"]?.asStringOrNull()?.trim().orEmpty()
        val pageType = browseEndpoint["browseEndpointContextSupportedConfigs"]
            ?.asObjectOrNull()
            ?.get("browseEndpointContextMusicConfig")
            ?.asObjectOrNull()
            ?.get("pageType")
            ?.asStringOrNull()
            .orEmpty()
        val isAlbum = rawBrowseId.startsWith("MPREb") ||
            rawBrowseId.startsWith("OLAK") ||
            pageType.equals("MUSIC_PAGE_TYPE_ALBUM", ignoreCase = true)
        if (!isAlbum || rawBrowseId.isBlank()) return null

        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val title = extractColumnTextRuns(flexColumns.getOrNull(0)).joinToString("").trim()
        if (title.isBlank()) return null

        val rawSubtitle = extractColumnTextRuns(flexColumns.getOrNull(1)).joinToString("").trim()
        val year = Regex("\\b(19|20)\\d{2}\\b").find(rawSubtitle)?.value.orEmpty()
        val artistPart = rawSubtitle
            .split("•", "·")
            .map { it.trim() }
            .filter { token ->
                token.isNotBlank() &&
                    token != year &&
                    !token.equals("Album", ignoreCase = true) &&
                    !token.equals("Álbum", ignoreCase = true) &&
                    !token.equals("EP", ignoreCase = true) &&
                    !token.equals("Single", ignoreCase = true) &&
                    !token.equals("Sencillo", ignoreCase = true)
            }
            .firstOrNull()
            .orEmpty()
            .ifBlank { "YouTube Music" }

        return RemoteArtistAlbum(
            browseId = rawBrowseId,
            title = title,
            year = year,
            subtitle = artistPart,
            artworkUri = extractBestThumbnailUrl(renderer["thumbnail"])
        )
    }

    private fun parseMoodNavigationButton(
        btn: JsonObject,
        sectionTitle: String
    ): RemoteMoodCategory? {
        val title = extractRunsText(btn["buttonText"]).trim()
        if (title.isBlank()) return null
        val browseEndpoint = btn["clickCommand"]
            ?.asObjectOrNull()
            ?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?: btn["navigationEndpoint"]
                ?.asObjectOrNull()
                ?.get("browseEndpoint")
                ?.asObjectOrNull()
            ?: return null
        val browseId = browseEndpoint["browseId"]?.asStringOrNull()?.trim().orEmpty()
        val params = browseEndpoint["params"]?.asStringOrNull()?.trim().orEmpty()
        if (browseId.isBlank()) return null
        val stripeColor = btn["solid"]
            ?.asObjectOrNull()
            ?.get("leftStripeColor")
            ?.asLongOrNull()

        return RemoteMoodCategory(
            title = title,
            browseId = browseId,
            params = params,
            sectionTitle = sectionTitle,
            stripeColorArgb = stripeColor
        )
    }

    private fun isMoodOrGenreCategoryEndpoint(category: RemoteMoodCategory): Boolean {
        val id = category.browseId
        if (id in NON_CATEGORY_EXPLORE_BROWSE_IDS) return false
        return id == "FEmusic_moods_and_genres_category" ||
            category.params.isNotBlank() ||
            category.stripeColorArgb != null
    }

    private fun isStrictExploreMoodCategory(category: RemoteMoodCategory): Boolean {
        val id = category.browseId
        if (id in NON_CATEGORY_EXPLORE_BROWSE_IDS) return false
        return id == "FEmusic_moods_and_genres_category" ||
            (category.params.isNotBlank() && category.stripeColorArgb != null)
    }

    private val NON_CATEGORY_EXPLORE_BROWSE_IDS = setOf(
        "FEmusic_explore",
        "FEmusic_moods_and_genres",
        "FEmusic_charts",
        "FEmusic_new_releases",
        "FEmusic_new_releases_albums",
        "FEmusic_new_releases_videos",
        "FEmusic_podcasts",
        "FEmusic_home"
    )

    private fun extractPlaylistsFromItemList(
        items: List<JsonElement>,
        globalSeenIds: MutableSet<String>
    ): List<RemoteYouTubePlaylist> {
        val playlists = mutableListOf<RemoteYouTubePlaylist>()
        items.forEach { itemEl ->
            val obj = itemEl.asObjectOrNull() ?: return@forEach
            val parsed = obj["musicTwoRowItemRenderer"]?.asObjectOrNull()
                ?.let(::parsePlaylistTwoRowRenderer)
                ?: obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()
                    ?.let(::parsePlaylistListItemRenderer)
            if (parsed != null && globalSeenIds.add(parsed.browseId)) {
                playlists += parsed
            }
        }
        return playlists
    }

    private fun parsePlaylistTwoRowRenderer(renderer: JsonObject): RemoteYouTubePlaylist? {
        val normalizedBrowseId = extractPlaylistBrowseId(renderer) ?: return null
        val title = extractRunsText(renderer["title"]).trim()
        if (title.isBlank()) return null

        val subtitle = extractRunsText(renderer["subtitle"]).trim()
        val artworkUri = extractBestThumbnailUrl(renderer["thumbnailRenderer"])

        return RemoteYouTubePlaylist(
            browseId = normalizedBrowseId,
            title = title,
            subtitle = subtitle,
            artworkUri = artworkUri
        )
    }

    private fun parsePlaylistListItemRenderer(renderer: JsonObject): RemoteYouTubePlaylist? {
        val normalizedBrowseId = extractPlaylistBrowseId(renderer) ?: return null
        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val title = flexColumns.getOrNull(0)
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
            ?.let(::extractRunsText)
            ?.trim()
            .orEmpty()
        if (title.isBlank()) return null

        val subtitle = flexColumns.getOrNull(1)
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
            ?.let(::extractRunsText)
            ?.trim()
            .orEmpty()

        val artworkUri = extractBestThumbnailUrl(renderer["thumbnail"])

        return RemoteYouTubePlaylist(
            browseId = normalizedBrowseId,
            title = title,
            subtitle = subtitle,
            artworkUri = artworkUri
        )
    }

    private fun extractPlaylistBrowseId(renderer: JsonObject): String? {
        val nav = renderer["navigationEndpoint"]?.asObjectOrNull()
        val rawBrowseId = nav?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?.get("browseId")
            ?.asStringOrNull()
            ?.trim()
            .orEmpty()
        normalizePlaylistBrowseId(rawBrowseId)?.let { return it }

        val watchPlaylistId = nav?.get("watchPlaylistEndpoint")
            ?.asObjectOrNull()
            ?.get("playlistId")
            ?.asStringOrNull()
            ?.trim()
            .orEmpty()
        normalizePlaylistBrowseId(watchPlaylistId)?.let { return it }

        val watchEndpointPlaylistId = nav?.get("watchEndpoint")
            ?.asObjectOrNull()
            ?.get("playlistId")
            ?.asStringOrNull()
            ?.trim()
            .orEmpty()
        normalizePlaylistBrowseId(watchEndpointPlaylistId)?.let { return it }

        // También busca el botón de reproducción superpuesto en carátulas de playlists curadas
        var overlayPlaylistId: String? = null
        renderer["thumbnailOverlay"]?.let { overlay ->
            walkJson(overlay) { obj ->
                if (overlayPlaylistId != null) return@walkJson
                val pid = obj["watchPlaylistEndpoint"]?.asObjectOrNull()?.get("playlistId")?.asStringOrNull()?.trim()
                    ?: obj["watchEndpoint"]?.asObjectOrNull()?.get("playlistId")?.asStringOrNull()?.trim()
                if (!pid.isNullOrBlank()) {
                    overlayPlaylistId = normalizePlaylistBrowseId(pid)
                }
            }
        }
        return overlayPlaylistId
    }

    private fun parseTrackFromResponsiveListItem(
        renderer: JsonObject,
        fallbackAlbum: String
    ): Track? {
        val videoId = extractVideoIdFromRenderer(renderer) ?: return null
        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val titleRuns = extractColumnTextRuns(flexColumns.getOrNull(0))
        val title = titleRuns.joinToString("").trim()
        if (title.isBlank()) return null

        val secondaryRuns = extractColumnTextRuns(flexColumns.getOrNull(1))
        val tertiaryRuns = extractColumnTextRuns(flexColumns.getOrNull(2))
        val fixedRuns = renderer["fixedColumns"]?.asArrayOrNull()
            ?.flatMap { col ->
                extractRunsList(
                    col.asObjectOrNull()
                        ?.get("musicResponsiveListItemFixedColumnRenderer")
                        ?.asObjectOrNull()
                        ?.get("text")
                )
            }
            .orEmpty()

        val metaTokens = (secondaryRuns + tertiaryRuns)
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "•" && it != "·" && it != "-" }

        val durationToken = (fixedRuns + metaTokens).firstOrNull { DURATION_TOKEN_REGEX.matches(it) }
        val durationMs = parseDurationMs(durationToken)

        val cleanedMeta = metaTokens.filterNot { token ->
            DURATION_TOKEN_REGEX.matches(token) ||
                token.equals("Song", ignoreCase = true) ||
                token.equals("Canción", ignoreCase = true) ||
                token.equals("Video", ignoreCase = true) ||
                token.contains("plays", ignoreCase = true) ||
                token.contains("reproducciones", ignoreCase = true) ||
                token.contains("views", ignoreCase = true)
        }

        val artist = cleanedMeta.firstOrNull().orEmpty().ifBlank { "YouTube Music" }
        val album = cleanedMeta.getOrNull(1).orEmpty().ifBlank { fallbackAlbum }
        val artworkUri = extractBestThumbnailUrl(renderer["thumbnail"])

        return Track(
            id = Track.youtubeId(videoId),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            source = TrackSource.YOUTUBE_MUSIC,
            mediaUri = "https://music.youtube.com/watch?v=$videoId",
            artworkUri = artworkUri,
            videoId = videoId,
            audioFormat = AudioFormat.OPUS
        )
    }

    private fun parseTrackFromPlaylistPanelVideo(
        renderer: JsonObject,
        fallbackAlbum: String
    ): Track? {
        val videoId = renderer["videoId"]?.asStringOrNull()?.trim()
            ?.takeIf { VIDEO_ID_REGEX.matches(it) }
            ?: extractVideoIdFromRenderer(renderer)
            ?: return null

        val title = extractRunsText(renderer["title"]).trim()
        if (title.isBlank()) return null

        val bylineTokens = extractRunsList(renderer["longBylineText"])
            .ifEmpty { extractRunsList(renderer["shortBylineText"]) }
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "•" && it != "·" && it != "-" }
            .filterNot { DURATION_TOKEN_REGEX.matches(it) }

        val artist = bylineTokens.firstOrNull().orEmpty().ifBlank { "YouTube Music" }
        val album = bylineTokens.getOrNull(1).orEmpty().ifBlank { fallbackAlbum }
        val durationText = extractRunsText(renderer["lengthText"]).trim()
        val durationMs = parseDurationMs(durationText)
        val artworkUri = extractBestThumbnailUrl(renderer["thumbnail"])

        return Track(
            id = Track.youtubeId(videoId),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            source = TrackSource.YOUTUBE_MUSIC,
            mediaUri = "https://music.youtube.com/watch?v=$videoId",
            artworkUri = artworkUri,
            videoId = videoId,
            audioFormat = AudioFormat.OPUS
        )
    }

    private fun parseTrackFromTwoRowItem(
        renderer: JsonObject,
        fallbackAlbum: String
    ): Track? {
        val watchVideoId = renderer["navigationEndpoint"]
            ?.asObjectOrNull()
            ?.get("watchEndpoint")
            ?.asObjectOrNull()
            ?.get("videoId")
            ?.asStringOrNull()
            ?.trim()
            ?.takeIf { VIDEO_ID_REGEX.matches(it) }
            ?: return null

        val title = extractRunsText(renderer["title"]).trim()
        if (title.isBlank()) return null

        val subtitleTokens = extractRunsList(renderer["subtitle"])
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "•" && it != "·" }
            .filterNot {
                it.equals("Song", ignoreCase = true) ||
                    it.equals("Canción", ignoreCase = true) ||
                    it.equals("Video", ignoreCase = true)
            }

        val artist = subtitleTokens.firstOrNull().orEmpty().ifBlank { "YouTube Music" }
        val artworkUri = extractBestThumbnailUrl(renderer["thumbnailRenderer"])

        return Track(
            id = Track.youtubeId(watchVideoId),
            title = title,
            artist = artist,
            album = fallbackAlbum,
            durationMs = 0L,
            source = TrackSource.YOUTUBE_MUSIC,
            mediaUri = "https://music.youtube.com/watch?v=$watchVideoId",
            artworkUri = artworkUri,
            videoId = watchVideoId,
            audioFormat = AudioFormat.OPUS
        )
    }

    private fun normalizePlaylistBrowseId(rawBrowseId: String): String? {
        if (rawBrowseId.isBlank()) return null
        if (rawBrowseId == "VLSE" || rawBrowseId == "SE") return null // Episodios guardados no musicales
        return when {
            rawBrowseId == "LM" -> "VLLM"
            rawBrowseId.startsWith("VL") && rawBrowseId.length > 2 -> rawBrowseId
            rawBrowseId.startsWith("MPREb") -> rawBrowseId
            rawBrowseId.startsWith("PL") ||
                rawBrowseId.startsWith("OLAK") ||
                rawBrowseId.startsWith("RDCLAK") ||
                rawBrowseId.startsWith("RDAMPL") ||
                rawBrowseId.startsWith("RDAMVM") -> "VL$rawBrowseId"
            else -> null
        }
    }

    private fun extractVideoIdFromRenderer(renderer: JsonObject): String? {
        renderer["playlistItemData"]
            ?.asObjectOrNull()
            ?.get("videoId")
            ?.asStringOrNull()
            ?.trim()
            ?.takeIf { VIDEO_ID_REGEX.matches(it) }
            ?.let { return it }

        var found: String? = null
        walkJson(renderer) { obj ->
            if (found != null) return@walkJson
            obj["watchEndpoint"]?.asObjectOrNull()?.get("videoId")?.asStringOrNull()?.trim()?.let { id ->
                if (VIDEO_ID_REGEX.matches(id)) {
                    found = id
                }
            }
        }
        return found
    }

    private fun extractColumnTextRuns(columnElement: JsonElement?): List<String> {
        val textElement = columnElement
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
        return extractRunsList(textElement)
    }

    private fun extractRunsList(element: JsonElement?): List<String> {
        val obj = element?.asObjectOrNull() ?: return emptyList()
        obj["simpleText"]?.asStringOrNull()?.let { simple ->
            return listOf(simple)
        }
        val runs = obj["runs"]?.asArrayOrNull() ?: return emptyList()
        return runs.mapNotNull { run ->
            run.asObjectOrNull()?.get("text")?.asStringOrNull()
        }
    }

    private fun extractRunsText(element: JsonElement?): String {
        return extractRunsList(element).joinToString("")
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
        return InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(bestUrl)
    }

    fun parseDurationMs(durationText: String?): Long {
        if (durationText.isNullOrBlank()) return 0L
        val parts = durationText.trim().split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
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
    private fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.longOrNull
}
