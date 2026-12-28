package ai.mohammad.assistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.abs

class BubbleService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_LISTEN = "ai.mohammad.assistant.LISTEN"
        const val ACTION_SPEAK_TEST = "ai.mohammad.assistant.SPEAK_TEST"
        private const val CHANNEL = "mohammad_ai_assistant"
        private const val NOTIFICATION_ID = 731
    }
    private var wm: WindowManager? = null
    private var bubble: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var lastTapAt = 0L
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var listening = false
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        if (!getSharedPreferences("mohammad_ai", MODE_PRIVATE).getBoolean("enabled", false) ||
            !Settings.canDrawOverlays(this)) { stopSelf(); return }
        createNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            try { startForeground(NOTIFICATION_ID, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }
            catch (_: Exception) { startForeground(NOTIFICATION_ID, notification()) }
        } else startForeground(NOTIFICATION_ID, notification())
        showBubble()
    }

    private fun createNotification() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "محمد AI", NotificationManager.IMPORTANCE_LOW))
        }
    }
    private fun notification(): Notification {
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return b.setContentTitle("محمد AI فعال است").setContentText("برای فرمان صوتی روی حباب دو بار بزن.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setOngoing(true).build()
    }

    private fun showBubble() {
        if (!Settings.canDrawOverlays(this)) return
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        bubble = TextView(this).apply {
            text = "✦\nمحمد AI"
            textSize = 12f; gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(17, 14, 17, 14)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF16BFA5.toInt(), 0xFF3155D9.toInt(), 0xFF171C32.toInt())).apply {
                shape = GradientDrawable.OVAL
                setStroke(2, 0xFF8DF4E4.toInt())
            }
            elevation = 18f
            setOnTouchListener { _, event ->
                val p = params ?: return@setOnTouchListener false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX; downY = event.rawY; startX = p.x; startY = p.y; moved = false; true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downX).toInt(); val dy = (event.rawY - downY).toInt()
                        if (abs(dx) > 8 || abs(dy) > 8) moved = true
                        if (moved) { p.x = (startX - dx).coerceAtLeast(0); p.y = (startY + dy).coerceAtLeast(0); try { wm?.updateViewLayout(this, p) } catch (_: Exception) {} }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastTapAt in 1L..600L) { lastTapAt = 0L; beginListening() } else lastTapAt = now
                        }
                        true
                    }
                    else -> true
                }
            }
        }
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams( dp(76), dp(76), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; x = dp(12) }
        try { wm?.addView(bubble, params) } catch (_: Exception) { stopSelf() }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!getSharedPreferences("mohammad_ai", MODE_PRIVATE).getBoolean("enabled", false)) { stopSelf(); return START_NOT_STICKY }
        when (intent?.action) {
            ACTION_LISTEN -> beginListening()
            ACTION_SPEAK_TEST -> speak("سلام، من محمد ای آی هستم. آماده‌ام.")
        }
        return START_STICKY
    }

    private fun beginListening() {
        if (!getSharedPreferences("mohammad_ai", MODE_PRIVATE).getBoolean("enabled", false)) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            speak("اجازه میکروفون داده نشده است."); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speak("سرویس تشخیص گفتار روی گوشی در دسترس نیست."); return
        }
        try {
            recognizer?.cancel(); recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { listening = true; bubble?.text = "🎙\nگوش می‌دم" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false; bubble?.text = "✦\nمحمد AI" }
                override fun onError(error: Int) {
                    listening = false; bubble?.text = "✦\nمحمد AI"
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "صدایی نشنیدم. دوباره دو بار روی حباب بزن."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "سرویس تشخیص گفتار به اینترنت نیاز دارد یا در دسترس نیست."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "اجازه میکروفون لازم است."
                        else -> "تشخیص صدا ناموفق بود. دوباره تلاش کن."
                    }
                    speak(msg)
                }
                override fun onResults(results: Bundle?) {
                    listening = false; bubble?.text = "✦\nمحمد AI"
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isBlank()) speak("فرمانی دریافت نکردم.") else handleCommand(spoken)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer?.startListening(request)
            bubble?.text = "🎙\nآماده‌ام"
        } catch (_: Exception) {
            listening = false; bubble?.text = "✦\nمحمد AI"; speak("شروع گوش دادن ممکن نشد.")
        }
    }

    private fun norm(s: String) = s.lowercase(Locale.ROOT)
        .replace("ي", "ی").replace("ك", "ک").replace("‌", " ")
        .replace(Regex("[\\u064B-\\u065F]"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex("\\s+"), " ")

    private fun handleCommand(raw: String) {
        var q = norm(raw)
        listOf("لطفا", "لطفاً", "خواهش میکنم", "می شه", "میشه", "برو توی", "برو تو", "برو داخل", "وارد شو به", "باز کن", "اجرا کن", "برنامه", "اپلیکیشن", "اپ").forEach {
            q = q.replace(norm(it), " ")
        }
        q = norm(q)
        if (q.isBlank()) { speak("اسم برنامه را متوجه نشدم."); return }

        // Resolve ChatGPT explicitly before relying on launcher-label discovery.
        // Speech engines may return several Persian spellings for the same name.
        val compact = q.replace(" ", "")
        val asksForChatGpt = compact.contains("چتجیپی تی".replace(" ", "")) ||
            compact.contains("چتجیپیتی") || compact.contains("چتجیپی") ||
            compact.contains("chatgpt") || compact.contains("چتجیپی تی")
        if (asksForChatGpt) {
            val chatGptIntent = packageManager.getLaunchIntentForPackage("com.openai.chatgpt")
            if (chatGptIntent != null) {
                chatGptIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                try {
                    startActivity(chatGptIntent)
                    speak("چشم، چت جی پی تی را باز می‌کنم.")
                } catch (_: Exception) {
                    speak("باز کردن چت جی پی تی ممکن نشد.")
                }
                return
            }
            speak("برنامه چت جی پی تی روی گوشی نصب نیست.")
            return
        }

        val aliases = mapOf(
            "چت جی پی تی" to listOf("chatgpt", "openai"),
            "چت جی پی تی فارسی" to listOf("chatgpt"),
            "چت جی پی تی" to listOf("chatgpt"),
            "چت جیپیتی" to listOf("chatgpt"),
            "واتساپ" to listOf("whatsapp"), "واتس اپ" to listOf("whatsapp"),
            "اینستا" to listOf("instagram"), "اینستاگرام" to listOf("instagram"),
            "تلگرام" to listOf("telegram"), "یوتیوب" to listOf("youtube"),
            "کروم" to listOf("chrome"), "گوگل کروم" to listOf("chrome"),
            "جیمیل" to listOf("gmail"), "نقشه" to listOf("maps"),
            "گوگل مپ" to listOf("maps"), "تیک تاک" to listOf("tiktok"),
            "فیس بوک" to listOf("facebook"), "گالری" to listOf("gallery"),
            "دوربین" to listOf("camera"), "تنظیمات" to listOf("settings"),
            "فایل منیجر" to listOf("files"), "فایل ها" to listOf("files")
        )
        val candidates = try {
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            packageManager.queryIntentActivities(query, 0)
        } catch (_: Exception) { emptyList() }
        data class Candidate(val pkg: String, val label: String, val key: String)
        val apps = candidates.mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            val label = try { ri.loadLabel(packageManager).toString() } catch (_: Exception) { pkg }
            Candidate(pkg, norm(label), norm("$pkg ${pkg.substringAfterLast('.')}"))
        }.distinctBy { it.pkg }
        val aliasTargets = aliases.filterKeys { q == norm(it) || q.contains(norm(it)) || norm(it).contains(q) }
            .flatMap { it.value }.map { norm(it) }
        val chosen = apps.firstOrNull { a ->
            val direct = q == a.label || q == a.key || a.label.contains(q) || a.key.contains(q) || q.contains(a.label)
            val alias = aliasTargets.any { a.label.contains(it) || a.key.contains(it) }
            direct || alias
        } ?: apps.firstOrNull { a ->
            val words = q.split(" ").filter { it.length > 2 }
            words.isNotEmpty() && words.count { a.label.contains(it) || a.key.contains(it) } >= words.size
        }
        if (chosen == null) {
            speak("برنامه با نام «$raw» پیدا نشد. اسم دقیق‌ترش را بگو.")
            return
        }
        try {
            val launch = packageManager.getLaunchIntentForPackage(chosen.pkg)
            if (launch == null) { speak("برای این برنامه دکمه باز کردن پیدا نشد."); return }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            speak("چشم، ${chosen.label} را باز می‌کنم.")
            startActivity(launch)
        } catch (_: Exception) { speak("باز کردن برنامه ممکن نشد. ممکن است گوشی اجازه اجرا ندهد.") }
    }

    private fun speak(message: String) {
        if (tts?.isSpeaking == true) tts?.stop()
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "mohammad_ai_${SystemClock.elapsedRealtime()}")
    }
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("fa", "IR"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale("fa"))
            }
        }
    }
    override fun onDestroy() {
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        bubble?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        bubble = null; tts?.shutdown()
        try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID) } catch (_: Exception) {}
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
