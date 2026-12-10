package com.example.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.R
import com.example.ui.components.ZuneLogoMark
import com.example.ui.components.ZuneWordmark
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private const val HERO_COVER_WALL_DURATION_MS = 4_000L
private const val HERO_SUGGESTION_DURATION_MS = 3_000L
private const val HERO_MAX_SUGGESTIONS = 10
private const val MOSAIC_ROTATION_INTERVAL_MS = 1_200L
private const val MOSAIC_ROWS = 3
private const val MOSAIC_SLOTS_PER_ROW = 4
private const val MOSAIC_COPIES_PER_ROW = 3

/**
 * Carrusel Hero automático superior basado en `HorizontalPager`:
 * - Slide 1 (índice 0 — 4 s): Muro mosaico diagonal (-15°) animado con desplazamiento parallax
 *   continuo en filas alternadas, micro-rotación orgánica y cambio dinámico de portadas cada 1.2 s,
 *   manteniendo intacto el bloque editorial "Tu música".
 * - Slides 2..11 (índices 1..10 — 3 s cada uno): Hasta 10 sugerencias inmersivas a sangre completa
 *   con carátula de fondo, píldora de metadatos con indicadores de paginación y bloque inferior con
 *   título, subtítulo y botón de reproducción directa.
 * - Pausa automática mientras el usuario desliza manualmente (`pagerState.isScrollInProgress`)
 *   y retorno cíclico suave al Slide 1 (`animateScrollToPage(0)`) tras la 10.ª sugerencia.
 */
@Composable
fun HomeHeroCarousel(
    slides: List<HeroSlide>,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onPlaySuggestion: (HeroSlide.Suggestion) -> Unit,
    onCoverWallTileClick: (CoverWallTileItem) -> Unit = {},
    coverWallHeaderOverlay: @Composable () -> Unit,
    tabChipsOverlay: @Composable () -> Unit,
    isViewportVisible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val pages = remember(slides) {
        val coverWall = slides.filterIsInstance<HeroSlide.CoverWall>().firstOrNull()
            ?: HeroSlide.CoverWall(durationMs = HERO_COVER_WALL_DURATION_MS)
        val suggestionSlides = slides
            .filterIsInstance<HeroSlide.Suggestion>()
            .take(HERO_MAX_SUGGESTIONS)
        listOf<HeroSlide>(coverWall) + suggestionSlides
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { pages.size }
    )

    // Mantiene el índice válido si la lista de sugerencias cambia al cargarse el feed
    LaunchedEffect(pages.size) {
        if (pagerState.currentPage >= pages.size) {
            pagerState.scrollToPage(0)
        }
    }

    val animConfig = LocalAnimationConfig.current

    // Rotación automática: se pausa cuando el usuario se desplaza hacia abajo o desliza el carrusel
    LaunchedEffect(
        isViewportVisible,
        pagerState.currentPage,
        pagerState.isScrollInProgress,
        pages.size,
        animConfig.enabled,
        animConfig.speedMultiplier
    ) {
        if (!isViewportVisible || pages.size <= 1 || pagerState.isScrollInProgress) return@LaunchedEffect
        val delayMs = if (pagerState.currentPage == 0) {
            HERO_COVER_WALL_DURATION_MS
        } else {
            HERO_SUGGESTION_DURATION_MS
        }
        delay(delayMs)
        if (!pagerState.isScrollInProgress && pages.size > 1) {
            val targetPage = if (pagerState.currentPage >= pages.lastIndex) {
                0
            } else {
                pagerState.currentPage + 1
            }
            if (animConfig.enabled) {
                pagerState.animateScrollToPage(
                    page = targetPage,
                    animationSpec = animConfig.scaledTween(540, FastOutSlowInEasing)
                )
            } else {
                pagerState.scrollToPage(targetPage)
            }
        }
    }

    val backgroundColor = MaterialTheme.colorScheme.background
    val activeSuggestion = pages.getOrNull(pagerState.currentPage) as? HeroSlide.Suggestion
    var lastRenderedSuggestion by remember { mutableStateOf<HeroSlide.Suggestion?>(null) }
    if (activeSuggestion != null) {
        lastRenderedSuggestion = activeSuggestion
    }
    val totalSuggestions = (pages.size - 1).coerceAtLeast(0)
    val activeSuggestionIndex = (pagerState.currentPage - 1).coerceIn(0, (totalSuggestions - 1).coerceAtLeast(0))

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(436.dp)
            .clipToBounds()
            .testTag("home_hero_carousel")
    ) {
        // Carrusel horizontal deslizable (Slide 1 = Muro limpio, Slides 2..11 = 10 Sugerencias inmersivas)
        HorizontalPager(
            state = pagerState,
            key = { index -> pages[index].id },
            modifier = Modifier
                .fillMaxSize()
                .testTag("home_hero_pager")
        ) { pageIndex ->
            when (val slide = pages[pageIndex]) {
                is HeroSlide.CoverWall -> {
                    DiagonalCoverWallSlide(
                        slide = slide,
                        isActive = isViewportVisible && pagerState.currentPage == 0,
                        backgroundColor = backgroundColor,
                        onTileClick = onCoverWallTileClick
                    )
                }
                is HeroSlide.Suggestion -> {
                    SuggestionFullBleedArtwork(
                        suggestion = slide,
                        backgroundColor = backgroundColor
                    )
                }
            }
        }

        // Encabezado flotante: Logo Zune + "zune" a la izquierda; Búsqueda y Ajustes a la derecha
        HeroFloatingHeader(
            onSearchClick = onSearchClick,
            onSettingsClick = onSettingsClick,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        )

        // Bloque inferior anclado: Slide 1 conserva "Tu música" intacto; Slides 2..11 muestran la sugerencia inmersiva
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AnimatedContent(
                targetState = activeSuggestion != null,
                transitionSpec = {
                    if (!animConfig.enabled) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(animationSpec = animConfig.scaledTween(280, FastOutSlowInEasing)) +
                            slideInVertically(
                                animationSpec = animConfig.scaledTween(280, FastOutSlowInEasing),
                                initialOffsetY = { it / 8 }
                            )) togetherWith fadeOut(
                            animationSpec = animConfig.scaledTween(190, FastOutSlowInEasing)
                        )
                    }
                },
                label = "hero_editorial_or_suggestion_switch",
                modifier = Modifier.fillMaxWidth()
            ) { showingSuggestion ->
                if (!showingSuggestion) {
                    coverWallHeaderOverlay()
                } else {
                    val displaySuggestion = activeSuggestion ?: lastRenderedSuggestion
                    if (displaySuggestion != null) {
                        HeroImmersiveSuggestionFooter(
                            suggestion = displaySuggestion,
                            activeSuggestionIndex = activeSuggestionIndex,
                            totalSuggestions = totalSuggestions,
                            onPlayClick = { onPlaySuggestion(displaySuggestion) }
                        )
                    }
                }
            }

            tabChipsOverlay()
        }
    }
}

