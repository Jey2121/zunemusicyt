package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.util.Log
import android.view.TextureView
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.diagnostics.ZuneDiagnosticLog
import com.example.domain.model.Track
import com.example.playback.TrackMediaMapper.toMediaItem
import com.example.playback.TrackMediaMapper.toTrack
import com.example.ui.home.PlaybackUiState
import com.example.ui.home.ZuneRepeatMode
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Controlador singleton respaldado por Media3 [MediaController] que comunica la interfaz Compose
 * con [ZunePlaybackService] (servicio en segundo plano, notificaciones y Android Auto).
 */
@Singleton
class ZunePlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playbackCache: ZunePlaybackCache
) {
    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var progressTickerJob: Job? = null
    private var secondaryRecordJob: Job? = null
    private var bufferingWatchdogJob: Job? = null
    private var bufferingWatchdogTrackId: String? = null
    private var queueLoadJob: Job? = null
    private val queueLoadCounter = AtomicLong(0L)
    @Volatile
    private var activeQueueLoadGeneration: Long = 0L
    @Volatile
    private var pendingAnchorLoadToken: String? = null
    private var pendingAnchorReady: CompletableDeferred<Unit>? = null
    @Volatile
    private var activeProgressiveQueueToken: String? = null
    @Volatile
    private var activeProgressiveExpectedSize: Int = 0
    @Volatile
    private var progressiveItemsDispatched: Boolean = false
    private var lastFailedOrTimedOutTrackId: String? = null
    @Volatile
    private var hasCurrentTrackStartedPlayback: Boolean = false
    @Volatile
    private var lastObservedTrackId: String? = null
    private var transientNoticeJob: Job? = null
    @Volatile
    private var activeSkipNotice: String? = null
    private var pendingCommand: ((MediaController) -> Unit)? = null
    private var pendingVideoTextureViewRef: WeakReference<TextureView>? = null

    init {
        connect()
        controllerScope.launch {
            playbackCache.playbackNotice.collect { notice ->
                showTransientNotice(notice)
            }
        }
    }

    private fun showTransientNotice(message: String) {
        transientNoticeJob?.cancel()
        activeSkipNotice = message
        _playbackState.update { state ->
            state.copy(isBuffering = false, playbackError = message)
        }
        transientNoticeJob = controllerScope.launch {
            delay(SKIP_NOTICE_DISPLAY_MS)
            if (activeSkipNotice == message) {
                activeSkipNotice = null
                _playbackState.update { state ->
                    if (state.playbackError == message) state.copy(playbackError = null) else state
                }
            }
        }
    }

    /**
     * Inicia la conexión asíncrona al [SessionToken] de [ZunePlaybackService].
     */
    fun connect() {
        if (controllerFuture != null) return
        val sessionToken = SessionToken(
            context,
            ComponentName(context, ZunePlaybackService::class.java)
        )
        val future = MediaController.Builder(context, sessionToken)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                    val isCastingExtra = extras.getBoolean(ZunePlaybackService.SESSION_EXTRA_IS_CASTING, false)
                    val outputName = extras.getString(ZunePlaybackService.SESSION_EXTRA_OUTPUT_NAME)
                    val ctxType = extras.getString(ZunePlaybackService.SESSION_EXTRA_CONTEXT_TYPE)
                    val ctxId = extras.getString(ZunePlaybackService.SESSION_EXTRA_CONTEXT_ID)
                    val ctxTitle = extras.getString(ZunePlaybackService.SESSION_EXTRA_CONTEXT_TITLE)
                    val podVideoMediaId = extras.getString(ZunePlaybackService.SESSION_EXTRA_PODCAST_VIDEO_MEDIA_ID)
                    val podHasVideo = extras.getBoolean(ZunePlaybackService.SESSION_EXTRA_PODCAST_HAS_VIDEO, false)
                    val podVideoMode = extras.getBoolean(ZunePlaybackService.SESSION_EXTRA_PODCAST_VIDEO_MODE, false)
                    _playbackState.update { state ->
                        val activeTrack = state.currentTrack
                        val appliesToCurrent = activeTrack != null &&
                            activeTrack.isPodcastEpisode &&
                            !podVideoMediaId.isNullOrBlank() &&
                            podVideoMediaId == activeTrack.id
                        state.copy(
                            isRemotePlayback = isCastingExtra ||
                                controller.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE,
                            activeOutputLabel = outputName ?: state.activeOutputLabel,
                            playbackContextType = ctxType?.takeIf { it.isNotBlank() && it != "NONE" },
                            playbackContextId = ctxId?.takeIf { it.isNotBlank() },
                            playbackContextTitle = ctxTitle?.takeIf { it.isNotBlank() },
                            podcastHasVideo = appliesToCurrent && podHasVideo,
                            isPodcastVideoMode = appliesToCurrent && podHasVideo && podVideoMode
                        )
                    }
                }
            })
            .buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { controller ->
                        if (controllerFuture !== future) {
                            MediaController.releaseFuture(future)
                            return@addListener
                        }
                        mediaController = controller
                        controller.addListener(controllerListener)
                        _isConnected.value = true
                        pendingVideoTextureViewRef?.get()?.let { view ->
                            runCatching { controller.setVideoTextureView(view) }
                        }
                        syncFromController(controller)
                        pendingCommand?.let { action ->
                            pendingCommand = null
                            action(controller)
                        }
                    }
                    .onFailure {
                        if (controllerFuture === future) {
                            controllerFuture = null
                        }
                        _isConnected.value = false
                    }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    /**
     * Prepara una pista inicial en el mini-reproductor sin iniciar reproducción automática.
     */
    fun seedInitialPreview(track: Track, queue: List<Track>) {
        playbackCache.seedRecentTracksIfEmpty(queue)
        if (_playbackState.value.currentTrack == null) {
            _playbackState.update { state ->
                state.copy(
                    currentTrack = track,
                    queue = queue,
                    currentIndex = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0),
                    durationMs = track.durationMs
                )
            }
        }
    }

    /**
     * Reproduce una pista y su cola a través de [ZunePlaybackService], donde los streams de
     * YouTube Music se resuelven bajo demanda sin anuncios.
     * En reproducción estándar (no Cast), envía y reproduce primero únicamente la canción elegida
     * y después inserta las anteriores y posteriores conservando orden e índice.
     */
    fun playTrack(track: Track, queue: List<Track>, startPositionMs: Long = 0L) {
        val effectiveQueue = queue.ifEmpty { listOf(track) }
        val startIndex = effectiveQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        val safeStartPositionMs = startPositionMs.coerceAtLeast(0L)
        val generation = queueLoadCounter.incrementAndGet()
        activeQueueLoadGeneration = generation

        // Cancela de inmediato la carga de cola y watchdog de la canción anterior
        queueLoadJob?.cancel()
        queueLoadJob = null
        pendingAnchorReady?.cancel()
        pendingAnchorReady = null
        pendingAnchorLoadToken = null
        activeProgressiveQueueToken = null
        activeProgressiveExpectedSize = 0
        progressiveItemsDispatched = false
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogTrackId = null
        transientNoticeJob?.cancel()
        activeSkipNotice = null
        lastFailedOrTimedOutTrackId = null
        hasCurrentTrackStartedPlayback = false
        lastObservedTrackId = track.id
        playbackCache.resetAutoSkipCounter()
        playbackCache.clearStreamDiagnostic(track.id, track.videoId)
        playbackCache.markPlayAttemptStart(track.id)
        Log.i("ZuneStreamDiag", "START [${track.title}] id=${track.id} vid=${track.videoId ?: "-"}")

        _playbackState.update { state ->
            state.copy(
                currentTrack = track,
                queue = effectiveQueue,
                currentIndex = startIndex,
                isPlaying = false,
                playWhenReady = true,
                isBuffering = true,
                positionMs = safeStartPositionMs,
                durationMs = track.durationMs,
                playbackError = null,
                playbackSpeed = if (track.isPodcastEpisode) state.playbackSpeed else 1.0f
            )
        }
        _playbackPositionMs.value = safeStartPositionMs
        startBufferingWatchdog(track.id)

        val isRemoteCast = _playbackState.value.isRemotePlayback ||
            mediaController?.deviceInfo?.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE

        if (isRemoteCast) {
            // Mantiene el flujo original intacto para Google Cast
            queueLoadJob = controllerScope.launch {
                val mediaItems = withContext(Dispatchers.Default) {
                    effectiveQueue.map { item -> buildMediaItemFromCache(item) }
                }
                if (!isActive || generation != activeQueueLoadGeneration) return@launch
                runWhenConnected { controller ->
                    if (generation != activeQueueLoadGeneration) return@runWhenConnected
                    controller.setMediaItems(mediaItems, startIndex, safeStartPositionMs)
                    controller.prepare()
                    controller.play()
                }
            }
        } else {
            val loadToken = "${generation}_${track.id}"
            val hasSurroundingTracks = effectiveQueue.size > 1
            val anchorReady = if (hasSurroundingTracks) CompletableDeferred<Unit>() else null
            if (hasSurroundingTracks) {
                pendingAnchorLoadToken = loadToken
                pendingAnchorReady = anchorReady
                activeProgressiveQueueToken = loadToken
                activeProgressiveExpectedSize = effectiveQueue.size
            }

            queueLoadJob = controllerScope.launch {
                try {
                    val anchorItem = withContext(Dispatchers.Default) {
                        buildMediaItemFromCache(
                            item = track,
                            directSingleStart = true,
                            queueLoadToken = loadToken
                        )
                    }
                    if (!isActive || generation != activeQueueLoadGeneration) return@launch

                    // Prioridad: despacha primero solo la pista elegida en el hilo principal
                    runWhenConnected { controller ->
                        if (generation != activeQueueLoadGeneration) return@runWhenConnected
                        controller.setMediaItems(listOf(anchorItem), 0, safeStartPositionMs)
                        controller.prepare()
                        controller.play()
                    }

                    if (!hasSurroundingTracks || anchorReady == null) return@launch

                    // Prepara anteriores y posteriores fuera del hilo principal mientras arranca la elegida
                    val (beforeItems, afterItems) = withContext(Dispatchers.Default) {
                        val before = effectiveQueue.subList(0, startIndex).map { item ->
                            buildMediaItemFromCache(
                                item = item,
                                skipNetworkResolution = true,
                                queueLoadToken = loadToken
                            )
                        }
                        val after = if (startIndex + 1 < effectiveQueue.size) {
                            effectiveQueue.subList(startIndex + 1, effectiveQueue.size).map { item ->
                                buildMediaItemFromCache(
                                    item = item,
                                    skipNetworkResolution = true,
                                    queueLoadToken = loadToken
                                )
                            }
                        } else {
                            emptyList()
                        }
                        before to after
                    }
                    if (!isActive || generation != activeQueueLoadGeneration) return@launch

                    val ready = withTimeoutOrNull(ANCHOR_READY_TIMEOUT_MS) {
                        anchorReady.await()
                    }
                    if (ready == null || !isActive || generation != activeQueueLoadGeneration) return@launch

                    val controller = mediaController ?: return@launch
                    if (!controller.isConnected ||
                        controller.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE ||
                        controller.mediaItemCount != 1
                    ) {
                        return@launch
                    }
                    val activeToken = controller.currentMediaItem?.mediaMetadata?.extras
                        ?.getString(TrackMediaMapper.EXTRA_QUEUE_LOAD_TOKEN)
                    if (activeToken != loadToken) return@launch

                    progressiveItemsDispatched = true
                    if (beforeItems.isNotEmpty()) {
                        controller.addMediaItems(0, beforeItems)
                    }
                    if (afterItems.isNotEmpty()) {
                        controller.addMediaItems(afterItems)
                    }
                } finally {
                    if (pendingAnchorLoadToken == loadToken) {
                        pendingAnchorLoadToken = null
                        pendingAnchorReady = null
                    }
                    if (activeProgressiveQueueToken == loadToken && !progressiveItemsDispatched) {
                        activeProgressiveQueueToken = null
                        activeProgressiveExpectedSize = 0
                    }
                }
            }
        }

        secondaryRecordJob?.cancel()
        secondaryRecordJob = controllerScope.launch(Dispatchers.IO) {
            delay(250L)
            playbackCache.recordPlayedTrack(track)
        }
    }

    private fun buildMediaItemFromCache(
        item: Track,
        directSingleStart: Boolean = false,
        skipNetworkResolution: Boolean = false,
        queueLoadToken: String? = null
    ): MediaItem {
        val resolvedVideoId = item.videoId?.takeIf { it.isNotBlank() }
            ?: playbackCache.getMappedYouTubeVideoId(item.id)
            ?: playbackCache.getMappedYouTubeVideoIdBySignature(item.title, item.artist)
        val cachedStream = resolvedVideoId?.let { playbackCache.getValidStream(it) }
        val effectiveItem = if (resolvedVideoId != null && item.videoId.isNullOrBlank()) {
            item.copy(videoId = resolvedVideoId)
        } else {
            item
        }
        val baseItem = effectiveItem.toMediaItem(
            resolvedUri = cachedStream?.streamUrl,
            resolvedMimeType = cachedStream?.mimeType
        )
        if (!directSingleStart && !skipNetworkResolution && queueLoadToken.isNullOrBlank()) {
            return baseItem
        }
        val updatedExtras = Bundle(baseItem.mediaMetadata.extras ?: Bundle.EMPTY).apply {
            if (directSingleStart) putBoolean(TrackMediaMapper.EXTRA_DIRECT_SINGLE_START, true)
            if (skipNetworkResolution) putBoolean(TrackMediaMapper.EXTRA_SKIP_NETWORK_RESOLUTION, true)
            if (!queueLoadToken.isNullOrBlank()) putString(TrackMediaMapper.EXTRA_QUEUE_LOAD_TOKEN, queueLoadToken)
        }
        val updatedMeta = baseItem.mediaMetadata.buildUpon().setExtras(updatedExtras).build()
        return baseItem.buildUpon().setMediaMetadata(updatedMeta).build()
    }

    fun togglePlayPause() {
        val current = _playbackState.value
        val activeTrack = current.currentTrack ?: return

        runWhenConnected { controller ->
            when {
                controller.mediaItemCount == 0 ||
                    (controller.playbackState == Player.STATE_IDLE && controller.playerError != null) -> {
                    playTrack(activeTrack, current.queue.ifEmpty { listOf(activeTrack) })
                }
                controller.isPlaying -> {
                    controller.pause()
                }
                controller.playbackState == Player.STATE_BUFFERING -> {
                    // Permite cancelar una carga atascada tocando el botón Play/Pause
                    bufferingWatchdogJob?.cancel()
                    bufferingWatchdogTrackId = null
                    lastFailedOrTimedOutTrackId = activeTrack.id
                    controller.playWhenReady = false
                    controller.stop()
                    _playbackState.update { it.copy(isBuffering = false, isPlaying = false, playWhenReady = false) }
                }
                controller.playbackState == Player.STATE_IDLE -> {
                    lastFailedOrTimedOutTrackId = null
                    _playbackState.update { it.copy(isBuffering = true, playWhenReady = true, playbackError = null) }
                    startBufferingWatchdog(activeTrack.id)
                    controller.prepare()
                    controller.play()
                }
                else -> {
                    lastFailedOrTimedOutTrackId = null
                    controller.play()
                }
            }
        }
    }

    fun skipToNext() {
        playbackCache.resetAutoSkipCounter()
        val current = _playbackState.value
        runWhenConnected { controller ->
            if (controller.mediaItemCount == 0) {
                val queue = current.queue
                if (queue.isNotEmpty()) {
                    val nextIdx = (current.currentIndex + 1) % queue.size
                    playTrack(queue[nextIdx], queue)
                }
                return@runWhenConnected
            }
            if (controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem()
                controller.play()
            } else if (controller.mediaItemCount > 0) {
                controller.seekToDefaultPosition(0)
                controller.play()
            }
        }
    }

    fun skipToPrevious() {
        playbackCache.resetAutoSkipCounter()
        val current = _playbackState.value
        runWhenConnected { controller ->
            if (controller.mediaItemCount == 0) return@runWhenConnected
            if (controller.currentPosition > 3_000L) {
                controller.seekTo(0L)
            } else if (controller.hasPreviousMediaItem()) {
                controller.seekToPreviousMediaItem()
                controller.play()
            } else if (current.queue.isNotEmpty()) {
                controller.seekToDefaultPosition(controller.mediaItemCount - 1)
                controller.play()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val duration = mediaController?.duration?.takeIf { it > 0L }
            ?: _playbackState.value.durationMs
        val clamped = positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
        _playbackPositionMs.value = clamped
        runWhenConnected { controller ->
            if (controller.mediaItemCount > 0) {
                controller.seekTo(clamped)
            }
        }
    }

    fun seekBy(deltaMs: Long) {
        val basePos = mediaController?.currentPosition?.coerceAtLeast(0L)
            ?: _playbackPositionMs.value
        seekTo(basePos + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(1.0f, 2.0f)
        _playbackState.update { it.copy(playbackSpeed = clamped) }
        runWhenConnected { controller ->
            val args = Bundle().apply {
                putFloat(ZunePlaybackService.EXTRA_PLAYBACK_SPEED, clamped)
            }
            controller.sendCustomCommand(
                SessionCommand(ZunePlaybackService.COMMAND_SET_PLAYBACK_SPEED, Bundle.EMPTY),
                args
            )
        }
    }

    fun setPodcastVideoMode(enabled: Boolean) {
        val current = _playbackState.value
        val activeTrack = current.currentTrack ?: return
        if (!activeTrack.isPodcastEpisode || (enabled && !current.podcastHasVideo)) return
        runWhenConnected { controller ->
            val args = Bundle().apply {
                putBoolean(ZunePlaybackService.EXTRA_PODCAST_VIDEO_ENABLED, enabled)
            }
            controller.sendCustomCommand(
                SessionCommand(ZunePlaybackService.COMMAND_SET_PODCAST_VIDEO_MODE, Bundle.EMPTY),
                args
            )
        }
    }

    fun setPodcastVideoForeground(isForeground: Boolean) {
        val controller = mediaController ?: return
        if (!_isConnected.value) return
        val args = Bundle().apply {
            putBoolean(ZunePlaybackService.EXTRA_PODCAST_VIDEO_FOREGROUND, isForeground)
        }
        controller.sendCustomCommand(
            SessionCommand(ZunePlaybackService.COMMAND_SET_PODCAST_VIDEO_FOREGROUND, Bundle.EMPTY),
            args
        )
    }

    fun attachVideoTextureView(textureView: TextureView) {
        pendingVideoTextureViewRef = WeakReference(textureView)
        val controller = mediaController ?: return
        if (_isConnected.value) {
            runCatching { controller.setVideoTextureView(textureView) }
        }
    }

    fun clearVideoTextureView(textureView: TextureView) {
        if (pendingVideoTextureViewRef?.get() === textureView) {
            pendingVideoTextureViewRef = null
        }
        mediaController?.let { controller ->
            if (_isConnected.value) {
                runCatching { controller.clearVideoTextureView(textureView) }
            }
        }
    }

    fun toggleShuffle() {
        val nextShuffle = !_playbackState.value.isShuffleEnabled
        _playbackState.update { it.copy(isShuffleEnabled = nextShuffle) }
        runWhenConnected { controller ->
            controller.shuffleModeEnabled = nextShuffle
        }
    }

    fun cycleRepeatMode() {
        val nextMode = when (_playbackState.value.repeatMode) {
            ZuneRepeatMode.OFF -> ZuneRepeatMode.ALL
            ZuneRepeatMode.ALL -> ZuneRepeatMode.ONE
            ZuneRepeatMode.ONE -> ZuneRepeatMode.OFF
        }
        _playbackState.update { it.copy(repeatMode = nextMode) }
        runWhenConnected { controller ->
            controller.repeatMode = when (nextMode) {
                ZuneRepeatMode.OFF -> Player.REPEAT_MODE_OFF
                ZuneRepeatMode.ALL -> Player.REPEAT_MODE_ALL
                ZuneRepeatMode.ONE -> Player.REPEAT_MODE_ONE
            }
        }
    }

    fun enqueueTrack(track: Track) {
        _playbackState.update { state ->
            state.copy(queue = state.queue + track)
        }
        runWhenConnected { controller ->
            val cachedStream = track.videoId?.let { playbackCache.getValidStream(it) }
            controller.addMediaItem(
                track.toMediaItem(
                    resolvedUri = cachedStream?.streamUrl,
                    resolvedMimeType = cachedStream?.mimeType
                )
            )
        }
    }

    fun playNextTrack(track: Track) {
        val currentState = _playbackState.value
        if (currentState.currentTrack == null || currentState.queue.isEmpty()) {
            playTrack(track, listOf(track))
            return
        }
        val insertIndex = (currentState.currentIndex + 1).coerceIn(0, currentState.queue.size)
        _playbackState.update { state ->
            val updatedQueue = state.queue.toMutableList().apply {
                add(insertIndex.coerceIn(0, size), track)
            }
            state.copy(queue = updatedQueue)
        }
        runWhenConnected { controller ->
            val cachedStream = track.videoId?.let { playbackCache.getValidStream(it) }
            val mediaItem = track.toMediaItem(
                resolvedUri = cachedStream?.streamUrl,
                resolvedMimeType = cachedStream?.mimeType
            )
            if (controller.mediaItemCount == 0) {
                playTrack(track, listOf(track))
            } else {
                val safeIndex = (controller.currentMediaItemIndex + 1)
                    .coerceIn(0, controller.mediaItemCount)
                controller.addMediaItem(safeIndex, mediaItem)
            }
        }
    }

    fun playFromQueue(index: Int) {
        val queue = _playbackState.value.queue
        val target = queue.getOrNull(index) ?: return
        runWhenConnected { controller ->
            if (index in 0 until controller.mediaItemCount) {
                controller.seekToDefaultPosition(index)
                controller.prepare()
                controller.play()
            } else {
                playTrack(target, queue)
            }
        }
    }

    fun removeFromQueue(index: Int) {
        val state = _playbackState.value
        if (index !in state.queue.indices || index == state.currentIndex) return
        _playbackState.update { current ->
            val nextQueue = current.queue.toMutableList().apply { removeAt(index) }
            val nextIndex = if (index < current.currentIndex) current.currentIndex - 1 else current.currentIndex
            val nextShuffleOrder = current.shuffledOrderIndices
                .filter { it != index }
                .map { oldIdx -> if (oldIdx > index) oldIdx - 1 else oldIdx }
            current.copy(
                queue = nextQueue,
                currentIndex = nextIndex,
                shuffledOrderIndices = if (current.isShuffleEnabled) nextShuffleOrder else emptyList()
            )
        }
        runWhenConnected { controller ->
            if (index in 0 until controller.mediaItemCount && index != controller.currentMediaItemIndex) {
                controller.removeMediaItem(index)
            }
        }
    }

    /**
     * Reordena un elemento de la cola sin reiniciar la pista actual y respetando
     * el orden real de reproducción tanto lineal como en modo aleatorio.
     *
     * @param fromIndex índice real del elemento en `queue` / `MediaController`.
     * @param toIndex índice real destino en `queue` / `MediaController` (para `moveMediaItem`).
     * @param toShufflePosition posición destino opcional dentro de `shuffledOrderIndices`
     *        cuando el modo aleatorio está activo (evita ambigüedad cuando el orden lineal y
     *        el aleatorio van en sentidos opuestos).
     */
    fun moveQueueItem(fromIndex: Int, toIndex: Int, toShufflePosition: Int? = null) {
        val state = _playbackState.value
        val count = state.queue.size
        if (count <= 1) return
        if (fromIndex !in state.queue.indices || toIndex !in state.queue.indices) return
        if (fromIndex == state.currentIndex) return

        val isShuffled = state.isShuffleEnabled
        var computedRemappedShuffleOrder: IntArray? = null

        if (isShuffled) {
            val baseOrder = state.shuffledOrderIndices.takeIf { it.size == count }
                ?: List(count) { it }
            val fromPos = baseOrder.indexOf(fromIndex)
            val toPos = (toShufflePosition ?: baseOrder.indexOf(toIndex)).coerceIn(0, count - 1)
            if (fromPos != -1 && fromPos != toPos) {
                val reorderedOldIndices = baseOrder.toMutableList().apply {
                    val movedIdx = removeAt(fromPos)
                    add(toPos, movedIdx)
                }
                computedRemappedShuffleOrder = reorderedOldIndices.map { oldIdx ->
                    remapIndexAfterMove(oldIdx, fromIndex, toIndex)
                }.toIntArray()
            } else if (fromIndex == toIndex) {
                return
            }
        } else if (fromIndex == toIndex) {
            return
        }

        val pendingShuffleOrder = computedRemappedShuffleOrder
        _playbackState.update { current ->
            if (fromIndex !in current.queue.indices || toIndex !in current.queue.indices) return@update current
            val nextQueue = current.queue.toMutableList().apply {
                val moved = removeAt(fromIndex)
                add(toIndex.coerceIn(0, size), moved)
            }
            val nextCurrentIndex = remapIndexAfterMove(current.currentIndex, fromIndex, toIndex)
            current.copy(
                queue = nextQueue,
                currentIndex = nextCurrentIndex,
                shuffledOrderIndices = if (current.isShuffleEnabled && pendingShuffleOrder != null) {
                    pendingShuffleOrder.toList()
                } else {
                    current.shuffledOrderIndices
                }
            )
        }

        runWhenConnected { controller ->
            val mediaCount = controller.mediaItemCount
            if (fromIndex in 0 until mediaCount && toIndex in 0 until mediaCount) {
                if (fromIndex != toIndex) {
                    controller.moveMediaItem(fromIndex, toIndex)
                }
                if (controller.shuffleModeEnabled && pendingShuffleOrder != null && pendingShuffleOrder.size == mediaCount) {
                    val args = Bundle().apply {
                        putIntArray(ZunePlaybackService.EXTRA_SHUFFLE_ORDER, pendingShuffleOrder)
                    }
                    controller.sendCustomCommand(
                        SessionCommand(ZunePlaybackService.COMMAND_SET_SHUFFLE_ORDER, Bundle.EMPTY),
                        args
                    )
                }
            }
        }
    }

    private fun remapIndexAfterMove(idx: Int, from: Int, to: Int): Int = when {
        from == to -> idx
        idx == from -> to
        from < to && idx in (from + 1)..to -> idx - 1
        from > to && idx in to until from -> idx + 1
        else -> idx
    }

    private fun extractRealShuffleOrder(controller: MediaController): List<Int> {
        val count = controller.mediaItemCount
        if (count <= 0 || !controller.shuffleModeEnabled) return emptyList()
        val timeline = controller.currentTimeline
        if (timeline.isEmpty || timeline.windowCount != count) {
            return List(count) { it }
        }
        val order = ArrayList<Int>(count)
        val visited = BooleanArray(count)
        var cursor = timeline.getFirstWindowIndex(/* shuffleModeEnabled = */ true)
        while (cursor != C.INDEX_UNSET && cursor in 0 until count && !visited[cursor]) {
            visited[cursor] = true
            order.add(cursor)
            cursor = timeline.getNextWindowIndex(
                cursor,
                Player.REPEAT_MODE_OFF,
                /* shuffleModeEnabled = */ true
            )
        }
        if (order.size < count) {
            for (i in 0 until count) {
                if (!visited[i]) order.add(i)
            }
        }
        return order
    }

    fun updateTrackFavoriteState(trackId: String, isFavorite: Boolean) {
        _playbackState.update { state ->
            state.copy(
                currentTrack = state.currentTrack?.let {
                    if (it.id == trackId) it.copy(isFavorite = isFavorite) else it
                },
                queue = state.queue.map {
                    if (it.id == trackId) it.copy(isFavorite = isFavorite) else it
                }
            )
        }
    }

    /**
     * Actualiza al instante carátula, título, artista, álbum, duración y `videoId` de una pista
     * enriquecida en `NowPlayingScreen`, el mini-reproductor y la sesión activa (Android Auto).
     */
    fun updateTrackMetadata(track: Track) {
        val cleanArtwork = track.artworkUri?.takeIf { it.isNotBlank() }
        val cleanVideoId = track.videoId?.takeIf { it.isNotBlank() }
        _playbackState.update { state ->
            fun merge(existing: Track): Track {
                if (existing.id != track.id) return existing
                return existing.copy(
                    title = track.title.ifBlank { existing.title },
                    artist = track.artist.ifBlank { existing.artist },
                    album = track.album.ifBlank { existing.album },
                    durationMs = if (track.durationMs > 0L) track.durationMs else existing.durationMs,
                    artworkUri = cleanArtwork ?: existing.artworkUri,
                    videoId = cleanVideoId ?: existing.videoId
                )
            }
            val updatedCurrent = state.currentTrack?.let(::merge)
            val updatedDuration = if (
                updatedCurrent?.id == track.id && track.durationMs > 0L
            ) {
                track.durationMs
            } else {
                state.durationMs
            }
            state.copy(
                currentTrack = updatedCurrent,
                durationMs = updatedDuration,
                queue = state.queue.map(::merge)
            )
        }
        val args = Bundle().apply {
            putString(ZunePlaybackService.EXTRA_META_TRACK_ID, track.id)
            putString(ZunePlaybackService.EXTRA_META_TITLE, track.title)
            putString(ZunePlaybackService.EXTRA_META_ARTIST, track.artist)
            putString(ZunePlaybackService.EXTRA_META_ALBUM, track.album)
            putString(ZunePlaybackService.EXTRA_META_ARTWORK_URI, cleanArtwork)
            putString(ZunePlaybackService.EXTRA_META_VIDEO_ID, cleanVideoId)
            putLong(ZunePlaybackService.EXTRA_META_DURATION_MS, track.durationMs)
        }
        runWhenConnected { controller ->
            controller.sendCustomCommand(
                SessionCommand(ZunePlaybackService.COMMAND_UPDATE_TRACK_METADATA, Bundle.EMPTY),
                args
            )
        }
    }

    fun setPreferredAudioOutputDevice(deviceId: Int?) {
        val args = Bundle().apply {
            if (deviceId == null) {
                putBoolean(ZunePlaybackService.EXTRA_RESET_TO_DEFAULT, true)
            } else {
                putBoolean(ZunePlaybackService.EXTRA_RESET_TO_DEFAULT, false)
                putInt(ZunePlaybackService.EXTRA_AUDIO_DEVICE_ID, deviceId)
            }
        }
        runWhenConnected { controller ->
            controller.sendCustomCommand(
                SessionCommand(ZunePlaybackService.COMMAND_SET_AUDIO_OUTPUT_DEVICE, Bundle.EMPTY),
                args
            )
        }
    }

    fun stopAndClear() {
        queueLoadCounter.incrementAndGet()
        activeQueueLoadGeneration = queueLoadCounter.get()
        queueLoadJob?.cancel()
        queueLoadJob = null
        pendingAnchorReady?.cancel()
        pendingAnchorReady = null
        pendingAnchorLoadToken = null
        activeProgressiveQueueToken = null
        activeProgressiveExpectedSize = 0
        progressiveItemsDispatched = false
        progressTickerJob?.cancel()
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogTrackId = null
        lastFailedOrTimedOutTrackId = null
        hasCurrentTrackStartedPlayback = false
        lastObservedTrackId = null
        mediaController?.let { controller ->
            controller.stop()
            controller.clearMediaItems()
        }
        _playbackState.value = PlaybackUiState()
    }

    fun release() {
        queueLoadCounter.incrementAndGet()
        activeQueueLoadGeneration = queueLoadCounter.get()
        queueLoadJob?.cancel()
        queueLoadJob = null
        pendingAnchorReady?.cancel()
        pendingAnchorReady = null
        pendingAnchorLoadToken = null
        activeProgressiveQueueToken = null
        activeProgressiveExpectedSize = 0
        progressiveItemsDispatched = false
        progressTickerJob?.cancel()
        secondaryRecordJob?.cancel()
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogTrackId = null
        pendingCommand = null
        pendingVideoTextureViewRef?.get()?.let { view ->
            runCatching { mediaController?.clearVideoTextureView(view) }
        }
        pendingVideoTextureViewRef = null
        mediaController?.removeListener(controllerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        _isConnected.value = false
    }

    private fun runWhenConnected(action: (MediaController) -> Unit) {
        val controller = mediaController
        if (controller != null && _isConnected.value) {
            action(controller)
        } else {
            pendingCommand = action
            connect()
        }
    }

    private val controllerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                hasCurrentTrackStartedPlayback = true
                playbackCache.resetAutoSkipCounter()
                transientNoticeJob?.cancel()
                activeSkipNotice = null
                lastFailedOrTimedOutTrackId = null
                val currentTrack = _playbackState.value.currentTrack
                playbackCache.clearStreamDiagnostic(currentTrack?.id, currentTrack?.videoId)
                _playbackState.update { state ->
                    if (state.playbackError != null) state.copy(playbackError = null) else state
                }
            }
            mediaController?.let { syncFromController(it) }
            if (isPlaying) {
                startProgressTicker()
            } else {
                progressTickerJob?.cancel()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            mediaController?.let { syncFromController(it) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            mediaController?.let { syncFromController(it) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val nextId = mediaItem?.mediaId
            if (nextId != lastObservedTrackId) {
                hasCurrentTrackStartedPlayback = false
                lastObservedTrackId = nextId
            }
            mediaController?.let { syncFromController(it) }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            mediaController?.let { syncFromController(it) }
        }

        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
            val isRemote = deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
            _playbackState.update { state ->
                state.copy(isRemotePlayback = isRemote)
            }
            mediaController?.let { syncFromController(it) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            val controller = mediaController
            val realOrder = if (shuffleModeEnabled && controller != null) {
                extractRealShuffleOrder(controller)
            } else {
                emptyList()
            }
            _playbackState.update {
                it.copy(
                    isShuffleEnabled = shuffleModeEnabled,
                    shuffledOrderIndices = realOrder
                )
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            val mapped = when (repeatMode) {
                Player.REPEAT_MODE_ALL -> ZuneRepeatMode.ALL
                Player.REPEAT_MODE_ONE -> ZuneRepeatMode.ONE
                else -> ZuneRepeatMode.OFF
            }
            _playbackState.update { it.copy(repeatMode = mapped) }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val rawRatio = (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                val clampedRatio = rawRatio.coerceIn(0.5f, 2.4f)
                _playbackState.update { state ->
                    if (state.podcastVideoAspectRatio != clampedRatio) {
                        state.copy(podcastVideoAspectRatio = clampedRatio)
                    } else {
                        state
                    }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val currentTrack = _playbackState.value.currentTrack
            val errorSummary = YouTubeMusicClient.summarizeStreamError(error)
            Log.w(
                "ZuneStreamDiag",
                "onPlayerError (esperando reintento/confirmación) [${currentTrack?.title}]: $errorSummary"
            )
        }
    }

    private fun isNetworkCurrentlyOnline(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    private fun startBufferingWatchdog(trackId: String) {
        bufferingWatchdogJob?.cancel()
        bufferingWatchdogTrackId = trackId
        bufferingWatchdogJob = controllerScope.launch {
            delay(BUFFERING_WATCHDOG_TIMEOUT_MS)
            val state = _playbackState.value
            val controller = mediaController
            val currentTrack = state.currentTrack
            if (currentTrack?.id == trackId && state.isBuffering && !state.isPlaying) {
                val diagnostic = playbackCache.getStreamDiagnostic(
                    currentTrack.id,
                    currentTrack.videoId
                ) ?: "Timeout buffering (${BUFFERING_WATCHDOG_TIMEOUT_MS}ms)"
                Log.e("ZuneStreamDiag", "Watchdog [${currentTrack.title}]: $diagnostic")
                ZuneDiagnosticLog.recordPlaybackError(currentTrack.title, "Watchdog: $diagnostic")

                val currentIndex = controller?.currentMediaItemIndex ?: C.INDEX_UNSET
                val nextIndex = controller?.nextMediaItemIndex ?: C.INDEX_UNSET
                val hasNext = controller != null &&
                    currentIndex != C.INDEX_UNSET &&
                    controller.hasNextMediaItem() &&
                    nextIndex != C.INDEX_UNSET &&
                    nextIndex != currentIndex
                val hasInternet = isNetworkCurrentlyOnline()
                val notPaused = controller?.playWhenReady == true
                val didNotStart = !hasCurrentTrackStartedPlayback &&
                    (controller?.currentPosition ?: 0L) < TRACK_START_THRESHOLD_MS

                if (!hasInternet) {
                    Log.w(
                        "ZuneStreamDiag",
                        "Sin conexión en watchdog [${currentTrack.title}]: sin salto ni stop; el servicio conserva posición y pausa"
                    )
                    bufferingWatchdogTrackId = null
                    _playbackState.update { current ->
                        if (current.currentTrack?.id == trackId && current.isBuffering && !current.isPlaying) {
                            current.copy(isBuffering = false)
                        } else {
                            current
                        }
                    }
                    return@launch
                }

                if (hasNext && hasInternet && notPaused && didNotStart) {
                    when (val decision = playbackCache.claimAutoSkip(trackId, currentIndex)) {
                        is ZunePlaybackCache.AutoSkipDecision.Skip -> {
                            val nextTrack = runCatching {
                                controller.getMediaItemAt(nextIndex).toTrack()
                            }.getOrNull()
                            Log.w(
                                "ZuneStreamDiag",
                                "AUTO_SKIP (watchdog) ${decision.skipNumber}/${decision.maxSkips} [${currentTrack.title}] -> [${nextTrack?.title ?: "?"}] reason=$diagnostic"
                            )
                            transientNoticeJob?.cancel()
                            activeSkipNotice = null
                            lastFailedOrTimedOutTrackId = null
                            hasCurrentTrackStartedPlayback = false
                            lastObservedTrackId = nextTrack?.id
                            nextTrack?.id?.let { playbackCache.markPlayAttemptStart(it) }
                            _playbackState.update { current ->
                                current.copy(playbackError = null, isBuffering = true)
                            }
                            controller.seekToNextMediaItem()
                            controller.prepare()
                            controller.play()
                            if (nextTrack != null && bufferingWatchdogTrackId != nextTrack.id) {
                                startBufferingWatchdog(nextTrack.id)
                            }
                            return@launch
                        }
                        ZunePlaybackCache.AutoSkipDecision.AlreadyHandled -> {
                            Log.d(
                                "ZuneStreamDiag",
                                "AUTO_SKIP (watchdog) omitido (ya gestionado) [${currentTrack.title}]"
                            )
                            return@launch
                        }
                        ZunePlaybackCache.AutoSkipDecision.LimitReached -> {
                            Log.w(
                                "ZuneStreamDiag",
                                "AUTO_SKIP (watchdog) detenido (límite ${ZunePlaybackCache.MAX_CONSECUTIVE_AUTO_SKIPS} saltos seguidos) [${currentTrack.title}] reason=$diagnostic"
                            )
                            lastFailedOrTimedOutTrackId = trackId
                            controller.playWhenReady = false
                            controller.stop()
                            _playbackState.update { current ->
                                if (current.currentTrack?.id == trackId && current.isBuffering && !current.isPlaying) {
                                    current.copy(
                                        isBuffering = false,
                                        isPlaying = false,
                                        playWhenReady = false,
                                        playbackError = null
                                    )
                                } else {
                                    current
                                }
                            }
                            return@launch
                        }
                    }
                }

                Log.w(
                    "ZuneStreamDiag",
                    "Sin auto-skip (watchdog) [${currentTrack.title}] (hasNext=$hasNext, online=$hasInternet, playWhenReady=$notPaused, didNotStart=$didNotStart)"
                )
                lastFailedOrTimedOutTrackId = trackId
                bufferingWatchdogTrackId = null
                controller?.playWhenReady = false
                if (didNotStart) {
                    controller?.stop()
                }
                _playbackState.update { current ->
                    if (current.currentTrack?.id == trackId && current.isBuffering && !current.isPlaying) {
                        current.copy(
                            isBuffering = false,
                            isPlaying = false,
                            playWhenReady = false,
                            playbackError = null
                        )
                    } else {
                        current
                    }
                }
            } else if (bufferingWatchdogTrackId == trackId) {
                bufferingWatchdogTrackId = null
            }
        }
    }

    private fun syncFromController(controller: MediaController) {
        val isRemote = controller.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
        val itemCount = controller.mediaItemCount
        if (itemCount == 0) {
            _playbackState.update { state ->
                state.copy(
                    isPlaying = controller.isPlaying,
                    playWhenReady = controller.playWhenReady && controller.playerError == null,
                    isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                    isRemotePlayback = isRemote
                )
            }
            return
        }

        val existingFavs = _playbackState.value.queue
            .filter { it.isFavorite }
            .map { it.id }
            .toSet()

        val syncedQueue = buildList(itemCount) {
            for (i in 0 until itemCount) {
                val track = controller.getMediaItemAt(i).toTrack()
                add(if (track.id in existingFavs) track.copy(isFavorite = true) else track)
            }
        }
        val currentIdx = controller.currentMediaItemIndex.coerceIn(0, syncedQueue.lastIndex)
        val activeTrack = syncedQueue.getOrNull(currentIdx)
        val duration = controller.duration.takeIf { it > 0L }
            ?: activeTrack?.durationMs
            ?: 0L

        val currentPos = controller.currentPosition.coerceAtLeast(0L)
        _playbackPositionMs.value = currentPos

        val sessionExtras = controller.sessionExtras
        val ctxType = sessionExtras.getString(ZunePlaybackService.SESSION_EXTRA_CONTEXT_TYPE)
            ?.takeIf { it.isNotBlank() && it != "NONE" }
        val ctxId = sessionExtras.getString(ZunePlaybackService.SESSION_EXTRA_CONTEXT_ID)
            ?.takeIf { it.isNotBlank() }
        val ctxTitle = sessionExtras.getString(ZunePlaybackService.SESSION_EXTRA_CONTEXT_TITLE)
            ?.takeIf { it.isNotBlank() }
        val podVideoMediaId = sessionExtras.getString(ZunePlaybackService.SESSION_EXTRA_PODCAST_VIDEO_MEDIA_ID)
        val podHasVideo = sessionExtras.getBoolean(ZunePlaybackService.SESSION_EXTRA_PODCAST_HAS_VIDEO, false)
        val podVideoMode = sessionExtras.getBoolean(ZunePlaybackService.SESSION_EXTRA_PODCAST_VIDEO_MODE, false)
        val podcastVideoAppliesToCurrent = activeTrack != null &&
            activeTrack.isPodcastEpisode &&
            !podVideoMediaId.isNullOrBlank() &&
            podVideoMediaId == activeTrack.id

        if (activeTrack != null && activeTrack.id != lastObservedTrackId) {
            hasCurrentTrackStartedPlayback = controller.isPlaying
            lastObservedTrackId = activeTrack.id
        } else if (controller.isPlaying) {
            hasCurrentTrackStartedPlayback = true
        }
        if (controller.isPlaying && activeTrack != null && lastFailedOrTimedOutTrackId == activeTrack.id) {
            lastFailedOrTimedOutTrackId = null
        }
        val isTrackBlockedAfterFailure = activeTrack != null &&
            lastFailedOrTimedOutTrackId == activeTrack.id &&
            !controller.isPlaying
        val isBufferingNow = !isTrackBlockedAfterFailure &&
            controller.playbackState == Player.STATE_BUFFERING &&
            controller.playerError == null
        if (!isBufferingNow || controller.isPlaying) {
            bufferingWatchdogJob?.cancel()
            bufferingWatchdogTrackId = null
        } else if (activeTrack != null &&
            (bufferingWatchdogJob?.isActive != true || bufferingWatchdogTrackId != activeTrack.id)
        ) {
            startBufferingWatchdog(activeTrack.id)
        }

        val currentToken = activeTrack?.let {
            controller.getMediaItemAt(currentIdx).mediaMetadata.extras
                ?.getString(TrackMediaMapper.EXTRA_QUEUE_LOAD_TOKEN)
        }
        val waitingToken = pendingAnchorLoadToken
        if (waitingToken != null && currentToken == waitingToken && itemCount == 1) {
            pendingAnchorReady?.complete(Unit)
        }
        val progressiveToken = activeProgressiveQueueToken
        val keepPlannedQueueDuringLoad = progressiveToken != null &&
            currentToken == progressiveToken &&
            itemCount == 1 &&
            activeProgressiveExpectedSize > 1
        if (progressiveToken != null && (itemCount > 1 || currentToken != progressiveToken || controller.playerError != null)) {
            activeProgressiveQueueToken = null
            activeProgressiveExpectedSize = 0
            progressiveItemsDispatched = false
        }

        _playbackState.update { state ->
            val preservedError = when {
                activeSkipNotice != null -> activeSkipNotice
                controller.isPlaying -> null
                controller.playerError != null || isTrackBlockedAfterFailure -> state.playbackError
                else -> null
            }
            val effectiveSyncedQueue = if (keepPlannedQueueDuringLoad) state.queue else syncedQueue
            val effectiveSyncedIndex = if (keepPlannedQueueDuringLoad) state.currentIndex else currentIdx
            val isStoppedByRemoteError = isRemote &&
                controller.playbackState == Player.STATE_IDLE &&
                controller.playerError != null
            val effectivePlayWhenReady = controller.playWhenReady &&
                !isTrackBlockedAfterFailure &&
                !isStoppedByRemoteError
            state.copy(
                currentTrack = activeTrack ?: state.currentTrack,
                queue = effectiveSyncedQueue,
                currentIndex = effectiveSyncedIndex,
                isPlaying = controller.isPlaying,
                playWhenReady = effectivePlayWhenReady,
                isBuffering = isBufferingNow,
                positionMs = currentPos,
                durationMs = duration,
                isShuffleEnabled = controller.shuffleModeEnabled,
                repeatMode = when (controller.repeatMode) {
                    Player.REPEAT_MODE_ALL -> ZuneRepeatMode.ALL
                    Player.REPEAT_MODE_ONE -> ZuneRepeatMode.ONE
                    else -> ZuneRepeatMode.OFF
                },
                isRemotePlayback = isRemote,
                playbackContextType = ctxType,
                playbackContextId = ctxId,
                playbackContextTitle = ctxTitle,
                playbackError = preservedError,
                playbackSpeed = controller.playbackParameters.speed.coerceIn(0.5f, 2.5f),
                podcastHasVideo = podcastVideoAppliesToCurrent && podHasVideo,
                isPodcastVideoMode = podcastVideoAppliesToCurrent && podHasVideo && podVideoMode,
                shuffledOrderIndices = if (controller.shuffleModeEnabled) {
                    if (keepPlannedQueueDuringLoad) state.shuffledOrderIndices else extractRealShuffleOrder(controller)
                } else {
                    emptyList()
                }
            )
        }
    }

    private fun startProgressTicker() {
        progressTickerJob?.cancel()
        progressTickerJob = controllerScope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller == null || !controller.isPlaying) break
                val pos = controller.currentPosition.coerceAtLeast(0L)
                _playbackPositionMs.value = pos
                val dur = controller.duration.takeIf { it > 0L }
                    ?: _playbackState.value.currentTrack?.durationMs
                    ?: 0L
                if (dur != _playbackState.value.durationMs) {
                    _playbackState.update { state ->
                        state.copy(durationMs = dur)
                    }
                }
                delay(250L)
            }
        }
    }

    companion object {
        private const val BUFFERING_WATCHDOG_TIMEOUT_MS = 20_000L
        private const val TRACK_START_THRESHOLD_MS = 2_000L
        private const val ANCHOR_READY_TIMEOUT_MS = 10_000L
        private const val SKIP_NOTICE_DISPLAY_MS = 12_000L
        private const val DEFAULT_PLAYBACK_ERROR_MESSAGE = "No se pudo cargar esta pista"
    }
}
