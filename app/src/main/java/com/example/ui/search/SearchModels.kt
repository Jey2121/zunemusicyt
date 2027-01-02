package com.example.ui.search

import androidx.compose.runtime.Immutable

/**
 * Categorías principales de búsqueda en Zune Music.
 * Al cambiar entre pestañas los resultados ya precargados se muestran de forma instantánea.
 */
enum class SearchSourceFilter {
    SONGS,
    PLAYLISTS,
    ARTISTS,
    PODCASTS,
    LOCAL
}

/**
 * Perfil oficial de artista mostrado en la pestaña "Artistas" de búsqueda y utilizado
 * para abrir su pantalla de detalle.
 */
@Immutable
data class SearchArtistResult(
    val browseId: String,
    val name: String,
    val subtitle: String = "",
    val avatarUrl: String? = null
)
