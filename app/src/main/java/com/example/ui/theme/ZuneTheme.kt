package com.example.ui.theme

import android.app.Activity
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.example.R
import com.example.ui.skins.LocalZuneSkin
import com.example.ui.skins.NocheVerdeColorScheme
import com.example.ui.skins.ZuneSkin
import com.example.ui.skins.buildNocheVerdeExtendedColors

/**
 * Modos visuales oficiales de la estética editorial Zune.
 */
enum class ZuneThemeMode {
    LIGHT,
    SLATE,
    AMOLED
}

/**
 * Colores de acento interactivos disponibles en la sección Personalización de Ajustes.
 */
enum class ZuneAccentColor(
    val primaryColor: Color,
    val deepColor: Color,
    val softContainerLight: Color,
    val softContainerDark: Color
) {
    MAGENTA(
        primaryColor = Color(0xFFEC008C),
        deepColor = Color(0xFFB30069),
        softContainerLight = Color(0xFFFFF0F5),
        softContainerDark = Color(0xFF2E1523)
    ),
    CORAL(
        primaryColor = Color(0xFFF15A59),
        deepColor = Color(0xFFC4373B),
        softContainerLight = Color(0xFFFFF1F0),
        softContainerDark = Color(0xFF2F1818)
    ),
    ORANGE(
        primaryColor = Color(0xFFF7941D),
        deepColor = Color(0xFFC76D00),
        softContainerLight = Color(0xFFFFF5E8),
        softContainerDark = Color(0xFF2E2012)
    ),
    GRAY(
        primaryColor = Color(0xFF939598),
        deepColor = Color(0xFF5A5C60),
        softContainerLight = Color(0xFFF2F3F5),
        softContainerDark = Color(0xFF23252A)
    )
}

/**
 * Paleta de colores base inspirada en la identidad editorial Zune.
 */
object ZunePalette {
    // Acentos icónicos Zune
    val Magenta = Color(0xFFEC008C)
    val Coral = Color(0xFFF15A59)
    val Orange = Color(0xFFF7941D)
    val Gray = Color(0xFF939598)
    val SoftPink = Color(0xFFFFF0F5)
    val DeepMagenta = Color(0xFFB8006D)
    val PlayGradientStart = Color(0xFFFF007A)
    val PlayGradientEnd = Color(0xFFFF8A00)
    val PlaylistAccentMagenta = Color(0xFFFF2D7A)

    // Tema Claro (editorial blanco puro)
    val LightBackground = Color(0xFFFFFFFF)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceVariant = Color(0xFFF7F5F6)
    val LightSurfaceContainer = Color(0xFFFFF0F5)
    val LightOnBackground = Color(0xFF111114)
    val LightOnSurfaceVariant = Color(0xFF5A5A63)
    val LightOutline = Color(0xFFE6E1E5)
    val LightOutlineVariant = Color(0xFFF0EBF0)

    // Tema Pizarra (Slate editorial de bajo contraste nocturno)
    val SlateBackground = Color(0xFF151820)
    val SlateSurface = Color(0xFF1C202B)
    val SlateSurfaceVariant = Color(0xFF252A38)
    val SlateSurfaceContainer = Color(0xFF2E222D)
    val SlateOnBackground = Color(0xFFF4F4F7)
    val SlateOnSurfaceVariant = Color(0xFFA2A8B8)
    val SlateOutline = Color(0xFF343B4D)
    val SlateOutlineVariant = Color(0xFF262C3A)

    // Tema AMOLED (negro absoluto para pantallas OLED)
    val AmoledBackground = Color(0xFF000000)
    val AmoledSurface = Color(0xFF0A0A0C)
    val AmoledSurfaceVariant = Color(0xFF141418)
    val AmoledSurfaceContainer = Color(0xFF22101A)
    val AmoledOnBackground = Color(0xFFFFFFFF)
    val AmoledOnSurfaceVariant = Color(0xFF9A9AA6)
    val AmoledOutline = Color(0xFF24242B)
    val AmoledOutlineVariant = Color(0xFF18181E)

    val ErrorLight = Color(0xFFD32F2F)
    val ErrorDark = Color(0xFFFF6B7A)
}

/**
 * Tokens extendidos propios de Zune (gradientes, divisores editoriales y métricas monospace).
 */
@Immutable
data class ZuneExtendedColors(
    val themeMode: ZuneThemeMode,
    val accentColor: ZuneAccentColor,
    val isDark: Boolean,
    val accentMagenta: Color,
    val accentDeep: Color,
    val accentOrange: Color,
    val softPink: Color,
    val accentHorizontalGradient: Brush,
    val accentDiagonalGradient: Brush,
    val hairlineDivider: Color,
    val mutedMeta: Color,
    val elevatedCard: Color
)

