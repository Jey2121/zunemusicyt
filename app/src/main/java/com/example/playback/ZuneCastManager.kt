package com.example.playback

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dispositivo Chromecast / Google Cast descubierto en la red local mediante [MediaRouter].
 */
@Immutable
data class ZuneCastRoute(
    val id: String,
    val name: String,
    val description: String = "",
    val isSelected: Boolean = false,
    val isConnecting: Boolean = false
)

/**
 * Estado reactivo en tiempo real de la sesión de transmisión de Google Cast.
 */
@Immutable
data class ZuneCastState(
    val isCastFrameworkReady: Boolean = false,
    val isCasting: Boolean = false,
    val isConnecting: Boolean = false,
    val connectedDeviceName: String? = null,
    val availableRoutes: List<ZuneCastRoute> = emptyList()
)

/**
 * Gestor singleton de [CastContext] y [MediaRouter] para Zune Music:
 * - Inicializa `CastContext` de forma asíncrona y segura (sin fallos si Google Play Services no está presente).
 * - Descubre rutas Cast activas en la red local y expone su estado en tiempo real vía [castState].
 * - Permite seleccionar o desconectar un dispositivo Chromecast directamente desde la hoja de salida de audio.
 */
@Singleton
class ZuneCastManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private sealed class PendingReadyCallback {
        abstract fun invoke(context: CastContext)
        abstract fun isAlive(): Boolean
        open fun matchesOwner(owner: Any): Boolean = false

        class Strong(private val callback: (CastContext) -> Unit) : PendingReadyCallback() {
            override fun invoke(context: CastContext) {
                callback(context)
            }

            override fun isAlive(): Boolean = true
        }

        class WeakOwner<T : Any>(
            owner: T,
            private val callback: (T, CastContext) -> Unit
        ) : PendingReadyCallback() {
            private val ownerRef = WeakReference(owner)

            override fun invoke(context: CastContext) {
                val target = ownerRef.get() ?: return
                callback(target, context)
            }

            override fun isAlive(): Boolean = ownerRef.get() != null

            override fun matchesOwner(owner: Any): Boolean = ownerRef.get() === owner
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val initRequested = AtomicBoolean(false)
    private val readyCallbacks = CopyOnWriteArrayList<PendingReadyCallback>()

    @Volatile
    private var castContext: CastContext? = null

    private var mediaRouter: MediaRouter? = null
    private var routeCallbackRegistered = false
    private val startedActivities: MutableSet<Activity> = Collections.newSetFromMap(WeakHashMap())
    private var isAppInForeground = isProcessCurrentlyForeground()
    private var inferredForegroundAtInit = isAppInForeground
    private var startedActivityCount = if (isAppInForeground) 1 else 0
    private var isActiveDiscoveryRequested = false
    private var isDiscoveryEnabledByInit = false

    private val _castState = MutableStateFlow(ZuneCastState())
    val castState: StateFlow<ZuneCastState> = _castState.asStateFlow()

    val routeSelector: MediaRouteSelector by lazy {
        MediaRouteSelector.Builder()
            .addControlCategory(
                CastMediaControlIntent.categoryForCast(
                    CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
                )
            )
            .build()
    }

    private val sessionManagerListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {
            updateFromSession(session, connecting = true)
        }

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            updateFromSession(session, connecting = false)
            refreshDiscoveredRoutes()
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            clearActiveCastSession()
            refreshDiscoveredRoutes()
        }

        override fun onSessionEnding(session: CastSession) {
            clearActiveCastSession()
        }

