package com.enigma.farsilandtv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

/** A single remote-friendly screen inside Amin Player; no companion app or account file required. */
class UsqueActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var description: TextView
    private lateinit var connect: Button
    private lateinit var disconnect: Button
    private lateinit var test: Button
    private val tone by lazy { AppThemes.palette(AppThemes.forSaved(getSharedPreferences("playback_settings", MODE_PRIVATE).getString("theme", null))) }
    private var accepted = false
    private var waitingPermission = false
    private var pendingReport: String? = null
    private val observer: () -> Unit = { render() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        accepted = savedInstanceState?.getBoolean("accepted") ?: false
        waitingPermission = savedInstanceState?.getBoolean("permission") ?: false
        pendingReport = savedInstanceState?.getString("report")
        window.setBackgroundDrawableResource(android.R.color.black)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(44), dp(24), dp(44), dp(24)); setBackgroundColor(tone.bg)
        }
        page.addView(label("VPN آزمایشی (رایگان) — Usque", 28f, true))
        page.addView(label("اتصال با WARP کلادفلر؛ بدون نصب برنامهٔ دیگر یا واردکردن فایل. کیفیت اتصال در ایران باید روی همین اینترنت آزمایش شود.", 20f))
        description = label("آمادهٔ اتصال", 23f, true)
        page.addView(description)
        connect = button("اتصال") { begin() }; page.addView(connect)
        disconnect = button("قطع اتصال") { UsqueControl.disconnect(this) }; page.addView(disconnect)
        test = button("آزمایش اتصال") { UsqueControl.test() }; page.addView(test)
        page.addView(button("گزارش سادهٔ اتصال") { showReport() })
        page.addView(button("کد منبع و مجوزها") {
            AlertDialog.Builder(this).setTitle("Usque 0.4.1")
                .setMessage("Usque: MIT · © 2025 Diniboy1123, 2026 GeorgeXie2333\nOpenVPN 3: Mozilla Public License 2.0\nموتور اصلی بدون تغییر استفاده شده است. متن کامل مجوزها همراه فایل برنامه و در مخزن Amin Player موجود است.")
                .setNegativeButton("بستن", null)
                .setNeutralButton("کد منبع موتور") { _, _ -> open("https://github.com/GeorgeXie2333/usque-app/tree/229ba9f7a3028d03c20029c1b717eb1f65a942d0") }
                .setPositiveButton("متن کامل مجوزها") { _, _ -> open("https://github.com/Skyspiriit/Amin-Player/blob/main/app/src/main/assets/licenses/usque-0.4.1.txt") }.show()
        })
        page.addView(button("استفاده از VPNهای قبلی") {
            if (UsqueControl.active()) AlertDialog.Builder(this).setTitle("بازگشت به VPNهای قبلی")
                .setMessage("اتصال Usque قطع شود؟ پروفایل‌های قبلی شما حفظ می‌شوند.")
                .setNegativeButton("انصراف", null).setPositiveButton("قطع و انتخاب VPNهای قبلی") { _, _ ->
                    UsqueControl.disconnect(this); UsqueProfile.select(this, false); finish()
                }.show()
            else { UsqueProfile.select(this, false); finish() }
        })
        page.addView(button("بازگشت") { finish() })
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(page) }
        setContentView(scroll)
        connect.requestFocus()
        if (intent.getBooleanExtra("connect", false) && savedInstanceState == null) ui.post { begin() }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun label(text: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(tone.text); gravity = Gravity.START
        setPadding(0, dp(7), 0, dp(7)); if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun button(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 21f; isAllCaps = false
        setTextColor(android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(tone.onFocus, tone.text)))
        fun shape(color: Int, focused: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(15).toFloat(); setColor(color); if (focused) setStroke(dp(3), Color.WHITE)
        }
        background = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_focused), shape(tone.focus, true)); addState(intArrayOf(), shape(tone.raised, false)) }
        layoutParams = LinearLayout.LayoutParams(-1, dp(58)).apply { topMargin = dp(8) }
        setOnClickListener { action() }
    }
    private fun begin() {
        if (!UsqueProfile.supported()) { info("این گزینه به Android 8 یا بالاتر و پردازندهٔ پشتیبانی‌شده نیاز دارد."); return }
        if (waitingPermission || UsqueControl.active()) return
        val own = VpnStatus.current.phase in setOf(VpnPhase.ON, VpnPhase.CONNECTING, VpnPhase.STOPPING)
        val networks = getSystemService(ConnectivityManager::class.java)
        val external = networks.allNetworks.any { networks.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        if (own || external) {
            AlertDialog.Builder(this).setTitle("تغییر VPN")
                .setMessage("یک VPN دیگر فعال است. برای اتصال Usque، اتصال قبلی قطع می‌شود. ادامه می‌دهید؟")
                .setNegativeButton("انصراف", null).setPositiveButton("ادامه") { _, _ ->
                    if (own) { VpnActions.disconnect(this); awaitPrevious(SystemClock.elapsedRealtime() + 15_000) }
                    else consent()
                }.show()
        } else consent()
    }
    private fun awaitPrevious(deadline: Long) {
        if (isFinishing || isDestroyed) return
        if (VpnStatus.current.phase in setOf(VpnPhase.OFF, VpnPhase.ERROR)) { consent(); return }
        if (SystemClock.elapsedRealtime() >= deadline) { info("VPN قبلی هنوز قطع نشده است. دوباره امتحان کنید."); return }
        ui.postDelayed({ awaitPrevious(deadline) }, 100)
    }
    private fun consent() {
        if (accepted || UsqueIdentity(this).configured()) { androidPermission(); return }
        AlertDialog.Builder(this).setTitle("راه‌اندازی رایگان Usque")
            .setMessage("یک حساب WARP مخصوص همین دستگاه در کلادفلر ساخته می‌شود. کلادفلر اطلاعات اتصال را دریافت می‌کند. با ادامه، شرایط سرویس WARP را می‌پذیرید. این گزینه آزمایشی است.")
            .setNeutralButton("دیدن شرایط") { _, _ ->
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UsqueProfile.TERMS))) }
                    .onFailure { info(UsqueProfile.TERMS) }
            }.setNegativeButton("انصراف", null).setPositiveButton("می‌پذیرم؛ ادامه") { _, _ -> accepted = true; androidPermission() }.show()
    }
    private fun androidPermission() {
        val permission = VpnService.prepare(this)
        if (permission == null) start() else {
            waitingPermission = true
            @Suppress("DEPRECATION")
            runCatching { startActivityForResult(permission, 812) }.onFailure { waitingPermission = false; info("اجازهٔ VPN باز نشد.") }
        }
    }
    private fun start() {
        UsqueProfile.select(this, true)
        UsqueControl.bind(this)
        ContextCompat.startForegroundService(this, Intent(this, UsqueVpnService::class.java)
            .setAction(UsqueVpnService.CONNECT).putExtra("terms", accepted))
    }
    @Deprecated("TV 11 uses the classic permission result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 812) { waitingPermission = false; if (resultCode == RESULT_OK) start() else info("اجازهٔ VPN داده نشد.") }
        if (requestCode == 813 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val report = pendingReport ?: return
            pendingReport = null
            Thread({
                val saved = runCatching { checkNotNull(contentResolver.openOutputStream(uri)).use { it.write(report.toByteArray(Charsets.UTF_8)) } }.isSuccess
                runOnUiThread { if (!isFinishing) Toast.makeText(this, if (saved) "گزارش ذخیره شد." else "گزارش ذخیره نشد.", Toast.LENGTH_LONG).show() }
            }, "usque-report-export").start()
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("accepted", accepted); outState.putBoolean("permission", waitingPermission); outState.putString("report", pendingReport); super.onSaveInstanceState(outState)
    }
    private fun render() {
        val value = UsqueControl.status
        val phase = value.getString("phase").orEmpty()
        val code = value.getString("code").orEmpty()
        description.text = if (!UsqueProfile.supported()) "این پردازنده یا نسخهٔ Android پشتیبانی نمی‌شود." else
            UsqueReport.message(phase, code) + value.getString("transport")?.let { " · ${it.uppercase()}" }.orEmpty()
        connect.isEnabled = UsqueProfile.supported() && phase !in setOf("connecting", "on", "stopping")
        disconnect.isEnabled = phase in setOf("connecting", "on")
        test.isEnabled = phase == "on"
    }
    private fun info(text: String) { AlertDialog.Builder(this).setMessage(text).setPositiveButton("باشه", null).show() }
    private fun open(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { info(url) } }
    private fun showReport() {
        AlertDialog.Builder(this).setTitle("گزارش اتصال")
            .setMessage(UsqueReport.text(UsqueControl.status))
            .setNegativeButton("بستن", null).setPositiveButton("ذخیرهٔ گزارش") { _, _ ->
                pendingReport = UsqueReport.text(UsqueControl.status)
                @Suppress("DEPRECATION")
                runCatching { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "Amin-Player-Usque-report.txt"), 813) }
                    .onFailure { Toast.makeText(this, "ذخیره‌ساز روی این دستگاه در دسترس نیست.", Toast.LENGTH_LONG).show() }
            }.show()
    }
    override fun onResume() { super.onResume(); UsqueControl.observe(this, observer) }
    override fun onPause() { UsqueControl.remove(observer); super.onPause() }
    override fun onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy() }
}

