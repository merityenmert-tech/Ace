package com.asistan.app

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** WhatsApp / Telegram / Instagram bildirimlerini yakalar, kaydeder ve istenirse cevaplar. */
class NotifierService : NotificationListenerService() {

    private lateinit var engine: AssistantEngine
    private lateinit var prefs: Prefs
    private var ready = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seen = HashSet<String>()
    private val watched = mapOf(
        "com.whatsapp" to "WhatsApp",
        "org.telegram.messenger" to "Telegram",
        "com.instagram.android" to "Instagram"
    )

    override fun onCreate() {
        super.onCreate()
        engine = AssistantEngine(this)
        prefs = Prefs(this)
        ready = true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!ready || sbn.isOngoing) return
        val appName = watched[sbn.packageName] ?: return
        val notification: Notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val extras = notification.extras ?: return

        val sender = extras.getCharSequence(NotificationCompat.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        var text = extras.getCharSequence(NotificationCompat.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            text = extras.getCharSequence(NotificationCompat.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        }
        if (sender.isEmpty() || text.isEmpty()) return

        val key = sbn.key + "|" + text
        synchronized(seen) {
            if (!seen.add(key)) return
            if (seen.size > 500) seen.clear()
        }

        engine.recordMessage(sender, appName, text, false)

        if (prefs.autoReply) {
            scope.launch {
                val draft = engine.draftReply(sender, text)
                if (draft.isNotBlank() && ReplyHelper.reply(this@NotifierService, notification, draft)) {
                    engine.recordMessage("Asistan", appName, draft, true)
                }
            }
        }
    }
}
