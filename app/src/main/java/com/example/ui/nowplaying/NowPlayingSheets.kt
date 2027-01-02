package com.example.ui.nowplaying

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.SettingsBluetooth
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.audio.AudioOutputDeviceInfo
import com.example.audio.AudioOutputState
import com.example.audio.AudioOutputType
import com.example.domain.model.Track
import com.example.ui.components.LocalTrackOptionsOpener
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.AnimatedZuneEqualizer
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.skins.skinFontFamily
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

private data class QueueDisplayItem(
    val originalIndex: Int,
    val track: Track
)

/**
 * Hoja modal de Cola de Reproducción desde `NowPlayingScreen`.
 * - Posiciona siempre la pista actualmente en reproducción en la primera fila superior con resalte
 *   visual continuo y autoscroll automático al abrir la cola o cambiar de canción.
 * - Habilita pulsación larga (`combinedClickable`) en cada fila para abrir el menú contextual
 *   unificado de Zune Music (`ZuneTrackOptionsSheet`).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PlaybackQueueSheet(
    queue: List<Track>,
    currentIndex: Int,
    isPlaying: Boolean,
    onSelectIndex: (Int) -> Unit,
    onRemoveIndex: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val openTrackOptions = LocalTrackOptionsOpener.current
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()

    val activeBorderBrush = remember(isNocheVerde) {
        if (isNocheVerde) {
            Brush.horizontalGradient(listOf(NocheVerdePalette.Accent, NocheVerdePalette.Accent))
        } else {
            Brush.horizontalGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
        }
    }

    val validCurrentIndex = currentIndex.takeIf { it in queue.indices } ?: 0
    val activeTrackKey = queue.getOrNull(validCurrentIndex)?.id
    val orderedQueue = remember(queue, validCurrentIndex) {
        if (queue.isEmpty()) {
            emptyList()
        } else {
            buildList(queue.size) {
                for (idx in validCurrentIndex until queue.size) {
                    add(QueueDisplayItem(originalIndex = idx, track = queue[idx]))
                }
                for (idx in 0 until validCurrentIndex) {
                    add(QueueDisplayItem(originalIndex = idx, track = queue[idx]))
                }
            }
        }
    }

    var hasPerformedInitialScroll by remember { mutableStateOf(false) }

    LaunchedEffect(validCurrentIndex, activeTrackKey) {
        if (orderedQueue.isNotEmpty()) {
            if (!hasPerformedInitialScroll) {
                hasPerformedInitialScroll = true
                listState.scrollToItem(0)
            } else {
                listState.animateScrollToItem(0)
            }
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
                        fontFamily = skinFontFamily(ZuneMonoFontFamily),
                        fontSize = 12.sp,
                        color = zuneColors.mutedMeta
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (orderedQueue.isEmpty()) {
                Text(
                    text = stringResource(R.string.now_playing_queue_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = zuneColors.mutedMeta,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .testTag("queue_lazy_column"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = orderedQueue,
                        key = { _, entry -> "${entry.originalIndex}_${entry.track.id}" },
                        contentType = { _, _ -> "queue_track_row" }
                    ) { _, entry ->
                        val originalIndex = entry.originalIndex
                        val track = entry.track
                        val isCurrent = originalIndex == currentIndex
                        val rowShape = RoundedCornerShape(16.dp)
                        val bgColor = when {
                            isCurrent && isNocheVerde -> NocheVerdePalette.Pill
                            isCurrent -> zuneColors.softPink
                            isNocheVerde -> Color.Transparent
                            else -> MaterialTheme.colorScheme.surface
                        }
                        val titleColor = if (isCurrent) {
                            when {
                                isNocheVerde -> NocheVerdePalette.Accent
                                zuneColors.isDark -> Color(0xFFFF79B8)
                                else -> ZunePalette.DeepMagenta
                            }
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(rowShape)
                                .background(bgColor)
                                .then(
                                    if (isCurrent) {
                                        Modifier.border(
                                            width = 1.dp,
                                            brush = activeBorderBrush,
                                            shape = rowShape
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .semantics { selected = isCurrent }
                                .combinedClickable(
                                    onClick = {
                                        onSelectIndex(originalIndex)
                                        onDismiss()
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        openTrackOptions(track)
                                    }
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("queue_item_$originalIndex"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .then(
                                        if (isCurrent) {
                                            Modifier.border(
                                                width = 1.5.dp,
                                                brush = activeBorderBrush,
                                                shape = CircleShape
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                            ) {
                                EditorialArtworkCanvas(
                                    styleIndex = originalIndex,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (!track.artworkUri.isNullOrBlank()) {
                                    val artworkRequest = rememberZuneImageRequest(
                                        data = track.artworkUri,
                                        width = 44.dp,
                                        crossfadeMs = 140
                                    )
                                    AsyncImage(
                                        model = artworkRequest,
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
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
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
                                    fontFamily = skinFontFamily(ZuneMonoFontFamily),
                                    fontSize = 11.5.sp,
                                    color = zuneColors.mutedMeta
                                )
                                IconButton(
                                    onClick = { onRemoveIndex(originalIndex) },
                                    modifier = Modifier.size(48.dp)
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

/**
 * Hoja modal de Salida de Audio con dispositivos locales detectados por `AudioManager`,
 * lista directa de dispositivos Google Cast / Chromecast descubiertos en red local
 * y acceso rápido a los ajustes de Bluetooth del sistema.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioOutputSheet(
    outputState: AudioOutputState,
    onSelectOutputDevice: (AudioOutputDeviceInfo) -> Unit = {},
    onStartCastDiscovery: () -> Unit = {},
    onStopCastDiscovery: () -> Unit = {},
    onSelectCastRoute: (String) -> Unit = {},
    onDisconnectCast: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.Magenta
    val activeTextColor = when {
        isNocheVerde -> NocheVerdePalette.Accent
        zuneColors.isDark -> Color(0xFFFF79B8)
        else -> ZunePalette.DeepMagenta
    }
    val onAccent = if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White

    DisposableEffect(Unit) {
        onStartCastDiscovery()
        onDispose {
            onStopCastDiscovery()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (isNocheVerde) NocheVerdePalette.ElevatedSurface else MaterialTheme.colorScheme.surface,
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
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = !device.isRemoteCast) {
                            onSelectOutputDevice(device)
                        }
                        .testTag("audio_output_device_${device.id}"),
                    shape = RoundedCornerShape(16.dp),
                    color = if (device.isActive) {
                        if (isNocheVerde) NocheVerdePalette.Pill else zuneColors.softPink
                    } else {
                        if (isNocheVerde) NocheVerdePalette.Pill.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    border = if (device.isActive) {
                        BorderStroke(1.dp, accent.copy(alpha = if (isNocheVerde) 0.7f else 0.45f))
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
                                        if (isNocheVerde) androidx.compose.ui.graphics.SolidColor(NocheVerdePalette.Accent)
                                        else zuneColors.accentDiagonalGradient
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
                                tint = if (device.isActive) onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    fontFamily = skinFontFamily(ZuneMonoFontFamily),
                                    fontSize = 11.sp,
                                    color = activeTextColor
                                )
                            }
                        }

                        if (device.isActive) {
                            if (device.isRemoteCast && outputState.isCastConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = accent
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = accent,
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
                fontFamily = skinFontFamily(ZuneMonoFontFamily),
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
                            if (isNocheVerde) NocheVerdePalette.Pill else zuneColors.softPink
                        } else {
                            if (isNocheVerde) NocheVerdePalette.Pill.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        },
                        border = if (isRouteActive) {
                            BorderStroke(1.dp, accent.copy(alpha = if (isNocheVerde) 0.7f else 0.45f))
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
                                            if (isNocheVerde) androidx.compose.ui.graphics.SolidColor(NocheVerdePalette.Accent)
                                            else zuneColors.accentDiagonalGradient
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
                                    tint = if (isRouteActive) onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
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
                                    fontFamily = skinFontFamily(ZuneMonoFontFamily),
                                    fontSize = 11.sp,
                                    color = if (isRouteActive) activeTextColor else zuneColors.mutedMeta
                                )
                            }

                            if (route.isConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = accent
                                )
                            } else if (isRouteActive) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = accent,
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
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = activeTextColor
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
                    containerColor = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.DeepMagenta,
                    contentColor = onAccent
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
    AudioOutputType.CAR -> Icons.Rounded.DirectionsCar
    AudioOutputType.BLUETOOTH -> Icons.Rounded.Headphones
    AudioOutputType.WIRED_HEADSET -> Icons.Rounded.Headphones
    AudioOutputType.USB_AUDIO -> Icons.Rounded.Usb
    AudioOutputType.HDMI_OR_CAST -> Icons.Rounded.Cast
    AudioOutputType.SPEAKER -> Icons.Rounded.Speaker
    AudioOutputType.PHONE -> Icons.Rounded.Smartphone
}

internal fun audioOutputCompactIconFor(type: AudioOutputType): ImageVector = when (type) {
    AudioOutputType.CAST -> Icons.Rounded.CastConnected
    AudioOutputType.CAR -> Icons.Rounded.DirectionsCar
    AudioOutputType.BLUETOOTH -> Icons.Rounded.Headphones
    AudioOutputType.WIRED_HEADSET -> Icons.Rounded.Headphones
    AudioOutputType.USB_AUDIO -> Icons.Rounded.Headphones
    AudioOutputType.HDMI_OR_CAST -> Icons.Rounded.Cast
    AudioOutputType.SPEAKER -> Icons.Rounded.Speaker
    AudioOutputType.PHONE -> Icons.Rounded.Smartphone
}

@Suppress("unused")
internal fun bluetoothBadgeIcon(): ImageVector = Icons.Rounded.BluetoothAudio
