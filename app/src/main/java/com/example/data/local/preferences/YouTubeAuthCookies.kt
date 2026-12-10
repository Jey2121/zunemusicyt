package com.example.data.local.preferences

/**
 * Snapshot estructurado de las cookies esenciales de autenticación de Google / YouTube Music.
 */
data class ParsedYouTubeAuthCookies(
    val sapisid: String = "",
    val sid: String = "",
    val hsid: String = "",
    val ssid: String = "",
    val rawCookies: String = ""
) {
    /**
     * Indica si existen credenciales mínimas válidas para autenticar peticiones contra YouTube Music
     * (`SAPISID`/`__Secure-3PAPISID` acompañado de sesión Google activa o cabecera de cookies).
     */
    val hasValidAuthSession: Boolean
        get() = sapisid.isNotBlank() && (
            sid.isNotBlank() ||
                hsid.isNotBlank() ||
                ssid.isNotBlank() ||
                rawCookies.isNotBlank()
            )

    /**
     * Indica si se capturaron las cuatro cookies principales solicitadas (`SAPISID`, `SID`, `HSID`, `SSID`).
     */
    val hasCompleteCoreCookieSet: Boolean
        get() = sapisid.isNotBlank() &&
            sid.isNotBlank() &&
            hsid.isNotBlank() &&
            ssid.isNotBlank()
}

/**
 * Utilidades puras (probables en JVM sin dependencia de Android) para analizar, fusionar y
 * reconstruir las cookies de sesión de YouTube Music (`SAPISID`, `SID`, `HSID`, `SSID`).
 */
object YouTubeAuthCookies {

    const val COOKIE_SAPISID = "SAPISID"
    const val COOKIE_SECURE_3PAPISID = "__Secure-3PAPISID"
    const val COOKIE_SID = "SID"
    const val COOKIE_SECURE_3PSID = "__Secure-3PSID"
    const val COOKIE_HSID = "HSID"
    const val COOKIE_SSID = "SSID"

    private val CORE_COOKIE_NAMES = setOf(
        COOKIE_SAPISID,
        COOKIE_SID,
        COOKIE_HSID,
        COOKIE_SSID
    )

    /**
     * Parsea una cabecera HTTP `Cookie` en un mapa ordenado clave -> valor descartando entradas vacías.
     */
    fun parseCookieHeader(cookieHeader: String?): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        if (cookieHeader.isNullOrBlank()) return result

