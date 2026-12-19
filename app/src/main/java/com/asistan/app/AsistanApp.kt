package com.asistan.app

import android.app.Application

class AsistanApp : Application() {
    override fun onCreate() {
        super.onCreate()

        // Önceki oturum yerel modelde çöktüyse güvenli moda geç ki uygulama açılabilsin.
        try {
            val prefs = Prefs(this)
            if (prefs.localMode) {
                val last = CrashLog.lastBreadcrumb(this)
                if (last != null && !last.contains("tamam") && !last.contains("yüklenemedi")) {
                    prefs.localMode = false
                    prefs.lastCrashInfo = last.trim()
                }
            }
        } catch (_: Exception) {
        }

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            CrashLog.record(this, "Çökme (${thread.name})", throwable)
            previous?.uncaughtException(thread, throwable)
        }
    }
}
