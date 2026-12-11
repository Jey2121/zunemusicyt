package com.example

import android.app.Application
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
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .allowHardware(true)
            .crossfade(120)
            .build()
    }
}
