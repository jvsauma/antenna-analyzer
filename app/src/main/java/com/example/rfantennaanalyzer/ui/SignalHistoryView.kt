package com.example.rfantennaanalyzer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

class SignalHistoryView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val values = ArrayDeque<Pair<Long, Int>>()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(34, 211, 238)
        strokeWidth = 2.5f * resources.displayMetrics.density
        style = Paint.Style.STROKE
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(45, 190, 205, 215)
        strokeWidth = resources.displayMetrics.density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(153, 170, 181)
        textSize = 10f * resources.displayMetrics.scaledDensity
    }
    private val path = Path()

    @Synchronized
    fun addSample(timestampMs: Long, rssi: Int) {
        values.addLast(timestampMs to rssi)
        val cutoff = timestampMs - 30_000L
        while (values.isNotEmpty() && values.first().first < cutoff) values.removeFirst()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val left = 42f * density
        val right = width - 10f * density
        val top = 12f * density
        val bottom = height - 25f * density
        val chartWidth = (right - left).coerceAtLeast(1f)
        val chartHeight = (bottom - top).coerceAtLeast(1f)

        for (tick in 0..7) {
            val rssi = -100 + tick * 10
            val y = bottom - (rssi + 100) / 70f * chartHeight
            canvas.drawLine(left, y, right, y, gridPaint)
            canvas.drawText("${rssi} dBm", 2f * density, y + 4f * density, textPaint)
        }
        canvas.drawLine(left, bottom, right, bottom, gridPaint)
        canvas.drawText("30 s", left, height - 4f * density, textPaint)
        canvas.drawText("agora", right - 35f * density, height - 4f * density, textPaint)

        val snapshot = synchronized(this) { values.toList() }
        if (snapshot.size < 2) return
        val now = snapshot.last().first
        val start = now - 30_000L
        path.reset()
        snapshot.forEachIndexed { index, entry ->
            val x = left + ((entry.first - start) / 30_000f).coerceIn(0f, 1f) * chartWidth
            val y = bottom - ((entry.second + 100) / 70f).coerceIn(0f, 1f) * chartHeight
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, linePaint)
        val last = snapshot.last()
        val lastX = left + ((last.first - start) / 30_000f).coerceIn(0f, 1f) * chartWidth
        val lastY = bottom - ((last.second + 100) / 70f).coerceIn(0f, 1f) * chartHeight
        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawCircle(lastX, lastY, 3.5f * density, markerPaint)
    }
}