internal object UsqueReport {
    fun message(phase: String, code: String) = when {
        phase == "off" -> "آمادهٔ اتصال"
        phase == "stopping" -> "در حال قطع اتصال…"
        code == "REGISTERING" -> "در حال ساخت حساب رایگان…"
        code == "HANDSHAKE" -> "در حال اتصال؛ ممکن است تا دو دقیقه طول بکشد…"
        code == "RECONNECTING" -> "اینترنت تغییر کرد؛ در حال بازیابی اتصال…"
        code == "VERIFYING" -> "در حال آزمایش فارسی‌لند از داخل VPN…"
        code == "CATALOGUE_OK" -> "فارسی‌لند باز شد. پخش را با یک قسمت امتحان کنید."
        code == "CATALOGUE_FAILED" -> "فارسی‌لند از این اتصال باز نشد."
        phase == "connecting" -> "در حال آماده‌سازی اتصال…"
        code == "ANDROID_PERMISSION" -> "اجازهٔ VPN از Android لازم است."
        code == "ENGINE_UNAVAILABLE" || code == "UNSUPPORTED" -> "موتور VPN روی این دستگاه قابل اجرا نیست."
        code == "CONNECTION_TIMEOUT" -> "مهلت اتصال تمام شد؛ دوباره امتحان کنید."
        code.startsWith("REGISTER_HTTP_") -> "ساخت حساب رایگان از طرف کلادفلر رد شد؛ بعداً دوباره امتحان کنید."
        code in setOf("H3_UDP_UNREACHABLE", "H3_HANDSHAKE_TIMEOUT", "H3_PROTOCOL_ERROR", "H3_CONNECTION_CLOSED") -> "مسیر HTTP/3 پاسخ نداد؛ اینترنت یا محدودیت شبکه را بررسی کنید."
        code in setOf("H2_TCP_CONNECT_FAILED", "H2_TLS_FAILED", "H2_CONNECT_REJECTED", "H2_STREAM_CLOSED", "ALL_TRANSPORTS_FAILED") -> "راه‌های اتصال WARP پاسخ ندادند؛ این روش ممکن است روی این اینترنت کار نکند."
        code in setOf("AUTHENTICATION_FAILED", "IDENTITY_INVALID", "ENDPOINT_PIN_MISMATCH") -> "اعتبار حساب یا تأیید امن سرور ناموفق بود."
        code in setOf("PHYSICAL_DNS_UNAVAILABLE", "PHYSICAL_IPV4_UNAVAILABLE", "PHYSICAL_NETWORK_CHANGED", "NO_NETWORK", "NETWORK_LOST") -> "اتصال اینترنت یا آدرس‌دهی شبکه در دسترس نیست."
        code == "SOCKET_PROTECTION_FAILED" -> "Android مسیر امن VPN را نپذیرفت."
        else -> "اتصال برقرار نشد. اینترنت را بررسی و دوباره امتحان کنید."
    }
    fun text(status: Bundle): String {
        val phase = status.getString("phase").orEmpty().takeIf { it in setOf("off", "connecting", "on", "stopping", "error") } ?: "off"
        val code = UsqueCodes.safe(status.getString("code"))
        val transport = status.getString("transport").takeIf { it in setOf("h2", "h3") } ?: "auto"
        val start = status.getLong("startedElapsed")
        val seconds = (if (start > 0 && phase in setOf("connecting", "on", "stopping")) (SystemClock.elapsedRealtime() - start) / 1000 else status.getLong("seconds")).coerceIn(0, 30 * 86400L)
        val received = status.getLong("received").coerceAtLeast(0) / 1024
        return "Amin Player — Usque 0.4.1\nروش: MASQUE / $transport\nوضعیت: ${message(phase, code)}\nزمان: $seconds ثانیه\nنتیجه: $code\nدریافت از تونل: $received KiB\nپخش تأییدشده: ${status.getBoolean("playback")}"
    }
}

