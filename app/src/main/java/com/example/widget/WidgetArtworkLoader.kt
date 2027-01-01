package com.example.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.util.Size
import java.io.File
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object WidgetArtworkLoader {
    private const val TARGET_SIZE_PX = 192
    private const val CORNER_RADIUS_PX = 28f

    suspend fun loadRoundedArtwork(
        context: Context,
        artworkUriString: String?,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (artworkUriString.isNullOrBlank() || com.example.platform.FailedArtworkCache.isFailed(artworkUriString)) {
            return@withContext null
        }
        val uri = runCatching { Uri.parse(artworkUriString) }.getOrNull() ?: return@withContext null

        val rawBitmap = decodeSampledBitmap(context, uri)
        if (rawBitmap == null) {
            com.example.platform.FailedArtworkCache.markFailed(artworkUriString)
            return@withContext null
        }
        val rounded = runCatching {
            createRoundedSquareBitmap(rawBitmap, TARGET_SIZE_PX, CORNER_RADIUS_PX)
        }.getOrNull()
        if (rounded != null && rounded !== rawBitmap) {
            rawBitmap.recycle()
        }
        rounded
    }

    private fun decodeSampledBitmap(context: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            val thumb = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(TARGET_SIZE_PX, TARGET_SIZE_PX), null)
            }.getOrNull()
            if (thumb != null) return thumb
        }

        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            val file = File(path)
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, TARGET_SIZE_PX)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            return runCatching { BitmapFactory.decodeFile(path, opts) }.getOrNull()
        }

        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, TARGET_SIZE_PX)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }.getOrNull()
    }

    private fun calculateInSampleSize(width: Int, height: Int, target: Int): Int {
        var inSampleSize = 1
        if (height > target || width > target) {
            val halfH = height / 2
            val halfW = width / 2
            while ((halfH / inSampleSize) >= target && (halfW / inSampleSize) >= target) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun createRoundedSquareBitmap(
        source: Bitmap,
        sizePx: Int,
        cornerRadiusPx: Float,
    ): Bitmap {
        val minEdge = min(source.width, source.height).coerceAtLeast(1)
        val xOffset = (source.width - minEdge) / 2
        val yOffset = (source.height - minEdge) / 2
        val cropped = if (xOffset == 0 && yOffset == 0 && source.width == source.height) {
            source
        } else {
            Bitmap.createBitmap(source, xOffset, yOffset, minEdge, minEdge)
        }
        val scaled = if (cropped.width == sizePx && cropped.height == sizePx) {
            cropped
        } else {
            Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true).also {
                if (cropped !== source) cropped.recycle()
            }
        }

        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(
            RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()),
            cornerRadiusPx,
            cornerRadiusPx,
            paint,
        )
        if (scaled !== source && scaled !== cropped) {
            scaled.recycle()
        }
        return output
    }
}
