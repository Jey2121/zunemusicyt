package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.data.local.preferences.TrackSwipeAction
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.ui.components.ZuneLogoMark
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneEditorialTitleFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZuneTheme
import com.example.ui.theme.ZuneThemeMode

/**
 * Callbacks agrupados de la pantalla de Ajustes, todos conectados a `ZunePreferencesDataStore`.
 */
data class SettingsCallbacks(
    val onBack: () -> Unit,
    val onSignIn: () -> Unit,
    val onSwitchAccount: () -> Unit,
    val onSignOut: () -> Unit,
    val onSetOfflineMode: (Boolean) -> Unit,
    val onSetAccentColor: (ZuneAccentColor) -> Unit,
    val onSetThemeMode: (ZuneThemeMode) -> Unit,
    val onSetReactiveVisualizer: (Boolean) -> Unit,
    val onSetCrossfadeSeconds: (Int) -> Unit,
    val onSetAudioQuality: (AudioQualityPreset) -> Unit,
    val onSetGaplessPlayback: (Boolean) -> Unit,
    val onSetSyncedLyrics: (Boolean) -> Unit,
    val onSetAnimationsEnabled: (Boolean) -> Unit,
    val onSetAnimationSpeedMultiplier: (Float) -> Unit,
    val onSetFloatingLyrics: (Boolean) -> Unit,
    val onSetShowPlayerTopBar: (Boolean) -> Unit,
    val onSetShowPlayerBottomBar: (Boolean) -> Unit,
    val onSetSwipeRightAction: (TrackSwipeAction) -> Unit,
    val onSetSwipeLeftAction: (TrackSwipeAction) -> Unit,
    val onSetSwipeDownToDismiss: (Boolean) -> Unit,
    val onSetSwipeUpToOpen: (Boolean) -> Unit
)

/**
 * Pantalla de Configuración editorial minimalista Zune (`SettingsScreen`),
 * sin tarjetas contenedoras, con secciones numeradas y divisores sutiles.
 */
