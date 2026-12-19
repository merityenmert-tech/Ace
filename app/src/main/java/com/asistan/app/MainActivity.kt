package com.asistan.app

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var db: MsgDb
    private lateinit var adapter: MessageAdapter
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var sendButton: ImageButton
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var busy = false
    // Sesli sohbet: mikrofonla başlayan tur, cevap okununca tekrar dinlemeye geçer.
    private var voiceTurn = false
    private val scope = CoroutineScope(Dispatchers.Main)

    private val micLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val text = result.data
                ?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!text.isNullOrBlank()) {
                input.setText(text)
                // Konuşma bitince doğrudan gönder; Gönder düğmesine gerek yok.
                send(fromVoice = true)
            }
        }
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        db = MsgDb(this)
        input = findViewById(R.id.input)
        status = findViewById(R.id.status)
        sendButton = findViewById(R.id.send)
        val list = findViewById<RecyclerView>(R.id.list)
        adapter = MessageAdapter(emptyList())
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        tts = TextToSpeech(this, this)

        sendButton.setOnClickListener { send() }
        findViewById<ImageButton>(R.id.mic).setOnClickListener { startVoice() }
        findViewById<Button>(R.id.face).setOnClickListener { toggleFace() }
        findViewById<Button>(R.id.plans).setOnClickListener {
            startActivity(Intent(this, PlansActivity::class.java))
        }
        findViewById<Button>(R.id.settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        askPermissions()
        showWelcomeOnce()
        refresh()

        // Önceki oturumda yerel model çöktüyse kullanıcıya bildir.
        val crashInfo = Prefs(this).lastCrashInfo
        if (crashInfo.isNotBlank()) {
            Prefs(this).lastCrashInfo = ""
            Toast.makeText(this, "Yerel model çöktü: $crashInfo", Toast.LENGTH_LONG).show()
            db.addMessage(
                "Asistan", "Sistem",
                "⚠️ Yerel model çöktü ($crashInfo). Sunucu moduna geçildi. Ayrıntı: Ayarlar → Hata günlüğü.",
                false
            )
            refresh()
        }
    }

    /** İlk açılışta kısa kurulum rehberi gösterir. */
    private fun showWelcomeOnce() {
        val prefs = Prefs(this)
        if (prefs.welcomeShown) return
        prefs.welcomeShown = true
        db.addMessage(
            "Asistan", "Sistem",
            "Merhaba! Ben Asistan 👋 Önce Ayarlar → \"Kurulum ve izinler\" ekranından izinleri aç.\n" +
                "• Yapay zekâ için Ayarlar'dan sunucu adresi + API anahtarı gir (ya da yerel model indir).\n" +
                "• \"Yüz\" düğmesiyle ekranda yüzümü aç: dokun, konuş; mesaj at, ara, uygulama aç, araştır, kod yaz, telefonu kontrol et diyebilirsin.\n" +
                "• Bir mesajı basılı tutarsan (kod dahil) kopyalanır.",
            false
        )
    }

    /** Yüz kapalıyken ana ekrandan gelen onay isteklerini diyalogla sorar. */
    private val dialogConfirm: suspend (String) -> Boolean = { q ->
        suspendCancellableCoroutine<Boolean> { cont ->
            runOnUiThread {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setMessage(q)
                    .setPositiveButton("Evet") { _, _ -> if (cont.isActive) cont.resume(true) }
                    .setNegativeButton("Hayır") { _, _ -> if (cont.isActive) cont.resume(false) }
                    .setOnCancelListener { if (cont.isActive) cont.resume(false) }
                    .show()
            }
        }
    }

    private fun toggleFace() {
        if (FaceService.running) {
            FaceService.stop(this)
            Toast.makeText(this, "Yüz kapatıldı", Toast.LENGTH_SHORT).show()
            return
        }
        val mic = ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) == 0
        if (!Settings.canDrawOverlays(this) || !mic) {
            Toast.makeText(this, "Önce izinleri ver (mikrofon + üzerinde göster).", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, SetupActivity::class.java))
            return
        }
        FaceService.start(this)
        moveTaskToBack(true)
    }

    override fun onStart() {
        super.onStart()
        if (!FaceService.running) Confirmer.handler = dialogConfirm
    }

    override fun onStop() {
        if (Confirmer.handler === dialogConfirm) Confirmer.handler = null
        super.onStop()
    }

    private fun askPermissions() {
        val wanted = ArrayList<String>()
        listOf(
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.READ_SMS,
            android.Manifest.permission.RECEIVE_SMS,
            android.Manifest.permission.SEND_SMS,
            android.Manifest.permission.READ_CONTACTS,
            android.Manifest.permission.CALL_PHONE
        ).forEach { p ->
            if (ContextCompat.checkSelfPermission(this, p) != 0) wanted.add(p)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != 0
        ) wanted.add(android.Manifest.permission.POST_NOTIFICATIONS)
        if (wanted.isNotEmpty()) permLauncher.launch(wanted.toTypedArray())
    }

    private fun startVoice() {
        val intent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Dinliyorum...")
        try {
            micLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Ses tanıma yok", Toast.LENGTH_SHORT).show()
        }
    }

    private fun send(fromVoice: Boolean = false) {
        val text = input.text.toString().trim()
        if (text.isEmpty() || busy) return
        voiceTurn = fromVoice
        input.setText("")
        busy = true
        sendButton.isEnabled = false

        val engine = AssistantEngine(this)
        engine.recordMessage("Ben", "Sohbet", text, true)
        refresh()

        scope.launch {
            try {
                val reply = engine.ask(text) { s ->
                    runOnUiThread {
                        status.text = s
                        status.visibility = if (s.isBlank()) View.GONE else View.VISIBLE
                    }
                }
                engine.recordMessage("Asistan", "Sohbet", reply.ifBlank { "(cevap yok)" }, false)
                status.text = ""
                status.visibility = View.GONE
                refresh()
                speak(reply)
            } catch (t: Throwable) {
                engine.recordMessage("Asistan", "Sohbet", "Hata: ${t.message}", false)
                status.text = ""
                status.visibility = View.GONE
                refresh()
            } finally {
                busy = false
                sendButton.isEnabled = true
            }
        }
    }

    private fun speak(text: String) {
        val t = tts ?: return
        if (!ttsReady || !Prefs(this).speakReplies || text.isBlank()) return
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "asistan")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("tr", "TR")
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    // Sesli sohbette cevap okununca tekrar dinlemeye geç (eller serbest).
                    if (voiceTurn) runOnUiThread {
                        if (!busy && !isFinishing) startVoice()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {}
            })
            ttsReady = true
        }
    }

    private fun refresh() {
        adapter.submit(db.recentMessages(300))
        if (adapter.itemCount > 0) {
            findViewById<RecyclerView>(R.id.list).scrollToPosition(adapter.itemCount - 1)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        scope.cancel()
        tts?.shutdown()
        super.onDestroy()
    }
}