@Composable
private fun HeroFloatingHeader(
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = ZuneTheme.colors.isDark
    val buttonContainer = if (isDark) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.86f)
    } else {
        Color.White.copy(alpha = 0.94f)
    }
    val buttonIconTint = if (isDark) Color.White else Color(0xFF1A1A1F)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ZuneLogoMark(
                size = 26.dp
            )
            ZuneWordmark(
                fontSize = 22.sp,
                color = if (isDark) Color.White else Color(0xFF18181B)
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FloatingHeaderCircleButton(
                onClick = onSearchClick,
                containerColor = buttonContainer,
                testTag = "home_search_button"
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.content_desc_search),
                    tint = buttonIconTint,
                    modifier = Modifier.size(21.dp)
                )
            }
            FloatingHeaderCircleButton(
                onClick = onSettingsClick,
                containerColor = buttonContainer,
                testTag = "home_settings_button"
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.content_desc_settings),
                    tint = buttonIconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun FloatingHeaderCircleButton(
    onClick: () -> Unit,
    containerColor: Color,
    testTag: String,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(42.dp),
            shape = CircleShape,
            color = containerColor,
            shadowElevation = 4.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                content()
            }
        }
    }
}

/**
 * Slide 1 (4 s): Muro mosaico animado estilo Zune clásico:
 * 1. Cuadrícula inclinada en diagonal (~-15°) con filas alternadas en desplazamiento parallax
 *    continuo (filas impares hacia la izquierda, fila par hacia la derecha).
 * 2. Micro-rotación orgánica (-2.5° a +2.5°) y escala sutil (0.98f a 1.03f) desfasadas por celda.
 * 3. Cambio dinámico escalonado de 2–3 portadas cada 1.2 s (Crossfade + giro sutil en eje Y)
 *    rotando entre álbumes locales, artistas favoritos y sugerencias de YouTube Music.
 * 4. Tocar cualquier carátula reproduce inmediatamente su álbum o pista en `ZunePlayerController`.
 */
