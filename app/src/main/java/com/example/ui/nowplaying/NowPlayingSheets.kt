package com.example.ui.nowplaying

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.SettingsBluetooth
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.R
import com.example.audio.AudioOutputState
import com.example.audio.AudioOutputType
import com.example.data.local.preferences.TrackSwipeAction
import com.example.domain.model.Track
import com.example.ui.components.SwipeableTrackRow
import com.example.ui.components.executeTrackListSwipeAction
import com.example.ui.home.AnimatedZuneEqualizer
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import kotlinx.coroutines.delay

/**
 * Hoja modal de Cola de Reproducción desde `NowPlayingScreen`.
 * Cada pista (incluida la que está reproduciéndose actualmente en magenta) está envuelta en un
 * `SwipeToDismissBox` de Material 3 conectado a las acciones de Gestos de Configuración.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackQueueSheet(
    queue: List<Track>,
    currentIndex: Int,
    isPlaying: Boolean,
    swipeRightAction: TrackSwipeAction = TrackSwipeAction.NONE,
    swipeLeftAction: TrackSwipeAction = TrackSwipeAction.NONE,
    onSelectIndex: (Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
    onEnqueueTrack: (Track) -> Unit = {},
    onPlayNextTrack: (Track) -> Unit = {},
    onAddToPlaylist: (Track) -> Unit = {},
    onToggleFavorite: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors
    var inlineFeedbackMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(inlineFeedbackMessage) {
        if (inlineFeedbackMessage != null) {
            delay(2_200L)
            inlineFeedbackMessage = null
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("now_playing_queue_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.now_playing_queue_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 20.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.now_playing_queue_subtitle, queue.size),
                        fontFamily = ZuneMonoFontFamily,
                        fontSize = 12.sp,
                        color = zuneColors.mutedMeta
                    )
                }
            }

            AnimatedVisibility(
                visible = inlineFeedbackMessage != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                inlineFeedbackMessage?.let { feedback ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(top = 10.dp)
                            .testTag("queue_swipe_feedback_banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = zuneColors.softPink,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = feedback,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (queue.isEmpty()) {
                Text(
                    text = stringResource(R.string.now_playing_queue_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = zuneColors.mutedMeta,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(
                        items = queue,
                        key = { index, track -> "${index}_${track.id}" },
                        contentType = { _, _ -> "queue_track_row" }
                    ) { index, track ->
                        val isCurrent = index == currentIndex
                        val bgColor = if (isCurrent) {
                            zuneColors.softPink
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                        val titleColor = if (isCurrent) {
                            if (zuneColors.isDark) Color(0xFFFF79B8) else ZunePalette.DeepMagenta
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }

                        SwipeableTrackRow(
                            trackId = "queue_${index}_${track.id}",
                            swipeRightAction = swipeRightAction,
                            swipeLeftAction = swipeLeftAction,
                            isFavorite = track.isFavorite,
                            canRemove = !isCurrent,
                            shape = RoundedCornerShape(16.dp),
                            containerColor = MaterialTheme.colorScheme.surface,
                            onExecuteAction = { action ->
                                executeTrackListSwipeAction(
                                    action = action,
                                    onEnqueue = {
                                        onEnqueueTrack(track)
                                        inlineFeedbackMessage = "Añadida a la cola: ${track.title}"
                                    },
                                    onPlayNext = {
                                        onPlayNextTrack(track)
                                        inlineFeedbackMessage = "Siguiente en cola: ${track.title}"
                                    },
                                    onAddToPlaylist = {
                                        onAddToPlaylist(track)
                                    },
                                    onToggleFavorite = {
                                        val willBeFavorite = !track.isFavorite
                                        onToggleFavorite(track.id)
                                        inlineFeedbackMessage = if (action == TrackSwipeAction.LIBRARY_TOGGLE) {
                                            if (willBeFavorite) "Añadida a tu biblioteca: ${track.title}"
                                            else "Quitada de tu biblioteca: ${track.title}"
                                        } else {
                                            if (willBeFavorite) "Marcada como favorita: ${track.title}"
                                            else "Quitada de favoritas: ${track.title}"
                                        }
                                    },
                                    onRemove = if (!isCurrent) {
                                        {
                                            onRemoveIndex(index)
                                            inlineFeedbackMessage = "Eliminada de la cola: ${track.title}"
                                        }
                                    } else null,
                                    onRemoveUnavailable = {
                                        inlineFeedbackMessage = "La pista en reproducción continúa activa"
                                    }
                                )
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(bgColor)
                                    .clickable {
                                        onSelectIndex(index)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .testTag("queue_item_$index"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                ) {
                                    EditorialArtworkCanvas(
                                        styleIndex = index,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (!track.artworkUri.isNullOrBlank()) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(track.artworkUri)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = track.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = track.title,
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.5.sp,
                                        color = titleColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${track.artist} · ${track.album}",
                                        fontFamily = ZuneBodyFontFamily,
                                        fontSize = 12.sp,
                                        color = zuneColors.mutedMeta,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (isCurrent) {
                                    AnimatedZuneEqualizer(isPlaying = isPlaying)
                                } else {
                                    Text(
                                        text = track.formattedDuration,
                                        fontFamily = ZuneMonoFontFamily,
                                        fontSize = 11.5.sp,
                                        color = zuneColors.mutedMeta
                                    )
                                    IconButton(
                                        onClick = { onRemoveIndex(index) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.content_desc_remove_from_queue),
                                            tint = zuneColors.mutedMeta,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Hoja modal de Salida de Audio con dispositivos locales detectados por `AudioManager`,
 * lista directa de dispositivos Google Cast / Chromecast descubiertos en red local
 * y acceso rápido a los ajustes de Bluetooth del sistema.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioOutputSheet(
    outputState: AudioOutputState,
    onStartCastDiscovery: () -> Unit = {},
    onStopCastDiscovery: () -> Unit = {},
    onSelectCastRoute: (String) -> Unit = {},
    onDisconnectCast: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors

    DisposableEffect(Unit) {
        onStartCastDiscovery()
        onDispose {
            onStopCastDiscovery()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("now_playing_audio_output_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.now_playing_output_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.now_playing_output_subtitle),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 13.sp,
                    color = zuneColors.mutedMeta
                )
            }

            val displayedLocalDevices = remember(outputState.availableDevices, outputState.castRoutes) {
                outputState.availableDevices.filterNot { device ->
                    device.isRemoteCast && outputState.castRoutes.any { route ->
                        route.isSelected || route.name == device.name
                    }
                }
            }

            displayedLocalDevices.forEach { device ->
                val canReturnToLocal = !device.isRemoteCast && (outputState.isCasting || outputState.isCastConnecting)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .then(
                            if (canReturnToLocal) {
                                Modifier.clickable { onDisconnectCast() }
                            } else {
                                Modifier
                            }
                        ),
                    shape = RoundedCornerShape(16.dp),
                    color = if (device.isActive) {
                        zuneColors.softPink
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    border = if (device.isActive) {
                        BorderStroke(1.dp, ZunePalette.Magenta.copy(alpha = 0.45f))
                    } else {
                        null
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (device.isActive) {
                                        zuneColors.accentDiagonalGradient
                                    } else {
                                        androidx.compose.ui.graphics.SolidColor(
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        )
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = audioOutputIconFor(device.type),
                                contentDescription = null,
                                tint = if (device.isActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = device.name,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (device.isActive) {
                                Text(
                                    text = when {
                                        device.isRemoteCast && outputState.isCastConnecting ->
                                            stringResource(R.string.now_playing_cast_connecting)
                                        device.isRemoteCast ->
                                            stringResource(R.string.now_playing_cast_connected, device.name)
                                        else ->
                                            stringResource(R.string.now_playing_output_active)
                                    },
                                    fontFamily = ZuneMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = if (zuneColors.isDark) Color(0xFFFF79B8) else ZunePalette.DeepMagenta
                                )
                            }
                        }

                        if (device.isActive) {
                            if (device.isRemoteCast && outputState.isCastConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = ZunePalette.Magenta
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = ZunePalette.Magenta,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Sección de dispositivos Google Cast / Chromecast descubiertos en la red local
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 2.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            )

            Text(
                text = stringResource(R.string.now_playing_cast_section_title),
                fontFamily = ZuneMonoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.5.sp,
                color = zuneColors.mutedMeta
            )

            if (outputState.castRoutes.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cast,
                            contentDescription = null,
                            tint = zuneColors.mutedMeta,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.now_playing_cast_searching),
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 12.5.sp,
                            color = zuneColors.mutedMeta
                        )
                    }
                }
            } else {
                outputState.castRoutes.forEach { route ->
                    val isRouteActive = route.isSelected || (outputState.isCasting && outputState.activeDevice.name == route.name)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                if (!isRouteActive) {
                                    onSelectCastRoute(route.id)
                                }
                            }
                            .testTag("cast_route_${route.id}"),
                        shape = RoundedCornerShape(16.dp),
                        color = if (isRouteActive) {
                            zuneColors.softPink
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        },
                        border = if (isRouteActive) {
                            BorderStroke(1.dp, ZunePalette.Magenta.copy(alpha = 0.45f))
                        } else {
                            null
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isRouteActive) {
                                            zuneColors.accentDiagonalGradient
                                        } else {
                                            androidx.compose.ui.graphics.SolidColor(
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            )
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isRouteActive) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                                    contentDescription = null,
                                    tint = if (isRouteActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = route.name,
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = when {
                                    route.isConnecting -> stringResource(R.string.now_playing_cast_connecting)
                                    isRouteActive -> stringResource(R.string.now_playing_output_active)
                                    route.description.isNotBlank() -> route.description
                                    else -> "Chromecast"
                                }
                                Text(
                                    text = subtitle,
                                    fontFamily = ZuneMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = if (isRouteActive) {
                                        if (zuneColors.isDark) Color(0xFFFF79B8) else ZunePalette.DeepMagenta
                                    } else {
                                        zuneColors.mutedMeta
                                    }
                                )
                            }

                            if (route.isConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = ZunePalette.Magenta
                                )
                            } else if (isRouteActive) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = ZunePalette.Magenta,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (outputState.isCasting || outputState.isCastConnecting) {
                OutlinedButton(
                    onClick = {
                        onDisconnectCast()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("audio_output_disconnect_cast_button"),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, ZunePalette.Magenta.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (zuneColors.isDark) Color(0xFFFF79B8) else ZunePalette.DeepMagenta
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CastConnected,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.now_playing_cast_disconnect),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Button(
                onClick = {
                    runCatching {
                        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("audio_output_bluetooth_settings_button"),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ZunePalette.DeepMagenta,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.SettingsBluetooth,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = stringResource(R.string.now_playing_output_bluetooth_settings),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }
    }
}

internal fun audioOutputIconFor(type: AudioOutputType): ImageVector = when (type) {
    AudioOutputType.CAST -> Icons.Rounded.CastConnected
    AudioOutputType.BLUETOOTH -> Icons.Rounded.Headphones
    AudioOutputType.WIRED_HEADSET -> Icons.Rounded.Headphones
    AudioOutputType.USB_AUDIO -> Icons.Rounded.Usb
    AudioOutputType.HDMI_OR_CAST -> Icons.Rounded.Tv
    AudioOutputType.SPEAKER -> Icons.Rounded.Speaker
}

internal fun audioOutputCompactIconFor(type: AudioOutputType): ImageVector = when (type) {
    AudioOutputType.CAST -> Icons.Rounded.CastConnected
    AudioOutputType.BLUETOOTH -> Icons.Rounded.Headphones
    AudioOutputType.WIRED_HEADSET -> Icons.Rounded.Headphones
    AudioOutputType.USB_AUDIO -> Icons.Rounded.Usb
    AudioOutputType.HDMI_OR_CAST -> Icons.Rounded.Tv
    AudioOutputType.SPEAKER -> Icons.Rounded.Speaker
}

@Suppress("unused")
internal fun bluetoothBadgeIcon(): ImageVector = Icons.Rounded.BluetoothAudio
