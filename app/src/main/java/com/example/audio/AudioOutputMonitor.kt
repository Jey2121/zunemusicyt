package com.example.audio

import android.app.UiModeManager
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.example.playback.ZuneCastManager
import com.example.playback.ZuneCastRoute
import com.example.playback.ZuneCastState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Categoría de salida de audio detectada en Android mediante [AudioManager], [UiModeManager]
 * y [MediaRouter] / Google Cast ([ZuneCastManager]).
 */
enum class AudioOutputType {
    CAST,
    CAR,
    BLUETOOTH,
    WIRED_HEADSET,
    USB_AUDIO,
    HDMI_OR_CAST,
    SPEAKER,
    PHONE
}

/**
 * Dispositivo de salida de audio activo o disponible (local, Bluetooth, vehículo, USB o Chromecast).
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
 * Estado en vivo de los dispositivos de salida de audio (Google Cast, Android Auto/Vehículo,
 * audífonos Bluetooth/cableados/USB, parlante externo/altavoz y salida estándar del teléfono).
 */
@Immutable
data class AudioOutputState(
    val activeDevice: AudioOutputDeviceInfo = AudioOutputDeviceInfo(
        id = -1,
        name = "Teléfono",
        type = AudioOutputType.PHONE,
        isActive = true
    ),
    val availableDevices: List<AudioOutputDeviceInfo> = listOf(activeDevice),
    val isCasting: Boolean = false,
    val isCastConnecting: Boolean = false,
    val isCastFrameworkReady: Boolean = false,
    val castRoutes: List<ZuneCastRoute> = emptyList()
)

/**
 * Monitor reactivo y controlador de rutas de salida de audio respaldado por [AudioManager]
 * ([AudioDeviceCallback]), [UiModeManager] (Android Auto / Car Mode) y [MediaRouter] /
 * [ZuneCastManager] (Google Cast y rutas activas).
 *
 * No utiliza `setCommunicationDevice` ni `isSpeakerphoneOn` para evitar conmutar la reproducción
 * musical estándar al modo de llamada/VoIP, previniendo bloqueos o retrasos en `AudioTrack`.
 */
