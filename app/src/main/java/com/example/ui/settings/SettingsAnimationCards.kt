package com.example.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.LocalIsObscuredByPlayer
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.rememberIsLifecycleResumed
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Apartado editorial de **Animaciones y Velocidad de animación** dentro de Reproducción.
 * Consta de dos tarjetas redondeadas adaptadas a los temas Claro, Pizarra y AMOLED:
 * 1) Tarjeta superior "Animaciones" con interruptor, valor grande de velocidad y vista previa en vivo.
 * 2) Tarjeta inferior "Velocidad de animación" con slider interactivo (`0.5x` a `2x`).
 */
@Composable
internal fun SettingsAnimationSpeedSection(
    animationsEnabled: Boolean,
    animationSpeedMultiplier: Float,
    onSetAnimationsEnabled: (Boolean) -> Unit,
    onSetAnimationSpeedMultiplier: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val snappedSpeed = remember(animationSpeedMultiplier) {
        (round(animationSpeedMultiplier * 4f) / 4f).coerceIn(0.5f, 2.0f)
    }
    val formattedSpeed = remember(snappedSpeed) { formatAnimationSpeed(snappedSpeed) }
    val offLabel = stringResource(R.string.settings_animations_off)
    val badgeText = if (animationsEnabled) formattedSpeed else offLabel

    val zuneColors = ZuneTheme.colors
    val cardColor = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        Color(0xFFF6F7F9)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Tarjeta 1: Animaciones + vista previa animada en vivo
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_animations_card"),
            shape = RoundedCornerShape(24.dp),
            color = cardColor
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_animations_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    ZuneSettingsSwitch(
                        checked = animationsEnabled,
                        onCheckedChange = onSetAnimationsEnabled,
                        testTag = "settings_animations_switch"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(132.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_animations_subtitle),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Normal,
                            fontSize = 13.5.sp,
                            lineHeight = 18.sp,
                            color = zuneColors.mutedMeta
                        )

                        Text(
                            text = badgeText,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 36.sp,
                            letterSpacing = (-0.5).sp,
                            color = if (animationsEnabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                zuneColors.mutedMeta
                            },
                            modifier = Modifier.testTag("settings_animation_speed_badge")
                        )
                    }

                    AnimationSpeedLivePreviewBox(
                        animationsEnabled = animationsEnabled,
                        speedMultiplier = snappedSpeed,
                        cardSurfaceColor = cardColor,
                        modifier = Modifier
                            .width(146.dp)
                            .height(132.dp)
                    )
                }
            }
        }

        // Tarjeta 2: Slider de Velocidad de animación
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_animation_speed_card"),
            shape = RoundedCornerShape(24.dp),
            color = cardColor
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (animationsEnabled) 1f else 0.48f)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_animation_speed_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.5.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = formattedSpeed,
                        fontFamily = ZuneMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = if (animationsEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            zuneColors.mutedMeta
                        },
                        modifier = Modifier.testTag("settings_animation_speed_value")
                    )
                }

                Slider(
                    value = snappedSpeed,
                    onValueChange = { raw ->
                        val next = (round(raw * 4f) / 4f).coerceIn(0.5f, 2.0f)
                        if (next != snappedSpeed) {
                            onSetAnimationSpeedMultiplier(next)
                        }
                    },
                    valueRange = 0.5f..2.0f,
                    steps = 5,
                    enabled = animationsEnabled,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                        disabledThumbColor = zuneColors.mutedMeta,
                        disabledActiveTrackColor = zuneColors.mutedMeta,
                        disabledInactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_animation_speed_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_animation_speed_slower),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.5.sp,
                        color = zuneColors.mutedMeta
                    )
                    Text(
                        text = stringResource(R.string.settings_animation_speed_faster),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.5.sp,
                        color = zuneColors.mutedMeta
                    )
                }
            }
        }
    }
}

/**
 * Vista previa en tiempo real del desplazamiento horizontal de un círculo sobre su pista.
 * Reacciona al instante al multiplicador de velocidad seleccionado y se congela si las
 * animaciones globales están desactivadas.
 */
