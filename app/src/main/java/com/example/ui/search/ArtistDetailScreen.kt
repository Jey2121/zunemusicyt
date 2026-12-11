package com.example.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.data.local.preferences.TrackSwipeAction
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.Track
import com.example.ui.components.SwipeableTrackRow
import com.example.ui.components.executeTrackListSwipeAction
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.components.withOccurrenceKeys
import com.example.ui.home.AddToPlaylistPickerSheet
import com.example.ui.home.AnimatedZuneEqualizer
import com.example.ui.home.ArtistAlbumItem
import com.example.ui.home.ArtistDetailUiState
import com.example.ui.home.CreateHybridPlaylistSheet
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.home.FloatingZuneMiniPlayer
import com.example.ui.home.PlaybackUiState
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode

private const val COLLAPSED_POPULAR_TRACKS_LIMIT = 5

/**
 * Pantalla editorial de detalle de artista en Zune Music:
 * 1. Cabecera Hero de ancho completo con foto del artista, degradado hacia el fondo del tema activo,
 *    botón circular flotante de retroceso (`<`), nombre editorial grande y acciones Reproducir / Aleatorio.
 * 2. Sección "Canciones populares" con menú de opciones individual (`...`) y gestos de pista.
 * 3. Sección "Álbumes" en carrusel horizontal con carátula cuadrada grande, título y año.
 * 4. Sección "Artistas relacionados" con foto circular y navegación directa hacia el nuevo artista.
 */
