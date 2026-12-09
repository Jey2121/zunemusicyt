package com.example.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.R
import com.example.ui.components.ZuneLogoMark
import com.example.ui.components.ZuneWordmark
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Pantalla 2 del flujo de bienvenida (exclusiva para inicio de sesión online con YouTube Music):
 * - Encabezado con logo Zune, "Elige 3 o más artistas" y píldora contadora monospace.
 * - Buscador en vivo conectado a `YouTubeMusicClient`.
 * - Primeras 2 filas (2 × 3 = 6 artistas principales) con avatares circulares, borde magenta y check blanco.
 * - Tercera fila: Carrusel horizontal deslizable (`LazyRow`) "Sugeridos para ti" actualizado
 *   dinámicamente según los artistas que el usuario selecciona o busca.
 * - Botón inferior ancho "Continuar ->" (habilitado al elegir 3 o más artistas).
 */
@Composable
fun ArtistSelectionScreen(
    uiState: ArtistSelectionUiState,
    onSearchQueryChange: (String) -> Unit,
    onToggleArtist: (SelectableArtist) -> Unit,
    onContinueClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val colorScheme = MaterialTheme.colorScheme
    val primaryRows = remember(uiState.primaryArtists) {
        uiState.primaryArtists.chunked(3)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colorScheme.background,
        bottomBar = {
            ArtistContinueBottomBar(
                selectedCount = uiState.selectedCount,
                canContinue = uiState.canContinue,
                isSaving = uiState.isSaving,
                onContinueClick = onContinueClick
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Encabezado Zune + Título + Píldora contadora
                item(key = "header") {
                    ArtistSelectionHeader(
                        selectedCount = uiState.selectedCount,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }

                // Buscador conectado en vivo a YouTubeMusicClient
                item(key = "search_bar") {
                    ArtistSearchBar(
                        query = uiState.searchQuery,
                        isSearching = uiState.isSearching,
                        onQueryChange = onSearchQueryChange,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }

                // Estado vacío cuando una búsqueda no arroja resultados
                if (uiState.primaryArtists.isEmpty() && !uiState.isSearching) {
                    item(key = "empty_search") {
                        Text(
                            text = stringResource(R.string.artists_search_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = zuneColors.mutedMeta,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 24.dp)
                        )
                    }
                }

                // Primeras 2 filas × 3 columnas = 6 artistas principales
                items(
                    items = primaryRows,
                    key = { row -> "primary_row_" + row.joinToString("_") { it.id } }
                ) { rowArtists ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowArtists.forEach { artist ->
                            val isSelected = artist.id in uiState.selectedArtists
                            ArtistGridTile(
                                artist = artist,
                                isSelected = isSelected,
                                onClick = { onToggleArtist(artist) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(3 - rowArtists.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }

                // Tercera fila: Carrusel horizontal deslizable "Sugeridos para ti"
                if (uiState.suggestedArtists.isNotEmpty() || uiState.isLoadingSuggestions) {
                    item(key = "suggested_carousel_section") {
                        SuggestedForYouCarouselSection(
                            suggestedArtists = uiState.suggestedArtists,
                            selectedIds = uiState.selectedArtists.keys,
                            isLoadingSuggestions = uiState.isLoadingSuggestions,
                            onToggleArtist = onToggleArtist
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistSelectionHeader(
    selectedCount: Int,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ZuneLogoMark(
            size = 38.dp
        )
        Spacer(modifier = Modifier.height(4.dp))
        ZuneWordmark(
            fontSize = 15.sp,
            color = if (zuneColors.isDark) Color(0xFFA1A1AA) else Color(0xFF71717A)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.artists_title),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 24.sp,
            letterSpacing = (-0.4).sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))

        // Píldora contadora monospace ("X seleccionados")
        Surface(
            modifier = Modifier.testTag("artists_selected_counter_pill"),
            shape = CircleShape,
            color = zuneColors.softPink,
            border = BorderStroke(
                width = 1.dp,
                color = zuneColors.accentMagenta.copy(alpha = 0.24f)
            )
        ) {
            Text(
                text = stringResource(R.string.artists_selected_count, selectedCount),
                fontFamily = ZuneMonoFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.5.sp,
                letterSpacing = 0.3.sp,
                color = if (zuneColors.isDark) Color(0xFFFF80BF) else zuneColors.accentDeep,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun ArtistSearchBar(
    query: String,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val zuneColors = ZuneTheme.colors
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .testTag("artists_search_input"),
        singleLine = true,
        shape = CircleShape,
        placeholder = {
            Text(
                text = stringResource(R.string.artists_search_placeholder),
                fontFamily = ZuneBodyFontFamily,
                fontSize = 14.sp,
                color = zuneColors.mutedMeta
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = zuneColors.accentMagenta,
                modifier = Modifier.size(21.dp)
            )
        },
        trailingIcon = {
            when {
                isSearching -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = zuneColors.accentMagenta
                    )
                }
                query.isNotEmpty() -> {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.testTag("artists_search_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.content_desc_clear_search),
                            tint = zuneColors.mutedMeta,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colorScheme.surfaceVariant.copy(alpha = 0.65f),
            unfocusedContainerColor = colorScheme.surfaceVariant.copy(alpha = 0.55f),
            focusedBorderColor = zuneColors.accentMagenta.copy(alpha = 0.7f),
            unfocusedBorderColor = colorScheme.outline,
            focusedTextColor = colorScheme.onSurface,
            unfocusedTextColor = colorScheme.onSurface,
            cursorColor = zuneColors.accentMagenta
        )
    )
}

@Composable
private fun ArtistGridTile(
    artist: SelectableArtist,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val ringBorderWidth by animateDpAsState(
        targetValue = if (isSelected) 2.5.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "artist_ring_width"
    )
    val innerPadding by animateDpAsState(
        targetValue = if (isSelected) 4.dp else 1.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "artist_inner_gap"
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                role = Role.Checkbox,
                onClick = onClick
            )
            .semantics { selected = isSelected }
            .padding(vertical = 4.dp)
            .testTag("artist_tile_${artist.id}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(94.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(90.dp)
                    .then(
                        if (isSelected) {
                            Modifier.border(
                                width = ringBorderWidth,
                                color = zuneColors.accentMagenta,
                                shape = CircleShape
                            )
                        } else {
                            Modifier
                        }
                    )
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                ArtistCircularAvatar(
                    artist = artist,
                    size = 82.dp
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isSelected,
                enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
                exit = scaleOut(),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp, end = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(zuneColors.accentDeep)
                        .border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = artist.name,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = artist.genre,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 11.5.sp,
            color = zuneColors.mutedMeta,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Tercera fila: Carrusel horizontal deslizable (`LazyRow`) "Sugeridos para ti" que permite
 * explorar dinámicamente más artistas sugeridos desde `YouTubeMusicClient`.
 */
@Composable
private fun SuggestedForYouCarouselSection(
    suggestedArtists: List<SelectableArtist>,
    selectedIds: Set<String>,
    isLoadingSuggestions: Boolean,
    onToggleArtist: (SelectableArtist) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val zuneColors = ZuneTheme.colors

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("artists_suggested_section"),
        shape = RoundedCornerShape(24.dp),
        color = colorScheme.surfaceVariant.copy(alpha = 0.68f),
        border = BorderStroke(0.5.dp, colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.artists_suggested_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.5.sp,
                        color = colorScheme.onSurface
                    )
                    if (isLoadingSuggestions) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = zuneColors.accentMagenta
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.artists_suggested_swipe_hint),
                    fontFamily = ZuneMonoFontFamily,
                    fontSize = 10.5.sp,
                    color = zuneColors.mutedMeta
                )
            }

            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("artists_suggested_carousel"),
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = suggestedArtists,
                    key = { artist -> "suggested_${artist.id}" }
                ) { artist ->
                    val isAdded = artist.id in selectedIds
                    SuggestedArtistCarouselCard(
                        artist = artist,
                        isAdded = isAdded,
                        onToggle = { onToggleArtist(artist) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SuggestedArtistCarouselCard(
    artist: SelectableArtist,
    isAdded: Boolean,
    onToggle: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val zuneColors = ZuneTheme.colors

    Surface(
        modifier = Modifier
            .width(128.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                role = Role.Checkbox,
                onClick = onToggle
            )
            .semantics { selected = isAdded }
            .testTag("suggested_artist_card_${artist.id}"),
        shape = RoundedCornerShape(18.dp),
        color = colorScheme.surface,
        shadowElevation = if (isAdded) 3.dp else 1.dp,
        border = BorderStroke(
            width = if (isAdded) 1.5.dp else 1.dp,
            color = if (isAdded) zuneColors.accentMagenta else colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier.size(62.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .then(
                            if (isAdded) {
                                Modifier.border(2.dp, zuneColors.accentMagenta, CircleShape)
                            } else {
                                Modifier
                            }
                        )
                        .padding(if (isAdded) 3.dp else 0.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ArtistCircularAvatar(
                        artist = artist,
                        size = 52.dp
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = isAdded,
                    enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
                    exit = scaleOut(),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(zuneColors.accentDeep)
                            .border(1.5.dp, colorScheme.surface, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = artist.name,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    color = colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = artist.genre,
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 10.5.sp,
                    color = zuneColors.mutedMeta,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                shape = CircleShape,
                color = if (isAdded) zuneColors.accentDeep else zuneColors.softPink
            ) {
                Text(
                    text = if (isAdded) {
                        "✓ ${stringResource(R.string.artists_added_action)}"
                    } else {
                        stringResource(R.string.artists_add_action)
                    },
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = if (isAdded) {
                        Color.White
                    } else if (zuneColors.isDark) {
                        Color(0xFFFF80BF)
                    } else {
                        zuneColors.accentDeep
                    },
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ArtistCircularAvatar(
    artist: SelectableArtist,
    size: Dp
) {
    val context = LocalContext.current
    val initials = remember(artist.name) {
        artist.name
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifEmpty { "Z" }
    }
    val baseColor = Color(artist.accentHex)
    val fallbackBrush = remember(artist.accentHex) {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF1F1624),
                baseColor.copy(alpha = 0.78f),
                Color(0xFF120C16)
            )
        )
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(fallbackBrush),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = (size.value * 0.28f).sp,
            color = Color.White.copy(alpha = 0.92f)
        )

        if (!artist.avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(artist.avatarUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = artist.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }
    }
}

@Composable
private fun ArtistContinueBottomBar(
    selectedCount: Int,
    canContinue: Boolean,
    isSaving: Boolean,
    onContinueClick: () -> Unit
) {
    val remaining = (ArtistSelectionUiState.MIN_REQUIRED_ARTISTS - selectedCount).coerceAtLeast(0)
    val ctaGradient = remember(canContinue) {
        if (canContinue) {
            Brush.horizontalGradient(
                colors = listOf(
                    Color(0xFFBA006C),
                    Color(0xFFD6007B),
                    Color(0xFFC20073)
                )
            )
        } else {
            Brush.horizontalGradient(
                colors = listOf(
                    ZunePalette.Magenta.copy(alpha = 0.35f),
                    ZunePalette.Magenta.copy(alpha = 0.35f)
                )
            )
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (remaining > 0) {
                    Text(
                        text = stringResource(R.string.artists_min_hint, remaining),
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 12.sp,
                        color = ZuneTheme.colors.mutedMeta
                    )
                }

                Button(
                    onClick = onContinueClick,
                    enabled = canContinue,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(CircleShape)
                        .background(ctaGradient)
                        .testTag("artists_continue_button"),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        contentColor = Color.White,
                        disabledContentColor = Color.White.copy(alpha = 0.75f)
                    )
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.artists_continue_cta),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ArtistSelectionScreenPreview() {
    val sampleArtists = OnboardingViewModel.DEFAULT_CURATED_ARTISTS
    val preselected = sampleArtists.take(3).associateBy { it.id }
    ZuneTheme {
        ArtistSelectionScreen(
            uiState = ArtistSelectionUiState(
                catalogArtists = sampleArtists,
                selectedArtists = preselected
            ),
            onSearchQueryChange = {},
            onToggleArtist = {},
            onContinueClick = {}
        )
    }
}
