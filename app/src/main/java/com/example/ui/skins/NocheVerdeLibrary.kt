package com.example.ui.skins

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
import coil3.compose.AsyncImagePainter
import com.example.R
import com.example.data.repository.HybridPlaylist
import com.example.ui.collection.CollectionCategory
import com.example.ui.collection.CollectionOverviewData
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.theme.ZuneBodyFontFamily

private val LibraryCardSurface = Color(0xFF1C1C1C)
private val LibraryCardBorder = Color(0xFF2B2B2B)
private val LibraryTilePlaceholder = Color(0xFF282828)
private val LibraryCardShape = RoundedCornerShape(18.dp)
private val LibraryInnerTileShape = RoundedCornerShape(10.dp)

/**
 * Contenido virtualizado de "Tu biblioteca" para el skin Noche Verde:
 * - Cuadrícula bento 2x3: Me gusta, Historial, Artistas seguidos, Álbumes, Descargas/Local y Listas.
 * - Botones de Crear lista e Importar lista.
 * - Listado real de listas del usuario con reproducir, editar y eliminar.
 */
internal fun LazyListScope.nocheVerdeLibraryItems(
    overview: CollectionOverviewData,
    downloadedCount: Int,
    localDeviceCount: Int,
    downloadedPlaylistCount: Int,
    downloadedArtworkUri: String?,
    localArtworkUri: String?,
    offlinePlaylistArtworkUri: String?,
    isOnline: Boolean,
    onOpenCategory: (CollectionCategory) -> Unit,
    onOpenOffline: () -> Unit,
    onOpenCreatePlaylist: () -> Unit,
    onOpenImportPlaylist: () -> Unit,
    onPlayPlaylist: (HybridPlaylist) -> Unit,
    onRequestEditPlaylist: (HybridPlaylist) -> Unit,
    onRequestDeletePlaylist: (HybridPlaylist) -> Unit
) {
    // Fila 1: Me gusta + Historial
    item(key = "nv_lib_row_1", contentType = "nv_lib_bento_row") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NocheVerdeLikedCard(
                count = overview.likedSongs.size,
                onClick = { onOpenCategory(CollectionCategory.LIKED_SONGS) },
                modifier = Modifier.weight(1f)
            )
            NocheVerdeHistoryCard(
                overview = overview,
                onClick = { onOpenCategory(CollectionCategory.HISTORY) },
                modifier = Modifier.weight(1f)
            )
        }
    }

    // Fila 2: Artistas seguidos + Álbumes
    item(key = "nv_lib_row_2", contentType = "nv_lib_bento_row") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NocheVerdeFollowedArtistsCard(
                overview = overview,
                onClick = { onOpenCategory(CollectionCategory.FOLLOWED_ARTISTS) },
                modifier = Modifier.weight(1f)
            )
            NocheVerdeAlbumsCard(
                overview = overview,
                onClick = { onOpenCategory(CollectionCategory.ALBUMS) },
                modifier = Modifier.weight(1f)
            )
        }
    }

    // Fila 3: Descargas / Local (en lugar de Géneros) + Listas
    item(key = "nv_lib_row_3", contentType = "nv_lib_bento_row") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NocheVerdeOfflineCard(
                downloadedCount = downloadedCount,
                localDeviceCount = localDeviceCount,
                downloadedPlaylistCount = downloadedPlaylistCount,
                downloadedArtworkUri = downloadedArtworkUri,
                localArtworkUri = localArtworkUri,
                offlinePlaylistArtworkUri = offlinePlaylistArtworkUri,
                onClick = onOpenOffline,
                modifier = Modifier.weight(1f)
            )
            NocheVerdePlaylistsBentoCard(
                overview = overview,
                onClick = { onOpenCategory(CollectionCategory.PLAYLISTS) },
                modifier = Modifier.weight(1f)
            )
        }
    }

    // Acciones de gestión de listas: Crear e Importar
    item(key = "nv_lib_playlist_actions", contentType = "nv_lib_actions") {
        NocheVerdePlaylistActionsRow(
            isOnline = isOnline,
            onCreateClick = onOpenCreatePlaylist,
            onImportClick = onOpenImportPlaylist,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp)
        )
    }

    // Encabezado de listas reales con gestión completa
    if (overview.playlists.isNotEmpty()) {
        item(key = "nv_lib_playlists_header", contentType = "nv_lib_section_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.skin_nv_library_your_playlists),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = NocheVerdePalette.OnBackground
                )
                TextButton(
                    onClick = { onOpenCategory(CollectionCategory.PLAYLISTS) },
                    modifier = Modifier.testTag("noche_verde_lib_see_all_playlists")
                ) {
                    Text(
                        text = stringResource(R.string.skin_nv_library_playlists_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = NocheVerdePalette.Accent
                    )
                }
            }
        }

        items(
            items = overview.playlists,
            key = { "nv_lib_pl_${it.id}_${it.sourceBrowseId.orEmpty()}" },
            contentType = { "nv_lib_playlist_row" }
        ) { playlist ->
            NocheVerdeLibraryPlaylistRow(
                playlist = playlist,
                onPlay = { onPlayPlaylist(playlist) },
                onEdit = { onRequestEditPlaylist(playlist) },
                onDelete = { onRequestDeletePlaylist(playlist) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
    } else {
        item(key = "nv_lib_playlists_empty", contentType = "nv_lib_empty") {
            Text(
                text = stringResource(R.string.skin_nv_library_playlists_empty),
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.sp,
                color = NocheVerdePalette.MutedMeta,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 18.dp)
            )
        }
    }
}

