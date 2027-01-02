package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.domain.model.Track
import com.example.ui.home.CollectionTrackDeleteAction
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.skins.NocheVerdeConfirmDialog
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Callback estable provisto desde la raíz de la aplicación para abrir el `ModalBottomSheet`
 * contextual unificado de cualquier pista (`ZuneTrackOptionsSheet`) sin recomponer el árbol
 * ni propagar múltiples lambdas por toda la jerarquía.
 */
val LocalTrackOptionsOpener = staticCompositionLocalOf<(Track) -> Unit> { {} }

/**
 * Hoja modal contextual unificada de Zune Music (`ModalBottomSheet`), activada por pulsación
 * larga sobre carátulas o al pulsar opciones en filas de pistas.
 *
 * Incluye:
 * - Cabecera editorial con carátula Coil 3 dimensionada, título, artista y botón de favorito.
 * - Bloque superior de 2 tarjetas rápidas lado a lado: **Descargar** y **Reproducir siguiente**.
 * - Lista vertical de exactamente 5 acciones independientes en orden:
 *   1. Agregar a la lista
 *   2. Compartir
 *   3. Ver artista
 *   4. Iniciar radio
 *   5. Añadir a la cola
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZuneTrackOptionsSheet(
    track: Track,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    onToggleFavorite: () -> Unit,
    onDownloadClick: () -> Unit,
    onDeleteDownload: () -> Unit = {},
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShare: () -> Unit,
    onViewArtist: () -> Unit,
    onStartRadio: () -> Unit,
    onAddToQueue: () -> Unit,
    collectionDeleteAction: CollectionTrackDeleteAction? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDeleteDownloadDialog by remember(track.id) { mutableStateOf(false) }
    var showCollectionDeleteDialog by remember(track.id, collectionDeleteAction) { mutableStateOf(false) }
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.Magenta
    val artworkRequest = rememberZuneImageRequest(data = track.artworkUri, width = 56.dp)
    val sheetContainerColor = when {
        isNocheVerde -> NocheVerdePalette.ElevatedSurface
        zuneColors.isDark -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> MaterialTheme.colorScheme.surface
    }
    val itemCardColor = when {
        isNocheVerde -> NocheVerdePalette.Pill
        zuneColors.isDark -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val itemBorderColor = if (isNocheVerde) {
        Color.Transparent
    } else {
        zuneColors.hairlineDivider.copy(alpha = if (zuneColors.isDark) 0.72f else 0.9f)
    }
    val zuneAccentBrush = remember(isNocheVerde) {
        if (isNocheVerde) {
            Brush.horizontalGradient(listOf(NocheVerdePalette.Divider, NocheVerdePalette.Divider))
        } else {
            Brush.horizontalGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = sheetContainerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp)
                .testTag("zune_track_options_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Cabecera editorial: carátula + título + artista + botón favorito (corazón)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            width = 0.75.dp,
                            color = itemBorderColor,
                            shape = RoundedCornerShape(14.dp)
                        )
                ) {
                    EditorialArtworkCanvas(
                        styleIndex = (track.id.hashCode() and 0x7FFFFFFF) % 6,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (artworkRequest != null) {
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
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.5.sp,
                        color = zuneColors.mutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("track_options_favorite_button")
                ) {
                    Icon(
                        imageVector = if (track.isFavorite) {
                            Icons.Rounded.Favorite
                        } else {
                            Icons.Rounded.FavoriteBorder
                        },
                        contentDescription = stringResource(R.string.home_menu_favorite),
                        tint = if (track.isFavorite) {
                            accent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // Acento editorial sutil (verde/divisor discreto en Noche Verde, degradado en Clásico)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isNocheVerde) 1.dp else 2.dp)
                    .clip(CircleShape)
                    .background(zuneAccentBrush, alpha = if (isNocheVerde) 1f else 0.55f)
            )

            // 2. Bloque superior de 2 tarjetas rápidas lado a lado (Descargar | Reproducir siguiente)
            val downloadLabel = when {
                isDownloading -> stringResource(R.string.track_options_downloading)
                track.isLocal && !isDownloaded -> stringResource(R.string.track_options_local_saved)
                isDownloaded -> stringResource(R.string.track_options_downloaded)
                else -> stringResource(R.string.track_options_download)
            }
            val downloadIcon = when {
                track.isLocal && !isDownloaded -> Icons.Rounded.OfflinePin
                isDownloaded -> Icons.Rounded.DownloadDone
                else -> Icons.Rounded.Download
            }
            val isDownloadHighlighted = isDownloaded || track.isLocal

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TrackQuickActionCard(
                    label = downloadLabel,
                    icon = downloadIcon,
                    containerColor = itemCardColor,
                    borderColor = if (isDownloadHighlighted) {
                        accent.copy(alpha = if (isNocheVerde) 0.55f else 0.45f)
                    } else {
                        itemBorderColor
                    },
                    iconTint = if (isDownloadHighlighted) {
                        accent
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    isBusy = isDownloading,
                    onClick = {
                        if (isDownloaded && !isDownloading) {
                            showDeleteDownloadDialog = true
                        } else {
                            onDownloadClick()
                            onDismiss()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("track_options_download_card")
                )

                TrackQuickActionCard(
                    label = stringResource(R.string.track_options_play_next),
                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    containerColor = itemCardColor,
                    borderColor = itemBorderColor,
                    iconTint = MaterialTheme.colorScheme.onSurface,
                    isBusy = false,
                    onClick = {
                        onPlayNext()
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("track_options_play_next_card")
                )
            }

            // 3. Lista vertical de exactamente 5 acciones en orden
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TrackOptionActionRow(
                    label = stringResource(R.string.track_options_add_to_playlist),
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    containerColor = itemCardColor,
                    borderColor = itemBorderColor,
                    onClick = {
                        onDismiss()
                        onAddToPlaylist()
                    },
                    testTag = "track_options_add_to_playlist"
                )
                TrackOptionActionRow(
                    label = stringResource(R.string.track_options_share),
                    icon = Icons.Rounded.Share,
                    containerColor = itemCardColor,
                    borderColor = itemBorderColor,
                    onClick = {
                        onDismiss()
                        onShare()
                    },
                    testTag = "track_options_share"
                )
                TrackOptionActionRow(
                    label = stringResource(R.string.track_options_view_artist),
                    icon = Icons.Rounded.Person,
                    containerColor = itemCardColor,
                    borderColor = itemBorderColor,
                    onClick = {
                        onDismiss()
                        onViewArtist()
                    },
                    testTag = "track_options_view_artist"
                )
                TrackOptionActionRow(
                    label = stringResource(R.string.track_options_start_radio),
                    icon = Icons.Rounded.Radio,
                    containerColor = itemCardColor,
                    borderColor = itemBorderColor,
                    onClick = {
                        onDismiss()
                        onStartRadio()
                    },
                    testTag = "track_options_start_radio"
                )
                TrackOptionActionRow(
                    label = stringResource(R.string.track_options_add_to_queue),
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    containerColor = itemCardColor,
                    borderColor = itemBorderColor,
                    onClick = {
                        onDismiss()
                        onAddToQueue()
                    },
                    testTag = "track_options_add_to_queue"
                )
                if (isDownloaded && !isDownloading) {
                    TrackOptionActionRow(
                        label = stringResource(R.string.track_options_delete_download),
                        icon = Icons.Rounded.DeleteOutline,
                        containerColor = itemCardColor,
                        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                        contentColor = MaterialTheme.colorScheme.error,
                        onClick = { showDeleteDownloadDialog = true },
                        testTag = "track_options_delete_download"
                    )
                }
                if (collectionDeleteAction != null) {
                    TrackOptionActionRow(
                        label = collectionDeleteAction.label,
                        icon = Icons.Rounded.DeleteOutline,
                        containerColor = itemCardColor,
                        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.38f),
                        contentColor = MaterialTheme.colorScheme.error,
                        onClick = { showCollectionDeleteDialog = true },
                        testTag = "track_options_collection_delete"
                    )
                }
            }
        }
    }

    if (showDeleteDownloadDialog) {
        if (isNocheVerde) {
            NocheVerdeConfirmDialog(
                title = stringResource(R.string.delete_download_dialog_title),
                message = stringResource(R.string.delete_download_dialog_message),
                confirmLabel = stringResource(R.string.dialog_confirm_delete),
                dismissLabel = stringResource(R.string.dialog_cancel),
                isDestructive = true,
                confirmTestTag = "delete_download_confirm_button",
                dismissTestTag = "delete_download_cancel_button",
                onConfirm = {
                    showDeleteDownloadDialog = false
                    onDeleteDownload()
                    onDismiss()
                },
                onDismiss = { showDeleteDownloadDialog = false },
                modifier = Modifier.testTag("delete_download_confirm_dialog")
            )
        } else {
            AlertDialog(
                onDismissRequest = { showDeleteDownloadDialog = false },
                modifier = Modifier.testTag("delete_download_confirm_dialog"),
                title = {
                    Text(
                        text = stringResource(R.string.delete_download_dialog_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.delete_download_dialog_message),
                        fontFamily = ZuneBodyFontFamily
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteDownloadDialog = false
                            onDeleteDownload()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("delete_download_confirm_button")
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
                        onClick = { showDeleteDownloadDialog = false },
                        modifier = Modifier.testTag("delete_download_cancel_button")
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

    if (showCollectionDeleteDialog && collectionDeleteAction != null) {
        if (isNocheVerde) {
            NocheVerdeConfirmDialog(
                title = collectionDeleteAction.dialogTitle,
                message = collectionDeleteAction.dialogMessage,
                confirmLabel = collectionDeleteAction.confirmLabel,
                dismissLabel = stringResource(R.string.dialog_cancel),
                isDestructive = true,
                confirmTestTag = "collection_track_delete_confirm_button",
                dismissTestTag = "collection_track_delete_cancel_button",
                onConfirm = {
                    showCollectionDeleteDialog = false
                    collectionDeleteAction.onConfirm()
                    onDismiss()
                },
                onDismiss = { showCollectionDeleteDialog = false },
                modifier = Modifier.testTag("collection_track_delete_confirm_dialog")
            )
        } else {
            AlertDialog(
                onDismissRequest = { showCollectionDeleteDialog = false },
                containerColor = sheetContainerColor,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("collection_track_delete_confirm_dialog"),
                title = {
                    Text(
                        text = collectionDeleteAction.dialogTitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Text(
                        text = collectionDeleteAction.dialogMessage,
                        fontFamily = ZuneBodyFontFamily
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showCollectionDeleteDialog = false
                            collectionDeleteAction.onConfirm()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("collection_track_delete_confirm_button")
                    ) {
                        Text(
                            text = collectionDeleteAction.confirmLabel,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showCollectionDeleteDialog = false },
                        modifier = Modifier.testTag("collection_track_delete_cancel_button")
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

@Composable
private fun TrackQuickActionCard(
    label: String,
    icon: ImageVector,
    containerColor: Color,
    borderColor: Color,
    iconTint: Color,
    isBusy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        modifier = modifier
            .heightIn(min = 78.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = containerColor,
        border = BorderStroke(0.85.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.2.dp,
                    color = if (isNocheVerdeSkin()) NocheVerdePalette.Accent else ZunePalette.Magenta
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TrackOptionActionRow(
    label: String,
    icon: ImageVector,
    containerColor: Color,
    borderColor: Color,
    onClick: () -> Unit,
    testTag: String,
    contentColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = shape,
        color = containerColor,
        border = BorderStroke(0.75.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor.copy(alpha = 0.9f),
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

