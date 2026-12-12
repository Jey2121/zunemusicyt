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
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.example.R
import com.example.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Motor de extracción cromática y renderizado real a PNG 9:16 (1080×1920) para las tarjetas
 * visuales de **Compartir** en Zune Music, exportando vía [FileProvider] (`cacheDir/shared_cards`).
 */
internal object ZuneShareCardRenderer {

    private const val SHARED_CARDS_DIR = "shared_cards"
    private const val CARD_WIDTH_PX = 1080
    private const val CARD_HEIGHT_PX = 1920

    private const val ZUNE_MAGENTA = 0xFFEC008C.toInt()
    private const val ZUNE_ORANGE = 0xFFF7941D.toInt()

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
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(uri)
                    .size(720, 720)
                    .allowHardware(false)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .networkCachePolicy(if (allowNetwork) CachePolicy.ENABLED else CachePolicy.DISABLED)
                    .build()
                val result = SingletonImageLoader.get(context).execute(request)
                result.image?.toBitmap()
            }.getOrNull()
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
     * Renderiza la tarjeta 9:16 en alta resolución (1080×1920) a un archivo PNG real dentro de
     * `cacheDir/shared_cards` y devuelve su `content://` [Uri] mediante [FileProvider].
     */
    suspend fun renderShareCardToPngUri(
        context: Context,
        track: Track,
        artworkBitmap: Bitmap?,
        palette: ShareCardPalette,
        backdropStyle: ShareStaticBackdropStyle,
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
                val isLightPaper = backdropStyle == ShareStaticBackdropStyle.EDITORIAL_PAPER
                val primaryTextColor = if (isLightPaper) 0xFF141418.toInt() else Color.WHITE
                val secondaryTextColor = if (isLightPaper) 0xFF5A5A66.toInt() else 0xCCF2F2F7.toInt()

                drawBackdrop(
                    canvas = canvas,
                    palette = palette,
                    backdropStyle = backdropStyle
                )

                if (lyricLines.isNotEmpty()) {
                    drawLyricsCardContent(
                        canvas = canvas,
                        track = track,
                        artworkBitmap = artworkBitmap,
                        lyricLines = lyricLines,
                        isLightPaper = isLightPaper,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor
                    )
                } else {
                    drawMusicOnlyCardContent(
                        canvas = canvas,
                        track = track,
                        artworkBitmap = artworkBitmap,
                        isLightPaper = isLightPaper,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor
                    )
                }

                drawZuneFooterSignature(
                    canvas = canvas,
                    isLightPaper = isLightPaper
                )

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

    private fun drawBackdrop(
        canvas: Canvas,
        palette: ShareCardPalette,
        backdropStyle: ShareStaticBackdropStyle
    ) {
        val w = CARD_WIDTH_PX.toFloat()
        val h = CARD_HEIGHT_PX.toFloat()

        val (topColor, midColor, bottomColor, glowColor) = when (backdropStyle) {
            ShareStaticBackdropStyle.EXTRACTED_ARTWORK -> QuadColors(
                top = ColorUtils.blendARGB(palette.dominantArgb, 0xFF121216.toInt(), 0.42f),
                mid = ColorUtils.blendARGB(palette.secondaryArgb, 0xFF0A0A0D.toInt(), 0.52f),
                bottom = 0xFF060608.toInt(),
                glow = palette.accentArgb
            )
            ShareStaticBackdropStyle.DEEP_OBSIDIAN -> QuadColors(
                top = 0xFF15161C.toInt(),
                mid = 0xFF0C0D11.toInt(),
                bottom = 0xFF040406.toInt(),
                glow = palette.accentArgb
            )
            ShareStaticBackdropStyle.EDITORIAL_PAPER -> QuadColors(
                top = 0xFFFAF8FA.toInt(),
                mid = 0xFFF3EEF3.toInt(),
                bottom = 0xFFEBE4EC.toInt(),
                glow = ZUNE_MAGENTA
            )
            ShareStaticBackdropStyle.ZUNE_GRADIENT -> QuadColors(
                top = 0xFF3E0A29.toInt(),
                mid = 0xFF1D0F1D.toInt(),
                bottom = 0xFF2B1509.toInt(),
                glow = ZUNE_ORANGE
            )
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w * 0.25f, h,
                intArrayOf(topColor, midColor, bottomColor),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Halo atmosférico superior
        val haloAlpha = if (backdropStyle == ShareStaticBackdropStyle.EDITORIAL_PAPER) 28 else 72
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.78f,
                h * 0.18f,
                w * 0.78f,
                intArrayOf(ColorUtils.setAlphaComponent(glowColor, haloAlpha), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, haloPaint)

        // Halo secundario cálido inferior
        val warmGlowColor = if (backdropStyle == ShareStaticBackdropStyle.ZUNE_GRADIENT) {
            ZUNE_MAGENTA
        } else {
            palette.dominantArgb
        }
        val warmAlpha = if (backdropStyle == ShareStaticBackdropStyle.EDITORIAL_PAPER) 20 else 56
        val bottomHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.2f,
                h * 0.84f,
                w * 0.75f,
                intArrayOf(ColorUtils.setAlphaComponent(warmGlowColor, warmAlpha), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, bottomHaloPaint)
    }

    private fun drawMusicOnlyCardContent(
        canvas: Canvas,
        track: Track,
        artworkBitmap: Bitmap?,
        isLightPaper: Boolean,
        primaryTextColor: Int,
        secondaryTextColor: Int
    ) {
        val w = CARD_WIDTH_PX.toFloat()
        val cardLeft = 104f
        val cardRight = w - 104f
        val cardTop = 278f
        val cardBottom = 1564f
        val cardRect = RectF(cardLeft, cardTop, cardRight, cardBottom)

        // Contenedor editorial sutil
        val glassFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightPaper) 0xCCFFFFFF.toInt() else 0x0DFFFFFF
        }
        val glassBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = if (isLightPaper) 0x1A000000 else 0x1AFFFFFF
        }
        canvas.drawRoundRect(cardRect, 56f, 56f, glassFill)
        canvas.drawRoundRect(cardRect, 56f, 56f, glassBorder)

        // Carátula cuadrada centrada con sombra sutil
        val artSize = 736f
        val artLeft = (w - artSize) / 2f
        val artTop = cardTop + 68f
        val artRect = RectF(artLeft, artTop, artLeft + artSize, artTop + artSize)
        drawRoundedArtwork(
            canvas = canvas,
            rect = artRect,
            radius = 40f,
            artworkBitmap = artworkBitmap,
            trackId = track.id
        )

        // Línea de acento Zune (#EC008C -> #F7941D)
        val accentTop = artRect.bottom + 54f
        val accentRect = RectF(artLeft, accentTop, artLeft + 116f, accentTop + 10f)
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                accentRect.left, 0f, accentRect.right, 0f,
                ZUNE_MAGENTA, ZUNE_ORANGE, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(accentRect, 5f, 5f, accentPaint)

        // Título de la canción
        val textWidth = artSize.toInt()
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryTextColor
            textSize = 58f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = -0.02f
        }
        val titleLayout = buildStaticLayout(
            text = track.title.ifBlank { "Sin título" },
            paint = titlePaint,
            width = textWidth,
            maxLines = 2
        )
        val titleY = accentRect.bottom + 30f
        canvas.save()
        canvas.translate(artLeft, titleY)
        titleLayout.draw(canvas)
        canvas.restore()

        // Artista
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryTextColor
            textSize = 38f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val artistLayout = buildStaticLayout(
            text = track.artist.ifBlank { "Artista desconocido" },
            paint = artistPaint,
            width = textWidth,
            maxLines = 1
        )
        val artistY = titleY + titleLayout.height + 16f
        canvas.save()
        canvas.translate(artLeft, artistY)
        artistLayout.draw(canvas)
        canvas.restore()
    }

    private fun drawLyricsCardContent(
        canvas: Canvas,
        track: Track,
        artworkBitmap: Bitmap?,
        lyricLines: List<String>,
        isLightPaper: Boolean,
        primaryTextColor: Int,
        secondaryTextColor: Int
    ) {
        val w = CARD_WIDTH_PX.toFloat()
        val cardLeft = 92f
        val cardRight = w - 92f
        val cardTop = 250f
        val cardBottom = 1584f
        val cardRect = RectF(cardLeft, cardTop, cardRight, cardBottom)

        val glassFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightPaper) 0xD4FFFFFF.toInt() else 0x10FFFFFF
        }
        val glassBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = if (isLightPaper) 0x1A000000 else 0x1DFFFFFF
        }
        canvas.drawRoundRect(cardRect, 56f, 56f, glassFill)
        canvas.drawRoundRect(cardRect, 56f, 56f, glassBorder)

        // Cabecera compacta con carátula + título + artista
        val innerLeft = cardLeft + 62f
        val headerTop = cardTop + 62f
        val thumbSize = 132f
        val thumbRect = RectF(innerLeft, headerTop, innerLeft + thumbSize, headerTop + thumbSize)
        drawRoundedArtwork(
            canvas = canvas,
            rect = thumbRect,
            radius = 24f,
            artworkBitmap = artworkBitmap,
            trackId = track.id
        )

        val metaLeft = thumbRect.right + 32f
        val metaWidth = (cardRight - 62f - metaLeft).toInt().coerceAtLeast(100)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryTextColor
            textSize = 40f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val titleLayout = buildStaticLayout(
            text = track.title.ifBlank { "Sin título" },
            paint = titlePaint,
            width = metaWidth,
            maxLines = 2
        )
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryTextColor
            textSize = 31f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val artistLayout = buildStaticLayout(
            text = track.artist.ifBlank { "Artista desconocido" },
            paint = artistPaint,
            width = metaWidth,
            maxLines = 1
        )
        val totalMetaHeight = titleLayout.height + 10f + artistLayout.height
        val metaStartY = thumbRect.centerY() - totalMetaHeight / 2f
        canvas.save()
        canvas.translate(metaLeft, metaStartY)
        titleLayout.draw(canvas)
        canvas.restore()
        canvas.save()
        canvas.translate(metaLeft, metaStartY + titleLayout.height + 10f)
        artistLayout.draw(canvas)
        canvas.restore()

        // Divisor con gradiente Zune
        val dividerY = thumbRect.bottom + 48f
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                innerLeft, dividerY, cardRight - 62f, dividerY,
                intArrayOf(ZUNE_MAGENTA, ZUNE_ORANGE, Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            strokeWidth = 5f
        }
        canvas.drawLine(innerLeft, dividerY, cardRight - 62f, dividerY, dividerPaint)

        // Bloque editorial de letras seleccionadas
        val lyricsWidth = (cardRight - 62f - innerLeft).toInt().coerceAtLeast(200)
        val combinedLength = lyricLines.sumOf { it.length }
        val lyricFontSize = when {
            combinedLength > 200 || lyricLines.size >= 4 -> 50f
            combinedLength > 120 || lyricLines.size == 3 -> 58f
            else -> 66f
        }
        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryTextColor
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
        val lineGap = 36f
        val totalLyricsHeight = layouts.sumOf { it.height } +
            lineGap * (layouts.size - 1).coerceAtLeast(0)
        val availableTop = dividerY + 46f
        val availableBottom = cardBottom - 68f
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

    private fun drawRoundedArtwork(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        artworkBitmap: Bitmap?,
        trackId: String
    ) {
        // Sombra suave detrás de la carátula
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55000000
            setShadowLayer(42f, 0f, 18f, 0x77000000)
        }
        canvas.drawRoundRect(rect, radius, radius, shadowPaint)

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
                textSize = rect.width() * 0.32f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val letter = trackId.firstOrNull { it.isLetter() }?.uppercase() ?: "Z"
            val baseline = rect.centerY() - (glyphPaint.descent() + glyphPaint.ascent()) / 2f
            canvas.drawText(letter, rect.centerX(), baseline, glyphPaint)
        }
        canvas.restore()
    }

    private fun drawZuneFooterSignature(
        canvas: Canvas,
        isLightPaper: Boolean
    ) {
        val w = CARD_WIDTH_PX.toFloat()
        val footerY = 1748f
        val barWidth = 64f
        val barRect = RectF(
            (w - barWidth) / 2f,
            footerY - 48f,
            (w + barWidth) / 2f,
            footerY - 41f
        )
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                barRect.left, 0f, barRect.right, 0f,
                ZUNE_MAGENTA, ZUNE_ORANGE, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(barRect, 4f, 4f, barPaint)

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightPaper) 0xB818181D.toInt() else 0xD8FFFFFF.toInt()
            textSize = 32f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.22f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("ZUNE MUSIC", w / 2f, footerY, brandPaint)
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
            .setLineSpacing(6f, 1.06f)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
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
                // Prioriza tonos con saturación y luminancia utilizables para fondos editoriales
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

    private data class QuadColors(
        val top: Int,
        val mid: Int,
        val bottom: Int,
        val glow: Int
    )
}
