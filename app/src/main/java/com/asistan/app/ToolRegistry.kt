package com.asistan.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Asistanın araçları: internet araştırma, uygulama/mesaj/arama, sistem ayarları,
 * ekran kontrolü (erişilebilirlik), dosya yazma.
 */
object ToolRegistry {

    // ---------- şema yardımcıları ----------

    private fun str(desc: String): JSONObject = JSONObject().put("type", "string").put("description", desc)
    private fun num(desc: String): JSONObject = JSONObject().put("type", "integer").put("description", desc)
    private fun bool(desc: String): JSONObject = JSONObject().put("type", "boolean").put("description", desc)

    private fun tool(name: String, desc: String, props: Map<String, JSONObject>, required: List<String>): JSONObject {
        val properties = JSONObject()
        props.forEach { (k, v) -> properties.put(k, v) }
        val params = JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("required", JSONArray(required))
        return JSONObject()
            .put("type", "function")
            .put("function", JSONObject().put("name", name).put("description", desc).put("parameters", params))
    }

    private val defs: Map<String, JSONObject> by lazy {
        val l = LinkedHashMap<String, JSONObject>()
        fun add(t: JSONObject) { l[t.getJSONObject("function").getString("name")] = t }

        add(tool("web_search", "İnternette arama yapar. Güncel bilgi, haber, fiyat, hava, araştırma için.",
            mapOf("query" to str("Arama sorgusu")), listOf("query")))
        add(tool("fetch_url", "Bir web sayfasının metnini okur.",
            mapOf("url" to str("http/https adresi")), listOf("url")))
        add(tool("open_app", "Kurulu bir uygulamayı adıyla açar.",
            mapOf("app_name" to str("Uygulama adı")), listOf("app_name")))
        add(tool("list_apps", "Kurulu uygulamaları listeler.", emptyMap(), emptyList()))
        add(tool("open_url", "Web adresini tarayıcıda açar.",
            mapOf("url" to str("Adres")), listOf("url")))
        add(tool("send_whatsapp",
            "WhatsApp'tan mesaj gönderir (kullanıcıdan onay uygulama tarafından alınır). Kişi adını ek almadan ver.",
            mapOf("to" to str("Kişi adı (rehberden) veya telefon numarası"), "message" to str("Mesaj metni")),
            listOf("to", "message")))
        add(tool("send_sms", "SMS gönderir (onay uygulama tarafından alınır).",
            mapOf("to" to str("Kişi adı veya numara"), "message" to str("Mesaj metni")), listOf("to", "message")))
        add(tool("call_phone", "Telefonla arar (onay uygulama tarafından alınır).",
            mapOf("to" to str("Kişi adı veya numara")), listOf("to")))
        add(tool("find_contact", "Rehberden kişinin numarasını bulur.",
            mapOf("name" to str("Kişi adı")), listOf("name")))
        add(tool("youtube_search", "YouTube'da arar.",
            mapOf("query" to str("Aranacak")), listOf("query")))
        add(tool("maps_search", "Haritada yer arar.",
            mapOf("place" to str("Yer/adres")), listOf("place")))
        add(tool("share_text", "Metni paylaşma menüsüyle paylaşır.",
            mapOf("text" to str("Metin")), listOf("text")))
        add(tool("set_alarm", "Alarm kurar.",
            mapOf("hour" to num("Saat 0-23"), "minute" to num("Dakika 0-59"), "label" to str("Not")),
            listOf("hour", "minute")))
        add(tool("add_calendar_event", "Takvime etkinlik ekler.",
            mapOf("title" to str("Başlık"), "start" to str("gg.aa.yyyy ss:dd"), "duration_minutes" to num("Süre dk")),
            listOf("title", "start")))
        add(tool("open_settings", "Telefon ayarlarından bir ekranı açar.",
            mapOf("screen" to str("wifi, bluetooth, pil, ses, ekran, konum, bildirim, uygulamalar")), emptyList()))
        add(tool("add_plan", "Hatırlatıcı/plan ekler; zamanı gelince bildirim verir.",
            mapOf("title" to str("Başlık"), "when" to str("gg.aa.yyyy ss:dd")), listOf("title", "when")))
        add(tool("set_volume", "Medya sesini ayarlar.",
            mapOf("percent" to num("0-100")), listOf("percent")))
        add(tool("set_flashlight", "Feneri açar/kapatır.",
            mapOf("on" to bool("true açar, false kapatır")), listOf("on")))
        add(tool("set_brightness", "Ekran parlaklığını ayarlar.",
            mapOf("percent" to num("1-100")), listOf("percent")))
        add(tool("device_info", "Saat/tarih, pil, ön plandaki uygulama bilgisini verir.", emptyMap(), emptyList()))
        add(tool("write_file", "Kodu/metni Belgeler/Asistan klasörüne dosya olarak kaydeder.",
            mapOf("name" to str("Dosya adı, uzantılı (ör. app.py)"), "content" to str("Dosya içeriği")),
            listOf("name", "content")))
        add(tool("copy_text", "Metni panoya kopyalar.",
            mapOf("text" to str("Metin")), listOf("text")))
        // ekran kontrolü (erişilebilirlik)
        add(tool("read_screen", "Ekrandaki yazıları ve düğmeleri numaralı listeler. Ekranı kontrol etmeden önce çağır.",
            emptyMap(), emptyList()))
        add(tool("tap_text", "Ekranda yazısı/etiketi eşleşen öğeye dokunur.",
            mapOf("text" to str("Öğenin yazısı")), listOf("text")))
        add(tool("tap_index", "read_screen listesindeki numaralı öğeye dokunur.",
            mapOf("index" to num("Liste numarası")), listOf("index")))
        add(tool("tap_xy", "Ekranda koordinata dokunur (piksel).",
            mapOf("x" to num("x"), "y" to num("y")), listOf("x", "y")))
        add(tool("type_text", "Odaktaki/ilk yazı alanına metin yazar (şifre alanına yazmaz).",
            mapOf("text" to str("Metin"), "submit" to bool("Yazınca Enter'a bas")), listOf("text")))
        add(tool("scroll", "Ekranı kaydırır.",
            mapOf("direction" to str("asagi veya yukari")), listOf("direction")))
        add(tool("press_key", "Sistem tuşu: geri, ana ekran, son uygulamalar, bildirimler, hızlı ayarlar, kilitle, ekran görüntüsü.",
            mapOf("key" to str("Tuş adı")), listOf("key")))
        add(tool("wait", "Ekranın yüklenmesi için bekler (en çok 5 sn).",
            mapOf("seconds" to num("Saniye")), listOf("seconds")))
        l
    }

