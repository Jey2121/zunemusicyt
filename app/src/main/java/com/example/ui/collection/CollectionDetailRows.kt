package com.example.ui.collection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.data.local.database.FollowedArtistEntity
import com.example.data.repository.HybridPlaylist
import com.example.domain.model.Track
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.AnimatedZuneEqualizer
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Fila limpia de pista para la vista de detalle de Colección:
 * miniatura redondeada, título en negrita, `Artista • 2:59` y botón de opciones `•••`.
 */
@Composable
internal fun CollectionTrackRow(
    track: Track,
    fallbackStyleIndex: Int,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onEnqueue: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadOffline: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    onRemoveFromPlaylist: (() -> Unit)? = null
) {
    val zuneColors = ZuneTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }
    val artworkRequest = rememberZuneImageRequest(data = track.artworkUri, width = 54.dp)

    val rowBackground = if (isActive) zuneColors.softPink else Color.Transparent
    val titleColor = if (isActive) {
        if (zuneColors.isDark) Color(0xFFFF79B8) else ZunePalette.DeepMagenta
    } else {
        MaterialTheme.colorScheme.onBackground
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(rowBackground)
            .clickable(onClick = onClick)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .testTag("collection_track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(13.dp))
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleIndex,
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
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = track.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.5.sp,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val metaText = if (track.durationMs > 0L) {
                "${track.artist} • ${track.formattedDuration}"
            } else {
                track.artist
            }
            Text(
                text = metaText,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.5.sp,
                color = zuneColors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isActive) {
            AnimatedZuneEqualizer(isPlaying = isPlaying)
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("collection_track_menu_${track.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.content_desc_more_options),
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
                    modifier = Modifier.size(22.dp)
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_play_now)) },
                    onClick = {
                        menuExpanded = false
                        onClick()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_add_queue)) },
                    onClick = {
                        menuExpanded = false
                        onEnqueue()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.settings_swipe_action_play_next)) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_add_to_playlist)) },
                    leadingIcon = {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                    },
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylist()
                    }
                )
                if (onDownloadOffline != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_menu_download_offline)) },
                        onClick = {
                            menuExpanded = false
                            onDownloadOffline()
                        }
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            if (track.isFavorite) "★ ${stringResource(R.string.home_menu_favorite)}"
                            else stringResource(R.string.home_menu_favorite)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleFavorite()
                    }
                )
                if (onRemoveFromPlaylist != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.settings_swipe_action_remove)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onRemoveFromPlaylist()
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun CollectionPlaylistRow(
    playlist: HybridPlaylist,
    fallbackStyleIndex: Int,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onDelete: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }
    val coverRequest = rememberZuneImageRequest(data = playlist.coverUris.firstOrNull(), width = 56.dp)

    val badgeText = when {
        playlist.isHybrid -> stringResource(R.string.playlists_badge_hybrid)
        playlist.localTrackCount > 0 -> stringResource(R.string.playlists_badge_local)
        else -> stringResource(R.string.playlists_badge_ytm)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .testTag("collection_playlist_row_${playlist.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(14.dp))
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleIndex,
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
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = playlist.name,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.5.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Surface(
                    shape = CircleShape,
                    color = zuneColors.softPink
                ) {
                    Text(
                        text = badgeText,
                        fontFamily = ZuneMonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = zuneColors.accentMagenta,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            val durationLabel = formatCollectionTotalDuration(playlist.totalDurationMs)
            val subtitle = buildString {
                append("${playlist.trackCount} ${if (playlist.trackCount == 1) "canción" else "canciones"}")
                if (durationLabel.isNotEmpty()) {
                    append(" • ")
                    append(durationLabel)
                }
            }
            Text(
                text = subtitle,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.5.sp,
                color = zuneColors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("collection_playlist_menu_${playlist.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.content_desc_more_options),
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
                    modifier = Modifier.size(22.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_play_now)) },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onPlay()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.playlists_delete)) },
                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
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
internal fun CollectionAlbumRow(
    album: CollectionAlbumItem,
    fallbackStyleIndex: Int,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onEnqueue: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }
    val artworkRequest = rememberZuneImageRequest(data = album.artworkUri, width = 56.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .testTag("collection_album_row_${album.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(14.dp))
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleIndex,
                modifier = Modifier.fillMaxSize()
            )
            if (artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = album.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = album.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.5.sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${album.artist} • ${album.tracks.size} ${if (album.tracks.size == 1) "canción" else "canciones"}",
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.5.sp,
                color = zuneColors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.content_desc_more_options),
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
                    modifier = Modifier.size(22.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_play_now)) },
                    onClick = {
                        menuExpanded = false
                        onPlay()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_add_queue)) },
                    onClick = {
                        menuExpanded = false
                        onEnqueue()
                    }
                )
            }
        }
    }
}

