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
import java.text.Normalizer
import java.util.Locale
import kotlin.math.log10

/**
 * Resultado ligero en memoria de `music/get_search_suggestions` (sin caché persistente).
 */
data class SearchSuggestionsResult(
    val textSuggestions: List<String> = emptyList(),
    val topSong: Track? = null,
    val artists: List<RemoteSearchArtist> = emptyList()
)

/**
 * Candidato musical extraído de la API InnerTube `youtubei/v1/search` (`WEB_REMIX`) junto con
 * sus señales oficiales (tipo ATV/OMV/UGC, resultado principal, artista verificado, álbum y
 * conteo de reproducciones) para ordenamiento estricto de contenido oficial.
 */
internal data class ParsedOfficialSearchTrack(
    val track: Track,
    val musicVideoType: String = "",
    val isTopResult: Boolean = false,
    val isFromSongsShelf: Boolean = false,
    val hasVerifiedArtistEndpoint: Boolean = false,
    val hasAlbumEndpoint: Boolean = false,
    val playCountEstimate: Long = 0L,
    val originalPosition: Int = 0
) {
    val isAtv: Boolean
        get() = musicVideoType == MUSIC_VIDEO_TYPE_ATV

    val isOmv: Boolean
        get() = musicVideoType == MUSIC_VIDEO_TYPE_OMV

    val isUgc: Boolean
        get() = musicVideoType == MUSIC_VIDEO_TYPE_UGC

    companion object {
        const val MUSIC_VIDEO_TYPE_ATV = "MUSIC_VIDEO_TYPE_ATV"
        const val MUSIC_VIDEO_TYPE_OMV = "MUSIC_VIDEO_TYPE_OMV"
        const val MUSIC_VIDEO_TYPE_UGC = "MUSIC_VIDEO_TYPE_UGC"
        const val MUSIC_VIDEO_TYPE_PODCAST = "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"
    }
}

/**
 * Parser y motor de ranking oficial para búsquedas de YouTube Music sobre InnerTube (`WEB_REMIX`):
 * 1. Extrae canciones oficiales del filtro estricto `songs` (`EgWKAQIIAWoKEAkQBRAKEAMQBA==`) y
 *    del bloque "Resultado principal" (`musicCardShelfRenderer`) + estante "Canciones".
 * 2. Extrae metadatos precisos: título oficial, artista(s) verificado(s) (`MUSIC_PAGE_TYPE_ARTIST`),
 *    álbum / banda sonora (`MUSIC_PAGE_TYPE_ALBUM`), reproducciones y carátula en alta resolución
 *    (`w544-h544-l90-rj`).
 * 3. Filtra y penaliza covers aficionados, videos UGC y contenido no musical cuando existen
 *    pistas oficiales verificadas.
 */
internal object InnerTubeOfficialSearchParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
    private val DURATION_TOKEN_REGEX = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")
    private val GOOGLE_THUMB_SIZE_REGEX = Regex("=[ws]\\d+(-h\\d+)?[^&\\s]*$")
    private val PLAY_COUNT_REGEX = Regex(
        pattern = """(\d+(?:[.,]\d+)?)\s*([kmb]|mil|m\b)?\s*(?:plays|reproducciones|views|vistas|visualizaciones)""",
        option = RegexOption.IGNORE_CASE
    )
    private const val LYRICS_SEARCH_MIN_WORDS = 4
    private const val LYRICS_SEARCH_SAMPLE_SIZE = 5
    private const val LYRICS_SEARCH_HIGH_MATCH_RATIO = 0.5
    private const val LYRICS_SEARCH_MAX_AVG_MATCH_RATIO = 0.35

    private val AMATEUR_OR_NON_OFFICIAL_PATTERNS = listOf(
        "cover",
        "karaoke",
        "nightcore",
        "slowed",
        "reverb",
        "sped up",
        "8d audio",
        "lyric video",
        "lyrics video",
        "letra",
        "parody",
        "parodia",
        "tutorial",
        "guitar lesson",
        "piano tutorial",
        "drum cover",
        "piano cover",
        "guitar cover",
        "acoustic cover",
        "vocal cover",
        "reaction",
        "reaccion",
        "fan made",
        "fanmade",
        "amv",
        "mashup",
        "tiktok version",
        "1 hour",
        "1 hora",
        "looped",
        "bass boosted",
        "chipmunk"
    )

    private val SOUNDTRACK_OR_OFFICIAL_HINTS = listOf(
        "original motion picture soundtrack",
        "soundtrack",
        "banda sonora",
        "deluxe",
        "remastered",
        "official audio",
        "single"
    )

    /**
     * Mejora URLs de miniaturas de YouTube Music (`lh3.googleusercontent.com` / `yt3.ggpht.com`)
     * a alta resolución cuadrada (`544x544`) y eleva miniaturas `i.ytimg.com` de baja calidad.
     */
    fun upgradeThumbnailUrlToHighRes(url: String?): String? {
        val raw = url?.trim().orEmpty()
        if (!raw.startsWith("https://")) return null

        val isGoogleArtHost = raw.contains("lh3.googleusercontent.com", ignoreCase = true) ||
            raw.contains("yt3.ggpht.com", ignoreCase = true) ||
            raw.contains("yt3.googleusercontent.com", ignoreCase = true)
        if (isGoogleArtHost) {
            return if (GOOGLE_THUMB_SIZE_REGEX.containsMatchIn(raw)) {
                raw.replace(GOOGLE_THUMB_SIZE_REGEX, "=w544-h544-l90-rj")
            } else if (!raw.contains("=")) {
                "$raw=w544-h544-l90-rj"
            } else {
                raw
            }
        }

        if (raw.contains("i.ytimg.com/vi/", ignoreCase = true)) {
            return raw
                .replace("/default.jpg", "/hqdefault.jpg")
                .replace("/mqdefault.jpg", "/hqdefault.jpg")
        }

        return raw
    }

    /**
     * Parsea una respuesta JSON de `youtubei/v1/search` (`WEB_REMIX`).
     * - Si [isStrictSongsFilter] es `true`, extrae todas las pistas devueltas por el filtro `songs`.
     * - Si [isStrictSongsFilter] es `false`, extrae únicamente el bloque "Resultado principal"
     *   (`musicCardShelfRenderer`) y el estante oficial de "Canciones" / "Songs", ignorando
     *   explícitamente estantes de Videos, Podcasts, Episodios o Playlists de la comunidad.
     */
    fun parseSearchResponse(
        rawJson: String,
        isStrictSongsFilter: Boolean
    ): List<ParsedOfficialSearchTrack> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()

        val candidates = mutableListOf<ParsedOfficialSearchTrack>()
        var position = 0

        walkJson(root) { obj ->
            // 1. Bloque "Resultado principal" (musicCardShelfRenderer)
            obj["musicCardShelfRenderer"]?.asObjectOrNull()?.let { cardRenderer ->
                parseTopResultCardRenderer(cardRenderer, position)?.let { topTrack ->
                    candidates += topTrack
                    position++
                }
                // Si el Resultado principal es un artista o álbum con pistas destacadas en `contents`,
                // extraemos esas canciones oficiales con alta prioridad.
                cardRenderer["contents"]?.asArrayOrNull()?.forEach { childEl ->
                    val itemRenderer = childEl.asObjectOrNull()
                        ?.get("musicResponsiveListItemRenderer")
                        ?.asObjectOrNull()
                        ?: return@forEach
                    parseResponsiveSongItem(
                        renderer = itemRenderer,
                        isTopResult = true,
                        isFromSongsShelf = true,
                        position = position
                    )?.let { subTrack ->
                        candidates += subTrack
                        position++
                    }
                }
            }

            // 2. Estantes de resultados (musicShelfRenderer)
            obj["musicShelfRenderer"]?.asObjectOrNull()?.let { shelf ->
                val shelfTitle = extractRunsText(shelf["title"]).trim()
                val isAllowedShelf = isStrictSongsFilter || isOfficialSongsShelfTitle(shelfTitle)
                if (!isAllowedShelf) return@let

                val contents = shelf["contents"]?.asArrayOrNull().orEmpty()
                contents.forEach { itemEl ->
                    val renderer = itemEl.asObjectOrNull()
                        ?.get("musicResponsiveListItemRenderer")
                        ?.asObjectOrNull()
                        ?: return@forEach

                    parseResponsiveSongItem(
                        renderer = renderer,
                        isTopResult = false,
                        isFromSongsShelf = true,
                        position = position
                    )?.let { parsed ->
                        candidates += parsed
                        position++
                    }
                }
            }
        }

        return candidates
    }

    /**
     * Combina y ordena los candidatos de búsqueda priorizando estrictamente:
     * 1. Canciones oficiales (`MUSIC_VIDEO_TYPE_ATV`) y Resultado principal verificado.
     * 2. Relevancia respecto a la consulta del usuario + popularidad (`playCountEstimate`).
     * 3. Exclusión de covers aficionados / videos UGC cuando existen canciones oficiales.
     */
    fun mergeAndRankOfficialTracks(
        query: String,
        strictSongsCandidates: List<ParsedOfficialSearchTrack>,
        topResultCandidates: List<ParsedOfficialSearchTrack>,
        limit: Int,
        preserveOriginalOrderOnLyricsMatch: Boolean = false
    ): List<Track> {
        if (strictSongsCandidates.isEmpty() && topResultCandidates.isEmpty()) return emptyList()

        val orderedCandidates = if (preserveOriginalOrderOnLyricsMatch) {
            // Respeta el "Resultado principal" de YouTube Music y luego el orden nativo del catálogo
            // sin priorizar títulos solo por coincidir con la búsqueda (compatible con letras).
            val topCards = topResultCandidates.filter { it.isTopResult }
            val otherGeneral = topResultCandidates.filterNot { it.isTopResult }
            topCards + strictSongsCandidates + otherGeneral
        } else {
            topResultCandidates + strictSongsCandidates
        }

        val mergedByVideoId = LinkedHashMap<String, ParsedOfficialSearchTrack>()
        orderedCandidates.forEach { candidate ->
            val videoId = candidate.track.videoId?.takeIf { it.isNotBlank() } ?: candidate.track.id
            val existing = mergedByVideoId[videoId]
            mergedByVideoId[videoId] = if (existing == null) {
                candidate
            } else {
                mergeDuplicateCandidate(existing, candidate)
            }
        }

        if (preserveOriginalOrderOnLyricsMatch) {
            return mergedByVideoId.values
                .take(limit)
                .map { it.track }
        }

        val normalizedQuery = normalizeText(query)
        val queryTokens = tokenize(normalizedQuery)

        val scored = mergedByVideoId.values.map { candidate ->
            val amateur = isLikelyAmateurOrCover(candidate.track, normalizedQuery)
            val isOfficialCatalog = candidate.isAtv ||
                candidate.isOmv ||
                (candidate.isFromSongsShelf && !candidate.isUgc && !amateur &&
                    (candidate.hasVerifiedArtistEndpoint || candidate.hasAlbumEndpoint || isGoogleMusicSquareArt(candidate.track.artworkUri)))

            val score = computeOfficialRelevanceScore(
                candidate = candidate,
                normalizedQuery = normalizedQuery,
                queryTokens = queryTokens,
                isAmateur = amateur
            )
            ScoredCandidate(
                candidate = candidate,
                isOfficial = isOfficialCatalog && !amateur && !candidate.isUgc,
                isAmateurOrUgc = amateur || candidate.isUgc,
                score = score
            )
        }

        val officialOnly = scored
            .filter { it.isOfficial }
            .sortedByDescending { it.score }

        val finalOrdered = if (officialOnly.size >= 3) {
            // Cuando hay suficientes pistas oficiales verificadas, excluimos por completo videos UGC y covers
            officialOnly
        } else {
            // Siempre colocamos las pistas oficiales primero; los demás quedan relegados al final
            scored.sortedWith(
                compareByDescending<ScoredCandidate> { it.isOfficial }
                    .thenBy { it.isAmateurOrUgc }
                    .thenByDescending { it.score }
            )
        }

        return finalOrdered
            .take(limit)
            .map { it.candidate.track }
    }

    /**
     * Parsea la respuesta de `music/get_search_suggestions` de YouTube Music:
     * - Hasta [maxTexts] sugerencias de texto (`searchSuggestionRenderer`).
     * - La mejor canción (1) (`musicResponsiveListItemRenderer` con `watchEndpoint`).
     * - Hasta [maxArtists] artistas (`musicResponsiveListItemRenderer` con `browseEndpoint` de artista).
     */
    fun parseSearchSuggestionsResponse(
        rawJson: String,
        maxTexts: Int = 4,
        maxArtists: Int = 2
    ): SearchSuggestionsResult {
        if (rawJson.isBlank()) return SearchSuggestionsResult()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull()
            ?: return SearchSuggestionsResult()

        val textSuggestions = ArrayList<String>(maxTexts)
        val seenTexts = HashSet<String>(maxTexts)
        var topSong: Track? = null
        val artists = ArrayList<RemoteSearchArtist>(maxArtists)
        val seenArtists = HashSet<String>(maxArtists)

        walkJson(root) { obj ->
            val section = obj["searchSuggestionsSectionRenderer"]?.asObjectOrNull() ?: return@walkJson
            val items = section["contents"]?.asArrayOrNull().orEmpty()
            for (itemEl in items) {
                val itemObj = itemEl.asObjectOrNull() ?: continue

                itemObj["searchSuggestionRenderer"]?.asObjectOrNull()?.let { suggestionRenderer ->
                    if (textSuggestions.size < maxTexts) {
                        val suggestionText = extractRunsText(suggestionRenderer["suggestion"])
                            .ifBlank {
                                suggestionRenderer["navigationEndpoint"]
                                    ?.asObjectOrNull()
                                    ?.get("searchEndpoint")
                                    ?.asObjectOrNull()
                                    ?.get("query")
                                    ?.asStringOrNull()
                                    .orEmpty()
                            }
                            .trim()
                        val key = suggestionText.lowercase(Locale.ROOT)
                        if (suggestionText.isNotEmpty() && seenTexts.add(key)) {
                            textSuggestions.add(suggestionText)
                        }
                    }
                }

                itemObj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { listRenderer ->
                    if (topSong == null) {
                        val parsedSong = parseResponsiveSongItem(
                            renderer = listRenderer,
                            isTopResult = true,
                            isFromSongsShelf = true,
                            position = 0
                        )
                        if (parsedSong != null) {
                            topSong = parsedSong.track
                            return@let
                        }
                    }

                    if (artists.size < maxArtists) {
                        val parsedArtist = parseSuggestedArtistItem(listRenderer)
                        if (parsedArtist != null) {
                            val key = parsedArtist.name.trim().lowercase(Locale.ROOT)
                            if (key.isNotEmpty() && seenArtists.add(key)) {
                                artists.add(parsedArtist)
                            }
                        }
                    }
                }
            }
        }

        return SearchSuggestionsResult(
            textSuggestions = textSuggestions,
            topSong = topSong,
            artists = artists
        )
    }

    private fun parseSuggestedArtistItem(renderer: JsonObject): RemoteSearchArtist? {
        val navBrowse = renderer["navigationEndpoint"]
            ?.asObjectOrNull()
            ?.get("browseEndpoint")
            ?.asObjectOrNull()
            ?: return null

        val browseId = navBrowse["browseId"]?.asStringOrNull()?.trim().orEmpty()
        val pageType = navBrowse["browseEndpointContextSupportedConfigs"]
            ?.asObjectOrNull()
            ?.get("browseEndpointContextMusicConfig")
            ?.asObjectOrNull()
            ?.get("pageType")
            ?.asStringOrNull()
            ?.trim()
            .orEmpty()

        val isArtist = pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId.startsWith("UC")
        if (!isArtist || browseId.isBlank()) return null

        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val nameTextObj = flexColumns.getOrNull(0)
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
        val name = cleanArtistLabel(extractRunsText(nameTextObj))
        if (name.isBlank()) return null

        val subtitleTextObj = flexColumns.getOrNull(1)
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
        val subtitle = extractRunsText(subtitleTextObj).trim().ifBlank { "Artista" }
        val avatarUrl = upgradeThumbnailUrlToHighRes(extractBestThumbnailUrl(renderer["thumbnail"]))

        return RemoteSearchArtist(
            browseId = browseId,
            name = name,
            subtitle = subtitle,
            avatarUrl = avatarUrl
        )
    }

    /**
     * Detecta si una consulta del buscador corresponde probablemente a un fragmento de letra:
     * 4 palabras o más y baja coincidencia de sus términos en título/artista entre los primeros
     * resultados devueltos por YouTube Music en su orden original.
     */
    fun isLikelyLyricsFragmentSearch(
        query: String,
        tracksInOriginalOrder: List<Track>
    ): Boolean {
        val normalizedQuery = normalizeText(query)
        if (normalizedQuery.isEmpty()) return false
        val rawWordCount = normalizedQuery.split(' ').count { it.isNotBlank() }
        if (rawWordCount < LYRICS_SEARCH_MIN_WORDS) return false

        val queryTokens = tokenize(normalizedQuery)
        if (queryTokens.isEmpty()) return false

        val sample = tracksInOriginalOrder.take(LYRICS_SEARCH_SAMPLE_SIZE)
        if (sample.isEmpty()) return false

        var highMatchCount = 0
        var totalRatio = 0.0
        for (track in sample) {
            val candidateWords = tokenize("${normalizeText(track.title)} ${normalizeText(track.artist)}").toSet()
            val matched = queryTokens.count { token -> token in candidateWords }
            val ratio = matched.toDouble() / queryTokens.size.toDouble()
            if (ratio >= LYRICS_SEARCH_HIGH_MATCH_RATIO) {
                highMatchCount++
            }
            totalRatio += ratio
        }
        val avgRatio = totalRatio / sample.size.toDouble()
        return highMatchCount == 0 && avgRatio < LYRICS_SEARCH_MAX_AVG_MATCH_RATIO
    }

    /**
     * Puntuación auxiliar reutilizable también para el respaldo de NewPipeExtractor cuando InnerTube
     * directo no está disponible.
     */
    fun scoreFallbackTrack(
        query: String,
        track: Track,
        isUploaderVerified: Boolean,
        viewCount: Long,
        position: Int
    ): Int {
        val normalizedQuery = normalizeText(query)
        val queryTokens = tokenize(normalizedQuery)
        val amateur = isLikelyAmateurOrCover(track, normalizedQuery)
        val candidate = ParsedOfficialSearchTrack(
            track = track,
            musicVideoType = if (isGoogleMusicSquareArt(track.artworkUri)) {
                ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_ATV
            } else {
                ""
            },
            isTopResult = false,
            isFromSongsShelf = true,
            hasVerifiedArtistEndpoint = isUploaderVerified,
            hasAlbumEndpoint = track.album.isNotBlank() && !track.album.equals("YouTube Music", ignoreCase = true),
            playCountEstimate = viewCount.coerceAtLeast(0L),
            originalPosition = position
        )
        return computeOfficialRelevanceScore(candidate, normalizedQuery, queryTokens, amateur)
    }

    fun isLikelyAmateurOrCover(track: Track, normalizedQuery: String): Boolean {
        val titleNorm = normalizeText(track.title)
        val artistNorm = normalizeText(track.artist)
        val combined = "$titleNorm $artistNorm"
        return AMATEUR_OR_NON_OFFICIAL_PATTERNS.any { pattern ->
            pattern in combined && pattern !in normalizedQuery
        }
    }

    private fun computeOfficialRelevanceScore(
        candidate: ParsedOfficialSearchTrack,
        normalizedQuery: String,
        queryTokens: List<String>,
        isAmateur: Boolean
    ): Int {
        var score = 0
        val track = candidate.track

        // 1. Tipo oficial de pista en YouTube Music (ATV = pista de estudio oficial)
        score += when (candidate.musicVideoType) {
            ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_ATV -> 540
            ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_OMV -> 240
            ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_UGC -> -480
            else -> if (candidate.isFromSongsShelf) 190 else 0
        }

        // 2. Prioridad de "Resultado principal" oficial
        if (candidate.isTopResult && !candidate.isUgc && !isAmateur) {
            score += if (candidate.isAtv) 460 else 320
        }

        // 3. Metadatos oficiales verificados (artista oficial + álbum/banda sonora + carátula cuadrada YT Music)
        if (candidate.hasVerifiedArtistEndpoint) score += 220
        if (candidate.hasAlbumEndpoint) score += 150
        if (isGoogleMusicSquareArt(track.artworkUri)) score += 90

        val albumNorm = normalizeText(track.album)
        if (SOUNDTRACK_OR_OFFICIAL_HINTS.any { it in albumNorm }) {
            score += 65
        }

        // 4. Relevancia textual respecto a la consulta
        val titleNorm = normalizeText(track.title)
        val artistNorm = normalizeText(track.artist)
        val fullMeta = "$artistNorm $titleNorm $albumNorm"

        if (normalizedQuery.isNotBlank()) {
            when {
                titleNorm == normalizedQuery -> score += 300
                titleNorm.startsWith(normalizedQuery) -> score += 180
                normalizedQuery in titleNorm -> score += 120
            }
            if (queryTokens.isNotEmpty()) {
                val matchedTokens = queryTokens.count { token ->
                    token in titleNorm || token in artistNorm
                }
                val matchRatio = matchedTokens.toDouble() / queryTokens.size.toDouble()
                score += (matchRatio * 200.0).toInt()
                if (matchedTokens == queryTokens.size) {
                    score += 110
                } else if (queryTokens.all { it in fullMeta }) {
                    score += 60
                }
            }
        }

        // 5. Popularidad (escala logarítmica sobre reproducciones reales)
        if (candidate.playCountEstimate > 0L) {
            val popBoost = (log10(candidate.playCountEstimate.coerceAtLeast(10L).toDouble()) * 36.0).toInt()
            score += popBoost.coerceIn(0, 340)
        }

        // 6. Penalización severa a covers, karaoke, slowed/reverb, tutoriales y duraciones anómalas
        if (isAmateur) {
            score -= 540
        }
        if (track.durationMs in 1L..44_999L) {
            score -= 260
        } else if (track.durationMs > 900_000L) {
            score -= 260
        }

        // 7. Desempate sutil respetando el orden nativo devuelto por InnerTube
        score += (40 - candidate.originalPosition * 2).coerceAtLeast(0)

        return score
    }

    private fun mergeDuplicateCandidate(
        first: ParsedOfficialSearchTrack,
        second: ParsedOfficialSearchTrack
    ): ParsedOfficialSearchTrack {
        val preferredType = when {
            first.isAtv || second.isAtv -> ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_ATV
            first.isOmv || second.isOmv -> ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_OMV
            first.musicVideoType.isNotBlank() -> first.musicVideoType
            else -> second.musicVideoType
        }
        val bestTrack = chooseRicherTrack(first.track, second.track)
        return ParsedOfficialSearchTrack(
            track = bestTrack,
            musicVideoType = preferredType,
            isTopResult = first.isTopResult || second.isTopResult,
            isFromSongsShelf = first.isFromSongsShelf || second.isFromSongsShelf,
            hasVerifiedArtistEndpoint = first.hasVerifiedArtistEndpoint || second.hasVerifiedArtistEndpoint,
            hasAlbumEndpoint = first.hasAlbumEndpoint || second.hasAlbumEndpoint,
            playCountEstimate = maxOf(first.playCountEstimate, second.playCountEstimate),
            originalPosition = minOf(first.originalPosition, second.originalPosition)
        )
    }

    private fun chooseRicherTrack(a: Track, b: Track): Track {
        val bestArtist = when {
            a.artist.isNotBlank() && !a.artist.equals("YouTube Music", ignoreCase = true) -> a.artist
            b.artist.isNotBlank() -> b.artist
            else -> a.artist
        }
        val bestAlbum = when {
            a.album.isNotBlank() && !a.album.equals("YouTube Music", ignoreCase = true) -> a.album
            b.album.isNotBlank() && !b.album.equals("YouTube Music", ignoreCase = true) -> b.album
            else -> a.album.ifBlank { b.album }
        }
        val bestArtwork = when {
            isGoogleMusicSquareArt(a.artworkUri) -> a.artworkUri
            isGoogleMusicSquareArt(b.artworkUri) -> b.artworkUri
            else -> a.artworkUri ?: b.artworkUri
        }
        return a.copy(
            artist = bestArtist,
            album = bestAlbum,
            durationMs = if (a.durationMs > 0L) a.durationMs else b.durationMs,
            artworkUri = bestArtwork
        )
    }

    private fun parseTopResultCardRenderer(
        card: JsonObject,
        position: Int
    ): ParsedOfficialSearchTrack? {
        val watchEndpoint = findWatchEndpoint(card["title"])
            ?: findWatchEndpoint(card["onTap"])
            ?: findWatchEndpoint(card["buttons"])
            ?: findWatchEndpoint(card["thumbnailOverlay"])
            ?: return null

        val videoId = watchEndpoint["videoId"]?.asStringOrNull()?.trim()
            ?.takeIf { VIDEO_ID_REGEX.matches(it) }
            ?: return null

        val musicVideoType = extractMusicVideoType(watchEndpoint)
        if (musicVideoType == ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_PODCAST) return null

        val title = extractRunsText(card["title"]).trim()
        if (title.isBlank()) return null

        val subtitleMeta = extractStructuredRunsMeta(listOfNotNull(card["subtitle"]))
        if (subtitleMeta.isExplicitNonSongType) return null

        val artist = subtitleMeta.artists.joinToString(", ").ifBlank {
            subtitleMeta.fallbackTokens.firstOrNull().orEmpty().ifBlank { "YouTube Music" }
        }
        val album = subtitleMeta.album.ifBlank {
            subtitleMeta.fallbackTokens.getOrNull(1).orEmpty().ifBlank { "YouTube Music" }
        }
        val artworkUri = upgradeThumbnailUrlToHighRes(extractBestThumbnailUrl(card["thumbnail"]))

        return ParsedOfficialSearchTrack(
            track = Track(
                id = Track.youtubeId(videoId),
                title = title,
                artist = cleanArtistLabel(artist),
                album = album,
                durationMs = subtitleMeta.durationMs,
                source = TrackSource.YOUTUBE_MUSIC,
                mediaUri = "https://music.youtube.com/watch?v=$videoId",
                artworkUri = artworkUri,
                videoId = videoId,
                audioFormat = AudioFormat.OPUS
            ),
            musicVideoType = musicVideoType,
            isTopResult = true,
            isFromSongsShelf = true,
            hasVerifiedArtistEndpoint = subtitleMeta.hasVerifiedArtistEndpoint,
            hasAlbumEndpoint = subtitleMeta.hasAlbumEndpoint,
            playCountEstimate = subtitleMeta.playCountEstimate,
            originalPosition = position
        )
    }

    private fun parseResponsiveSongItem(
        renderer: JsonObject,
        isTopResult: Boolean,
        isFromSongsShelf: Boolean,
        position: Int
    ): ParsedOfficialSearchTrack? {
        val watchEndpoint = findWatchEndpoint(renderer["overlay"])
            ?: findWatchEndpoint(renderer["flexColumns"])
            ?: findWatchEndpoint(renderer["navigationEndpoint"])
            ?: findWatchEndpoint(renderer["menu"])
            ?: findWatchEndpoint(renderer)

        val videoId = renderer["playlistItemData"]
            ?.asObjectOrNull()
            ?.get("videoId")
            ?.asStringOrNull()
            ?.trim()
            ?.takeIf { VIDEO_ID_REGEX.matches(it) }
            ?: watchEndpoint?.get("videoId")?.asStringOrNull()?.trim()?.takeIf { VIDEO_ID_REGEX.matches(it) }
            ?: return null

        val musicVideoType = watchEndpoint?.let(::extractMusicVideoType).orEmpty()
        if (musicVideoType == ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_PODCAST) return null

        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val titleTextObj = flexColumns.getOrNull(0)
            ?.asObjectOrNull()
            ?.get("musicResponsiveListItemFlexColumnRenderer")
            ?.asObjectOrNull()
            ?.get("text")
        val title = extractRunsText(titleTextObj).trim()
        if (title.isBlank()) return null

        val secondaryTextElements = buildList {
            flexColumns.drop(1).forEach { colEl ->
                colEl.asObjectOrNull()
                    ?.get("musicResponsiveListItemFlexColumnRenderer")
                    ?.asObjectOrNull()
                    ?.get("text")
                    ?.let(::add)
            }
            renderer["fixedColumns"]?.asArrayOrNull()?.forEach { colEl ->
                colEl.asObjectOrNull()
                    ?.get("musicResponsiveListItemFixedColumnRenderer")
                    ?.asObjectOrNull()
                    ?.get("text")
                    ?.let(::add)
            }
        }

        val meta = extractStructuredRunsMeta(secondaryTextElements)
        if (meta.isExplicitNonSongType) return null

        val artist = meta.artists.joinToString(", ").ifBlank {
            meta.fallbackTokens.firstOrNull().orEmpty().ifBlank { "YouTube Music" }
        }
        val album = meta.album.ifBlank {
            meta.fallbackTokens.getOrNull(1).orEmpty().ifBlank { "YouTube Music" }
        }
        val artworkUri = upgradeThumbnailUrlToHighRes(extractBestThumbnailUrl(renderer["thumbnail"]))

        return ParsedOfficialSearchTrack(
            track = Track(
                id = Track.youtubeId(videoId),
                title = title,
                artist = cleanArtistLabel(artist),
                album = album,
                durationMs = meta.durationMs,
                source = TrackSource.YOUTUBE_MUSIC,
                mediaUri = "https://music.youtube.com/watch?v=$videoId",
                artworkUri = artworkUri,
                videoId = videoId,
                audioFormat = AudioFormat.OPUS
            ),
            musicVideoType = musicVideoType,
            isTopResult = isTopResult,
            isFromSongsShelf = isFromSongsShelf,
            hasVerifiedArtistEndpoint = meta.hasVerifiedArtistEndpoint,
            hasAlbumEndpoint = meta.hasAlbumEndpoint,
            playCountEstimate = meta.playCountEstimate,
            originalPosition = position
        )
    }

    private fun extractStructuredRunsMeta(textElements: List<JsonElement>): StructuredTrackMeta {
        val artists = mutableListOf<String>()
        var album = ""
        var hasVerifiedArtist = false
        var hasAlbum = false
        var durationMs = 0L
        var playCount = 0L
        var isExplicitNonSong = false
        val fallbackTokens = mutableListOf<String>()

        textElements.forEach { textEl ->
            val obj = textEl.asObjectOrNull() ?: return@forEach
            val runs = obj["runs"]?.asArrayOrNull()
            if (runs == null) {
                val simple = obj["simpleText"]?.asStringOrNull()?.trim().orEmpty()
                if (simple.isNotBlank()) {
                    if (DURATION_TOKEN_REGEX.matches(simple) && durationMs == 0L) {
                        durationMs = InnerTubeLibraryParser.parseDurationMs(simple)
                    } else if (!isSeparatorOrNoise(simple)) {
                        fallbackTokens += simple
                    }
                }
                return@forEach
            }

            runs.forEach { runEl ->
                val runObj = runEl.asObjectOrNull() ?: return@forEach
                val text = runObj["text"]?.asStringOrNull()?.trim().orEmpty()
                if (text.isBlank() || isSeparatorOrNoise(text)) return@forEach

                if (text.equals("Podcast", ignoreCase = true) ||
                    text.equals("Episode", ignoreCase = true) ||
                    text.equals("Episodio", ignoreCase = true) ||
                    text.equals("Playlist", ignoreCase = true) ||
                    text.equals("Lista de reproducción", ignoreCase = true) ||
                    text.equals("Album", ignoreCase = true) ||
                    text.equals("Álbum", ignoreCase = true) ||
                    text.equals("Artist", ignoreCase = true) ||
                    text.equals("Artista", ignoreCase = true)
                ) {
                    // Nota: En musicCardShelfRenderer, "Song" / "Canción" es válido,
                    // pero si el tipo principal del card es "Artist" / "Album" / "Playlist" / "Podcast"
                    // el título no es una pista individual.
                    if (artists.isEmpty() && fallbackTokens.isEmpty()) {
                        isExplicitNonSong = true
                    }
                    return@forEach
                }

                if (DURATION_TOKEN_REGEX.matches(text)) {
                    if (durationMs == 0L) {
                        durationMs = InnerTubeLibraryParser.parseDurationMs(text)
                    }
                    return@forEach
                }

                val parsedPlays = parsePlayCountEstimate(text)
                if (parsedPlays > 0L) {
                    playCount = maxOf(playCount, parsedPlays)
                    return@forEach
                }

                if (isTypeBadgeToken(text)) return@forEach

                val browseEndpoint = runObj["navigationEndpoint"]
                    ?.asObjectOrNull()
                    ?.get("browseEndpoint")
                    ?.asObjectOrNull()
                val browseId = browseEndpoint?.get("browseId")?.asStringOrNull()?.trim().orEmpty()
                val pageType = browseEndpoint
                    ?.get("browseEndpointContextSupportedConfigs")
                    ?.asObjectOrNull()
                    ?.get("browseEndpointContextMusicConfig")
                    ?.asObjectOrNull()
                    ?.get("pageType")
                    ?.asStringOrNull()
                    ?.trim()
                    .orEmpty()

                when {
                    pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId.startsWith("UC") -> {
                        val cleaned = cleanArtistLabel(text)
                        if (cleaned.isNotBlank() && cleaned !in artists) {
                            artists += cleaned
                            hasVerifiedArtist = true
                        }
                    }
                    pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId.startsWith("MPREb") -> {
                        if (album.isBlank()) {
                            album = text
                            hasAlbum = true
                        }
                    }
                    else -> {
                        fallbackTokens += text
                    }
                }
            }
        }

        return StructuredTrackMeta(
            artists = artists,
            album = album,
            hasVerifiedArtistEndpoint = hasVerifiedArtist,
            hasAlbumEndpoint = hasAlbum,
            durationMs = durationMs,
            playCountEstimate = playCount,
            isExplicitNonSongType = isExplicitNonSong,
            fallbackTokens = fallbackTokens
        )
    }

    private fun isOfficialSongsShelfTitle(title: String): Boolean {
        if (title.isBlank()) return false
        val norm = normalizeText(title)
        return norm == "songs" ||
            norm == "canciones" ||
            norm == "top result" ||
            norm == "resultado principal" ||
            norm == "mejor resultado" ||
            norm.startsWith("songs") ||
            norm.startsWith("canciones")
    }

    private fun isTypeBadgeToken(token: String): Boolean {
        val norm = normalizeText(token)
        return norm == "song" ||
            norm == "cancion" ||
            norm == "video" ||
            norm == "music video" ||
            norm == "video musical" ||
            norm == "single" ||
            norm == "ep"
    }

    private fun isSeparatorOrNoise(text: String): Boolean {
        return text == "•" || text == "·" || text == "-" || text == "," || text == "&"
    }

    private fun cleanArtistLabel(raw: String): String {
        return raw.trim()
            .removeSuffix(" - Topic")
            .removeSuffix(" - Tema")
            .trim()
    }

    private fun parsePlayCountEstimate(raw: String): Long {
        val match = PLAY_COUNT_REGEX.find(raw) ?: return 0L
        val numberStr = match.groupValues[1].replace(',', '.')
        val base = numberStr.toDoubleOrNull() ?: return 0L
        val suffix = match.groupValues[2].lowercase(Locale.ROOT)
        val multiplier = when (suffix) {
            "b" -> 1_000_000_000.0
            "m" -> 1_000_000.0
            "k", "mil" -> 1_000.0
            else -> 1.0
        }
        return (base * multiplier).toLong().coerceAtLeast(0L)
    }

    private fun isGoogleMusicSquareArt(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        return raw.contains("lh3.googleusercontent.com", ignoreCase = true) ||
            raw.contains("yt3.ggpht.com", ignoreCase = true)
    }

    private fun extractMusicVideoType(watchEndpoint: JsonObject): String {
        return watchEndpoint["watchEndpointMusicSupportedConfigs"]
            ?.asObjectOrNull()
            ?.get("watchEndpointMusicConfig")
            ?.asObjectOrNull()
            ?.get("musicVideoType")
            ?.asStringOrNull()
            ?.trim()
            .orEmpty()
    }

    private fun findWatchEndpoint(element: JsonElement?): JsonObject? {
        if (element == null) return null
        var found: JsonObject? = null
        walkJson(element) { obj ->
            if (found != null) return@walkJson
            obj["watchEndpoint"]?.asObjectOrNull()?.let { endpoint ->
                val vid = endpoint["videoId"]?.asStringOrNull()?.trim().orEmpty()
                if (VIDEO_ID_REGEX.matches(vid)) {
                    found = endpoint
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
        var bestSquareUrl: String? = null
        var bestSquareArea = -1
        var bestAnyUrl: String? = null
        var bestAnyArea = -1
        walkJson(element) { obj ->
            val thumbs = obj["thumbnails"]?.asArrayOrNull() ?: return@walkJson
            thumbs.forEach { thumbEl ->
                val thumbObj = thumbEl.asObjectOrNull() ?: return@forEach
                val url = thumbObj["url"]?.asStringOrNull()?.trim().orEmpty()
                if (!url.startsWith("https://")) return@forEach
                val w = thumbObj["width"]?.asIntOrZero() ?: 0
                val h = thumbObj["height"]?.asIntOrZero() ?: 0
                val area = w * h
                if (w > 0 && h > 0 && w == h) {
                    if (area >= bestSquareArea) {
                        bestSquareArea = area
                        bestSquareUrl = url
                    }
                }
                if (area >= bestAnyArea) {
                    bestAnyArea = area
                    bestAnyUrl = url
                }
            }
        }
        return bestSquareUrl ?: bestAnyUrl
    }

    private fun normalizeText(raw: String): String {
        return Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun tokenize(normalized: String): List<String> {
        return normalized.split(' ')
            .filter { it.length >= 2 }
            .distinct()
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

    private data class StructuredTrackMeta(
        val artists: List<String>,
        val album: String,
        val hasVerifiedArtistEndpoint: Boolean,
        val hasAlbumEndpoint: Boolean,
        val durationMs: Long,
        val playCountEstimate: Long,
        val isExplicitNonSongType: Boolean,
        val fallbackTokens: List<String>
    )

    private data class ScoredCandidate(
        val candidate: ParsedOfficialSearchTrack,
        val isOfficial: Boolean,
        val isAmateurOrUgc: Boolean,
        val score: Int
    )
}
