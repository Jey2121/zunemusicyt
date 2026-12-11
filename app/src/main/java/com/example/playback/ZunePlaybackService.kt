package com.example.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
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
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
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
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.ZunePreferencesDataStore
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.data.repository.HybridMusicRepository
import com.example.domain.model.ResolvedAudioStream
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
import java.util.concurrent.ConcurrentHashMap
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

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var exoPlayer: ExoPlayer? = null
    private var castPlayer: CastPlayer? = null
    private var activePlayer: Player? = null
    private var sponsorWatcherJob: Job? = null
    private var sponsorFetchJob: Job? = null
    private var streamRenewalJob: Job? = null
    private var crossfadeWatcherJob: Job? = null
    private var fadeInJob: Job? = null
    private var castTransferJob: Job? = null

    private val scheduledSponsorMessages = mutableListOf<PlayerMessage>()
    private val activeSponsorSegmentsByVideoId = ConcurrentHashMap<String, List<SponsorSegment>>()
    private val expiredStreamRetryCounts = ConcurrentHashMap<String, Int>()
    private var activeSponsorVideoId: String? = null
    private var lastSkippedSegmentKey: String? = null
    private var lastSkipElapsedMs: Long = 0L
    private var lastPrefetchedNextIndex: Int = C.INDEX_UNSET
    private var isCrossfadeTransitionInProgress: Boolean = false
    private var pendingCrossfadeFadeInMs: Long = 0L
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

    private val cachedSearchResults = ConcurrentHashMap<String, List<MediaItem>>()
    private val cachedRotationItems = mutableListOf<Track>()

    override fun onCreate() {
        super.onCreate()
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

        refreshSessionCustomLayout()
        observePlaybackPreferences()
        observeFavoriteTracksForSession()
        observeAudioOutputForMediaSession()
        initializeCastPlayerSafely()

        // Precalienta InnerTubeX (visitorData + caché QuackJS) sin bloquear la creación del servicio
        serviceScope.launch(Dispatchers.IO) {
            runCatching { youTubeMusicClient.prewarmStreamEngine() }
        }
    }

    /**
     * Inicializa [CastPlayer] (Media3 Cast) de forma asíncrona cuando [CastContext] esté disponible,
     * habilitando la transferencia fluida de posición, cola y metadatos entre [ExoPlayer] y Chromecast.
     */
    private fun initializeCastPlayerSafely() {
        castManager.ensureInitialized { castContext ->
            if (castPlayer != null || exoPlayer == null) return@ensureInitialized
            runCatching {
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
            }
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
                val activeDevice = outputState.activeDevice
                val extras = Bundle().apply {
                    putString(SESSION_EXTRA_OUTPUT_NAME, activeDevice.name)
                    putString(SESSION_EXTRA_OUTPUT_TYPE, activeDevice.type.name)
                    putBoolean(SESSION_EXTRA_IS_CASTING, outputState.isCasting || activeDevice.type == AudioOutputType.CAST)
                }
                mediaLibrarySession?.setSessionExtras(extras)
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
        if (activePlayer === remote) return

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
        local.stop()

        activePlayer = remote
        mediaLibrarySession?.player = remote
        refreshSessionCustomLayout()

        castTransferJob?.cancel()
        if (savedQueue.isEmpty()) {
            notifyAndroidAutoQueueChanged()
            return
        }

        castTransferJob = serviceScope.launch {
            val resolvedForCast = resolveCastMediaItems(savedQueue, priorityIndex = savedIndex)
            if (activePlayer !== remote) return@launch

            if (resolvedForCast.items.isNotEmpty()) {
                val mappedIndex = resolvedForCast.mappedStartIndex
                    .coerceIn(0, resolvedForCast.items.lastIndex)
                remote.repeatMode = savedRepeatMode
                remote.shuffleModeEnabled = savedShuffleMode
                remote.setMediaItems(resolvedForCast.items, mappedIndex, savedPositionMs)
                remote.playWhenReady = wasPlaying
                remote.prepare()
            }
            refreshSessionCustomLayout()
            notifyAndroidAutoQueueChanged()
        }
    }

    /**
     * Transfiere de vuelta la reproducción desde [CastPlayer] (Chromecast) hacia [ExoPlayer] (local)
     * preservando cola, pista activa, posición de reproducción y modos sin interrupciones bruscas.
     */
    private fun transferPlaybackToLocal() {
        val local = exoPlayer ?: return
        val remote = castPlayer
        if (activePlayer === local) return

        castTransferJob?.cancel()
        val savedQueue = remote?.let(::snapshotPlayerMediaItems).orEmpty()
        val savedIndex = (remote?.currentMediaItemIndex ?: 0)
            .coerceIn(0, (savedQueue.size - 1).coerceAtLeast(0))
        val savedPositionMs = (remote?.currentPosition ?: 0L).coerceAtLeast(0L)
        val wasPlaying = remote?.let { it.playWhenReady || it.isPlaying } ?: false
        val savedRepeatMode = remote?.repeatMode ?: local.repeatMode
        val savedShuffleMode = remote?.shuffleModeEnabled ?: local.shuffleModeEnabled

        remote?.runCatching {
            playWhenReady = false
            stop()
            clearMediaItems()
        }

        activePlayer = local
        mediaLibrarySession?.player = local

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
        val mappedStartIndex: Int
    )

    /**
     * Convierte la cola en [MediaItem]s compatibles con el receptor Chromecast (URLs HTTPS directas
     * y MIME explícito). Prioriza resolver la pista actual al instante y prepara las adyacentes.
     */
    private suspend fun resolveCastMediaItems(
        sourceItems: List<MediaItem>,
        priorityIndex: Int
    ): CastResolvedQueue {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val castItems = mutableListOf<MediaItem>()
        var mappedStart = 0

        sourceItems.forEachIndexed { index, item ->
            val track = item.toTrack()
            val directHttps = item.localConfiguration?.uri?.toString()
                ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            val cached = track.videoId?.let { playbackCache.getValidStream(it) }

            val castMediaItem: MediaItem? = when {
                cached != null && cached.streamUrl.startsWith("http") -> {
                    track.copy(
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
                    track.toMediaItem(
                        resolvedUri = directHttps,
                        resolvedMimeType = item.localConfiguration?.mimeType ?: track.mimeType,
                        forCastRemote = true
                    )
                }
                !track.videoId.isNullOrBlank() &&
                    !prefs.isOfflineMode &&
                    (index == priorityIndex || index == priorityIndex + 1 || sourceItems.size <= 8) -> {
                    // Preferimos AAC/M4A (preferOpus = false) para máxima compatibilidad en Chromecast
                    val resolved = withContext(Dispatchers.IO) {
                        repository.resolveStreamForPlayback(
                            track = track,
                            preferOpus = false,
                            qualityPreset = prefs.audioQuality
                        )
                    }.getOrNull()
                    resolved?.let { (enriched, stream) ->
                        if (stream.streamUrl.startsWith("http")) {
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

            if (castMediaItem != null) {
                if (index == priorityIndex) {
                    mappedStart = castItems.size
                }
                castItems += castMediaItem
            }
        }

        return CastResolvedQueue(items = castItems, mappedStartIndex = mappedStart)
    }

    /**
     * Actualiza los botones personalizados visibles en **Android Auto** y en la notificación del sistema
     * (Favorita, Aleatorio, Repetir) reflejando el estado actual del reproductor activo.
     */
    private fun refreshSessionCustomLayout() {
        val session = mediaLibrarySession ?: return
        val player = activePlayer ?: exoPlayer ?: return
        val currentTrack = player.currentMediaItem?.toTrack()
        val isFavorite = currentTrack != null && (
            if (hasObservedFavorites) currentTrack.id in favoriteTrackIds else currentTrack.isFavorite
        )
        val isShuffle = player.shuffleModeEnabled

        val favoriteButton = CommandButton.Builder()
            .setDisplayName(if (isFavorite) "Quitar de favoritas" else "Me gusta")
            .setIconResId(if (isFavorite) R.drawable.ic_zune_favorite_on else R.drawable.ic_zune_favorite_off)
            .setSessionCommand(SessionCommand(COMMAND_TOGGLE_FAVORITE, Bundle.EMPTY))
            .build()

        val shuffleButton = CommandButton.Builder()
            .setDisplayName(if (isShuffle) "Desactivar aleatorio" else "Aleatorio")
            .setIconResId(R.drawable.ic_zune_shuffle)
            .setSessionCommand(SessionCommand(COMMAND_TOGGLE_SHUFFLE, Bundle.EMPTY))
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

        session.setCustomLayout(listOf(favoriteButton, shuffleButton, repeatButton))
    }

    private fun notifyAndroidAutoQueueChanged() {
        val count = (activePlayer ?: exoPlayer)?.mediaItemCount ?: 0
        mediaLibrarySession?.notifyChildrenChanged(NODE_QUEUE, count, null)
    }

    private val castPlayerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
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
                    exoPlayer?.let { prepareSponsorBlockForCurrentItem(it) }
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
                exoPlayer?.let { applyAudioQualityToExoPlayer(it, nextQuality) }

                if (hasObservedAudioQuality && nextQuality != previousQuality) {
                    // Purga la caché de streams del preset anterior y actualiza la pista remota activa
                    playbackCache.clearAllStreams()
                    lastPrefetchedNextIndex = C.INDEX_UNSET
                    val localPlayer = exoPlayer
                    if (localPlayer != null && activePlayer === localPlayer && !prefs.isOfflineMode) {
                        val currentItem = localPlayer.currentMediaItem
                        val currentTrack = currentItem?.toTrack()
                        val videoId = currentTrack?.videoId
                        val currentUri = currentItem?.localConfiguration?.uri?.toString().orEmpty()
                        val isRemoteStream = currentTrack != null &&
                            currentTrack.isRemote &&
                            !videoId.isNullOrBlank() &&
                            !currentUri.startsWith("file://") &&
                            !currentUri.startsWith("content://")
                        if (isRemoteStream && localPlayer.currentMediaItemIndex in 0 until localPlayer.mediaItemCount) {
                            renewExpiredStreamAndResume(
                                player = localPlayer,
                                mediaItemIndex = localPlayer.currentMediaItemIndex,
                                track = currentTrack,
                                videoId = videoId,
                                savedPositionMs = localPlayer.currentPosition.coerceAtLeast(0L),
                                switchCodecPreference = false
                            )
                        }
                    }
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
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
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

    override fun onDestroy() {
        sponsorWatcherJob?.cancel()
        sponsorFetchJob?.cancel()
        streamRenewalJob?.cancel()
        crossfadeWatcherJob?.cancel()
        fadeInJob?.cancel()
        castTransferJob?.cancel()
        cancelScheduledSponsorMessages()
        expiredStreamRetryCounts.clear()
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
            resolveStreamBlocking = ::resolveStreamBlockingForDataSource
        )
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
        val loadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val exception = loadErrorInfo.exception
                if (exception is HttpDataSource.InvalidResponseCodeException &&
                    (exception.responseCode == HTTP_FORBIDDEN || exception.responseCode == HTTP_GONE)
                ) {
                    // Falla rápido en 403/410 para disparar la renovación inmediata en InnerTubeX
                    return C.TIME_UNSET
                }
                return minOf(loadErrorInfo.errorCount * 400L, 2_000L)
            }

            override fun getMinimumLoadableRetryCount(dataType: Int): Int = 4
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
        } else {
            playbackCache.invalidateStream(videoId)
        }

        return runCatching {
            runBlocking(Dispatchers.IO) {
                val prefs = preferencesDataStore.preferencesFlow.first()
                val resolvedStream = if (forceRefresh) {
                    if (prefs.isOfflineMode) return@runBlocking null
                    youTubeMusicClient.refreshExpiredAudioStream(
                        videoIdOrUrl = videoId,
                        preferOpus = prefs.preferOpusAudio,
                        forceAlternateFormat = alternateFormat,
                        qualityPreset = prefs.audioQuality
                    ).getOrNull()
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
                        qualityPreset = prefs.audioQuality
                    ).getOrNull()?.second
                }

                if (resolvedStream != null && resolvedStream.streamUrl.isNotBlank()) {
                    playbackCache.putStream(resolvedStream)
                    if (resolvedStream.sponsorSegments.isNotEmpty()) {
                        activeSponsorSegmentsByVideoId[videoId] = resolvedStream.sponsorSegments
                    }
                }
                resolvedStream
            }
        }.getOrNull()
    }

    private val servicePlayerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) {
                // El usuario pausó la reproducción: restablece el volumen a 1.0f de inmediato
                resetCrossfadeAndRestoreVolume()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = exoPlayer
            if (isPlaying) {
                player?.let { active ->
                    if (!isCrossfadeTransitionInProgress && fadeInJob?.isActive != true && active.volume < 0.99f) {
                        active.volume = 1.0f
                    }
                    checkAndSkipActiveSegment(active)
                }
                startSponsorSkipWatcher()
                if (crossfadeSeconds > 0) {
                    startCrossfadeMonitor()
                } else if (player != null && player.volume != 1.0f) {
                    player.volume = 1.0f
                }
            } else {
                sponsorWatcherJob?.cancel()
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
            if (playbackState == Player.STATE_READY) {
                if (!isCrossfadeTransitionInProgress && fadeInJob?.isActive != true && player.volume < 0.99f) {
                    player.volume = 1.0f
                }
                val videoId = player.currentMediaItem?.toTrack()?.videoId
                val currentIndex = player.currentMediaItemIndex
                if (!videoId.isNullOrBlank()) {
                    // Stream reproduciendo correctamente: reinicia el contador de reintentos
                    expiredStreamRetryCounts.remove("$videoId:$currentIndex")
                    if (activeSponsorVideoId != videoId) {
                        prepareSponsorBlockForCurrentItem(player)
                    } else {
                        checkAndSkipActiveSegment(player)
                    }
                }
                // Pre-resuelve la siguiente pista online en caché para transición gapless sin cortes
                prefetchNextTrackForCrossfade(player)
            } else if (playbackState == Player.STATE_ENDED) {
                resetCrossfadeAndRestoreVolume()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            resetCrossfadeAndRestoreVolume()
            val player = exoPlayer ?: return
            val currentIndex = player.currentMediaItemIndex
            val currentItem = player.currentMediaItem ?: return
            val track = currentItem.toTrack()
            val videoId = track.videoId

            if (!track.isRemote || videoId.isNullOrBlank() || currentIndex == C.INDEX_UNSET) {
                return
            }

            val isExpiredHttp = isExpiredStreamHttpError(error)
            val isRecoverableRemoteFailure = isExpiredHttp || isRecoverableRemoteStreamError(error)
            if (!isRecoverableRemoteFailure) return

            val retryKey = "$videoId:$currentIndex"
            val attempts = expiredStreamRetryCounts[retryKey] ?: 0
            if (attempts >= MAX_EXPIRED_STREAM_RETRIES) {
                return
            }
            expiredStreamRetryCounts[retryKey] = attempts + 1
            playbackCache.invalidateStream(videoId)

            val savedPositionMs = player.currentPosition.coerceAtLeast(0L)
            // En caso de error de códec/contenedor o en el segundo reintento, alterna entre OPUS y M4A/AAC
            val switchCodecPreference = !isExpiredHttp || attempts >= 1
            renewExpiredStreamAndResume(
                player = player,
                mediaItemIndex = currentIndex,
                track = track,
                videoId = videoId,
                savedPositionMs = savedPositionMs,
                switchCodecPreference = switchCodecPreference
            )
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                val player = exoPlayer ?: return
                if (!isCrossfadeTransitionInProgress) {
                    fadeInJob?.cancel()
                    if (player.volume != 1.0f) {
                        player.volume = 1.0f
                    }
                }
                checkAndSkipActiveSegment(player)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = exoPlayer ?: return
            streamRenewalJob?.cancel()
            lastPrefetchedNextIndex = C.INDEX_UNSET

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
                cancelScheduledSponsorMessages()
                sponsorFetchJob?.cancel()
                activeSponsorVideoId = null
                return
            }
            val track = item.toTrack()
            playbackCache.recordPlayedTrack(track)

            val videoId = track.videoId
            if (track.isRemote && !videoId.isNullOrBlank()) {
                // Consulta silenciosa en segundo plano y programación de mensajes en ExoPlayer
                prepareSponsorBlockForCurrentItem(player)
            } else {
                cancelScheduledSponsorMessages()
                sponsorFetchJob?.cancel()
                activeSponsorVideoId = null
            }

            // Pre-resuelve el siguiente tema en caché para mantener reproducción continua sin pausas
            prefetchNextTrackForCrossfade(player)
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
    private fun startCrossfadeMonitor() {
        crossfadeWatcherJob?.cancel()
        if (crossfadeSeconds <= 0) return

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
    private fun prefetchNextTrackForCrossfade(player: ExoPlayer) {
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex == lastPrefetchedNextIndex) return
        if (nextIndex !in 0 until player.mediaItemCount) return

        val nextItem = player.getMediaItemAt(nextIndex)
        val nextTrack = nextItem.toTrack()
        val nextVideoId = nextTrack.videoId
        if (!nextTrack.isRemote || nextVideoId.isNullOrBlank()) {
            lastPrefetchedNextIndex = nextIndex
            return
        }
        if (playbackCache.getValidStream(nextVideoId) != null) {
            lastPrefetchedNextIndex = nextIndex
            return
        }

        lastPrefetchedNextIndex = nextIndex
        serviceScope.launch {
            val prefs = preferencesDataStore.preferencesFlow.first()
            if (prefs.isOfflineMode) return@launch

            withContext(Dispatchers.IO) {
                repository.resolveStreamForPlayback(
                    track = nextTrack,
                    preferOpus = prefs.preferOpusAudio,
                    qualityPreset = prefs.audioQuality
                )
                    .getOrNull()
                    ?.let { (_, stream) ->
                        playbackCache.putStream(stream)
                        if (stream.sponsorSegments.isNotEmpty()) {
                            activeSponsorSegmentsByVideoId[nextVideoId] = stream.sponsorSegments
                        }
                    }
            }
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
        switchCodecPreference: Boolean = false
    ) {
        streamRenewalJob?.cancel()
        streamRenewalJob = serviceScope.launch {
            val prefs = preferencesDataStore.preferencesFlow.first()
            if (prefs.isOfflineMode) return@launch

            val freshResult = withContext(Dispatchers.IO) {
                youTubeMusicClient.refreshExpiredAudioStream(
                    videoIdOrUrl = videoId,
                    preferOpus = prefs.preferOpusAudio,
                    forceAlternateFormat = switchCodecPreference,
                    qualityPreset = prefs.audioQuality
                )
            }

            val freshStream = freshResult.getOrNull() ?: return@launch
            playbackCache.putStream(freshStream)
            if (freshStream.sponsorSegments.isNotEmpty()) {
                activeSponsorSegmentsByVideoId[videoId] = freshStream.sponsorSegments
            }

            val activePlayer = exoPlayer ?: return@launch
            if (activePlayer !== player || mediaItemIndex !in 0 until activePlayer.mediaItemCount) {
                return@launch
            }
            val currentItemVideoId = activePlayer.getMediaItemAt(mediaItemIndex).toTrack().videoId
            if (currentItemVideoId != videoId) {
                return@launch
            }

            val refreshedTrack = track.copy(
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

            prepareSponsorBlockForCurrentItem(activePlayer)
        }
    }

    /**
     * Consulta silenciosamente SponsorBlock en segundo plano para el `videoId` activo sin retrasar
     * el inicio de la reproducción, y programa los saltos exactos en [ExoPlayer] mediante
     * `createMessage` + respaldo de monitoreo de posición.
     */
    private fun prepareSponsorBlockForCurrentItem(player: ExoPlayer) {
        sponsorFetchJob?.cancel()
        cancelScheduledSponsorMessages()

        val currentItem = player.currentMediaItem ?: run {
            activeSponsorVideoId = null
            return
        }
        val mediaItemIndex = player.currentMediaItemIndex
        val track = currentItem.toTrack()
        val videoId = track.videoId
        if (!track.isRemote || videoId.isNullOrBlank() || mediaItemIndex == C.INDEX_UNSET) {
            activeSponsorVideoId = null
            return
        }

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
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
            } else {
                player.seekTo(durationMs)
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
        priorityIndex: Int = 0
    ): MutableList<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val isCastTarget = activePlayer === castPlayer && castPlayer != null
        val preferOpus = if (isCastTarget) false else prefs.preferOpusAudio

        return items.mapIndexedNotNull { index, item ->
            val track = item.toTrack()
            val existingUri = item.localConfiguration?.uri?.toString().orEmpty()
            val isAlreadyLocalFile = track.isLocal && existingUri.isNotBlank()
            if (isCastTarget) {
                // Cuando se transmite por Google Cast, cada pista debe llevar URL HTTPS directa y MIME explícito
                val cached = track.videoId?.let { playbackCache.getValidStream(it) }
                when {
                    cached != null && cached.streamUrl.startsWith("http") -> {
                        track.copy(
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
                    existingUri.startsWith("http") -> {
                        track.toMediaItem(
                            resolvedUri = existingUri,
                            resolvedMimeType = item.localConfiguration?.mimeType ?: track.mimeType,
                            forCastRemote = true
                        )
                    }
                    !track.videoId.isNullOrBlank() && (index == priorityIndex || items.size <= 5) -> {
                        repository.resolveStreamForPlayback(
                            track = track,
                            preferOpus = false,
                            qualityPreset = prefs.audioQuality
                        ).getOrNull()
                            ?.takeIf { (_, stream) -> stream.streamUrl.startsWith("http") }
                            ?.let { (enrichedTrack, stream) ->
                                playbackCache.putStream(stream)
                                enrichedTrack.toMediaItem(
                                    resolvedUri = stream.streamUrl,
                                    resolvedMimeType = stream.mimeType,
                                    forCastRemote = true
                                )
                            }
                    }
                    else -> null
                }
            } else if (isAlreadyLocalFile) {
                item
            } else if (track.isLocal && track.mediaUri.isNotBlank()) {
                track.toMediaItem(resolvedUri = track.mediaUri)
            } else if (!track.videoId.isNullOrBlank()) {
                val cached = playbackCache.getValidStream(track.videoId)
                if (cached != null) {
                    track.copy(
                        streamUrl = cached.streamUrl,
                        mimeType = cached.mimeType,
                        audioFormat = cached.audioFormat,
                        bitrateKbps = cached.bitrateKbps
                    ).toMediaItem(
                        resolvedUri = cached.streamUrl,
                        resolvedMimeType = cached.mimeType
                    )
                } else if (index == priorityIndex || items.size <= 3) {
                    val resolved = repository.resolveStreamForPlayback(
                        track = track,
                        preferOpus = preferOpus,
                        qualityPreset = prefs.audioQuality
                    )
                    resolved.fold(
                        onSuccess = { (enrichedTrack, stream) ->
                            playbackCache.putStream(stream)
                            if (stream.sponsorSegments.isNotEmpty()) {
                                activeSponsorSegmentsByVideoId[stream.videoId] = stream.sponsorSegments
                            }
                            enrichedTrack.toMediaItem(
                                resolvedUri = stream.streamUrl,
                                resolvedMimeType = stream.mimeType
                            )
                        },
                        onFailure = {
                            // Mantiene el URI virtual `zune-ytm://<videoId>` para reintento dinámico al abrir
                            track.toMediaItem()
                        }
                    )
                } else {
                    // Las demás pistas de la cola se resuelven dinámicamente al pre-cargarlas en ExoPlayer
                    track.toMediaItem()
                }
            } else {
                item
            }
        }.toMutableList()
    }

    private inner class ZuneLibrarySessionCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                .add(SessionCommand(COMMAND_TOGGLE_FAVORITE, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_TOGGLE_SHUFFLE, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_CYCLE_REPEAT, Bundle.EMPTY))
                .build()

            val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                .buildUpon()
                .build()

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(playerCommands)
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

                else -> super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> = serviceScope.asListenableFuture {
            val rootExtras = Bundle().apply {
                putBoolean(AUTO_EXTRA_CONTENT_STYLE_SUPPORTED, true)
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
            }
            val rootItem = TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_ROOT,
                title = "Zune Music",
                subtitle = "Biblioteca híbrida y cola activa",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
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
            val children: List<MediaItem> = when {
                parentId == NODE_ROOT -> buildAndroidAutoRootNodes()
                parentId == NODE_QUEUE -> buildActiveQueueItems()
                parentId == NODE_ROTATION -> loadRotationTracks().map { it.toMediaItem() }
                parentId == NODE_RECENT -> loadRecentTracks().map { it.toMediaItem() }
                parentId == NODE_LOCAL -> loadLocalAndDownloadedTracks().map { it.toMediaItem() }
                parentId == NODE_PLAYLISTS -> loadPlaylistFolders()
                parentId.startsWith(NODE_PLAYLIST_PREFIX) -> {
                    val playlistId = parentId.removePrefix(NODE_PLAYLIST_PREFIX).toLongOrNull()
                    loadTracksForPlaylist(playlistId).map { it.toMediaItem() }
                }
                else -> emptyList()
            }

            val paged = paginate(children, page, pageSize)
            LibraryResult.ofItemList(ImmutableList.copyOf(paged), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> = serviceScope.asListenableFuture {
            val activeQueueTracks = buildActiveQueueItems().map { it.toTrack() }
            val match = (activeQueueTracks + playbackCache.recentTracks.value + cachedRotationItems + loadLocalAndDownloadedTracks())
                .firstOrNull { it.id == mediaId }
            if (match != null) {
                LibraryResult.ofItem(match.toMediaItem(), null)
            } else {
                LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> = serviceScope.asListenableFuture {
            resolvePlayableMediaItems(mediaItems, priorityIndex = 0)
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = serviceScope.asListenableFuture {
            val safeStart = startIndex.coerceIn(0, (mediaItems.size - 1).coerceAtLeast(0))
            val resolved = resolvePlayableMediaItems(mediaItems, priorityIndex = safeStart)
            val resolvedStart = safeStart.coerceIn(0, (resolved.size - 1).coerceAtLeast(0))

            // Resuelve en segundo plano la pista siguiente para transiciones fluidas
            val nextIdx = resolvedStart + 1
            if (nextIdx in resolved.indices) {
                serviceScope.launch {
                    val nextTrack = resolved[nextIdx].toTrack()
                    val videoId = nextTrack.videoId
                    if (nextTrack.isRemote && !videoId.isNullOrBlank() && playbackCache.getValidStream(videoId) == null) {
                        val prefs = preferencesDataStore.preferencesFlow.first()
                        repository.resolveStreamForPlayback(
                            track = nextTrack,
                            preferOpus = prefs.preferOpusAudio,
                            qualityPreset = prefs.audioQuality
                        )
                            .onSuccess { (_, stream) -> playbackCache.putStream(stream) }
                    }
                }
            }

            MediaSession.MediaItemsWithStartPosition(resolved, resolvedStart, startPositionMs)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = serviceScope.asListenableFuture {
            val recent = loadRecentTracks().ifEmpty { loadLocalAndDownloadedTracks() }
            val resolved = resolvePlayableMediaItems(recent.map { it.toMediaItem() }, priorityIndex = 0)
            MediaSession.MediaItemsWithStartPosition(resolved, 0, C.TIME_UNSET)
        }

        /**
         * Búsqueda por voz híbrida para Android Auto (combina Biblioteca Local + YouTube Music).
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
                session.notifySearchResultChanged(browser, query, 0, params)
                return@asListenableFuture LibraryResult.ofVoid(params)
            }

            val localMatches = loadLocalAndDownloadedTracks().filter { track ->
                track.title.contains(cleanQuery, ignoreCase = true) ||
                    track.artist.contains(cleanQuery, ignoreCase = true) ||
                    track.album.contains(cleanQuery, ignoreCase = true)
            }

            val prefs = preferencesDataStore.preferencesFlow.first()
            val remoteMatches = if (!prefs.isOfflineMode) {
                repository.searchYouTubeTracks(cleanQuery, limit = 15).getOrDefault(emptyList())
            } else {
                emptyList()
            }

            val combined = (localMatches + remoteMatches)
                .distinctBy { it.id }
                .map { it.toMediaItem() }

            cachedSearchResults[cleanQuery.lowercase()] = combined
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
            val items = cachedSearchResults[query.trim().lowercase()].orEmpty()
            val paged = paginate(items, page, pageSize)
            LibraryResult.ofItemList(ImmutableList.copyOf(paged), params)
        }
    }

    /**
     * Devuelve la cola activa del reproductor actual (local o Cast) para la plantilla de Android Auto.
     */
    private fun buildActiveQueueItems(): List<MediaItem> {
        val player = activePlayer ?: exoPlayer ?: return emptyList()
        val count = player.mediaItemCount
        if (count <= 0) {
            return playbackCache.recentTracks.value.map { it.toMediaItem() }
        }
        return List(count) { idx -> player.getMediaItemAt(idx) }
    }

    /**
     * Estructura raíz de 4 pestañas optimizada para la plantilla de audio de Android Auto:
     * 1) Cola actual, 2) Playlists, 3) Biblioteca y 4) En rotación.
     */
    private fun buildAndroidAutoRootNodes(): List<MediaItem> {
        val activeQueueCount = (activePlayer ?: exoPlayer)?.mediaItemCount ?: 0
        val queueSubtitle = if (activeQueueCount > 0) {
            "$activeQueueCount pistas en cola"
        } else {
            "Listo para reproducir"
        }
        return listOf(
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_QUEUE,
                title = "Cola actual",
                subtitle = queueSubtitle,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
            ),
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_PLAYLISTS,
                title = "Playlists",
                subtitle = "Tus listas híbridas y sincronizadas",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
            ),
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_LOCAL,
                title = "Biblioteca",
                subtitle = "Música local y descargas offline",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
            ),
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_ROTATION,
                title = "En rotación",
                subtitle = "Sugerencias y escuchado recientemente",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
            )
        )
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
        if (cached.isNotEmpty()) return cached
        return loadLocalAndDownloadedTracks().take(15)
    }

    private suspend fun loadLocalAndDownloadedTracks(): List<Track> {
        val downloaded = repository.observeDownloadedYouTubeTracks().first().map { it.track }
        val local = runCatching { repository.scanDeviceTracks() }.getOrDefault(emptyList())
        return (downloaded + local).distinctBy { it.id }
    }

    private suspend fun loadPlaylistFolders(): List<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val accountKey = if (prefs.isSignedIn && prefs.userEmail.isNotBlank()) {
            prefs.userEmail.lowercase()
        } else {
            "local"
        }
        val playlists = repository.observePlaylists(accountKey).first()
        return playlists.map { playlist ->
            TrackMediaMapper.buildBrowsableFolder(
                mediaId = "$NODE_PLAYLIST_PREFIX${playlist.id}",
                title = playlist.name,
                subtitle = "${playlist.trackCount} pistas",
                mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                artworkUri = playlist.coverUris.firstOrNull()
            )
        }
    }

    private suspend fun loadTracksForPlaylist(playlistId: Long?): List<Track> {
        if (playlistId == null) return emptyList()
        val prefs = preferencesDataStore.preferencesFlow.first()
        val accountKey = if (prefs.isSignedIn && prefs.userEmail.isNotBlank()) {
            prefs.userEmail.lowercase()
        } else {
            "local"
        }
        return repository.observePlaylists(accountKey).first()
            .firstOrNull { it.id == playlistId }
            ?.tracks
            .orEmpty()
    }

    private fun <T> paginate(list: List<T>, page: Int, pageSize: Int): List<T> {
        if (list.isEmpty() || pageSize <= 0) return emptyList()
        val fromIndex = (page * pageSize).coerceAtLeast(0)
        if (fromIndex >= list.size) return emptyList()
        val toIndex = (fromIndex + pageSize).coerceAtMost(list.size)
        return list.subList(fromIndex, toIndex)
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
        const val NODE_ROOT = "zune_root"
        const val NODE_QUEUE = "zune_queue"
        const val NODE_ROTATION = "zune_rotation"
        const val NODE_RECENT = "zune_recent"
        const val NODE_LOCAL = "zune_local"
        const val NODE_PLAYLISTS = "zune_playlists"
        const val NODE_PLAYLIST_PREFIX = "zune_playlist:"

        const val COMMAND_TOGGLE_FAVORITE = "com.example.zune.COMMAND_TOGGLE_FAVORITE"
        const val COMMAND_TOGGLE_SHUFFLE = "com.example.zune.COMMAND_TOGGLE_SHUFFLE"
        const val COMMAND_CYCLE_REPEAT = "com.example.zune.COMMAND_CYCLE_REPEAT"

        const val SESSION_EXTRA_OUTPUT_NAME = "zune_active_output_name"
        const val SESSION_EXTRA_OUTPUT_TYPE = "zune_active_output_type"
        const val SESSION_EXTRA_IS_CASTING = "zune_is_casting"
        private const val AUTO_EXTRA_CONTENT_STYLE_SUPPORTED =
            "android.media.browse.CONTENT_STYLE_SUPPORTED"

        private const val SPONSOR_WATCHER_INTERVAL_MS = 400L
        private const val SEGMENT_END_MARGIN_MS = 450L
        private const val OUTRO_END_TOLERANCE_MS = 1_000L
        private const val SKIP_COOLDOWN_MS = 650L
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_GONE = 410
        private const val MAX_EXPIRED_STREAM_RETRIES = 3

        private const val MIN_AUDIO_BUFFER_MS = 30_000
        private const val MAX_AUDIO_BUFFER_MS = 90_000
        private const val BUFFER_FOR_PLAYBACK_MS = 1_500
        private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_000
        private const val BACK_BUFFER_MS = 15_000

        private const val MAX_CROSSFADE_SECONDS = 12
        private const val CROSSFADE_TICK_MS = 50L
        private const val CROSSFADE_IDLE_POLL_MS = 250L
        private const val CROSSFADE_LEAD_BUFFER_MS = 120L
        private const val CROSSFADE_HANDOFF_THRESHOLD_MS = 160L
        private const val MIN_EFFECTIVE_CROSSFADE_MS = 600L
        private const val MIN_CROSSFADE_TRACK_DURATION_MS = 15_000L
        private const val MIN_FADE_IN_MS = 400L
        private const val NEXT_TRACK_PREFETCH_LEAD_MS = 4_000L
        private const val MAX_FADE_IN_BUFFER_WAIT_MS = 3_500L
    }
}
