package com.example.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.example.MainActivity
import com.example.R
import com.example.audio.ZuneFftAudioProcessor
import com.example.data.local.preferences.ZunePreferencesDataStore
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.data.repository.HybridMusicRepository
import com.example.domain.model.SponsorSegment
import com.example.domain.model.Track
import com.example.playback.TrackMediaMapper.toMediaItem
import com.example.playback.TrackMediaMapper.toTrack
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var exoPlayer: ExoPlayer? = null
    private var sponsorWatcherJob: Job? = null
    private var sponsorFetchJob: Job? = null
    private var streamRenewalJob: Job? = null
    private var crossfadeWatcherJob: Job? = null
    private var fadeInJob: Job? = null

    private val scheduledSponsorMessages = mutableListOf<PlayerMessage>()
    private val activeSponsorSegmentsByVideoId = ConcurrentHashMap<String, List<SponsorSegment>>()
    private val expiredStreamRetryCounts = ConcurrentHashMap<String, Int>()
    private var activeSponsorVideoId: String? = null
    private var lastSkippedSegmentKey: String? = null
    private var lastSkipElapsedMs: Long = 0L
    private var lastPrefetchedNextIndex: Int = C.INDEX_UNSET
    private var isCrossfadeTransitionInProgress: Boolean = false
    private var pendingCrossfadeFadeInMs: Long = 0L
    @Volatile
    private var skipSponsorSegmentsEnabled: Boolean = true
    @Volatile
    private var crossfadeSeconds: Int = 0

    private val cachedSearchResults = ConcurrentHashMap<String, List<MediaItem>>()
    private val cachedRotationItems = mutableListOf<Track>()

    override fun onCreate() {
        super.onCreate()
        val player = createExoPlayer()
        exoPlayer = player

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

        observePlaybackPreferences()
    }

    private fun observePlaybackPreferences() {
        serviceScope.launch {
            preferencesDataStore.preferencesFlow.collect { prefs ->
                val wasSponsorEnabled = skipSponsorSegmentsEnabled
                skipSponsorSegmentsEnabled = prefs.skipSponsorSegments
                if (!prefs.skipSponsorSegments) {
                    sponsorFetchJob?.cancel()
                    cancelScheduledSponsorMessages()
                } else if (!wasSponsorEnabled) {
                    exoPlayer?.let { prepareSponsorBlockForCurrentItem(it) }
                }

                val nextCrossfade = prefs.crossfadeSeconds.coerceIn(0, MAX_CROSSFADE_SECONDS)
                val previousCrossfade = crossfadeSeconds
                crossfadeSeconds = nextCrossfade

                if (nextCrossfade == 0) {
                    resetCrossfadeAndRestoreVolume()
                } else if (previousCrossfade == 0 && exoPlayer?.isPlaying == true) {
                    startCrossfadeMonitor()
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = exoPlayer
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
        cancelScheduledSponsorMessages()
        expiredStreamRetryCounts.clear()
        fftAudioProcessor.resetLevels()
        mediaLibrarySession?.run {
            player.release()
            release()
        }
        fftAudioProcessor.prepareForNewPlayer()
        mediaLibrarySession = null
        exoPlayer = null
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

        // DataSource híbrido: OkHttp con cabeceras/cookies/User-Agent de YouTube Music para HTTP(S)
        // y DefaultDataSource para pistas locales (content:// y file://).
        val playbackHttpClient = youTubeMusicClient.createPlaybackOkHttpClient()
        val okHttpDataSourceFactory = OkHttpDataSource.Factory(playbackHttpClient)
        val hybridDataSourceFactory = DefaultDataSource.Factory(this, okHttpDataSourceFactory)
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
        val mediaSourceFactory = DefaultMediaSourceFactory(hybridDataSourceFactory, extractorsFactory)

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
        }.setEnableDecoderFallback(true)

        return ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                // Asegura salida de audio activa al 100% y desactiva decodificación de video
                // (útil si YouTube requiere fallback a un stream progresivo muxed MP4).
                volume = 1.0f
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .build()
                addListener(servicePlayerListener)
            }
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

            val currentUri = item.localConfiguration?.uri?.toString().orEmpty()
            val videoId = track.videoId
            if (track.isRemote && !videoId.isNullOrBlank()) {
                // Consulta silenciosa en segundo plano y programación de mensajes en ExoPlayer
                prepareSponsorBlockForCurrentItem(player)
            } else {
                cancelScheduledSponsorMessages()
                sponsorFetchJob?.cancel()
                activeSponsorVideoId = null
            }

            if (track.isRemote && !videoId.isNullOrBlank() && currentUri.isBlank()) {
                val index = player.currentMediaItemIndex
                serviceScope.launch {
                    val prefs = preferencesDataStore.preferencesFlow.first()
                    val cached = playbackCache.getValidStream(videoId)
                    val resolvedStream = cached ?: repository
                        .resolveStreamForPlayback(track, prefs.preferOpusAudio)
                        .getOrNull()
                        ?.let { (_, stream) ->
                            playbackCache.putStream(stream)
                            if (stream.sponsorSegments.isNotEmpty()) {
                                activeSponsorSegmentsByVideoId[videoId] = stream.sponsorSegments
                            }
                            stream
                        }

                    if (resolvedStream != null && resolvedStream.streamUrl.isNotBlank() && index in 0 until player.mediaItemCount) {
                        val updatedItem = track.copy(
                            streamUrl = resolvedStream.streamUrl,
                            mimeType = resolvedStream.mimeType,
                            audioFormat = resolvedStream.audioFormat,
                            bitrateKbps = resolvedStream.bitrateKbps
                        ).toMediaItem(
                            resolvedUri = resolvedStream.streamUrl,
                            resolvedMimeType = resolvedStream.mimeType
                        )
                        player.replaceMediaItem(index, updatedItem)
                        player.volume = 1.0f
                        player.prepare()
                        player.play()
                        prepareSponsorBlockForCurrentItem(player)
                    }
                }
            }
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
     * Pre-resuelve en segundo plano el stream de la pista siguiente justo antes de iniciar el
     * fundido cruzado para que la transición sea inmediata y sin cortes de búfer.
     */
    private fun prefetchNextTrackForCrossfade(player: ExoPlayer) {
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex == lastPrefetchedNextIndex) return
        if (nextIndex !in 0 until player.mediaItemCount) return

        val nextItem = player.getMediaItemAt(nextIndex)
        val existingUri = nextItem.localConfiguration?.uri?.toString().orEmpty()
        val nextTrack = nextItem.toTrack()
        val nextVideoId = nextTrack.videoId
        if (!nextTrack.isRemote || nextVideoId.isNullOrBlank() || existingUri.isNotBlank()) {
            lastPrefetchedNextIndex = nextIndex
            return
        }

        lastPrefetchedNextIndex = nextIndex
        serviceScope.launch {
            val prefs = preferencesDataStore.preferencesFlow.first()
            if (prefs.isOfflineMode) return@launch

            val cached = playbackCache.getValidStream(nextVideoId)
            val resolvedStream = cached ?: withContext(Dispatchers.IO) {
                repository.resolveStreamForPlayback(nextTrack, prefs.preferOpusAudio)
                    .getOrNull()
                    ?.let { (_, stream) ->
                        playbackCache.putStream(stream)
                        if (stream.sponsorSegments.isNotEmpty()) {
                            activeSponsorSegmentsByVideoId[nextVideoId] = stream.sponsorSegments
                        }
                        stream
                    }
            }

            val activePlayer = exoPlayer ?: return@launch
            if (resolvedStream != null && resolvedStream.streamUrl.isNotBlank() && nextIndex in 0 until activePlayer.mediaItemCount) {
                val itemAtIdx = activePlayer.getMediaItemAt(nextIndex)
                if (itemAtIdx.toTrack().videoId == nextVideoId &&
                    itemAtIdx.localConfiguration?.uri?.toString().isNullOrBlank()
                ) {
                    val readyItem = nextTrack.copy(
                        streamUrl = resolvedStream.streamUrl,
                        mimeType = resolvedStream.mimeType,
                        audioFormat = resolvedStream.audioFormat,
                        bitrateKbps = resolvedStream.bitrateKbps
                    ).toMediaItem(
                        resolvedUri = resolvedStream.streamUrl,
                        resolvedMimeType = resolvedStream.mimeType
                    )
                    activePlayer.replaceMediaItem(nextIndex, readyItem)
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

            val effectivePreferOpus = if (switchCodecPreference) {
                !prefs.preferOpusAudio
            } else {
                prefs.preferOpusAudio
            }

            val freshResult = withContext(Dispatchers.IO) {
                youTubeMusicClient.refreshExpiredAudioStream(
                    videoIdOrUrl = videoId,
                    preferOpus = effectivePreferOpus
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

                val prefs = preferencesDataStore.preferencesFlow.first()
                if (prefs.skipSponsorSegments) {
                    checkAndSkipActiveSegment(player)
                }
                delay(SPONSOR_WATCHER_INTERVAL_MS)
            }
        }
    }

    /**
     * Resuelve bajo demanda los streams de YouTube Music sin anuncios para cualquier [MediaItem]
     * cuyo URI de audio aún no haya sido resuelto (o haya expirado).
     */
    private suspend fun resolvePlayableMediaItems(
        items: List<MediaItem>,
        priorityIndex: Int = 0
    ): MutableList<MediaItem> {
        val prefs = preferencesDataStore.preferencesFlow.first()
        val preferOpus = prefs.preferOpusAudio

        return items.mapIndexed { index, item ->
            val track = item.toTrack()
            val existingUri = item.localConfiguration?.uri?.toString().orEmpty()
            val isAlreadyLocalFile = track.isLocal && existingUri.isNotBlank()
            if (isAlreadyLocalFile) {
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
                    val resolved = repository.resolveStreamForPlayback(track, preferOpus = preferOpus)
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
                        onFailure = { item }
                    )
                } else {
                    item
                }
            } else {
                item
            }
        }.toMutableList()
    }

    private inner class ZuneLibrarySessionCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> = serviceScope.asListenableFuture {
            val rootItem = TrackMediaMapper.buildBrowsableFolder(
                mediaId = NODE_ROOT,
                title = "Zune Music",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
            )
            LibraryResult.ofItem(rootItem, params)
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
            val match = (playbackCache.recentTracks.value + cachedRotationItems + loadLocalAndDownloadedTracks())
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

            // Resuelve en segundo plano la pista siguiente para transiciones fluidas
            val nextIdx = safeStart + 1
            if (nextIdx in resolved.indices) {
                serviceScope.launch {
                    val nextTrack = resolved[nextIdx].toTrack()
                    val videoId = nextTrack.videoId
                    if (nextTrack.isRemote && !videoId.isNullOrBlank() && playbackCache.getValidStream(videoId) == null) {
                        val prefs = preferencesDataStore.preferencesFlow.first()
                        repository.resolveStreamForPlayback(nextTrack, prefs.preferOpusAudio)
                            .onSuccess { (_, stream) -> playbackCache.putStream(stream) }
                    }
                }
            }

            MediaSession.MediaItemsWithStartPosition(resolved, safeStart, startPositionMs)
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

    private fun buildAndroidAutoRootNodes(): List<MediaItem> = listOf(
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = NODE_ROTATION,
            title = "En rotación",
            subtitle = "Sugerencias basadas en tus artistas",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        ),
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = NODE_RECENT,
            title = "Escuchado recientemente",
            subtitle = "Tu historial reciente",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        ),
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = NODE_LOCAL,
            title = "Biblioteca Local",
            subtitle = "Canciones offline en el dispositivo",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
        ),
        TrackMediaMapper.buildBrowsableFolder(
            mediaId = NODE_PLAYLISTS,
            title = "Playlists",
            subtitle = "Tus listas híbridas en Room",
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
        )
    )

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
        const val NODE_ROTATION = "zune_rotation"
        const val NODE_RECENT = "zune_recent"
        const val NODE_LOCAL = "zune_local"
        const val NODE_PLAYLISTS = "zune_playlists"
        const val NODE_PLAYLIST_PREFIX = "zune_playlist:"

        private const val SPONSOR_WATCHER_INTERVAL_MS = 400L
        private const val SEGMENT_END_MARGIN_MS = 450L
        private const val OUTRO_END_TOLERANCE_MS = 1_000L
        private const val SKIP_COOLDOWN_MS = 650L
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_GONE = 410
        private const val MAX_EXPIRED_STREAM_RETRIES = 2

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
