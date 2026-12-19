package com.asistan.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Rehber, SMS, arama, WhatsApp gönderme, ses/fener/parlaklık, dosya yazma gibi cihaz araçları. */
object DeviceTools {

    data class Contact(val name: String, val number: String)
    data class Resolution(val contact: Contact?, val error: String?)

    fun hasPerm(ctx: Context, perm: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    // ---------- rehber ----------

    fun resolve(ctx: Context, to: String): Resolution {
        val raw = to.trim()
        if (raw.isEmpty()) return Resolution(null, "Alıcı belirtilmedi.")
        val digits = raw.replace(Regex("[^0-9+]"), "")
        if (digits.length >= 7 && Regex("^[+0-9 ()-]+$").matches(raw)) {
            return Resolution(Contact(raw, digits), null)
        }
        if (!hasPerm(ctx, Manifest.permission.READ_CONTACTS)) {
            return Resolution(null, "Rehber izni yok. Kurulum ekranından Rehber iznini ver ya da numarayı söyle.")
        }
        val all = ArrayList<Contact>()
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0) ?: continue
                    val num = c.getString(1) ?: continue
                    all.add(Contact(n, num))
                }
            }
        } catch (e: Exception) {
            return Resolution(null, "Rehber okunamadı: ${e.message}")
        }
        val q = AppTools.normalize(raw)
        val exact = all.filter { AppTools.normalize(it.name) == q }
        val words = all.filter { c -> AppTools.normalize(c.name).split(" ").any { it == q } }
        val starts = all.filter { AppTools.normalize(it.name).startsWith(q) }
        val contains = all.filter { AppTools.normalize(it.name).contains(q) }
        val found = listOf(exact, words, starts, contains).firstOrNull { it.isNotEmpty() } ?: emptyList()
        if (found.isEmpty()) return Resolution(null, "Rehberde \"$raw\" bulunamadı.")
        val names = found.map { it.name }.distinct()
        if (names.size > 1) {
            return Resolution(null, "Birden fazla kişi var: ${names.take(5).joinToString()}. Hangisi?")
        }
        return Resolution(found.first(), null)
    }

    fun findContact(ctx: Context, name: String): String {
        val r = resolve(ctx, name)
        return r.contact?.let { "${it.name}: ${it.number}" } ?: (r.error ?: "Bulunamadı.")
    }

    // ---------- SMS / arama / WhatsApp ----------

    fun sendSms(ctx: Context, number: String, text: String): String {
        if (!hasPerm(ctx, Manifest.permission.SEND_SMS)) return "SMS izni yok. Kurulum ekranından izin ver."
        return try {
            @Suppress("DEPRECATION")
            val sm: SmsManager = (if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else null)
                ?: SmsManager.getDefault()
            val parts = sm.divideMessage(text)
            if (parts.size > 1) sm.sendMultipartTextMessage(number, null, parts, null, null)
            else sm.sendTextMessage(number, null, text, null, null)
            MsgDb(ctx).addMessage("Asistan", "SMS", text, true)
            "SMS gönderildi."
        } catch (e: Exception) {
            "SMS gönderilemedi: ${e.message}"
        }
    }

    fun call(ctx: Context, number: String): String {
        val digits = number.replace(Regex("[^0-9+*#]"), "")
        if (digits.isBlank()) return "Numara anlaşılmadı."
        if (!hasPerm(ctx, Manifest.permission.CALL_PHONE)) {
            return AppTools.dial(ctx, digits) + " (Arama izni yok, çevirici açıldı; yeşil tuşa basman gerekir.)"
        }
        return try {
            val i = Intent(Intent.ACTION_CALL, Uri.parse("tel:$digits")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            "Aranıyor: $number"
        } catch (e: Exception) {
            "Arama başlatılamadı: ${e.message}"
        }
    }

    private fun waNumber(ctx: Context, num: String): String {
        var d = num.replace(Regex("[^0-9+]"), "")
        if (d.startsWith("+")) return d.substring(1)
        if (d.startsWith("00")) return d.substring(2)
        if (d.startsWith("0")) d = d.substring(1)
        return Prefs(ctx).countryCode + d
    }

    private fun installed(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }

    /** WhatsApp sohbetini açar, mesajı yazar ve (erişilebilirlik açıksa) Gönder'e basar. */
    suspend fun whatsappSend(ctx: Context, number: String, message: String?, autoSend: Boolean): String {
        val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { installed(ctx, it) }
            ?: return "WhatsApp kurulu değil."
        var url = "https://wa.me/${waNumber(ctx, number)}"
        if (!message.isNullOrBlank()) url += "?text=" + URLEncoder.encode(message, "UTF-8")
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        } catch (e: Exception) {
            return "WhatsApp açılamadı: ${e.message}"
        }
        if (message.isNullOrBlank() || !autoSend) return "WhatsApp sohbeti açıldı."
        if (AsistanAccessibility.instance == null) {
            return "Mesaj WhatsApp'ta hazır yazıldı ama Gönder'e basamadım: Erişilebilirlik servisi kapalı. Sen Gönder'e bas ya da Kurulum'dan servisi aç."
        }
        delay(1800)
        repeat(12) {
            val a = AsistanAccessibility.instance
            if (a != null && a.clickByLabels(listOf("Gönder", "Send"))) {
                MsgDb(ctx).addMessage("Asistan", "WhatsApp", message, true)
                return "WhatsApp mesajı gönderildi."
            }
            delay(600)
        }
        return "Mesaj yazıldı ama Gönder düğmesini bulamadım. Ekranda Gönder'e basman gerekebilir."
    }

    // ---------- sistem ----------

    fun setVolume(ctx: Context, percent: Int): String {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return "Ses servisi yok."
        return try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val p = percent.coerceIn(0, 100)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, p * max / 100, AudioManager.FLAG_SHOW_UI)
            "Ses %$p yapıldı."
        } catch (e: Exception) {
            "Ses ayarlanamadı: ${e.message}"
        }
    }

    fun torch(ctx: Context, on: Boolean): String {
        val cm = ctx.getSystemService(CameraManager::class.java) ?: return "Kamera servisi yok."
        return try {
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Bu telefonda fener bulunamadı."
            cm.setTorchMode(id, on)
            if (on) "Fener açıldı." else "Fener kapandı."
        } catch (e: Exception) {
            "Fener kontrol edilemedi: ${e.message}"
        }
    }

    fun setBrightness(ctx: Context, percent: Int): String {
        if (!Settings.System.canWrite(ctx)) {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
            return "Parlaklık için 'Sistem ayarlarını değiştirme' izni gerekiyor; izin ekranını açtım."
        }
        return try {
            val p = percent.coerceIn(1, 100)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, p * 255 / 100)
            "Parlaklık %$p yapıldı."
        } catch (e: Exception) {
            "Parlaklık ayarlanamadı: ${e.message}"
        }
    }

    fun batteryPercent(ctx: Context): Int {
        return try {
            val bm = ctx.getSystemService(BatteryManager::class.java)
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        } catch (e: Exception) {
            -1
        }
    }

    fun deviceInfo(ctx: Context): String {
        val charging = try {
            val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        } catch (e: Exception) {
            false
        }
        val now = SimpleDateFormat("dd.MM.yyyy EEEE HH:mm", Locale("tr", "TR")).format(Date())
        val app = AsistanAccessibility.currentPackage.ifBlank { "bilinmiyor" }
        return "Tarih/saat: $now\nPil: %${batteryPercent(ctx)}${if (charging) " (şarjda)" else ""}\n" +
            "Ön plandaki uygulama: $app\n" +
            "Cihaz: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n" +
            "Erişilebilirlik (ekran kontrolü): ${if (AsistanAccessibility.isEnabled(ctx)) "açık" else "kapalı"}"
    }

    // ---------- dosya / pano ----------

    fun copyText(ctx: Context, text: String): String {
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return "Pano yok."
        cm.setPrimaryClip(ClipData.newPlainText("Asistan", text))
        return "Panoya kopyalandı."
    }

    fun writeFile(ctx: Context, name: String, content: String): String {
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "dosya.txt" }.take(80)
        val lower = safe.lowercase(Locale.ROOT)
        val mime = when {
            lower.endsWith(".txt") || lower.endsWith(".md") -> "text/plain"
            lower.endsWith(".html") || lower.endsWith(".htm") -> "text/html"
            lower.endsWith(".json") -> "application/json"
            lower.endsWith(".csv") -> "text/csv"
            else -> "application/octet-stream"
        }
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safe)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/Asistan")
                }
                val uri = ctx.contentResolver.insert(MediaStore.Files.getContentUri("external"), cv)
                    ?: return writeFileLocal(ctx, safe, content)
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                "Kaydedildi: Belgeler/Asistan/$safe"
            } else {
                writeFileLocal(ctx, safe, content)
            }
        } catch (e: Exception) {
            writeFileLocal(ctx, safe, content)
        }
    }

    private fun writeFileLocal(ctx: Context, safe: String, content: String): String {
        return try {
            val dir = ctx.getExternalFilesDir("Asistan") ?: ctx.filesDir
            val f = File(dir, safe)
            f.writeText(content)
            "Kaydedildi: ${f.absolutePath}"
        } catch (e: Exception) {
            "Dosya yazılamadı: ${e.message}"
        }
    }
}
