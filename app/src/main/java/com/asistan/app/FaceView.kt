package com.asistan.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/** Asistanın animasyonlu yüzü: gözler kırpar, dinlerken halka titreşir, konuşurken ağzı oynar. */
class FaceView(context: Context) : View(context) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    var state: State = State.IDLE
        set(v) {
            field = v
            invalidate()
        }

    /** Mikrofon ses seviyesi 0..1 (dinlerken halkayı büyütür). */
    var level: Float = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val rnd = java.util.Random()
    private var nextBlink = 0L
    private var blinkStart = 0L
    private var bg: RadialGradient? = null

    private fun dp(v: Float) = v * resources.displayMetrics.density

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bg = RadialGradient(
            w / 2f, h * 0.38f, min(w, h) * 0.7f,
            Color.parseColor("#33405A"), Color.parseColor("#141A24"), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(c: Canvas) {
        val t = SystemClock.uptimeMillis()
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f - dp(6f)
        val st = state

        // yüz zemini
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.shader = bg
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null

        // durum halkası
        paint.style = Paint.Style.STROKE
        when (st) {
            State.IDLE -> {
                paint.strokeWidth = dp(3f)
                paint.color = Color.parseColor("#B3FFB454")
                c.drawCircle(cx, cy, r, paint)
            }
            State.LISTENING -> {
                val pulse = ((t % 900) / 900f)
                paint.strokeWidth = dp(3.5f)
                paint.color = Color.parseColor("#FF4C8DFF")
                c.drawCircle(cx, cy, r, paint)
                paint.strokeWidth = dp(2f)
                paint.color = Color.argb(((1f - pulse) * 150).toInt(), 76, 141, 255)
                c.drawCircle(cx, cy, r + dp(3f) + pulse * dp(6f) + level * dp(5f), paint)
            }
            State.THINKING -> {
                paint.strokeWidth = dp(3f)
                paint.color = Color.parseColor("#40FFB454")
                c.drawCircle(cx, cy, r, paint)
                paint.strokeWidth = dp(4f)
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = Color.parseColor("#FFFFB454")
                rect.set(cx - r, cy - r, cx + r, cy + r)
                c.drawArc(rect, (t / 3L % 360L).toFloat(), 95f, false, paint)
            }
            State.SPEAKING -> {
                val k = 0.5f + 0.5f * sin(t / 140.0).toFloat()
                paint.strokeWidth = dp(3f) + k * dp(2f)
                paint.color = Color.parseColor("#FF4ADE80")
                c.drawCircle(cx, cy, r, paint)
            }
        }
        paint.strokeCap = Paint.Cap.BUTT

        // göz kırpma
        if (nextBlink == 0L) nextBlink = t + 1500
        var blink = 1f
        if (t >= nextBlink) {
            if (blinkStart == 0L) blinkStart = t
            val p = (t - blinkStart) / 170f
            if (p <= 1f) {
                blink = abs(1f - 2f * p).coerceAtLeast(0.08f)
            } else {
                blinkStart = 0L
                nextBlink = t + 2200 + rnd.nextInt(3200)
            }
        }

        // gözler
        val eyeY = cy - r * 0.14f
        val eyeDx = r * 0.36f
        val eyeW = r * 0.15f * (if (st == State.LISTENING) 1.2f else 1f)
        val eyeH = r * 0.22f * (if (st == State.LISTENING) 1.25f else 1f) * blink
        val look = if (st == State.THINKING) sin(t / 420.0).toFloat() * eyeW * 0.45f else 0f
        paint.style = Paint.Style.FILL
        for (side in intArrayOf(-1, 1)) {
            val ex = cx + side * eyeDx
            paint.color = Color.parseColor("#E6EAF2")
            rect.set(ex - eyeW, eyeY - eyeH, ex + eyeW, eyeY + eyeH)
            c.drawOval(rect, paint)
            paint.color = Color.parseColor("#0E1116")
            val pr = eyeW * 0.55f
            val py = eyeY + (if (st == State.THINKING) -eyeH * 0.25f else 0f)
            c.drawCircle(ex + look, py, min(pr, eyeH.coerceAtLeast(1f)), paint)
        }

        // ağız
        val my = cy + r * 0.40f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(3f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.parseColor("#E6EAF2")
        when (st) {
            State.IDLE -> {
                rect.set(cx - r * 0.28f, my - r * 0.16f, cx + r * 0.28f, my + r * 0.12f)
                c.drawArc(rect, 20f, 140f, false, paint)
            }
            State.LISTENING -> {
                c.drawCircle(cx, my, r * (0.06f + 0.05f * level), paint)
            }
            State.THINKING -> {
                val wob = sin(t / 300.0).toFloat() * r * 0.02f
                c.drawLine(cx - r * 0.16f, my + wob, cx + r * 0.16f, my - wob, paint)
            }
            State.SPEAKING -> {
                val open = (0.25f + 0.75f * abs(sin(t / 105.0)).toFloat()) * r * 0.2f
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#0E1116")
                rect.set(cx - r * 0.2f, my - open * 0.5f, cx + r * 0.2f, my + open)
                c.drawOval(rect, paint)
                paint.style = Paint.Style.STROKE
                paint.color = Color.parseColor("#E6EAF2")
                c.drawOval(rect, paint)
            }
        }
        paint.strokeCap = Paint.Cap.BUTT

        // animasyon: boştayken seyrek, diğer durumlarda akıcı çiz
        if (st == State.IDLE) postInvalidateDelayed(60) else postInvalidateOnAnimation()
    }
}