        cookieHeader.split(';').forEach { segment ->
            val trimmed = segment.trim()
            if (trimmed.isEmpty()) return@forEach
            val eqIndex = trimmed.indexOf('=')
            if (eqIndex <= 0) return@forEach
            val name = trimmed.substring(0, eqIndex).trim()
            val value = trimmed.substring(eqIndex + 1).trim()
            if (name.isNotEmpty() && value.isNotEmpty() && isSafeCookieToken(name, value)) {
                result[name] = value
            }
        }
        return result
    }

    /**
     * Fusiona múltiples cadenas de cookies ordenadas de menor a mayor prioridad (por ejemplo:
     * `accounts.google.com` -> `www.youtube.com` -> `music.youtube.com`) y extrae `SAPISID`, `SID`,
     * `HSID` y `SSID`.
     */
    fun mergeAndExtract(vararg cookieHeadersLowestToHighestPriority: String?): ParsedYouTubeAuthCookies {
        val merged = LinkedHashMap<String, String>()
        cookieHeadersLowestToHighestPriority.forEach { header ->
            parseCookieHeader(header).forEach { (name, value) ->
                merged[name] = value
            }
        }

        val sapisid = merged[COOKIE_SAPISID]
            ?.takeIf { it.isNotBlank() }
            ?: merged[COOKIE_SECURE_3PAPISID].orEmpty()
        val sid = merged[COOKIE_SID]
            ?.takeIf { it.isNotBlank() }
            ?: merged[COOKIE_SECURE_3PSID].orEmpty()
        val hsid = merged[COOKIE_HSID].orEmpty()
        val ssid = merged[COOKIE_SSID].orEmpty()

        // Garantiza que las claves estándar SAPISID y SID existan en la cabecera fusionada si vinieron con prefijo __Secure-3P
        if (sapisid.isNotBlank() && merged[COOKIE_SAPISID].isNullOrBlank()) {
            merged[COOKIE_SAPISID] = sapisid
        }
        if (sid.isNotBlank() && merged[COOKIE_SID].isNullOrBlank()) {
            merged[COOKIE_SID] = sid
        }

        return ParsedYouTubeAuthCookies(
            sapisid = sapisid,
            sid = sid,
            hsid = hsid,
            ssid = ssid,
            rawCookies = formatCookieMap(merged)
        )
    }

    /**
     * Reconstruye la cabecera `Cookie` completa a partir de las cookies crudas restauradas y los
     * valores individuales cifrados (`SAPISID`, `SID`, `HSID`, `SSID`) para garantizar que ninguno
     * falte al restaurar sesión tras un reinicio de la app.
     */
    fun composeAuthenticatedCookieHeader(
        rawCookies: String,
        sapisid: String = "",
        sid: String = "",
        hsid: String = "",
        ssid: String = ""
    ): String {
        val merged = parseCookieHeader(rawCookies)

        val cleanSapisid = sapisid.trim()
        val cleanSid = sid.trim()
        val cleanHsid = hsid.trim()
        val cleanSsid = ssid.trim()

        if (cleanSapisid.isNotBlank() && isSafeCookieToken(COOKIE_SAPISID, cleanSapisid)) {
            merged[COOKIE_SAPISID] = cleanSapisid
        }
        if (cleanSid.isNotBlank() && isSafeCookieToken(COOKIE_SID, cleanSid)) {
            merged[COOKIE_SID] = cleanSid
        }
        if (cleanHsid.isNotBlank() && isSafeCookieToken(COOKIE_HSID, cleanHsid)) {
            merged[COOKIE_HSID] = cleanHsid
        }
        if (cleanSsid.isNotBlank() && isSafeCookieToken(COOKIE_SSID, cleanSsid)) {
            merged[COOKIE_SSID] = cleanSsid
        }

        return formatCookieMap(merged)
    }

    /**
     * Extrae el valor individual de una cookie concreta dentro de una cabecera `Cookie`.
     */
    fun extractCookieValue(rawCookies: String?, cookieName: String): String {
        if (rawCookies.isNullOrBlank() || cookieName.isBlank()) return ""
        return parseCookieHeader(rawCookies)[cookieName].orEmpty()
    }

    /**
     * Genera las cabeceras `Set-Cookie` seguras (`Path=/; Secure`) listas para hidratar
     * `android.webkit.CookieManager` al restaurar una sesión persistida.
     */
    fun buildWebViewSetCookieEntries(
        rawCookies: String,
        sapisid: String = "",
        sid: String = "",
        hsid: String = "",
        ssid: String = ""
    ): List<String> {
        val composed = composeAuthenticatedCookieHeader(
            rawCookies = rawCookies,
            sapisid = sapisid,
            sid = sid,
            hsid = hsid,
            ssid = ssid
        )
        val parsed = parseCookieHeader(composed)
        if (parsed.isEmpty()) return emptyList()

        return parsed.entries.map { (name, value) ->
            val secureFlag = if (name.startsWith("__Secure-") || name.startsWith("__Host-") || name in CORE_COOKIE_NAMES) {
                "; Secure"
            } else {
                ""
            }
            "$name=$value; Path=/$secureFlag"
        }
    }

    private fun formatCookieMap(entries: Map<String, String>): String {
        if (entries.isEmpty()) return ""
        return entries.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    /**
     * Previene inyección de cabeceras HTTP (`CR`/`LF`) o nombres inválidos al componer cookies.
     */
    private fun isSafeCookieToken(name: String, value: String): Boolean {
        if (name.any { it == '\r' || it == '\n' || it == ';' || it == '=' || it.isWhitespace() }) {
            return false
        }
        if (value.any { it == '\r' || it == '\n' || it == ';' }) {
            return false
        }
        return true
    }
}
