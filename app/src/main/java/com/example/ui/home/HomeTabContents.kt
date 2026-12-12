package com.example.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.repository.HybridPlaylist
import com.example.data.repository.MoodMoment
import com.example.data.repository.OfflineLibraryEntry
import com.example.data.repository.OfflineTrackOrigin
import com.example.domain.model.Track
import com.example.ui.components.LocalTrackOptionsOpener
import com.example.ui.components.SwipeableTrackRow
import com.example.ui.components.executeTrackListSwipeAction
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Extensión virtualizada de [LazyListScope] para la pestaña 2 — Momentos:
 * - Modo Online: respaldada 100% por el endpoint oficial `FEmusic_moods_and_genres` de YouTube Music.
 * - Modo Offline: reemplaza automáticamente el contenido por Momentos sin conexión generados
 *   exclusivamente desde pistas y metadatos locales/descargados (recientes, más escuchadas y artistas locales).
 */
fun LazyListScope.momentsTabItems(
    isOnline: Boolean,
    moods: List<MoodMoment>,
    isLoadingCategories: Boolean,
    categoriesError: String?,
    offlineRecentTracks: List<Track>,
    offlineMostPlayedTracks: List<Track>,
    offlineArtists: List<HomeArtistItem>,
    activeTrackId: String?,
    isPlaying: Boolean,
    onMoodClick: (MoodMoment) -> Unit,
    onRetryCategories: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onArtistClick: (HomeArtistItem) -> Unit
) {
    if (!isOnline) {
        offlineMomentsTabItems(
            recentTracks = offlineRecentTracks,
            mostPlayedTracks = offlineMostPlayedTracks,
            localArtists = offlineArtists,
            activeTrackId = activeTrackId,
            isPlaying = isPlaying,
            onPlayTrack = onPlayTrack,
            onArtistClick = onArtistClick
        )
        return
    }

    when {
        isLoadingCategories && moods.isEmpty() -> {
            item(
                key = "moments_loading_header",
                contentType = "moments_section_header"
            ) {
                Text(
                    text = stringResource(R.string.moments_section_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 21.sp,
                    letterSpacing = (-0.4).sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .testTag("home_moments_tab_content")
                )
            }
            item(
                key = "moments_loading_card",
                contentType = "moments_status_card"
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, ZuneTheme.colors.hairlineDivider),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                        .testTag("moments_loading_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            strokeWidth = 3.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.moments_loading_categories),
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 14.sp,
                            color = ZuneTheme.colors.mutedMeta
                        )
                    }
                }
            }
        }

        !categoriesError.isNullOrBlank() && moods.isEmpty() -> {
            item(
                key = "moments_error_header",
                contentType = "moments_section_header"
            ) {
                Text(
                    text = stringResource(R.string.moments_section_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 21.sp,
                    letterSpacing = (-0.4).sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .testTag("home_moments_tab_content")
                )
            }
            item(
                key = "moments_error_card",
                contentType = "moments_status_card"
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, ZuneTheme.colors.hairlineDivider),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                        .testTag("moments_error_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.moments_error_title),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = categoriesError,
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 13.sp,
                            color = ZuneTheme.colors.mutedMeta
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = onRetryCategories,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("moments_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.moments_retry_cta),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }

        else -> {
            val groupedSections = buildMomentsGroupedSections(moods)
            groupedSections.forEachIndexed { sectionIndex, (rawSectionTitle, sectionMoods) ->
                item(
                    key = "moments_section_header_${sectionIndex}_${rawSectionTitle}",
                    contentType = "moments_section_header"
                ) {
                    val heading = rawSectionTitle.ifBlank {
                        if (sectionIndex == 0) {
                            stringResource(R.string.moments_section_title)
                        } else {
                            "Géneros"
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 20.dp,
                                end = 20.dp,
                                top = if (sectionIndex == 0) 0.dp else 16.dp
                            )
                            .then(
                                if (sectionIndex == 0) Modifier.testTag("home_moments_tab_content")
                                else Modifier
                            ),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = heading,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 21.sp,
                            letterSpacing = (-0.4).sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f)
                        )
                        if (sectionIndex == 0 && isLoadingCategories) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                val moodRows = sectionMoods.chunked(2)
                itemsIndexed(
                    items = moodRows,
                    key = { rowIndex, rowPair ->
                        "moments_row_${sectionIndex}_${rowIndex}_${rowPair.joinToString("_") { it.id }}"
                    },
                    contentType = { _, _ -> "moments_mood_row" }
                ) { _, rowPair ->
                    val isDark = ZuneTheme.colors.isDark
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowPair.forEach { mood ->
                            MoodPillCard(
                                mood = mood,
                                isDark = isDark,
                                isLoading = false,
                                isSelected = false,
                                onClick = { onMoodClick(mood) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowPair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.offlineMomentsTabItems(
    recentTracks: List<Track>,
    mostPlayedTracks: List<Track>,
    localArtists: List<HomeArtistItem>,
    activeTrackId: String?,
    isPlaying: Boolean,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onArtistClick: (HomeArtistItem) -> Unit
) {
    item(
        key = "moments_offline_header",
        contentType = "moments_section_header"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("home_moments_tab_content"),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = stringResource(R.string.moments_offline_header),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 21.sp,
                letterSpacing = (-0.4).sp,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.moments_offline_subtitle),
                fontFamily = ZuneBodyFontFamily,
                fontSize = 13.sp,
                color = ZuneTheme.colors.mutedMeta
            )
        }
    }

    if (recentTracks.isEmpty() && mostPlayedTracks.isEmpty() && localArtists.isEmpty()) {
        item(
            key = "moments_offline_empty",
            contentType = "moments_status_card"
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, ZuneTheme.colors.hairlineDivider),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp)
                    .testTag("moments_offline_empty_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.moments_offline_empty_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.5.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.moments_offline_empty_subtitle),
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 13.5.sp,
                        color = ZuneTheme.colors.mutedMeta
                    )
                }
            }
        }
        return
    }

    // 1. Escuchado recientemente (exclusivamente local/descargado)
    if (recentTracks.isNotEmpty()) {
        item(
            key = "moments_offline_recent_header",
            contentType = "moments_section_header"
        ) {
            Text(
                text = stringResource(R.string.moments_offline_recent_title),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                letterSpacing = (-0.3).sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp)
            )
        }
        item(
            key = "moments_offline_recent_carousel",
            contentType = "moments_offline_recent_row"
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("moments_offline_recent_carousel")
            ) {
                itemsIndexed(
                    items = recentTracks.take(15),
                    key = { idx, track -> "moments_off_rec_${idx}_${track.id}" },
                    contentType = { _, _ -> "moments_offline_recent_card" }
                ) { index, track ->
                    val isCurrent = track.id == activeTrackId
                    val haptic = LocalHapticFeedback.current
                    val openTrackOptions = LocalTrackOptionsOpener.current
                    val artworkRequest = rememberZuneImageRequest(data = track.artworkUri, width = 132.dp)
                    @OptIn(ExperimentalFoundationApi::class)
                    Column(
                        modifier = Modifier
                            .width(132.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .combinedClickable(
                                onClick = { onPlayTrack(track, recentTracks) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    openTrackOptions(track)
                                }
                            )
                            .testTag("moments_offline_recent_${track.id}"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(132.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .border(
                                    width = if (isCurrent) 2.dp else 0.75.dp,
                                    color = if (isCurrent) ZunePalette.Magenta else ZuneTheme.colors.hairlineDivider,
                                    shape = RoundedCornerShape(24.dp)
                                )
                        ) {
                            EditorialArtworkCanvas(
                                styleIndex = index,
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
                        Text(
                            text = track.title,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            color = if (isCurrent) ZunePalette.Magenta else MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                        Text(
                            text = track.artist,
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 12.sp,
                            color = ZuneTheme.colors.mutedMeta,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                }
            }
        }
    }

    // 2. Más escuchadas sin conexión (exclusivamente local/descargado)
    if (mostPlayedTracks.isNotEmpty()) {
        item(
            key = "moments_offline_most_played_header",
            contentType = "moments_section_header"
        ) {
            Text(
                text = stringResource(R.string.moments_offline_most_played_title),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                letterSpacing = (-0.3).sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 6.dp)
            )
        }
        itemsIndexed(
            items = mostPlayedTracks.take(10),
            key = { idx, track -> "moments_off_top_${idx}_${track.id}" },
            contentType = { _, _ -> "moments_offline_track_row" }
        ) { index, track ->
            val isCurrent = track.id == activeTrackId
            val haptic = LocalHapticFeedback.current
            val openTrackOptions = LocalTrackOptionsOpener.current
            val artworkRequest = rememberZuneImageRequest(data = track.artworkUri, width = 50.dp)
            @OptIn(ExperimentalFoundationApi::class)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = { onPlayTrack(track, mostPlayedTracks) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            openTrackOptions(track)
                        }
                    )
                    .background(if (isCurrent) ZuneTheme.colors.softPink else Color.Transparent)
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .testTag("moments_offline_top_${track.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    EditorialArtworkCanvas(
                        styleIndex = index + 2,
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
                        fontSize = 15.sp,
                        color = if (isCurrent) ZunePalette.Magenta else MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 13.sp,
                        color = ZuneTheme.colors.mutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isCurrent) {
                    AnimatedZuneEqualizer(isPlaying = isPlaying)
                }
            }
        }
    }

    // 3. Artistas en tu dispositivo (metadatos locales/descargados)
    if (localArtists.isNotEmpty()) {
        item(
            key = "moments_offline_artists_header",
            contentType = "moments_section_header"
        ) {
            Text(
                text = stringResource(R.string.moments_offline_artists_title),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                letterSpacing = (-0.3).sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 10.dp)
            )
        }
        item(
            key = "moments_offline_artists_carousel",
            contentType = "moments_offline_artists_row"
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("moments_offline_artists_carousel")
            ) {
                itemsIndexed(
                    items = localArtists.take(16),
                    key = { _, artist -> "moments_off_art_${artist.id}" },
                    contentType = { _, _ -> "moments_offline_artist_tile" }
                ) { _, artist ->
                    val avatarRequest = rememberZuneImageRequest(data = artist.avatarUrl, width = 80.dp)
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
                                Color(artist.accentHex).copy(alpha = 0.80f),
                                Color(0xFF120B16)
                            )
                        )
                    }
                    Column(
                        modifier = Modifier
                            .width(88.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onArtistClick(artist) }
                            .padding(vertical = 2.dp)
                            .testTag("moments_offline_artist_${artist.id}"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(CircleShape)
                                .background(fallbackBrush),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = initials,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 22.sp,
                                color = Color.White.copy(alpha = 0.92f)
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
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = artist.name,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun buildMomentsGroupedSections(
    moods: List<MoodMoment>
): List<Pair<String, List<MoodMoment>>> {
    if (moods.isEmpty()) return emptyList()
    val map = LinkedHashMap<String, MutableList<MoodMoment>>()
    moods.forEach { mood ->
        val title = mood.sectionTitle.trim()
        map.getOrPut(title) { mutableListOf() }.add(mood)
    }
    return map.entries.map { it.key to it.value }
}

@Composable
private fun MoodPillCard(
    mood: MoodMoment,
    isDark: Boolean,
    isLoading: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pillColor = Color(if (isDark) mood.pastelDarkHex else mood.pastelLightHex)
    val shape = RoundedCornerShape(28.dp)
    val primaryRequest = rememberZuneImageRequest(data = mood.primaryArtworkUri, width = 38.dp)
    val secondaryRequest = rememberZuneImageRequest(data = mood.secondaryArtworkUri, width = 38.dp)

    Surface(
        modifier = modifier
            .height(72.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("mood_card_${mood.id}"),
        shape = shape,
        color = pillColor,
        border = if (isSelected) {
            BorderStroke(1.5.dp, ZunePalette.Magenta.copy(alpha = 0.7f))
        } else {
            BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 15.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = mood.title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp)
            )

            Box(
                modifier = Modifier.size(width = 62.dp, height = 50.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = 0.dp, y = 2.dp)
                        .size(38.dp)
                        .shadow(2.dp, CircleShape, clip = false)
                        .clip(CircleShape)
                ) {
                    EditorialArtworkCanvas(
                        styleIndex = mood.primaryStyleIndex,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (primaryRequest != null) {
                        AsyncImage(
                            model = primaryRequest,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 0.dp, y = (-2).dp)
                        .size(38.dp)
                        .shadow(4.dp, CircleShape, clip = false)
                        .clip(CircleShape)
                        .border(1.5.dp, pillColor, CircleShape)
                ) {
                    EditorialArtworkCanvas(
                        styleIndex = mood.secondaryStyleIndex,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (secondaryRequest != null) {
                        AsyncImage(
                            model = secondaryRequest,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(pillColor.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = ZunePalette.Magenta
                        )
                    }
                }
            }
        }
    }
}

/**
 * Extensión virtualizada de [LazyListScope] para la pestaña de Playlists híbridas:
 * emite el encabezado y cada tarjeta de playlist como ítems independientes con `key` y `contentType`.
 */
fun LazyListScope.playlistsTabItems(
    playlists: List<HybridPlaylist>,
    preferences: ZuneUserPreferences,
    expandedPlaylistId: Long?,
    activeTrackId: String?,
    isPlaying: Boolean,
    onToggleExpandPlaylist: (Long) -> Unit,
    onOpenCreateDialog: () -> Unit,
    onPlayPlaylist: (HybridPlaylist) -> Unit,
    onPlayTrackFromPlaylist: (Track, HybridPlaylist) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onRequestAddToPlaylist: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRemoveTrackFromPlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (HybridPlaylist) -> Unit
) {
    // Encabezado + Botón "+ Nueva playlist"
    item(
        key = "playlists_tab_header",
        contentType = "playlists_header"
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("home_playlists_tab_content"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.playlists_section_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 21.sp,
                    letterSpacing = (-0.4).sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = ZunePalette.Magenta,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (preferences.isSignedIn && preferences.userEmail.isNotBlank()) {
                            stringResource(R.string.playlists_sync_account, preferences.userEmail)
                        } else {
                            stringResource(R.string.playlists_sync_local)
                        },
                        fontFamily = ZuneMonoFontFamily,
                        fontSize = 11.sp,
                        color = ZuneTheme.colors.mutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Button(
                onClick = onOpenCreateDialog,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFB8006D),
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier
                    .height(42.dp)
                    .testTag("playlists_new_button")
            ) {
                Text(
                    text = stringResource(R.string.playlists_new_cta),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }
        }
    }

    if (playlists.isEmpty()) {
        item(
            key = "playlists_tab_empty",
            contentType = "playlists_empty_state"
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 14.dp),
                shape = RoundedCornerShape(20.dp),
                color = ZuneTheme.colors.softPink
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = ZunePalette.Magenta,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = stringResource(R.string.playlists_empty_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.playlists_empty_subtitle),
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 13.sp,
                        color = ZuneTheme.colors.mutedMeta
                    )
                }
            }
        }
    } else {
        itemsIndexed(
            items = playlists,
            key = { _, playlist -> "hybrid_playlist_${playlist.id}" },
            contentType = { _, _ -> "hybrid_playlist_card" }
        ) { index, playlist ->
            val isExpanded = expandedPlaylistId == playlist.id
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 14.dp)
            ) {
                HybridPlaylistCard(
                    playlist = playlist,
                    fallbackStyleIndex = index,
                    isExpanded = isExpanded,
                    activeTrackId = activeTrackId,
                    isPlaying = isPlaying,
                    swipeRightAction = preferences.swipeRightAction,
                    swipeLeftAction = preferences.swipeLeftAction,
                    onToggleExpand = { onToggleExpandPlaylist(playlist.id) },
                    onPlayClick = { onPlayPlaylist(playlist) },
                    onPlayTrack = { track -> onPlayTrackFromPlaylist(track, playlist) },
                    onEnqueueTrack = onEnqueueTrack,
                    onPlayNextTrack = onPlayNextTrack,
                    onRequestAddToPlaylist = onRequestAddToPlaylist,
                    onToggleFavorite = onToggleFavorite,
                    onRemoveTrack = { trackId -> onRemoveTrackFromPlaylist(playlist.id, trackId) },
                    onDeleteClick = { onDeletePlaylist(playlist) }
                )
            }
        }
    }
}

@Composable
private fun HybridPlaylistCard(
    playlist: HybridPlaylist,
    fallbackStyleIndex: Int,
    isExpanded: Boolean,
    activeTrackId: String?,
    isPlaying: Boolean,
    swipeRightAction: TrackSwipeAction,
    swipeLeftAction: TrackSwipeAction,
    onToggleExpand: () -> Unit,
    onPlayClick: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onRequestAddToPlaylist: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val coverRequest = rememberZuneImageRequest(data = playlist.coverUris.firstOrNull(), width = 54.dp)

    val badgeText = when {
        playlist.isHybrid -> stringResource(R.string.playlists_badge_hybrid)
        playlist.localTrackCount > 0 -> stringResource(R.string.playlists_badge_local)
        else -> stringResource(R.string.playlists_badge_ytm)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("playlist_card_${playlist.id}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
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
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = CircleShape,
                            color = ZuneTheme.colors.softPink
                        ) {
                            Text(
                                text = badgeText,
                                fontFamily = ZuneMonoFontFamily,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = ZunePalette.Magenta,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = "${playlist.trackCount} pistas · ${playlist.formattedTotalDuration}" +
                            if (playlist.isHybrid) " (${playlist.localTrackCount}L / ${playlist.remoteTrackCount}YT)" else "",
                        fontFamily = ZuneMonoFontFamily,
                        fontSize = 11.5.sp,
                        color = ZuneTheme.colors.mutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (playlist.tracks.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFB8006D))
                            .clickable(onClick = onPlayClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.content_desc_play),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.content_desc_more_options),
                            tint = ZuneTheme.colors.mutedMeta,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.playlists_delete)) },
                            leadingIcon = {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteClick()
                            }
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isExpanded && playlist.tracks.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HorizontalDivider(
                        modifier = Modifier.padding(bottom = 6.dp),
                        color = ZuneTheme.colors.hairlineDivider
                    )
                    playlist.tracks.forEachIndexed { idx, track ->
                        val isCurrent = track.id == activeTrackId
                        SwipeableTrackRow(
                            trackId = "playlist_${playlist.id}_${track.id}",
                            swipeRightAction = swipeRightAction,
                            swipeLeftAction = swipeLeftAction,
                            isFavorite = track.isFavorite,
                            canRemove = true,
                            shape = RoundedCornerShape(12.dp),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            onExecuteAction = { action ->
                                executeTrackListSwipeAction(
                                    action = action,
                                    onEnqueue = { onEnqueueTrack(track) },
                                    onPlayNext = { onPlayNextTrack(track) },
                                    onAddToPlaylist = { onRequestAddToPlaylist(track) },
                                    onToggleFavorite = { onToggleFavorite(track.id) },
                                    onRemove = { onRemoveTrack(track.id) }
                                )
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isCurrent) ZuneTheme.colors.softPink else Color.Transparent)
                                    .clickable { onPlayTrack(track) }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = String.format("%02d", idx + 1),
                                    fontFamily = ZuneMonoFontFamily,
                                    fontSize = 11.5.sp,
                                    color = ZuneTheme.colors.mutedMeta
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.5.sp,
                                        color = if (isCurrent) ZunePalette.Magenta else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${track.artist} · ${if (track.isLocal) "LOCAL" else "YT MUSIC"}",
                                        fontFamily = ZuneMonoFontFamily,
                                        fontSize = 10.5.sp,
                                        color = ZuneTheme.colors.mutedMeta,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isCurrent) {
                                    AnimatedZuneEqualizer(isPlaying = isPlaying)
                                } else {
                                    Text(
                                        text = track.formattedDuration,
                                        fontFamily = ZuneMonoFontFamily,
                                        fontSize = 11.5.sp,
                                        color = ZuneTheme.colors.mutedMeta
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveTrack(track.id) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = ZuneTheme.colors.mutedMeta,
                                        modifier = Modifier.size(16.dp)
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

/**
 * Extensión virtualizada de [LazyListScope] para la pestaña 4 — Local:
 * emite el encabezado, filtros, banner de permiso y cada canción local/descargada mediante
 * `itemsIndexed` con `key` estable y `contentType` para componer únicamente las filas visibles.
 */
fun LazyListScope.localTabItems(
    entries: List<OfflineLibraryEntry>,
    queue: List<Track>,
    totalDeviceCount: Int,
    totalDownloadCount: Int,
    selectedFilter: LocalLibraryFilter,
    hasAudioPermission: Boolean,
    activeTrackId: String?,
    isPlaying: Boolean,
    swipeRightAction: TrackSwipeAction,
    swipeLeftAction: TrackSwipeAction,
    onSelectFilter: (LocalLibraryFilter) -> Unit,
    onRefreshClick: () -> Unit,
    onRequestPermission: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onEnqueueTrack: (Track) -> Unit,
    onPlayNextTrack: (Track) -> Unit,
    onRequestAddToPlaylist: (Track) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDeleteDownload: (Track) -> Unit,
    onNotifyMessage: (String) -> Unit
) {
    // Encabezado + botón refrescar MediaStore
    item(
        key = "local_tab_header",
        contentType = "local_header"
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("home_local_tab_content"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.local_section_title),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 21.sp,
                letterSpacing = (-0.4).sp,
                color = MaterialTheme.colorScheme.onBackground
            )

            IconButton(
                onClick = onRefreshClick,
                modifier = Modifier.testTag("local_refresh_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.local_refresh_desc),
                    tint = ZunePalette.Magenta
                )
            }
        }
    }

    // Chips de filtro: Todas / Dispositivo / Descargas YT
    item(
        key = "local_tab_filter_chips",
        contentType = "local_filter_chips"
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedFilter == LocalLibraryFilter.ALL,
                onClick = { onSelectFilter(LocalLibraryFilter.ALL) },
                label = {
                    Text("${stringResource(R.string.local_filter_all)} (${totalDeviceCount + totalDownloadCount})")
                },
                modifier = Modifier.testTag("local_filter_all")
            )
            FilterChip(
                selected = selectedFilter == LocalLibraryFilter.DEVICE,
                onClick = { onSelectFilter(LocalLibraryFilter.DEVICE) },
                label = {
                    Text("${stringResource(R.string.local_filter_device)} ($totalDeviceCount)")
                },
                modifier = Modifier.testTag("local_filter_device")
            )
            FilterChip(
                selected = selectedFilter == LocalLibraryFilter.DOWNLOADS,
                onClick = { onSelectFilter(LocalLibraryFilter.DOWNLOADS) },
                label = {
                    Text("${stringResource(R.string.local_filter_downloads)} ($totalDownloadCount)")
                },
                modifier = Modifier.testTag("local_filter_downloads")
            )
        }
    }

    // Banner de permiso si aún no se concede acceso a MediaStore
    if (!hasAudioPermission) {
        item(
            key = "local_tab_permission_banner",
            contentType = "local_permission_banner"
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp),
                shape = RoundedCornerShape(18.dp),
                color = ZuneTheme.colors.softPink
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home_local_permission_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.5.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.home_local_permission_subtitle),
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 13.sp,
                        color = ZuneTheme.colors.mutedMeta
                    )
                    Button(
                        onClick = onRequestPermission,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ZunePalette.Magenta,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("home_local_permission_button")
                    ) {
                        Text(text = stringResource(R.string.home_local_permission_cta))
                    }
                }
            }
        }
    }

    if (entries.isEmpty()) {
        item(
            key = "local_tab_empty",
            contentType = "local_empty_state"
        ) {
            Text(
                text = stringResource(R.string.home_local_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = ZuneTheme.colors.mutedMeta,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 14.dp)
            )
        }
    } else {
        itemsIndexed(
            items = entries,
            key = { _, entry -> "local_${entry.origin.name}_${entry.track.id}" },
            contentType = { _, _ -> "local_track_row" }
        ) { index, entry ->
            val track = entry.track
            val isCurrent = track.id == activeTrackId
            val isDownload = entry.origin == OfflineTrackOrigin.YOUTUBE_DOWNLOAD
            val originBadge = if (isDownload) {
                stringResource(R.string.local_badge_yt_offline)
            } else {
                null
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        top = if (index == 0) 12.dp else 6.dp
                    )
            ) {
                SwipeableTrackRow(
                    trackId = "local_${track.id}",
                    swipeRightAction = swipeRightAction,
                    swipeLeftAction = swipeLeftAction,
                    isFavorite = track.isFavorite,
                    canRemove = isDownload,
                    shape = RoundedCornerShape(18.dp),
                    onExecuteAction = { action ->
                        executeTrackListSwipeAction(
                            action = action,
                            onEnqueue = { onEnqueueTrack(track) },
                            onPlayNext = { onPlayNextTrack(track) },
                            onAddToPlaylist = { onRequestAddToPlaylist(track) },
                            onToggleFavorite = { onToggleFavorite(track.id) },
                            onRemove = if (isDownload) {
                                { onDeleteDownload(track) }
                            } else null,
                            onRemoveUnavailable = {
                                onNotifyMessage("Los archivos del dispositivo no se eliminan desde la lista")
                            }
                        )
                    }
                ) {
                    CompactHybridTrackRow(
                        track = track,
                        fallbackStyleIndex = index,
                        isActive = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        extraBadge = originBadge,
                        showTechnicalMeta = true,
                        onPlay = { onPlayTrack(track, queue) },
                        onEnqueue = { onEnqueueTrack(track) },
                        onAddToPlaylist = { onRequestAddToPlaylist(track) },
                        onDownloadOffline = null,
                        onDeleteDownload = if (isDownload) {
                            { onDeleteDownload(track) }
                        } else null,
                        onToggleFavorite = { onToggleFavorite(track.id) }
                    )
                }
            }
        }
    }
}

