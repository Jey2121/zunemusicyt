package com.example.ui.skins

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.example.R
import com.example.domain.model.Track
import com.example.ui.components.LocalTrackOptionsOpener
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.theme.ZuneBodyFontFamily

private val QueueSheetBackground = Color(0xFF141414)
private val QueueDragHandlePill = Color(0xFF535353)
private val QueueDraggedRowSurface = Color(0xFF282828)
private val QueueBottomButtonSurface = Color(0xFF262626)
private val QueueRemoveBackground = Color(0xFFB3261E)
private val QueueArtworkShape = RoundedCornerShape(6.dp)
private val QueueRowShape = RoundedCornerShape(8.dp)

@Immutable
private data class NvQueueEntry(
    val instanceKey: String,
    val originalIndex: Int,
    val track: Track
)

/**
 * Cola de reproducción dedicada al skin Noche Verde ("Fila de reproducción").
 * No altera la cola del skin Clásico ([com.example.ui.nowplaying.PlaybackQueueSheet]).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun NocheVerdeQueueSheet(
    queue: List<Track>,
    currentIndex: Int,
    isPlaying: Boolean,
    isShuffleEnabled: Boolean,
    contextTitle: String?,
    shuffledOrderIndices: List<Int>,
    onTogglePlayPause: () -> Unit,
    onToggleShuffle: () -> Unit,
    onSelectIndex: (Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
    onMoveQueueItem: (fromIndex: Int, toIndex: Int, toShufflePosition: Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val openTrackOptions = LocalTrackOptionsOpener.current

    val validCurrentIndex = currentIndex.takeIf { it in queue.indices } ?: -1
    val currentTrack = queue.getOrNull(validCurrentIndex)

    val orderedBaseIndices = remember(queue.size, isShuffleEnabled, shuffledOrderIndices) {
        if (isShuffleEnabled && shuffledOrderIndices.size == queue.size) {
            shuffledOrderIndices
        } else {
            List(queue.size) { it }
        }
    }

    val computedUpcoming = remember(queue, validCurrentIndex, orderedBaseIndices) {
        if (queue.isEmpty() || validCurrentIndex == -1) {
            emptyList()
        } else {
            val currentPos = orderedBaseIndices.indexOf(validCurrentIndex).takeIf { it >= 0 } ?: 0
            buildList(queue.size - 1) {
                for (offset in 1 until orderedBaseIndices.size) {
                    val idx = orderedBaseIndices[(currentPos + offset) % orderedBaseIndices.size]
                    val track = queue.getOrNull(idx) ?: continue
                    add(
                        NvQueueEntry(
                            instanceKey = "${idx}_${track.id}_${track.videoId.orEmpty()}",
                            originalIndex = idx,
                            track = track
                        )
                    )
                }
            }
        }
    }

    var localUpcoming by remember { mutableStateOf(computedUpcoming) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var draggingStartOriginalIndex by remember { mutableIntStateOf(-1) }
    var draggingCurrentSlot by remember { mutableIntStateOf(-1) }
    var draggingStartSlot by remember { mutableIntStateOf(-1) }
    var draggingOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(computedUpcoming) {
        if (draggingKey == null) {
            localUpcoming = computedUpcoming
        }
    }

    val latestLocalUpcoming by rememberUpdatedState(localUpcoming)
    val latestOrderedBase by rememberUpdatedState(orderedBaseIndices)
    val latestCurrentIndex by rememberUpdatedState(validCurrentIndex)
    val latestIsShuffled by rememberUpdatedState(isShuffleEnabled)
    val latestQueueSize by rememberUpdatedState(queue.size)
    val latestOnMoveQueueItem by rememberUpdatedState(onMoveQueueItem)

    fun commitActiveDrag() {
        val fromOrig = draggingStartOriginalIndex
        val fromSlot = draggingStartSlot
        val toSlot = draggingCurrentSlot
        val currentList = latestLocalUpcoming
        val baseOrder = latestOrderedBase
        val curIdx = latestCurrentIndex
        val shuffled = latestIsShuffled
        val totalSize = latestQueueSize

        draggingKey = null
        draggingOffsetY = 0f
        draggingStartOriginalIndex = -1
        draggingStartSlot = -1
        draggingCurrentSlot = -1

        if (fromOrig !in 0 until totalSize || fromSlot == toSlot || toSlot !in currentList.indices || curIdx < 0) {
            localUpcoming = computedUpcoming
            return
        }

        val prevAnchorOrig = if (toSlot == 0) curIdx else currentList[toSlot - 1].originalIndex
        val postRemoveAnchorLinear = if (prevAnchorOrig > fromOrig) prevAnchorOrig - 1 else prevAnchorOrig
        val exactToMediaIndex = (postRemoveAnchorLinear + 1).coerceIn(0, totalSize - 1)

        val exactShufflePos = if (shuffled && baseOrder.size == totalSize) {
            val postRemoveOrder = baseOrder.filter { it != fromOrig }
            val anchorPosInOrder = postRemoveOrder.indexOf(prevAnchorOrig)
            if (anchorPosInOrder >= 0) {
                (anchorPosInOrder + 1).coerceIn(0, totalSize - 1)
            } else {
                null
            }
        } else {
            null
        }

        latestOnMoveQueueItem(fromOrig, exactToMediaIndex, exactShufflePos)
    }

    fun trySwapWhileDragging() {
        val activeKey = draggingKey ?: return
        val visible = listState.layoutInfo.visibleItemsInfo
        val activeInfo = visible.firstOrNull { it.key == activeKey } ?: return
        val currentIdx = localUpcoming.indexOfFirst { it.instanceKey == activeKey }
        if (currentIdx == -1) return

        val activeTop = activeInfo.offset + draggingOffsetY
        val activeBottom = activeTop + activeInfo.size
        val activeCenter = activeTop + activeInfo.size / 2f

        val targetInfo = visible.firstOrNull { candidate ->
            if (candidate.key == activeKey) return@firstOrNull false
            val candidateCenter = candidate.offset + candidate.size / 2f
            if (candidate.index > activeInfo.index) {
                activeBottom > candidateCenter && activeCenter > activeInfo.offset + activeInfo.size * 0.45f
            } else {
                activeTop < candidateCenter && activeCenter < candidate.offset + candidate.size * 0.85f
            }
        } ?: return

        val targetKey = targetInfo.key as? String ?: return
        val targetIdx = localUpcoming.indexOfFirst { it.instanceKey == targetKey }
        if (targetIdx == -1 || targetIdx == currentIdx) return

        val delta = targetInfo.offset - activeInfo.offset
        val updated = localUpcoming.toMutableList()
        val moved = updated.removeAt(currentIdx)
        updated.add(targetIdx, moved)
        localUpcoming = updated
        draggingCurrentSlot = targetIdx
        draggingOffsetY -= delta
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    val cleanContextTitle = contextTitle?.trim()?.takeIf { it.isNotBlank() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = QueueSheetBackground,
        contentColor = NocheVerdePalette.OnBackground,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(QueueDragHandlePill)
                )
            }
        },
        modifier = Modifier.testTag("noche_verde_queue_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // 1. Encabezado editorial: "Fila de reproducción" + "Reproduciendo [lista]" (opcional)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.skin_nv_queue_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 23.sp,
                    lineHeight = 28.sp,
                    letterSpacing = (-0.3).sp,
                    color = NocheVerdePalette.OnBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (cleanContextTitle != null) {
                    val prefix = stringResource(R.string.skin_nv_queue_playing_from_prefix)
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = NocheVerdePalette.MutedMeta, fontWeight = FontWeight.Normal)) {
                                append(prefix)
                            }
                            withStyle(SpanStyle(color = NocheVerdePalette.OnBackground, fontWeight = FontWeight.SemiBold)) {
                                append(cleanContextTitle)
                            }
                        },
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("nv_queue_context_subtitle")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 2. Canción actual fijada arriba con título verde y botón circular blanco de play/pausa
            if (currentTrack != null) {
                NocheVerdeCurrentQueueRow(
                    track = currentTrack,
                    isPlaying = isPlaying,
                    onTogglePlayPause = onTogglePlayPause,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        openTrackOptions(currentTrack)
                    },
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }

            // 4b. Indicador visible únicamente cuando el modo aleatorio está activo
            AnimatedVisibility(
                visible = isShuffleEnabled && currentTrack != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp)
                        .testTag("nv_queue_shuffle_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = null,
                        tint = NocheVerdePalette.MutedMeta,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.skin_nv_queue_shuffle_active_banner),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.5.sp,
                        color = NocheVerdePalette.MutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 3. Lista deslizable de próximas canciones con arrastre por asa "=" y deslizar izquierda para quitar
            if (currentTrack == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.now_playing_queue_empty),
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 14.sp,
                        color = NocheVerdePalette.MutedMeta
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = draggingKey == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 440.dp)
                        .testTag("nv_queue_lazy_column"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(
                        items = localUpcoming,
                        key = { _, item -> item.instanceKey },
                        contentType = { _, _ -> "nv_queue_item" }
                    ) { slotIndex, entry ->
                        val isDragging = draggingKey == entry.instanceKey
                        NocheVerdeUpcomingQueueRow(
                            entry = entry,
                            isDragging = isDragging,
                            isAnyItemDragging = draggingKey != null,
                            dragOffsetY = if (isDragging) draggingOffsetY else 0f,
                            onTap = {
                                onSelectIndex(entry.originalIndex)
                                onDismiss()
                            },
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                openTrackOptions(entry.track)
                            },
                            onSwipeRemove = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                localUpcoming = localUpcoming.filterNot { it.instanceKey == entry.instanceKey }
                                onRemoveIndex(entry.originalIndex)
                            },
                            onDragStart = {
                                val resolvedSlot = localUpcoming.indexOfFirst { it.instanceKey == entry.instanceKey }
                                if (resolvedSlot >= 0) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    draggingKey = entry.instanceKey
                                    draggingStartOriginalIndex = entry.originalIndex
                                    draggingStartSlot = resolvedSlot
                                    draggingCurrentSlot = resolvedSlot
                                    draggingOffsetY = 0f
                                }
                            },
                            onDragBy = { deltaY ->
                                if (draggingKey == entry.instanceKey) {
                                    draggingOffsetY += deltaY
                                    trySwapWhileDragging()
                                }
                            },
                            onDragEnd = {
                                if (draggingKey == entry.instanceKey) {
                                    commitActiveDrag()
                                }
                            },
                            modifier = Modifier
                                .then(if (isDragging) Modifier.zIndex(1f) else Modifier.animateItem())
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.06f))

            // 4. Botón inferior fijo "Modo aleatorio"
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                val shuffleTint by animateColorAsState(
                    targetValue = if (isShuffleEnabled) NocheVerdePalette.Accent else NocheVerdePalette.OnBackground,
                    label = "nv_queue_shuffle_tint"
                )
                Surface(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleShuffle()
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = QueueBottomButtonSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("nv_queue_shuffle_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = shuffleTint,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.skin_nv_queue_shuffle_button),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = shuffleTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NocheVerdeCurrentQueueRow(
    track: Track,
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(QueueRowShape)
            .combinedClickable(
                onClick = onTogglePlayPause,
                onLongClick = onLongClick
            )
            .padding(vertical = 4.dp)
            .testTag("nv_queue_current_track"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NocheVerdeQueueArtwork(artworkUri = track.artworkUri, title = track.title)

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.5.sp,
                lineHeight = 19.sp,
                color = NocheVerdePalette.Accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (track.artist.isNotBlank()) {
                Text(
                    text = track.artist,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    color = NocheVerdePalette.MutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(
            onClick = onTogglePlayPause,
            modifier = Modifier.testTag("nv_queue_current_play_pause")
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.content_desc_pause else R.string.content_desc_play
                    ),
                    tint = Color.Black,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun NocheVerdeUpcomingQueueRow(
    entry: NvQueueEntry,
    isDragging: Boolean,
    isAnyItemDragging: Boolean,
    dragOffsetY: Float,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onSwipeRemove: () -> Unit,
    onDragStart: () -> Unit,
    onDragBy: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = entry.track
    val latestOnSwipeRemove by rememberUpdatedState(onSwipeRemove)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragBy by rememberUpdatedState(onDragBy)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart && !isAnyItemDragging) {
                latestOnSwipeRemove()
                true
            } else {
                false
            }
        }
    )

    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(QueueRowShape)
                .background(if (isDragging) QueueDraggedRowSurface else QueueSheetBackground)
                .combinedClickable(
                    onClick = onTap,
                    onLongClick = onLongPress
                )
                .padding(start = 8.dp, end = 0.dp, top = 7.dp, bottom = 7.dp)
                .testTag("nv_queue_item_${entry.originalIndex}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NocheVerdeQueueArtwork(artworkUri = track.artworkUri, title = track.title)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.title,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    color = NocheVerdePalette.OnBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (track.artist.isNotBlank()) {
                    Text(
                        text = track.artist,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        color = NocheVerdePalette.MutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .pointerInput(entry.instanceKey) {
                        detectVerticalDragGestures(
                            onDragStart = { latestOnDragStart() },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                latestOnDragBy(dragAmount)
                            },
                            onDragEnd = { latestOnDragEnd() },
                            onDragCancel = { latestOnDragEnd() }
                        )
                    }
                    .testTag("nv_queue_drag_handle_${entry.originalIndex}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = stringResource(R.string.skin_nv_queue_drag_handle, track.title),
                    tint = if (isDragging) NocheVerdePalette.OnBackground else NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = dragOffsetY
                scaleX = if (isDragging) 1.02f else 1f
                scaleY = if (isDragging) 1.02f else 1f
                shadowElevation = if (isDragging) 16f else 0f
            }
    ) {
        if (isDragging) {
            rowContent()
        } else {
            SwipeToDismissBox(
                state = dismissState,
                enableDismissFromStartToEnd = false,
                enableDismissFromEndToStart = !isAnyItemDragging,
                backgroundContent = {
                    val isSwipingLeft = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart ||
                        dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(QueueRowShape)
                            .background(if (isSwipingLeft) QueueRemoveBackground else Color.Transparent)
                            .padding(end = 20.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        if (isSwipingLeft) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.content_desc_remove_from_queue),
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                },
                content = { rowContent() }
            )
        }
    }
}

@Composable
private fun NocheVerdeQueueArtwork(
    artworkUri: String?,
    title: String
) {
    val artRequest = rememberZuneImageRequest(
        data = artworkUri,
        width = 48.dp,
        height = 48.dp
    )
    var hasError by remember(artworkUri) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(QueueArtworkShape)
            .background(NocheVerdePalette.Pill),
        contentAlignment = Alignment.Center
    ) {
        if (artRequest != null && !hasError) {
            AsyncImage(
                model = artRequest,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                onState = { if (it is AsyncImagePainter.State.Error) hasError = true },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = NocheVerdePalette.MutedMeta,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
