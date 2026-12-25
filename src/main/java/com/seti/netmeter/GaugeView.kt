package com.seti.netmeter

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

class GaugeView(context: Context, private val accent: Int) : View(context) {
    var max = 100f
        set(v) { field = v; invalidate() }
    private var value = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var anim: ValueAnimator? = null

    fun setSpeed(mb: Float) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(value, mb).apply {
            duration = 700
            addUpdateListener { value = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy) * 0.86f
        val sweep = 270f * (value / max).coerceIn(0f, 1f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = r * 0.09f
        paint.color = Color.DKGRAY
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, 135f, 270f, false, paint)
        paint.color = accent
        paint.setShadowLayer(24f, 0f, 0f, accent)
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, 135f, sweep, false, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = r * 0.11f
        for (i in 0..10) {
            val a = Math.toRadians(135.0 + 27 * i)
            val label = (max * i / 10).toInt().toString()
            canvas.drawText(label, cx + (r * 0.76f * cos(a)).toFloat(), cy + (r * 0.76f * sin(a)).toFloat(), paint)
        }
        val a = Math.toRadians(135.0 + sweep)
        paint.strokeWidth = r * 0.035f
        canvas.drawLine(cx, cy, cx + (r * 0.64f * cos(a)).toFloat(), cy + (r * 0.64f * sin(a)).toFloat(), paint)
        canvas.drawCircle(cx, cy, r * 0.07f, paint)
        paint.textSize = r * 0.18f
        canvas.drawText("%.2f MB/s".format(value), cx, cy + r * 0.55f, paint)
        paint.clearShadowLayer()
    }
}

class ChartView(context: Context, private val accent: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val p = Usage.prefs(context)
        val data = LongArray(24) { p.getLong("h$it", 0) }
        val top = data.maxOrNull()!!.coerceAtLeast(1024)
        val w = width / 24f
        val base = height - 36f
        paint.textSize = 26f
        paint.color = accent
        for (i in 0..23) {
            val h = (base - 36f) * data[i] / top
            canvas.drawRoundRect(i * w + 3, base - h, (i + 1) * w - 3, base, 6f, 6f, paint)
            if (i % 4 == 0) canvas.drawText("$i", i * w, height - 6f, paint)
        }
        canvas.drawText("${top / 1024} KB/s", 0f, 26f, paint)
    }
}
