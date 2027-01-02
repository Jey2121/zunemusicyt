package com.example.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneTheme
import kotlin.math.roundToInt

/**
 * Sección editorial numerada sin tarjeta contenedora (`01 · CUENTA YTMUSIC`, `02 · APARIENCIA`, etc.).
 */
@Composable
internal fun SettingsSectionGroup(
    number: String,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            text = "$number · ${title.uppercase()}",
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 11.5.sp,
            letterSpacing = 1.4.sp,
            color = ZuneTheme.colors.mutedMeta
        )
        content()
    }
}

/**
 * Divisor horizontal fino de ancho completo entre secciones principales de Configuración.
 */
@Composable
internal fun SettingsSectionDivider(modifier: Modifier = Modifier) {
    val zuneColors = ZuneTheme.colors
    HorizontalDivider(
        modifier = modifier.fillMaxWidth(),
        thickness = 0.75.dp,
        color = if (zuneColors.isDark) {
            zuneColors.hairlineDivider.copy(alpha = 0.85f)
        } else {
            zuneColors.hairlineDivider.copy(alpha = 0.7f)
        }
    )
}

/**
 * Divisor interno ultra sutil para agrupar bloques secundarios dentro de una misma sección.
 */
@Composable
internal fun SettingsSubtleInnerDivider(modifier: Modifier = Modifier) {
    val zuneColors = ZuneTheme.colors
    HorizontalDivider(
        modifier = modifier.fillMaxWidth(),
        thickness = 0.75.dp,
        color = if (zuneColors.isDark) {
            zuneColors.hairlineDivider.copy(alpha = 0.5f)
        } else {
            zuneColors.hairlineDivider.copy(alpha = 0.55f)
        }
    )
}

@Composable
internal fun ZuneSettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val animConfig = LocalAnimationConfig.current
    val isDark = ZuneTheme.colors.isDark
    val uncheckedTrackColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        Color(0xFFE9E9EE)
    }
    val uncheckedThumbColor = if (isDark) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        Color(0xFF4F3E46)
    }

    val trackColorState = animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else uncheckedTrackColor,
        animationSpec = animConfig.scaledTween(baseMs = 160),
        label = "zune_switch_track"
    )
    val thumbColorState = animateColorAsState(
        targetValue = when {
            checked && isNocheVerdeSkin() -> NocheVerdePalette.OnAccent
            checked -> Color.White
            else -> uncheckedThumbColor
        },
        animationSpec = animConfig.scaledTween(baseMs = 160),
        label = "zune_switch_thumb"
    )
    val thumbOffsetState = animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = animConfig.scaledSpring(stiffness = Spring.StiffnessMedium),
        label = "zune_switch_offset"
    )

    Box(
        modifier = modifier
            .size(width = 50.dp, height = 48.dp)
            .clickable(
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            )
            .testTag(testTag),
        contentAlignment = Alignment.CenterEnd
    ) {
        Box(
            modifier = Modifier
                .size(width = 46.dp, height = 26.dp)
                .clip(CircleShape)
                .drawBehind {
                    drawRect(color = trackColorState.value)
                }
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffsetState.value.roundToPx(), 0) }
                    .size(20.dp)
                    .clip(CircleShape)
                    .drawBehind {
                        drawRect(color = thumbColorState.value)
                    }
            )
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                color = ZuneTheme.colors.mutedMeta
            )
        }
        ZuneSettingsSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            testTag = testTag
        )
    }
}

@Composable
internal fun <T> SettingsThreePillRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    tagPrefix: String
) {
    val zuneColors = ZuneTheme.colors
    val inactiveBorder = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        Color(0xFFE8E2E6)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(value) }
                    .testTag("${tagPrefix}_$value"),
                shape = CircleShape,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.Transparent
                },
                border = if (isSelected) {
                    null
                } else {
                    BorderStroke(1.dp, inactiveBorder)
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 13.5.sp,
                        color = when {
                            isSelected && isNocheVerdeSkin() -> NocheVerdePalette.OnAccent
                            isSelected -> Color.White
                            else -> MaterialTheme.colorScheme.onBackground
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun AccentSwatchSelector(
    selected: ZuneAccentColor,
    onSelect: (ZuneAccentColor) -> Unit
) {
    val ringColor = MaterialTheme.colorScheme.onBackground
    val gapColor = MaterialTheme.colorScheme.background

    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ZuneAccentColor.entries.forEach { accent ->
            val isSelected = accent == selected
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(accent) }
                    .testTag("settings_accent_${accent.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .border(1.8.dp, ringColor, CircleShape)
                            .padding(3.5.dp)
                            .background(gapColor, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(25.dp)
                                .clip(CircleShape)
                                .background(accent.primaryColor)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(27.dp)
                            .clip(CircleShape)
                            .background(accent.primaryColor)
                    )
                }
            }
        }
    }
}

