package com.example.ui.skins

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.example.R
import com.example.data.remote.catalog.CatalogIds
import com.example.data.repository.MoodMoment
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.theme.ZuneBodyFontFamily
import java.util.Locale

private val NocheVerdeSearchAvatarAmber = Color(0xFF5E4312)
private val NocheVerdeSearchBarText = Color(0xFF121212)
private val NocheVerdeSearchBarHint = Color(0xFF535353)

private val NocheVerdeCategoryPalette = listOf(
    Color(0xFFD81159),
    Color(0xFF006450),
    Color(0xFF3D6A80),
    Color(0xFF7B1FA2),
    Color(0xFF6A548A),
    Color(0xFF557208),
    Color(0xFF8D1B3D),
    Color(0xFF146B53),
    Color(0xFF355E75),
    Color(0xFF6B5288)
)

/**
 * Datos reales y acciones adicionales para la pantalla Buscar del skin Noche Verde.
 * No introduce lógica de negocio nueva; solo expone categorías/momentos existentes.
 */
@Immutable
data class NocheVerdeSearchExtras(
    val userName: String = "",
    val userEmail: String = "",
    val userAvatarUrl: String = "",
    val moodMoments: List<MoodMoment> = emptyList(),
    val isLoadingMoods: Boolean = false,
    val moodsError: String? = null,
    val hasGlobalCharts: Boolean = false,
    val globalChartsArtworkUri: String? = null,
    val musicArtworkUri: String? = null,
    val hasLocalTracks: Boolean = false,
    val localArtworkUri: String? = null,
    val onOpenSettings: () -> Unit = {},
    val onOpenMoodCategory: (MoodMoment) -> Unit = {},
    val onOpenGlobalCharts: () -> Unit = {},
    val onOpenPodcastsTab: () -> Unit = {},
    val onOpenLocalLibrary: () -> Unit = {},
    val onRetryMoods: () -> Unit = {},
    val onEnsureMoodsLoaded: () -> Unit = {},
    val categoryCoverUrls: Map<String, String> = emptyMap(),
    val onRequestCategoryCover: (MoodMoment, Set<String>) -> Unit = { _, _ -> }
)

@Immutable
private data class NocheVerdeBrowseCardItem(
    val id: String,
    val title: String,
    val backgroundColor: Color,
    val artworkUri: String?,
    val fallbackIcon: ImageVector,
    val sourceMood: MoodMoment? = null,
    val onClick: () -> Unit
)

private fun normalizeNvCoverUrl(url: String?): String? {
    val clean = url?.trim().orEmpty()
    if (clean.isEmpty()) return null
    return clean.substringBefore('?').lowercase(Locale.ROOT)
}

private fun isGlobalHitsMood(mood: MoodMoment): Boolean {
    if (CatalogIds.isChartsMoodId(mood.browseId)) return true
    if (mood.id.equals("yt_mood_global_charts", ignoreCase = true)) return true
    val normalizedTitle = mood.title.trim().lowercase(Locale.ROOT)
        .replace('é', 'e')
    return normalizedTitle == "exitos globales"
}