val LocalZuneColors = staticCompositionLocalOf {
    buildExtendedColors(ZuneThemeMode.AMOLED, ZuneAccentColor.MAGENTA)
}

/**
 * Configuración global de animaciones controlada desde Configuración -> Reproducción.
 * Permite habilitar/deshabilitar animaciones y escalar su velocidad en toda la app.
 */
@Immutable
data class ZuneAnimationConfig(
    val enabled: Boolean = true,
    val speedMultiplier: Float = 1.0f
) {
    val effectiveMultiplier: Float
        get() = speedMultiplier.coerceIn(0.5f, 2.0f)

    fun scaledDuration(baseMs: Int): Int {
        if (!enabled || baseMs <= 0) return 0
        return (baseMs / effectiveMultiplier).toInt().coerceAtLeast(1)
    }

    fun <T> scaledTween(
        baseMs: Int,
        easing: Easing = FastOutSlowInEasing
    ): FiniteAnimationSpec<T> {
        if (!enabled || baseMs <= 0) return snap()
        return tween(durationMillis = scaledDuration(baseMs), easing = easing)
    }

    fun <T> scaledSpring(
        dampingRatio: Float = Spring.DampingRatioNoBouncy,
        stiffness: Float = Spring.StiffnessMedium,
        visibilityThreshold: T? = null
    ): FiniteAnimationSpec<T> {
        if (!enabled) return snap()
        val scaledStiffness = (stiffness * effectiveMultiplier * effectiveMultiplier)
            .coerceIn(50f, 10_000f)
        return spring(
            dampingRatio = dampingRatio,
            stiffness = scaledStiffness,
            visibilityThreshold = visibilityThreshold
        )
    }
}

val LocalAnimationConfig = compositionLocalOf { ZuneAnimationConfig() }

/**
 * Indica si la pantalla subyacente está cubierta por el overlay opaco de `NowPlayingScreen`.
 * Permite pausar inmediatamente animaciones ocultas (Hero, marquesinas, ecualizadores)
 * sin desmontar el árbol de navegación ni afectar los componentes dentro del propio reproductor.
 */
val LocalIsObscuredByPlayer = compositionLocalOf { false }

/**
 * Expone el [SharedTransitionScope] raíz de `SharedTransitionLayout` a toda la jerarquía de navegación
 * y al overlay de `NowPlayingScreen` para animar la carátula compartida de forma segura.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/**
 * Expone el [AnimatedVisibilityScope] del destino activo del `NavHost` (`composable<...>`)
 * para coordinar la transición compartida de carátula desde `FloatingZuneMiniPlayer`.
 */
val LocalNavAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Expone el [AnimatedVisibilityScope] del overlay `ZuneNowPlayingHostOverlay` para coordinar
 * la transición de elemento compartido de la carátula principal en `NowPlayingScreen`.
 */
val LocalNowPlayingAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Prefijo de ruta actual usado para aislar las claves de transición compartida por destino en `NavHost`
 * y evitar colisiones durante las transiciones entre pantallas donde coexisten dos mini-reproductores.
 */
val LocalNowPlayingSharedScopeTag = compositionLocalOf { "main" }

/**
 * Genera una clave única y estable para la transición compartida de carátula entre
 * `FloatingZuneMiniPlayer` y `NowPlayingScreen`.
 */
fun nowPlayingSharedArtworkKey(trackId: String, scopeTag: String = "main"): String =
    if (scopeTag.isBlank()) "now_playing_artwork_$trackId" else "now_playing_artwork_${scopeTag}_$trackId"

/**
 * Curva de transformación de límites para la carátula compartida entre `FloatingZuneMiniPlayer`
 * y `NowPlayingScreen`: asentamiento suave sin rebote elástico (`Spring.DampingRatioNoBouncy`)
 * escalado por [ZuneAnimationConfig], o cierre instantáneo (`snap()`) cuando las animaciones
 * están desactivadas.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun sharedArtworkBoundsTransform(animConfig: ZuneAnimationConfig): BoundsTransform =
    BoundsTransform { _, _ ->
        if (animConfig.enabled) {
            animConfig.scaledSpring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium,
                visibilityThreshold = Rect.VisibilityThreshold
            )
        } else {
            snap()
        }
    }

/**
 * Devuelve `true` únicamente mientras el propietario de ciclo de vida actual está en [Lifecycle.State.RESUMED].
 * Usado para congelar animaciones continuas cuando la app pasa a segundo plano o pierde foco en multiventana.
 */
