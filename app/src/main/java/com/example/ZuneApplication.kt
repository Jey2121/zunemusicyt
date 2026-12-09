package com.example

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Punto de entrada de la aplicación Zune Music con inyección de dependencias Hilt.
 */
@HiltAndroidApp
class ZuneApplication : Application()