@Composable
private fun NocheVerdeBentoCard(
    label: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .clip(LibraryCardShape)
            .testTag(testTag),
        shape = LibraryCardShape,
        color = LibraryCardSurface,
        border = BorderStroke(0.5.dp, LibraryCardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = label,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    color = NocheVerdePalette.MutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(18.dp)
                )
            }
            content()
        }
    }
}

@Composable
private fun NocheVerdeLikedCard(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    NocheVerdeBentoCard(
        label = stringResource(R.string.skin_nv_library_liked_title),
        onClick = onClick,
        testTag = "noche_verde_lib_card_liked",
        modifier = modifier.height(160.dp)
    ) {
        Spacer(modifier = Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NocheVerdePalette.Accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = NocheVerdePalette.OnAccent,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = count.toString(),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 32.sp,
                lineHeight = 34.sp,
                letterSpacing = (-1.0).sp,
                color = NocheVerdePalette.OnBackground,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = stringResource(R.string.skin_nv_library_liked_subtitle),
            fontFamily = ZuneBodyFontFamily,
            fontSize = 12.sp,
            color = NocheVerdePalette.MutedMeta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NocheVerdeHistoryCard(
    overview: CollectionOverviewData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val historyTracks = overview.historyTracks
    val coverUris = remember(historyTracks) {
        historyTracks.mapNotNull { it.artworkUri?.takeIf(String::isNotBlank) }.distinct().take(3)
    }
    val subtitle = when {
        historyTracks.isEmpty() -> stringResource(R.string.skin_nv_library_history_empty)
        historyTracks.size == 1 -> historyTracks.first().title
        else -> stringResource(
            R.string.skin_nv_library_history_more,
            historyTracks.first().title,
            historyTracks.size - 1
        )
    }

    NocheVerdeBentoCard(
        label = stringResource(R.string.skin_nv_library_history_title),
        onClick = onClick,
        testTag = "noche_verde_lib_card_history",
        modifier = modifier.height(160.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (coverUris.isEmpty()) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(LibraryTilePlaceholder),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = NocheVerdePalette.MutedMeta,
                        modifier = Modifier.size(26.dp)
                    )
                }
            } else {
                // Abanico de hasta 3 portadas reales
                if (coverUris.size >= 2) {
                    NocheVerdeLibraryArtTile(
                        artworkUri = coverUris[1],
                        fallbackIcon = Icons.Rounded.MusicNote,
                        modifier = Modifier
                            .size(46.dp)
                            .offset(x = (-26).dp, y = 2.dp)
                            .rotate(-10f)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
                if (coverUris.size >= 3) {
                    NocheVerdeLibraryArtTile(
                        artworkUri = coverUris[2],
                        fallbackIcon = Icons.Rounded.MusicNote,
                        modifier = Modifier
                            .size(46.dp)
                            .offset(x = 26.dp, y = 2.dp)
                            .rotate(10f)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
                NocheVerdeLibraryArtTile(
                    artworkUri = coverUris[0],
                    fallbackIcon = Icons.Rounded.MusicNote,
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                )
            }
        }
        Text(
            text = stringResource(R.string.skin_nv_library_history_recent),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = NocheVerdePalette.OnBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            fontFamily = ZuneBodyFontFamily,
            fontSize = 12.sp,
            color = NocheVerdePalette.MutedMeta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NocheVerdeFollowedArtistsCard(
    overview: CollectionOverviewData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val artists = overview.artists
    val topArtist = artists.firstOrNull()
    val followedBadgeText = if (artists.size == 1) {
        stringResource(R.string.skin_nv_library_artists_followed_one)
    } else {
        stringResource(R.string.skin_nv_library_artists_followed, artists.size)
    }

    NocheVerdeBentoCard(
        label = stringResource(R.string.skin_nv_library_artists_title),
        onClick = onClick,
        testTag = "noche_verde_lib_card_artists",
        modifier = modifier.height(248.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = topArtist?.name ?: stringResource(R.string.skin_nv_library_artists_empty),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 21.sp,
            color = NocheVerdePalette.OnBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(6.dp))
        Surface(
            shape = CircleShape,
            color = NocheVerdePalette.Pill
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(NocheVerdePalette.Accent)
                )
                Text(
                    text = followedBadgeText,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = NocheVerdePalette.Accent,
                    maxLines = 1
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (artists.size >= 2) {
                NocheVerdeLibraryArtTile(
                    artworkUri = artists[1].avatarUrl,
                    fallbackIcon = Icons.Rounded.Person,
                    modifier = Modifier
                        .size(46.dp)
                        .offset(x = (-42).dp, y = (-20).dp)
                        .clip(CircleShape)
                )
            }
            if (artists.size >= 3) {
                NocheVerdeLibraryArtTile(
                    artworkUri = artists[2].avatarUrl,
                    fallbackIcon = Icons.Rounded.Person,
                    modifier = Modifier
                        .size(34.dp)
                        .offset(x = 42.dp, y = (-28).dp)
                        .clip(CircleShape)
                )
            }
            if (artists.size >= 4) {
                NocheVerdeLibraryArtTile(
                    artworkUri = artists[3].avatarUrl,
                    fallbackIcon = Icons.Rounded.Person,
                    modifier = Modifier
                        .size(40.dp)
                        .offset(x = 40.dp, y = 30.dp)
                        .clip(CircleShape)
                )
            }
            Box(contentAlignment = Alignment.BottomCenter) {
                NocheVerdeLibraryArtTile(
                    artworkUri = topArtist?.avatarUrl,
                    fallbackIcon = Icons.Rounded.Person,
                    modifier = Modifier
                        .size(92.dp)
                        .clip(CircleShape)
                        .border(2.5.dp, NocheVerdePalette.Accent, CircleShape)
                )
                if (topArtist != null) {
                    Surface(
                        shape = CircleShape,
                        color = NocheVerdePalette.Accent,
                        modifier = Modifier.offset(y = 6.dp)
                    ) {
                        Text(
                            text = "#1",
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = NocheVerdePalette.OnAccent,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NocheVerdeAlbumsCard(
    overview: CollectionOverviewData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val albums = overview.albums
    val topAlbum = albums.firstOrNull()
    val savedLabel = if (albums.size == 1) {
        stringResource(R.string.skin_nv_library_albums_saved_one)
    } else {
        stringResource(R.string.skin_nv_library_albums_saved, albums.size)
    }

    NocheVerdeBentoCard(
        label = stringResource(R.string.skin_nv_library_albums_title),
        onClick = onClick,
        testTag = "noche_verde_lib_card_albums",
        modifier = modifier.height(248.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = topAlbum?.title ?: stringResource(R.string.skin_nv_library_albums_empty),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 21.sp,
            color = NocheVerdePalette.OnBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = savedLabel,
            fontFamily = ZuneBodyFontFamily,
            fontSize = 12.sp,
            color = NocheVerdePalette.MutedMeta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(10.dp))
        NocheVerdeLibraryArtTile(
            artworkUri = topAlbum?.artworkUri,
            fallbackIcon = Icons.Rounded.Album,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
        )
    }
}

@Composable
private fun NocheVerdeOfflineCard(
    downloadedCount: Int,
    localDeviceCount: Int,
    downloadedPlaylistCount: Int,
    downloadedArtworkUri: String?,
    localArtworkUri: String?,
    offlinePlaylistArtworkUri: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalOffline = downloadedCount + localDeviceCount
    val totalLabel = if (totalOffline == 1) {
        stringResource(R.string.skin_nv_library_offline_total_one)
    } else {
        stringResource(R.string.skin_nv_library_offline_total_many, totalOffline)
    }
    val downloadFraction = if (totalOffline > 0) {
        (downloadedCount.toFloat() / totalOffline.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    NocheVerdeBentoCard(
        label = stringResource(R.string.skin_nv_library_offline_title),
        onClick = onClick,
        testTag = "noche_verde_lib_card_offline",
        modifier = modifier.height(248.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = totalLabel,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 21.sp,
            color = NocheVerdePalette.OnBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = stringResource(
                R.string.skin_nv_library_offline_subtitle,
                downloadedCount,
                localDeviceCount
            ),
            fontFamily = ZuneBodyFontFamily,
            fontSize = 12.sp,
            color = NocheVerdePalette.MutedMeta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(10.dp))

        // Bloque visual tipo bento: banner superior Descargas + 2 bloques Locales / Listas offline
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1.1f)
                    .clip(LibraryInnerTileShape)
                    .background(Color(0xFF1F3829))
            ) {
                if (!downloadedArtworkUri.isNullOrBlank()) {
                    NocheVerdeLibraryArtTile(
                        artworkUri = downloadedArtworkUri,
                        fallbackIcon = Icons.Rounded.Download,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.78f),
                                    Color.Black.copy(alpha = 0.42f)
                                )
                            )
                        )
                )
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = NocheVerdePalette.Accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.skin_nv_library_offline_tile_downloads),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = NocheVerdePalette.OnBackground,
                            maxLines = 1
                        )
                    }
                    Text(
                        text = downloadedCount.toString(),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        color = NocheVerdePalette.OnBackground
                    )
                }
                // Barra inferior de proporción verde
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.14f))
                ) {
                    if (downloadFraction > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(downloadFraction)
                                .background(NocheVerdePalette.Accent)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NocheVerdeOfflineMiniTile(
                    title = stringResource(R.string.skin_nv_library_offline_tile_local),
                    count = localDeviceCount,
                    artworkUri = localArtworkUri,
                    fallbackIcon = Icons.Rounded.FolderOpen,
                    tintBg = Color(0xFF2B2435),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                NocheVerdeOfflineMiniTile(
                    title = stringResource(R.string.skin_nv_library_offline_tile_lists),
                    count = downloadedPlaylistCount,
                    artworkUri = offlinePlaylistArtworkUri,
                    fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                    tintBg = Color(0xFF1E2A32),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeOfflineMiniTile(
    title: String,
    count: Int,
    artworkUri: String?,
    fallbackIcon: ImageVector,
    tintBg: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(LibraryInnerTileShape)
            .background(tintBg)
    ) {
        if (!artworkUri.isNullOrBlank()) {
            NocheVerdeLibraryArtTile(
                artworkUri = artworkUri,
                fallbackIcon = fallbackIcon,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.25f),
                            Color.Black.copy(alpha = 0.80f)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 7.dp, vertical = 5.dp)
        ) {
            Text(
                text = title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                color = NocheVerdePalette.OnBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = count.toString(),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                color = NocheVerdePalette.MutedMeta
            )
        }
    }
}

@Composable
private fun NocheVerdePlaylistsBentoCard(
    overview: CollectionOverviewData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val playlists = overview.playlists
    val countLabel = if (playlists.size == 1) {
        stringResource(R.string.skin_nv_library_playlists_count_one)
    } else {
        stringResource(R.string.skin_nv_library_playlists_count_many, playlists.size)
    }
    val collageCovers = remember(playlists) {
        playlists.flatMap { it.coverUris }.distinct().take(4)
    }
    val subtitle = remember(playlists) {
        playlists.take(2).joinToString(" · ") { it.name }
    }

    NocheVerdeBentoCard(
        label = stringResource(R.string.skin_nv_library_playlists_title),
        onClick = onClick,
        testTag = "noche_verde_lib_card_playlists",
        modifier = modifier.height(248.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = countLabel,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 21.sp,
            color = NocheVerdePalette.OnBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                NocheVerdeLibraryArtTile(
                    artworkUri = collageCovers.getOrNull(0),
                    fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                )
                NocheVerdeLibraryArtTile(
                    artworkUri = collageCovers.getOrNull(1),
                    fallbackIcon = Icons.Rounded.MusicNote,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                NocheVerdeLibraryArtTile(
                    artworkUri = collageCovers.getOrNull(2),
                    fallbackIcon = Icons.Rounded.MusicNote,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                )
                NocheVerdeLibraryArtTile(
                    artworkUri = collageCovers.getOrNull(3),
                    fallbackIcon = Icons.Rounded.Album,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = subtitle.ifBlank { stringResource(R.string.skin_nv_library_playlists_empty) },
            fontFamily = ZuneBodyFontFamily,
            fontSize = 11.5.sp,
            color = NocheVerdePalette.MutedMeta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NocheVerdePlaylistActionsRow(
    isOnline: Boolean,
    onCreateClick: () -> Unit,
    onImportClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onCreateClick,
            shape = CircleShape,
            color = NocheVerdePalette.Accent,
            contentColor = NocheVerdePalette.OnAccent,
            modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("noche_verde_lib_create_playlist")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.skin_nv_library_create_playlist),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isOnline) {
            Surface(
                onClick = onImportClick,
                shape = CircleShape,
                color = NocheVerdePalette.Pill,
                contentColor = NocheVerdePalette.OnBackground,
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("noche_verde_lib_import_playlist")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.skin_nv_library_import_playlist),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NocheVerdeLibraryPlaylistRow(
    playlist: HybridPlaylist,
    onPlay: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val canEdit = playlist.id > 0L
    val trackCountText = if (playlist.trackCount == 1) {
        stringResource(R.string.skin_nv_library_playlist_tracks_one)
    } else {
        stringResource(R.string.skin_nv_library_playlist_tracks_many, playlist.trackCount)
    }
    val subtitle = if (playlist.description.isNotBlank()) {
        "$trackCountText · ${playlist.description}"
    } else {
        trackCountText
    }
    val optionsLabel = stringResource(R.string.skin_nv_options_for, playlist.name)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(LibraryCardSurface)
            .border(0.5.dp, LibraryCardBorder, RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onPlay,
                onLongClick = { menuExpanded = true }
            )
            .padding(start = 8.dp, end = 2.dp, top = 8.dp, bottom = 8.dp)
            .testTag("noche_verde_lib_playlist_${playlist.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NocheVerdeLibraryArtTile(
            artworkUri = playlist.coverUris.firstOrNull(),
            fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp))
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = playlist.name,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = NocheVerdePalette.OnBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 12.5.sp,
                color = NocheVerdePalette.MutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.testTag("noche_verde_lib_playlist_menu_${playlist.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = optionsLabel,
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = NocheVerdePalette.MiniPlayerSurface
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.skin_nv_library_play_playlist),
                            fontFamily = ZuneBodyFontFamily,
                            color = NocheVerdePalette.OnBackground
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = NocheVerdePalette.Accent
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onPlay()
                    }
                )
                if (canEdit) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.skin_nv_library_edit_playlist),
                                fontFamily = ZuneBodyFontFamily,
                                color = NocheVerdePalette.OnBackground
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = NocheVerdePalette.OnBackground
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onEdit()
                        }
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.skin_nv_library_delete_playlist),
                            fontFamily = ZuneBodyFontFamily,
                            color = NocheVerdePalette.Error
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = NocheVerdePalette.Error
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeLibraryArtTile(
    artworkUri: String?,
    fallbackIcon: ImageVector,
    modifier: Modifier = Modifier
) {
    var hasError by remember(artworkUri) { mutableStateOf(false) }
    val request = rememberZuneImageRequest(
        data = artworkUri?.takeIf { it.isNotBlank() && !hasError },
        width = 160.dp,
        height = 160.dp
    )
    Box(
        modifier = modifier.background(LibraryTilePlaceholder),
        contentAlignment = Alignment.Center
    ) {
        if (request != null && !hasError) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Error) {
                        hasError = true
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = null,
                tint = NocheVerdePalette.MutedMeta.copy(alpha = 0.7f),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
internal fun NocheVerdeImportPlaylistDialog(
    onDismiss: () -> Unit,
    onConfirmImport: (rawUrl: String, onResult: (Boolean, String) -> Unit) -> Unit
) {
    var inputValue by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val requiredError = stringResource(R.string.skin_nv_library_import_required)

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        containerColor = NocheVerdePalette.MiniPlayerSurface,
        titleContentColor = NocheVerdePalette.OnBackground,
        textContentColor = NocheVerdePalette.MutedMeta,
        title = {
            Text(
                text = stringResource(R.string.skin_nv_library_import_title),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.skin_nv_library_import_subtitle),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 13.sp,
                    color = NocheVerdePalette.MutedMeta
                )
                OutlinedTextField(
                    value = inputValue,
                    onValueChange = {
                        inputValue = it
                        errorMessage = null
                    },
                    singleLine = true,
                    enabled = !isSubmitting,
                    label = { Text(stringResource(R.string.skin_nv_library_import_hint)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NocheVerdePalette.Accent,
                        focusedLabelColor = NocheVerdePalette.Accent,
                        cursorColor = NocheVerdePalette.Accent,
                        focusedTextColor = NocheVerdePalette.OnBackground,
                        unfocusedTextColor = NocheVerdePalette.OnBackground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("noche_verde_import_playlist_input")
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage.orEmpty(),
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 12.sp,
                        color = NocheVerdePalette.Error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = {
                    val trimmed = inputValue.trim()
                    if (trimmed.isEmpty()) {
                        errorMessage = requiredError
                        return@TextButton
                    }
                    errorMessage = null
                    isSubmitting = true
                    onConfirmImport(trimmed) { success, message ->
                        isSubmitting = false
                        if (success) {
                            onDismiss()
                        } else {
                            errorMessage = message
                        }
                    }
                },
                modifier = Modifier.testTag("noche_verde_import_playlist_confirm")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        color = NocheVerdePalette.Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.skin_nv_library_import_confirm),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = NocheVerdePalette.Accent
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = onDismiss,
                modifier = Modifier.testTag("noche_verde_import_playlist_cancel")
            ) {
                Text(
                    text = stringResource(R.string.skin_nv_library_cancel),
                    fontFamily = ZuneBodyFontFamily,
                    color = NocheVerdePalette.MutedMeta
                )
            }
        }
    )
}

@Composable
internal fun NocheVerdeEditPlaylistDialog(
    playlist: HybridPlaylist,
    onDismiss: () -> Unit,
    onSave: (name: String, description: String) -> Unit
) {
    var nameValue by remember(playlist.id) { mutableStateOf(playlist.name) }
    var descValue by remember(playlist.id) { mutableStateOf(playlist.description) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NocheVerdePalette.MiniPlayerSurface,
        titleContentColor = NocheVerdePalette.OnBackground,
        title = {
            Text(
                text = stringResource(R.string.skin_nv_library_edit_playlist),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameValue,
                    onValueChange = { nameValue = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.skin_nv_library_edit_name_label)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NocheVerdePalette.Accent,
                        focusedLabelColor = NocheVerdePalette.Accent,
                        cursorColor = NocheVerdePalette.Accent,
                        focusedTextColor = NocheVerdePalette.OnBackground,
                        unfocusedTextColor = NocheVerdePalette.OnBackground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("noche_verde_edit_playlist_name")
                )
                OutlinedTextField(
                    value = descValue,
                    onValueChange = { descValue = it },
                    maxLines = 3,
                    label = { Text(stringResource(R.string.skin_nv_library_edit_desc_label)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NocheVerdePalette.Accent,
                        focusedLabelColor = NocheVerdePalette.Accent,
                        cursorColor = NocheVerdePalette.Accent,
                        focusedTextColor = NocheVerdePalette.OnBackground,
                        unfocusedTextColor = NocheVerdePalette.OnBackground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("noche_verde_edit_playlist_desc")
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = nameValue.trim().isNotEmpty(),
                onClick = {
                    onSave(nameValue.trim(), descValue.trim())
                    onDismiss()
                },
                modifier = Modifier.testTag("noche_verde_edit_playlist_save")
            ) {
                Text(
                    text = stringResource(R.string.skin_nv_library_save),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = NocheVerdePalette.Accent
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("noche_verde_edit_playlist_cancel")
            ) {
                Text(
                    text = stringResource(R.string.skin_nv_library_cancel),
                    fontFamily = ZuneBodyFontFamily,
                    color = NocheVerdePalette.MutedMeta
                )
            }
        }
    )
}

@Composable
internal fun NocheVerdeDeletePlaylistDialog(
    playlist: HybridPlaylist,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NocheVerdePalette.MiniPlayerSurface,
        titleContentColor = NocheVerdePalette.OnBackground,
        textContentColor = NocheVerdePalette.MutedMeta,
        title = {
            Text(
                text = stringResource(R.string.skin_nv_library_delete_title),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = stringResource(R.string.skin_nv_library_delete_body, playlist.name),
                fontFamily = ZuneBodyFontFamily,
                fontSize = 14.sp,
                color = NocheVerdePalette.MutedMeta
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirmDelete()
                    onDismiss()
                },
                modifier = Modifier.testTag("noche_verde_delete_playlist_confirm")
            ) {
                Text(
                    text = stringResource(R.string.skin_nv_library_delete_confirm),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = NocheVerdePalette.Error
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("noche_verde_delete_playlist_cancel")
            ) {
                Text(
                    text = stringResource(R.string.skin_nv_library_cancel),
                    fontFamily = ZuneBodyFontFamily,
                    color = NocheVerdePalette.MutedMeta
                )
            }
        }
    )
}
