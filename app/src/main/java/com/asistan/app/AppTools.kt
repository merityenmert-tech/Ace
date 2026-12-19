package com.asistan.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import java.net.URLEncoder
import java.util.Locale

/** Uygulama açma ve diğer uygulamalara bağlanma (intent) araçları. */
object AppTools {

    data class AppEntry(val label: String, val pkg: String)

    fun normalize(s: String): String {
        var t = s.lowercase(Locale("tr", "TR"))
        val map = mapOf('ı' to 'i', 'ş' to 's', 'ğ' to 'g', 'ü' to 'u', 'ö' to 'o', 'ç' to 'c', 'â' to 'a', 'î' to 'i')
        t = t.map { map[it] ?: it }.joinToString("")
        return t.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    fun launchableApps(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val infos = pm.queryIntentActivities(intent, 0)
        return infos
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.pkg != ctx.packageName && it.label.isNotBlank() }
            .distinctBy { it.pkg }
            .sortedBy { normalize(it.label) }
    }

    fun findApps(ctx: Context, query: String): List<AppEntry> {
        val all = launchableApps(ctx)
        val q = normalize(query)
        if (q.isBlank()) return emptyList()
        val exact = all.filter { normalize(it.label) == q }
        if (exact.isNotEmpty()) return exact
        val starts = all.filter { normalize(it.label).startsWith(q) }
        if (starts.isNotEmpty()) return starts
        val contains = all.filter {
            val n = normalize(it.label)
            n.contains(q) || q.contains(n)
        }
        if (contains.isNotEmpty()) return contains
        val tokens = q.split(" ").filter { it.length > 2 }
        return all.filter { a -> tokens.any { normalize(a.label).contains(it) } }.take(8)
    }

    fun openApp(ctx: Context, name: String): String {
        val matches = findApps(ctx, name)
        if (matches.isEmpty()) {
            return "Uygulama bulunamadı: \"$name\". list_apps ile kurulu uygulamalara bakabilirim."
        }
        val app = matches.first()
        val intent = ctx.packageManager.getLaunchIntentForPackage(app.pkg)
            ?: return "\"${app.label}\" için açılacak ekran yok."
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            val extra = if (matches.size > 1)
                "\nDiğer eşleşmeler: " + matches.drop(1).take(5).joinToString { it.label } else ""
            "Açıldı: ${app.label} (${app.pkg})$extra"
        } catch (e: Exception) {
            "Açılamadı: ${e.message}"
        }
    }

    fun listApps(ctx: Context): String {
        val apps = launchableApps(ctx)
        if (apps.isEmpty()) return "Kurulu uygulama bulunamadı."
        return apps.joinToString("\n") { "• ${it.label}" }
    }

    private fun launch(ctx: Context, intent: Intent): String {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            "Tamam, açtım."
        } catch (e: Exception) {
            "Açılamadı: ${e.message}"
        }
    }

    fun openUrl(ctx: Context, url: String): String {
        val fixed = if (url.startsWith("http://") || url.startsWith("https://") || url.contains(":")) url
        else "https://$url"
        return launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(fixed)))
    }

    fun whatsapp(ctx: Context, phone: String?, message: String?): String {
        val digits = phone?.replace(Regex("[^0-9+]"), "")?.replace("+", "") ?: ""
        var url = if (digits.isNotEmpty()) "https://wa.me/$digits" else "https://wa.me/"
        if (!message.isNullOrBlank()) {
            url += "?text=" + URLEncoder.encode(message, "UTF-8")
        }
        return openUrl(ctx, url)
    }

    fun youtube(ctx: Context, query: String): String {
        val enc = URLEncoder.encode(query, "UTF-8")
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$enc"))
        val pkg = "com.google.android.youtube"
        return if (ctx.packageManager.getLaunchIntentForPackage(pkg) != null) {
            web.setPackage(pkg)
            launch(ctx, web)
        } else launch(ctx, web)
    }

    fun maps(ctx: Context, place: String): String {
        val enc = Uri.encode(place)
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$enc"))
        return launch(ctx, geo)
    }

    fun dial(ctx: Context, phone: String): String {
        val digits = phone.replace(Regex("[^0-9+*#]"), "")
        if (digits.isBlank()) return "Telefon numarası anlaşılmadı."
        return launch(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")))
    }

    fun smsCompose(ctx: Context, phone: String, text: String?): String {
        val digits = phone.replace(Regex("[^0-9+]"), "")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits"))
        if (!text.isNullOrBlank()) intent.putExtra("sms_body", text)
        return launch(ctx, intent)
    }

    fun share(ctx: Context, text: String): String {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        return launch(ctx, Intent.createChooser(send, "Paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun setAlarm(ctx: Context, hour: Int, minute: Int, label: String?): String {
        if (hour !in 0..23 || minute !in 0..59) return "Saat geçersiz: $hour:$minute"
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (!label.isNullOrBlank()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label)
        return launch(ctx, intent)
    }

    fun addCalendarEvent(ctx: Context, title: String, startMillis: Long, durationMin: Int): String {
        val intent = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMillis + durationMin * 60_000L)
        return launch(ctx, intent)
    }

    fun openSettings(ctx: Context, which: String): String {
        val key = normalize(which).replace(" ", "")
        val action = when {
            key.contains("wifi") || key.contains("internet") -> Settings.ACTION_WIFI_SETTINGS
            key.contains("bluetooth") -> Settings.ACTION_BLUETOOTH_SETTINGS
            key.contains("pil") || key.contains("battery") -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            key.contains("uygulama") || key.contains("apps") -> Settings.ACTION_APPLICATION_SETTINGS
            key.contains("ses") || key.contains("sound") -> Settings.ACTION_SOUND_SETTINGS
            key.contains("ekran") || key.contains("display") -> Settings.ACTION_DISPLAY_SETTINGS
            key.contains("konum") || key.contains("location") -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            key.contains("bildirim") || key.contains("notification") -> "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"
            key.contains("veri") || key.contains("data") -> Settings.ACTION_DATA_ROAMING_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return launch(ctx, Intent(action))
    }
}
