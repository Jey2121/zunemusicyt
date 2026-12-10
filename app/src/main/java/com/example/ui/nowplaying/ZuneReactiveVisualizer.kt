package com.example.ui.nowplaying

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import com.example.playback.LocalSpectrumFlow
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.ZunePalette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

private const val VISUALIZER_POINTS = 11

/**
 * Estado mutable interno fuera de Snapshot para amortiguar espectro y fase a 60 fps sin
 * provocar recomposiciones ni asignaciones en cada fotograma.
 */
private class VisualizerRenderState {
    @Volatile
    var latestSnapshot: AudioSpectrumSnapshot = AudioSpectrumSnapshot.EMPTY

    var activeGain: Float = 0.14f
    var smoothedBass: Float = 0f
    var smoothedMid: Float = 0f
    var phase: Float = 0f

    val pointsX = FloatArray(VISUALIZER_POINTS)
    val pointsY = FloatArray(VISUALIZER_POINTS)
    val backBandInfluences = FloatArray(5)
    val midBandInfluences = FloatArray(5)
    val frontBandInfluences = FloatArray(5)
}

/**
 * Caché de objetos nativos ([BlurMaskFilter] y [LinearGradient]) indexada por dimensiones
 * del lienzo para garantizar 0 asignaciones por fotograma dentro de `Canvas`.
 */
