package com.example.ui.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.lyrics.LyricLine
import com.example.domain.model.Track
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.skins.skinFontFamily
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Panel unificado de **Compartir** en Zune Music (`ModalBottomSheet`), adaptado a los temas
 * **Claro**, **Pizarra** y **AMOLED**:
 * 1. Encabezado con título **"Compartir"**, subtítulo `"{Título} · {Artistas}"` y botón circular `×`.
 * 2. Selector segmentado tipo píldora (**Solo música** / **Letras**).
 * 3. Vista previa centrada de la tarjeta estática 9:16 (más selector de líneas en **Letras**).
 * 4. Fila de 4 chips de estilo (**Carátula**, **Nocturno**, **Editorial**, **Zune**).
 * 5. Fila inferior de 2 botones píldora de igual ancho: **Copiar enlace** y **Compartir tarjeta**.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZuneShareSheet(
    state: ShareSheetUiState,
    onToggleLyricLine: (Int) -> Unit,
    onExportStateChange: (Boolean, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val track = state.track ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zuneColors = ZuneTheme.colors
    val themeMode = zuneColors.themeMode

    var selectedTab by rememberSaveable(track.id) { mutableStateOf(ZuneShareTab.MUSIC_ONLY) }
    val darkCardThemeMode = if (themeMode == ZuneThemeMode.AMOLED) {
        ZuneThemeMode.AMOLED
    } else {
        ZuneThemeMode.SLATE
    }
    val cardThemePagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val selectedCardThemeMode = if (cardThemePagerState.currentPage == 1) {
        ZuneThemeMode.LIGHT
    } else {
        darkCardThemeMode
    }
    var artworkBitmap by remember(track.id) { mutableStateOf<Bitmap?>(null) }
    var collageBitmaps by remember(track.id) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var cardPalette by remember(track.id) { mutableStateOf(ShareCardPalette()) }
    var linkCopiedFeedback by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(track.id, state.allowNetworkForAssets) {
        val (loadedBitmap, extractedPalette) = ZuneShareCardRenderer.loadArtworkAndPalette(
            context = context,
            track = track,
            allowNetwork = state.allowNetworkForAssets
        )
        artworkBitmap = loadedBitmap
        cardPalette = extractedPalette
    }

    LaunchedEffect(track.id, state.collageArtworkUris, state.allowNetworkForAssets) {
        collageBitmaps = ZuneShareCardRenderer.loadCollageArtworks(
            context = context,
            artworkUris = state.collageArtworkUris,
            allowNetwork = state.allowNetworkForAssets,
            maxCount = 9
        )
    }

    LaunchedEffect(linkCopiedFeedback) {
        if (linkCopiedFeedback) {
            delay(2_200L)
            linkCopiedFeedback = false
        }
    }

    val isNocheVerde = isNocheVerdeSkin()
    val sheetContainerColor = when {
        isNocheVerde -> NocheVerdePalette.ElevatedSurface
        themeMode == ZuneThemeMode.LIGHT -> MaterialTheme.colorScheme.surface
        themeMode == ZuneThemeMode.SLATE -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> Color(0xFF0A0A0C)
    }
    val softContainerColor = when {
        isNocheVerde -> NocheVerdePalette.Pill
        themeMode == ZuneThemeMode.LIGHT -> Color(0xFFF5F3F6)
        themeMode == ZuneThemeMode.SLATE -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> Color(0xFF15151A)
    }
    val borderColor = if (isNocheVerde) {
        NocheVerdePalette.Divider
    } else {
        zuneColors.hairlineDivider.copy(alpha = if (zuneColors.isDark) 0.78f else 0.92f)
    }
    val accentColor = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.Magenta
    val primaryActionFill = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.DeepMagenta
    val primaryActionInk = if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White

    fun copyTrackLinkToClipboard() {
        val url = state.shareUrl ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(track.title, url))
        linkCopiedFeedback = true
        Toast.makeText(
            context,
            context.getString(R.string.share_link_copied_banner),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun exportAndShareCardPng() {
        if (state.isExporting) return
        val lyricTexts = if (selectedTab == ZuneShareTab.LYRICS) {
            state.selectedLyricLines.map { it.text }
        } else {
            emptyList()
        }

        scope.launch {
            onExportStateChange(true, null)
            val result = ZuneShareCardRenderer.renderShareCardToPngUri(
                context = context,
                track = track,
                artworkBitmap = artworkBitmap,
                collageBitmaps = collageBitmaps,
                themeMode = selectedCardThemeMode,
                positionMs = state.playbackPositionMs,
                durationMs = state.durationMs,
                palette = cardPalette,
                lyricLines = lyricTexts
            )
            result.fold(
                onSuccess = { pngUri ->
                    onExportStateChange(false, null)
                    runCatching {
                        ZuneShareCardRenderer.launchShareImageIntent(
                            context = context,
                            pngUri = pngUri,
                            track = track
                        )
                    }.onFailure { err ->
                        onExportStateChange(
                            false,
                            err.message ?: context.getString(R.string.share_export_error)
                        )
                    }
                },
                onFailure = { err ->
                    onExportStateChange(
                        false,
                        err.message ?: context.getString(R.string.share_export_error)
                    )
                }
            )
        }
    }

    val canCopyLink = state.isOnlineTrack && !state.shareUrl.isNullOrBlank()
    val canShareCard = when (selectedTab) {
        ZuneShareTab.MUSIC_ONLY -> !state.isExporting
        ZuneShareTab.LYRICS -> !state.isExporting && state.lyrics.isNotEmpty() &&
            state.selectedLyricLines.isNotEmpty()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = sheetContainerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.24f))
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
                .testTag("zune_share_sheet")
        ) {
            // 1. Encabezado: título "Compartir" + subtítulo "{Título} · {Artistas}" + botón circular ×
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.share_sheet_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        letterSpacing = (-0.4).sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${track.title} · ${track.artist}",
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 13.5.sp,
                        color = zuneColors.mutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Botón circular de cierre (×) con área táctil mínima de 48 dp
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClick = onDismiss
                        )
                        .testTag("zune_share_close_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(softContainerColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.share_close),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // 2. Selector segmentado tipo píldora (2 pestañas: Solo música / Letras)
            ShareSegmentedTabPill(
                selectedTab = selectedTab,
                enabled = !state.isExporting,
                containerColor = softContainerColor,
                activeFillColor = primaryActionFill,
                activeContentColor = primaryActionInk,
                onSelectTab = { selectedTab = it }
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 3. Contenido central scrolleable: vista previa centrada + selector de letras (si aplica)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (selectedTab) {
                    ZuneShareTab.MUSIC_ONLY -> {
                        ShareThemeCardCarousel(
                            pagerState = cardThemePagerState,
                            enabled = !state.isExporting,
                            track = track,
                            collageArtworkUris = state.collageArtworkUris,
                            positionMs = state.playbackPositionMs,
                            durationMs = state.durationMs,
                            darkThemeMode = darkCardThemeMode,
                            lyricLines = emptyList(),
                            cardWidth = 236.dp,
                            onSelectPage = { targetPage ->
                                scope.launch {
                                    cardThemePagerState.animateScrollToPage(targetPage)
                                }
                            }
                        )
                    }

                    ZuneShareTab.LYRICS -> {
                        val previewLyrics = remember(state.selectedLyricLines, state.lyrics) {
                            state.selectedLyricLines.map { it.text }.ifEmpty {
                                state.lyrics.take(2).map { it.text }
                            }
                        }

                        ShareThemeCardCarousel(
                            pagerState = cardThemePagerState,
                            enabled = !state.isExporting,
                            track = track,
                            collageArtworkUris = state.collageArtworkUris,
                            positionMs = state.playbackPositionMs,
                            durationMs = state.durationMs,
                            darkThemeMode = darkCardThemeMode,
                            lyricLines = previewLyrics,
                            cardWidth = 206.dp,
                            onSelectPage = { targetPage ->
                                scope.launch {
                                    cardThemePagerState.animateScrollToPage(targetPage)
                                }
                            }
                        )

                        ShareLyricsPickerSection(
                            lyrics = state.lyrics,
                            isSynced = state.isLyricsSynced,
                            isLoading = state.isLoadingLyrics,
                            isLocalTrack = track.isLocal,
                            selectedIndices = state.selectedLyricIndices,
                            cardColor = softContainerColor,
                            borderColor = borderColor,
                            onToggleLine = onToggleLyricLine
                        )
                    }
                }

                AnimatedVisibility(visible = !state.exportError.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.exportError.orEmpty(),
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Aviso discreto cuando la pista es local/offline y no dispone de enlace público
            if (!canCopyLink) {
                Text(
                    text = stringResource(R.string.share_link_local_unavailable_hint),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 11.5.sp,
                    color = zuneColors.mutedMeta,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("share_local_link_hint")
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 5. Fila inferior de 2 botones principales (mismo ancho, forma píldora)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Izquierda: botón con contorno suave — "Copiar enlace"
                val copyTextColor = if (canCopyLink) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    zuneColors.mutedMeta.copy(alpha = 0.55f)
                }
                val copyIconTint = when {
                    !canCopyLink -> zuneColors.mutedMeta.copy(alpha = 0.50f)
                    linkCopiedFeedback -> accentColor
                    else -> primaryActionFill
                }
                Surface(
                    shape = CircleShape,
                    color = softContainerColor.copy(alpha = if (canCopyLink) 0.72f else 0.45f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (linkCopiedFeedback) {
                            accentColor.copy(alpha = 0.65f)
                        } else {
                            borderColor
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = canCopyLink,
                            role = Role.Button,
                            onClick = ::copyTrackLinkToClipboard
                        )
                        .testTag("zune_share_copy_link_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = when {
                                !canCopyLink -> Icons.Rounded.LinkOff
                                linkCopiedFeedback -> Icons.Rounded.Check
                                else -> Icons.Rounded.Link
                            },
                            contentDescription = null,
                            tint = copyIconTint,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = if (linkCopiedFeedback) {
                                stringResource(R.string.share_link_copied)
                            } else {
                                stringResource(R.string.share_tab_copy_link)
                            },
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            color = copyTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Derecha: botón relleno sólido (verde en Noche Verde, magenta en Clásico) — "Compartir tarjeta"
                Surface(
                    shape = CircleShape,
                    color = if (canShareCard) {
                        primaryActionFill
                    } else {
                        zuneColors.mutedMeta.copy(alpha = 0.35f)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = canShareCard,
                            role = Role.Button,
                            onClick = ::exportAndShareCardPng
                        )
                        .testTag("zune_share_primary_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (state.isExporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = primaryActionInk
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = null,
                                tint = primaryActionInk,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                        }
                        Text(
                            text = if (state.isExporting) {
                                stringResource(R.string.share_exporting_card)
                            } else {
                                stringResource(R.string.share_primary_button)
                            },
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            color = primaryActionInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareThemeCardCarousel(
    pagerState: PagerState,
    enabled: Boolean,
    track: Track,
    collageArtworkUris: List<String>,
    positionMs: Long,
    durationMs: Long,
    darkThemeMode: ZuneThemeMode,
    lyricLines: List<String>,
    cardWidth: Dp,
    onSelectPage: (Int) -> Unit
) {
    val activeDotColor = MaterialTheme.colorScheme.onSurface
    val inactiveDotColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Carrusel horizontal aislado exclusivamente sobre el área de la tarjeta:
        // no interfiere con el gesto vertical de cierre del ModalBottomSheet ni con las letras.
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = enabled,
            pageSpacing = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("share_card_theme_pager")
        ) { page ->
            val pageThemeMode = if (page == 1) ZuneThemeMode.LIGHT else darkThemeMode
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                ZuneSharePreviewCard(
                    track = track,
                    collageArtworkUris = collageArtworkUris,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    themeMode = pageThemeMode,
                    lyricLines = lyricLines,
                    modifier = Modifier.width(cardWidth)
                )
            }
        }

        // Indicador discreto de puntos (Negro / Blanco) debajo de la tarjeta
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.testTag("share_card_theme_dots")
        ) {
            listOf(0 to "Tema Negro", 1 to "Tema Blanco").forEach { (pageIndex, label) ->
                val isSelected = pagerState.currentPage == pageIndex
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable(
                            enabled = enabled,
                            role = Role.Tab,
                            onClick = { onSelectPage(pageIndex) }
                        )
                        .semantics { contentDescription = label }
                        .testTag(if (pageIndex == 0) "share_theme_dot_dark" else "share_theme_dot_light"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = if (isSelected) 16.dp else 6.dp, height = 6.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) activeDotColor else inactiveDotColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareSegmentedTabPill(
    selectedTab: ZuneShareTab,
    enabled: Boolean,
    containerColor: Color,
    activeFillColor: Color,
    activeContentColor: Color = Color.White,
    onSelectTab: (ZuneShareTab) -> Unit
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("share_segmented_tab_pill")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShareSegmentOption(
                label = stringResource(R.string.share_tab_music_only),
                icon = Icons.Rounded.MusicNote,
                selected = selectedTab == ZuneShareTab.MUSIC_ONLY,
                enabled = enabled,
                activeFillColor = activeFillColor,
                activeContentColor = activeContentColor,
                onClick = { onSelectTab(ZuneShareTab.MUSIC_ONLY) },
                testTag = "share_tab_music_only",
                modifier = Modifier.weight(1f)
            )
            ShareSegmentOption(
                label = stringResource(R.string.share_tab_lyrics),
                icon = Icons.Rounded.FormatQuote,
                selected = selectedTab == ZuneShareTab.LYRICS,
                enabled = enabled,
                activeFillColor = activeFillColor,
                activeContentColor = activeContentColor,
                onClick = { onSelectTab(ZuneShareTab.LYRICS) },
                testTag = "share_tab_lyrics",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ShareSegmentOption(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    activeFillColor: Color,
    activeContentColor: Color = Color.White,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val contentColor = if (selected) {
        activeContentColor
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.84f)
    }

    Surface(
        shape = CircleShape,
        color = if (selected) activeFillColor else Color.Transparent,
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Tab, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 14.sp,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ShareBackdropStyleRow(
    selected: ShareStaticBackdropStyle,
    palette: ShareCardPalette,
    onSelect: (ShareStaticBackdropStyle) -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.Magenta
    val swatches = listOf(
        BackdropChipSpec(
            style = ShareStaticBackdropStyle.EXTRACTED_ARTWORK,
            label = stringResource(R.string.share_style_artwork),
            dotBrush = Brush.linearGradient(
                listOf(Color(palette.dominantArgb), Color(palette.dominantArgb))
            ),
            dotBorder = Color.Transparent
        ),
        BackdropChipSpec(
            style = ShareStaticBackdropStyle.DEEP_OBSIDIAN,
            label = stringResource(R.string.share_style_obsidian),
            dotBrush = Brush.linearGradient(listOf(Color(0xFF0A0A0D), Color(0xFF0A0A0D))),
            dotBorder = if (zuneColors.isDark) Color.White.copy(alpha = 0.35f) else Color.Transparent
        ),
        BackdropChipSpec(
            style = ShareStaticBackdropStyle.EDITORIAL_PAPER,
            label = stringResource(R.string.share_style_paper),
            dotBrush = Brush.linearGradient(listOf(Color(0xFFF3ECF3), Color(0xFFE7DFE7))),
            dotBorder = if (zuneColors.isDark) Color.Transparent else Color.Black.copy(alpha = 0.14f)
        ),
        BackdropChipSpec(
            style = ShareStaticBackdropStyle.ZUNE_GRADIENT,
            label = stringResource(R.string.share_style_zune),
            dotBrush = if (isNocheVerde) {
                Brush.linearGradient(listOf(NocheVerdePalette.Accent, NocheVerdePalette.AccentDeep))
            } else {
                Brush.linearGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
            },
            dotBorder = Color.Transparent
        )
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        swatches.forEach { chip ->
            val isSelected = selected == chip.style
            val selectedBg = when {
                isNocheVerde -> NocheVerdePalette.Accent.copy(alpha = 0.16f)
                zuneColors.isDark -> ZunePalette.Magenta.copy(alpha = 0.15f)
                else -> zuneColors.softPink.copy(alpha = 0.55f)
            }
            Surface(
                shape = CircleShape,
                color = if (isSelected) selectedBg else Color.Transparent,
                border = BorderStroke(
                    width = if (isSelected) 1.3.dp else 0.85.dp,
                    color = if (isSelected) accent else zuneColors.hairlineDivider
                ),
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.RadioButton) { onSelect(chip.style) }
                    .testTag("share_style_${chip.style.name.lowercase()}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(chip.dotBrush)
                            .then(
                                if (chip.dotBorder != Color.Transparent) {
                                    Modifier.border(0.75.dp, chip.dotBorder, CircleShape)
                                } else {
                                    Modifier
                                }
                            )
                    )
                    Text(
                        text = chip.label,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 12.5.sp,
                        color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private data class BackdropChipSpec(
    val style: ShareStaticBackdropStyle,
    val label: String,
    val dotBrush: Brush,
    val dotBorder: Color
)

@Composable
private fun ShareLyricsPickerSection(
    lyrics: List<LyricLine>,
    isSynced: Boolean,
    isLoading: Boolean,
    isLocalTrack: Boolean,
    selectedIndices: List<Int>,
    cardColor: Color,
    borderColor: Color,
    onToggleLine: (Int) -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val isNocheVerde = isNocheVerdeSkin()
    val accent = if (isNocheVerde) NocheVerdePalette.Accent else ZunePalette.Magenta
    val selectedSet = remember(selectedIndices) { selectedIndices.toSet() }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cardColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("share_lyrics_picker_section")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(
                        R.string.share_lyrics_picker_title,
                        selectedIndices.size,
                        ShareSheetUiState.MAX_SELECTED_LYRIC_LINES
                    ),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = CircleShape,
                    color = if (isNocheVerde) NocheVerdePalette.Accent.copy(alpha = 0.16f) else zuneColors.softPink
                ) {
                    Text(
                        text = if (isSynced) {
                            stringResource(R.string.share_lyrics_badge_synced)
                        } else {
                            stringResource(R.string.share_lyrics_badge_static)
                        },
                        fontFamily = skinFontFamily(ZuneMonoFontFamily),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            when {
                isLoading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = accent
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.share_lyrics_loading),
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 13.sp,
                            color = zuneColors.mutedMeta
                        )
                    }
                }

                lyrics.isEmpty() -> {
                    Text(
                        text = if (isLocalTrack) {
                            stringResource(R.string.share_lyrics_empty_local)
                        } else {
                            stringResource(R.string.share_lyrics_empty_online)
                        },
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = zuneColors.mutedMeta,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }

                else -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        lyrics.forEachIndexed { index, line ->
                            if (line.text.isBlank()) return@forEachIndexed
                            val isSelected = index in selectedSet
                            val rowShape = RoundedCornerShape(12.dp)
                            Surface(
                                shape = rowShape,
                                color = if (isSelected) {
                                    accent.copy(alpha = if (zuneColors.isDark) 0.24f else 0.12f)
                                } else {
                                    Color.Transparent
                                },
                                border = if (isSelected) {
                                    BorderStroke(1.dp, accent.copy(alpha = 0.65f))
                                } else {
                                    BorderStroke(0.5.dp, borderColor.copy(alpha = 0.55f))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(rowShape)
                                    .clickable { onToggleLine(index) }
                                    .testTag("share_lyric_line_$index")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (isSynced && line.timestampMs > 0L) {
                                        Text(
                                            text = Track.formatDurationMs(line.timestampMs),
                                            fontFamily = skinFontFamily(ZuneMonoFontFamily),
                                            fontSize = 11.sp,
                                            color = if (isSelected) accent else zuneColors.mutedMeta
                                        )
                                    }
                                    Text(
                                        text = line.text,
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        fontSize = 13.5.sp,
                                        lineHeight = 18.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(18.dp)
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
}
