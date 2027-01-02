package com.example.ui.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.example.R
import com.example.domain.model.Track
import com.example.ui.theme.ZuneThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Motor de extracción cromática y renderizado real a PNG 9:16 (1080×1920) para las tarjetas
 * visuales de **Compartir** en Zune Music (formato historias/estados), exportando vía
 * [FileProvider] (`cacheDir/shared_cards`).
 */
internal object ZuneShareCardRenderer {

    private const val SHARED_CARDS_DIR = "shared_cards"
    private const val CARD_WIDTH_PX = 1080
    private const val CARD_HEIGHT_PX = 1920
    private const val COLLAGE_BLUR_WIDTH = 270
    private const val COLLAGE_BLUR_HEIGHT = 480

    private const val ZUNE_MAGENTA = 0xFFEC008C.toInt()
    private const val ZUNE_ORANGE = 0xFFF7941D.toInt()

    private data class ShareThemeColors(
        val backdropBase: Int,
        val collageOverlay: Int,
        val vignetteEdge: Int,
        val cardFill: Int,
        val cardBorder: Int,
        val cardShadowAlpha: Int,
        val primaryText: Int,
        val secondaryText: Int,
        val subtleText: Int,
        val headerInk: Int,
        val badgeFill: Int,
        val badgeIcon: Int,
        val trackInactive: Int,
        val trackActive: Int,
        val thumbColor: Int,
        val controlColor: Int,
        val isLight: Boolean
    )

    private fun colorsForTheme(themeMode: ZuneThemeMode): ShareThemeColors = when (themeMode) {
        ZuneThemeMode.LIGHT -> ShareThemeColors(
            backdropBase = 0xFFF4F4F7.toInt(),
            collageOverlay = 0xCCF5F5F8.toInt(),
            vignetteEdge = 0x66FFFFFF,
            cardFill = 0xFFFFFFFF.toInt(),
            cardBorder = 0x18000000,
            cardShadowAlpha = 36,
            primaryText = 0xFF121212.toInt(),
            secondaryText = 0xFF5A5A5A.toInt(),
            subtleText = 0xFF5A5A5A.toInt(),
            headerInk = 0xFF121212.toInt(),
            badgeFill = 0x12000000,
            badgeIcon = 0xFF121212.toInt(),
            trackInactive = 0x24000000,
            trackActive = 0xFF121212.toInt(),
            thumbColor = 0xFF121212.toInt(),
            controlColor = 0xFF121212.toInt(),
            isLight = true
        )
        ZuneThemeMode.SLATE -> ShareThemeColors(
            backdropBase = 0xFF141518.toInt(),
            collageOverlay = 0xBD15161A.toInt(),
            vignetteEdge = 0xA80B0C0E.toInt(),
            cardFill = 0xFF222428.toInt(),
            cardBorder = 0x1EFFFFFF,
            cardShadowAlpha = 110,
            primaryText = Color.WHITE,
            secondaryText = 0xB8F2F2F7.toInt(),
            subtleText = 0x9CF2F2F7.toInt(),
            headerInk = 0xECFFFFFF.toInt(),
            badgeFill = 0x24FFFFFF,
            badgeIcon = 0xF2FFFFFF.toInt(),
            trackInactive = 0x3DFFFFFF,
            trackActive = 0xFFFFFFFF.toInt(),
            thumbColor = 0xFFFFFFFF.toInt(),
            controlColor = 0xFFFFFFFF.toInt(),
            isLight = false
        )
        ZuneThemeMode.AMOLED -> ShareThemeColors(
            backdropBase = 0xFF000000.toInt(),
            collageOverlay = 0xD6000000.toInt(),
            vignetteEdge = 0xD0000000.toInt(),
            cardFill = 0xFF09090B.toInt(),
            cardBorder = 0x2EFFFFFF,
            cardShadowAlpha = 140,
            primaryText = Color.WHITE,
            secondaryText = 0xB3FFFFFF.toInt(),
            subtleText = 0x94FFFFFF.toInt(),
            headerInk = 0xF0FFFFFF.toInt(),
            badgeFill = 0x20FFFFFF,
            badgeIcon = 0xF5FFFFFF.toInt(),
            trackInactive = 0x33FFFFFF,
            trackActive = 0xFFFFFFFF.toInt(),
            thumbColor = 0xFFFFFFFF.toInt(),
            controlColor = 0xFFFFFFFF.toInt(),
            isLight = false
        )
    }

    /**
     * Carga la carátula de [track] mediante Coil 3 respetando estrictamente la separación
     * Online/Offline (`allowNetwork = false` deshabilita completamente la red para pistas locales)
     * y extrae una paleta armónica de colores dominantes directamente del [Bitmap].
     */
    suspend fun loadArtworkAndPalette(
        context: Context,
        track: Track,
        allowNetwork: Boolean
    ): Pair<Bitmap?, ShareCardPalette> = withContext(Dispatchers.IO) {
        val uri = track.artworkUri?.trim()?.takeIf { it.isNotBlank() }
        val bitmap = if (uri != null) {
            loadBitmapFromUri(context = context, uri = uri, sizePx = 768, allowNetwork = allowNetwork)
        } else {
            null
        }

        val palette = if (bitmap != null) {
            withContext(Dispatchers.Default) { extractPaletteFromBitmap(bitmap) }
        } else {
            fallbackPaletteForTrack(track)
        }
        bitmap to palette
    }

