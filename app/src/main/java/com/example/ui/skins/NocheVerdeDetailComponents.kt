package com.example.ui.skins

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.R
import com.example.ui.components.rememberZuneImageRequest
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily

/**
 * Criterio único de skin para decidir si se aplica la apariencia Noche Verde.
 */
@Composable
@ReadOnlyComposable
fun isNocheVerdeSkin(): Boolean = LocalZuneSkin.current == ZuneSkin.NOCHE_VERDE

/**
 * Devuelve [ZuneBodyFontFamily] en Noche Verde (sin tipografía monoespaciada)
 * y conserva la familia clásica intacta en el skin Clásico.
 */
@Composable
@ReadOnlyComposable
fun skinFontFamily(classicFont: FontFamily = ZuneMonoFontFamily): FontFamily =
    if (LocalZuneSkin.current == ZuneSkin.NOCHE_VERDE) ZuneBodyFontFamily else classicFont

/**
 * Barra superior minimalista para pantallas de detalle en Noche Verde.
 */
@Composable
fun NocheVerdeDetailTopBar(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    backTestTag: String = "nv_detail_back_button",
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(48.dp)
                .testTag(backTestTag)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.content_desc_back),
                tint = NocheVerdePalette.OnBackground
            )
        }
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = NocheVerdePalette.OnBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        trailing()
    }
}

/**
 * Cabecera compartida para pantallas de detalle en Noche Verde (lista, álbum, artista):
 * - Portada centrada (cuadrada con esquinas suaves o circular para artista)
 * - Título alineado a la izquierda
 * - Metadatos en gris (#B3B3B3)
 * - Fila de acciones: izquierda (favorito, descargar, más); derecha (aleatorio + botón circular verde de reproducir)
 */