@Composable
internal fun NocheVerdeSearchHeader(
    userName: String,
    userEmail: String,
    userAvatarUrl: String,
    onAvatarClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val openSettingsDesc = stringResource(R.string.skin_nv_open_settings)
    val initial = remember(userName, userEmail) {
        val candidate = userName.trim().ifBlank { userEmail.trim() }
        candidate.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString()
    }
    var imageFailed by remember(userAvatarUrl) { mutableStateOf(false) }
    val avatarRequest = rememberZuneImageRequest(
        data = userAvatarUrl.takeIf { it.isNotBlank() && !imageFailed },
        width = 32.dp,
        height = 32.dp
    )

    // start = 8.dp + (48 - 32)/2 = 16.dp exactos al borde visual del avatar
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = openSettingsDesc,
                    onClick = onAvatarClick
                )
                .semantics { contentDescription = openSettingsDesc }
                .testTag("noche_verde_search_avatar"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(NocheVerdeSearchAvatarAmber),
                contentAlignment = Alignment.Center
            ) {
                if (avatarRequest != null && !imageFailed) {
                    AsyncImage(
                        model = avatarRequest,
                        contentDescription = openSettingsDesc,
                        contentScale = ContentScale.Crop,
                        onState = { state ->
                            if (state is AsyncImagePainter.State.Error) imageFailed = true
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (!initial.isNullOrBlank()) {
                    Text(
                        text = initial,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        lineHeight = 14.sp,
                        color = Color.White
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.skin_nv_search_title),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            lineHeight = 30.sp,
            letterSpacing = (-0.4).sp,
            color = NocheVerdePalette.OnBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun NocheVerdeWhiteSearchBar(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onClearClick: () -> Unit,
    onSearchSubmit: () -> Unit,
    onVoiceSearchClick: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    val placeholder = stringResource(R.string.skin_nv_search_placeholder)
    val clearLabel = stringResource(R.string.skin_nv_search_clear)
    val voiceLabel = stringResource(R.string.skin_nv_search_voice)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
            .padding(start = 12.dp, end = 2.dp)
            .testTag("search_input_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = NocheVerdeSearchBarText,
            modifier = Modifier.size(24.dp)
        )

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.text.isEmpty()) {
                Text(
                    text = placeholder,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    color = NocheVerdeSearchBarHint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                cursorBrush = SolidColor(NocheVerdeSearchBarText),
                textStyle = TextStyle(
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    color = NocheVerdeSearchBarText
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .padding(vertical = 12.dp)
                    .testTag("search_input_field")
            )
        }

        if (value.text.isNotEmpty()) {
            IconButton(
                onClick = onClearClick,
                modifier = Modifier.testTag("search_clear_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = clearLabel,
                    tint = NocheVerdeSearchBarText,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        IconButton(
            onClick = onVoiceSearchClick,
            modifier = Modifier.testTag("search_voice_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = voiceLabel,
                tint = NocheVerdeSearchBarText,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
internal fun NocheVerdeSearchBrowseContent(
    extras: NocheVerdeSearchExtras,
    isOfflineMode: Boolean,
    onFocusSearchBar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val musicTitle = stringResource(R.string.skin_nv_search_card_music)
    val podcastsTitle = stringResource(R.string.skin_nv_search_card_podcasts)
    val globalHitsTitle = stringResource(R.string.skin_nv_search_card_global_hits)
    val localTitle = stringResource(R.string.skin_nv_search_card_local)

    val moreForYouTitle = stringResource(R.string.skin_nv_search_more_for_you)
    val genresFallbackTitle = stringResource(R.string.moments_section_genres_fallback)

    LaunchedEffect(isOfflineMode) {
        if (!isOfflineMode && extras.moodMoments.isEmpty() && !extras.isLoadingMoods && extras.moodsError.isNullOrBlank()) {
            extras.onEnsureMoodsLoaded()
        }
    }

    val chartMood = remember(extras.moodMoments) {
        extras.moodMoments.firstOrNull { isGlobalHitsMood(it) }
    }

    // Solo categorías que realmente existen en la app y en el modo actual
    val coreCards = remember(
        isOfflineMode,
        extras.hasGlobalCharts,
        chartMood,
        extras.globalChartsArtworkUri,
        extras.musicArtworkUri,
        extras.hasLocalTracks,
        extras.localArtworkUri,
        musicTitle,
        podcastsTitle,
        globalHitsTitle,
        localTitle
    ) {
        val seenCoverUrls = mutableSetOf<String>()
        fun claimUnique(candidate: String?): String? {
            val clean = candidate?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val norm = normalizeNvCoverUrl(clean) ?: return null
            return if (seenCoverUrls.add(norm)) clean else null
        }
        buildList {
            if (!isOfflineMode) {
                add(
                    NocheVerdeBrowseCardItem(
                        id = "nv_cat_music",
                        title = musicTitle,
                        backgroundColor = NocheVerdeCategoryPalette[0],
                        artworkUri = claimUnique(extras.musicArtworkUri),
                        fallbackIcon = Icons.Rounded.MusicNote,
                        onClick = onFocusSearchBar
                    )
                )
                add(
                    NocheVerdeBrowseCardItem(
                        id = "nv_cat_podcasts",
                        title = podcastsTitle,
                        backgroundColor = NocheVerdeCategoryPalette[1],
                        artworkUri = null,
                        fallbackIcon = Icons.Rounded.Podcasts,
                        onClick = extras.onOpenPodcastsTab
                    )
                )
                if (extras.hasGlobalCharts || chartMood != null) {
                    val globalArt = extras.globalChartsArtworkUri?.takeIf { it.isNotBlank() }
                        ?: chartMood?.primaryArtworkUri?.takeIf { it.isNotBlank() }
                    val openGlobalHits: () -> Unit = if (
                        chartMood != null &&
                        chartMood.browseId.isNotBlank() &&
                        !CatalogIds.isChartsMoodId(chartMood.browseId)
                    ) {
                        { extras.onOpenMoodCategory(chartMood) }
                    } else {
                        extras.onOpenGlobalCharts
                    }
                    add(
                        NocheVerdeBrowseCardItem(
                            id = "nv_cat_global_hits",
                            title = globalHitsTitle,
                            backgroundColor = NocheVerdeCategoryPalette[2],
                            artworkUri = claimUnique(globalArt),
                            fallbackIcon = Icons.Rounded.GraphicEq,
                            onClick = openGlobalHits
                        )
                    )
                }
            }
            if (extras.hasLocalTracks) {
                add(
                    NocheVerdeBrowseCardItem(
                        id = "nv_cat_local",
                        title = localTitle,
                        backgroundColor = NocheVerdeCategoryPalette[3],
                        artworkUri = claimUnique(extras.localArtworkUri),
                        fallbackIcon = Icons.Rounded.LibraryMusic,
                        onClick = extras.onOpenLocalLibrary
                    )
                )
            }
        }
    }

    val reservedCoreUrls = remember(coreCards) {
        coreCards.mapNotNull { it.artworkUri?.takeIf { uri -> uri.isNotBlank() } }.toSet()
    }

    val momentSections = remember(
        isOfflineMode,
        extras.moodMoments,
        extras.categoryCoverUrls,
        reservedCoreUrls,
        coreCards.size,
        chartMood
    ) {
        if (isOfflineMode) {
            emptyList()
        } else {
            val usedUrls = reservedCoreUrls.mapNotNull { normalizeNvCoverUrl(it) }.toMutableSet()
            var globalIndex = 0
            val grouped = LinkedHashMap<String, MutableList<NocheVerdeBrowseCardItem>>()
            extras.moodMoments
                .filter { mood ->
                    mood.title.isNotBlank() &&
                        (chartMood == null || mood.id != chartMood.id) &&
                        !isGlobalHitsMood(mood)
                }
                .distinctBy { mood ->
                    mood.id.ifBlank { "${mood.browseId}_${mood.params}_${mood.title.lowercase(Locale.ROOT)}" }
                }
                .forEach { mood ->
                    val colorIndex = (globalIndex + coreCards.size) % NocheVerdeCategoryPalette.size
                    globalIndex++
                    val resolvedBg = if (mood.stripeColorArgb != null && mood.stripeColorArgb != 0L) {
                        Color(mood.stripeColorArgb.toInt()).copy(alpha = 1f)
                    } else {
                        NocheVerdeCategoryPalette[colorIndex]
                    }
                    val candidateCover = mood.primaryArtworkUri?.takeIf { it.isNotBlank() }
                        ?: mood.secondaryArtworkUri?.takeIf { it.isNotBlank() }
                        ?: extras.categoryCoverUrls[mood.id]?.takeIf { it.isNotBlank() }
                    val uniqueCover = candidateCover?.takeIf { url ->
                        val norm = normalizeNvCoverUrl(url)
                        norm != null && usedUrls.add(norm)
                    }
                    val card = NocheVerdeBrowseCardItem(
                        id = "nv_mood_${mood.id}",
                        title = mood.title,
                        backgroundColor = resolvedBg,
                        artworkUri = uniqueCover,
                        fallbackIcon = Icons.Rounded.MusicNote,
                        sourceMood = mood,
                        onClick = { extras.onOpenMoodCategory(mood) }
                    )
                    grouped.getOrPut(mood.sectionTitle.trim()) { mutableListOf() }.add(card)
                }
            grouped.entries.map { it.key to it.value }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("noche_verde_search_browse"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (coreCards.isNotEmpty()) {
            item(key = "nv_search_core_grid") {
                NocheVerdeCategoryGrid(
                    cards = coreCards,
                    reservedUrls = reservedCoreUrls,
                    isOfflineMode = isOfflineMode,
                    onRequestCategoryCover = extras.onRequestCategoryCover
                )
            }
        }

        if (momentSections.isNotEmpty()) {
            momentSections.forEachIndexed { sectionIndex, (rawSectionTitle, sectionCards) ->
                val heading = rawSectionTitle.ifBlank {
                    if (sectionIndex == 0) moreForYouTitle else genresFallbackTitle
                }
                item(key = "nv_search_moments_header_${sectionIndex}_$rawSectionTitle") {
                    Text(
                        text = heading,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        lineHeight = 24.sp,
                        letterSpacing = (-0.2).sp,
                        color = NocheVerdePalette.OnBackground,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                val sectionRows = sectionCards.chunked(2)
                itemsIndexed(
                    items = sectionRows,
                    key = { rowIndex, row -> "nv_mood_row_${sectionIndex}_${rowIndex}_${row.first().id}" },
                    contentType = { _, _ -> "nv_mood_row" }
                ) { _, rowCards ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowCards.forEach { card ->
                            NocheVerdeCategoryTile(
                                item = card,
                                reservedUrls = reservedCoreUrls,
                                isOfflineMode = isOfflineMode,
                                onRequestCategoryCover = extras.onRequestCategoryCover,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowCards.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        } else if (!isOfflineMode && extras.isLoadingMoods) {
            item(key = "nv_search_moods_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = NocheVerdePalette.Accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        } else if (!isOfflineMode && !extras.moodsError.isNullOrBlank()) {
            item(key = "nv_search_moods_error") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = extras.moodsError,
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 13.5.sp,
                        color = NocheVerdePalette.MutedMeta,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = extras.onRetryMoods,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NocheVerdePalette.Accent,
                            contentColor = NocheVerdePalette.OnAccent
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("noche_verde_search_moods_retry")
                    ) {
                        Text(
                            text = stringResource(R.string.skin_nv_search_retry),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else if (isOfflineMode && coreCards.isEmpty()) {
            item(key = "nv_search_offline_hint") {
                Text(
                    text = stringResource(R.string.skin_nv_search_empty_offline),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = NocheVerdePalette.MutedMeta,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp)
                )
            }
        }
    }
}

@Composable
private fun NocheVerdeCategoryGrid(
    cards: List<NocheVerdeBrowseCardItem>,
    reservedUrls: Set<String>,
    isOfflineMode: Boolean,
    onRequestCategoryCover: (MoodMoment, Set<String>) -> Unit
) {
    val rows = remember(cards) { cards.chunked(2) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        rows.forEach { rowCards ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowCards.forEach { card ->
                    NocheVerdeCategoryTile(
                        item = card,
                        reservedUrls = reservedUrls,
                        isOfflineMode = isOfflineMode,
                        onRequestCategoryCover = onRequestCategoryCover,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowCards.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun NocheVerdeCategoryTile(
    item: NocheVerdeBrowseCardItem,
    reservedUrls: Set<String>,
    isOfflineMode: Boolean,
    onRequestCategoryCover: (MoodMoment, Set<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val mood = item.sourceMood
    if (mood != null && !isOfflineMode && item.artworkUri.isNullOrBlank()) {
        LaunchedEffect(mood.id) {
            onRequestCategoryCover(mood, reservedUrls)
        }
    }
    var hasImageError by remember(item.id, item.artworkUri) { mutableStateOf(false) }
    val artworkRequest = rememberZuneImageRequest(
        data = item.artworkUri,
        width = 72.dp,
        height = 72.dp
    )

    Box(
        modifier = modifier
            .height(94.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(item.backgroundColor)
            .clickable(onClick = item.onClick)
            .testTag(item.id)
    ) {
        // Miniatura inclinada inferior derecha (o ícono sutil cuando no hay portada real)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 12.dp, y = 10.dp)
                .size(66.dp)
                .graphicsLayer { rotationZ = 24f }
                .shadow(elevation = 4.dp, shape = RoundedCornerShape(6.dp))
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.24f)),
            contentAlignment = Alignment.Center
        ) {
            if (artworkRequest != null && !hasImageError) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        if (state is AsyncImagePainter.State.Error) hasImageError = true
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = item.fallbackIcon,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.82f),
                    modifier = Modifier.size(30.dp)
                )
            }
        }

        // Título blanco en negrita arriba a la izquierda
        Text(
            text = item.title,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth(0.76f)
                .padding(start = 12.dp, top = 12.dp, end = 6.dp)
        )
    }
}
