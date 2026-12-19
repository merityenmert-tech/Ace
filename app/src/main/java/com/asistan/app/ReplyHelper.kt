package com.asistan.app

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** Bildirimdeki "Yanıtla" (RemoteInput) alanına metin yazıp gönderir. */
object ReplyHelper {

    fun canReply(n: Notification): Boolean =
        n.actions?.any { action ->
            action.remoteInputs?.any { it.resultKey != null } == true
        } == true

    fun reply(context: Context, n: Notification, text: String): Boolean {
        val action = n.actions?.firstOrNull { a ->
            a.remoteInputs?.any { it.resultKey != null } == true
        } ?: return false
        val remoteInput = action.remoteInputs?.firstOrNull { it.resultKey != null } ?: return false

        val intent = Intent()
        val bundle = Bundle().apply {
            putCharSequence(remoteInput.resultKey, text)
        }
        RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
        return try {
            action.actionIntent.send(context, 0, intent)
            true
        } catch (e: Exception) {
            false
        }
    }
}
