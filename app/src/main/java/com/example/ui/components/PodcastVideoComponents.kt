package com.example.ui.components

import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZunePalette

/**
 * Interruptor segmentado "Audio / Video" para episodios de podcast con video disponible.
 * Se adapta automáticamente al skin activo (Clásico o Noche Verde) y garantiza áreas táctiles >= 48dp.
 */
@Composable
fun PodcastAudioVideoToggle(
    isVideoMode: Boolean,
    onSelectVideoMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val isNocheVerde = isNocheVerdeSkin()
    val containerColor = if (isNocheVerde) {
        NocheVerdePalette.Pill.copy(alpha = 0.94f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
    }
    val pillShape = RoundedCornerShape(50)

    Surface(
        shape = pillShape,
        color = containerColor,
        tonalElevation = if (isNocheVerde) 0.dp else 4.dp,
        modifier = modifier
            .height(48.dp)
            .testTag("podcast_video_toggle")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            PodcastModeSegment(
                label = stringResource(R.string.podcast_mode_audio),
                contentDesc = stringResource(R.string.content_desc_podcast_mode_audio),
                icon = Icons.Rounded.Headphones,
                isSelected = !isVideoMode,
                isNocheVerde = isNocheVerde,
                testTag = "podcast_mode_audio_button",
                onClick = { onSelectVideoMode(false) }
            )
            PodcastModeSegment(
                label = stringResource(R.string.podcast_mode_video),
                contentDesc = stringResource(R.string.content_desc_podcast_mode_video),
                icon = Icons.Rounded.Videocam,
                isSelected = isVideoMode,
                isNocheVerde = isNocheVerde,
                testTag = "podcast_mode_video_button",
                onClick = { onSelectVideoMode(true) }
            )
        }
    }
}

@Composable
private fun PodcastModeSegment(
    label: String,
    contentDesc: String,
    icon: ImageVector,
    isSelected: Boolean,
    isNocheVerde: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val activeBgModifier = if (isSelected) {
        if (isNocheVerde) {
            Modifier.background(NocheVerdePalette.Accent, RoundedCornerShape(50))
        } else {
            Modifier.background(
                Brush.horizontalGradient(
                    colors = listOf(ZunePalette.Magenta, ZunePalette.Orange)
                ),
                RoundedCornerShape(50)
            )
        }
    } else {
        Modifier
    }

    val contentTint = when {
        isSelected && isNocheVerde -> NocheVerdePalette.Background
        isSelected -> Color.White
        isNocheVerde -> Color.White.copy(alpha = 0.80f)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
    }

    Box(
        modifier = Modifier
            .height(48.dp)
            .widthIn(min = 84.dp)
            .clip(RoundedCornerShape(50))
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics {
                selected = isSelected
                contentDescription = contentDesc
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(34.dp)
                .then(activeBgModifier)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentTint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontFamily = ZuneBodyFontFamily,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 12.5.sp,
                color = contentTint,
                maxLines = 1
            )
        }
    }
}

/**
 * Superficie de video (`TextureView`) conectada directamente al mismo reproductor Media3
 * ([MediaController] -> [ExoPlayer]). Se desacopla automáticamente en `ON_STOP` / al desmontarse
 * para que el episodio continúe en modo solo audio con la pantalla apagada o en segundo plano.
 */
@Composable
fun PodcastVideoSurface(
    aspectRatio: Float,
    onAttachTextureView: (TextureView) -> Unit,
    onClearTextureView: (TextureView) -> Unit,
    onForegroundChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestAttach by rememberUpdatedState(onAttachTextureView)
    val latestClear by rememberUpdatedState(onClearTextureView)
    val latestForeground by rememberUpdatedState(onForegroundChanged)
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }

    val safeRatio = aspectRatio.coerceIn(0.5f, 2.4f)
    val videoContentDesc = stringResource(R.string.content_desc_podcast_video_player)

    DisposableEffect(lifecycleOwner, textureViewRef) {
        val currentView = textureViewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    latestForeground(true)
                    currentView?.let { latestAttach(it) }
                }
                Lifecycle.Event.ON_STOP -> {
                    latestForeground(false)
                    currentView?.let { latestClear(it) }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            latestForeground(true)
            currentView?.let { latestAttach(it) }
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            currentView?.let { latestClear(it) }
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .semantics { contentDescription = videoContentDesc }
            .testTag("podcast_video_surface"),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { context ->
                TextureView(context).also { view ->
                    view.keepScreenOn = true
                    textureViewRef = view
                    latestAttach(view)
                }
            },
            update = { view ->
                if (textureViewRef !== view) {
                    textureViewRef = view
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(safeRatio)
        )
    }
}
