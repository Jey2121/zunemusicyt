package com.example.data.remote.ytmusic

import com.example.domain.model.PodcastEpisode
import com.example.domain.model.PodcastHomeSection
import com.example.domain.model.PodcastShow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.util.Locale

/**
 * Parser especializado para respuestas de Podcasts en YouTube Music (`WEB_REMIX`):
 * - Programas (`searchPodcastShows`)
 * - Episodios (`searchPodcastEpisodes`)
 * - Inicio de Podcasts (`FEmusic_podcasts` -> secciones reales sin datos falsos)
 * - Detalle de programa (`browse` de `MPSP...` / `VL...`)
 */
internal object InnerTubePodcastParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
    private val DURATION_REGEX = Regex("""\b(\d{1,2}):(\d{2})(?::(\d{2}))?\b""")
    private val WORDY_DURATION_REGEX = Regex(
        """(?:(\d+)\s*(?:h|hr|hrs|hora|horas)\s*)?(?:(\d+)\s*(?:m|min|mins|minuto|minutos)\s*)?(?:(\d+)\s*(?:s|seg|segs|segundo|segundos))?""",
        RegexOption.IGNORE_CASE
    )

    fun parsePodcastShowsSearch(rawJson: String, limit: Int = 18): List<PodcastShow> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val results = LinkedHashMap<String, PodcastShow>()

        walkJson(root) { obj ->
            if (results.size >= limit) return@walkJson

            obj["musicCardShelfRenderer"]?.asObjectOrNull()?.let { card ->
                parseShowFromCard(card)?.let { show ->
                    results.putIfAbsent(normalizeShowId(show.browseId), show)
                }
            }
            obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { item ->
                parseShowFromResponsiveItem(item)?.let { show ->
                    results.putIfAbsent(normalizeShowId(show.browseId), show)
                }
            }
            obj["musicTwoRowItemRenderer"]?.asObjectOrNull()?.let { twoRow ->
                parseShowFromTwoRow(twoRow)?.let { show ->
                    results.putIfAbsent(normalizeShowId(show.browseId), show)
                }
            }
        }

        return results.values.take(limit)
    }

    fun parsePodcastEpisodesSearch(rawJson: String, limit: Int = 20): List<PodcastEpisode> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val results = LinkedHashMap<String, PodcastEpisode>()

        walkJson(root) { obj ->
            if (results.size >= limit) return@walkJson

            obj["musicCardShelfRenderer"]?.asObjectOrNull()?.let { card ->
                parseEpisodeFromCard(card)?.let { ep ->
                    results.putIfAbsent(ep.videoId, ep)
                }
            }
            obj["musicMultiRowListItemRenderer"]?.asObjectOrNull()?.let { multi ->
                parseEpisodeFromMultiRow(multi, fallbackShow = null)?.let { ep ->
                    results.putIfAbsent(ep.videoId, ep)
                }
            }
            obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { item ->
                parseEpisodeFromResponsiveItem(item, fallbackShow = null)?.let { ep ->
                    results.putIfAbsent(ep.videoId, ep)
                }
            }
        }

        return results.values.take(limit)
    }

    fun parsePodcastHomeSections(rawJson: String, maxSections: Int = 6): List<PodcastHomeSection> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return emptyList()
        val sections = mutableListOf<PodcastHomeSection>()

        walkJson(root) { obj ->
            if (sections.size >= maxSections) return@walkJson
            val shelf = obj["musicCarouselShelfRenderer"]?.asObjectOrNull()
                ?: obj["gridRenderer"]?.asObjectOrNull()
                ?: return@walkJson

            val title = extractRunsText(
                shelf["header"]?.asObjectOrNull()
                    ?.get("musicCarouselShelfBasicHeaderRenderer")?.asObjectOrNull()
                    ?.get("title")
            ).ifBlank {
                extractRunsText(
                    shelf["header"]?.asObjectOrNull()
                        ?.get("gridHeaderRenderer")?.asObjectOrNull()
                        ?.get("title")
                )
            }.trim()

            val contents = (shelf["contents"] ?: shelf["items"])?.asArrayOrNull().orEmpty()
            if (contents.isEmpty()) return@walkJson

            val shows = LinkedHashMap<String, PodcastShow>()
            val episodes = LinkedHashMap<String, PodcastEpisode>()

            contents.forEach { el ->
                val itemObj = el.asObjectOrNull() ?: return@forEach
                itemObj["musicTwoRowItemRenderer"]?.asObjectOrNull()?.let { twoRow ->
                    parseShowFromTwoRow(twoRow)?.let { show ->
                        shows.putIfAbsent(normalizeShowId(show.browseId), show)
                    } ?: parseEpisodeFromTwoRow(twoRow)?.let { ep ->
                        episodes.putIfAbsent(ep.videoId, ep)
                    }
                }
                itemObj["musicMultiRowListItemRenderer"]?.asObjectOrNull()?.let { multi ->
                    parseEpisodeFromMultiRow(multi, fallbackShow = null)?.let { ep ->
                        episodes.putIfAbsent(ep.videoId, ep)
                    }
                }
                itemObj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { resp ->
                    parseShowFromResponsiveItem(resp)?.let { show ->
                        shows.putIfAbsent(normalizeShowId(show.browseId), show)
                    } ?: parseEpisodeFromResponsiveItem(resp, fallbackShow = null)?.let { ep ->
                        episodes.putIfAbsent(ep.videoId, ep)
                    }
                }
            }

            if (shows.isNotEmpty() || episodes.isNotEmpty()) {
                val safeTitle = title.ifBlank {
                    if (shows.isNotEmpty()) "Programas sugeridos" else "Episodios sugeridos"
                }
                sections.add(
                    PodcastHomeSection(
                        title = safeTitle,
                        shows = shows.values.toList(),
                        episodes = episodes.values.toList()
                    )
                )
            }
        }

        return sections
    }

    fun parsePodcastShowDetail(
        rawJson: String,
        fallbackShow: PodcastShow
    ): Pair<PodcastShow, List<PodcastEpisode>> {
        if (rawJson.isBlank()) return fallbackShow to emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull()
            ?: return fallbackShow to emptyList()

        var title = fallbackShow.title
        var author = fallbackShow.author
        var description = fallbackShow.description
        var artworkUrl = fallbackShow.artworkUrl
        var episodeCountText = fallbackShow.episodeCountText

        walkJson(root) { obj ->
            val header = obj["musicDetailHeaderRenderer"]?.asObjectOrNull()
                ?: obj["musicResponsiveHeaderRenderer"]?.asObjectOrNull()
                ?: obj["musicEditablePlaylistDetailHeaderRenderer"]?.asObjectOrNull()
                    ?.get("header")?.asObjectOrNull()
                    ?.get("musicResponsiveHeaderRenderer")?.asObjectOrNull()
                ?: return@walkJson

            extractRunsText(header["title"]).trim().takeIf { it.isNotBlank() }?.let { title = it }
            extractRunsText(header["subtitle"]).trim().takeIf { it.isNotBlank() }?.let { rawSub ->
                val cleaned = cleanShowSubtitle(rawSub)
                if (cleaned.isNotBlank() && author.isBlank()) author = cleaned
            }
            extractRunsText(header["straplineTextOne"]).trim().takeIf { it.isNotBlank() }?.let {
                author = it
            }
            extractRunsText(header["secondSubtitle"]).trim().takeIf { it.isNotBlank() }?.let {
                episodeCountText = it
            }
            extractRunsText(header["description"]).trim().takeIf { it.isNotBlank() }?.let {
                description = it
            }
            extractRunsText(
                header["description"]?.asObjectOrNull()
                    ?.get("musicDescriptionShelfRenderer")?.asObjectOrNull()
                    ?.get("description")
            ).trim().takeIf { it.isNotBlank() }?.let {
                description = it
            }
            InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
                extractBestThumbnailUrl(header["thumbnail"])
            )?.let { artworkUrl = it }
        }

        val resolvedShow = fallbackShow.copy(
            title = title,
            author = author,
            description = description,
            artworkUrl = artworkUrl,
            episodeCountText = episodeCountText
        )

        val episodes = LinkedHashMap<String, PodcastEpisode>()
        walkJson(root) { obj ->
            obj["musicMultiRowListItemRenderer"]?.asObjectOrNull()?.let { multi ->
                parseEpisodeFromMultiRow(multi, fallbackShow = resolvedShow)?.let { ep ->
                    episodes.putIfAbsent(ep.videoId, ep)
                }
            }
            obj["musicResponsiveListItemRenderer"]?.asObjectOrNull()?.let { item ->
                parseEpisodeFromResponsiveItem(item, fallbackShow = resolvedShow)?.let { ep ->
                    episodes.putIfAbsent(ep.videoId, ep)
                }
            }
        }

        return resolvedShow to episodes.values.toList()
    }

    private fun parseShowFromCard(card: JsonObject): PodcastShow? {
        val nav = extractBrowseEndpoint(card["title"])
            ?: extractBrowseEndpoint(card["onTap"])
            ?: return null
        if (!isPodcastShowEndpoint(nav.browseId, nav.pageType)) return null

        val title = extractRunsText(card["title"]).trim()
        if (title.isBlank()) return null

        val subtitle = extractRunsText(card["subtitle"]).trim()
        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(card["thumbnail"])
        )
        return PodcastShow(
            browseId = nav.browseId,
            title = title,
            author = cleanShowSubtitle(subtitle),
            artworkUrl = artwork
        )
    }

    private fun parseShowFromResponsiveItem(renderer: JsonObject): PodcastShow? {
        val nav = extractBrowseEndpoint(renderer["navigationEndpoint"])
            ?: extractBrowseEndpoint(renderer["flexColumns"])
            ?: return null
        if (!isPodcastShowEndpoint(nav.browseId, nav.pageType)) return null

        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val title = extractFlexColumnText(flexColumns.getOrNull(0)).trim()
        if (title.isBlank()) return null

        val author = flexColumns.drop(1)
            .map { extractFlexColumnText(it).trim() }
            .filter { it.isNotBlank() }
            .joinToString(" • ")
            .let { cleanShowSubtitle(it) }

        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(renderer["thumbnail"])
        )
        return PodcastShow(
            browseId = nav.browseId,
            title = title,
            author = author,
            artworkUrl = artwork
        )
    }

    private fun parseShowFromTwoRow(renderer: JsonObject): PodcastShow? {
        val nav = extractBrowseEndpoint(renderer["navigationEndpoint"])
            ?: return null
        if (!isPodcastShowEndpoint(nav.browseId, nav.pageType)) return null

        val title = extractRunsText(renderer["title"]).trim()
        if (title.isBlank()) return null

        val subtitle = cleanShowSubtitle(extractRunsText(renderer["subtitle"]).trim())
        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(renderer["thumbnailRenderer"] ?: renderer["thumbnail"])
        )
        return PodcastShow(
            browseId = nav.browseId,
            title = title,
            author = subtitle,
            artworkUrl = artwork
        )
    }

    private fun parseEpisodeFromCard(card: JsonObject): PodcastEpisode? {
        val videoId = extractVideoId(card["onTap"])
            ?: extractVideoId(card["title"])
            ?: return null
        val pageType = extractVideoType(card)
        val subtitleRaw = extractRunsText(card["subtitle"]).trim()
        if (pageType.isNotBlank() &&
            pageType != ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_PODCAST &&
            !looksLikeEpisodeSubtitle(subtitleRaw)
        ) {
            return null
        }

        val title = extractRunsText(card["title"]).trim()
        if (title.isBlank()) return null

        val showNav = extractBrowseEndpoint(card["subtitle"])
        val showTitle = extractShowTitleFromSubtitle(subtitleRaw)
        val durationMs = parseDurationMs(subtitleRaw)
        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(card["thumbnail"])
        )
        return PodcastEpisode(
            videoId = videoId,
            title = title,
            showTitle = showTitle,
            showBrowseId = showNav?.browseId.orEmpty(),
            artworkUrl = artwork,
            durationMs = durationMs
        )
    }

    private fun parseEpisodeFromMultiRow(
        renderer: JsonObject,
        fallbackShow: PodcastShow?
    ): PodcastEpisode? {
        val videoId = extractVideoId(renderer["onTap"])
            ?: extractVideoId(renderer["overlay"])
            ?: extractVideoId(renderer["title"])
            ?: return null

        val title = extractRunsText(renderer["title"]).trim()
        if (title.isBlank()) return null

        val subtitleRaw = extractRunsText(renderer["subtitle"]).trim()
        val description = extractRunsText(renderer["description"]).trim()
        val showNav = extractBrowseEndpoint(renderer["subtitle"])
            ?: extractBrowseEndpoint(renderer["title"])
        val showTitle = fallbackShow?.title?.takeIf { it.isNotBlank() }
            ?: extractShowTitleFromSubtitle(subtitleRaw)
        val durationMs = parseDurationMs(subtitleRaw)
            .takeIf { it > 0L }
            ?: parseDurationMs(extractRunsText(renderer["playbackProgress"]))
        val publishedText = extractPublishedText(subtitleRaw)
        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(renderer["thumbnail"])
        ) ?: fallbackShow?.artworkUrl

        return PodcastEpisode(
            videoId = videoId,
            title = title,
            showTitle = showTitle,
            showBrowseId = showNav?.browseId?.takeIf { it.isNotBlank() } ?: fallbackShow?.browseId.orEmpty(),
            description = description,
            artworkUrl = artwork,
            durationMs = durationMs,
            publishedText = publishedText
        )
    }

    private fun parseEpisodeFromResponsiveItem(
        renderer: JsonObject,
        fallbackShow: PodcastShow?
    ): PodcastEpisode? {
        val videoId = extractVideoId(renderer["playlistItemData"])
            ?: extractVideoId(renderer["overlay"])
            ?: extractVideoId(renderer["navigationEndpoint"])
            ?: extractVideoId(renderer["flexColumns"])
            ?: return null

        val flexColumns = renderer["flexColumns"]?.asArrayOrNull().orEmpty()
        val title = extractFlexColumnText(flexColumns.getOrNull(0)).trim()
        if (title.isBlank()) return null

        val allSubtitles = flexColumns.drop(1)
            .map { extractFlexColumnText(it).trim() }
            .filter { it.isNotBlank() }
            .joinToString(" • ")
        val fixedDuration = renderer["fixedColumns"]?.asArrayOrNull().orEmpty()
            .joinToString(" ") { col ->
                extractRunsText(
                    col.asObjectOrNull()
                        ?.get("musicResponsiveListItemFixedColumnRenderer")?.asObjectOrNull()
                        ?.get("text")
                )
            }

        val showNav = extractBrowseEndpoint(renderer["flexColumns"])
        val showTitle = fallbackShow?.title?.takeIf { it.isNotBlank() }
            ?: extractShowTitleFromSubtitle(allSubtitles)
        val durationMs = parseDurationMs(fixedDuration)
            .takeIf { it > 0L }
            ?: parseDurationMs(allSubtitles)
        val publishedText = extractPublishedText(allSubtitles)
        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(renderer["thumbnail"])
        ) ?: fallbackShow?.artworkUrl

        return PodcastEpisode(
            videoId = videoId,
            title = title,
            showTitle = showTitle,
            showBrowseId = showNav?.browseId?.takeIf { it.isNotBlank() } ?: fallbackShow?.browseId.orEmpty(),
            artworkUrl = artwork,
            durationMs = durationMs,
            publishedText = publishedText
        )
    }

    private fun parseEpisodeFromTwoRow(renderer: JsonObject): PodcastEpisode? {
        val videoId = extractVideoId(renderer["navigationEndpoint"]) ?: return null
        val musicVideoType = extractVideoType(renderer["navigationEndpoint"])
        val subtitleRaw = extractRunsText(renderer["subtitle"]).trim()
        if (musicVideoType.isNotBlank() &&
            musicVideoType != ParsedOfficialSearchTrack.MUSIC_VIDEO_TYPE_PODCAST &&
            !looksLikeEpisodeSubtitle(subtitleRaw)
        ) {
            return null
        }
        val title = extractRunsText(renderer["title"]).trim()
        if (title.isBlank()) return null

        val artwork = InnerTubeOfficialSearchParser.upgradeThumbnailUrlToHighRes(
            extractBestThumbnailUrl(renderer["thumbnailRenderer"] ?: renderer["thumbnail"])
        )
        return PodcastEpisode(
            videoId = videoId,
            title = title,
            showTitle = extractShowTitleFromSubtitle(subtitleRaw),
            showBrowseId = extractBrowseEndpoint(renderer["subtitle"])?.browseId.orEmpty(),
            artworkUrl = artwork,
            durationMs = parseDurationMs(subtitleRaw),
            publishedText = extractPublishedText(subtitleRaw)
        )
    }

    private fun isPodcastShowEndpoint(browseId: String, pageType: String): Boolean {
        val id = browseId.trim()
        if (id.isBlank()) return false
        if (id.startsWith("MPSP") || id.startsWith("MPSPP")) return true
        if (pageType.equals("MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE", ignoreCase = true)) return true
        if (pageType.contains("PODCAST_SHOW", ignoreCase = true)) return true
        return false
    }

    private fun normalizeShowId(browseId: String): String =
        browseId.trim().lowercase(Locale.ROOT)

    private fun looksLikeEpisodeSubtitle(raw: String): Boolean {
        val lower = raw.lowercase(Locale.ROOT)
        return "episode" in lower || "episodio" in lower || "podcast" in lower
    }

    private fun cleanShowSubtitle(raw: String): String {
        return raw.split("•", "·")
            .map { it.trim() }
            .filter { token ->
                token.isNotBlank() &&
                    !token.equals("Podcast", ignoreCase = true) &&
                    !token.equals("Show", ignoreCase = true) &&
                    !token.equals("Programa", ignoreCase = true)
            }
            .joinToString(" • ")
    }

    private fun extractShowTitleFromSubtitle(raw: String): String {
        val tokens = raw.split("•", "·")
            .map { it.trim() }
            .filter { token ->
                token.isNotBlank() &&
                    !token.equals("Episode", ignoreCase = true) &&
                    !token.equals("Episodio", ignoreCase = true) &&
                    !token.equals("Podcast", ignoreCase = true) &&
                    !DURATION_REGEX.containsMatchIn(token) &&
                    !isLikelyPublishedDateToken(token)
            }
        return tokens.firstOrNull().orEmpty()
    }

    private fun extractPublishedText(raw: String): String {
        return raw.split("•", "·")
            .map { it.trim() }
            .firstOrNull { token -> isLikelyPublishedDateToken(token) }
            .orEmpty()
    }

    private fun isLikelyPublishedDateToken(token: String): Boolean {
        val lower = token.lowercase(Locale.ROOT)
        return lower.contains("ago") ||
            lower.contains("hace ") ||
            lower.contains("min") ||
            lower.contains("hr") ||
            lower.contains("día") ||
            lower.contains("dia") ||
            lower.contains("mes") ||
            lower.contains("año") ||
            Regex("""\b\d{4}\b""").containsMatchIn(lower) ||
            Regex("""\b(ene|feb|mar|abr|may|jun|jul|ago|sep|oct|nov|dic|jan|apr|aug|dec)\b""").containsMatchIn(lower)
    }

    private fun parseDurationMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        DURATION_REGEX.find(raw)?.let { match ->
            val a = match.groupValues[1].toLongOrNull() ?: return@let
            val b = match.groupValues[2].toLongOrNull() ?: return@let
            val c = match.groupValues.getOrNull(3)?.toLongOrNull()
            val totalSeconds = if (c != null) (a * 3600L) + (b * 60L) + c else (a * 60L) + b
            if (totalSeconds > 0L) return totalSeconds * 1000L
        }
        WORDY_DURATION_REGEX.findAll(raw).forEach { match ->
            val h = match.groupValues.getOrNull(1)?.toLongOrNull() ?: 0L
            val m = match.groupValues.getOrNull(2)?.toLongOrNull() ?: 0L
            val s = match.groupValues.getOrNull(3)?.toLongOrNull() ?: 0L
            val totalSeconds = h * 3600L + m * 60L + s
            if (totalSeconds > 0L) return totalSeconds * 1000L
        }
        return 0L
    }

    private fun extractVideoId(element: JsonElement?): String? {
        if (element == null) return null
        var found: String? = null
        walkJson(element) { obj ->
            if (found != null) return@walkJson
            obj["videoId"]?.asStringOrNull()?.trim()?.takeIf { VIDEO_ID_REGEX.matches(it) }?.let {
                found = it
                return@walkJson
            }
            obj["watchEndpoint"]?.asObjectOrNull()?.get("videoId")?.asStringOrNull()?.trim()
                ?.takeIf { VIDEO_ID_REGEX.matches(it) }?.let {
                    found = it
                }
        }
        return found
    }

    private fun extractVideoType(element: JsonElement?): String {
        if (element == null) return ""
        var found = ""
        walkJson(element) { obj ->
            if (found.isNotBlank()) return@walkJson
            obj["musicVideoType"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }?.let {
                found = it
            }
        }
        return found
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