@Composable
fun rememberIsLifecycleResumed(): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    return lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
}

/**
 * Función auxiliar composable para escalar duraciones en milisegundos según [LocalAnimationConfig].
 * Devuelve `0` si las animaciones están desactivadas o `(baseMs / speedMultiplier).toInt().coerceAtLeast(1)`.
 */
@Composable
@ReadOnlyComposable
fun scaledDuration(baseMs: Int): Int = LocalAnimationConfig.current.scaledDuration(baseMs)

private fun buildExtendedColors(
    mode: ZuneThemeMode,
    accent: ZuneAccentColor = ZuneAccentColor.MAGENTA
): ZuneExtendedColors {
    val startAccent = accent.primaryColor
    val endAccent = when (accent) {
        ZuneAccentColor.MAGENTA -> ZunePalette.Orange
        ZuneAccentColor.CORAL -> ZunePalette.Orange
        ZuneAccentColor.ORANGE -> ZunePalette.Magenta
        ZuneAccentColor.GRAY -> Color(0xFF5A5C60)
    }
    val horizontalGradient = Brush.horizontalGradient(
        colors = listOf(startAccent, endAccent)
    )
    val diagonalGradient = Brush.linearGradient(
        colors = listOf(startAccent, endAccent),
        start = Offset.Zero,
        end = Offset(600f, 600f)
    )
    return when (mode) {
        ZuneThemeMode.LIGHT -> ZuneExtendedColors(
            themeMode = mode,
            accentColor = accent,
            isDark = false,
            accentMagenta = startAccent,
            accentDeep = accent.deepColor,
            accentOrange = endAccent,
            softPink = accent.softContainerLight,
            accentHorizontalGradient = horizontalGradient,
            accentDiagonalGradient = diagonalGradient,
            hairlineDivider = ZunePalette.LightOutline,
            mutedMeta = ZunePalette.LightOnSurfaceVariant,
            elevatedCard = ZunePalette.LightSurfaceVariant
        )
        ZuneThemeMode.SLATE -> ZuneExtendedColors(
            themeMode = mode,
            accentColor = accent,
            isDark = true,
            accentMagenta = startAccent,
            accentDeep = startAccent,
            accentOrange = endAccent,
            softPink = accent.softContainerDark,
            accentHorizontalGradient = horizontalGradient,
            accentDiagonalGradient = diagonalGradient,
            hairlineDivider = ZunePalette.SlateOutline,
            mutedMeta = ZunePalette.SlateOnSurfaceVariant,
            elevatedCard = ZunePalette.SlateSurfaceVariant
        )
        ZuneThemeMode.AMOLED -> ZuneExtendedColors(
            themeMode = mode,
            accentColor = accent,
            isDark = true,
            accentMagenta = startAccent,
            accentDeep = startAccent,
            accentOrange = endAccent,
            softPink = accent.softContainerDark,
            accentHorizontalGradient = horizontalGradient,
            accentDiagonalGradient = diagonalGradient,
            hairlineDivider = ZunePalette.AmoledOutline,
            mutedMeta = ZunePalette.AmoledOnSurfaceVariant,
            elevatedCard = ZunePalette.AmoledSurfaceVariant
        )
    }
}

private val ZuneLightColorScheme: ColorScheme = lightColorScheme(
    primary = ZunePalette.Magenta,
    onPrimary = Color.White,
    primaryContainer = ZunePalette.SoftPink,
    onPrimaryContainer = ZunePalette.DeepMagenta,
    secondary = ZunePalette.Orange,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFF3E4),
    onSecondaryContainer = Color(0xFF7A4400),
    tertiary = ZunePalette.DeepMagenta,
    onTertiary = Color.White,
    background = ZunePalette.LightBackground,
    onBackground = ZunePalette.LightOnBackground,
    surface = ZunePalette.LightSurface,
    onSurface = ZunePalette.LightOnBackground,
    surfaceVariant = ZunePalette.LightSurfaceVariant,
    onSurfaceVariant = ZunePalette.LightOnSurfaceVariant,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFCFAFB),
    surfaceContainer = ZunePalette.LightSurfaceContainer,
    surfaceContainerHigh = Color(0xFFF5EFF2),
    surfaceContainerHighest = Color(0xFFEDE6EA),
    outline = ZunePalette.LightOutline,
    outlineVariant = ZunePalette.LightOutlineVariant,
    error = ZunePalette.ErrorLight,
    onError = Color.White
)

