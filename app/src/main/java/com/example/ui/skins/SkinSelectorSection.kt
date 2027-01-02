package com.example.ui.skins

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.LocalAnimationConfig
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme

/**
 * Selector de skin en Configuración -> Skins con dos opciones:
 * "Clásico" (diseño actual por defecto) y "Noche Verde".
 */
@Composable
fun SkinSelectorContent(
    selectedSkin: ZuneSkin,
    onSelectSkin: (ZuneSkin) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_skins_subtitle),
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            color = ZuneTheme.colors.mutedMeta
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SkinOptionCard(
                skin = ZuneSkin.CLASSIC,
                title = stringResource(R.string.settings_skin_classic_title),
                description = stringResource(R.string.settings_skin_classic_desc),
                selected = selectedSkin == ZuneSkin.CLASSIC,
                previewBackground = Color(0xFF0A0A0D),
                previewPill = Color(0xFF202026),
                previewAccent = ZunePalette.Magenta,
                showBottomNavPreview = false,
                onClick = { onSelectSkin(ZuneSkin.CLASSIC) },
                modifier = Modifier.weight(1f)
            )
            SkinOptionCard(
                skin = ZuneSkin.NOCHE_VERDE,
                title = stringResource(R.string.settings_skin_noche_verde_title),
                description = stringResource(R.string.settings_skin_noche_verde_desc),
                selected = selectedSkin == ZuneSkin.NOCHE_VERDE,
                previewBackground = NocheVerdePalette.Background,
                previewPill = NocheVerdePalette.Pill,
                previewAccent = NocheVerdePalette.Accent,
                showBottomNavPreview = true,
                onClick = { onSelectSkin(ZuneSkin.NOCHE_VERDE) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SkinOptionCard(
    skin: ZuneSkin,
    title: String,
    description: String,
    selected: Boolean,
    previewBackground: Color,
    previewPill: Color,
    previewAccent: Color,
    showBottomNavPreview: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animConfig = LocalAnimationConfig.current
    val zuneColors = ZuneTheme.colors
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            zuneColors.hairlineDivider
        },
        animationSpec = animConfig.scaledTween(160),
        label = "skin_option_border"
    )
    val cardColor = if (selected) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Surface(
        modifier = modifier
            .heightIn(min = 128.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("settings_skin_${skin.name}"),
        shape = RoundedCornerShape(16.dp),
        color = cardColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Miniatura visual del skin (sin logos ni texto ajeno)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(previewBackground)
                    .border(0.5.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 7.dp)
            ) {
                Row(
                    modifier = Modifier.align(Alignment.TopStart),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(previewAccent)
                    )
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(previewPill)
                    )
                    Box(
                        modifier = Modifier
                            .width(14.dp)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(previewPill)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (showBottomNavPreview) 11.dp else 14.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(previewPill)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(2.dp)
                                .align(Alignment.BottomStart)
                                .background(previewAccent)
                        )
                    }
                    if (showBottomNavPreview) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 10.dp, height = 3.dp)
                                    .clip(CircleShape)
                                    .background(previewAccent)
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 10.dp, height = 3.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.45f))
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 10.dp, height = 3.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.45f))
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.5.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = description,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 11.5.sp,
                        lineHeight = 14.5.sp,
                        color = zuneColors.mutedMeta,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (selected) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = title,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
