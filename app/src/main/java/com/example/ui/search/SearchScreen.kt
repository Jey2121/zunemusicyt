package com.example.ui.search

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodPlaylistItem
import com.example.domain.model.Track
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.components.withOccurrenceKeys
import com.example.ui.home.AddToPlaylistPickerSheet
import com.example.ui.home.CreateHybridPlaylistSheet
import com.example.ui.home.FloatingZuneMiniPlayer
import com.example.ui.home.HomeArtistItem
import com.example.ui.home.PlaybackUiState
import com.example.ui.skins.LocalZuneSkin
import com.example.ui.skins.NocheVerdeSearchBrowseContent
import com.example.ui.skins.NocheVerdeSearchExtras
import com.example.ui.skins.NocheVerdeSearchHeader
import com.example.ui.skins.NocheVerdeWhiteSearchBar
import com.example.ui.skins.ZuneAdaptiveBottomBar
import com.example.ui.skins.ZuneSkin
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Pantalla de Búsqueda Zune (`SearchScreen`) organizada por 4 categorías instantáneas:
 * **Canciones**, **Playlists**, **Artistas** y **Local**, con búsqueda paralela en segundo plano,
 * acciones por pista y mini-reproductor inferior persistente.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    query: String,
    lastSubmittedQuery: String = "",
    selectedFilter: SearchSourceFilter,
    isSearching: Boolean,
    isLoadingSecondary: Boolean = false,
    hasSearchError: Boolean = false,
    isShowingSuggestions: Boolean = false,
    isLoadingSuggestions: Boolean = false,
    hasSuggestionsError: Boolean = false,
    textSuggestions: List<String> = emptyList(),
    suggestedSong: Track? = null,
    suggestedArtists: List<SearchArtistResult> = emptyList(),
    songResults: List<Track>,
    remotePlaylistResults: List<MoodPlaylistItem>,
    localPlaylistResults: List<HybridPlaylist>,
    artistResults: List<SearchArtistResult>,
    localTrackResults: List<Track>,
    quickSuggestions: List<HomeArtistItem>,
    playback: PlaybackUiState,
    swipeUpMiniPlayerEnabled: Boolean = true,
    isOfflineMode: Boolean,
    playlists: List<HybridPlaylist> = emptyList(),
    statusMessage: String? = null,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit = { onQueryChange(it) },
    onDismissSuggestions: () -> Unit = {},
    onRetrySuggestions: () -> Unit = {},
    onRetrySearch: () -> Unit = {},
    onSelectFilter: (SearchSourceFilter) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onOpenRemotePlaylist: (MoodPlaylistItem) -> Unit,
    onOpenLocalPlaylist: (HybridPlaylist) -> Unit,
    onOpenArtist: (SearchArtistResult) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSkipPrevious: () -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit = {},
    onAddTrackToPlaylist: (HybridPlaylist, Track) -> Unit = { _, _ -> },
    onCreateHybridPlaylist: (name: String, description: String, tracks: List<Track>) -> Unit = { _, _, _ -> },
    onDownloadOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onNotifyMessage: (String) -> Unit = {},
    onClearStatusMessage: () -> Unit = {},
    onBack: () -> Unit,
    podcastSearchState: com.example.ui.podcasts.PodcastsSearchUiState = com.example.ui.podcasts.PodcastsSearchUiState(),
    podcastProgressByEpisodeId: Map<String, com.example.domain.model.PodcastEpisodeProgress> = emptyMap(),
    onSearchPodcasts: (String, Boolean) -> Unit = { _, _ -> },
    onOpenPodcastShow: (com.example.domain.model.PodcastShow) -> Unit = {},
    onPlayPodcastEpisode: (com.example.domain.model.PodcastEpisode, List<com.example.domain.model.PodcastEpisode>) -> Unit = { _, _ -> },
    nocheVerdeExtras: NocheVerdeSearchExtras? = null,
    modifier: Modifier = Modifier
) {
    val isNocheVerde = LocalZuneSkin.current == ZuneSkin.NOCHE_VERDE && nocheVerdeExtras != null
    val zuneColors = ZuneTheme.colors
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var pendingTrackForPlaylist by remember { mutableStateOf<Track?>(null) }
    var showCreatePlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var searchFieldValue by remember {
        mutableStateOf(TextFieldValue(text = query, selection = TextRange(query.length)))
    }

    LaunchedEffect(query) {
        if (query != searchFieldValue.text) {
            searchFieldValue = TextFieldValue(
                text = query,
                selection = TextRange(query.length)
            )
        }
    }

    val voicePrompt = stringResource(R.string.search_voice_prompt)
    val voiceUnavailableMessage = stringResource(R.string.search_voice_unavailable)
    val voiceNoMatchMessage = stringResource(R.string.search_voice_no_match)

    val voiceSearchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spokenText = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spokenText.isNullOrEmpty()) {
                keyboardController?.hide()
                onSubmitSearch(spokenText)
            } else {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(voiceNoMatchMessage)
                }
            }
        }
    }

    val launchVoiceSearch: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
        }
        try {
            keyboardController?.hide()
            voiceSearchLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar(voiceUnavailableMessage)
            }
        }
    }

    val activeTrackId = playback.currentTrack?.id
    val isPlaying = playback.isPlaying
    val playWhenReady = playback.playWhenReady
    val totalPlaylistMatches = localPlaylistResults.size + remotePlaylistResults.size
    val visibleTextSuggestions = remember(textSuggestions) { textSuggestions.take(5) }
    val hasUnsubmittedQuery = query.trim().isNotEmpty() && query.trim() != lastSubmittedQuery.trim()
    val isSuggestionsCardVisible = query.isNotBlank() &&
        isShowingSuggestions &&
        !isOfflineMode &&
        (visibleTextSuggestions.isNotEmpty() || hasSuggestionsError)

    BackHandler(enabled = isSuggestionsCardVisible) {
        onDismissSuggestions()
    }

    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onClearStatusMessage()
    }

    LaunchedEffect(isOfflineMode) {
        if (isOfflineMode && (selectedFilter == SearchSourceFilter.SONGS || selectedFilter == SearchSourceFilter.PODCASTS)) {
            onSelectFilter(SearchSourceFilter.LOCAL)
        }
    }

    LaunchedEffect(selectedFilter, lastSubmittedQuery, isOfflineMode) {
        if (!isOfflineMode && selectedFilter == SearchSourceFilter.PODCASTS && lastSubmittedQuery.isNotBlank()) {
            onSearchPodcasts(lastSubmittedQuery, false)
        }
    }

    LaunchedEffect(Unit) {
        if (query.isBlank() && !isNocheVerde) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("search_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            ZuneAdaptiveBottomBar(
                track = playback.currentTrack,
                playback = playback,
                swipeUpEnabled = swipeUpMiniPlayerEnabled,
                onOpenNowPlaying = onOpenNowPlaying,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .statusBarsPadding()
            ) {
                // Encabezado + barra de búsqueda (siempre visibles)
                if (isNocheVerde && nocheVerdeExtras != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = if (isSuggestionsCardVisible) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onDismissSuggestions
                                )
                            } else {
                                Modifier
                            }
                        ) {
                            NocheVerdeSearchHeader(
                                userName = nocheVerdeExtras.userName,
                                userEmail = nocheVerdeExtras.userEmail,
                                userAvatarUrl = nocheVerdeExtras.userAvatarUrl,
                                onAvatarClick = nocheVerdeExtras.onOpenSettings
                            )
                        }

                        NocheVerdeWhiteSearchBar(
                            value = searchFieldValue,
                            onValueChange = { nextValue ->
                                searchFieldValue = nextValue
                                onQueryChange(nextValue.text)
                            },
                            onClearClick = {
                                searchFieldValue = TextFieldValue("")
                                onQueryChange("")
                            },
                            onSearchSubmit = {
                                keyboardController?.hide()
                                onSubmitSearch(searchFieldValue.text)
                            },
                            onVoiceSearchClick = {
                                if (isSuggestionsCardVisible) onDismissSuggestions()
                                launchVoiceSearch()
                            },
                            focusRequester = focusRequester,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isSuggestionsCardVisible) {
                                        Modifier.clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = onDismissSuggestions
                                        )
                                    } else {
                                        Modifier
                                    }
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = {
                                        if (isSuggestionsCardVisible) {
                                            onDismissSuggestions()
                                        } else {
                                            onBack()
                                        }
                                    })
                                    .testTag("search_back_button"),
                                shape = CircleShape,
                                color = if (zuneColors.isDark) {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                } else {
                                    Color(0xFFF3F3F6)
                                }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = stringResource(R.string.content_desc_back),
                                        tint = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }

                            Text(
                                text = stringResource(R.string.search_screen_title),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 29.sp,
                                letterSpacing = (-0.5).sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }

                        ZuneGradientSearchBar(
                            value = searchFieldValue,
                            onValueChange = { nextValue ->
                                searchFieldValue = nextValue
                                onQueryChange(nextValue.text)
                            },
                            onClearClick = {
                                searchFieldValue = TextFieldValue("")
                                onQueryChange("")
                            },
                            onSearchSubmit = {
                                keyboardController?.hide()
                                onSubmitSearch(searchFieldValue.text)
                            },
                            onVoiceSearchClick = {
                                if (isSuggestionsCardVisible) onDismissSuggestions()
                                launchVoiceSearch()
                            },
                            focusRequester = focusRequester
                        )
                    }
                }

                // Contenedor inferior: pestañas y contenido SIEMPRE visibles; tarjeta flotante superpuesta encima.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        val showResultTabs = !isNocheVerde || query.isNotBlank() || selectedFilter == SearchSourceFilter.PODCASTS
                        if (showResultTabs) {
                            Spacer(modifier = Modifier.height(16.dp))

                            // Categorías funcionales: Canciones | Playlists | Artistas | Podcasts (online) | Local
                            SearchCategoryChipBar(
                                selectedFilter = selectedFilter,
                                hasActiveQuery = query.isNotBlank(),
                                songsCount = songResults.size,
                                playlistsCount = totalPlaylistMatches,
                                artistsCount = artistResults.size,
                                podcastsCount = podcastSearchState.shows.size + podcastSearchState.episodes.size,
                                localCount = localTrackResults.size,
                                isOfflineMode = isOfflineMode,
                                onSelectFilter = { nextFilter ->
                                    keyboardController?.hide()
                                    onSelectFilter(nextFilter)
                                    if (nextFilter == SearchSourceFilter.PODCASTS && !isOfflineMode) {
                                        val effectiveQ = query.trim().ifBlank { lastSubmittedQuery.trim() }
                                        if (effectiveQ.isNotEmpty()) {
                                            onSearchPodcasts(effectiveQ, false)
                                        }
                                    }
                                }
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            HorizontalDivider(
                                modifier = Modifier.fillMaxWidth(),
                                thickness = 0.75.dp,
                                color = zuneColors.hairlineDivider.copy(alpha = if (zuneColors.isDark) 0.75f else 0.65f)
                            )
                        }

                        val showQuickChipsBehindCard = selectedFilter != SearchSourceFilter.PODCASTS && (
                            query.isBlank() || (
                                (isShowingSuggestions || hasUnsubmittedQuery) &&
                                    !isSearching &&
                                    !hasSearchError &&
                                    songResults.isEmpty() &&
                                    remotePlaylistResults.isEmpty() &&
                                    artistResults.isEmpty() &&
                                    localTrackResults.isEmpty()
                                )
                            )
                        if (showQuickChipsBehindCard) {
                            if (isNocheVerde && nocheVerdeExtras != null) {
                                NocheVerdeSearchBrowseContent(
                                    extras = nocheVerdeExtras,
                                    isOfflineMode = isOfflineMode,
                                    onFocusSearchBar = {
                                        runCatching { focusRequester.requestFocus() }
                                        keyboardController?.show()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                )
                            } else {
                                SearchEmptySuggestionsPane(
                                    quickSuggestions = quickSuggestions,
                                    isOfflineMode = isOfflineMode,
                                    selectedFilter = selectedFilter,
                                    onSelectSuggestion = { term ->
                                        keyboardController?.hide()
                                        onSubmitSearch(term)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                )
                            }
                        } else {
                            val resultsQuery = if (hasUnsubmittedQuery && lastSubmittedQuery.isNotBlank()) {
                                lastSubmittedQuery
                            } else {
                                query
                            }
                            when (selectedFilter) {
                                SearchSourceFilter.SONGS -> {
                                    SearchSongsTabContent(
                                        query = resultsQuery,
                                        isSearching = isSearching,
                                        hasSearchError = hasSearchError,
                                        isOfflineMode = isOfflineMode,
                                        songResults = songResults,
                                        localTrackResults = localTrackResults,
                                        activeTrackId = activeTrackId,
                                        isPlaying = isPlaying,
                                        playWhenReady = playWhenReady,
                                        onPlayTrack = { track, queue ->
                                            keyboardController?.hide()
                                            onPlayTrack(track, queue)
                                        },
                                        onEnqueueTrack = onEnqueueTrack,
                                        onAddToPlaylist = { pendingTrackForPlaylist = it },
                                        onDownloadOffline = onDownloadOffline,
                                        onToggleFavorite = onToggleFavorite,
                                        onSwitchToLocal = { onSelectFilter(SearchSourceFilter.LOCAL) },
                                        onRetrySearch = onRetrySearch,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                    )
                                }

                                SearchSourceFilter.PLAYLISTS -> {
                                    SearchPlaylistsTabContent(
                                        query = resultsQuery,
                                        isSearching = isSearching || isLoadingSecondary,
                                        hasSearchError = hasSearchError,
                                        localPlaylists = localPlaylistResults,
                                        remotePlaylists = remotePlaylistResults,
                                        onOpenLocalPlaylist = { playlist ->
                                            keyboardController?.hide()
                                            onOpenLocalPlaylist(playlist)
                                        },
                                        onPlayLocalPlaylist = { playlist ->
                                            keyboardController?.hide()
                                            playlist.tracks.firstOrNull()?.let { lead ->
                                                onPlayTrack(lead, playlist.tracks)
                                            }
                                        },
                                        onOpenRemotePlaylist = { playlist ->
                                            keyboardController?.hide()
                                            onOpenRemotePlaylist(playlist)
                                        },
                                        onRetrySearch = onRetrySearch,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                    )
                                }

                                SearchSourceFilter.ARTISTS -> {
                                    SearchArtistsTabContent(
                                        query = resultsQuery,
                                        isSearching = isSearching || isLoadingSecondary,
                                        hasSearchError = hasSearchError,
                                        artists = artistResults,
                                        onOpenArtist = { artist ->
                                            keyboardController?.hide()
                                            onOpenArtist(artist)
                                        },
                                        onRetrySearch = onRetrySearch,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                    )
                                }

                                SearchSourceFilter.PODCASTS -> {
                                    com.example.ui.podcasts.SearchPodcastsTabContent(
                                        query = query.trim().ifBlank { resultsQuery },
                                        state = podcastSearchState,
                                        progressByEpisodeId = podcastProgressByEpisodeId,
                                        activeTrackId = activeTrackId,
                                        isPlaying = isPlaying,
                                        onOpenShow = { show ->
                                            keyboardController?.hide()
                                            onOpenPodcastShow(show)
                                        },
                                        onPlayEpisode = { episode, queue ->
                                            keyboardController?.hide()
                                            onPlayPodcastEpisode(episode, queue)
                                        },
                                        onRetry = {
                                            val retryQ = query.trim().ifBlank { resultsQuery }
                                            if (retryQ.isNotEmpty()) onSearchPodcasts(retryQ, true)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                    )
                                }

                                SearchSourceFilter.LOCAL -> {
                                    SearchLocalTabContent(
                                        query = resultsQuery,
                                        localTracks = localTrackResults,
                                        activeTrackId = activeTrackId,
                                        isPlaying = isPlaying,
                                        onPlayTrack = { track, queue ->
                                            keyboardController?.hide()
                                            onPlayTrack(track, queue)
                                        },
                                        onEnqueueTrack = onEnqueueTrack,
                                        onAddToPlaylist = { pendingTrackForPlaylist = it },
                                        onToggleFavorite = onToggleFavorite,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // Captura toques fuera de la tarjeta flotante para cerrarla sin alterar el contenido.
                    if (isSuggestionsCardVisible) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onDismissSuggestions
                                )
                                .testTag("search_suggestions_scrim")
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = isSuggestionsCardVisible,
                        enter = fadeIn(tween(150)) + expandVertically(tween(180), expandFrom = Alignment.Top),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(150), shrinkTowards = Alignment.Top),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 8.dp)
                    ) {
                        FloatingSearchSuggestionsCard(
                            textSuggestions = visibleTextSuggestions,
                            hasError = hasSuggestionsError,
                            onSelectSuggestion = { suggestion ->
                                keyboardController?.hide()
                                onSubmitSearch(suggestion)
                            },
                            onCompleteSuggestion = { suggestion ->
                                searchFieldValue = TextFieldValue(
                                    text = suggestion,
                                    selection = TextRange(suggestion.length)
                                )
                                onQueryChange(suggestion)
                                runCatching { focusRequester.requestFocus() }
                            },
                            onRetry = onRetrySuggestions
                        )
                    }
                }
            }
        }
    }

    if (showCreatePlaylistSheet) {
        CreateHybridPlaylistSheet(
            availableTracks = (songResults + localTrackResults).distinctBy { it.id },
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
private fun ZuneGradientSearchBar(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onClearClick: () -> Unit,
    onSearchSubmit: () -> Unit,
    onVoiceSearchClick: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val zuneBorderGradient = remember {
        Brush.horizontalGradient(
            listOf(ZunePalette.Magenta, ZunePalette.Coral, ZunePalette.Orange)
        )
    }
    val containerColor = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> MaterialTheme.colorScheme.background
        ZuneThemeMode.SLATE -> MaterialTheme.colorScheme.surfaceContainerLow
        ZuneThemeMode.AMOLED -> Color(0xFF0E0E12)
    }
    val micCircleBg = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color(0xFF141418)
        ZuneThemeMode.SLATE -> Color(0xFF1E2029)
        ZuneThemeMode.AMOLED -> Color(0xFF16161C)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(CircleShape)
            .background(containerColor)
            .border(width = 1.8.dp, brush = zuneBorderGradient, shape = CircleShape)
            .padding(start = 18.dp, end = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(21.dp)
        )

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.text.isEmpty()) {
                Text(
                    text = stringResource(R.string.search_input_placeholder),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 15.sp,
                    color = zuneColors.mutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onBackground
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("search_screen_input")
            )
        }

        if (value.text.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onClearClick)
                    .testTag("search_clear_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.content_desc_clear_search),
                    tint = zuneColors.mutedMeta,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Botón circular de búsqueda por voz con borde degradado Zune
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(micCircleBg)
                .border(width = 1.5.dp, brush = zuneBorderGradient, shape = CircleShape)
                .clickable(role = Role.Button, onClick = onVoiceSearchClick)
                .testTag("search_voice_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = stringResource(R.string.content_desc_voice_search),
                tint = zuneColors.accentMagenta,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private data class QuickSuggestionChipItem(
    val label: String,
    val avatarUrl: String?
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchEmptySuggestionsPane(
    quickSuggestions: List<HomeArtistItem>,
    isOfflineMode: Boolean,
    selectedFilter: SearchSourceFilter,
    onSelectSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val isDark = zuneColors.isDark

    val suggestionItems = remember(quickSuggestions, isOfflineMode) {
        val fromLibrary = quickSuggestions
            .filter { it.name.isNotBlank() }
            .map { artist ->
                val rawUrl = artist.avatarUrl?.trim().takeUnless { it.isNullOrBlank() }
                val safeAvatar = if (isOfflineMode && rawUrl != null && rawUrl.startsWith("http", ignoreCase = true)) {
                    null
                } else {
                    rawUrl
                }
                QuickSuggestionChipItem(label = artist.name.trim(), avatarUrl = safeAvatar)
            }
        val fallbackTerms = if (isOfflineMode) {
            emptyList()
        } else {
            listOf("Clubz", "Porter", "Lo-Fi", "Synthwave")
                .map { QuickSuggestionChipItem(label = it, avatarUrl = null) }
        }
        (fromLibrary + fallbackTerms)
            .distinctBy { it.label.lowercase() }
            .take(8)
    }

    val countLabel = if (suggestionItems.size == 1) {
        stringResource(R.string.search_suggestions_count_one)
    } else {
        stringResource(R.string.search_suggestions_count_many, suggestionItems.size)
    }

    val chipBackground = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        Color(0xFFF6F6F9)
    }
    val chipBorder = if (isDark) {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    } else {
        Color(0xFFECEBEF)
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.search_recent_suggestions),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 21.sp,
                letterSpacing = (-0.4).sp,
                color = MaterialTheme.colorScheme.onBackground
            )

            if (suggestionItems.isNotEmpty()) {
                Text(
                    text = countLabel,
                    fontFamily = ZuneMonoFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    color = zuneColors.mutedMeta,
                    modifier = Modifier.testTag("search_suggestions_count")
                )
            }
        }

        if (suggestionItems.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                suggestionItems.forEach { item ->
                    val hasAvatar = !item.avatarUrl.isNullOrBlank()
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = { onSelectSuggestion(item.label) })
                            .testTag("search_suggestion_${item.label}"),
                        shape = CircleShape,
                        color = chipBackground,
                        border = BorderStroke(1.dp, chipBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = if (hasAvatar) 7.dp else 16.dp,
                                end = 16.dp,
                                top = if (hasAvatar) 6.dp else 10.dp,
                                bottom = if (hasAvatar) 6.dp else 10.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            if (hasAvatar) {
                                AsyncImage(
                                    model = rememberZuneImageRequest(
                                        data = item.avatarUrl,
                                        width = 30.dp
                                    ),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                )
                            }
                            Text(
                                text = item.label,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.5.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (isOfflineMode && selectedFilter != SearchSourceFilter.LOCAL) {
            Text(
                text = stringResource(R.string.search_offline_notice),
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                color = zuneColors.mutedMeta
            )
        } else if (suggestionItems.isEmpty()) {
            Text(
                text = stringResource(R.string.search_empty_prompt),
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                color = zuneColors.mutedMeta
            )
        }
    }
}

@Composable
private fun FloatingSearchSuggestionsCard(
    textSuggestions: List<String>,
    hasError: Boolean,
    onSelectSuggestion: (String) -> Unit,
    onCompleteSuggestion: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val cardColor = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color.White
        ZuneThemeMode.SLATE -> MaterialTheme.colorScheme.surfaceContainerHigh
        ZuneThemeMode.AMOLED -> Color(0xFF121216)
    }
    val cardBorder = BorderStroke(
        width = 0.85.dp,
        color = zuneColors.hairlineDivider.copy(alpha = if (zuneColors.isDark) 0.9f else 0.75f)
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("search_floating_suggestions_card"),
        shape = RoundedCornerShape(22.dp),
        color = cardColor,
        tonalElevation = 4.dp,
        shadowElevation = 10.dp,
        border = cardBorder
    ) {
        if (hasError && textSuggestions.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.search_suggestions_error),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 13.5.sp,
                    color = zuneColors.mutedMeta,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                )
                Surface(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onRetry)
                        .testTag("search_suggestions_retry_button"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.search_retry),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color.White
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                textSuggestions.take(5).forEachIndexed { index, suggestion ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClick = { onSelectSuggestion(suggestion) })
                            .padding(start = 16.dp, end = 4.dp)
                            .testTag("search_suggestion_item_$index"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = zuneColors.mutedMeta,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = suggestion,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.5.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onCompleteSuggestion(suggestion) },
                            modifier = Modifier.testTag("search_suggestion_complete_$index")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NorthWest,
                                contentDescription = stringResource(R.string.content_desc_autocomplete_suggestion),
                                tint = zuneColors.mutedMeta,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSongsTabContent(
    query: String,
    isSearching: Boolean,
    hasSearchError: Boolean = false,
    isOfflineMode: Boolean,
    songResults: List<Track>,
    localTrackResults: List<Track> = emptyList(),
    activeTrackId: String?,
    isPlaying: Boolean,
    playWhenReady: Boolean = isPlaying,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownloadOffline: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSwitchToLocal: () -> Unit,
    onRetrySearch: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    when {
        isOfflineMode -> {
            Column(
                modifier = modifier.padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.search_offline_notice),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center,
                    color = zuneColors.mutedMeta
                )
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onSwitchToLocal)
                        .testTag("search_jump_to_local_button"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = stringResource(R.string.search_view_local_results),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                    )
                }
            }
        }

        isSearching && songResults.isEmpty() && localTrackResults.isEmpty() -> {
            SearchCategoryLoadingIndicator(modifier)
        }

        songResults.isEmpty() && localTrackResults.isEmpty() -> {
            SearchCategoryEmptyMessage(
                message = if (hasSearchError) {
                    stringResource(R.string.search_empty_failed)
                } else {
                    stringResource(R.string.search_no_results, query.trim())
                },
                onRetry = if (hasSearchError) onRetrySearch else null,
                modifier = modifier
            )
        }

        else -> {
            val topResult = songResults.firstOrNull()
            val secondaryResults = remember(songResults) {
                if (songResults.size > 1) songResults.drop(1) else emptyList()
            }
            val keyedSecondaryResults = remember(secondaryResults) {
                secondaryResults.withOccurrenceKeys("song") { it.id }
            }
            val keyedLocalResults = remember(localTrackResults) {
                localTrackResults.withOccurrenceKeys("song_local_sec") { it.id }
            }

            Column(modifier = modifier) {
                if (songResults.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.search_results_count, songResults.size),
                        fontFamily = ZuneMonoFontFamily,
                        fontSize = 12.sp,
                        color = zuneColors.mutedMeta,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (songResults.isEmpty() && isSearching) {
                        item(key = "ytm_songs_loading", contentType = "loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    strokeWidth = 2.4.dp,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    } else if (songResults.isEmpty() && hasSearchError) {
                        item(key = "ytm_songs_retry", contentType = "retry_banner") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.search_empty_failed),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontSize = 14.sp,
                                    color = zuneColors.mutedMeta
                                )
                                Surface(
                                    modifier = Modifier
                                        .height(48.dp)
                                        .clip(CircleShape)
                                        .clickable(onClick = onRetrySearch)
                                        .testTag("search_retry_button"),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 22.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = stringResource(R.string.search_retry),
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp,
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (topResult != null) {
                        item(key = "top_result_${topResult.id}", contentType = "search_top_result") {
                            val isTopCurrent = topResult.id == activeTrackId
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.search_top_result).uppercase(),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    letterSpacing = 0.9.sp,
                                    color = zuneColors.mutedMeta,
                                    modifier = Modifier.padding(horizontal = 2.dp)
                                )

                                TopSearchResultCard(
                                    track = topResult,
                                    isActive = isTopCurrent,
                                    isPlaying = isTopCurrent && isPlaying,
                                    playWhenReady = isTopCurrent && playWhenReady,
                                    onPlay = { onPlayTrack(topResult, songResults) },
                                    onEnqueue = { onEnqueueTrack(topResult) },
                                    onAddToPlaylist = { onAddToPlaylist(topResult) },
                                    onDownloadOffline = if (topResult.isRemote) {
                                        { onDownloadOffline(topResult) }
                                    } else null,
                                    onToggleFavorite = { onToggleFavorite(topResult.id) }
                                )
                            }
                        }
                    }

                    if (secondaryResults.isNotEmpty()) {
                        item(key = "section_more_songs", contentType = "section_header") {
                            SearchSectionLabel(
                                text = stringResource(R.string.search_more_songs),
                                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 2.dp)
                            )
                        }
                    }

                    itemsIndexed(
                        items = keyedSecondaryResults,
                        key = { _, entry -> entry.key },
                        contentType = { _, _ -> "search_song_row" }
                    ) { index, entry ->
                        val track = entry.item
                        val isCurrent = track.id == activeTrackId
                        SearchResultRow(
                            track = track,
                            index = index + 1,
                            isActive = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            onPlay = { onPlayTrack(track, songResults) },
                            onEnqueue = { onEnqueueTrack(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onDownloadOffline = if (track.isRemote) {
                                { onDownloadOffline(track) }
                            } else null,
                            onToggleFavorite = { onToggleFavorite(track.id) }
                        )
                    }

                    // Resultados locales en sección aparte, nunca como Resultado principal.
                    if (localTrackResults.isNotEmpty()) {
                        item(key = "section_local_matches", contentType = "section_header") {
                            SearchSectionLabel(
                                text = stringResource(R.string.search_section_local_results),
                                modifier = Modifier.padding(
                                    start = 6.dp,
                                    end = 6.dp,
                                    top = if (songResults.isNotEmpty()) 14.dp else 4.dp,
                                    bottom = 2.dp
                                )
                            )
                        }
                        itemsIndexed(
                            items = keyedLocalResults,
                            key = { _, entry -> entry.key },
                            contentType = { _, _ -> "search_local_track_row" }
                        ) { index, entry ->
                            val track = entry.item
                            val isCurrent = track.id == activeTrackId
                            SearchResultRow(
                                track = track,
                                index = index,
                                isActive = isCurrent,
                                isPlaying = isCurrent && isPlaying,
                                onPlay = { onPlayTrack(track, localTrackResults) },
                                onEnqueue = { onEnqueueTrack(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onDownloadOffline = null,
                                onToggleFavorite = { onToggleFavorite(track.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchPlaylistsTabContent(
    query: String,
    isSearching: Boolean,
    hasSearchError: Boolean = false,
    localPlaylists: List<HybridPlaylist>,
    remotePlaylists: List<MoodPlaylistItem>,
    onOpenLocalPlaylist: (HybridPlaylist) -> Unit,
    onPlayLocalPlaylist: (HybridPlaylist) -> Unit,
    onOpenRemotePlaylist: (MoodPlaylistItem) -> Unit,
    onRetrySearch: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    when {
        isSearching && localPlaylists.isEmpty() && remotePlaylists.isEmpty() -> {
            SearchCategoryLoadingIndicator(modifier)
        }

        localPlaylists.isEmpty() && remotePlaylists.isEmpty() -> {
            SearchCategoryEmptyMessage(
                message = if (hasSearchError) {
                    stringResource(R.string.search_empty_failed)
                } else {
                    stringResource(R.string.search_no_playlists, query.trim())
                },
                onRetry = if (hasSearchError) onRetrySearch else null,
                modifier = modifier
            )
        }

        else -> {
            val keyedRemotePlaylists = remember(remotePlaylists) {
                remotePlaylists.withOccurrenceKeys("remote_pl") { it.browseId }
            }
            LazyColumn(
                modifier = modifier,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (localPlaylists.isNotEmpty()) {
                    item(key = "section_saved_playlists", contentType = "section_header") {
                        SearchSectionLabel(
                            text = stringResource(R.string.search_section_saved_playlists),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                    itemsIndexed(
                        items = localPlaylists,
                        key = { _, playlist -> "local_pl_${playlist.id}" },
                        contentType = { _, _ -> "search_local_playlist_row" }
                    ) { index, playlist ->
                        SearchLocalPlaylistRow(
                            playlist = playlist,
                            index = index,
                            onOpen = { onOpenLocalPlaylist(playlist) },
                            onPlay = { onPlayLocalPlaylist(playlist) }
                        )
                    }
                }

                if (remotePlaylists.isNotEmpty()) {
                    item(key = "section_ytm_playlists", contentType = "section_header") {
                        SearchSectionLabel(
                            text = stringResource(R.string.search_section_ytm_playlists),
                            modifier = Modifier.padding(
                                start = 4.dp,
                                end = 4.dp,
                                top = if (localPlaylists.isNotEmpty()) 12.dp else 4.dp,
                                bottom = 2.dp
                            )
                        )
                    }
                    itemsIndexed(
                        items = keyedRemotePlaylists,
                        key = { _, entry -> entry.key },
                        contentType = { _, _ -> "search_remote_playlist_row" }
                    ) { index, entry ->
                        val playlist = entry.item
                        SearchRemotePlaylistRow(
                            playlist = playlist,
                            index = index,
                            onClick = { onOpenRemotePlaylist(playlist) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchArtistsTabContent(
    query: String,
    isSearching: Boolean,
    hasSearchError: Boolean = false,
    artists: List<SearchArtistResult>,
    onOpenArtist: (SearchArtistResult) -> Unit,
    onRetrySearch: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    when {
        isSearching && artists.isEmpty() -> {
            SearchCategoryLoadingIndicator(modifier)
        }

        artists.isEmpty() -> {
            SearchCategoryEmptyMessage(
                message = if (hasSearchError) {
                    stringResource(R.string.search_empty_failed)
                } else {
                    stringResource(R.string.search_no_artists, query.trim())
                },
                onRetry = if (hasSearchError) onRetrySearch else null,
                modifier = modifier
            )
        }

        else -> {
            val keyedArtists = remember(artists) {
                artists.withOccurrenceKeys("artist") { it.browseId }
            }
            LazyColumn(
                modifier = modifier,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "section_official_artists", contentType = "section_header") {
                    SearchSectionLabel(
                        text = stringResource(R.string.search_section_artists),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                itemsIndexed(
                    items = keyedArtists,
                    key = { _, entry -> entry.key },
                    contentType = { _, _ -> "search_artist_row" }
                ) { index, entry ->
                    val artist = entry.item
                    SearchArtistRow(
                        artist = artist,
                        index = index,
                        onClick = { onOpenArtist(artist) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchLocalTabContent(
    query: String,
    localTracks: List<Track>,
    activeTrackId: String?,
    isPlaying: Boolean,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    if (localTracks.isEmpty()) {
        SearchCategoryEmptyMessage(
            message = stringResource(R.string.search_no_local_results, query.trim()),
            modifier = modifier
        )
        return
    }

    val keyedLocalTracks = remember(localTracks) {
        localTracks.withOccurrenceKeys("local") { it.id }
    }

    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.search_local_results_count, localTracks.size),
            fontFamily = ZuneMonoFontFamily,
            fontSize = 12.sp,
            color = zuneColors.mutedMeta,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(
                items = keyedLocalTracks,
                key = { _, entry -> entry.key },
                contentType = { _, _ -> "search_local_track_row" }
            ) { index, entry ->
                val track = entry.item
                val isCurrent = track.id == activeTrackId
                SearchResultRow(
                    track = track,
                    index = index,
                    isActive = isCurrent,
                    isPlaying = isCurrent && isPlaying,
                    onPlay = { onPlayTrack(track, localTracks) },
                    onEnqueue = { onEnqueueTrack(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onDownloadOffline = null,
                    onToggleFavorite = { onToggleFavorite(track.id) }
                )
            }
        }
    }
}

@Composable
private fun SearchSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text.uppercase(),
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.5.sp,
        letterSpacing = 0.9.sp,
        color = ZuneTheme.colors.mutedMeta,
        modifier = modifier
    )
}

@Composable
private fun SearchCategoryLoadingIndicator(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 2.6.dp
        )
    }
}

@Composable
private fun SearchCategoryEmptyMessage(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            fontFamily = ZuneBodyFontFamily,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            color = ZuneTheme.colors.mutedMeta
        )
        if (onRetry != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Surface(
                modifier = Modifier
                    .height(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRetry)
                    .testTag("search_retry_button"),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.search_retry),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = Color.White
                    )
                }
            }
        }
    }
}