@Composable
fun SettingsScreen(
    preferences: ZuneUserPreferences,
    callbacks: SettingsCallbacks,
    modifier: Modifier = Modifier
) {
    val zuneColors = ZuneTheme.colors

    val accentName = when (preferences.accentColor) {
        ZuneAccentColor.MAGENTA -> stringResource(R.string.settings_accent_magenta)
        ZuneAccentColor.CORAL -> stringResource(R.string.settings_accent_coral)
        ZuneAccentColor.ORANGE -> stringResource(R.string.settings_accent_orange)
        ZuneAccentColor.GRAY -> stringResource(R.string.settings_accent_gray)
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
            // Encabezado editorial Zune: "← Biblioteca" + título grande ligero "Configuración" + divisor fino
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 6.dp, bottom = 14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = callbacks.onBack)
                        .padding(end = 12.dp)
                        .testTag("settings_back_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.content_desc_back),
                        tint = zuneColors.mutedMeta,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_back_library),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = zuneColors.mutedMeta
                    )
                }

                Text(
                    text = stringResource(R.string.settings_title),
                    fontFamily = ZuneEditorialTitleFamily,
                    fontWeight = FontWeight.Light,
                    fontSize = 38.sp,
                    lineHeight = 42.sp,
                    letterSpacing = (-1.0).sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            SettingsSectionDivider()

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                // 01 · CUENTA YTMUSIC
                item(key = "section_account", contentType = "settings_account_section") {
                    SettingsSectionGroup(
                        number = "01",
                        title = stringResource(R.string.settings_section_account)
                    ) {
                        AccountYtMusicSectionContent(
                            preferences = preferences,
                            onSignIn = callbacks.onSignIn,
                            onSwitchAccount = callbacks.onSwitchAccount,
                            onSignOut = callbacks.onSignOut,
                            onSetOfflineMode = callbacks.onSetOfflineMode
                        )
                    }
                    SettingsSectionDivider()
                }

                // 02 · APARIENCIA
                item(key = "section_appearance", contentType = "settings_appearance_section") {
                    SettingsSectionGroup(
                        number = "02",
                        title = stringResource(R.string.settings_section_appearance)
                    ) {
                        // Color de acento + 4 círculos con aro activo
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_accent_title),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = accentName,
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.5.sp,
                                    color = zuneColors.mutedMeta
                                )
                            }
                            AccentSwatchSelector(
                                selected = preferences.accentColor,
                                onSelect = callbacks.onSetAccentColor
                            )
                        }

                        // Tema de interfaz + 3 píldoras (AMOLED, Pizarra, Claro)
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = stringResource(R.string.settings_theme_title),
                                fontFamily = ZuneBodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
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

                        // Visualizador reactivo Zune
                        SettingsSwitchRow(
                            title = stringResource(R.string.settings_visualizer_title),
                            subtitle = stringResource(R.string.settings_visualizer_subtitle),
                            checked = preferences.reactiveVisualizerEnabled,
                            onCheckedChange = callbacks.onSetReactiveVisualizer,
                            testTag = "settings_reactive_visualizer_switch"
                        )
                    }
                    SettingsSectionDivider()
                }

                // 03 · REPRODUCCIÓN
                item(key = "section_playback", contentType = "settings_playback_section") {
                    SettingsSectionGroup(
                        number = "03",
                        title = stringResource(R.string.settings_section_playback)
                    ) {
                        // Fundido cruzado
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_crossfade_title),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = stringResource(
                                        R.string.settings_crossfade_value,
                                        preferences.crossfadeSeconds
                                    ),
                                    fontFamily = ZuneMonoFontFamily,
                                    fontWeight = FontWeight.Medium,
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

                        // Calidad de audio + OPUS / AAC + 3 píldoras (Baja, Normal, Alta)
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_quality_title),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = stringResource(R.string.settings_quality_codec_label),
                                    fontFamily = ZuneMonoFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 12.sp,
                                    letterSpacing = 0.4.sp,
                                    color = zuneColors.mutedMeta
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

                        SettingsSubtleInnerDivider()

                        // Reproducción sin pausas
                        SettingsSwitchRow(
                            title = stringResource(R.string.settings_gapless_title),
                            subtitle = stringResource(R.string.settings_gapless_subtitle),
                            checked = preferences.gaplessPlayback,
                            onCheckedChange = callbacks.onSetGaplessPlayback,
                            testTag = "settings_gapless_switch"
                        )

                        // Letras sincronizadas
                        SettingsSwitchRow(
                            title = stringResource(R.string.settings_synced_lyrics_title),
                            subtitle = stringResource(R.string.settings_synced_lyrics_subtitle),
                            checked = preferences.syncedLyricsEnabled,
                            onCheckedChange = callbacks.onSetSyncedLyrics,
                            testTag = "settings_synced_lyrics_switch"
                        )

                        // Letras flotantes
                        SettingsSwitchRow(
                            title = stringResource(R.string.settings_lyrics_floating_title),
                            subtitle = stringResource(R.string.settings_lyrics_floating_subtitle),
                            checked = preferences.floatingLyricsEnabled,
                            onCheckedChange = callbacks.onSetFloatingLyrics,
                            testTag = "settings_floating_lyrics_switch"
                        )

                        SettingsSubtleInnerDivider()

                        // Animaciones y velocidad de animación (editorial sin tarjetas)
                        SettingsAnimationSpeedSection(
                            animationsEnabled = preferences.animationsEnabled,
                            animationSpeedMultiplier = preferences.animationSpeedMultiplier,
                            onSetAnimationsEnabled = callbacks.onSetAnimationsEnabled,
                            onSetAnimationSpeedMultiplier = callbacks.onSetAnimationSpeedMultiplier
                        )
                    }
                    SettingsSectionDivider()
                }

                // 04 · DISEÑO DEL REPRODUCTOR
                item(key = "section_player_layout", contentType = "settings_player_layout_section") {
                    SettingsSectionGroup(
                        number = "04",
                        title = stringResource(R.string.settings_section_layout)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { callbacks.onSetShowPlayerTopBar(!preferences.showPlayerTopBar) },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_topbar_title),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f)
                                )
                                ZuneSettingsSwitch(
                                    checked = preferences.showPlayerTopBar,
                                    onCheckedChange = callbacks.onSetShowPlayerTopBar,
                                    testTag = "settings_player_topbar_switch"
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_topbar_subtitle),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp,
                                    color = zuneColors.mutedMeta,
                                    modifier = Modifier.weight(1f)
                                )
                                PlayerTopBarWireframe(enabled = preferences.showPlayerTopBar)
                            }
                        }

                        SettingsSubtleInnerDivider()

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { callbacks.onSetShowPlayerBottomBar(!preferences.showPlayerBottomBar) },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_bottombar_title),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f)
                                )
                                ZuneSettingsSwitch(
                                    checked = preferences.showPlayerBottomBar,
                                    onCheckedChange = callbacks.onSetShowPlayerBottomBar,
                                    testTag = "settings_player_bottombar_switch"
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_bottombar_subtitle),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp,
                                    color = zuneColors.mutedMeta,
                                    modifier = Modifier.weight(1f)
                                )
                                PlayerBottomBarWireframe(enabled = preferences.showPlayerBottomBar)
                            }
                        }
                    }
                    SettingsSectionDivider()
                }

                // 05 · GESTOS
                item(key = "section_gestures", contentType = "settings_gestures_section") {
                    SettingsSectionGroup(
                        number = "05",
                        title = stringResource(R.string.settings_section_gestures)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_swipe_right_title),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = stringResource(R.string.settings_swipe_right_subtitle),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.5.sp,
                                    color = zuneColors.mutedMeta
                                )
                            }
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

                        SettingsSubtleInnerDivider()

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_swipe_left_title),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = stringResource(R.string.settings_swipe_left_subtitle),
                                    fontFamily = ZuneBodyFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.5.sp,
                                    color = zuneColors.mutedMeta
                                )
                            }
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

                        SettingsSubtleInnerDivider()

                        SettingsSwitchRow(
                            title = stringResource(R.string.settings_swipe_dismiss_title),
                            subtitle = stringResource(R.string.settings_swipe_dismiss_subtitle),
                            checked = preferences.swipeDownToDismissPlayer,
                            onCheckedChange = callbacks.onSetSwipeDownToDismiss,
                            testTag = "settings_swipe_dismiss_switch"
                        )

                        SettingsSwitchRow(
                            title = stringResource(R.string.settings_swipe_open_title),
                            subtitle = stringResource(R.string.settings_swipe_open_subtitle),
                            checked = preferences.swipeUpMiniPlayerToOpen,
                            onCheckedChange = callbacks.onSetSwipeUpToOpen,
                            testTag = "settings_swipe_open_switch"
                        )
                    }
                }

                item(key = "bottom_nav_spacer", contentType = "settings_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }
    }
}