@Composable
fun ArtistDetailScreen(
    state: ArtistDetailUiState,
    playback: PlaybackUiState,
    swipeUpMiniPlayerEnabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER")
    horizontalMiniPlayerSwipeEnabled: Boolean = true,
    swipeRightAction: TrackSwipeAction = TrackSwipeAction.NONE,
    swipeLeftAction: TrackSwipeAction = TrackSwipeAction.NONE,
    playlists: List<HybridPlaylist> = emptyList(),
    statusMessage: String? = null,
    isFollowed: Boolean = false,
    onToggleFollow: () -> Unit = {},
    onNavigateBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onOpenAlbum: (ArtistAlbumItem) -> Unit,
    onOpenRelatedArtist: (SearchArtistResult) -> Unit,
    onOpenPlaylist: (MoodPlaylistItem) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSkipPrevious: () -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onAddTrackToPlaylist: (HybridPlaylist, Track) -> Unit,
    onCreateHybridPlaylist: (name: String, description: String, tracks: List<Track>) -> Unit,
    onDownloadTrackOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onNotifyMessage: (String) -> Unit,
    onClearStatusMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var pendingTrackForPlaylist by remember { mutableStateOf<Track?>(null) }
    var showCreatePlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var showAllPopularTracks by rememberSaveable(state.artist?.browseId, state.name) {
        mutableStateOf(false)
    }

    val activeTrackId = playback.currentTrack?.id
    val isPlaying = playback.isPlaying
    val heroImageUrl = state.heroBannerUrl ?: state.avatarUrl

    BackHandler(onBack = onNavigateBack)

    LaunchedEffect(state.artist?.browseId, state.name) {
        listState.scrollToItem(0)
    }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    val displayedTracks = remember(state.topTracks, showAllPopularTracks) {
        if (showAllPopularTracks || state.topTracks.size <= COLLAPSED_POPULAR_TRACKS_LIMIT) {
            state.topTracks
        } else {
            state.topTracks.take(COLLAPSED_POPULAR_TRACKS_LIMIT)
        }
    }
    val keyedDisplayedTracks = remember(displayedTracks) {
        displayedTracks.withOccurrenceKeys("artist_track") { it.id }
    }
    val keyedAlbums = remember(state.albums) {
        state.albums.withOccurrenceKeys("artist_album") { it.browseId }
    }
    val keyedRelatedArtists = remember(state.relatedArtists) {
        state.relatedArtists.withOccurrenceKeys("related_artist") { it.browseId }
    }
    val keyedPlaylists = remember(state.playlists) {
        state.playlists.withOccurrenceKeys("artist_pl") { it.browseId }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("artist_detail_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            playback.currentTrack?.let { currentTrack ->
                FloatingZuneMiniPlayer(
                    track = currentTrack,
                    playback = playback,
                    swipeUpEnabled = swipeUpMiniPlayerEnabled,
                    onOpenNowPlaying = onOpenNowPlaying,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(
                    bottom = innerPadding.calculateBottomPadding() + 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // 1. Cabecera editorial Hero a ancho completo + botones Reproducir y Aleatorio
                item(key = "artist_hero_header", contentType = "artist_hero_header") {
                    ArtistEditorialHeroHeader(
                        name = state.name,
                        subtitle = state.subtitle,
                        heroImageUrl = heroImageUrl,
                        hasTracks = state.topTracks.isNotEmpty(),
                        isFollowed = isFollowed,
                        onToggleFollow = onToggleFollow,
                        onNavigateBack = onNavigateBack,
                        onPlayAll = {
                            state.topTracks.firstOrNull()?.let { first ->
                                onPlayTrack(first, state.topTracks)
                            }
                        },
                        onShuffleAll = {
                            val shuffled = state.topTracks.shuffled()
                            shuffled.firstOrNull()?.let { first ->
                                onPlayTrack(first, shuffled)
                            }
                        }
                    )
                }

                when {
                    state.isLoading && state.topTracks.isEmpty() -> {
                        item(key = "artist_loading", contentType = "loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 52.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    strokeWidth = 2.8.dp
                                )
                            }
                        }
                    }

                    !state.errorMessage.isNullOrBlank() && state.topTracks.isEmpty() && state.albums.isEmpty() -> {
                        item(key = "artist_error", contentType = "error") {
                            ArtistDetailErrorCard(
                                message = state.errorMessage,
                                onRetry = onRetry
                            )
                        }
                    }

                    else -> {
                        // 2. Sección "Canciones populares"
                        if (state.topTracks.isNotEmpty()) {
                            item(key = "artist_songs_header", contentType = "section_header") {
                                ArtistEditorialSectionHeader(
                                    title = stringResource(R.string.artist_detail_top_songs),
                                    countLabel = "${state.topTracks.size}",
                                    modifier = Modifier.padding(
                                        start = 20.dp,
                                        end = 20.dp,
                                        top = 18.dp,
                                        bottom = 6.dp
                                    )
                                )
                            }

                            itemsIndexed(
                                items = keyedDisplayedTracks,
                                key = { _, entry -> entry.key },
                                contentType = { _, _ -> "artist_track_row" }
                            ) { index, entry ->
                                val track = entry.item
                                val isCurrent = track.id == activeTrackId
                                Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
                                    SwipeableTrackRow(
                                        trackId = entry.key,
                                        swipeRightAction = swipeRightAction,
                                        swipeLeftAction = swipeLeftAction,
                                        isFavorite = track.isFavorite,
                                        canRemove = false,
                                        shape = RoundedCornerShape(16.dp),
                                        onExecuteAction = { action ->
                                            executeTrackListSwipeAction(
                                                action = action,
                                                onEnqueue = { onEnqueueTrack(track) },
                                                onPlayNext = { onPlayNextTrack(track) },
                                                onAddToPlaylist = { pendingTrackForPlaylist = track },
                                                onToggleFavorite = { onToggleFavorite(track.id) },
                                                onRemove = null,
                                                onRemoveUnavailable = {
                                                    onNotifyMessage("Solo puedes eliminar pistas desde una playlist o descargas")
                                                }
                                            )
                                        }
                                    ) {
                                        ArtistPopularTrackRow(
                                            track = track,
                                            index = index,
                                            isActive = isCurrent,
                                            isPlaying = isCurrent && isPlaying,
                                            onPlay = { onPlayTrack(track, state.topTracks) },
                                            onPlayNext = { onPlayNextTrack(track) },
                                            onEnqueue = { onEnqueueTrack(track) },
                                            onAddToPlaylist = { pendingTrackForPlaylist = track },
                                            onDownloadOffline = if (track.isRemote) {
                                                { onDownloadTrackOffline(track) }
                                            } else null,
                                            onToggleFavorite = { onToggleFavorite(track.id) }
                                        )
                                    }
                                }
                            }

                            if (state.topTracks.size > COLLAPSED_POPULAR_TRACKS_LIMIT) {
                                item(key = "artist_songs_toggle", contentType = "expand_button") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            border = BorderStroke(1.dp, zuneColors.hairlineDivider),
                                            modifier = Modifier
                                                .heightIn(min = 40.dp)
                                                .clip(CircleShape)
                                                .clickable { showAllPopularTracks = !showAllPopularTracks }
                                                .testTag("artist_detail_expand_songs_button")
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                            ) {
                                                Text(
                                                    text = if (showAllPopularTracks) {
                                                        stringResource(R.string.artist_detail_show_less_songs)
                                                    } else {
                                                        stringResource(
                                                            R.string.artist_detail_show_all_songs,
                                                            state.topTracks.size
                                                        )
                                                    },
                                                    fontFamily = ZuneBodyFontFamily,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 13.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 3. Sección "Álbumes"
                        if (state.albums.isNotEmpty()) {
                            item(key = "artist_albums_header", contentType = "section_header") {
                                ArtistEditorialSectionHeader(
                                    title = stringResource(R.string.artist_detail_albums),
                                    countLabel = "${state.albums.size}",
                                    modifier = Modifier.padding(
                                        start = 20.dp,
                                        end = 20.dp,
                                        top = 20.dp,
                                        bottom = 10.dp
                                    )
                                )
                            }

                            item(key = "artist_albums_carousel", contentType = "artist_albums_carousel") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        items = keyedAlbums,
                                        key = { _, entry -> entry.key },
                                        contentType = { _, _ -> "artist_album_card" }
                                    ) { index, entry ->
                                        val album = entry.item
                                        ArtistAlbumCard(
                                            album = album,
                                            styleIndex = index,
                                            onClick = { onOpenAlbum(album) }
                                        )
                                    }
                                }
                            }
                        }

                        // 4. Sección "Artistas relacionados"
                        if (state.relatedArtists.isNotEmpty()) {
                            item(key = "artist_related_header", contentType = "section_header") {
                                ArtistEditorialSectionHeader(
                                    title = stringResource(R.string.artist_detail_related_artists),
                                    countLabel = null,
                                    modifier = Modifier.padding(
                                        start = 20.dp,
                                        end = 20.dp,
                                        top = 24.dp,
                                        bottom = 10.dp
                                    )
                                )
                            }

                            item(key = "artist_related_carousel", contentType = "artist_related_carousel") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    itemsIndexed(
                                        items = keyedRelatedArtists,
                                        key = { _, entry -> entry.key },
                                        contentType = { _, _ -> "related_artist_card" }
                                    ) { index, entry ->
                                        val relatedArtist = entry.item
                                        RelatedArtistCard(
                                            artist = relatedArtist,
                                            styleIndex = index,
                                            onClick = { onOpenRelatedArtist(relatedArtist) }
                                        )
                                    }
                                }
                            }
                        }

                        // 5. Sección complementaria "Playlists y selecciones" (si YouTube Music las devuelve)
                        if (state.playlists.isNotEmpty()) {
                            item(key = "artist_playlists_header", contentType = "section_header") {
                                ArtistEditorialSectionHeader(
                                    title = stringResource(R.string.artist_detail_playlists),
                                    countLabel = null,
                                    modifier = Modifier.padding(
                                        start = 20.dp,
                                        end = 20.dp,
                                        top = 24.dp,
                                        bottom = 10.dp
                                    )
                                )
                            }

                            item(key = "artist_playlists_carousel", contentType = "artist_playlists_carousel") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        items = keyedPlaylists,
                                        key = { _, entry -> entry.key },
                                        contentType = { _, _ -> "artist_playlist_card" }
                                    ) { index, entry ->
                                        val playlist = entry.item
                                        ArtistPlaylistCard(
                                            playlist = playlist,
                                            styleIndex = index,
                                            onClick = { onOpenPlaylist(playlist) }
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

    if (showCreatePlaylistSheet) {
        CreateHybridPlaylistSheet(
            availableTracks = state.topTracks,
            onCreate = onCreateHybridPlaylist,
            onDismiss = { showCreatePlaylistSheet = false }
        )
    }

    pendingTrackForPlaylist?.let { targetTrack ->
        AddToPlaylistPickerSheet(
            track = targetTrack,
            playlists = playlists,
            onSelectPlaylist = { playlist -> onAddTrackToPlaylist(playlist, targetTrack) },
            onCreateNewPlaylist = { showCreatePlaylistSheet = true },
            onDismiss = { pendingTrackForPlaylist = null }
        )
    }
}

@Composable
private fun ArtistEditorialHeroHeader(
    name: String,
    subtitle: String,
    heroImageUrl: String?,
    hasTracks: Boolean,
    isFollowed: Boolean,
    onToggleFollow: () -> Unit,
    onNavigateBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val animConfig = LocalAnimationConfig.current
    val haptics = LocalHapticFeedback.current
    val backgroundColor = MaterialTheme.colorScheme.background
    val zuneGradient = remember {
        Brush.horizontalGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
    }
    val heroFallbackBrush = remember {
        Brush.linearGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
    }
    val topBarScrim = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.Black.copy(alpha = 0.50f),
                Color.Black.copy(alpha = 0.14f),
                Color.Transparent
            )
        )
    }
    val bottomFadeScrim = remember(backgroundColor) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.38f to backgroundColor.copy(alpha = 0.24f),
                0.70f to backgroundColor.copy(alpha = 0.78f),
                0.88f to backgroundColor.copy(alpha = 0.96f),
                1.00f to backgroundColor
            )
        )
    }
    val crossfadeMs = if (animConfig.enabled) animConfig.scaledDuration(260) else 0

    Column(modifier = Modifier.fillMaxWidth()) {
        // Imagen Hero a ancho completo con degradado suave al color de fondo del tema
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(328.dp)
                .background(heroFallbackBrush)
        ) {
            val heroRequest = rememberZuneImageRequest(
                data = heroImageUrl,
                width = maxWidth.coerceAtMost(640.dp).coerceAtLeast(320.dp),
                height = 328.dp,
                crossfadeMs = crossfadeMs
            )
            EditorialArtworkCanvas(
                styleIndex = 2,
                modifier = Modifier.fillMaxSize()
            )
            if (heroRequest != null) {
                AsyncImage(
                    model = heroRequest,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Velo superior sutil para legibilidad de la barra de estado y botón de retroceso
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(116.dp)
                    .align(Alignment.TopCenter)
                    .background(topBarScrim)
            )

            // Degradado inferior suave hacia el color de fondo del tema activo
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .align(Alignment.BottomCenter)
                    .background(bottomFadeScrim)
            )

            // Botón circular flotante de retroceso (`<`) arriba a la izquierda
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 14.dp, top = 6.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onNavigateBack)
                    .testTag("artist_detail_back_button"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.42f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.24f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.content_desc_back),
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            // Bloque editorial sobre la parte inferior de la portada: etiqueta + botón Seguir, nombre grande y oyentes
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.artist_detail_eyebrow),
                        fontFamily = ZuneMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.5.sp,
                        letterSpacing = 1.6.sp,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (name.isNotBlank()) {
                        ArtistFollowPillButton(
                            isFollowed = isFollowed,
                            onClick = {
                                if (!isFollowed) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onToggleFollow()
                            }
                        )
                    }
                }

                Text(
                    text = name,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 34.sp,
                    lineHeight = 38.sp,
                    letterSpacing = (-0.9).sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("artist_detail_name")
                )

                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        color = zuneColors.mutedMeta,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("artist_detail_subtitle")
                    )
                }
            }
        }

        // Barra de acciones rápidas debajo del nombre: Reproducir (gradiente Zune) + Aleatorio
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1.25f)
                    .heightIn(min = 48.dp)
                    .alpha(if (hasTracks) 1f else 0.45f)
                    .clip(CircleShape)
                    .background(zuneGradient)
                    .clickable(enabled = hasTracks, onClick = onPlayAll)
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .testTag("artist_detail_play_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(21.dp)
                    )
                    Text(
                        text = stringResource(R.string.artist_detail_play),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, zuneColors.hairlineDivider),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .alpha(if (hasTracks) 1f else 0.45f)
                    .clip(CircleShape)
                    .clickable(enabled = hasTracks, onClick = onShuffleAll)
                    .testTag("artist_detail_shuffle_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = stringResource(R.string.artist_detail_shuffle),
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        text = stringResource(R.string.artist_detail_shuffle_short),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistFollowPillButton(
    isFollowed: Boolean,
    onClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val zuneGradient = remember {
        Brush.horizontalGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
    }
    val unfollowedFill = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color.White.copy(alpha = 0.86f)
        ZuneThemeMode.SLATE -> Color(0xFF1A1F2B).copy(alpha = 0.84f)
        ZuneThemeMode.AMOLED -> Color(0xFF121216).copy(alpha = 0.88f)
    }
    val unfollowedBorder = if (zuneColors.isDark) {
        Color.White.copy(alpha = 0.22f)
    } else {
        zuneColors.hairlineDivider
    }

    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 36.dp)
            .clip(CircleShape)
            .then(
                if (isFollowed) {
                    Modifier
                        .background(zuneGradient)
                        .border(0.75.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                } else {
                    Modifier
                        .background(unfollowedFill)
                        .border(1.dp, unfollowedBorder, CircleShape)
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp)
            .testTag("artist_detail_follow_button"),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isFollowed) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = stringResource(
                    if (isFollowed) R.string.artist_detail_following else R.string.artist_detail_follow
                ),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = if (isFollowed) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = 13.sp,
                letterSpacing = (-0.1).sp,
                color = if (isFollowed) Color.White else MaterialTheme.colorScheme.onBackground,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ArtistEditorialSectionHeader(
    title: String,
    countLabel: String?,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            letterSpacing = (-0.4).sp,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!countLabel.isNullOrBlank()) {
            Text(
                text = countLabel,
                fontFamily = ZuneMonoFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = zuneColors.mutedMeta
            )
        }
    }
}

