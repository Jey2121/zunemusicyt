package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlin.math.roundToInt

/**
 * Construye y memoiza un [ImageRequest] de Coil 3 con dimensiones explícitas en píxeles
 * calculadas mediante [LocalDensity], evitando reconstruir solicitudes en recomposiciones
 * y evitando decodificar bitmaps sobredimensionados sin perder nitidez visual.
 */
@Composable
internal fun rememberZuneImageRequest(
    data: Any?,
    width: Dp,
    height: Dp = width,
    crossfadeMs: Int = 150
): ImageRequest? {
    if (data == null || (data is String && data.isBlank())) return null
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { width.toPx() }.roundToInt().coerceAtLeast(1)
    val heightPx = with(density) { height.toPx() }.roundToInt().coerceAtLeast(1)
    return remember(context, data, widthPx, heightPx, crossfadeMs) {
        ImageRequest.Builder(context)
            .data(data)
            .size(widthPx, heightPx)
            .apply {
                if (crossfadeMs > 0) {
                    crossfade(crossfadeMs)
                } else {
                    crossfade(false)
                }
            }
            .build()
    }
}
