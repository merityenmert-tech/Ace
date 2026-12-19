package com.asistan.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Asistanın yüzü: emoji değil, robot/asistan tarzı. Parlayan LED gözler, antenli kafa ve
 * ses dalgası (ekolayzır) şeklinde ağız. Renk ve hareket duruma göre değişir.
 */
class FaceView(context: Context) : View(context) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    var state: State = State.IDLE
        set(v) {
            field = v
            invalidate()
        }

    /** Mikrofon ses seviyesi 0..1 (dinlerken ağız çubuklarını oynatır). */
    var level: Float = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val rnd = java.util.Random()
    private var nextBlink = 0L
    private var blinkStart = 0L
    private var bodyShader: LinearGradient? = null

    private fun stateColor(s: State): Int = when (s) {
        State.IDLE -> Color.parseColor("#5CE1E6")
        State.LISTENING -> Color.parseColor("#4C8DFF")
        State.THINKING -> Color.parseColor("#FFB454")
        State.SPEAKING -> Color.parseColor("#4ADE80")
    }

    private fun withAlpha(color: Int, a: Int): Int =
        Color.argb(a.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bodyShader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.parseColor("#2A3448"), Color.parseColor("#0F141D"), Shader.TileMode.CLAMP
        )
    }

    private fun rr(l: Float, t: Float, r: Float, b: Float, rad: Float, p: Paint, c: Canvas) {
        rect.set(l, t, r, b)
        c.drawRoundRect(rect, rad, rad, p)
    }

    override fun onDraw(c: Canvas) {
        val t = SystemClock.uptimeMillis()
        val st = state
        val u = min(width, height) / 100f          // ölçek birimi: yüz her boyutta orantılı çizilir
        val cx = width / 2f
        val cy = height / 2f + 5f * u
        val col = stateColor(st)

        // ---- dinleme halkası (kafanın dışına yayılan dalga)
        if (st == State.LISTENING) {
            val pulse = (t % 1000) / 1000f
            paint.reset(); paint.isAntiAlias = true; paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.8f * u
            paint.color = withAlpha(col, ((1f - pulse) * 170).toInt())
            val grow = (3f + pulse * 7f + level * 5f) * u
            rr(cx - 40f * u - grow, cy - 35f * u - grow, cx + 40f * u + grow, cy + 35f * u + grow, 26f * u + grow, paint, c)
        }

        // ---- kulaklar
        paint.reset(); paint.isAntiAlias = true; paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#1B2333")
        rr(cx - 46f * u, cy - 11f * u, cx - 38f * u, cy + 11f * u, 3f * u, paint, c)
        rr(cx + 38f * u, cy - 11f * u, cx + 46f * u, cy + 11f * u, 3f * u, paint, c)
        paint.color = withAlpha(col, 200)
        rr(cx - 44f * u, cy - 5f * u, cx - 40f * u, cy + 5f * u, 2f * u, paint, c)
        rr(cx + 40f * u, cy - 5f * u, cx + 44f * u, cy + 5f * u, 2f * u, paint, c)

        // ---- anten
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f * u; paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.parseColor("#3B4760")
        c.drawLine(cx, cy - 35f * u, cx, cy - 43f * u, paint)
        paint.style = Paint.Style.FILL
        val blinkDot = if (st == State.THINKING) (0.5f + 0.5f * sin(t / 160.0).toFloat()) else 1f
        paint.color = withAlpha(col, (120 + 135 * blinkDot).toInt())
        c.drawCircle(cx, cy - 45f * u, 3.4f * u, paint)
        paint.strokeCap = Paint.Cap.BUTT

        // ---- kafa gövdesi + parlama çerçevesi
        paint.style = Paint.Style.FILL
        paint.shader = bodyShader
        rr(cx - 40f * u, cy - 35f * u, cx + 40f * u, cy + 35f * u, 24f * u, paint, c)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        val glow = if (st == State.SPEAKING) 0.75f + 0.25f * sin(t / 130.0).toFloat() else 1f
        paint.strokeWidth = 6f * u; paint.color = withAlpha(col, (24 * glow).toInt())
        rr(cx - 40f * u, cy - 35f * u, cx + 40f * u, cy + 35f * u, 24f * u, paint, c)
        paint.strokeWidth = 3.4f * u; paint.color = withAlpha(col, (70 * glow).toInt())
        rr(cx - 40f * u, cy - 35f * u, cx + 40f * u, cy + 35f * u, 24f * u, paint, c)
        paint.strokeWidth = 1.6f * u; paint.color = withAlpha(col, (210 * glow).toInt())
        rr(cx - 40f * u, cy - 35f * u, cx + 40f * u, cy + 35f * u, 24f * u, paint, c)

        // ---- yüz camı (visor)
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#0A0E15")
        rr(cx - 32f * u, cy - 27f * u, cx + 32f * u, cy + 5f * u, 14f * u, paint, c)

        // ---- göz kırpma
        if (nextBlink == 0L) nextBlink = t + 1500
        var blink = 1f
        if (t >= nextBlink) {
            if (blinkStart == 0L) blinkStart = t
            val p = (t - blinkStart) / 170f
            if (p <= 1f) {
                blink = abs(1f - 2f * p).coerceAtLeast(0.1f)
            } else {
                blinkStart = 0L
                nextBlink = t + 2200 + rnd.nextInt(3200)
            }
        }

        // ---- gözler (LED)
        val eyeY = cy - 11f * u
        val eyeX = 15f * u
        var eyeW = 12f * u
        var eyeH = 16f * u * blink
        when (st) {
            State.LISTENING -> { eyeW = 13f * u; eyeH = 19f * u * blink }
            State.THINKING -> { eyeH = 5f * u }
            State.SPEAKING -> { eyeH *= 1f + 0.08f * sin(t / 120.0).toFloat() }
            else -> {}
        }
        paint.style = Paint.Style.FILL
        for (side in intArrayOf(-1, 1)) {
            val ex = cx + side * eyeX
            paint.color = withAlpha(col, 40)
            rr(ex - eyeW * 0.95f, eyeY - eyeH * 0.95f - 2f * u, ex + eyeW * 0.95f, eyeY + eyeH * 0.95f + 2f * u, 9f * u, paint, c)
            paint.color = withAlpha(col, 255)
            rr(ex - eyeW / 2f, eyeY - eyeH / 2f, ex + eyeW / 2f, eyeY + eyeH / 2f, min(eyeW, eyeH) / 2f, paint, c)
            paint.color = withAlpha(Color.WHITE, 150)
            rr(ex - eyeW / 4f, eyeY - eyeH / 2f + 1f * u, ex + eyeW / 4f, eyeY - eyeH / 2f + 3f * u + 0.1f * eyeH, 1.2f * u, paint, c)
        }
        // düşünürken visor üzerinde gezen tarama çizgisi
        if (st == State.THINKING) {
            val sx = cx + sin(t / 330.0).toFloat() * 24f * u
            paint.color = withAlpha(col, 60)
            rr(sx - 5f * u, cy - 25f * u, sx + 5f * u, cy + 3f * u, 4f * u, paint, c)
            paint.color = withAlpha(col, 230)
            rr(sx - 1.6f * u, cy - 25f * u, sx + 1.6f * u, cy + 3f * u, 1.6f * u, paint, c)
        }

        // ---- ağız: ses dalgası çubukları
        val bars = 7
        val gap = 8f * u
        val bw = 3.6f * u
        val my = cy + 20f * u
        paint.color = col
        for (i in 0 until bars) {
            val h = when (st) {
                State.IDLE -> 2.6f * u
                State.LISTENING -> 2.6f * u + (0.25f + 0.75f * abs(sin(t / 90.0 + i))).toFloat() * (3f + level * 17f) * u
                State.THINKING -> 2.6f * u + max(0f, sin(t / 240.0 - i * 0.7).toFloat()) * 7f * u
                State.SPEAKING -> 4f * u + (0.5f + 0.5f * sin(t / 95.0 * (1.0 + i * 0.17) + i * 1.3).toFloat()) * 15f * u
            }
            val x = cx + (i - (bars - 1) / 2f) * gap
            rr(x - bw / 2f, my - h / 2f, x + bw / 2f, my + h / 2f, bw / 2f, paint, c)
        }

        // boştayken seyrek, diğer durumlarda akıcı çiz
        if (st == State.IDLE) postInvalidateDelayed(60) else postInvalidateOnAnimation()
    }
}