@Composable
private fun DiagonalCoverWallSlide(
    slide: HeroSlide.CoverWall,
    isActive: Boolean,
    backgroundColor: Color,
    onTileClick: (CoverWallTileItem) -> Unit
) {
    val tileSize = 128.dp
    val tileSpacing = 14.dp
    val density = LocalDensity.current
    val cycleWidthPx = with(density) { (tileSize + tileSpacing).toPx() * MOSAIC_SLOTS_PER_ROW }

    val effectivePool = remember(slide.tiles, slide.artworkUris) {
        when {
            slide.tiles.isNotEmpty() -> slide.tiles
            slide.artworkUris.isNotEmpty() -> slide.artworkUris.mapIndexed { idx, uri ->
                CoverWallTileItem(
                    id = "wall_uri_$idx",
                    title = "Carátula en rotación ${idx + 1}",
                    artworkUri = uri,
                    fallbackStyleIndex = idx
                )
            }
            else -> List(12) { idx ->
                CoverWallTileItem(
                    id = "wall_editorial_$idx",
                    title = "En rotación ${idx + 1}",
                    artworkUri = null,
                    fallbackStyleIndex = idx
                )
            }
        }
    }

    val totalLogicalCells = MOSAIC_ROWS * MOSAIC_SLOTS_PER_ROW
    val cellPoolIndices = remember(effectivePool.size) {
        mutableStateListOf<Int>().apply {
            for (cell in 0 until totalLogicalCells) {
                add(cell % effectivePool.size)
            }
        }
    }
    val cellFlipGenerations = remember {
        mutableStateListOf<Int>().apply {
            repeat(totalLogicalCells) { add(0) }
        }
    }

    // Cambio dinámico de 2 o 3 portadas cada 1.2 segundos de forma escalonada mientras Slide 1 está activo
    LaunchedEffect(isActive, effectivePool.size) {
        if (!isActive || effectivePool.size <= 1) return@LaunchedEffect
        var tick = 0
        while (true) {
            delay(MOSAIC_ROTATION_INTERVAL_MS)
            val batchCount = if (tick % 2 == 0) 3 else 2
            val selectedCells = (0 until batchCount).map { step ->
                (tick * 3 + step * 5) % totalLogicalCells
            }.distinct()

            selectedCells.forEachIndexed { order, cellIdx ->
                if (order > 0) delay(110L)
                val currentPoolIdx = cellPoolIndices[cellIdx]
                val currentlyVisible = cellPoolIndices.toSet()
                val nextPoolIdx = if (effectivePool.size > totalLogicalCells) {
                    val hiddenCandidates = (0 until effectivePool.size).filter { it !in currentlyVisible }
                    if (hiddenCandidates.isNotEmpty()) {
                        hiddenCandidates[(tick + order * 3 + cellIdx) % hiddenCandidates.size]
                    } else {
                        (currentPoolIdx + 1) % effectivePool.size
                    }
                } else {
                    val stride = 1 + ((tick + order) % (effectivePool.size - 1).coerceAtLeast(1))
                    (currentPoolIdx + stride) % effectivePool.size
                }
                cellPoolIndices[cellIdx] = nextPoolIdx
                cellFlipGenerations[cellIdx] = cellFlipGenerations[cellIdx] + 1
            }
            tick++
        }
    }

    // Transiciones continuas infinitas leídas exclusivamente dentro de graphicsLayer (fase de dibujo):
    // 0 recomposiciones por fotograma, y completamente pausadas cuando el Hero no está visible.
    val animConfig = LocalAnimationConfig.current
    val staticZeroState = remember { mutableStateOf(0f) }
    val oddRowTopProgressState: androidx.compose.runtime.State<Float>
    val evenRowMiddleProgressState: androidx.compose.runtime.State<Float>
    val oddRowBottomProgressState: androidx.compose.runtime.State<Float>
    if (isActive && animConfig.enabled) {
        val infiniteTransition = rememberInfiniteTransition(label = "zune_mosaic_infinite")
        oddRowTopProgressState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = animConfig.scaledDuration(22_000).coerceAtLeast(1000), easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "zune_mosaic_row_top_marquee"
        )
        evenRowMiddleProgressState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = animConfig.scaledDuration(26_000).coerceAtLeast(1000), easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "zune_mosaic_row_middle_marquee"
        )
        oddRowBottomProgressState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = animConfig.scaledDuration(24_500).coerceAtLeast(1000), easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "zune_mosaic_row_bottom_marquee"
        )
    } else {
        oddRowTopProgressState = staticZeroState
        evenRowMiddleProgressState = staticZeroState
        oddRowBottomProgressState = staticZeroState
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor)
            .testTag("hero_slide_cover_wall")
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .wrapContentWidth(unbounded = true)
                .graphicsLayer {
                    rotationZ = -15f
                    scaleX = 1.15f
                    scaleY = 1.15f
                    translationY = -20f
                },
            verticalArrangement = Arrangement.spacedBy(tileSpacing),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            for (row in 0 until MOSAIC_ROWS) {
                Row(
                    modifier = Modifier
                        .wrapContentWidth(unbounded = true)
                        .graphicsLayer {
                            translationX = when (row) {
                                0 -> (0.5f - oddRowTopProgressState.value) * cycleWidthPx
                                1 -> (evenRowMiddleProgressState.value - 0.5f) * cycleWidthPx
                                else -> (0.5f - oddRowBottomProgressState.value) * cycleWidthPx
                            }
                        },
                    horizontalArrangement = Arrangement.spacedBy(tileSpacing),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val totalTilesInRow = MOSAIC_SLOTS_PER_ROW * MOSAIC_COPIES_PER_ROW
                    for (col in 0 until totalTilesInRow) {
                        val slot = col % MOSAIC_SLOTS_PER_ROW
                        val logicalCellIndex = row * MOSAIC_SLOTS_PER_ROW + slot
                        val poolIdx = cellPoolIndices[logicalCellIndex].coerceIn(0, effectivePool.lastIndex)
                        val tile = effectivePool[poolIdx]
                        val flipGeneration = cellFlipGenerations[logicalCellIndex]

                        AnimatedCoverWallTile(
                            tile = tile,
                            flipGeneration = flipGeneration,
                            onClick = { onTileClick(tile) },
                            modifier = Modifier
                                .size(tileSize)
                                .testTag("cover_wall_tile_${row}_$col")
                        )
                    }
                }
            }
        }

        // Degradado superior suave para legibilidad del header flotante
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            backgroundColor.copy(alpha = 0.78f),
                            backgroundColor.copy(alpha = 0.30f),
                            Color.Transparent
                        )
                    )
                )
        )

        // Degradado inferior hacia el fondo editorial ("Tu música" + chips)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color.Transparent,
                            0.42f to backgroundColor.copy(alpha = 0.72f),
                            0.74f to backgroundColor.copy(alpha = 0.96f),
                            1.00f to backgroundColor
                        )
                    )
                )
        )
    }
}