    private val screenTools = listOf("read_screen", "tap_text", "tap_index", "tap_xy", "type_text", "scroll", "press_key", "wait")

    /**
     * İsteğe göre daraltılmış araç listesi: her istekte tüm şemaları göndermek ücretsiz
     * katmanların dakikalık token sınırını doldurur.
     */
    fun definitionsFor(ctx: Context, userText: String): JSONArray {
        val t = AppTools.normalize(userText)
        val want = LinkedHashSet<String>()
        want += listOf("web_search", "open_app", "send_whatsapp", "send_sms", "call_phone", "device_info")
        if (AsistanAccessibility.isEnabled(ctx)) want += screenTools
        fun any(vararg k: String) = k.any { t.contains(it) }

        if (Regex("https?://").containsMatchIn(userText) || any("oku", "sayfa", "link", "site")) want += listOf("fetch_url", "open_url")
        if (any("uygulama", "app")) want += "list_apps"
        if (any("numara", "rehber", "kimin", "kisi")) want += "find_contact"
        if (any("youtube", "video", "izle", "sarki", "muzik")) want += "youtube_search"
        if (any("harita", "adres", "nerede", "yol tarifi", "konum", "yakin")) want += "maps_search"
        if (any("paylas")) want += "share_text"
        if (any("alarm", "uyandir")) want += "set_alarm"
        if (any("takvim", "etkinlik", "toplanti", "randevu")) want += "add_calendar_event"
        if (any("ayar", "wifi", "bluetooth", "ucak")) want += "open_settings"
        if (any("plan", "hatirlat")) want += "add_plan"
        if (any("ses", "volume", "sessiz")) want += "set_volume"
        if (any("fener", "flas", "isik")) want += "set_flashlight"
        if (any("parlak")) want += "set_brightness"
        if (any("kod", "yaz", "dosya", "kaydet", "kopyala", "script", "program", "html", "python")) want += listOf("write_file", "copy_text")

        val out = JSONArray()
        want.forEach { n -> defs[n]?.let { out.put(it) } }
        return out
    }

    // ---------- çalıştırma ----------

    suspend fun execute(ctx: Context, name: String, arguments: String): String =
        withContext(Dispatchers.IO) {
            val args = try {
                if (arguments.isBlank()) JSONObject() else JSONObject(arguments)
            } catch (e: Exception) {
                JSONObject()
            }
            try {
                runTool(ctx, name, args)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                "Araç hatası ($name): ${e.message}"
            }
        }

