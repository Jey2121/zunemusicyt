package com.example.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.preferences.LyricsAnimationStyle
import com.example.data.local.preferences.TrackSwipeAction
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
internal fun SettingsSectionGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title.uppercase(),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            letterSpacing = 0.9.sp,
            color = ZuneTheme.colors.mutedMeta,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        content()
    }
}

@Composable
internal fun SettingsCardContainer(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val cardColor = if (ZuneTheme.colors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        Color(0xFFF6F7F9)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = cardColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            content = content
        )
    }
}

@Composable
internal fun SettingsCardDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 8.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
    )
}

@Composable
internal fun ZuneSettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = tween(durationMillis = 160),
        label = "zune_switch_track"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) {
            Color.White
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 160),
        label = "zune_switch_thumb"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "zune_switch_offset"
    )

    Box(
        modifier = modifier
            .size(width = 48.dp, height = 40.dp)
            .clickable(
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 44.dp, height = 26.dp)
                .clip(CircleShape)
                .background(trackColor)
                .padding(3.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ZuneTheme.colors.mutedMeta,
            modifier = Modifier.size(22.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 15.5.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(value) }
                    .testTag("${tagPrefix}_$value"),
                shape = CircleShape,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        color = if (isSelected) Color.White else ZuneTheme.colors.mutedMeta,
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
    val cardBg = if (ZuneTheme.colors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        Color(0xFFF6F7F9)
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ZuneAccentColor.entries.forEach { accent ->
            val isSelected = accent == selected
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(accent) }
                    .testTag("settings_accent_${accent.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isSelected) 30.dp else 24.dp)
                        .clip(CircleShape)
                        .then(
                            if (isSelected) {
                                Modifier
                                    .border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    .padding(3.dp)
                                    .border(1.5.dp, cardBg, CircleShape)
                            } else {
                                Modifier
                            }
                        )
                        .background(accent.primaryColor, CircleShape)
                )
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
    val fraction = (seconds / maxSeconds).coerceIn(0f, 1f)
    val inactiveColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val thumbBg = MaterialTheme.colorScheme.surface
    val accentPrimary = ZuneTheme.colors.accentMagenta

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val next = ((offset.x / widthPx).coerceIn(0f, 1f) * maxSeconds).roundToInt()
                    onSecondsChange(next.coerceIn(0, 12))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val next = ((change.position.x / widthPx).coerceIn(0f, 1f) * maxSeconds).roundToInt()
                    onSecondsChange(next.coerceIn(0, 12))
                }
            }
            .testTag("settings_crossfade_slider"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp)
        ) {
            val trackH = 6.dp.toPx()
            val cy = size.height / 2f
            val thumbR = 7.dp.toPx()
            val thumbX = (size.width * fraction).coerceIn(thumbR, size.width - thumbR)
            val corner = CornerRadius(trackH / 2f, trackH / 2f)

            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = corner
            )
            if (thumbX > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(ZunePalette.Magenta, ZunePalette.Coral, ZunePalette.Orange),
                        startX = 0f,
                        endX = size.width.coerceAtLeast(1f)
                    ),
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(thumbX, trackH),
                    cornerRadius = corner
                )
            }
            drawCircle(color = thumbBg, radius = thumbR, center = Offset(thumbX, cy))
            drawCircle(
                color = accentPrimary,
                radius = thumbR,
                center = Offset(thumbX, cy),
                style = Stroke(width = 2.4.dp.toPx())
            )
        }
    }
}

/**
 * Vista previa animada en vivo del estilo de letras sincronizadas (`Simple`, `Desvanecer`, `Fluido`).
 */
