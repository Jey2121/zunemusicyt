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
import com.example.data.cache.BoundedLruCache
import kotlin.math.roundToInt

private const val MAX_MEMORY_KEY_INDEX_ENTRIES = 128

private val coilMemoryKeyIndex = BoundedLruCache<String, MemoryCache.Key>(MAX_MEMORY_KEY_INDEX_ENTRIES)

/**
 * Limpia el índice ligero de claves de caché en memoria de Coil (llamar al vaciar MemoryCache).
 */
internal fun clearCoilMemoryKeyIndex() {
    coilMemoryKeyIndex.clear()
}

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
        val targetKey = data.toString()
        val placeholderKey = if (reuseMemoryCachePlaceholder) {
            findExistingMemoryCacheKey(context, targetKey)
        } else {
            null
        }
        ImageRequest.Builder(context)
            .data(data)
            .size(widthPx, heightPx)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .listener(
                onSuccess = { _, result ->
                    result.memoryCacheKey?.let { key ->
                        recordMemoryCacheKey(targetKey, key)
                    }
                }
            )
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

private fun findExistingMemoryCacheKey(context: Context, targetKey: String): MemoryCache.Key? {
    if (targetKey.isBlank()) return null
    val memoryCache = SingletonImageLoader.get(context).memoryCache ?: return null
    val indexedKey = coilMemoryKeyIndex[targetKey] ?: return null
    return if (memoryCache[indexedKey] != null) {
        indexedKey
    } else {
        coilMemoryKeyIndex.remove(targetKey)
        null
    }
}

private fun recordMemoryCacheKey(targetKey: String, newKey: MemoryCache.Key) {
    if (targetKey.isBlank()) return
    val existing = coilMemoryKeyIndex[targetKey]
    if (existing == null || parseCoilSizeArea(newKey.extras["coil#size"]) >= parseCoilSizeArea(existing.extras["coil#size"])) {
        coilMemoryKeyIndex[targetKey] = newKey
    }
}

private fun parseCoilSizeArea(sizeExtra: String?): Long {
    if (sizeExtra.isNullOrBlank()) return 0L
    val separator = sizeExtra.indexOf('x')
    if (separator <= 0 || separator >= sizeExtra.lastIndex) return 0L
    val w = sizeExtra.substring(0, separator).toLongOrNull() ?: return 0L
    val h = sizeExtra.substring(separator + 1).toLongOrNull() ?: return 0L
    return w * h
}