@Composable
private fun AnimationSpeedLivePreviewBox(
    animationsEnabled: Boolean,
    speedMultiplier: Float,
    cardSurfaceColor: Color,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val previewSurface = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFFE9ECF1)
    }
    val trackBaseColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val previewDescription = stringResource(R.string.settings_animations_preview_desc)

    val isLifecycleResumed = rememberIsLifecycleResumed()
    val isObscuredByPlayer = LocalIsObscuredByPlayer.current
    val isPreviewRunning = animationsEnabled && isLifecycleResumed && !isObscuredByPlayer

    val progress = remember { Animatable(0.5f) }
    var movingRight by remember { mutableStateOf(true) }

    LaunchedEffect(animationsEnabled, isPreviewRunning, speedMultiplier) {
        if (!animationsEnabled) {
            progress.snapTo(0.5f)
            movingRight = true
            return@LaunchedEffect
        }
        if (!isPreviewRunning) {
            // Congela la vista previa en su posición actual sin consumir frames mientras no esté en primer plano
            return@LaunchedEffect
        }
        val sweepDurationMs = (980f / speedMultiplier.coerceIn(0.5f, 2.0f))
            .roundToInt()
            .coerceAtLeast(180)
        while (true) {
            val target = if (movingRight) 1f else 0f
            val remainingFraction = abs(target - progress.value).coerceIn(0.05f, 1f)
            val remainingDurationMs = (sweepDurationMs * remainingFraction)
                .roundToInt()
                .coerceAtLeast(60)
            progress.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = remainingDurationMs, easing = FastOutSlowInEasing)
            )
            movingRight = !movingRight
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to previewSurface,
                        0.68f to previewSurface.copy(alpha = 0.85f),
                        1.0f to cardSurfaceColor
                    )
                )
            )
            .semantics { contentDescription = previewDescription }
            .testTag("settings_animations_live_preview"),
        contentAlignment = Alignment.Center
    ) {
        val inactiveDotColor = zuneColors.mutedMeta.copy(alpha = 0.45f)
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .drawWithCache {
                    val cy = size.height * 0.48f
                    val dotRadius = 15.dp.toPx()
                    val haloRadius = dotRadius * 1.75f
                    val startX = dotRadius
                    val endX = (size.width - dotRadius).coerceAtLeast(startX)
                    val baseStroke = 2.6.dp.toPx()
                    val trailStroke = 3.dp.toPx()

                    // Todos los Brush se cachean una sola vez por tamaño/tema (0 asignaciones por fotograma)
                    val trailBrush = Brush.horizontalGradient(
                        colors = listOf(ZunePalette.Magenta, ZunePalette.Coral, ZunePalette.Orange),
                        startX = startX,
                        endX = endX.coerceAtLeast(startX + 1f)
                    )
                    val haloBrush = Brush.radialGradient(
                        colors = listOf(
                            ZunePalette.Magenta.copy(alpha = 0.28f),
                            Color.Transparent
                        ),
                        center = Offset.Zero,
                        radius = haloRadius
                    )
                    val dotBrush = Brush.linearGradient(
                        colors = listOf(ZunePalette.Magenta, ZunePalette.Orange),
                        start = Offset(-dotRadius, -dotRadius),
                        end = Offset(dotRadius, dotRadius)
                    )

                    onDrawBehind {
                        val currentX = startX + (endX - startX) * progress.value

                        // Pista horizontal base
                        drawLine(
                            color = trackBaseColor,
                            start = Offset(startX, cy),
                            end = Offset(endX, cy),
                            strokeWidth = baseStroke,
                            cap = StrokeCap.Round
                        )

                        // Estela editorial Zune (#EC008C -> #F7941D) hasta el círculo
                        if (animationsEnabled && currentX > startX) {
                            drawLine(
                                brush = trailBrush,
                                start = Offset(startX, cy),
                                end = Offset(currentX, cy),
                                strokeWidth = trailStroke,
                                cap = StrokeCap.Round
                            )
                        }

                        // Halo y círculo principal desplazados por transformación sin recrear Brush
                        translate(left = currentX, top = cy) {
                            if (animationsEnabled) {
                                drawCircle(
                                    brush = haloBrush,
                                    radius = haloRadius,
                                    center = Offset.Zero
                                )
                                drawCircle(
                                    brush = dotBrush,
                                    radius = dotRadius,
                                    center = Offset.Zero
                                )
                            } else {
                                drawCircle(
                                    color = inactiveDotColor,
                                    radius = dotRadius,
                                    center = Offset.Zero
                                )
                            }
                        }
                    }
                }
        )
    }
}

internal fun formatAnimationSpeed(multiplier: Float): String {
    val clamped = multiplier.coerceIn(0.5f, 2.0f)
    val roundedInt = clamped.roundToInt()
    return when {
        abs(clamped - roundedInt) < 0.01f -> "${roundedInt}x"
        abs(clamped * 10f - (clamped * 10f).roundToInt()) < 0.05f ->
            String.format(Locale.US, "%.1fx", clamped)
        else -> String.format(Locale.US, "%.2fx", clamped)
    }
}
