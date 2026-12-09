package com.winner.ai

internal enum class DeviceAction(val marker: String, val title: String, val confirmation: String) {
    OPEN_WIFI_SETTINGS("OPEN_WIFI_SETTINGS", "بازکردن تنظیمات Wi‑Fi", "صفحهٔ تنظیمات Wi‑Fi باز می‌شود؛ تغییر شبکه را خودت انجام می‌دهی."),
    OPEN_BLUETOOTH_SETTINGS("OPEN_BLUETOOTH_SETTINGS", "بازکردن تنظیمات Bluetooth", "صفحهٔ تنظیمات Bluetooth باز می‌شود؛ روشن یا خاموش‌کردن را خودت انجام می‌دهی."),
    OPEN_DISPLAY_SETTINGS("OPEN_DISPLAY_SETTINGS", "بازکردن تنظیمات نمایشگر", "صفحهٔ تنظیمات نمایشگر باز می‌شود."),
    READ_DEVICE_INFO("READ_DEVICE_INFO", "خواندن اطلاعات دستگاه", "فقط مدل گوشی، نسخهٔ اندروید و وضعیت مجوز روت خوانده می‌شود."),
    ANIMATIONS_HALF("ANIMATIONS_HALF", "تنظیم انیمیشن‌ها روی ۰٫۵ برابر", "سه مقیاس انیمیشن اندروید به ۰٫۵ تغییر می‌کند؛ فایل یا پارتیشن سیستمی دست‌کاری نمی‌شود."),
    ANIMATIONS_NORMAL("ANIMATIONS_NORMAL", "بازگردانی انیمیشن‌ها به حالت عادی", "سه مقیاس انیمیشن به مقدار عادی ۱ برمی‌گردد.");

    companion object {
        private val pattern = Regex("\\[\\[WINNER_ACTION:([A-Z_]+)\\]\\]")
        fun fromReply(text: String): DeviceAction? {
            val id = pattern.find(text)?.groupValues?.getOrNull(1) ?: return null
            return entries.firstOrNull { it.marker == id }
        }
        fun cleanReply(text: String): String = pattern.replace(text, "").trim()
    }
}