/**
 * Fondo inmersivo a sangre completa para Slides 2..11 (Sugerencias de YouTube Music / Biblioteca),
 * con velos degradados superior e inferior adaptados al tema activo (Claro, Pizarra y AMOLED).
 */
@Composable
private fun SuggestionFullBleedArtwork(
    suggestion: HeroSlide.Suggestion,
    backgroundColor: Color
) {
    val context = LocalContext.current
    val isDark = ZuneTheme.colors.isDark

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("hero_slide_suggestion_${suggestion.id}")
    ) {
        EditorialArtworkCanvas(
            styleIndex = suggestion.accentIndex + 1,
            modifier = Modifier.fillMaxSize()
        )
        if (!suggestion.artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(suggestion.artworkUri)
                    .crossfade(true)
                    .build(),
                contentDescription = suggestion.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Degradado superior suave para legibilidad del logo "zune" y los botones del encabezado
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            backgroundColor.copy(alpha = if (isDark) 0.84f else 0.86f),
                            backgroundColor.copy(alpha = if (isDark) 0.36f else 0.42f),
                            Color.Transparent
                        )
                    )
                )
        )

        // Degradado inferior inmersivo que garantiza lectura nítida de la píldora, título, subtítulo y chips
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(252.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color.Transparent,
                            0.30f to backgroundColor.copy(alpha = if (isDark) 0.46f else 0.56f),
                            0.62f to backgroundColor.copy(alpha = if (isDark) 0.86f else 0.90f),
                            0.84f to backgroundColor.copy(alpha = 0.97f),
                            1.00f to backgroundColor
                        )
                    )
                )
        )
    }
}

