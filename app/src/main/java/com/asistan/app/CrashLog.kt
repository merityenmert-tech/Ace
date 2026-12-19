package com.asistan.app

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Çökmeleri ve yerel model hatalarını dosyaya yazar (Ayarlar'dan görüntülenebilir). */
object CrashLog {

    private const val FILE_NAME = "hata-gunlugu.txt"

    fun file(ctx: Context): File = File(ctx.filesDir, FILE_NAME)

    fun record(ctx: Context, title: String, t: Throwable) {
        try {
            val sw = StringWriter()
            t.printStackTrace(PrintWriter(sw))
            val stamp = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale("tr", "TR")).format(Date())
            val f = file(ctx)
            val old = if (f.exists()) f.readText().takeLast(20_000) else ""
            f.writeText("$old\n[$stamp] $title\n${sw.toString().take(4000)}\n")
        } catch (_: Exception) {
        }
    }

    /** Yerel modelde hangi adıma kadar gelindiğini kaydeder (çökme sonrası iz bulmak için). */
    fun breadcrumb(ctx: Context, step: String) {
        try {
            val stamp = SimpleDateFormat("HH:mm:ss", Locale("tr", "TR")).format(Date())
            file(ctx).appendText("[$stamp] ADIM: $step\n")
        } catch (_: Exception) {
        }
    }

    fun lastBreadcrumb(ctx: Context): String? {
        return try {
            val f = file(ctx)
            if (!f.exists()) null
            else f.readLines().lastOrNull { it.contains("ADIM:") }?.substringAfter("ADIM:")
        } catch (e: Exception) {
            null
        }
    }

    fun read(ctx: Context): String {
        val f = file(ctx)
        return if (f.exists()) f.readText().ifBlank { "(günlük boş)" } else "(henüz hata kaydı yok)"
    }

    fun clear(ctx: Context) {
        try {
            file(ctx).delete()
        } catch (_: Exception) {
        }
    }
}
