package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneWordmarkFontFamily

private val ZuneBrandOrange = Color(0xFFFF8A00)
private val ZuneBrandCoral = Color(0xFFF4436C)
private val ZuneBrandMagenta = Color(0xFFEC008C)

/**
 * Emblema geométrico vectorial oficial de Zune:
 * prisma hexagonal isométrico de líneas entrelazadas con vértices redondeados y
 * gradiente diagonal desde naranja cálido (`#FF8A00`) en la esquina inferior izquierda
 * hasta magenta vibrante (`#EC008C`) en la esquina superior derecha.
 *
 * @param size Tamaño base cuadrado del emblema (`80.dp` Login, `38.dp` Onboarding, `26.dp` Home).
 * @param strokeWidth Grosor opcional del trazo; si es `null`, se escala proporcionalmente al tamaño.
 * @param monochromeColor Si se indica, renderiza el emblema en un color sólido (ej. blanco para notificaciones).
 */
@Composable
fun ZuneLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    strokeWidth: Dp? = null,
    monochromeColor: Color? = null
) {
    val description = stringResource(R.string.content_desc_zune_logo)
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description }
    ) {
        val w = this.size.width
        val h = this.size.height
        val minDim = minOf(w, h)
        val originX = (w - minDim) / 2f
        val originY = (h - minDim) / 2f

        fun pt(nx: Float, ny: Float): Offset = Offset(
            x = originX + minDim * nx,
            y = originY + minDim * ny
        )

        // Vértices geométricos exactos del prisma entrelazado oficial Zune (simetría rotacional 180°)
        val topPeak = pt(0.50f, 0.085f)
        val upperLeft = pt(0.17f, 0.285f)
        val upperRight = pt(0.83f, 0.285f)
        val lowerLeft = pt(0.17f, 0.715f)
        val lowerRight = pt(0.83f, 0.715f)
        val bottomPeak = pt(0.50f, 0.915f)

        val strokePx = strokeWidth?.toPx() ?: (minDim * 0.074f).coerceAtLeast(1.8f)

        val brush: Brush = if (monochromeColor != null) {
            SolidColor(monochromeColor)
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to ZuneBrandOrange,
                    0.50f to ZuneBrandCoral,
                    1.00f to ZuneBrandMagenta
                ),
                start = pt(0.16f, 0.88f),
                end = pt(0.84f, 0.12f)
            )
        }

        val strokeStyle = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )

        // Trazo continuo 1: bisel superior, cinta derecha Z, bisel inferior derecho y diagonal UL <-> LR
        val primaryRibbonPath = Path().apply {
            moveTo(upperLeft.x, upperLeft.y)
            lineTo(topPeak.x, topPeak.y)
            lineTo(upperRight.x, upperRight.y)
            lineTo(bottomPeak.x, bottomPeak.y)
            lineTo(lowerRight.x, lowerRight.y)
            lineTo(upperLeft.x, upperLeft.y)
        }

        // Trazo continuo 2: diagonal UR <-> LL, cinta izquierda Z, eje central vertical y bisel inferior izquierdo
        val secondaryRibbonPath = Path().apply {
            moveTo(upperRight.x, upperRight.y)
            lineTo(lowerLeft.x, lowerLeft.y)
            lineTo(topPeak.x, topPeak.y)
            lineTo(bottomPeak.x, bottomPeak.y)
            lineTo(lowerLeft.x, lowerLeft.y)
        }

        drawPath(path = primaryRibbonPath, brush = brush, style = strokeStyle)
        drawPath(path = secondaryRibbonPath, brush = brush, style = strokeStyle)
    }
}

/**
 * Ícono vectorial de barras de ecualizador de Deezer con gradiente horizontal
 * de magenta (`#EC008C`) a naranja (`#F7941D`) para la fila de cuentas en Configuración.
 */
