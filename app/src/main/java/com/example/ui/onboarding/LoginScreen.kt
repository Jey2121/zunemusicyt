package com.example.ui.onboarding

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.DisposableEffect
import com.example.R
import com.example.data.local.preferences.YouTubeAuthCookies
import com.example.ui.components.ZuneLogoMark
import com.example.ui.components.ZuneWordmark
import com.example.ui.theme.ZuneBodyFontFamily
import com.example.ui.theme.ZuneEditorialTitleFamily
import com.example.ui.theme.ZuneMonoFontFamily
import com.example.ui.theme.ZunePalette
import com.example.ui.theme.ZuneTheme
import org.json.JSONObject

/**
 * Datos de sesión reales capturados desde el WebView autenticado en YouTube Music:
 * cookies de autenticación (`SAPISID`, `SID`, `HSID`, `SSID`, cabecera completa),
 * `visitorData`, `dataSyncId` y metadatos del perfil.
 */
@Immutable
data class CapturedGoogleSession(
    val sapisid: String,
    val rawCookies: String,
    val userName: String,
    val userEmail: String,
    val userAvatarUrl: String,
    val sid: String = "",
    val hsid: String = "",
    val ssid: String = "",
    val visitorData: String = "",
    val dataSyncId: String = ""
)

private val LoginPlumTop = Color(0xFF190511)
private val LoginPlumDeep = Color(0xFF2B071C)
private val LoginPlumMid = Color(0xFF6B0B43)
private val LoginMagentaDeep = Color(0xFFC61372)
private val LoginMagentaVibrant = Color(0xFFEC008C)
private val LoginOrangeMid = Color(0xFFF47B20)
private val LoginOrangeBottom = Color(0xFFF7941D)
private val LoginCardSurface = Color(0xE6220C1B) // #220C1B al 90%
private val LoginFieldSurface = Color(0xFF2E1627)
private val LoginFieldBorder = Color(0xFF4A253F)
private val LoginBadgeSurface = Color(0xFF4B0D35)
private val LoginAccentMagenta = Color(0xFFEC008C)
private val LoginMutedText = Color(0xFFBBA3B4)

/**
 * Pantalla 1 del flujo de bienvenida (Onboarding):
 * Fondo vertical Zune continuo (ciruela muy oscuro -> magenta profundo -> naranja cálido),
 * carátulas translúcidas fundidas en el tercio superior, logo geométrico Zune + "zune",
 * tarjeta oscura translúcida "iniciar sesión" conectada al WebView seguro de Google -> YouTube Music,
 * y tarjeta inferior "Modo sin conexión [LOCAL]".
 */
@Composable
fun LoginScreen(
    onGoogleSessionCaptured: (CapturedGoogleSession) -> Unit,
    onEnterOfflineMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    var emailHint by rememberSaveable { mutableStateOf("") }
    var activeWebViewUrl by rememberSaveable { mutableStateOf<String?>(null) }

    val backgroundBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to LoginPlumTop,
                0.16f to LoginPlumDeep,
                0.34f to LoginPlumMid,
                0.52f to LoginMagentaDeep,
                0.68f to LoginMagentaVibrant,
                0.86f to LoginOrangeMid,
                1.00f to LoginOrangeBottom
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundBrush)
    ) {
        // Collage superior de carátulas translúcidas flotantes
        FloatingAlbumArtBackdrop(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .align(Alignment.TopCenter)
        )

        // Contenido principal scrolleable y centrado (responsive para teléfonos y tablets)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Hero Logo Zune
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 56.dp, bottom = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ZuneLogoMark(
                        size = 80.dp,
                        modifier = Modifier.testTag("login_zune_logo")
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    ZuneWordmark(
                        fontSize = 32.sp,
                        color = Color.White
                    )
                }

                // Bloque de tarjetas: Iniciar sesión + Modo sin conexión [LOCAL]
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SignInCard(
                        emailHint = emailHint,
                        onEmailHintChange = { emailHint = it },
                        onCreateAccountClick = {
                            activeWebViewUrl = buildGoogleSignUpUrl(emailHint)
                        },
                        onEnterClick = {
                            activeWebViewUrl = buildGoogleSignInUrl(emailHint)
                        }
                    )

                    OfflineLocalModeCard(
                        onClick = onEnterOfflineMode
                    )
                }
            }
        }

        // Modal WebView seguro hacia accounts.google.com -> music.youtube.com
        AnimatedVisibility(
            visible = activeWebViewUrl != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            activeWebViewUrl?.let { targetUrl ->
                GoogleYtMusicWebViewOverlay(
                    initialUrl = targetUrl,
                    emailHint = emailHint,
                    onDismiss = { activeWebViewUrl = null },
                    onSessionCaptured = { captured ->
                        activeWebViewUrl = null
                        onGoogleSessionCaptured(captured)
                    }
                )
            }
        }
    }
}

