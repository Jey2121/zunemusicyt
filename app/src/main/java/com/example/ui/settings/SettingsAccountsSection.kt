package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.ui.components.SpotifyLogoMark
import com.example.ui.skins.NocheVerdePalette
import com.example.ui.skins.isNocheVerdeSkin
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneTheme

/**
 * Contenido editorial minimalista (sin tarjetas) de la sección `01 · CUENTAS`:
 * - Fila 1: Exclusivamente **Spotify (Importador público)** sin login ni botón de desconexión,
 *   con botón **"Importar lista de Spotify"** y texto de ayuda para `open.spotify.com` / `spotify.link`.
 *   (La exploración pública en segundo plano continúa operativa de forma invisible.)
 * - Divisor horizontal sutil (`1.dp`, baja opacidad)
 * - Fila 2: Switch "Modo sin conexión" ("Solo álbumes descargados")
 */
@Composable
internal fun AccountsSectionContent(
    preferences: ZuneUserPreferences,
    onImportSpotifyPlaylist: (rawUrl: String, onResult: (Boolean, String) -> Unit) -> Unit,
    onSetOfflineMode: (Boolean) -> Unit
) {
    val zuneColors = ZuneTheme.colors
    var showImportDialog by rememberSaveable { mutableStateOf(false) }

    val isNocheVerde = isNocheVerdeSkin()
    val rowDividerColor = when {
        isNocheVerde -> NocheVerdePalette.Divider
        zuneColors.isDark -> Color.White.copy(alpha = 0.09f)
        else -> zuneColors.hairlineDivider.copy(alpha = 0.50f)
    }
    val outlineBorder = when {
        isNocheVerde -> NocheVerdePalette.Divider
        zuneColors.isDark -> MaterialTheme.colorScheme.outlineVariant
        else -> Color(0xFFE8E2E6)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_accounts_section"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Fila 1: Bloque exclusivo de Spotify (Importador público sin inicio de sesión)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_account_spotify_row"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    SpotifyLogoMark(size = 46.dp)
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_spotify_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.5.sp,
                        letterSpacing = (-0.2).sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.settings_spotify_subtitle),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.5.sp,
                        color = zuneColors.mutedMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .height(48.dp)
                        .clip(CircleShape)
                        .clickable { showImportDialog = true }
                        .testTag("settings_spotify_import_button"),
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, outlineBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.settings_spotify_import_cta),
                            fontFamily = ZuneBodyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.settings_spotify_import_helper),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    color = zuneColors.mutedMeta,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_spotify_import_helper")
                )
            }
        }

        // Divisor horizontal sutil (1.dp, baja opacidad)
        HorizontalDivider(
            modifier = Modifier.fillMaxWidth(),
            thickness = 1.dp,
            color = rowDividerColor
        )

        // Fila 2: Modo sin conexión
        SettingsSwitchRow(
            title = stringResource(R.string.settings_offline_title),
            subtitle = stringResource(R.string.settings_offline_subtitle),
            checked = preferences.isOfflineMode,
            onCheckedChange = onSetOfflineMode,
            testTag = "settings_offline_mode_switch"
        )
    }

    if (showImportDialog) {
        SpotifyImportPlaylistDialog(
            onDismiss = { showImportDialog = false },
            onConfirmImport = { url, onResult ->
                onImportSpotifyPlaylist(url) { success, message ->
                    onResult(success, message)
                    if (success) {
                        showImportDialog = false
                    }
                }
            }
        )
    }
}

@Composable
private fun SpotifyImportPlaylistDialog(
    onDismiss: () -> Unit,
    onConfirmImport: (rawUrl: String, onResult: (Boolean, String) -> Unit) -> Unit
) {
    val zuneColors = ZuneTheme.colors
    var inputValue by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val inputRequiredMessage = stringResource(R.string.settings_spotify_dialog_input_required)
    val isNocheVerde = isNocheVerdeSkin()
    val pillAccentColor = if (isNocheVerde) NocheVerdePalette.Accent else zuneColors.accentMagenta
    val confirmInk = if (isNocheVerde) NocheVerdePalette.OnAccent else Color.White

    fun submit() {
        if (isSubmitting) return
        val trimmed = inputValue.trim()
        if (trimmed.isEmpty()) {
            errorMessage = inputRequiredMessage
            return
        }
        errorMessage = null
        isSubmitting = true
        onConfirmImport(trimmed) { success, message ->
            isSubmitting = false
            if (!success) {
                errorMessage = message
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        containerColor = if (isNocheVerde) NocheVerdePalette.Pill else MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = zuneColors.mutedMeta,
        shape = RoundedCornerShape(22.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    SpotifyLogoMark(size = 34.dp)
                }
                Text(
                    text = stringResource(R.string.settings_spotify_dialog_title),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.5.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_spotify_dialog_subtitle),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    color = zuneColors.mutedMeta
                )

                OutlinedTextField(
                    value = inputValue,
                    onValueChange = {
                        inputValue = it
                        if (errorMessage != null) errorMessage = null
                    },
                    enabled = !isSubmitting,
                    singleLine = true,
                    label = {
                        Text(
                            text = stringResource(R.string.settings_spotify_dialog_input_label),
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 12.5.sp
                        )
                    },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.settings_spotify_dialog_input_placeholder),
                            fontFamily = ZuneBodyFontFamily,
                            fontSize = 13.sp,
                            color = zuneColors.mutedMeta.copy(alpha = 0.65f)
                        )
                    },
                    isError = errorMessage != null,
                    supportingText = errorMessage?.let { err ->
                        {
                            Text(
                                text = err,
                                fontFamily = ZuneBodyFontFamily,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = pillAccentColor,
                        focusedLabelColor = pillAccentColor,
                        cursorColor = pillAccentColor
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_spotify_url_input")
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting,
                modifier = Modifier.testTag("settings_spotify_dialog_cancel")
            ) {
                Text(
                    text = stringResource(R.string.dialog_cancel),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    color = zuneColors.mutedMeta
                )
            }
        },
        confirmButton = {
            val ctaLabel = if (isSubmitting) {
                stringResource(R.string.settings_spotify_dialog_importing)
            } else {
                stringResource(R.string.settings_spotify_dialog_import_cta)
            }
            Surface(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !isSubmitting, onClick = ::submit)
                    .testTag("settings_spotify_dialog_confirm"),
                shape = CircleShape,
                color = pillAccentColor
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = confirmInk
                        )
                    }
                    Text(
                        text = ctaLabel,
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        color = confirmInk
                    )
                }
            }
        }
    )
}
