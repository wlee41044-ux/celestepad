package com.celestepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** 8방향 패드. 360°를 45°씩 8칸으로 나눈다. */
class PadView(context: Context) : ControlView(context) {

    companion object {
        private const val DEAD_ZONE = 0.2f
    }

    private var pointerId = -1
    private var sector = -1
    private val held = HashSet<Action>()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt() }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFF4F8B.toInt() }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FFFFFF
        strokeWidth = 1.5f * density
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xDDFFFFFF.toInt()
        strokeWidth = 2.5f * density
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEEFFFFFF.toInt() }
    private val oval = RectF()
    private val path = Path()

    override fun handleControl(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (pointerId == -1) {
                    val i = e.actionIndex
                    pointerId = e.getPointerId(i)
                    update(e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(pointerId)
                if (i >= 0) update(e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.getPointerId(e.actionIndex) == pointerId) {
                    pointerId = -1
                    setSector(-1)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pointerId = -1
                setSector(-1)
            }
        }
    }

    private fun update(x: Float, y: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val dx = x - cx
        val dy = y - cy
        val r = min(cx, cy)
        if (hypot(dx, dy) < r * DEAD_ZONE) {
            setSector(-1)
            return
        }
        var deg = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble()))
        if (deg < 0) deg += 360.0
        setSector(((deg + 22.5) / 45.0).toInt() % 8)
    }

    private fun actionsFor(s: Int): Set<Action> = when (s) {
        0 -> setOf(Action.RIGHT)
        1 -> setOf(Action.UP, Action.RIGHT)
        2 -> setOf(Action.UP)
        3 -> setOf(Action.UP, Action.LEFT)
        4 -> setOf(Action.LEFT)
        5 -> setOf(Action.DOWN, Action.LEFT)
        6 -> setOf(Action.DOWN)
        7 -> setOf(Action.DOWN, Action.RIGHT)
        else -> emptySet()
    }

    private fun setSector(s: Int) {
        if (s == sector) return
        sector = s
        val want = actionsFor(s)
        for (a in held.toList()) {
            if (a !in want) {
                held.remove(a)
                listener?.onRelease(a)
            }
        }
        for (a in want) {
            if (held.add(a)) listener?.onPress(a)
        }
        invalidate()
    }

    override fun releaseAll() {
        pointerId = -1
        setSector(-1)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - ringPaint.strokeWidth
        canvas.drawCircle(cx, cy, r, bgPaint)
        if (sector >= 0) {
            oval.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(oval, -(sector * 45f) - 22.5f, 45f, true, activePaint)
        }
        for (k in 0 until 8) {
            val a = Math.toRadians(22.5 + 45.0 * k).toFloat()
            canvas.drawLine(
                cx + cos(a) * r * DEAD_ZONE, cy - sin(a) * r * DEAD_ZONE,
                cx + cos(a) * r, cy - sin(a) * r, linePaint
            )
        }
        canvas.drawCircle(cx, cy, r, ringPaint)
        canvas.drawCircle(cx, cy, r * DEAD_ZONE, ringPaint)
        for (k in 0 until 4) drawArrow(canvas, cx, cy, r * 0.68f, 90.0 * k, r * 0.11f)
        drawEditFrame(canvas)
    }

    private fun drawArrow(canvas: Canvas, cx: Float, cy: Float, dist: Float, deg: Double, size: Float) {
        val a = Math.toRadians(deg).toFloat()
        val dirX = cos(a)
        val dirY = -sin(a)
        val perpX = sin(a)
        val perpY = cos(a)
        val bx = cx + dirX * (dist - size * 0.5f)
        val by = cy + dirY * (dist - size * 0.5f)
        path.reset()
        path.moveTo(cx + dirX * (dist + size), cy + dirY * (dist + size))
        path.lineTo(bx + perpX * size, by + perpY * size)
        path.lineTo(bx - perpX * size, by - perpY * size)
        path.close()
        canvas.drawPath(path, arrowPaint)
    }
}
