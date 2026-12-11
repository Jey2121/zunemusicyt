package com.example.ui.collection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.data.local.database.FollowedArtistEntity
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode

/**
 * Extensión virtualizada de [LazyListScope] para la pestaña "Colección" en `HomeScreen`:
 * - Barra superior de filtros tipo píldora con únicamente: "Todo", "Historial" y "Géneros".
 * - Cuadrícula 2x2: Canciones, Listas de reproducción, Álbumes y Artistas.
 * - Dos tarjetas anchas inferiores: Añadido recientemente y Tus "me gusta".
 * Cada fila/tarjeta se emite como un ítem independiente con `key` y `contentType` estable.
 */
fun LazyListScope.collectionTabItems(
    overview: CollectionOverviewData,
    onOpenCategory: (CollectionCategory) -> Unit,
    onFollowedArtistClick: (FollowedArtistEntity) -> Unit = {}
) {
    // 1. Barra superior de filtros tipo píldora (únicamente "Todo", "Historial" y "Géneros")
    item(
        key = "collection_filter_bar",
        contentType = "collection_filter_bar"
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("home_collection_tab_content")
        ) {
            CollectionFilterPillBar(
                onSelectAll = { /* Ya estamos en la vista general "Todo" */ },
                onOpenHistory = { onOpenCategory(CollectionCategory.HISTORY) },
                onOpenGenres = { onOpenCategory(CollectionCategory.GENRES) }
            )
        }
    }

    // 2. Cuadrícula 2x2: Fila 1 (Canciones + Listas de reproducción)
    item(
        key = "collection_grid_row_1",
        contentType = "collection_grid_row"
    ) {
        val songsCovers = remember(overview.allSongs) {
            overview.allSongs.mapNotNull { it.artworkUri?.takeIf(String::isNotBlank) }.distinct().take(2)
        }
        val playlistCovers = remember(overview.playlists) {
            overview.playlists.flatMap { it.coverUris }.distinct().take(2)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CollectionSummaryCard(
                title = stringResource(R.string.collection_songs),
                count = overview.allSongs.size,
                onClick = { onOpenCategory(CollectionCategory.SONGS) },
                modifier = Modifier
                    .weight(1f)
                    .height(136.dp)
                    .testTag("collection_card_songs")
            ) {
                StackedTiltedThumbnails(
                    artworkUris = songsCovers,
                    fallbackStyleStart = 0,
                    isWide = false
                )
            }

            CollectionSummaryCard(
                title = stringResource(R.string.collection_playlists),
                count = overview.playlists.size,
                onClick = { onOpenCategory(CollectionCategory.PLAYLISTS) },
                modifier = Modifier
                    .weight(1f)
                    .height(136.dp)
                    .testTag("collection_card_playlists")
            ) {
                StackedTiltedThumbnails(
                    artworkUris = playlistCovers,
                    fallbackStyleStart = 2,
                    isWide = false
                )
            }
        }
    }

    // 3. Cuadrícula 2x2: Fila 2 (Álbumes + Artistas)
    item(
        key = "collection_grid_row_2",
        contentType = "collection_grid_row"
    ) {
        val albumCovers = remember(overview.albums) {
            overview.albums.mapNotNull { it.artworkUri?.takeIf(String::isNotBlank) }.distinct().take(2)
        }
        val artistAvatars = remember(overview.artists) {
            overview.artists.mapNotNull { it.avatarUrl?.takeIf(String::isNotBlank) }.distinct().take(2)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CollectionSummaryCard(
                title = stringResource(R.string.collection_albums),
                count = overview.albums.size,
                onClick = { onOpenCategory(CollectionCategory.ALBUMS) },
                modifier = Modifier
                    .weight(1f)
                    .height(136.dp)
                    .testTag("collection_card_albums")
            ) {
                StackedTiltedThumbnails(
                    artworkUris = albumCovers,
                    fallbackStyleStart = 4,
                    isWide = false
                )
            }

            CollectionSummaryCard(
                title = stringResource(R.string.collection_artists),
                count = overview.artists.size,
                onClick = { onOpenCategory(CollectionCategory.ARTISTS) },
                modifier = Modifier
                    .weight(1f)
                    .height(136.dp)
                    .testTag("collection_card_artists")
            ) {
                StackedCircularArtistThumbnails(
                    avatarUris = artistAvatars,
                    fallbackStyleStart = 1
                )
            }
        }
    }

    // 4. Tarjeta ancha inferior 1: Añadido recientemente
    item(
        key = "collection_wide_recently_added",
        contentType = "collection_wide_card"
    ) {
        val recentAddedCovers = remember(overview.recentlyAdded) {
            overview.recentlyAdded.mapNotNull { it.artworkUri?.takeIf(String::isNotBlank) }.distinct().take(2)
        }

        CollectionSummaryCard(
            title = stringResource(R.string.collection_recently_added),
            count = overview.recentlyAdded.size,
            onClick = { onOpenCategory(CollectionCategory.RECENTLY_ADDED) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 14.dp)
                .height(126.dp)
                .testTag("collection_card_recently_added")
        ) {
            StackedTiltedThumbnails(
                artworkUris = recentAddedCovers,
                fallbackStyleStart = 3,
                isWide = true
            )
        }
    }

    // 5. Tarjeta ancha inferior 2: Tus "me gusta"
    item(
        key = "collection_wide_liked_songs",
        contentType = "collection_wide_card"
    ) {
        val likedBackCover = remember(overview.likedSongs, overview.allSongs) {
            overview.likedSongs.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
                ?: overview.allSongs.firstOrNull { !it.artworkUri.isNullOrBlank() }?.artworkUri
        }

        CollectionSummaryCard(
            title = stringResource(R.string.collection_liked_songs),
            count = overview.likedSongs.size,
            onClick = { onOpenCategory(CollectionCategory.LIKED_SONGS) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 14.dp)
                .height(126.dp)
                .testTag("collection_card_liked_songs")
        ) {
            LikedSongsStackedThumbnails(backArtworkUri = likedBackCover)
        }
    }

    // 6. Sección dedicada: Artistas seguidos (persistidos localmente en Room con accountKey = "shared")
    item(
        key = "collection_followed_artists_header",
        contentType = "collection_section_header"
    ) {
        CollectionFollowedArtistsHeader(
            count = overview.followedArtists.size,
            onSeeAll = if (overview.followedArtists.isNotEmpty()) {
                { onOpenCategory(CollectionCategory.FOLLOWED_ARTISTS) }
            } else {
                null
            }
        )
    }

    if (overview.followedArtists.isEmpty()) {
        item(
            key = "collection_followed_artists_empty",
            contentType = "collection_followed_empty"
        ) {
            CollectionFollowedArtistsEmptyCard()
        }
    } else {
        item(
            key = "collection_followed_artists_carousel",
            contentType = "collection_followed_carousel"
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("collection_followed_artists_row")
            ) {
                items(
                    items = overview.followedArtists,
                    key = { artist -> artist.artistId },
                    contentType = { "collection_followed_artist_tile" }
                ) { artist ->
                    FollowedArtistCircleTile(
                        artist = artist,
                        onClick = { onFollowedArtistClick(artist) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionFollowedArtistsHeader(
    count: Int,
    onSeeAll: (() -> Unit)?
) {
    val zuneColors = ZuneTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.collection_followed_artists),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                letterSpacing = (-0.3).sp,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (count > 0) {
                Surface(
                    shape = CircleShape,
                    color = zuneColors.softPink
                ) {
                    Text(
                        text = count.toString(),
                        fontFamily = ZuneMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = zuneColors.accentMagenta,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }

        if (onSeeAll != null) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(onClick = onSeeAll)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("collection_followed_artists_see_all"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.collection_followed_artists_see_all),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    color = zuneColors.accentMagenta
                )
            }
        }
    }
}

@Composable
private fun FollowedArtistCircleTile(
    artist: FollowedArtistEntity,
    onClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val avatarRequest = rememberZuneImageRequest(data = artist.thumbnailUrl, width = 72.dp)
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
                Color(0xFF1E1424),
                ZunePalette.Magenta.copy(alpha = 0.78f),
                ZunePalette.Orange.copy(alpha = 0.72f)
            )
        )
    }
    val borderColor = if (zuneColors.isDark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        zuneColors.hairlineDivider
    }

    Column(
        modifier = Modifier
            .width(80.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag("collection_followed_artist_${artist.artistId}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(fallbackBrush)
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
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

        Spacer(modifier = Modifier.height(7.dp))

        Text(
            text = artist.name,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            letterSpacing = (-0.2).sp,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun CollectionFollowedArtistsEmptyCard() {
    val zuneColors = ZuneTheme.colors
    val cardContainerColor = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color(0xFFF6F2F5)
        ZuneThemeMode.SLATE -> Color(0xFF1D2230)
        ZuneThemeMode.AMOLED -> Color(0xFF101014)
    }
    val iconSurfaceColor = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color.White.copy(alpha = 0.90f)
        ZuneThemeMode.SLATE -> Color(0xFF252B3B)
        ZuneThemeMode.AMOLED -> Color(0xFF191920)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .testTag("collection_followed_artists_empty_card"),
        shape = RoundedCornerShape(24.dp),
        color = cardContainerColor,
        border = BorderStroke(
            width = 0.75.dp,
            color = zuneColors.hairlineDivider.copy(alpha = if (zuneColors.isDark) 0.55f else 0.8f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(iconSurfaceColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = zuneColors.accentMagenta,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.collection_followed_artists_empty_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.collection_followed_artists_empty_subtitle),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = zuneColors.mutedMeta
                )
            }
        }
    }
}

@Composable
private fun CollectionFilterPillBar(
    onSelectAll: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenGenres: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val trayColor = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color(0xFFF3EFF2)
        ZuneThemeMode.SLATE -> Color(0xFF1A1F2B)
        ZuneThemeMode.AMOLED -> Color(0xFF101014)
    }

    Surface(
        shape = CircleShape,
        color = trayColor,
        border = BorderStroke(0.75.dp, zuneColors.hairlineDivider.copy(alpha = 0.7f)),
        modifier = Modifier.testTag("collection_filter_bar")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CollectionFilterPillChip(
                label = stringResource(R.string.collection_filter_all),
                selected = true,
                onClick = onSelectAll,
                testTag = "collection_filter_all"
            )
            CollectionFilterPillChip(
                label = stringResource(R.string.collection_filter_history),
                selected = false,
                onClick = onOpenHistory,
                testTag = "collection_filter_history"
            )
            CollectionFilterPillChip(
                label = stringResource(R.string.collection_filter_genres),
                selected = false,
                onClick = onOpenGenres,
                testTag = "collection_filter_genres"
            )
        }
    }
}