/**
 * Bloque inferior inmersivo para los Slides 2..11:
 * - Píldora translúcida alineada a la izquierda con metadato en monospace (ej. "18 pistas")
 *   e indicadores de paginación con píldora activa en el color de acento del tema.
 * - Bloque editorial principal con título destacado y subtítulo a la izquierda, acompañado
 *   de un botón píldora de reproducción directa ("Reproducir") a la derecha.
 */
@Composable
private fun HeroImmersiveSuggestionFooter(
    suggestion: HeroSlide.Suggestion,
    activeSuggestionIndex: Int,
    totalSuggestions: Int,
    onPlayClick: () -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val isDark = zuneColors.isDark
    val pillBackground = if (isDark) {
        MaterialTheme.colorScheme.background.copy(alpha = 0.58f)
    } else {
        Color.White.copy(alpha = 0.86f)
    }
    val pillBorderColor = if (isDark) {
        Color.White.copy(alpha = 0.18f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.72f)
    }
    val pillMetaTextColor = if (isDark) {
        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.86f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val inactiveDotColor = if (isDark) {
        Color.White.copy(alpha = 0.36f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)
    }
    val subtitleColor = if (isDark) {
        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
    } else {
        zuneColors.mutedMeta
    }
    val playButtonFill = zuneColors.accentColor.deepColor

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .testTag("hero_suggestion_play_card"),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Píldora de metadatos en monospace + indicadores de paginación
        Surface(
            shape = CircleShape,
            color = pillBackground,
            border = BorderStroke(0.8.dp, pillBorderColor),
            modifier = Modifier.testTag("hero_suggestion_meta_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val animConfig = LocalAnimationConfig.current
                AnimatedContent(
                    targetState = suggestion.badgeMeta.ifBlank {
                        if (suggestion.type == HeroSuggestionType.PLAYLIST) {
                            stringResource(R.string.home_hero_playlist_type)
                        } else {
                            stringResource(R.string.home_hero_song_type)
                        }
                    },
                    transitionSpec = {
                        if (!animConfig.enabled) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            fadeIn(animConfig.scaledTween(200)) togetherWith fadeOut(animConfig.scaledTween(140))
                        }
                    },
                    label = "hero_immersive_pill_meta_transition"
                ) { metaLabel ->
                    Text(
                        text = metaLabel,
                        fontFamily = ZuneMonoFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.5.sp,
                        letterSpacing = 0.3.sp,
                        color = pillMetaTextColor,
                        maxLines = 1
                    )
                }

                if (totalSuggestions > 0) {
                    HeroSuggestionPageDots(
                        activeIndex = activeSuggestionIndex,
                        count = totalSuggestions.coerceAtMost(HERO_MAX_SUGGESTIONS),
                        activeColor = zuneColors.accentMagenta,
                        inactiveColor = inactiveDotColor
                    )
                }
            }
        }

        // Bloque principal: Título + Subtítulo a la izquierda y botón píldora "Reproducir" a la derecha
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val footerAnimConfig = LocalAnimationConfig.current
            AnimatedContent(
                targetState = suggestion,
                contentKey = { it.id },
                transitionSpec = {
                    if (!footerAnimConfig.enabled) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(footerAnimConfig.scaledTween(240, FastOutSlowInEasing)) togetherWith
                            fadeOut(footerAnimConfig.scaledTween(160, FastOutSlowInEasing))
                    }
                },
                label = "hero_immersive_title_transition",
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onPlayClick)
            ) { item ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = item.title,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 27.sp,
                        lineHeight = 31.sp,
                        letterSpacing = (-0.6).sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("hero_suggestion_title")
                    )
                    Text(
                        text = item.subtitle,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("hero_suggestion_subtitle")
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .height(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onPlayClick)
                    .testTag("hero_suggestion_play_button"),
                shape = CircleShape,
                color = playButtonFill,
                shadowElevation = if (isDark) 6.dp else 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, end = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.home_hero_play_cta),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.5.sp,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroSuggestionPageDots(
    activeIndex: Int,
    count: Int,
    activeColor: Color,
    inactiveColor: Color
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val visibleDots = count.coerceAtMost(5)
        val mappedActive = if (count <= visibleDots) {
            activeIndex.coerceIn(0, visibleDots - 1)
        } else {
            ((activeIndex.toFloat() / (count - 1).coerceAtLeast(1)) * (visibleDots - 1))
                .toInt()
                .coerceIn(0, visibleDots - 1)
        }
        val dotAnimConfig = LocalAnimationConfig.current
        for (i in 0 until visibleDots) {
            val isCurrent = i == mappedActive
            val dotWidth by animateDpAsState(
                targetValue = if (isCurrent) 18.dp else 6.dp,
                animationSpec = dotAnimConfig.scaledTween(220, FastOutSlowInEasing),
                label = "hero_dot_width_$i"
            )
            Box(
                modifier = Modifier
                    .width(dotWidth)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(if (isCurrent) activeColor else inactiveColor)
            )
        }
    }
}

