package com.example.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlin.math.roundToInt

/**
 * Construye y memoiza un [ImageRequest] de Coil 3 con dimensiones explícitas en píxeles
 * calculadas mediante [LocalDensity], evitando reconstruir solicitudes en recomposiciones
 * y evitando decodificar bitmaps sobredimensionados sin perder nitidez visual.
 *
 * Cuando [reuseMemoryCachePlaceholder] es `true`, reutiliza cualquier entrada ya presente
 * en la caché en memoria de Coil para la misma URI mediante `placeholderMemoryCacheKey`
 * con `CachePolicy.ENABLED`, pintando la carátula desde el primer frame sin destello.
 */
@Composable
internal fun rememberZuneImageRequest(
    data: Any?,
    width: Dp,
    height: Dp = width,
    crossfadeMs: Int = 150,
    reuseMemoryCachePlaceholder: Boolean = false
): ImageRequest? {
    if (data == null || (data is String && data.isBlank())) return null
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { width.toPx() }.roundToInt().coerceAtLeast(1)
    val heightPx = with(density) { height.toPx() }.roundToInt().coerceAtLeast(1)
    return remember(context, data, widthPx, heightPx, crossfadeMs, reuseMemoryCachePlaceholder) {
        val placeholderKey = if (reuseMemoryCachePlaceholder) {
            findExistingMemoryCacheKey(context, data)
        } else {
            null
        }
        ImageRequest.Builder(context)
            .data(data)
            .size(widthPx, heightPx)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .apply {
                if (placeholderKey != null) {
                    placeholderMemoryCacheKey(placeholderKey)
                }
                if (crossfadeMs > 0) {
                    crossfade(crossfadeMs)
                } else {
                    crossfade(false)
                }
            }
            .build()
    }
}

private fun findExistingMemoryCacheKey(context: Context, data: Any): MemoryCache.Key? {
    val memoryCache = SingletonImageLoader.get(context).memoryCache ?: return null
    val targetKey = data.toString()
    if (targetKey.isBlank()) return null
    var bestMatch: MemoryCache.Key? = null
    var bestArea = -1L
    for (entryKey in memoryCache.keys) {
        if (entryKey.key != targetKey) continue
        val area = parseCoilSizeArea(entryKey.extras["coil#size"])
        if (bestMatch == null || area > bestArea) {
            bestMatch = entryKey
            bestArea = area
        }
    }
    return bestMatch
}

private fun parseCoilSizeArea(sizeExtra: String?): Long {
    if (sizeExtra.isNullOrBlank()) return 0L
    val separator = sizeExtra.indexOf('x')
    if (separator <= 0 || separator >= sizeExtra.lastIndex) return 0L
    val w = sizeExtra.substring(0, separator).toLongOrNull() ?: return 0L
    val h = sizeExtra.substring(separator + 1).toLongOrNull() ?: return 0L
    return w * h
}
