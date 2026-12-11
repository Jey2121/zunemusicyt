package com.example.audio

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln1p
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Instantánea normalizada del espectro de audio en tiempo real (0f..1f) extraída directamente
 * del flujo PCM de Media3/ExoPlayer sin requerir permiso `RECORD_AUDIO`.
 */
@Immutable
data class AudioSpectrumSnapshot(
    val bass: Float = 0f,
    val lowMid: Float = 0f,
    val mid: Float = 0f,
    val highMid: Float = 0f,
    val overall: Float = 0f,
    val bands: List<Float> = ZERO_BANDS,
    val isReceivingAudio: Boolean = false
) {
    companion object {
        val ZERO_BANDS: List<Float> = List(8) { 0f }
        val EMPTY: AudioSpectrumSnapshot = AudioSpectrumSnapshot()
    }
}

/**
 * Alias oficial del procesador FFT Media3 usado por [com.example.playback.ZunePlaybackService]
 * y el visualizador reactivo de `NowPlayingScreen`.
 */
typealias ZuneFftAudioProcessor = ZuneSpectrumAudioProcessor

/**
 * Procesador de audio Media3 personalizado ([BaseAudioProcessor]) que intercepta las muestras PCM
 * en tránsito hacia [androidx.media3.exoplayer.audio.DefaultAudioSink] sin modificarlas ni requerir
 * permiso de micrófono (`RECORD_AUDIO`), ejecutando una FFT radix-2 de 256 puntos para alimentar
 * el visualizador reactivo estilo Zune con energía real de graves y medios.
 */
@OptIn(UnstableApi::class)
@Singleton
class ZuneSpectrumAudioProcessor @Inject constructor() : BaseAudioProcessor() {

    private val _spectrumFlow = MutableStateFlow(AudioSpectrumSnapshot.EMPTY)
    val spectrumFlow: StateFlow<AudioSpectrumSnapshot> = _spectrumFlow.asStateFlow()

    private val fftReal = FloatArray(FFT_SIZE)
    private val fftImag = FloatArray(FFT_SIZE)
    private val smoothedBands = FloatArray(BAND_COUNT)
    private var smoothedBass = 0f
    private var smoothedLowMid = 0f
    private var smoothedMid = 0f
    private var smoothedHighMid = 0f
    private var smoothedOverall = 0f

    @Volatile
    private var lastEmitMs = 0L