@Composable
fun NocheVerdeDetailHeader(
    artworkUri: String?,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    metaLine: String? = null,
    isCircularArtwork: Boolean = false,
    artworkSize: Dp = 200.dp,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
    fallbackContent: (@Composable () -> Unit)? = null,
    titleTestTag: String = "nv_detail_title",
    showFavorite: Boolean = false,
    isFavorite: Boolean = false,
    canToggleFavorite: Boolean = true,
    favoriteContentDescription: String = "",
    favoriteTestTag: String = "nv_detail_favorite_button",
    onToggleFavorite: (() -> Unit)? = null,
    showDownload: Boolean = false,
    isDownloaded: Boolean = false,
    isDownloading: Boolean = false,
    downloadProgressText: String? = null,
    canTriggerDownload: Boolean = true,
    downloadContentDescription: String = "",
    downloadTestTag: String = "nv_detail_download_button",
    onDownloadClick: (() -> Unit)? = null,
    showMore: Boolean = false,
    moreTestTag: String = "nv_detail_more_button",
    onMoreClick: (() -> Unit)? = null,
    showShuffle: Boolean = true,
    isShuffleActive: Boolean = false,
    shuffleEnabled: Boolean = true,
    shuffleTestTag: String = "nv_detail_shuffle_button",
    onShuffleClick: (() -> Unit)? = null,
    showPlay: Boolean = true,
    isPlaying: Boolean = false,
    playEnabled: Boolean = true,
    playTestTag: String = "nv_detail_play_button",
    onPlayClick: (() -> Unit)? = null,
    leadingExtra: @Composable (RowScope.() -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    val artworkShape = if (isCircularArtwork) CircleShape else RoundedCornerShape(10.dp)
    val artworkRequest = rememberZuneImageRequest(
        data = artworkUri,
        width = artworkSize,
        height = artworkSize
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .size(artworkSize)
                .clip(artworkShape)
                .background(NocheVerdePalette.Pill),
            contentAlignment = Alignment.Center
        ) {
            if (artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (fallbackContent != null) {
                fallbackContent()
            } else {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(56.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = title,
            fontFamily = ZuneBodyFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            lineHeight = 31.sp,
            letterSpacing = (-0.5).sp,
            color = NocheVerdePalette.OnBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(titleTestTag)
        )

        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                color = NocheVerdePalette.MutedMeta,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (!metaLine.isNullOrBlank()) {
            Text(
                text = metaLine,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.5.sp,
                color = NocheVerdePalette.MutedMeta,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (leadingExtra != null) {
                    leadingExtra()
                }
                if (showFavorite && onToggleFavorite != null) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleFavorite()
                        },
                        enabled = canToggleFavorite,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { selected = isFavorite }
                            .testTag(favoriteTestTag)
                    ) {
                        Icon(
                            imageVector = if (isFavorite) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = favoriteContentDescription.ifBlank {
                                stringResource(R.string.home_menu_favorite)
                            },
                            tint = if (isFavorite) {
                                NocheVerdePalette.Accent
                            } else {
                                NocheVerdePalette.MutedMeta
                            },
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                if (showDownload && onDownloadClick != null) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDownloadClick()
                        },
                        enabled = canTriggerDownload,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { selected = isDownloaded }
                            .testTag(downloadTestTag)
                    ) {
                        when {
                            isDownloading -> {
                                Box(contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(26.dp),
                                        strokeWidth = 2.2.dp,
                                        color = NocheVerdePalette.Accent
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.content_desc_cancel_download),
                                        tint = NocheVerdePalette.OnBackground,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                            isDownloaded -> {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = downloadContentDescription.ifBlank {
                                        stringResource(R.string.mood_playlist_downloaded)
                                    },
                                    tint = NocheVerdePalette.Accent,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Rounded.DownloadForOffline,
                                    contentDescription = downloadContentDescription.ifBlank {
                                        stringResource(R.string.mood_playlist_download)
                                    },
                                    tint = if (canTriggerDownload) {
                                        NocheVerdePalette.MutedMeta
                                    } else {
                                        NocheVerdePalette.MutedMeta.copy(alpha = 0.4f)
                                    },
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }

                if (isDownloading && !downloadProgressText.isNullOrBlank()) {
                    Text(
                        text = downloadProgressText,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        color = NocheVerdePalette.Accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                }

                if (showMore && onMoreClick != null) {
                    IconButton(
                        onClick = onMoreClick,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag(moreTestTag)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.content_desc_more_options),
                            tint = NocheVerdePalette.MutedMeta,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showShuffle && onShuffleClick != null) {
                    IconButton(
                        onClick = onShuffleClick,
                        enabled = shuffleEnabled,
                        modifier = Modifier
                            .size(48.dp)
                            .alpha(if (shuffleEnabled) 1f else 0.4f)
                            .testTag(shuffleTestTag)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.mood_playlist_shuffle),
                            tint = if (isShuffleActive) {
                                NocheVerdePalette.Accent
                            } else {
                                NocheVerdePalette.MutedMeta
                            },
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                if (showPlay && onPlayClick != null) {
                    Surface(
                        onClick = onPlayClick,
                        enabled = playEnabled,
                        shape = CircleShape,
                        color = NocheVerdePalette.Accent,
                        contentColor = NocheVerdePalette.OnAccent,
                        modifier = Modifier
                            .size(56.dp)
                            .alpha(if (playEnabled) 1f else 0.4f)
                            .testTag(playTestTag)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = stringResource(
                                    if (isPlaying) R.string.content_desc_pause else R.string.content_desc_play
                                ),
                                tint = NocheVerdePalette.OnAccent,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Fila plana de pista para el skin Noche Verde:
 * portada (48dp), título (verde #1ED760 si está activa), artista en gris y botón tres puntos.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NocheVerdeFlatTrackRow(
    title: String,
    subtitle: String,
    artworkUri: String?,
    isActive: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = false,
    isDownloaded: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    testTag: String? = null,
    menuTestTag: String? = null
) {
    val haptic = LocalHapticFeedback.current
    val artworkRequest = rememberZuneImageRequest(data = artworkUri, width = 48.dp, height = 48.dp)
    val rowModifier = modifier
        .fillMaxWidth()
        .let { base -> if (testTag != null) base.testTag(testTag) else base }
        .combinedClickable(
            onClick = onClick,
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                (onLongClick ?: onMoreClick)()
            }
        )
        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(NocheVerdePalette.Pill),
            contentAlignment = Alignment.Center
        ) {
            if (artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = NocheVerdePalette.MutedMeta,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
                color = if (isActive) NocheVerdePalette.Accent else NocheVerdePalette.OnBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (isDownloaded) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = NocheVerdePalette.Accent,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = subtitle,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    color = NocheVerdePalette.MutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isActive && isPlaying) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = NocheVerdePalette.Accent,
                modifier = Modifier
                    .padding(end = 2.dp)
                    .size(18.dp)
            )
        }

        IconButton(
            onClick = onMoreClick,
            modifier = Modifier
                .size(48.dp)
                .let { base -> if (menuTestTag != null) base.testTag(menuTestTag) else base }
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.content_desc_more_options),
                tint = NocheVerdePalette.MutedMeta,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Fila de acción limpia para hojas modales de Noche Verde (sin bordes pesados ni degradados).
 */
@Composable
fun NocheVerdeSheetActionRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    contentColor: Color = NocheVerdePalette.OnBackground,
    iconTint: Color = contentColor,
    testTag: String? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .let { base -> if (testTag != null) base.testTag(testTag) else base }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 15.5.sp,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    color = NocheVerdePalette.MutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Botón píldora verde sólido (#1ED760) con altura mínima accesible de 48.dp para Noche Verde.
 */
@Composable
fun NocheVerdePillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    isSecondary: Boolean = false
) {
    val container = if (isSecondary) NocheVerdePalette.Pill else NocheVerdePalette.Accent
    val content = if (isSecondary) NocheVerdePalette.OnBackground else NocheVerdePalette.OnAccent
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = container,
        contentColor = content,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Diálogo de confirmación con la estética oficial de Noche Verde (#2A2A2A, #1ED760 y Outfit).
 */
@Composable
fun NocheVerdeConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
    confirmTestTag: String? = null,
    dismissTestTag: String? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        containerColor = NocheVerdePalette.Pill,
        titleContentColor = NocheVerdePalette.OnBackground,
        textContentColor = NocheVerdePalette.MutedMeta,
        title = {
            Text(
                text = title,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = NocheVerdePalette.OnBackground
            )
        },
        text = {
            Text(
                text = message,
                fontFamily = ZuneBodyFontFamily,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = NocheVerdePalette.MutedMeta
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = if (confirmTestTag != null) Modifier.testTag(confirmTestTag) else Modifier
            ) {
                Text(
                    text = confirmLabel,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isDestructive) NocheVerdePalette.Error else NocheVerdePalette.Accent
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = if (dismissTestTag != null) Modifier.testTag(dismissTestTag) else Modifier
            ) {
                Text(
                    text = dismissLabel,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    color = NocheVerdePalette.OnBackground
                )
            }
        }
    )
}
