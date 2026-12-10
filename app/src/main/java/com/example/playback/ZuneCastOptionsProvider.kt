package com.example.playback

import android.content.Context
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions

/**
 * Proveedor oficial de opciones de Google Cast para Media3 [androidx.media3.cast.CastPlayer].
 * Desactiva la notificación y MediaSession heredadas del Cast SDK para que el [androidx.media3.session.MediaLibrarySession]
 * de [ZunePlaybackService] sea la única fuente de verdad para notificaciones, pantalla de bloqueo y Android Auto.
 */
@Suppress("unused")
class ZuneCastOptionsProvider : OptionsProvider {

    override fun getCastOptions(context: Context): CastOptions {
        val castMediaOptions = CastMediaOptions.Builder()
            .setNotificationOptions(null)
            .setMediaSessionEnabled(false)
            .build()

        return CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setStopReceiverApplicationWhenEndingSession(true)
            .setResumeSavedSession(true)
            .setEnableReconnectionService(true)
            .setCastMediaOptions(castMediaOptions)
            .build()
    }

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}
