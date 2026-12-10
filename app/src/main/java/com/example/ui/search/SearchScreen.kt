package com.example.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.R
import com.example.data.local.preferences.TrackSwipeAction
import com.example.data.repository.HybridPlaylist
import com.example.domain.model.Track
import com.example.ui.components.SwipeableTrackRow
import com.example.ui.components.executeTrackListSwipeAction
import com.example.ui.home.AddToPlaylistPickerSheet
import com.example.ui.home.AnimatedZuneEqualizer
import com.example.ui.home.CreateHybridPlaylistSheet
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.home.HomeArtistItem
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Filtro rápido de fuente de búsqueda para `SearchScreen`.
 */
enum class SearchSourceFilter {
    HYBRID,
    LOCAL,
    YOUTUBE_MUSIC
}

/**
 * Pantalla de Buscador Híbrido Zune (`SearchScreen`) con filtro rápido (`Híbrido`, `Local`,
 * `YouTube Music`), sugerencias editoriales y reproducción directa al tocar cualquier pista.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    query: String,
    selectedFilter: SearchSourceFilter,
    isSearching: Boolean,
    results: List<Track>,
    quickSuggestions: List<HomeArtistItem>,
    activeTrackId: String?,
    isPlaying: Boolean,
    isOfflineMode: Boolean,
    swipeRightAction: TrackSwipeAction = TrackSwipeAction.NONE,
    swipeLeftAction: TrackSwipeAction = TrackSwipeAction.NONE,
    playlists: List<HybridPlaylist> = emptyList(),
    statusMessage: String? = null,
    onQueryChange: (String) -> Unit,
    onSelectFilter: (SearchSourceFilter) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit = {},
    onAddTrackToPlaylist: (HybridPlaylist, Track) -> Unit = { _, _ -> },
    onCreateHybridPlaylist: (name: String, description: String, tracks: List<Track>) -> Unit = { _, _, _ -> },
    onDownloadOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onNotifyMessage: (String) -> Unit = {},
    onClearStatusMessage: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingTrackForPlaylist by remember { mutableStateOf<Track?>(null) }
    var showCreatePlaylistSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    LaunchedEffect(Unit) {
        if (query.isBlank()) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("search_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Encabezado con botón circular Atrás + título + barra de búsqueda + filtro rápido
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onBack)
                            .testTag("search_back_button"),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.content_desc_back),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.search_screen_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 30.sp,
                        letterSpacing = (-0.5).sp,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(ZunePalette.Magenta, ZunePalette.Coral, ZunePalette.Orange)
                            )
                        )
                )

                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("search_screen_input"),
                    singleLine = true,
                    shape = CircleShape,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.home_search_hint),
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 14.sp,
                            color = zuneColors.mutedMeta
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = { onQueryChange("") },
                                modifier = Modifier.testTag("search_clear_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.content_desc_clear_search),
                                    tint = zuneColors.mutedMeta
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { keyboardController?.hide() }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                )

                // Filtro rápido: Híbrido | Local | YouTube Music
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchFilterChip(
                        label = stringResource(R.string.search_filter_hybrid),
                        selected = selectedFilter == SearchSourceFilter.HYBRID,
                        onClick = { onSelectFilter(SearchSourceFilter.HYBRID) },
                        testTag = "search_filter_hybrid",
                        modifier = Modifier.weight(1f)
                    )
                    SearchFilterChip(
                        label = stringResource(R.string.search_filter_local),
                        selected = selectedFilter == SearchSourceFilter.LOCAL,
                        onClick = { onSelectFilter(SearchSourceFilter.LOCAL) },
                        testTag = "search_filter_local",
                        modifier = Modifier.weight(1f)
                    )
                    SearchFilterChip(
                        label = stringResource(R.string.search_filter_ytmusic),
                        selected = selectedFilter == SearchSourceFilter.YOUTUBE_MUSIC,
                        onClick = { onSelectFilter(SearchSourceFilter.YOUTUBE_MUSIC) },
                        testTag = "search_filter_ytmusic",
                        modifier = Modifier.weight(1.25f)
                    )
                }
            }

            // Contenido de resultados o sugerencias rápidas
            when {
                isSearching -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.6.dp
                        )
                    }
                }

                query.isBlank() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.search_recent_suggestions),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            letterSpacing = 0.6.sp,
                            color = zuneColors.mutedMeta
                        )

                        val suggestionLabels = remember(quickSuggestions) {
                            (quickSuggestions.map { it.name } + listOf("Clubz", "Porter", "Lo-Fi", "Synthwave"))
                                .distinct()
                                .take(8)
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            suggestionLabels.forEach { term ->
                                Surface(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onQueryChange(term) }
                                        .testTag("search_suggestion_$term"),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Text(
                                        text = term,
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = if (isOfflineMode && selectedFilter == SearchSourceFilter.YOUTUBE_MUSIC) {
                                "Modo sin conexión activo. Desactívalo en Ajustes para buscar en YouTube Music."
                            } else {
                                stringResource(R.string.search_empty_prompt)
                            },
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            color = zuneColors.mutedMeta
                        )
                    }
                }

                results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.search_no_results, query.trim()),
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 14.sp,
                            color = zuneColors.mutedMeta
                        )
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        Text(
                            text = stringResource(R.string.search_results_count, results.size),
                            fontFamily = ZuneMonoFontFamily,
                            fontSize = 12.sp,
                            color = zuneColors.mutedMeta,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            itemsIndexed(
                                items = results,
                                key = { index, track -> "${index}_${track.id}" }
                            ) { index, track ->
                                val isCurrent = track.id == activeTrackId
                                SwipeableTrackRow(
                                    trackId = "search_${track.id}",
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
                                    SearchResultRow(
                                        track = track,
                                        index = index,
                                        isActive = isCurrent,
                                        isPlaying = isCurrent && isPlaying,
                                        onPlay = {
                                            keyboardController?.hide()
                                            onPlayTrack(track, results)
                                        },
                                        onEnqueue = { onEnqueueTrack(track) },
                                        onAddToPlaylist = { pendingTrackForPlaylist = track },
                                        onDownloadOffline = if (track.isRemote) {
                                            { onDownloadOffline(track) }
                                        } else null,
                                        onToggleFavorite = { onToggleFavorite(track.id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }

    if (showCreatePlaylistSheet) {
        CreateHybridPlaylistSheet(
            availableTracks = results,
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
private fun SearchFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SearchResultRow(
    track: Track,
    index: Int,
    isActive: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onEnqueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadOffline: (() -> Unit)?,
    onToggleFavorite: () -> Unit
) {
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }

    val rowBg = if (isActive) zuneColors.softPink else Color.Transparent
    val titleColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .clickable(onClick = onPlay)
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("search_result_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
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
                fontSize = 15.sp,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (track.isLocal) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        zuneColors.softPink
                    }
                ) {
                    Text(
                        text = if (track.isLocal) "LOCAL" else "YT MUSIC",
                        fontFamily = ZuneMonoFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 9.5.sp,
                        color = if (track.isLocal) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }

                Text(
                    text = "${track.artist} · ${track.album}",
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

        Text(
            text = track.formattedDuration,
            fontFamily = ZuneMonoFontFamily,
            fontSize = 12.sp,
            color = zuneColors.mutedMeta
        )

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.content_desc_more_options),
                    tint = zuneColors.mutedMeta,
                    modifier = Modifier.size(18.dp)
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
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_menu_add_to_playlist)) },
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
            }
        }
    }
}