    /**
     * Carga miniaturas compactas de la biblioteca/historial para armar el collage diagonal difuminado
     * de fondo sin aumentar el uso de memoria.
     */
    suspend fun loadCollageArtworks(
        context: Context,
        artworkUris: List<String>,
        allowNetwork: Boolean,
        maxCount: Int = 9
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val uniqueUris = artworkUris
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(maxCount)
        buildList(uniqueUris.size) {
            for (uri in uniqueUris) {
                val isRemote = uri.startsWith("http://") || uri.startsWith("https://")
                if (isRemote && !allowNetwork) continue
                val bmp = loadBitmapFromUri(
                    context = context,
                    uri = uri,
                    sizePx = 220,
                    allowNetwork = allowNetwork
                )
                if (bmp != null && !bmp.isRecycled) {
                    add(bmp)
                }
            }
        }
    }

    private suspend fun loadBitmapFromUri(
        context: Context,
        uri: String,
        sizePx: Int,
        allowNetwork: Boolean
    ): Bitmap? = runCatching {
        val request = ImageRequest.Builder(context)
            .data(uri)
            .size(sizePx, sizePx)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(if (allowNetwork) CachePolicy.ENABLED else CachePolicy.DISABLED)
            .build()
        val result = SingletonImageLoader.get(context).execute(request)
        result.image?.toBitmap()
    }.getOrNull()

    /**
     * Renderiza la tarjeta 9:16 en alta resolución (1080×1920) a un archivo PNG real dentro de
     * `cacheDir/shared_cards` y devuelve su `content://` [Uri] mediante [FileProvider].
     */
    suspend fun renderShareCardToPngUri(
        context: Context,
        track: Track,
        artworkBitmap: Bitmap?,
        collageBitmaps: List<Bitmap>,
        themeMode: ZuneThemeMode,
        positionMs: Long,
        durationMs: Long,
        palette: ShareCardPalette,
        lyricLines: List<String>
    ): Result<Uri> = withContext(Dispatchers.Default) {
        runCatching {
            val bitmap = Bitmap.createBitmap(
                CARD_WIDTH_PX,
                CARD_HEIGHT_PX,
                Bitmap.Config.ARGB_8888
            )
            try {
                val canvas = Canvas(bitmap)
                val theme = colorsForTheme(themeMode)

                drawDiagonalCollageBackdrop(
                    canvas = canvas,
                    currentArtwork = artworkBitmap,
                    collageBitmaps = collageBitmaps,
                    theme = theme,
                    palette = palette
                )

                drawTopBrandHeader(
                    canvas = canvas,
                    color = theme.headerInk
                )

                if (lyricLines.isNotEmpty()) {
                    drawLyricsCardContent(
                        canvas = canvas,
                        track = track,
                        artworkBitmap = artworkBitmap,
                        lyricLines = lyricLines,
                        theme = theme
                    )
                } else {
                    drawMediaWidgetCardContent(
                        canvas = canvas,
                        track = track,
                        artworkBitmap = artworkBitmap,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        theme = theme
                    )
                }

                withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, SHARED_CARDS_DIR).apply { mkdirs() }
                    pruneOldSharedCards(dir)
                    val safeSlug = track.id
                        .replace(Regex("[^A-Za-z0-9_-]"), "_")
                        .take(24)
                        .ifBlank { "track" }
                    val file = File(dir, "zune_share_${safeSlug}_${System.currentTimeMillis()}.png")
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        out.flush()
                    }
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    /**
     * Lanza el selector nativo de Android con `Intent.ACTION_SEND` y `EXTRA_STREAM` (`image/png`)
     * + `FLAG_GRANT_READ_URI_PERMISSION`, garantizando reconocimiento directo como imagen en
     * WhatsApp, Instagram Stories, Telegram y demás apps sociales.
     */
    fun launchShareImageIntent(
        context: Context,
        pngUri: Uri,
        track: Track
    ) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, pngUri)
            putExtra(Intent.EXTRA_SUBJECT, "${track.title} — ${track.artist}")
            clipData = ClipData.newRawUri(track.title.ifBlank { "Zune Music" }, pngUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(
            sendIntent,
            context.getString(R.string.track_options_share_chooser)
        ).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }

