package com.example

import android.app.Application
import com.example.data.remote.ytmusic.YouTubeMusicClient
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Punto de entrada de la aplicación Zune Music con inyección de dependencias Hilt.
 * Restaura automáticamente al iniciar la app las cookies de sesión cifradas (`SAPISID`, `SID`,
 * `HSID`, `SSID`) y el `visitorData` persistidos para mantener la sesión activa de YouTube Music.
 */
@HiltAndroidApp
class ZuneApplication : Application() {

    @Inject
    lateinit var youTubeMusicClient: YouTubeMusicClient

    override fun onCreate() {
        super.onCreate()
        youTubeMusicClient.restorePersistedSessionAsync()
    }
}
