package com.example.ui.debug

import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Immutable
data class ZuneMiniSwipeDebugState(
    val swipeUpEnabled: Boolean = true,
    val overlayVisible: Boolean = false,
    val sessionId: Int = 0,
    val eventCounter: Int = 0,
    val lines: List<String> = emptyList()
)

/**
 * Registro temporal en memoria para diagnosticar en dispositivo físico el gesto vertical
 * de `FloatingZuneMiniPlayer` sin consola ADB.
 */
object ZuneMiniSwipeDebug {
    private const val TAG = "ZuneMiniSwipe"
    private const val MAX_LINES = 30
    private val startElapsedMs = SystemClock.elapsedRealtime()

    private val _state = MutableStateFlow(ZuneMiniSwipeDebugState())
    val state: StateFlow<ZuneMiniSwipeDebugState> = _state.asStateFlow()

    fun log(msg: String) {
        Log.d(TAG, msg)
        val elapsedSec = (SystemClock.elapsedRealtime() - startElapsedMs) / 1000.0
        val timestamp = String.format(Locale.US, "%.3f", elapsedSec)
        _state.update { current ->
            val nextCounter = current.eventCounter + 1
            val formatted = "#$nextCounter [$timestamp] $msg"
            current.copy(
                eventCounter = nextCounter,
                lines = (current.lines + formatted).takeLast(MAX_LINES)
            )
        }
    }

    fun updateFlags(
        swipeUpEnabled: Boolean? = null,
        overlayVisible: Boolean? = null,
        sessionId: Int? = null
    ) {
        _state.update { current ->
            val nextSwipe = swipeUpEnabled ?: current.swipeUpEnabled
            val nextVisible = overlayVisible ?: current.overlayVisible
            val nextSession = sessionId ?: current.sessionId
            if (
                nextSwipe == current.swipeUpEnabled &&
                nextVisible == current.overlayVisible &&
                nextSession == current.sessionId
            ) {
                current
            } else {
                current.copy(
                    swipeUpEnabled = nextSwipe,
                    overlayVisible = nextVisible,
                    sessionId = nextSession
                )
            }
        }
    }

    fun clear() {
        _state.update { current ->
            current.copy(lines = emptyList())
        }
    }

    fun exportText(): String {
        val snapshot = _state.value
        val header = "ZuneMiniSwipe en=${snapshot.swipeUpEnabled} vis=${snapshot.overlayVisible} ses=${snapshot.sessionId} total=${snapshot.eventCounter}"
        return if (snapshot.lines.isEmpty()) {
            header
        } else {
            buildString {
                appendLine(header)
                snapshot.lines.forEach { appendLine(it) }
            }.trimEnd()
        }
    }
}

/**
 * HUD flotante temporal compacto en la franja superior.
 * Únicamente este composable colecta [ZuneMiniSwipeDebug.state] para no provocar
 * recomposiciones en `HomeScreen`, `FloatingZuneMiniPlayer` ni `NowPlayingScreen`.
 */
@Suppress("DEPRECATION")
@Composable
fun ZuneMiniSwipeDebugHud(
    modifier: Modifier = Modifier
) {
    val debugState by ZuneMiniSwipeDebug.state.collectAsStateWithLifecycle()
    val clipboardManager = LocalClipboardManager.current
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1_200L)
            copiedFeedback = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.82f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "en=${debugState.swipeUpEnabled} vis=${debugState.overlayVisible} ses=${debugState.sessionId}",
                color = Color(0xFF80D8FF),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (copiedFeedback) "Copiado" else "Copiar",
                    color = if (copiedFeedback) Color(0xFF69F0AE) else Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable {
                            clipboardManager.setText(AnnotatedString(ZuneMiniSwipeDebug.exportText()))
                            copiedFeedback = true
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
                Text(
                    text = "Limpiar",
                    color = Color(0xFFFFD54F),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable { ZuneMiniSwipeDebug.clear() }
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }

        val visibleLines = debugState.lines.takeLast(8)
        if (visibleLines.isEmpty()) {
            Text(
                text = "(sin eventos ZuneMiniSwipe)",
                color = Color(0xFFB0B0B0),
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1
            )
        } else {
            visibleLines.forEach { line ->
                val lineColor = when {
                    "TRIGGER " in line -> Color(0xFF69F0AE)
                    "LOST_OR_CANCEL " in line -> Color(0xFFFF6E6E)
                    "UP_MISS " in line || "SKIP_DOWN " in line -> Color(0xFFFFD54F)
                    "CALLBACK_OPEN " in line || "OVERLAY " in line -> Color(0xFF80D8FF)
                    else -> Color(0xFFEAEAEA)
                }
                Text(
                    text = line,
                    color = lineColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
