package com.example.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.domain.model.Track
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.skins.skinFontFamily
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode

/**
 * Hoja modal de búsqueda rápida híbrida (YouTube Music sin anuncios + Biblioteca Local).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeQuickSearchSheet(
    query: String,
    isSearching: Boolean,
    results: List<Track>,
    activeTrackId: String?,
    onQueryChange: (String) -> Unit,
    onTrackClick: (Track) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.Magenta

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (isNocheVerde) NocheVerdePalette.ElevatedSurface else MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.home_search_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_search_sheet_input"),
                singleLine = true,
                shape = CircleShape,
                placeholder = {
                    Text(
                        text = stringResource(R.string.home_search_hint),
                        fontSize = 14.sp
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = accent
                    )
                },
                trailingIcon = {
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = accent
                        )
                    } else if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.content_desc_clear_search)
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    cursorColor = accent
                )
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(
                    items = results,
                    key = { _, track -> track.id },
                    contentType = { _, _ -> "overlay_track_row" }
                ) { index, track ->
                    val isCurrent = track.id == activeTrackId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isCurrent && !isNocheVerde) ZuneTheme.colors.softPink
                                else if (isNocheVerde) NocheVerdePalette.ElevatedSurface
                                else MaterialTheme.colorScheme.surface
                            )
                            .clickable {
                                onTrackClick(track)
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                        ) {
                            EditorialArtworkCanvas(
                                styleIndex = index,
                                modifier = Modifier.matchParentSize()
                            )
                            if (!track.artworkUri.isNullOrBlank()) {
                                val artworkRequest = rememberZuneImageRequest(
                                    data = track.artworkUri,
                                    width = 44.dp,
                                    crossfadeMs = 140
                                )
                                AsyncImage(
                                    model = artworkRequest,
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.matchParentSize()
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.5.sp,
                                color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artist} · ${if (track.isLocal) "LOCAL" else "YouTube Music"}",
                                fontFamily = ZuneBodyFontFamily,
                                fontSize = 12.sp,
                                color = ZuneTheme.colors.mutedMeta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Text(
                            text = track.formattedDuration,
                            fontFamily = skinFontFamily(ZuneMonoFontFamily),
                            fontSize = 12.sp,
                            color = ZuneTheme.colors.mutedMeta
                        )
                    }
                }
            }
        }
    }
}

/**
 * Hoja modal de ajustes rápidos editoriales (Claro / Pizarra / AMOLED, audio OPUS, SponsorBlock y cuenta).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeQuickSettingsSheet(
    preferences: ZuneUserPreferences,
    onSelectTheme: (ZuneThemeMode) -> Unit,
    onUpdateAudioPrefs: (preferOpus: Boolean, skipSponsor: Boolean) -> Unit,
    onResetSession: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.Magenta

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (isNocheVerde) NocheVerdePalette.ElevatedSurface else MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.home_settings_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Información de sesión activa
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = preferences.userName.ifBlank {
                            if (preferences.isOfflineMode) "Modo Local" else "Usuario Zune"
                        },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.5.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (preferences.isOfflineMode) {
                            "MODO SIN CONEXIÓN · LOCAL"
                        } else {
                            preferences.userEmail.ifBlank { "YOUTUBE MUSIC ACTIVO" }
                        },
                        fontFamily = skinFontFamily(ZuneMonoFontFamily),
                        fontSize = 11.5.sp,
                        color = accent
                    )
                }
            }

            // Selector de tema Claro / Pizarra / AMOLED
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.home_settings_theme),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = preferences.themeMode == ZuneThemeMode.LIGHT,
                        onClick = { onSelectTheme(ZuneThemeMode.LIGHT) },
                        label = { Text(stringResource(R.string.theme_light)) },
                        modifier = Modifier.testTag("settings_theme_light")
                    )
                    FilterChip(
                        selected = preferences.themeMode == ZuneThemeMode.SLATE,
                        onClick = { onSelectTheme(ZuneThemeMode.SLATE) },
                        label = { Text(stringResource(R.string.theme_slate)) },
                        modifier = Modifier.testTag("settings_theme_slate")
                    )
                    FilterChip(
                        selected = preferences.themeMode == ZuneThemeMode.AMOLED,
                        onClick = { onSelectTheme(ZuneThemeMode.AMOLED) },
                        label = { Text(stringResource(R.string.theme_amoled)) },
                        modifier = Modifier.testTag("settings_theme_amoled")
                    )
                }
            }

            HorizontalDivider(color = ZuneTheme.colors.hairlineDivider)

            // Preferencias de audio directo y SponsorBlock
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.home_settings_opus),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = preferences.preferOpusAudio,
                    onCheckedChange = { enabled ->
                        onUpdateAudioPrefs(enabled, preferences.skipSponsorSegments)
                    },
                    modifier = Modifier.testTag("settings_opus_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.home_settings_sponsorblock),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = preferences.skipSponsorSegments,
                    onCheckedChange = { enabled ->
                        onUpdateAudioPrefs(preferences.preferOpusAudio, enabled)
                    },
                    modifier = Modifier.testTag("settings_sponsorblock_switch")
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onResetSession()
                },
                border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("settings_reset_session_button")
            ) {
                Text(
                    text = stringResource(R.string.home_settings_logout),
                    color = accent
                )
            }
        }
    }
}