    private suspend fun confirm(ctx: Context, question: String): String? {
        if (!Prefs(ctx).confirmActions) return null
        return if (Confirmer.confirm(question)) null
        else "Kullanıcı onaylamadı veya onay penceresi açık değildi; işlem yapılmadı."
    }

    private fun a11y(): AsistanAccessibility? = AsistanAccessibility.instance

    private const val NO_A11Y =
        "Ekran kontrolü kapalı: Erişilebilirlik servisi açık değil. Kullanıcıya Asistan → Ayarlar → Kurulum ve izinler'den açmasını söyle."

    private suspend fun runTool(ctx: Context, name: String, args: JSONObject): String {
        return when (name) {
            "web_search" -> {
                val q = args.optString("query").ifBlank { args.optString("q") }
                val results = WebTools.search(q)
                if (results.isEmpty()) "\"$q\" için sonuç bulunamadı."
                else buildString {
                    append("\"$q\" için internet sonuçları:\n")
                    results.take(6).forEachIndexed { i, r ->
                        append("${i + 1}) ${r.title}\n   ${r.url}\n")
                        if (r.snippet.isNotBlank()) append("   ${r.snippet.take(280)}\n")
                    }
                }
            }
            "fetch_url" -> "İçerik (${args.optString("url")}):\n" + WebTools.fetch(args.optString("url"))
            "open_app" -> AppTools.openApp(ctx, args.optString("app_name", args.optString("name")))
            "list_apps" -> AppTools.listApps(ctx)
            "open_url" -> AppTools.openUrl(ctx, args.optString("url"))
            "youtube_search" -> AppTools.youtube(ctx, args.optString("query"))
            "maps_search" -> AppTools.maps(ctx, args.optString("place"))
            "share_text" -> AppTools.share(ctx, args.optString("text"))
            "set_alarm" -> AppTools.setAlarm(ctx, args.optInt("hour", -1), args.optInt("minute", -1), args.optString("label").ifBlank { null })
            "add_calendar_event" -> {
                val start = parseDate(args.optString("start")) ?: System.currentTimeMillis()
                AppTools.addCalendarEvent(ctx, args.optString("title"), start, args.optInt("duration_minutes", 60))
            }
            "open_settings" -> AppTools.openSettings(ctx, args.optString("screen"))
            "add_plan" -> {
                val title = args.optString("title").ifBlank { "Hatırlatıcı" }
                val whenMillis = parseDate(args.optString("when")) ?: (System.currentTimeMillis() + 3_600_000)
                val id = MsgDb(ctx).addPlan(title, whenMillis)
                PlanAlarms.schedule(ctx, Plan(id, title, whenMillis, false))
                val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR"))
                "Plan eklendi: $title – ${fmt.format(java.util.Date(whenMillis))}"
            }

            "find_contact" -> DeviceTools.findContact(ctx, args.optString("name"))
            "send_whatsapp" -> {
                val r = DeviceTools.resolve(ctx, args.optString("to"))
                val c = r.contact ?: return r.error ?: "Alıcı bulunamadı."
                val msg = args.optString("message")
                if (msg.isNotBlank()) {
                    confirm(ctx, "${c.name} kişisine WhatsApp'tan göndereyim mi?\n\"${msg.take(200)}\"")?.let { return it }
                }
                DeviceTools.whatsappSend(ctx, c.number, msg.ifBlank { null }, true)
            }
            "send_sms" -> {
                val r = DeviceTools.resolve(ctx, args.optString("to"))
                val c = r.contact ?: return r.error ?: "Alıcı bulunamadı."
                val msg = args.optString("message")
                if (msg.isBlank()) return "Mesaj metni boş."
                confirm(ctx, "${c.name} kişisine SMS göndereyim mi?\n\"${msg.take(200)}\"")?.let { return it }
                DeviceTools.sendSms(ctx, c.number, msg)
            }
            "call_phone" -> {
                val r = DeviceTools.resolve(ctx, args.optString("to"))
                val c = r.contact ?: return r.error ?: "Kişi bulunamadı."
                confirm(ctx, "${c.name} aransın mı?")?.let { return it }
                DeviceTools.call(ctx, c.number)
            }

            "set_volume" -> DeviceTools.setVolume(ctx, args.optInt("percent", 50))
            "set_flashlight" -> DeviceTools.torch(ctx, args.optBoolean("on", true))
            "set_brightness" -> DeviceTools.setBrightness(ctx, args.optInt("percent", 50))
            "device_info" -> DeviceTools.deviceInfo(ctx)
            "write_file" -> DeviceTools.writeFile(ctx, args.optString("name"), args.optString("content"))
            "copy_text" -> DeviceTools.copyText(ctx, args.optString("text"))

            "read_screen" -> a11y()?.readScreen() ?: NO_A11Y
            "tap_text" -> { val a = a11y() ?: return NO_A11Y; val r = a.tapText(args.optString("text")); delay(700); r }
            "tap_index" -> { val a = a11y() ?: return NO_A11Y; val r = a.tapIndex(args.optInt("index", -1)); delay(700); r }
            "tap_xy" -> {
                val a = a11y() ?: return NO_A11Y
                val ok = a.tap(args.optInt("x", 0).toFloat(), args.optInt("y", 0).toFloat())
                delay(700)
                if (ok) "Dokunuldu." else "Dokunulamadı."
            }
            "type_text" -> { val a = a11y() ?: return NO_A11Y; val r = a.typeText(args.optString("text"), args.optBoolean("submit", false)); delay(500); r }
            "scroll" -> { val a = a11y() ?: return NO_A11Y; val r = a.scroll(args.optString("direction", "asagi")); delay(600); r }
            "press_key" -> { val a = a11y() ?: return NO_A11Y; val r = a.pressKey(args.optString("key")); delay(700); r }
            "wait" -> {
                val s = args.optInt("seconds", 1).coerceIn(1, 5)
                delay(s * 1000L)
                "$s sn beklendi."
            }
            else -> "Bilinmeyen araç: $name"
        }
    }

