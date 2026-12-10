package com.example.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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
 * - Encabezado limpio con logo Zune, "Elige 3 o más artistas" y píldora contadora monospace.
 * - Buscador en tiempo real conectado a `YouTubeMusicClient` que filtra únicamente los resultados
 *   coincidentes en la cuadrícula de 2 filas (sin barra inferior de sugerencias).
 * - Cuadrícula centrada y adaptable de 2 filas × 3 columnas: al seleccionar un artista, desaparece
 *   con animación de desvanecimiento (fade-out) y escala, y en ese mismo hueco aparece con fade-in
 *   suave un nuevo artista recomendado del mismo género musical.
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
    val haptics = LocalHapticFeedback.current
    val visibleArtists = uiState.primaryArtists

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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .padding(top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Encabezado Zune + Título + Píldora contadora
                ArtistSelectionHeader(
                    selectedCount = uiState.selectedCount,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Buscador en tiempo real (sin sugerencias fijas debajo)
                ArtistSearchBar(
                    query = uiState.searchQuery,
                    isSearching = uiState.isSearching,
                    onQueryChange = onSearchQueryChange,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )

                // Cuadrícula de 2 filas centrada y adaptable al espacio disponible
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("artists_dynamic_grid_container"),
                    contentAlignment = Alignment.Center
                ) {
                    val horizontalPadding = 20.dp
                    val columnGap = 14.dp
                    val availableRowWidth = (maxWidth - horizontalPadding * 2 - columnGap * 2)
                        .coerceAtLeast(210.dp)
                    val cellWidth = availableRowWidth / 3f
                    val avatarOuterSize = (cellWidth * 0.86f).coerceIn(82.dp, 108.dp)
                    val rowGap = if (maxHeight > 360.dp) 26.dp else 16.dp

                    when {
                        visibleArtists.isEmpty() && uiState.isSearching -> {
                            CircularProgressIndicator(
                                color = zuneColors.accentMagenta,
                                strokeWidth = 2.6.dp,
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("artists_search_loading")
                            )
                        }

                        visibleArtists.isEmpty() -> {
                            Text(
                                text = stringResource(R.string.artists_search_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = zuneColors.mutedMeta,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 28.dp, vertical = 24.dp)
                                    .testTag("artists_search_empty")
                            )
                        }

                        else -> {
                            val rowCount = if (visibleArtists.size > 3) 2 else 1
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = horizontalPadding, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(rowGap, Alignment.CenterVertically),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                for (rowIndex in 0 until rowCount) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(columnGap),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        for (colIndex in 0 until 3) {
                                            val slotIndex = rowIndex * 3 + colIndex
                                            val slotArtist = visibleArtists.getOrNull(slotIndex)
                                            if (slotArtist != null) {
                                                DynamicArtistGridSlot(
                                                    artist = slotArtist,
                                                    isSelected = slotArtist.id in uiState.selectedArtists,
                                                    isTransitioningOut = slotArtist.id in uiState.transitioningArtistIds,
                                                    avatarOuterSize = avatarOuterSize,
                                                    onClick = {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onToggleArtist(slotArtist)
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            } else {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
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
 * Hueco individual de la cuadrícula de 2×3 artistas:
 * Al seleccionar un artista, desaparece suavemente con desvanecimiento (fade-out) y escala,
 * e inserta inmediatamente en esta misma posición un nuevo artista del mismo género con fade-in.
 */
@Composable
private fun DynamicArtistGridSlot(
    artist: SelectableArtist,
    isSelected: Boolean,
    isTransitioningOut: Boolean,
    avatarOuterSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedContent(
        targetState = artist,
        contentKey = { it.id },
        transitionSpec = {
            val enter = fadeIn(
                animationSpec = tween(
                    durationMillis = 320,
                    delayMillis = 130,
                    easing = FastOutSlowInEasing
                )
            ) + scaleIn(
                animationSpec = tween(
                    durationMillis = 320,
                    delayMillis = 130,
                    easing = FastOutSlowInEasing
                ),
                initialScale = 0.84f
            )
            val exit = fadeOut(
                animationSpec = tween(
                    durationMillis = 220,
                    easing = FastOutSlowInEasing
                )
            ) + scaleOut(
                animationSpec = tween(
                    durationMillis = 220,
                    easing = FastOutSlowInEasing
                ),
                targetScale = 0.72f
            )
            (enter togetherWith exit) using SizeTransform(clip = false)
        },
        label = "dynamic_artist_slot_transition",
        modifier = modifier
    ) { animatedArtist ->
        val tileIsSelected = animatedArtist.id == artist.id && isSelected
        val tileIsLeaving = animatedArtist.id == artist.id && isTransitioningOut
        ArtistGridTile(
            artist = animatedArtist,
            isSelected = tileIsSelected,
            isTransitioningOut = tileIsLeaving,
            avatarOuterSize = avatarOuterSize,
            onClick = {
                if (animatedArtist.id == artist.id && !tileIsLeaving) {
                    onClick()
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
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
    isTransitioningOut: Boolean,
    avatarOuterSize: Dp,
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
    val exitScale by animateFloatAsState(
        targetValue = if (isTransitioningOut) 0.88f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "artist_exit_scale"
    )
    val exitAlpha by animateFloatAsState(
        targetValue = if (isTransitioningOut) 0.55f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "artist_exit_alpha"
    )

    val ringSize = avatarOuterSize - 4.dp
    val avatarSize = (avatarOuterSize - 12.dp).coerceAtLeast(70.dp)

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = exitScale
                scaleY = exitScale
                alpha = exitAlpha
            }
            .clip(RoundedCornerShape(16.dp))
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
            modifier = Modifier.size(avatarOuterSize),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(ringSize)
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
                    size = avatarSize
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

        Spacer(modifier = Modifier.height(7.dp))

        Text(
            text = artist.name,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.5.sp,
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
    val sampleArtists = OnboardingViewModel.INITIAL_GRID_ARTISTS
    val preselected = sampleArtists.take(3).associateBy { it.id }
    ZuneTheme {
        ArtistSelectionScreen(
            uiState = ArtistSelectionUiState(
                gridSlots = sampleArtists,
                selectedArtists = preselected
            ),
            onSearchQueryChange = {},
            onToggleArtist = {},
            onContinueClick = {}
        )
    }
}
