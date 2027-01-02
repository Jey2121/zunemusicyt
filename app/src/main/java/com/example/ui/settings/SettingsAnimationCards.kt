package com.example.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.skins.skinFontFamily
import com.example.ui.theme.LocalIsObscuredByPlayer
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneEditorialTitleFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.rememberIsLifecycleResumed
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Apartado editorial sin tarjetas contenedoras para **Animaciones y Velocidad de animación**
 * dentro de la sección Reproducción, adaptado dinámicamente a Claro, Pizarra y AMOLED.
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
    val inactiveTrackColor = when {
        isNocheVerdeSkin() -> NocheVerdePalette.ProgressTrack
        zuneColors.isDark -> MaterialTheme.colorScheme.surfaceContainerHighest
        else -> Color(0xFFECEBEF)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Bloque 1: Animaciones + vista previa animada en vivo (sin tarjeta contenedora)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_animations_card"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_animations_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onBackground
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
                        .height(116.dp),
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
                        fontFamily = ZuneEditorialTitleFamily,
                        fontWeight = FontWeight.Light,
                        fontSize = 34.sp,
                        letterSpacing = (-0.6).sp,
                        color = if (animationsEnabled) {
                            MaterialTheme.colorScheme.onBackground
                        } else {
                            zuneColors.mutedMeta
                        },
                        modifier = Modifier.testTag("settings_animation_speed_badge")
                    )
                }

                AnimationSpeedLivePreviewBox(
                    animationsEnabled = animationsEnabled,
                    speedMultiplier = snappedSpeed,
                    modifier = Modifier
                        .width(142.dp)
                        .height(116.dp)
                )
            }
        }

        // Bloque 2: Slider de Velocidad de animación (sin tarjeta contenedora)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (animationsEnabled) 1f else 0.45f)
                .testTag("settings_animation_speed_card"),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_animation_speed_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = formattedSpeed,
                    fontFamily = skinFontFamily(ZuneMonoFontFamily),
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.5.sp,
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
                    activeTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                    inactiveTrackColor = inactiveTrackColor,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                    disabledThumbColor = zuneColors.mutedMeta,
                    disabledActiveTrackColor = zuneColors.mutedMeta.copy(alpha = 0.4f),
                    disabledInactiveTrackColor = inactiveTrackColor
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
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                    color = zuneColors.mutedMeta
                )
                Text(
                    text = stringResource(R.string.settings_animation_speed_faster),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.sp,
                    color = zuneColors.mutedMeta
                )
            }
        }
    }
}

/**
 * Vista previa en tiempo real del desplazamiento horizontal de un círculo sobre su pista.
 * Reacciona al instante al multiplicador de velocidad y al color de acento activo.
 */
@Composable
private fun AnimationSpeedLivePreviewBox(
    animationsEnabled: Boolean,
    speedMultiplier: Float,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val activeAccent = MaterialTheme.colorScheme.primary
    val previewSurface = when {
        isNocheVerdeSkin() -> NocheVerdePalette.Pill
        zuneColors.isDark -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> Color(0xFFF7F6F8)
    }
    val trackBaseColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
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

    val previewShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .clip(previewShape)
            .background(previewSurface)
            .border(0.75.dp, zuneColors.hairlineDivider, previewShape)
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
                    val cy = size.height * 0.5f
                    val dotRadius = 13.dp.toPx()
                    val haloRadius = dotRadius * 1.7f
                    val startX = dotRadius
                    val endX = (size.width - dotRadius).coerceAtLeast(startX)
                    val baseStroke = 2.4.dp.toPx()
                    val trailStroke = 3.dp.toPx()

                    val haloBrush = Brush.radialGradient(
                        colors = listOf(
                            activeAccent.copy(alpha = 0.24f),
                            Color.Transparent
                        ),
                        center = Offset.Zero,
                        radius = haloRadius
                    )

                    onDrawBehind {
                        val currentX = startX + (endX - startX) * progress.value

                        drawLine(
                            color = trackBaseColor,
                            start = Offset(startX, cy),
                            end = Offset(endX, cy),
                            strokeWidth = baseStroke,
                            cap = StrokeCap.Round
                        )

                        if (animationsEnabled && currentX > startX) {
                            drawLine(
                                color = activeAccent.copy(alpha = 0.55f),
                                start = Offset(startX, cy),
                                end = Offset(currentX, cy),
                                strokeWidth = trailStroke,
                                cap = StrokeCap.Round
                            )
                        }

                        translate(left = currentX, top = cy) {
                            if (animationsEnabled) {
                                drawCircle(
                                    brush = haloBrush,
                                    radius = haloRadius,
                                    center = Offset.Zero
                                )
                                drawCircle(
                                    color = activeAccent,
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
