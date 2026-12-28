package ai.mohammad.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.database.Cursor
import android.provider.ContactsContract
import android.widget.*
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var status: TextView
    private lateinit var toggle: Switch
    private var tts: TextToSpeech? = null
    private val prefs by lazy { getSharedPreferences("mohammad_ai", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildUi()
        if (prefs.getBoolean("enabled", false)) startBubbleIfPossible()
        if (intent.getBooleanExtra("start_voice", false)) window.decorView.postDelayed({ startListening() }, 500)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.getBooleanExtra("start_voice", false) == true) {
            window.decorView.postDelayed({ startListening() }, 300)
        }
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 28)
            setBackgroundColor(0xFF10131B.toInt())
        }
        page.addView(TextView(this).apply {
            text = "محمد AI"
            textSize = 32f
            setTextColor(0xFFFFFFFF.toInt())
        })
        page.addView(TextView(this).apply {
            text = "دستیار صوتی هوشمند فارسی"
            textSize = 15f
            setTextColor(0xFFB8C2D8.toInt())
            setPadding(0, 6, 0, 22)
        })
        toggle = Switch(this).apply {
            text = "فعال‌سازی دستیار و حباب شناور"
            setTextColor(0xFFFFFFFF.toInt())
            isChecked = prefs.getBoolean("enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("enabled", checked).apply()
                if (checked) startBubbleIfPossible()
                else stopService(Intent(this@MainActivity, BubbleService::class.java))
                refreshStatus()
            }
        }
        page.addView(toggle)
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFB8C2D8.toInt())
            setPadding(0, 12, 0, 20)
        }
        page.addView(status)
        page.addView(actionButton("شروع فرمان صوتی") { startListening() })
        page.addView(actionButton("دادن مجوز حباب شناور") { requestOverlay() })
        page.addView(actionButton("آزمایش صدای فارسی") { speak("سلام! من محمد ای‌آی هستم. آماده‌ام کمکت کنم.") })
        page.addView(TextView(this).apply {
            text = "امکانات: فرمان صوتی فارسی، بازکردن برنامه‌ها، جست‌وجوی مخاطب و آماده‌سازی تماس یا پیام با تأیید شما. تشخیص گفتار و صدای فارسی به سرویس‌ها و بسته‌های صوتی نصب‌شده روی گوشی بستگی دارد."
            textSize = 14f
            setTextColor(0xFFE0E6F0.toInt())
            setPadding(0, 22, 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(page) })
        refreshStatus()
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private fun refreshStatus() {
        status.text = if (prefs.getBoolean("enabled", false)) "وضعیت: روشن" else "وضعیت: خاموش"
    }

    private fun startBubbleIfPossible() {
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

    fun startListening() {
        if (!prefs.getBoolean("enabled", false)) {
            Toast.makeText(this, "ابتدا دستیار را روشن کنید", Toast.LENGTH_SHORT).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "محمد AI گوش می‌دهد؛ فرمانت را بگو")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            startActivityForResult(intent, 21)
        } catch (_: Exception) {
            speak("سرویس تشخیص گفتار روی گوشی پیدا نشد.")
        }
    }

    @Deprecated("Legacy result API used for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 12 && prefs.getBoolean("enabled", false)) startBubbleIfPossible()
        if (requestCode == 21 && resultCode == RESULT_OK) {
            val words = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val command = words?.firstOrNull().orEmpty()
            if (command.isNotBlank()) handleCommand(command)
        }
    }

    private fun handleCommand(raw: String) {
        val c = raw.lowercase(Locale("fa", "IR"))
        when {
            c.contains("باز کن") || c.contains("اجرا کن") -> openApp(c)
            c.contains("تماس") || c.contains("زنگ بزن") -> prepareCall(c)
            c.contains("پیام") || c.contains("اس ام اس") -> prepareSms(c)
            c.contains("مخاطب") || c.contains("شماره") -> findContact(c)
            c.contains("سلام") || c.contains("خوبی") -> speak("سلام! من آماده‌ام.")
            else -> speak("فرمان را شنیدم، اما هنوز برای این کار مهارت مشخصی ندارم.")
        }
    }

    private fun openApp(command: String) {
        val pm = packageManager
        val launchables = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val match = launchables.firstOrNull {
            val label = pm.getApplicationLabel(it).toString().lowercase(Locale("fa", "IR"))
            label.isNotBlank() && command.contains(label) && pm.getLaunchIntentForPackage(it.packageName) != null
        }
        if (match == null) {
            speak("برنامه مورد نظر را پیدا نکردم.")
            return
        }
        val launch = pm.getLaunchIntentForPackage(match.packageName)
        if (launch != null) {
            speak("برنامه را باز می‌کنم.")
            startActivity(launch)
        }
    }

    private fun extractName(command: String): String {
        val removals = listOf("لطفا", "لطفاً", "به", "با", "تماس", "زنگ", "بزن", "پیام", "اس ام اس", "مخاطب", "شماره", "پیدا کن", "باز کن", "برای")
        var name = command
        removals.forEach { name = name.replace(it, " ") }
        return name.replace(Regex("\\s+"), " ").trim()
    }

    private fun lookupNumber(name: String): Pair<String, String>? {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 13)
            return null
        }
        val cursor: Cursor? = contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        )
        cursor.use { cur ->
            while (cur != null && cur.moveToNext()) {
                val n = cur.getString(0) ?: ""
                val number = cur.getString(1) ?: ""
                if (name.isBlank() || n.contains(name, true) || name.contains(n, true)) return n to number
            }
        }
        return null
    }

    private fun findContact(command: String) {
        val found = lookupNumber(extractName(command))
        if (found == null) speak("مخاطبی پیدا نشد یا اجازه مخاطبین لازم است.")
        else speak("مخاطب ${found.first} پیدا شد. شماره ${found.second}")
    }

    private fun prepareCall(command: String) {
        val found = lookupNumber(extractName(command))
        if (found == null) {
            speak("مخاطب پیدا نشد یا اجازه مخاطبین لازم است.")
            return
        }
        AlertDialogHelper.confirm(this, "تماس با ${found.first}", "شماره ${found.second} را شماره‌گیری کنم؟") {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(found.second)}")))
        }
    }

    private fun prepareSms(command: String) {
        val found = lookupNumber(extractName(command))
        if (found == null) {
            speak("مخاطب پیدا نشد یا اجازه مخاطبین لازم است.")
            return
        }
        AlertDialogHelper.confirm(this, "پیام به ${found.first}", "برنامه پیامک را باز کنم؟ پیام را خودت بررسی و ارسال کن.") {
            startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(found.second)}")))
        }
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mohammad_ai")
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val language = tts?.setLanguage(Locale("fa", "IR"))
            if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
                Toast.makeText(this, "برای صدای فارسی باید داده گفتار فارسی را در تنظیمات گوشی نصب کنی.", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
