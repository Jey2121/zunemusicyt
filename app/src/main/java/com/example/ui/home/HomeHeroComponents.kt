package com.example.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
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
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.LocalIsObscuredByPlayer
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode
import com.example.ui.theme.rememberIsLifecycleResumed
import kotlinx.coroutines.delay
import kotlin.math.PI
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
    val isObscuredByPlayer = LocalIsObscuredByPlayer.current
    val isLifecycleResumed = rememberIsLifecycleResumed()
    val isHeroActive = isViewportVisible && !isObscuredByPlayer && isLifecycleResumed

    // Rotación automática: se pausa cuando el usuario hace scroll hacia abajo, desliza el carrusel,
    // abre NowPlayingScreen o la app pierde el estado RESUMED.
    LaunchedEffect(
        isHeroActive,
        pagerState.currentPage,
        pagerState.isScrollInProgress,
        pages.size,
        animConfig.enabled,
        animConfig.speedMultiplier
    ) {
        if (!isHeroActive || pages.size <= 1 || pagerState.isScrollInProgress) return@LaunchedEffect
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
                        isActive = isHeroActive && pagerState.currentPage == 0,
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

        // Encabezado flotante equilibrado: Logo Zune a la izquierda, píldora Buscar al centro y Config → a la derecha
        HeroFloatingHeader(
            onSearchClick = onSearchClick,
            onSettingsClick = onSettingsClick,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp)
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
    val zuneColors = ZuneTheme.colors
    val isDark = zuneColors.isDark
    val searchContentDesc = stringResource(R.string.content_desc_search)
    val settingsContentDesc = stringResource(R.string.content_desc_settings)

    val brandTextColor = if (isDark) Color.White else Color(0xFF141418)
    val searchPillBg = when (zuneColors.themeMode) {
        ZuneThemeMode.LIGHT -> Color(0xFF141416)
        ZuneThemeMode.SLATE -> Color(0xFF1C1E26)
        ZuneThemeMode.AMOLED -> Color(0xFF18181C)
    }
    val searchPillBorder = if (isDark) {
        BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    } else {
        null
    }
    val searchIconTint = zuneColors.accentMagenta

    val configTextColor = if (isDark) Color.White else Color(0xFF141418)
    val configTextShadow = if (isDark) {
        Shadow(
            color = Color.Black.copy(alpha = 0.55f),
            offset = Offset(0f, 1f),
            blurRadius = 6f
        )
    } else {
        Shadow(
            color = Color.White.copy(alpha = 0.78f),
            offset = Offset(0f, 1f),
            blurRadius = 6f
        )
    }
    val configArrowTint = when (zuneColors.accentColor) {
        ZuneAccentColor.MAGENTA -> ZunePalette.Coral
        ZuneAccentColor.CORAL -> ZunePalette.Orange
        ZuneAccentColor.ORANGE -> ZunePalette.Orange
        ZuneAccentColor.GRAY -> ZunePalette.Gray
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val isCompactWidth = maxWidth < 340.dp
        val isUltraNarrow = maxWidth < 296.dp
        val logoSize = if (isCompactWidth) 22.dp else 25.dp
        val wordmarkFontSize = if (isCompactWidth) 18.sp else 20.sp
        val pillHorizontalPadding = if (isCompactWidth) 12.dp else 16.dp
        val configFontSize = if (isCompactWidth) 14.sp else 15.5.sp

        val brandSlot: @Composable () -> Unit = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 6.dp else 7.dp)
            ) {
                ZuneLogoMark(size = logoSize)
                ZuneWordmark(
                    fontSize = wordmarkFontSize,
                    color = brandTextColor
                )
            }
        }

        val searchPillSlot: @Composable () -> Unit = {
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onSearchClick)
                    .semantics(mergeDescendants = true) {
                        contentDescription = searchContentDesc
                    }
                    .testTag("home_search_button"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.height(40.dp),
                    shape = CircleShape,
                    color = searchPillBg,
                    border = searchPillBorder,
                    shadowElevation = if (isDark) 4.dp else 6.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = pillHorizontalPadding),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = searchIconTint,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.home_header_search),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = if (isCompactWidth) 13.sp else 14.sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        val configSlot: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onSettingsClick)
                    .padding(horizontal = 6.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = settingsContentDesc
                    }
                    .testTag("home_settings_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_header_config),
                    style = TextStyle(
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = configFontSize,
                        color = configTextColor,
                        shadow = configTextShadow
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = configArrowTint,
                    modifier = Modifier.size(if (isCompactWidth) 16.dp else 18.dp)
                )
            }
        }

        if (isUltraNarrow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                brandSlot()
                searchPillSlot()
                configSlot()
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Box(modifier = Modifier.align(Alignment.CenterStart)) {
                    brandSlot()
                }
                Box(modifier = Modifier.align(Alignment.Center)) {
                    searchPillSlot()
                }
                Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                    configSlot()
                }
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

    val animConfig = LocalAnimationConfig.current
    val isMotionActive = isActive && animConfig.enabled

    // Cambio dinámico de 2 o 3 portadas cada 1.2 segundos de forma escalonada mientras Slide 1 está activo
    LaunchedEffect(isMotionActive, effectivePool.size) {
        if (!isMotionActive || effectivePool.size <= 1) return@LaunchedEffect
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

    // Fases continuas leídas exclusivamente dentro de graphicsLayer (fase de dibujo):
    // 0 recomposiciones por fotograma, pausa total al ocultar/minimizar y reanudación sin saltos.
    val oddRowTopProgress = remember { mutableFloatStateOf(0f) }
    val evenRowMiddleProgress = remember { mutableFloatStateOf(0f) }
    val oddRowBottomProgress = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isMotionActive, animConfig.effectiveMultiplier) {
        if (!isMotionActive) return@LaunchedEffect
        val topCycleNs = animConfig.scaledDuration(22_000).coerceAtLeast(1000) * 1_000_000f
        val midCycleNs = animConfig.scaledDuration(26_000).coerceAtLeast(1000) * 1_000_000f
        val botCycleNs = animConfig.scaledDuration(24_500).coerceAtLeast(1000) * 1_000_000f
        var lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dtNs = (frameNanos - lastFrameNanos).coerceIn(0L, 64_000_000L)
                    oddRowTopProgress.floatValue = (oddRowTopProgress.floatValue + dtNs / topCycleNs) % 1f
                    evenRowMiddleProgress.floatValue = (evenRowMiddleProgress.floatValue + dtNs / midCycleNs) % 1f
                    oddRowBottomProgress.floatValue = (oddRowBottomProgress.floatValue + dtNs / botCycleNs) % 1f
                }
                lastFrameNanos = frameNanos
            }
        }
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
                                0 -> (0.5f - oddRowTopProgress.floatValue) * cycleWidthPx
                                1 -> (evenRowMiddleProgress.floatValue - 0.5f) * cycleWidthPx
                                else -> (0.5f - oddRowBottomProgress.floatValue) * cycleWidthPx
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
    val isDark = ZuneTheme.colors.isDark
    val topScrimBrush = remember(backgroundColor, isDark) {
        Brush.verticalGradient(
            colors = listOf(
                backgroundColor.copy(alpha = if (isDark) 0.84f else 0.86f),
                backgroundColor.copy(alpha = if (isDark) 0.36f else 0.42f),
                Color.Transparent
            )
        )
    }
    val bottomScrimBrush = remember(backgroundColor, isDark) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.30f to backgroundColor.copy(alpha = if (isDark) 0.46f else 0.56f),
                0.62f to backgroundColor.copy(alpha = if (isDark) 0.86f else 0.90f),
                0.84f to backgroundColor.copy(alpha = 0.97f),
                1.00f to backgroundColor
            )
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .testTag("hero_slide_suggestion_${suggestion.id}")
    ) {
        val artworkRequest = rememberZuneImageRequest(
            data = suggestion.artworkUri,
            width = maxWidth.coerceAtMost(640.dp).coerceAtLeast(320.dp),
            height = maxHeight.coerceAtLeast(436.dp)
        )
        EditorialArtworkCanvas(
            styleIndex = suggestion.accentIndex + 1,
            modifier = Modifier.fillMaxSize()
        )
        if (artworkRequest != null) {
            AsyncImage(
                model = artworkRequest,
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
                .background(topScrimBrush)
        )

        // Degradado inferior inmersivo que garantiza lectura nítida de la píldora, título, subtítulo y chips
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(252.dp)
                .align(Alignment.BottomCenter)
                .background(bottomScrimBrush)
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
    val visibleDots = count.coerceAtMost(5)
    if (visibleDots <= 0) return

    val mappedActive = if (count <= visibleDots) {
        activeIndex.coerceIn(0, visibleDots - 1)
    } else {
        ((activeIndex.toFloat() / (count - 1).coerceAtLeast(1)) * (visibleDots - 1))
            .toInt()
            .coerceIn(0, visibleDots - 1)
    }
    val dotAnimConfig = LocalAnimationConfig.current
    val dotProgressStates = List(visibleDots) { i ->
        animateFloatAsState(
            targetValue = if (i == mappedActive) 1f else 0f,
            animationSpec = dotAnimConfig.scaledTween(220, FastOutSlowInEasing),
            label = "hero_dot_progress_$i"
        )
    }

    // Ancho fijo constante (1 punto activo de 18dp + (N-1) inactivos de 6dp + (N-1) espacios de 5dp)
    // para evitar relayout por fotograma; las lecturas ocurren exclusivamente en drawBehind.
    val totalWidth = 18.dp + 11.dp * (visibleDots - 1)
    Spacer(
        modifier = Modifier
            .size(width = totalWidth, height = 6.dp)
            .drawBehind {
                val inactiveWidthPx = 6.dp.toPx()
                val activeWidthPx = 18.dp.toPx()
                val widthDeltaPx = activeWidthPx - inactiveWidthPx
                val gapPx = 5.dp.toPx()
                val corner = CornerRadius(size.height * 0.5f, size.height * 0.5f)

                var x = 0f
                for (i in 0 until visibleDots) {
                    val progress = dotProgressStates[i].value.coerceIn(0f, 1f)
                    val dotWidthPx = inactiveWidthPx + widthDeltaPx * progress
                    val dotColor = lerp(inactiveColor, activeColor, progress)
                    drawRoundRect(
                        color = dotColor,
                        topLeft = Offset(x, 0f),
                        size = Size(dotWidthPx, size.height),
                        cornerRadius = corner
                    )
                    x += dotWidthPx + gapPx
                }
            }
    )
}

@Composable
private fun AnimatedCoverWallTile(
    tile: CoverWallTileItem,
    flipGeneration: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val animConfig = LocalAnimationConfig.current
    val shape = remember { RoundedCornerShape(22.dp) }
    val flipScale = remember { Animatable(1f) }
    val targetDecodePx = remember(density) {
        with(density) { 112.dp.roundToPx().coerceIn(128, 224) }
    }
    val imageRequest = remember(context, tile.artworkUri, targetDecodePx) {
        tile.artworkUri?.takeIf { it.isNotBlank() }?.let { uri ->
            ImageRequest.Builder(context)
                .data(uri)
                .size(targetDecodePx)
                .crossfade(140)
                .build()
        }
    }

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
                this.shape = shape
                clip = true
            }
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), shape)
            .clickable(onClick = onClick)
    ) {
        EditorialArtworkCanvas(
            styleIndex = tile.fallbackStyleIndex,
            modifier = Modifier.fillMaxSize()
        )
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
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
 * Cachea el degradado y medidas en `drawWithCache` y lee la animación solo en fase de dibujo.
 */
@Composable
fun AnimatedZuneEqualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barWidth: Dp = 3.dp
) {
    val animConfig = LocalAnimationConfig.current
    val isObscuredByPlayer = LocalIsObscuredByPlayer.current
    val isLifecycleResumed = rememberIsLifecycleResumed()
    val isMotionActive = isPlaying && animConfig.enabled && !isObscuredByPlayer && isLifecycleResumed

    val bar1 = remember { mutableFloatStateOf(0.35f) }
    val bar2 = remember { mutableFloatStateOf(0.58f) }
    val bar3 = remember { mutableFloatStateOf(0.40f) }
    val phases = remember { floatArrayOf(0.0f, 1.4f, 0.7f) }

    LaunchedEffect(isPlaying, animConfig.enabled, isMotionActive, animConfig.effectiveMultiplier) {
        if (!isPlaying || !animConfig.enabled) {
            bar1.floatValue = 0.35f
            bar2.floatValue = 0.58f
            bar3.floatValue = 0.40f
            return@LaunchedEffect
        }
        if (!isMotionActive) {
            // Congela las fases actuales sin ejecutar callbacks de frame mientras está oculto o en segundo plano
            return@LaunchedEffect
        }
        val period1Ns = animConfig.scaledDuration(840).coerceAtLeast(160) * 1_000_000f
        val period2Ns = animConfig.scaledDuration(680).coerceAtLeast(160) * 1_000_000f
        val period3Ns = animConfig.scaledDuration(1000).coerceAtLeast(160) * 1_000_000f
        val twoPi = (2.0 * PI).toFloat()
        var lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dtNs = (frameNanos - lastFrameNanos).coerceIn(0L, 64_000_000L)
                    phases[0] = (phases[0] + twoPi * (dtNs / period1Ns)) % twoPi
                    phases[1] = (phases[1] + twoPi * (dtNs / period2Ns)) % twoPi
                    phases[2] = (phases[2] + twoPi * (dtNs / period3Ns)) % twoPi
                    bar1.floatValue = 0.28f + 0.67f * (0.5f - 0.5f * cos(phases[0]))
                    bar2.floatValue = 0.25f + 0.65f * (0.5f - 0.5f * cos(phases[1]))
                    bar3.floatValue = 0.45f + 0.43f * (0.5f - 0.5f * cos(phases[2]))
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    Spacer(
        modifier = modifier
            .size(width = 16.dp, height = 16.dp)
            .drawWithCache {
                val bw = barWidth.toPx()
                val gap = (size.width - bw * 3f) / 2f
                val corner = CornerRadius(bw / 2f, bw / 2f)
                val brush = Brush.verticalGradient(
                    colors = listOf(ZunePalette.Magenta, ZunePalette.Orange),
                    startY = 0f,
                    endY = size.height
                )
                onDrawBehind {
                    val f0 = bar1.floatValue
                    val f1 = bar2.floatValue
                    val f2 = bar3.floatValue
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
                            cornerRadius = corner
                        )
                    }
                }
            }
    )
}