    /**
     * Dibuja un collage diagonal de carátulas (incluyendo la canción actual y otras de la biblioteca
     * o historial), difuminado a 1/4 de resolución con desenfoque suave y velado según el tema activo.
     */
    private fun drawDiagonalCollageBackdrop(
        canvas: Canvas,
        currentArtwork: Bitmap?,
        collageBitmaps: List<Bitmap>,
        theme: ShareThemeColors,
        palette: ShareCardPalette
    ) {
        val w = CARD_WIDTH_PX.toFloat()
        val h = CARD_HEIGHT_PX.toFloat()
        canvas.drawColor(theme.backdropBase)

        val validArtworks = buildList {
            if (currentArtwork != null && !currentArtwork.isRecycled) add(currentArtwork)
            collageBitmaps.forEach { bmp ->
                if (!bmp.isRecycled && bmp !== currentArtwork) add(bmp)
            }
        }

        val lowRes = Bitmap.createBitmap(
            COLLAGE_BLUR_WIDTH,
            COLLAGE_BLUR_HEIGHT,
            Bitmap.Config.ARGB_8888
        )
        try {
            val lc = Canvas(lowRes)
            lc.drawColor(theme.backdropBase)

            val bw = COLLAGE_BLUR_WIDTH.toFloat()
            val bh = COLLAGE_BLUR_HEIGHT.toFloat()
            val tileSize = 96f
            val gap = 10f
            val step = tileSize + gap
            val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val fallbackTilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val tileRect = RectF()
            val tilePath = Path()

            lc.save()
            lc.rotate(-26f, bw / 2f, bh / 2f)

            val cols = 6
            val rows = 8
            val startX = bw / 2f - (cols * step) / 2f
            val startY = bh / 2f - (rows * step) / 2f

            var tileIdx = 0
            for (r in 0 until rows) {
                val rowOffset = if (r % 2 == 1) step * 0.42f else 0f
                for (c in 0 until cols) {
                    val left = startX + c * step + rowOffset
                    val top = startY + r * step
                    tileRect.set(left, top, left + tileSize, top + tileSize)
                    tilePath.reset()
                    tilePath.addRoundRect(tileRect, 10f, 10f, Path.Direction.CW)

                    lc.save()
                    lc.clipPath(tilePath)
                    if (validArtworks.isNotEmpty()) {
                        val art = validArtworks[tileIdx % validArtworks.size]
                        val srcRect = centerCropSrcRect(
                            srcWidth = art.width,
                            srcHeight = art.height,
                            dstWidth = tileRect.width(),
                            dstHeight = tileRect.height()
                        )
                        lc.drawBitmap(art, srcRect, tileRect, tilePaint)
                        // Sutil uniformidad monocroma-tonal para un collage elegante tipo estudio
                        fallbackTilePaint.shader = null
                        fallbackTilePaint.color = if (theme.isLight) 0x38FFFFFF else 0x55121215
                        lc.drawRect(tileRect, fallbackTilePaint)
                    } else {
                        val baseTone = when (tileIdx % 4) {
                            0 -> palette.dominantArgb
                            1 -> palette.secondaryArgb
                            2 -> ColorUtils.blendARGB(palette.dominantArgb, 0xFF282A30.toInt(), 0.55f)
                            else -> ColorUtils.blendARGB(palette.secondaryArgb, 0xFF1A1B20.toInt(), 0.65f)
                        }
                        val toned = if (theme.isLight) {
                            ColorUtils.blendARGB(baseTone, 0xFFDADCE2.toInt(), 0.55f)
                        } else {
                            ColorUtils.blendARGB(baseTone, 0xFF0E0F12.toInt(), 0.45f)
                        }
                        fallbackTilePaint.shader = LinearGradient(
                            tileRect.left,
                            tileRect.top,
                            tileRect.right,
                            tileRect.bottom,
                            toned,
                            ColorUtils.blendARGB(toned, if (theme.isLight) Color.WHITE else Color.BLACK, 0.35f),
                            Shader.TileMode.CLAMP
                        )
                        lc.drawRect(tileRect, fallbackTilePaint)
                    }
                    lc.restore()
                    tileIdx++
                }
            }
            lc.restore()

            // Desenfoque suave de 2 pasadas sobre el bitmap de baja resolución
            fastBoxBlur(lowRes, radius = 5)
            fastBoxBlur(lowRes, radius = 4)

            val dstRect = RectF(0f, 0f, w, h)
            val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(lowRes, null, dstRect, drawPaint)
        } finally {
            lowRes.recycle()
        }

        // Velo de contraste adaptado al tema activo (Claro / Oscuro / Negro AMOLED)
        val veilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.collageOverlay
        }
        canvas.drawRect(0f, 0f, w, h, veilPaint)

