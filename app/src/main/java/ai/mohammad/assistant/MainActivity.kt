package ai.mohammad.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*
 
class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("mohammad_ai", MODE_PRIVATE) }
    private lateinit var state: TextView
    private lateinit var enabledSwitch: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        if (intent.getBooleanExtra("start_voice", false)) {
            // Voice activation is handled by the floating service; do not reopen this screen.
            requestListening()
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 28)
            setBackgroundColor(0xFF10131B.toInt())
        }
        root.addView(TextView(this).apply {
            text = "محمد AI"
            textSize = 32f
            setTextColor(0xFFFFFFFF.toInt())
        })
        root.addView(TextView(this).apply {
            text = "دستیار فرمان صوتی فارسی"
            textSize = 16f
            setTextColor(0xFFB8C2D8.toInt())
            setPadding(0, 8, 0, 24)
        })
        enabledSwitch = Switch(this).apply {
            text = "فعال‌سازی حباب شناور"
            setTextColor(0xFFFFFFFF.toInt())
            isChecked = prefs.getBoolean("enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("enabled", checked).apply()
                if (checked) ensureBubble() else stopService(Intent(this@MainActivity, BubbleService::class.java))
                refreshState()
            }
        }
        root.addView(enabledSwitch)
        state = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFB8C2D8.toInt())
            setPadding(0, 16, 0, 18)
        }
        root.addView(state)
        root.addView(button("شروع گوش‌دادن") { requestListening() })
        root.addView(button("مجوز نمایش حباب") { requestOverlay() })
        root.addView(button("آزمایش صدای فارسی") {
            startService(Intent(this, BubbleService::class.java).setAction(BubbleService.ACTION_SPEAK_TEST))
        })
        root.addView(TextView(this).apply {
            text = "برای فرمان دادن، روی حباب محمد AI دو بار سریع بزن. برنامه‌های انگلیسی و نام فارسی آن‌ها پشتیبانی می‌شوند. این نسخه به مخاطبین، تماس‌ها یا پیامک‌ها دسترسی نمی‌گیرد و هیچ تماس یا پیامی انجام نمی‌دهد."
            textSize = 14f
            setTextColor(0xFFE0E6F0.toInt())
            setPadding(0, 24, 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(root) })
        refreshState()
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private fun refreshState() {
        state.text = if (prefs.getBoolean("enabled", false)) "وضعیت: روشن" else "وضعیت: خاموش"
    }

    private fun ensureBubble() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            requestOverlay()
            return
        }
        startService(Intent(this, BubbleService::class.java))
    }

    private fun requestOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), 12)
        } else Toast.makeText(this, "مجوز حباب فعال است", Toast.LENGTH_SHORT).show()
    }

    private fun requestListening() {
        if (!prefs.getBoolean("enabled", false)) {
            Toast.makeText(this, "ابتدا حباب را روشن کن", Toast.LENGTH_SHORT).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11)
            return
        }
        startService(Intent(this, BubbleService::class.java).setAction(BubbleService.ACTION_LISTEN))
        moveTaskToBack(true)
    }

    @Deprecated("Legacy result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 12 && prefs.getBoolean("enabled", false)) ensureBubble()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 11 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && prefs.getBoolean("enabled", false)) ensureBubble()
    }
}
