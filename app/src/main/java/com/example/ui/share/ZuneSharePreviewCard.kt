package com.example.ui.share

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.domain.model.Track
import com.example.ui.components.ZuneLogoMark
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.home.EditorialArtworkCanvas
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneThemeMode

/**
 * Vista previa vertical 9:16 en tiempo real de la tarjeta para historias/estados (PNG 1080×1920):
 * collage diagonal difuminado de carátulas, paleta adaptada al tema activo
 * (**Claro**, **Oscuro** o **Negro AMOLED**), cabecera con logotipo Zune Music, tarjeta central
 * estilo widget multimedia con controles decorativos y pie discreto.
 */
@Composable
internal fun ZuneSharePreviewCard(
    track: Track,
    collageArtworkUris: List<String>,
    positionMs: Long,
    durationMs: Long,
    themeMode: ZuneThemeMode,
    lyricLines: List<String>,
    modifier: Modifier = Modifier
) {
    val isLight = themeMode == ZuneThemeMode.LIGHT
    val isAmoled = themeMode == ZuneThemeMode.AMOLED

    val backdropBase = when (themeMode) {
        ZuneThemeMode.LIGHT -> Color(0xFFF4F4F7)
        ZuneThemeMode.SLATE -> Color(0xFF141518)
        ZuneThemeMode.AMOLED -> Color(0xFF000000)
    }
    val collageOverlay = when (themeMode) {
        ZuneThemeMode.LIGHT -> Color(0xCCF5F5F8)
        ZuneThemeMode.SLATE -> Color(0xBF15161A)
        ZuneThemeMode.AMOLED -> Color(0xD6000000)
    }
    val cardFill = when (themeMode) {
        ZuneThemeMode.LIGHT -> Color(0xFFFFFFFF)
        ZuneThemeMode.SLATE -> Color(0xFF222428)
        ZuneThemeMode.AMOLED -> Color(0xFF09090B)
    }
    val cardBorder = when (themeMode) {
        ZuneThemeMode.LIGHT -> Color(0x18000000)
        ZuneThemeMode.SLATE -> Color(0x1EFFFFFF)
        ZuneThemeMode.AMOLED -> Color(0x2EFFFFFF)
    }
    val primaryText = if (isLight) Color(0xFF121212) else Color.White
    val secondaryText = if (isLight) Color(0xFF5A5A5A) else Color(0xB8F2F2F7)
    val subtleText = if (isLight) Color(0xFF5A5A5A) else Color(0x9CF2F2F7)
    val headerInk = if (isLight) Color(0xFF121212) else Color(0xECFFFFFF)
    val badgeFill = if (isLight) Color(0x12000000) else Color(0x24FFFFFF)
    val trackInactive = if (isLight) Color(0x24000000) else Color(0x3DFFFFFF)
    val trackActive = if (isLight) Color(0xFF121212) else Color.White

    val artworkRequest = rememberZuneImageRequest(data = track.artworkUri, width = 260.dp)
    val safeCollageUris = remember(track.artworkUri, collageArtworkUris) {
        buildList {
            track.artworkUri?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
            collageArtworkUris.forEach { uri ->
                val clean = uri.trim()
                if (clean.isNotBlank() && clean !in this) add(clean)
            }
        }
    }

    val safeDuration = durationMs.coerceAtLeast(0L)
    val clampedPos = if (safeDuration > 0L) positionMs.coerceIn(0L, safeDuration) else 0L
    val remainingMs = if (safeDuration > 0L) (safeDuration - clampedPos).coerceAtLeast(0L) else 0L
    val progressFraction = if (safeDuration > 0L) {
        (clampedPos.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(22.dp))
            .border(
                width = 0.85.dp,
                color = if (isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(22.dp)
            )
            .background(backdropBase)
            .testTag("zune_share_preview_card")
    ) {
        // Collage diagonal difuminado de carátulas de la biblioteca/historial
        val collageModifier = Modifier
            .fillMaxSize()
            .let { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) it.blur(7.dp) else it }
        BoxWithConstraints(modifier = collageModifier) {
            val tileSize = maxWidth / 2.9f
            val gap = 4.dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        rotationZ = -26f
                        scaleX = 1.45f
                        scaleY = 1.45f
                    }
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    var idx = 0
                    repeat(6) { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            modifier = Modifier.offset(x = if (row % 2 == 1) tileSize * 0.35f else 0.dp)
                        ) {
                            repeat(4) {
                                val tileUri = safeCollageUris.getOrNull(
                                    if (safeCollageUris.isEmpty()) 0 else idx % safeCollageUris.size
                                )
                                val tileRequest = rememberZuneImageRequest(data = tileUri, width = 96.dp)
                                Box(
                                    modifier = Modifier
                                        .size(tileSize)
                                        .clip(RoundedCornerShape(5.dp))
                                ) {
                                    EditorialArtworkCanvas(
                                        styleIndex = idx % 6,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (tileRequest != null) {
                                        AsyncImage(
                                            model = tileRequest,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                idx++
                            }
                        }
                    }
                }
            }
        }

        // Velo adaptado al tema activo + viñeta suave
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(collageOverlay)
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        if (isLight) Color(0x55FFFFFF) else if (isAmoled) Color(0xCC000000) else Color(0x9E0B0C0E)
                    ),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.height * 0.60f
                )
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            // Encabezado superior: Logotipo oficial + "ZUNE MUSIC"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
            ) {
                ZuneLogoMark(
                    size = 13.dp,
                    monochromeColor = headerInk
                )
                Text(
                    text = "ZUNE MUSIC",
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.5.sp,
                    letterSpacing = 0.8.sp,
                    color = headerInk
                )
            }

            // Tarjeta central estilo widget multimedia (o bloque de letras)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cardFill,
                border = BorderStroke(0.7.dp, cardBorder),
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .shadow(
                        elevation = if (isLight) 10.dp else 14.dp,
                        shape = RoundedCornerShape(14.dp),
                        ambientColor = Color.Black.copy(alpha = if (isLight) 0.22f else 0.55f),
                        spotColor = Color.Black.copy(alpha = if (isLight) 0.22f else 0.55f)
                    )
            ) {
                if (lyricLines.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.98f)
                                .clip(RoundedCornerShape(10.dp))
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

                        // Fila de metadatos reales + icono decorativo de salida de audio
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = track.title.ifBlank { stringResource(R.string.share_untitled_track) },
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    color = primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist.ifBlank { stringResource(R.string.share_unknown_artist) },
                                    fontFamily = ZuneBodyFontFamily,
                                    fontSize = 8.sp,
                                    color = secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(21.dp)
                                    .clip(CircleShape)
                                    .background(badgeFill),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cast,
                                    contentDescription = null,
                                    tint = primaryText,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }

                        // Barra de progreso + tiempos actual / restante
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            SharePreviewTrackBar(
                                fraction = progressFraction,
                                inactiveColor = trackInactive,
                                activeColor = trackActive,
                                thumbColor = primaryText,
                                barHeight = 2.5.dp,
                                thumbRadius = 3.5.dp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = ZuneShareCardRenderer.formatClockTime(clampedPos),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontSize = 6.5.sp,
                                    color = subtleText
                                )
                                Text(
                                    text = "-${ZuneShareCardRenderer.formatClockTime(remainingMs)}",
                                    fontFamily = ZuneBodyFontFamily,
                                    fontSize = 6.5.sp,
                                    color = subtleText
                                )
                            }
                        }

                        // Controles decorativos: Anterior, Pausa, Siguiente
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FastRewind,
                                contentDescription = null,
                                tint = primaryText,
                                modifier = Modifier.size(17.dp)
                            )
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = null,
                                tint = primaryText,
                                modifier = Modifier.size(20.dp)
                            )
                            Icon(
                                imageVector = Icons.Rounded.FastForward,
                                contentDescription = null,
                                tint = primaryText,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        // Barra inferior de volumen con iconos a los lados
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeDown,
                                contentDescription = null,
                                tint = subtleText,
                                modifier = Modifier.size(10.dp)
                            )
                            SharePreviewTrackBar(
                                fraction = 0.72f,
                                inactiveColor = trackInactive,
                                activeColor = trackActive,
                                thumbColor = primaryText,
                                barHeight = 2.5.dp,
                                thumbRadius = 3.5.dp,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = subtleText,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(13.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(6.dp))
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
                                    fontSize = 10.sp,
                                    color = primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist.ifBlank { stringResource(R.string.share_unknown_artist) },
                                    fontFamily = ZuneBodyFontFamily,
                                    fontSize = 8.sp,
                                    color = secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(2.dp)
                                .clip(CircleShape)
                                .let { base ->
                                    if (isNocheVerdeSkin()) {
                                        base.background(NocheVerdePalette.Accent)
                                    } else {
                                        base.background(
                                            Brush.horizontalGradient(
                                                listOf(ZunePalette.Magenta, ZunePalette.Orange)
                                            )
                                        )
                                    }
                                }
                        )

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            lyricLines.take(ShareSheetUiState.MAX_SELECTED_LYRIC_LINES).forEach { line ->
                                Text(
                                    text = line,
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = if (lyricLines.size >= 4) 10.sp else 11.5.sp,
                                    lineHeight = if (lyricLines.size >= 4) 13.sp else 15.sp,
                                    color = primaryText,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SharePreviewTrackBar(
    fraction: Float,
    inactiveColor: Color,
    activeColor: Color,
    thumbColor: Color,
    barHeight: androidx.compose.ui.unit.Dp,
    thumbRadius: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    val clamped = fraction.coerceIn(0f, 1f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(thumbRadius * 2)
    ) {
        val trackH = barHeight.toPx()
        val r = thumbRadius.toPx()
        val cy = size.height / 2f
        val barTop = cy - trackH / 2f
        val corner = CornerRadius(trackH / 2f, trackH / 2f)

        drawRoundRect(
            color = inactiveColor,
            topLeft = Offset(0f, barTop),
            size = Size(size.width, trackH),
            cornerRadius = corner
        )
        val thumbX = size.width * clamped
        if (thumbX > 0f) {
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(0f, barTop),
                size = Size(thumbX, trackH),
                cornerRadius = corner
            )
        }
        drawCircle(
            color = thumbColor,
            radius = r,
            center = Offset(thumbX.coerceIn(r, (size.width - r).coerceAtLeast(r)), cy)
        )
    }
}
