package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.allowHardware
import coil3.request.crossfade
import com.example.data.remote.metadata.MetadataProvider
import com.example.data.remote.ytmusic.YouTubeMusicClient
import com.example.data.repository.HybridMusicRepository
import com.example.diagnostics.ZuneDiagnosticLog
import com.example.playback.ZunePlaybackCache
import com.example.ui.components.clearCoilMemoryKeyIndex
import dagger.hilt.android.HiltAndroidApp
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.OkHttpClient
import javax.inject.Inject

/**
 * Punto de entrada de Hilt para Zune Music.
 * Configura un [SingletonImageLoader] compartido de Coil 3 con el pool [OkHttpClient] unificado,
 * caché en memoria (25% RAM), caché en disco (100 MB), bitmaps por hardware y crossfade ligero
 * (120 ms) para evitar caídas de cuadros durante el desplazamiento rápido en dispositivos físicos.
 */
@HiltAndroidApp
class ZuneApplication : Application(), SingletonImageLoader.Factory {

    @Inject
    lateinit var baseOkHttpClient: OkHttpClient

    @Inject
    lateinit var metadataProvider: MetadataProvider

    @Inject
    lateinit var youTubeMusicClient: YouTubeMusicClient

    @Inject
    lateinit var hybridMusicRepository: HybridMusicRepository

    @Inject
    lateinit var playbackCache: ZunePlaybackCache

    override fun onCreate() {
        super.onCreate()
        ZuneDiagnosticLog.init(this)
        ZuneDiagnosticLog.installCrashHandler()
    }

    private val coilHttpClient: HttpClient by lazy {
        HttpClient(OkHttp) {
            engine {
                if (::baseOkHttpClient.isInitialized) {
                    preconfigured = baseOkHttpClient
                }
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(KtorNetworkFetcherFactory(httpClient = { coilHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_artwork_cache"))
                    .maxSizeBytes(50L * 1024L * 1024L)
                    .build()
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .allowHardware(true)
            .crossfade(120)
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            trimAppMemoryCaches(aggressive = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        }
    }

    @Deprecated("Overrides Application.onLowMemory for legacy low-memory callbacks")
    override fun onLowMemory() {
        @Suppress("DEPRECATION")
        super.onLowMemory()
        trimAppMemoryCaches(aggressive = true)
    }

    private fun trimAppMemoryCaches(aggressive: Boolean) {
        val memoryCache = SingletonImageLoader.get(this).memoryCache
        if (aggressive) {
            memoryCache?.clear()
            clearCoilMemoryKeyIndex()
        } else {
            memoryCache?.let { it.trimToSize(it.maxSize / 2L) }
        }
        if (::metadataProvider.isInitialized) {
            metadataProvider.trimMemory(aggressive = aggressive)
        }
        if (::youTubeMusicClient.isInitialized) {
            youTubeMusicClient.trimMemory(aggressive = aggressive)
        }
        if (::hybridMusicRepository.isInitialized) {
            hybridMusicRepository.trimMemory(aggressive = aggressive)
        }
        if (::playbackCache.isInitialized) {
            playbackCache.trimMemory(aggressive = aggressive)
        }
    }
}
