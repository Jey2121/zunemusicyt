package com.example.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/**
 * Proveedor singleton del cliente base [OkHttpClient] para toda la aplicación.
 *
 * Centraliza el [ConnectionPool] y el [okhttp3.Dispatcher] para reutilizar sockets TLS/HTTP2
 * entre InnerTubeX, YouTube Music, reproducción de audio, descarga offline, letras y Coil 3.
 * Cada consumidor deriva sus timeouts o interceptores propios mediante `newBuilder()` sin crear
 * pools independientes ni interceptores de volcado de cuerpo en release.
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideBaseOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
}

/**
 * Variante segura de [runCatching] que relanza siempre [CancellationException] para preservar
 * la cancelación estructurada en corrutinas, y captura únicamente [Exception] recuperables.
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        Result.failure(e)
    }
}
