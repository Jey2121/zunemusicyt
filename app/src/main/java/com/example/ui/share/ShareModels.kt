package com.example.ui.share

import androidx.compose.runtime.Immutable
import com.example.data.lyrics.LyricLine
import com.example.domain.model.Track

/**
 * Pestañas disponibles en el panel unificado de **Compartir** de Zune Music.
 */
enum class ZuneShareTab {
    MUSIC_ONLY,
    LYRICS
}

/**
 * Estilos de fondo estático seleccionables inline para la tarjeta 9:16 (PNG).
 */
enum class ShareStaticBackdropStyle {
    EXTRACTED_ARTWORK,
    DEEP_OBSIDIAN,
    EDITORIAL_PAPER,
    ZUNE_GRADIENT
}

/**
 * Variantes de tema seleccionables mediante carrusel horizontal sobre la tarjeta de vista previa.
 */
enum class ShareCardThemeVariant {
    DARK,
    LIGHT
}

/**
 * Paleta cromática extraída directamente de la carátula de la pista para pintar tanto la vista
 * previa Compose como la exportación PNG 1080×1920 en [ZuneShareCardRenderer].
 */
@Immutable
data class ShareCardPalette(
    val dominantArgb: Int = 0xFF2B1628.toInt(),
    val secondaryArgb: Int = 0xFF14121C.toInt(),
    val accentArgb: Int = 0xFFEC008C.toInt()
)

/**
 * Estado aislado del panel de **Compartir** en `ZuneViewModel`, completamente desacoplado de
 * `HomeUiState` para evitar recomposiciones innecesarias en `NavHost`.
 */
@Immutable
data class ShareSheetUiState(
    val track: Track? = null,
    val isOnlineTrack: Boolean = false,
    val allowNetworkForAssets: Boolean = false,
    val lyrics: List<LyricLine> = emptyList(),
    val isLyricsSynced: Boolean = false,
    val isLoadingLyrics: Boolean = false,
    val selectedLyricIndices: List<Int> = emptyList(),
    val isExporting: Boolean = false,
    val exportError: String? = null,
    val collageArtworkUris: List<String> = emptyList(),
    val playbackPositionMs: Long = 0L,
    val durationMs: Long = 0L
) {
    /** URL pública oficial de YouTube Music (solo disponible para pistas Online con `videoId`). */
    val shareUrl: String?
        get() {
            val id = track?.videoId?.trim()?.takeIf { it.isNotBlank() } ?: return null
            return if (isOnlineTrack) "https://music.youtube.com/watch?v=$id" else null
        }

    /** Líneas de letra efectivamente seleccionadas, ordenadas según su aparición en la canción. */
    val selectedLyricLines: List<LyricLine>
        get() = selectedLyricIndices
            .sorted()
            .mapNotNull { idx -> lyrics.getOrNull(idx) }
            .filter { it.text.isNotBlank() }

    companion object {
        const val MAX_SELECTED_LYRIC_LINES = 4
    }
}