@Composable
private fun AnimatedCoverWallTile(
    tile: CoverWallTileItem,
    flipGeneration: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val animConfig = LocalAnimationConfig.current
    val shape = remember { RoundedCornerShape(22.dp) }
    val flipScale = remember { Animatable(1f) }

    LaunchedEffect(flipGeneration, animConfig.enabled, animConfig.speedMultiplier) {
        if (flipGeneration > 0 && animConfig.enabled) {
            flipScale.animateTo(
                targetValue = 0.95f,
                animationSpec = animConfig.scaledTween(140, FastOutSlowInEasing)
            )
            flipScale.animateTo(
                targetValue = 1f,
                animationSpec = animConfig.scaledSpring(dampingRatio = 0.76f, stiffness = 360f)
            )
        } else if (flipScale.value != 1f) {
            flipScale.snapTo(1f)
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                val s = flipScale.value
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), shape)
            .clickable(onClick = onClick)
    ) {
        EditorialArtworkCanvas(
            styleIndex = tile.fallbackStyleIndex,
            modifier = Modifier.fillMaxSize()
        )
        if (!tile.artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(tile.artworkUri)
                    .size(256)
                    .crossfade(140)
                    .build(),
                contentDescription = tile.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Ecualizador animado de 3 barras verticales con degradado Zune (#EC008C -> #F7941D)
 * para la pista actualmente activa en "Escuchado recientemente".
 * Lee las animaciones exclusivamente dentro del bloque `Canvas` para 0 recomposiciones por frame.
 */
@Composable
fun AnimatedZuneEqualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barWidth: Dp = 3.dp
) {
    val animConfig = LocalAnimationConfig.current
    val bar1State: androidx.compose.runtime.State<Float>
    val bar2State: androidx.compose.runtime.State<Float>
    val bar3State: androidx.compose.runtime.State<Float>
    if (isPlaying && animConfig.enabled) {
        val transition = rememberInfiniteTransition(label = "zune_eq_transition")
        bar1State = transition.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(animConfig.scaledDuration(420).coerceAtLeast(80), easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar_1"
        )
        bar2State = transition.animateFloat(
            initialValue = 0.90f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(animConfig.scaledDuration(340).coerceAtLeast(80), easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar_2"
        )
        bar3State = transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.88f,
            animationSpec = infiniteRepeatable(
                animation = tween(animConfig.scaledDuration(500).coerceAtLeast(80), easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_bar_3"
        )
    } else {
        bar1State = remember { mutableStateOf(0.35f) }
        bar2State = remember { mutableStateOf(0.58f) }
        bar3State = remember { mutableStateOf(0.40f) }
    }
    val brush = remember {
        Brush.verticalGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
    }

    Canvas(modifier = modifier.size(width = 16.dp, height = 16.dp)) {
        val bw = barWidth.toPx()
        val gap = (size.width - bw * 3f) / 2f
        val f0 = bar1State.value
        val f1 = bar2State.value
        val f2 = bar3State.value
        for (index in 0..2) {
            val fraction = when (index) {
                0 -> f0
                1 -> f1
                else -> f2
            }
            val h = (size.height * fraction).coerceAtLeast(bw)
            val left = index * (bw + gap)
            drawRoundRect(
                brush = brush,
                topLeft = Offset(left, size.height - h),
                size = Size(bw, h),
                cornerRadius = CornerRadius(bw / 2f, bw / 2f)
            )
        }
    }
}

/**
 * Portadas editoriales Zune generadas en Canvas como respaldo elegante cuando aún no hay carátula externa
 * o en modo offline sin metadatos incrustados.
 */
@Composable
fun EditorialArtworkCanvas(
    styleIndex: Int,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        when (Math.floorMod(styleIndex, 6)) {
            0 -> drawNeonRibbonCover()
            1 -> drawConcertSilhouetteCover()
            2 -> drawPastelArchesCover()
            3 -> drawSunlitHorizonCover()
            4 -> drawVinylAuraCreamCover()
            else -> drawMagentaEclipseCover()
        }
    }
}

private fun DrawScope.drawVinylAuraCreamCover() {
    drawRect(
        brush = Brush.linearGradient(
            listOf(Color(0xFFF6F2EC), Color(0xFFE6DFD5))
        )
    )
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFDF7959),
                Color(0xFFD65194),
                Color(0x66F7941D),
                Color.Transparent
            ),
            center = center,
            radius = size.minDimension * 0.42f
        ),
        center = center,
        radius = size.minDimension * 0.42f
    )
    drawCircle(
        color = Color(0xFFD36A5C),
        radius = size.minDimension * 0.16f,
        center = center
    )
}

