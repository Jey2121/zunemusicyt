package com.example.ui.collection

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
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.skins.NocheVerdeConfirmDialog
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

internal sealed interface CollectionItemSheetTarget {
    data class Playlist(
        val playlist: HybridPlaylist,
        val fallbackStyleIndex: Int
    ) : CollectionItemSheetTarget

    data class Album(
        val album: CollectionAlbumItem,
        val fallbackStyleIndex: Int
    ) : CollectionItemSheetTarget

    data class Artist(
        val artist: CollectionArtistSummary
    ) : CollectionItemSheetTarget
}

/**
 * Menú contextual inferior (`ModalBottomSheet`) exclusivo del apartado **Colección** para
 * playlists, álbumes y artistas. Comparte exactamente la identidad visual editorial de
 * `ZuneTrackOptionsSheet` (adaptada automáticamente a Claro, Pizarra y AMOLED) e incluye la
 * acción destructiva **Eliminar** con diálogo de confirmación.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollectionItemOptionsSheet(
    target: CollectionItemSheetTarget,
    onOpenPlaylist: (HybridPlaylist) -> Unit,
    onPlayPlaylist: (HybridPlaylist) -> Unit,
    onEnqueuePlaylist: (HybridPlaylist) -> Unit,
    onDeletePlaylist: (HybridPlaylist) -> Unit,
    onOpenAlbum: (CollectionAlbumItem) -> Unit,
    onPlayAlbum: (CollectionAlbumItem) -> Unit,
    onEnqueueAlbum: (CollectionAlbumItem) -> Unit,
    onRemoveAlbum: (CollectionAlbumItem) -> Unit,
    onOpenArtist: (CollectionArtistSummary) -> Unit,
    onPlayArtist: (CollectionArtistSummary) -> Unit,
    onRemoveArtist: (CollectionArtistSummary) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDeleteConfirmDialog by remember(target) { mutableStateOf(false) }

    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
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

    val headerTitle = when (target) {
        is CollectionItemSheetTarget.Playlist -> target.playlist.name
        is CollectionItemSheetTarget.Album -> target.album.title
        is CollectionItemSheetTarget.Artist -> target.artist.name
    }
    val headerSubtitle = when (target) {
        is CollectionItemSheetTarget.Playlist -> {
            val count = target.playlist.trackCount
            val duration = formatCollectionTotalDuration(target.playlist.totalDurationMs)
            buildString {
                append("$count ${if (count == 1) "canción" else "canciones"}")
                if (duration.isNotEmpty()) {
                    append(" • ")
                    append(duration)
                }
            }
        }
        is CollectionItemSheetTarget.Album -> {
            if (target.album.tracks.isNotEmpty()) {
                "${target.album.artist} • ${target.album.tracks.size} ${if (target.album.tracks.size == 1) "canción" else "canciones"}"
            } else {
                target.album.subtitle.ifBlank { target.album.artist }
            }
        }
        is CollectionItemSheetTarget.Artist -> {
            if (target.artist.tracks.isNotEmpty()) {
                "${target.artist.tracks.size} ${if (target.artist.tracks.size == 1) "canción" else "canciones"} • ${target.artist.genre}"
            } else {
                target.artist.genre
            }
        }
    }
    val artworkUri = when (target) {
        is CollectionItemSheetTarget.Playlist -> target.playlist.coverUris.firstOrNull()
        is CollectionItemSheetTarget.Album -> target.album.artworkUri
        is CollectionItemSheetTarget.Artist -> target.artist.avatarUrl
    }
    val artworkRequest = rememberZuneImageRequest(data = artworkUri, width = 56.dp)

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
                .testTag("collection_item_options_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Cabecera editorial con miniatura/avatar y metadatos
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (target) {
                    is CollectionItemSheetTarget.Artist -> {
                        val initials = remember(target.artist.name) {
                            target.artist.name
                                .split(" ")
                                .filter { it.isNotBlank() }
                                .take(2)
                                .joinToString("") { it.first().uppercaseChar().toString() }
                                .ifEmpty { "Z" }
                        }
                        val fallbackBrush = remember(target.artist.accentHex, isNocheVerde) {
                            if (isNocheVerde) {
                                Brush.linearGradient(listOf(NocheVerdePalette.Pill, NocheVerdePalette.ElevatedSurface))
                            } else {
                                Brush.linearGradient(
                                    listOf(
                                        Color(0xFF1D1423),
                                        Color(target.artist.accentHex).copy(alpha = 0.85f),
                                        Color(0xFF120B16)
                                    )
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(fallbackBrush)
                                .border(0.75.dp, itemBorderColor, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = initials,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 18.sp,
                                color = Color.White
                            )
                            if (artworkRequest != null) {
                                AsyncImage(
                                    model = artworkRequest,
                                    contentDescription = headerTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }

                    is CollectionItemSheetTarget.Playlist,
                    is CollectionItemSheetTarget.Album -> {
                        val fallbackIndex = when (target) {
                            is CollectionItemSheetTarget.Playlist -> target.fallbackStyleIndex
                            is CollectionItemSheetTarget.Album -> target.fallbackStyleIndex
                        }
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(0.75.dp, itemBorderColor, RoundedCornerShape(14.dp))
                        ) {
                            EditorialArtworkCanvas(
                                styleIndex = fallbackIndex,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (artworkRequest != null) {
                                AsyncImage(
                                    model = artworkRequest,
                                    contentDescription = headerTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = headerTitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = headerSubtitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.5.sp,
                        color = zuneColors.mutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Acento editorial (divisor plano en Noche Verde, degradado en Clásico)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isNocheVerde) 1.dp else 2.dp)
                    .clip(CircleShape)
                    .background(zuneAccentBrush, alpha = if (isNocheVerde) 1f else 0.55f)
            )

            // 2. Acciones contextuales según el tipo de elemento de Colección
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (target) {
                    is CollectionItemSheetTarget.Playlist -> {
                        if (target.playlist.tracks.isNotEmpty()) {
                            CollectionSheetActionRow(
                                label = stringResource(R.string.home_menu_play_now),
                                icon = Icons.Rounded.PlayArrow,
                                containerColor = itemCardColor,
                                borderColor = itemBorderColor,
                                onClick = {
                                    onDismiss()
                                    onPlayPlaylist(target.playlist)
                                },
                                testTag = "collection_sheet_playlist_play"
                            )
                            CollectionSheetActionRow(
                                label = stringResource(R.string.track_options_add_to_queue),
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                containerColor = itemCardColor,
                                borderColor = itemBorderColor,
                                onClick = {
                                    onDismiss()
                                    onEnqueuePlaylist(target.playlist)
                                },
                                testTag = "collection_sheet_playlist_enqueue"
                            )
                        }
                        CollectionSheetActionRow(
                            label = stringResource(R.string.collection_action_open_playlist),
                            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                            containerColor = itemCardColor,
                            borderColor = itemBorderColor,
                            onClick = {
                                onDismiss()
                                onOpenPlaylist(target.playlist)
                            },
                            testTag = "collection_sheet_playlist_open"
                        )
                    }

                    is CollectionItemSheetTarget.Album -> {
                        if (target.album.tracks.isNotEmpty()) {
                            CollectionSheetActionRow(
                                label = stringResource(R.string.home_menu_play_now),
                                icon = Icons.Rounded.PlayArrow,
                                containerColor = itemCardColor,
                                borderColor = itemBorderColor,
                                onClick = {
                                    onDismiss()
                                    onPlayAlbum(target.album)
                                },
                                testTag = "collection_sheet_album_play"
                            )
                            CollectionSheetActionRow(
                                label = stringResource(R.string.track_options_add_to_queue),
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                containerColor = itemCardColor,
                                borderColor = itemBorderColor,
                                onClick = {
                                    onDismiss()
                                    onEnqueueAlbum(target.album)
                                },
                                testTag = "collection_sheet_album_enqueue"
                            )
                        }
                        CollectionSheetActionRow(
                            label = stringResource(R.string.collection_action_open_album),
                            icon = Icons.Rounded.Album,
                            containerColor = itemCardColor,
                            borderColor = itemBorderColor,
                            onClick = {
                                onDismiss()
                                onOpenAlbum(target.album)
                            },
                            testTag = "collection_sheet_album_open"
                        )
                    }

                    is CollectionItemSheetTarget.Artist -> {
                        CollectionSheetActionRow(
                            label = stringResource(R.string.collection_action_open_artist),
                            icon = Icons.Rounded.Person,
                            containerColor = itemCardColor,
                            borderColor = itemBorderColor,
                            onClick = {
                                onDismiss()
                                onOpenArtist(target.artist)
                            },
                            testTag = "collection_sheet_artist_open"
                        )
                        if (target.artist.tracks.isNotEmpty()) {
                            CollectionSheetActionRow(
                                label = stringResource(R.string.home_menu_play_now),
                                icon = Icons.Rounded.PlayArrow,
                                containerColor = itemCardColor,
                                borderColor = itemBorderColor,
                                onClick = {
                                    onDismiss()
                                    onPlayArtist(target.artist)
                                },
                                testTag = "collection_sheet_artist_play"
                            )
                        }
                    }
                }

                // 3. Acción destructiva "Eliminar" con ícono de papelera en color de error del tema
                CollectionSheetActionRow(
                    label = stringResource(R.string.collection_action_delete),
                    icon = Icons.Rounded.DeleteOutline,
                    containerColor = itemCardColor,
                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.38f),
                    contentColor = MaterialTheme.colorScheme.error,
                    onClick = { showDeleteConfirmDialog = true },
                    testTag = "collection_sheet_delete_action"
                )
            }
        }
    }

    if (showDeleteConfirmDialog) {
        val dialogTitle = when (target) {
            is CollectionItemSheetTarget.Playlist ->
                stringResource(R.string.collection_delete_playlist_title)
            is CollectionItemSheetTarget.Album ->
                stringResource(R.string.collection_delete_album_title)
            is CollectionItemSheetTarget.Artist ->
                stringResource(R.string.collection_delete_artist_title)
        }
        val dialogMessage = when (target) {
            is CollectionItemSheetTarget.Playlist ->
                stringResource(R.string.collection_delete_playlist_message, target.playlist.name)
            is CollectionItemSheetTarget.Album ->
                stringResource(R.string.collection_delete_album_message, target.album.title)
            is CollectionItemSheetTarget.Artist ->
                stringResource(R.string.collection_delete_artist_message, target.artist.name)
        }
        if (isNocheVerde) {
            NocheVerdeConfirmDialog(
                title = dialogTitle,
                message = dialogMessage,
                confirmLabel = stringResource(R.string.collection_action_delete),
                dismissLabel = stringResource(R.string.dialog_cancel),
                isDestructive = true,
                confirmTestTag = "collection_delete_confirm_button",
                dismissTestTag = "collection_delete_cancel_button",
                onConfirm = {
                    showDeleteConfirmDialog = false
                    when (target) {
                        is CollectionItemSheetTarget.Playlist -> onDeletePlaylist(target.playlist)
                        is CollectionItemSheetTarget.Album -> onRemoveAlbum(target.album)
                        is CollectionItemSheetTarget.Artist -> onRemoveArtist(target.artist)
                    }
                    onDismiss()
                },
                onDismiss = { showDeleteConfirmDialog = false },
                modifier = Modifier.testTag("collection_delete_confirm_dialog")
            )
        } else {
            AlertDialog(
                onDismissRequest = { showDeleteConfirmDialog = false },
                containerColor = sheetContainerColor,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("collection_delete_confirm_dialog"),
                title = {
                    Text(
                        text = dialogTitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Text(
                        text = dialogMessage,
                        fontFamily = ZuneBodyFontFamily
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteConfirmDialog = false
                            when (target) {
                                is CollectionItemSheetTarget.Playlist -> onDeletePlaylist(target.playlist)
                                is CollectionItemSheetTarget.Album -> onRemoveAlbum(target.album)
                                is CollectionItemSheetTarget.Artist -> onRemoveArtist(target.artist)
                            }
                            onDismiss()
                        },
                        modifier = Modifier.testTag("collection_delete_confirm_button")
                    ) {
                        Text(
                            text = stringResource(R.string.collection_action_delete),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showDeleteConfirmDialog = false },
                        modifier = Modifier.testTag("collection_delete_cancel_button")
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
private fun CollectionSheetActionRow(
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
                tint = contentColor,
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
