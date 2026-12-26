package com.example.data.local.preferences

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

private val Context.zuneDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "zune_music_preferences"
)

/**
 * Calidad de audio para streaming y descargas de YouTube Music.
 */
enum class AudioQualityPreset {
    LOW,
    NORMAL,
    HIGH
}

/**
 * Artista favorito persistido tras el flujo de bienvenida para personalización de recomendaciones.
 */
@Immutable
@Serializable
data class FavoriteArtistPreference(
    val id: String,
    val name: String,
    val genre: String,
    val avatarUrl: String? = null
)

/**
 * Metadatos persistentes de una playlist descargada para uso sin conexión, preservando su título,
 * carátula y orden exacto de pistas para agrupar los archivos descargados en Local y Modo Offline
 * sin modificar el esquema de `ZuneDatabase`.
 */
@Immutable
@Serializable
data class DownloadedPlaylistGroupPreference(
    val playlistKey: String,
    val title: String,
    val artworkUri: String? = null,
    val orderedTrackIds: List<String> = emptyList(),
    val orderedVideoIds: List<String> = emptyList(),
    val updatedAtEpochMs: Long = 0L
)

/**
 * Caché local persistida en DataStore de la última respuesta exitosa de «Éxitos Globales»
 * (Deezer) para mostrar resultados ante errores temporales de red, HTTP 403 o límites de cuota
 * sin modificar el esquema de `ZuneDatabase`.
 */
@Immutable
@Serializable
data class CachedGlobalHitItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "Deezer",
    val durationMs: Long = 0L,
    val artworkUri: String? = null,
    val albumId: Long? = null,
    val trackNumber: Int? = null
)

/**
 * Estado inmutable de preferencias de usuario, sesión autenticada, apariencia, reproducción y gestos.
 */
@Immutable
data class ZuneUserPreferences(
    val isSignedIn: Boolean = false,
    val isOfflineMode: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val userName: String = "",
    val userEmail: String = "",
    val userAvatarUrl: String = "",
    val sapisid: String = "",
    val sid: String = "",
    val hsid: String = "",
    val ssid: String = "",
    val rawCookies: String = "",
    val visitorData: String = "",
    val dataSyncId: String = "",
    val lastLibrarySyncEpochMs: Long = 0L,
    val favoriteArtists: List<FavoriteArtistPreference> = emptyList(),
    val favoriteArtistNames: Set<String> = emptySet(),
    val favoriteGenres: Set<String> = emptySet(),
    val onlinePlaylistIds: Set<String> = emptySet(),
    val offlinePlaylistIds: Set<String> = emptySet(),
    val removedCollectionAlbumKeys: Set<String> = emptySet(),
    val removedCollectionArtistKeys: Set<String> = emptySet(),
    val removedCollectionRemotePlaylistKeys: Set<String> = emptySet(),
    val removedCollectionSongIds: Set<String> = emptySet(),
    val downloadedPlaylistGroups: List<DownloadedPlaylistGroupPreference> = emptyList(),
    // Catálogo público Deezer activo automáticamente en segundo plano (sin OAuth)
    val isDeezerConnected: Boolean = true,
    val deezerUserId: String = "",
    val deezerDisplayName: String = "",
    val deezerAvatarUrl: String = "",
    val deezerImportedPlaylistCount: Int = 0,
    // Personalización y apariencia
    val themeMode: ZuneThemeMode = ZuneThemeMode.AMOLED,
    val accentColor: ZuneAccentColor = ZuneAccentColor.MAGENTA,
    val initialHomeTab: String = "MUSIC",
    val reactiveVisualizerEnabled: Boolean = true,
    // Reproducción
    val preferOpusAudio: Boolean = true,
    val skipSponsorSegments: Boolean = true,
    val crossfadeSeconds: Int = 6,
    val audioQuality: AudioQualityPreset = AudioQualityPreset.NORMAL,
    val gaplessPlayback: Boolean = true,
    val syncedLyricsEnabled: Boolean = false,
    val floatingLyricsEnabled: Boolean = false,
    val animationsEnabled: Boolean = true,
    val animationSpeedMultiplier: Float = 1.0f,
    // Diseño del reproductor
    val showPlayerTopBar: Boolean = false,
    val showPlayerBottomBar: Boolean = false,
    // Gestos
    val swipeDownToDismissPlayer: Boolean = true,
    val swipeUpMiniPlayerToOpen: Boolean = true,
    val miniPlayerSwipeGesturesEnabled: Boolean = true
) {
    val hasActiveEntry: Boolean
        get() = isSignedIn || isOfflineMode

    /**
     * Indica si existe una sesión autenticada de YouTube Music restaurable con cookies cifradas.
     */
    val hasPersistedYouTubeSession: Boolean
        get() = isSignedIn && !isOfflineMode && (
            sapisid.isNotBlank() ||
                sid.isNotBlank() ||
                hsid.isNotBlank() ||
                ssid.isNotBlank() ||
                rawCookies.isNotBlank()
            )
}

/**
 * Almacén reactivo de preferencias basado en Jetpack DataStore.
 * Cifra en reposo las credenciales de sesión web (`SAPISID`, `SID`, `HSID`, `SSID`, `rawCookies`,
 * `visitorData` y `dataSyncId`) mediante Android Keystore AES-256-GCM.
 */
