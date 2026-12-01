package com.example.rfantennaanalyzer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.example.rfantennaanalyzer.data.PatternGrid
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class Pattern3DView(context: Context) : View(context) {
    private data class Vec3(val x: Float, val y: Float, val z: Float)
    private data class Projected(val x: Float, val y: Float, val z: Float)
    private data class Face(val points: List<Projected>, val depth: Float, val value: Float)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.7f * resources.displayMetrics.density
        color = Color.argb(55, 220, 235, 245)
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.7f * resources.displayMetrics.density
        color = Color.WHITE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * resources.displayMetrics.scaledDensity
        typeface = Typeface.DEFAULT_BOLD
    }
    private var pattern: PatternGrid? = null
    private var rotationX = -0.35f
    private var rotationY = 0.45f
    private var rotationZ = 0f
    private var zoom = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var lastTwist = 0f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(0.55f, 2.8f)
                invalidate()
                return true
            }
        }
    )

    fun setPattern(grid: PatternGrid) {
        pattern = grid
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(13, 23, 32))
        val unit = min(width, height) * 0.43f * zoom
        val centerX = width / 2f
        val centerY = height / 2f + 4f * resources.displayMetrics.density
        val grid = pattern

        if (grid != null && grid.phiValues.size > 1 && grid.thetaValues.size > 1) {
            val faces = ArrayList<Face>()
            for (p in 0 until grid.phiValues.lastIndex) {
                for (t in grid.thetaValues.indices) {
                    val nextT = (t + 1) % grid.thetaValues.size
                    val p0 = vertex(grid.thetaValues[t], grid.phiValues[p], grid.intensity[p][t])
                    val p1 = vertex(grid.thetaValues[nextT], grid.phiValues[p], grid.intensity[p][nextT])
                    val p2 = vertex(grid.thetaValues[nextT], grid.phiValues[p + 1], grid.intensity[p + 1][nextT])
                    val p3 = vertex(grid.thetaValues[t], grid.phiValues[p + 1], grid.intensity[p + 1][t])
                    val projected = listOf(p0, p1, p2, p3).map { project(it, centerX, centerY, unit) }
                    val meanDepth = projected.map { it.z }.average().toFloat()
                    val meanValue = (
                        grid.intensity[p][t] + grid.intensity[p][nextT] +
                            grid.intensity[p + 1][nextT] + grid.intensity[p + 1][t]
                        ) / 4f
                    faces.add(Face(projected, meanDepth, meanValue))
                }
            }
            faces.sortBy { it.depth }
            faces.forEach { face ->
                val path = Path().apply {
                    moveTo(face.points[0].x, face.points[0].y)
                    for (i in 1 until face.points.size) lineTo(face.points[i].x, face.points[i].y)
                    close()
                }
                fillPaint.color = jetColor(face.value)
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
            }
        } else {
            val fallback = project(Vec3(0f, 0f, 1f), centerX, centerY, unit)
            fillPaint.color = Color.rgb(18, 95, 150)
            canvas.drawCircle(fallback.x, fallback.y, unit * 0.62f, fillPaint)
        }

        drawReferenceGrid(canvas, centerX, centerY, unit)
        drawAxes(canvas, centerX, centerY, unit)
    }

    private fun vertex(thetaDeg: Int, phiDeg: Int, power: Float): Vec3 {
        val theta = Math.toRadians(thetaDeg.toDouble())
        val phi = Math.toRadians(phiDeg.toDouble())
        val radius = 0.16 + 0.84 * sqrt(power.coerceIn(0f, 1f).toDouble())
        return Vec3(
            (radius * sin(phi) * cos(theta)).toFloat(),
            (radius * sin(phi) * sin(theta)).toFloat(),
            (radius * cos(phi)).toFloat()
        )
    }

    private fun rotate(point: Vec3): Vec3 {
        val cx = cos(rotationX)
        val sx = sin(rotationX)
        val cy = cos(rotationY)
        val sy = sin(rotationY)
        val cz = cos(rotationZ)
        val sz = sin(rotationZ)

        val x1 = point.x
        val y1 = point.y * cx - point.z * sx
        val z1 = point.y * sx + point.z * cx

        val x2 = x1 * cy + z1 * sy
        val y2 = y1
        val z2 = -x1 * sy + z1 * cy

        return Vec3(
            x2 * cz - y2 * sz,
            x2 * sz + y2 * cz,
            z2
        )
    }

    private fun project(point: Vec3, cx: Float, cy: Float, unit: Float): Projected {
        val rotated = rotate(point)
        return Projected(
            cx + rotated.x * unit,
            cy - rotated.y * unit,
            rotated.z
        )
    }

    private fun drawReferenceGrid(canvas: Canvas, cx: Float, cy: Float, unit: Float) {
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(55, 170, 195, 210)
            style = Paint.Style.STROKE
            strokeWidth = resources.displayMetrics.density
        }
        val path = Path()
        for (phi in listOf(30, 60, 90, 120, 150)) {
            path.reset()
            for (theta in 0..360 step 5) {
                val p = vertex(theta, phi, 1f)
                val q = project(p, cx, cy, unit * 1.02f)
                if (theta == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y)
            }
            canvas.drawPath(path, gridPaint)
        }
        for (theta in listOf(0, 45, 90, 135, 180, 225, 270, 315)) {
            path.reset()
            for (phi in 0..180 step 5) {
                val p = vertex(theta, phi, 1f)
                val q = project(p, cx, cy, unit * 1.02f)
                if (phi == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y)
            }
            canvas.drawPath(path, gridPaint)
        }
    }

    private fun drawAxes(canvas: Canvas, cx: Float, cy: Float, unit: Float) {
        val origin = Projected(cx, cy, 0f)
        val xEnd = project(Vec3(1.28f, 0f, 0f), cx, cy, unit)
        val yEnd = project(Vec3(0f, 1.28f, 0f), cx, cy, unit)
        val zEnd = project(Vec3(0f, 0f, 1.28f), cx, cy, unit)
        canvas.drawLine(origin.x, origin.y, xEnd.x, xEnd.y, axisPaint)
        canvas.drawLine(origin.x, origin.y, yEnd.x, yEnd.y, axisPaint)
        canvas.drawLine(origin.x, origin.y, zEnd.x, zEnd.y, axisPaint)
        canvas.drawText("X", xEnd.x + 4f, xEnd.y, labelPaint)
        canvas.drawText("Y", yEnd.x + 4f, yEnd.y, labelPaint)
        canvas.drawText("Z", zEnd.x + 4f, zEnd.y, labelPaint)
    }

    private fun jetColor(value: Float): Int {
        val x = value.coerceIn(0f, 1f)
        fun channel(center: Float): Int =
            ((1.5f - abs(4f * x - center)).coerceIn(0f, 1f) * 255f).toInt()
        return Color.rgb(channel(3f), channel(2f), channel(1f))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) lastTwist = pointerAngle(event)
                lastX = event.x
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val currentTwist = pointerAngle(event)
                    var delta = currentTwist - lastTwist
                    val pi = Math.PI.toFloat()
                    while (delta > pi) delta -= (2.0 * Math.PI).toFloat()
                    while (delta < -pi) delta += (2.0 * Math.PI).toFloat()
                    rotationZ += delta * 0.8f
                    lastTwist = currentTwist
                } else if (!scaleDetector.isInProgress) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    rotationY += dx * 0.008f
                    rotationX += dy * 0.008f
                }
                lastX = event.x
                lastY = event.y
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return true
    }

    private fun pointerAngle(event: MotionEvent): Float {
        if (event.pointerCount < 2) return lastTwist
        val dx = event.getX(1) - event.getX(0)
        val dy = event.getY(1) - event.getY(0)
        return atan2(dy.toDouble(), dx.toDouble()).toFloat()
    }
}
