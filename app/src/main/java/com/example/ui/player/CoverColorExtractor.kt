package com.example.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CoverGradientPalette(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
)

private val coverPaletteCache = LruCache<String, CoverGradientPalette>(48)
private val noArtworkSentinelKeys = HashSet<String>(64)

suspend fun extractCoverGradientColors(
    context: Context,
    albumArtUri: String?,
    contentUri: String?,
    fallback: CoverGradientPalette,
): CoverGradientPalette = withContext(Dispatchers.IO) {
    val cacheKey = "${albumArtUri.orEmpty()}|${contentUri.orEmpty()}"
    if (cacheKey != "|") {
        coverPaletteCache.get(cacheKey)?.let { return@withContext it }
        synchronized(noArtworkSentinelKeys) {
            if (cacheKey in noArtworkSentinelKeys) return@withContext fallback
        }
    }
    val bitmap = loadSampledArtworkBitmap(context, albumArtUri, contentUri)
    if (bitmap == null) {
        if (cacheKey != "|") {
            synchronized(noArtworkSentinelKeys) {
                if (noArtworkSentinelKeys.size > 256) noArtworkSentinelKeys.clear()
                noArtworkSentinelKeys.add(cacheKey)
            }
        }
        return@withContext fallback
    }

    try {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return@withContext fallback

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val bucketCounts = IntArray(216)
        val sumR = LongArray(216)
        val sumG = LongArray(216)
        val sumB = LongArray(216)

        for (pixel in pixels) {
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha < 128) continue
            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF

            val rBin = (r * 5) / 255
            val gBin = (g * 5) / 255
            val bBin = (b * 5) / 255
            val idx = rBin * 36 + gBin * 6 + bBin

            bucketCounts[idx]++
            sumR[idx] += r.toLong()
            sumG[idx] += g.toLong()
            sumB[idx] += b.toLong()
        }

        data class ColorCandidate(
            val r: Int,
            val g: Int,
            val b: Int,
            val score: Float,
        )

        val candidates = ArrayList<ColorCandidate>()
        val hsl = FloatArray(3)
        for (idx in 0 until 216) {
            val count = bucketCounts[idx]
            if (count == 0) continue
            val r = (sumR[idx] / count).toInt().coerceIn(0, 255)
            val g = (sumG[idx] / count).toInt().coerceIn(0, 255)
            val b = (sumB[idx] / count).toInt().coerceIn(0, 255)
            ColorUtils.RGBToHSL(r, g, b, hsl)
            val saturation = hsl[1]
            val lightness = hsl[2]
            // Favor rich, representative colors over near-black or pure-white border pixels
            val neutralityPenalty = if (lightness < 0.08f || lightness > 0.94f) 0.35f else 1f
            val vibrancyBoost = 1f + saturation * 1.6f
            val score = count * vibrancyBoost * neutralityPenalty
            candidates.add(ColorCandidate(r, g, b, score))
        }

        if (candidates.isEmpty()) return@withContext fallback
        candidates.sortByDescending { it.score }

        val chosen = ArrayList<Int>(3)
        fun trySelectWithDistance(minDistSq: Int) {
            for (c in candidates) {
                if (chosen.size >= 3) break
                val argb = (0xFF shl 24) or (c.r shl 16) or (c.g shl 8) or c.b
                val farEnough = chosen.none { existing ->
                    val dr = ((existing ushr 16) and 0xFF) - c.r
                    val dg = ((existing ushr 8) and 0xFF) - c.g
                    val db = (existing and 0xFF) - c.b
                    (dr * dr + dg * dg + db * db) < minDistSq
                }
                if (farEnough) {
                    chosen.add(argb)
                }
            }
        }

        trySelectWithDistance(minDistSq = 55 * 55)
        if (chosen.size < 3) {
            trySelectWithDistance(minDistSq = 28 * 28)
        }
        if (chosen.isEmpty()) return@withContext fallback

        val baseArgb = chosen[0]
        val rawSecond = chosen.getOrElse(1) { shiftHueAndLightness(baseArgb, hueDelta = 26f, lightnessDelta = -0.06f) }
        val rawThird = chosen.getOrElse(2) { shiftHueAndLightness(rawSecond, hueDelta = -32f, lightnessDelta = -0.10f) }

        CoverGradientPalette(
            primary = tuneCoverStop(baseArgb, minL = 0.28f, maxL = 0.50f, minSatBoost = 0.10f),
            secondary = tuneCoverStop(rawSecond, minL = 0.22f, maxL = 0.42f, minSatBoost = 0.08f),
            tertiary = tuneCoverStop(rawThird, minL = 0.16f, maxL = 0.34f, minSatBoost = 0.06f),
        ).also { extracted ->
            if (cacheKey != "|") {
                coverPaletteCache.put(cacheKey, extracted)
            }
        }
    } finally {
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}

private fun tuneCoverStop(
    argb: Int,
    minL: Float,
    maxL: Float,
    minSatBoost: Float,
): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    if (hsl[1] > 0.05f) {
        hsl[1] = (hsl[1] + minSatBoost).coerceIn(0f, 0.92f)
    }
    hsl[2] = hsl[2].coerceIn(minL, maxL)
    return Color(ColorUtils.HSLToColor(hsl))
}

private fun shiftHueAndLightness(
    argb: Int,
    hueDelta: Float,
    lightnessDelta: Float,
): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    hsl[0] = (hsl[0] + hueDelta + 360f) % 360f
    hsl[2] = (hsl[2] + lightnessDelta).coerceIn(0.14f, 0.52f)
    return ColorUtils.HSLToColor(hsl)
}

fun buildFallbackGradientPalette(
    primary: Color,
    secondary: Color,
    surfaceHigh: Color,
): CoverGradientPalette {
    return CoverGradientPalette(
        primary = tuneCoverStop(primary.toArgb(), minL = 0.28f, maxL = 0.46f, minSatBoost = 0.05f),
        secondary = tuneCoverStop(secondary.toArgb(), minL = 0.22f, maxL = 0.38f, minSatBoost = 0.05f),
        tertiary = tuneCoverStop(surfaceHigh.toArgb(), minL = 0.16f, maxL = 0.28f, minSatBoost = 0.02f),
    )
}

private fun loadSampledArtworkBitmap(
    context: Context,
    albumArtUri: String?,
    contentUri: String?,
): Bitmap? {
    if (!albumArtUri.isNullOrBlank() && !com.example.platform.FailedArtworkCache.isFailed(albumArtUri)) {
        val uri = runCatching { Uri.parse(albumArtUri) }.getOrNull()
        if (uri != null) {
            decodeSampledFromUri(context, uri)?.let { return it }
            com.example.platform.FailedArtworkCache.markFailed(albumArtUri)
        }
    }

    if (!contentUri.isNullOrBlank()) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(contentUri))
            val embedded = retriever.embeddedPicture
            if (embedded != null && embedded.isNotEmpty()) {
                decodeSampled(embedded)?.let { return it }
            }
        } catch (_: Exception) {
            // Ignore unreadable URI
        } finally {
            runCatching { retriever.release() }
        }
    }
    return null
}

private fun decodeSampledFromUri(context: Context, uri: Uri): Bitmap? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sample = 1
        val largest = max(bounds.outWidth, bounds.outHeight)
        while (largest / sample > 96) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
    }.getOrNull()
}

private fun decodeSampled(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    val largest = max(bounds.outWidth, bounds.outHeight)
    while (largest / sample > 96) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}