        override fun onSessionEnded(session: CastSession, error: Int) {
            clearActiveCastSession()
            refreshDiscoveredRoutes()
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) {
            updateFromSession(session, connecting = true)
        }

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            updateFromSession(session, connecting = false)
            refreshDiscoveredRoutes()
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            clearActiveCastSession()
            refreshDiscoveredRoutes()
        }

        override fun onSessionSuspended(session: CastSession, reason: Int) {
            _castState.update { it.copy(isConnecting = true) }
        }
    }

    private val mediaRouterCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshDiscoveredRoutes()
        }

        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshDiscoveredRoutes()
        }

        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
            refreshDiscoveredRoutes()
        }

        override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
            refreshDiscoveredRoutes()
        }

        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) {
            refreshDiscoveredRoutes()
        }
    }

    private val activityLifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) {
            startedActivities.add(activity)
            inferredForegroundAtInit = false
            startedActivityCount = startedActivities.size
            if (!isAppInForeground) {
                isAppInForeground = true
                mainHandler.post {
                    if (isDiscoveryEnabledByInit || isActiveDiscoveryRequested) {
                        registerMediaRouterCallbackIfForeground()
                    }
                }
            }
        }

        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) {
            val wasTracked = startedActivities.remove(activity)
            if (!wasTracked && inferredForegroundAtInit) {
                inferredForegroundAtInit = false
            }
            startedActivityCount = if (inferredForegroundAtInit) 1 else startedActivities.size
            if (startedActivityCount == 0) {
                isAppInForeground = false
                mainHandler.post {
                    stopMediaRouterDiscovery()
                }
            }
        }

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) {
            val wasTracked = startedActivities.remove(activity)
            if (wasTracked) {
                startedActivityCount = if (inferredForegroundAtInit) 1 else startedActivities.size
                if (startedActivityCount == 0 && isAppInForeground) {
                    isAppInForeground = false
                    mainHandler.post {
                        stopMediaRouterDiscovery()
                    }
                }
            }
        }
    }

    init {
        (context.applicationContext as? Application)
            ?.registerActivityLifecycleCallbacks(activityLifecycleCallbacks)
        ensureInitialized()
    }

    fun getCastContextOrNull(): CastContext? = castContext

    /**
     * Garantiza la inicialización asíncrona de [CastContext] en el hilo principal sin bloquear el arranque.
     */
    fun ensureInitialized(onReady: ((CastContext) -> Unit)? = null) {
        val existing = castContext
        if (existing != null) {
            onReady?.let { cb -> mainHandler.post { cb(existing) } }
            return
        }
        if (onReady != null) {
            pruneDeadCallbacks()
            readyCallbacks += PendingReadyCallback.Strong(onReady)
        }
        startCastInitializationIfNeeded()
    }

    /**
     * Variante segura para componentes con ciclo de vida corto (ej. [ZunePlaybackService]):
     * guarda una [WeakReference] a [owner] para evitar retener el servicio si se destruye antes
     * de que [CastContext] termine de inicializar. La lambda [onReady] no debe capturar `this`.
     */
    fun <T : Any> ensureInitialized(owner: T, onReady: (T, CastContext) -> Unit) {
        val existing = castContext
        if (existing != null) {
            val ownerRef = WeakReference(owner)
            mainHandler.post {
                val target = ownerRef.get() ?: return@post
                onReady(target, existing)
            }
            return
        }
        pruneDeadCallbacks()
        readyCallbacks += PendingReadyCallback.WeakOwner(owner, onReady)
        startCastInitializationIfNeeded()
    }

    /**
     * Elimina cualquier callback pendiente asociado a [owner] (llamar en `onDestroy()`).
     */
    fun cancelPendingCallbacksForOwner(owner: Any) {
        readyCallbacks.removeAll { entry -> !entry.isAlive() || entry.matchesOwner(owner) }
    }

    private fun pruneDeadCallbacks() {
        readyCallbacks.removeAll { entry -> !entry.isAlive() }
    }

    private fun startCastInitializationIfNeeded() {
        if (!initRequested.compareAndSet(false, true)) return

        mainHandler.post {
            isDiscoveryEnabledByInit = true
            registerMediaRouterCallbackIfForeground()
            runCatching {
                val executor = ContextCompat.getMainExecutor(context)
                CastContext.getSharedInstance(context, executor)
                    .addOnSuccessListener(executor) { ctx ->
                        castContext = ctx
                        runCatching {
                            ctx.sessionManager.addSessionManagerListener(
                                sessionManagerListener,
                                CastSession::class.java
                            )
                        }
                        val activeSession = runCatching { ctx.sessionManager.currentCastSession }.getOrNull()
                        val connectedName = activeSession?.castDevice?.friendlyName?.takeIf { it.isNotBlank() }
                        val isConnected = activeSession?.isConnected == true
                        val isConnecting = activeSession?.isConnecting == true

                        _castState.update { state ->
                            state.copy(
                                isCastFrameworkReady = true,
                                isCasting = isConnected,
                                isConnecting = isConnecting,
                                connectedDeviceName = if (isConnected || isConnecting) connectedName else null
                            )
                        }
                        refreshDiscoveredRoutes()
                        val pending = readyCallbacks.toList()
                        readyCallbacks.clear()
                        pending.forEach { entry ->
                            if (entry.isAlive()) {
                                runCatching { entry.invoke(ctx) }
                            }
                        }
                    }
                    .addOnFailureListener(executor) {
                        readyCallbacks.clear()
                        _castState.update { it.copy(isCastFrameworkReady = false) }
                    }
            }.onFailure {
                readyCallbacks.clear()
                _castState.update { it.copy(isCastFrameworkReady = false) }
            }
        }
    }

    /**
     * Inicia un escaneo activo de dispositivos Chromecast en la red local (ideal al abrir el selector).
     */
    fun startActiveDiscovery() {
        mainHandler.post {
            isActiveDiscoveryRequested = true
            registerMediaRouterCallbackIfForeground()
        }
    }

    /**
     * Reduce el escaneo a modo pasivo cuando se cierra el modal para ahorrar batería.
     */
    fun stopActiveDiscovery() {
        mainHandler.post {
            isActiveDiscoveryRequested = false
            if (isAppInForeground) {
                registerMediaRouterCallbackIfForeground()
            } else {
                stopMediaRouterDiscovery()
            }
        }
    }

    /**
     * Conecta directamente a una ruta Chromecast descubierta por su [routeId].
     */
    fun selectRoute(routeId: String) {
        mainHandler.post {
            runCatching {
                val router = mediaRouter ?: MediaRouter.getInstance(context).also { mediaRouter = it }
                val target = router.routes.firstOrNull { it.id == routeId } ?: return@runCatching
                router.selectRoute(target)
                _castState.update { state ->
                    state.copy(
                        isConnecting = true,
                        connectedDeviceName = target.name
                    )
                }
            }
        }
    }

    /**
     * Finaliza la sesión Cast activa y devuelve la reproducción al dispositivo local.
     */
    fun disconnectCast() {
        mainHandler.post {
            runCatching {
                castContext?.sessionManager?.endCurrentSession(true)
            }
            runCatching {
                val router = mediaRouter ?: MediaRouter.getInstance(context).also { mediaRouter = it }
                router.unselect(MediaRouter.UNSELECT_REASON_STOPPED)
            }
            clearActiveCastSession()
            refreshDiscoveredRoutes()
        }
    }

    private fun registerMediaRouterCallbackIfForeground() {
        if (!isAppInForeground) {
            stopMediaRouterDiscovery()
            return
        }
        runCatching {
            val router = mediaRouter ?: MediaRouter.getInstance(context).also { mediaRouter = it }
            if (routeCallbackRegistered) {
                router.removeCallback(mediaRouterCallback)
            }
            val flags = if (isActiveDiscoveryRequested) {
                MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN
            } else {
                MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY
            }
            router.addCallback(routeSelector, mediaRouterCallback, flags)
            routeCallbackRegistered = true
            refreshDiscoveredRoutes()
        }
    }

    private fun stopMediaRouterDiscovery() {
        runCatching {
            val router = mediaRouter ?: return@runCatching
            if (routeCallbackRegistered) {
                router.removeCallback(mediaRouterCallback)
                routeCallbackRegistered = false
            }
        }
    }

    private fun isProcessCurrentlyForeground(): Boolean {
        return runCatching {
            val info = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(info)
            info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }.getOrDefault(false)
    }

    private fun updateFromSession(session: CastSession, connecting: Boolean) {
        val deviceName = session.castDevice?.friendlyName?.takeIf { it.isNotBlank() } ?: "Chromecast"
        _castState.update { state ->
            state.copy(
                isCastFrameworkReady = true,
                isCasting = session.isConnected || !connecting,
                isConnecting = connecting,
                connectedDeviceName = deviceName
            )
        }
    }

    private fun clearActiveCastSession() {
        _castState.update { state ->
            state.copy(
                isCasting = false,
                isConnecting = false,
                connectedDeviceName = null
            )
        }
    }

    private fun refreshDiscoveredRoutes() {
        val router = mediaRouter ?: return
        val discovered = runCatching {
            router.routes
                .filter { route ->
                    !route.isDefault &&
                        route.isEnabled &&
                        route.matchesSelector(routeSelector)
                }
                .map { route ->
                    ZuneCastRoute(
                        id = route.id,
                        name = route.name.orEmpty().ifBlank { "Chromecast" },
                        description = route.description.orEmpty(),
                        isSelected = route.isSelected,
                        isConnecting = route.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTING
                    )
                }
                .distinctBy { it.id }
        }.getOrDefault(emptyList())

        val selectedRoute = discovered.firstOrNull { it.isSelected }
        _castState.update { state ->
            state.copy(
                availableRoutes = discovered,
                connectedDeviceName = state.connectedDeviceName
                    ?: selectedRoute?.name?.takeIf { state.isCasting || state.isConnecting }
            )
        }
    }
}
