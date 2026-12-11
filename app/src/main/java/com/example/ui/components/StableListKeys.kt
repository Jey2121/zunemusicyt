package com.example.ui.components

import androidx.compose.runtime.Immutable

/**
 * Envuelve un elemento de lista con una clave estable basada en su identificador de dominio.
 * Si el mismo identificador aparece más de una vez en la misma lista (por ejemplo en resultados
 * de búsqueda o playlists con pistas repetidas), agrega un sufijo determinista por ocurrencia
 * (`#1`, `#2`, ...) en lugar de depender del índice global de la lista.
 */
@Immutable
internal data class KeyedListItem<T>(
    val key: String,
    val item: T
)

internal fun <T> List<T>.withOccurrenceKeys(
    prefix: String,
    idSelector: (T) -> String
): List<KeyedListItem<T>> {
    if (isEmpty()) return emptyList()
    val seenCounts = HashMap<String, Int>(size)
    return map { element ->
        val rawId = idSelector(element).ifBlank { "empty" }
        val occurrence = seenCounts[rawId] ?: 0
        seenCounts[rawId] = occurrence + 1
        val stableKey = if (occurrence == 0) {
            "${prefix}_$rawId"
        } else {
            "${prefix}_${rawId}#$occurrence"
        }
        KeyedListItem(key = stableKey, item = element)
    }
}