@Composable
internal fun CompactHybridTrackRow(
    track: Track,
    fallbackStyleIndex: Int,
    isActive: Boolean,
    isPlaying: Boolean,
    extraBadge: String?,
    showTechnicalMeta: Boolean,
    onPlay: () -> Unit,
    onEnqueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownloadOffline: (() -> Unit)?,
    onDeleteDownload: (() -> Unit)?,
    onToggleFavorite: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val haptic = LocalHapticFeedback.current
    val openTrackOptions = LocalTrackOptionsOpener.current

    val rowBackground = if (isActive) zuneColors.softPink else Color.Transparent
    val titleColor = if (isActive) {
        if (zuneColors.isDark) Color(0xFFFF79B8) else Color(0xFFB8006D)
    } else {
        MaterialTheme.colorScheme.onBackground
    }

    @OptIn(ExperimentalFoundationApi::class)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(rowBackground)
            .combinedClickable(
                onClick = onPlay,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    openTrackOptions(track)
                }
            )
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("local_track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
        ) {
            EditorialArtworkCanvas(
                styleIndex = fallbackStyleIndex,
                modifier = Modifier.fillMaxSize()
            )
            if (!track.artworkUri.isNullOrBlank()) {
                AsyncImage(
                    model = rememberZuneImageRequest(
                        data = track.artworkUri,
                        width = 46.dp,
                        height = 46.dp
                    ),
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
                fontSize = 14.5.sp,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${track.artist} · ${track.album}",
                fontFamily = ZuneBodyFontFamily,
                fontSize = 12.sp,
                color = zuneColors.mutedMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showTechnicalMeta) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = track.technicalBadge,
                        fontFamily = ZuneMonoFontFamily,
                        fontSize = 10.5.sp,
                        color = ZunePalette.Magenta
                    )
                    if (!extraBadge.isNullOrBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = zuneColors.softPink
                        ) {
                            Text(
                                text = extraBadge,
                                fontFamily = ZuneMonoFontFamily,
                                fontSize = 9.5.sp,
                                color = ZunePalette.DeepMagenta,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isActive) {
                AnimatedZuneEqualizer(isPlaying = isPlaying)
            }
            Text(
                text = track.formattedDuration,
                fontFamily = ZuneMonoFontFamily,
                fontSize = 12.sp,
                color = zuneColors.mutedMeta
            )
            IconButton(
                onClick = { openTrackOptions(track) },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.content_desc_more_options),
                    tint = zuneColors.mutedMeta,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Hoja modal para crear una nueva playlist híbrida mezclando pistas locales y de YouTube Music.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateHybridPlaylistSheet(
    availableTracks: List<Track>,
    onCreate: (name: String, description: String, selectedTracks: List<Track>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    val selectedTrackIds = remember { mutableStateListOf<String>() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.playlists_create_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_playlist_name_input"),
                singleLine = true,
                label = { Text(stringResource(R.string.playlists_name_hint)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ZunePalette.Magenta,
                    cursorColor = ZunePalette.Magenta
                )
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.playlists_desc_hint)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ZunePalette.Magenta,
                    cursorColor = ZunePalette.Magenta
                )
            )

            if (availableTracks.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.playlists_pick_tracks_label) +
                        " (${selectedTrackIds.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = ZuneTheme.colors.mutedMeta
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 230.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(
                        items = availableTracks,
                        key = { _, track -> track.id },
                        contentType = { _, _ -> "playlist_picker_track_row" }
                    ) { _, track ->
                        val checked = track.id in selectedTrackIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (checked) ZuneTheme.colors.softPink else Color.Transparent)
                                .clickable {
                                    if (checked) selectedTrackIds.remove(track.id)
                                    else selectedTrackIds.add(track.id)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (checked) ZunePalette.Magenta else ZuneTheme.colors.mutedMeta,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.artist} · ${if (track.isLocal) "LOCAL" else "YT MUSIC"}",
                                    fontFamily = ZuneMonoFontFamily,
                                    fontSize = 10.5.sp,
                                    color = ZuneTheme.colors.mutedMeta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = track.formattedDuration,
                                fontFamily = ZuneMonoFontFamily,
                                fontSize = 11.sp,
                                color = ZuneTheme.colors.mutedMeta
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val chosen = availableTracks.filter { it.id in selectedTrackIds }
                    onCreate(name, description, chosen)
                    onDismiss()
                },
                enabled = name.isNotBlank(),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFB8006D),
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("create_playlist_save_button")
            ) {
                Text(
                    text = stringResource(R.string.playlists_save_cta),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Hoja modal rápida para añadir una pista a cualquier playlist existente o crear una nueva.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistPickerSheet(
    track: Track,
    playlists: List<HybridPlaylist>,
    onSelectPlaylist: (HybridPlaylist) -> Unit,
    onCreateNewPlaylist: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.playlists_pick_target_title),
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = "${track.title} · ${track.artist}",
                style = MaterialTheme.typography.bodySmall,
                color = ZuneTheme.colors.mutedMeta
            )

            if (playlists.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(
                        items = playlists,
                        key = { playlist -> "picker_playlist_${playlist.id}" },
                        contentType = { "playlist_target_row" }
                    ) { playlist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onSelectPlaylist(playlist)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = playlist.name,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            )
                            Text(
                                text = stringResource(R.string.home_tracks_count, playlist.trackCount),
                                fontFamily = ZuneMonoFontFamily,
                                fontSize = 12.sp,
                                color = ZuneTheme.colors.mutedMeta
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    onDismiss()
                    onCreateNewPlaylist()
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ZuneTheme.colors.softPink,
                    contentColor = ZunePalette.DeepMagenta
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.playlists_new_cta))
            }
        }
    }
}