@Composable
private fun ArtistPopularTrackRow(
    track: Track,
    index: Int,
    isActive: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onEnqueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadOffline: (() -> Unit)?,
    onToggleFavorite: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val animConfig = LocalAnimationConfig.current
    var menuExpanded by remember { mutableStateOf(false) }

    val rowBg = if (isActive) zuneColors.softPink else Color.Transparent
    val titleColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val cleanAlbum = track.album.takeIf {
        it.isNotBlank() &&
            !it.equals("YouTube Music", ignoreCase = true) &&
            !it.equals(track.artist, ignoreCase = true)
    }
    val subtitleText = cleanAlbum ?: track.artist
    val crossfadeMs = if (animConfig.enabled) animConfig.scaledDuration(200) else 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .clickable(onClick = onPlay)
            .padding(start = 8.dp, end = 2.dp, top = 7.dp, bottom = 7.dp)
            .testTag("artist_popular_track_${track.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(10.dp))
        ) {
            EditorialArtworkCanvas(
                styleIndex = index,
                modifier = Modifier.fillMaxSize()
            )
            val trackArtworkRequest = rememberZuneImageRequest(
                data = track.artworkUri,
                width = 52.dp,
                crossfadeMs = crossfadeMs
            )
            if (trackArtworkRequest != null) {
                AsyncImage(
                    model = trackArtworkRequest,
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
                fontSize = 15.sp,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (track.isLocal) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "LOCAL",
                            fontFamily = ZuneMonoFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 9.5.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = subtitleText,
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 12.5.sp,
                    color = zuneColors.mutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isActive) {
            AnimatedZuneEqualizer(isPlaying = isPlaying)
        }

        if (track.durationMs > 0L) {
            Text(
                text = track.formattedDuration,
                fontFamily = ZuneMonoFontFamily,
                fontSize = 12.sp,
                color = zuneColors.mutedMeta
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("artist_track_more_${track.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.content_desc_more_options),
                    tint = zuneColors.mutedMeta,
                    modifier = Modifier.size(19.dp)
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
                    text = { Text(stringResource(R.string.settings_swipe_action_play_next)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_add_queue)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onEnqueue()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_add_to_playlist)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylist()
                    }
                )
                if (onDownloadOffline != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_menu_download_offline)) },
                        leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDownloadOffline()
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_favorite)) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (track.isFavorite) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = null,
                            tint = if (track.isFavorite) ZunePalette.Magenta else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleFavorite()
                    }
                )
            }
        }
    }
}

