package com.asistan.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** Plan hatırlatıcılarını AlarmManager ile zamanlar. */
object PlanAlarms {

    private fun pending(ctx: Context, planId: Long): PendingIntent {
        val intent = Intent(ctx, PlanAlarmReceiver::class.java).putExtra("planId", planId)
        return PendingIntent.getBroadcast(
            ctx, planId.toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(ctx: Context, plan: Plan) {
        if (plan.done || plan.whenMillis <= System.currentTimeMillis()) return
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, plan.whenMillis, pending(ctx, plan.id))
        } catch (_: Exception) {
        }
    }

    fun cancel(ctx: Context, planId: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pending(ctx, planId))
    }

    fun rescheduleAll(ctx: Context) {
        try {
            MsgDb(ctx).plans(false).forEach { schedule(ctx, it) }
        } catch (_: Exception) {
        }
    }
}