@Composable
private fun SignInCard(
    emailHint: String,
    onEmailHintChange: (String) -> Unit,
    onCreateAccountClick: () -> Unit,
    onEnterClick: () -> Unit
) {
    val topAccentBorder = remember {
        Brush.horizontalGradient(
            colors = listOf(
                ZunePalette.Magenta.copy(alpha = 0.45f),
                ZunePalette.Orange.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.14f)
            )
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = LoginCardSurface,
        border = BorderStroke(1.dp, topAccentBorder),
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp)
        ) {
            Text(
                text = stringResource(R.string.login_card_title),
                fontFamily = ZuneEditorialTitleFamily,
                fontWeight = FontWeight.Light,
                fontSize = 27.sp,
                letterSpacing = (-0.5).sp,
                color = Color.White
            )

            HorizontalDivider(
                modifier = Modifier.padding(top = 14.dp, bottom = 18.dp),
                thickness = 1.dp,
                color = Color.White.copy(alpha = 0.08f)
            )

            // Campo de correo opcional (pasa login_hint a accounts.google.com)
            Text(
                text = stringResource(R.string.login_email_label),
                fontFamily = ZuneBodyFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp,
                color = Color.White.copy(alpha = 0.92f)
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = emailHint,
                onValueChange = onEmailHintChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("login_email_input"),
                singleLine = true,
                placeholder = {
                    Text(
                        text = stringResource(R.string.login_email_placeholder),
                        color = LoginMutedText.copy(alpha = 0.7f),
                        fontSize = 14.sp
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.MailOutline,
                        contentDescription = null,
                        tint = LoginAccentMagenta,
                        modifier = Modifier.size(20.dp)
                    )
                },
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Done
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = LoginFieldSurface,
                    unfocusedContainerColor = LoginFieldSurface,
                    focusedBorderColor = LoginAccentMagenta.copy(alpha = 0.85f),
                    unfocusedBorderColor = LoginFieldBorder,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = LoginAccentMagenta
                )
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Fila de verificación segura de sesión Google / YouTube Music
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.login_google_account_label),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    color = Color.White.copy(alpha = 0.92f)
                )
                Text(
                    text = stringResource(R.string.login_ytmusic_badge),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    color = LoginAccentMagenta
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LoginFieldSurface)
                    .border(1.dp, LoginFieldBorder, RoundedCornerShape(12.dp))
                    .clickable(onClick = onEnterClick)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = LoginAccentMagenta,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.login_secure_webview_hint),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 13.sp,
                    color = LoginMutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Outlined.VerifiedUser,
                    contentDescription = null,
                    tint = LoginMutedText.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Acciones inferiores: Crear cuenta + Botón píldora magenta "Entrar ->"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onCreateAccountClick,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("login_create_account_button"),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.login_create_account),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 13.5.sp,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }

                val pillGradient = remember {
                    Brush.horizontalGradient(
                        colors = listOf(
                            LoginMagentaDeep,
                            LoginAccentMagenta,
                            Color(0xFFE8266E)
                        )
                    )
                }
                Button(
                    onClick = onEnterClick,
                    modifier = Modifier
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(pillGradient)
                        .testTag("login_enter_button"),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 26.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = stringResource(R.string.login_enter_cta),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflineLocalModeCard(
    onClick: () -> Unit
) {
    val offlineDescription = stringResource(R.string.content_desc_offline_mode)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = offlineDescription }
            .testTag("login_offline_mode_card"),
        shape = RoundedCornerShape(20.dp),
        color = LoginCardSurface,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Insignia circular/cuadrada magenta con rayo
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LoginBadgeSurface),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .border(1.5.dp, LoginAccentMagenta, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = LoginAccentMagenta,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.login_offline_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = Color.White
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(LoginBadgeSurface)
                            .border(0.75.dp, LoginAccentMagenta.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.login_offline_badge),
                            fontFamily = ZuneMonoFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 10.sp,
                            letterSpacing = 0.6.sp,
                            color = LoginAccentMagenta
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.login_offline_subtitle),
                    fontFamily = ZuneBodyFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    color = LoginMutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = LoginAccentMagenta,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Fondo superior de carátulas translúcidas fundidas directamente sobre el degradado continuo Zune.
 */
