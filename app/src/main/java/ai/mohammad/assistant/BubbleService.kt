package ai.mohammad.assistant

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class BubbleService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_LISTEN = "ai.mohammad.assistant.LISTEN"
        const val ACTION_SPEAK_TEST = "ai.mohammad.assistant.SPEAK_TEST"
    }

    private var wm: WindowManager? = null
    private var bubble: TextView? = null
    private var lastTapAt = 0L
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var listening = false

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        bubble = TextView(this).apply {
            text = "محمد\nAI"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF171923.toInt())
            setPadding(20, 14, 20, 14)
            elevation = 12f
            setOnClickListener {
                val now = SystemClock.elapsedRealtime()
                if (now - lastTapAt in 1..550) {
                    lastTapAt = 0L
                    beginListening()
                } else lastTapAt = now
            }
        }
        @Suppress("DEPRECATION")
        val windowType = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 18
        }
        try { wm?.addView(bubble, params) } catch (_: Exception) { stopSelf() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_LISTEN -> beginListening()
            ACTION_SPEAK_TEST -> speak("سلام، من محمد ای آی هستم.")
        }
        return START_STICKY
    }

    private fun beginListening() {
        if (getSharedPreferences("mohammad_ai", MODE_PRIVATE).getBoolean("enabled", false).not()) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            speak("برای فرمان صوتی، اجازه میکروفون لازم است.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speak("سرویس تشخیص گفتار روی گوشی نصب یا فعال نیست.")
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { sr ->
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) { listening = true; bubble?.text = "گوش\nمی‌دم" }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { listening = false; bubble?.text = "محمد\nAI" }
                    override fun onError(error: Int) {
                        listening = false
                        bubble?.text = "محمد\nAI"
                        speak(if (error == SpeechRecognizer.ERROR_NO_MATCH) "متوجه نشدم، دوباره بگو." else "تشخیص صدا انجام نشد. دوباره تلاش کن.")
                    }
                    override fun onResults(results: android.os.Bundle?) {
                        listening = false
                        bubble?.text = "محمد\nAI"
                        val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (phrase.isNotBlank()) handleCommand(phrase) else speak("فرمانی دریافت نکردم.")
                    }
                    override fun onPartialResults(partialResults: android.os.Bundle?) {}
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                })
                val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }
                sr.startListening(request)
            }
        } catch (_: Exception) {
            listening = false
            bubble?.text = "محمد\nAI"
            speak("شروع تشخیص گفتار ممکن نشد.")
        }
    }

    private fun normalize(value: String): String = value.lowercase(Locale("fa", "IR"))
        .replace("ي", "ی").replace("ك", "ک")
        .replace(Regex("[\\u064B-\\u065F]"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun handleCommand(raw: String) {
        val command = normalize(raw)
        if (command.contains("خاموش شو") || command == "خاموش") {
            getSharedPreferences("mohammad_ai", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            speak("دستیار خاموش شد.")
            stopSelf()
            return
        }
        val prefixes = listOf("لطفا", "لطفاً", "برو تو", "برو داخل", "وارد شو به", "باز کن", "اجرا کن", "برنامه")
        var target = command
        prefixes.forEach { target = target.replace(it, " ") }
        target = normalize(target)
        val aliases = mapOf(
            "چت جی پی تی" to listOf("chatgpt", "openai"),
            "چت جی پی تی" to listOf("chatgpt", "openai"),
            "گوگل کروم" to listOf("chrome", "google chrome"),
            "کروم" to listOf("chrome", "google chrome"),
            "واتساپ" to listOf("whatsapp"),
            "اینستاگرام" to listOf("instagram"),
            "تلگرام" to listOf("telegram"),
            "یوتیوب" to listOf("youtube"),
            "جیمیل" to listOf("gmail"),
            "نقشه" to listOf("maps", "google maps"),
            "فیس بوک" to listOf("facebook"),
            "تیک تاک" to listOf("tiktok")
        )
        val englishAliases = mapOf(
            "chatgpt" to listOf("چت جی پی تی", "چت جی‌پی‌تی"),
            "whatsapp" to listOf("واتساپ", "واتس اپ"),
            "instagram" to listOf("اینستاگرام"),
            "telegram" to listOf("تلگرام"),
            "youtube" to listOf("یوتیوب"),
            "chrome" to listOf("کروم", "گوگل کروم"),
            "gmail" to listOf("جیمیل")
        )
        val pm = packageManager
        val apps = try { pm.getInstalledApplications(PackageManager.GET_META_DATA) } catch (_: Exception) { emptyList() }
        val found = apps.firstOrNull { app ->
            val launchIntent = pm.getLaunchIntentForPackage(app.packageName)
            if (launchIntent == null) false else {
                val labelFa = normalize(pm.getApplicationLabel(app).toString())
                val packageName = normalize(app.packageName.replace(".", " "))
                val labelEn = normalize(app.packageName.substringAfterLast("."))
                val nameMatches = target.isNotBlank() && (
                    labelFa.contains(target) || target.contains(labelFa) ||
                    packageName.contains(target) || target.contains(packageName) ||
                    labelEn.contains(target) || target.contains(labelEn)
                )
                val aliasMatch = aliases.any { (fa, en) ->
                    (target.contains(normalize(fa)) || normalize(fa).contains(target)) &&
                        en.any { packageName.contains(normalize(it)) || labelEn.contains(normalize(it)) }
                } || englishAliases.any { (en, fa) ->
                    target.contains(normalize(en)) &&
                        fa.any { labelFa.contains(normalize(it)) || packageName.contains(normalize(en)) }
                }
                nameMatches || aliasMatch
            }
        }
        if (found == null) {
            speak("برنامه را پیدا نکردم. نام فارسی یا انگلیسی آن را بگو.")
            return
        }
        try {
            val launch = pm.getLaunchIntentForPackage(found.packageName)
            launch?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch != null) {
                speak("چشم، بازش می‌کنم.")
                startActivity(launch)
            } else speak("این برنامه قابلیت باز شدن مستقیم ندارد.")
        } catch (_: Exception) { speak("باز کردن برنامه ممکن نشد.") }
    }

    private fun speak(message: String) {
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "mohammad_ai")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.setLanguage(Locale("fa", "IR"))
    }

    override fun onDestroy() {
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        bubble?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        bubble = null
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
