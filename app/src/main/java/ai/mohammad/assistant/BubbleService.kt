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
import android.media.AudioManager
import android.view.KeyEvent
import android.net.Uri
import java.net.URLEncoder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
    private var recognitionStarting = false
    private var continuousListening = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val restartListening = Runnable { if (continuousListening && getSharedPreferences("mohammad_ai", MODE_PRIVATE).getBoolean("enabled", false)) beginListening() }
    private var lastOpenedPlatform: String? = null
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
                            if (listening || recognitionStarting || continuousListening) {
                                lastTapAt = 0L
                            } else {
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastTapAt in 1L..850L) {
                                    lastTapAt = 0L
                                    beginListening()
                                } else {
                                    lastTapAt = now
                                    bubble?.text = "✦\nیک بار دیگر"
                                }
                            }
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
            ACTION_LISTEN -> { continuousListening = true; beginListening() }
            ACTION_SPEAK_TEST -> speak("سلام، من محمد ای آی هستم. آماده‌ام.")
        }
        return START_STICKY
    }

    private fun beginListening() {
        continuousListening = true
        mainHandler.removeCallbacks(restartListening)
        if (!getSharedPreferences("mohammad_ai", MODE_PRIVATE).getBoolean("enabled", false)) return
        if (listening || recognitionStarting) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            continuousListening = false
            bubble?.text = "✦\nمیکروفون؟"
            speak("اجازه میکروفون داده نشده است.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            continuousListening = false
            bubble?.text = "✦\nخطای صدا"
            speak("سرویس تشخیص گفتار روی گوشی در دسترس نیست.")
            return
        }
        recognitionStarting = true
        bubble?.text = "🎙\nدر حال اتصال"
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    recognitionStarting = false
                    listening = true
                    bubble?.text = "🎙\nگوش می‌دم"
                }
                override fun onBeginningOfSpeech() {
                    listening = true
                    bubble?.text = "🎙\nدارم می‌شنوم"
                }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { bubble?.text = "⌛\nدر حال بررسی" }
                override fun onError(error: Int) {
                    listening = false
                    recognitionStarting = false
                    bubble?.text = if (continuousListening) "🎙\nدوباره گوش می‌دم" else "✦\nمحمد AI"
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> scheduleNextListen(450)
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleNextListen(2500)
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            continuousListening = false
                            speak("اجازه میکروفون لازم است.")
                        }
                        else -> scheduleNextListen(1800)
                    }
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    recognitionStarting = false
                    bubble?.text = "⌛\nدر حال اجرا"
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isBlank()) scheduleNextListen(500) else {
                        handleCommand(spoken)
                        scheduleNextListen(3500)
                    }
                    bubble?.postDelayed({ if (!listening && !recognitionStarting && !continuousListening) bubble?.text = "✦\nمحمد AI" }, 1800)
                    try { recognizer?.destroy() } catch (_: Exception) {}
                    recognizer = null
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer?.startListening(request)
        } catch (_: Exception) {
            listening = false
            recognitionStarting = false
            bubble?.text = "✦\nمحمد AI"
            speak("شروع گوش دادن ممکن نشد. سرویس تشخیص گفتار گوشی را بررسی کن.")
            try { recognizer?.destroy() } catch (_: Exception) {}
            recognizer = null
        }
    }

    private fun scheduleNextListen(delayMs: Long) {
        if (!continuousListening) return
        mainHandler.removeCallbacks(restartListening)
        mainHandler.postDelayed(restartListening, delayMs)
    }

    private fun norm(s: String) = s.lowercase(Locale.ROOT)
        .replace("ي", "ی").replace("ك", "ک").replace("ۀ", "ه").replace("ة", "ه")
        .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
        .replace(Regex("[\\u200c\\u200f\\u202a-\\u202e]"), " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim().replace(Regex("\\s+"), " ")

    private fun handleCommand(raw: String) {
        val normalized = norm(raw)
        if (normalized.contains("توقف گوش دادن") || normalized == "محمد توقف" ||
            normalized == "دستیار توقف" || normalized.contains("دیگه گوش نده")) {
            continuousListening = false
            mainHandler.removeCallbacks(restartListening)
            speak("باشه، گوش دادن پیوسته را متوقف کردم. هر وقت خواستی دوباره شروع کن.")
            return
        }
        if (handleAdvancedCommand(raw)) return
        val commandWords = setOf(
            "لطفا", "خواهش", "میشه", "می شه", "میخواهم", "میخوام",
            "برو", "بیا", "داخل", "توی", "تو", "به", "وارد", "شو", "بش",
            "باز", "کن", "بازکن", "بازش", "اجرا", "اجراکن", "برنامه",
            "اپ", "اپلیکیشن", "رو", "را", "برای", "من"
        )
        val words = norm(raw).split(" ").filter { it.isNotBlank() && it !in commandWords }
        val q = words.joinToString(" ")
        if (q.isBlank()) {
            speak("اسم برنامه را متوجه نشدم. مثلاً بگو ایتا را باز کن.")
            return
        }
        val compact = q.replace(" ", "")
        val chatGptAsked = compact.contains("chatgpt") || compact.contains("چتجیپی") || compact.contains("چتجیپیتی")
        if (chatGptAsked) { launchPackage("com.openai.chatgpt", "چت جی پی تی"); return }

        val aliases = mapOf(
            "ایتا" to listOf("eitaa", "ir.eitaa"),
            "واتساپ" to listOf("whatsapp"), "واتس اپ" to listOf("whatsapp"),
            "اینستا" to listOf("instagram"), "اینستاگرام" to listOf("instagram"),
            "تلگرام" to listOf("telegram"), "یوتیوب" to listOf("youtube"),
            "کروم" to listOf("chrome"), "گوگل کروم" to listOf("chrome"),
            "جیمیل" to listOf("gmail"), "نقشه" to listOf("maps"),
            "گوگل مپ" to listOf("maps"), "تیک تاک" to listOf("tiktok"),
            "فیس بوک" to listOf("facebook"), "گالری" to listOf("gallery", "photos"),
            "دوربین" to listOf("camera"), "تنظیمات" to listOf("settings"),
            "فایل منیجر" to listOf("files"), "فایل ها" to listOf("files"),
            "بله" to listOf("bale"), "روبیکا" to listOf("rubika"),
            "سروش" to listOf("soroush"), "گپ" to listOf("gap"),
            "آپارات" to listOf("aparat"), "دیوار" to listOf("divar"),
            "اسنپ" to listOf("snapp"), "دیجی کالا" to listOf("digikala")
        )
        val candidates = try {
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            packageManager.queryIntentActivities(query, PackageManager.MATCH_ALL)
        } catch (_: Exception) { emptyList() }
        data class Candidate(val pkg: String, val label: String, val key: String, val className: String)
        val apps = candidates.mapNotNull { ri ->
            val info = ri.activityInfo ?: return@mapNotNull null
            val label = try { ri.loadLabel(packageManager).toString() } catch (_: Exception) { info.packageName }
            Candidate(info.packageName, norm(label), norm(info.packageName), info.name)
        }.distinctBy { it.pkg }
        val aliasTargets = aliases.entries
            .filter { (fa, _) -> norm(fa) == q || q.contains(norm(fa)) || norm(fa).contains(q) }
            .flatMap { it.value }.map { norm(it) }
        fun editDistance(a: String, b: String): Int {
            if (a == b) return 0
            if (a.isEmpty()) return b.length
            if (b.isEmpty()) return a.length
            var previous = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val current = IntArray(b.length + 1)
                current[0] = i + 1
                for (j in b.indices) {
                    val cost = if (a[i] == b[j]) 0 else 1
                    current[j + 1] = minOf(current[j] + 1, previous[j + 1] + 1, previous[j] + cost)
                }
                previous = current
            }
            return previous[b.length]
        }
        fun score(app: Candidate): Int {
            val searchable = app.label + " " + app.key
            if (q == app.label) return 1200
            if (q.length >= 3 && app.label.contains(q)) return 1100
            if (q.length >= 3 && app.key.contains(q)) return 1050
            if (app.label.length >= 3 && q.contains(app.label)) return 1000
            if (aliasTargets.any { it.isNotBlank() && searchable.contains(it) }) return 950
            val tokens = q.split(" ").filter { it.length >= 2 }
            if (tokens.isEmpty()) return 0
            val hits = tokens.count { token ->
                app.label.contains(token) || app.key.contains(token) ||
                    (token.length >= 5 && (app.label.split(" ").any { editDistance(token, it) <= 1 } ||
                        app.key.split(Regex("[^a-z0-9]+")).any { it.length >= 5 && editDistance(token, it) <= 1 }))
            }
            return if (hits == tokens.size) 800 + hits else if (hits > 0) 250 + hits else 0
        }
        val chosen = apps.map { it to score(it) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        if (chosen == null) {
            speak("برنامه «" + raw + "» بین برنامه‌های قابل اجرا پیدا نشد. اسمش را همان‌طور که روی گوشی نوشته شده بگو.")
            return
        }
        try {
            val launch = packageManager.getLaunchIntentForPackage(chosen.pkg)
                ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(chosen.pkg, chosen.className)
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            startActivity(launch)
            lastOpenedPlatform = when {
                chosen.pkg.contains("eitaa", true) || chosen.label.contains("ایتا") -> "ایتا"
                chosen.pkg.contains("telegram", true) || chosen.label.contains("تلگرام") -> "تلگرام"
                chosen.pkg.contains("rubika", true) || chosen.label.contains("روبیکا") -> "روبیکا"
                else -> lastOpenedPlatform
            }
            speak("چشم، " + chosen.label + " را باز کردم.")
        } catch (_: Exception) {
            speak("باز کردن " + chosen.label + " ممکن نشد. ممکن است اجرای آن توسط گوشی محدود شده باشد.")
        }
    }


    /**
     * Handles safe, intent-based actions. Actions that can send a message or place a call
     * only open the relevant compose/dial screen; the user must confirm in that app.
     */
    private fun handleAdvancedCommand(raw: String): Boolean {
        val n = norm(raw)
        fun encoded(value: String) = URLEncoder.encode(value.trim(), "UTF-8")
        fun openUrl(url: String, spoken: String): Boolean {
            return try {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i); speak(spoken); true
            } catch (_: Exception) { speak("باز کردن این بخش ممکن نشد. برنامهٔ مربوطه را بررسی کن."); true }
        }
        fun openApp(pkg: String): Boolean {
            val i = packageManager.getLaunchIntentForPackage(pkg) ?: return false
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i); return true
        }

        // Camera, gallery, flashlight and contacts.
        if (n.contains("چراغ قوه") || n.contains("فلاش")) {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                speak("برای کنترل چراغ قوه، اجازه دوربین را در تنظیمات برنامه فعال کن.")
                try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                return true
            }
            return try {
                val camera = getSystemService(CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                val id = camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                if (id == null) { speak("چراغ قوه روی این گوشی پیدا نشد."); true }
                else {
                    val current = getSharedPreferences("mohammad_ai", MODE_PRIVATE).getBoolean("torch_on", false)
                    val turnOn = !current
                    camera.setTorchMode(id, turnOn)
                    getSharedPreferences("mohammad_ai", MODE_PRIVATE).edit().putBoolean("torch_on", turnOn).apply()
                    speak(if (turnOn) "چراغ قوه روشن شد." else "چراغ قوه خاموش شد.")
                    true
                }
            } catch (_: Exception) { speak("تغییر وضعیت چراغ قوه ممکن نشد."); true }
        }
        if (n.contains("دوربین") || n.contains("عکس بگیر") || n.contains("عکس گرفتن")) {
            // Stop the microphone before handing the screen to the camera. Keeping the
            // recognizer active over the camera can cause repeated launches on some phones.
            continuousListening = false
            mainHandler.removeCallbacks(restartListening)
            return try {
                val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                val intents = listOf(
                    Intent("android.media.action.STILL_IMAGE_CAMERA").addFlags(flags),
                    Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).addFlags(flags),
                    Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_CAMERA").addFlags(flags)
                )
                var opened = false
                for (cameraIntent in intents) {
                    try {
                        startActivity(cameraIntent)
                        opened = true
                        break
                    } catch (_: Exception) { /* Try the next camera entry point. */ }
                }
                if (opened) speak("دوربین گوشی را باز کردم.")
                else speak("برنامه دوربین روی گوشی پیدا نشد.")
                true
            } catch (_: Exception) {
                speak("باز کردن دوربین ممکن نشد.")
                true
            }
        }
        if (n.contains("گالری") || n.contains("عکس هام") || n.contains("تصاویر")) {
            return try {
                startActivity(Intent(Intent.ACTION_VIEW, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                speak("گالری عکس‌ها را باز کردم."); true
            } catch (_: Exception) { speak("گالری در دسترس نیست."); true }
        }
        if (n.contains("مخاطب") || n.contains("دفترچه تلفن") || n.contains("شماره های")) {
            return try {
                startActivity(Intent(Intent.ACTION_PICK, android.provider.ContactsContract.Contacts.CONTENT_URI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                speak("فهرست مخاطبین باز شد؛ مخاطب موردنظر را انتخاب کن."); true
            } catch (_: Exception) { speak("فهرست مخاطبین در دسترس نیست."); true }
        }

        // Volume and media controls are local device actions.
        if (n.contains("صدا") && (n.contains("زیاد") || n.contains("بیشتر") || n.contains("ببر بالا"))) {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            speak("صدای رسانه را بیشتر کردم."); return true
        }
        if (n.contains("صدا") && (n.contains("کم") || n.contains("پایین") || n.contains("کمتر"))) {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            speak("صدای رسانه را کمتر کردم."); return true
        }
        if (n.contains("بی صدا") || n.contains("سایلنت")) {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            speak("صدای رسانه را قطع کردم."); return true
        }
        if (n.contains("وضعیت گوشی") || n.contains("اطلاعات گوشی")) {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            speak("مدل گوشی " + Build.MODEL + " است. صدای رسانه روی " + am.getStreamVolume(AudioManager.STREAM_MUSIC) + " از " + am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) + " قرار دارد.")
            return true
        }
        if (n.contains("بلوتوث") && (n.contains("روشن") || n.contains("خاموش") || n.contains("تنظیم"))) {
            return try {
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                speak("تنظیمات بلوتوث را باز کردم؛ وضعیت را آنجا تغییر بده.")
                true
            } catch (_: Exception) { speak("تنظیمات بلوتوث در دسترس نیست."); true }
        }
        if ((n.contains("وای فای") || n.contains("وایفای")) &&
            (n.contains("روشن") || n.contains("خاموش") || n.contains("تنظیم"))) {
            return try {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                speak("تنظیمات وای فای را باز کردم؛ وضعیت را آنجا تغییر بده.")
                true
            } catch (_: Exception) { speak("تنظیمات وای فای در دسترس نیست."); true }
        }
        if (n.contains("موزیک") || n.contains("موسیقی") || n.contains("آهنگ")) {
            if (n.contains("توقف") || n.contains("قطع") || n.contains("پاز")) {
                sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE); speak("فرمان توقف پخش را فرستادم."); return true
            }
            if (n.contains("ادامه") || n.contains("پخش کن") || n.contains("پخش")) {
                sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); speak("فرمان پخش را فرستادم."); return true
            }
        }

        // Search for the channel inside the selected native app only. Never send
        // channel names to a browser or a general web search.
        val channel = Regex("^(?:کانال|گروه)\\s+(.+?)(?:\\s+(?:(?:رو|را)\\s*)?(?:توی|داخل|در)\\s*(تلگرام|ایتا|روبیکا))?(?:\\s+(?:رو|را)?\\s*(?:باز(?:ش)?\\s*کن|پیدا\\s*کن|جستجو\\s*کن))?$").find(n)
        if (channel != null) {
            val title = channel.groupValues[1].trim().removeSuffix(" را").removeSuffix(" رو").trim()
            val platform = channel.groupValues[2].ifBlank { lastOpenedPlatform.orEmpty() }
            if (platform.isBlank()) {
                speak("اول بگو کانال را در کدام برنامه می‌خواهی؛ مثلاً تلگرام، ایتا یا روبیکا.")
                return true
            }
            if (title.isBlank()) {
                speak("نام کانال را واضح نگرفتم. دوباره نام کانال را بگو.")
                return true
            }
            val packageHints = when (platform) {
                "تلگرام" -> listOf("org.telegram.messenger", "org.telegram.messenger.web")
                "ایتا" -> listOf("ir.eitaa.messenger", "ir.eitaa")
                else -> listOf("ir.resaneh1.iptv", "ir.rubika")
            }
            val launcherQuery = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val installed = try { packageManager.queryIntentActivities(launcherQuery, PackageManager.MATCH_ALL) }
                catch (_: Exception) { emptyList() }
            val app = installed.firstOrNull { info ->
                val pkg = info.activityInfo?.packageName.orEmpty()
                val label = try { info.loadLabel(packageManager).toString() } catch (_: Exception) { "" }
                packageHints.any { pkg.equals(it, true) || pkg.contains(it, true) } ||
                    norm(label).contains(norm(platform))
            }
            val pkg = app?.activityInfo?.packageName ?: packageHints.firstOrNull {
                packageManager.getLaunchIntentForPackage(it) != null
            }
            if (pkg == null) {
                speak("$platform روی گوشی نصب نیست. اول خود برنامه را نصب کن.")
                return true
            }
            continuousListening = false
            mainHandler.removeCallbacks(restartListening)
            return try {
                val searchIntent = if (platform == "تلگرام") {
                    Intent(Intent.ACTION_VIEW, Uri.parse("tg://search?query=" + encoded(title))).setPackage(pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                } else {
                    Intent(Intent.ACTION_SEARCH).apply {
                        setPackage(pkg)
                        putExtra(android.app.SearchManager.QUERY, title)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                try {
                    startActivity(searchIntent)
                    speak("جست‌وجوی «$title» را داخل $platform باز کردم.")
                } catch (_: Exception) {
                    val launch = packageManager.getLaunchIntentForPackage(pkg)
                        ?: throw android.content.ActivityNotFoundException()
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                    startActivity(launch)
                    speak("$platform را باز کردم. «$title» را در جست‌وجوی داخل خود برنامه وارد کن.")
                }
                true
            } catch (_: Exception) {
                speak("باز کردن $platform ممکن نشد. مطمئن شو برنامه نصب است.")
                true
            }
        }

        // YouTube: open search results; playback is user-selected because results can be ambiguous.
        val yt = Regex("(?:یوتیوب|youtube)\\s+(.+?)(?:\\s+(?:رو|را)?\\s*(?:پخش کن|باز کن))?$").find(n)
        if (yt != null && (n.contains("پخش") || n.contains("جستجو") || n.contains("پیدا"))) {
            val q = yt.groupValues[1].trim()
            return openUrl("https://www.youtube.com/results?search_query=" + encoded(q),
                "نتایج $q در یوتیوب را باز کردم؛ ویدئوی موردنظرت را انتخاب کن.")
        }
        if (n.contains("یوتیوب") && (n.contains("باز کن") || n.contains("برو"))) {
            if (openApp("com.google.android.youtube")) { speak("یوتیوب را باز کردم."); return true }
        }

        // Phone number: dialer only, never place a call directly.
        val phone = Regex("(?:به|با)?\\s*([+]?[-0-9۰-۹() ]{7,})").find(raw)?.groupValues?.get(1)
            ?.replace(Regex("[^+0-9۰-۹]"), "")
        if ((n.contains("زنگ") || n.contains("تماس") || n.contains("شماره گیری")) && !phone.isNullOrBlank()) {
            val latin = phone.map { ch -> if (ch in '۰'..'۹') ('0'.code + (ch.code - '۰'.code)).toChar() else ch }.joinToString("")
            return try {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$latin")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                speak("صفحه تماس با شماره $latin باز شد. برای تماس خودت دکمه تماس را بزن.")
                true
            } catch (_: Exception) { speak("باز کردن صفحه تماس ممکن نشد."); true }
        }
        if (n.contains("زنگ") || n.contains("تماس") || n.contains("به کسی زنگ")) {
            return try {
                val i = packageManager.getLaunchIntentForPackage("com.google.android.dialer")
                    ?: packageManager.getLaunchIntentForPackage("com.android.contacts")
                    ?: Intent(Intent.ACTION_DIAL)
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i)
                speak("برنامه تماس را باز کردم. مخاطب را انتخاب کن و تماس را خودت تأیید کن.")
                true
            } catch (_: Exception) { speak("برنامه تماس پیدا نشد."); true }
        }

        // SMS composer: opens a draft; no SMS permission and no automatic send.
        val smsText = Regex("(?:پیامک|اس ام اس|پیام)\\s+(?:بده|بفرست|بنویس)\\s*(.+)$").find(n)?.groupValues?.get(1)
        if (smsText != null) {
            return try {
                val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                    putExtra("sms_body", smsText); addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(i); speak("پیش‌نویس پیام باز شد؛ گیرنده را انتخاب و خودت ارسال کن."); true
            } catch (_: Exception) { speak("برنامه پیامک در دسترس نیست."); true }
        }

        // WhatsApp share composer. User chooses the recipient and taps Send.
        val waText = Regex("(?:واتساپ|واتس اپ)\\s+(?:به\\s+.+?\\s+)?(?:بگو|پیام بده|بنویس)\\s*(.+)$").find(n)?.groupValues?.get(1)
        if (waText != null || (n.contains("واتساپ") && (n.contains("پیام") || n.contains("بگو")))) {
            val body = waText ?: raw.substringAfter("واتساپ", "").trim()
            return openUrl("https://wa.me/?text=" + encoded(body),
                "متن پیام واتساپ آماده شد؛ مخاطب را انتخاب و ارسال را خودت تأیید کن.")
        }

        // No browser/Google fallback for channel commands. If parsing failed,
        // ask for a clearer app-specific command instead of leaving the native app.
        return false
    }

    private fun sendMediaKey(keyCode: Int) {
        try {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
            val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)
            am.dispatchMediaKeyEvent(down); am.dispatchMediaKeyEvent(up)
        } catch (_: Exception) {}
    }

    private fun launchPackage(packageName: String, spokenName: String) {
        try {
            val launch = packageManager.getLaunchIntentForPackage(packageName)
            if (launch == null) { speak(spokenName + " روی گوشی نصب نیست."); return }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            startActivity(launch)
            speak("چشم، " + spokenName + " را باز کردم.")
        } catch (_: Exception) { speak("باز کردن " + spokenName + " ممکن نشد.") }
    }

    private fun speak(message: String) {
        if (tts?.isSpeaking == true) tts?.stop()
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { mainHandler.post { scheduleNextListen(450) } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { mainHandler.post { scheduleNextListen(450) } }
        })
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
        continuousListening = false
        mainHandler.removeCallbacks(restartListening)
        listening = false
        recognitionStarting = false
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        bubble?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        bubble = null; tts?.shutdown()
        try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID) } catch (_: Exception) {}
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