private class VisualizerPaintCache(
    private val magentaArgb: Int,
    private val deepPinkArgb: Int,
    private val coralArgb: Int,
    private val orangeArgb: Int
) {
    val backPaint = Paint().asFrameworkPaint().apply { isAntiAlias = true }
    val midPaint = Paint().asFrameworkPaint().apply { isAntiAlias = true }
    val frontPaint = Paint().asFrameworkPaint().apply { isAntiAlias = true }

    val backPath = Path()
    val midPath = Path()
    val frontPath = Path()

    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedDensity = -1f

    fun ensureConfigured(width: Float, height: Float, density: Float) {
        if (width == cachedWidth && height == cachedHeight && density == cachedDensity) return
        cachedWidth = width
        cachedHeight = height
        cachedDensity = density

        // Radios optimizados para GPU móvil (mantienen el brillo difuminado sin saturar el fill-rate)
        backPaint.maskFilter = BlurMaskFilter((14f * density).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        midPaint.maskFilter = BlurMaskFilter((8.5f * density).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        frontPaint.maskFilter = BlurMaskFilter((4.5f * density).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)

        backPaint.shader = LinearGradient(
            0f, height, width, 0f,
            intArrayOf(magentaArgb, deepPinkArgb, coralArgb, orangeArgb),
            floatArrayOf(0f, 0.36f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        midPaint.shader = LinearGradient(
            0f, height * 0.5f, width, height * 0.5f,
            intArrayOf(magentaArgb, coralArgb, orangeArgb),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        frontPaint.shader = LinearGradient(
            0f, height * 0.65f, width, height * 0.35f,
            intArrayOf(deepPinkArgb, magentaArgb, orangeArgb),
            floatArrayOf(0f, 0.32f, 1f),
            Shader.TileMode.CLAMP
        )
    }
}

/**
 * Visualizador de Audio Reactivo estilo Zune dibujado en Compose [Canvas] mediante curvas de Bézier
 * en capas difuminadas con [BlurMaskFilter] y el gradiente icónico Zune (`#EC008C` -> `#F7941D`).
 *
 * Optimizado para dispositivos físicos:
 * - Observa [LocalSpectrumFlow] de forma aislada (solo activa el FFT cuando el visualizador está montado).
 * - Actualiza fase y suavizado exclusivamente en fase de dibujo (`Canvas`) con cero recomposiciones
 *   y cero asignaciones por fotograma.
 * - Respeta [LocalAnimationConfig] (si las animaciones están desactivadas, muestra un halo estático).
 */
@Composable
fun ZuneReactiveVisualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 84.dp
) {
    val spectrumFlow = LocalSpectrumFlow.current
    val animConfig = LocalAnimationConfig.current
    val renderState = remember { VisualizerRenderState() }

    val magentaArgb = remember { ZunePalette.Magenta.toArgb() }
    val deepPinkArgb = 0xFFE8267E.toInt()
    val coralArgb = 0xFFFF5E5B.toInt()
    val orangeArgb = remember { ZunePalette.Orange.toArgb() }

    val paintCache = remember(magentaArgb, orangeArgb) {
        VisualizerPaintCache(
            magentaArgb = magentaArgb,
            deepPinkArgb = deepPinkArgb,
            coralArgb = coralArgb,
            orangeArgb = orangeArgb
        )
    }

    // Solo suscribimos el flujo FFT mientras la reproducción y las animaciones estén activas.
    // Cuando no está suscrito, ZuneSpectrumAudioProcessor omite por completo el cálculo FFT.
    LaunchedEffect(spectrumFlow, isPlaying, animConfig.enabled) {
        if (!isPlaying || !animConfig.enabled) {
            renderState.latestSnapshot = AudioSpectrumSnapshot.EMPTY
            return@LaunchedEffect
        }
        spectrumFlow.collect { snapshot ->
            renderState.latestSnapshot = snapshot
        }
    }

    // Reloj de dibujo leído únicamente dentro de Canvas (0 recomposiciones del Composable)
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying, animConfig.enabled, animConfig.speedMultiplier) {
        if (!animConfig.enabled) {
            renderState.activeGain = if (isPlaying) 0.52f else 0.14f
            renderState.smoothedBass = if (isPlaying) 0.34f else 0f
            renderState.smoothedMid = if (isPlaying) 0.28f else 0f
            frameTick++
            return@LaunchedEffect
        }

        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                val dt = if (lastNanos == 0L) {
                    1f / 60f
                } else {
                    ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                }
                lastNanos = frameNanos

                val snap = renderState.latestSnapshot
                val gainTarget = if (isPlaying) 1f else 0.14f
                val bassTarget = if (isPlaying) {
                    if (snap.isReceivingAudio) {
                        (0.24f + snap.bass * 0.76f).coerceIn(0.24f, 1f)
                    } else {
                        0.34f
                    }
                } else {
                    0f
                }
                val midTarget = if (isPlaying) {
                    if (snap.isReceivingAudio) {
                        (0.18f + (snap.lowMid * 0.45f + snap.mid * 0.55f) * 0.82f).coerceIn(0.18f, 1f)
                    } else {
                        0.28f
                    }
                } else {
                    0f
                }

                // Suavizado exponencial independiente del framerate
                val gainAlpha = 1f - exp(-dt * (if (isPlaying) 7.5f else 4.2f))
                val bandAlpha = 1f - exp(-dt * 12f)
                renderState.activeGain += (gainTarget - renderState.activeGain) * gainAlpha
                renderState.smoothedBass += (bassTarget - renderState.smoothedBass) * bandAlpha
                renderState.smoothedMid += (midTarget - renderState.smoothedMid) * bandAlpha

                if (isPlaying) {
                    val velocity = (1.45f + renderState.smoothedBass * 1.15f + renderState.smoothedMid * 0.85f) *
                        animConfig.speedMultiplier
                    renderState.phase = (renderState.phase + dt * velocity) % (2f * PI.toFloat() * 16f)
                }

                frameTick++
            }

            // Al pausar, detenemos el bucle en cuanto las olas hayan descendido por completo
            if (!isPlaying &&
                abs(renderState.activeGain - 0.14f) < 0.004f &&
                renderState.smoothedBass < 0.004f &&
                renderState.smoothedMid < 0.004f
            ) {
                renderState.activeGain = 0.14f
                renderState.smoothedBass = 0f
                renderState.smoothedMid = 0f
                frameTick++
                break
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .testTag("now_playing_reactive_visualizer")
    ) {
        // Lectura en fase de dibujo para invalidar solo el Canvas sin recomponer el árbol
        @Suppress("UNUSED_EXPRESSION")
        frameTick

        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        paintCache.ensureConfigured(w, h, density)

        val activeGain = renderState.activeGain
        val animatedBass = renderState.smoothedBass
        val animatedMid = renderState.smoothedMid
        val phase = renderState.phase
        val bands = renderState.latestSnapshot.bands

        fun bandAt(index: Int): Float {
            if (!isPlaying) return 0f
            return if (index < bands.size) bands[index] else 0f
        }

        // Capa 1 (fondo): Halo amplio y difuminado reactivo principalmente a graves
        paintCache.backPaint.alpha =
            ((0.58f + animatedBass * 0.28f) * activeGain * 255f).toInt().coerceIn(28, 235)
        val backBands = renderState.backBandInfluences
        backBands[0] = bandAt(0) * 0.9f + animatedBass * 0.35f
        backBands[1] = bandAt(1) * 0.95f + animatedBass * 0.30f
        backBands[2] = bandAt(2) * 0.85f + animatedMid * 0.25f
        backBands[3] = bandAt(3) * 0.80f + animatedBass * 0.25f
        backBands[4] = bandAt(4) * 0.75f + animatedMid * 0.25f

        buildBezierWavePath(
            path = paintCache.backPath,
            width = w,
            height = h,
            baseLiftRatio = (0.14f + animatedBass * 0.56f) * activeGain,
            waveAmplitude = h * (0.10f + animatedBass * 0.24f) * activeGain,
            phase = phase * 0.78f,
            frequency = 1.35f,
            bandInfluences = backBands,
            pointsX = renderState.pointsX,
            pointsY = renderState.pointsY
        )

        // Capa 2 (intermedia): Cuerpo vibrante magenta -> naranja reactivo a graves y medios
        paintCache.midPaint.alpha =
            ((0.68f + animatedMid * 0.24f) * activeGain * 255f).toInt().coerceIn(34, 245)
        val midBands = renderState.midBandInfluences
        midBands[0] = bandAt(1) * 0.85f + animatedBass * 0.25f
        midBands[1] = bandAt(2) * 0.95f + animatedMid * 0.30f
        midBands[2] = bandAt(3) * 1.00f + animatedMid * 0.35f
        midBands[3] = bandAt(4) * 0.95f + animatedMid * 0.30f
        midBands[4] = bandAt(5) * 0.85f + animatedMid * 0.25f

        buildBezierWavePath(
            path = paintCache.midPath,
            width = w,
            height = h,
            baseLiftRatio = (0.10f + (animatedBass * 0.35f + animatedMid * 0.65f) * 0.48f) * activeGain,
            waveAmplitude = h * (0.09f + animatedMid * 0.22f) * activeGain,
            phase = -phase * 1.12f + 1.4f,
            frequency = 1.85f,
            bandInfluences = midBands,
            pointsX = renderState.pointsX,
            pointsY = renderState.pointsY
        )

        // Capa 3 (frontal): Cresta luminosa más nítida y rápida en medios-agudos
        paintCache.frontPaint.alpha =
            ((0.76f + animatedMid * 0.20f) * activeGain * 255f).toInt().coerceIn(40, 250)
        val frontBands = renderState.frontBandInfluences
        frontBands[0] = bandAt(2) * 0.85f + animatedMid * 0.25f
        frontBands[1] = bandAt(4) * 0.95f + animatedMid * 0.32f
        frontBands[2] = bandAt(5) * 1.05f + animatedMid * 0.35f
        frontBands[3] = bandAt(6) * 0.95f + animatedMid * 0.28f
        frontBands[4] = bandAt(7) * 0.85f + animatedMid * 0.22f

        buildBezierWavePath(
            path = paintCache.frontPath,
            width = w,
            height = h,
            baseLiftRatio = (0.07f + animatedMid * 0.38f) * activeGain,
            waveAmplitude = h * (0.07f + animatedMid * 0.18f) * activeGain,
            phase = phase * 1.55f + 2.9f,
            frequency = 2.45f,
            bandInfluences = frontBands,
            pointsX = renderState.pointsX,
            pointsY = renderState.pointsY
        )

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.drawPath(paintCache.backPath.asAndroidPath(), paintCache.backPaint)
            native.drawPath(paintCache.midPath.asAndroidPath(), paintCache.midPaint)
            native.drawPath(paintCache.frontPath.asAndroidPath(), paintCache.frontPaint)
        }
    }
}

/**
 * Construye una silueta orgánica continua anclada al borde inferior utilizando curvas de Bézier
 * cuadráticas reutilizando búferes preasignados (`pointsX`, `pointsY`) para 0 asignaciones por frame.
 */
private fun buildBezierWavePath(
    path: Path,
    width: Float,
    height: Float,
    baseLiftRatio: Float,
    waveAmplitude: Float,
    phase: Float,
    frequency: Float,
    bandInfluences: FloatArray,
    pointsX: FloatArray,
    pointsY: FloatArray
) {
    path.reset()
    val segments = VISUALIZER_POINTS - 1
    val baseY = height * (1f - baseLiftRatio.coerceIn(0.03f, 0.78f))
    val overscan = width * 0.08f
    val span = width + overscan * 2f

    for (i in 0..segments) {
        val t = i.toFloat() / segments.toFloat()
        val x = -overscan + span * t

        // Envolvente suave para acentuar el movimiento orgánico hacia el centro sin cortar los bordes
        val centerEnvelope = 0.55f + 0.45f * sin(t * PI.toFloat())
        val bandPos = (t * (bandInfluences.size - 1)).coerceIn(0f, (bandInfluences.size - 1).toFloat())
        val b0 = bandPos.toInt().coerceIn(0, bandInfluences.lastIndex)
        val b1 = (b0 + 1).coerceIn(0, bandInfluences.lastIndex)
        val frac = bandPos - b0
        val bandEnergy = bandInfluences[b0] * (1f - frac) + bandInfluences[b1] * frac

        val primaryWave = sin(t * PI.toFloat() * 2f * frequency + phase)
        val secondaryWave = sin(t * PI.toFloat() * 3.4f * frequency - phase * 0.65f) * 0.42f
        val yOffset = (primaryWave + secondaryWave) * waveAmplitude * centerEnvelope +
            bandEnergy * height * 0.24f * centerEnvelope

        pointsX[i] = x
        pointsY[i] = (baseY - yOffset).coerceIn(height * 0.08f, height * 0.98f)
    }

    path.moveTo(-overscan, height + 16f)
    path.lineTo(pointsX[0], pointsY[0])

    for (i in 0 until segments) {
        val midX = (pointsX[i] + pointsX[i + 1]) * 0.5f
        val midY = (pointsY[i] + pointsY[i + 1]) * 0.5f
        path.quadraticTo(pointsX[i], pointsY[i], midX, midY)
    }

    path.lineTo(pointsX[segments], pointsY[segments])
    path.lineTo(width + overscan, height + 16f)
    path.close()
}