@Composable
internal fun AnimatedLyricsPreviewCard(
    style: LyricsAnimationStyle,
    floatingHighlight: Boolean,
    showTranslation: Boolean,
    showRomanization: Boolean,
    modifier: Modifier = Modifier
) {
    val lines = remember {
        listOf(
            Triple("Luces de neón", "Neon lights glow", "lu-ses de ne-ón"),
            Triple("Pulso solar en la oscuridad", "Solar pulse in the dark", "pul-so so-lar"),
            Triple("Vuelve a elevar en la ciudad", "Rising over the city", "vuel-ve a e-le-var")
        )
    }
    var activeLineIndex by remember { mutableIntStateOf(1) }

    LaunchedEffect(style) {
        val stepDelay = when (style) {
            LyricsAnimationStyle.SIMPLE -> 1_700L
            LyricsAnimationStyle.FADE -> 1_900L
            LyricsAnimationStyle.FLUID -> 1_500L
        }
        while (true) {
            delay(stepDelay)
            activeLineIndex = (activeLineIndex + 1) % lines.size
        }
    }

    val surfaceColor = MaterialTheme.colorScheme.surface
    val softGlow = ZuneTheme.colors.softPink

    Surface(
        modifier = modifier
            .width(176.dp)
            .height(114.dp)
            .testTag("settings_lyrics_live_preview"),
        shape = RoundedCornerShape(16.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            AnimatedContent(
                targetState = activeLineIndex,
                transitionSpec = {
                    when (style) {
                        LyricsAnimationStyle.SIMPLE -> {
                            fadeIn(tween(120)) togetherWith fadeOut(tween(100))
                        }
                        LyricsAnimationStyle.FADE -> {
                            fadeIn(tween(520, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(tween(420, easing = FastOutSlowInEasing))
                        }
                        LyricsAnimationStyle.FLUID -> {
                            (slideInVertically(
                                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow),
                                initialOffsetY = { it / 3 }
                            ) + fadeIn(tween(340))) togetherWith
                                (slideOutVertically(
                                    animationSpec = tween(260),
                                    targetOffsetY = { -it / 4 }
                                ) + fadeOut(tween(240)))
                        }
                    }
                },
                label = "lyrics_preview_anim"
            ) { currentIdx ->
                val prevIdx = (currentIdx - 1 + lines.size) % lines.size
                val nextIdx = (currentIdx + 1) % lines.size
                val activeScale by animateFloatAsState(
                    targetValue = if (style == LyricsAnimationStyle.FLUID) 1.03f else 1f,
                    animationSpec = spring(stiffness = Spring.StiffnessLow),
                    label = "lyrics_scale"
                )

                Column(
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = lines[prevIdx].first,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        color = ZuneTheme.colors.mutedMeta.copy(alpha = 0.48f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = activeScale
                                scaleY = activeScale
                            }
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (floatingHighlight) softGlow else Color.Transparent)
                            .padding(
                                horizontal = if (floatingHighlight) 6.dp else 0.dp,
                                vertical = if (floatingHighlight) 3.dp else 0.dp
                            )
                    ) {
                        Text(
                            text = lines[currentIdx].first,
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (showTranslation) {
                            Text(
                                text = lines[currentIdx].second,
                                fontFamily = ZuneBodyFontFamily,
                                fontSize = 9.5.sp,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else if (showRomanization) {
                            Text(
                                text = lines[currentIdx].third,
                                fontFamily = ZuneBodyFontFamily,
                                fontSize = 9.5.sp,
                                color = ZuneTheme.colors.mutedMeta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = lines[nextIdx].first,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = ZuneTheme.colors.mutedMeta.copy(alpha = 0.72f),
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(22.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, surfaceColor.copy(alpha = 0.92f))
                        )
                    )
            )
        }
    }
}

/**
 * Mini-wireframe de la barra superior del reproductor.
 */
@Composable
internal fun PlayerTopBarWireframe(enabled: Boolean) {
    val barAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.22f,
        animationSpec = tween(200),
        label = "topbar_wireframe_alpha"
    )
    Surface(
        modifier = Modifier.width(128.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .alpha(barAlpha),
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
                    .height(54.dp)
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
    val barColor by animateColorAsState(
        targetValue = if (enabled) {
            ZuneTheme.colors.softPink
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)
        },
        animationSpec = tween(200),
        label = "bottombar_wireframe_bg"
    )
    Surface(
        modifier = Modifier.width(128.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .background(barColor)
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

@Composable
internal fun GestureSwipeWireframe(
    isRightSwipe: Boolean,
    action: TrackSwipeAction
) {
    val actionIcon = swipeActionIcon(action)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isRightSwipe) {
            SwipeActionPillPreview(
                icon = actionIcon,
                modifier = Modifier.weight(2f)
            )
            SwipeTrackSkeleton(modifier = Modifier.weight(3f))
        } else {
            SwipeTrackSkeleton(modifier = Modifier.weight(3f))
            SwipeActionPillPreview(
                icon = actionIcon,
                modifier = Modifier.weight(2f)
            )
        }
    }
}

@Composable
private fun SwipeActionPillPreview(
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SwipeTrackSkeleton(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.45f)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            )
        }
    }
}

@Composable
internal fun SwipeActionDropdownButton(
    selectedAction: TrackSwipeAction,
    onSelectAction: (TrackSwipeAction) -> Unit,
    testTag: String
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(CircleShape)
                .clickable { expanded = true }
                .testTag(testTag),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(ZuneTheme.colors.softPink),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = swipeActionIcon(selectedAction),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = swipeActionLabel(selectedAction),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = ZuneTheme.colors.mutedMeta,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            TrackSwipeAction.entries.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = swipeActionLabel(option),
                            fontWeight = if (option == selectedAction) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = swipeActionIcon(option),
                            contentDescription = null,
                            tint = if (option == selectedAction) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                ZuneTheme.colors.mutedMeta
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectAction(option)
                    }
                )
            }
        }
    }
}

@Composable
internal fun swipeActionLabel(action: TrackSwipeAction): String = when (action) {
    TrackSwipeAction.LIBRARY_TOGGLE -> stringResource(R.string.settings_swipe_action_library)
    TrackSwipeAction.ADD_TO_QUEUE -> stringResource(R.string.settings_swipe_action_queue)
    TrackSwipeAction.ADD_TO_PLAYLIST -> stringResource(R.string.settings_swipe_action_playlist)
    TrackSwipeAction.PLAY_NEXT -> stringResource(R.string.settings_swipe_action_play_next)
    TrackSwipeAction.TOGGLE_FAVORITE -> stringResource(R.string.settings_swipe_action_favorite)
    TrackSwipeAction.REMOVE_ITEM -> stringResource(R.string.settings_swipe_action_remove)
    TrackSwipeAction.NONE -> stringResource(R.string.settings_swipe_action_none)
}

internal fun swipeActionIcon(action: TrackSwipeAction): ImageVector = when (action) {
    TrackSwipeAction.LIBRARY_TOGGLE -> Icons.Rounded.LibraryAdd
    TrackSwipeAction.ADD_TO_QUEUE -> Icons.AutoMirrored.Rounded.QueueMusic
    TrackSwipeAction.ADD_TO_PLAYLIST -> Icons.AutoMirrored.Rounded.PlaylistAdd
    TrackSwipeAction.PLAY_NEXT -> Icons.Rounded.SkipNext
    TrackSwipeAction.TOGGLE_FAVORITE -> Icons.Rounded.Favorite
    TrackSwipeAction.REMOVE_ITEM -> Icons.Rounded.DeleteOutline
    TrackSwipeAction.NONE -> Icons.Rounded.Block
}
