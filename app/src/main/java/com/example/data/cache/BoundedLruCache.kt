package com.example.data.cache

import java.io.File
import java.util.LinkedHashMap

/**
 * Caché LRU en memoria sincronizada y acotada en tamaño máximo de entradas.
 * Utiliza un [LinkedHashMap] en modo `accessOrder = true` para expulsar siempre la entrada
 * menos usada recientemente al superar [maxEntries].
 */
class BoundedLruCache<K : Any, V : Any>(
    private val maxEntries: Int
) {
    init {
        require(maxEntries > 0) { "maxEntries debe ser > 0" }
    }

    private val lock = Any()
    private val map = object : LinkedHashMap<K, V>(
        minOf(maxEntries, 16).coerceAtLeast(4),
        0.75f,
        true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean {
            return size > maxEntries
        }
    }

    val size: Int
        get() = synchronized(lock) { map.size }

    fun isEmpty(): Boolean = synchronized(lock) { map.isEmpty() }

    fun isNotEmpty(): Boolean = synchronized(lock) { map.isNotEmpty() }

    operator fun get(key: K): V? = synchronized(lock) { map[key] }

    operator fun set(key: K, value: V) {
        synchronized(lock) {
            map[key] = value
        }
    }

    fun put(key: K, value: V): V? = synchronized(lock) { map.put(key, value) }

    fun remove(key: K): V? = synchronized(lock) { map.remove(key) }

    fun containsKey(key: K): Boolean = synchronized(lock) { map.containsKey(key) }

    fun clear() {
        synchronized(lock) {
            map.clear()
        }
    }

    fun removeIf(predicate: (K, V) -> Boolean) {
        synchronized(lock) {
            val iterator = map.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (predicate(entry.key, entry.value)) {
                    iterator.remove()
                }
            }
        }
    }

    /**
     * Conserva únicamente las [keepCount] entradas más recientemente usadas.
     */
    fun trimToSize(keepCount: Int) {
        val target = keepCount.coerceAtLeast(0)
        synchronized(lock) {
            if (target == 0) {
                map.clear()
                return
            }
            val iterator = map.entries.iterator()
            while (map.size > target && iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }

    fun entriesSnapshot(): List<Pair<K, V>> = synchronized(lock) {
        map.entries.map { it.key to it.value }
    }

    fun valuesSnapshot(): List<V> = synchronized(lock) {
        map.values.toList()
    }
}

/**
 * Política de mantenimiento LRU en disco para directorios de caché de carátulas y temporales:
 * 1. Elimina archivos vacíos o huérfanos más antiguos que [maxAgeMs] (7 días por defecto).
 * 2. Si el tamaño total supera [maxBytes] (50 MB por defecto), elimina los archivos con
 *    `lastModified` más antiguo hasta quedar dentro de la cuota.
 */
internal fun pruneDiskCacheDirectoryLru(
    dir: File,
    maxBytes: Long = DEFAULT_MAX_DISK_CACHE_BYTES,
    maxAgeMs: Long = DEFAULT_MAX_DISK_CACHE_AGE_MS,
    nowEpochMs: Long = System.currentTimeMillis()
): Int {
    if (!dir.exists() || !dir.isDirectory) return 0
    val files = dir.listFiles()?.filter { it.isFile } ?: return 0
    if (files.isEmpty()) return 0

    var deletedCount = 0
    val cutoffMs = nowEpochMs - maxAgeMs
    val remaining = mutableListOf<File>()
    var totalBytes = 0L

    for (file in files) {
        val lastMod = file.lastModified()
        if ((lastMod in 1L until cutoffMs) || file.length() <= 0L) {
            if (file.delete()) {
                deletedCount++
                continue
            }
        }
        remaining += file
        totalBytes += file.length().coerceAtLeast(0L)
    }

    if (totalBytes > maxBytes) {
        val sortedByOldest = remaining.sortedBy { it.lastModified() }
        for (file in sortedByOldest) {
            if (totalBytes <= maxBytes) break
            val size = file.length().coerceAtLeast(0L)
            if (file.delete()) {
                totalBytes -= size
                deletedCount++
            }
        }
    }
    return deletedCount
}

internal const val DEFAULT_MAX_DISK_CACHE_BYTES: Long = 50L * 1024L * 1024L // 50 MB
internal const val DEFAULT_MAX_DISK_CACHE_AGE_MS: Long = 7L * 24L * 60L * 60L * 1000L // 7 días