@Composable
private fun FloatingAlbumArtBackdrop(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier) {
        val width = maxWidth
        // Fila superior de carátulas inclinadas (opacidad 15%–22%)
        TranslucentAlbumTile(
            modifier = Modifier
                .size(112.dp)
                .offset(x = (-10).dp, y = (-12).dp)
                .rotate(-8f)
                .alpha(0.18f),
            style = CoverArtStyle.STAGE_SILHOUETTE
        )
        TranslucentAlbumTile(
            modifier = Modifier
                .size(126.dp)
                .offset(x = width * 0.28f, y = (-26).dp)
                .rotate(6f)
                .alpha(0.16f),
            style = CoverArtStyle.AURORA_RIBBONS
        )
        TranslucentAlbumTile(
            modifier = Modifier
                .size(122.dp)
                .offset(x = width - 104.dp, y = (-18).dp)
                .rotate(10f)
                .alpha(0.19f),
            style = CoverArtStyle.VINYL_RINGS
        )

        // Segunda fila de carátulas flotando suavemente detrás del logo Zune (sin capa de corte)
        TranslucentAlbumTile(
            modifier = Modifier
                .size(116.dp)
                .offset(x = 12.dp, y = 104.dp)
                .rotate(-9f)
                .alpha(0.17f),
            style = CoverArtStyle.TWILIGHT_HORIZON
        )
        TranslucentAlbumTile(
            modifier = Modifier
                .size(128.dp)
                .offset(x = width * 0.34f, y = 112.dp)
                .rotate(-4f)
                .alpha(0.22f),
            style = CoverArtStyle.EDITORIAL_ARCHES
        )
        TranslucentAlbumTile(
            modifier = Modifier
                .size(110.dp)
                .offset(x = width - 106.dp, y = 106.dp)
                .rotate(8f)
                .alpha(0.18f),
            style = CoverArtStyle.STAGE_SILHOUETTE
        )
    }
}

private enum class CoverArtStyle {
    STAGE_SILHOUETTE,
    AURORA_RIBBONS,
    VINYL_RINGS,
    TWILIGHT_HORIZON,
    EDITORIAL_ARCHES
}

@Composable
private fun TranslucentAlbumTile(
    modifier: Modifier,
    style: CoverArtStyle
) {
    Spacer(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .drawWithCache {
                when (style) {
                    CoverArtStyle.STAGE_SILHOUETTE -> cacheStageArtwork()
                    CoverArtStyle.AURORA_RIBBONS -> cacheAuroraArtwork()
                    CoverArtStyle.VINYL_RINGS -> cacheVinylRingsArtwork()
                    CoverArtStyle.TWILIGHT_HORIZON -> cacheTwilightArtwork()
                    CoverArtStyle.EDITORIAL_ARCHES -> cacheEditorialArchesArtwork()
                }
            }
    )
}

