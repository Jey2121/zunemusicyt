package com.example.ui.nowplaying

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.audio.AudioSpectrumSnapshot
import com.example.ui.theme.ZunePalette
import kotlin.math.PI
import kotlin.math.sin

/**
 * Visualizador de Audio Reactivo estilo Zune dibujado en Compose [Canvas] mediante curvas de Bézier
 * en capas difuminadas con [BlurMaskFilter] y el gradiente icónico Zune (`#EC008C` -> `#F7941D`).
 *
 * Reacciona en tiempo real a graves y medios provenientes de [com.example.audio.ZuneSpectrumAudioProcessor]
 * y desciende suavemente hacia el borde inferior cuando la reproducción está en pausa.
 */
@Composable
fun ZuneReactiveVisualizer(
    spectrum: AudioSpectrumSnapshot,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 84.dp
) {
    // Factor global de visibilidad: se eleva al reproducir y desciende suavemente al pausar
    val activeGain by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.14f,
        animationSpec = if (isPlaying) {
            spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(durationMillis = 680, easing = FastOutSlowInEasing)
        },
        label = "zune_visualizer_gain"
    )

    // Graves suavizados (impulsan la capa difuminada trasera de mayor volumen)
    val bassTarget = if (isPlaying) {
        if (spectrum.isReceivingAudio) {
            (0.24f + spectrum.bass * 0.76f).coerceIn(0.24f, 1f)
        } else {
            0.34f
        }
    } else {
        0f
    }
    val animatedBass by animateFloatAsState(
        targetValue = bassTarget,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "zune_visualizer_bass"
    )

    // Medios suavizados (impulsan las crestas frontales más ágiles y luminosas)
    val midTarget = if (isPlaying) {
        if (spectrum.isReceivingAudio) {
            (0.18f + (spectrum.lowMid * 0.45f + spectrum.mid * 0.55f) * 0.82f).coerceIn(0.18f, 1f)
        } else {
            0.28f
        }
    } else {
        0f
    }
    val animatedMid by animateFloatAsState(
        targetValue = midTarget,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMedium),
        label = "zune_visualizer_mid"
    )

    // Reloj de fase orgánico que se detiene limpiamente al pausar
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dtSeconds = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val velocity = 1.45f + animatedBass * 1.15f + animatedMid * 0.85f
                    phase = (phase + dtSeconds * velocity) % (2f * PI.toFloat() * 16f)
                }
                lastNanos = frameNanos
            }
        }
    }

    val backPaint = remember { Paint().asFrameworkPaint().apply { isAntiAlias = true } }
    val midPaint = remember { Paint().asFrameworkPaint().apply { isAntiAlias = true } }
    val frontPaint = remember { Paint().asFrameworkPaint().apply { isAntiAlias = true } }

    val backPath = remember { Path() }
    val midPath = remember { Path() }
    val frontPath = remember { Path() }

    val magentaArgb = ZunePalette.Magenta.toArgb()
    val deepPinkArgb = 0xFFE8267E.toInt()
    val coralArgb = 0xFFFF5E5B.toInt()
    val orangeArgb = ZunePalette.Orange.toArgb()

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .testTag("now_playing_reactive_visualizer")
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val bands = spectrum.bands
        fun bandAt(index: Int): Float {
            if (!isPlaying) return 0f
            return bands.getOrElse(index) { 0f }
        }

        // Capa 1 (fondo): Halo amplio y difuminado reactivo principalmente a graves
        val backBlur = (24.dp.toPx()).coerceAtLeast(1f)
        backPaint.maskFilter = BlurMaskFilter(backBlur, BlurMaskFilter.Blur.NORMAL)
        backPaint.alpha = ((0.58f + animatedBass * 0.28f) * activeGain * 255f).toInt().coerceIn(28, 235)
        backPaint.shader = LinearGradient(
            0f,
            h,
            w,
            0f,
            intArrayOf(magentaArgb, deepPinkArgb, coralArgb, orangeArgb),
            floatArrayOf(0f, 0.36f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        buildBezierWavePath(
            path = backPath,
            width = w,
            height = h,
            baseLiftRatio = (0.14f + animatedBass * 0.56f) * activeGain,
            waveAmplitude = h * (0.10f + animatedBass * 0.24f) * activeGain,
            phase = phase * 0.78f,
            frequency = 1.35f,
            bandInfluences = floatArrayOf(
                bandAt(0) * 0.9f + animatedBass * 0.35f,
                bandAt(1) * 0.95f + animatedBass * 0.30f,
                bandAt(2) * 0.85f + animatedMid * 0.25f,
                bandAt(3) * 0.80f + animatedBass * 0.25f,
                bandAt(4) * 0.75f + animatedMid * 0.25f
            )
        )

        // Capa 2 (intermedia): Cuerpo vibrante magenta -> naranja reactivo a graves y medios
        val midBlur = (15.dp.toPx()).coerceAtLeast(1f)
        midPaint.maskFilter = BlurMaskFilter(midBlur, BlurMaskFilter.Blur.NORMAL)
        midPaint.alpha = ((0.68f + animatedMid * 0.24f) * activeGain * 255f).toInt().coerceIn(34, 245)
        midPaint.shader = LinearGradient(
            0f,
            h * 0.5f,
            w,
            h * 0.5f,
            intArrayOf(magentaArgb, coralArgb, orangeArgb),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )

        buildBezierWavePath(
            path = midPath,
            width = w,
            height = h,
            baseLiftRatio = (0.10f + (animatedBass * 0.40f + animatedMid * 0.48f) * 0.54f) * activeGain,
            waveAmplitude = h * (0.08f + animatedMid * 0.22f) * activeGain,
            phase = -phase * 1.12f + 1.3f,
            frequency = 1.95f,
            bandInfluences = floatArrayOf(
                bandAt(1) * 0.75f + animatedMid * 0.25f,
                bandAt(3) * 0.90f + animatedMid * 0.30f,
                bandAt(4) * 0.95f + animatedBass * 0.25f,
                bandAt(5) * 0.85f + animatedMid * 0.30f,
                bandAt(2) * 0.75f + animatedBass * 0.20f
            )
        )

        // Capa 3 (frente): Cresta luminosa más definida cercana al borde inferior (medios/presencia)
        val frontBlur = (8.dp.toPx()).coerceAtLeast(1f)
        frontPaint.maskFilter = BlurMaskFilter(frontBlur, BlurMaskFilter.Blur.NORMAL)
        frontPaint.alpha = ((0.76f + animatedMid * 0.20f) * activeGain * 255f).toInt().coerceIn(42, 255)
        frontPaint.shader = LinearGradient(
            0f,
            h,
            w,
            h * 0.4f,
            intArrayOf(deepPinkArgb, magentaArgb, orangeArgb),
            floatArrayOf(0f, 0.32f, 1f),
            Shader.TileMode.CLAMP
        )

        buildBezierWavePath(
            path = frontPath,
            width = w,
            height = h,
            baseLiftRatio = (0.06f + animatedMid * 0.38f) * activeGain,
            waveAmplitude = h * (0.05f + animatedMid * 0.16f) * activeGain,
            phase = phase * 1.48f + 2.6f,
            frequency = 2.45f,
            bandInfluences = floatArrayOf(
                bandAt(2) * 0.7f,
                bandAt(4) * 0.85f,
                bandAt(5) * 0.95f,
                bandAt(6) * 0.85f,
                bandAt(7) * 0.75f
            )
        )

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.drawPath(backPath.asAndroidPath(), backPaint)
            native.drawPath(midPath.asAndroidPath(), midPaint)
            native.drawPath(frontPath.asAndroidPath(), frontPaint)
        }
    }
}