@Composable
private fun ArtistAlbumCard(
    album: ArtistAlbumItem,
    styleIndex: Int,
    onClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val animConfig = LocalAnimationConfig.current
    val crossfadeMs = if (animConfig.enabled) animConfig.scaledDuration(220) else 0
    val metaLine = listOf(album.year, album.subtitle)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

    Column(
        modifier = Modifier
            .width(152.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("artist_album_card_${album.browseId}"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        val albumCardShape = remember { RoundedCornerShape(16.dp) }
        val albumBorderColor = if (zuneColors.isDark) {
            Color.White.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.60f)
        }
        Box(
            modifier = Modifier
                .size(152.dp)
                .clip(albumCardShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(0.75.dp, albumBorderColor, albumCardShape)
        ) {
            EditorialArtworkCanvas(
                styleIndex = styleIndex + 2,
                modifier = Modifier.fillMaxSize()
            )
            val albumArtworkRequest = rememberZuneImageRequest(
                data = album.artworkUri,
                width = 152.dp,
                crossfadeMs = crossfadeMs
            )
            if (albumArtworkRequest != null) {
                AsyncImage(
                    model = albumArtworkRequest,
                    contentDescription = album.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = album.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 12.sp,
                    color = zuneColors.mutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RelatedArtistCard(
    artist: SearchArtistResult,
    styleIndex: Int,
    onClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val animConfig = LocalAnimationConfig.current
    val crossfadeMs = if (animConfig.enabled) animConfig.scaledDuration(220) else 0

    Column(
        modifier = Modifier
            .width(108.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp)
            .testTag("related_artist_card_${artist.browseId}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            modifier = Modifier.size(100.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, zuneColors.hairlineDivider)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                EditorialArtworkCanvas(
                    styleIndex = styleIndex + 3,
                    modifier = Modifier.fillMaxSize()
                )
                val avatarRequest = rememberZuneImageRequest(
                    data = artist.avatarUrl,
                    width = 100.dp,
                    crossfadeMs = crossfadeMs
                )
                if (avatarRequest != null) {
                    AsyncImage(
                        model = avatarRequest,
                        contentDescription = artist.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
        }

        Text(
            text = artist.name,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.5.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArtistPlaylistCard(
    playlist: MoodPlaylistItem,
    styleIndex: Int,
    onClick: () -> Unit
) {
    val animConfig = LocalAnimationConfig.current
    val crossfadeMs = if (animConfig.enabled) animConfig.scaledDuration(220) else 0

    Column(
        modifier = Modifier
            .width(142.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("artist_playlist_card_${playlist.browseId}"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(142.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            EditorialArtworkCanvas(
                styleIndex = styleIndex + 1,
                modifier = Modifier.fillMaxSize()
            )
            val playlistArtworkRequest = rememberZuneImageRequest(
                data = playlist.artworkUri,
                width = 142.dp,
                crossfadeMs = crossfadeMs
            )
            if (playlistArtworkRequest != null) {
                AsyncImage(
                    model = playlistArtworkRequest,
                    contentDescription = playlist.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Text(
            text = playlist.title,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArtistDetailErrorCard(
    message: String,
    onRetry: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, zuneColors.hairlineDivider),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 20.dp)
            .testTag("artist_detail_error_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = message,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                color = zuneColors.mutedMeta
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
                    )
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 22.dp, vertical = 12.dp)
                    .testTag("artist_detail_retry_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.artist_detail_retry),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                }
            }
        }
    }
}
