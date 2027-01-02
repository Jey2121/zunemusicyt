package com.example.playback

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.flac.FlacExtractor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.ogg.OggExtractor
import androidx.media3.extractor.ts.AdtsExtractor
import androidx.media3.extractor.wav.WavExtractor
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.example.audio.AudioOutputMonitor
import com.example.audio.AudioOutputState
import com.example.audio.AudioOutputType
import com.example.audio.ZuneFftAudioProcessor
import com.example.data.cache.BoundedLruCache
import com.example.data.cache.pruneDiskCacheDirectoryLru
import com.example.data.local.database.ZuneDatabase
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.ZunePreferencesDataStore
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.remote.catalog.CatalogIds
import com.example.data.remote.ytmusic.RemoteYouTubePlaylist
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.diagnostics.ZuneDiagnosticLog
import com.example.data.repository.HybridMusicRepository
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodMoment
import com.example.data.repository.PodcastRepository
import com.example.domain.model.ResolvedAudioStream
import com.example.domain.model.ResolvedPodcastVideoStream
import com.example.domain.model.SponsorSegment
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import com.example.playback.TrackMediaMapper.toMediaItem
import com.example.playback.TrackMediaMapper.toTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.inject.Inject

/**
 * Servicio en primer plano de reproducción de Media3 ([MediaLibraryService]) para Zune Music:
 * - Instancia [ExoPlayer] con [ZuneFftAudioProcessor] inyectado en [DefaultAudioSink] (sin `RECORD_AUDIO`).
 * - Resuelve bajo demanda streams directos de YouTube Music sin anuncios (priorizando descargas offline)
 *   y salta segmentos publicitarios (SponsorBlock).
 * - Expone árbol de navegación nativo para **Android Auto**:
 *   *En rotación*, *Escuchado recientemente*, *Biblioteca Local* y *Playlists*.
 * - Soporta búsqueda híbrida por voz (`onSearch` / `onGetSearchResult`) en Android Auto.
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class ZunePlaybackService : MediaLibraryService() {

    @Inject
    lateinit var fftAudioProcessor: ZuneFftAudioProcessor

    @Inject
    lateinit var repository: HybridMusicRepository

    @Inject
    lateinit var preferencesDataStore: ZunePreferencesDataStore

    @Inject
    lateinit var playbackCache: ZunePlaybackCache

    @Inject
    lateinit var youTubeMusicClient: YouTubeMusicClient

    @Inject
    lateinit var castManager: ZuneCastManager

    @Inject
    lateinit var audioOutputMonitor: AudioOutputMonitor

    @Inject
    lateinit var podcastRepository: PodcastRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var exoPlayer: ExoPlayer? = null
    private var castPlayer: CastPlayer? = null
    private var activePlayer: Player? = null
    private var sponsorWatcherJob: Job? = null
    private var sponsorFetchJob: Job? = null
    private var streamRenewalJob: Job? = null
    private var activeSetMediaItemsJob: Job? = null
    private var podcastProgressJob: Job? = null
    private var podcastVideoProbeJob: Job? = null
    private var lastActivePodcastTrack: Track? = null
    private var lastActivePodcastDurationMs: Long = 0L
    @Volatile
    private var podcastVideoModeActive: Boolean = false
    @Volatile
    private var isPodcastVideoInBackground: Boolean = false
    @Volatile
    private var isPodcastVideoScreenOff: Boolean = false
    @Volatile
    private var swappingPodcastVideoTrackId: String? = null
    @Volatile
    private var swappingPodcastVideoUntilMs: Long = 0L
    @Volatile
    private var activePodcastVideoMediaId: String? = null
    @Volatile
    private var activePodcastVideoHasVideo: Boolean = false
    private val podcastVideoStreamsCache = BoundedLruCache<String, ResolvedPodcastVideoStream>(16)
    private var screenStateReceiver: BroadcastReceiver? = null
    private var activeSetMediaItemsFuture: SettableFuture<MediaSession.MediaItemsWithStartPosition>? = null
    private var activePrefetchJob: Job? = null
    private var preferredAudioDeviceJob: Job? = null
    private var secondaryPostStartJob: Job? = null
    @Volatile
    private var appliedPreferredAudioDeviceId: Int? = null
    private var crossfadeWatcherJob: Job? = null
    private var fadeInJob: Job? = null
    private var castTransferJob: Job? = null
    private var networkResumeJob: Job? = null
    private var offlineBufferWatchJob: Job? = null
    private var tempPreloadNextJob: Job? = null
    private lateinit var tempAudioCache: ZuneTempAudioCache
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var isNetworkOnline: Boolean = true
    @Volatile
    private var pausedDueToNetwork: Boolean = false
    @Volatile
    private var pausedDueToNetworkMediaId: String? = null
    @Volatile
    private var pausedNetworkPositionMs: Long = 0L
    @Volatile
    private var waitingForNetworkNextTrack: Boolean = false
    @Volatile
    private var waitingForNetworkMediaId: String? = null
    @Volatile
    private var waitingForNetworkIndex: Int = C.INDEX_UNSET
    @Volatile
    private var userManuallyPaused: Boolean = false
    @Volatile
    private var isInternalNetworkPause: Boolean = false
    @Volatile
    private var currentTrackHasStartedPlayback: Boolean = false
    @Volatile
    private var pendingAudioQualityForNextTrack: AudioQualityPreset? = null
    @Volatile
    private var lastBufferedPositionMs: Long = 0L
    @Volatile
    private var lastPlaybackPositionMs: Long = 0L
    @Volatile
    private var lastBufferedMediaId: String? = null

    private val scheduledSponsorMessages = mutableListOf<PlayerMessage>()
    private val activeSponsorSegmentsByVideoId = BoundedLruCache<String, List<SponsorSegment>>(MAX_SPONSOR_SEGMENTS_CACHE)
    private val expiredStreamRetryCounts = BoundedLruCache<String, Int>(MAX_PLAYBACK_GUARD_CACHE)
    private val recentFailedResolutionAtMs = BoundedLruCache<String, Long>(MAX_PLAYBACK_GUARD_CACHE)
    private val recentForceRefreshAtMs = BoundedLruCache<String, Long>(MAX_PLAYBACK_GUARD_CACHE)
    private var activeSponsorVideoId: String? = null
    private var activeSponsorMediaId: String? = null
    @Volatile
    private var activeCurrentMediaId: String? = null
    @Volatile
    private var activeCurrentVideoId: String? = null
    private var lastSkippedSegmentKey: String? = null
    private var lastSkipElapsedMs: Long = 0L
    private var lastPrefetchedNextIndex: Int = C.INDEX_UNSET
    private var isCrossfadeTransitionInProgress: Boolean = false
    private var pendingCrossfadeFadeInMs: Long = 0L
    @Volatile
    private var isServiceDestroyed: Boolean = false
    @Volatile
    private var isCastTransferInProgress: Boolean = false
    private val castQueueLock = Any()
    @Volatile
    private var castMasterQueue: List<MediaItem> = emptyList()
    private val castWindowMasterIndices = mutableListOf<Int>()
    @Volatile
    private var castCurrentMasterIndex: Int = 0
    private var castWindowFillJob: Job? = null
    @Volatile
    private var lastDirectSingleStartToken: String? = null
    private var lastAudioOutputState: AudioOutputState = AudioOutputState()
    @Volatile
    private var skipSponsorSegmentsEnabled: Boolean = true
    @Volatile
    private var crossfadeSeconds: Int = 0
    @Volatile
    private var currentAudioQuality: AudioQualityPreset = AudioQualityPreset.HIGH
    private var hasObservedAudioQuality: Boolean = false
    @Volatile
    private var favoriteTrackIds: Set<String> = emptySet()
    @Volatile
    private var hasObservedFavorites: Boolean = false

    private val cachedSearchResults = BoundedLruCache<String, List<MediaItem>>(MAX_SEARCH_RESULTS_CACHE)
    private val cachedSearchQueryLabels = BoundedLruCache<String, String>(MAX_SEARCH_RESULTS_CACHE)
    private val cachedTracksByCleanId = BoundedLruCache<String, Track>(MAX_TRACKS_BY_ID_CACHE)
    private val cachedContainersById = BoundedLruCache<String, List<Track>>(MAX_CONTAINERS_CACHE)
    @Volatile
    private var lastSearchQueryKey: String = ""
    private val cachedRotationItems = mutableListOf<Track>()
    @Volatile
    private var cachedRecommendedTracks: List<Track> = emptyList()
    @Volatile
    private var cachedChartTracks: List<Track> = emptyList()
    @Volatile
    private var cachedExploreTracks: List<Track> = emptyList()
    private val cachedCatalogPlaylistTitles = BoundedLruCache<Long, String>(MAX_CATALOG_META_CACHE)
    private val cachedCatalogPlaylistCovers = BoundedLruCache<Long, String>(MAX_CATALOG_META_CACHE)
    private val cachedCatalogPlaylistBrowseIds = BoundedLruCache<Long, String>(MAX_CATALOG_META_CACHE)
    private val cachedCatalogPlaylistTracks = BoundedLruCache<Long, List<Track>>(MAX_CATALOG_TRACK_LIST_CACHE)
    private val cachedCatalogAlbumTitles = BoundedLruCache<Long, String>(MAX_CATALOG_META_CACHE)
    private val cachedCatalogAlbumCovers = BoundedLruCache<Long, String>(MAX_CATALOG_META_CACHE)
    private val cachedCatalogAlbumBrowseIds = BoundedLruCache<Long, String>(MAX_CATALOG_META_CACHE)
    private val cachedCatalogAlbumTracks = BoundedLruCache<Long, List<Track>>(MAX_CATALOG_TRACK_LIST_CACHE)
    private val cachedMoodGenreEntries = BoundedLruCache<String, MoodGenreAutoEntry>(MAX_GROUP_ENTRIES_CACHE)
    private val cachedRemoteUserPlaylists = BoundedLruCache<String, RemoteYouTubePlaylist>(MAX_GROUP_ENTRIES_CACHE)
    private val cachedAlbumGroups = BoundedLruCache<String, AutoGroupEntry>(MAX_CATALOG_META_CACHE)
    private val cachedArtistGroups = BoundedLruCache<String, AutoGroupEntry>(MAX_CATALOG_META_CACHE)
    @Volatile
    private var activePlaybackContext: ActivePlaybackContext = ActivePlaybackContext()
    @Volatile
    private var lastAutoBrowserPackage: String? = null

    private data class ActivePlaybackContext(
        val type: String = CONTEXT_NONE,
        val id: String = "",
        val title: String = ""
    )

    private data class MoodGenreAutoEntry(
        val id: String,
        val title: String,
        val query: String,
        val artworkUri: String?,
        val isGlobalCharts: Boolean = false
    )

    private data class AutoGroupEntry(
        val key: String,
        val title: String,
        val subtitle: String,
        val artworkUri: String?,
        val tracks: List<Track>
    )

    private sealed interface AutoMediaId {
        data class Playlist(val playlistId: Long) : AutoMediaId
        data class PlaylistTrack(val playlistId: Long, val trackId: String) : AutoMediaId
        data class UserPlaylist(val key: String) : AutoMediaId
        data class UserPlaylistTrack(val key: String, val trackId: String) : AutoMediaId
        data class CatalogPlaylist(val playlistId: Long) : AutoMediaId
        data class CatalogPlaylistTrack(val playlistId: Long, val trackId: String) : AutoMediaId
        data class CatalogAlbum(val albumId: Long) : AutoMediaId
        data class CatalogAlbumTrack(val albumId: Long, val trackId: String) : AutoMediaId
        data class ChartTrack(val trackId: String) : AutoMediaId
        data class ExploreTrack(val trackId: String) : AutoMediaId
        data class MoodGenre(val moodId: String) : AutoMediaId
        data object Favorites : AutoMediaId
        data class FavoritesTrack(val trackId: String) : AutoMediaId
        data object FavoritePlaylists : AutoMediaId
        data class RecommendedTrack(val trackId: String) : AutoMediaId
        data class RecentTrack(val trackId: String) : AutoMediaId
        data object Albums : AutoMediaId
        data class Album(val albumId: String) : AutoMediaId
        data class AlbumTrack(val albumId: String, val trackId: String) : AutoMediaId
        data object Artists : AutoMediaId
        data class Artist(val artistId: String) : AutoMediaId
        data class ArtistTrack(val artistId: String, val trackId: String) : AutoMediaId
        data object Songs : AutoMediaId
        data class SongsTrack(val trackId: String) : AutoMediaId
        data class SearchTrack(val queryKey: String, val trackId: String) : AutoMediaId
        data class DirectTrack(val trackId: String) : AutoMediaId
    }

    private data class ResolvedContextualQueue(
        val tracks: List<Track>,
        val startIndex: Int,
        val context: ActivePlaybackContext
    )

    override fun onCreate() {
        super.onCreate()
        isNetworkOnline = queryNetworkOnlineNow()
        tempAudioCache = ZuneTempAudioCache(
            context = this,
            httpClient = youTubeMusicClient.createPlaybackOkHttpClient(),
            resolveStreamBlocking = { key, forceFresh ->
                resolveStreamBlockingForDataSource(
                    videoId = key,
                    forceRefresh = forceFresh,
                    alternateFormat = false
                )
            },
            isNetworkOnline = { isNetworkOnline },
            shouldFailFastOnOffline = ::isPlaybackStarvedForTempKey,
            onDownloadComplete = ::onTempDownloadCompleted,
            onDownloadInterruptedByNetwork = ::onTempDownloadInterruptedByNetwork
        )
        registerNetworkCallback()
        registerScreenStateReceiver()

        val player = createExoPlayer()
        exoPlayer = player
        activePlayer = player

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .build()
                .apply { setSmallIcon(R.drawable.ic_zune_notification) }
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, ZuneLibrarySessionCallback())
            .setSessionActivity(sessionActivityIntent)
            .build()

        mediaLibrarySession?.setSessionExtras(
            Bundle().apply {
                putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
                putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
            }
        )

        refreshSessionCustomLayout()
        observePlaybackPreferences()
        observeFavoriteTracksForSession()
        observeAudioOutputForMediaSession()
        observePreferredAudioDeviceForExoPlayer()
        initializeCastPlayerSafely()

        // Precalienta InnerTubeX y programa poda diferida de caché de carátulas en disco sin retrasar el arranque
        serviceScope.launch(Dispatchers.IO) {
            runCatching { youTubeMusicClient.prewarmStreamEngine() }
            delay(DISK_CACHE_PRUNE_DELAY_MS)
            if (isActive && !isServiceDestroyed) {
                pruneDiskCacheDirectoryLru(File(cacheDir, AUTO_ARTWORK_DIR))
                repository.pruneEmbeddedArtworkCache()
            }
        }
    }

    /**
     * Inicializa [CastPlayer] (Media3 Cast) de forma asíncrona cuando [CastContext] esté disponible,
     * habilitando la transferencia fluida de posición, cola y metadatos entre [ExoPlayer] y Chromecast.
     */
    private fun initializeCastPlayerSafely() {
        castManager.ensureInitialized(this) { service, castContext ->
            service.onCastContextReady(castContext)
        }
    }

    private fun onCastContextReady(castContext: CastContext) {
        if (isServiceDestroyed || castPlayer != null || exoPlayer == null) return
        try {
            val remote = CastPlayer(castContext).apply {
                addListener(castPlayerListener)
                setSessionAvailabilityListener(object : SessionAvailabilityListener {
                    override fun onCastSessionAvailable() {
                        transferPlaybackToCast()
                    }

                    override fun onCastSessionUnavailable() {
                        transferPlaybackToLocal()
                    }
                })
            }
            castPlayer = remote
            if (remote.isCastSessionAvailable) {
                transferPlaybackToCast()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(SERVICE_LOG_TAG, "No se pudo inicializar CastPlayer: ${e.message}", e)
        }
    }

    /**
     * Sincroniza en tiempo real la salida de audio activa (Altavoz, Bluetooth, USB o Google Cast)
     * con los extras del [MediaLibrarySession] para reflejar el dispositivo en notificación,
     * pantalla de bloqueo y clientes conectados.
     */
    private fun observeAudioOutputForMediaSession() {
        serviceScope.launch {
            audioOutputMonitor.observeOutputState().collect { outputState ->
                lastAudioOutputState = outputState
                pushSessionExtras()
            }
        }
    }

    private fun updatePlaybackContext(context: ActivePlaybackContext) {
        activePlaybackContext = context
        pushSessionExtras()
    }

    private fun pushSessionExtras() {
        val outputState = lastAudioOutputState
        val activeDevice = outputState.activeDevice
        val ctx = activePlaybackContext
        val extras = Bundle().apply {
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
            putString(SESSION_EXTRA_OUTPUT_NAME, activeDevice.name)
            putString(SESSION_EXTRA_OUTPUT_TYPE, activeDevice.type.name)
            putBoolean(SESSION_EXTRA_IS_CASTING, outputState.isCasting || activeDevice.type == AudioOutputType.CAST)
            putString(SESSION_EXTRA_CONTEXT_TYPE, ctx.type)
            putString(SESSION_EXTRA_CONTEXT_ID, ctx.id)
            putString(SESSION_EXTRA_CONTEXT_TITLE, ctx.title)
            putString(SESSION_EXTRA_PODCAST_VIDEO_MEDIA_ID, activePodcastVideoMediaId)
            putBoolean(SESSION_EXTRA_PODCAST_HAS_VIDEO, activePodcastVideoHasVideo)
            putBoolean(SESSION_EXTRA_PODCAST_VIDEO_MODE, podcastVideoModeActive)
        }
        mediaLibrarySession?.setSessionExtras(extras)
    }

    private fun registerScreenStateReceiver() {
        if (screenStateReceiver != null) return
        val powerManager = getSystemService(PowerManager::class.java)
        isPodcastVideoScreenOff = powerManager?.isInteractive == false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isPodcastVideoScreenOff = true
                        syncPodcastVideoRenderingState()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        isPodcastVideoScreenOff = false
                        syncPodcastVideoRenderingState()
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            registerReceiver(receiver, filter)
            screenStateReceiver = receiver
        }
    }

    private fun unregisterScreenStateReceiver() {
        val receiver = screenStateReceiver ?: return
        screenStateReceiver = null
        runCatching { unregisterReceiver(receiver) }
    }

    private fun shouldRenderPodcastVideoNow(): Boolean =
        podcastVideoModeActive && !isPodcastVideoInBackground && !isPodcastVideoScreenOff

    private fun syncPodcastVideoRenderingState() {
        val local = exoPlayer ?: return
        val allowVideo = shouldRenderPodcastVideoNow()
        if (!allowVideo) {
            runCatching { local.clearVideoSurface() }
        }
        val isVideoDisabled = local.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)
        if (isVideoDisabled == allowVideo) {
            local.trackSelectionParameters = local.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !allowVideo)
                .build()
        }
    }

    private fun probePodcastVideoAvailability(track: Track) {
        val videoId = track.videoId?.takeIf { it.isNotBlank() } ?: return
        podcastVideoProbeJob?.cancel()
        podcastVideoProbeJob = serviceScope.launch {
            val prefs = preferencesDataStore.preferencesFlow.first()
            if (prefs.isOfflineMode || !isNetworkOnline || isServiceDestroyed) return@launch
            val resolved = withContext(Dispatchers.IO) {
                youTubeMusicClient.resolveProgressivePodcastVideoStream(videoId).getOrNull()
            }
            if (!isActive || isServiceDestroyed) return@launch
            if (!matchesActiveCurrentItem(trackId = track.id, videoId = videoId)) return@launch
            if (resolved != null && resolved.streamUrl.isNotBlank()) {
                podcastVideoStreamsCache[videoId] = resolved
                activePodcastVideoMediaId = track.id
                activePodcastVideoHasVideo = true
            } else {
                activePodcastVideoMediaId = track.id
                activePodcastVideoHasVideo = false
                if (podcastVideoModeActive) {
                    podcastVideoModeActive = false
                    syncPodcastVideoRenderingState()
                }
            }
            pushSessionExtras()
        }
    }

    private fun setPodcastVideoMode(enabled: Boolean) {
        val local = exoPlayer ?: return
        if (activePlayer !== local) return
        val currentIndex = local.currentMediaItemIndex
        val currentItem = local.currentMediaItem ?: return
        val track = currentItem.toTrack()
        if (!track.isPodcastEpisode) return
        val videoId = track.videoId?.takeIf { it.isNotBlank() } ?: return
        if (enabled && !activePodcastVideoHasVideo) return

        if (enabled == podcastVideoModeActive) {
            syncPodcastVideoRenderingState()
            pushSessionExtras()
            return
        }

        val savedPositionMs = local.currentPosition.coerceAtLeast(0L)
        val wasPlaying = local.playWhenReady || local.isPlaying
        val savedSpeed = local.playbackParameters
        val targetUri = if (enabled) {
            ZuneStreamUri.buildPodcastVideoUri(videoId)
        } else {
            ZuneStreamUri.buildVirtualUri(videoId)
        }

        val replacementBuilder = currentItem.buildUpon()
            .setUri(targetUri)
            .setCustomCacheKey(if (enabled) "vid:$videoId" else videoId)
        if (enabled) {
            replacementBuilder.setMimeType("video/mp4")
        } else {
            replacementBuilder.setMimeType(null)
        }
        val replacementItem = replacementBuilder.build()

        podcastVideoModeActive = enabled
        activePodcastVideoMediaId = track.id
        swappingPodcastVideoTrackId = track.id
        swappingPodcastVideoUntilMs = SystemClock.elapsedRealtime() + 1_500L
        if (enabled) {
            isPodcastVideoInBackground = false
            val pm = getSystemService(PowerManager::class.java)
            isPodcastVideoScreenOff = pm?.isInteractive == false
        }

        syncPodcastVideoRenderingState()
        local.replaceMediaItem(currentIndex, replacementItem)
        local.seekTo(currentIndex, savedPositionMs)
        local.setPlaybackParameters(savedSpeed)
        local.playWhenReady = wasPlaying
        local.prepare()
        pushSessionExtras()
    }

    private fun observePreferredAudioDeviceForExoPlayer() {
        serviceScope.launch {
            audioOutputMonitor.preferredDeviceId.collect { preferredId ->
                exoPlayer?.let { local ->
                    // Al iniciar con preferredId == null mantenemos el enrutamiento nativo rápido sin
                    // forzar setPreferredAudioDevice salvo que previamente hubiéramos fijado un dispositivo.
                    if (preferredId == null && appliedPreferredAudioDeviceId == null) {
                        return@collect
                    }
                    applyPreferredAudioDeviceToPlayer(local, preferredId)
                }
            }
        }
    }

    private fun applyPreferredAudioDeviceToPlayer(player: ExoPlayer, preferredId: Int?) {
        preferredAudioDeviceJob?.cancel()
        if (preferredId == null) {
            if (appliedPreferredAudioDeviceId != null) {
                appliedPreferredAudioDeviceId = null
                runCatching { player.setPreferredAudioDevice(null) }
            }
            return
        }
        // Consulta AudioManager.getDevices() fuera del hilo principal para no retrasar prepare()/play()
        preferredAudioDeviceJob = serviceScope.launch {
            val targetDevice = withContext(Dispatchers.IO) {
                audioOutputMonitor.findOutputDeviceById(preferredId)
            }
            if (!isActive || exoPlayer !== player) return@launch
            if (targetDevice == null) {
                // El dispositivo ya no está conectado: limpiar preferencia de inmediato
                appliedPreferredAudioDeviceId = null
                audioOutputMonitor.clearPreferredOutputDevice()
                runCatching { player.setPreferredAudioDevice(null) }
            } else {
                appliedPreferredAudioDeviceId = targetDevice.id
                runCatching { player.setPreferredAudioDevice(targetDevice) }
            }
        }
    }

    /**
     * Transfiere de forma fluida la cola activa, el índice actual, la posición exacta y los modos
     * de repetición/aleatorio desde [ExoPlayer] (local) hacia [CastPlayer] (Chromecast).
     */
    private fun transferPlaybackToCast() {
        val local = exoPlayer ?: return
        val remote = castPlayer ?: return
        if (isServiceDestroyed || activePlayer === remote || isCastTransferInProgress) return

        val savedQueue = snapshotPlayerMediaItems(local)
        val savedIndex = local.currentMediaItemIndex.coerceIn(0, (savedQueue.size - 1).coerceAtLeast(0))
        val savedPositionMs = local.currentPosition.coerceAtLeast(0L)
        val wasPlaying = local.playWhenReady || local.isPlaying
        val savedRepeatMode = local.repeatMode
        val savedShuffleMode = local.shuffleModeEnabled

        resetCrossfadeAndRestoreVolume()
        sponsorWatcherJob?.cancel()
        sponsorFetchJob?.cancel()
        cancelScheduledSponsorMessages()
        fftAudioProcessor.resetLevels()

        local.playWhenReady = false
        local.pause()

        castTransferJob?.cancel()
        castWindowFillJob?.cancel()
        if (savedQueue.isEmpty()) {
            clearCastMasterQueueState()
            local.stop()
            remote.repeatMode = savedRepeatMode
            remote.shuffleModeEnabled = savedShuffleMode
            activePlayer = remote
            mediaLibrarySession?.player = remote
            refreshSessionCustomLayout()
            notifyAndroidAutoQueueChanged()
            return
        }

        synchronized(castQueueLock) {
            castMasterQueue = savedQueue
            castCurrentMasterIndex = savedIndex
            castWindowMasterIndices.clear()
        }

        isCastTransferInProgress = true
        castTransferJob = serviceScope.launch {
            try {
                val resolvedForCast = withContext(Dispatchers.IO) {
                    resolveCastMediaItems(savedQueue, priorityIndex = savedIndex)
                }
                if (!isActive || isServiceDestroyed || castPlayer !== remote || exoPlayer !== local) {
                    return@launch
                }
                if (!remote.isCastSessionAvailable) {
                    return@launch
                }

                synchronized(castQueueLock) {
                    castMasterQueue = savedQueue
                    castCurrentMasterIndex = savedIndex
                    castWindowMasterIndices.clear()
                    castWindowMasterIndices.addAll(resolvedForCast.windowMasterIndices)
                }

                // Cambio atómico de estado, cola y reproductor activo en el mismo turno del hilo principal
                if (resolvedForCast.items.isNotEmpty()) {
                    val mappedIndex = resolvedForCast.mappedStartIndex
                        .coerceIn(0, resolvedForCast.items.lastIndex)
                    remote.repeatMode = savedRepeatMode
                    remote.shuffleModeEnabled = savedShuffleMode
                    remote.setMediaItems(resolvedForCast.items, mappedIndex, savedPositionMs)
                    remote.playWhenReady = wasPlaying
                    remote.prepare()
                }
                local.stop()
                activePlayer = remote
                mediaLibrarySession?.player = remote
                refreshSessionCustomLayout()
                notifyAndroidAutoQueueChanged()
            } finally {
                isCastTransferInProgress = false
            }
        }
    }

    /**
     * Transfiere de vuelta la reproducción desde [CastPlayer] (Chromecast) hacia [ExoPlayer] (local)
     * preservando cola completa, pista activa, posición de reproducción y modos sin perder canciones.
     */
    private fun transferPlaybackToLocal() {
        val local = exoPlayer ?: return
        val remote = castPlayer
        castTransferJob?.cancel()
        castWindowFillJob?.cancel()
        val hadInFlightCastTransfer = isCastTransferInProgress
        isCastTransferInProgress = false
        if (activePlayer === local) {
            if (hadInFlightCastTransfer) {
                clearCastMasterQueueState()
                refreshSessionCustomLayout()
                notifyAndroidAutoQueueChanged()
            }
            return
        }

        val remoteWindowIndex = remote?.currentMediaItemIndex ?: C.INDEX_UNSET
        val savedQueue: List<MediaItem>
        val resolvedMasterIndex: Int
        synchronized(castQueueLock) {
            savedQueue = castMasterQueue.ifEmpty {
                remote?.let(::snapshotPlayerMediaItems).orEmpty()
            }
            resolvedMasterIndex = castWindowMasterIndices.getOrNull(remoteWindowIndex)
                ?: castCurrentMasterIndex
        }
        val savedIndex = resolvedMasterIndex.coerceIn(0, (savedQueue.size - 1).coerceAtLeast(0))
        val savedPositionMs = (remote?.currentPosition ?: 0L).coerceAtLeast(0L)
        val wasPlaying = remote?.let { it.playWhenReady || it.isPlaying } ?: false
        val savedRepeatMode = remote?.repeatMode ?: local.repeatMode
        val savedShuffleMode = remote?.shuffleModeEnabled ?: local.shuffleModeEnabled

        if (remote != null) {
            try {
                remote.playWhenReady = false
                remote.stop()
                remote.clearMediaItems()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(SERVICE_LOG_TAG, "Error limpiando CastPlayer al volver a reproducción local: ${e.message}")
            }
        }

        clearCastMasterQueueState()

        if (savedQueue.isNotEmpty()) {
            val restoredLocalItems = savedQueue.map { item ->
                val track = item.toTrack()
                val cached = track.videoId?.let { playbackCache.getValidStream(it) }
                track.toMediaItem(
                    resolvedUri = cached?.streamUrl,
                    resolvedMimeType = cached?.mimeType,
                    forCastRemote = false
                )
            }
            local.repeatMode = savedRepeatMode
            local.shuffleModeEnabled = savedShuffleMode
            local.volume = 1.0f
            local.setMediaItems(restoredLocalItems, savedIndex, savedPositionMs)
            local.playWhenReady = wasPlaying
            local.prepare()
        }

        activePlayer = local
        mediaLibrarySession?.player = local
        applyPreferredAudioDeviceToPlayer(local, audioOutputMonitor.preferredDeviceId.value)
        syncTempCacheSlots(local)
        refreshSessionCustomLayout()
        notifyAndroidAutoQueueChanged()
    }

    private fun snapshotPlayerMediaItems(player: Player): List<MediaItem> {
        val count = player.mediaItemCount
        if (count <= 0) return emptyList()
        return List(count) { index -> player.getMediaItemAt(index) }
    }

    private data class CastResolvedQueue(
        val items: List<MediaItem>,
        val mappedStartIndex: Int,
        val windowMasterIndices: List<Int>
    )

    private fun clearCastMasterQueueState() {
        synchronized(castQueueLock) {
            castMasterQueue = emptyList()
            castWindowMasterIndices.clear()
            castCurrentMasterIndex = 0
        }
    }

    private suspend fun resolveSingleCastMediaItem(
        item: MediaItem,
        isPriority: Boolean,
        prefs: ZuneUserPreferences
    ): MediaItem? {
        val track = item.toTrack()
        val mappedVideoId = track.videoId?.takeIf { it.isNotBlank() }
            ?: playbackCache.getMappedYouTubeVideoId(track.id)
            ?: playbackCache.getMappedYouTubeVideoIdBySignature(track.title, track.artist)
        val effectiveTrack = if (mappedVideoId != null && track.videoId.isNullOrBlank()) {
            track.copy(videoId = mappedVideoId)
        } else {
            track
        }
        val directHttps = item.localConfiguration?.uri?.toString()
            ?.takeUnless { TrackMediaMapper.isBlockedPreviewAudioUrl(it) }
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        val cached = effectiveTrack.videoId?.let { playbackCache.getValidStream(it) }

        return when {
            cached != null && cached.streamUrl.startsWith("http") -> {
                effectiveTrack.copy(
                    streamUrl = cached.streamUrl,
                    mimeType = cached.mimeType,
                    audioFormat = cached.audioFormat,
                    bitrateKbps = cached.bitrateKbps
                ).toMediaItem(
                    resolvedUri = cached.streamUrl,
                    resolvedMimeType = cached.mimeType,
                    forCastRemote = true
                )
            }
            directHttps != null -> {
                effectiveTrack.toMediaItem(
                    resolvedUri = directHttps,
                    resolvedMimeType = item.localConfiguration?.mimeType ?: effectiveTrack.mimeType,
                    forCastRemote = true
                )
            }
            effectiveTrack.isRemote && !prefs.isOfflineMode -> {
                // Preferimos AAC/M4A (preferOpus = false) para máxima compatibilidad en Chromecast
                val resolved = withContext(Dispatchers.IO) {
                    repository.resolveStreamForPlayback(
                        track = effectiveTrack,
                        preferOpus = false,
                        qualityPreset = prefs.audioQuality,
                        allowOnlineResolution = true,
                        isPrioritySelection = isPriority
                    )
                }.getOrNull()
                resolved?.let { (enriched, stream) ->
                    if (stream.streamUrl.startsWith("http")) {
                        if (effectiveTrack.isLegacyCatalog || effectiveTrack.isSpotifyCatalog) {
                            playbackCache.putMappedYouTubeVideoId(
                                catalogTrackId = effectiveTrack.id,
                                videoId = stream.videoId,
                                title = effectiveTrack.title,
                                artist = effectiveTrack.artist
                            )
                        }
                        playbackCache.putStream(stream)
                        enriched.toMediaItem(
                            resolvedUri = stream.streamUrl,
                            resolvedMimeType = stream.mimeType,
                            forCastRemote = true
                        )
                    } else {
                        null
                    }
                }
            }
            else -> null
        }
    }

    /**
     * Resuelve únicamente la pista actual y las 2 siguientes para enviar a Google Cast sin
     * resolver toda la lista de golpe. La lista completa se conserva en [castMasterQueue].
     */
    private suspend fun resolveCastMediaItems(
        sourceItems: List<MediaItem>,
        priorityIndex: Int
    ): CastResolvedQueue {
        if (sourceItems.isEmpty()) {
            return CastResolvedQueue(emptyList(), 0, emptyList())
        }
        val prefs = preferencesDataStore.preferencesFlow.first()
        val safeStart = priorityIndex.coerceIn(0, sourceItems.lastIndex)
        val endInclusive = (safeStart + CAST_FORWARD_WINDOW_COUNT).coerceAtMost(sourceItems.lastIndex)
        val castItems = mutableListOf<MediaItem>()
        val windowIndices = mutableListOf<Int>()
        var mappedStart = 0

        for (index in safeStart..endInclusive) {
            val castMediaItem = resolveSingleCastMediaItem(
                item = sourceItems[index],
                isPriority = index == safeStart,
                prefs = prefs
            )
            if (castMediaItem != null) {
                if (index == safeStart) {
                    mappedStart = castItems.size
                }
                castItems += castMediaItem
                windowIndices += index
            }
        }

        return CastResolvedQueue(
            items = castItems,
            mappedStartIndex = mappedStart,
            windowMasterIndices = windowIndices
        )
    }

    /**
     * Mantiene poblada la ventana deslizante de Google Cast alrededor de la pista actual:
     * agrega hasta las 2 siguientes y prepara la anterior si aún no está en [castPlayer],
     * resolviendo únicamente las canciones faltantes.
     */
    private fun ensureCastWindowAroundCurrent() {
        val remote = castPlayer ?: return
        if (isServiceDestroyed || activePlayer !== remote) return

        val masterSnapshot: List<MediaItem>
        val currentMasterIdx: Int
        val currentWindowIndices: Set<Int>
        val remoteWindowIndex = remote.currentMediaItemIndex
        synchronized(castQueueLock) {
            masterSnapshot = castMasterQueue
            if (masterSnapshot.isEmpty()) return
            currentMasterIdx = castWindowMasterIndices.getOrNull(remoteWindowIndex)
                ?: castCurrentMasterIndex
            castCurrentMasterIndex = currentMasterIdx.coerceIn(0, masterSnapshot.lastIndex)
            currentWindowIndices = castWindowMasterIndices.toSet()
        }

        val forwardTargets = buildList {
            for (offset in 1..CAST_FORWARD_WINDOW_COUNT) {
                val candidate = currentMasterIdx + offset
                val target = when {
                    candidate in masterSnapshot.indices -> candidate
                    remote.repeatMode == Player.REPEAT_MODE_ALL && masterSnapshot.size > 1 ->
                        candidate % masterSnapshot.size
                    else -> continue
                }
                if (target != currentMasterIdx && target !in currentWindowIndices && target !in this) {
                    add(target)
                }
            }
        }
        val prevTarget = (currentMasterIdx - 1).takeIf {
            it in masterSnapshot.indices && it !in currentWindowIndices
        }

        if (forwardTargets.isEmpty() && prevTarget == null) return

        castWindowFillJob?.cancel()
        castWindowFillJob = serviceScope.launch {
            val prefs = preferencesDataStore.preferencesFlow.first()
            for (targetMasterIdx in forwardTargets) {
                if (!isActive || isServiceDestroyed || castPlayer !== remote || activePlayer !== remote) return@launch
                if (castMasterQueue !== masterSnapshot) return@launch
                val resolvedItem = withContext(Dispatchers.IO) {
                    resolveSingleCastMediaItem(
                        item = masterSnapshot[targetMasterIdx],
                        isPriority = false,
                        prefs = prefs
                    )
                } ?: continue
                if (!isActive || isServiceDestroyed || castPlayer !== remote || activePlayer !== remote) return@launch
                if (castMasterQueue !== masterSnapshot) return@launch
                val shouldAdd = synchronized(castQueueLock) {
                    if (targetMasterIdx !in castWindowMasterIndices) {
                        castWindowMasterIndices.add(targetMasterIdx)
                        true
                    } else {
                        false
                    }
                }
                if (shouldAdd) {
                    remote.addMediaItem(resolvedItem)
                }
            }
            if (prevTarget != null) {
                if (!isActive || isServiceDestroyed || castPlayer !== remote || activePlayer !== remote) return@launch
                if (castMasterQueue !== masterSnapshot) return@launch
                val resolvedPrev = withContext(Dispatchers.IO) {
                    resolveSingleCastMediaItem(
                        item = masterSnapshot[prevTarget],
                        isPriority = false,
                        prefs = prefs
                    )
                } ?: return@launch
                if (!isActive || isServiceDestroyed || castPlayer !== remote || activePlayer !== remote) return@launch
                if (castMasterQueue !== masterSnapshot) return@launch
                val shouldPrepend = synchronized(castQueueLock) {
                    if (prevTarget !in castWindowMasterIndices) {
                        castWindowMasterIndices.add(0, prevTarget)
                        true
                    } else {
                        false
                    }
                }
                if (shouldPrepend) {
                    remote.addMediaItem(0, resolvedPrev)
                }
            }
        }
    }

    /**
     * Actualiza los botones personalizados visibles en **Android Auto** y en la notificación del sistema
     * (Favorita, Aleatorio, Repetir) reflejando el estado actual del reproductor activo.
     */
    private fun buildSessionCustomLayout(): List<CommandButton> {
        val player = activePlayer ?: exoPlayer ?: return emptyList()
        val currentTrack = player.currentMediaItem?.toTrack()
        val isFavorite = currentTrack != null && (
            if (hasObservedFavorites) currentTrack.id in favoriteTrackIds else currentTrack.isFavorite
        )
        val isShuffle = player.shuffleModeEnabled

        val shuffleButton = CommandButton.Builder()
            .setDisplayName(if (isShuffle) "Desactivar aleatorio" else "Aleatorio")
            .setIconResId(R.drawable.ic_zune_shuffle)
            .setSessionCommand(SessionCommand(COMMAND_TOGGLE_SHUFFLE, Bundle.EMPTY))
            .build()

        val favoriteButton = CommandButton.Builder()
            .setDisplayName(if (isFavorite) "Quitar de favoritas" else "Me gusta")
            .setIconResId(if (isFavorite) R.drawable.ic_zune_favorite_on else R.drawable.ic_zune_favorite_off)
            .setSessionCommand(SessionCommand(COMMAND_TOGGLE_FAVORITE, Bundle.EMPTY))
            .build()

        val repeatLabel = when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> "Repetir una"
            Player.REPEAT_MODE_ALL -> "Repetir todo"
            else -> "Repetir"
        }
        val repeatButton = CommandButton.Builder()
            .setDisplayName(repeatLabel)
            .setIconResId(R.drawable.ic_zune_repeat)
            .setSessionCommand(SessionCommand(COMMAND_CYCLE_REPEAT, Bundle.EMPTY))
            .build()

        return listOf(shuffleButton, favoriteButton, repeatButton)
    }

    private fun refreshSessionCustomLayout() {
        val session = mediaLibrarySession ?: return
        val layout = buildSessionCustomLayout()
        if (layout.isNotEmpty()) {
            session.setCustomLayout(layout)
        }
    }

    private fun notifyAndroidAutoQueueChanged() {
        val count = if (activePlayer === castPlayer && castMasterQueue.isNotEmpty()) {
            castMasterQueue.size
        } else {
            (activePlayer ?: exoPlayer)?.mediaItemCount ?: 0
        }
        mediaLibrarySession?.notifyChildrenChanged(NODE_QUEUE, count, null)
    }

    private val castPlayerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val remote = castPlayer
            if (remote != null) {
                val windowIdx = remote.currentMediaItemIndex
                synchronized(castQueueLock) {
                    castWindowMasterIndices.getOrNull(windowIdx)?.let { masterIdx ->
                        castCurrentMasterIndex = masterIdx
                    }
                }
                ensureCastWindowAroundCurrent()
            }
            mediaItem?.toTrack()?.let { playbackCache.recordPlayedTrack(it) }
            refreshSessionCustomLayout()
            notifyAndroidAutoQueueChanged()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            notifyAndroidAutoQueueChanged()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            refreshSessionCustomLayout()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            refreshSessionCustomLayout()
            if (repeatMode == Player.REPEAT_MODE_ALL) {
                ensureCastWindowAroundCurrent()
            }
        }
    }

    private data class PlaybackPreferenceSnapshot(
        val skipSponsorSegments: Boolean,
        val crossfadeSeconds: Int,
        val audioQuality: AudioQualityPreset,
        val isOfflineMode: Boolean
    )

    private fun observeFavoriteTracksForSession() {
        serviceScope.launch {
            repository.observeFavoriteTracks()
                .map { favorites -> favorites.map { it.id }.toSet() }
                .distinctUntilChanged()
                .collect { favIds ->
                    favoriteTrackIds = favIds
                    hasObservedFavorites = true
                    refreshSessionCustomLayout()
                }
        }
    }

    private fun observePlaybackPreferences() {
        serviceScope.launch {
            preferencesDataStore.preferencesFlow
                .map { prefs ->
                    PlaybackPreferenceSnapshot(
                        skipSponsorSegments = prefs.skipSponsorSegments,
                        crossfadeSeconds = prefs.crossfadeSeconds,
                        audioQuality = prefs.audioQuality,
                        isOfflineMode = prefs.isOfflineMode
                    )
                }
                .distinctUntilChanged()
                .collect { prefs ->
                val wasSponsorEnabled = skipSponsorSegmentsEnabled
                skipSponsorSegmentsEnabled = prefs.skipSponsorSegments
                if (!prefs.skipSponsorSegments) {
                    sponsorFetchJob?.cancel()
                    cancelScheduledSponsorMessages()
                } else if (!wasSponsorEnabled && activePlayer === exoPlayer) {
                    exoPlayer?.let { prepareSponsorBlockForCurrentItem(it, force = true) }
                }

                val nextCrossfade = prefs.crossfadeSeconds.coerceIn(0, MAX_CROSSFADE_SECONDS)
                val previousCrossfade = crossfadeSeconds
                crossfadeSeconds = nextCrossfade

                if (nextCrossfade == 0) {
                    resetCrossfadeAndRestoreVolume()
                } else if (previousCrossfade == 0 && activePlayer === exoPlayer && exoPlayer?.isPlaying == true) {
                    startCrossfadeMonitor()
                }

                val nextQuality = prefs.audioQuality
                val previousQuality = currentAudioQuality
                currentAudioQuality = nextQuality

                if (hasObservedAudioQuality && nextQuality != previousQuality) {
                    // No cambia calidad a mitad de la canción activa: descarta solo la siguiente temporal
                    // y difiere el cambio de parámetros al terminar la pista actual (o de inmediato si está detenida).
                    tempAudioCache.invalidateNextIfQualityDiffers(nextQuality)
                    lastPrefetchedNextIndex = C.INDEX_UNSET
                    val localPlayer = exoPlayer
                    val isIdleOrStopped = localPlayer == null ||
                        localPlayer.mediaItemCount == 0 ||
                        localPlayer.playbackState == Player.STATE_IDLE ||
                        localPlayer.playbackState == Player.STATE_ENDED
                    if (isIdleOrStopped) {
                        pendingAudioQualityForNextTrack = null
                        localPlayer?.let { applyAudioQualityToExoPlayer(it, nextQuality) }
                    } else {
                        pendingAudioQualityForNextTrack = nextQuality
                        if (isNetworkOnline && !prefs.isOfflineMode) {
                            val currentVid = localPlayer?.let { resolveTempCacheKey(it.currentMediaItem) }
                            val currentIsOfflineReady = currentVid != null && tempAudioCache.isTrackComplete(currentVid)
                            if (currentIsOfflineReady) {
                                localPlayer?.let { preloadNextTrackTempIfNeeded(it) }
                            }
                        }
                    }
                } else {
                    exoPlayer?.let { applyAudioQualityToExoPlayer(it, nextQuality) }
                }
                hasObservedAudioQuality = true
            }
        }
    }

    private fun applyAudioQualityToExoPlayer(
        player: ExoPlayer,
        quality: AudioQualityPreset
    ) {
        val maxAudioBitrateBps = when (quality) {
            AudioQualityPreset.LOW -> 72_000      // ~48-64 kbps en manifiestos adaptativos HLS
            AudioQualityPreset.NORMAL -> 144_000  // ~128 kbps calidad estándar
            AudioQualityPreset.HIGH -> Int.MAX_VALUE
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !shouldRenderPodcastVideoNow())
            .setMaxAudioBitrate(maxAudioBitrateBps)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = activePlayer ?: exoPlayer
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            trimNonEssentialCaches(aggressive = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        }
    }

    @Deprecated("Overrides Service.onLowMemory for legacy low-memory callbacks")
    override fun onLowMemory() {
        super.onLowMemory()
        trimNonEssentialCaches(aggressive = true)
    }

    private fun trimNonEssentialCaches(aggressive: Boolean) {
        if (aggressive) {
            cachedSearchResults.clear()
            cachedSearchQueryLabels.clear()
            cachedContainersById.clear()
            cachedCatalogPlaylistTracks.clear()
            cachedCatalogAlbumTracks.clear()
            cachedMoodGenreEntries.clear()
            cachedRemoteUserPlaylists.clear()
            cachedAlbumGroups.clear()
            cachedArtistGroups.clear()
            cachedRotationItems.clear()
            cachedRecommendedTracks = emptyList()
            cachedChartTracks = emptyList()
            cachedExploreTracks = emptyList()
            cachedTracksByCleanId.trimToSize(40)
            activeSponsorSegmentsByVideoId.trimToSize(8)
        } else {
            cachedSearchResults.trimToSize(MAX_SEARCH_RESULTS_CACHE / 2)
            cachedSearchQueryLabels.trimToSize(MAX_SEARCH_RESULTS_CACHE / 2)
            cachedContainersById.trimToSize(MAX_CONTAINERS_CACHE / 2)
            cachedCatalogPlaylistTracks.trimToSize(MAX_CATALOG_TRACK_LIST_CACHE / 2)
            cachedCatalogAlbumTracks.trimToSize(MAX_CATALOG_TRACK_LIST_CACHE / 2)
            cachedTracksByCleanId.trimToSize(MAX_TRACKS_BY_ID_CACHE / 2)
        }
        playbackCache.trimMemory(aggressive = aggressive)
        repository.trimMemory(aggressive = aggressive)
        youTubeMusicClient.trimMemory(aggressive = aggressive)
    }

    private fun clearAllVolatileServiceCaches() {
        activeSponsorSegmentsByVideoId.clear()
        expiredStreamRetryCounts.clear()
        recentFailedResolutionAtMs.clear()
        recentForceRefreshAtMs.clear()
        cachedSearchResults.clear()
        cachedSearchQueryLabels.clear()
        cachedTracksByCleanId.clear()
        cachedContainersById.clear()
        cachedRotationItems.clear()
        cachedRecommendedTracks = emptyList()
        cachedChartTracks = emptyList()
        cachedExploreTracks = emptyList()
        cachedCatalogPlaylistTitles.clear()
        cachedCatalogPlaylistCovers.clear()
        cachedCatalogPlaylistBrowseIds.clear()
        cachedCatalogPlaylistTracks.clear()
        cachedCatalogAlbumTitles.clear()
        cachedCatalogAlbumCovers.clear()
        cachedCatalogAlbumBrowseIds.clear()
        cachedCatalogAlbumTracks.clear()
        cachedMoodGenreEntries.clear()
        cachedRemoteUserPlaylists.clear()
        cachedAlbumGroups.clear()
        cachedArtistGroups.clear()
    }

    override fun onDestroy() {
        isServiceDestroyed = true
        isCastTransferInProgress = false
        castManager.cancelPendingCallbacksForOwner(this)
        sponsorWatcherJob?.cancel()
        sponsorFetchJob?.cancel()
        streamRenewalJob?.cancel()
        activeSetMediaItemsJob?.cancel()
        activeSetMediaItemsFuture?.cancel(false)
        activePrefetchJob?.cancel()
        preferredAudioDeviceJob?.cancel()
        secondaryPostStartJob?.cancel()
        crossfadeWatcherJob?.cancel()
        fadeInJob?.cancel()
        castTransferJob?.cancel()
        castWindowFillJob?.cancel()
        networkResumeJob?.cancel()
        offlineBufferWatchJob?.cancel()
        tempPreloadNextJob?.cancel()
        podcastProgressJob?.cancel()
        podcastVideoProbeJob?.cancel()
        podcastVideoStreamsCache.clear()
        persistCurrentPodcastProgressNow(activePlayer ?: exoPlayer)
        unregisterNetworkCallback()
        unregisterScreenStateReceiver()
        if (::tempAudioCache.isInitialized) {
            tempAudioCache.release()
        }
        clearCastMasterQueueState()
        cancelScheduledSponsorMessages()
        activeSponsorMediaId = null
        activeSponsorVideoId = null
        activeCurrentMediaId = null
        activeCurrentVideoId = null
        repository.setPlaybackActiveForBackgroundMatching(false)
        lastPrefetchedNextIndex = C.INDEX_UNSET
        clearAllVolatileServiceCaches()
        fftAudioProcessor.resetLevels()
        castPlayer?.let { remote ->
            remote.setSessionAvailabilityListener(null)
            remote.removeListener(castPlayerListener)
            remote.release()
        }
        mediaLibrarySession?.release()
        exoPlayer?.release()
        fftAudioProcessor.prepareForNewPlayer()
        mediaLibrarySession = null
        castPlayer = null
        exoPlayer = null
        activePlayer = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createExoPlayer(): ExoPlayer {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Limpia cualquier estado residual del procesador PCM singleton antes de vincularlo
        fftAudioProcessor.prepareForNewPlayer()

        // DataSource dinámico con resolución just-in-time vía InnerTubeX + cabeceras de sesión exactas,
        // rangos HTTP acotados continuos anti-403 y paso directo para archivos locales.
        val playbackHttpClient = youTubeMusicClient.createPlaybackOkHttpClient()
        val okHttpDataSourceFactory = OkHttpDataSource.Factory(playbackHttpClient)
        val dynamicDataSourceFactory = ZuneStreamDataSourceFactory(
            context = this,
            httpDataSourceFactory = okHttpDataSourceFactory,
            resolveStreamBlocking = ::resolveStreamBlockingForDataSource,
            resolvePodcastVideoBlocking = ::resolvePodcastVideoBlockingForDataSource,
            resolveCatalogStreamBlocking = ::resolveCatalogStreamBlockingForDataSource,
            tempAudioCache = tempAudioCache,
            isNetworkOnline = { isNetworkOnline },
            currentQualityPreset = { currentAudioQuality },
            isCurrentTrackKey = { key ->
                matchesActiveCurrentItem(trackId = null, videoId = key) ||
                    tempAudioCache.getCurrentKey() == key
            }
        )
        // Extractores estrictamente de audio para evitar probar formatos de video/subtítulos al abrir
        val extractorsFactory = ExtractorsFactory {
            arrayOf(
                MatroskaExtractor(),
                FragmentedMp4Extractor(),
                Mp4Extractor(),
                Mp3Extractor(Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING),
                FlacExtractor(),
                OggExtractor(),
                WavExtractor(),
                AdtsExtractor()
            )
        }
        val loadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val exception = loadErrorInfo.exception
                if (exception is StreamResolutionException ||
                    exception is OfflineIncompleteStreamException ||
                    exception is SocketTimeoutException ||
                    exception is UnknownHostException ||
                    exception is ConnectException ||
                    exception is NoRouteToHostException ||
                    exception is SocketException ||
                    !isNetworkOnline ||
                    (exception is HttpDataSource.InvalidResponseCodeException &&
                        (exception.responseCode == HTTP_FORBIDDEN || exception.responseCode == HTTP_GONE))
                ) {
                    // Falla rápido en errores de resolución, corte de red, timeout o 403/410 sin repetir en bucle
                    return C.TIME_UNSET
                }
                return minOf(loadErrorInfo.errorCount * 400L, 1_200L)
            }

            override fun getMinimumLoadableRetryCount(dataType: Int): Int = 1
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(dynamicDataSourceFactory, extractorsFactory)
            .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)

        // Búfer optimizado para audio continuo sin cortes ni micro-pausas entre chunks o pistas
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_AUDIO_BUFFER_MS,
                MAX_AUDIO_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .setBackBuffer(BACK_BUFFER_MS, false)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(fftAudioProcessor))
                    // PCM 16-bit estándar garantiza salida audible estable en todos los dispositivos
                    // y emuladores Android junto con el procesador FFT sin riesgo de silencio en float/offload.
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)

        return ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setPauseAtEndOfMediaItems(false)
            .build()
            .apply {
                // Asegura salida de audio activa al 100% y desactiva decodificación de video
                // (útil si YouTube requiere fallback a un stream progresivo muxed MP4).
                volume = 1.0f
                applyAudioQualityToExoPlayer(this, currentAudioQuality)
                addListener(servicePlayerListener)
            }
    }

    /**
     * Resuelve de forma síncrona (siempre invocada en el hilo de carga de ExoPlayer, nunca en Main)
     * la URL directa de audio y sus cabeceras exactas para [ZuneDynamicAudioDataSource]:
     * 1. Usa la caché en memoria si el enlace sigue vigente y no se solicitó renovación forzada.
     * 2. Prioriza archivos descargados offline en Room.
     * 3. Extrae dinámicamente vía **InnerTubeX** (+ respaldo NewPipeExtractor) con las credenciales
     *    de sesión activas del usuario.
     */
    private fun resolveStreamBlockingForDataSource(
        videoId: String,
        forceRefresh: Boolean,
        alternateFormat: Boolean
    ): ResolvedAudioStream? {
        if (!forceRefresh) {
            playbackCache.getValidStream(videoId)?.let { cached ->
                if (cached.streamUrl.isNotBlank()) return cached
            }
            val failedAt = recentFailedResolutionAtMs[videoId]
            if (failedAt != null && (SystemClock.elapsedRealtime() - failedAt) < FAILED_RESOLUTION_COOLDOWN_MS) {
                return null
            }
        } else {
            playbackCache.invalidateStream(videoId)
            youTubeMusicClient.clearCachedHeaders(videoId)
            recentForceRefreshAtMs[videoId] = SystemClock.elapsedRealtime()
        }

        if (isServiceDestroyed) return null
        val timeoutMs = if (forceRefresh) {
            BLOCKING_REFRESH_RESOLUTION_TIMEOUT_MS
        } else {
            BLOCKING_STREAM_RESOLUTION_TIMEOUT_MS
        }
        val resolveStartNs = System.nanoTime()
        return try {
            var failureReason: String? = null
            val resolved = runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(timeoutMs) {
                    if (isServiceDestroyed) return@withTimeoutOrNull null
                    val prefs = preferencesDataStore.preferencesFlow.first()
                    val resolvedStream = if (forceRefresh) {
                        if (prefs.isOfflineMode) {
                            failureReason = "modo sin conexión activo"
                            return@withTimeoutOrNull null
                        }
                        youTubeMusicClient.refreshExpiredAudioStream(
                            videoIdOrUrl = videoId,
                            preferOpus = prefs.preferOpusAudio,
                            forceAlternateFormat = alternateFormat,
                            qualityPreset = prefs.audioQuality
                        ).onFailure { err ->
                            if (err is CancellationException) throw err
                            failureReason = YouTubeMusicClient.summarizeStreamError(err)
                        }.getOrNull()
                    } else {
                        val lookupTrack = Track(
                            id = Track.youtubeId(videoId),
                            title = "",
                            artist = "",
                            album = "",
                            durationMs = 0L,
                            source = TrackSource.YOUTUBE_MUSIC,
                            mediaUri = "https://music.youtube.com/watch?v=$videoId",
                            videoId = videoId
                        )
                        repository.resolveStreamForPlayback(
                            track = lookupTrack,
                            preferOpus = prefs.preferOpusAudio,
                            qualityPreset = prefs.audioQuality,
                            allowOnlineResolution = !prefs.isOfflineMode,
                            isPrioritySelection = false
                        ).onFailure { err ->
                            if (err is CancellationException) throw err
                            failureReason = YouTubeMusicClient.summarizeStreamError(err)
                        }.getOrNull()?.second
                    }

                    if (resolvedStream != null && resolvedStream.streamUrl.isNotBlank()) {
                        recentFailedResolutionAtMs.remove(videoId)
                        playbackCache.clearStreamDiagnostic(videoId)
                        playbackCache.putStream(resolvedStream)
                        if (resolvedStream.sponsorSegments.isNotEmpty()) {
                            activeSponsorSegmentsByVideoId[videoId] = resolvedStream.sponsorSegments
                        }
                    }
                    resolvedStream
                }
            }
            if (resolved == null || resolved.streamUrl.isBlank()) {
                val elapsedMs = (System.nanoTime() - resolveStartNs) / 1_000_000L
                val diag = "${failureReason ?: "timeout ${timeoutMs}ms"} (${elapsedMs}ms)"
                val isActiveItem = forceRefresh || matchesActiveCurrentItem(trackId = null, videoId = videoId)
                if (isActiveItem) {
                    playbackCache.recordStreamDiagnostic(videoId, diag)
                }
                Log.e(
                    SERVICE_LOG_TAG,
                    "Fallo stream bloqueante [$videoId, active=$isActiveItem]: $diag"
                )
                if (!forceRefresh) {
                    // Registra también timeouts de withTimeoutOrNull para evitar reintentos en bucle
                    recentFailedResolutionAtMs[videoId] = SystemClock.elapsedRealtime()
                }
            }
            resolved
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val elapsedMs = (System.nanoTime() - resolveStartNs) / 1_000_000L
            val diag = "${YouTubeMusicClient.summarizeStreamError(e)} (${elapsedMs}ms)"
            val isActiveItem = forceRefresh || matchesActiveCurrentItem(trackId = null, videoId = videoId)
            if (isActiveItem) {
                playbackCache.recordStreamDiagnostic(videoId, diag)
            }
            if (!forceRefresh) {
                recentFailedResolutionAtMs[videoId] = SystemClock.elapsedRealtime()
            }
            Log.e(
                SERVICE_LOG_TAG,
                "Excepción resolución bloqueante [$videoId, active=$isActiveItem]: $diag"
            )
            null
        }
    }

    private fun resolvePodcastVideoBlockingForDataSource(
        videoId: String,
        forceRefresh: Boolean
    ): ResolvedAudioStream? {
        if (!forceRefresh) {
            podcastVideoStreamsCache[videoId]?.let { cached ->
                if (!cached.isExpired() && cached.streamUrl.isNotBlank()) {
                    return cached.toResolvedAudioStream()
                }
                podcastVideoStreamsCache.remove(videoId)
            }
        } else {
            podcastVideoStreamsCache.remove(videoId)
        }
        if (isServiceDestroyed) return null
        return try {
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(BLOCKING_STREAM_RESOLUTION_TIMEOUT_MS) {
                    if (isServiceDestroyed) return@withTimeoutOrNull null
                    val resolved = youTubeMusicClient
                        .resolveProgressivePodcastVideoStream(videoId, forceRefresh = forceRefresh)
                        .getOrNull()
                    if (resolved != null && resolved.streamUrl.isNotBlank()) {
                        podcastVideoStreamsCache[videoId] = resolved
                        resolved.toResolvedAudioStream()
                    } else {
                        null
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(SERVICE_LOG_TAG, "Error resolviendo video de podcast [$videoId]: ${e.message}")
            null
        }
    }

    /**
     * Resuelve de forma síncrona (hilo de carga de ExoPlayer) una pista legada de catálogo
     * (`zune-dz://` o `zune-sp://`):
     * 1. Prioriza coincidencia en la biblioteca Local/Offline (cero consumo de datos).
     * 2. Si no está en Local y el Modo sin conexión está desactivado, resuelve el audio mediante
     *    el motor de YouTube Music usando `"{título} {artista}"`.
     */
    private fun resolveCatalogStreamBlockingForDataSource(
        lookup: CatalogVirtualLookup
    ): ResolvedAudioStream? {
        if (isServiceDestroyed) return null
        val failedAt = recentFailedResolutionAtMs[lookup.trackId]
        if (failedAt != null && (SystemClock.elapsedRealtime() - failedAt) < FAILED_RESOLUTION_COOLDOWN_MS) {
            return null
        }
        val cachedVideoId = playbackCache.getMappedYouTubeVideoId(lookup.trackId)
            ?: playbackCache.getMappedYouTubeVideoIdBySignature(lookup.title, lookup.artist)
        cachedVideoId?.let { videoId ->
            playbackCache.getValidStream(videoId)?.let { cachedStream ->
                if (cachedStream.streamUrl.isNotBlank()) return cachedStream
            }
        }

        return try {
            val resolved = runBlocking(Dispatchers.IO) {
                val prefs = preferencesDataStore.preferencesFlow.first()
                val mediaUri = if (lookup.trackId.startsWith("sp_")) {
                    "zune-sp://${lookup.trackId.removePrefix("sp_")}"
                } else {
                    "zune-dz://${lookup.trackId.removePrefix("dz:")}"
                }
                val isSpotifyTrack = lookup.trackId.startsWith("sp_")
                val lookupTrack = Track(
                    id = lookup.trackId,
                    title = lookup.title,
                    artist = lookup.artist,
                    album = if (isSpotifyTrack) "" else lookup.album,
                    durationMs = lookup.durationMs,
                    source = TrackSource.YOUTUBE_MUSIC,
                    mediaUri = mediaUri,
                    videoId = cachedVideoId
                )

                val lookupStartNs = System.nanoTime()
                var failureReason: String? = null
                val resolvedPair = withTimeoutOrNull(BLOCKING_STREAM_RESOLUTION_TIMEOUT_MS) {
                    if (isServiceDestroyed) return@withTimeoutOrNull null
                    repository.resolveStreamForPlayback(
                        track = lookupTrack,
                        preferOpus = prefs.preferOpusAudio,
                        qualityPreset = prefs.audioQuality,
                        allowOnlineResolution = !prefs.isOfflineMode,
                        isPrioritySelection = matchesActiveCurrentItem(
                            trackId = lookup.trackId,
                            videoId = cachedVideoId
                        )
                    ).onFailure { err ->
                        if (err is CancellationException) throw err
                        failureReason = YouTubeMusicClient.summarizeStreamError(err)
                    }.getOrNull()
                }?.takeIf { (_, stream) ->
                    stream.streamUrl.isNotBlank() && !TrackMediaMapper.isBlockedPreviewAudioUrl(stream.streamUrl)
                }
                val validStream = resolvedPair?.second

                if (resolvedPair != null && validStream != null) {
                    val enrichedTrack = resolvedPair.first
                    recentFailedResolutionAtMs.remove(lookup.trackId)
                    playbackCache.clearStreamDiagnostic(lookup.trackId, validStream.videoId)
                    if (!validStream.streamUrl.startsWith("file://") && !validStream.streamUrl.startsWith("content://")) {
                        playbackCache.putMappedYouTubeVideoId(
                            catalogTrackId = lookup.trackId,
                            videoId = validStream.videoId,
                            title = lookup.title,
                            artist = lookup.artist
                        )
                    }
                    playbackCache.putStream(validStream)
                    if (validStream.sponsorSegments.isNotEmpty()) {
                        activeSponsorSegmentsByVideoId[validStream.videoId] = validStream.sponsorSegments
                    }
                    if (lookupTrack.isSpotifyCatalog) {
                        applyResolvedTrackMetadataInPlace(enrichedTrack)
                    }
                } else {
                    val elapsedMs = (System.nanoTime() - lookupStartNs) / 1_000_000L
                    val diag = "${failureReason ?: "timeout ${BLOCKING_STREAM_RESOLUTION_TIMEOUT_MS}ms"} (${elapsedMs}ms)"
                    val isActiveItem = matchesActiveCurrentItem(trackId = lookup.trackId, videoId = cachedVideoId)
                    if (isActiveItem) {
                        playbackCache.recordStreamDiagnostic(lookup.trackId, diag)
                        cachedVideoId?.let { playbackCache.recordStreamDiagnostic(it, diag) }
                    }
                    Log.e(
                        SERVICE_LOG_TAG,
                        "Fallo resolución catálogo [${lookup.trackId}, active=$isActiveItem]: $diag"
                    )
                }
                validStream
            }
            if (resolved == null) {
                recentFailedResolutionAtMs[lookup.trackId] = SystemClock.elapsedRealtime()
            }
            resolved
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val diag = YouTubeMusicClient.summarizeStreamError(e)
            val isActiveItem = matchesActiveCurrentItem(trackId = lookup.trackId, videoId = cachedVideoId)
            if (isActiveItem) {
                playbackCache.recordStreamDiagnostic(lookup.trackId, diag)
            }
            recentFailedResolutionAtMs[lookup.trackId] = SystemClock.elapsedRealtime()
            Log.e(
                SERVICE_LOG_TAG,
                "Excepción resolución catálogo [${lookup.trackId}, active=$isActiveItem]: $diag"
            )
            null
        }
    }

    private val servicePlayerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val player = exoPlayer
            if (!playWhenReady) {
                // El usuario pausó la reproducción: restablece el volumen a 1.0f de inmediato
                resetCrossfadeAndRestoreVolume()
                if (isInternalNetworkPause) {
                    isInternalNetworkPause = false
                } else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    userManuallyPaused = true
                    waitingForNetworkNextTrack = false
                    waitingForNetworkMediaId = null
                    waitingForNetworkIndex = C.INDEX_UNSET
                }
            } else {
                userManuallyPaused = false
                waitingForNetworkNextTrack = false
                waitingForNetworkMediaId = null
                waitingForNetworkIndex = C.INDEX_UNSET
                // Si el usuario pulsa play tras una pausa por corte de red, restaura posición y reanuda
                if (pausedDueToNetwork && player != null) {
                    val resumePosMs = pausedNetworkPositionMs.coerceAtLeast(0L)
                    val targetIdx = player.currentMediaItemIndex
                    pausedDueToNetwork = false
                    pausedDueToNetworkMediaId = null
                    if (targetIdx != C.INDEX_UNSET) {
                        if (player.playbackState == Player.STATE_IDLE) {
                            player.seekTo(targetIdx, resumePosMs)
                            player.prepare()
                        } else if (resumePosMs > 0L && kotlin.math.abs(player.currentPosition - resumePosMs) > 1_000L) {
                            player.seekTo(targetIdx, resumePosMs)
                        }
                    }
                    if (isNetworkOnline) {
                        val currentVid = resolveTempCacheKey(player.currentMediaItem)
                        if (!currentVid.isNullOrBlank() && tempAudioCache.hasIncompleteEntry(currentVid)) {
                            resumeIncompleteTempDownloadIfNeeded(player, currentVid)
                        }
                    } else {
                        startOfflineBufferWatcher()
                    }
                } else if (!isNetworkOnline) {
                    startOfflineBufferWatcher()
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = exoPlayer
            repository.setPlaybackActiveForBackgroundMatching(
                isPlaying || player?.playbackState == Player.STATE_BUFFERING
            )
            updatePlayerBufferSnapshot(player)
            if (isPlaying) {
                currentTrackHasStartedPlayback = true
                pausedDueToNetwork = false
                pausedDueToNetworkMediaId = null
                userManuallyPaused = false
                playbackCache.resetAutoSkipCounter()
                player?.let { active ->
                    val currentItem = active.currentMediaItem
                    val currentTrack = currentItem?.toTrack()
                    if (currentItem != null && currentTrack != null) {
                        activeCurrentMediaId = currentItem.mediaId
                        activeCurrentVideoId = currentTrack.videoId ?: activeCurrentVideoId
                        playbackCache.clearStreamDiagnostic(
                            currentTrack.id,
                            currentTrack.videoId,
                            activeCurrentVideoId
                        )
                        playbackCache.consumePlayAttemptElapsedMs(currentTrack.id)?.let { elapsedMs ->
                            Log.i(
                                "ZuneStreamDiag",
                                "PLAYING [${currentTrack.title}] id=${currentTrack.id} vid=${currentTrack.videoId ?: activeCurrentVideoId ?: "-"} total=${elapsedMs}ms"
                            )
                        }
                    }
                    if (!isCrossfadeTransitionInProgress && fadeInJob?.isActive != true && active.volume < 0.99f) {
                        active.volume = 1.0f
                    }
                    checkAndSkipActiveSegment(active)
                }
                val currentTrackForPod = (activePlayer ?: player)?.currentMediaItem?.toTrack()
                val isCurrentPodcast = currentTrackForPod?.isPodcastEpisode == true
                if (isCurrentPodcast) {
                    lastActivePodcastTrack = currentTrackForPod
                    lastActivePodcastDurationMs = (activePlayer ?: player)?.duration?.takeIf { it > 0L }
                        ?: currentTrackForPod.durationMs
                    tempPreloadNextJob?.cancel()
                    activePrefetchJob?.cancel()
                    crossfadeWatcherJob?.cancel()
                    startPodcastProgressSaver()
                } else {
                    podcastProgressJob?.cancel()
                    startSponsorSkipWatcher()
                    if (crossfadeSeconds > 0) {
                        startCrossfadeMonitor()
                    } else if (player != null && player.volume != 1.0f) {
                        player.volume = 1.0f
                    }
                }
                if (!isNetworkOnline) {
                    startOfflineBufferWatcher()
                } else if (!isCurrentPodcast && player != null && player.playbackState == Player.STATE_READY) {
                    val currentItem = player.currentMediaItem
                    val currentVid = resolveTempCacheKey(currentItem)
                    if (isMediaItemPlayableOffline(currentItem) ||
                        (!currentVid.isNullOrBlank() && tempAudioCache.isTrackComplete(currentVid))
                    ) {
                        preloadNextTrackTempIfNeeded(player)
                    } else {
                        prefetchNextTrackForCrossfade(player, deferUntilStable = true)
                    }
                }
            } else {
                sponsorWatcherJob?.cancel()
                podcastProgressJob?.cancel()
                persistCurrentPodcastProgressNow(activePlayer ?: player)
                fftAudioProcessor.resetLevels()
                val isPausedByUser = player == null || !player.playWhenReady
                if (isPausedByUser || (!isCrossfadeTransitionInProgress && fadeInJob?.isActive != true)) {
                    resetCrossfadeAndRestoreVolume()
                } else {
                    crossfadeWatcherJob?.cancel()
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            updatePlayerBufferSnapshot(player)
            repository.setPlaybackActiveForBackgroundMatching(
                player.isPlaying || playbackState == Player.STATE_BUFFERING
            )
            player.currentMediaItem?.let { currentItem ->
                activeCurrentMediaId = currentItem.mediaId
                activeCurrentVideoId = currentItem.toTrack().videoId
            }
            if (playbackState == Player.STATE_READY) {
                if (!isCrossfadeTransitionInProgress && fadeInJob?.isActive != true && player.volume < 0.99f) {
                    player.volume = 1.0f
                }
                val currentItem = player.currentMediaItem
                val currentMediaId = currentItem?.mediaId
                val videoId = currentItem?.toTrack()?.videoId
                val currentIndex = player.currentMediaItemIndex
                if (!videoId.isNullOrBlank()) {
                    // Stream reproduciendo correctamente: reinicia los contadores de reintentos
                    expiredStreamRetryCounts.remove("$videoId:$currentIndex")
                    if (activeSponsorMediaId != currentMediaId || activeSponsorVideoId != videoId) {
                        prepareSponsorBlockForCurrentItem(player)
                    } else {
                        checkAndSkipActiveSegment(player)
                    }
                }
                // Si la canción actual está completa y hay red, precarga completamente la siguiente
                // (deshabilitado para podcasts para no gastar datos)
                val isCurrentPodcast = currentItem?.toTrack()?.isPodcastEpisode == true
                if (player.isPlaying && isNetworkOnline && !isCurrentPodcast) {
                    val tempKey = resolveTempCacheKey(currentItem)
                    if (isMediaItemPlayableOffline(currentItem) ||
                        (!tempKey.isNullOrBlank() && tempAudioCache.isTrackComplete(tempKey))
                    ) {
                        preloadNextTrackTempIfNeeded(player)
                    } else {
                        prefetchNextTrackForCrossfade(player, deferUntilStable = true)
                    }
                }
            } else if (playbackState == Player.STATE_BUFFERING) {
                if (!isNetworkOnline) {
                    startOfflineBufferWatcher()
                }
            } else if (playbackState == Player.STATE_ENDED) {
                podcastProgressJob?.cancel()
                player.currentMediaItem?.toTrack()?.takeIf { it.isPodcastEpisode }?.let { ep ->
                    val dur = player.duration.takeIf { it > 0L } ?: ep.durationMs
                    serviceScope.launch(Dispatchers.IO) {
                        podcastRepository.saveEpisodeProgress(
                            track = ep,
                            positionMs = dur,
                            durationMs = dur,
                            forceCompleted = true
                        )
                    }
                }
                resetCrossfadeAndRestoreVolume()
                if (!isNetworkOnline && !userManuallyPaused && player.hasNextMediaItem()) {
                    val nextIdx = player.nextMediaItemIndex
                    if (nextIdx in 0 until player.mediaItemCount) {
                        val nextItem = player.getMediaItemAt(nextIdx)
                        if (isMediaItemPlayableOffline(nextItem)) {
                            player.seekTo(nextIdx, 0L)
                            player.prepare()
                            player.play()
                        } else {
                            waitingForNetworkNextTrack = true
                            waitingForNetworkIndex = nextIdx
                            waitingForNetworkMediaId = nextItem.mediaId
                            isInternalNetworkPause = true
                            player.playWhenReady = false
                        }
                    }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            resetCrossfadeAndRestoreVolume()
            val player = exoPlayer ?: return
            val currentIndex = player.currentMediaItemIndex
            val currentItem = player.currentMediaItem ?: return
            val track = currentItem.toTrack()
            val videoId = track.videoId

            val onlineNow = queryNetworkOnlineNow()
            isNetworkOnline = onlineNow
            val isNetworkFailure = !onlineNow ||
                ZuneTempAudioCache.isNetworkError(error) ||
                ZuneTempAudioCache.isNetworkError(error.cause)

            // Requisito 6: Nunca saltes por un fallo de red; guarda posición y queda en pausa.
            if (isNetworkFailure && track.isRemote) {
                val savedPosMs = player.currentPosition.coerceAtLeast(0L)
                val diag = YouTubeMusicClient.summarizeStreamError(error)
                Log.w(SERVICE_LOG_TAG, "Pausa por corte de red [${track.title}] pos=${savedPosMs}ms: $diag")
                ZuneDiagnosticLog.recordPlaybackError(track.title, "Corte de red: $diag")
                if (!currentTrackHasStartedPlayback && savedPosMs < TRACK_START_THRESHOLD_MS && waitingForNetworkNextTrack) {
                    // Ya estamos esperando la siguiente canción al volver la red (requisito 8)
                } else {
                    pausedDueToNetwork = true
                    pausedDueToNetworkMediaId = currentItem.mediaId
                    pausedNetworkPositionMs = savedPosMs
                }
                isInternalNetworkPause = true
                player.playWhenReady = false
                return
            }

            if (!track.isRemote || currentIndex == C.INDEX_UNSET) {
                handleUnavailableTrackNoSkip(player, track)
                return
            }

            if (videoId.isNullOrBlank()) {
                // Pista de catálogo/Spotify sin videoId resuelto tras agotar búsqueda principal + alternativa
                if (track.isLegacyCatalog || track.isSpotifyCatalog) {
                    playbackCache.invalidateMappedYouTubeVideoId(track.id, track.title, track.artist)
                    repository.invalidateMappedYouTubeVideoId(track.id, track.title, track.artist)
                }
                recentFailedResolutionAtMs[track.id] = SystemClock.elapsedRealtime()
                handleUnavailableTrackNoSkip(player, track)
                return
            }

            // Limpia siempre la caché y cabeceras del enlace fallido antes de decidir si reintentar
            playbackCache.invalidateStream(videoId)
            youTubeMusicClient.clearCachedHeaders(videoId)

            val isExpiredHttp = isExpiredStreamHttpError(error)
            val isRecoverableRemoteFailure = isExpiredHttp || isRecoverableRemoteStreamError(error)
            if (!isRecoverableRemoteFailure) {
                handleUnavailableTrackNoSkip(player, track)
                return
            }

            val lastInStreamRefreshAt = recentForceRefreshAtMs[videoId]
            val alreadyRefreshedInStream = lastInStreamRefreshAt != null &&
                (SystemClock.elapsedRealtime() - lastInStreamRefreshAt) < IN_STREAM_REFRESH_GUARD_MS
            val retryKey = "$videoId:$currentIndex"
            val attempts = expiredStreamRetryCounts[retryKey] ?: 0
            if (alreadyRefreshedInStream || attempts >= MAX_EXPIRED_STREAM_RETRIES) {
                // El respaldo ya se intentó una vez: limpia mapeo fallido y maneja fallo según regla de salto
                if (track.isLegacyCatalog || track.isSpotifyCatalog) {
                    playbackCache.invalidateMappedYouTubeVideoId(track.id, track.title, track.artist)
                    repository.invalidateMappedYouTubeVideoId(track.id, track.title, track.artist)
                }
                recentFailedResolutionAtMs[track.id] = SystemClock.elapsedRealtime()
                recentFailedResolutionAtMs[videoId] = SystemClock.elapsedRealtime()
                handleUnavailableTrackNoSkip(player, track)
                return
            }
            expiredStreamRetryCounts[retryKey] = attempts + 1

            val savedPositionMs = player.currentPosition.coerceAtLeast(0L)
            val isUnresolvedStreamError = error.cause is StreamResolutionException
            renewExpiredStreamAndResume(
                player = player,
                mediaItemIndex = currentIndex,
                track = track,
                videoId = videoId,
                savedPositionMs = savedPositionMs,
                switchCodecPreference = true,
                preferAlternativeUpload = isUnresolvedStreamError
            )
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                val player = exoPlayer ?: return
                updatePlayerBufferSnapshot(player)
                if (!isCrossfadeTransitionInProgress) {
                    fadeInJob?.cancel()
                    if (player.volume != 1.0f) {
                        player.volume = 1.0f
                    }
                }
                checkAndSkipActiveSegment(player)
                persistCurrentPodcastProgressNow(player)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = exoPlayer ?: return
            streamRenewalJob?.cancel()
            activePrefetchJob?.cancel()
            tempPreloadNextJob?.cancel()
            offlineBufferWatchJob?.cancel()
            lastPrefetchedNextIndex = C.INDEX_UNSET
            currentTrackHasStartedPlayback = false
            pausedDueToNetwork = false
            pausedDueToNetworkMediaId = null
            pausedNetworkPositionMs = 0L

            pendingAudioQualityForNextTrack?.let { deferredQuality ->
                pendingAudioQualityForNextTrack = null
                applyAudioQualityToExoPlayer(player, deferredQuality)
            }

            val fromCrossfade = isCrossfadeTransitionInProgress
            isCrossfadeTransitionInProgress = false

            if (fromCrossfade && mediaItem != null && crossfadeSeconds > 0) {
                val fadeInDurationMs = pendingCrossfadeFadeInMs.takeIf { it > 0L }
                    ?: ((crossfadeSeconds * 1_000L) / 2L).coerceAtLeast(MIN_FADE_IN_MS)
                pendingCrossfadeFadeInMs = 0L
                startCrossfadeFadeIn(player, fadeInDurationMs)
            } else {
                // Cambio de canción manual o reproducción estándar: restablece volumen a 1.0f de inmediato
                fadeInJob?.cancel()
                pendingCrossfadeFadeInMs = 0L
                if (player.volume != 1.0f) {
                    player.volume = 1.0f
                }
            }

            val item = mediaItem ?: run {
                activeCurrentMediaId = null
                activeCurrentVideoId = null
                cancelScheduledSponsorMessages()
                sponsorFetchJob?.cancel()
                activeSponsorMediaId = null
                activeSponsorVideoId = null
                tempAudioCache.retainOnly(null, null)
                return
            }
            val track = item.toTrack()
            val prevPodcast = lastActivePodcastTrack
            if (prevPodcast != null && prevPodcast.id != track.id && prevPodcast.isPodcastEpisode) {
                val prevPos = lastPlaybackPositionMs
                val prevDur = lastActivePodcastDurationMs.coerceAtLeast(prevPodcast.durationMs)
                serviceScope.launch(Dispatchers.IO) {
                    podcastRepository.saveEpisodeProgress(prevPodcast, prevPos, prevDur)
                }
            }
            val isSamePodcastVideoSwap = track.id == swappingPodcastVideoTrackId &&
                SystemClock.elapsedRealtime() <= swappingPodcastVideoUntilMs
            if (isSamePodcastVideoSwap) {
                swappingPodcastVideoTrackId = null
                swappingPodcastVideoUntilMs = 0L
            } else {
                swappingPodcastVideoTrackId = null
                swappingPodcastVideoUntilMs = 0L
                podcastVideoProbeJob?.cancel()
                val hadPodcastVideoState = podcastVideoModeActive ||
                    activePodcastVideoHasVideo ||
                    activePodcastVideoMediaId != null
                podcastVideoModeActive = false
                activePodcastVideoHasVideo = false
                activePodcastVideoMediaId = null
                if (hadPodcastVideoState) {
                    syncPodcastVideoRenderingState()
                    pushSessionExtras()
                }
            }

            if (track.isPodcastEpisode) {
                lastActivePodcastTrack = track
                lastActivePodcastDurationMs = track.durationMs
                if (!isSamePodcastVideoSwap && !track.videoId.isNullOrBlank() && isNetworkOnline) {
                    probePodcastVideoAvailability(track)
                }
            } else {
                lastActivePodcastTrack = null
                lastActivePodcastDurationMs = 0L
                podcastProgressJob?.cancel()
                if (player.playbackParameters.speed != 1.0f) {
                    player.setPlaybackParameters(PlaybackParameters(1.0f))
                }
            }
            val videoId = track.videoId
            activeCurrentMediaId = item.mediaId
            activeCurrentVideoId = videoId

            // Requisito 3: conserva únicamente los archivos temporales de actual y siguiente
            syncTempCacheSlots(player)

            // Requisito 8: al pasar automáticamente sin internet, solo reproduce si está completa
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                !isNetworkOnline &&
                !isMediaItemPlayableOffline(item) &&
                !userManuallyPaused
            ) {
                waitingForNetworkNextTrack = true
                waitingForNetworkIndex = player.currentMediaItemIndex
                waitingForNetworkMediaId = item.mediaId
                isInternalNetworkPause = true
                player.playWhenReady = false
            } else {
                waitingForNetworkNextTrack = false
                waitingForNetworkMediaId = null
                waitingForNetworkIndex = C.INDEX_UNSET
                if (isNetworkOnline && isMediaItemPlayableOffline(item) && !track.isPodcastEpisode) {
                    preloadNextTrackTempIfNeeded(player)
                }
            }

            secondaryPostStartJob?.cancel()
            if (activeSponsorMediaId != item.mediaId || !track.isRemote || videoId.isNullOrBlank()) {
                cancelScheduledSponsorMessages()
                sponsorFetchJob?.cancel()
                activeSponsorMediaId = null
                activeSponsorVideoId = null
            }

            // Difiere historial y consultas secundarias para priorizar el arranque inmediato del audio
            secondaryPostStartJob = serviceScope.launch {
                delay(SECONDARY_POST_START_DELAY_MS)
                withContext(Dispatchers.IO) {
                    playbackCache.recordPlayedTrack(track)
                }
                if (isActive && track.isRemote && !videoId.isNullOrBlank()) {
                    exoPlayer?.let { active ->
                        val activeMediaId = active.currentMediaItem?.mediaId
                        if (activeMediaId == item.mediaId &&
                            (activeSponsorMediaId != item.mediaId || activeSponsorVideoId != videoId)
                        ) {
                            prepareSponsorBlockForCurrentItem(active)
                        }
                    }
                }
            }

            refreshSessionCustomLayout()
            notifyAndroidAutoQueueChanged()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            exoPlayer?.let { player ->
                syncTempCacheSlots(player)
                if (isNetworkOnline && isMediaItemPlayableOffline(player.currentMediaItem)) {
                    preloadNextTrackTempIfNeeded(player)
                }
            }
            notifyAndroidAutoQueueChanged()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            exoPlayer?.let { player ->
                syncTempCacheSlots(player)
                if (isNetworkOnline && isMediaItemPlayableOffline(player.currentMediaItem)) {
                    preloadNextTrackTempIfNeeded(player)
                }
            }
            refreshSessionCustomLayout()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            exoPlayer?.let { player ->
                syncTempCacheSlots(player)
                if (isNetworkOnline && isMediaItemPlayableOffline(player.currentMediaItem)) {
                    preloadNextTrackTempIfNeeded(player)
                }
            }
            refreshSessionCustomLayout()
        }
    }

    /**
     * Cancela cualquier animación de fundido cruzado en curso y restablece el volumen de
     * [ExoPlayer] a `1.0f` de inmediato (pausa manual, salto manual o `crossfadeSeconds == 0`).
     */
    private fun resetCrossfadeAndRestoreVolume() {
        crossfadeWatcherJob?.cancel()
        fadeInJob?.cancel()
        isCrossfadeTransitionInProgress = false
        pendingCrossfadeFadeInMs = 0L
        exoPlayer?.let { player ->
            if (player.volume != 1.0f) {
                player.volume = 1.0f
            }
        }
    }

    /**
     * Monitorea el tiempo restante de la pista actual (`duration - currentPosition`) cuando
     * `crossfadeSeconds > 0` y existe una pista siguiente en la cola:
     * - Al entrar en los últimos `crossfadeSeconds`, reduce progresivamente el volumen de salida
     *   con curva exponencial suave hasta `0f`.
     * - Al completar el fade-out, dispara el cambio a la siguiente pista con un fade-in suave
     *   hasta `1.0f` durante la primera mitad del intervalo configurado.
     */
    private fun startPodcastProgressSaver() {
        podcastProgressJob?.cancel()
        podcastProgressJob = serviceScope.launch {
            while (isActive) {
                delay(5_000L)
                val player = activePlayer ?: exoPlayer ?: break
                if (!player.isPlaying) break
                persistCurrentPodcastProgressNow(player)
            }
        }
    }

    private fun persistCurrentPodcastProgressNow(player: Player?) {
        val currentTrack = player?.currentMediaItem?.toTrack() ?: lastActivePodcastTrack ?: return
        if (!currentTrack.isPodcastEpisode) return
        val positionMs = player?.currentPosition?.coerceAtLeast(0L) ?: lastPlaybackPositionMs
        val durationMs = player?.duration?.takeIf { it > 0L }
            ?: lastActivePodcastDurationMs.coerceAtLeast(currentTrack.durationMs)
        if (durationMs > 0L) lastActivePodcastDurationMs = durationMs
        serviceScope.launch(Dispatchers.IO) {
            podcastRepository.saveEpisodeProgress(
                track = currentTrack,
                positionMs = positionMs,
                durationMs = durationMs
            )
        }
    }

    private fun startCrossfadeMonitor() {
        crossfadeWatcherJob?.cancel()
        if (crossfadeSeconds <= 0) return
        if (exoPlayer?.currentMediaItem?.toTrack()?.isPodcastEpisode == true) return

        crossfadeWatcherJob = serviceScope.launch {
            while (isActive) {
                val player = exoPlayer ?: break
                val configuredSeconds = crossfadeSeconds
                if (configuredSeconds <= 0) {
                    if (player.volume != 1.0f) player.volume = 1.0f
                    break
                }
                if (!player.isPlaying) break

                if (isCrossfadeTransitionInProgress || fadeInJob?.isActive == true) {
                    delay(CROSSFADE_TICK_MS)
                    continue
                }

                if (player.repeatMode == Player.REPEAT_MODE_ONE) {
                    if (player.volume != 1.0f) player.volume = 1.0f
                    delay(CROSSFADE_IDLE_POLL_MS)
                    continue
                }

                val durationMs = player.duration
                val currentPosMs = player.currentPosition.coerceAtLeast(0L)
                val hasNext = player.hasNextMediaItem()
                if (durationMs == C.TIME_UNSET || durationMs < MIN_CROSSFADE_TRACK_DURATION_MS || currentPosMs < 2_000L || !hasNext) {
                    if (player.volume != 1.0f) player.volume = 1.0f
                    delay(CROSSFADE_IDLE_POLL_MS)
                    continue
                }

                val configuredFadeMs = configuredSeconds * 1_000L
                val effectiveFadeMs = minOf(configuredFadeMs, durationMs / 2L)
                if (effectiveFadeMs < MIN_EFFECTIVE_CROSSFADE_MS) {
                    if (player.volume != 1.0f) player.volume = 1.0f
                    delay(CROSSFADE_IDLE_POLL_MS)
                    continue
                }

                val remainingMs = (durationMs - currentPosMs).coerceAtLeast(0L)

                // Pre-resuelve el stream de la siguiente pista unos segundos antes del fundido
                if (remainingMs <= effectiveFadeMs + NEXT_TRACK_PREFETCH_LEAD_MS) {
                    prefetchNextTrackForCrossfade(player)
                }

                if (remainingMs <= effectiveFadeMs) {
                    if (remainingMs <= CROSSFADE_HANDOFF_THRESHOLD_MS) {
                        // Dispara el cambio a la siguiente pista con fade-in en la primera mitad del intervalo
                        isCrossfadeTransitionInProgress = true
                        pendingCrossfadeFadeInMs = (effectiveFadeMs / 2L).coerceAtLeast(MIN_FADE_IN_MS)
                        player.volume = 0f
                        player.seekToNextMediaItem()
                        player.play()
                    } else {
                        // Curva exponencial/cuadrática suave desde 1.0f hasta 0.0f
                        val linearProgress = (remainingMs.toFloat() / effectiveFadeMs.toFloat()).coerceIn(0f, 1f)
                        val exponentialVolume = (linearProgress * linearProgress).coerceIn(0f, 1f)
                        player.volume = exponentialVolume
                    }
                    delay(CROSSFADE_TICK_MS)
                } else {
                    if (player.volume != 1.0f) {
                        player.volume = 1.0f
                    }
                    val waitMs = (remainingMs - effectiveFadeMs - CROSSFADE_LEAD_BUFFER_MS)
                        .coerceIn(CROSSFADE_TICK_MS, CROSSFADE_IDLE_POLL_MS)
                    delay(waitMs)
                }
            }
        }
    }

    /**
     * Aplica un `fade-in` suave desde `0.0f` hasta `1.0f` durante la primera mitad del intervalo
     * de fundido cruzado configurado al iniciar la siguiente pista.
     */
    private fun startCrossfadeFadeIn(player: ExoPlayer, fadeInDurationMs: Long) {
        fadeInJob?.cancel()
        val safeDurationMs = fadeInDurationMs.coerceAtLeast(MIN_FADE_IN_MS)
        player.volume = 0f

        fadeInJob = serviceScope.launch {
            // Espera brevemente si la siguiente pista está cargando buffer para que el fade-in sea audible
            val bufferWaitStart = SystemClock.elapsedRealtime()
            while (isActive &&
                player.playWhenReady &&
                player.playbackState == Player.STATE_BUFFERING &&
                (SystemClock.elapsedRealtime() - bufferWaitStart) < MAX_FADE_IN_BUFFER_WAIT_MS
            ) {
                delay(CROSSFADE_TICK_MS)
            }

            if (!isActive || !player.playWhenReady || crossfadeSeconds <= 0) {
                player.volume = 1.0f
                return@launch
            }

            val startTime = SystemClock.elapsedRealtime()
            while (isActive) {
                val activePlayer = exoPlayer ?: break
                if (!activePlayer.playWhenReady || crossfadeSeconds <= 0) {
                    activePlayer.volume = 1.0f
                    break
                }
                val elapsed = (SystemClock.elapsedRealtime() - startTime).coerceAtLeast(0L)
                val progress = (elapsed.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
                // Curva suave ease-out (1 - (1 - t)^2) para una entrada natural hasta 1.0f
                val curvedVolume = 1f - (1f - progress) * (1f - progress)
                activePlayer.volume = curvedVolume.coerceIn(0f, 1f)

                if (progress >= 1f) {
                    activePlayer.volume = 1.0f
                    break
                }
                delay(CROSSFADE_TICK_MS)
            }
        }
    }

    /**
     * Pre-resuelve en segundo plano el stream de la pista siguiente en [playbackCache] para que
     * [ZuneDynamicAudioDataSource] lo encuentre en 0 ms al pre-cargar la transición gapless o crossfade.
     */
    private fun prefetchNextTrackForCrossfade(
        player: ExoPlayer,
        deferUntilStable: Boolean = false
    ) {
        if (player.playbackState != Player.STATE_READY || (!player.isPlaying && !player.playWhenReady)) {
            return
        }
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex == lastPrefetchedNextIndex) return
        if (nextIndex !in 0 until player.mediaItemCount) return

        if (player.currentMediaItem?.toTrack()?.isPodcastEpisode == true) {
            return
        }
        val nextItem = player.getMediaItemAt(nextIndex)
        val nextTrack = nextItem.toTrack()
        if (!nextTrack.isRemote || nextTrack.isPodcastEpisode) {
            lastPrefetchedNextIndex = nextIndex
            return
        }
        val knownNextVideoId = nextTrack.videoId?.takeIf { it.isNotBlank() }
            ?: playbackCache.getMappedYouTubeVideoId(nextTrack.id)
            ?: playbackCache.getMappedYouTubeVideoIdBySignature(nextTrack.title, nextTrack.artist)
        if (knownNextVideoId != null && playbackCache.getValidStream(knownNextVideoId) != null) {
            lastPrefetchedNextIndex = nextIndex
            return
        }
        val lookupNextTrack = if (knownNextVideoId != null && nextTrack.videoId.isNullOrBlank()) {
            nextTrack.copy(videoId = knownNextVideoId)
        } else {
            nextTrack
        }

        activePrefetchJob?.cancel()
        activePrefetchJob = serviceScope.launch {
            if (deferUntilStable) {
                delay(PREFETCH_STABILITY_DELAY_MS)
                if (!isActive ||
                    exoPlayer !== player ||
                    player.playbackState != Player.STATE_READY ||
                    !player.isPlaying ||
                    player.nextMediaItemIndex != nextIndex
                ) {
                    return@launch
                }
            }

            val prefs = preferencesDataStore.preferencesFlow.first()
            if (prefs.isOfflineMode) return@launch

            lastPrefetchedNextIndex = nextIndex
            var resolvedSuccessfully = false
            try {
                withContext(Dispatchers.IO) {
                    repository.resolveStreamForPlayback(
                        track = lookupNextTrack,
                        preferOpus = prefs.preferOpusAudio,
                        qualityPreset = prefs.audioQuality,
                        isPrioritySelection = false
                    )
                        .getOrNull()
                        ?.let { (enrichedTrack, stream) ->
                            if (stream.streamUrl.isNotBlank() &&
                                !TrackMediaMapper.isBlockedPreviewAudioUrl(stream.streamUrl)
                            ) {
                                resolvedSuccessfully = true
                                if ((lookupNextTrack.isLegacyCatalog || lookupNextTrack.isSpotifyCatalog) &&
                                    !stream.streamUrl.startsWith("file://") &&
                                    !stream.streamUrl.startsWith("content://")
                                ) {
                                    playbackCache.putMappedYouTubeVideoId(
                                        catalogTrackId = lookupNextTrack.id,
                                        videoId = stream.videoId,
                                        title = lookupNextTrack.title,
                                        artist = lookupNextTrack.artist
                                    )
                                }
                                playbackCache.putStream(stream)
                                if (stream.sponsorSegments.isNotEmpty()) {
                                    activeSponsorSegmentsByVideoId[stream.videoId] = stream.sponsorSegments
                                }
                                if (lookupNextTrack.isSpotifyCatalog) {
                                    applyResolvedTrackMetadataInPlace(enrichedTrack)
                                }
                            }
                        }
                }
            } finally {
                if (!resolvedSuccessfully && lastPrefetchedNextIndex == nextIndex) {
                    lastPrefetchedNextIndex = C.INDEX_UNSET
                }
            }
        }
    }

    private fun matchesActiveCurrentItem(trackId: String?, videoId: String?): Boolean {
        val currentMediaId = activeCurrentMediaId
        val currentVideoId = activeCurrentVideoId
        if (!trackId.isNullOrBlank() && currentMediaId != null && trackId == currentMediaId) {
            return true
        }
        if (!videoId.isNullOrBlank()) {
            if (currentVideoId != null && videoId == currentVideoId) return true
            if (currentMediaId != null && Track.youtubeId(videoId) == currentMediaId) return true
        }
        return false
    }

    /**
     * Si una pista falla definitivamente tras agotar sus reintentos, salta automáticamente a la
     * siguiente pista sin mostrar errores (solo log), únicamente si existe siguiente pista
     * distinta, hay conexión a internet, el usuario no ha pausado y no se superó el límite de
     * saltos consecutivos.
     */
    private fun handleUnavailableTrackNoSkip(player: ExoPlayer, failedTrack: Track) {
        val diagnostic = playbackCache.getStreamDiagnostic(failedTrack.id, failedTrack.videoId)
            ?: UNAVAILABLE_TRACK_MESSAGE
        val elapsedMs = playbackCache.consumePlayAttemptElapsedMs(failedTrack.id)
        Log.e(
            "ZuneStreamDiag",
            "FAILED [${failedTrack.title}] id=${failedTrack.id} vid=${failedTrack.videoId ?: "-"} total=${elapsedMs ?: -1}ms reason=$diagnostic"
        )
        Log.e(SERVICE_LOG_TAG, "No se pudo cargar (${failedTrack.title}): $diagnostic")
        ZuneDiagnosticLog.recordPlaybackError(failedTrack.title, diagnostic)
        if (isServiceDestroyed) {
            player.playWhenReady = false
            player.stop()
            return
        }

        val currentIndex = player.currentMediaItemIndex
        val nextIndex = player.nextMediaItemIndex
        val hasNext = currentIndex != C.INDEX_UNSET &&
            player.hasNextMediaItem() &&
            nextIndex != C.INDEX_UNSET &&
            nextIndex != currentIndex
        val hasInternet = queryNetworkOnlineNow()
        isNetworkOnline = hasInternet
        val notPaused = player.playWhenReady
        val didNotStart = !currentTrackHasStartedPlayback && player.currentPosition < TRACK_START_THRESHOLD_MS

        if (!hasInternet && failedTrack.isRemote) {
            val savedPosMs = player.currentPosition.coerceAtLeast(0L)
            pausedDueToNetwork = true
            pausedDueToNetworkMediaId = player.currentMediaItem?.mediaId
            pausedNetworkPositionMs = savedPosMs
            isInternalNetworkPause = true
            player.playWhenReady = false
            return
        }

        if (hasNext && hasInternet && notPaused && didNotStart) {
            when (val decision = playbackCache.claimAutoSkip(failedTrack.id, currentIndex)) {
                is ZunePlaybackCache.AutoSkipDecision.Skip -> {
                    val nextTrack = runCatching { player.getMediaItemAt(nextIndex).toTrack() }.getOrNull()
                    Log.w(
                        "ZuneStreamDiag",
                        "AUTO_SKIP ${decision.skipNumber}/${decision.maxSkips} [${failedTrack.title}] -> [${nextTrack?.title ?: "?"}] reason=$diagnostic"
                    )
                    nextTrack?.id?.let { playbackCache.markPlayAttemptStart(it) }
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                    return
                }
                ZunePlaybackCache.AutoSkipDecision.AlreadyHandled -> {
                    Log.d(
                        "ZuneStreamDiag",
                        "AUTO_SKIP omitido (ya gestionado) [${failedTrack.title}]"
                    )
                    return
                }
                ZunePlaybackCache.AutoSkipDecision.LimitReached -> {
                    Log.w(
                        "ZuneStreamDiag",
                        "AUTO_SKIP detenido (límite ${ZunePlaybackCache.MAX_CONSECUTIVE_AUTO_SKIPS} saltos seguidos) [${failedTrack.title}] reason=$diagnostic"
                    )
                    player.playWhenReady = false
                    player.stop()
                    return
                }
            }
        }

        Log.w(
            "ZuneStreamDiag",
            "Sin auto-skip [${failedTrack.title}] (hasNext=$hasNext, online=$hasInternet, playWhenReady=$notPaused, didNotStart=$didNotStart)"
        )
        player.playWhenReady = false
        if (didNotStart) {
            player.stop()
        }
    }

    private fun queryNetworkOnlineNow(): Boolean {
        return runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onConnectivityChanged(queryNetworkOnlineNow())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val online = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                onConnectivityChanged(online)
            }

            override fun onLost(network: Network) {
                onConnectivityChanged(queryNetworkOnlineNow())
            }
        }
        networkCallback = callback
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
        }.onFailure { err ->
            Log.w(SERVICE_LOG_TAG, "No se pudo registrar NetworkCallback: ${err.message}")
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
    }

    private fun onConnectivityChanged(online: Boolean) {
        val wasOnline = isNetworkOnline
        isNetworkOnline = online
        if (!online) {
            serviceScope.launch {
                val player = exoPlayer ?: return@launch
                if (player.isPlaying) {
                    startOfflineBufferWatcher()
                }
            }
        } else if (!wasOnline) {
            serviceScope.launch {
                handleNetworkRestored()
            }
        }
    }

    /**
     * Requisito 7 y 8: al recuperar la red descarta enlaces, cabeceras y `visitorData` antiguos.
     * - Si la canción anterior terminó offline esperando la siguiente (y no hubo pausa manual),
     *   inicia la siguiente.
     * - Si la canción actual quedó pausada por corte de red, reanuda su descarga desde el byte
     *   donde quedó **sin** reanudar reproducción hasta que el usuario pulse play.
     */
    private fun handleNetworkRestored() {
        if (isServiceDestroyed) return
        networkResumeJob?.cancel()
        networkResumeJob = serviceScope.launch {
            playbackCache.clearAllStreams()
            youTubeMusicClient.invalidateVisitorDataAndAllHeaders()
            recentFailedResolutionAtMs.clear()
            recentForceRefreshAtMs.clear()
            expiredStreamRetryCounts.clear()
            lastPrefetchedNextIndex = C.INDEX_UNSET

            val prefs = preferencesDataStore.preferencesFlow.first()
            if (prefs.isOfflineMode) return@launch
            val player = exoPlayer ?: return@launch

            if (waitingForNetworkNextTrack && !userManuallyPaused) {
                val targetIdx = waitingForNetworkIndex
                val targetMediaId = waitingForNetworkMediaId
                waitingForNetworkNextTrack = false
                waitingForNetworkMediaId = null
                waitingForNetworkIndex = C.INDEX_UNSET
                if (targetIdx in 0 until player.mediaItemCount &&
                    (targetMediaId == null || player.getMediaItemAt(targetIdx).mediaId == targetMediaId)
                ) {
                    player.seekTo(targetIdx, 0L)
                    player.prepare()
                    player.play()
                    return@launch
                }
            }

            val currentItem = player.currentMediaItem
            val currentVid = resolveTempCacheKey(currentItem)
            if (!currentVid.isNullOrBlank()) {
                when {
                    tempAudioCache.hasIncompleteEntry(currentVid) -> {
                        // Continúa descargando desde donde quedó con enlace fresco (NO auto-reanuda reproducción)
                        resumeIncompleteTempDownloadIfNeeded(player, currentVid)
                    }
                    tempAudioCache.isTrackComplete(currentVid) || isMediaItemPlayableOffline(currentItem) -> {
                        preloadNextTrackTempIfNeeded(player)
                    }
                }
            } else if (isMediaItemPlayableOffline(currentItem)) {
                preloadNextTrackTempIfNeeded(player)
            }
        }
    }

    private fun resumeIncompleteTempDownloadIfNeeded(player: ExoPlayer, videoId: String) {
        if (!isNetworkOnline || isServiceDestroyed) return
        val existing = tempAudioCache.getEntry(videoId) ?: return
        tempAudioCache.ensureDownloadStarted(
            key = videoId,
            qualityPreset = existing.qualityPreset,
            forceFreshStream = true,
            isCurrentSlot = (resolveTempCacheKey(player.currentMediaItem) == videoId)
        )
    }

    private fun onTempDownloadCompleted(key: String) {
        if (isServiceDestroyed) return
        serviceScope.launch {
            val player = exoPlayer ?: return@launch
            if (!isNetworkOnline) return@launch
            val currentKey = resolveTempCacheKey(player.currentMediaItem)
            if (currentKey == key) {
                preloadNextTrackTempIfNeeded(player)
            }
        }
    }

    private fun onTempDownloadInterruptedByNetwork(key: String, error: Throwable?) {
        if (isServiceDestroyed) return
        val onlineNow = queryNetworkOnlineNow()
        isNetworkOnline = onlineNow
        serviceScope.launch {
            val player = exoPlayer ?: return@launch
            val currentKey = resolveTempCacheKey(player.currentMediaItem)
            if (currentKey == key) {
                if (player.isPlaying) {
                    startOfflineBufferWatcher()
                } else if (player.playWhenReady) {
                    val savedPosMs = player.currentPosition.coerceAtLeast(0L)
                    pausedDueToNetwork = true
                    pausedDueToNetworkMediaId = player.currentMediaItem?.mediaId
                    pausedNetworkPositionMs = savedPosMs
                    isInternalNetworkPause = true
                    player.playWhenReady = false
                    Log.w(
                        SERVICE_LOG_TAG,
                        "Pausa por corte en descarga temporal [$key] pos=${savedPosMs}ms: ${error?.message}"
                    )
                }
            }
        }
    }

    private fun updatePlayerBufferSnapshot(player: ExoPlayer?) {
        if (player == null) {
            lastBufferedPositionMs = 0L
            lastPlaybackPositionMs = 0L
            lastBufferedMediaId = null
            return
        }
        lastBufferedMediaId = player.currentMediaItem?.mediaId
        lastPlaybackPositionMs = player.currentPosition.coerceAtLeast(0L)
        lastBufferedPositionMs = player.bufferedPosition.coerceAtLeast(lastPlaybackPositionMs)
    }

    private fun isPlaybackStarvedForTempKey(key: String): Boolean {
        val currentVid = activeCurrentVideoId
        if (currentVid != null && currentVid != key) return true
        val aheadMs = (lastBufferedPositionMs - lastPlaybackPositionMs).coerceAtLeast(0L)
        return aheadMs <= OFFLINE_STARVED_MARGIN_MS
    }

    private fun startOfflineBufferWatcher() {
        offlineBufferWatchJob?.cancel()
        offlineBufferWatchJob = serviceScope.launch {
            while (isActive && !isNetworkOnline && !isServiceDestroyed) {
                val player = exoPlayer ?: break
                updatePlayerBufferSnapshot(player)
                val currentItem = player.currentMediaItem
                val track = currentItem?.toTrack()
                val currentKey = resolveTempCacheKey(currentItem)
                val isCompleteOffline = isMediaItemPlayableOffline(currentItem) ||
                    (!currentKey.isNullOrBlank() && tempAudioCache.isTrackComplete(currentKey))
                if (track == null || !track.isRemote || isCompleteOffline) {
                    break
                }
                if (!player.playWhenReady) {
                    break
                }
                val aheadMs = (lastBufferedPositionMs - lastPlaybackPositionMs).coerceAtLeast(0L)
                if (aheadMs <= OFFLINE_STARVED_MARGIN_MS &&
                    (!player.isPlaying || player.playbackState == Player.STATE_BUFFERING)
                ) {
                    val savedPosMs = player.currentPosition.coerceAtLeast(0L)
                    pausedDueToNetwork = true
                    pausedDueToNetworkMediaId = currentItem.mediaId
                    pausedNetworkPositionMs = savedPosMs
                    isInternalNetworkPause = true
                    player.playWhenReady = false
                    Log.w(
                        SERVICE_LOG_TAG,
                        "Reproducción pausada al agotar bytes temporales offline [${track.title}] pos=${savedPosMs}ms"
                    )
                    break
                }
                delay(OFFLINE_BUFFER_WATCH_INTERVAL_MS)
            }
        }
    }

    private fun resolveTempCacheKey(item: MediaItem?): String? {
        if (item == null) return null
        if (ZuneStreamUri.isPodcastVideoUri(item.localConfiguration?.uri)) return null
        val track = item.toTrack()
        if (!track.isRemote) return null
        return track.videoId?.takeIf { it.isNotBlank() }
            ?: ZuneStreamUri.extractVideoId(item.localConfiguration?.uri)
            ?: playbackCache.getMappedYouTubeVideoId(track.id)
            ?: playbackCache.getMappedYouTubeVideoIdBySignature(track.title, track.artist)
    }

    private fun isMediaItemPlayableOffline(item: MediaItem?): Boolean {
        if (item == null) return false
        val uri = item.localConfiguration?.uri
        val scheme = uri?.scheme?.lowercase(Locale.ROOT).orEmpty()
        if (scheme == "file" || scheme == "content" || scheme == "android.resource") {
            return true
        }
        val track = item.toTrack()
        if (!track.isRemote) return true
        val key = resolveTempCacheKey(item) ?: return false
        return tempAudioCache.isTrackComplete(key)
    }

    private fun syncTempCacheSlots(player: ExoPlayer) {
        val currentKey = resolveTempCacheKey(player.currentMediaItem)
        val nextIndex = player.nextMediaItemIndex
        val nextKey = if (nextIndex in 0 until player.mediaItemCount && nextIndex != player.currentMediaItemIndex) {
            resolveTempCacheKey(player.getMediaItemAt(nextIndex))
        } else {
            null
        }
        tempAudioCache.retainOnly(currentKey, nextKey)
    }

    /**
     * Requisito 2: cuando la canción actual está completa, descarga completa la siguiente de la
     * cola en la calidad configurada (igual en Wi-Fi o datos móviles).
     */
    private fun preloadNextTrackTempIfNeeded(player: ExoPlayer) {
        if (isServiceDestroyed || !isNetworkOnline) return
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex !in 0 until player.mediaItemCount) return
        if (nextIndex == player.currentMediaItemIndex) return

        if (player.currentMediaItem?.toTrack()?.isPodcastEpisode == true) return

        val nextItem = player.getMediaItemAt(nextIndex)
        val nextTrack = nextItem.toTrack()
        if (!nextTrack.isRemote || nextTrack.isPodcastEpisode) return

        val existingNextKey = resolveTempCacheKey(nextItem)
        if (!existingNextKey.isNullOrBlank() && tempAudioCache.isTrackComplete(existingNextKey)) {
            return
        }
        val existingEntry = existingNextKey?.let { tempAudioCache.getEntry(it) }
        if (existingEntry != null && existingEntry.isDownloading) {
            return
        }

        tempPreloadNextJob?.cancel()
        tempPreloadNextJob = serviceScope.launch {
            val prefs = preferencesDataStore.preferencesFlow.first()
            if (prefs.isOfflineMode || !isNetworkOnline || isServiceDestroyed) return@launch
            if (exoPlayer !== player || player.nextMediaItemIndex != nextIndex) return@launch

            val currentKey = resolveTempCacheKey(player.currentMediaItem)
            val resolvedNextKey = existingNextKey ?: withContext(Dispatchers.IO) {
                repository.resolveStreamForPlayback(
                    track = nextTrack,
                    preferOpus = prefs.preferOpusAudio,
                    qualityPreset = prefs.audioQuality,
                    allowOnlineResolution = true,
                    isPrioritySelection = false
                ).getOrNull()?.let { (enrichedTrack, stream) ->
                    if (stream.streamUrl.isNotBlank() && !TrackMediaMapper.isBlockedPreviewAudioUrl(stream.streamUrl)) {
                        if (nextTrack.isLegacyCatalog || nextTrack.isSpotifyCatalog) {
                            playbackCache.putMappedYouTubeVideoId(
                                catalogTrackId = nextTrack.id,
                                videoId = stream.videoId,
                                title = nextTrack.title,
                                artist = nextTrack.artist
                            )
                        }
                        playbackCache.putStream(stream)
                        if (nextTrack.isSpotifyCatalog) {
                            applyResolvedTrackMetadataInPlace(enrichedTrack)
                        }
                        stream.videoId
                    } else {
                        null
                    }
                }
            } ?: return@launch

            if (!isActive || isServiceDestroyed || !isNetworkOnline) return@launch
            if (exoPlayer !== player || player.nextMediaItemIndex != nextIndex) return@launch
            if (tempAudioCache.isTrackComplete(resolvedNextKey)) return@launch

            tempAudioCache.retainOnly(currentKey, resolvedNextKey)
            tempAudioCache.ensureDownloadStarted(
                key = resolvedNextKey,
                qualityPreset = prefs.audioQuality,
                isCurrentSlot = false
            )
        }
    }

    /**
     * Detecta si un [PlaybackException] de ExoPlayer corresponde a un enlace de stream expirado
     * (HTTP `403 Forbidden` o `410 Gone`), recorriendo toda la cadena de causas.
     */
    private fun isExpiredStreamHttpError(error: PlaybackException): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 8) {
            if (current is HttpDataSource.InvalidResponseCodeException) {
                return current.responseCode == HTTP_FORBIDDEN || current.responseCode == HTTP_GONE
            }
            current = current.cause
            depth++
        }
        if (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) {
            val msg = error.message.orEmpty()
            return "403" in msg || "410" in msg
        }
        return false
    }

    private fun isRecoverableRemoteStreamError(error: PlaybackException): Boolean {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> true
            else -> false
        }
    }

    /**
     * Renueva silenciosamente una URL expirada o incompatible de YouTube Music solicitando un
     * enlace fresco en [YouTubeMusicClient] (alternando OPUS <-> M4A si es necesario), actualiza
     * el [MediaItem] en la cola, restaura la posición exacta y reanuda la reproducción automáticamente.
     */
    private fun renewExpiredStreamAndResume(
        player: ExoPlayer,
        mediaItemIndex: Int,
        track: Track,
        videoId: String,
        savedPositionMs: Long,
        switchCodecPreference: Boolean = false,
        preferAlternativeUpload: Boolean = false
    ) {
        streamRenewalJob?.cancel()
        streamRenewalJob = serviceScope.launch {
            val prefs = preferencesDataStore.preferencesFlow.first()
            if (prefs.isOfflineMode) {
                exoPlayer?.takeIf { it === player }?.let { active ->
                    active.playWhenReady = false
                    active.stop()
                }
                return@launch
            }

            recentForceRefreshAtMs[videoId] = SystemClock.elapsedRealtime()
            val prevDiagnostic = playbackCache.getStreamDiagnostic(track.id, videoId).orEmpty()
            val failedRecently = recentFailedResolutionAtMs[videoId]?.let { failedAt ->
                (SystemClock.elapsedRealtime() - failedAt) < FAILED_RESOLUTION_COOLDOWN_MS
            } == true
            val isUnavailableTrack = prevDiagnostic.contains("unavailable", ignoreCase = true) ||
                prevDiagnostic.contains("unplayable", ignoreCase = true) ||
                prevDiagnostic.contains("no disponible", ignoreCase = true)
            val shouldSearchAlternative = preferAlternativeUpload &&
                (failedRecently || isUnavailableTrack) &&
                track.title.isNotBlank() &&
                track.artist.isNotBlank()

            val resolvedPair: Pair<Track, ResolvedAudioStream>? = withContext(Dispatchers.IO) {
                if (shouldSearchAlternative) {
                    repository.resolveAlternativeOfficialStream(
                        track = track,
                        failedVideoId = videoId,
                        preferOpus = prefs.preferOpusAudio,
                        qualityPreset = prefs.audioQuality
                    ).onFailure { err ->
                        if (err is CancellationException) throw err
                    }.getOrNull()
                } else if (preferAlternativeUpload && failedRecently && isUnavailableTrack) {
                    null
                } else {
                    youTubeMusicClient.refreshExpiredAudioStream(
                        videoIdOrUrl = videoId,
                        preferOpus = prefs.preferOpusAudio,
                        forceAlternateFormat = switchCodecPreference,
                        qualityPreset = prefs.audioQuality
                    ).onFailure { err ->
                        if (err is CancellationException) throw err
                    }.getOrNull()?.let { stream ->
                        track.copy(
                            videoId = stream.videoId,
                            streamUrl = stream.streamUrl,
                            mimeType = stream.mimeType,
                            audioFormat = stream.audioFormat,
                            bitrateKbps = stream.bitrateKbps,
                            durationMs = if (track.durationMs > 0L) track.durationMs else stream.durationMs
                        ) to stream
                    }
                }
            }

            val freshStream = resolvedPair?.second
            if (freshStream == null || freshStream.streamUrl.isBlank()) {
                playbackCache.invalidateStream(videoId)
                youTubeMusicClient.clearCachedHeaders(videoId)
                recentFailedResolutionAtMs[videoId] = SystemClock.elapsedRealtime()
                exoPlayer?.takeIf { it === player }?.let { active ->
                    handleUnavailableTrackNoSkip(active, track)
                }
                return@launch
            }
            val resolvedTrack = resolvedPair.first
            val resolvedVideoId = freshStream.videoId.ifBlank { videoId }
            if (resolvedVideoId == videoId) {
                recentFailedResolutionAtMs.remove(videoId)
            } else {
                recentFailedResolutionAtMs.remove(resolvedVideoId)
                playbackCache.clearStreamDiagnostic(track.id, videoId, resolvedVideoId)
            }
            playbackCache.putStream(freshStream)
            if (freshStream.sponsorSegments.isNotEmpty()) {
                activeSponsorSegmentsByVideoId[resolvedVideoId] = freshStream.sponsorSegments
            }

            val activePlayer = exoPlayer ?: return@launch
            if (activePlayer !== player || mediaItemIndex !in 0 until activePlayer.mediaItemCount) {
                return@launch
            }
            val currentItemVideoId = activePlayer.getMediaItemAt(mediaItemIndex).toTrack().videoId
            if (currentItemVideoId != videoId) {
                return@launch
            }

            val refreshedTrack = resolvedTrack.copy(
                videoId = resolvedVideoId,
                streamUrl = freshStream.streamUrl,
                mimeType = freshStream.mimeType,
                audioFormat = freshStream.audioFormat,
                bitrateKbps = freshStream.bitrateKbps,
                durationMs = if (track.durationMs > 0L) track.durationMs else freshStream.durationMs
            )
            val updatedItem = refreshedTrack.toMediaItem(
                resolvedUri = freshStream.streamUrl,
                resolvedMimeType = freshStream.mimeType
            )

            activePlayer.replaceMediaItem(mediaItemIndex, updatedItem)
            activePlayer.seekTo(mediaItemIndex, savedPositionMs)
            activePlayer.volume = 1.0f
            activePlayer.prepare()
            activePlayer.play()

            prepareSponsorBlockForCurrentItem(activePlayer, force = true)
        }
    }

    /**
     * Consulta silenciosamente SponsorBlock en segundo plano para el `videoId` activo sin retrasar
     * el inicio de la reproducción, y programa los saltos exactos en [ExoPlayer] mediante
     * `createMessage` + respaldo de monitoreo de posición.
     */
    private fun prepareSponsorBlockForCurrentItem(player: ExoPlayer, force: Boolean = false) {
        val currentItem = player.currentMediaItem ?: run {
            sponsorFetchJob?.cancel()
            cancelScheduledSponsorMessages()
            activeSponsorMediaId = null
            activeSponsorVideoId = null
            return
        }
        val mediaItemIndex = player.currentMediaItemIndex
        val mediaId = currentItem.mediaId
        val track = currentItem.toTrack()
        val videoId = track.videoId
        if (!track.isRemote || videoId.isNullOrBlank() || mediaItemIndex == C.INDEX_UNSET) {
            sponsorFetchJob?.cancel()
            cancelScheduledSponsorMessages()
            activeSponsorMediaId = null
            activeSponsorVideoId = null
            return
        }

        if (!force &&
            activeSponsorMediaId == mediaId &&
            activeSponsorVideoId == videoId &&
            (sponsorFetchJob?.isActive == true ||
                scheduledSponsorMessages.isNotEmpty() ||
                activeSponsorSegmentsByVideoId.containsKey(videoId))
        ) {
            return
        }

        sponsorFetchJob?.cancel()
        cancelScheduledSponsorMessages()
        activeSponsorMediaId = mediaId
        activeSponsorVideoId = videoId
        sponsorFetchJob = serviceScope.launch {
            val prefs = preferencesDataStore.preferencesFlow.first()
            if (!prefs.skipSponsorSegments) return@launch

            val cachedSegments = activeSponsorSegmentsByVideoId[videoId]
                ?: playbackCache.getValidStream(videoId)?.sponsorSegments?.takeIf { it.isNotEmpty() }
                ?: youTubeMusicClient.getCachedSponsorSegments(videoId)

            val segments = cachedSegments ?: if (!prefs.isOfflineMode) {
                withContext(Dispatchers.IO) {
                    youTubeMusicClient.fetchSponsorSegments(videoId)
                }
            } else {
                emptyList()
            }

            if (segments.isEmpty()) return@launch
            activeSponsorSegmentsByVideoId[videoId] = segments

            // Verificar que el reproductor sigue en la misma pista antes de programar mensajes
            val currentPlayer = exoPlayer ?: return@launch
            val currentVideoId = currentPlayer.currentMediaItem?.toTrack()?.videoId
            val currentIdx = currentPlayer.currentMediaItemIndex
            if (currentVideoId != videoId || currentIdx == C.INDEX_UNSET) return@launch

            scheduleSponsorSkipMessages(
                player = currentPlayer,
                mediaItemIndex = currentIdx,
                videoId = videoId,
                segments = segments
            )
            checkAndSkipActiveSegment(currentPlayer)
        }
    }

    /**
     * Programa un [PlayerMessage] exacto por cada segmento no musical de SponsorBlock en [ExoPlayer].
     * Al alcanzar `segment.startMs`, salta automáticamente a `segment.endMs` (o a la siguiente pista
     * si se trata de un `outro` al final del tema).
     */
    private fun scheduleSponsorSkipMessages(
        player: ExoPlayer,
        mediaItemIndex: Int,
        videoId: String,
        segments: List<SponsorSegment>
    ) {
        cancelScheduledSponsorMessages()
        for (segment in segments) {
            val triggerPosMs = segment.startMs.coerceAtLeast(0L)
            val message = player.createMessage { _, payload ->
                val targetSegment = payload as? SponsorSegment ?: return@createMessage
                val activePlayer = exoPlayer ?: return@createMessage
                val activeId = activePlayer.currentMediaItem?.toTrack()?.videoId
                if (activeId == videoId) {
                    skipSponsorSegmentIfNeeded(activePlayer, videoId, targetSegment)
                }
            }
                .setLooper(Looper.getMainLooper())
                .setPosition(mediaItemIndex, triggerPosMs)
                .setDeleteAfterDelivery(false)
                .setPayload(segment)
                .send()
            scheduledSponsorMessages.add(message)
        }
    }

    private fun cancelScheduledSponsorMessages() {
        scheduledSponsorMessages.forEach { message ->
            runCatching { message.cancel() }
        }
        scheduledSponsorMessages.clear()
    }

    /**
     * Comprueba si la posición actual cayó dentro de un segmento no musical (por ejemplo, un `intro`
     * en `0 ms` o un salto manual del usuario con la barra de progreso) y salta al final del segmento.
     */
    private fun checkAndSkipActiveSegment(player: ExoPlayer) {
        if (!skipSponsorSegmentsEnabled) return
        val videoId = player.currentMediaItem?.toTrack()?.videoId ?: return
        val segments = activeSponsorSegmentsByVideoId[videoId]
            ?: playbackCache.getValidStream(videoId)?.sponsorSegments
            ?: youTubeMusicClient.getCachedSponsorSegments(videoId)
            ?: return

        if (segments.isEmpty()) return
        val pos = player.currentPosition
        val hit = segments.firstOrNull { segment ->
            pos >= segment.startMs && pos < (segment.endMs - SEGMENT_END_MARGIN_MS)
        }
        if (hit != null) {
            skipSponsorSegmentIfNeeded(player, videoId, hit)
        }
    }

    private fun skipSponsorSegmentIfNeeded(
        player: ExoPlayer,
        videoId: String,
        segment: SponsorSegment
    ) {
        if (!skipSponsorSegmentsEnabled) return
        val now = SystemClock.elapsedRealtime()
        val key = "$videoId:${segment.startMs}:${segment.endMs}"
        if (lastSkippedSegmentKey == key && (now - lastSkipElapsedMs) < SKIP_COOLDOWN_MS) {
            return
        }

        val currentPos = player.currentPosition
        if (currentPos >= segment.endMs - SEGMENT_END_MARGIN_MS) {
            return
        }

        lastSkippedSegmentKey = key
        lastSkipElapsedMs = now

        val durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        if (durationMs > 0L && segment.endMs >= durationMs - OUTRO_END_TOLERANCE_MS) {
            if (player.repeatMode == Player.REPEAT_MODE_ONE || !player.hasNextMediaItem()) {
                player.seekTo(durationMs)
            } else {
                player.seekToNextMediaItem()
            }
        } else {
            player.seekTo(segment.endMs)
        }
    }

    private fun startSponsorSkipWatcher() {
        sponsorWatcherJob?.cancel()
        sponsorWatcherJob = serviceScope.launch {
            while (isActive) {
                val player = exoPlayer
                if (player == null || !player.isPlaying) break

                if (skipSponsorSegmentsEnabled) {
                    checkAndSkipActiveSegment(player)
                }
                delay(SPONSOR_WATCHER_INTERVAL_MS)
            }
        }
    }

    /**
     * Prepara los [MediaItem] para ExoPlayer asegurando que cada pista online cuente con su URI
     * dinámico `zune-ytm://<videoId>` (o archivo local si existe descarga offline) y pre-resuelve
     * en caché la pista prioritaria mediante **InnerTubeX** para arranque inmediato sin cortes.
     */
    private suspend fun resolvePlayableMediaItems(
        items: List<MediaItem>,
        priorityIndex: Int = 0,
        isCastTargetOverride: Boolean? = null,
        appendToCastMasterQueue: Boolean = false
    ): MutableList<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val isCastTarget = isCastTargetOverride ?: (activePlayer === castPlayer && castPlayer != null)
        val preferOpus = if (isCastTarget) false else prefs.preferOpusAudio

        if (isCastTarget) {
            if (appendToCastMasterQueue) {
                val baseMasterSize: Int
                val currentMasterIdx: Int
                val windowCopy: Set<Int>
                synchronized(castQueueLock) {
                    baseMasterSize = castMasterQueue.size
                    castMasterQueue = castMasterQueue + items
                    currentMasterIdx = castCurrentMasterIndex
                    windowCopy = castWindowMasterIndices.toSet()
                }
                val addedForWindow = mutableListOf<MediaItem>()
                items.forEachIndexed { offset, item ->
                    val masterIdx = baseMasterSize + offset
                    if (masterIdx in currentMasterIdx..(currentMasterIdx + CAST_FORWARD_WINDOW_COUNT) &&
                        masterIdx !in windowCopy
                    ) {
                        val resolved = resolveSingleCastMediaItem(
                            item = item,
                            isPriority = masterIdx == currentMasterIdx,
                            prefs = prefs
                        )
                        if (resolved != null) {
                            synchronized(castQueueLock) {
                                if (masterIdx !in castWindowMasterIndices) {
                                    castWindowMasterIndices.add(masterIdx)
                                    addedForWindow += resolved
                                }
                            }
                        }
                    }
                }
                return addedForWindow
            }

            castWindowFillJob?.cancel()
            val safeStart = priorityIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
            val resolvedQueue = resolveCastMediaItems(sourceItems = items, priorityIndex = safeStart)
            synchronized(castQueueLock) {
                castMasterQueue = items
                castCurrentMasterIndex = safeStart
                castWindowMasterIndices.clear()
                castWindowMasterIndices.addAll(resolvedQueue.windowMasterIndices)
            }
            return resolvedQueue.items.toMutableList()
        }

        return items.mapIndexedNotNull { index, item ->
            val track = item.toTrack()
            val mappedVideoId = track.videoId?.takeIf { it.isNotBlank() }
                ?: playbackCache.getMappedYouTubeVideoId(track.id)
                ?: playbackCache.getMappedYouTubeVideoIdBySignature(track.title, track.artist)
            val effectiveTrack = if (mappedVideoId != null && track.videoId.isNullOrBlank()) {
                track.copy(videoId = mappedVideoId)
            } else {
                track
            }
            val existingUri = item.localConfiguration?.uri?.toString().orEmpty()
                .takeUnless { TrackMediaMapper.isBlockedPreviewAudioUrl(it) }
                .orEmpty()
            val isAlreadyLocalFile = effectiveTrack.isLocal && existingUri.isNotBlank()
            val isUnresolvedRemote = effectiveTrack.isRemote && effectiveTrack.videoId.isNullOrBlank()

            if (isAlreadyLocalFile) {
                item
            } else if (effectiveTrack.isLocal && effectiveTrack.mediaUri.isNotBlank()) {
                effectiveTrack.toMediaItem(resolvedUri = effectiveTrack.mediaUri)
            } else if (!effectiveTrack.videoId.isNullOrBlank() || isUnresolvedRemote) {
                val cached = effectiveTrack.videoId?.let { playbackCache.getValidStream(it) }
                if (cached != null) {
                    effectiveTrack.copy(
                        streamUrl = cached.streamUrl,
                        mimeType = cached.mimeType,
                        audioFormat = cached.audioFormat,
                        bitrateKbps = cached.bitrateKbps
                    ).toMediaItem(
                        resolvedUri = cached.streamUrl,
                        resolvedMimeType = cached.mimeType
                    )
                } else if (index == priorityIndex) {
                    val startNs = System.nanoTime()
                    var failureReason: String? = null
                    val primaryResolved = withTimeoutOrNull(BLOCKING_STREAM_RESOLUTION_TIMEOUT_MS) {
                        repository.resolveStreamForPlayback(
                            track = effectiveTrack,
                            preferOpus = preferOpus,
                            qualityPreset = prefs.audioQuality,
                            allowOnlineResolution = !prefs.isOfflineMode
                        )
                    }
                    val finalPair = primaryResolved
                        ?.onFailure { err ->
                            if (err is CancellationException) throw err
                            failureReason = YouTubeMusicClient.summarizeStreamError(err)
                        }
                        ?.getOrNull()
                        ?.takeIf { (_, stream) ->
                            stream.streamUrl.isNotBlank() && !TrackMediaMapper.isBlockedPreviewAudioUrl(stream.streamUrl)
                        }
                    if (finalPair == null) {
                        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                        val diag = "${failureReason ?: "timeout ${BLOCKING_STREAM_RESOLUTION_TIMEOUT_MS}ms"} (${elapsedMs}ms)"
                        playbackCache.recordStreamDiagnostic(effectiveTrack.id, diag)
                        effectiveTrack.videoId?.takeIf { it.isNotBlank() }?.let { vid ->
                            playbackCache.recordStreamDiagnostic(vid, diag)
                        }
                        Log.e(SERVICE_LOG_TAG, "Fallo resolución prioritaria [${effectiveTrack.title}]: $diag")
                        val now = SystemClock.elapsedRealtime()
                        recentFailedResolutionAtMs[effectiveTrack.id] = now
                        effectiveTrack.videoId?.takeIf { it.isNotBlank() }?.let { vid ->
                            recentFailedResolutionAtMs[vid] = now
                            playbackCache.invalidateStream(vid)
                            youTubeMusicClient.clearCachedHeaders(vid)
                        }
                        effectiveTrack.toMediaItem()
                    } else {
                        val (enrichedTrack, stream) = finalPair
                        recentFailedResolutionAtMs.remove(effectiveTrack.id)
                        recentFailedResolutionAtMs.remove(stream.videoId)
                        playbackCache.clearStreamDiagnostic(effectiveTrack.id, stream.videoId)
                        if ((effectiveTrack.isLegacyCatalog || effectiveTrack.isSpotifyCatalog) &&
                            !stream.streamUrl.startsWith("file://") &&
                            !stream.streamUrl.startsWith("content://")
                        ) {
                            playbackCache.putMappedYouTubeVideoId(
                                catalogTrackId = effectiveTrack.id,
                                videoId = stream.videoId,
                                title = effectiveTrack.title,
                                artist = effectiveTrack.artist
                            )
                        }
                        playbackCache.putStream(stream)
                        if (stream.sponsorSegments.isNotEmpty()) {
                            activeSponsorSegmentsByVideoId[stream.videoId] = stream.sponsorSegments
                        }
                        enrichedTrack.toMediaItem(
                            resolvedUri = stream.streamUrl,
                            resolvedMimeType = stream.mimeType
                        )
                    }
                } else {
                    // Las demás pistas de la cola se resuelven dinámicamente al pre-cargarlas en ExoPlayer
                    effectiveTrack.toMediaItem()
                }
            } else {
                item
            }
        }.toMutableList()
    }

    private fun applyResolvedTrackMetadataInPlace(resolvedTrack: Track) {
        if (isServiceDestroyed) return
        serviceScope.launch(Dispatchers.Main.immediate) {
            if (isServiceDestroyed) return@launch
            val activePlayer = mediaLibrarySession?.player ?: return@launch
            applyTrackMetadataUpdate(
                player = activePlayer,
                trackId = resolvedTrack.id,
                newTitle = resolvedTrack.title.trim(),
                newArtist = resolvedTrack.artist.trim(),
                newAlbum = resolvedTrack.album.trim(),
                newArtworkUri = resolvedTrack.artworkUri?.trim()?.takeIf { it.isNotBlank() },
                newVideoId = resolvedTrack.videoId?.trim()?.takeIf { it.isNotBlank() },
                newDurationMs = resolvedTrack.durationMs
            )
        }
    }

    private fun applyTrackMetadataUpdate(
        player: Player,
        trackId: String,
        newTitle: String,
        newArtist: String,
        newAlbum: String,
        newArtworkUri: String?,
        newVideoId: String?,
        newDurationMs: Long
    ) {
        for (index in 0 until player.mediaItemCount) {
            val existing = player.getMediaItemAt(index)
            val existingTrackId = existing.mediaMetadata.extras
                ?.getString(TrackMediaMapper.EXTRA_TRACK_ID)
                ?: existing.mediaId
            if (existingTrackId != trackId) continue
            val currentMeta = existing.mediaMetadata
            val resolvedTitle = newTitle.ifBlank { currentMeta.title?.toString().orEmpty() }
            val resolvedArtist = newArtist.ifBlank { currentMeta.artist?.toString().orEmpty() }
            val resolvedAlbum = newAlbum.ifBlank { currentMeta.albumTitle?.toString().orEmpty() }
            val resolvedArtwork = newArtworkUri?.let { Uri.parse(it) } ?: currentMeta.artworkUri
            val updatedExtras = Bundle(currentMeta.extras ?: Bundle.EMPTY).apply {
                if (!newArtworkUri.isNullOrBlank()) {
                    putString(TrackMediaMapper.EXTRA_ARTWORK_URI, newArtworkUri)
                }
                if (!newVideoId.isNullOrBlank()) {
                    putString(TrackMediaMapper.EXTRA_VIDEO_ID, newVideoId)
                }
                if (newDurationMs > 0L) {
                    putLong(TrackMediaMapper.EXTRA_DURATION_MS, newDurationMs)
                }
            }
            val changed = resolvedTitle != currentMeta.title?.toString().orEmpty() ||
                resolvedArtist != currentMeta.artist?.toString().orEmpty() ||
                resolvedAlbum != currentMeta.albumTitle?.toString().orEmpty() ||
                resolvedArtwork?.toString() != currentMeta.artworkUri?.toString() ||
                (newVideoId != null && newVideoId != currentMeta.extras?.getString(TrackMediaMapper.EXTRA_VIDEO_ID))
            if (!changed) continue
            val updatedMeta = currentMeta.buildUpon()
                .setTitle(resolvedTitle)
                .setArtist(resolvedArtist)
                .setAlbumTitle(resolvedAlbum)
                .setArtworkUri(resolvedArtwork)
                .setExtras(updatedExtras)
                .build()
            val updatedItem = existing.buildUpon()
                .setMediaMetadata(updatedMeta)
                .build()
            player.replaceMediaItem(index, updatedItem)
        }
    }

    private inner class ZuneLibrarySessionCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_SEARCH))
                .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT))
                .add(SessionCommand(COMMAND_TOGGLE_SHUFFLE, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_TOGGLE_FAVORITE, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_CYCLE_REPEAT, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_SET_AUDIO_OUTPUT_DEVICE, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_UPDATE_TRACK_METADATA, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_SET_PLAYBACK_SPEED, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_SET_SHUFFLE_ORDER, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_SET_PODCAST_VIDEO_MODE, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_SET_PODCAST_VIDEO_FOREGROUND, Bundle.EMPTY))
                .build()

            val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                .buildUpon()
                .add(Player.COMMAND_PLAY_PAUSE)
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .add(Player.COMMAND_SET_SHUFFLE_MODE)
                .add(Player.COMMAND_SET_REPEAT_MODE)
                .build()

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(playerCommands)
                .setCustomLayout(buildSessionCustomLayout())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            val player = activePlayer ?: exoPlayer
                ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE))

            return when (customCommand.customAction) {
                COMMAND_TOGGLE_FAVORITE -> serviceScope.asListenableFuture {
                    val currentItem = player.currentMediaItem
                    if (currentItem != null) {
                        val currentTrack = currentItem.toTrack()
                        val currentlyFav = if (hasObservedFavorites) {
                            currentTrack.id in favoriteTrackIds
                        } else {
                            currentTrack.isFavorite
                        }
                        val nextFav = !currentlyFav
                        // Actualizamos el estado optimista y persistimos en Room sin llamar a
                        // player.replaceMediaItem(...), evitando cortes o reinicios de audio.
                        favoriteTrackIds = if (nextFav) {
                            favoriteTrackIds + currentTrack.id
                        } else {
                            favoriteTrackIds - currentTrack.id
                        }
                        hasObservedFavorites = true
                        refreshSessionCustomLayout()
                        withContext(Dispatchers.IO) {
                            repository.setTrackFavorite(currentTrack, nextFav)
                        }
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    } else {
                        SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE)
                    }
                }

                COMMAND_TOGGLE_SHUFFLE -> {
                    player.shuffleModeEnabled = !player.shuffleModeEnabled
                    refreshSessionCustomLayout()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                COMMAND_CYCLE_REPEAT -> {
                    player.repeatMode = when (player.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                    refreshSessionCustomLayout()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                COMMAND_SET_AUDIO_OUTPUT_DEVICE -> {
                    val resetDefault = args.getBoolean(EXTRA_RESET_TO_DEFAULT, false)
                    val requestedId = if (resetDefault) {
                        null
                    } else {
                        args.getInt(EXTRA_AUDIO_DEVICE_ID, Int.MIN_VALUE)
                            .takeIf { it != Int.MIN_VALUE }
                    }
                    exoPlayer?.let { local ->
                        applyPreferredAudioDeviceToPlayer(local, requestedId)
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                COMMAND_UPDATE_TRACK_METADATA -> {
                    val trackId = args.getString(EXTRA_META_TRACK_ID)?.trim().orEmpty()
                    if (trackId.isNotEmpty()) {
                        applyTrackMetadataUpdate(
                            player = player,
                            trackId = trackId,
                            newTitle = args.getString(EXTRA_META_TITLE)?.trim().orEmpty(),
                            newArtist = args.getString(EXTRA_META_ARTIST)?.trim().orEmpty(),
                            newAlbum = args.getString(EXTRA_META_ALBUM)?.trim().orEmpty(),
                            newArtworkUri = args.getString(EXTRA_META_ARTWORK_URI)?.trim()?.takeIf { it.isNotBlank() },
                            newVideoId = args.getString(EXTRA_META_VIDEO_ID)?.trim()?.takeIf { it.isNotBlank() },
                            newDurationMs = args.getLong(EXTRA_META_DURATION_MS, 0L)
                        )
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                COMMAND_SET_PLAYBACK_SPEED -> {
                    val requestedSpeed = args.getFloat(EXTRA_PLAYBACK_SPEED, 1.0f)
                        .coerceIn(1.0f, 2.0f)
                    player.setPlaybackParameters(PlaybackParameters(requestedSpeed))
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                COMMAND_SET_SHUFFLE_ORDER -> {
                    val order = args.getIntArray(EXTRA_SHUFFLE_ORDER)
                    val local = exoPlayer
                    if (local != null && order != null) {
                        val count = local.mediaItemCount
                        val isValidPermutation = order.size == count &&
                            order.all { it in 0 until count } &&
                            order.distinct().size == count
                        if (isValidPermutation) {
                            local.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order, 0L))
                        }
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                COMMAND_SET_PODCAST_VIDEO_MODE -> {
                    val enabled = args.getBoolean(EXTRA_PODCAST_VIDEO_ENABLED, false)
                    setPodcastVideoMode(enabled)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                COMMAND_SET_PODCAST_VIDEO_FOREGROUND -> {
                    val isForeground = args.getBoolean(EXTRA_PODCAST_VIDEO_FOREGROUND, true)
                    isPodcastVideoInBackground = !isForeground
                    if (isForeground) {
                        val pm = getSystemService(PowerManager::class.java)
                        isPodcastVideoScreenOff = pm?.isInteractive == false
                    }
                    syncPodcastVideoRenderingState()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }

                else -> super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> = serviceScope.asListenableFuture {
            lastAutoBrowserPackage = browser.packageName
            val rootExtras = Bundle().apply {
                putBoolean(AUTO_EXTRA_CONTENT_STYLE_SUPPORTED, true)
                putBoolean(AUTO_EXTRA_SEARCH_SUPPORTED, true)
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
                putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
                putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
            }
            val rootItem = TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_ROOT,
                title = "Zune Music",
                subtitle = "Biblioteca híbrida y playlists",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                artworkUri = drawableResourceUri(R.drawable.ic_auto_tab_music),
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
            val responseParams = LibraryParams.Builder()
                .setExtras(rootExtras)
                .build()
            LibraryResult.ofItem(rootItem, responseParams)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = serviceScope.asListenableFuture {
            val targetPackage = browser.packageName
            lastAutoBrowserPackage = targetPackage
            val children: List<MediaItem> = when {
                parentId == NODE_ROOT || parentId == LEGACY_NODE_ROOT ->
                    buildRootTabNodes()
                parentId == NODE_QUEUE ->
                    buildActiveQueueItems(targetPackage)
                else -> withContext(Dispatchers.IO) {
                    when {
                        parentId == NODE_TAB_INICIO ->
                            buildInicioItems(targetPackage)
                        parentId == NODE_PLAYLISTS ->
                            buildMoodGenreTabItems(targetPackage)
                        parentId == LEGACY_NODE_PLAYLISTS ->
                            buildMyPlaylistsItems(targetPackage)
                        parentId == NODE_TAB_EXPLORAR ->
                            buildExplorarItems(targetPackage)
                        parentId == NODE_TAB_BIBLIOTECA ->
                            buildBibliotecaItems(targetPackage)
                        parentId == NODE_MY_PLAYLISTS ->
                            buildMyPlaylistsItems(targetPackage)
                        parentId == NODE_FOLLOWED_ARTISTS ->
                            loadArtistFolders(targetPackage, includeFollowedOnlyFirst = true)
                        parentId == NODE_FAVORITES ->
                            buildFavoriteTrackItems(targetPackage)
                        parentId == NODE_FAVORITE_PLAYLISTS ->
                            loadPlaylistFolders(targetPackage, groupTitle = null, favoritesFirst = true)
                        parentId == NODE_ALBUMS ->
                            loadAlbumFolders(targetPackage)
                        parentId == NODE_ARTISTS ->
                            loadArtistFolders(targetPackage, includeFollowedOnlyFirst = false)
                        parentId == NODE_SONGS ->
                            buildSongsItems(targetPackage)
                        parentId == NODE_ROTATION ->
                            buildRecommendedTrackItems(loadRotationTracks(), targetPackage)
                        parentId == NODE_RECENT ->
                            buildRecientesItems(targetPackage)
                        parentId == NODE_LOCAL ->
                            buildSongsItems(targetPackage, offlineOnly = true)
                        parentId.startsWith(PREFIX_MOOD_GENRE_SLASH) -> {
                            val moodId = decodeMediaSegment(parentId.removePrefix(PREFIX_MOOD_GENRE_SLASH))
                            buildMoodGenrePlaylists(moodId, targetPackage)
                        }
                        parentId.startsWith(PREFIX_DZ_PLAYLIST_SLASH) && !parentId.contains(SEGMENT_TRACK) -> {
                            val playlistId = parentId.removePrefix(PREFIX_DZ_PLAYLIST_SLASH).toLongOrNull()
                            buildCatalogPlaylistTrackItems(playlistId, targetPackage)
                        }
                        parentId.startsWith(PREFIX_DZ_ALBUM_SLASH) && !parentId.contains(SEGMENT_TRACK) -> {
                            val albumId = parentId.removePrefix(PREFIX_DZ_ALBUM_SLASH).toLongOrNull()
                            buildCatalogAlbumTrackItems(albumId, targetPackage)
                        }
                        parentId.startsWith(PREFIX_USER_PLAYLIST_SLASH) && !parentId.contains(SEGMENT_TRACK) -> {
                            val key = decodeMediaSegment(parentId.removePrefix(PREFIX_USER_PLAYLIST_SLASH))
                            buildUserPlaylistTrackItems(key, targetPackage)
                        }
                        parentId.startsWith(PREFIX_PLAYLIST_SLASH) && !parentId.contains(SEGMENT_TRACK) -> {
                            val playlistId = parentId.removePrefix(PREFIX_PLAYLIST_SLASH).toLongOrNull()
                            buildPlaylistTrackItems(playlistId, targetPackage)
                        }
                        parentId.startsWith(NODE_PLAYLIST_PREFIX) -> {
                            val playlistId = parentId.removePrefix(NODE_PLAYLIST_PREFIX).toLongOrNull()
                            buildPlaylistTrackItems(playlistId, targetPackage)
                        }
                        parentId.startsWith(PREFIX_ALBUM_SLASH) && !parentId.contains(SEGMENT_TRACK) -> {
                            val albumId = decodeMediaSegment(parentId.removePrefix(PREFIX_ALBUM_SLASH))
                            buildAlbumTrackItems(albumId, targetPackage)
                        }
                        parentId.startsWith(PREFIX_ARTIST_SLASH) && !parentId.contains(SEGMENT_TRACK) -> {
                            val artistId = decodeMediaSegment(parentId.removePrefix(PREFIX_ARTIST_SLASH))
                            buildArtistTrackItems(artistId, targetPackage)
                        }
                        else -> emptyList()
                    }
                }
            }

            indexPlayableMediaItemsInGlobalCache(children)
            val paged = paginate(children, page, pageSize)
            LibraryResult.ofItemList(ImmutableList.copyOf(paged), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> = serviceScope.asListenableFuture {
            val targetPackage = browser.packageName
            lastAutoBrowserPackage = targetPackage
            val resolvedItem = withContext(Dispatchers.IO) {
                resolveSingleItemForGetItem(mediaId, targetPackage)
            }
            if (resolvedItem != null) {
                LibraryResult.ofItem(resolvedItem, null)
            } else {
                LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> = serviceScope.asListenableFuture {
            val targetPackage = controller.packageName
            val isExternalController = targetPackage.isNotBlank() && targetPackage != packageName
            if (isExternalController && mediaItems.isNotEmpty()) {
                playbackCache.resetAutoSkipCounter()
            }
            val isCastTarget = activePlayer === castPlayer && castPlayer != null
            withContext(Dispatchers.IO) {
                val skipNetworkResolution = !isCastTarget &&
                    mediaItems.isNotEmpty() &&
                    mediaItems.all { item ->
                        item.mediaMetadata.extras
                            ?.getBoolean(TrackMediaMapper.EXTRA_SKIP_NETWORK_RESOLUTION, false) == true
                    }
                if (skipNetworkResolution) {
                    val incomingToken = mediaItems.firstOrNull()?.mediaMetadata?.extras
                        ?.getString(TrackMediaMapper.EXTRA_QUEUE_LOAD_TOKEN)
                    if (!incomingToken.isNullOrBlank() && incomingToken != lastDirectSingleStartToken) {
                        return@withContext mutableListOf()
                    }
                }
                val hydrated = mediaItems.flatMap { item ->
                    val voiceQuery = item.requestMetadata.searchQuery
                    when {
                        voiceQuery != null -> {
                            resolveVoiceSearchMediaItems(voiceQuery, targetPackage).first
                        }
                        item.localConfiguration != null &&
                            !isContextualMediaId(item.mediaId) &&
                            isValidMediaItemMetadata(item) -> {
                            indexTrackInGlobalCache(item.toTrack())
                            listOf(item)
                        }
                        skipNetworkResolution -> {
                            indexTrackInGlobalCache(item.toTrack())
                            listOf(item.toTrack().toMediaItem())
                        }
                        else -> listOfNotNull(resolveMediaItemByIdForPlayback(item, targetPackage))
                    }
                }
                if (hydrated.isEmpty()) {
                    return@withContext mutableListOf()
                }
                resolvePlayableMediaItems(
                    items = hydrated,
                    priorityIndex = if (skipNetworkResolution) -1 else 0,
                    isCastTargetOverride = isCastTarget,
                    appendToCastMasterQueue = isCastTarget
                )
            }
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = launchCancellableSetMediaItems {
            val targetPackage = controller.packageName
            if (mediaItems.isEmpty()) {
                lastDirectSingleStartToken = null
                return@launchCancellableSetMediaItems MediaSession.MediaItemsWithStartPosition(
                    emptyList(),
                    0,
                    C.TIME_UNSET
                )
            }
            val isExternalController = targetPackage.isNotBlank() && targetPackage != packageName
            if (isExternalController) {
                playbackCache.resetAutoSkipCounter()
            }
            val isCastTarget = activePlayer === castPlayer && castPlayer != null
            val incomingSnapshot = mediaItems.toList()
            val safeIncomingIndex = startIndex.coerceIn(0, incomingSnapshot.lastIndex)
            val anchorItem = incomingSnapshot.getOrNull(safeIncomingIndex) ?: incomingSnapshot.first()
            val anchorMediaId = anchorItem.mediaId
            val isDirectSingleStart = !isCastTarget &&
                incomingSnapshot.size == 1 &&
                anchorItem.mediaMetadata.extras
                    ?.getBoolean(TrackMediaMapper.EXTRA_DIRECT_SINGLE_START, false) == true
            val directLoadToken = if (isDirectSingleStart) {
                anchorItem.mediaMetadata.extras?.getString(TrackMediaMapper.EXTRA_QUEUE_LOAD_TOKEN)
            } else {
                null
            }
            lastDirectSingleStartToken = directLoadToken

            // 0. Arranque directo desde la app móvil: reproduce solo la pista elegida sin expandir cola por contexto
            if (isDirectSingleStart) {
                val result = withContext(Dispatchers.IO) {
                    val resolvedItem = if (anchorItem.localConfiguration != null &&
                        !isContextualMediaId(anchorItem.mediaId) &&
                        isValidMediaItemMetadata(anchorItem)
                    ) {
                        indexTrackInGlobalCache(anchorItem.toTrack())
                        anchorItem
                    } else {
                        resolveMediaItemByIdForPlayback(anchorItem, targetPackage)
                    } ?: return@withContext MediaSession.MediaItemsWithStartPosition(
                        emptyList(),
                        0,
                        C.TIME_UNSET
                    )
                    val resolved = resolvePlayableMediaItems(
                        items = listOf(resolvedItem),
                        priorityIndex = 0,
                        isCastTargetOverride = false
                    )
                    val tagged = if (!directLoadToken.isNullOrBlank() && resolved.isNotEmpty()) {
                        val first = resolved.first()
                        val updatedExtras = Bundle(first.mediaMetadata.extras ?: Bundle.EMPTY).apply {
                            putString(TrackMediaMapper.EXTRA_QUEUE_LOAD_TOKEN, directLoadToken)
                        }
                        val updatedMeta = first.mediaMetadata.buildUpon().setExtras(updatedExtras).build()
                        mutableListOf(first.buildUpon().setMediaMetadata(updatedMeta).build()).apply {
                            if (resolved.size > 1) addAll(resolved.subList(1, resolved.size))
                        }
                    } else {
                        resolved
                    }
                    MediaSession.MediaItemsWithStartPosition(
                        tagged,
                        0,
                        startPositionMs.takeIf { it >= 0L } ?: C.TIME_UNSET
                    )
                }
                if (result.mediaItems.isNotEmpty()) {
                    val incomingCtxType = anchorItem.mediaMetadata.extras?.getString(TrackMediaMapper.EXTRA_CONTEXT_TYPE)
                    if (!incomingCtxType.isNullOrBlank()) {
                        updatePlaybackContext(
                            ActivePlaybackContext(
                                type = incomingCtxType,
                                id = anchorItem.mediaMetadata.extras?.getString(TrackMediaMapper.EXTRA_CONTEXT_ID).orEmpty(),
                                title = anchorItem.mediaMetadata.extras?.getString(TrackMediaMapper.EXTRA_CONTEXT_TITLE).orEmpty()
                            )
                        )
                    } else {
                        updatePlaybackContext(ActivePlaybackContext(type = CONTEXT_QUEUE, id = NODE_QUEUE, title = "Cola actual"))
                    }
                }
                return@launchCancellableSetMediaItems result
            }

            // 0b. Intercepta búsquedas por voz de Android Auto (`requestMetadata.searchQuery`)
            val anchorVoiceQuery = anchorItem.requestMetadata.searchQuery
            if (incomingSnapshot.size == 1 && anchorVoiceQuery != null) {
                val (voiceResult, voiceContext) = withContext(Dispatchers.IO) {
                    val (voiceItems, ctx) = resolveVoiceSearchMediaItems(anchorVoiceQuery, targetPackage)
                    if (voiceItems.isEmpty()) {
                        return@withContext MediaSession.MediaItemsWithStartPosition(
                            emptyList(),
                            0,
                            C.TIME_UNSET
                        ) to null
                    }
                    val resolved = resolvePlayableMediaItems(
                        items = voiceItems,
                        priorityIndex = 0,
                        isCastTargetOverride = isCastTarget
                    )
                    MediaSession.MediaItemsWithStartPosition(
                        resolved,
                        0,
                        startPositionMs.takeIf { it >= 0L } ?: C.TIME_UNSET
                    ) to ctx
                }
                voiceContext?.let(::updatePlaybackContext)
                return@launchCancellableSetMediaItems voiceResult
            }

            // 1. Intercepta selección individual de Android Auto (o mediaId contextual/sin metadatos)
            if (incomingSnapshot.size == 1 && anchorMediaId.isNotBlank()) {
                val (result, pendingContext) = withContext(Dispatchers.IO) {
                    val contextualQueue = resolveContextualQueueForSelection(
                        mediaId = anchorMediaId,
                        allowSearchCacheFallback = true,
                        contextExtras = anchorItem.mediaMetadata.extras
                    )
                    if (contextualQueue != null && contextualQueue.tracks.isNotEmpty()) {
                        val safeStart = contextualQueue.startIndex.coerceIn(0, contextualQueue.tracks.lastIndex)
                        val ctx = contextualQueue.context
                        val baseItems = contextualQueue.tracks.map { track ->
                            indexTrackInGlobalCache(track)
                            val artUri = resolveAccessibleArtworkUri(track.artworkUri, targetPackage)
                            track.toMediaItem(
                                artworkUriOverride = artUri,
                                playbackContextType = ctx.type,
                                playbackContextId = ctx.id,
                                playbackContextTitle = ctx.title
                            )
                        }
                        val resolved = resolvePlayableMediaItems(
                            items = baseItems,
                            priorityIndex = safeStart,
                            isCastTargetOverride = isCastTarget
                        )
                        val resolvedStart = if (isCastTarget) {
                            synchronized(castQueueLock) {
                                castWindowMasterIndices.indexOf(castCurrentMasterIndex)
                            }.coerceIn(0, (resolved.size - 1).coerceAtLeast(0))
                        } else {
                            safeStart.coerceIn(0, (resolved.size - 1).coerceAtLeast(0))
                        }
                        return@withContext MediaSession.MediaItemsWithStartPosition(
                            resolved,
                            resolvedStart,
                            startPositionMs.takeIf { it >= 0L } ?: C.TIME_UNSET
                        ) to ctx
                    }

                    // Fallback individual estricto si el mediaId no pertenecía a un contenedor
                    val resolvedItem = resolveMediaItemByIdForPlayback(anchorItem, targetPackage)
                        ?: return@withContext MediaSession.MediaItemsWithStartPosition(
                            emptyList(),
                            0,
                            C.TIME_UNSET
                        ) to null
                    val resolved = resolvePlayableMediaItems(
                        items = listOf(resolvedItem),
                        priorityIndex = 0,
                        isCastTargetOverride = isCastTarget
                    )
                    MediaSession.MediaItemsWithStartPosition(
                        resolved,
                        0,
                        startPositionMs.takeIf { it >= 0L } ?: C.TIME_UNSET
                    ) to null
                }
                pendingContext?.let(::updatePlaybackContext)
                return@launchCancellableSetMediaItems result
            }

            // 2. Intercepta listas completas (app móvil o Android Auto enviando ítems vacíos con solo mediaId)
            val result = withContext(Dispatchers.IO) {
                val hydratedWithOriginalIndices = incomingSnapshot.mapIndexedNotNull { idx, item ->
                    val resolvedItem = if (item.localConfiguration != null &&
                        !isContextualMediaId(item.mediaId) &&
                        isValidMediaItemMetadata(item)
                    ) {
                        indexTrackInGlobalCache(item.toTrack())
                        item
                    } else {
                        resolveMediaItemByIdForPlayback(item, targetPackage)
                    }
                    resolvedItem?.let { idx to it }
                }
                if (hydratedWithOriginalIndices.isEmpty()) {
                    return@withContext MediaSession.MediaItemsWithStartPosition(
                        emptyList(),
                        0,
                        C.TIME_UNSET
                    )
                }
                val hydrated = hydratedWithOriginalIndices.map { it.second }
                val mappedStartIndex = hydratedWithOriginalIndices
                    .indexOfFirst { it.first == safeIncomingIndex }
                    .takeIf { it >= 0 }
                    ?: hydratedWithOriginalIndices
                        .indexOfFirst { tracksMatchByCleanId(it.second.toTrack(), anchorMediaId) }
                        .takeIf { it >= 0 }
                    ?: safeIncomingIndex.coerceIn(0, hydrated.lastIndex)

                val resolved = resolvePlayableMediaItems(
                    items = hydrated,
                    priorityIndex = mappedStartIndex,
                    isCastTargetOverride = isCastTarget
                )
                val resolvedStart = if (isCastTarget) {
                    synchronized(castQueueLock) {
                        castWindowMasterIndices.indexOf(castCurrentMasterIndex)
                    }.coerceIn(0, (resolved.size - 1).coerceAtLeast(0))
                } else {
                    mappedStartIndex.coerceIn(0, (resolved.size - 1).coerceAtLeast(0))
                }
                MediaSession.MediaItemsWithStartPosition(resolved, resolvedStart, startPositionMs)
            }

            if (result.mediaItems.isNotEmpty()) {
                val incomingCtxType = anchorItem.mediaMetadata.extras?.getString(TrackMediaMapper.EXTRA_CONTEXT_TYPE)
                if (!incomingCtxType.isNullOrBlank()) {
                    updatePlaybackContext(
                        ActivePlaybackContext(
                            type = incomingCtxType,
                            id = anchorItem.mediaMetadata.extras?.getString(TrackMediaMapper.EXTRA_CONTEXT_ID).orEmpty(),
                            title = anchorItem.mediaMetadata.extras?.getString(TrackMediaMapper.EXTRA_CONTEXT_TITLE).orEmpty()
                        )
                    )
                } else if (incomingSnapshot.size > 1) {
                    updatePlaybackContext(ActivePlaybackContext(type = CONTEXT_QUEUE, id = NODE_QUEUE, title = "Cola actual"))
                }
            }
            result
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = launchCancellableSetMediaItems {
            val isCastTarget = activePlayer === castPlayer && castPlayer != null
            withContext(Dispatchers.IO) {
                val recent = loadRecentTracks().ifEmpty { loadLocalAndDownloadedTracks() }
                val resolved = resolvePlayableMediaItems(
                    items = recent.map { it.toMediaItem() },
                    priorityIndex = 0,
                    isCastTargetOverride = isCastTarget
                )
                MediaSession.MediaItemsWithStartPosition(resolved, 0, C.TIME_UNSET)
            }
        }

        /**
         * Búsqueda por voz híbrida para Android Auto: combina resultados Locales (prioritarios)
         * con resultados y carátulas en alta resolución de YouTube Music.
         */
        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> = serviceScope.asListenableFuture {
            val cleanQuery = query.trim()
            if (cleanQuery.isEmpty()) {
                cachedSearchResults[""] = emptyList()
                lastSearchQueryKey = ""
                session.notifySearchResultChanged(browser, query, 0, params)
                return@asListenableFuture LibraryResult.ofVoid(params)
            }

            val cacheKey = cleanQuery.lowercase(Locale.ROOT)
            val combined = withContext(Dispatchers.IO) {
                executeHybridAndroidAutoSearch(cleanQuery, browser.packageName)
            }
            cachedSearchResults[cacheKey] = combined
            cachedSearchQueryLabels[cacheKey] = cleanQuery
            lastSearchQueryKey = cacheKey
            indexContainerInGlobalCache(CONTAINER_SEARCH_RESULTS, combined.map { it.toTrack() })
            indexContainerInGlobalCache("$PREFIX_SEARCH_SLASH$cacheKey", combined.map { it.toTrack() })
            session.notifySearchResultChanged(browser, query, combined.size, params)
            LibraryResult.ofVoid(params)
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = serviceScope.asListenableFuture {
            val cleanQuery = query.trim()
            val cacheKey = cleanQuery.lowercase(Locale.ROOT)
            val items = cachedSearchResults[cacheKey] ?: if (cleanQuery.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    executeHybridAndroidAutoSearch(cleanQuery, browser.packageName)
                }.also { fresh ->
                    cachedSearchResults[cacheKey] = fresh
                    cachedSearchQueryLabels[cacheKey] = cleanQuery
                    lastSearchQueryKey = cacheKey
                }
            } else {
                emptyList()
            }
            if (items.isNotEmpty()) {
                indexContainerInGlobalCache(CONTAINER_SEARCH_RESULTS, items.map { it.toTrack() })
                indexContainerInGlobalCache("$PREFIX_SEARCH_SLASH$cacheKey", items.map { it.toTrack() })
            }
            val paged = paginate(items, page, pageSize)
            LibraryResult.ofItemList(ImmutableList.copyOf(paged), params)
        }
    }

    private fun normalizeCleanTrackId(raw: String): String {
        return raw.trim()
            .removePrefix(CatalogIds.LEGACY_TRACK_PREFIX)
            .removePrefix(PREFIX_YTM_TRACK)
            .trim()
    }

    private fun isValidTrackTitle(title: String?, rawId: String? = null): Boolean {
        val clean = title?.trim().orEmpty()
        if (clean.isEmpty()) return false
        val lower = clean.lowercase(Locale.ROOT)
        if (lower == "pista sin título" ||
            lower == "pista sin titulo" ||
            lower == "unknown" ||
            lower == "unknown track" ||
            lower == "untitled" ||
            lower == "null" ||
            lower == "none"
        ) {
            return false
        }
        val raw = rawId?.trim().orEmpty()
        val cleanId = if (raw.isNotEmpty()) normalizeCleanTrackId(raw) else ""
        if (raw.isNotEmpty() && clean == raw) return false
        if (cleanId.isNotEmpty() && clean == cleanId) return false
        return true
    }

    private fun isValidTrackMetadata(track: Track, rawMediaId: String? = null): Boolean {
        return isValidTrackTitle(track.title, rawMediaId ?: track.id)
    }

    private fun isValidMediaItemMetadata(item: MediaItem): Boolean {
        return isValidTrackTitle(item.mediaMetadata.title?.toString(), item.mediaId)
    }

    private fun indexTrackInGlobalCache(track: Track) {
        if (!isValidTrackMetadata(track)) return
        val cleanId = normalizeCleanTrackId(track.id)
        if (cleanId.isNotEmpty()) {
            cachedTracksByCleanId[cleanId] = track
        }
        val rawId = track.id.trim()
        if (rawId.isNotEmpty() && rawId != cleanId) {
            cachedTracksByCleanId[rawId] = track
        }
        track.videoId?.trim()?.takeIf { it.isNotEmpty() }?.let { vid ->
            cachedTracksByCleanId[vid] = track
        }
    }

    private fun indexContainerInGlobalCache(containerKey: String, tracks: List<Track>) {
        if (containerKey.isBlank()) return
        val validTracks = tracks.filter { isValidTrackMetadata(it) }
        if (validTracks.isEmpty()) return
        cachedContainersById[containerKey] = validTracks
        validTracks.forEach(::indexTrackInGlobalCache)
    }

    private fun indexPlayableMediaItemsInGlobalCache(items: List<MediaItem>) {
        items.forEach { item ->
            if (item.mediaMetadata.isPlayable == true && isValidMediaItemMetadata(item)) {
                val track = item.toTrack()
                if (isValidTrackMetadata(track, item.mediaId)) {
                    indexTrackInGlobalCache(track)
                }
            }
        }
    }

    private fun tracksMatchByCleanId(track: Track, requestedTrackId: String): Boolean {
        val rawReq = requestedTrackId.trim()
        if (rawReq.isEmpty()) return false
        val cleanReq = normalizeCleanTrackId(rawReq)
        val cleanTrack = normalizeCleanTrackId(track.id)
        return track.id == rawReq ||
            (cleanReq.isNotEmpty() && cleanTrack == cleanReq) ||
            (!track.videoId.isNullOrBlank() && (track.videoId == rawReq || track.videoId == cleanReq))
    }

    private fun findTrackIndexByCleanId(tracks: List<Track>, requestedTrackId: String): Int {
        return tracks.indexOfFirst { tracksMatchByCleanId(it, requestedTrackId) }
    }

    private fun isContextualMediaId(mediaId: String): Boolean {
        return mediaId.startsWith(PREFIX_DZ_PLAYLIST_SLASH) ||
            mediaId.startsWith(PREFIX_DZ_ALBUM_SLASH) ||
            mediaId.startsWith(PREFIX_DZ_CHART_TRACK) ||
            mediaId.startsWith(PREFIX_DZ_EXPLORE_TRACK) ||
            mediaId.startsWith(PREFIX_USER_PLAYLIST_SLASH) ||
            mediaId.startsWith(PREFIX_FAVORITE_TRACK) ||
            mediaId.startsWith(PREFIX_MOOD_GENRE_SLASH) ||
            mediaId.startsWith(PREFIX_PLAYLIST_SLASH) ||
            mediaId.startsWith(PREFIX_FAVORITES_TRACK) ||
            mediaId.startsWith(PREFIX_RECOMMENDED_TRACK) ||
            mediaId.startsWith(PREFIX_RECENT_TRACK) ||
            mediaId.startsWith(PREFIX_ALBUM_SLASH) ||
            mediaId.startsWith(PREFIX_ARTIST_SLASH) ||
            mediaId.startsWith(PREFIX_SONGS_TRACK) ||
            mediaId.startsWith(PREFIX_SONG_SLASH) ||
            mediaId.startsWith(PREFIX_SEARCH_TRACK_SLASH) ||
            mediaId.startsWith(PREFIX_SEARCH_SLASH) ||
            mediaId.startsWith(NODE_PLAYLIST_PREFIX)
    }

    private fun encodeMediaSegment(raw: String): String =
        if (raw.contains('/') || raw.contains('%')) Uri.encode(raw) else raw

    private fun decodeMediaSegment(raw: String): String =
        if (raw.contains('%')) runCatching { Uri.decode(raw) }.getOrDefault(raw) else raw

    private fun parseAutoMediaId(mediaId: String): AutoMediaId? {
        if (mediaId.isBlank()) return null
        return when {
            mediaId.startsWith(PREFIX_DZ_PLAYLIST_SLASH) -> {
                val rest = mediaId.removePrefix(PREFIX_DZ_PLAYLIST_SLASH)
                if (rest.contains(SEGMENT_TRACK)) {
                    val playlistId = rest.substringBefore(SEGMENT_TRACK).toLongOrNull() ?: return null
                    val trackId = decodeMediaSegment(rest.substringAfter(SEGMENT_TRACK))
                    AutoMediaId.CatalogPlaylistTrack(playlistId, trackId)
                } else {
                    val playlistId = rest.toLongOrNull() ?: return null
                    AutoMediaId.CatalogPlaylist(playlistId)
                }
            }
            mediaId.startsWith(PREFIX_DZ_ALBUM_SLASH) -> {
                val rest = mediaId.removePrefix(PREFIX_DZ_ALBUM_SLASH)
                if (rest.contains(SEGMENT_TRACK)) {
                    val albumId = rest.substringBefore(SEGMENT_TRACK).toLongOrNull() ?: return null
                    val trackId = decodeMediaSegment(rest.substringAfter(SEGMENT_TRACK))
                    AutoMediaId.CatalogAlbumTrack(albumId, trackId)
                } else {
                    val albumId = rest.toLongOrNull() ?: return null
                    AutoMediaId.CatalogAlbum(albumId)
                }
            }
            mediaId.startsWith(PREFIX_DZ_CHART_TRACK) -> {
                val trackId = decodeMediaSegment(mediaId.removePrefix(PREFIX_DZ_CHART_TRACK))
                AutoMediaId.ChartTrack(trackId)
            }
            mediaId.startsWith(PREFIX_DZ_EXPLORE_TRACK) -> {
                val trackId = decodeMediaSegment(mediaId.removePrefix(PREFIX_DZ_EXPLORE_TRACK))
                AutoMediaId.ExploreTrack(trackId)
            }
            mediaId.startsWith(PREFIX_MOOD_GENRE_SLASH) -> {
                val moodId = decodeMediaSegment(mediaId.removePrefix(PREFIX_MOOD_GENRE_SLASH))
                AutoMediaId.MoodGenre(moodId)
            }
            mediaId.startsWith(PREFIX_USER_PLAYLIST_SLASH) -> {
                val rest = mediaId.removePrefix(PREFIX_USER_PLAYLIST_SLASH)
                if (rest.contains(SEGMENT_TRACK)) {
                    val key = decodeMediaSegment(rest.substringBefore(SEGMENT_TRACK))
                    val trackId = decodeMediaSegment(rest.substringAfter(SEGMENT_TRACK))
                    AutoMediaId.UserPlaylistTrack(key, trackId)
                } else {
                    AutoMediaId.UserPlaylist(decodeMediaSegment(rest))
                }
            }
            mediaId.startsWith(PREFIX_PLAYLIST_SLASH) -> {
                val rest = mediaId.removePrefix(PREFIX_PLAYLIST_SLASH)
                if (rest.contains(SEGMENT_TRACK)) {
                    val playlistId = rest.substringBefore(SEGMENT_TRACK).toLongOrNull() ?: return null
                    val trackId = decodeMediaSegment(rest.substringAfter(SEGMENT_TRACK))
                    AutoMediaId.PlaylistTrack(playlistId, trackId)
                } else {
                    val playlistId = rest.toLongOrNull() ?: return null
                    AutoMediaId.Playlist(playlistId)
                }
            }
            mediaId.startsWith(NODE_PLAYLIST_PREFIX) -> {
                val playlistId = mediaId.removePrefix(NODE_PLAYLIST_PREFIX).toLongOrNull() ?: return null
                AutoMediaId.Playlist(playlistId)
            }
            mediaId == NODE_FAVORITES -> AutoMediaId.Favorites
            mediaId.startsWith(PREFIX_FAVORITE_TRACK) -> {
                val trackId = decodeMediaSegment(mediaId.removePrefix(PREFIX_FAVORITE_TRACK))
                AutoMediaId.FavoritesTrack(trackId)
            }
            mediaId.startsWith(PREFIX_FAVORITES_TRACK) -> {
                val trackId = decodeMediaSegment(mediaId.removePrefix(PREFIX_FAVORITES_TRACK))
                AutoMediaId.FavoritesTrack(trackId)
            }
            mediaId == NODE_FAVORITE_PLAYLISTS -> AutoMediaId.FavoritePlaylists
            mediaId.startsWith(PREFIX_RECOMMENDED_TRACK) -> {
                val trackId = decodeMediaSegment(mediaId.removePrefix(PREFIX_RECOMMENDED_TRACK))
                AutoMediaId.RecommendedTrack(trackId)
            }
            mediaId.startsWith(PREFIX_RECENT_TRACK) -> {
                val trackId = decodeMediaSegment(mediaId.removePrefix(PREFIX_RECENT_TRACK))
                AutoMediaId.RecentTrack(trackId)
            }
            mediaId == NODE_ALBUMS -> AutoMediaId.Albums
            mediaId.startsWith(PREFIX_ALBUM_SLASH) -> {
                val rest = mediaId.removePrefix(PREFIX_ALBUM_SLASH)
                if (rest.contains(SEGMENT_TRACK)) {
                    val albumId = decodeMediaSegment(rest.substringBefore(SEGMENT_TRACK))
                    val trackId = decodeMediaSegment(rest.substringAfter(SEGMENT_TRACK))
                    AutoMediaId.AlbumTrack(albumId, trackId)
                } else {
                    AutoMediaId.Album(decodeMediaSegment(rest))
                }
            }
            mediaId == NODE_ARTISTS || mediaId == NODE_FOLLOWED_ARTISTS -> AutoMediaId.Artists
            mediaId.startsWith(PREFIX_ARTIST_SLASH) -> {
                val rest = mediaId.removePrefix(PREFIX_ARTIST_SLASH)
                if (rest.contains(SEGMENT_TRACK)) {
                    val artistId = decodeMediaSegment(rest.substringBefore(SEGMENT_TRACK))
                    val trackId = decodeMediaSegment(rest.substringAfter(SEGMENT_TRACK))
                    AutoMediaId.ArtistTrack(artistId, trackId)
                } else {
                    AutoMediaId.Artist(decodeMediaSegment(rest))
                }
            }
            mediaId == NODE_SONGS -> AutoMediaId.Songs
            mediaId.startsWith(PREFIX_SONGS_TRACK) -> {
                val trackId = decodeMediaSegment(mediaId.removePrefix(PREFIX_SONGS_TRACK))
                AutoMediaId.SongsTrack(trackId)
            }
            mediaId.startsWith(PREFIX_SONG_SLASH) -> {
                val trackId = decodeMediaSegment(mediaId.removePrefix(PREFIX_SONG_SLASH))
                AutoMediaId.SongsTrack(trackId)
            }
            mediaId.startsWith(PREFIX_SEARCH_TRACK_SLASH) -> {
                val trackId = decodeMediaSegment(mediaId.removePrefix(PREFIX_SEARCH_TRACK_SLASH))
                AutoMediaId.SearchTrack("", trackId)
            }
            mediaId.startsWith(PREFIX_SEARCH_SLASH) -> {
                val rest = mediaId.removePrefix(PREFIX_SEARCH_SLASH)
                if (rest.contains(SEGMENT_TRACK)) {
                    val queryKey = Uri.decode(rest.substringBefore(SEGMENT_TRACK)).lowercase(Locale.ROOT)
                    val trackId = decodeMediaSegment(rest.substringAfter(SEGMENT_TRACK))
                    AutoMediaId.SearchTrack(queryKey, trackId)
                } else {
                    null
                }
            }
            else -> AutoMediaId.DirectTrack(mediaId)
        }
    }

    private suspend fun loadOrFetchContainerTracks(containerKey: String): List<Track> {
        cachedContainersById[containerKey]?.takeIf { it.isNotEmpty() }?.let { return it }
        val reloaded: List<Track> = when {
            containerKey == CONTAINER_INICIO_CHARTS -> loadChartTracksForInicio()
            containerKey == CONTAINER_EXPLORAR_TRENDS -> loadExploreTrendingTracks()
            containerKey == CONTAINER_BIBLIOTECA_FAVORITES -> loadFavoriteTracks()
            containerKey == CONTAINER_BIBLIOTECA_SONGS -> loadSongsPool()
            containerKey == CONTAINER_SEARCH_RESULTS -> {
                val latest = cachedSearchResults[lastSearchQueryKey].orEmpty()
                latest.map { it.toTrack() }.filter { isValidTrackMetadata(it) }
            }
            containerKey.startsWith(PREFIX_DZ_PLAYLIST_SLASH) -> {
                val id = containerKey.removePrefix(PREFIX_DZ_PLAYLIST_SLASH).toLongOrNull() ?: return emptyList()
                loadCatalogPlaylistTracks(id)
            }
            containerKey.startsWith(PREFIX_DZ_ALBUM_SLASH) -> {
                val id = containerKey.removePrefix(PREFIX_DZ_ALBUM_SLASH).toLongOrNull() ?: return emptyList()
                loadCatalogAlbumTracks(id)
            }
            containerKey.startsWith(PREFIX_USER_PLAYLIST_SLASH) -> {
                val key = containerKey.removePrefix(PREFIX_USER_PLAYLIST_SLASH)
                resolveUserPlaylistTitleAndTracks(key)?.second.orEmpty()
            }
            containerKey.startsWith(PREFIX_ARTIST_SLASH) -> {
                val key = containerKey.removePrefix(PREFIX_ARTIST_SLASH)
                findOrBuildArtistGroup(key)?.tracks.orEmpty()
            }
            containerKey.startsWith(PREFIX_ALBUM_SLASH) -> {
                val key = containerKey.removePrefix(PREFIX_ALBUM_SLASH)
                findOrBuildAlbumGroup(key)?.tracks.orEmpty()
            }
            else -> emptyList()
        }
        if (reloaded.isNotEmpty()) {
            indexContainerInGlobalCache(containerKey, reloaded)
        }
        return reloaded
    }

    private suspend fun buildContextualOrSingleFallback(
        containerTracks: List<Track>,
        requestedTrackId: String,
        context: ActivePlaybackContext
    ): ResolvedContextualQueue? {
        if (containerTracks.isNotEmpty()) {
            val enriched = enrichFavorites(containerTracks)
            val index = findTrackIndexByCleanId(enriched, requestedTrackId)
            if (index >= 0) {
                return ResolvedContextualQueue(
                    tracks = enriched,
                    startIndex = index,
                    context = context
                )
            }
        }
        // Si la pista no apareció en la caché del contenedor, nunca reproducimos el índice 0 por error:
        // resolvemos la pista individual exacta desde caché global / repositorio.
        val individual = resolveIndividualTrackEverywhere(requestedTrackId) ?: return null
        return ResolvedContextualQueue(
            tracks = enrichFavorites(listOf(individual)),
            startIndex = 0,
            context = context
        )
    }

    private suspend fun resolveContextualQueueForSelection(
        mediaId: String,
        allowSearchCacheFallback: Boolean = false,
        contextExtras: Bundle? = null
    ): ResolvedContextualQueue? {
        val parsed = parseAutoMediaId(mediaId) ?: return null
        return when (parsed) {
            is AutoMediaId.CatalogPlaylistTrack -> {
                val containerKey = "${PREFIX_DZ_PLAYLIST_SLASH}${parsed.playlistId}"
                val tracks = loadOrFetchContainerTracks(containerKey)
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_PLAYLIST,
                        id = containerKey,
                        title = cachedCatalogPlaylistTitles[parsed.playlistId] ?: "Playlist"
                    )
                )
            }
            is AutoMediaId.CatalogPlaylist -> {
                val containerKey = "${PREFIX_DZ_PLAYLIST_SLASH}${parsed.playlistId}"
                val tracks = enrichFavorites(loadOrFetchContainerTracks(containerKey))
                if (tracks.isEmpty()) return null
                ResolvedContextualQueue(
                    tracks = tracks,
                    startIndex = 0,
                    context = ActivePlaybackContext(
                        type = CONTEXT_PLAYLIST,
                        id = containerKey,
                        title = cachedCatalogPlaylistTitles[parsed.playlistId] ?: "Playlist"
                    )
                )
            }
            is AutoMediaId.CatalogAlbumTrack -> {
                val containerKey = "${PREFIX_DZ_ALBUM_SLASH}${parsed.albumId}"
                val tracks = loadOrFetchContainerTracks(containerKey)
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_ALBUM,
                        id = containerKey,
                        title = cachedCatalogAlbumTitles[parsed.albumId] ?: "Álbum"
                    )
                )
            }
            is AutoMediaId.CatalogAlbum -> {
                val containerKey = "${PREFIX_DZ_ALBUM_SLASH}${parsed.albumId}"
                val tracks = enrichFavorites(loadOrFetchContainerTracks(containerKey))
                if (tracks.isEmpty()) return null
                ResolvedContextualQueue(
                    tracks = tracks,
                    startIndex = 0,
                    context = ActivePlaybackContext(
                        type = CONTEXT_ALBUM,
                        id = containerKey,
                        title = cachedCatalogAlbumTitles[parsed.albumId] ?: "Álbum"
                    )
                )
            }
            is AutoMediaId.ChartTrack -> {
                val tracks = loadOrFetchContainerTracks(CONTAINER_INICIO_CHARTS)
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_RECOMMENDED,
                        id = NODE_TAB_INICIO,
                        title = GROUP_TRENDING_HITS
                    )
                )
            }
            is AutoMediaId.ExploreTrack -> {
                val tracks = loadOrFetchContainerTracks(CONTAINER_EXPLORAR_TRENDS)
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_RECOMMENDED,
                        id = NODE_TAB_EXPLORAR,
                        title = GROUP_EXPLORE_TRENDING
                    )
                )
            }
            is AutoMediaId.UserPlaylistTrack -> {
                val containerKey = "${PREFIX_USER_PLAYLIST_SLASH}${parsed.key}"
                val title = resolveUserPlaylistTitleAndTracks(parsed.key)?.first ?: "Playlist"
                val tracks = loadOrFetchContainerTracks(containerKey)
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_PLAYLIST,
                        id = containerKey,
                        title = title
                    )
                )
            }
            is AutoMediaId.UserPlaylist -> {
                val containerKey = "${PREFIX_USER_PLAYLIST_SLASH}${parsed.key}"
                val resolved = resolveUserPlaylistTitleAndTracks(parsed.key) ?: return null
                val tracks = enrichFavorites(resolved.second)
                if (tracks.isEmpty()) return null
                indexContainerInGlobalCache(containerKey, tracks)
                ResolvedContextualQueue(
                    tracks = tracks,
                    startIndex = 0,
                    context = ActivePlaybackContext(
                        type = CONTEXT_PLAYLIST,
                        id = containerKey,
                        title = resolved.first
                    )
                )
            }
            is AutoMediaId.PlaylistTrack -> {
                val playlist = findPlaylistById(parsed.playlistId)
                val tracks = playlist?.tracks.orEmpty()
                if (tracks.isNotEmpty()) {
                    indexContainerInGlobalCache("${PREFIX_USER_PLAYLIST_SLASH}${parsed.playlistId}", tracks)
                }
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_PLAYLIST,
                        id = parsed.playlistId.toString(),
                        title = playlist?.name ?: "Playlist"
                    )
                )
            }
            is AutoMediaId.Playlist -> {
                val playlist = findPlaylistById(parsed.playlistId) ?: return null
                val tracks = enrichFavorites(playlist.tracks)
                if (tracks.isEmpty()) return null
                indexContainerInGlobalCache("${PREFIX_USER_PLAYLIST_SLASH}${playlist.id}", tracks)
                ResolvedContextualQueue(
                    tracks = tracks,
                    startIndex = 0,
                    context = ActivePlaybackContext(
                        type = CONTEXT_PLAYLIST,
                        id = playlist.id.toString(),
                        title = playlist.name
                    )
                )
            }
            is AutoMediaId.FavoritesTrack -> {
                val tracks = loadOrFetchContainerTracks(CONTAINER_BIBLIOTECA_FAVORITES)
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_FAVORITES,
                        id = NODE_FAVORITES,
                        title = "Canciones que me gustan"
                    )
                )
            }
            is AutoMediaId.Favorites -> {
                val tracks = loadOrFetchContainerTracks(CONTAINER_BIBLIOTECA_FAVORITES)
                if (tracks.isEmpty()) return null
                ResolvedContextualQueue(
                    tracks = tracks,
                    startIndex = 0,
                    context = ActivePlaybackContext(
                        type = CONTEXT_FAVORITES,
                        id = NODE_FAVORITES,
                        title = "Canciones que me gustan"
                    )
                )
            }
            is AutoMediaId.RecommendedTrack -> {
                val tracks = cachedRecommendedTracks.ifEmpty { loadRecommendedTracks() }
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_RECOMMENDED,
                        id = NODE_TAB_INICIO,
                        title = "Inicio"
                    )
                )
            }
            is AutoMediaId.RecentTrack -> {
                val tracks = loadRecentTracks()
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_RECENT,
                        id = NODE_RECENT,
                        title = "Recientes"
                    )
                )
            }
            is AutoMediaId.AlbumTrack -> {
                val entry = findOrBuildAlbumGroup(parsed.albumId)
                val tracks = entry?.tracks.orEmpty()
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_ALBUM,
                        id = entry?.key ?: parsed.albumId,
                        title = entry?.title ?: "Álbum"
                    )
                )
            }
            is AutoMediaId.Album -> {
                val entry = findOrBuildAlbumGroup(parsed.albumId) ?: return null
                val tracks = enrichFavorites(entry.tracks)
                if (tracks.isEmpty()) return null
                ResolvedContextualQueue(
                    tracks = tracks,
                    startIndex = 0,
                    context = ActivePlaybackContext(
                        type = CONTEXT_ALBUM,
                        id = entry.key,
                        title = entry.title
                    )
                )
            }
            is AutoMediaId.ArtistTrack -> {
                val containerKey = "${PREFIX_ARTIST_SLASH}${parsed.artistId}"
                val entry = findOrBuildArtistGroup(parsed.artistId)
                val tracks = loadOrFetchContainerTracks(containerKey).ifEmpty { entry?.tracks.orEmpty() }
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_ARTIST,
                        id = entry?.key ?: parsed.artistId,
                        title = entry?.title ?: "Artista"
                    )
                )
            }
            is AutoMediaId.Artist -> {
                val entry = findOrBuildArtistGroup(parsed.artistId) ?: return null
                val tracks = enrichFavorites(entry.tracks)
                if (tracks.isEmpty()) return null
                indexContainerInGlobalCache("${PREFIX_ARTIST_SLASH}${entry.key}", tracks)
                ResolvedContextualQueue(
                    tracks = tracks,
                    startIndex = 0,
                    context = ActivePlaybackContext(
                        type = CONTEXT_ARTIST,
                        id = entry.key,
                        title = entry.title
                    )
                )
            }
            is AutoMediaId.SongsTrack -> {
                val tracks = loadOrFetchContainerTracks(CONTAINER_BIBLIOTECA_SONGS)
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_SONGS,
                        id = NODE_SONGS,
                        title = "Canciones"
                    )
                )
            }
            is AutoMediaId.SearchTrack -> {
                val searchMatch = findSearchTrackAndQueue(parsed.queryKey.ifBlank { null }, parsed.trackId)
                val tracks = searchMatch?.second
                    ?: cachedContainersById[CONTAINER_SEARCH_RESULTS].orEmpty()
                val resolvedKey = searchMatch?.first ?: parsed.queryKey.ifBlank { lastSearchQueryKey }
                val displayQuery = cachedSearchQueryLabels[resolvedKey] ?: resolvedKey.ifBlank { "Búsqueda" }
                buildContextualOrSingleFallback(
                    containerTracks = tracks,
                    requestedTrackId = parsed.trackId,
                    context = ActivePlaybackContext(
                        type = CONTEXT_SEARCH,
                        id = resolvedKey,
                        title = displayQuery
                    )
                )
            }
            is AutoMediaId.DirectTrack -> {
                val extraContextType = contextExtras?.getString(TrackMediaMapper.EXTRA_CONTEXT_TYPE)
                val extraContextId = contextExtras?.getString(TrackMediaMapper.EXTRA_CONTEXT_ID)?.takeIf { it.isNotBlank() }
                val targetTrackId = contextExtras?.getString(TrackMediaMapper.EXTRA_TRACK_ID)
                    ?.takeIf { it.isNotBlank() }
                    ?: parsed.trackId

                if (!extraContextId.isNullOrBlank()) {
                    val extraContainer = cachedContainersById[extraContextId]
                        ?: extraContextId.toLongOrNull()?.let { pid -> findPlaylistById(pid)?.tracks }
                    if (!extraContainer.isNullOrEmpty()) {
                        val idx = findTrackIndexByCleanId(extraContainer, targetTrackId)
                        if (idx >= 0) {
                            return ResolvedContextualQueue(
                                tracks = enrichFavorites(extraContainer),
                                startIndex = idx,
                                context = ActivePlaybackContext(
                                    type = extraContextType ?: CONTEXT_PLAYLIST,
                                    id = extraContextId,
                                    title = contextExtras.getString(TrackMediaMapper.EXTRA_CONTEXT_TITLE).orEmpty()
                                )
                            )
                        }
                    }
                }
                if (allowSearchCacheFallback && cachedSearchResults.isNotEmpty()) {
                    val searchMatch = findSearchTrackAndQueue(queryKey = null, trackId = targetTrackId)
                    if (searchMatch != null && searchMatch.second.isNotEmpty()) {
                        val idx = findTrackIndexByCleanId(searchMatch.second, targetTrackId)
                        if (idx >= 0) {
                            val displayQuery = cachedSearchQueryLabels[searchMatch.first] ?: searchMatch.first
                            return ResolvedContextualQueue(
                                tracks = enrichFavorites(searchMatch.second),
                                startIndex = idx,
                                context = ActivePlaybackContext(
                                    type = CONTEXT_SEARCH,
                                    id = searchMatch.first,
                                    title = displayQuery
                                )
                            )
                        }
                    }
                }
                val individual = resolveIndividualTrackEverywhere(targetTrackId) ?: return null
                ResolvedContextualQueue(
                    tracks = enrichFavorites(listOf(individual)),
                    startIndex = 0,
                    context = ActivePlaybackContext(
                        type = extraContextType ?: CONTEXT_NONE,
                        id = extraContextId.orEmpty(),
                        title = contextExtras?.getString(TrackMediaMapper.EXTRA_CONTEXT_TITLE).orEmpty()
                    )
                )
            }
            else -> null
        }
    }

    private suspend fun resolveSingleItemForGetItem(
        mediaId: String,
        targetPackage: String?
    ): MediaItem? {
        return when (val parsed = parseAutoMediaId(mediaId)) {
            is AutoMediaId.CatalogPlaylist -> {
                val title = cachedCatalogPlaylistTitles[parsed.playlistId] ?: "Playlist"
                val cover = cachedCatalogPlaylistCovers[parsed.playlistId]
                TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_DZ_PLAYLIST_SLASH${parsed.playlistId}",
                    title = title,
                    subtitle = "YouTube Music",
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = resolveAccessibleArtworkUri(cover, targetPackage, R.drawable.ic_auto_tab_collection),
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
            is AutoMediaId.CatalogPlaylistTrack -> {
                val track = loadCatalogPlaylistTracks(parsed.playlistId).firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(track.artworkUri, targetPackage, R.drawable.ic_auto_tab_music),
                    playbackContextType = CONTEXT_PLAYLIST,
                    playbackContextId = "$PREFIX_DZ_PLAYLIST_SLASH${parsed.playlistId}",
                    playbackContextTitle = cachedCatalogPlaylistTitles[parsed.playlistId] ?: "Playlist"
                )
            }
            is AutoMediaId.CatalogAlbum -> {
                val title = cachedCatalogAlbumTitles[parsed.albumId] ?: "Álbum"
                val cover = cachedCatalogAlbumCovers[parsed.albumId]
                TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_DZ_ALBUM_SLASH${parsed.albumId}",
                    title = title,
                    subtitle = "Álbum",
                    mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                    artworkUri = resolveAccessibleArtworkUri(cover, targetPackage, R.drawable.ic_auto_tab_local),
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
            is AutoMediaId.CatalogAlbumTrack -> {
                val track = loadCatalogAlbumTracks(parsed.albumId).firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(track.artworkUri, targetPackage, R.drawable.ic_auto_tab_music),
                    playbackContextType = CONTEXT_ALBUM,
                    playbackContextId = "$PREFIX_DZ_ALBUM_SLASH${parsed.albumId}",
                    playbackContextTitle = cachedCatalogAlbumTitles[parsed.albumId] ?: "Álbum"
                )
            }
            is AutoMediaId.ChartTrack -> {
                val track = loadChartTracksForInicio().firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(track.artworkUri, targetPackage, R.drawable.ic_auto_tab_music),
                    contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playbackContextType = CONTEXT_RECOMMENDED,
                    playbackContextId = NODE_TAB_INICIO,
                    playbackContextTitle = GROUP_TRENDING_HITS
                )
            }
            is AutoMediaId.ExploreTrack -> {
                val track = loadExploreTrendingTracks().firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(track.artworkUri, targetPackage, R.drawable.ic_auto_tab_music),
                    contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playbackContextType = CONTEXT_RECOMMENDED,
                    playbackContextId = NODE_TAB_EXPLORAR,
                    playbackContextTitle = GROUP_EXPLORE_TRENDING
                )
            }
            is AutoMediaId.UserPlaylist -> {
                val resolved = resolveUserPlaylistTitleAndTracks(parsed.key) ?: return null
                val trackCount = resolved.second.size
                TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_USER_PLAYLIST_SLASH${encodeMediaSegment(parsed.key)}",
                    title = resolved.first,
                    subtitle = if (trackCount == 1) "1 canción" else "$trackCount canciones",
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = resolveAccessibleArtworkUri(
                        resolved.second.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_collection
                    ),
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
            is AutoMediaId.UserPlaylistTrack -> {
                val resolved = resolveUserPlaylistTitleAndTracks(parsed.key) ?: return null
                val track = resolved.second.firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(track.artworkUri, targetPackage, R.drawable.ic_auto_tab_music),
                    playbackContextType = CONTEXT_PLAYLIST,
                    playbackContextId = "$PREFIX_USER_PLAYLIST_SLASH${parsed.key}",
                    playbackContextTitle = resolved.first
                )
            }
            is AutoMediaId.Playlist -> {
                val pl = findPlaylistById(parsed.playlistId) ?: return null
                val trackCount = pl.tracks.size
                TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_PLAYLIST_SLASH${pl.id}",
                    title = pl.name,
                    subtitle = if (trackCount == 1) "1 canción" else "$trackCount canciones",
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = resolveAccessibleArtworkUri(
                        pl.coverUris.firstOrNull(),
                        targetPackage,
                        R.drawable.ic_auto_tab_collection
                    ),
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
            is AutoMediaId.PlaylistTrack -> {
                val pl = findPlaylistById(parsed.playlistId) ?: return null
                val track = pl.tracks.firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(
                        track.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_music
                    ),
                    playbackContextType = CONTEXT_PLAYLIST,
                    playbackContextId = pl.id.toString(),
                    playbackContextTitle = pl.name
                )
            }
            is AutoMediaId.FavoritesTrack -> {
                val track = loadFavoriteTracks().firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(
                        track.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_music
                    ),
                    playbackContextType = CONTEXT_FAVORITES,
                    playbackContextId = NODE_FAVORITES,
                    playbackContextTitle = "Canciones favoritas"
                )
            }
            is AutoMediaId.RecommendedTrack -> {
                val pool = cachedRecommendedTracks.ifEmpty { loadRecommendedTracks() }
                val track = pool.firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(
                        track.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_music
                    ),
                    contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playbackContextType = CONTEXT_RECOMMENDED,
                    playbackContextId = NODE_TAB_INICIO,
                    playbackContextTitle = "Inicio"
                )
            }
            is AutoMediaId.RecentTrack -> {
                val track = enrichFavorites(loadRecentTracks()).firstOrNull { it.id == parsed.trackId }
                    ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(
                        track.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_music
                    ),
                    contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playbackContextType = CONTEXT_RECENT,
                    playbackContextId = NODE_RECENT,
                    playbackContextTitle = "Recientes"
                )
            }
            is AutoMediaId.AlbumTrack -> {
                val entry = findOrBuildAlbumGroup(parsed.albumId) ?: return null
                val track = entry.tracks.firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(
                        track.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_music
                    ),
                    playbackContextType = CONTEXT_ALBUM,
                    playbackContextId = entry.key,
                    playbackContextTitle = entry.title
                )
            }
            is AutoMediaId.ArtistTrack -> {
                val entry = findOrBuildArtistGroup(parsed.artistId) ?: return null
                val track = entry.tracks.firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(
                        track.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_music
                    ),
                    playbackContextType = CONTEXT_ARTIST,
                    playbackContextId = entry.key,
                    playbackContextTitle = entry.title
                )
            }
            is AutoMediaId.SongsTrack -> {
                val track = loadSongsPool().firstOrNull { it.id == parsed.trackId } ?: return null
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(
                        track.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_music
                    ),
                    playbackContextType = CONTEXT_SONGS,
                    playbackContextId = NODE_SONGS,
                    playbackContextTitle = "Canciones"
                )
            }
            is AutoMediaId.SearchTrack -> {
                val (resolvedKey, tracks) = findSearchTrackAndQueue(parsed.queryKey, parsed.trackId)
                    ?: return null
                val track = tracks.firstOrNull { it.id == parsed.trackId } ?: return null
                val displayQuery = cachedSearchQueryLabels[resolvedKey] ?: resolvedKey
                track.toMediaItem(
                    mediaIdOverride = mediaId,
                    artworkUriOverride = resolveAccessibleArtworkUri(
                        track.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_music
                    ),
                    playbackContextType = CONTEXT_SEARCH,
                    playbackContextId = resolvedKey,
                    playbackContextTitle = displayQuery
                )
            }
            is AutoMediaId.DirectTrack -> {
                val track = findTrackByIdAcrossLibrary(parsed.trackId) ?: return null
                track.toMediaItem(
                    artworkUriOverride = resolveAccessibleArtworkUri(
                        track.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_music
                    )
                )
            }
            else -> null
        }
    }

    private suspend fun resolveMediaItemByIdForPlayback(
        incoming: MediaItem,
        targetPackage: String?
    ): MediaItem? {
        val rawId = incoming.mediaId
        val parsed = parseAutoMediaId(rawId)
        val matchedTrack: Track? = when (parsed) {
            is AutoMediaId.CatalogPlaylistTrack ->
                loadOrFetchContainerTracks("${PREFIX_DZ_PLAYLIST_SLASH}${parsed.playlistId}")
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.CatalogAlbumTrack ->
                loadOrFetchContainerTracks("${PREFIX_DZ_ALBUM_SLASH}${parsed.albumId}")
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.ChartTrack ->
                loadOrFetchContainerTracks(CONTAINER_INICIO_CHARTS)
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.ExploreTrack ->
                loadOrFetchContainerTracks(CONTAINER_EXPLORAR_TRENDS)
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.UserPlaylistTrack ->
                loadOrFetchContainerTracks("${PREFIX_USER_PLAYLIST_SLASH}${parsed.key}")
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.PlaylistTrack ->
                findPlaylistById(parsed.playlistId)?.tracks
                    ?.firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.FavoritesTrack ->
                loadOrFetchContainerTracks(CONTAINER_BIBLIOTECA_FAVORITES)
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.RecommendedTrack ->
                (cachedRecommendedTracks.ifEmpty { loadRecommendedTracks() })
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.RecentTrack ->
                loadRecentTracks()
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.AlbumTrack ->
                findOrBuildAlbumGroup(parsed.albumId)?.tracks
                    ?.firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.ArtistTrack ->
                loadOrFetchContainerTracks("${PREFIX_ARTIST_SLASH}${parsed.artistId}")
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.SongsTrack ->
                loadOrFetchContainerTracks(CONTAINER_BIBLIOTECA_SONGS)
                    .firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.SearchTrack ->
                findSearchTrackAndQueue(parsed.queryKey.ifBlank { null }, parsed.trackId)
                    ?.second?.firstOrNull { tracksMatchByCleanId(it, parsed.trackId) }
                    ?: resolveIndividualTrackEverywhere(parsed.trackId)
            is AutoMediaId.DirectTrack ->
                resolveIndividualTrackEverywhere(parsed.trackId)
            else -> null
        }
        val fallbackTrack = if (isValidMediaItemMetadata(incoming)) {
            incoming.toTrack()
        } else {
            null
        }
        val track = matchedTrack ?: fallbackTrack ?: return null
        if (!isValidTrackMetadata(track, rawId)) {
            return null
        }
        indexTrackInGlobalCache(track)
        val enriched = enrichFavorites(listOf(track)).first()
        val artUri = resolveAccessibleArtworkUri(enriched.artworkUri, targetPackage)
        return enriched.toMediaItem(artworkUriOverride = artUri)
    }

    private fun findSearchTrackAndQueue(
        queryKey: String?,
        trackId: String
    ): Pair<String, List<Track>>? {
        fun matchesItem(item: MediaItem): Boolean {
            return item.mediaId == trackId || tracksMatchByCleanId(item.toTrack(), trackId)
        }

        val normalizedRequestedKey = queryKey?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalizedRequestedKey.isNotEmpty()) {
            val exactItems = cachedSearchResults[normalizedRequestedKey]
            if (!exactItems.isNullOrEmpty() && exactItems.any(::matchesItem)) {
                return normalizedRequestedKey to exactItems.map { it.toTrack() }
            }
        }

        val latestKey = lastSearchQueryKey
        if (latestKey.isNotEmpty() && latestKey != normalizedRequestedKey) {
            val latestItems = cachedSearchResults[latestKey]
            if (!latestItems.isNullOrEmpty() && latestItems.any(::matchesItem)) {
                return latestKey to latestItems.map { it.toTrack() }
            }
        }

        for ((key, items) in cachedSearchResults.entriesSnapshot()) {
            if (items.isNotEmpty() && items.any(::matchesItem)) {
                return key to items.map { it.toTrack() }
            }
        }
        return null
    }

    private fun findTrackInCachedSearchResults(trackId: String): Track? {
        val (_, tracks) = findSearchTrackAndQueue(queryKey = null, trackId = trackId) ?: return null
        return tracks.firstOrNull { tracksMatchByCleanId(it, trackId) }
    }

    private suspend fun resolveIndividualTrackEverywhere(rawTrackId: String): Track? {
        val cleanId = normalizeCleanTrackId(rawTrackId)
        if (cleanId.isEmpty()) return null

        // 1. Caché global unificada por ID limpio
        cachedTracksByCleanId[cleanId]?.takeIf { isValidTrackMetadata(it, rawTrackId) }?.let { return it }
        cachedTracksByCleanId[rawTrackId.trim()]?.takeIf { isValidTrackMetadata(it, rawTrackId) }?.let { return it }

        // 2. Resultados de búsqueda y biblioteca local / Room
        findTrackByIdAcrossLibrary(rawTrackId)?.takeIf { isValidTrackMetadata(it, rawTrackId) }?.let { found ->
            indexTrackInGlobalCache(found)
            return found
        }

        // 3. Respaldo en caché local/memoria para pistas legadas pendientes de migración
        if (cleanId.all(Char::isDigit)) {
            val cachedTrack = runCatching { repository.getCachedCatalogTrackById(cleanId).getOrNull() }.getOrNull()
            if (cachedTrack != null && isValidTrackMetadata(cachedTrack, rawTrackId)) {
                indexTrackInGlobalCache(cachedTrack)
                return cachedTrack
            }
        }
        return null
    }

    private suspend fun findTrackByIdAcrossLibrary(trackId: String): Track? {
        val cleanId = normalizeCleanTrackId(trackId)
        cachedTracksByCleanId[cleanId]?.takeIf { isValidTrackMetadata(it, trackId) }?.let { return it }

        findTrackInCachedSearchResults(trackId)?.takeIf { isValidTrackMetadata(it, trackId) }?.let { return it }

        val activeQueueTracks = buildActiveQueueItems(lastAutoBrowserPackage).map { it.toTrack() }
        val directMatch = (
            activeQueueTracks +
                playbackCache.recentTracks.value +
                cachedChartTracks +
                cachedExploreTracks +
                cachedRecommendedTracks +
                cachedRotationItems
            ).firstOrNull { tracksMatchByCleanId(it, trackId) }
        if (directMatch != null) return directMatch

        cachedContainersById.valuesSnapshot().forEach { tracks ->
            tracks.firstOrNull { tracksMatchByCleanId(it, trackId) }?.let { return it }
        }
        cachedCatalogPlaylistTracks.valuesSnapshot().forEach { tracks ->
            tracks.firstOrNull { tracksMatchByCleanId(it, trackId) }?.let { return it }
        }
        cachedCatalogAlbumTracks.valuesSnapshot().forEach { tracks ->
            tracks.firstOrNull { tracksMatchByCleanId(it, trackId) }?.let { return it }
        }
        cachedRemoteUserPlaylists.valuesSnapshot().forEach { playlist ->
            playlist.tracks.firstOrNull { tracksMatchByCleanId(it, trackId) }?.let { return it }
        }

        val favorites = runCatching { repository.getFavoriteTracksOnce() }.getOrDefault(emptyList())
        favorites.firstOrNull { tracksMatchByCleanId(it, trackId) }?.let { return it }

        val localPool = loadLocalAndDownloadedTracks()
        localPool.firstOrNull { tracksMatchByCleanId(it, trackId) }?.let { return it }

        val playlists = loadAllAvailablePlaylists()
        playlists.forEach { playlist ->
            playlist.tracks.firstOrNull { tracksMatchByCleanId(it, trackId) }?.let { return it }
        }
        return null
    }

    private suspend fun executeHybridAndroidAutoSearch(
        cleanQuery: String,
        targetPackage: String?
    ): List<MediaItem> {
        val localMatches = loadLocalAndDownloadedTracks().filter { track ->
            track.title.contains(cleanQuery, ignoreCase = true) ||
                track.artist.contains(cleanQuery, ignoreCase = true) ||
                track.album.contains(cleanQuery, ignoreCase = true)
        }

        val prefs = preferencesDataStore.preferencesFlow.first()
        val remoteMatches = if (!prefs.isOfflineMode) {
            repository.searchHybridOnlineTracks(cleanQuery, limit = 15).getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val seenSignatures = HashSet<String>(localMatches.size + remoteMatches.size)
        val merged = ArrayList<Track>(localMatches.size + remoteMatches.size)

        // Prioridad absoluta a resultados locales/descargados (sin gasto de datos)
        localMatches.forEach { track ->
            val sig = repository.buildTrackMatchSignature(track.title, track.artist)
            if (sig.isNotEmpty()) seenSignatures.add(sig)
            merged.add(track)
        }
        remoteMatches.forEach { track ->
            val sig = repository.buildTrackMatchSignature(track.title, track.artist)
            if (sig.isEmpty() || seenSignatures.add(sig)) {
                merged.add(track)
            }
        }

        val normalizedQueryKey = cleanQuery.lowercase(Locale.ROOT)
        val encodedQueryKey = Uri.encode(normalizedQueryKey)
        cachedSearchQueryLabels[normalizedQueryKey] = cleanQuery
        lastSearchQueryKey = normalizedQueryKey

        return enrichFavorites(merged.distinctBy { it.id }).map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_SEARCH_SLASH$encodedQueryKey$SEGMENT_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_SEARCH,
                playbackContextId = normalizedQueryKey,
                playbackContextTitle = cleanQuery
            )
        }
    }

    private suspend fun resolveVoiceSearchMediaItems(
        rawQuery: String,
        targetPackage: String?
    ): Pair<List<MediaItem>, ActivePlaybackContext> {
        val cleanQuery = rawQuery.trim()
        if (cleanQuery.isNotEmpty()) {
            val found = executeHybridAndroidAutoSearch(cleanQuery, targetPackage)
            found.forEach { item -> indexTrackInGlobalCache(item.toTrack()) }
            val ctx = ActivePlaybackContext(
                type = CONTEXT_SEARCH,
                id = cleanQuery.lowercase(Locale.ROOT),
                title = cleanQuery
            )
            return found to ctx
        }
        val fallbackTracks = loadRecentTracks().ifEmpty { loadLocalAndDownloadedTracks() }
        val fallbackItems = enrichFavorites(fallbackTracks.distinctBy { it.id }).map { track ->
            indexTrackInGlobalCache(track)
            track.toMediaItem(
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                playbackContextType = CONTEXT_QUEUE,
                playbackContextId = NODE_QUEUE,
                playbackContextTitle = "Reproducción por voz"
            )
        }
        val ctx = ActivePlaybackContext(type = CONTEXT_QUEUE, id = NODE_QUEUE, title = "Cola actual")
        return fallbackItems to ctx
    }

    /**
     * Devuelve la cola activa del reproductor actual (local o Cast) para la plantilla de Android Auto.
     */
    private suspend fun buildActiveQueueItems(targetPackage: String?): List<MediaItem> {
        val player = activePlayer ?: exoPlayer ?: return emptyList()
        val count = player.mediaItemCount
        if (count <= 0) {
            val recent = playbackCache.recentTracks.value
            return withContext(Dispatchers.IO) {
                recent.map { track ->
                    track.toMediaItem(
                        artworkUriOverride = resolveAccessibleArtworkUri(
                            track.artworkUri,
                            targetPackage,
                            R.drawable.ic_auto_tab_music
                        )
                    )
                }
            }
        }
        return List(count) { idx -> player.getMediaItemAt(idx) }
    }

    /**
     * Raíz de Android Auto con exactamente 4 pestañas superiores en cuadrícula:
     * 1. `inicio` ("Inicio")
     * 2. `playlists` ("Playlists")
     * 3. `explorar` ("Explorar")
     * 4. `biblioteca` ("Biblioteca")
     */
    private fun buildRootTabNodes(): List<MediaItem> = listOf(
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = NODE_TAB_INICIO,
            title = "Inicio",
            subtitle = "Editorial y éxitos",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            artworkUri = drawableResourceUri(R.drawable.ic_auto_tab_music),
            browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
        ),
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = NODE_PLAYLISTS,
            title = "Playlists",
            subtitle = "Géneros y estados de ánimo",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
            artworkUri = drawableResourceUri(R.drawable.ic_auto_tab_collection),
            browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
        ),
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = NODE_TAB_EXPLORAR,
            title = "Explorar",
            subtitle = "Lanzamientos y tendencias",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS,
            artworkUri = drawableResourceUri(R.drawable.ic_auto_tab_moments),
            browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
            playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
        ),
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = NODE_TAB_BIBLIOTECA,
            title = "Biblioteca",
            subtitle = "Tu colección personal",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            artworkUri = drawableResourceUri(R.drawable.ic_auto_tab_local),
            browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
        )
    )

    private suspend fun buildInicioItems(targetPackage: String?): List<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val items = mutableListOf<MediaItem>()

        // Grupo 1 — "Playlists para ti" (YouTube Music vía MetadataProvider)
        val chartPlaylists = if (!prefs.isOfflineMode) {
            runCatching { repository.fetchChartPlaylists(limit = 15).getOrDefault(emptyList()) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        if (chartPlaylists.isNotEmpty()) {
            chartPlaylists.forEach { pl ->
                val browseId = pl.browseId.trim().takeIf { it.isNotEmpty() } ?: return@forEach
                val plId = browseId.hashCode().toLong() and 0x7FFFFFFFL
                val title = pl.title.trim().ifBlank { "Playlist" }
                val subtitle = pl.subtitle.ifBlank { "YouTube Music" }
                val cover = pl.artworkUri
                cachedCatalogPlaylistTitles[plId] = title
                cachedCatalogPlaylistBrowseIds[plId] = browseId
                if (!cover.isNullOrBlank()) cachedCatalogPlaylistCovers[plId] = cover
                items += TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_DZ_PLAYLIST_SLASH$plId",
                    title = title,
                    subtitle = subtitle,
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = resolveAccessibleArtworkUri(
                        cover,
                        targetPackage,
                        R.drawable.ic_auto_tab_collection
                    ),
                    groupTitle = GROUP_PLAYLISTS_FOR_YOU,
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        } else {
            loadAllAvailablePlaylists().take(10).forEach { playlist ->
                items += TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_USER_PLAYLIST_SLASH${playlist.id}",
                    title = playlist.name,
                    subtitle = if (playlist.tracks.size == 1) "1 canción" else "${playlist.tracks.size} canciones",
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = resolveAccessibleArtworkUri(
                        playlist.coverUris.firstOrNull(),
                        targetPackage,
                        R.drawable.ic_auto_tab_collection
                    ),
                    groupTitle = GROUP_PLAYLISTS_FOR_YOU,
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        }

        // Grupo 2 — "Éxitos del momento" (YouTube Music vía MetadataProvider)
        val chartTracks = enrichFavorites(loadChartTracksForInicio())
        chartTracks.forEach { track ->
            items += track.toMediaItem(
                mediaIdOverride = "$PREFIX_DZ_CHART_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                groupTitle = GROUP_TRENDING_HITS,
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playbackContextType = CONTEXT_RECOMMENDED,
                playbackContextId = NODE_TAB_INICIO,
                playbackContextTitle = GROUP_TRENDING_HITS
            )
        }

        // Grupo 3 — "Álbumes destacados" (YouTube Music vía MetadataProvider)
        val chartAlbums = if (!prefs.isOfflineMode) {
            runCatching { repository.fetchChartAlbums(limit = 15).getOrDefault(emptyList()) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        if (chartAlbums.isNotEmpty()) {
            chartAlbums.forEach { album ->
                val browseId = album.browseId.trim().takeIf { it.isNotEmpty() } ?: return@forEach
                val albumId = browseId.hashCode().toLong() and 0x7FFFFFFFL
                val title = album.title.trim().ifBlank { "Álbum" }
                val artistName = album.subtitle.ifBlank { "Álbum" }
                val cover = album.artworkUri
                cachedCatalogAlbumTitles[albumId] = title
                cachedCatalogAlbumBrowseIds[albumId] = browseId
                if (!cover.isNullOrBlank()) cachedCatalogAlbumCovers[albumId] = cover
                items += TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_DZ_ALBUM_SLASH$albumId",
                    title = title,
                    subtitle = artistName,
                    mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                    artworkUri = resolveAccessibleArtworkUri(
                        cover,
                        targetPackage,
                        R.drawable.ic_auto_tab_local
                    ),
                    groupTitle = GROUP_FEATURED_ALBUMS,
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        } else {
            buildAlbumGroups().take(10).forEach { entry ->
                items += TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_ALBUM_SLASH${encodeMediaSegment(entry.key)}",
                    title = entry.title,
                    subtitle = entry.subtitle,
                    mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                    artworkUri = resolveAccessibleArtworkUri(
                        entry.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_local
                    ),
                    groupTitle = GROUP_FEATURED_ALBUMS,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        }

        return items
    }

    private suspend fun buildMoodGenreTabItems(targetPackage: String?): List<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val entries = linkedMapOf<String, MoodGenreAutoEntry>()

        val moods: List<MoodMoment> = if (!prefs.isOfflineMode) {
            runCatching { repository.fetchYouTubeMoodCategories().getOrDefault(emptyList()) }
                .getOrDefault(emptyList())
                .ifEmpty { HybridMusicRepository.DEFAULT_MOOD_MOMENTS }
        } else {
            HybridMusicRepository.DEFAULT_MOOD_MOMENTS
        }

        moods.forEach { mood ->
            val normalized = mood.title.trim().lowercase(Locale.ROOT)
            val alreadyPresent = entries.values.any {
                it.title.trim().lowercase(Locale.ROOT) == normalized
            }
            if (!alreadyPresent) {
                val entryId = toStableGroupKey(mood.id.ifBlank { mood.title })
                val cover = mood.primaryArtworkUri?.takeIf { it.isNotBlank() }
                entries[entryId] = MoodGenreAutoEntry(
                    id = entryId,
                    title = mood.title,
                    query = mood.title.ifBlank { mood.ytMusicQuery },
                    artworkUri = cover,
                    isGlobalCharts = CatalogIds.isChartsMoodId(mood.browseId)
                )
            }
        }

        cachedMoodGenreEntries.clear()
        entries.values.forEach { cachedMoodGenreEntries[it.id] = it }

        return entries.values.map { entry ->
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$PREFIX_MOOD_GENRE_SLASH${encodeMediaSegment(entry.id)}",
                title = entry.title,
                subtitle = "Explorar playlists",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                artworkUri = resolveAccessibleArtworkUri(
                    entry.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_collection
                ),
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }
    }

    private suspend fun buildMoodGenrePlaylists(
        moodId: String,
        targetPackage: String?
    ): List<MediaItem> {
        val entry = cachedMoodGenreEntries[moodId]
        val query = entry?.query?.ifBlank { entry.title }
            ?: moodId.replace('_', ' ').trim().ifBlank { "Hits" }

        val items = mutableListOf<MediaItem>()
        if (entry?.isGlobalCharts == true) {
            val chartPlaylists = runCatching {
                repository.fetchChartPlaylists(limit = 15).getOrDefault(emptyList())
            }.getOrDefault(emptyList())
            chartPlaylists.forEach { pl ->
                val browseId = pl.browseId.trim().takeIf { it.isNotEmpty() } ?: return@forEach
                val plId = browseId.hashCode().toLong() and 0x7FFFFFFFL
                val title = pl.title.trim().ifBlank { "Playlist" }
                val subtitle = pl.subtitle.ifBlank { "YouTube Music" }
                val cover = pl.artworkUri
                cachedCatalogPlaylistTitles[plId] = title
                cachedCatalogPlaylistBrowseIds[plId] = browseId
                if (!cover.isNullOrBlank()) cachedCatalogPlaylistCovers[plId] = cover
                items += TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_DZ_PLAYLIST_SLASH$plId",
                    title = title,
                    subtitle = subtitle,
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = resolveAccessibleArtworkUri(cover, targetPackage, R.drawable.ic_auto_tab_collection),
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
            if (items.isNotEmpty()) return items
        }

        val playlists = runCatching {
            repository.fetchPlaylistsForQuery(query = query, limit = 18).getOrDefault(emptyList())
        }.getOrDefault(emptyList())

        playlists.forEach { item ->
            val browseId = item.browseId.trim().takeIf { it.isNotEmpty() } ?: return@forEach
            val plId = browseId.hashCode().toLong() and 0x7FFFFFFFL
            cachedCatalogPlaylistTitles[plId] = item.title
            cachedCatalogPlaylistBrowseIds[plId] = browseId
            if (!item.artworkUri.isNullOrBlank()) cachedCatalogPlaylistCovers[plId] = item.artworkUri
            items += TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$PREFIX_DZ_PLAYLIST_SLASH$plId",
                title = item.title,
                subtitle = item.subtitle.ifBlank { "YouTube Music" },
                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = resolveAccessibleArtworkUri(
                    item.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_collection
                ),
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }

        if (items.isEmpty()) {
            // Respaldo a playlists del usuario/locales si no hay conexión o el género no devolvió resultados
            return loadAllAvailablePlaylists().take(12).map { pl ->
                TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_USER_PLAYLIST_SLASH${pl.id}",
                    title = pl.name,
                    subtitle = if (pl.tracks.size == 1) "1 canción" else "${pl.tracks.size} canciones",
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = resolveAccessibleArtworkUri(
                        pl.coverUris.firstOrNull(),
                        targetPackage,
                        R.drawable.ic_auto_tab_collection
                    ),
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        }
        return items
    }

    private suspend fun buildCatalogPlaylistTrackItems(
        playlistId: Long?,
        targetPackage: String?
    ): List<MediaItem> {
        if (playlistId == null || playlistId <= 0L) return emptyList()
        val tracks = enrichFavorites(loadCatalogPlaylistTracks(playlistId))
        val playlistTitle = cachedCatalogPlaylistTitles[playlistId] ?: "Playlist"
        return tracks.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_DZ_PLAYLIST_SLASH$playlistId$SEGMENT_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_PLAYLIST,
                playbackContextId = "$PREFIX_DZ_PLAYLIST_SLASH$playlistId",
                playbackContextTitle = playlistTitle
            )
        }
    }

    private suspend fun buildCatalogAlbumTrackItems(
        albumId: Long?,
        targetPackage: String?
    ): List<MediaItem> {
        if (albumId == null || albumId <= 0L) return emptyList()
        val tracks = enrichFavorites(loadCatalogAlbumTracks(albumId))
        val albumTitle = cachedCatalogAlbumTitles[albumId] ?: "Álbum"
        return tracks.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_DZ_ALBUM_SLASH$albumId$SEGMENT_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_ALBUM,
                playbackContextId = "$PREFIX_DZ_ALBUM_SLASH$albumId",
                playbackContextTitle = albumTitle
            )
        }
    }

    private suspend fun loadChartTracksForInicio(): List<Track> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val tracks = if (!prefs.isOfflineMode) {
            runCatching { repository.fetchGlobalHitsTracks(limit = 15).getOrDefault(emptyList()) }
                .getOrDefault(emptyList())
        } else {
            runCatching { repository.getCachedGlobalHitsTracks() }.getOrDefault(emptyList())
        }
        val resolved = tracks.ifEmpty {
            cachedChartTracks.ifEmpty { loadRecommendedTracks() }
        }.take(15)
        cachedChartTracks = resolved
        indexContainerInGlobalCache(CONTAINER_INICIO_CHARTS, resolved)
        return resolved
    }

    private suspend fun loadExploreTrendingTracks(): List<Track> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val inicioIds = cachedChartTracks.ifEmpty {
            runCatching { repository.getCachedGlobalHitsTracks() }.getOrDefault(emptyList()).take(15)
        }.map { it.id }.toSet()

        val remotePool = if (!prefs.isOfflineMode) {
            runCatching { repository.fetchGlobalHitsTracks(limit = 35).getOrDefault(emptyList()) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val distinctTrending = remotePool.filterNot { it.id in inicioIds }.take(15)
        val resolved = when {
            distinctTrending.isNotEmpty() -> distinctTrending
            cachedExploreTracks.isNotEmpty() -> cachedExploreTracks
            else -> loadRotationTracks().filterNot { it.id in inicioIds }.ifEmpty { loadRecentTracks() }.take(15)
        }
        cachedExploreTracks = resolved
        indexContainerInGlobalCache(CONTAINER_EXPLORAR_TRENDS, resolved)
        return resolved
    }

    private suspend fun loadCatalogPlaylistTracks(playlistId: Long): List<Track> {
        cachedCatalogPlaylistTracks[playlistId]?.takeIf { it.isNotEmpty() }?.let { cached ->
            indexContainerInGlobalCache("$PREFIX_DZ_PLAYLIST_SLASH$playlistId", cached)
            return cached
        }
        val browseId = cachedCatalogPlaylistBrowseIds[playlistId]
            ?: "${CatalogIds.LEGACY_PLAYLIST_PREFIX}$playlistId"
        val loaded = runCatching {
            repository.fetchCuratedPlaylistDetail(
                playlist = com.example.data.repository.MoodPlaylistItem(
                    browseId = browseId,
                    title = cachedCatalogPlaylistTitles[playlistId].orEmpty(),
                    subtitle = "",
                    artworkUri = cachedCatalogPlaylistCovers[playlistId]
                ),
                maxTracks = 50
            ).getOrNull()?.tracks.orEmpty()
        }.getOrDefault(emptyList())
        if (loaded.isNotEmpty()) {
            cachedCatalogPlaylistTracks[playlistId] = loaded
            indexContainerInGlobalCache("$PREFIX_DZ_PLAYLIST_SLASH$playlistId", loaded)
        }
        return loaded
    }

    private suspend fun loadCatalogAlbumTracks(albumId: Long): List<Track> {
        cachedCatalogAlbumTracks[albumId]?.takeIf { it.isNotEmpty() }?.let { cached ->
            indexContainerInGlobalCache("$PREFIX_DZ_ALBUM_SLASH$albumId", cached)
            return cached
        }
        val browseId = cachedCatalogAlbumBrowseIds[albumId]
            ?: "${CatalogIds.LEGACY_ALBUM_PREFIX}$albumId"
        val detail = runCatching {
            repository.fetchCuratedPlaylistDetail(
                playlist = com.example.data.repository.MoodPlaylistItem(
                    browseId = browseId,
                    title = cachedCatalogAlbumTitles[albumId].orEmpty(),
                    subtitle = "",
                    artworkUri = cachedCatalogAlbumCovers[albumId]
                ),
                maxTracks = 50
            ).getOrNull()
        }.getOrNull()
        if (detail != null) {
            if (detail.title.isNotBlank()) cachedCatalogAlbumTitles[albumId] = detail.title
            if (!detail.artworkUri.isNullOrBlank()) cachedCatalogAlbumCovers[albumId] = detail.artworkUri
            if (detail.tracks.isNotEmpty()) {
                cachedCatalogAlbumTracks[albumId] = detail.tracks
                indexContainerInGlobalCache("$PREFIX_DZ_ALBUM_SLASH$albumId", detail.tracks)
                return detail.tracks
            }
        }
        return emptyList()
    }

    private suspend fun buildRecientesItems(targetPackage: String?): List<MediaItem> {
        val recentTracks = enrichFavorites(loadRecentTracks())
        return recentTracks.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_RECENT_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playbackContextType = CONTEXT_RECENT,
                playbackContextId = NODE_RECENT,
                playbackContextTitle = "Recientes"
            )
        }
    }

    private suspend fun buildExplorarItems(targetPackage: String?): List<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val items = mutableListOf<MediaItem>()

        // Grupo 1 — "Lanzamientos y álbumes" (YouTube Music vía MetadataProvider)
        val releases = if (!prefs.isOfflineMode) {
            runCatching { repository.fetchEditorialReleases(limit = 15).getOrDefault(emptyList()) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        if (releases.isNotEmpty()) {
            releases.forEach { album ->
                val browseId = album.browseId.trim().takeIf { it.isNotEmpty() } ?: return@forEach
                val albumId = browseId.hashCode().toLong() and 0x7FFFFFFFL
                val title = album.title.trim().ifBlank { "Álbum" }
                val artistName = album.subtitle.ifBlank { "Lanzamiento" }
                val cover = album.artworkUri
                cachedCatalogAlbumTitles[albumId] = title
                cachedCatalogAlbumBrowseIds[albumId] = browseId
                if (!cover.isNullOrBlank()) cachedCatalogAlbumCovers[albumId] = cover
                items += TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_DZ_ALBUM_SLASH$albumId",
                    title = title,
                    subtitle = artistName,
                    mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                    artworkUri = resolveAccessibleArtworkUri(
                        cover,
                        targetPackage,
                        R.drawable.ic_auto_tab_local
                    ),
                    groupTitle = GROUP_NEW_RELEASES,
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        } else {
            buildAlbumGroups().take(12).forEach { entry ->
                items += TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_ALBUM_SLASH${encodeMediaSegment(entry.key)}",
                    title = entry.title,
                    subtitle = entry.subtitle,
                    mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                    artworkUri = resolveAccessibleArtworkUri(
                        entry.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_local
                    ),
                    groupTitle = GROUP_NEW_RELEASES,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        }

        // Grupo 2 — "Tendencias" (distintas a las primeras de Inicio)
        val trendingTracks = enrichFavorites(loadExploreTrendingTracks())
        trendingTracks.forEach { track ->
            items += track.toMediaItem(
                mediaIdOverride = "$PREFIX_DZ_EXPLORE_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                groupTitle = GROUP_EXPLORE_TRENDING,
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playbackContextType = CONTEXT_RECOMMENDED,
                playbackContextId = NODE_TAB_EXPLORAR,
                playbackContextTitle = GROUP_EXPLORE_TRENDING
            )
        }

        return items
    }

    private suspend fun buildBibliotecaItems(targetPackage: String?): List<MediaItem> {
        val favoriteTracks = loadFavoriteTracks()
        val favCover = favoriteTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
        val followedCount = runCatching {
            repository.getFollowedArtistsOnce().size
        }.getOrDefault(0)
        return listOf(
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_MY_PLAYLISTS,
                title = "Mis playlists",
                subtitle = "Listas guardadas y YouTube Music",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                artworkUri = drawableResourceUri(R.drawable.ic_auto_tab_collection),
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            ),
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_FAVORITES,
                title = "Canciones que me gustan",
                subtitle = if (favoriteTracks.isNotEmpty()) "${favoriteTracks.size} pistas" else "Tus me gusta",
                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = resolveAccessibleArtworkUri(
                    favCover,
                    targetPackage,
                    R.drawable.ic_zune_favorite_on
                ),
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            ),
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_FOLLOWED_ARTISTS,
                title = "Artistas seguidos",
                subtitle = if (followedCount > 0) "$followedCount seguidos" else "Artistas de tu biblioteca",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS,
                artworkUri = drawableResourceUri(R.drawable.ic_auto_tab_moments),
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            ),
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_SONGS,
                title = "Canciones",
                subtitle = "Biblioteca local y descargas",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                artworkUri = drawableResourceUri(R.drawable.ic_auto_tab_music),
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        )
    }

    private suspend fun buildMyPlaylistsItems(targetPackage: String?): List<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val items = mutableListOf<MediaItem>()
        val seenTitles = HashSet<String>()
        val seenBrowseIds = HashSet<String>()

        val localPlaylists = loadAllAvailablePlaylists()
        localPlaylists.forEach { playlist ->
            val key = playlist.id.toString()
            seenTitles.add(playlist.name.trim().lowercase(Locale.ROOT))
            playlist.sourceBrowseId?.trim()?.takeIf { it.isNotEmpty() }?.let(seenBrowseIds::add)
            val trackCount = playlist.tracks.size
            items += TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$PREFIX_USER_PLAYLIST_SLASH$key",
                title = playlist.name,
                subtitle = if (trackCount == 1) "1 canción" else "$trackCount canciones",
                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = resolveAccessibleArtworkUri(
                    playlist.coverUris.firstOrNull(),
                    targetPackage,
                    R.drawable.ic_auto_tab_collection
                ),
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }

        if (!prefs.isOfflineMode && prefs.hasPersistedYouTubeSession) {
            val remotePlaylists = runCatching {
                youTubeMusicClient.fetchAuthenticatedUserPlaylists(
                    maxPlaylists = 15,
                    maxTracksPerPlaylist = 50
                ).getOrDefault(emptyList())
            }.getOrDefault(emptyList())
            remotePlaylists.forEach { remote ->
                val normTitle = remote.title.trim().lowercase(Locale.ROOT)
                if (remote.browseId in seenBrowseIds || normTitle in seenTitles) return@forEach
                val key = "$REMOTE_USER_PLAYLIST_PREFIX${remote.browseId}"
                cachedRemoteUserPlaylists[key] = remote
                seenBrowseIds.add(remote.browseId)
                seenTitles.add(normTitle)
                val trackCount = remote.tracks.size
                val subtitle = when {
                    trackCount == 1 -> "1 canción · YouTube Music"
                    trackCount > 1 -> "$trackCount canciones · YouTube Music"
                    remote.subtitle.isNotBlank() -> remote.subtitle
                    else -> "YouTube Music"
                }
                items += TrackMediaMapper.buildBrowsableFolder(
                    mediaId = "$PREFIX_USER_PLAYLIST_SLASH${encodeMediaSegment(key)}",
                    title = remote.title,
                    subtitle = subtitle,
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    artworkUri = resolveAccessibleArtworkUri(
                        remote.artworkUri ?: remote.tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                        targetPackage,
                        R.drawable.ic_auto_tab_collection
                    ),
                    browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                    singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            }
        }

        return items
    }

    private suspend fun resolveUserPlaylistTitleAndTracks(key: String): Pair<String, List<Track>>? {
        val numericId = key.toLongOrNull()
        if (numericId != null) {
            val playlist = findPlaylistById(numericId) ?: return null
            return playlist.name to playlist.tracks
        }
        val remote = cachedRemoteUserPlaylists[key] ?: return null
        return remote.title to remote.tracks
    }

    private suspend fun buildUserPlaylistTrackItems(
        key: String,
        targetPackage: String?
    ): List<MediaItem> {
        val resolved = resolveUserPlaylistTitleAndTracks(key) ?: return emptyList()
        val encodedKey = encodeMediaSegment(key)
        val enriched = enrichFavorites(resolved.second)
        indexContainerInGlobalCache("$PREFIX_USER_PLAYLIST_SLASH$key", enriched)
        return enriched.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_USER_PLAYLIST_SLASH$encodedKey$SEGMENT_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_PLAYLIST,
                playbackContextId = "$PREFIX_USER_PLAYLIST_SLASH$key",
                playbackContextTitle = resolved.first
            )
        }
    }

    private suspend fun buildPlaylistTrackItems(
        playlistId: Long?,
        targetPackage: String?
    ): List<MediaItem> {
        if (playlistId == null) return emptyList()
        val playlist = findPlaylistById(playlistId) ?: return emptyList()
        val enriched = enrichFavorites(playlist.tracks)
        indexContainerInGlobalCache("$PREFIX_USER_PLAYLIST_SLASH${playlist.id}", enriched)
        return enriched.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_PLAYLIST_SLASH${playlist.id}$SEGMENT_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_PLAYLIST,
                playbackContextId = playlist.id.toString(),
                playbackContextTitle = playlist.name
            )
        }
    }

    private suspend fun buildFavoriteTrackItems(targetPackage: String?): List<MediaItem> {
        val favorites = loadFavoriteTracks()
        indexContainerInGlobalCache(CONTAINER_BIBLIOTECA_FAVORITES, favorites)
        return favorites.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_FAVORITE_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_FAVORITES,
                playbackContextId = NODE_FAVORITES,
                playbackContextTitle = "Canciones que me gustan"
            )
        }
    }

    private fun buildRecommendedTrackItems(
        tracks: List<Track>,
        targetPackage: String?
    ): List<MediaItem> {
        cachedRecommendedTracks = tracks
        return tracks.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_RECOMMENDED_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_RECOMMENDED,
                playbackContextId = NODE_ROOT,
                playbackContextTitle = GROUP_FEATURED_SONGS
            )
        }
    }

    private suspend fun buildSongsItems(
        targetPackage: String?,
        offlineOnly: Boolean = false
    ): List<MediaItem> {
        val tracks = if (offlineOnly) {
            enrichFavorites(loadLocalAndDownloadedTracks())
        } else {
            loadSongsPool()
        }
        indexContainerInGlobalCache(CONTAINER_BIBLIOTECA_SONGS, tracks)
        return tracks.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_SONGS_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_SONGS,
                playbackContextId = NODE_SONGS,
                playbackContextTitle = "Canciones"
            )
        }
    }

    private suspend fun loadAlbumFolders(targetPackage: String?): List<MediaItem> {
        val groups = buildAlbumGroups()
        return groups.map { entry ->
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$PREFIX_ALBUM_SLASH${encodeMediaSegment(entry.key)}",
                title = entry.title,
                subtitle = entry.subtitle,
                mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
                artworkUri = resolveAccessibleArtworkUri(
                    entry.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_local
                ),
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }
    }

    private suspend fun buildAlbumTrackItems(
        albumId: String,
        targetPackage: String?
    ): List<MediaItem> {
        val entry = findOrBuildAlbumGroup(albumId) ?: return emptyList()
        val enriched = enrichFavorites(entry.tracks)
        indexContainerInGlobalCache("$PREFIX_ALBUM_SLASH${entry.key}", enriched)
        return enriched.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_ALBUM_SLASH${encodeMediaSegment(entry.key)}$SEGMENT_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_ALBUM,
                playbackContextId = entry.key,
                playbackContextTitle = entry.title
            )
        }
    }

    private suspend fun loadArtistFolders(
        targetPackage: String?,
        includeFollowedOnlyFirst: Boolean = false
    ): List<MediaItem> {
        val groups = buildArtistGroups(prioritizeFollowed = includeFollowedOnlyFirst)
        return groups.map { entry ->
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$PREFIX_ARTIST_SLASH${encodeMediaSegment(entry.key)}",
                title = entry.title,
                subtitle = entry.subtitle,
                mediaType = MediaMetadata.MEDIA_TYPE_ARTIST,
                artworkUri = resolveAccessibleArtworkUri(
                    entry.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_moments
                ),
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }
    }

    private suspend fun buildArtistTrackItems(
        artistId: String,
        targetPackage: String?
    ): List<MediaItem> {
        val entry = findOrBuildArtistGroup(artistId) ?: return emptyList()
        val enriched = enrichFavorites(entry.tracks)
        indexContainerInGlobalCache("$PREFIX_ARTIST_SLASH${entry.key}", enriched)
        return enriched.map { track ->
            track.toMediaItem(
                mediaIdOverride = "$PREFIX_ARTIST_SLASH${encodeMediaSegment(entry.key)}$SEGMENT_TRACK${encodeMediaSegment(track.id)}",
                artworkUriOverride = resolveAccessibleArtworkUri(
                    track.artworkUri,
                    targetPackage,
                    R.drawable.ic_auto_tab_music
                ),
                contentStyleHint = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playbackContextType = CONTEXT_ARTIST,
                playbackContextId = entry.key,
                playbackContextTitle = entry.title
            )
        }
    }

    private suspend fun buildAlbumGroups(): List<AutoGroupEntry> {
        val pool = loadSongsPool()
        val grouped = linkedMapOf<String, MutableList<Track>>()
        pool.forEach { track ->
            val albumName = track.album.trim()
            if (albumName.isNotEmpty() &&
                !albumName.equals("Álbum desconocido", ignoreCase = true) &&
                !albumName.equals("Desconocido", ignoreCase = true)
            ) {
                grouped.getOrPut(albumName) { mutableListOf() }.add(track)
            }
        }
        val entries = grouped.entries.map { (albumTitle, tracks) ->
            val key = toStableGroupKey(albumTitle)
            AutoGroupEntry(
                key = key,
                title = albumTitle,
                subtitle = "${tracks.firstOrNull()?.artist ?: "Varios"} · ${tracks.size} pistas",
                artworkUri = tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                tracks = tracks.distinctBy { it.id }
            )
        }.sortedByDescending { it.tracks.size }

        cachedAlbumGroups.clear()
        entries.forEach { cachedAlbumGroups[it.key] = it }
        return entries
    }

    private suspend fun findOrBuildAlbumGroup(albumId: String): AutoGroupEntry? {
        cachedAlbumGroups[albumId]?.let { return it }
        buildAlbumGroups()
        return cachedAlbumGroups[albumId]
    }

    private suspend fun buildArtistGroups(prioritizeFollowed: Boolean = false): List<AutoGroupEntry> {
        val followedArtists = runCatching { repository.getFollowedArtistsOnce() }.getOrDefault(emptyList())
        val pool = loadSongsPool()
        val grouped = linkedMapOf<String, MutableList<Track>>()
        pool.forEach { track ->
            val artistName = track.artist.trim()
            if (artistName.isNotEmpty() &&
                !artistName.equals("Artista desconocido", ignoreCase = true)
            ) {
                grouped.getOrPut(artistName) { mutableListOf() }.add(track)
            }
        }

        val entriesByKey = linkedMapOf<String, AutoGroupEntry>()

        // Primero añadimos todos los artistas seguidos desde Room (`followed_artists`)
        followedArtists.forEach { followed ->
            val cleanName = followed.name.trim()
            if (cleanName.isEmpty()) return@forEach
            val key = toStableGroupKey(cleanName)
            val matchedTracks = grouped.entries
                .firstOrNull { it.key.equals(cleanName, ignoreCase = true) }
                ?.value
                ?.distinctBy { it.id }
                .orEmpty()
            val subtitle = when {
                matchedTracks.size == 1 -> "Seguido · 1 pista"
                matchedTracks.size > 1 -> "Seguido · ${matchedTracks.size} pistas"
                else -> "Artista seguido"
            }
            entriesByKey[key] = AutoGroupEntry(
                key = key,
                title = cleanName,
                subtitle = subtitle,
                artworkUri = followed.thumbnailUrl?.takeIf { it.isNotBlank() }
                    ?: matchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                tracks = matchedTracks
            )
        }

        val libraryEntries = grouped.entries.map { (artistTitle, tracks) ->
            val key = toStableGroupKey(artistTitle)
            AutoGroupEntry(
                key = key,
                title = artistTitle,
                subtitle = if (tracks.size == 1) "1 pista" else "${tracks.size} pistas",
                artworkUri = tracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri,
                tracks = tracks.distinctBy { it.id }
            )
        }.sortedByDescending { it.tracks.size }

        libraryEntries.forEach { entry ->
            entriesByKey.putIfAbsent(entry.key, entry)
        }

        val ordered = if (prioritizeFollowed) {
            entriesByKey.values.toList()
        } else {
            entriesByKey.values.sortedByDescending { it.tracks.size }
        }

        cachedArtistGroups.clear()
        ordered.forEach { cachedArtistGroups[it.key] = it }
        return ordered
    }

    private suspend fun findOrBuildArtistGroup(artistId: String): AutoGroupEntry? {
        val existing = cachedArtistGroups[artistId] ?: run {
            buildArtistGroups(prioritizeFollowed = true)
            cachedArtistGroups[artistId]
        } ?: return null

        if (existing.tracks.isNotEmpty()) return existing

        val prefs = preferencesDataStore.preferencesFlow.first()
        if (prefs.isOfflineMode) return existing

        val fetchedTracks = runCatching {
            repository.fetchArtistTopTracksForAuto(
                artistName = existing.title,
                limit = 20
            )
        }.getOrDefault(emptyList())
        if (fetchedTracks.isEmpty()) return existing

        val enrichedEntry = existing.copy(
            tracks = fetchedTracks,
            subtitle = if (fetchedTracks.size == 1) "1 pista" else "${fetchedTracks.size} pistas",
            artworkUri = existing.artworkUri ?: fetchedTracks.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
        )
        cachedArtistGroups[artistId] = enrichedEntry
        return enrichedEntry
    }

    private fun toStableGroupKey(raw: String): String {
        val slug = raw.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(40)
        val hash = Integer.toHexString(raw.trim().lowercase(Locale.ROOT).hashCode())
        return if (slug.isNotEmpty()) "${slug}_$hash" else "grp_$hash"
    }

    private suspend fun loadRecommendedTracks(): List<Track> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val recent = loadRecentTracks()
        val favorites = loadFavoriteTracks()
        val snapshot = runCatching { repository.loadHomeFeedSnapshot() }.getOrNull()

        val combined = if (prefs.isOfflineMode) {
            val localPool = loadLocalAndDownloadedTracks()
            (recent.filter { it.isLocal } + favorites + localPool)
        } else {
            (
                recent +
                    favorites +
                    snapshot?.mostPlayedTracks.orEmpty() +
                    snapshot?.onlineRecommendations.orEmpty() +
                    cachedRotationItems
                )
        }.distinctBy { it.id }.take(15)

        val fallback = if (combined.isEmpty()) {
            loadLocalAndDownloadedTracks().take(15)
        } else {
            combined
        }
        return enrichFavorites(fallback)
    }

    private suspend fun loadFavoriteTracks(): List<Track> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val favorites = runCatching { repository.getFavoriteTracksOnce() }.getOrDefault(emptyList())
        if (!prefs.isOfflineMode) {
            return favorites.map { it.copy(isFavorite = true) }
        }
        val downloaded = repository.getDownloadedYouTubeTracksOnce().map { it.track }
        val downloadedById = downloaded.associateBy { it.id }
        val downloadedByVideoId = downloaded.mapNotNull { t -> t.videoId?.let { it to t } }.toMap()
        return favorites.mapNotNull { track ->
            when {
                track.isLocal -> track.copy(isFavorite = true)
                downloadedById.containsKey(track.id) -> downloadedById[track.id]?.copy(isFavorite = true)
                track.videoId != null && downloadedByVideoId.containsKey(track.videoId) ->
                    downloadedByVideoId[track.videoId]?.copy(isFavorite = true)
                else -> null
            }
        }
    }

    private suspend fun loadSongsPool(): List<Track> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val localAndDownloaded = loadLocalAndDownloadedTracks()
        if (prefs.isOfflineMode) {
            return enrichFavorites(localAndDownloaded)
        }
        val recent = loadRecentTracks()
        val favorites = loadFavoriteTracks()
        val playlistTracks = loadAllAvailablePlaylists().flatMap { it.tracks }
        return enrichFavorites(
            (favorites + recent + playlistTracks + localAndDownloaded).distinctBy { it.id }
        ).take(200)
    }

    private suspend fun enrichFavorites(tracks: List<Track>): List<Track> {
        val favIds = if (hasObservedFavorites) {
            favoriteTrackIds
        } else {
            runCatching { repository.getFavoriteTracksOnce().map { it.id }.toSet() }
                .getOrDefault(emptySet())
        }
        if (favIds.isEmpty()) return tracks
        return tracks.map { track ->
            val fav = track.id in favIds
            if (track.isFavorite == fav) track else track.copy(isFavorite = fav)
        }
    }

    private suspend fun loadRotationTracks(): List<Track> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        if (prefs.isOfflineMode) {
            return loadLocalAndDownloadedTracks().take(20)
        }
        val seed = prefs.favoriteArtists.firstOrNull()?.name ?: "Tame Impala"
        val tracks = repository.searchYouTubeTracks(seed, limit = 15).getOrDefault(emptyList())
        if (tracks.isNotEmpty()) {
            cachedRotationItems.clear()
            cachedRotationItems.addAll(tracks)
            return tracks
        }
        return cachedRotationItems.ifEmpty { loadLocalAndDownloadedTracks().take(15) }
    }

    private suspend fun loadRecentTracks(): List<Track> {
        val cached = playbackCache.recentTracks.value
        val dbRecent = runCatching { repository.getRecentlyPlayedOnce(limit = 25) }.getOrDefault(emptyList())
        val merged = (cached + dbRecent).distinctBy { it.id }
        if (merged.isNotEmpty()) return merged
        return loadLocalAndDownloadedTracks().take(15)
    }

    private suspend fun loadLocalAndDownloadedTracks(): List<Track> {
        val downloaded = repository.getDownloadedYouTubeTracksOnce().map { it.track }
        val local = runCatching { repository.scanDeviceTracks() }.getOrDefault(emptyList())
        return (downloaded + local).distinctBy { it.id }
    }

    private fun resolveAccountKey(prefs: ZuneUserPreferences): String {
        return when {
            prefs.hasPersistedYouTubeSession && prefs.userEmail.isNotBlank() -> prefs.userEmail.lowercase()
            prefs.hasPersistedYouTubeSession -> "ytm_account"
            else -> "local"
        }
    }

    private suspend fun loadAllAvailablePlaylists(): List<HybridPlaylist> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val primaryKey = resolveAccountKey(prefs)
        // observePlaylists(primaryKey) en Room ya incluye tanto :accountKey como 'shared'
        val primaryPlaylists = repository.getPlaylistsOnce(primaryKey)
        val extraLocal = if (primaryKey != "local") {
            repository.getPlaylistsOnce("local")
        } else {
            emptyList()
        }
        val merged = (primaryPlaylists + extraLocal).distinctBy { it.id }

        val effectivePlaylists = if (prefs.isOfflineMode) {
            val downloaded = repository.getDownloadedYouTubeTracksOnce().map { it.track }
            val downloadedById = downloaded.associateBy { it.id }
            val downloadedByVideoId = downloaded.mapNotNull { t -> t.videoId?.let { it to t } }.toMap()
            merged.mapNotNull { pl ->
                val offlineTracks = pl.tracks.mapNotNull { track ->
                    when {
                        track.isLocal -> track
                        downloadedById.containsKey(track.id) -> downloadedById[track.id]
                        track.videoId != null && downloadedByVideoId.containsKey(track.videoId) ->
                            downloadedByVideoId[track.videoId]
                        else -> null
                    }
                }
                if (offlineTracks.isEmpty()) null else pl.copy(tracks = offlineTracks)
            }
        } else {
            merged
        }

        // Prioriza playlists favoritas/sincronizadas o con contenido reciente, SIN reordenar las pistas internas
        return effectivePlaylists.sortedWith(
            compareByDescending<HybridPlaylist> { it.isSyncedWithAccount || it.accountKey == ZuneDatabase.SHARED_ACCOUNT_KEY }
                .thenByDescending { it.updatedAtEpochMs }
        )
    }

    private suspend fun findPlaylistById(playlistId: Long): HybridPlaylist? {
        return loadAllAvailablePlaylists().firstOrNull { it.id == playlistId }
    }

    private suspend fun loadPlaylistFolders(
        targetPackage: String?,
        groupTitle: String?,
        favoritesFirst: Boolean
    ): List<MediaItem> {
        val playlists = loadAllAvailablePlaylists()
        val ordered = if (favoritesFirst) {
            playlists.sortedByDescending { it.isSyncedWithAccount || it.accountKey == ZuneDatabase.SHARED_ACCOUNT_KEY }
        } else {
            playlists
        }
        return ordered.map { playlist ->
            val trackCount = playlist.tracks.size
            val trackSubtitle = if (trackCount == 1) "1 canción" else "$trackCount canciones"
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$PREFIX_PLAYLIST_SLASH${playlist.id}",
                title = playlist.name,
                subtitle = trackSubtitle,
                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = resolveAccessibleArtworkUri(
                    playlist.coverUris.firstOrNull(),
                    targetPackage,
                    R.drawable.ic_auto_tab_collection
                ),
                groupTitle = groupTitle,
                browsableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                singleItemContentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }
    }

    /**
     * Garantiza que toda `artworkUri` entregada a Android Auto sea accesible entre procesos
     * (`https://`, `http://`, `content://` o `android.resource://`). Si recibe una ruta privada
     * `file://`, la copia a `cacheDir/auto_artwork/` y la sirve mediante `FileProvider`.
     */
    private fun resolveAccessibleArtworkUri(
        rawUri: String?,
        targetPackage: String?,
        @DrawableRes fallbackDrawableRes: Int? = null
    ): String? {
        val candidate = rawUri?.trim().orEmpty()
        if (candidate.isEmpty()) {
            return fallbackDrawableRes?.let(::drawableResourceUri)
        }
        if (
            candidate.startsWith("https://", ignoreCase = true) ||
            candidate.startsWith("http://", ignoreCase = true) ||
            candidate.startsWith("content://", ignoreCase = true) ||
            candidate.startsWith("android.resource://", ignoreCase = true)
        ) {
            return candidate
        }

        val localFile = when {
            candidate.startsWith("file://", ignoreCase = true) ->
                runCatching { Uri.parse(candidate).path?.let(::File) }.getOrNull()
            candidate.startsWith("/") -> File(candidate)
            else -> null
        }

        if (localFile != null && localFile.exists() && localFile.isFile && localFile.length() > 0L) {
            val exposed = runCatching {
                val artworkDir = File(cacheDir, AUTO_ARTWORK_DIR).apply { mkdirs() }
                val targetFile = if (localFile.parentFile?.canonicalPath == artworkDir.canonicalPath) {
                    localFile
                } else {
                    val ext = localFile.extension.takeIf { it.isNotBlank() && it.length <= 5 } ?: "img"
                    val cachedCopy = File(artworkDir, "art_${localFile.canonicalPath.hashCode().toUInt()}.$ext")
                    if (!cachedCopy.exists() || cachedCopy.length() != localFile.length()) {
                        localFile.inputStream().use { input ->
                            cachedCopy.outputStream().use { output -> input.copyTo(output) }
                        }
                    } else {
                        cachedCopy.setLastModified(System.currentTimeMillis())
                    }
                    cachedCopy
                }
                val contentUri = FileProvider.getUriForFile(
                    this,
                    "${packageName}.fileprovider",
                    targetFile
                )
                grantArtworkReadPermission(contentUri, targetPackage)
                contentUri.toString()
            }.getOrNull()
            if (exposed != null) return exposed
        }

        return fallbackDrawableRes?.let(::drawableResourceUri)
    }

    private fun grantArtworkReadPermission(contentUri: Uri, targetPackage: String?) {
        val packages = buildSet {
            targetPackage?.takeIf { it.isNotBlank() && it != packageName }?.let(::add)
            add(ANDROID_AUTO_PACKAGE)
        }
        packages.forEach { pkg ->
            runCatching {
                grantUriPermission(pkg, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private fun drawableResourceUri(@DrawableRes resId: Int): String {
        return Uri.Builder()
            .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
            .authority(resources.getResourcePackageName(resId))
            .appendPath(resources.getResourceTypeName(resId))
            .appendPath(resources.getResourceEntryName(resId))
            .build()
            .toString()
    }

    private fun <T> paginate(list: List<T>, page: Int, pageSize: Int): List<T> {
        if (list.isEmpty()) return emptyList()
        if (pageSize <= 0) return list
        val safePage = page.coerceAtLeast(0).toLong()
        val pageSizeLong = pageSize.toLong()
        val fromIndexLong = safePage * pageSizeLong
        if (fromIndexLong >= list.size.toLong()) return emptyList()
        val toIndexLong = minOf(list.size.toLong(), fromIndexLong + pageSizeLong)
        return list.subList(fromIndexLong.toInt(), toIndexLong.toInt())
    }

    private fun launchCancellableSetMediaItems(
        block: suspend () -> MediaSession.MediaItemsWithStartPosition
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        // Cancela de inmediato cualquier carga/resolución previa y reinicia estado de reintentos
        repository.cancelPendingStreamResolution()
        streamRenewalJob?.cancel()
        sponsorFetchJob?.cancel()
        cancelScheduledSponsorMessages()
        activeSponsorMediaId = null
        activeSponsorVideoId = null
        activePrefetchJob?.cancel()
        lastPrefetchedNextIndex = C.INDEX_UNSET
        secondaryPostStartJob?.cancel()
        activeSetMediaItemsJob?.cancel()
        activeSetMediaItemsFuture?.cancel(false)
        expiredStreamRetryCounts.clear()
        recentFailedResolutionAtMs.clear()
        recentForceRefreshAtMs.clear()
        // Si ExoPlayer quedó en buffering o con error previo, detenerlo evita hilos de carga residuales
        exoPlayer?.let { player ->
            if (player.playbackState == Player.STATE_BUFFERING || player.playerError != null) {
                player.stop()
            }
        }

        val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
        activeSetMediaItemsFuture = future
        val job = serviceScope.launch {
            try {
                val result = block()
                if (activeSetMediaItemsFuture === future && !future.isCancelled) {
                    future.set(result)
                }
            } catch (_: CancellationException) {
                future.cancel(false)
            } catch (t: Throwable) {
                if (activeSetMediaItemsFuture === future && !future.isCancelled) {
                    future.setException(t)
                }
            } finally {
                if (activeSetMediaItemsFuture === future) {
                    activeSetMediaItemsFuture = null
                }
            }
        }
        activeSetMediaItemsJob = job
        return future
    }

    private fun <T> CoroutineScope.asListenableFuture(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        launch {
            try {
                future.set(block())
            } catch (t: Throwable) {
                future.setException(t)
            }
        }
        return future
    }

    companion object {
        private const val CAST_FORWARD_WINDOW_COUNT = 2
        const val NODE_ROOT = "root"
        const val LEGACY_NODE_ROOT = "zune_root"
        const val NODE_TAB_INICIO = "inicio"
        const val NODE_TAB_EXPLORAR = "explorar"
        const val NODE_TAB_BIBLIOTECA = "biblioteca"
        const val NODE_QUEUE = "zune_queue"
        const val NODE_ROTATION = "zune_rotation"
        const val NODE_RECENT = "zune_recent"
        const val NODE_LOCAL = "zune_local"
        const val NODE_PLAYLISTS = "playlists"
        const val LEGACY_NODE_PLAYLISTS = "zune_playlists"
        const val NODE_PLAYLIST_PREFIX = "zune_playlist:"
        const val NODE_FAVORITES = "favorites"
        const val NODE_FAVORITE_PLAYLISTS = "favorite_playlists"
        const val NODE_MY_PLAYLISTS = "my_playlists"
        const val NODE_FOLLOWED_ARTISTS = "followed_artists"
        const val NODE_ALBUMS = "albums"
        const val NODE_ARTISTS = "artists"
        const val NODE_SONGS = "songs"

        private const val PREFIX_DZ_PLAYLIST_SLASH = "dz_playlist/"
        private const val PREFIX_DZ_ALBUM_SLASH = "dz_album/"
        private const val PREFIX_DZ_CHART_TRACK = "dz_chart_track/"
        private const val PREFIX_DZ_EXPLORE_TRACK = "dz_explore_track/"
        private const val PREFIX_MOOD_GENRE_SLASH = "mood_genre/"
        private const val PREFIX_USER_PLAYLIST_SLASH = "user_playlist/"
        private const val PREFIX_FAVORITE_TRACK = "favorite_track/"
        private const val REMOTE_USER_PLAYLIST_PREFIX = "ytm_"
        private const val PREFIX_PLAYLIST_SLASH = "playlist/"
        private const val PREFIX_FAVORITES_TRACK = "favorites/track/"
        private const val PREFIX_RECOMMENDED_TRACK = "recommended/track/"
        private const val PREFIX_RECENT_TRACK = "recent/track/"
        private const val PREFIX_ALBUM_SLASH = "album/"
        private const val PREFIX_ARTIST_SLASH = "artist/"
        private const val PREFIX_SONGS_TRACK = "songs/track/"
        private const val PREFIX_SONG_SLASH = "song/"
        private const val PREFIX_SEARCH_TRACK_SLASH = "search_track/"
        private const val PREFIX_SEARCH_SLASH = "search/"
        private const val PREFIX_YTM_TRACK = "ytm:"
        private const val SEGMENT_TRACK = "/track/"

        private const val CONTAINER_INICIO_CHARTS = "inicio_charts"
        private const val CONTAINER_EXPLORAR_TRENDS = "explorar_trends"
        private const val CONTAINER_BIBLIOTECA_FAVORITES = "biblioteca_favorites"
        private const val CONTAINER_BIBLIOTECA_SONGS = "biblioteca_songs"
        private const val CONTAINER_SEARCH_RESULTS = "search_results"

        private const val GROUP_PLAYLISTS_FOR_YOU = "Playlists para ti"
        private const val GROUP_TRENDING_HITS = "Éxitos del momento"
        private const val GROUP_FEATURED_ALBUMS = "Álbumes destacados"
        private const val GROUP_NEW_RELEASES = "Lanzamientos y álbumes"
        private const val GROUP_EXPLORE_TRENDING = "Tendencias"
        private const val GROUP_RECOMMENDED_PLAYLISTS = "Playlists recomendadas"
        private const val GROUP_FAVORITES = "Favoritos"
        private const val GROUP_FEATURED_SONGS = "Canciones destacadas"
        private const val GROUP_LIBRARY = "Biblioteca"

        const val CONTEXT_NONE = "NONE"
        const val CONTEXT_PLAYLIST = "PLAYLIST"
        const val CONTEXT_FAVORITES = "FAVORITES"
        const val CONTEXT_RECOMMENDED = "RECOMMENDED"
        const val CONTEXT_RECENT = "RECENT"
        const val CONTEXT_ALBUM = "ALBUM"
        const val CONTEXT_ARTIST = "ARTIST"
        const val CONTEXT_SONGS = "SONGS"
        const val CONTEXT_SEARCH = "search"
        const val CONTEXT_QUEUE = "QUEUE"
        private const val UNTITLED_TRACK_FALLBACK = "Pista sin título"

        const val COMMAND_TOGGLE_FAVORITE = "com.example.zune.COMMAND_TOGGLE_FAVORITE"
        const val COMMAND_TOGGLE_SHUFFLE = "com.example.zune.COMMAND_TOGGLE_SHUFFLE"
        const val COMMAND_CYCLE_REPEAT = "com.example.zune.COMMAND_CYCLE_REPEAT"
        const val COMMAND_SET_AUDIO_OUTPUT_DEVICE = "com.example.zune.COMMAND_SET_AUDIO_OUTPUT_DEVICE"
        const val COMMAND_UPDATE_TRACK_METADATA = "com.example.zune.COMMAND_UPDATE_TRACK_METADATA"
        const val COMMAND_SET_PLAYBACK_SPEED = "com.example.zune.COMMAND_SET_PLAYBACK_SPEED"
        const val COMMAND_SET_SHUFFLE_ORDER = "com.example.zune.COMMAND_SET_SHUFFLE_ORDER"
        const val COMMAND_SET_PODCAST_VIDEO_MODE = "com.example.zune.COMMAND_SET_PODCAST_VIDEO_MODE"
        const val COMMAND_SET_PODCAST_VIDEO_FOREGROUND = "com.example.zune.COMMAND_SET_PODCAST_VIDEO_FOREGROUND"
        const val EXTRA_PODCAST_VIDEO_ENABLED = "zune_podcast_video_enabled"
        const val EXTRA_PODCAST_VIDEO_FOREGROUND = "zune_podcast_video_foreground"
        const val EXTRA_SHUFFLE_ORDER = "zune_shuffle_order"
        const val EXTRA_PLAYBACK_SPEED = "zune_playback_speed"
        const val EXTRA_META_TRACK_ID = "zune_meta_track_id"
        const val EXTRA_META_TITLE = "zune_meta_title"
        const val EXTRA_META_ARTIST = "zune_meta_artist"
        const val EXTRA_META_ALBUM = "zune_meta_album"
        const val EXTRA_META_ARTWORK_URI = "zune_meta_artwork_uri"
        const val EXTRA_META_VIDEO_ID = "zune_meta_video_id"
        const val EXTRA_META_DURATION_MS = "zune_meta_duration_ms"
        const val EXTRA_AUDIO_DEVICE_ID = "zune_audio_device_id"
        const val EXTRA_RESET_TO_DEFAULT = "zune_reset_audio_device"

        const val SESSION_EXTRA_OUTPUT_NAME = "zune_active_output_name"
        const val SESSION_EXTRA_OUTPUT_TYPE = "zune_active_output_type"
        const val SESSION_EXTRA_IS_CASTING = "zune_is_casting"
        const val SESSION_EXTRA_CONTEXT_TYPE = "zune_playback_context_type"
        const val SESSION_EXTRA_CONTEXT_ID = "zune_playback_context_id"
        const val SESSION_EXTRA_CONTEXT_TITLE = "zune_playback_context_title"
        const val SESSION_EXTRA_PODCAST_VIDEO_MEDIA_ID = "zune_podcast_video_media_id"
        const val SESSION_EXTRA_PODCAST_HAS_VIDEO = "zune_podcast_has_video"
        const val SESSION_EXTRA_PODCAST_VIDEO_MODE = "zune_podcast_video_mode"

        private const val AUTO_EXTRA_CONTENT_STYLE_SUPPORTED =
            "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val AUTO_EXTRA_SEARCH_SUPPORTED =
            "android.media.browse.SEARCH_SUPPORTED"
        private const val AUTO_ARTWORK_DIR = "auto_artwork"
        private const val DISK_CACHE_PRUNE_DELAY_MS = 5_000L
        private const val MAX_SPONSOR_SEGMENTS_CACHE = 64
        private const val MAX_PLAYBACK_GUARD_CACHE = 64
        private const val MAX_SEARCH_RESULTS_CACHE = 16
        private const val MAX_TRACKS_BY_ID_CACHE = 400
        private const val MAX_CONTAINERS_CACHE = 48
        private const val MAX_CATALOG_META_CACHE = 64
        private const val MAX_CATALOG_TRACK_LIST_CACHE = 24
        private const val MAX_GROUP_ENTRIES_CACHE = 48
        private const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"

        private const val SPONSOR_WATCHER_INTERVAL_MS = 400L
        private const val SEGMENT_END_MARGIN_MS = 450L
        private const val OUTRO_END_TOLERANCE_MS = 1_000L
        private const val SKIP_COOLDOWN_MS = 650L
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_GONE = 410
        private const val MAX_EXPIRED_STREAM_RETRIES = 1
        private const val UNAVAILABLE_TRACK_MESSAGE = "No se pudo cargar esta pista"
        private const val FAILED_RESOLUTION_COOLDOWN_MS = 15_000L
        private const val IN_STREAM_REFRESH_GUARD_MS = 10_000L
        private const val BLOCKING_STREAM_RESOLUTION_TIMEOUT_MS = 12_000L
        private const val BLOCKING_REFRESH_RESOLUTION_TIMEOUT_MS = 12_000L
        private const val SERVICE_LOG_TAG = "ZunePlaybackService"

        private const val MIN_AUDIO_BUFFER_MS = 30_000
        private const val MAX_AUDIO_BUFFER_MS = 90_000
        private const val BUFFER_FOR_PLAYBACK_MS = 1_000
        private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 1_500
        private const val BACK_BUFFER_MS = 15_000
        private const val SECONDARY_POST_START_DELAY_MS = 250L
        private const val TRACK_START_THRESHOLD_MS = 2_000L
        private const val OFFLINE_BUFFER_WATCH_INTERVAL_MS = 150L
        private const val OFFLINE_STARVED_MARGIN_MS = 400L

        private const val MAX_CROSSFADE_SECONDS = 12
        private const val CROSSFADE_TICK_MS = 50L
        private const val CROSSFADE_IDLE_POLL_MS = 250L
        private const val CROSSFADE_LEAD_BUFFER_MS = 120L
        private const val CROSSFADE_HANDOFF_THRESHOLD_MS = 160L
        private const val MIN_EFFECTIVE_CROSSFADE_MS = 600L
        private const val MIN_CROSSFADE_TRACK_DURATION_MS = 15_000L
        private const val MIN_FADE_IN_MS = 400L
        private const val NEXT_TRACK_PREFETCH_LEAD_MS = 4_000L
        private const val PREFETCH_STABILITY_DELAY_MS = 400L
        private const val MAX_FADE_IN_BUFFER_WAIT_MS = 3_500L
    }
}