@Singleton
class AudioOutputMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val castManager: ZuneCastManager
) {
    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val uiModeManager: UiModeManager? =
        context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _preferredDeviceId = MutableStateFlow<Int?>(null)
    val preferredDeviceId: StateFlow<Int?> = _preferredDeviceId.asStateFlow()

    @Volatile
    private var cachedRemoteMediaRoute: AudioOutputDeviceInfo? = null

    private val routingRefreshTrigger = MutableSharedFlow<Unit>(extraBufferCapacity = 16)

    fun observeOutputState(): Flow<AudioOutputState> {
        return combine(
            observeHardwareOutputs(),
            castManager.castState,
            _preferredDeviceId
        ) { hardwareState, castState, _ ->
            mergeHardwareAndCastState(hardwareState, castState)
        }.distinctUntilChanged()
    }

    /**
     * Busca el [AudioDeviceInfo] real de salida del sistema correspondiente al [deviceId] indicado.
     * Solo devuelve el dispositivo si sigue conectado en [AudioManager.GET_DEVICES_OUTPUTS].
     */
    fun findOutputDeviceById(deviceId: Int?): AudioDeviceInfo? {
        val targetId = deviceId ?: return null
        val manager = audioManager ?: return null
        return runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.id == targetId }
        }.getOrNull()
    }

    /**
     * Registra la preferencia explícita del usuario hacia [device] si sigue conectado en
     * [AudioManager.GET_DEVICES_OUTPUTS]:
     * - Si el dispositivo ya no está conectado, limpia la preferencia (`null`) de inmediato.
     * - Si no hay periféricos externos conectados y se elige el altavoz integrado, deja la
     *   preferencia en `null` para usar el enrutamiento nativo rápido de ExoPlayer.
     * - No llama a `setCommunicationDevice` ni fuerza `MediaRouter.selectRoute` en rutas locales.
     */
    fun selectOutputDevice(device: AudioOutputDeviceInfo): Boolean {
        if (device.isRemoteCast || device.id < 0) return false
        val manager = audioManager ?: return false

        val outputs = runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        }.getOrNull() ?: return false
        val targetInfo = outputs.firstOrNull { it.id == device.id } ?: run {
            clearPreferredOutputDevice()
            return false
        }

        val hasExternalOutputs = outputs.any { isExternalAudioOutput(it) }
        val isBuiltInTarget = targetInfo.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
            targetInfo.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE

        // Solo si había una ruta remota Cast activa en MediaRouter volvemos a la ruta predeterminada
        resetRemoteMediaRouteIfNeeded()

        _preferredDeviceId.value = if (isBuiltInTarget && !hasExternalOutputs) {
            null
        } else {
            targetInfo.id
        }
        routingRefreshTrigger.tryEmit(Unit)
        return true
    }

    fun clearPreferredOutputDevice() {
        _preferredDeviceId.value = null
        routingRefreshTrigger.tryEmit(Unit)
    }

    private fun resetRemoteMediaRouteIfNeeded() {
        if (cachedRemoteMediaRoute == null) return
        mainHandler.post {
            runCatching {
                val router = MediaRouter.getInstance(context)
                val current = router.selectedRoute
                if (!current.isDefault &&
                    !current.isBluetooth &&
                    current.playbackType == MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE
                ) {
                    router.selectRoute(router.defaultRoute)
                }
                cachedRemoteMediaRoute = null
            }
        }
    }

    private fun isExternalAudioOutput(device: AudioDeviceInfo): Boolean {
        return when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BUS,
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            AudioDeviceInfo.TYPE_HDMI_EARC,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_AUX_LINE -> true
            else -> false
        }
    }

    private fun observeHardwareOutputs(): Flow<AudioOutputState> = callbackFlow {
        val manager = audioManager
        if (manager == null) {
            trySend(AudioOutputState())
            close()
            return@callbackFlow
        }

        val emitCurrent = {
            routingRefreshTrigger.tryEmit(Unit)
        }

        trySend(readCurrentOutputState(manager))

        val refreshJob = launch {
            routingRefreshTrigger.collect {
                trySend(readCurrentOutputState(manager))
            }
        }

        val deviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                val addedExternal = addedDevices?.any(::isExternalAudioOutput) == true
                if (addedExternal && _preferredDeviceId.value != null) {
                    _preferredDeviceId.value = null
                }
                emitCurrent()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                val currentPrefId = _preferredDeviceId.value
                if (currentPrefId != null) {
                    val stillConnected = runCatching {
                        manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                            .any { it.id == currentPrefId }
                    }.getOrDefault(false)
                    val wasRemoved = removedDevices?.any { it.id == currentPrefId } == true
                    if (wasRemoved || !stillConnected) {
                        clearPreferredOutputDevice()
                    }
                }
                emitCurrent()
            }
        }
        manager.registerAudioDeviceCallback(deviceCallback, mainHandler)

        val stateReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                emitCurrent()
            }
        }
        val intentFilter = IntentFilter().apply {
            addAction(AudioManager.ACTION_HEADSET_PLUG)
            addAction(UiModeManager.ACTION_ENTER_CAR_MODE)
            addAction(UiModeManager.ACTION_EXIT_CAR_MODE)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
        }
        val receiverRegistered = runCatching {
            ContextCompat.registerReceiver(
                context,
                stateReceiver,
                intentFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            true
        }.getOrDefault(false)

        var routerRef: MediaRouter? = null
        val refreshRemoteRouteOnMain: (MediaRouter) -> Unit = { router ->
            cachedRemoteMediaRoute = readSelectedRemoteRoute(router)
            emitCurrent()
        }
        val routerCallback = object : MediaRouter.Callback() {
            override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
                refreshRemoteRouteOnMain(router)
            }

            override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
                refreshRemoteRouteOnMain(router)
            }

            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
                refreshRemoteRouteOnMain(router)
            }

            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
                refreshRemoteRouteOnMain(router)
            }
        }
        val isClosed = AtomicBoolean(false)
        mainHandler.post {
            if (isClosed.get()) return@post
            runCatching {
                val router = MediaRouter.getInstance(context)
                val selector = MediaRouteSelector.Builder()
                    .addControlCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK)
                    .build()
                // Observación pasiva (flags = 0): evita escaneos activos continuos durante la reproducción.
                router.addCallback(selector, routerCallback, 0)
                routerRef = router
                cachedRemoteMediaRoute = readSelectedRemoteRoute(router)
                emitCurrent()
            }
        }

        awaitClose {
            isClosed.set(true)
            refreshJob.cancel()
            manager.unregisterAudioDeviceCallback(deviceCallback)
            if (receiverRegistered) {
                runCatching { context.unregisterReceiver(stateReceiver) }
            }
            mainHandler.post {
                runCatching { routerRef?.removeCallback(routerCallback) }
                routerRef = null
            }
        }
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()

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
        val manualPreferredId = _preferredDeviceId.value

        // 1. Ruta remota seleccionada en MediaRouter (Chromecast / TV / Cast no-Bluetooth)
        detectSelectedRemoteMediaRoute()?.let { remoteDevice ->
            detected += (-2 to remoteDevice)
        }

        // 2. Android Auto / Modo coche del sistema activo
        if (isCarModeActive()) {
            detected += (
                -1 to AudioOutputDeviceInfo(
                    id = CAR_MODE_DEVICE_ID,
                    name = "Android Auto",
                    type = AudioOutputType.CAR,
                    isActive = false
                )
            )
        }

        val hasBuiltInEarpiece = outputs.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
        val builtInSpeakerSelected = manualPreferredId != null &&
            outputs.any { it.id == manualPreferredId && it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        val builtInSpeakerMode = builtInSpeakerSelected

        outputs.forEach { device ->
            val mapped = mapOutputDevice(
                device = device,
                hasBuiltInEarpiece = hasBuiltInEarpiece,
                builtInSpeakerMode = builtInSpeakerMode
            ) ?: return@forEach
            detected += mapped
        }

        if (detected.isEmpty()) {
            return AudioOutputState()
        }

        // Prioridad: Ruta remota -> Android Auto/Vehículo -> Bluetooth -> USB -> Audífonos cableados
        // -> HDMI -> Altavoz/Teléfono integrado (respetando la selección manual del usuario si sigue conectada)
        val sorted = detected
            .sortedBy { it.first }
            .map { it.second }
            .distinctBy { "${it.type}_${it.name}" }

        val preferredIndex = manualPreferredId?.let { targetId ->
            sorted.indexOfFirst { it.id == targetId }.takeIf { it >= 0 }
        }
        val speakerCommIndex = if (preferredIndex == null && builtInSpeakerMode) {
            sorted.indexOfFirst { it.type == AudioOutputType.SPEAKER && it.id > 0 }.takeIf { it >= 0 }
        } else {
            null
        }
        val activeIndex = preferredIndex ?: speakerCommIndex ?: 0

        val devicesWithActive = sorted.mapIndexed { idx, info ->
            info.copy(isActive = idx == activeIndex)
        }

        return AudioOutputState(
            activeDevice = devicesWithActive[activeIndex],
            availableDevices = devicesWithActive
        )
    }

    private fun detectSelectedRemoteMediaRoute(): AudioOutputDeviceInfo? {
        return cachedRemoteMediaRoute
    }

    private fun readSelectedRemoteRoute(router: MediaRouter): AudioOutputDeviceInfo? {
        return runCatching {
            val route = router.selectedRoute
            if (!route.isDefault && !route.isBluetooth && route.playbackType == MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE) {
                AudioOutputDeviceInfo(
                    id = MEDIA_ROUTER_REMOTE_DEVICE_ID,
                    name = route.name.takeIf { it.isNotBlank() } ?: "Cast",
                    type = AudioOutputType.CAST,
                    isActive = false,
                    isRemoteCast = true
                )
            } else {
                null
            }
        }.getOrNull()
    }

    private fun isCarModeActive(): Boolean {
        val uiModeType = runCatching { uiModeManager?.currentModeType }.getOrNull()
        if (uiModeType == Configuration.UI_MODE_TYPE_CAR) return true
        val configMode = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        return configMode == Configuration.UI_MODE_TYPE_CAR
    }

    private fun mapOutputDevice(
        device: AudioDeviceInfo,
        hasBuiltInEarpiece: Boolean,
        builtInSpeakerMode: Boolean
    ): Pair<Int, AudioOutputDeviceInfo>? {
        val rawName = device.productName?.toString()?.trim().orEmpty()
        val isGenericModelName = rawName.isBlank() ||
            rawName.equals(Build.MODEL, ignoreCase = true) ||
            rawName.equals(Build.DEVICE, ignoreCase = true)

        return when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID -> {
                val classifiedType = classifyBluetoothOutputType(rawName)
                val fallbackName = when (classifiedType) {
                    AudioOutputType.CAR -> "Auto Bluetooth"
                    AudioOutputType.SPEAKER -> "Altavoz Bluetooth"
                    else -> "Audífonos Bluetooth"
                }
                val label = if (!isGenericModelName) rawName else fallbackName
                0 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = classifiedType,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_BLE_SPEAKER -> {
                val label = if (!isGenericModelName) rawName else "Altavoz Bluetooth"
                0 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.SPEAKER,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> {
                val classifiedType = classifyBluetoothOutputType(rawName)
                val label = if (!isGenericModelName) rawName else "Bluetooth"
                1 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = classifiedType,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_USB_HEADSET -> {
                val label = if (!isGenericModelName) rawName else "Audífonos USB"
                2 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.WIRED_HEADSET,
                    isActive = false
                )
            }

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

            AudioDeviceInfo.TYPE_BUS -> {
                val label = if (!isGenericModelName) rawName else "Audio del vehículo"
                4 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.CAR,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            AudioDeviceInfo.TYPE_HDMI_EARC,
            AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> {
                val label = if (!isGenericModelName) rawName else "TV / HDMI"
                5 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.HDMI_OR_CAST,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_AUX_LINE -> {
                val label = if (!isGenericModelName) rawName else "Parlante externo"
                6 to AudioOutputDeviceInfo(
                    id = device.id,
                    name = label,
                    type = AudioOutputType.SPEAKER,
                    isActive = false
                )
            }

            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> {
                if (builtInSpeakerMode || !hasBuiltInEarpiece) {
                    7 to AudioOutputDeviceInfo(
                        id = device.id,
                        name = "Altavoz",
                        type = AudioOutputType.SPEAKER,
                        isActive = false
                    )
                } else {
                    7 to AudioOutputDeviceInfo(
                        id = device.id,
                        name = "Teléfono",
                        type = AudioOutputType.PHONE,
                        isActive = false
                    )
                }
            }

            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> {
                if (!builtInSpeakerMode) {
                    8 to AudioOutputDeviceInfo(
                        id = device.id,
                        name = "Teléfono",
                        type = AudioOutputType.PHONE,
                        isActive = false
                    )
                } else {
                    null
                }
            }

            else -> null
        }
    }

    private fun classifyBluetoothOutputType(rawName: String): AudioOutputType {
        val normalized = rawName.lowercase(Locale.ROOT)
        if (normalized.isBlank()) return AudioOutputType.BLUETOOTH
        if (CAR_KEYWORDS.any { keyword -> normalized.contains(keyword) }) {
            return AudioOutputType.CAR
        }
        if (SPEAKER_KEYWORDS.any { keyword -> normalized.contains(keyword) }) {
            return AudioOutputType.SPEAKER
        }
        return AudioOutputType.BLUETOOTH
    }

    companion object {
        private const val CAST_ACTIVE_DEVICE_ID = -9901
        private const val MEDIA_ROUTER_REMOTE_DEVICE_ID = -9902
        private const val CAR_MODE_DEVICE_ID = -9903

        private val CAR_KEYWORDS = listOf(
            "android auto",
            "carplay",
            "car audio",
            "car kit",
            "carkit",
            "handsfree",
            "hands-free",
            "mylink",
            "uconnect",
            "sync",
            "mbux",
            "idrive",
            "toyota",
            "honda",
            "ford",
            "chevrolet",
            "mazda",
            "hyundai",
            "kia",
            "nissan",
            "subaru",
            "volkswagen",
            "bmw",
            "mercedes",
            "audi mmi",
            "renault",
            "peugeot",
            "jeep",
            "tesla",
            "volvo",
            "suzuki",
            "mitsubishi",
            "pioneer",
            "kenwood",
            "alpine",
            "vehiculo",
            "vehículo",
            "coche",
            "auto ",
            " car"
        )

        private val SPEAKER_KEYWORDS = listOf(
            "speaker",
            "parlante",
            "altavoz",
            "bocina",
            "soundbar",
            "boombox",
            "jbl",
            "bose soundlink",
            "soundlink",
            "marshall",
            "sonos",
            "homepod",
            "nest audio",
            "google home",
            "echo",
            "megaboom",
            "wonderboom",
            "ue boom",
            "flip ",
            "charge ",
            "xtreme",
            "partybox",
            "srs-",
            "soundcore"
        )
    }
}
