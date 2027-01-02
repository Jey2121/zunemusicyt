package com.example.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.preferences.AudioQualityPreset
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.ui.theme.ZuneAccentColor
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneEditorialTitleFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZuneTheme
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.diagnostics.ZuneDiagnosticLog
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.SkinSelectorContent
import com.example.ui.skins.ZuneSkin
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.skins.skinFontFamily
import com.example.ui.theme.ZuneThemeMode
import kotlinx.coroutines.delay

/**
 * Callbacks agrupados de la pantalla de Ajustes, todos conectados a `ZunePreferencesDataStore`.
 */
data class SettingsCallbacks(
    val onBack: () -> Unit,
    val onImportSpotifyPlaylist: (rawUrl: String, onResult: (Boolean, String) -> Unit) -> Unit = { _, onResult ->
        onResult(true, "")
    },
    val onSetOfflineMode: (Boolean) -> Unit,
    val onSetSkin: (ZuneSkin) -> Unit = {},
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
    modifier: Modifier = Modifier,
    statusMessage: String? = null,
    onClearStatusMessage: () -> Unit = {}
) {
    val zuneColors = ZuneTheme.colors

    LaunchedEffect(statusMessage) {
        if (!statusMessage.isNullOrBlank()) {
            delay(3_200L)
            onClearStatusMessage()
        }
    }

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
                    fontFamily = if (isNocheVerdeSkin()) ZuneBodyFontFamily else ZuneEditorialTitleFamily,
                    fontWeight = if (isNocheVerdeSkin()) FontWeight.Bold else FontWeight.Light,
                    fontSize = if (isNocheVerdeSkin()) 30.sp else 38.sp,
                    lineHeight = if (isNocheVerdeSkin()) 36.sp else 42.sp,
                    letterSpacing = if (isNocheVerdeSkin()) (-0.6).sp else (-1.0).sp,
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
                // 01 · CUENTAS
                item(key = "section_account", contentType = "settings_account_section") {
                    SettingsSectionGroup(
                        number = "01",
                        title = stringResource(R.string.settings_section_account)
                    ) {
                        AccountsSectionContent(
                            preferences = preferences,
                            onImportSpotifyPlaylist = callbacks.onImportSpotifyPlaylist,
                            onSetOfflineMode = callbacks.onSetOfflineMode
                        )
                    }
                    SettingsSectionDivider()
                }

                // 02 · SKINS
                item(key = "section_skins", contentType = "settings_skins_section") {
                    SettingsSectionGroup(
                        number = "02",
                        title = stringResource(R.string.settings_section_skins)
                    ) {
                        SkinSelectorContent(
                            selectedSkin = preferences.skin,
                            onSelectSkin = callbacks.onSetSkin
                        )
                    }
                    SettingsSectionDivider()
                }

                // 03 · APARIENCIA
                item(key = "section_appearance", contentType = "settings_appearance_section") {
                    SettingsSectionGroup(
                        number = "03",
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

                // 04 · REPRODUCCIÓN
                item(key = "section_playback", contentType = "settings_playback_section") {
                    SettingsSectionGroup(
                        number = "04",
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
                                    fontFamily = skinFontFamily(ZuneMonoFontFamily),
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
                                    fontFamily = skinFontFamily(ZuneMonoFontFamily),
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

                // 05 · DISEÑO DEL REPRODUCTOR
                item(key = "section_player_layout", contentType = "settings_player_layout_section") {
                    SettingsSectionGroup(
                        number = "05",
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

                // 06 · GESTOS
                item(key = "section_gestures", contentType = "settings_gestures_section") {
                    SettingsSectionGroup(
                        number = "06",
                        title = stringResource(R.string.settings_section_gestures)
                    ) {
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
                    SettingsSectionDivider()
                }

                // 07 · DIAGNÓSTICO
                item(key = "section_diagnostics", contentType = "settings_diagnostics_section") {
                    SettingsSectionGroup(
                        number = "07",
                        title = stringResource(R.string.settings_section_diagnostics)
                    ) {
                        SettingsDiagnosticsSection()
                    }
                }

                item(key = "bottom_nav_spacer", contentType = "settings_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }

        AnimatedVisibility(
            visible = !statusMessage.isNullOrBlank(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                tonalElevation = 4.dp
            ) {
                Text(
                    text = statusMessage.orEmpty(),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsDiagnosticsSection() {
    val context = LocalContext.current
    val zuneColors = ZuneTheme.colors
    var logText by remember { mutableStateOf(ZuneDiagnosticLog.readAllFormatted()) }
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1_800L)
            copiedFeedback = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = stringResource(R.string.settings_diagnostics_title),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.settings_diagnostics_subtitle),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = zuneColors.mutedMeta
            )
        }

        val isNocheVerde = isNocheVerdeSkin()
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp, max = 180.dp)
                .testTag("settings_diagnostics_log_container"),
            shape = RoundedCornerShape(12.dp),
            color = if (isNocheVerde) NocheVerdePalette.Pill else MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = logText.ifBlank { stringResource(R.string.settings_diagnostics_empty) },
                    fontFamily = skinFontFamily(ZuneMonoFontFamily),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = if (logText.isBlank()) {
                        zuneColors.mutedMeta
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .clickable {
                        val content = ZuneDiagnosticLog.readAllFormatted()
                        logText = content
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("Zune diagnóstico", content)
                        )
                        copiedFeedback = true
                    }
                    .testTag("settings_diagnostics_copy_button"),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(
                            if (copiedFeedback) R.string.settings_diagnostics_copied else R.string.settings_diagnostics_copy
                        ),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = if (isNocheVerde) NocheVerdePalette.OnAccent else androidx.compose.ui.graphics.Color.White
                    )
                }
            }

            if (logText.isNotBlank()) {
                Surface(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable {
                            ZuneDiagnosticLog.clear()
                            logText = ""
                            copiedFeedback = false
                        }
                        .testTag("settings_diagnostics_clear_button"),
                    shape = CircleShape,
                    color = if (isNocheVerde) NocheVerdePalette.Pill else MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.settings_diagnostics_clear),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.5.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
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
                crossfadeSeconds = 6,
                audioQuality = AudioQualityPreset.NORMAL,
                reactiveVisualizerEnabled = true
            ),
            callbacks = SettingsCallbacks(
                onBack = {},
                onImportSpotifyPlaylist = { _, onResult -> onResult(true, "") },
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
                onSetSwipeDownToDismiss = {},
                onSetSwipeUpToOpen = {}
            )
        )
    }
}
