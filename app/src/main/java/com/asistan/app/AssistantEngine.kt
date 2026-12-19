package com.asistan.app

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Asistanın beyni: sistem istemini kurar, sohbet geçmişini hazırlar,
 * LLM ile konuşur ve gerektiğinde araçları (web arama, uygulama açma…) çalıştırır.
 */
class AssistantEngine(context: Context) {

    companion object {
        @Volatile
        private var sharedLocal: LocalLlm? = null

        fun local(ctx: Context, prefs: Prefs): LocalLlm {
            sharedLocal?.let { return it }
            synchronized(this) {
                sharedLocal?.let { return it }
                return LocalLlm(ctx.applicationContext, prefs).also { sharedLocal = it }
            }
        }
    }

    private val ctx: Context = context.applicationContext
    private val db = MsgDb(ctx)
    private val prefs = Prefs(ctx)
    private val llm = LlmClient(prefs)

    private fun trFormat(): SimpleDateFormat = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR"))

    private fun notificationAccessGranted(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun buildSystemPrompt(): String {
        val df = trFormat()
        val plans = db.plans(false).take(10)
            .joinToString("\n") { "- ${df.format(Date(it.whenMillis))}: ${it.title.take(80)}" }
            .ifBlank { "(plan yok)" }
        val captured = db.recentMessages(10)
            .joinToString("\n") {
                val yon = if (it.outgoing) "giden" else "gelen"
                "- ${df.format(Date(it.ts))} [$yon ${it.app}] ${it.sender}: ${it.text.take(160)}"
            }
            .ifBlank { "(henüz mesaj yakalanmadı)" }
        val access = if (notificationAccessGranted()) "açık" else "KAPALI (kullanıcı Ayarlar'dan açmalı)"
        val name = prefs.userName.ifBlank { "kullanıcı" }

        return """
            Sen "Asistan" adlı kişisel bir yapay zekâ asistanısın. Kullanıcının adı: $name.
            Türkçe, samimi ve kısa cevaplar ver. Emojiyi ölçülü kullan.
            Bugün: ${df.format(Date())} · Bildirim erişimi: $access
            Yaklaşan planlar:
            $plans
            Son yakalanan mesajlar:
            $captured

            Elindeki araçlarla internette araştırma yapabilir, uygulama açabilir, WhatsApp/YouTube/harita/telefon/SMS/paylaşım/alarm/takvim/ayarlara bağlanabilir, plan ekleyebilirsin. Araç gerektiren işlerde aracı çağır; "yapamıyorum" deme. Güncel bilgi (haber, fiyat, hava durumu, tarih) için ezberden cevap verme; arama sonuçları verildiyse onları kullan.
            Bir mesaja cevap yazman istenirse kısa ve doğal bir taslak yaz. WhatsApp/SMS/Telegram/Instagram mesajları bildirim dinleyicisiyle yakalanır; listede yoksa "henüz yakalanmış mesaj yok, bildirim erişimini kontrol et" de.
        """.trimIndent()
    }

    fun historyForLlm(limit: Int = 8): List<Pair<String, String>> {
        // Sohbet kayıtlarında kullanıcı mesajı outgoing=true, asistan cevabı outgoing=false'tur.
        return db.recentMessages(limit * 3)
            .filter { it.app == "Sohbet" }
            .takeLast(limit)
            .map { m -> (if (m.outgoing) "user" else "assistant") to m.text.take(600) }
    }

    /**
     * Sunucu modunda ajan döngüsünü (akışlı cevap + araçlar) çalıştırır; yerel modda
     * telefondaki modeli kullanır. Son parametre durum metni geri çağrısıdır.
     */
    suspend fun ask(
        userText: String,
        listener: AgentListener? = null,
        onStatus: (String) -> Unit = {}
    ): String {
        if (prefs.localMode) return askLocal(userText, onStatus)
        return Agent(ctx).run(userText, onStatus, listener)
    }

    suspend fun draftReply(sender: String, text: String): String {
        if (prefs.localMode) {
            val localModel = local(ctx, prefs)
            if (!localModel.isAvailable()) return ""
            val prompt = buildLocalPrompt(
                "Gelen mesaja kısa ve doğal bir cevap taslağı yaz. Sadece cevabı yaz.",
                emptyList(),
                "$sender: $text"
            )
            return cleanLocalReply(localModel.generate(prompt))
        }
        if (!llm.isConfigured()) return ""
        val resp = llm.chat(
            listOf(
                ChatMessage("system", buildSystemPrompt()),
                ChatMessage("user", "Şu gelen mesaja kısa bir cevap taslağı yaz. Sadece cevabı yaz: $sender: $text")
            )
        )
        return resp.content
    }

    /** Yerel model (telefonda çalışan) ile sohbet; araçlar için basit kural yönlendirmesi. */
    private suspend fun askLocal(userText: String, onStatus: (String) -> Unit): String {
        val localModel = local(ctx, prefs)
        if (!localModel.isAvailable()) {
            return "Yerel mod açık ama model seçilmemiş. Ayarlar'dan bir .task model dosyası seç veya yerel modu kapat."
        }

        val history = historyForLlm(2).toMutableList()
        if (history.isNotEmpty() && history.last().first == "user" && history.last().second == userText) {
            history.removeAt(history.size - 1)
        }

        var searchContext = ""
        if (needsWeb(userText)) {
            val query = searchQuery(userText)
            if (query.isNotBlank()) {
                onStatus("🌐 İnternette aranıyor: $query")
                val results = withContext(Dispatchers.IO) {
                    try {
                        WebTools.search(query)
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
                if (results.isNotEmpty()) {
                    searchContext = results.take(2).joinToString("\n") {
                        "- ${it.title.take(70)}: ${it.snippet.take(100)}"
                    }
                }
            }
        }

        val action = localAction(userText)
        val system = "Sen Asistan adlı Türkçe asistansın. Kısa ve doğal cevap ver. " +
            "Arama sonuçları verildiyse onları kullan, uydurma."
        val userMsg = buildString {
            append(userText.take(1200))
            if (searchContext.isNotBlank()) {
                append("\n\nArama sonuçları:\n").append(searchContext)
            }
            if (action != null) append("\n\n(İstek üzerine şu işlem yapıldı: ").append(action).append(")")
        }

        val prompt = buildLocalPrompt(system, history, userMsg)

        onStatus("🧠 Yerel model düşünüyor…")
        val reply = cleanLocalReply(localModel.generate(prompt))
        return if (action != null && !reply.contains(action.take(12))) "$action\n$reply" else reply
    }

    /** Model ailesine göre sohbet şablonu (Qwen=ChatML, Gemma, Llama 3, düz metin). */
    private fun buildLocalPrompt(
        system: String,
        history: List<Pair<String, String>>,
        userMsg: String
    ): String {
        val turns = history.takeLast(1)
        return when (prefs.localTemplate) {
            "gemma" -> buildString {
                append("<start_of_turn>user\n").append(system).append("\n\n")
                turns.forEach { (role, text) ->
                    append(if (role == "assistant") "Asistan: " else "Kullanıcı: ")
                        .append(text.take(200)).append('\n')
                }
                append(userMsg).append("<end_of_turn>\n<start_of_turn>model\n")
            }

            "llama" -> buildString {
                append("<|begin_of_text|><|start_header_id|>system<|end_header_id|>\n")
                append(system).append("<|eot_id|>")
                turns.forEach { (role, text) ->
                    append("<|start_header_id|>").append(if (role == "assistant") "assistant" else "user")
                        .append("<|end_header_id|>\n").append(text.take(200)).append("<|eot_id|>")
                }
                append("<|start_header_id|>user<|end_header_id|>\n").append(userMsg).append("<|eot_id|>")
                append("<|start_header_id|>assistant<|end_header_id|>\n")
            }

            "plain" -> buildString {
                append(system).append('\n')
                turns.forEach { (role, text) ->
                    append(if (role == "assistant") "Asistan: " else "Kullanıcı: ")
                        .append(text.take(200)).append('\n')
                }
                append("Kullanıcı: ").append(userMsg).append("\nAsistan:")
            }

            else -> buildString { // qwen / ChatML
                append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
                turns.forEach { (role, text) ->
                    append("<|im_start|>").append(if (role == "assistant") "assistant" else "user")
                        .append('\n').append(text.take(200)).append("<|im_end|>\n")
                }
                append("<|im_start|>user\n").append(userMsg).append("<|im_end|>\n")
                append("<|im_start|>assistant\n")
            }
        }
    }

    /** Küçük modellerin özel token / istem tekrarı artıklarını temizler. */
    private fun cleanLocalReply(reply: String): String {
        var r = reply
        r = r.replace(Regex("<\\|im_end\\|>.*", RegexOption.DOT_MATCHES_ALL), "")
        r = r.replace(Regex("<\\|.*?\\|>"), "")
        r = r.replace(Regex("<end_of_turn>.*", RegexOption.DOT_MATCHES_ALL), "")
        r = r.replace(Regex("<start_of_turn>.*", RegexOption.DOT_MATCHES_ALL), "")
        r = r.replace(Regex("<\\|eot_id\\|>.*", RegexOption.DOT_MATCHES_ALL), "")
        r = r.lines().takeWhile { line ->
            !line.trim().startsWith("Kullanıcı:") && !line.trim().startsWith("[İnternet sonuçları]")
        }.joinToString("\n")
        r = r.trim().removeSuffix("Asistan:").trim()
        return r.ifBlank { "(model boş cevap verdi)" }
    }

    /** "KPSS'yi araştır" gibi komutlardan aramaya uygun sorgu çıkarır. */
    private fun searchQuery(text: String): String {
        var q = text
        val stop = listOf(
            "araştırmaları yap", "araştırma yap", "internette", "internet'te", "web'de", "webde",
            "google'da", "araştır", "araştırması", "arat", "hakkında bilgi ver", "bilgi ver",
            "bul", "bak", "yap", "lütfen", "ara"
        )
        stop.forEach { q = q.replace(it, " ", ignoreCase = true) }
        q = q.replace(Regex("\\s+"), " ").trim().trim(',', '.', ':', ';', '-')
        return q
    }

    /** Yerel modda model aracı çağıramadığı için açık istekleri doğrudan uygular. */
    private fun localAction(text: String): String? {
        val t = AppTools.normalize(text)
        if (Regex("\\bac\\b").containsMatchIn(t)) {
            val candidate = t
                .replace(Regex("\\b(lutfen|hemen|bir|uygulamayi|uygulamasini|uygulama|acar|misin|misiniz|ac)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (candidate.length > 1) {
                val matches = AppTools.findApps(ctx, candidate)
                if (matches.isNotEmpty()) return AppTools.openApp(ctx, candidate)
            }
        }
        return null
    }

    fun recordMessage(sender: String, app: String, text: String, outgoing: Boolean) {
        db.addMessage(sender, app, text, outgoing)
    }

    /** Ayarlar'daki "Yerel modeli test et" için kısa bir deneme. */
    suspend fun testLocal(): String {
        val localModel = local(ctx, prefs)
        if (!localModel.isAvailable()) return "Önce bir .task model dosyası seç."
        val prompt = buildLocalPrompt(
            "Sen yardımcı bir asistansın.",
            emptyList(),
            "Merhaba, kendini tek cümleyle tanıt."
        )
        return cleanLocalReply(localModel.generate(prompt))
    }

    private fun needsWeb(text: String): Boolean {
        if (Regex("https?://").containsMatchIn(text)) return true
        val t = AppTools.normalize(text)
        val keys = listOf(
            "arastir", "arat", "internette", "web de", "webde", "google", "haber",
            "guncel", "son surum", "fiyat", "hava durumu", "kimdir", "dolar",
            "euro", "kur", "puan", "yorum", "en son"
        )
        return keys.any { t.contains(it) }
    }
}
