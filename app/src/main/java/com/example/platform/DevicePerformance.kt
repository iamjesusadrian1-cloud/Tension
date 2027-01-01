package com.example.platform

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.staticCompositionLocalOf
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import java.io.File

/**
 * Runtime hardware profile tuned for low-RAM devices such as the TECNO Spark 8C (KG5j,
 * 2 GB physical RAM + virtual swap). Virtual/expandable RAM is swap-backed and excluded
 * from `totalMem`, so devices with <= 3.5 GB physical RAM are treated as memory-constrained.
 */
object DevicePerformance {
    private const val LOW_RAM_THRESHOLD_BYTES = 3_600_000_000L // ~3.4 GiB physical RAM

    @Volatile
    private var cachedIsLowRam: Boolean? = null

    @Volatile
    private var coilConfigured: Boolean = false

    fun isLowRamDevice(context: Context): Boolean {
        cachedIsLowRam?.let { return it }
        val appContext = context.applicationContext
        val detected = runCatching {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am == null) {
                false
            } else {
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                am.isLowRamDevice || (memInfo.totalMem in 1L..LOW_RAM_THRESHOLD_BYTES)
            }
        }.getOrDefault(false)
        cachedIsLowRam = detected
        return detected
    }

    /**
     * Installs a bounded, memory-efficient Coil [ImageLoader]. On 2–3 GB RAM devices this
     * cuts bitmap memory in half via RGB_565, caps memory/disk caches tightly, and disables
     * double-buffered crossfade animations to prevent GC stalls and UI jank.
     */
    fun configureOptimizedImageLoader(context: Context) {
        if (coilConfigured) return
        synchronized(this) {
            if (coilConfigured) return
            val appContext = context.applicationContext
            val lowRam = isLowRamDevice(appContext)
            val memPercent = if (lowRam) 0.10 else 0.18
            val diskBytes = if (lowRam) 24L * 1024L * 1024L else 64L * 1024L * 1024L

            val loader = ImageLoader.Builder(appContext)
                .memoryCache {
                    MemoryCache.Builder(appContext)
                        .maxSizePercent(memPercent)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(appContext.cacheDir, "coil_image_cache"))
                        .maxSizeBytes(diskBytes)
                        .build()
                }
                .allowRgb565(lowRam)
                .bitmapConfig(
                    if (lowRam && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                        Bitmap.Config.RGB_565
                    } else {
                        Bitmap.Config.ARGB_8888
                    },
                )
                .crossfade(false)
                .respectCacheHeaders(false)
                .build()

            Coil.setImageLoader(loader)
            coilConfigured = true
        }
    }
}

val LocalLowRamDevice = staticCompositionLocalOf { false }

/**
 * Bounded session cache of artwork URIs that failed to resolve/decode (commonly
 * MediaStore `content://media/external/audio/albumart/<id>` entries for files
 * without embedded art such as WhatsApp audio notes). Skipping these URIs
 * prevents repeated failing ContentResolver IPC calls and FileNotFoundException
 * storms while scrolling lists or opening the player.
 */
object FailedArtworkCache {
    private const val MAX_ENTRIES = 512
    private val failedUris = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun isFailed(uri: String?): Boolean {
        if (uri.isNullOrBlank()) return true
        return failedUris.contains(uri)
    }

    fun markFailed(uri: String?) {
        if (uri.isNullOrBlank()) return
        if (failedUris.size >= MAX_ENTRIES) {
            failedUris.clear()
        }
        failedUris.add(uri)
    }

    fun clear(uri: String?) {
        if (uri.isNullOrBlank()) return
        failedUris.remove(uri)
    }
}

