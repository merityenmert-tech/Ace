package com.asistan.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class SettingsActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var downloading = false

    private val modelPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importModel(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        val prefs = Prefs(this)

        val baseUrl = findViewById<EditText>(R.id.baseUrl)
        val apiKey = findViewById<EditText>(R.id.apiKey)
        val model = findViewById<EditText>(R.id.model)
        val userName = findViewById<EditText>(R.id.userName)
        val autoReply = findViewById<CheckBox>(R.id.autoReply)
        val speak = findViewById<CheckBox>(R.id.speak)
        val localMode = findViewById<CheckBox>(R.id.localMode)
        val modelInfo = findViewById<TextView>(R.id.modelInfo)
        val template = findViewById<Spinner>(R.id.template)

        val templateLabels = listOf("Qwen (ChatML)", "Gemma", "Llama 3", "Basit metin")
        val templateValues = listOf("qwen", "gemma", "llama", "plain")
        template.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item, templateLabels
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        template.setSelection(templateValues.indexOf(prefs.localTemplate).coerceAtLeast(0))

        baseUrl.setText(prefs.baseUrl)
        apiKey.setText(prefs.apiKey)
        model.setText(prefs.model)
        userName.setText(prefs.userName)
        autoReply.isChecked = prefs.autoReply
        speak.isChecked = prefs.speakReplies
        localMode.isChecked = prefs.localMode
        modelInfo.text = modelLabel(prefs)
        fun preset(id: Int, url: String, fastModel: String?, note: String) {
            findViewById<Button>(id).setOnClickListener {
                baseUrl.setText(url)
                if (fastModel != null) model.setText(fastModel)
                Toast.makeText(this, note, Toast.LENGTH_LONG).show()
            }
        }
        preset(R.id.presetGroq, "https://api.groq.com/openai/v1", "openai/gpt-oss-120b",
            "Groq: çok hızlı. API anahtarını gir.")
        preset(R.id.presetOpenRouter, "https://openrouter.ai/api/v1", null,
            "OpenRouter: tek anahtarla hızlı + güçlü model. Model adlarını sağlayıcının listesinden yaz.")
        preset(R.id.presetOpenAI, "https://api.openai.com/v1", null,
            "OpenAI: model adını yaz.")
        preset(R.id.presetGemini, "https://generativelanguage.googleapis.com/v1beta/openai", null,
            "Gemini: model adını yaz.")

        val confirmActions = findViewById<CheckBox>(R.id.confirmActions)
        val continuous = findViewById<CheckBox>(R.id.continuous)
        val codeModel = findViewById<EditText>(R.id.codeModel)
        val countryCode = findViewById<EditText>(R.id.countryCode)
        confirmActions.isChecked = prefs.confirmActions
        continuous.isChecked = prefs.continuous
        codeModel.setText(prefs.codeModel)
        countryCode.setText(prefs.countryCode)
        findViewById<Button>(R.id.openSetup).setOnClickListener {
            startActivity(Intent(this, SetupActivity::class.java))
        }
        val modelUrl = findViewById<EditText>(R.id.modelUrl)
        val hfToken = findViewById<EditText>(R.id.hfToken)
        modelUrl.setText(prefs.modelUrl)
        hfToken.setText(prefs.hfToken)

        findViewById<Button>(R.id.downloadModel).setOnClickListener {
            val u = modelUrl.text.toString().trim()
            prefs.modelUrl = u
            prefs.hfToken = hfToken.text.toString().trim()
            downloadModel(u, prefs.hfToken)
        }

        findViewById<Button>(R.id.pickModel).setOnClickListener {
            modelPicker.launch(arrayOf("*/*"))
        }

        findViewById<Button>(R.id.testModel).setOnClickListener {
            val info = findViewById<TextView>(R.id.modelInfo)
            info.text = "Test ediliyor…"
            scope.launch {
                val out = AssistantEngine(this@SettingsActivity).testLocal()
                runOnUiThread { info.text = out.take(400) }
            }
        }

        findViewById<Button>(R.id.save).setOnClickListener {
            prefs.baseUrl = baseUrl.text.toString().trim()
            prefs.apiKey = apiKey.text.toString().trim()
            prefs.model = model.text.toString().trim()
            prefs.userName = userName.text.toString().trim()
            prefs.autoReply = autoReply.isChecked
            prefs.speakReplies = speak.isChecked
            prefs.localMode = localMode.isChecked
            prefs.localTemplate = templateValues[template.selectedItemPosition]
            prefs.modelUrl = modelUrl.text.toString().trim()
            prefs.hfToken = hfToken.text.toString().trim()
            prefs.confirmActions = confirmActions.isChecked
            prefs.continuous = continuous.isChecked
            prefs.codeModel = codeModel.text.toString().trim()
            prefs.countryCode = countryCode.text.toString().trim().ifBlank { "90" }
            Toast.makeText(this, "Kaydedildi", Toast.LENGTH_SHORT).show()
            finish()
        }

        findViewById<Button>(R.id.notifAccess).setOnClickListener {
            startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        }

        findViewById<Button>(R.id.clearChat).setOnClickListener {
            MsgDb(this).clearMessages()
            Toast.makeText(this, "Sohbet temizlendi", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.crashLog).setOnClickListener {
            val log = CrashLog.read(this)
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Hata günlüğü")
                .setMessage(log.takeLast(8000))
                .setPositiveButton("Kapat", null)
                .setNeutralButton("Temizle") { _, _ -> CrashLog.clear(this) }
                .show()
        }
    }

    private fun modelLabel(prefs: Prefs): String {
        val p = prefs.localModelPath
        if (p.isBlank()) return "Model seçilmedi"
        val f = File(p)
        if (!f.exists()) return "Model bulunamadı: $p"
        return "Model hazır: ${f.name} (${f.length() / (1024 * 1024)} MB)"
    }

    /** Seçilen model dosyasını uygulamanın kendi klasörüne kopyalar (içerik URI'si yol olarak kullanılamaz). */
    private fun importModel(uri: Uri) {
        val info = findViewById<TextView>(R.id.modelInfo)
        val prefs = Prefs(this)
        info.text = "Model kopyalanıyor… (büyük dosyalarda birkaç dakika sürebilir)"
        scope.launch {
            try {
                val target = File(filesDir, "local_model.task")
                val tmp = File(filesDir, "local_model.tmp")
                contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                } ?: throw Exception("Dosya açılamadı")
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) throw Exception("Dosya taşınamadı")
                prefs.localModelPath = target.absolutePath
                runOnUiThread { info.text = modelLabel(prefs) }
            } catch (e: Exception) {
                runOnUiThread { info.text = "Kopyalanamadı: ${e.message}" }
            }
        }
    }

    /** Bağlantıdan modeli indirir (ilerleme gösterir). Yönlendirmeleri elle izler; anahtar sadece ilk adrese gider. */
    private fun downloadModel(urlStr: String, token: String) {
        val info = findViewById<TextView>(R.id.modelInfo)
        if (downloading) {
            Toast.makeText(this, "İndirme zaten sürüyor", Toast.LENGTH_SHORT).show()
            return
        }
        if (!urlStr.startsWith("https://")) {
            info.text = "Geçerli bir https:// bağlantısı gir."
            return
        }
        if (urlStr.substringBefore('?').endsWith(".litertlm", ignoreCase = true)) {
            info.text = "Bu sürüm .litertlm dosyalarıyla uyumsuz; .task uzantılı model bağlantısı gir."
            return
        }
        downloading = true
        val prefs = Prefs(this)
        info.text = "İndirme başlıyor…"
        scope.launch {
            val tmp = File(filesDir, "local_model.tmp")
            try {
                var current = urlStr
                var conn: HttpURLConnection? = null
                var hops = 0
                while (true) {
                    val c = URL(current).openConnection() as HttpURLConnection
                    c.instanceFollowRedirects = false
                    c.connectTimeout = 20000
                    c.readTimeout = 30000
                    if (token.isNotBlank() && hops == 0) c.setRequestProperty("Authorization", "Bearer $token")
                    val code = c.responseCode
                    if (code in 300..399) {
                        val loc = c.getHeaderField("Location") ?: throw Exception("Yönlendirme adresi yok")
                        c.disconnect()
                        current = URL(URL(current), loc).toString()
                        if (++hops > 6) throw Exception("Çok fazla yönlendirme")
                        continue
                    }
                    if (code == 401 || code == 403) throw Exception("Erişim reddedildi ($code). Model kilitliyse Hugging Face anahtarı gir.")
                    if (code != 200) throw Exception("Sunucu hatası: $code")
                    conn = c
                    break
                }
                val total = conn!!.contentLengthLong
                if (total > 0 && filesDir.usableSpace < total + 50L * 1024 * 1024) {
                    throw Exception("Yeterli depolama yok (${total / (1024 * 1024)} MB gerekli)")
                }
                var done = 0L
                var lastUi = 0L
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 500) {
                                lastUi = now
                                val mb = done / (1024 * 1024)
                                val msg = if (total > 0) "İndiriliyor: ${done * 100 / total}% ($mb / ${total / (1024 * 1024)} MB)"
                                else "İndiriliyor: $mb MB"
                                runOnUiThread { info.text = msg }
                            }
                        }
                    }
                }
                conn.disconnect()
                if (done < 1024 * 1024) throw Exception("Dosya çok küçük; bağlantı model dosyası değil gibi")
                val target = File(filesDir, "local_model.task")
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) throw Exception("Dosya taşınamadı")
                prefs.localModelPath = target.absolutePath
                runOnUiThread { info.text = "İndirme tamam. " + modelLabel(prefs) }
            } catch (e: Exception) {
                tmp.delete()
                runOnUiThread { info.text = "İndirilemedi: ${e.message}" }
            } finally {
                downloading = false
            }
        }
    }
}