@Composable
fun DeezerEqualizerMark(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    monochromeColor: Color? = null
) {
    val description = stringResource(R.string.content_desc_deezer_logo)
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description }
    ) {
        val w = this.size.width
        val h = this.size.height
        val minDim = minOf(w, h)
        val originX = (w - minDim) / 2f
        val originY = (h - minDim) / 2f

        val barHeights = floatArrayOf(0.36f, 0.62f, 0.90f, 0.54f)
        val barCount = barHeights.size
        val horizontalInset = minDim * 0.08f
        val usableWidth = minDim - horizontalInset * 2f
        val gap = usableWidth * 0.12f
        val barWidth = (usableWidth - gap * (barCount - 1)) / barCount
        val maxBarHeight = minDim * 0.78f
        val baselineY = originY + minDim * 0.89f
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        val brush: Brush = if (monochromeColor != null) {
            SolidColor(monochromeColor)
        } else {
            Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to ZuneBrandMagenta,
                    0.50f to ZuneBrandCoral,
                    1.00f to Color(0xFFF7941D)
                ),
                start = Offset(originX + horizontalInset, baselineY),
                end = Offset(originX + minDim - horizontalInset, originY + minDim * 0.14f)
            )
        }

        for (index in 0 until barCount) {
            val barH = (maxBarHeight * barHeights[index]).coerceAtLeast(barWidth)
            val left = originX + horizontalInset + index * (barWidth + gap)
            val top = baselineY - barH
            drawRoundRect(
                brush = brush,
                topLeft = Offset(left, top),
                size = Size(barWidth, barH),
                cornerRadius = corner
            )
        }
    }
}

private val SpotifyBrandGreen = Color(0xFF1DB954)
private val SpotifyWaveInk = Color(0xFF121212)

/**
 * Ícono vectorial de Spotify (círculo verde `#1DB954` con tres ondas curvas)
 * para el importador público de playlists en Configuración.
 */
@Composable
fun SpotifyLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    circleColor: Color = SpotifyBrandGreen,
    waveColor: Color = SpotifyWaveInk
) {
    val description = stringResource(R.string.content_desc_spotify_logo)
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = description }
    ) {
        val minDim = minOf(this.size.width, this.size.height)
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val radius = minDim / 2f

        drawCircle(
            color = circleColor,
            radius = radius,
            center = Offset(cx, cy)
        )

        val arcTop = Path().apply {
            moveTo(cx - radius * 0.56f, cy - radius * 0.24f)
            quadraticTo(
                cx + radius * 0.04f,
                cy - radius * 0.44f,
                cx + radius * 0.58f,
                cy - radius * 0.14f
            )
        }
        val arcMid = Path().apply {
            moveTo(cx - radius * 0.48f, cy + radius * 0.06f)
            quadraticTo(
                cx + radius * 0.03f,
                cy - radius * 0.11f,
                cx + radius * 0.50f,
                cy + radius * 0.15f
            )
        }
        val arcBot = Path().apply {
            moveTo(cx - radius * 0.40f, cy + radius * 0.34f)
            quadraticTo(
                cx + radius * 0.02f,
                cy + radius * 0.20f,
                cx + radius * 0.42f,
                cy + radius * 0.40f
            )
        }

        drawPath(
            path = arcTop,
            color = waveColor,
            style = Stroke(width = radius * 0.19f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = arcMid,
            color = waveColor,
            style = Stroke(width = radius * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = arcBot,
            color = waveColor,
            style = Stroke(width = radius * 0.135f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

/**
 * Wordmark tipográfico oficial `"zune"` en minúsculas con proporciones geométricas anchas,
 * terminaciones rectas limpias y tracking equilibrado.
 */
@Composable
fun ZuneWordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 22.sp,
    color: Color = if (ZuneTheme.colors.isDark) Color.White else Color(0xFF18181B),
    letterSpacing: TextUnit = (fontSize.value * 0.045f).sp
) {
    Text(
        text = stringResource(R.string.zune_wordmark),
        modifier = modifier,
        style = TextStyle(
            fontFamily = ZuneWordmarkFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = fontSize,
            lineHeight = (fontSize.value * 1.12f).sp,
            letterSpacing = letterSpacing,
            color = color
        ),
        maxLines = 1,
        softWrap = false
    )
}

@Preview(showBackground = true)
@Composable
private fun ZuneBrandLightPreview() {
    ZuneTheme {
        Column(
            modifier = Modifier
                .background(Color.White)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            ZuneLogoMark(size = 80.dp)
            ZuneWordmark(fontSize = 32.sp, color = Color(0xFF71717A))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ZuneLogoMark(size = 26.dp)
                ZuneWordmark(fontSize = 22.sp, color = Color(0xFF18181B))
            }
        }
    }
}
