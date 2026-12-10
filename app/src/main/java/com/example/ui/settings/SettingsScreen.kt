package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwipeDown
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.R
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.LyricsAnimationStyle
import com.example.data.local.preferences.TrackSwipeAction
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode

/**
 * Callbacks agrupados de la pantalla de Ajustes, todos conectados a `ZunePreferencesDataStore`.
 */
data class SettingsCallbacks(
    val onBack: () -> Unit,
    val onAccountAction: () -> Unit,
    val onSetOfflineMode: (Boolean) -> Unit,
    val onSetAccentColor: (ZuneAccentColor) -> Unit,
    val onSetThemeMode: (ZuneThemeMode) -> Unit,
    val onSetCoverGradient: (Boolean) -> Unit,
    val onSetReactiveVisualizer: (Boolean) -> Unit,
    val onSetCrossfadeSeconds: (Int) -> Unit,
    val onSetAudioQuality: (AudioQualityPreset) -> Unit,
    val onSetGaplessPlayback: (Boolean) -> Unit,
    val onSetSyncedLyrics: (Boolean) -> Unit,
    val onSetLyricsAnimationStyle: (LyricsAnimationStyle) -> Unit,
    val onSetFloatingLyrics: (Boolean) -> Unit,
    val onSetLyricsTranslation: (Boolean) -> Unit,
    val onSetLyricsRomanization: (Boolean) -> Unit,
    val onSetCanvasVisuals: (Boolean) -> Unit,
    val onSetShowPlayerTopBar: (Boolean) -> Unit,
    val onSetShowPlayerBottomBar: (Boolean) -> Unit,
    val onSetSwipeRightAction: (TrackSwipeAction) -> Unit,
    val onSetSwipeLeftAction: (TrackSwipeAction) -> Unit,
    val onSetSwipeDownToDismiss: (Boolean) -> Unit,
    val onSetSwipeUpToOpen: (Boolean) -> Unit,
    val onSetMiniPlayerSwipeGestures: (Boolean) -> Unit
)

/**
 * Pantalla de Ajustes editorial Zune (`SettingsScreen`) 100% conectada a `ZunePreferencesDataStore`.
 */