@Composable
private fun AccountYtMusicSectionContent(
    preferences: ZuneUserPreferences,
    onSignIn: () -> Unit,
    onSwitchAccount: () -> Unit,
    onSignOut: () -> Unit,
    onSetOfflineMode: (Boolean) -> Unit
) {
    val zuneColors = ZuneTheme.colors
    val context = LocalContext.current
    val isSignedIn = preferences.isSignedIn

    val avatarBackground = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFFF5F5F7)
    }
    val outlineBorder = if (zuneColors.isDark) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        Color(0xFFE8E2E6)
    }

    val displayName = if (isSignedIn) {
        preferences.userName.ifBlank { stringResource(R.string.settings_account_signed_in_fallback) }
    } else {
        stringResource(R.string.settings_account_guest_name)
    }
    val displaySubtitle = if (isSignedIn) {
        preferences.userEmail.ifBlank { stringResource(R.string.settings_account_ytmusic_connected) }
    } else {
        stringResource(R.string.settings_account_guest_subtitle)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_account_ytmusic_card"),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(avatarBackground),
                contentAlignment = Alignment.Center
            ) {
                ZuneLogoMark(size = 24.dp)
                if (isSignedIn && preferences.userAvatarUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(preferences.userAvatarUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = displayName,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    letterSpacing = (-0.2).sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = displaySubtitle,
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.5.sp,
                    color = zuneColors.mutedMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isSignedIn) {
                Surface(
                    modifier = Modifier
                        .height(42.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onSignIn)
                        .testTag("settings_sign_in_button"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.settings_account_sign_in),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (isSignedIn) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onSwitchAccount)
                        .testTag("settings_switch_account_button"),
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, outlineBorder)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.settings_account_switch),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.5.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onSignOut)
                        .testTag("settings_sign_out_button"),
                    shape = CircleShape,
                    color = zuneColors.softPink
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.settings_account_sign_out),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        SettingsSwitchRow(
            title = stringResource(R.string.settings_offline_title),
            subtitle = stringResource(R.string.settings_offline_subtitle),
            checked = preferences.isOfflineMode,
            onCheckedChange = onSetOfflineMode,
            testTag = "settings_offline_mode_switch"
        )
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 960)
@Composable
private fun SettingsScreenPreview() {
    ZuneTheme {
        SettingsScreen(
            preferences = ZuneUserPreferences(
                isSignedIn = false,
                crossfadeSeconds = 6,
                audioQuality = AudioQualityPreset.HIGH,
                reactiveVisualizerEnabled = true
            ),
            callbacks = SettingsCallbacks(
                onBack = {},
                onSignIn = {},
                onSwitchAccount = {},
                onSignOut = {},
                onSetOfflineMode = {},
                onSetAccentColor = {},
                onSetThemeMode = {},
                onSetReactiveVisualizer = {},
                onSetCrossfadeSeconds = {},
                onSetAudioQuality = {},
                onSetGaplessPlayback = {},
                onSetSyncedLyrics = {},
                onSetAnimationsEnabled = {},
                onSetAnimationSpeedMultiplier = {},
                onSetFloatingLyrics = {},
                onSetShowPlayerTopBar = {},
                onSetShowPlayerBottomBar = {},
                onSetSwipeRightAction = {},
                onSetSwipeLeftAction = {},
                onSetSwipeDownToDismiss = {},
                onSetSwipeUpToOpen = {}
            )
        )
    }
}
