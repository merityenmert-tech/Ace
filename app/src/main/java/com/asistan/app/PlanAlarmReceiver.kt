package com.asistan.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlanAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("planId", -1)
        val plan = try {
            MsgDb(context).plans(true).firstOrNull { it.id == id }
        } catch (e: Exception) {
            null
        } ?: return
        if (plan.done) return
        showNotification(context, plan)
    }

    private fun showNotification(context: Context, plan: Plan) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel("plans", "Planlar", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val open = PendingIntent.getActivity(
            context, plan.id.toInt(), Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val time = SimpleDateFormat("HH:mm", Locale("tr", "TR")).format(Date(plan.whenMillis))
        val n = NotificationCompat.Builder(context, "plans")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("⏰ Plan: ${plan.title}")
            .setContentText("Saat $time – hatırlatıcı")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            nm.notify(plan.id.toInt(), n)
        } catch (_: SecurityException) {
        }
    }
}