private val ZuneSlateColorScheme: ColorScheme = darkColorScheme(
    primary = ZunePalette.Magenta,
    onPrimary = Color.White,
    primaryContainer = ZunePalette.SlateSurfaceContainer,
    onPrimaryContainer = Color(0xFFFFB2DC),
    secondary = ZunePalette.Orange,
    onSecondary = Color(0xFF1A0F00),
    secondaryContainer = Color(0xFF3A2815),
    onSecondaryContainer = Color(0xFFFFD39C),
    tertiary = Color(0xFFFF66B8),
    onTertiary = Color(0xFF2B0018),
    background = ZunePalette.SlateBackground,
    onBackground = ZunePalette.SlateOnBackground,
    surface = ZunePalette.SlateSurface,
    onSurface = ZunePalette.SlateOnBackground,
    surfaceVariant = ZunePalette.SlateSurfaceVariant,
    onSurfaceVariant = ZunePalette.SlateOnSurfaceVariant,
    surfaceContainerLowest = Color(0xFF11141B),
    surfaceContainerLow = ZunePalette.SlateBackground,
    surfaceContainer = ZunePalette.SlateSurface,
    surfaceContainerHigh = ZunePalette.SlateSurfaceVariant,
    surfaceContainerHighest = Color(0xFF2F3547),
    outline = ZunePalette.SlateOutline,
    outlineVariant = ZunePalette.SlateOutlineVariant,
    error = ZunePalette.ErrorDark,
    onError = Color(0xFF2E0008)
)

private val ZuneAmoledColorScheme: ColorScheme = darkColorScheme(
    primary = ZunePalette.Magenta,
    onPrimary = Color.White,
    primaryContainer = ZunePalette.AmoledSurfaceContainer,
    onPrimaryContainer = Color(0xFFFFB2DC),
    secondary = ZunePalette.Orange,
    onSecondary = Color(0xFF1A0F00),
    secondaryContainer = Color(0xFF2B1B0A),
    onSecondaryContainer = Color(0xFFFFD39C),
    tertiary = Color(0xFFFF66B8),
    onTertiary = Color(0xFF2B0018),
    background = ZunePalette.AmoledBackground,
    onBackground = ZunePalette.AmoledOnBackground,
    surface = ZunePalette.AmoledSurface,
    onSurface = ZunePalette.AmoledOnBackground,
    surfaceVariant = ZunePalette.AmoledSurfaceVariant,
    onSurfaceVariant = ZunePalette.AmoledOnSurfaceVariant,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF060608),
    surfaceContainer = ZunePalette.AmoledSurface,
    surfaceContainerHigh = ZunePalette.AmoledSurfaceVariant,
    surfaceContainerHighest = Color(0xFF1D1D24),
    outline = ZunePalette.AmoledOutline,
    outlineVariant = ZunePalette.AmoledOutlineVariant,
    error = ZunePalette.ErrorDark,
    onError = Color(0xFF2E0008)
)

/**
 * Familias tipográficas Zune:
 * - [ZuneGeometricFontFamily]: Outfit local (Sans-Serif geométrica moderna) como tipografía predeterminada
 *   para títulos, subtítulos, botones y listas en toda la app.
 * - [ZuneWordmarkFontFamily]: Michroma local con proporciones horizontales extendidas y trazos rectos
 *   para el logotipo tipográfico oficial "zune".
 * - [ZuneMonoFontFamily]: JetBrains Mono local reservada para duraciones, temporizadores y contadores de pistas.
 */
val ZuneGeometricFontFamily: FontFamily = FontFamily(
    Font(R.font.outfit, FontWeight.Thin),
    Font(R.font.outfit, FontWeight.ExtraLight),
    Font(R.font.outfit, FontWeight.Light),
    Font(R.font.outfit, FontWeight.Normal),
    Font(R.font.outfit, FontWeight.Medium),
    Font(R.font.outfit, FontWeight.SemiBold),
    Font(R.font.outfit, FontWeight.Bold)
)

val ZuneWordmarkFontFamily: FontFamily = FontFamily(
    Font(R.font.michroma, FontWeight.Normal),
    Font(R.font.michroma, FontWeight.Medium),
    Font(R.font.michroma, FontWeight.Bold)
)

val ZuneEditorialTitleFamily: FontFamily = ZuneGeometricFontFamily

val ZuneBodyFontFamily: FontFamily = ZuneGeometricFontFamily

val ZuneMonoFontFamily: FontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium)
)

/**
 * Escala tipográfica editorial Zune (Material 3).
 * Los estilos de display/headline usan Sans-Serif Thin/Light y los metadatos de tiempo usan Monospace.
 */
val ZuneTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = ZuneEditorialTitleFamily,
        fontWeight = FontWeight.Thin,
        fontSize = 54.sp,
        lineHeight = 58.sp,
        letterSpacing = (-1.5).sp
    ),
    displayMedium = TextStyle(
        fontFamily = ZuneEditorialTitleFamily,
        fontWeight = FontWeight.Thin,
        fontSize = 42.sp,
        lineHeight = 46.sp,
        letterSpacing = (-1.0).sp
    ),
    displaySmall = TextStyle(
        fontFamily = ZuneEditorialTitleFamily,
        fontWeight = FontWeight.Light,
        fontSize = 34.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.6).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = ZuneEditorialTitleFamily,
        fontWeight = FontWeight.Light,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = ZuneEditorialTitleFamily,
        fontWeight = FontWeight.Light,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = ZuneEditorialTitleFamily,
        fontWeight = FontWeight.Light,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.1.sp
    ),
    titleSmall = TextStyle(
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.15.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.2.sp
    ),
    bodySmall = TextStyle(
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp
    ),
    labelLarge = TextStyle(
        fontFamily = ZuneBodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.8.sp
    ),
    labelMedium = TextStyle(
        fontFamily = ZuneMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = ZuneMonoFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp
    )
)

/**
 * Escala tipográfica dedicada al skin Noche Verde: sin tipografía monoespaciada.
 */
val NocheVerdeTypography = ZuneTypography.copy(
    labelMedium = ZuneTypography.labelMedium.copy(fontFamily = ZuneBodyFontFamily),
    labelSmall = ZuneTypography.labelSmall.copy(fontFamily = ZuneBodyFontFamily)
)

/**
 * Estilo Monospace dedicado a temporizadores, barras de progreso y especificaciones de audio (FLAC/OPUS/kbps).
 */
val ZuneTimestampTextStyle = TextStyle(
    fontFamily = ZuneMonoFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.4.sp
)

/**
 * Geometría limpia y nítida fiel a la cuadrícula editorial Zune.
 */
val ZuneShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

object ZuneTheme {
    val colors: ZuneExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalZuneColors.current

    val animations: ZuneAnimationConfig
        @Composable
        @ReadOnlyComposable
        get() = LocalAnimationConfig.current
}

@Composable
fun ZuneTheme(
    skin: ZuneSkin = ZuneSkin.CLASSIC,
    themeMode: ZuneThemeMode = ZuneThemeMode.AMOLED,
    accentColor: ZuneAccentColor = ZuneAccentColor.MAGENTA,
    animationsEnabled: Boolean = true,
    animationSpeedMultiplier: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val colorScheme = remember(skin, themeMode, accentColor) {
        if (skin == ZuneSkin.NOCHE_VERDE) {
            NocheVerdeColorScheme
        } else {
            val baseScheme = when (themeMode) {
                ZuneThemeMode.LIGHT -> ZuneLightColorScheme
                ZuneThemeMode.SLATE -> ZuneSlateColorScheme
                ZuneThemeMode.AMOLED -> ZuneAmoledColorScheme
            }
            baseScheme.copy(
                primary = if (themeMode == ZuneThemeMode.LIGHT) accentColor.deepColor else accentColor.primaryColor,
                primaryContainer = if (themeMode == ZuneThemeMode.LIGHT) accentColor.softContainerLight else accentColor.softContainerDark,
                onPrimaryContainer = if (themeMode == ZuneThemeMode.LIGHT) accentColor.deepColor else Color.White
            )
        }
    }
    val extendedColors = remember(skin, themeMode, accentColor) {
        if (skin == ZuneSkin.NOCHE_VERDE) {
            buildNocheVerdeExtendedColors(themeMode, accentColor)
        } else {
            buildExtendedColors(themeMode, accentColor)
        }
    }
    val animationConfig = remember(animationsEnabled, animationSpeedMultiplier) {
        ZuneAnimationConfig(
            enabled = animationsEnabled,
            speedMultiplier = animationSpeedMultiplier.coerceIn(0.5f, 2.0f)
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view, extendedColors.isDark) {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val insetsController = WindowCompat.getInsetsController(window, view)
                insetsController.isAppearanceLightStatusBars = !extendedColors.isDark
                insetsController.isAppearanceLightNavigationBars = !extendedColors.isDark
            }
            onDispose {}
        }
    }

    val typography = if (skin == ZuneSkin.NOCHE_VERDE) NocheVerdeTypography else ZuneTypography

    CompositionLocalProvider(
        LocalZuneSkin provides skin,
        LocalZuneColors provides extendedColors,
        LocalAnimationConfig provides animationConfig
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = ZuneShapes,
            content = content
        )
    }
}
