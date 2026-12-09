package com.winner.admin

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val cookieJar = object : CookieJar {
        private val saved = mutableMapOf<String, List<Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) { saved[url.host] = cookies }
        override fun loadForRequest(url: HttpUrl): List<Cookie> = saved[url.host] ?: emptyList()
    }
    private val http = OkHttpClient.Builder().cookieJar(cookieJar).build()
    private var base = ""
    private var csrf = ""
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); base = getSharedPreferences("winner_admin", MODE_PRIVATE).getString("server_url", "") ?: ""; showLogin() }

    private fun request(method: String, path: String, data: JSONObject? = null): JSONObject {
        val builder = Request.Builder().url(base + path).header("Accept", "application/json")
        if (csrf.isNotBlank()) builder.header("X-CSRF-Token", csrf)
        val body = data?.toString()?.toRequestBody(jsonType)
        builder.method(method, when (method) { "GET", "DELETE" -> if (method == "DELETE") body else null; else -> body ?: "{}".toRequestBody(jsonType) })
        http.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject().put("detail", raw) }
            if (!response.isSuccessful) throw IllegalStateException(obj.optString("detail", "HTTP ${response.code}"))
            return obj
        }
    }
    private fun async(block: () -> Unit) { worker.execute { try { block() } catch (e: Exception) { runOnUiThread { toast(e.message ?: "ارتباط با سرور برقرار نشد") } } } }

    private fun showLogin() {
        val page = page(); page.addView(hero("WINNER AI  /  ADMIN", "کنسول مدیریت خصوصی", "اتصال امن از هر اینترنت به سرور مرکزی")); page.addView(label("آدرس سرور امن (HTTPS)", 14, WHITE, true))
        val endpoint = field("https://api.example.com").apply { setText(base) }; page.addView(endpoint)
        page.addView(label("ورود مدیر اصلی", 17, WHITE, true))
        val user = field("نام کاربری مدیر"); val pass = field("رمز عبور مدیر", true); page.addView(user); page.addView(pass)
        page.addView(primaryButton("ورود امن  →") {
            val u = user.text.toString().trim(); val p = pass.text.toString(); val server = endpoint.text.toString().trim().trimEnd('/')
            if (!server.startsWith("https://", ignoreCase = true) || server.length < 12) { toast("برای امنیت، آدرس سرور باید با https:// شروع شود"); return@primaryButton }
            if (u.isBlank() || p.isBlank()) { toast("نام کاربری و رمز را وارد کن"); return@primaryButton }
            base = server; getSharedPreferences("winner_admin", MODE_PRIVATE).edit().putString("server_url", base).apply()
            async { val result = request("POST", "/v1/admin-panel/login", JSONObject().put("username", u).put("password", p)); csrf = result.optString("csrf_token"); runOnUiThread { pass.text.clear(); showDashboard() } }
        })
        page.addView(label("سرور باید از اینترنت قابل دسترس باشد و گواهی TLS معتبر داشته باشد. رمز عبور فقط در سرور بررسی می‌شود.", 12, MUTED)); setContentView(scroll(page))
    }
    private fun showDashboard() {
        val page = page(); page.addView(hero("WINNER AI  /  CONTROL CENTER", "داشبورد مدیریت", "کنترل سرویس، مدل‌ها و کاربران از همین دستگاه"))
        page.addView(primaryButton("نمای کلی سرویس  →") { loadOverview() }); page.addView(button("ارائه‌دهنده‌ها و مدل‌ها  ·  API / MODELS") { loadProviders() })
        page.addView(button("تنظیمات هوش مصنوعی") { loadSettings() }); page.addView(button("مدیریت کاربران") { loadUsers() }); page.addView(button("گزارش فعالیت مدیر") { loadAudit() })
        page.addView(button("خروج از حساب مدیر") { async { request("POST", "/v1/admin-panel/logout", JSONObject()); csrf = ""; runOnUiThread { showLogin() } } })
        page.addView(label("●  ENCRYPTED REMOTE CONNECTION", 10, 0xFF72D8AA.toInt())); setContentView(scroll(page))
    }
    private fun loadOverview() = async {
        val o = request("GET", "/v1/admin-panel/overview")
        runOnUiThread { val page = page(); page.addView(label("نمای کلی سرویس", 23, RED, true)); page.addView(label("کاربران: ${o.optInt("users")}\nمسدودشده: ${o.optInt("banned_users")}\nاتاق‌ها: ${o.optInt("rooms")}\nپیام‌ها: ${o.optInt("messages")}\nارائه‌دهنده‌های فعال: ${o.optInt("providers")}\nدرخواست‌های AI در ۲۴ ساعت: ${o.optInt("ai_requests_24h")}", 17, WHITE)); page.addView(button("بازگشت به داشبورد") { showDashboard() }); setContentView(scroll(page)) }
    }
    private fun loadProviders() { async {
        val arr = request("GET", "/v1/admin-panel/providers").optJSONArray("providers") ?: JSONArray()
        runOnUiThread {
            val page = page(); page.addView(label("ارائه‌دهنده‌ها و مدل‌ها", 23, RED, true)); page.addView(button("افزودن API جدید") { editProvider(null) })
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i); val id = p.optString("provider_id")
                page.addView(label("${p.optString("display_name")} • ${p.optString("model")}\n${p.optString("base_url")}\n${if (p.optBoolean("is_default")) "پیش‌فرض" else ""} ${if (p.optBoolean("enabled")) "فعال" else "غیرفعال"} • کلید: ${if (p.optBoolean("has_api_key")) "ثبت شده" else "ندارد"}", 14, WHITE))
                page.addView(button("ویرایش") { editProvider(p) })
                page.addView(button("دریافت فهرست مدل‌ها") {
                    async {
                        val models = request("POST", "/v1/admin-panel/providers/$id/models", JSONObject()).optJSONArray("models") ?: JSONArray()
                        val choices = Array(models.length()) { models.optString(it) }
                        runOnUiThread {
                            if (choices.isEmpty()) toast("مدلی دریافت نشد") else AlertDialog.Builder(this).setTitle("انتخاب مدل").setItems(choices) { _, which ->
                                val updated = JSONObject(p.toString()).put("model", choices[which]).put("api_key", "")
                                async { request("POST", "/v1/admin-panel/providers", updated); loadProviders() }
                            }.setNegativeButton("بستن", null).show()
                        }
                    }
                })
                page.addView(button("حذف") { AlertDialog.Builder(this).setMessage("این ارائه‌دهنده حذف شود؟").setNegativeButton("لغو", null).setPositiveButton("حذف") { _, _ -> async { request("DELETE", "/v1/admin-panel/providers/$id"); loadProviders() } }.show() })
            }
            page.addView(button("بازگشت") { showDashboard() }); setContentView(scroll(page))
        }
    } }
    private fun editProvider(old: JSONObject?) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 8) }
        fun add(hint: String, value: String = "", secret: Boolean = false): EditText { val e = EditText(this).apply { this.hint = hint; setText(value); setTextColor(WHITE); setHintTextColor(MUTED); if (secret) inputType = 129 }; box.addView(e); return e }
        val id = add("شناسه انگلیسی، مانند openrouter", old?.optString("provider_id") ?: "")
        val name = add("نام نمایشی", old?.optString("display_name") ?: "")
        val url = add("Base URL", old?.optString("base_url") ?: "https://openrouter.ai/api/v1")
        val protocol = add("پروتکل: openai یا anthropic", old?.optString("protocol") ?: "openai")
        val model = add("شناسه دقیق مدل", old?.optString("model") ?: "")
        val key = add("API Key (خالی = حفظ کلید قبلی)", "", true)
        val enabled = CheckBox(this).apply { text = "فعال باشد"; setTextColor(WHITE); isChecked = old?.optBoolean("enabled", true) ?: true }; box.addView(enabled)
        val default = CheckBox(this).apply { text = "مدل پیش‌فرض باشد"; setTextColor(WHITE); isChecked = old?.optBoolean("is_default", false) ?: false }; box.addView(default)
        AlertDialog.Builder(this).setTitle("تنظیم ارائه‌دهنده").setView(box).setNegativeButton("لغو", null).setPositiveButton("ذخیره") { _, _ ->
            val payload = JSONObject().put("provider_id", id.text.toString().trim()).put("display_name", name.text.toString()).put("base_url", url.text.toString().trim()).put("protocol", protocol.text.toString().trim()).put("model", model.text.toString().trim()).put("api_key", key.text.toString()).put("enabled", enabled.isChecked).put("is_default", default.isChecked)
            async { request("POST", "/v1/admin-panel/providers", payload); loadProviders() }
        }.show()
    }
    private fun loadSettings() = async {
        val settings = request("GET", "/v1/admin-panel/settings").optJSONObject("settings") ?: JSONObject()
        runOnUiThread {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 8, 18, 8) }
            fun edit(key: String, hint: String): EditText { val e = EditText(this).apply { this.hint = hint; setText(settings.optString(key)); setTextColor(WHITE); setHintTextColor(MUTED) }; box.addView(e); return e }
            val announcement = edit("announcement", "پیام عمومی"); val prompt = edit("system_prompt", "System prompt"); val daily = edit("daily_ai_limit", "سقف روزانه"); val minute = edit("minute_ai_limit", "سقف در دقیقه"); val tokens = edit("max_output_tokens", "حداکثر توکن خروجی")
            val registration = CheckBox(this).apply { text = "ثبت‌نام عمومی باز باشد"; setTextColor(WHITE); isChecked = settings.optString("public_registration", "true") == "true" }; box.addView(registration)
            val maintenance = CheckBox(this).apply { text = "حالت تعمیرات فعال باشد"; setTextColor(WHITE); isChecked = settings.optString("maintenance_mode") == "true" }; box.addView(maintenance)
            AlertDialog.Builder(this).setTitle("تنظیمات سرویس").setView(ScrollView(this).apply { addView(box) }).setNegativeButton("لغو", null).setPositiveButton("ذخیره") { _, _ ->
                val data = JSONObject().put("announcement", announcement.text.toString()).put("system_prompt", prompt.text.toString()).put("daily_ai_limit", daily.text.toString()).put("minute_ai_limit", minute.text.toString()).put("max_output_tokens", tokens.text.toString()).put("public_registration", registration.isChecked.toString()).put("maintenance_mode", maintenance.isChecked.toString())
                async { request("PUT", "/v1/admin-panel/settings", JSONObject().put("settings", data)); runOnUiThread { toast("تنظیمات ذخیره شد") } }
            }.show()
        }
    }
    private fun loadUsers() { async {
        val users = request("GET", "/v1/admin-panel/users").optJSONArray("users") ?: JSONArray()
        runOnUiThread {
            val page = page(); page.addView(label("کاربران", 23, RED, true))
            for (i in 0 until users.length()) { val u = users.getJSONObject(i); val id = u.optString("device_id"); val banned = !u.isNull("banned_at"); page.addView(label("${u.optString("display_name")}\n$id\n${if (banned) "مسدود" else "فعال"}", 13, WHITE)); page.addView(button(if (banned) "رفع مسدودی" else "مسدود کردن") { async { if (banned) request("POST", "/v1/admin-panel/users/$id/unban", JSONObject()) else request("POST", "/v1/admin-panel/users/$id/ban", JSONObject().put("reason", "Blocked by owner")); loadUsers() } }) }
            page.addView(button("بازگشت") { showDashboard() }); setContentView(scroll(page))
        }
    } }
    private fun loadAudit() = async {
        val events = request("GET", "/v1/admin-panel/audit").optJSONArray("events") ?: JSONArray()
        runOnUiThread { val page = page(); page.addView(label("گزارش فعالیت", 23, RED, true)); for (i in 0 until events.length()) { val e = events.getJSONObject(i); page.addView(label("${e.optString("action")} • ${e.optString("target")}\n${e.optString("created_at")}", 13, WHITE)) }; page.addView(button("بازگشت") { showDashboard() }); setContentView(scroll(page)) }
    }
    private fun hero(kicker: String, title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(20, 20, 20, 20)
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF281521.toInt(), 0xFF171D29.toInt())).apply { cornerRadius = 22f; setStroke(1, 0xFF663147.toInt()) }
        addView(label(kicker, 10, 0xFFFF8196.toInt(), true))
        addView(label(title, 23, WHITE, true))
        addView(label(subtitle, 12, MUTED))
    }
    private fun page() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 24, 22, 28); background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF15111A.toInt(), BG, BG)) }
    private fun scroll(v: View) = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(BG); clipToPadding = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(v) }
    private fun label(text: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply { this.text = text; textSize = size.toFloat(); setTextColor(color); gravity = Gravity.RIGHT; textDirection = View.TEXT_DIRECTION_FIRST_STRONG; setPadding(2, 12, 2, 12); if (bold) setTypeface(typeface, Typeface.BOLD); setLineSpacing(3f, 1.08f) }
    private fun field(hintText: String, secret: Boolean = false) = EditText(this).apply { hint = hintText; setTextColor(WHITE); setHintTextColor(MUTED); textDirection = View.TEXT_DIRECTION_FIRST_STRONG; setPadding(16, 13, 16, 13); background = GradientDrawable().apply { setColor(0xFF111722.toInt()); cornerRadius = 16f; setStroke(1, 0xFF344052.toInt()) }; if (secret) inputType = 129 }
    private fun button(text: String, action: () -> Unit) = Button(this).apply { this.text = text; textSize = 13f; setTextColor(0xFFF4F6FA.toInt()); background = GradientDrawable().apply { setColor(0xFF1A202C.toInt()); cornerRadius = 16f; setStroke(1, 0xFF593044.toInt()) }; setOnClickListener { action() }; isAllCaps = false; minHeight = 50; setPadding(16, 8, 16, 8); stateListAnimator = null }
    private fun primaryButton(text: String, action: () -> Unit) = Button(this).apply { this.text = text; textSize = 14f; setTextColor(WHITE); background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFFE12F50.toInt(), 0xFF941A3D.toInt())).apply { cornerRadius = 16f }; setOnClickListener { action() }; isAllCaps = false; minHeight = 54; stateListAnimator = null }
    private fun rounded(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = 18f; setStroke(1, 0xFF364154.toInt()) }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
    companion object { private const val BG = 0xFF09090D.toInt(); private const val CARD = 0xFF20202A.toInt(); private const val RED = 0xFFFF304F.toInt(); private const val WHITE = 0xFFFFFFFF.toInt(); private const val MUTED = 0xFFAAAAAF.toInt() }
}
