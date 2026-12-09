package com.example.ui.nowplaying

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.SettingsBluetooth
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import com.example.domain.model.Track
import com.example.ui.home.AnimatedZuneEqualizer
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Hoja modal de Cola de Reproducción desde `NowPlayingScreen`.
 * Permite saltar a cualquier pista en la cola o retirar pistas pendientes.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors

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
                        key = { index, track -> "${index}_${track.id}" }
                    ) { index, track ->
                        val isCurrent = index == currentIndex
                        val bgColor = if (isCurrent) zuneColors.softPink else Color.Transparent
                        val titleColor = if (isCurrent) {
                            if (zuneColors.isDark) Color(0xFFFF79B8) else ZunePalette.DeepMagenta
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }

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

/**
 * Hoja modal de Salida de Audio con dispositivos detectados por `AudioManager` y acceso rápido
 * a los ajustes de Bluetooth del sistema.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioOutputSheet(
    outputState: AudioOutputState,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors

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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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

            outputState.availableDevices.forEach { device ->
                Surface(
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
                                    text = stringResource(R.string.now_playing_output_active),
                                    fontFamily = ZuneMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = ZunePalette.DeepMagenta
                                )
                            }
                        }

                        if (device.isActive) {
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

            Spacer(modifier = Modifier.height(4.dp))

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
    AudioOutputType.BLUETOOTH -> Icons.Rounded.Headphones
    AudioOutputType.WIRED_HEADSET -> Icons.Rounded.Headphones
    AudioOutputType.USB_AUDIO -> Icons.Rounded.Usb
    AudioOutputType.HDMI_OR_CAST -> Icons.Rounded.Tv
    AudioOutputType.SPEAKER -> Icons.Rounded.Speaker
}

internal fun audioOutputCompactIconFor(type: AudioOutputType): ImageVector = when (type) {
    AudioOutputType.BLUETOOTH -> Icons.Rounded.Headphones
    AudioOutputType.WIRED_HEADSET -> Icons.Rounded.Headphones
    AudioOutputType.USB_AUDIO -> Icons.Rounded.Usb
    AudioOutputType.HDMI_OR_CAST -> Icons.Rounded.Tv
    AudioOutputType.SPEAKER -> Icons.Rounded.Speaker
}

@Suppress("unused")
internal fun bluetoothBadgeIcon(): ImageVector = Icons.Rounded.BluetoothAudio
