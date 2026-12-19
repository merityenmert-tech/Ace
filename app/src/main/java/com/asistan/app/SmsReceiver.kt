package com.asistan.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.telephony.SmsMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Gelen SMS'i kaydeder; otomatik cevap açıksa taslak yazıp gönderir. */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "android.provider.Telephony.SMS_RECEIVED") return
        val pdus = intent.extras?.get("pdus") as? Array<*> ?: return
        val format = intent.extras?.getString("format")

        fun parse(pdu: Any?): SmsMessage? {
            val bytes = pdu as? ByteArray ?: return null
            return try {
                SmsMessage.createFromPdu(bytes, format)
            } catch (e: Exception) {
                null
            }
        }

        val sender = parse(pdus.firstOrNull())?.originatingAddress ?: "SMS"
        val body = pdus.mapNotNull { parse(it)?.messageBody }.joinToString("")
        if (body.isBlank()) return

        val engine = AssistantEngine(context)
        engine.recordMessage(sender, "SMS", body, false)

        if (Prefs(context).autoReply) {
            val pending = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    val draft = engine.draftReply(sender, body)
                    if (draft.isNotBlank()) {
                        SmsManager.getDefault().sendTextMessage(sender, null, draft, null, null)
                        engine.recordMessage("Asistan", "SMS", draft, true)
                    }
                } catch (_: Exception) {
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