@Composable
private fun CollectionFilterPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val zuneColors = ZuneTheme.colors
    val unselectedFill = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color.White.copy(alpha = 0.85f)
        ZuneThemeMode.SLATE -> Color(0xFF252B3B)
        ZuneThemeMode.AMOLED -> Color(0xFF1B1B21)
    }

    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(CircleShape)
            .then(
                if (selected) {
                    Modifier.background(zuneColors.accentHorizontalGradient)
                } else {
                    Modifier.background(unselectedFill)
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 14.sp,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun CollectionSummaryCard(
    title: String,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingThumbnails: @Composable () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val cardShape = RoundedCornerShape(24.dp)
    val cardContainerColor = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color(0xFFF6F2F5)
        ZuneThemeMode.SLATE -> Color(0xFF1D2230)
        ZuneThemeMode.AMOLED -> Color(0xFF101014)
    }
    val countColor = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f)
        ZuneThemeMode.SLATE -> Color(0xFF9EA5B8)
        ZuneThemeMode.AMOLED -> Color(0xFF9696A2)
    }

    Surface(
        modifier = modifier
            .clip(cardShape)
            .clickable(onClick = onClick),
        shape = cardShape,
        color = cardContainerColor,
        border = BorderStroke(
            width = 0.75.dp,
            color = zuneColors.hairlineDivider.copy(alpha = if (zuneColors.isDark) 0.55f else 0.8f)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Miniaturas apiladas / inclinadas recortadas limpiamente contra la esquina inferior derecha
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
            ) {
                trailingThumbnails()
            }

            // Título superior y contador grande inferior izquierdo
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    letterSpacing = (-0.3).sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = count.toString(),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 36.sp,
                    lineHeight = 38.sp,
                    letterSpacing = (-1.0).sp,
                    color = countColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun StackedTiltedThumbnails(
    artworkUris: List<String>,
    fallbackStyleStart: Int,
    isWide: Boolean
) {
    val thumbSize = if (isWide) 78.dp else 62.dp
    val containerWidth = if (isWide) 144.dp else 104.dp
    val containerHeight = if (isWide) 84.dp else 68.dp
    val thumbShape = RoundedCornerShape(14.dp)
    val backRequest = rememberZuneImageRequest(data = artworkUris.getOrNull(1), width = thumbSize)
    val frontRequest = rememberZuneImageRequest(data = artworkUris.getOrNull(0), width = thumbSize)

    Box(
        modifier = Modifier.size(width = containerWidth, height = containerHeight),
        contentAlignment = Alignment.BottomEnd
    ) {
        // Miniatura trasera inclinada hacia la izquierda
        Box(
            modifier = Modifier
                .offset(x = if (isWide) (-46).dp else (-32).dp, y = 10.dp)
                .rotate(-8f)
                .size(thumbSize)
                .clip(thumbShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleStart + 1,
                modifier = Modifier.fillMaxSize()
            )
            if (backRequest != null) {
                AsyncImage(
                    model = backRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Velo suave de profundidad en la tarjeta trasera
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f))
            )
        }

        // Miniatura frontal inclinada ligeramente a la derecha
        val frontBorderColor = if (ZuneTheme.colors.isDark) {
            Color.White.copy(alpha = 0.20f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
        }
        Box(
            modifier = Modifier
                .offset(x = (-4).dp, y = 8.dp)
                .rotate(5f)
                .size(thumbSize)
                .clip(thumbShape)
                .border(1.dp, frontBorderColor, thumbShape)
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleStart,
                modifier = Modifier.fillMaxSize()
            )
            if (frontRequest != null) {
                AsyncImage(
                    model = frontRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun StackedCircularArtistThumbnails(
    avatarUris: List<String>,
    fallbackStyleStart: Int
) {
    val backRequest = rememberZuneImageRequest(data = avatarUris.getOrNull(1), width = 60.dp)
    val frontRequest = rememberZuneImageRequest(data = avatarUris.getOrNull(0), width = 62.dp)

    Box(
        modifier = Modifier.size(width = 104.dp, height = 68.dp),
        contentAlignment = Alignment.BottomEnd
    ) {
        // Avatar trasero circular
        Box(
            modifier = Modifier
                .offset(x = (-32).dp, y = 10.dp)
                .size(60.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleStart + 2,
                modifier = Modifier.fillMaxSize()
            )
            if (backRequest != null) {
                AsyncImage(
                    model = backRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.22f))
            )
        }

        // Avatar frontal circular superpuesto
        val avatarBorderColor = if (ZuneTheme.colors.isDark) {
            Color.White.copy(alpha = 0.24f)
        } else {
            MaterialTheme.colorScheme.surface
        }
        Box(
            modifier = Modifier
                .offset(x = (-4).dp, y = 10.dp)
                .size(62.dp)
                .clip(CircleShape)
                .border(1.5.dp, avatarBorderColor, CircleShape)
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleStart,
                modifier = Modifier.fillMaxSize()
            )
            if (frontRequest != null) {
                AsyncImage(
                    model = frontRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun LikedSongsStackedThumbnails(
    backArtworkUri: String?
) {
    val thumbShape = RoundedCornerShape(16.dp)
    val backArtworkRequest = rememberZuneImageRequest(data = backArtworkUri, width = 78.dp)
    val zonoHeartGradient = remember {
        Brush.linearGradient(
            colors = listOf(
                ZunePalette.Magenta,
                Color(0xFFE0356B),
                ZunePalette.Orange
            )
        )
    }

    Box(
        modifier = Modifier.size(width = 148.dp, height = 86.dp),
        contentAlignment = Alignment.BottomEnd
    ) {
        // Carátula trasera inclinada
        Box(
            modifier = Modifier
                .offset(x = (-48).dp, y = 10.dp)
                .rotate(-8f)
                .size(78.dp)
                .clip(thumbShape)
        ) {
            EditorialArtworkCanvas(
                styleIndex = 5,
                modifier = Modifier.fillMaxSize()
            )
            if (backArtworkRequest != null) {
                AsyncImage(
                    model = backArtworkRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
            )
        }

        // Tarjeta destacada frontal con degradado Zono (#EC008C -> #F7941D) y corazón blanco
        Box(
            modifier = Modifier
                .offset(x = (-4).dp, y = 8.dp)
                .rotate(6f)
                .size(80.dp)
                .clip(thumbShape)
                .background(zonoHeartGradient)
                .border(1.dp, Color.White.copy(alpha = 0.28f), thumbShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.FavoriteBorder,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .size(34.dp)
                    .offset(x = 2.dp, y = (-2).dp)
            )
        }
    }
}