private fun DrawScope.drawConcertSilhouetteCover() {
    drawRect(
        brush = Brush.verticalGradient(
            listOf(Color(0xFF3A2D33), Color(0xFF231820), Color(0xFF140C12))
        )
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0x88FFBE85), Color(0x33EC008C), Color.Transparent),
            center = Offset(size.width * 0.52f, size.height * 0.36f),
            radius = size.maxDimension * 0.6f
        ),
        center = Offset(size.width * 0.52f, size.height * 0.36f),
        radius = size.maxDimension * 0.6f
    )
    drawRoundRect(
        color = Color(0xDD0D080C),
        topLeft = Offset(size.width * 0.42f, size.height * 0.36f),
        size = Size(size.width * 0.17f, size.height * 0.55f),
        cornerRadius = CornerRadius(18f, 18f)
    )
    drawCircle(
        color = Color(0xDD0D080C),
        radius = size.minDimension * 0.10f,
        center = Offset(size.width * 0.50f, size.height * 0.25f)
    )
}

private fun DrawScope.drawPastelArchesCover() {
    drawRect(
        brush = Brush.verticalGradient(
            listOf(Color(0xFFDCE6EC), Color(0xFFEBDAD4), Color(0xFFD7B7B0))
        )
    )
    drawRoundRect(
        color = Color(0xFFCAA59E),
        topLeft = Offset(size.width * 0.18f, size.height * 0.28f),
        size = Size(size.width * 0.64f, size.height * 0.72f),
        cornerRadius = CornerRadius(size.width * 0.32f, size.width * 0.32f)
    )
    drawRoundRect(
        color = Color(0xFFE8C8BE),
        topLeft = Offset(size.width * 0.32f, size.height * 0.44f),
        size = Size(size.width * 0.36f, size.height * 0.56f),
        cornerRadius = CornerRadius(size.width * 0.18f, size.width * 0.18f)
    )
}

private fun DrawScope.drawSunlitHorizonCover() {
    drawRect(
        brush = Brush.verticalGradient(
            listOf(Color(0xFFCCB8BE), Color(0xFFF6D5B4), Color(0xFFE49D7E), Color(0xFF9E7B7F))
        )
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xCCFFF4E0), Color(0x44F7941D), Color.Transparent),
            center = Offset(size.width * 0.62f, size.height * 0.44f),
            radius = size.minDimension * 0.42f
        ),
        center = Offset(size.width * 0.62f, size.height * 0.44f),
        radius = size.minDimension * 0.42f
    )
}

private fun DrawScope.drawNeonRibbonCover() {
    drawRect(
        brush = Brush.linearGradient(
            listOf(Color(0xFF140914), Color(0xFF280D24), Color(0xFF100712))
        )
    )
    val path = Path().apply {
        moveTo(0f, size.height * 0.78f)
        cubicTo(
            size.width * 0.30f, size.height * 0.22f,
            size.width * 0.62f, size.height * 0.85f,
            size.width, size.height * 0.18f
        )
    }
    drawPath(
        path = path,
        brush = Brush.horizontalGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange)),
        style = Stroke(width = size.minDimension * 0.14f, cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawMagentaEclipseCover() {
    drawRect(
        brush = Brush.linearGradient(
            listOf(Color(0xFF2E0B24), Color(0xFF7A0D4E), Color(0xFFC94B2B))
        )
    )
    drawCircle(
        color = Color(0x44FFFFFF),
        radius = size.minDimension * 0.30f,
        center = Offset(size.width * 0.5f, size.height * 0.5f),
        style = Stroke(width = 6f)
    )
}