@Composable
internal fun CrossfadeGradientSlider(
    seconds: Int,
    onSecondsChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val maxSeconds = 12f
    var widthPx by remember { mutableFloatStateOf(1f) }
    val latestSecondsState = rememberUpdatedState(seconds)
    val latestOnSecondsChange by rememberUpdatedState(onSecondsChange)
    val isDark = ZuneTheme.colors.isDark
    val inactiveColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        Color(0xFFECEBEF)
    }
    val activeAccent = MaterialTheme.colorScheme.primary
    val activeTrackColor = activeAccent.copy(alpha = if (isDark) 0.38f else 0.24f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val next = ((offset.x / widthPx).coerceIn(0f, 1f) * maxSeconds)
                        .roundToInt()
                        .coerceIn(0, 12)
                    if (next != latestSecondsState.value) {
                        latestOnSecondsChange(next)
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val next = ((change.position.x / widthPx).coerceIn(0f, 1f) * maxSeconds)
                        .roundToInt()
                        .coerceIn(0, 12)
                    if (next != latestSecondsState.value) {
                        latestOnSecondsChange(next)
                    }
                }
            }
            .testTag("settings_crossfade_slider"),
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .drawWithCache {
                    val trackH = 4.dp.toPx()
                    val cy = size.height / 2f
                    val thumbR = 7.5.dp.toPx()
                    val corner = CornerRadius(trackH / 2f, trackH / 2f)

                    onDrawBehind {
                        val fraction = (latestSecondsState.value / maxSeconds).coerceIn(0f, 1f)
                        val thumbX = (size.width * fraction).coerceIn(thumbR, size.width - thumbR)
                        drawRoundRect(
                            color = inactiveColor,
                            topLeft = Offset(0f, cy - trackH / 2f),
                            size = Size(size.width, trackH),
                            cornerRadius = corner
                        )
                        if (thumbX > 0f) {
                            drawRoundRect(
                                color = activeTrackColor,
                                topLeft = Offset(0f, cy - trackH / 2f),
                                size = Size(thumbX, trackH),
                                cornerRadius = corner
                            )
                        }
                        drawCircle(
                            color = activeAccent,
                            radius = thumbR,
                            center = Offset(thumbX, cy)
                        )
                    }
                }
        )
    }
}

/**
 * Mini-wireframe de la barra superior del reproductor.
 */
@Composable
internal fun PlayerTopBarWireframe(enabled: Boolean) {
    val animConfig = LocalAnimationConfig.current
    val barAlphaState = animateFloatAsState(
        targetValue = if (enabled) 1f else 0.22f,
        animationSpec = animConfig.scaledTween(200),
        label = "topbar_wireframe_alpha"
    )
    Surface(
        modifier = Modifier.width(124.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ZuneTheme.colors.hairlineDivider)
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .graphicsLayer { alpha = barAlphaState.value },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 18.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurface)
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            )
            Column(
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 42.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(ZuneTheme.colors.mutedMeta.copy(alpha = 0.6f))
                )
                Box(
                    modifier = Modifier
                        .size(width = 62.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(ZuneTheme.colors.mutedMeta.copy(alpha = 0.3f))
                )
            }
        }
    }
}

/**
 * Mini-wireframe de la barra inferior de navegación del reproductor.
 */
@Composable
internal fun PlayerBottomBarWireframe(enabled: Boolean) {
    val animConfig = LocalAnimationConfig.current
    val barColorState = animateColorAsState(
        targetValue = if (enabled) {
            if (isNocheVerdeSkin()) NocheVerdePalette.Accent.copy(alpha = 0.22f) else ZuneTheme.colors.softPink
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)
        },
        animationSpec = animConfig.scaledTween(200),
        label = "bottombar_wireframe_bg"
    )
    Surface(
        modifier = Modifier.width(124.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ZuneTheme.colors.hairlineDivider)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .drawBehind {
                        drawRect(color = barColorState.value)
                    }
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .size(width = 12.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(
                                if (enabled) MaterialTheme.colorScheme.primary
                                else ZuneTheme.colors.mutedMeta.copy(alpha = 0.45f)
                            )
                    )
                }
            }
        }
    }
}
