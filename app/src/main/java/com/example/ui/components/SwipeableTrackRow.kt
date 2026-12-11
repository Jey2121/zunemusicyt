package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.preferences.TrackSwipeAction
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneTheme

/**
 * Contenedor Material 3 [SwipeToDismissBox] exclusivo para ítems de listas de canciones,
 * playlists, resultados de búsqueda y la hoja modal de Cola de Reproducción.
 *
 * Conectado directamente a las preferencias de Configuración (`swipeRightAction` y `swipeLeftAction`),
 * nunca aplicado a la carátula ni al cuerpo del reproductor expandido.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeableTrackRow(
    trackId: String,
    swipeRightAction: TrackSwipeAction,
    swipeLeftAction: TrackSwipeAction,
    isFavorite: Boolean,
    canRemove: Boolean = false,
    shape: Shape = RoundedCornerShape(16.dp),
    containerColor: Color = MaterialTheme.colorScheme.background,
    onExecuteAction: (TrackSwipeAction) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val canSwipeRight = swipeRightAction != TrackSwipeAction.NONE
    val canSwipeLeft = swipeLeftAction != TrackSwipeAction.NONE

    if (!canSwipeRight && !canSwipeLeft) {
        Box(modifier = modifier.fillMaxWidth()) {
            content()
        }
        return
    }

    val haptics = LocalHapticFeedback.current
    val zuneColors = ZuneTheme.colors

    val latestRightAction by rememberUpdatedState(swipeRightAction)
    val latestLeftAction by rememberUpdatedState(swipeLeftAction)
    val latestOnExecuteAction by rememberUpdatedState(onExecuteAction)

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { targetValue ->
            when (targetValue) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    if (latestRightAction != TrackSwipeAction.NONE) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestOnExecuteAction(latestRightAction)
                    }
                    // Siempre regresa suavemente a Settled; si la acción elimina la pista de la
                    // fuente de datos, Compose retira la fila automáticamente al recomponer.
                    false
                }

                SwipeToDismissBoxValue.EndToStart -> {
                    if (latestLeftAction != TrackSwipeAction.NONE) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestOnExecuteAction(latestLeftAction)
                    }
                    false
                }

                SwipeToDismissBoxValue.Settled -> true
            }
        },
        positionalThreshold = { totalDistance -> totalDistance * 0.26f }
    )

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .testTag("swipeable_track_row_$trackId"),
        enableDismissFromStartToEnd = canSwipeRight,
        enableDismissFromEndToStart = canSwipeLeft,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            if (direction == SwipeToDismissBoxValue.Settled) {
                Box(modifier = Modifier.fillMaxSize())
                return@SwipeToDismissBox
            }
            val isRightSwipe = direction == SwipeToDismissBoxValue.StartToEnd
            val isLeftSwipe = direction == SwipeToDismissBoxValue.EndToStart
            val activeAction = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> swipeRightAction
                SwipeToDismissBoxValue.EndToStart -> swipeLeftAction
                SwipeToDismissBoxValue.Settled -> TrackSwipeAction.NONE
            }
            val isArmed = dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd ||
                dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
            val isDestructive = activeAction == TrackSwipeAction.REMOVE_ITEM

            val animConfig = LocalAnimationConfig.current

            val targetBgColor = when {
                activeAction == TrackSwipeAction.NONE -> Color.Transparent
                isDestructive && !canRemove -> MaterialTheme.colorScheme.surfaceContainerHighest
                isDestructive && isArmed -> MaterialTheme.colorScheme.error
                isDestructive -> MaterialTheme.colorScheme.errorContainer
                isArmed -> MaterialTheme.colorScheme.primary
                else -> zuneColors.softPink
            }
            val animatedBgColor by animateColorAsState(
                targetValue = targetBgColor,
                animationSpec = animConfig.scaledTween(160),
                label = "swipe_track_bg_color"
            )

            val targetContentColor = when {
                activeAction == TrackSwipeAction.NONE -> Color.Transparent
                isDestructive && !canRemove -> zuneColors.mutedMeta
                isDestructive && isArmed -> MaterialTheme.colorScheme.onError
                isDestructive -> MaterialTheme.colorScheme.onErrorContainer
                isArmed -> Color.White
                else -> MaterialTheme.colorScheme.primary
            }
            val animatedContentColor by animateColorAsState(
                targetValue = targetContentColor,
                animationSpec = animConfig.scaledTween(160),
                label = "swipe_track_content_color"
            )

            val iconScale by animateFloatAsState(
                targetValue = if (isArmed) 1.12f else 0.92f,
                animationSpec = animConfig.scaledSpring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "swipe_track_icon_scale"
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(animatedBgColor)
                    .padding(horizontal = 18.dp),
                contentAlignment = when {
                    isRightSwipe -> Alignment.CenterStart
                    isLeftSwipe -> Alignment.CenterEnd
                    else -> Alignment.Center
                }
            ) {
                if (activeAction != TrackSwipeAction.NONE && (isRightSwipe || isLeftSwipe)) {
                    Row(
                        modifier = Modifier.graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isRightSwipe) {
                            Icon(
                                imageVector = listSwipeActionIcon(activeAction, isFavorite),
                                contentDescription = listSwipeActionLabel(activeAction),
                                tint = animatedContentColor,
                                modifier = Modifier.size(21.dp)
                            )
                            Text(
                                text = listSwipeActionShortLabel(activeAction),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = animatedContentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = listSwipeActionShortLabel(activeAction),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = animatedContentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = listSwipeActionIcon(activeAction, isFavorite),
                                contentDescription = listSwipeActionLabel(activeAction),
                                tint = animatedContentColor,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            }
        }
    ) {
        // Superficie opaca que evita transparencias sobre el fondo animado al arrastrar la fila
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(containerColor)
        ) {
            content()
        }
    }
}

/**
 * Ejecuta exclusivamente la acción configurada en Configuración para una fila de lista,
 * playlist o Cola de Reproducción.
 */