/**
 * Construye una onda orgánica cerrada hasta el borde inferior utilizando segmentos cúbicos de Bézier
 * modulados por fase temporal y energía real de bandas espectrales.
 */
private fun buildBezierWavePath(
    path: Path,
    width: Float,
    height: Float,
    baseLiftRatio: Float,
    waveAmplitude: Float,
    phase: Float,
    frequency: Float,
    bandInfluences: FloatArray
) {
    path.reset()
    val segments = bandInfluences.size - 1
    if (segments <= 0) return

    val bleed = width * 0.08f
    val totalSpan = width + bleed * 2f
    val stepX = totalSpan / segments
    val baseY = height * (1f - baseLiftRatio.coerceIn(0.03f, 0.86f))

    val pointsX = FloatArray(segments + 1)
    val pointsY = FloatArray(segments + 1)

    for (i in 0..segments) {
        val x = -bleed + i * stepX
        val normalized = i.toFloat() / segments.toFloat()
        // Envolvente suave para acentuar el flujo natural sin cortar bruscamente en los bordes
        val organicSin = sin(normalized * PI.toFloat() * frequency + phase)
        val harmonicSin = sin(normalized * PI.toFloat() * (frequency * 1.8f) - phase * 0.7f) * 0.38f
        val energyLift = bandInfluences[i].coerceIn(0f, 1f) * height * 0.22f
        val y = (baseY - (organicSin + harmonicSin) * waveAmplitude - energyLift)
            .coerceIn(height * 0.08f, height * 0.98f)
        pointsX[i] = x
        pointsY[i] = y
    }

    path.moveTo(-bleed, height + 24f)
    path.lineTo(pointsX[0], pointsY[0])

    for (i in 0 until segments) {
        val x0 = pointsX[i]
        val y0 = pointsY[i]
        val x1 = pointsX[i + 1]
        val y1 = pointsY[i + 1]
        val ctrlX = (x0 + x1) * 0.5f
        path.cubicTo(ctrlX, y0, ctrlX, y1, x1, y1)
    }

    path.lineTo(width + bleed, height + 24f)
    path.close()
}
