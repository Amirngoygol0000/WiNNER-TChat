package com.winner.ai

import java.util.concurrent.TimeUnit

internal object RootControl {
    private fun runFixed(command: String): String {
        require(command in setOf("id", "getprop ro.product.model", "getprop ro.build.version.release", "settings put global window_animation_scale 0.5", "settings put global transition_animation_scale 0.5", "settings put global animator_duration_scale 0.5", "settings put global window_animation_scale 1", "settings put global transition_animation_scale 1", "settings put global animator_duration_scale 1"))
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        if (!process.waitFor(8, TimeUnit.SECONDS)) { process.destroyForcibly(); throw IllegalStateException("فرمان روت بیش از حد طول کشید.") }
        val output = process.inputStream.bufferedReader().use { it.readText().take(500) }
        if (process.exitValue() != 0) throw IllegalStateException(output.ifBlank { "اجرای فرمان روت ناموفق بود." })
        return output.ifBlank { "انجام شد." }
    }
    fun check(): String = runFixed("id").also { require(it.contains("uid=0")) { "مجوز روت فعال نیست." } }
    fun deviceSummary(): String = "مدل: ${runFixed("getprop ro.product.model").trim()}\nاندروید: ${runFixed("getprop ro.build.version.release").trim()}\n${check()}"
    fun setAnimations(fast: Boolean): String {
        val value = if (fast) "0.5" else "1"
        runFixed("settings put global window_animation_scale $value")
        runFixed("settings put global transition_animation_scale $value")
        runFixed("settings put global animator_duration_scale $value")
        return if (fast) "سرعت انیمیشن‌ها روی ۰٫۵ برابر تنظیم شد." else "سرعت انیمیشن‌ها به حالت عادی بازگشت."
    }
}
