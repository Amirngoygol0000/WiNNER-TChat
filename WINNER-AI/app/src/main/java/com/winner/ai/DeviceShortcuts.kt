package com.winner.ai

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.net.Uri

internal object DeviceShortcuts {
    data class Shortcut(val title: String, val intent: Intent)

    fun available(context: Context): List<Shortcut> = listOf(
        Shortcut("تنظیمات Wi‑Fi", Intent(Settings.ACTION_WIFI_SETTINGS)),
        Shortcut("تنظیمات Bluetooth", Intent(Settings.ACTION_BLUETOOTH_SETTINGS)),
        Shortcut("تنظیمات نمایشگر", Intent(Settings.ACTION_DISPLAY_SETTINGS)),
        Shortcut("تنظیمات صدا", Intent(Settings.ACTION_SOUND_SETTINGS)),
        Shortcut("تنظیمات باتری", Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)),
        Shortcut("اطلاعات برنامه WINNER AI", Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")))
    )
}