internal object UsqueCodes {
    private val known = setOf("STARTING", "REGISTERING", "HANDSHAKE", "RECONNECTING", "VERIFYING", "CATALOGUE_OK", "CATALOGUE_FAILED", "STOPPED", "STOPPING",
        "UNSUPPORTED", "ANDROID_PERMISSION", "ENGINE_UNAVAILABLE", "TERMS_REQUIRED", "NO_NETWORK", "CONNECTION_TIMEOUT", "CANCELLED",
        "ENGINE_CONNECTION_FAILED", "CONNECTION_FAILED", "NETWORK_LOST", "ENGINE_PROCESS_STOPPED",
        "H3_UDP_UNREACHABLE", "H3_HANDSHAKE_TIMEOUT", "H3_PROTOCOL_ERROR", "H3_CONNECTION_CLOSED", "H3_DATAGRAM_UNAVAILABLE",
        "H2_TCP_CONNECT_FAILED", "H2_TLS_FAILED", "H2_CONNECT_REJECTED", "H2_STREAM_CLOSED", "H2_GOAWAY", "ALL_TRANSPORTS_FAILED",
        "AUTHENTICATION_FAILED", "IDENTITY_INVALID", "ENDPOINT_PIN_MISMATCH", "CONFIGURATION_INVALID", "CONNECT_IP_REJECTED",
        "PHYSICAL_DNS_UNAVAILABLE", "PHYSICAL_IPV4_UNAVAILABLE", "PHYSICAL_IPV6_UNAVAILABLE", "PHYSICAL_NETWORK_CHANGED",
        "SOCKET_PROTECTION_FAILED", "SOCKET_AFFINITY_INVALID", "TUN_ADDRESS_MISSING", "ADDRESS_ASSIGNMENT_INVALID",
        "ENDPOINT_PIN_REFRESH_FAILED", "ENDPOINT_PIN_RETRY_FAILED", "PMTU_REVALIDATION_EXHAUSTED")
    fun safe(value: String?): String = value?.takeIf { it in known || it.matches(Regex("ENGINE_START_-?[0-9]{1,3}|REGISTER_HTTP_[0-9]{3}")) } ?: "CONNECTION_FAILED"
}
