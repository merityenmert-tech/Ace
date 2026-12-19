package com.asistan.app

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Arka planda çalışan asistan: ekranın üstünde yüzü gösterir, dokununca dinler,
 * cevabı sesli okur ve araçlarla (mesaj, uygulama, ekran kontrolü…) işi yapar.
 */
class FaceService : Service() {

    companion object {
        const val ACTION_LISTEN = "com.asistan.app.action.LISTEN"
        const val ACTION_STOP = "com.asistan.app.action.STOP"
        private const val CHANNEL = "face"
        private const val NOTIF_ID = 41

        @Volatile
        var running = false

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, FaceService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, FaceService::class.java))
        }
    }

    private lateinit var prefs: Prefs
    private lateinit var wm: WindowManager
    private lateinit var root: LinearLayout
    private lateinit var face: FaceView
    private lateinit var bubble: TextView
    private lateinit var confirmRow: LinearLayout
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var engine: AssistantEngine
    private var overlayAdded = false
    private var sizeAnim: ValueAnimator? = null
    private var screenWork = false
    private val shrinkRun = Runnable { applySize() }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    private var state = FaceView.State.IDLE
    private var recognizer: SpeechRecognizer? = null
    private var listenCb: ((String?) -> Unit)? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val earlySpeech = ArrayList<String>()
    private val pendingSpeech = AtomicInteger(0)

    private val chunker = SpeechChunker { speak(it) }
    private val replyBuf = StringBuilder()
    private var streamed = false
    private var pendingConfirm: CompletableDeferred<Boolean>? = null
    private val myConfirm: suspend (String) -> Boolean = { q -> confirmUi(q) }

    private val hideBubble = Runnable {
        if (state == FaceView.State.IDLE && pendingConfirm == null) bubble.visibility = View.GONE
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------- yaşam döngüsü ----------

    override fun onCreate() {
        super.onCreate()
        running = true
        prefs = Prefs(this)
        engine = AssistantEngine(this)
        startAsForeground()

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Önce 'diğer uygulamaların üzerinde göster' iznini ver.", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        buildOverlay()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("tr", "TR")
                tts?.setSpeechRate(1.05f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { speechFinished() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { speechFinished() }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { speechFinished() }
                })
                ttsReady = true
                main.post {
                    earlySpeech.toList().forEach { speak(it) }
                    earlySpeech.clear()
                }
            }
        }
        Confirmer.handler = myConfirm
        showBubble("Merhaba! Bana dokun ve konuş.")
        setState(FaceView.State.IDLE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_LISTEN -> if (overlayAdded) startListening()
            ACTION_STOP -> stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        if (Confirmer.handler === myConfirm) Confirmer.handler = null
        job?.cancel()
        sizeAnim?.cancel()
        scope.cancel()
        main.removeCallbacksAndMessages(null)
        try { recognizer?.destroy() } catch (_: Exception) {}
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        if (overlayAdded) {
            try { wm.removeView(root) } catch (_: Exception) {}
        }
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL, "Asistan (arka plan)", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val listen = PendingIntent.getService(
            this, 1, Intent(this, FaceService::class.java).setAction(ACTION_LISTEN),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, FaceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Asistan çalışıyor")
            .setContentText("Yüze dokun ya da buradan konuş")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "Konuş", listen)
            .addAction(0, "Kapat", stop)
            .build()

        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        var type = 0
        if (Build.VERSION.SDK_INT >= 34) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (mic) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else if (Build.VERSION.SDK_INT >= 30 && mic) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        try {
            if (Build.VERSION.SDK_INT >= 29 && type != 0) {
                ServiceCompat.startForeground(this, NOTIF_ID, n, type)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Exception) {
            try {
                startForeground(NOTIF_ID, n)
            } catch (e2: Exception) {
                CrashLog.record(this, "Ön plan servisi başlatılamadı", e2)
            }
        }
    }

    // ---------- yüzer pencere ----------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun roundBg(color: Int, radiusDp: Int, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    private fun col(id: Int) = ContextCompat.getColor(this, id)

    @SuppressLint("ClickableViewAccessibility")
    private fun buildOverlay() {
        val size = dp(prefs.faceBigDp)
        face = FaceView(this)
        face.layoutParams = LinearLayout.LayoutParams(size, size)

        bubble = TextView(this).apply {
            setTextColor(col(R.color.text))
            textSize = 13f
            maxLines = 8
            maxWidth = dp(260)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundBg(col(R.color.surface_high), 14, col(R.color.stroke))
            visibility = View.GONE
            setOnClickListener { openApp() }
        }

        val yes = Button(this).apply {
            text = "Evet"
            setTextColor(Color.WHITE)
            background = roundBg(Color.parseColor("#2F9E5B"), 12)
            setOnClickListener { pendingConfirm?.complete(true) }
        }
        val no = Button(this).apply {
            text = "Hayır"
            setTextColor(Color.WHITE)
            background = roundBg(Color.parseColor("#C0392B"), 12)
            setOnClickListener { pendingConfirm?.complete(false) }
        }
        confirmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
            addView(yes, LinearLayout.LayoutParams(dp(112), dp(44)).apply { rightMargin = dp(8) })
            addView(no, LinearLayout.LayoutParams(dp(112), dp(44)))
        }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(face)
            addView(bubble, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) })
            addView(confirmRow)
        }

        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (prefs.faceX >= 0) prefs.faceX else dp(16)
            y = if (prefs.faceY >= 0) prefs.faceY else dp(160)
        }

        face.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0f
            var sy = 0f
            var ox = 0
            var oy = 0
            var moved = false
            var longFired = false
            val longRun = Runnable {
                if (!moved) {
                    longFired = true
                    openApp()
                }
            }

            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = e.rawX; sy = e.rawY; ox = params.x; oy = params.y
                        moved = false; longFired = false
                        main.postDelayed(longRun, 700)
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - sx
                        val dy = e.rawY - sy
                        if (!moved && (abs(dx) > dp(8) || abs(dy) > dp(8))) {
                            moved = true
                            main.removeCallbacks(longRun)
                        }
                        if (moved) {
                            val dm = resources.displayMetrics
                            params.x = (ox + dx).toInt().coerceIn(0, (dm.widthPixels - face.width).coerceAtLeast(0))
                            params.y = (oy + dy).toInt().coerceIn(0, (dm.heightPixels - face.height).coerceAtLeast(0))
                            try { wm.updateViewLayout(root, params) } catch (_: Exception) {}
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        main.removeCallbacks(longRun)
                        if (moved) {
                            prefs.faceX = params.x
                            prefs.faceY = params.y
                        } else if (!longFired && e.actionMasked == MotionEvent.ACTION_UP) {
                            onFaceTap()
                        }
                        return true
                    }
                }
                return false
            }
        })

        try {
            wm.addView(root, params)
            overlayAdded = true
        } catch (e: Exception) {
            CrashLog.record(this, "Yüz penceresi eklenemedi", e)
            Toast.makeText(this, "Yüz gösterilemedi: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun openApp() {
        try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    private fun setState(s: FaceView.State) {
        state = s
        face.state = s
        main.removeCallbacks(shrinkRun)
        if (s == FaceView.State.IDLE) main.postDelayed(shrinkRun, 4000) else applySize()
    }

    /**
     * Boyut: konuşurken/dinlerken büyük; iş bitince birkaç saniye sonra kendiliğinden küçülür.
     * Başka bir uygulamanın ekranını kontrol ederken köşede küçük kalır ki ekranı kapatmasın.
     */
    private fun applySize() {
        val big = dp(prefs.faceBigDp)
        val small = dp(prefs.faceSizeDp)
        val target = when {
            pendingConfirm != null -> big
            state == FaceView.State.IDLE -> small
            screenWork && state != FaceView.State.LISTENING -> small
            else -> big
        }
        animateFace(target)
    }

    private fun animateFace(target: Int) {
        if (!overlayAdded) return
        val from = face.layoutParams.width
        if (from == target) return
        sizeAnim?.cancel()
        sizeAnim = ValueAnimator.ofInt(from, target).apply {
            duration = 260
            addUpdateListener { a ->
                val v = a.animatedValue as Int
                val lp = face.layoutParams
                lp.width = v
                lp.height = v
                face.layoutParams = lp
                val dm = resources.displayMetrics
                params.x = params.x.coerceIn(0, (dm.widthPixels - v).coerceAtLeast(0))
                params.y = params.y.coerceIn(0, (dm.heightPixels - v).coerceAtLeast(0))
                try { wm.updateViewLayout(root, params) } catch (_: Exception) {}
            }
            start()
        }
    }

    private fun showBubble(text: String, sticky: Boolean = false) {
        val shown = if (text.length > 300) "…" + text.takeLast(300) else text
        bubble.text = shown
        bubble.visibility = View.VISIBLE
        main.removeCallbacks(hideBubble)
        if (!sticky && state == FaceView.State.IDLE) main.postDelayed(hideBubble, 9000)
    }

    // ---------- ses: dinleme ----------

    private fun hasMic() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun ensureRecognizer(): SpeechRecognizer? {
        recognizer?.let { return it }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return null
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { face.level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                val cb = listenCb
                listenCb = null
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    showBubble("Ses tanıma hatası ($error)")
                }
                cb?.invoke(null)
            }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                val cb = listenCb
                listenCb = null
                cb?.invoke(t?.takeIf { it.isNotBlank() })
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrBlank()) showBubble(t, sticky = true)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        recognizer = r
        return r
    }

    private fun listenOnce(cb: (String?) -> Unit) {
        val r = ensureRecognizer()
        if (r == null) {
            showBubble("Ses tanıma servisi yok (Google uygulaması gerekli).")
            cb(null)
            return
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        try {
            r.cancel()
            listenCb = cb
            r.startListening(i)
        } catch (e: Exception) {
            listenCb = null
            cb(null)
        }
    }

    private fun cancelListening() {
        listenCb = null
        try { recognizer?.cancel() } catch (_: Exception) {}
        face.level = 0f
    }

    // ---------- ses: konuşma ----------

    private fun speak(text: String) {
        val clean = SpeechText.clean(text)
        if (clean.isBlank() || !prefs.speakReplies) return
        val t = tts ?: return
        if (!ttsReady) {
            earlySpeech.add(clean)
            return
        }
        pendingSpeech.incrementAndGet()
        val r = t.speak(clean, TextToSpeech.QUEUE_ADD, null, "u" + System.nanoTime())
        if (r != TextToSpeech.SUCCESS) {
            pendingSpeech.updateAndGet { if (it > 0) it - 1 else 0 }
        }
    }

    private fun speechFinished() {
        pendingSpeech.updateAndGet { if (it > 0) it - 1 else 0 }
    }

    private fun stopSpeaking() {
        try { tts?.stop() } catch (_: Exception) {}
        pendingSpeech.set(0)
        earlySpeech.clear()
    }

    // ---------- sohbet akışı ----------

    private fun onFaceTap() {
        when (state) {
            FaceView.State.LISTENING -> {
                cancelListening()
                setState(FaceView.State.IDLE)
                showBubble("Tamam, dinlemeyi bıraktım.")
            }
            FaceView.State.THINKING -> {
                job?.cancel()
                stopSpeaking()
                setState(FaceView.State.IDLE)
                showBubble("İptal ettim.")
            }
            FaceView.State.SPEAKING -> {
                stopSpeaking()
                startListening()
            }
            FaceView.State.IDLE -> startListening()
        }
    }

    private fun startListening() {
        if (!hasMic()) {
            showBubble("Mikrofon izni yok. Asistan → Ayarlar → Kurulum'dan ver.")
            return
        }
        stopSpeaking()
        job?.cancel()
        setState(FaceView.State.LISTENING)
        showBubble("Dinliyorum…", sticky = true)
        listenOnce { text ->
            if (text == null) {
                setState(FaceView.State.IDLE)
                showBubble("Seni duyamadım. Yüze dokunup tekrar söyle.")
            } else {
                handleUserText(text)
            }
        }
    }

    private fun handleUserText(text: String) {
        showBubble("Sen: $text", sticky = true)
        val n = AppTools.normalize(text)
        if (n in setOf("dur", "sus", "iptal", "tamam dur", "yeter", "kapat sesi")) {
            stopSpeaking()
            setState(FaceView.State.IDLE)
            showBubble("Tamam.")
            return
        }
        if (n == "yuzu kapat" || n == "kendini kapat") {
            stopSelf()
            return
        }

        engine.recordMessage("Ben", "Sohbet", text, true)
        screenWork = false
        setState(FaceView.State.THINKING)
        chunker.reset()
        replyBuf.setLength(0)
        streamed = false

        job = scope.launch {
            val listener = object : AgentListener {
                override fun onToken(text: String) {
                    main.post {
                        streamed = true
                        replyBuf.append(text)
                        chunker.feed(text)
                        if (state == FaceView.State.THINKING && pendingSpeech.get() > 0) setState(FaceView.State.SPEAKING)
                        showBubble(replyBuf.toString(), sticky = true)
                    }
                }

                override fun onToolStart() {
                    main.post { chunker.flush() }
                }

                override fun onTool(name: String) {
                    if (name in ToolRegistry.screenTools) {
                        main.post {
                            screenWork = true
                            applySize()
                        }
                    }
                }
            }
            val reply = try {
                engine.ask(text, listener) { s -> main.post { if (!streamed || state == FaceView.State.THINKING) showBubble(s, sticky = true) } }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                "Hata: ${t.message}"
            }
            if (!streamed) {
                chunker.feed(reply)
                replyBuf.setLength(0)
                replyBuf.append(reply)
            }
            chunker.flush()
            engine.recordMessage("Asistan", "Sohbet", reply.ifBlank { "(cevap yok)" }, false)
            showBubble(reply.ifBlank { "(cevap yok)" })

            if (pendingSpeech.get() > 0) setState(FaceView.State.SPEAKING)
            var guard = 0
            while (pendingSpeech.get() > 0 && guard < 1000) {
                delay(120)
                guard++
            }
            setState(FaceView.State.IDLE)
            if (prefs.continuous && hasMic()) {
                delay(350)
                if (state == FaceView.State.IDLE) startListening()
            }
        }
    }

    // ---------- onay penceresi ----------

    private suspend fun confirmUi(question: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) {
            pendingConfirm = d
            showBubble(question, sticky = true)
            confirmRow.visibility = View.VISIBLE
            applySize()
            speak(question)
        }
        val listenJob = scope.launch {
            var guard = 0
            while (pendingSpeech.get() > 0 && guard < 200) {
                delay(120)
                guard++
            }
            delay(250)
            if (!d.isCompleted && hasMic()) {
                listenOnce { t ->
                    if (t != null) {
                        val a = SpeechText.parseYesNo(t)
                        if (a != null) d.complete(a)
                    }
                }
            }
        }
        val result = withTimeoutOrNull(30_000) { d.await() } ?: false
        listenJob.cancel()
        withContext(Dispatchers.Main) {
            cancelListening()
            confirmRow.visibility = View.GONE
            pendingConfirm = null
            applySize()
            showBubble(if (result) "Tamam ✔" else "İptal edildi", sticky = true)
        }
        return result
    }
}