    fun parseDate(text: String?): Long? {
        if (text.isNullOrBlank()) return null
        val formats = listOf("dd.MM.yyyy HH:mm", "dd.MM.yyyy H:mm", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd HH:mm", "dd.MM.yyyy")
        for (f in formats) {
            try {
                return SimpleDateFormat(f, Locale("tr", "TR")).parse(text.trim())?.time
            } catch (_: Exception) {
            }
        }
        return text.trim().toLongOrNull()
    }

    /** Araç çağrısını kullanıcıya göstermek için kısa Türkçe etiket. */
    fun describe(name: String, arguments: String): String {
        val a = try {
            if (arguments.isBlank()) JSONObject() else JSONObject(arguments)
        } catch (e: Exception) {
            JSONObject()
        }
        return when (name) {
            "web_search" -> "🌐 Aranıyor: ${a.optString("query")}"
            "fetch_url" -> "📄 Sayfa okunuyor…"
            "open_app" -> "📱 Açılıyor: ${a.optString("app_name")}"
            "list_apps" -> "📱 Uygulamalar listeleniyor…"
            "open_url" -> "🔗 Bağlantı açılıyor…"
            "send_whatsapp" -> "💬 WhatsApp: ${a.optString("to")}"
            "send_sms" -> "✉️ SMS: ${a.optString("to")}"
            "call_phone" -> "📞 Arama: ${a.optString("to")}"
            "find_contact" -> "👤 Rehber: ${a.optString("name")}"
            "youtube_search" -> "▶️ YouTube: ${a.optString("query")}"
            "maps_search" -> "🗺️ Harita: ${a.optString("place")}"
            "share_text" -> "📤 Paylaşım açılıyor…"
            "set_alarm" -> "⏰ Alarm kuruluyor…"
            "add_calendar_event" -> "📅 Takvime ekleniyor…"
            "open_settings" -> "⚙️ Ayarlar açılıyor…"
            "add_plan" -> "🗒️ Plan ekleniyor…"
            "set_volume" -> "🔊 Ses ayarlanıyor…"
            "set_flashlight" -> "🔦 Fener…"
            "set_brightness" -> "🔆 Parlaklık…"
            "device_info" -> "ℹ️ Telefon durumu…"
            "write_file" -> "💾 Dosya yazılıyor: ${a.optString("name")}"
            "copy_text" -> "📋 Kopyalanıyor…"
            "read_screen" -> "👁️ Ekrana bakıyorum…"
            "tap_text", "tap_index", "tap_xy" -> "👆 Dokunuyorum…"
            "type_text" -> "⌨️ Yazıyorum…"
            "scroll" -> "↕️ Kaydırıyorum…"
            "press_key" -> "🔘 ${a.optString("key")}"
            "wait" -> "⏳ Bekliyorum…"
            else -> "🔧 $name"
        }
    }
}