@Singleton
class ZunePreferencesDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val dataStore: DataStore<Preferences> = context.zuneDataStore

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheLock = Any()

    private data class EncryptedSessionKey(
        val rawCookies: String,
        val sapisid: String,
        val sid: String,
        val hsid: String,
        val ssid: String,
        val visitorData: String,
        val dataSyncId: String
    )

    private data class DecryptedSessionBundle(
        val sapisid: String = "",
        val sid: String = "",
        val hsid: String = "",
        val ssid: String = "",
        val restoredCookies: String = "",
        val visitorData: String = "",
        val dataSyncId: String = ""
    )

    private var cachedEncryptedSessionKey: EncryptedSessionKey? = null
    private var cachedDecryptedSession: DecryptedSessionBundle = DecryptedSessionBundle()
    private var cachedArtistsJson: String? = null
    private var cachedParsedArtists: List<FavoriteArtistPreference> = emptyList()
    private var cachedDownloadedGroupsJson: String? = null
    private var cachedParsedDownloadedGroups: List<DownloadedPlaylistGroupPreference> = emptyList()

    private fun resolveDecryptedSession(prefs: Preferences): DecryptedSessionBundle {
        val key = EncryptedSessionKey(
            rawCookies = prefs[Keys.ENCRYPTED_RAW_COOKIES].orEmpty(),
            sapisid = prefs[Keys.ENCRYPTED_SAPISID].orEmpty(),
            sid = prefs[Keys.ENCRYPTED_SID].orEmpty(),
            hsid = prefs[Keys.ENCRYPTED_HSID].orEmpty(),
            ssid = prefs[Keys.ENCRYPTED_SSID].orEmpty(),
            visitorData = prefs[Keys.ENCRYPTED_VISITOR_DATA].orEmpty(),
            dataSyncId = prefs[Keys.ENCRYPTED_DATA_SYNC_ID].orEmpty()
        )
        synchronized(cacheLock) {
            if (key == cachedEncryptedSessionKey) {
                return cachedDecryptedSession
            }
        }

        val decrypted = if (
            key.rawCookies.isEmpty() &&
            key.sapisid.isEmpty() &&
            key.sid.isEmpty() &&
            key.hsid.isEmpty() &&
            key.ssid.isEmpty() &&
            key.visitorData.isEmpty() &&
            key.dataSyncId.isEmpty()
        ) {
            DecryptedSessionBundle()
        } else {
            val decryptedRawCookies = SessionCrypto.decrypt(key.rawCookies)
            val decryptedSapisid = SessionCrypto.decrypt(key.sapisid)
                .ifBlank { YouTubeAuthCookies.extractCookieValue(decryptedRawCookies, YouTubeAuthCookies.COOKIE_SAPISID) }
                .ifBlank { YouTubeAuthCookies.extractCookieValue(decryptedRawCookies, YouTubeAuthCookies.COOKIE_SECURE_3PAPISID) }
            val decryptedSid = SessionCrypto.decrypt(key.sid)
                .ifBlank { YouTubeAuthCookies.extractCookieValue(decryptedRawCookies, YouTubeAuthCookies.COOKIE_SID) }
                .ifBlank { YouTubeAuthCookies.extractCookieValue(decryptedRawCookies, YouTubeAuthCookies.COOKIE_SECURE_3PSID) }
            val decryptedHsid = SessionCrypto.decrypt(key.hsid)
                .ifBlank { YouTubeAuthCookies.extractCookieValue(decryptedRawCookies, YouTubeAuthCookies.COOKIE_HSID) }
            val decryptedSsid = SessionCrypto.decrypt(key.ssid)
                .ifBlank { YouTubeAuthCookies.extractCookieValue(decryptedRawCookies, YouTubeAuthCookies.COOKIE_SSID) }
            val restoredCookies = YouTubeAuthCookies.composeAuthenticatedCookieHeader(
                rawCookies = decryptedRawCookies,
                sapisid = decryptedSapisid,
                sid = decryptedSid,
                hsid = decryptedHsid,
                ssid = decryptedSsid
            )
            DecryptedSessionBundle(
                sapisid = decryptedSapisid,
                sid = decryptedSid,
                hsid = decryptedHsid,
                ssid = decryptedSsid,
                restoredCookies = restoredCookies,
                visitorData = SessionCrypto.decrypt(key.visitorData),
                dataSyncId = SessionCrypto.decrypt(key.dataSyncId)
            )
        }

        synchronized(cacheLock) {
            cachedEncryptedSessionKey = key
            cachedDecryptedSession = decrypted
        }
        return decrypted
    }

    private fun resolveParsedArtists(savedArtistsJson: String): List<FavoriteArtistPreference> {
        synchronized(cacheLock) {
            if (savedArtistsJson == cachedArtistsJson) {
                return cachedParsedArtists
            }
        }
        val parsed = if (savedArtistsJson.isNotBlank()) {
            runCatching {
                json.decodeFromString<List<FavoriteArtistPreference>>(savedArtistsJson)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        synchronized(cacheLock) {
            cachedArtistsJson = savedArtistsJson
            cachedParsedArtists = parsed
        }
        return parsed
    }

    private fun resolveParsedDownloadedGroups(savedGroupsJson: String): List<DownloadedPlaylistGroupPreference> {
        synchronized(cacheLock) {
            if (savedGroupsJson == cachedDownloadedGroupsJson) {
                return cachedParsedDownloadedGroups
            }
        }
        val parsed = if (savedGroupsJson.isNotBlank()) {
            runCatching {
                json.decodeFromString<List<DownloadedPlaylistGroupPreference>>(savedGroupsJson)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        synchronized(cacheLock) {
            cachedDownloadedGroupsJson = savedGroupsJson
            cachedParsedDownloadedGroups = parsed
        }
        return parsed
    }

    val preferencesFlow: Flow<ZuneUserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val parsedArtists = resolveParsedArtists(prefs[Keys.FAVORITE_ARTISTS_JSON].orEmpty())
            val parsedDownloadedGroups = resolveParsedDownloadedGroups(
                prefs[Keys.DOWNLOADED_PLAYLIST_GROUPS_JSON].orEmpty()
            )
            val session = resolveDecryptedSession(prefs)

            val themeMode = parseEnum(prefs[Keys.THEME_MODE], ZuneThemeMode.AMOLED)
            val accentColor = parseEnum(prefs[Keys.ACCENT_COLOR], ZuneAccentColor.MAGENTA)
            val audioQuality = parseEnum(prefs[Keys.AUDIO_QUALITY], AudioQualityPreset.NORMAL)

            ZuneUserPreferences(
                isSignedIn = prefs[Keys.IS_SIGNED_IN] ?: false,
                isOfflineMode = prefs[Keys.IS_OFFLINE_MODE] ?: false,
                onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
                userName = prefs[Keys.USER_NAME].orEmpty(),
                userEmail = prefs[Keys.USER_EMAIL].orEmpty(),
                userAvatarUrl = prefs[Keys.USER_AVATAR_URL].orEmpty(),
                sapisid = session.sapisid,
                sid = session.sid,
                hsid = session.hsid,
                ssid = session.ssid,
                rawCookies = session.restoredCookies,
                visitorData = session.visitorData,
                dataSyncId = session.dataSyncId,
                lastLibrarySyncEpochMs = prefs[Keys.LAST_LIBRARY_SYNC_EPOCH_MS] ?: 0L,
                favoriteArtists = parsedArtists,
                favoriteArtistNames = prefs[Keys.FAVORITE_ARTIST_NAMES] ?: emptySet(),
                favoriteGenres = prefs[Keys.FAVORITE_GENRES] ?: emptySet(),
                onlinePlaylistIds = prefs[Keys.ONLINE_PLAYLIST_IDS] ?: emptySet(),
                offlinePlaylistIds = prefs[Keys.OFFLINE_PLAYLIST_IDS] ?: emptySet(),
                removedCollectionAlbumKeys = prefs[Keys.REMOVED_COLLECTION_ALBUM_KEYS] ?: emptySet(),
                removedCollectionArtistKeys = prefs[Keys.REMOVED_COLLECTION_ARTIST_KEYS] ?: emptySet(),
                removedCollectionRemotePlaylistKeys = prefs[Keys.REMOVED_COLLECTION_REMOTE_PLAYLIST_KEYS] ?: emptySet(),
                removedCollectionSongIds = prefs[Keys.REMOVED_COLLECTION_SONG_IDS] ?: emptySet(),
                downloadedPlaylistGroups = parsedDownloadedGroups,
                isDeezerConnected = prefs[Keys.IS_DEEZER_CONNECTED] ?: true,
                deezerUserId = prefs[Keys.DEEZER_USER_ID].orEmpty(),
                deezerDisplayName = prefs[Keys.DEEZER_DISPLAY_NAME].orEmpty(),
                deezerAvatarUrl = prefs[Keys.DEEZER_AVATAR_URL].orEmpty(),
                deezerImportedPlaylistCount = (prefs[Keys.DEEZER_IMPORTED_PLAYLIST_COUNT] ?: 0).coerceAtLeast(0),
                themeMode = themeMode,
                accentColor = accentColor,
                initialHomeTab = prefs[Keys.INITIAL_HOME_TAB].orEmpty().ifBlank { "MUSIC" },
                reactiveVisualizerEnabled = prefs[Keys.REACTIVE_VISUALIZER_ENABLED] ?: true,
                preferOpusAudio = prefs[Keys.PREFER_OPUS_AUDIO] ?: true,
                skipSponsorSegments = prefs[Keys.SKIP_SPONSOR_SEGMENTS] ?: true,
                crossfadeSeconds = (prefs[Keys.CROSSFADE_SECONDS] ?: 6).coerceIn(0, 12),
                audioQuality = audioQuality,
                gaplessPlayback = prefs[Keys.GAPLESS_PLAYBACK] ?: true,
                syncedLyricsEnabled = prefs[Keys.SYNCED_LYRICS_ENABLED] ?: false,
                floatingLyricsEnabled = prefs[Keys.FLOATING_LYRICS_ENABLED] ?: false,
                animationsEnabled = prefs[Keys.ANIMATIONS_ENABLED] ?: true,
                animationSpeedMultiplier = (prefs[Keys.ANIMATION_SPEED_MULTIPLIER] ?: 1.0f).coerceIn(0.5f, 2.0f),
                showPlayerTopBar = prefs[Keys.SHOW_PLAYER_TOP_BAR] ?: false,
                showPlayerBottomBar = prefs[Keys.SHOW_PLAYER_BOTTOM_BAR] ?: false,
                swipeDownToDismissPlayer = prefs[Keys.SWIPE_DOWN_DISMISS] ?: true,
                swipeUpMiniPlayerToOpen = prefs[Keys.SWIPE_UP_OPEN] ?: true,
                miniPlayerSwipeGesturesEnabled = prefs[Keys.MINI_PLAYER_SWIPE_GESTURES] ?: true
            )
        }
        .distinctUntilChanged()
        .shareIn(
            scope = storeScope,
            started = SharingStarted.Eagerly,
            replay = 1
        )

    suspend fun saveGoogleSession(
        sapisid: String,
        rawCookies: String,
        userName: String,
        userEmail: String,
        userAvatarUrl: String,
        sid: String = "",
        hsid: String = "",
        ssid: String = "",
        visitorData: String = "",
        dataSyncId: String = ""
    ) {
        val safeAvatar = userAvatarUrl.trim().takeIf { it.startsWith("https://") }.orEmpty()
        val parsed = YouTubeAuthCookies.mergeAndExtract(rawCookies)
        val effectiveSapisid = sapisid.trim().ifBlank { parsed.sapisid }
        val effectiveSid = sid.trim().ifBlank { parsed.sid }
        val effectiveHsid = hsid.trim().ifBlank { parsed.hsid }
        val effectiveSsid = ssid.trim().ifBlank { parsed.ssid }
        val composedCookies = YouTubeAuthCookies.composeAuthenticatedCookieHeader(
            rawCookies = parsed.rawCookies.ifBlank { rawCookies },
            sapisid = effectiveSapisid,
            sid = effectiveSid,
            hsid = effectiveHsid,
            ssid = effectiveSsid
        )
        val cleanVisitorData = visitorData.trim()
        val cleanDataSyncId = dataSyncId.trim()

        dataStore.edit { prefs ->
            prefs[Keys.IS_SIGNED_IN] = true
            prefs[Keys.IS_OFFLINE_MODE] = false
            prefs[Keys.USER_NAME] = userName.trim()
            prefs[Keys.USER_EMAIL] = userEmail.trim()
            prefs[Keys.USER_AVATAR_URL] = safeAvatar
            prefs[Keys.ENCRYPTED_SAPISID] = SessionCrypto.encrypt(effectiveSapisid)
            prefs[Keys.ENCRYPTED_SID] = SessionCrypto.encrypt(effectiveSid)
            prefs[Keys.ENCRYPTED_HSID] = SessionCrypto.encrypt(effectiveHsid)
            prefs[Keys.ENCRYPTED_SSID] = SessionCrypto.encrypt(effectiveSsid)
            prefs[Keys.ENCRYPTED_RAW_COOKIES] = SessionCrypto.encrypt(composedCookies)
            if (cleanVisitorData.isNotBlank()) {
                prefs[Keys.ENCRYPTED_VISITOR_DATA] = SessionCrypto.encrypt(cleanVisitorData)
            }
            if (cleanDataSyncId.isNotBlank()) {
                prefs[Keys.ENCRYPTED_DATA_SYNC_ID] = SessionCrypto.encrypt(cleanDataSyncId)
            }
        }
    }

    /**
     * Persiste cifrado un `visitorData` actualizado cuando InnerTubeX obtiene o renueva el token
     * de visitante para mantener consistencia de sesión entre reinicios.
     */
    suspend fun updateVisitorData(visitorData: String) {
        val clean = visitorData.trim()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            prefs[Keys.ENCRYPTED_VISITOR_DATA] = SessionCrypto.encrypt(clean)
        }
    }

    /**
     * Completa metadatos del perfil autenticado (`userName`, `userEmail`, `userAvatarUrl`)
     * obtenidos vía InnerTube `accountMenu` si faltaban al capturar las cookies en WebView.
     */
    suspend fun updateUserProfileIfMissing(
        userName: String,
        userEmail: String,
        userAvatarUrl: String
    ) {
        val cleanName = userName.trim()
        val cleanEmail = userEmail.trim()
        val safeAvatar = userAvatarUrl.trim().takeIf { it.startsWith("https://") }.orEmpty()
        dataStore.edit { prefs ->
            if (prefs[Keys.IS_SIGNED_IN] != true) return@edit
            val existingName = prefs[Keys.USER_NAME].orEmpty()
            if (cleanName.isNotBlank() && (existingName.isBlank() || existingName == "Usuario Zune")) {
                prefs[Keys.USER_NAME] = cleanName
            }
            if (cleanEmail.isNotBlank() && prefs[Keys.USER_EMAIL].isNullOrBlank()) {
                prefs[Keys.USER_EMAIL] = cleanEmail
            }
            if (safeAvatar.isNotBlank() && prefs[Keys.USER_AVATAR_URL].isNullOrBlank()) {
                prefs[Keys.USER_AVATAR_URL] = safeAvatar
            }
        }
    }

    suspend fun markLibrarySynced(timestampMs: Long = System.currentTimeMillis()) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_LIBRARY_SYNC_EPOCH_MS] = timestampMs
        }
    }

    suspend fun enterOfflineMode() {
        dataStore.edit { prefs ->
            prefs[Keys.IS_OFFLINE_MODE] = true
            prefs[Keys.IS_SIGNED_IN] = false
            prefs[Keys.USER_NAME] = "Modo Local"
            prefs[Keys.USER_EMAIL] = ""
            prefs[Keys.USER_AVATAR_URL] = ""
            prefs.remove(Keys.ENCRYPTED_SAPISID)
            prefs.remove(Keys.ENCRYPTED_SID)
            prefs.remove(Keys.ENCRYPTED_HSID)
            prefs.remove(Keys.ENCRYPTED_SSID)
            prefs.remove(Keys.ENCRYPTED_RAW_COOKIES)
            prefs.remove(Keys.ENCRYPTED_VISITOR_DATA)
            prefs.remove(Keys.ENCRYPTED_DATA_SYNC_ID)
            prefs.remove(Keys.LAST_LIBRARY_SYNC_EPOCH_MS)
        }
    }

    suspend fun setOfflineMode(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IS_OFFLINE_MODE] = enabled
        }
    }

    suspend fun connectDeezer(
        userId: String = "",
        displayName: String = "",
        avatarUrl: String = "",
        importedPlaylistCount: Int = 0
    ) {
        val cleanUserId = userId.trim().take(24)
        val cleanName = displayName.trim().take(80)
        val safeAvatar = avatarUrl.trim().takeIf { it.startsWith("https://") }.orEmpty()
        dataStore.edit { prefs ->
            prefs[Keys.IS_DEEZER_CONNECTED] = true
            if (cleanUserId.isNotEmpty()) {
                prefs[Keys.DEEZER_USER_ID] = cleanUserId
            }
            if (cleanName.isNotEmpty()) {
                prefs[Keys.DEEZER_DISPLAY_NAME] = cleanName
            }
            if (safeAvatar.isNotEmpty()) {
                prefs[Keys.DEEZER_AVATAR_URL] = safeAvatar
            }
            if (importedPlaylistCount > 0) {
                val previous = (prefs[Keys.DEEZER_IMPORTED_PLAYLIST_COUNT] ?: 0).coerceAtLeast(0)
                prefs[Keys.DEEZER_IMPORTED_PLAYLIST_COUNT] = previous + importedPlaylistCount
            }
        }
    }

    suspend fun disconnectDeezer() {
        dataStore.edit { prefs ->
            prefs[Keys.IS_DEEZER_CONNECTED] = false
            prefs.remove(Keys.DEEZER_USER_ID)
            prefs.remove(Keys.DEEZER_DISPLAY_NAME)
            prefs.remove(Keys.DEEZER_AVATAR_URL)
            prefs.remove(Keys.DEEZER_IMPORTED_PLAYLIST_COUNT)
        }
    }

    suspend fun saveFavoriteArtistsAndGenres(
        artists: List<FavoriteArtistPreference>,
        genres: Set<String>
    ) {
        val cleanArtists = artists.distinctBy { it.id }
        val cleanGenres = genres.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        dataStore.edit { prefs ->
            prefs[Keys.FAVORITE_ARTISTS_JSON] = json.encodeToString(cleanArtists)
            prefs[Keys.FAVORITE_ARTIST_NAMES] = cleanArtists.map { it.name }.toSet()
            prefs[Keys.FAVORITE_GENRES] = cleanGenres
            prefs[Keys.ONBOARDING_COMPLETED] = true
        }
    }

    suspend fun setThemeMode(mode: ZuneThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAccentColor(accent: ZuneAccentColor) {
        dataStore.edit { it[Keys.ACCENT_COLOR] = accent.name }
    }

    suspend fun setInitialHomeTab(tabName: String) {
        val clean = tabName.trim().uppercase()
        if (clean.isEmpty()) return
        dataStore.edit { it[Keys.INITIAL_HOME_TAB] = clean }
    }

    suspend fun setReactiveVisualizerEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.REACTIVE_VISUALIZER_ENABLED] = enabled }
    }

    suspend fun setAudioPreferences(preferOpus: Boolean, skipSponsorSegments: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.PREFER_OPUS_AUDIO] = preferOpus
            prefs[Keys.SKIP_SPONSOR_SEGMENTS] = skipSponsorSegments
        }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        dataStore.edit { it[Keys.CROSSFADE_SECONDS] = seconds.coerceIn(0, 12) }
    }

    suspend fun setAudioQuality(quality: AudioQualityPreset) {
        dataStore.edit { prefs ->
            prefs[Keys.AUDIO_QUALITY] = quality.name
            prefs[Keys.PREFER_OPUS_AUDIO] = quality != AudioQualityPreset.LOW
        }
    }

    suspend fun setGaplessPlayback(enabled: Boolean) {
        dataStore.edit { it[Keys.GAPLESS_PLAYBACK] = enabled }
    }

    suspend fun setSyncedLyricsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SYNCED_LYRICS_ENABLED] = enabled }
    }

    suspend fun setAnimationsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ANIMATIONS_ENABLED] = enabled }
    }

    suspend fun setAnimationSpeedMultiplier(multiplier: Float) {
        val snapped = (kotlin.math.round(multiplier * 4f) / 4f).coerceIn(0.5f, 2.0f)
        dataStore.edit { it[Keys.ANIMATION_SPEED_MULTIPLIER] = snapped }
    }

    suspend fun setFloatingLyricsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.FLOATING_LYRICS_ENABLED] = enabled }
    }

    suspend fun setShowPlayerTopBar(enabled: Boolean) {
        dataStore.edit { it[Keys.SHOW_PLAYER_TOP_BAR] = enabled }
    }

    suspend fun setShowPlayerBottomBar(enabled: Boolean) {
        dataStore.edit { it[Keys.SHOW_PLAYER_BOTTOM_BAR] = enabled }
    }

    suspend fun setSwipeDownToDismissPlayer(enabled: Boolean) {
        dataStore.edit { it[Keys.SWIPE_DOWN_DISMISS] = enabled }
    }

    suspend fun setSwipeUpMiniPlayerToOpen(enabled: Boolean) {
        dataStore.edit { it[Keys.SWIPE_UP_OPEN] = enabled }
    }

    suspend fun setMiniPlayerSwipeGesturesEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.MINI_PLAYER_SWIPE_GESTURES] = enabled }
    }

    /**
     * Registra de forma persistente el origen exclusivo (**Online** vs. **Offline**) de una
     * playlist almacenada en Room sin alterar el esquema de `ZuneDatabase`.
     */
    suspend fun registerPlaylistOrigin(
        playlistId: Long,
        isOnlineOrigin: Boolean,
        sourceBrowseId: String? = null
    ) {
        if (playlistId <= 0L) return
        val tokens = buildPlaylistOriginTokens(playlistId, sourceBrowseId)
        dataStore.edit { prefs ->
            val currentOnline = (prefs[Keys.ONLINE_PLAYLIST_IDS] ?: emptySet()).toMutableSet()
            val currentOffline = (prefs[Keys.OFFLINE_PLAYLIST_IDS] ?: emptySet()).toMutableSet()
            if (isOnlineOrigin) {
                currentOnline.addAll(tokens)
                currentOffline.removeAll(tokens)
            } else {
                currentOffline.addAll(tokens)
                currentOnline.removeAll(tokens)
            }
            prefs[Keys.ONLINE_PLAYLIST_IDS] = currentOnline
            prefs[Keys.OFFLINE_PLAYLIST_IDS] = currentOffline
        }
    }

    /**
     * Persiste en lote la reclasificación automática de playlists ya existentes en Room
     * que todavía no tenían origen explícito registrado.
     */
    suspend fun registerPlaylistOriginsBatch(
        onlineTokens: Set<String>,
        offlineTokens: Set<String>
    ) {
        if (onlineTokens.isEmpty() && offlineTokens.isEmpty()) return
        dataStore.edit { prefs ->
            val currentOnline = (prefs[Keys.ONLINE_PLAYLIST_IDS] ?: emptySet()).toMutableSet()
            val currentOffline = (prefs[Keys.OFFLINE_PLAYLIST_IDS] ?: emptySet()).toMutableSet()
            onlineTokens.forEach { token ->
                if (token !in currentOffline) currentOnline.add(token)
            }
            offlineTokens.forEach { token ->
                if (token !in currentOnline) currentOffline.add(token)
            }
            prefs[Keys.ONLINE_PLAYLIST_IDS] = currentOnline
            prefs[Keys.OFFLINE_PLAYLIST_IDS] = currentOffline
        }
    }

    /**
     * Elimina los identificadores de una playlist borrada de ambos registros de origen.
     */
    suspend fun unregisterPlaylistOrigin(
        playlistId: Long?,
        sourceBrowseId: String? = null
    ) {
        val tokens = buildSet {
            if (playlistId != null && playlistId > 0L) add(playlistId.toString())
            val cleanBrowse = sourceBrowseId?.trim().orEmpty()
            if (cleanBrowse.isNotEmpty()) add("browse:$cleanBrowse")
        }
        if (tokens.isEmpty()) return
        dataStore.edit { prefs ->
            val currentOnline = prefs[Keys.ONLINE_PLAYLIST_IDS] ?: emptySet()
            val currentOffline = prefs[Keys.OFFLINE_PLAYLIST_IDS] ?: emptySet()
            if (tokens.any { it in currentOnline }) {
                prefs[Keys.ONLINE_PLAYLIST_IDS] = currentOnline - tokens
            }
            if (tokens.any { it in currentOffline }) {
                prefs[Keys.OFFLINE_PLAYLIST_IDS] = currentOffline - tokens
            }
        }
    }

    /**
     * Persiste claves de álbumes quitados desde Colección para mantenerlos ocultos tras refrescos
     * sin alterar el esquema de `ZuneDatabase`.
     */
    suspend fun markCollectionAlbumRemoved(keys: Set<String>) {
        val clean = keys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            prefs[Keys.REMOVED_COLLECTION_ALBUM_KEYS] =
                (prefs[Keys.REMOVED_COLLECTION_ALBUM_KEYS] ?: emptySet()) + clean
        }
    }

    /**
     * Persiste claves de artistas quitados desde Colección.
     */
    suspend fun markCollectionArtistRemoved(keys: Set<String>) {
        val clean = keys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            prefs[Keys.REMOVED_COLLECTION_ARTIST_KEYS] =
                (prefs[Keys.REMOVED_COLLECTION_ARTIST_KEYS] ?: emptySet()) + clean
        }
    }

    /**
     * Quita claves de artistas del registro de eliminados cuando el usuario vuelve a seguirlos.
     */
    suspend fun unmarkCollectionArtistRemoved(keys: Set<String>) {
        val clean = keys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.REMOVED_COLLECTION_ARTIST_KEYS] ?: emptySet()
            if (clean.any { it in current }) {
                prefs[Keys.REMOVED_COLLECTION_ARTIST_KEYS] = current - clean
            }
        }
    }

    /**
     * Persiste claves de playlists remotas eliminadas desde Colección para evitar que reaparezcan
     * en la siguiente sincronización de YouTube Music.
     */
    suspend fun markCollectionRemotePlaylistRemoved(keys: Set<String>) {
        val clean = keys.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            prefs[Keys.REMOVED_COLLECTION_REMOTE_PLAYLIST_KEYS] =
                (prefs[Keys.REMOVED_COLLECTION_REMOTE_PLAYLIST_KEYS] ?: emptySet()) + clean
        }
    }

    /**
     * Persiste el identificador de una pista eliminada desde Colección (Canciones / Añadido
     * recientemente / Historial).
     */
    suspend fun markCollectionSongRemoved(songKey: String) {
        val clean = songKey.trim()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            prefs[Keys.REMOVED_COLLECTION_SONG_IDS] =
                (prefs[Keys.REMOVED_COLLECTION_SONG_IDS] ?: emptySet()) + clean
        }
    }

    /**
     * Restaura el identificador de una pista cuando vuelve a guardarse o marcarse como favorita.
     */
    suspend fun unmarkCollectionSongRemoved(songKey: String) {
        val clean = songKey.trim()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.REMOVED_COLLECTION_SONG_IDS] ?: emptySet()
            if (clean in current) {
                prefs[Keys.REMOVED_COLLECTION_SONG_IDS] = current - clean
            }
        }
    }

    /**
     * Crea o actualiza la agrupación offline de una playlist descargada, fusionando el orden de
     * pistas y actualizando su carátula/título.
     */
    suspend fun upsertDownloadedPlaylistGroup(group: DownloadedPlaylistGroupPreference) {
        val cleanKey = group.playlistKey.trim()
        if (cleanKey.isEmpty()) return
        dataStore.edit { prefs ->
            val existing = resolveParsedDownloadedGroups(
                prefs[Keys.DOWNLOADED_PLAYLIST_GROUPS_JSON].orEmpty()
            )
            val sanitized = group.copy(
                playlistKey = cleanKey,
                title = group.title.trim().ifBlank { "Playlist sin conexión" },
                updatedAtEpochMs = group.updatedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
            val updated = listOf(sanitized) + existing.filterNot { candidate ->
                candidate.playlistKey.equals(cleanKey, ignoreCase = true) ||
                    candidate.title.trim().equals(sanitized.title, ignoreCase = true)
            }
            prefs[Keys.DOWNLOADED_PLAYLIST_GROUPS_JSON] = json.encodeToString(updated)
        }
    }

    /**
     * Elimina la agrupación offline de una playlist por su clave o título cuando se borran sus
     * descargas o la playlist completa.
     */
    suspend fun removeDownloadedPlaylistGroup(
        playlistKey: String? = null,
        playlistTitle: String? = null
    ) {
        val cleanKey = playlistKey?.trim().orEmpty()
        val cleanTitle = playlistTitle?.trim().orEmpty()
        if (cleanKey.isEmpty() && cleanTitle.isEmpty()) return
        dataStore.edit { prefs ->
            val existing = resolveParsedDownloadedGroups(
                prefs[Keys.DOWNLOADED_PLAYLIST_GROUPS_JSON].orEmpty()
            )
            val filtered = existing.filterNot { candidate ->
                (cleanKey.isNotEmpty() && candidate.playlistKey.equals(cleanKey, ignoreCase = true)) ||
                    (cleanTitle.isNotEmpty() && candidate.title.trim().equals(cleanTitle, ignoreCase = true))
            }
            if (filtered.size != existing.size) {
                prefs[Keys.DOWNLOADED_PLAYLIST_GROUPS_JSON] = json.encodeToString(filtered)
            }
        }
    }

    /**
     * Guarda en DataStore la última respuesta exitosa de «Éxitos Globales» de Deezer.
     */
    suspend fun saveCachedGlobalHits(
        items: List<CachedGlobalHitItem>,
        updatedAtEpochMs: Long = System.currentTimeMillis()
    ) {
        if (items.isEmpty()) return
        val encoded = json.encodeToString(items)
        dataStore.edit { prefs ->
            prefs[Keys.CACHED_GLOBAL_HITS_JSON] = encoded
            prefs[Keys.CACHED_GLOBAL_HITS_UPDATED_AT_MS] = updatedAtEpochMs
        }
    }

    /**
     * Lee desde DataStore la última respuesta exitosa de «Éxitos Globales» de Deezer.
     */
    suspend fun getCachedGlobalHits(): List<CachedGlobalHitItem> {
        val raw = runCatching {
            dataStore.data
                .catch { exception ->
                    if (exception is IOException) emit(emptyPreferences()) else throw exception
                }
                .first()[Keys.CACHED_GLOBAL_HITS_JSON]
                .orEmpty()
        }.getOrDefault("")
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<CachedGlobalHitItem>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun buildPlaylistOriginTokens(
        playlistId: Long,
        sourceBrowseId: String?
    ): Set<String> = buildSet {
        if (playlistId > 0L) add(playlistId.toString())
        val cleanBrowse = sourceBrowseId?.trim().orEmpty()
        if (cleanBrowse.isNotEmpty()) add("browse:$cleanBrowse")
    }

    suspend fun clearSession() {
        dataStore.edit { prefs ->
            prefs[Keys.IS_SIGNED_IN] = false
            prefs[Keys.IS_OFFLINE_MODE] = false
            prefs[Keys.ONBOARDING_COMPLETED] = false
            prefs.remove(Keys.USER_NAME)
            prefs.remove(Keys.USER_EMAIL)
            prefs.remove(Keys.USER_AVATAR_URL)
            prefs.remove(Keys.ENCRYPTED_SAPISID)
            prefs.remove(Keys.ENCRYPTED_SID)
            prefs.remove(Keys.ENCRYPTED_HSID)
            prefs.remove(Keys.ENCRYPTED_SSID)
            prefs.remove(Keys.ENCRYPTED_RAW_COOKIES)
            prefs.remove(Keys.ENCRYPTED_VISITOR_DATA)
            prefs.remove(Keys.ENCRYPTED_DATA_SYNC_ID)
            prefs.remove(Keys.LAST_LIBRARY_SYNC_EPOCH_MS)
            prefs.remove(Keys.FAVORITE_ARTISTS_JSON)
            prefs.remove(Keys.FAVORITE_ARTIST_NAMES)
            prefs.remove(Keys.FAVORITE_GENRES)
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    private object Keys {
        val IS_SIGNED_IN = booleanPreferencesKey("is_signed_in")
        val IS_OFFLINE_MODE = booleanPreferencesKey("is_offline_mode")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_AVATAR_URL = stringPreferencesKey("user_avatar_url")
        val ENCRYPTED_SAPISID = stringPreferencesKey("encrypted_sapisid")
        val ENCRYPTED_SID = stringPreferencesKey("encrypted_sid")
        val ENCRYPTED_HSID = stringPreferencesKey("encrypted_hsid")
        val ENCRYPTED_SSID = stringPreferencesKey("encrypted_ssid")
        val ENCRYPTED_RAW_COOKIES = stringPreferencesKey("encrypted_raw_cookies")
        val ENCRYPTED_VISITOR_DATA = stringPreferencesKey("encrypted_visitor_data")
        val ENCRYPTED_DATA_SYNC_ID = stringPreferencesKey("encrypted_data_sync_id")
        val LAST_LIBRARY_SYNC_EPOCH_MS = longPreferencesKey("last_library_sync_epoch_ms")
        val FAVORITE_ARTISTS_JSON = stringPreferencesKey("favorite_artists_json")
        val FAVORITE_ARTIST_NAMES = stringSetPreferencesKey("favorite_artist_names")
        val FAVORITE_GENRES = stringSetPreferencesKey("favorite_genres")
        val ONLINE_PLAYLIST_IDS = stringSetPreferencesKey("online_playlist_ids")
        val OFFLINE_PLAYLIST_IDS = stringSetPreferencesKey("offline_playlist_ids")
        val REMOVED_COLLECTION_ALBUM_KEYS = stringSetPreferencesKey("removed_collection_album_keys")
        val REMOVED_COLLECTION_ARTIST_KEYS = stringSetPreferencesKey("removed_collection_artist_keys")
        val REMOVED_COLLECTION_REMOTE_PLAYLIST_KEYS = stringSetPreferencesKey("removed_collection_remote_playlist_keys")
        val REMOVED_COLLECTION_SONG_IDS = stringSetPreferencesKey("removed_collection_song_ids")
        val DOWNLOADED_PLAYLIST_GROUPS_JSON = stringPreferencesKey("downloaded_playlist_groups_json")
        val IS_DEEZER_CONNECTED = booleanPreferencesKey("is_deezer_connected")
        val DEEZER_USER_ID = stringPreferencesKey("deezer_user_id")
        val DEEZER_DISPLAY_NAME = stringPreferencesKey("deezer_display_name")
        val DEEZER_AVATAR_URL = stringPreferencesKey("deezer_avatar_url")
        val DEEZER_IMPORTED_PLAYLIST_COUNT = intPreferencesKey("deezer_imported_playlist_count")
        val CACHED_GLOBAL_HITS_JSON = stringPreferencesKey("cached_global_hits_json")
        val CACHED_GLOBAL_HITS_UPDATED_AT_MS = longPreferencesKey("cached_global_hits_updated_at_ms")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val INITIAL_HOME_TAB = stringPreferencesKey("initial_home_tab")
        val REACTIVE_VISUALIZER_ENABLED = booleanPreferencesKey("reactive_visualizer_enabled")
        val PREFER_OPUS_AUDIO = booleanPreferencesKey("prefer_opus_audio")
        val SKIP_SPONSOR_SEGMENTS = booleanPreferencesKey("skip_sponsor_segments")
        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        val GAPLESS_PLAYBACK = booleanPreferencesKey("gapless_playback")
        val SYNCED_LYRICS_ENABLED = booleanPreferencesKey("synced_lyrics_enabled")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val ANIMATION_SPEED_MULTIPLIER = floatPreferencesKey("animation_speed_multiplier")
        val FLOATING_LYRICS_ENABLED = booleanPreferencesKey("floating_lyrics_enabled")
        val SHOW_PLAYER_TOP_BAR = booleanPreferencesKey("show_player_top_bar")
        val SHOW_PLAYER_BOTTOM_BAR = booleanPreferencesKey("show_player_bottom_bar")
        val SWIPE_DOWN_DISMISS = booleanPreferencesKey("swipe_down_dismiss")
        val SWIPE_UP_OPEN = booleanPreferencesKey("swipe_up_open")
        val MINI_PLAYER_SWIPE_GESTURES = booleanPreferencesKey("mini_player_swipe_gestures_enabled")
    }

    private object SessionCrypto {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "zune_music_session_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val IV_DELIMITER = ":"

        private fun getOrCreateSecretKey(): SecretKey {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existingKey = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            if (existingKey != null) return existingKey

            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            return keyGenerator.generateKey()
        }

        fun encrypt(plainText: String): String {
            if (plainText.isEmpty()) return ""
            return runCatching {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
                val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
                val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
                val payload = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
                "$iv$IV_DELIMITER$payload"
            }.getOrDefault("")
        }

        fun decrypt(encoded: String): String {
            if (encoded.isEmpty() || !encoded.contains(IV_DELIMITER)) return ""
            return runCatching {
                val parts = encoded.split(IV_DELIMITER, limit = 2)
                if (parts.size != 2) return ""
                val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
                String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
            }.getOrDefault("")
        }
    }
}