@Composable
fun SettingsScreen(
    preferences: ZuneUserPreferences,
    callbacks: SettingsCallbacks,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors
    val context = LocalContext.current

    val accentName = when (preferences.accentColor) {
        ZuneAccentColor.MAGENTA -> stringResource(R.string.settings_accent_magenta)
        ZuneAccentColor.CORAL -> stringResource(R.string.settings_accent_coral)
        ZuneAccentColor.ORANGE -> stringResource(R.string.settings_accent_orange)
        ZuneAccentColor.GRAY -> stringResource(R.string.settings_accent_gray)
    }
    val themeDescription = when (preferences.themeMode) {
        ZuneThemeMode.LIGHT -> stringResource(R.string.settings_theme_light_desc)
        ZuneThemeMode.SLATE -> stringResource(R.string.settings_theme_slate_desc)
        ZuneThemeMode.AMOLED -> stringResource(R.string.settings_theme_amoled_desc)
    }
    val qualityDescription = when (preferences.audioQuality) {
        AudioQualityPreset.LOW -> stringResource(R.string.settings_quality_low_desc)
        AudioQualityPreset.NORMAL -> stringResource(R.string.settings_quality_normal_desc)
        AudioQualityPreset.HIGH -> stringResource(R.string.settings_quality_high_desc)
    }
    val lyricsStyleLabel = when (preferences.lyricsAnimationStyle) {
        LyricsAnimationStyle.SIMPLE -> stringResource(R.string.settings_lyrics_simple)
        LyricsAnimationStyle.FADE -> stringResource(R.string.settings_lyrics_fade)
        LyricsAnimationStyle.FLUID -> stringResource(R.string.settings_lyrics_fluid)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("settings_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
        ) {
            // Header contextual fijo con botón circular Atrás, título "Settings" y línea gradiente Zune
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(onClick = callbacks.onBack)
                            .testTag("settings_back_button"),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.content_desc_back),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.settings_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 31.sp,
                        letterSpacing = (-0.5).sp,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    ZunePalette.Magenta,
                                    ZunePalette.Coral,
                                    ZunePalette.Orange
                                )
                            )
                        )
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 8.dp,
                    bottom = 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // 1. Cuenta y YouTube Music
                item(key = "section_account") {
                    SettingsSectionGroup(title = stringResource(R.string.settings_section_account)) {
                        SettingsCardContainer {
                            val displayName = preferences.userName.ifBlank {
                                stringResource(R.string.settings_account_guest_name)
                            }
                            val displayEmail = preferences.userEmail.ifBlank {
                                stringResource(R.string.settings_account_guest_subtitle)
                            }
                            val initials = remember(displayName) {
                                displayName
                                    .split(" ")
                                    .filter { it.isNotBlank() }
                                    .take(2)
                                    .joinToString("") { it.first().uppercaseChar().toString() }
                                    .ifEmpty { "ZM" }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .border(2.dp, zuneColors.accentMagenta, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = initials,
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (preferences.userAvatarUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(preferences.userAvatarUrl)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = displayName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = displayName,
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (preferences.isSignedIn) {
                                            Surface(
                                                shape = CircleShape,
                                                color = zuneColors.softPink
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(6.dp)
                                                            .clip(CircleShape)
                                                            .background(zuneColors.accentMagenta)
                                                    )
                                                    Text(
                                                        text = "YT Music",
                                                        fontFamily = ZuneBodyFontFamily,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 10.5.sp,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Text(
                                        text = displayEmail,
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        color = zuneColors.mutedMeta,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Surface(
                                    modifier = Modifier
                                        .height(36.dp)
                                        .clip(CircleShape)
                                        .clickable(onClick = callbacks.onAccountAction)
                                        .testTag("settings_account_action_button"),
                                    shape = CircleShape,
                                    color = if (preferences.isSignedIn) {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    border = if (preferences.isSignedIn) {
                                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    } else null
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (preferences.isSignedIn) {
                                                Icons.AutoMirrored.Rounded.Logout
                                            } else {
                                                Icons.AutoMirrored.Rounded.Login
                                            },
                                            contentDescription = null,
                                            tint = if (preferences.isSignedIn) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                Color.White
                                            },
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = stringResource(
                                                if (preferences.isSignedIn) {
                                                    R.string.settings_account_sign_out
                                                } else {
                                                    R.string.settings_account_sign_in
                                                }
                                            ),
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.5.sp,
                                            color = if (preferences.isSignedIn) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                Color.White
                                            }
                                        )
                                    }
                                }
                            }

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.WifiOff,
                                title = stringResource(R.string.settings_offline_title),
                                subtitle = stringResource(R.string.settings_offline_subtitle),
                                checked = preferences.isOfflineMode,
                                onCheckedChange = callbacks.onSetOfflineMode,
                                testTag = "settings_offline_mode_switch"
                            )
                        }
                    }
                }

                // 2. Personalización y Apariencia
                item(key = "section_appearance") {
                    SettingsSectionGroup(title = stringResource(R.string.settings_section_appearance)) {
                        SettingsCardContainer {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = null,
                                    tint = zuneColors.mutedMeta,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_accent_title),
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = accentName,
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        color = zuneColors.mutedMeta
                                    )
                                }
                                AccentSwatchSelector(
                                    selected = preferences.accentColor,
                                    onSelect = callbacks.onSetAccentColor
                                )
                            }

                            SettingsCardDivider()

                            Column(
                                modifier = Modifier.padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.LightMode,
                                            contentDescription = null,
                                            tint = zuneColors.mutedMeta,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_theme_title),
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.5.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = themeDescription,
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        color = zuneColors.mutedMeta
                                    )
                                }

                                SettingsThreePillRow(
                                    options = listOf(
                                        ZuneThemeMode.AMOLED to stringResource(R.string.theme_amoled),
                                        ZuneThemeMode.SLATE to stringResource(R.string.theme_slate),
                                        ZuneThemeMode.LIGHT to stringResource(R.string.theme_light)
                                    ),
                                    selected = preferences.themeMode,
                                    onSelect = callbacks.onSetThemeMode,
                                    tagPrefix = "settings_theme"
                                )
                            }

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.Gradient,
                                title = stringResource(R.string.settings_cover_gradient_title),
                                subtitle = stringResource(R.string.settings_cover_gradient_subtitle),
                                checked = preferences.coverGradientEnabled,
                                onCheckedChange = callbacks.onSetCoverGradient,
                                testTag = "settings_cover_gradient_switch"
                            )

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.Waves,
                                title = stringResource(R.string.settings_visualizer_title),
                                subtitle = stringResource(R.string.settings_visualizer_subtitle),
                                checked = preferences.reactiveVisualizerEnabled,
                                onCheckedChange = callbacks.onSetReactiveVisualizer,
                                testTag = "settings_reactive_visualizer_switch"
                            )
                        }
                    }
                }

                // 3. Reproducción
                item(key = "section_playback") {
                    SettingsSectionGroup(title = stringResource(R.string.settings_section_playback)) {
                        SettingsCardContainer {
                            Column(
                                modifier = Modifier.padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            tint = zuneColors.mutedMeta,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_crossfade_title),
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.5.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = stringResource(
                                            R.string.settings_crossfade_value,
                                            preferences.crossfadeSeconds
                                        ),
                                        fontFamily = ZuneMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("settings_crossfade_value")
                                    )
                                }

                                CrossfadeGradientSlider(
                                    seconds = preferences.crossfadeSeconds,
                                    onSecondsChange = callbacks.onSetCrossfadeSeconds
                                )
                            }

                            SettingsCardDivider()

                            Column(
                                modifier = Modifier.padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.HighQuality,
                                            contentDescription = null,
                                            tint = zuneColors.mutedMeta,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_quality_title),
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.5.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = qualityDescription,
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.5.sp,
                                        color = zuneColors.mutedMeta,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                SettingsThreePillRow(
                                    options = listOf(
                                        AudioQualityPreset.LOW to stringResource(R.string.settings_quality_low),
                                        AudioQualityPreset.NORMAL to stringResource(R.string.settings_quality_normal),
                                        AudioQualityPreset.HIGH to stringResource(R.string.settings_quality_high)
                                    ),
                                    selected = preferences.audioQuality,
                                    onSelect = callbacks.onSetAudioQuality,
                                    tagPrefix = "settings_quality"
                                )
                            }

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                title = stringResource(R.string.settings_gapless_title),
                                subtitle = stringResource(R.string.settings_gapless_subtitle),
                                checked = preferences.gaplessPlayback,
                                onCheckedChange = callbacks.onSetGaplessPlayback,
                                testTag = "settings_gapless_switch"
                            )

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.Lyrics,
                                title = stringResource(R.string.settings_synced_lyrics_title),
                                subtitle = stringResource(R.string.settings_synced_lyrics_subtitle),
                                checked = preferences.syncedLyricsEnabled,
                                onCheckedChange = callbacks.onSetSyncedLyrics,
                                testTag = "settings_synced_lyrics_switch"
                            )
                        }
                    }
                }

                // 4. Estilo y animación de letras
                item(key = "section_lyrics_style") {
                    SettingsSectionGroup(title = stringResource(R.string.settings_section_lyrics)) {
                        SettingsCardContainer {
                            Column(
                                modifier = Modifier.padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(18.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.settings_lyrics_anim_title),
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp,
                                            lineHeight = 20.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = lyricsStyleLabel,
                                            fontFamily = ZuneBodyFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 24.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.testTag("settings_lyrics_style_label")
                                        )
                                    }

                                    AnimatedLyricsPreviewCard(
                                        style = preferences.lyricsAnimationStyle,
                                        floatingHighlight = preferences.floatingLyricsEnabled,
                                        showTranslation = preferences.lyricsTranslationEnabled,
                                        showRomanization = preferences.lyricsRomanizationEnabled
                                    )
                                }

                                Text(
                                    text = stringResource(R.string.settings_lyrics_choose_hint),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = zuneColors.mutedMeta
                                )

                                SettingsThreePillRow(
                                    options = listOf(
                                        LyricsAnimationStyle.SIMPLE to stringResource(R.string.settings_lyrics_simple),
                                        LyricsAnimationStyle.FADE to stringResource(R.string.settings_lyrics_fade),
                                        LyricsAnimationStyle.FLUID to stringResource(R.string.settings_lyrics_fluid)
                                    ),
                                    selected = preferences.lyricsAnimationStyle,
                                    onSelect = callbacks.onSetLyricsAnimationStyle,
                                    tagPrefix = "settings_lyrics_anim"
                                )
                            }

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.Subtitles,
                                title = stringResource(R.string.settings_lyrics_floating_title),
                                subtitle = stringResource(R.string.settings_lyrics_floating_subtitle),
                                checked = preferences.floatingLyricsEnabled,
                                onCheckedChange = callbacks.onSetFloatingLyrics,
                                testTag = "settings_floating_lyrics_switch"
                            )

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.Translate,
                                title = stringResource(R.string.settings_lyrics_translation_title),
                                subtitle = stringResource(R.string.settings_lyrics_translation_subtitle),
                                checked = preferences.lyricsTranslationEnabled,
                                onCheckedChange = callbacks.onSetLyricsTranslation,
                                testTag = "settings_lyrics_translation_switch"
                            )

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.Spellcheck,
                                title = stringResource(R.string.settings_lyrics_romanization_title),
                                subtitle = stringResource(R.string.settings_lyrics_romanization_subtitle),
                                checked = preferences.lyricsRomanizationEnabled,
                                onCheckedChange = callbacks.onSetLyricsRomanization,
                                testTag = "settings_lyrics_romanization_switch"
                            )

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.Movie,
                                title = stringResource(R.string.settings_lyrics_canvas_title),
                                subtitle = stringResource(R.string.settings_lyrics_canvas_subtitle),
                                checked = preferences.canvasVisualsEnabled,
                                onCheckedChange = callbacks.onSetCanvasVisuals,
                                testTag = "settings_lyrics_canvas_switch"
                            )
                        }
                    }
                }

                // 5. Diseño del reproductor (Mini-wireframes Barra superior & Barra inferior)
                item(key = "section_player_layout") {
                    SettingsSectionGroup(title = stringResource(R.string.settings_section_layout)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SettingsCardContainer {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_topbar_title),
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ZuneSettingsSwitch(
                                        checked = preferences.showPlayerTopBar,
                                        onCheckedChange = callbacks.onSetShowPlayerTopBar,
                                        testTag = "settings_player_topbar_switch"
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_topbar_subtitle),
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        color = zuneColors.mutedMeta,
                                        modifier = Modifier.weight(1f)
                                    )
                                    PlayerTopBarWireframe(enabled = preferences.showPlayerTopBar)
                                }
                            }

                            SettingsCardContainer {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_bottombar_title),
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ZuneSettingsSwitch(
                                        checked = preferences.showPlayerBottomBar,
                                        onCheckedChange = callbacks.onSetShowPlayerBottomBar,
                                        testTag = "settings_player_bottombar_switch"
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_bottombar_subtitle),
                                        fontFamily = ZuneBodyFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        color = zuneColors.mutedMeta,
                                        modifier = Modifier.weight(1f)
                                    )
                                    PlayerBottomBarWireframe(enabled = preferences.showPlayerBottomBar)
                                }
                            }
                        }
                    }
                }

                // 6. Gestos
                item(key = "section_gestures") {
                    SettingsSectionGroup(title = stringResource(R.string.settings_section_gestures)) {
                        SettingsCardContainer {
                            Column(
                                modifier = Modifier.padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_swipe_right_title),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.settings_swipe_right_subtitle),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = zuneColors.mutedMeta
                                )
                                GestureSwipeWireframe(
                                    isRightSwipe = true,
                                    action = preferences.swipeRightAction
                                )
                                SwipeActionDropdownButton(
                                    selectedAction = preferences.swipeRightAction,
                                    onSelectAction = callbacks.onSetSwipeRightAction,
                                    testTag = "settings_swipe_right_selector"
                                )
                            }

                            SettingsCardDivider()

                            Column(
                                modifier = Modifier.padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_swipe_left_title),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.settings_swipe_left_subtitle),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = zuneColors.mutedMeta
                                )
                                GestureSwipeWireframe(
                                    isRightSwipe = false,
                                    action = preferences.swipeLeftAction
                                )
                                SwipeActionDropdownButton(
                                    selectedAction = preferences.swipeLeftAction,
                                    onSelectAction = callbacks.onSetSwipeLeftAction,
                                    testTag = "settings_swipe_left_selector"
                                )
                            }

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.SwipeDown,
                                title = stringResource(R.string.settings_swipe_dismiss_title),
                                subtitle = stringResource(R.string.settings_swipe_dismiss_subtitle),
                                checked = preferences.swipeDownToDismissPlayer,
                                onCheckedChange = callbacks.onSetSwipeDownToDismiss,
                                testTag = "settings_swipe_dismiss_switch"
                            )

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.TouchApp,
                                title = stringResource(R.string.settings_swipe_open_title),
                                subtitle = stringResource(R.string.settings_swipe_open_subtitle),
                                checked = preferences.swipeUpMiniPlayerToOpen,
                                onCheckedChange = callbacks.onSetSwipeUpToOpen,
                                testTag = "settings_swipe_open_switch"
                            )

                            SettingsCardDivider()

                            SettingsSwitchRow(
                                icon = Icons.Rounded.SwapHoriz,
                                title = stringResource(R.string.settings_mini_player_swipe_title),
                                subtitle = stringResource(R.string.settings_mini_player_swipe_subtitle),
                                checked = preferences.miniPlayerSwipeGesturesEnabled,
                                onCheckedChange = callbacks.onSetMiniPlayerSwipeGestures,
                                testTag = "settings_mini_player_swipe_switch"
                            )
                        }
                    }
                }

                item(key = "bottom_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 960)
@Composable
private fun SettingsScreenPreview() {
    ZuneTheme {
        SettingsScreen(
            preferences = ZuneUserPreferences(
                isSignedIn = true,
                userName = "Mateo Ríos",
                userEmail = "mateo.rios@zune.fm"
            ),
            callbacks = SettingsCallbacks(
                onBack = {},
                onAccountAction = {},
                onSetOfflineMode = {},
                onSetAccentColor = {},
                onSetThemeMode = {},
                onSetCoverGradient = {},
                onSetReactiveVisualizer = {},
                onSetCrossfadeSeconds = {},
                onSetAudioQuality = {},
                onSetGaplessPlayback = {},
                onSetSyncedLyrics = {},
                onSetLyricsAnimationStyle = {},
                onSetFloatingLyrics = {},
                onSetLyricsTranslation = {},
                onSetLyricsRomanization = {},
                onSetCanvasVisuals = {},
                onSetShowPlayerTopBar = {},
                onSetShowPlayerBottomBar = {},
                onSetSwipeRightAction = {},
                onSetSwipeLeftAction = {},
                onSetSwipeDownToDismiss = {},
                onSetSwipeUpToOpen = {},
                onSetMiniPlayerSwipeGestures = {}
            )
        )
    }
}
