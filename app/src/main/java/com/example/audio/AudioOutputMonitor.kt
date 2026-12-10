package com.example.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import com.example.playback.ZuneCastManager
import com.example.playback.ZuneCastRoute
import com.example.playback.ZuneCastState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Categoría de salida de audio detectada en Android mediante [AudioManager] y Google Cast ([ZuneCastManager]).
 */
enum class AudioOutputType {
    CAST,
    BLUETOOTH,
    WIRED_HEADSET,
    USB_AUDIO,
    HDMI_OR_CAST,
    SPEAKER
}

/**
 * Dispositivo de salida de audio activo o disponible (local, Bluetooth o Chromecast).
 */
@Immutable
data class AudioOutputDeviceInfo(
    val id: Int,
    val name: String,
    val type: AudioOutputType,
    val isActive: Boolean,
    val isRemoteCast: Boolean = false
)

/**
 * Estado en vivo de los dispositivos de salida de audio (Google Cast, Bluetooth, audífonos cableados,
 * USB y Altavoz integrado).
 */
@Immutable
data class AudioOutputState(
    val activeDevice: AudioOutputDeviceInfo = AudioOutputDeviceInfo(
        id = -1,
        name = "Altavoz",
        type = AudioOutputType.SPEAKER,
        isActive = true
    ),
    val availableDevices: List<AudioOutputDeviceInfo> = listOf(activeDevice),
    val isCasting: Boolean = false,
    val isCastConnecting: Boolean = false,
    val isCastFrameworkReady: Boolean = false,
    val castRoutes: List<ZuneCastRoute> = emptyList()
)

/**
 * Monitor reactivo de rutas de salida de audio respaldado por [AudioManager] ([AudioDeviceCallback])
 * y [ZuneCastManager] (Google Cast / MediaRouter).
 * Refleja en tiempo real si la reproducción está en Altavoz, Bluetooth, USB, audífonos o Chromecast.
 */
@Singleton
class AudioOutputMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val castManager: ZuneCastManager
) {
    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun observeOutputState(): Flow<AudioOutputState> {
        return combine(
            observeHardwareOutputs(),
            castManager.castState
        ) { hardwareState, castState ->
            mergeHardwareAndCastState(hardwareState, castState)
        }.distinctUntilChanged()
    }

    private fun observeHardwareOutputs(): Flow<AudioOutputState> = callbackFlow {
        val manager = audioManager
        if (manager == null) {
            trySend(AudioOutputState())
            close()
            return@callbackFlow
        }

        val emitCurrent = {
            trySend(readCurrentOutputState(manager))
        }

        emitCurrent()

        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                emitCurrent()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                emitCurrent()
            }
        }

        val mainHandler = Handler(Looper.getMainLooper())
        manager.registerAudioDeviceCallback(callback, mainHandler)

        awaitClose {
            manager.unregisterAudioDeviceCallback(callback)
        }
    }.distinctUntilChanged()

    private fun mergeHardwareAndCastState(
        hardwareState: AudioOutputState,
        castState: ZuneCastState
    ): AudioOutputState {
        val isCastActive = castState.isCasting || castState.isConnecting
        if (!isCastActive) {
            return hardwareState.copy(
                isCasting = false,
                isCastConnecting = false,
                isCastFrameworkReady = castState.isCastFrameworkReady,
                castRoutes = castState.availableRoutes
            )
        }

        val castLabel = castState.connectedDeviceName?.takeIf { it.isNotBlank() } ?: "Chromecast"
        val castDevice = AudioOutputDeviceInfo(
            id = CAST_ACTIVE_DEVICE_ID,
            name = castLabel,
            type = AudioOutputType.CAST,
            isActive = true,
            isRemoteCast = true
        )
        val localInactive = hardwareState.availableDevices.map { it.copy(isActive = false) }
        return AudioOutputState(
            activeDevice = castDevice,
            availableDevices = listOf(castDevice) + localInactive,
            isCasting = castState.isCasting,
            isCastConnecting = castState.isConnecting,
            isCastFrameworkReady = castState.isCastFrameworkReady,
            castRoutes = castState.availableRoutes
        )
    }

    private fun readCurrentOutputState(manager: AudioManager): AudioOutputState {
        val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val detected = mutableListOf<Pair<Int, AudioOutputDeviceInfo>>()

        outputs.forEach { device ->
            val mapped = mapOutputDevice(device) ?: return@forEach
            detected += mapped
        }

        if (detected.isEmpty()) {
            return AudioOutputState()
        }

        // Prioridad local: Bluetooth activo -> USB Audio -> Audífonos cableados -> HDMI -> Altavoz integrado
        val sorted = detected
            .sortedBy { it.first }
            .map { it.second }
            .distinctBy { "${it.type}_${it.name}" }

        val activeIndex = 0
        val devicesWithActive = sorted.mapIndexed { idx, info ->
            info.copy(isActive = idx == activeIndex)
        }

        return AudioOutputState(
            activeDevice = devicesWithActive.first(),
            availableDevices = devicesWithActive
        )
    }

    private fun mapOutputDevice(device: AudioDeviceInfo): Pair<Int, AudioOutputDeviceInfo>? {
        val rawName = device.productName?.toString()?.trim().orEmpty()
        val isGenericModelName = rawName.isBlank() ||
            rawName.equals(Build.MODEL, ignoreCase = true) ||
            rawName.equals(Build.DEVICE, ignoreCase = true)

        return when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID -> {
                val label = if (!isGenericModelName) rawName else "Audio Bluetooth"
                0 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.BLUETOOTH,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> {
                val label = if (!isGenericModelName) rawName else "Bluetooth"
                1 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.BLUETOOTH,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> {
                val label = if (!isGenericModelName) rawName else "Audio USB"
                2 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.USB_AUDIO,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> {
                val label = if (!isGenericModelName) rawName else "Audífonos"
                3 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.WIRED_HEADSET,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            AudioDeviceInfo.TYPE_HDMI_EARC,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL -> {
                val label = if (!isGenericModelName) rawName else "Salida HDMI"
                4 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.HDMI_OR_CAST,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> {
                5 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = "Altavoz",
                    type = AudioOutputType.SPEAKER,
                    isActive = false
                )
            }

            else -> null
        }
    }

    companion object {
        private const val CAST_ACTIVE_DEVICE_ID = -9901
    }
}