/**
 * Portadas editoriales Zune renderizadas con `drawWithCache` para cachear degradados,
 * trazados (`Path`) y estilos de trazo por tamaño sin asignaciones por redibujo.
 */
@Composable
fun EditorialArtworkCanvas(
    styleIndex: Int,
    modifier: Modifier = Modifier
) {
    val styleBucket = Math.floorMod(styleIndex, 6)
    Spacer(
        modifier = modifier.drawWithCache {
            when (styleBucket) {
                0 -> cacheNeonRibbonCover()
                1 -> cacheConcertSilhouetteCover()
                2 -> cachePastelArchesCover()
                3 -> cacheSunlitHorizonCover()
                4 -> cacheVinylAuraCreamCover()
                else -> cacheMagentaEclipseCover()
            }
        }
    )
}

private fun CacheDrawScope.cacheVinylAuraCreamCover(): DrawResult {
    val bgBrush = Brush.linearGradient(
        colors = listOf(Color(0xFFF6F2EC), Color(0xFFE6DFD5)),
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    val outerRadius = (size.minDimension * 0.42f).coerceAtLeast(1f)
    val innerRadius = size.minDimension * 0.16f
    val auraBrush = Brush.radialGradient(
        colors = listOf(
            Color(0xFFDF7959),
            Color(0xFFD65194),
            Color(0x66F7941D),
            Color.Transparent
        ),
        center = center,
        radius = outerRadius
    )
    return onDrawBehind {
        drawRect(brush = bgBrush)
        drawCircle(brush = auraBrush, center = center, radius = outerRadius)
        drawCircle(color = Color(0xFFD36A5C), radius = innerRadius, center = center)
    }
}

private fun CacheDrawScope.cacheConcertSilhouetteCover(): DrawResult {
    val bgBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFF3A2D33), Color(0xFF231820), Color(0xFF140C12)),
        startY = 0f,
        endY = size.height
    )
    val spotCenter = Offset(size.width * 0.52f, size.height * 0.36f)
    val spotRadius = (size.maxDimension * 0.6f).coerceAtLeast(1f)
    val spotBrush = Brush.radialGradient(
        colors = listOf(Color(0x88FFBE85), Color(0x33EC008C), Color.Transparent),
        center = spotCenter,
        radius = spotRadius
    )
    val bodyTopLeft = Offset(size.width * 0.42f, size.height * 0.36f)
    val bodySize = Size(size.width * 0.17f, size.height * 0.55f)
    val bodyCorner = CornerRadius(18f, 18f)
    val headCenter = Offset(size.width * 0.50f, size.height * 0.25f)
    val headRadius = size.minDimension * 0.10f
    return onDrawBehind {
        drawRect(brush = bgBrush)
        drawCircle(brush = spotBrush, center = spotCenter, radius = spotRadius)
        drawRoundRect(
            color = Color(0xDD0D080C),
            topLeft = bodyTopLeft,
            size = bodySize,
            cornerRadius = bodyCorner
        )
        drawCircle(color = Color(0xDD0D080C), radius = headRadius, center = headCenter)
    }
}

