package com.example.domain.model

import java.util.Locale

/**
 * Normalizador centralizado de nombres de artistas para evitar duplicados, sufijos de canal
 * (`- Topic`, `VEVO`, `Official`), colaboraciones concatenadas y marcadores inválidos.
 */
object ArtistNameNormalizer {

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val CHANNEL_SUFFIX_REGEX = Regex(
        "(?:\\s*[-–—]\\s*(?:topic|tema|auto[-\\s]?generated)|\\s+(?:official(?:\\s+artist)?\\s+channel|official|oficial)|\\s*vevo)\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val COLLAB_SPLIT_REGEX = Regex(
        "\\s*(?:,|;|/|·|•|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bfeaturing\\b|\\bwith\\b)\\s*|\\s+(?:x|×|&)\\s+",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_PUNCT_REGEX = Regex("[\\s\\-–—.,;:]+$")
    private val LEADING_PUNCT_REGEX = Regex("^[\\s\\-–—.,;:]+")

    private val INVALID_ARTIST_TOKENS = setOf(
        "<unknown>",
        "unknown",
        "unknown artist",
        "artista desconocido",
        "desconocido",
        "none",
        "null",
        "n/a",
        "various artists",
        "varios artistas",
        "various",
        "compilation"
    )

    /**
     * Limpia el nombre de un artista extrayendo el artista principal y descartando entradas
     * vacías o inválidas. Conserva la capitalización original más limpia para mostrar en UI.
     */
    fun extractPrimaryDisplayName(raw: String?): String? {
        var candidate = raw?.replace('\u00A0', ' ')?.trim().orEmpty()
        if (candidate.isEmpty()) return null

        candidate = stripChannelSuffixes(candidate)
        if (candidate.isEmpty()) return null

        val primarySegment = COLLAB_SPLIT_REGEX.split(candidate, limit = 2)
            .firstOrNull()
            .orEmpty()
        candidate = stripChannelSuffixes(primarySegment)
            .replace(LEADING_PUNCT_REGEX, "")
            .replace(TRAILING_PUNCT_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()

        if (candidate.isEmpty()) return null
        val lower = candidate.lowercase(Locale.ROOT)
        if (lower in INVALID_ARTIST_TOKENS) return null
        return candidate
    }

    /**
     * Clave normalizada (minúsculas y espacios colapsados) para agrupar y deduplicar artistas.
     */
    fun normalizationKey(raw: String?): String? {
        return extractPrimaryDisplayName(raw)?.lowercase(Locale.ROOT)
    }

    /**
     * Calcula hasta 2 iniciales limpias para el avatar de respaldo de un artista.
     */
    fun initials(name: String): String {
        val clean = extractPrimaryDisplayName(name) ?: name.trim()
        val tokens = clean.split(' ')
            .map { token -> token.filter { it.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return "Z"
        return tokens.take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifEmpty { "Z" }
    }

    private val INVALID_ALBUM_TOKENS = setOf(
        "spotify",
        "deezer",
        "youtube music",
        "youtube",
        "desconocido",
        "unknown",
        "unknown album",
        "album desconocido",
        "single",
        "sencillo",
        "playlist",
        "lista",
        "importada",
        "none",
        "null",
        "n/a"
    )
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val STRIP_PAREN_OFFICIAL_REGEX = Regex(
        "\\((?:feat\\.?|ft\\.?|with|official|oficial|video|music\\s+video|audio|lyric(?:s)?|remaster(?:ed)?|hd|hq|4k|explicit|clean|radio\\s+edit|album\\s+version|single\\s+version|mono|stereo)[^)]*\\)",
        RegexOption.IGNORE_CASE
    )
    private val STRIP_BRACKET_OFFICIAL_REGEX = Regex(
        "\\[(?:feat\\.?|ft\\.?|with|official|oficial|video|music\\s+video|audio|lyric(?:s)?|remaster(?:ed)?|hd|hq|4k|explicit|clean|radio\\s+edit|album\\s+version|single\\s+version|mono|stereo)[^]]*]",
        RegexOption.IGNORE_CASE
    )
    private val STRIP_TRAILING_EDITION_REGEX = Regex(
        "\\s*[-–—]\\s*(?:remaster(?:ed)?(?:\\s+\\d{4})?|\\d{4}\\s+remaster(?:ed)?|official\\s+(?:audio|video|music\\s+video|lyric\\s+video)|lyrics?|single\\s+version|album\\s+version|radio\\s+edit|explicit|clean|mono|stereo)\\s*$",
        RegexOption.IGNORE_CASE
    )

    /**
     * Calcula una clave normalizada `artista::título` estable para indexar en memoria streams ya
     * resueltos entre catálogos externos, búsquedas y playlists sin duplicar peticiones de red.
     */
    fun buildStreamMatchSignature(artist: String?, title: String?): String {
        val normTitle = normalizeTrackToken(title.orEmpty())
        if (normTitle.isEmpty()) return ""
        val primaryArtist = extractPrimaryDisplayName(artist)
            ?: stripChannelSuffixes(artist.orEmpty())
        val normArtist = normalizeTrackToken(primaryArtist)
        if (normArtist.isEmpty()) return ""
        return "$normArtist::$normTitle"
    }

    /**
     * Devuelve el nombre limpio del álbum cuando es real y útil para refinar la búsqueda oficial;
     * descarta etiquetas genéricas de origen como `"Spotify"`, `"YouTube Music"` o `"Desconocido"`.
     */
    fun cleanAlbumForSearch(rawAlbum: String?): String? {
        val cleaned = rawAlbum
            ?.replace('\u00A0', ' ')
            ?.let { STRIP_PAREN_OFFICIAL_REGEX.replace(it, "") }
            ?.let { STRIP_BRACKET_OFFICIAL_REGEX.replace(it, "") }
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            .orEmpty()
        if (cleaned.length < 2) return null
        val lower = cleaned.lowercase(Locale.ROOT)
        if (lower in INVALID_ALBUM_TOKENS) return null
        if (lower.startsWith("playlist") || lower.startsWith("lista ")) return null
        return cleaned
    }

    fun normalizeTrackToken(raw: String): String {
        val stripped = raw
            .let { STRIP_PAREN_OFFICIAL_REGEX.replace(it, "") }
            .let { STRIP_BRACKET_OFFICIAL_REGEX.replace(it, "") }
            .let { STRIP_TRAILING_EDITION_REGEX.replace(it, "") }
        return java.text.Normalizer.normalize(stripped.trim().lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
            .replace(NON_ALNUM_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun stripChannelSuffixes(input: String): String {
        var current = input.replace(WHITESPACE_REGEX, " ").trim()
        repeat(3) {
            val next = current.replace(CHANNEL_SUFFIX_REGEX, "").trim()
            if (next == current) return@repeat
            current = next
        }
        return current
    }
}
