package com.example.playback

import androidx.compose.runtime.staticCompositionLocalOf
import com.example.audio.AudioSpectrumSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Proveedores estáticos de flujos de alta frecuencia (progreso de reproducción y espectro FFT).
 * Al exponer la referencia estable del [StateFlow] en lugar de su valor emitido, únicamente los
 * componentes hoja que colectan el flujo (barra de progreso, letras sincronizadas, visualizador)
 * se recomponen o redibujan, aislando por completo al resto del árbol de UI.
 */
private val DefaultPositionFlow: StateFlow<Long> = MutableStateFlow(0L)
private val DefaultSpectrumFlow: StateFlow<AudioSpectrumSnapshot> =
    MutableStateFlow(AudioSpectrumSnapshot.EMPTY)

val LocalPlaybackPositionFlow = staticCompositionLocalOf<StateFlow<Long>> {
    DefaultPositionFlow
}

val LocalSpectrumFlow = staticCompositionLocalOf<StateFlow<AudioSpectrumSnapshot>> {
    DefaultSpectrumFlow
}