private fun CacheDrawScope.cachePastelArchesCover(): DrawResult {
    val bgBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFDCE6EC), Color(0xFFEBDAD4), Color(0xFFD7B7B0)),
        startY = 0f,
        endY = size.height
    )
    val outerTopLeft = Offset(size.width * 0.18f, size.height * 0.28f)
    val outerSize = Size(size.width * 0.64f, size.height * 0.72f)
    val outerCorner = CornerRadius(size.width * 0.32f, size.width * 0.32f)
    val innerTopLeft = Offset(size.width * 0.32f, size.height * 0.44f)
    val innerSize = Size(size.width * 0.36f, size.height * 0.56f)
    val innerCorner = CornerRadius(size.width * 0.18f, size.width * 0.18f)
    return onDrawBehind {
        drawRect(brush = bgBrush)
        drawRoundRect(
            color = Color(0xFFCAA59E),
            topLeft = outerTopLeft,
            size = outerSize,
            cornerRadius = outerCorner
        )
        drawRoundRect(
            color = Color(0xFFE8C8BE),
            topLeft = innerTopLeft,
            size = innerSize,
            cornerRadius = innerCorner
        )
    }
}

private fun CacheDrawScope.cacheSunlitHorizonCover(): DrawResult {
    val bgBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFCCB8BE), Color(0xFFF6D5B4), Color(0xFFE49D7E), Color(0xFF9E7B7F)),
        startY = 0f,
        endY = size.height
    )
    val sunCenter = Offset(size.width * 0.62f, size.height * 0.44f)
    val sunRadius = (size.minDimension * 0.42f).coerceAtLeast(1f)
    val sunBrush = Brush.radialGradient(
        colors = listOf(Color(0xCCFFF4E0), Color(0x44F7941D), Color.Transparent),
        center = sunCenter,
        radius = sunRadius
    )
    return onDrawBehind {
        drawRect(brush = bgBrush)
        drawCircle(brush = sunBrush, center = sunCenter, radius = sunRadius)
    }
}

