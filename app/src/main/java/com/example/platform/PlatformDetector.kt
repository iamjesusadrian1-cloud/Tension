package com.example.platform

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

enum class DevicePlatform {
    SMARTPHONE,
    ANDROID_TV,
}

data class DevicePlatformInfo(
    val platform: DevicePlatform = DevicePlatform.SMARTPHONE,
    val hasTouchscreen: Boolean = true,
    val hasLeanback: Boolean = false,
    val isTvUiMode: Boolean = false,
) {
    val isTv: Boolean
        get() = platform == DevicePlatform.ANDROID_TV
}

object PlatformDetector {
    fun detect(context: Context): DevicePlatformInfo {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val uiModeType = uiModeManager?.currentModeType
            ?: (context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK)
        val isTvUiMode = uiModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val packageManager = context.packageManager
        val hasLeanback = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        val hasTouchscreen = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        val platform = if (isTvUiMode || hasLeanback) {
            DevicePlatform.ANDROID_TV
        } else {
            DevicePlatform.SMARTPHONE
        }
        return DevicePlatformInfo(
            platform = platform,
            hasTouchscreen = hasTouchscreen,
            hasLeanback = hasLeanback,
            isTvUiMode = isTvUiMode,
        )
    }
}
