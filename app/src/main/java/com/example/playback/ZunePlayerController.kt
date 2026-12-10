package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.domain.model.Track
import com.example.playback.TrackMediaMapper.toMediaItem
import com.example.playback.TrackMediaMapper.toTrack
import com.example.ui.home.PlaybackUiState
import com.example.ui.home.ZuneRepeatMode
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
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
    private var pendingCommand: ((MediaController) -> Unit)? = null

    init {
        connect()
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
                    _playbackState.update { state ->
                        state.copy(
                            isRemotePlayback = isCastingExtra ||
                                controller.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE,
                            activeOutputLabel = outputName ?: state.activeOutputLabel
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
                        mediaController = controller
                        controller.addListener(controllerListener)
                        _isConnected.value = true
                        syncFromController(controller)
                        pendingCommand?.let { action ->
                            pendingCommand = null
                            action(controller)
                        }
                    }
                    .onFailure {
                        controllerFuture = null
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
     */
    fun playTrack(track: Track, queue: List<Track>) {
        val effectiveQueue = queue.ifEmpty { listOf(track) }
        val startIndex = effectiveQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        playbackCache.recordPlayedTrack(track)

        _playbackState.update { state ->
            state.copy(
                currentTrack = track,
                queue = effectiveQueue,
                currentIndex = startIndex,
                isBuffering = true,
                positionMs = 0L,
                durationMs = track.durationMs,
                playbackError = null
            )
        }

        runWhenConnected { controller ->
            val mediaItems = effectiveQueue.map { item ->
                val cachedStream = item.videoId?.let { playbackCache.getValidStream(it) }
                item.toMediaItem(
                    resolvedUri = cachedStream?.streamUrl,
                    resolvedMimeType = cachedStream?.mimeType
                )
            }
            controller.setMediaItems(mediaItems, startIndex, 0L)
            controller.prepare()
            controller.play()
        }
    }

    fun togglePlayPause() {
        val current = _playbackState.value
        val activeTrack = current.currentTrack ?: return

        runWhenConnected { controller ->
            if (controller.mediaItemCount == 0) {
                playTrack(activeTrack, current.queue.ifEmpty { listOf(activeTrack) })
            } else if (controller.isPlaying) {
                controller.pause()
            } else {
                controller.play()
            }
        }
    }

    fun skipToNext() {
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
            current.copy(queue = nextQueue, currentIndex = nextIndex)
        }
        runWhenConnected { controller ->
            if (index in 0 until controller.mediaItemCount && index != controller.currentMediaItemIndex) {
                controller.removeMediaItem(index)
            }
        }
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

    fun stopAndClear() {
        progressTickerJob?.cancel()
        mediaController?.let { controller ->
            controller.stop()
            controller.clearMediaItems()
        }
        _playbackState.value = PlaybackUiState()
    }

    fun release() {
        progressTickerJob?.cancel()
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
            mediaController?.let { syncFromController(it) }
            if (isPlaying) {
                startProgressTicker()
            } else {
                progressTickerJob?.cancel()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            mediaController?.let { syncFromController(it) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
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
            _playbackState.update { it.copy(isShuffleEnabled = shuffleModeEnabled) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            val mapped = when (repeatMode) {
                Player.REPEAT_MODE_ALL -> ZuneRepeatMode.ALL
                Player.REPEAT_MODE_ONE -> ZuneRepeatMode.ONE
                else -> ZuneRepeatMode.OFF
            }
            _playbackState.update { it.copy(repeatMode = mapped) }
        }

        override fun onPlayerError(error: PlaybackException) {
            _playbackState.update { state ->
                state.copy(
                    isPlaying = false,
                    isBuffering = false,
                    playbackError = error.localizedMessage ?: "Error al reproducir la pista"
                )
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

        _playbackState.update { state ->
            state.copy(
                currentTrack = activeTrack ?: state.currentTrack,
                queue = syncedQueue,
                currentIndex = currentIdx,
                isPlaying = controller.isPlaying,
                isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                positionMs = currentPos,
                durationMs = duration,
                isShuffleEnabled = controller.shuffleModeEnabled,
                repeatMode = when (controller.repeatMode) {
                    Player.REPEAT_MODE_ALL -> ZuneRepeatMode.ALL
                    Player.REPEAT_MODE_ONE -> ZuneRepeatMode.ONE
                    else -> ZuneRepeatMode.OFF
                },
                isRemotePlayback = isRemote,
                playbackError = null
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
}
