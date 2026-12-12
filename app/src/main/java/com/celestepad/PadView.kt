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

/**
 * 8방향 패드. 기본은 360°를 45°씩 8칸으로 나눈다.
 * 대각선 칸의 폭(diagWidth)과 중심 각도(diagAngle, 가로축 기준)를 바꿀 수 있다.
 * 네 대각선은 가로/세로축에 대해 대칭으로 적용된다.
 */
class PadView(context: Context) : ControlView(context) {

    companion object {
        private const val DEAD_ZONE = 0.2f
    }

    /** 대각선 칸의 폭(°) */
    var diagWidth = 45f
        set(value) {
            field = value
            invalidate()
        }

    /** 대각선 칸 중심의 각도(가로축 기준 °) */
    var diagAngle = 45f
        set(value) {
            field = value
            invalidate()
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
        setSector(sectorOf(deg.toFloat()))
    }

    /** 대각선 반폭. 대각선 칸이 가로/세로축을 넘지 않도록 제한한다. */
    private fun halfWidth(): Float =
        minOf(diagWidth / 2f, diagAngle, 90f - diagAngle).coerceAtLeast(0f)

    /** 각도(0..360, 반시계, 오른쪽=0) → 칸 번호(0=오른쪽, 1=오른쪽위, ... 7=오른쪽아래) */
    private fun sectorOf(deg: Float): Int {
        val q = (deg / 90f).toInt().coerceIn(0, 3)
        val local = deg - 90f * q
        // 가로축으로부터의 각도(0..90)
        val h = if (q % 2 == 0) local else 90f - local
        val hw = halfWidth()
        return when {
            h < diagAngle - hw -> if (q == 0 || q == 3) 0 else 4
            h > diagAngle + hw -> if (q <= 1) 2 else 6
            else -> 2 * q + 1
        }
    }

    /** 칸의 시작각과 끝각(반시계, 도) */
    private fun sectorRange(s: Int): Pair<Float, Float> {
        val a = diagAngle
        val hw = halfWidth()
        return when (s) {
            0 -> Pair(-(a - hw), a - hw)
            1 -> Pair(a - hw, a + hw)
            2 -> Pair(a + hw, 180f - a - hw)
            3 -> Pair(180f - a - hw, 180f - a + hw)
            4 -> Pair(180f - a + hw, 180f + a - hw)
            5 -> Pair(180f + a - hw, 180f + a + hw)
            6 -> Pair(180f + a + hw, 360f - a - hw)
            else -> Pair(360f - a - hw, 360f - a + hw)
        }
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
            val (start, end) = sectorRange(sector)
            canvas.drawArc(oval, -end, end - start, true, activePaint)
        }
        for (k in 0 until 8) {
            val a = Math.toRadians(sectorRange(k).first.toDouble()).toFloat()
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