    @Volatile
    private var pendingResetOnAudioThread = false

    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }

    // Factores twiddle precalculados por etapa radix-2 (8 etapas para FFT_SIZE = 256)
    // para evitar llamadas repetidas a cos/sin en el hilo de audio.
    private val stageCos = FloatArray(FFT_STAGES) { stage ->
        val len = 1 shl (stage + 1)
        cos(-2.0 * PI / len).toFloat()
    }

    private val stageSin = FloatArray(FFT_STAGES) { stage ->
        val len = 1 shl (stage + 1)
        sin(-2.0 * PI / len).toFloat()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val isSupportedEncoding = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_24BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_32BIT
        if (!isSupportedEncoding || inputAudioFormat.channelCount <= 0 || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        // Passthrough estricto: preserva exactamente el formato PCM de entrada para AudioTrack
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        outputBuffer.put(inputBuffer)
        outputBuffer.flip()

        // Solo ejecutamos el análisis FFT cuando hay un observador activo (ej. NowPlayingScreen abierto
        // con el visualizador activado). Leemos directamente de outputBuffer (ya en ByteOrder nativo)
        // con lecturas absolutas para evitar asReadOnlyBuffer() y boxing en el hilo de audio.
        val hasSubscribers = _spectrumFlow.subscriptionCount.value > 0
        if (!hasSubscribers) return

        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastEmitMs < EMIT_INTERVAL_MS) return

        lastEmitMs = nowMs
        try {
            analyzePcmWindow(outputBuffer, 0, remaining)
        } catch (_: Throwable) {
            // Nunca interrumpir el flujo PCM passthrough hacia DefaultAudioSink
        }
    }

    override fun onFlush() {
        clearInternalDspState()
        _spectrumFlow.value = AudioSpectrumSnapshot.EMPTY
    }

    override fun onReset() {
        clearInternalDspState()
        _spectrumFlow.value = AudioSpectrumSnapshot.EMPTY
    }

    /**
     * Reinicia por completo el estado interno de [BaseAudioProcessor] antes de vincular esta
     * instancia singleton a un nuevo [androidx.media3.exoplayer.audio.DefaultAudioSink],
     * evitando estados residuales `inputEnded` o búferes obsoletos que silenciarían el audio.
     */
    fun prepareForNewPlayer() {
        reset()
        resetLevels()
    }

    /**
     * Desciende suavemente los niveles de energía a cero (usado al pausar, detener o hacer seek)
     * sin bloquear ni competir con el hilo de decodificación PCM de ExoPlayer.
     */
    fun resetLevels() {
        pendingResetOnAudioThread = true
        _spectrumFlow.value = AudioSpectrumSnapshot.EMPTY
    }

    private fun clearInternalDspState() {
        pendingResetOnAudioThread = false
        lastEmitMs = 0L
        smoothedBass = 0f
        smoothedLowMid = 0f
        smoothedMid = 0f
        smoothedHighMid = 0f
        smoothedOverall = 0f
        smoothedBands.fill(0f)
        fftReal.fill(0f)
        fftImag.fill(0f)
    }

    private fun analyzePcmWindow(buffer: ByteBuffer, startPos: Int, byteCount: Int) {
        if (pendingResetOnAudioThread) {
            pendingResetOnAudioThread = false
            smoothedBass = 0f
            smoothedLowMid = 0f
            smoothedMid = 0f
            smoothedHighMid = 0f
            smoothedOverall = 0f
            smoothedBands.fill(0f)
            fftReal.fill(0f)
            fftImag.fill(0f)
        }

        val format = inputAudioFormat
        val channels = format.channelCount.coerceAtLeast(1)
        val sampleRate = format.sampleRate.takeIf { it > 0 } ?: 44_100
        val bytesPerSample = when (format.encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        val frameSize = bytesPerSample * channels
        val totalFrames = byteCount / frameSize
        val bufferLimit = buffer.limit()
        if (totalFrames < 32 || frameSize <= 0) return

        val step = (totalFrames / FFT_SIZE).coerceAtLeast(1)
        var rmsAccum = 0f

        for (i in 0 until FFT_SIZE) {
            val frameIndex = min(i * step, totalFrames - 1)
            val byteOffset = startPos + frameIndex * frameSize
            if (byteOffset + frameSize > bufferLimit) {
                fftReal[i] = 0f
                fftImag[i] = 0f
                continue
            }
            var monoSample = 0f

            for (ch in 0 until channels) {
                val sampleOffset = byteOffset + ch * bytesPerSample
                if (sampleOffset + bytesPerSample > bufferLimit) break
                val sample = if (format.encoding == C.ENCODING_PCM_16BIT) {
                    buffer.getShort(sampleOffset) / 32768f
                } else {
                    buffer.getFloat(sampleOffset).coerceIn(-1f, 1f)
                }
                monoSample += sample
            }
            monoSample /= channels
            rmsAccum += monoSample * monoSample
            fftReal[i] = monoSample * hannWindow[i]
            fftImag[i] = 0f
        }

        computeInPlaceFft(fftReal, fftImag)

        val binHz = sampleRate.toFloat() / FFT_SIZE.toFloat()
        val halfN = FFT_SIZE / 2

        val rawBass = averageBandMagnitude(binHz, halfN, 20f, 250f, gain = 2.65f)
        val rawLowMid = averageBandMagnitude(binHz, halfN, 250f, 800f, gain = 2.9f)
        val rawMid = averageBandMagnitude(binHz, halfN, 800f, 2_500f, gain = 3.2f)
        val rawHighMid = averageBandMagnitude(binHz, halfN, 2_500f, 6_500f, gain = 3.6f)
        val rawOverall = (sqrt(rmsAccum / FFT_SIZE) * 2.4f).coerceIn(0f, 1f)

        smoothedBass = smooth(smoothedBass, rawBass)
        smoothedLowMid = smooth(smoothedLowMid, rawLowMid)
        smoothedMid = smooth(smoothedMid, rawMid)
        smoothedHighMid = smooth(smoothedHighMid, rawHighMid)
        smoothedOverall = smooth(smoothedOverall, rawOverall)

        val bandList = ArrayList<Float>(BAND_COUNT)
        for (b in 0 until BAND_COUNT) {
            val rawBand = averageBandMagnitude(
                binHz = binHz,
                halfN = halfN,
                lowHz = BAND_EDGES_HZ[b],
                highHz = BAND_EDGES_HZ[b + 1],
                gain = 2.6f + b * 0.16f
            )
            val nextVal = smooth(smoothedBands[b], rawBand)
            smoothedBands[b] = nextVal
            bandList.add(nextVal)
        }

        _spectrumFlow.value = AudioSpectrumSnapshot(
            bass = smoothedBass,
            lowMid = smoothedLowMid,
            mid = smoothedMid,
            highMid = smoothedHighMid,
            overall = smoothedOverall,
            bands = bandList,
            isReceivingAudio = true
        )
    }

    private fun averageBandMagnitude(
        binHz: Float,
        halfN: Int,
        lowHz: Float,
        highHz: Float,
        gain: Float
    ): Float {
        val startBin = (lowHz / binHz).toInt().coerceIn(1, halfN - 1)
        val endBin = (highHz / binHz).toInt().coerceIn(startBin, halfN - 1)
        var sum = 0f
        var count = 0
        for (bin in startBin..endBin) {
            val re = fftReal[bin]
            val im = fftImag[bin]
            val mag = sqrt(re * re + im * im) / (FFT_SIZE / 2f)
            sum += mag
            count++
        }
        val avg = if (count > 0) sum / count else 0f
        // Compresión logarítmica suave para respuesta musical natural en graves y medios
        return (ln1p((avg * gain * 18f).toDouble()).toFloat() / 2.6f).coerceIn(0f, 1f)
    }

    private fun smooth(previous: Float, target: Float): Float {
        val alpha = if (target > previous) ATTACK_ALPHA else RELEASE_ALPHA
        return (previous + (target - previous) * alpha).coerceIn(0f, 1f)
    }

    /**
     * Transformada rápida de Fourier (Cooley-Tukey radix-2 in-place) sobre 256 muestras.
     */
    private fun computeInPlaceFft(real: FloatArray, imag: FloatArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tmpR = real[i]
                real[i] = real[j]
                real[j] = tmpR

                val tmpI = imag[i]
                imag[i] = imag[j]
                imag[j] = tmpI
            }
        }

        var len = 2
        var stage = 0
        while (len <= n) {
            val halfLen = len shr 1
            val wStepR = stageCos[stage]
            val wStepI = stageSin[stage]

            var start = 0
            while (start < n) {
                var wR = 1f
                var wI = 0f
                for (k in 0 until halfLen) {
                    val evenIdx = start + k
                    val oddIdx = evenIdx + halfLen
                    val tR = wR * real[oddIdx] - wI * imag[oddIdx]
                    val tI = wR * imag[oddIdx] + wI * real[oddIdx]

                    real[oddIdx] = real[evenIdx] - tR
                    imag[oddIdx] = imag[evenIdx] - tI
                    real[evenIdx] += tR
                    imag[evenIdx] += tI

                    val nextWR = wR * wStepR - wI * wStepI
                    wI = wR * wStepI + wI * wStepR
                    wR = nextWR
                }
                start += len
            }
            len = len shl 1
            stage++
        }
    }

    companion object {
        private const val FFT_SIZE = 256
        private const val FFT_STAGES = 8
        private const val BAND_COUNT = 8
        private const val EMIT_INTERVAL_MS = 28L
        private const val ATTACK_ALPHA = 0.58f
        private const val RELEASE_ALPHA = 0.24f

        private val BAND_EDGES_HZ = floatArrayOf(
            30f, 90f, 200f, 420f, 850f, 1_600f, 3_000f, 5_200f, 9_000f
        )
    }
}