        // Viñeta vertical y radial sutil para que el reproductor central resalte con nitidez
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.5f,
                h * 0.5f,
                h * 0.62f,
                intArrayOf(Color.TRANSPARENT, theme.vignetteEdge),
                floatArrayOf(0.32f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, vignettePaint)
    }

    /**
     * Desenfoque horizontal + vertical O(W×H) sin dependencias nativas (seguro en API 24–37+).
     */
    private fun fastBoxBlur(bitmap: Bitmap, radius: Int) {
        if (radius < 1) return
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val div = radius * 2 + 1

        // Pasada horizontal
        for (y in 0 until h) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            val rowOffset = y * w
            for (i in -radius..radius) {
                val p = pixels[rowOffset + i.coerceIn(0, w - 1)]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (x in 0 until w) {
                temp[rowOffset + x] = (0xFF shl 24) or
                    ((rSum / div) shl 16) or
                    ((gSum / div) shl 8) or
                    (bSum / div)
                val outP = pixels[rowOffset + (x - radius).coerceIn(0, w - 1)]
                val inP = pixels[rowOffset + (x + radius + 1).coerceIn(0, w - 1)]
                rSum += ((inP shr 16) and 0xFF) - ((outP shr 16) and 0xFF)
                gSum += ((inP shr 8) and 0xFF) - ((outP shr 8) and 0xFF)
                bSum += (inP and 0xFF) - (outP and 0xFF)
            }
        }

        // Pasada vertical
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val p = temp[i.coerceIn(0, h - 1) * w + x]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (y in 0 until h) {
                pixels[y * w + x] = (0xFF shl 24) or
                    ((rSum / div) shl 16) or
                    ((gSum / div) shl 8) or
                    (bSum / div)
                val outP = temp[(y - radius).coerceIn(0, h - 1) * w + x]
                val inP = temp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                rSum += ((inP shr 16) and 0xFF) - ((outP shr 16) and 0xFF)
                gSum += ((inP shr 8) and 0xFF) - ((outP shr 8) and 0xFF)
                bSum += (inP and 0xFF) - (outP and 0xFF)
            }
        }

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Encabezado centrado superior: logotipo geométrico oficial Zune + "ZUNE MUSIC".
     */
    private fun drawTopBrandHeader(
        canvas: Canvas,
        color: Int
    ) {
        val w = CARD_WIDTH_PX.toFloat()
        val centerY = 128f
        val logoSize = 48f
        val gap = 16f
        val label = "ZUNE MUSIC"

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 35f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val textWidth = textPaint.measureText(label)
        val groupWidth = logoSize + gap + textWidth
        val startX = (w - groupWidth) / 2f

        drawZuneLogoMark(
            canvas = canvas,
            originX = startX,
            originY = centerY - logoSize / 2f,
            size = logoSize,
            color = color
        )

        val baseline = centerY - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, startX + logoSize + gap, baseline, textPaint)
    }

    private fun drawZuneLogoMark(
        canvas: Canvas,
        originX: Float,
        originY: Float,
        size: Float,
        color: Int
    ) {
        fun px(nx: Float): Float = originX + size * nx
        fun py(ny: Float): Float = originY + size * ny

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (size * 0.074f).coerceAtLeast(2.2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }

        val primaryRibbon = Path().apply {
            moveTo(px(0.17f), py(0.285f))
            lineTo(px(0.50f), py(0.085f))
            lineTo(px(0.83f), py(0.285f))
            lineTo(px(0.50f), py(0.915f))
            lineTo(px(0.83f), py(0.715f))
            lineTo(px(0.17f), py(0.285f))
        }
        val secondaryRibbon = Path().apply {
            moveTo(px(0.83f), py(0.285f))
            lineTo(px(0.17f), py(0.715f))
            lineTo(px(0.50f), py(0.085f))
            lineTo(px(0.50f), py(0.915f))
            lineTo(px(0.17f), py(0.715f))
        }
        canvas.drawPath(primaryRibbon, paint)
        canvas.drawPath(secondaryRibbon, paint)
    }

    /**
     * Tarjeta central estilo widget multimedia (9:16 historias):
     * carátula redondeada, título y artista reales, icono decorativo de salida de audio,
     * barra de progreso con tiempos actual/restante, controles (anterior, pausa, siguiente)
     * y barra inferior de volumen con iconos laterales.
     */
    private fun drawMediaWidgetCardContent(
        canvas: Canvas,
        track: Track,
        artworkBitmap: Bitmap?,
        positionMs: Long,
        durationMs: Long,
        theme: ShareThemeColors
    ) {
        val w = CARD_WIDTH_PX.toFloat()
        val cardWidth = 736f
        val cardHeight = 1148f
        val cardLeft = (w - cardWidth) / 2f
        val cardTop = 386f
        val cardRect = RectF(cardLeft, cardTop, cardLeft + cardWidth, cardTop + cardHeight)
        val cardRadius = 52f

        // Sombra suave multicapa debajo de la tarjeta (segura en hardware y software Canvas)
        drawSoftCardShadow(canvas, cardRect, cardRadius, theme.cardShadowAlpha)

        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.cardFill
        }
        val cardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = theme.cardBorder
        }
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, cardFill)
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, cardBorder)

        // Carátula cuadrada / ligeramente vertical con esquinas redondeadas
        val innerPad = 40f
        val artWidth = cardWidth - innerPad * 2f
        val artHeight = 668f
        val artLeft = cardLeft + innerPad
        val artTop = cardTop + innerPad
        val artRect = RectF(artLeft, artTop, artLeft + artWidth, artTop + artHeight)
        drawRoundedArtwork(
            canvas = canvas,
            rect = artRect,
            radius = 38f,
            artworkBitmap = artworkBitmap,
            trackId = track.id
        )

        // Metadatos reales (alineados a la izquierda) + icono de salida de audio (derecha)
        val badgeDiameter = 86f
        val badgeCx = artRect.right - badgeDiameter / 2f
        val metaTop = artRect.bottom + 42f
        val metaMaxWidth = (artWidth - badgeDiameter - 24f).toInt().coerceAtLeast(180)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.primaryText
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.015f
        }
        val titleLayout = buildStaticLayout(
            text = track.title.ifBlank { "Sin título" },
            paint = titlePaint,
            width = metaMaxWidth,
            maxLines = 1
        )
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.secondaryText
            textSize = 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val artistLayout = buildStaticLayout(
            text = track.artist.ifBlank { "Artista desconocido" },
            paint = artistPaint,
            width = metaMaxWidth,
            maxLines = 1
        )

        val totalMetaHeight = titleLayout.height + 8f + artistLayout.height
        canvas.save()
        canvas.translate(artLeft, metaTop)
        titleLayout.draw(canvas)
        canvas.restore()

        canvas.save()
        canvas.translate(artLeft, metaTop + titleLayout.height + 8f)
        artistLayout.draw(canvas)
        canvas.restore()

        val badgeCy = metaTop + totalMetaHeight / 2f
        drawAudioOutputBadge(
            canvas = canvas,
            cx = badgeCx,
            cy = badgeCy,
            diameter = badgeDiameter,
            fillColor = theme.badgeFill,
            iconColor = theme.badgeIcon
        )

        // Barra de progreso + tiempos (actual / restante negativo)
        val progressBarY = metaTop + totalMetaHeight + 48f
        val safeDuration = durationMs.coerceAtLeast(0L)
        val clampedPos = if (safeDuration > 0L) positionMs.coerceIn(0L, safeDuration) else 0L
        val remainingMs = if (safeDuration > 0L) (safeDuration - clampedPos).coerceAtLeast(0L) else 0L
        val progressFraction = if (safeDuration > 0L) {
            (clampedPos.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        drawProgressTrack(
            canvas = canvas,
            left = artLeft,
            right = artRect.right,
            centerY = progressBarY,
            height = 9f,
            thumbRadius = 13f,
            fraction = progressFraction,
            inactiveColor = theme.trackInactive,
            activeColor = theme.trackActive,
            thumbColor = theme.thumbColor
        )

        val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.subtleText
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val timeY = progressBarY + 42f
        timePaint.textAlign = Paint.Align.LEFT
        canvas.drawText(formatClockTime(clampedPos), artLeft, timeY, timePaint)
        timePaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("-${formatClockTime(remainingMs)}", artRect.right, timeY, timePaint)

        // Botones decorativos: Anterior (<<), Pausa (||), Siguiente (>>)
        val controlsY = timeY + 94f
        val controlsCenterX = cardRect.centerX()
        val controlSpacing = 148f
        drawSkipIcon(
            canvas = canvas,
            cx = controlsCenterX - controlSpacing,
            cy = controlsY,
            isNext = false,
            color = theme.controlColor
        )
        drawPauseIcon(
            canvas = canvas,
            cx = controlsCenterX,
            cy = controlsY,
            color = theme.controlColor
        )
        drawSkipIcon(
            canvas = canvas,
            cx = controlsCenterX + controlSpacing,
            cy = controlsY,
            isNext = true,
            color = theme.controlColor
        )

        // Barra inferior decorativa de volumen con iconos a los lados
        val volumeY = controlsY + 98f
        val volumeIconColor = theme.subtleText
        drawSpeakerIcon(
            canvas = canvas,
            cx = artLeft + 18f,
            cy = volumeY,
            withWaves = false,
            color = volumeIconColor
        )
        drawSpeakerIcon(
            canvas = canvas,
            cx = artRect.right - 22f,
            cy = volumeY,
            withWaves = true,
            color = volumeIconColor
        )
        drawProgressTrack(
            canvas = canvas,
            left = artLeft + 62f,
            right = artRect.right - 66f,
            centerY = volumeY,
            height = 10f,
            thumbRadius = 14f,
            fraction = 0.72f,
            inactiveColor = theme.trackInactive,
            activeColor = theme.trackActive,
            thumbColor = theme.thumbColor
        )
    }

    private fun drawLyricsCardContent(
        canvas: Canvas,
        track: Track,
        artworkBitmap: Bitmap?,
        lyricLines: List<String>,
        theme: ShareThemeColors
    ) {
        val w = CARD_WIDTH_PX.toFloat()
        val cardWidth = 784f
        val cardHeight = 1190f
        val cardLeft = (w - cardWidth) / 2f
        val cardTop = 365f
        val cardRect = RectF(cardLeft, cardTop, cardLeft + cardWidth, cardTop + cardHeight)
        val cardRadius = 52f

        drawSoftCardShadow(canvas, cardRect, cardRadius, theme.cardShadowAlpha)
        canvas.drawRoundRect(
            cardRect,
            cardRadius,
            cardRadius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.cardFill }
        )
        canvas.drawRoundRect(
            cardRect,
            cardRadius,
            cardRadius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = theme.cardBorder
            }
        )

        val innerLeft = cardLeft + 52f
        val innerRight = cardRect.right - 52f
        val headerTop = cardTop + 52f
        val thumbSize = 124f
        val thumbRect = RectF(innerLeft, headerTop, innerLeft + thumbSize, headerTop + thumbSize)
        drawRoundedArtwork(
            canvas = canvas,
            rect = thumbRect,
            radius = 22f,
            artworkBitmap = artworkBitmap,
            trackId = track.id
        )

        val metaLeft = thumbRect.right + 28f
        val metaWidth = (innerRight - metaLeft).toInt().coerceAtLeast(100)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.primaryText
            textSize = 38f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val titleLayout = buildStaticLayout(
            text = track.title.ifBlank { "Sin título" },
            paint = titlePaint,
            width = metaWidth,
            maxLines = 2
        )
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.secondaryText
            textSize = 28f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val artistLayout = buildStaticLayout(
            text = track.artist.ifBlank { "Artista desconocido" },
            paint = artistPaint,
            width = metaWidth,
            maxLines = 1
        )
        val totalMetaHeight = titleLayout.height + 8f + artistLayout.height
        val metaStartY = thumbRect.centerY() - totalMetaHeight / 2f
        canvas.save()
        canvas.translate(metaLeft, metaStartY)
        titleLayout.draw(canvas)
        canvas.restore()
        canvas.save()
        canvas.translate(metaLeft, metaStartY + titleLayout.height + 8f)
        artistLayout.draw(canvas)
        canvas.restore()

        val dividerY = thumbRect.bottom + 42f
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                innerLeft, dividerY, innerRight, dividerY,
                intArrayOf(ZUNE_MAGENTA, ZUNE_ORANGE, Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            strokeWidth = 4.5f
        }
        canvas.drawLine(innerLeft, dividerY, innerRight, dividerY, dividerPaint)

        val lyricsWidth = (innerRight - innerLeft).toInt().coerceAtLeast(200)
        val combinedLength = lyricLines.sumOf { it.length }
        val lyricFontSize = when {
            combinedLength > 200 || lyricLines.size >= 4 -> 46f
            combinedLength > 120 || lyricLines.size == 3 -> 54f
            else -> 60f
        }
        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.primaryText
            textSize = lyricFontSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.015f
        }
        val layouts = lyricLines.take(ShareSheetUiState.MAX_SELECTED_LYRIC_LINES).map { line ->
            buildStaticLayout(
                text = line,
                paint = lyricPaint,
                width = lyricsWidth,
                maxLines = 3
            )
        }
        val lineGap = 32f
        val totalLyricsHeight = layouts.sumOf { it.height } +
            lineGap * (layouts.size - 1).coerceAtLeast(0)
        val availableTop = dividerY + 42f
        val availableBottom = cardRect.bottom - 58f
        var cursorY = availableTop + ((availableBottom - availableTop) - totalLyricsHeight).coerceAtLeast(0f) / 2f

        layouts.forEach { layout ->
            if (cursorY + layout.height <= availableBottom + 24f) {
                canvas.save()
                canvas.translate(innerLeft, cursorY)
                layout.draw(canvas)
                canvas.restore()
                cursorY += layout.height + lineGap
            }
        }
    }

    private fun drawSoftCardShadow(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        maxAlpha: Int
    ) {
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val layers = 8
        for (i in layers downTo 1) {
            val spread = i * 6.5f
            val yOffset = i * 4.5f
            val alpha = (maxAlpha * (1f - i.toFloat() / (layers + 2f)) * 0.24f).roundToInt()
                .coerceIn(0, 255)
            shadowPaint.color = Color.argb(alpha, 0, 0, 0)
            val expanded = RectF(
                rect.left - spread,
                rect.top - spread * 0.45f + yOffset,
                rect.right + spread,
                rect.bottom + spread * 0.85f + yOffset
            )
            canvas.drawRoundRect(expanded, radius + spread * 0.55f, radius + spread * 0.55f, shadowPaint)
        }
    }

    private fun drawAudioOutputBadge(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        diameter: Float,
        fillColor: Int,
        iconColor: Int
    ) {
        canvas.drawCircle(cx, cy, diameter / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor })

        val iconW = diameter * 0.46f
        val iconH = diameter * 0.38f
        val left = cx - iconW / 2f
        val top = cy - iconH / 2f - 2f
        val screenRect = RectF(left, top, left + iconW, top + iconH)

        // Cuerpo de pantalla/dispositivo redondeado con muesca triangular inferior estilo salida de audio
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = iconColor
            style = Paint.Style.FILL
        }
        val bodyPath = Path().apply {
            addRoundRect(screenRect, 7f, 7f, Path.Direction.CW)
        }
        val notch = Path().apply {
            moveTo(cx - iconW * 0.28f, screenRect.bottom + 5f)
            lineTo(cx + iconW * 0.28f, screenRect.bottom + 5f)
            lineTo(cx, screenRect.bottom - iconH * 0.32f)
            close()
        }
        canvas.drawPath(bodyPath, bodyPaint)
        // Recorta la muesca con el color de fondo de la insignia mediante un pequeño borde interior
        val cutoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeJoin = Paint.Join.ROUND
        }
        val innerTri = Path().apply {
            moveTo(cx - iconW * 0.27f, screenRect.bottom + 4f)
            lineTo(cx + iconW * 0.27f, screenRect.bottom + 4f)
            lineTo(cx, screenRect.bottom - iconH * 0.34f)
            close()
        }
        canvas.drawPath(innerTri, cutoutPaint)
        canvas.drawPath(notch, bodyPaint)
    }

    private fun drawProgressTrack(
        canvas: Canvas,
        left: Float,
        right: Float,
        centerY: Float,
        height: Float,
        thumbRadius: Float,
        fraction: Float,
        inactiveColor: Int,
        activeColor: Int,
        thumbColor: Int
    ) {
        val clamped = fraction.coerceIn(0f, 1f)
        val radius = height / 2f
        val bgRect = RectF(left, centerY - radius, right, centerY + radius)
        canvas.drawRoundRect(
            bgRect,
            radius,
            radius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inactiveColor }
        )

        val thumbX = left + (right - left) * clamped
        if (thumbX > left) {
            val fgRect = RectF(left, centerY - radius, thumbX, centerY + radius)
            canvas.drawRoundRect(
                fgRect,
                radius,
                radius,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = activeColor }
            )
        }

        // Sombra sutil del marcador circular
        canvas.drawCircle(
            thumbX,
            centerY + 2f,
            thumbRadius + 1.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
        )
        canvas.drawCircle(
            thumbX,
            centerY,
            thumbRadius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = thumbColor }
        )
    }

    private fun drawSkipIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        isNext: Boolean,
        color: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
            strokeJoin = Paint.Join.ROUND
        }
        val triW = 30f
        val triH = 22f
        val dir = if (isNext) 1f else -1f

        fun drawTriangle(tipX: Float) {
            val path = Path().apply {
                moveTo(tipX, cy)
                lineTo(tipX - dir * triW, cy - triH)
                lineTo(tipX - dir * triW, cy + triH)
                close()
            }
            canvas.drawPath(path, paint)
        }

        drawTriangle(cx + dir * 2f)
        drawTriangle(cx + dir * 32f)
    }

    private fun drawPauseIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        color: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        val barW = 20f
        val barH = 60f
        val gap = 16f
        val radius = 5f
        val leftBar = RectF(cx - gap / 2f - barW, cy - barH / 2f, cx - gap / 2f, cy + barH / 2f)
        val rightBar = RectF(cx + gap / 2f, cy - barH / 2f, cx + gap / 2f + barW, cy + barH / 2f)
        canvas.drawRoundRect(leftBar, radius, radius, paint)
        canvas.drawRoundRect(rightBar, radius, radius, paint)
    }

    private fun drawSpeakerIcon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        withWaves: Boolean,
        color: Int
    ) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        val bodyLeft = cx - if (withWaves) 16f else 10f
        val path = Path().apply {
            moveTo(bodyLeft, cy - 6f)
            lineTo(bodyLeft + 8f, cy - 6f)
            lineTo(bodyLeft + 17f, cy - 14f)
            lineTo(bodyLeft + 17f, cy + 14f)
            lineTo(bodyLeft + 8f, cy + 6f)
            lineTo(bodyLeft, cy + 6f)
            close()
        }
        canvas.drawPath(path, fillPaint)

        if (withWaves) {
            val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = 3.2f
                strokeCap = Paint.Cap.ROUND
            }
            val r1 = 8f
            val r2 = 15f
            val waveOriginX = bodyLeft + 18f
            canvas.drawArc(
                RectF(waveOriginX - r1, cy - r1, waveOriginX + r1, cy + r1),
                -42f, 84f, false, wavePaint
            )
            canvas.drawArc(
                RectF(waveOriginX - r2, cy - r2, waveOriginX + r2, cy + r2),
                -44f, 88f, false, wavePaint
            )
        }
    }

    private fun drawRoundedArtwork(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        artworkBitmap: Bitmap?,
        trackId: String
    ) {
        val clipPath = Path().apply {
            addRoundRect(rect, radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)
        if (artworkBitmap != null && !artworkBitmap.isRecycled) {
            val srcRect = centerCropSrcRect(
                srcWidth = artworkBitmap.width,
                srcHeight = artworkBitmap.height,
                dstWidth = rect.width(),
                dstHeight = rect.height()
            )
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(artworkBitmap, srcRect, rect, bitmapPaint)
        } else {
            val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    ZUNE_MAGENTA, ZUNE_ORANGE, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, fallbackPaint)
            val glyphPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = rect.width() * 0.30f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val letter = trackId.firstOrNull { it.isLetter() }?.uppercase() ?: "Z"
            val baseline = rect.centerY() - (glyphPaint.descent() + glyphPaint.ascent()) / 2f
            canvas.drawText(letter, rect.centerX(), baseline, glyphPaint)
        }
        canvas.restore()
    }

    internal fun formatClockTime(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return "%d:%02d".format(minutes, seconds)
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        width: Int,
        maxLines: Int
    ): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(4f, 1.04f)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    private fun centerCropSrcRect(
        srcWidth: Int,
        srcHeight: Int,
        dstWidth: Float,
        dstHeight: Float
    ): Rect {
        val srcRatio = srcWidth.toFloat() / srcHeight.coerceAtLeast(1)
        val dstRatio = dstWidth / dstHeight.coerceAtLeast(1f)
        return if (srcRatio > dstRatio) {
            val croppedW = (srcHeight * dstRatio).roundToInt().coerceIn(1, srcWidth)
            val left = (srcWidth - croppedW) / 2
            Rect(left, 0, left + croppedW, srcHeight)
        } else {
            val croppedH = (srcWidth / dstRatio).roundToInt().coerceIn(1, srcHeight)
            val top = (srcHeight - croppedH) / 2
            Rect(0, top, srcWidth, top + croppedH)
        }
    }

    private fun extractPaletteFromBitmap(source: Bitmap): ShareCardPalette {
        val scaled = Bitmap.createScaledBitmap(source, 36, 36, true)
        val hsv = FloatArray(3)
        val bucketCount = 24
        val weights = FloatArray(bucketCount)
        val rSum = FloatArray(bucketCount)
        val gSum = FloatArray(bucketCount)
        val bSum = FloatArray(bucketCount)

        var totalR = 0L
        var totalG = 0L
        var totalB = 0L
        var sampleCount = 0

        try {
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            for (pixel in pixels) {
                if (Color.alpha(pixel) < 180) continue
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                totalR += r
                totalG += g
                totalB += b
                sampleCount++

                Color.RGBToHSV(r, g, b, hsv)
                val sat = hsv[1]
                val value = hsv[2]
                val score = (0.35f + sat * 1.45f) * (1f - kotlin.math.abs(value - 0.52f))
                if (score <= 0.05f) continue
                val bucket = ((hsv[0] / 360f) * bucketCount).toInt().coerceIn(0, bucketCount - 1)
                weights[bucket] += score
                rSum[bucket] += r * score
                gSum[bucket] += g * score
                bSum[bucket] += b * score
            }
        } finally {
            if (scaled !== source) scaled.recycle()
        }

        if (sampleCount == 0) return ShareCardPalette()

        val sortedBuckets = (0 until bucketCount)
            .filter { weights[it] > 0f }
            .sortedByDescending { weights[it] }

        fun colorFromBucket(index: Int): Int {
            val w = weights[index].coerceAtLeast(0.001f)
            return Color.rgb(
                (rSum[index] / w).roundToInt().coerceIn(0, 255),
                (gSum[index] / w).roundToInt().coerceIn(0, 255),
                (bSum[index] / w).roundToInt().coerceIn(0, 255)
            )
        }

        val avgColor = Color.rgb(
            (totalR / sampleCount).toInt().coerceIn(0, 255),
            (totalG / sampleCount).toInt().coerceIn(0, 255),
            (totalB / sampleCount).toInt().coerceIn(0, 255)
        )

        val rawDominant = sortedBuckets.firstOrNull()?.let(::colorFromBucket) ?: avgColor
        val rawSecondary = sortedBuckets
            .drop(1)
            .firstOrNull { candidate ->
                val primaryBucket = sortedBuckets.first()
                val diff = kotlin.math.abs(candidate - primaryBucket)
                min(diff, bucketCount - diff) >= 2
            }
            ?.let(::colorFromBucket)
            ?: ColorUtils.blendARGB(rawDominant, 0xFF0E1018.toInt(), 0.45f)

        val dominant = clampEditorialBackdropColor(rawDominant)
        val secondary = ColorUtils.blendARGB(clampEditorialBackdropColor(rawSecondary), 0xFF0D0F16.toInt(), 0.32f)
        val accent = boostAccentColor(rawDominant)

        return ShareCardPalette(
            dominantArgb = dominant,
            secondaryArgb = secondary,
            accentArgb = accent
        )
    }

    private fun clampEditorialBackdropColor(argb: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        hsl[1] = hsl[1].coerceIn(0.18f, 0.72f)
        hsl[2] = hsl[2].coerceIn(0.14f, 0.38f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun boostAccentColor(argb: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        if (hsl[1] < 0.25f) return ZUNE_MAGENTA
        hsl[1] = max(hsl[1], 0.62f).coerceAtMost(0.92f)
        hsl[2] = hsl[2].coerceIn(0.46f, 0.64f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun fallbackPaletteForTrack(track: Track): ShareCardPalette {
        val presets = listOf(
            ShareCardPalette(0xFF341429.toInt(), 0xFF14111C.toInt(), ZUNE_MAGENTA),
            ShareCardPalette(0xFF182A3A.toInt(), 0xFF0E1520.toInt(), 0xFF3AA6FF.toInt()),
            ShareCardPalette(0xFF3A2114.toInt(), 0xFF1A120E.toInt(), ZUNE_ORANGE),
            ShareCardPalette(0xFF173028.toInt(), 0xFF0E1917.toInt(), 0xFF2ED4A5.toInt())
        )
        return presets[(track.id.hashCode() and 0x7FFFFFFF) % presets.size]
    }

    private fun pruneOldSharedCards(dir: File) {
        dir.listFiles()?.forEach { stale ->
            if (stale.isFile) {
                runCatching { stale.delete() }
            }
        }
    }
}