@Composable
internal fun CollectionArtistRow(
    artist: CollectionArtistSummary,
    onOpen: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val avatarRequest = rememberZuneImageRequest(data = artist.avatarUrl, width = 54.dp)
    val initials = remember(artist.name) {
        artist.name
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifEmpty { "Z" }
    }
    val fallbackBrush = remember(artist.accentHex) {
        Brush.linearGradient(
            listOf(
                Color(0xFF1D1423),
                Color(artist.accentHex).copy(alpha = 0.82f),
                Color(0xFF120B16)
            )
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
            .testTag("collection_artist_row_${artist.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(fallbackBrush),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                color = Color.White
            )
            if (avatarRequest != null) {
                AsyncImage(
                    model = avatarRequest,
                    contentDescription = artist.name,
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
                text = artist.name,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.5.sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = if (artist.tracks.isNotEmpty()) {
                "${artist.tracks.size} ${if (artist.tracks.size == 1) "canción" else "canciones"} • ${artist.genre}"
            } else {
                artist.genre
            }
            Text(
                text = subtitle,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.5.sp,
                color = zuneColors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = zuneColors.mutedMeta,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
internal fun CollectionFollowedArtistRow(
    artist: FollowedArtistEntity,
    onOpen: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val avatarRequest = rememberZuneImageRequest(data = artist.thumbnailUrl, width = 54.dp)
    val initials = remember(artist.name) {
        artist.name
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifEmpty { "Z" }
    }
    val fallbackBrush = remember {
        Brush.linearGradient(
            listOf(
                Color(0xFF1D1423),
                ZunePalette.Magenta.copy(alpha = 0.80f),
                ZunePalette.Orange.copy(alpha = 0.72f)
            )
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
            .testTag("collection_followed_artist_row_${artist.artistId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(fallbackBrush),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                color = Color.White
            )
            if (avatarRequest != null) {
                AsyncImage(
                    model = avatarRequest,
                    contentDescription = artist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = artist.name,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.5.sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                shape = CircleShape,
                color = zuneColors.softPink
            ) {
                Text(
                    text = stringResource(R.string.collection_followed_artist_badge),
                    fontFamily = ZuneMonoFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 10.sp,
                    color = zuneColors.accentMagenta,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = zuneColors.mutedMeta,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
internal fun CollectionGenreRow(
    genre: CollectionGenreSummary,
    onOpen: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val artworkRequest = rememberZuneImageRequest(data = genre.artworkUri, width = 54.dp)
    val genreGradient = remember(genre.accentHex) {
        Brush.linearGradient(
            listOf(
                Color(genre.accentHex),
                ZunePalette.Orange
            )
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
            .testTag("collection_genre_row_${genre.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(genreGradient),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
            if (artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = genre.title,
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
                text = genre.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.5.sp,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = when {
                genre.tracks.isNotEmpty() ->
                    "${genre.tracks.size} ${if (genre.tracks.size == 1) "canción" else "canciones"} en colección"
                genre.moodMoment != null ->
                    stringResource(R.string.collection_genre_ytm_subtitle)
                else ->
                    stringResource(R.string.collection_genre_explore_subtitle)
            }
            Text(
                text = subtitle,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.5.sp,
                color = zuneColors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = zuneColors.mutedMeta,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
internal fun CollectionEmptyStateCard(
    message: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    val zuneColors = ZuneTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, zuneColors.hairlineDivider)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = message,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 14.sp,
                color = zuneColors.mutedMeta
            )
            if (actionLabel != null && onActionClick != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(zuneColors.accentHorizontalGradient)
                        .clickable(onClick = onActionClick)
                        .padding(horizontal = 18.dp, vertical = 11.dp)
                        .testTag("collection_empty_action_button")
                ) {
                    Text(
                        text = actionLabel,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        color = Color.White
                    )
                }
            }
        }
    }
}
