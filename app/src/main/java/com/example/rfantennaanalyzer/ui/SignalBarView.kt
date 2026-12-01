package com.example.rfantennaanalyzer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.roundToInt

class SignalBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private var progress = 0

    fun setRssi(rssi: Int) {
        progress = (((rssi + 100) / 70f) * 100f).roundToInt().coerceIn(0, 100)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = paddingLeft.toFloat()
        val top = paddingTop + height * 0.23f
        val right = width - paddingRight.toFloat()
        val bottom = height - paddingBottom - height * 0.23f
        bounds.set(left, top, right, bottom)
        paint.shader = null
        paint.color = Color.rgb(38, 51, 61)
        canvas.drawRoundRect(bounds, bounds.height() / 2f, bounds.height() / 2f, paint)

        val colors = intArrayOf(
            Color.rgb(239, 68, 68),
            Color.rgb(249, 115, 22),
            Color.rgb(250, 204, 21),
            Color.rgb(132, 204, 22),
            Color.rgb(16, 185, 129),
            Color.rgb(34, 211, 238)
        )
        val fillRight = left + bounds.width() * progress / 100f
        if (fillRight > left) {
            val colorStops = floatArrayOf(0f, 20f / 70f, 30f / 70f, 40f / 70f, 50f / 70f, 1f)
            paint.shader = LinearGradient(left, top, right, bottom, colors, colorStops, Shader.TileMode.CLAMP)
            val fill = RectF(left, top, fillRight, bottom)
            canvas.drawRoundRect(fill, bounds.height() / 2f, bounds.height() / 2f, paint)
            paint.shader = null
        }

        paint.color = Color.argb(65, 220, 230, 235)
        paint.strokeWidth = resources.displayMetrics.density
        for (i in 1..9) {
            val x = left + bounds.width() * i / 10f
            canvas.drawLine(x, top + 2f, x, bottom - 2f, paint)
        }
    }
}
