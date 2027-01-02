package com.example.ui.home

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.data.repository.HybridPlaylist
import com.example.domain.model.Track
import com.example.ui.collection.formatCollectionTotalDuration
import com.example.ui.components.LocalTrackOptionsOpener
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.skins.NocheVerdeConfirmDialog
import com.example.ui.skins.NocheVerdeFlatTrackRow
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.NocheVerdePillButton
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.skins.skinFontFamily
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Hoja modal de detalle para una playlist descargada sin conexión dentro de la pestaña **Local**.
 * Muestra título, carátula, controles de reproducción local directa (`Reproducir`, `Aleatorio`),
 * eliminación opcional de descargas y todas sus canciones agrupadas y ordenadas.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalOfflinePlaylistSheet(
    playlist: HybridPlaylist,
    activeTrackId: String?,
    isPlaying: Boolean,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDeleteDownload: (Track) -> Unit,
    onDeletePlaylistDownloads: (playlistTitle: String, trackIds: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val openTrackOptions = LocalTrackOptionsOpener.current
    var showConfirmDeleteDialog by remember(playlist.id) { mutableStateOf(false) }

    val coverRequest = rememberZuneImageRequest(
        data = playlist.coverUris.firstOrNull(),
        width = 68.dp,
        height = 68.dp
    )
    val playGradient = remember {
        Brush.horizontalGradient(
            colors = listOf(ZunePalette.PlayGradientStart, ZunePalette.PlayGradientEnd)
        )
    }
    val durationLabel = remember(playlist.totalDurationMs) {
        formatCollectionTotalDuration(playlist.totalDurationMs)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (isNocheVerde) NocheVerdePalette.ElevatedSurface else MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .testTag("local_offline_playlist_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    EditorialArtworkCanvas(
                        styleIndex = (playlist.name.hashCode() and 0x7FFFFFFF) % 6,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (coverRequest != null) {
                        AsyncImage(
                            model = coverRequest,
                            contentDescription = playlist.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isNocheVerde) NocheVerdePalette.Pill else zuneColors.softPink
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OfflinePin,
                                contentDescription = null,
                                tint = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.Magenta,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = stringResource(R.string.local_playlist_offline_badge),
                                fontFamily = skinFontFamily(ZuneMonoFontFamily),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp,
                                color = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.DeepMagenta
                            )
                        }
                    }

                    Text(
                        text = playlist.name,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        letterSpacing = (-0.4).sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    val metaLine = buildString {
                        append(stringResource(R.string.local_playlist_sheet_subtitle, playlist.trackCount))
                        if (durationLabel.isNotEmpty()) {
                            append(" · ")
                            append(durationLabel)
                        }
                    }
                    Text(
                        text = metaLine,
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 12.5.sp,
                        color = zuneColors.mutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Fila de acciones rápidas: Reproducir | Aleatorio | Eliminar descargas
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isNocheVerde) {
                    NocheVerdePillButton(
                        label = stringResource(R.string.mood_playlist_play_all),
                        icon = Icons.Rounded.PlayArrow,
                        enabled = playlist.tracks.isNotEmpty(),
                        onClick = {
                            playlist.tracks.firstOrNull()?.let { first ->
                                onPlayTrack(first, playlist.tracks)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("local_offline_playlist_play_all")
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(playGradient)
                            .clickable(enabled = playlist.tracks.isNotEmpty()) {
                                playlist.tracks.firstOrNull()?.let { first ->
                                    onPlayTrack(first, playlist.tracks)
                                }
                            }
                            .testTag("local_offline_playlist_play_all"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.mood_playlist_play_all),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = Color.White
                            )
                        }
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, zuneColors.hairlineDivider),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = playlist.tracks.isNotEmpty()) {
                            val shuffled = playlist.tracks.shuffled()
                            shuffled.firstOrNull()?.let { first ->
                                onPlayTrack(first, shuffled)
                            }
                        }
                        .testTag("local_offline_playlist_shuffle")
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.mood_playlist_shuffle),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, zuneColors.hairlineDivider)
                ) {
                    IconButton(
                        onClick = { showConfirmDeleteDialog = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("local_offline_playlist_delete_downloads")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.delete_playlist_downloads_option),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            HorizontalDivider(
                thickness = 0.75.dp,
                color = zuneColors.hairlineDivider.copy(alpha = 0.7f)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(
                    items = playlist.tracks,
                    key = { index, track -> "local_pl_track_${index}_${track.id}" },
                    contentType = { _, _ -> "local_offline_playlist_track_row" }
                ) { index, track ->
                    val isCurrent = track.id == activeTrackId
                    if (isNocheVerde) {
                        NocheVerdeFlatTrackRow(
                            title = track.title,
                            subtitle = track.artist,
                            artworkUri = track.artworkUri,
                            isActive = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            isDownloaded = true,
                            onClick = { onPlayTrack(track, playlist.tracks) },
                            onMoreClick = { openTrackOptions(track) },
                            testTag = "local_offline_playlist_track_${track.id}"
                        )
                    } else {
                        CompactHybridTrackRow(
                            track = track,
                            fallbackStyleIndex = index,
                            isActive = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            extraBadge = stringResource(R.string.local_badge_yt_offline),
                            showTechnicalMeta = true,
                            onPlay = { onPlayTrack(track, playlist.tracks) },
                            onEnqueue = { onEnqueueTrack(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onDownloadOffline = null,
                            onDeleteDownload = { onDeleteDownload(track) },
                            onToggleFavorite = { onToggleFavorite(track.id) }
                        )
                    }
                }
            }
        }
    }

    if (showConfirmDeleteDialog) {
        if (isNocheVerde) {
            NocheVerdeConfirmDialog(
                title = stringResource(R.string.delete_playlist_downloads_dialog_title),
                message = stringResource(R.string.delete_playlist_downloads_dialog_message),
                confirmLabel = stringResource(R.string.dialog_confirm_delete),
                dismissLabel = stringResource(R.string.dialog_cancel),
                isDestructive = true,
                confirmTestTag = "local_offline_playlist_delete_confirm",
                dismissTestTag = "local_offline_playlist_delete_cancel",
                onConfirm = {
                    showConfirmDeleteDialog = false
                    onDeletePlaylistDownloads(
                        playlist.name,
                        playlist.tracks.map { it.id }
                    )
                    onDismiss()
                },
                onDismiss = { showConfirmDeleteDialog = false },
                modifier = Modifier.testTag("local_offline_playlist_delete_dialog")
            )
        } else {
            AlertDialog(
                onDismissRequest = { showConfirmDeleteDialog = false },
                modifier = Modifier.testTag("local_offline_playlist_delete_dialog"),
                title = {
                    Text(
                        text = stringResource(R.string.delete_playlist_downloads_dialog_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.delete_playlist_downloads_dialog_message),
                        fontFamily = ZuneBodyFontFamily
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showConfirmDeleteDialog = false
                            onDeletePlaylistDownloads(
                                playlist.name,
                                playlist.tracks.map { it.id }
                            )
                            onDismiss()
                        },
                        modifier = Modifier.testTag("local_offline_playlist_delete_confirm")
                    ) {
                        Text(
                            text = stringResource(R.string.dialog_confirm_delete),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showConfirmDeleteDialog = false },
                        modifier = Modifier.testTag("local_offline_playlist_delete_cancel")
                    ) {
                        Text(
                            text = stringResource(R.string.dialog_cancel),
                            fontFamily = ZuneBodyFontFamily
                        )
                    }
                }
            )
        }
    }
}
