package com.example.ui.share

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.domain.model.Track
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Vista previa vertical 9:16 en tiempo real de la tarjeta estática (PNG 1080×1920) a compartir
 * en Zune Music, reflejando fielmente las pestañas **Solo música** y **Letras** con los 4 estilos
 * editoriales (**Carátula**, **Nocturno**, **Editorial** y **Zune**).
 */
@Composable
internal fun ZuneSharePreviewCard(
    track: Track,
    palette: ShareCardPalette,
    backdropStyle: ShareStaticBackdropStyle,
    lyricLines: List<String>,
    modifier: Modifier = Modifier
) {
    val isLightPaper = backdropStyle == ShareStaticBackdropStyle.EDITORIAL_PAPER
    val primaryTextColor = if (isLightPaper) Color(0xFF141418) else Color.White
    val secondaryTextColor = if (isLightPaper) Color(0xFF5A5A66) else Color.White.copy(alpha = 0.64f)
    val innerFill = if (isLightPaper) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.045f)
    val innerBorder = if (isLightPaper) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.07f)
    val zuneBrush = remember {
        Brush.horizontalGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
    }

    val artworkRequest = rememberZuneImageRequest(data = track.artworkUri, width = 240.dp)

    val backdropColors = remember(palette, backdropStyle) {
        when (backdropStyle) {
            ShareStaticBackdropStyle.EXTRACTED_ARTWORK -> listOf(
                lerp(Color(palette.dominantArgb), Color(0xFF121216), 0.42f),
                lerp(Color(palette.secondaryArgb), Color(0xFF0A0A0D), 0.52f),
                Color(0xFF060608)
            )
            ShareStaticBackdropStyle.DEEP_OBSIDIAN -> listOf(
                Color(0xFF15161C),
                Color(0xFF0C0D11),
                Color(0xFF040406)
            )
            ShareStaticBackdropStyle.EDITORIAL_PAPER -> listOf(
                Color(0xFFFAF8FA),
                Color(0xFFF3EEF3),
                Color(0xFFEBE4EC)
            )
            ShareStaticBackdropStyle.ZUNE_GRADIENT -> listOf(
                Color(0xFF3E0A29),
                Color(0xFF1D0F1D),
                Color(0xFF2B1509)
            )
        }
    }
    val glowColor = remember(palette, backdropStyle) {
        when (backdropStyle) {
            ShareStaticBackdropStyle.ZUNE_GRADIENT -> ZunePalette.Orange
            ShareStaticBackdropStyle.EDITORIAL_PAPER -> ZunePalette.Magenta
            else -> Color(palette.accentArgb)
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(9f / 15.6f)
            .clip(RoundedCornerShape(24.dp))
            .border(
                width = 0.9.dp,
                color = if (isLightPaper) {
                    ZuneTheme.colors.hairlineDivider.copy(alpha = 0.9f)
                } else {
                    Color.White.copy(alpha = 0.10f)
                },
                shape = RoundedCornerShape(24.dp)
            )
            .background(Brush.verticalGradient(backdropColors))
            .testTag("zune_share_preview_card")
    ) {
        // Halos atmosféricos sutiles
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowColor.copy(alpha = if (isLightPaper) 0.10f else 0.18f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.78f, size.height * 0.16f),
                    radius = size.width * 0.80f
                )
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(palette.dominantArgb).copy(alpha = if (isLightPaper) 0.08f else 0.16f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.22f, size.height * 0.82f),
                    radius = size.width * 0.75f
                )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 15.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Contenedor interior editorial (carátula + metadatos o bloque de letras)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = innerFill,
                border = BorderStroke(0.75.dp, innerBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (lyricLines.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(14.dp))
                        ) {
                            EditorialArtworkCanvas(
                                styleIndex = (track.id.hashCode() and 0x7FFFFFFF) % 6,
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

                        Box(
                            modifier = Modifier
                                .width(32.dp)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(zuneBrush)
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = track.title.ifBlank { stringResource(R.string.share_untitled_track) },
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                lineHeight = 17.5.sp,
                                letterSpacing = (-0.2).sp,
                                color = primaryTextColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist.ifBlank { stringResource(R.string.share_unknown_artist) },
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.Normal,
                                fontSize = 11.sp,
                                color = secondaryTextColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(13.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            ) {
                                EditorialArtworkCanvas(
                                    styleIndex = (track.id.hashCode() and 0x7FFFFFFF) % 6,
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title.ifBlank { stringResource(R.string.share_untitled_track) },
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    color = primaryTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist.ifBlank { stringResource(R.string.share_unknown_artist) },
                                    fontFamily = ZuneBodyFontFamily,
                                    fontSize = 10.sp,
                                    color = secondaryTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(2.5.dp)
                                .clip(CircleShape)
                                .background(zuneBrush)
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
                        ) {
                            lyricLines.take(ShareSheetUiState.MAX_SELECTED_LYRIC_LINES).forEach { line ->
                                Text(
                                    text = line,
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = if (lyricLines.size >= 4) 11.5.sp else 13.sp,
                                    lineHeight = if (lyricLines.size >= 4) 15.sp else 17.sp,
                                    color = primaryTextColor,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Pie centrado: microbarra degradada + sello ZUNE MUSIC
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(22.dp)
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(zuneBrush)
                )
                Text(
                    text = "ZUNE MUSIC",
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    letterSpacing = 1.6.sp,
                    color = if (isLightPaper) Color(0xC218181D) else Color.White.copy(alpha = 0.90f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