private fun CacheDrawScope.cacheNeonRibbonCover(): DrawResult {
    val bgBrush = Brush.linearGradient(
        colors = listOf(Color(0xFF140914), Color(0xFF280D24), Color(0xFF100712)),
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    val ribbonPath = Path().apply {
        moveTo(0f, size.height * 0.78f)
        cubicTo(
            size.width * 0.30f, size.height * 0.22f,
            size.width * 0.62f, size.height * 0.85f,
            size.width, size.height * 0.18f
        )
    }
    val ribbonBrush = Brush.horizontalGradient(
        colors = listOf(ZunePalette.Magenta, ZunePalette.Orange),
        startX = 0f,
        endX = size.width
    )
    val ribbonStroke = Stroke(width = size.minDimension * 0.14f, cap = StrokeCap.Round)
    return onDrawBehind {
        drawRect(brush = bgBrush)
        drawPath(path = ribbonPath, brush = ribbonBrush, style = ribbonStroke)
    }
}

private fun CacheDrawScope.cacheMagentaEclipseCover(): DrawResult {
    val bgBrush = Brush.linearGradient(
        colors = listOf(Color(0xFF2E0B24), Color(0xFF7A0D4E), Color(0xFFC94B2B)),
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    val ringRadius = size.minDimension * 0.30f
    val ringStroke = Stroke(width = 6f)
    return onDrawBehind {
        drawRect(brush = bgBrush)
        drawCircle(
            color = Color(0x44FFFFFF),
            radius = ringRadius,
            center = center,
            style = ringStroke
        )
    }
}