fun executeTrackListSwipeAction(
    action: TrackSwipeAction,
    onEnqueue: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRemove: (() -> Unit)? = null,
    onRemoveUnavailable: (() -> Unit)? = null
) {
    when (action) {
        TrackSwipeAction.ADD_TO_QUEUE -> onEnqueue()
        TrackSwipeAction.PLAY_NEXT -> onPlayNext()
        TrackSwipeAction.ADD_TO_PLAYLIST -> onAddToPlaylist()
        TrackSwipeAction.LIBRARY_TOGGLE,
        TrackSwipeAction.TOGGLE_FAVORITE -> onToggleFavorite()
        TrackSwipeAction.REMOVE_ITEM -> {
            if (onRemove != null) {
                onRemove()
            } else {
                onRemoveUnavailable?.invoke()
            }
        }
        TrackSwipeAction.NONE -> Unit
    }
}

@Composable
private fun listSwipeActionLabel(action: TrackSwipeAction): String = when (action) {
    TrackSwipeAction.LIBRARY_TOGGLE -> stringResource(R.string.settings_swipe_action_library)
    TrackSwipeAction.ADD_TO_QUEUE -> stringResource(R.string.settings_swipe_action_queue)
    TrackSwipeAction.ADD_TO_PLAYLIST -> stringResource(R.string.settings_swipe_action_playlist)
    TrackSwipeAction.PLAY_NEXT -> stringResource(R.string.settings_swipe_action_play_next)
    TrackSwipeAction.TOGGLE_FAVORITE -> stringResource(R.string.settings_swipe_action_favorite)
    TrackSwipeAction.REMOVE_ITEM -> stringResource(R.string.settings_swipe_action_remove)
    TrackSwipeAction.NONE -> stringResource(R.string.settings_swipe_action_none)
}

@Composable
private fun listSwipeActionShortLabel(action: TrackSwipeAction): String = when (action) {
    TrackSwipeAction.LIBRARY_TOGGLE -> "Biblioteca"
    TrackSwipeAction.ADD_TO_QUEUE -> "A la cola"
    TrackSwipeAction.ADD_TO_PLAYLIST -> "A playlist"
    TrackSwipeAction.PLAY_NEXT -> "Siguiente"
    TrackSwipeAction.TOGGLE_FAVORITE -> "Favorita"
    TrackSwipeAction.REMOVE_ITEM -> "Eliminar"
    TrackSwipeAction.NONE -> ""
}

private fun listSwipeActionIcon(
    action: TrackSwipeAction,
    isFavorite: Boolean
): ImageVector = when (action) {
    TrackSwipeAction.LIBRARY_TOGGLE -> if (isFavorite) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd
    TrackSwipeAction.ADD_TO_QUEUE -> Icons.AutoMirrored.Rounded.QueueMusic
    TrackSwipeAction.ADD_TO_PLAYLIST -> Icons.AutoMirrored.Rounded.PlaylistAdd
    TrackSwipeAction.PLAY_NEXT -> Icons.Rounded.SkipNext
    TrackSwipeAction.TOGGLE_FAVORITE -> if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
    TrackSwipeAction.REMOVE_ITEM -> Icons.Rounded.DeleteOutline
    TrackSwipeAction.NONE -> Icons.Rounded.Block
}
