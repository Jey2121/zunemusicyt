package com.example.ui.skins

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.example.audio.AudioOutputState
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneExtendedColors
import com.example.ui.theme.ZuneThemeMode
import kotlinx.coroutines.flow.StateFlow

/**
 * Skins visuales seleccionables desde Configuración -> Skins.
 * [CLASSIC] conserva intacto el diseño editorial actual de Zune Music.
 * [NOCHE_VERDE] aplica fondo #121212, acento #1ED760, píldoras #2A2A2A, barra inferior y mini reproductor flotante.
 */
enum class ZuneSkin {
    CLASSIC,
    NOCHE_VERDE
}

/**
 * Destinos principales de la barra inferior del skin Noche Verde.
 */
enum class NocheVerdeNavTab {
    INICIO,
    BUSCAR,
    BIBLIOTECA
}

/**
 * Paleta oficial del skin Noche Verde.
 */
object NocheVerdePalette {
    val Background = Color(0xFF121212)
    val ElevatedSurface = Color(0xFF181818)
    val MiniPlayerSurface = Color(0xFF242424)
    val Pill = Color(0xFF2A2A2A)
    val Accent = Color(0xFF1ED760)
    val AccentDeep = Color(0xFF19B851)
    val OnAccent = Color(0xFF000000)
    val OnBackground = Color(0xFFFFFFFF)
    val MutedMeta = Color(0xFFB3B3B3)
    val Divider = Color(0xFF2A2A2A)
    val ProgressTrack = Color(0xFF535353)
    val NavBarBackground = Color(0xF5121212)
    val Error = Color(0xFFF3727F)
}

/**
 * ColorScheme Material 3 dedicado al skin Noche Verde.
 */
val NocheVerdeColorScheme: ColorScheme = darkColorScheme(
    primary = NocheVerdePalette.Accent,
    onPrimary = NocheVerdePalette.OnAccent,
    primaryContainer = NocheVerdePalette.Pill,
    onPrimaryContainer = NocheVerdePalette.Accent,
    secondary = NocheVerdePalette.Accent,
    onSecondary = NocheVerdePalette.OnAccent,
    secondaryContainer = NocheVerdePalette.Pill,
    onSecondaryContainer = NocheVerdePalette.OnBackground,
    tertiary = NocheVerdePalette.AccentDeep,
    onTertiary = NocheVerdePalette.OnAccent,
    background = NocheVerdePalette.Background,
    onBackground = NocheVerdePalette.OnBackground,
    surface = NocheVerdePalette.Background,
    onSurface = NocheVerdePalette.OnBackground,
    surfaceVariant = NocheVerdePalette.Pill,
    onSurfaceVariant = NocheVerdePalette.MutedMeta,
    surfaceContainerLowest = Color(0xFF0A0A0A),
    surfaceContainerLow = NocheVerdePalette.ElevatedSurface,
    surfaceContainer = Color(0xFF1E1E1E),
    surfaceContainerHigh = NocheVerdePalette.Pill,
    surfaceContainerHighest = Color(0xFF333333),
    outline = NocheVerdePalette.Pill,
    outlineVariant = NocheVerdePalette.Pill,
    inverseSurface = NocheVerdePalette.OnBackground,
    inverseOnSurface = NocheVerdePalette.Background,
    error = NocheVerdePalette.Error,
    onError = Color(0xFF2B0007)
)

/**
 * Tokens extendidos equivalentes para que las pantallas no rediseñadas hereden el acento verde y el fondo #121212.
 */
fun buildNocheVerdeExtendedColors(
    themeMode: ZuneThemeMode,
    accentColor: ZuneAccentColor
): ZuneExtendedColors {
    val accentBrush = Brush.horizontalGradient(
        colors = listOf(NocheVerdePalette.Accent, NocheVerdePalette.Accent)
    )
    val diagonalBrush = Brush.linearGradient(
        colors = listOf(NocheVerdePalette.Accent, NocheVerdePalette.AccentDeep)
    )
    return ZuneExtendedColors(
        themeMode = themeMode,
        accentColor = accentColor,
        isDark = true,
        accentMagenta = NocheVerdePalette.Accent,
        accentDeep = NocheVerdePalette.AccentDeep,
        accentOrange = NocheVerdePalette.Accent,
        softPink = NocheVerdePalette.Pill,
        accentHorizontalGradient = accentBrush,
        accentDiagonalGradient = diagonalBrush,
        hairlineDivider = NocheVerdePalette.Divider,
        mutedMeta = NocheVerdePalette.MutedMeta,
        elevatedCard = NocheVerdePalette.Pill
    )
}

/**
 * Controlador de navegación y acciones compartidas del chrome inferior para el skin Noche Verde.
 * Solo expone referencias directas al ViewModel, NavController y callbacks existentes.
 */
@Immutable
data class ZuneSkinChromeController(
    val activeNavTab: NocheVerdeNavTab,
    val onSelectNavTab: (NocheVerdeNavTab) -> Unit,
    val audioOutputStateFlow: StateFlow<AudioOutputState>,
    val onOpenAudioOutput: () -> Unit,
    val onToggleFavorite: (String) -> Unit
)

val LocalZuneSkin = staticCompositionLocalOf { ZuneSkin.CLASSIC }

val LocalZuneSkinChrome = staticCompositionLocalOf<ZuneSkinChromeController?> { null }