private fun CacheDrawScope.cacheStageArtwork(): DrawResult {
    val backgroundBrush = Brush.verticalGradient(
        listOf(Color(0xFF47253B), Color(0xFF1A0915))
    )
    val spotlightCenter = Offset(size.width * 0.5f, size.height * 0.38f)
    val spotlightRadius = (size.width * 0.55f).coerceAtLeast(1f)
    val spotlightBrush = Brush.radialGradient(
        colors = listOf(Color(0x99F7941D), Color.Transparent),
        center = spotlightCenter,
        radius = spotlightRadius
    )
    val bodyTopLeft = Offset(size.width * 0.42f, size.height * 0.38f)
    val bodySize = Size(size.width * 0.16f, size.height * 0.50f)
    val bodyCorner = CornerRadius(12f, 12f)
    val headCenter = Offset(size.width * 0.5f, size.height * 0.28f)
    val headRadius = size.width * 0.09f

    return onDrawBehind {
        drawRect(brush = backgroundBrush)
        drawCircle(
            brush = spotlightBrush,
            center = spotlightCenter,
            radius = spotlightRadius
        )
        drawRoundRect(
            color = Color(0xCC12060E),
            topLeft = bodyTopLeft,
            size = bodySize,
            cornerRadius = bodyCorner
        )
        drawCircle(
            color = Color(0xCC12060E),
            radius = headRadius,
            center = headCenter
        )
    }
}

private fun CacheDrawScope.cacheAuroraArtwork(): DrawResult {
    val backgroundBrush = Brush.linearGradient(
        listOf(Color(0xFF28102B), Color(0xFF56183D))
    )
    val ribbon = Path().apply {
        moveTo(0f, size.height * 0.8f)
        cubicTo(
            size.width * 0.3f, size.height * 0.2f,
            size.width * 0.65f, size.height * 0.9f,
            size.width, size.height * 0.15f
        )
    }
    val ribbonBrush = Brush.horizontalGradient(listOf(ZunePalette.Magenta, ZunePalette.Orange))
    val ribbonStroke = Stroke(width = size.width * 0.14f, cap = StrokeCap.Round)

    return onDrawBehind {
        drawRect(brush = backgroundBrush)
        drawPath(
            path = ribbon,
            brush = ribbonBrush,
            style = ribbonStroke
        )
    }
}

private fun CacheDrawScope.cacheVinylRingsArtwork(): DrawResult {
    val backgroundBrush = Brush.linearGradient(
        listOf(Color(0xFF6B3A4D), Color(0xFF341827))
    )
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    val outerRadius = size.minDimension * 0.38f
    val middleRadius = size.minDimension * 0.24f
    val innerRadius = size.minDimension * 0.14f
    val outerStroke = Stroke(width = 8f)
    val middleStroke = Stroke(width = 7f)

    return onDrawBehind {
        drawRect(brush = backgroundBrush)
        drawCircle(
            color = Color(0x55F7941D),
            radius = outerRadius,
            center = center,
            style = outerStroke
        )
        drawCircle(
            color = Color(0x88EC008C),
            radius = middleRadius,
            center = center,
            style = middleStroke
        )
        drawCircle(
            color = Color(0xAA2B0D1D),
            radius = innerRadius,
            center = center
        )
    }
}

private fun CacheDrawScope.cacheTwilightArtwork(): DrawResult {
    val backgroundBrush = Brush.verticalGradient(
        listOf(Color(0xFF7D536B), Color(0xFFD47B7E), Color(0xFF421C35))
    )
    val bandTopLeft = Offset(0f, size.height * 0.52f)
    val bandSize = Size(size.width, size.height * 0.08f)

    return onDrawBehind {
        drawRect(brush = backgroundBrush)
        drawRect(
            color = Color(0x55F7941D),
            topLeft = bandTopLeft,
            size = bandSize
        )
    }
}

private fun CacheDrawScope.cacheEditorialArchesArtwork(): DrawResult {
    val backgroundBrush = Brush.verticalGradient(
        listOf(Color(0xFFB38A9A), Color(0xFF6E354E))
    )
    val outerTopLeft = Offset(size.width * 0.20f, size.height * 0.26f)
    val outerSize = Size(size.width * 0.60f, size.height * 0.74f)
    val outerCorner = CornerRadius(size.width * 0.30f, size.width * 0.30f)
    val innerTopLeft = Offset(size.width * 0.34f, size.height * 0.42f)
    val innerSize = Size(size.width * 0.32f, size.height * 0.58f)
    val innerCorner = CornerRadius(size.width * 0.16f, size.width * 0.16f)

    return onDrawBehind {
        drawRect(brush = backgroundBrush)
        drawRoundRect(
            color = Color(0x66401528),
            topLeft = outerTopLeft,
            size = outerSize,
            cornerRadius = outerCorner
        )
        drawRoundRect(
            color = Color(0x55EC008C),
            topLeft = innerTopLeft,
            size = innerSize,
            cornerRadius = innerCorner
        )
    }
}

