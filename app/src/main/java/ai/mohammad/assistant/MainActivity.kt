package ai.mohammad.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("mohammad_ai", MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var toggle: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        if (intent?.getBooleanExtra("start_voice", false) == true) startListening()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun panel() = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.rgb(29, 37, 57), Color.rgb(17, 23, 39))).apply { cornerRadius = dp(22).toFloat() }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textDirection = View.TEXT_DIRECTION_RTL
        }

    private fun buildScreen() {
        val bg = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
            setBackgroundColor(Color.rgb(9, 13, 24))
        }
        bg.addView(text("محمد AI", 32f, Color.WHITE, true))
        bg.addView(text("دستیار هوشمند صوتی فارسی", 15f, Color.rgb(150, 180, 220)).apply {
            setPadding(0, dp(5), 0, dp(22))
        })
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(20), dp(20), dp(20))
            background = panel()
        }
        hero.addView(text("✦  مرکز فرماندهی", 18f, Color.WHITE, true))
        status = text("", 15f, Color.rgb(116, 235, 190))
        status.setPadding(0, dp(12), 0, dp(8))
        hero.addView(status)
        toggle = Switch(this).apply {
            text = "فعال بودن دستیار و حباب شناور"
            textSize = 15f; setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("enabled", false)
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("enabled", on).apply()
                if (on) enableAssistant() else {
                    stopService(Intent(this@MainActivity, BubbleService::class.java))
                    refresh()
                }
            }
        }
        hero.addView(toggle)
        bg.addView(hero)
        addSpace(bg, 18)
        bg.addView(text("فرمان سریع", 19f, Color.WHITE, true))
        addSpace(bg, 8)
        bg.addView(actionCard("🎙", "شروع فرمان صوتی", "فقط یک بار شروع کن؛ بعد از هر فرمان، محمد AI دوباره گوش می‌دهد و می‌توانی پشت سر هم برنامه و کانال را صدا بزنی.") { startListening() })
        addSpace(bg, 10)
        bg.addView(actionCard("◉", "فعال‌سازی حباب شناور", "حباب متحرک را روی صفحه نمایش بده") {
            if (!toggle.isChecked) toggle.isChecked = true else enableAssistant()
        })
        addSpace(bg, 10)
        bg.addView(actionCard("🔊", "آزمایش صدای فارسی", "صدای دستیار را امتحان کن") {
            if (toggle.isChecked) startService(Intent(this, BubbleService::class.java).setAction(BubbleService.ACTION_SPEAK_TEST))
            else Toast.makeText(this, "ابتدا دستیار را روشن کن", Toast.LENGTH_SHORT).show()
        })
        addSpace(bg, 18)
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(16)); background = panel()
        }
        info.addView(text("چطور از محمد AI استفاده کنم؟", 16f, Color.WHITE, true))
        info.addView(text("۱) دستیار را روشن کن و اجازه میکروفون و نمایش روی برنامه‌ها را بده.\n۲) حباب محمد AI روی صفحه ظاهر می‌شود.\n۳) دو بار سریع روی حباب بزن و بگو: «برو تو ChatGPT» یا «واتساپ را باز کن».\n\nبرای شروع مکالمه فقط یک بار روی حباب دوبار بزن یا دکمه شروع فرمان صوتی را انتخاب کن. بعد از هر فرمان، محمد AI دوباره گوش می‌دهد؛ مثلاً بگو «ایتا را باز کن» و سپس «کانال امام حسین را باز کن». برای پایان دادن بگو «محمد، گوش دادن را متوقف کن». فرمان‌ها با روش‌های امن اندروید اجرا می‌شوند. پیام و تماس فقط به شکل پیش‌نویس یا صفحه شماره‌گیری باز می‌شوند و ارسال/تماس نهایی با تأیید توست. کانال‌های عمومی از طریق جست‌وجو پیدا می‌شوند؛ عضویت خودکار انجام نمی‌شود.", 14f, Color.rgb(205, 214, 231)).apply {
            setPadding(0, dp(10), 0, 0); setLineSpacing(dp(4).toFloat(), 1f)
        })
        bg.addView(info)
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(bg) })
        refresh()
    }

    private fun addSpace(parent: LinearLayout, height: Int) {
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height)))
    }

    private fun actionCard(icon: String, title: String, detail: String, action: () -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14)); background = panel()
            addView(text(icon, 25f, Color.rgb(104, 220, 190), true).apply { setPadding(0, 0, dp(14), 0) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(text(title, 16f, Color.WHITE, true))
            col.addView(text(detail, 12f, Color.rgb(174, 188, 211)).apply { setPadding(0, dp(4), 0, 0) })
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            isClickable = true; setOnClickListener { action() }
        }

    private fun refresh() {
        status.text = if (prefs.getBoolean("enabled", false)) "● آماده‌به‌کار" else "○ دستیار خاموش است"
    }

    private fun enableAssistant() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11); return
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 13); return
        }
        // Camera permission is optional for normal assistant use, but is requested here
        // so flashlight commands can work later without sending the user to Settings.
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 14); return
        }
        if (!Settings.canDrawOverlays(this)) {
            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), 12); return
        }
        try {
            val i = Intent(this, BubbleService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            refresh()
        } catch (_: Exception) {
            Toast.makeText(this, "اجرای دستیار ممکن نشد؛ دوباره تلاش کن.", Toast.LENGTH_LONG).show()
        }
    }

    private fun startListening() {
        if (!prefs.getBoolean("enabled", false)) {
            Toast.makeText(this, "اول دستیار را روشن کن", Toast.LENGTH_SHORT).show(); return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            !Settings.canDrawOverlays(this)) { enableAssistant(); return }
        try {
            val i = Intent(this, BubbleService::class.java).setAction(BubbleService.ACTION_LISTEN)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            moveTaskToBack(true)
        } catch (_: Exception) {
            Toast.makeText(this, "شروع گوش‌دادن ممکن نشد.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun continueEnableAfterOptionalCamera() {
        if (!Settings.canDrawOverlays(this)) {
            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), 12)
            return
        }
        try {
            val i = Intent(this, BubbleService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            refresh()
        } catch (_: Exception) {
            Toast.makeText(this, "اجرای دستیار ممکن نشد؛ دوباره تلاش کن.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Legacy result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 12 && prefs.getBoolean("enabled", false)) enableAssistant()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 14) {
            // Flashlight access is optional: keep enabling the assistant even if denied.
            if (prefs.getBoolean("enabled", false)) continueEnableAfterOptionalCamera()
            return
        }
        if ((requestCode == 11 || requestCode == 13) && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            if (prefs.getBoolean("enabled", false)) enableAssistant()
        }
    }

    override fun onResume() { super.onResume(); if (::status.isInitialized) refresh() }
}