/**
 * WebView seguro restringido a dominios oficiales de Google y YouTube Music
 * que captura SAPISID, cookies de sesión, nombre, correo y avatar reales.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun GoogleYtMusicWebViewOverlay(
    initialUrl: String,
    emailHint: String = "",
    onDismiss: () -> Unit,
    onSessionCaptured: (CapturedGoogleSession) -> Unit
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentHost by remember { mutableStateOf("accounts.google.com") }
    var loadProgress by remember { mutableIntStateOf(10) }
    var isLoading by remember { mutableStateOf(true) }
    var blockedNotice by remember { mutableStateOf(false) }
    var detectedSession by remember { mutableStateOf<CapturedGoogleSession?>(null) }
    var hasAutoSubmitted by remember { mutableStateOf(false) }
    var isOverlayActive by remember { mutableStateOf(true) }
    var pendingRetryRunnable by remember { mutableStateOf<Runnable?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            isOverlayActive = false
            val webView = webViewRef
            pendingRetryRunnable?.let { runnable ->
                webView?.removeCallbacks(runnable)
            }
            pendingRetryRunnable = null
            if (webView != null) {
                runCatching {
                    webView.stopLoading()
                    webView.webChromeClient = null
                    webView.webViewClient = WebViewClient()
                    (webView.parent as? ViewGroup)?.removeView(webView)
                    webView.removeAllViews()
                    webView.destroy()
                }
            }
            webViewRef = null
        }
    }

    BackHandler {
        val webView = webViewRef
        if (webView != null && webView.canGoBack()) {
            webView.goBack()
        } else {
            onDismiss()
        }
    }

    fun inspectAndCaptureSession(view: WebView, loadedUrl: String, attempt: Int = 0) {
        if (!isOverlayActive || hasAutoSubmitted) return
        val uri = runCatching { Uri.parse(loadedUrl) }.getOrNull() ?: return
        if (!uri.scheme.equals("https", ignoreCase = true)) return
        val host = uri.host?.lowercase().orEmpty()
        if (host != "music.youtube.com") return

        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()

        // Combinamos cookies de accounts.google.com, www.youtube.com y music.youtube.com
        // dando máxima prioridad a music.youtube.com para capturar SAPISID, SID, HSID y SSID.
        val mergedCookies = YouTubeAuthCookies.mergeAndExtract(
            cookieManager.getCookie("https://accounts.google.com"),
            cookieManager.getCookie("https://www.youtube.com"),
            cookieManager.getCookie("https://music.youtube.com")
        )
        if (!mergedCookies.hasValidAuthSession) return

        // Extraer nombre, correo, avatar, visitorData y dataSyncId reales del usuario autenticado
        view.evaluateJavascript(PROFILE_EXTRACTION_JS) { rawJsonResult ->
            if (!isOverlayActive || hasAutoSubmitted) return@evaluateJavascript
            val profile = parseProfileJson(rawJsonResult, fallbackEmail = emailHint)
            val session = CapturedGoogleSession(
                sapisid = mergedCookies.sapisid,
                sid = mergedCookies.sid,
                hsid = mergedCookies.hsid,
                ssid = mergedCookies.ssid,
                rawCookies = mergedCookies.rawCookies,
                visitorData = profile.visitorData,
                dataSyncId = profile.dataSyncId,
                userName = profile.name,
                userEmail = profile.email,
                userAvatarUrl = profile.avatarUrl
            )
            detectedSession = session

            // Si aún faltan cookies secundarias o visitorData justo tras la redirección desde
            // accounts.google.com, reintentamos brevemente antes de confirmar el guardado automático.
            val needsShortHydrationWait = (!mergedCookies.hasCompleteCoreCookieSet || profile.visitorData.isBlank()) &&
                attempt < MAX_COOKIE_CAPTURE_RETRIES
            if (needsShortHydrationWait) {
                pendingRetryRunnable?.let { previous -> view.removeCallbacks(previous) }
                val retryRunnable = Runnable {
                    if (isOverlayActive && !hasAutoSubmitted) {
                        inspectAndCaptureSession(view, loadedUrl, attempt + 1)
                    }
                }
                pendingRetryRunnable = retryRunnable
                view.postDelayed(retryRunnable, COOKIE_CAPTURE_RETRY_DELAY_MS)
                return@evaluateJavascript
            }

            if (!hasAutoSubmitted) {
                hasAutoSubmitted = true
                onSessionCaptured(session)
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("login_google_webview_overlay"),
        color = Color(0xFF120B16)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Barra superior segura del WebView
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1A1020))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("webview_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.content_desc_close),
                        tint = Color.White
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.login_webview_title),
                        fontFamily = ZuneBodyFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = Color(0xFF4ADE80),
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = currentHost,
                            fontFamily = ZuneMonoFontFamily,
                            fontSize = 11.sp,
                            color = LoginMutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = { webViewRef?.reload() },
                    modifier = Modifier.testTag("webview_reload_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.content_desc_reload),
                        tint = Color.White
                    )
                }
            }

            if (isLoading && loadProgress < 100) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = ZunePalette.Magenta,
                    trackColor = Color(0xFF2B1C34)
                )
            }

            if (blockedNotice) {
                Text(
                    text = stringResource(R.string.login_webview_blocked_url),
                    fontFamily = ZuneBodyFontFamily,
                    fontSize = 12.sp,
                    color = Color(0xFFFFB2DC),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF3E1028))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            AndroidView(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                factory = { context ->
                    WebView(context).apply {
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            setSupportMultipleWindows(false)
                            // User-Agent móvil estándar compatible con Google Sign-In
                            userAgentString = settings.userAgentString
                                .replace("; wv", "")
                                .replace("Version/4.0 ", "")
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                                isLoading = newProgress < 100
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val targetUri = request?.url ?: return true
                                val allowed = isAllowedAuthUri(targetUri)
                                blockedNotice = !allowed
                                return !allowed
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                isLoading = true
                                blockedNotice = false
                                url?.let { raw ->
                                    runCatching { Uri.parse(raw).host }.getOrNull()?.let { host ->
                                        currentHost = host
                                    }
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                if (view != null && !url.isNullOrBlank()) {
                                    inspectAndCaptureSession(view, url)
                                }
                            }

                            override fun doUpdateVisitedHistory(
                                view: WebView?,
                                url: String?,
                                isReload: Boolean
                            ) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                if (view != null && !url.isNullOrBlank()) {
                                    inspectAndCaptureSession(view, url)
                                }
                            }
                        }

                        webViewRef = this
                        loadUrl(initialUrl)
                    }
                }
            )

            // Barra de confirmación manual si ya se detectó sesión válida en music.youtube.com
            detectedSession?.let { session ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF211228))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.login_webview_detected),
                        fontFamily = ZuneBodyFontFamily,
                        fontSize = 13.sp,
                        color = Color.White,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onSessionCaptured(session) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ZunePalette.Magenta,
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.login_webview_continue),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

internal fun buildGoogleSignInUrl(
    emailHint: String = "",
    forceAccountPicker: Boolean = false
): String {
    val baseUrl = if (forceAccountPicker) {
        "https://accounts.google.com/AccountChooser"
    } else {
        "https://accounts.google.com/ServiceLogin"
    }
    val builder = Uri.parse(baseUrl).buildUpon()
        .appendQueryParameter("service", "youtube")
        .appendQueryParameter("uilel", "3")
        .appendQueryParameter("passive", if (forceAccountPicker) "false" else "true")
        .appendQueryParameter("continue", "https://music.youtube.com/")
    val cleanEmail = emailHint.trim()
    if (!forceAccountPicker && cleanEmail.contains("@") && !cleanEmail.contains(" ")) {
        builder.appendQueryParameter("Email", cleanEmail)
    }
    return builder.build().toString()
}

private fun buildGoogleSignUpUrl(emailHint: String): String {
    val builder = Uri.parse("https://accounts.google.com/signup").buildUpon()
        .appendQueryParameter("service", "youtube")
        .appendQueryParameter("continue", "https://music.youtube.com/")
    val cleanEmail = emailHint.trim()
    if (cleanEmail.contains("@") && !cleanEmail.contains(" ")) {
        builder.appendQueryParameter("Email", cleanEmail)
    }
    return builder.build().toString()
}

private fun isAllowedAuthUri(uri: Uri): Boolean {
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host?.lowercase() ?: return false
    return host == "accounts.google.com" ||
        host == "accounts.youtube.com" ||
        host == "music.youtube.com" ||
        host == "myaccount.google.com" ||
        host == "consent.google.com" ||
        host == "consent.youtube.com" ||
        host == "gds.google.com" ||
        host == "www.youtube.com" ||
        host == "m.youtube.com" ||
        host.endsWith(".accounts.google.com") ||
        host.endsWith(".google.com") ||
        host.endsWith(".youtube.com")
}

private const val MAX_COOKIE_CAPTURE_RETRIES = 3
private const val COOKIE_CAPTURE_RETRY_DELAY_MS = 400L

private data class ExtractedYtProfile(
    val name: String,
    val email: String,
    val avatarUrl: String,
    val visitorData: String = "",
    val dataSyncId: String = ""
)

private fun parseProfileJson(rawJsResult: String?, fallbackEmail: String): ExtractedYtProfile {
    val fallback = ExtractedYtProfile(
        name = fallbackEmail.substringBefore("@").ifBlank { "Usuario Zune" },
        email = fallbackEmail.trim(),
        avatarUrl = "",
        visitorData = "",
        dataSyncId = ""
    )
    if (rawJsResult.isNullOrBlank() || rawJsResult == "null") return fallback
    return runCatching {
        val unquoted = if (rawJsResult.startsWith("\"") && rawJsResult.endsWith("\"")) {
            JSONObject("{\"v\":$rawJsResult}").getString("v")
        } else {
            rawJsResult
        }
        val json = JSONObject(unquoted)
        val rawName = json.optString("name", "").trim()
        val rawEmail = json.optString("email", "").trim().ifBlank { fallbackEmail.trim() }
        val rawAvatar = json.optString("avatarUrl", "").trim()
            .takeIf { it.startsWith("https://") }
            .orEmpty()
        val rawVisitorData = json.optString("visitorData", "").trim()
        val rawDataSyncId = json.optString("dataSyncId", "").trim()
        ExtractedYtProfile(
            name = rawName.ifBlank { rawEmail.substringBefore("@").ifBlank { "Usuario Zune" } },
            email = rawEmail,
            avatarUrl = rawAvatar,
            visitorData = rawVisitorData,
            dataSyncId = rawDataSyncId
        )
    }.getOrDefault(fallback)
}

private const val PROFILE_EXTRACTION_JS = """
(function() {
  try {
    var ytcfgObj = window.ytcfg || {};
    var cfg = ytcfgObj.data_ ? ytcfgObj.data_ : {};
    var readCfg = function(key) {
      if (cfg && cfg[key]) return String(cfg[key]);
      if (typeof ytcfgObj.get === 'function') {
        var val = ytcfgObj.get(key);
        if (val) return String(val);
      }
      return '';
    };
    var name = readCfg('ACCOUNT_NAME');
    var email = readCfg('USER_EMAIL');
    var visitorData = readCfg('VISITOR_DATA');
    var dataSyncId = readCfg('DATASYNC_ID');
    var avatar = '';
    var img = document.querySelector('ytmusic-settings-button img#img, button#avatar-btn img, img.yt-img-shadow');
    if (img && img.src && img.src.indexOf('https://') === 0) {
      avatar = img.src;
    }
    if (!name) {
      var btn = document.querySelector('ytmusic-settings-button button[aria-label], button#avatar-btn[aria-label]');
      if (btn && btn.getAttribute('aria-label')) {
        name = btn.getAttribute('aria-label');
      }
    }
    return JSON.stringify({
      name: name,
      email: email,
      avatarUrl: avatar,
      visitorData: visitorData,
      dataSyncId: dataSyncId
    });
  } catch (e) {
    return JSON.stringify({ name: '', email: '', avatarUrl: '', visitorData: '', dataSyncId: '' });
  }
})();
"""

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun LoginScreenPreview() {
    ZuneTheme {
        LoginScreen(
            onGoogleSessionCaptured = {},
            onEnterOfflineMode = {}
        )
    }
}
