package com.g.celestepad

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/**
 * 방향패드 설정 화면의 판정 범위 미리보기 (이동용 또는 대시용 한 벌).
 * 상하좌우 / 대각선 4개 / 직접 지정 구간 / 가운데 무반응 영역을 색으로 나눠 그린다.
 *
 * - 보통: 그림을 누르면 그 자리가 어느 방향으로 인식되는지 보여 준다.
 * - 구간 지정(markMask != 0): 시작점과 끝점을 차례로 누르거나 끌면 그 사이(180° 미만)를 markMask 방향으로 정한다.
 *
 * 판정은 플레이 화면과 같은 Element.dirMask를 쓴다.
 */
@SuppressLint("ViewConstructor")
class ZonePreview(ctx: Context, private val e: Element, private val set: ZoneSet) : View(ctx) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val oval = RectF()

    private var touchX = 0f; private var touchY = 0f; private var touching = false

    /** 0이 아니면 구간 지정 중: 이 방향으로 정할 구간을 그림에서 고른다 */
    var markMask = 0
        set(v) { field = v; markStart = null; invalidate() }
    /** 구간을 하나 다 정했을 때 */
    var onZoneAdded: (() -> Unit)? = null
    private var markStart: Double? = null
    private var startedHere = false

    private val CARD = 0xFF3A6EA5.toInt()   // 상하좌우
    private val DIAG = 0xFFE0A040.toInt()   // 대각선
    private val CUSTOM = 0xFF9C5BD0.toInt() // 직접 지정
    private val DEAD = 0xFF2A2A2A.toInt()   // 무반응
    private val HIT = 0xFFFFFFFF.toInt()

    private fun arc(c: Canvas, cx: Float, cy: Float, r: Float, centerDeg: Double, width: Double, color: Int) {
        oval.set(cx - r, cy - r, cx + r, cy + r)
        fill.color = color
        // 수학 각도(반시계, 0 = 오른쪽) → 캔버스 각도(시계 방향)
        c.drawArc(oval, (-(centerDeg + width / 2)).toFloat(), width.toFloat(), true, fill)
    }

    private fun ray(c: Canvas, cx: Float, cy: Float, r: Float, deg: Double) {
        val rad = Math.toRadians(deg)
        c.drawLine(cx, cy, cx + (r * Math.cos(rad)).toFloat(), cy - (r * Math.sin(rad)).toFloat(), line)
    }

    private fun angleAt(x: Float, y: Float): Double {
        val cx = width / 2f; val cy = height / 2f
        return (Math.toDegrees(Math.atan2(-(y - cy).toDouble(), (x - cx).toDouble())) + 360.0) % 360.0
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(width, height) / 2f - 4 * density

        // 상하좌우 (기본 바탕)
        for (deg in doubleArrayOf(0.0, 90.0, 180.0, 270.0)) arc(c, cx, cy, r, deg, 90.0, CARD)
        // 대각선
        val centers = doubleArrayOf(45.0, 135.0, 225.0, 315.0)
        if (!e.fourWay) for (i in 0..3) {
            val ccw = set.sides[2 * i]; val cw = set.sides[2 * i + 1]
            arc(c, cx, cy, r, centers[i] + (ccw - cw) / 2.0, (ccw + cw).toDouble(), DIAG)
        }
        // 경계선
        line.strokeWidth = 1.5f * density; line.color = 0x88000000.toInt()
        if (e.fourWay) for (b in centers) ray(c, cx, cy, r, b)
        else for (i in 0..3) { ray(c, cx, cy, r, centers[i] - set.sides[2 * i + 1]); ray(c, cx, cy, r, centers[i] + set.sides[2 * i]) }

        // 직접 지정 구간 (먼저 넣은 것부터 그려서 나중 것이 위에)
        text.textSize = 12f * density
        for (z in set.custom) {
            val span = Zone.norm((z.to - z.from).toDouble())
            val mid = z.from + span / 2
            arc(c, cx, cy, r, mid, Math.abs(span), CUSTOM)
            line.color = 0xCCFFFFFF.toInt(); line.strokeWidth = 1.5f * density
            ray(c, cx, cy, r, z.from.toDouble()); ray(c, cx, cy, r, z.to.toDouble())
            val rad = Math.toRadians(mid)
            text.color = HIT
            c.drawText(Dirs.arrow(z.mask), cx + (r * 0.5f * Math.cos(rad)).toFloat(), cy - (r * 0.5f * Math.sin(rad)).toFloat() + text.textSize / 3, text)
        }

        // 무반응 영역
        fill.color = DEAD
        c.drawCircle(cx, cy, r * e.deadzone / 100f, fill)
        line.color = 0xCCFFFFFF.toInt(); line.strokeWidth = 2f * density
        c.drawCircle(cx, cy, r, line)

        // 방향 글자
        text.textSize = 13f * density; text.color = 0xEEFFFFFF.toInt()
        val lr = r * 0.82f
        val marks = mutableListOf(0.0 to "→", 90.0 to "↑", 180.0 to "←", 270.0 to "↓")
        if (!e.fourWay) marks += listOf(45.0 to "↗", 135.0 to "↖", 225.0 to "↙", 315.0 to "↘")
        for ((deg, s) in marks) {
            val rad = Math.toRadians(deg)
            c.drawText(s, cx + (lr * Math.cos(rad)).toFloat(), cy - (lr * Math.sin(rad)).toFloat() + text.textSize / 3, text)
        }

        if (markMask != 0) {
            // 구간 지정 중: 시작점과 지금 손가락까지 미리 보여 준다
            val st = markStart
            line.color = 0xFFFFEB3B.toInt(); line.strokeWidth = 3f * density
            if (st != null) {
                ray(c, cx, cy, r, st)
                if (touching) {
                    val now = angleAt(touchX, touchY)
                    val span = Zone.norm(now - st)
                    arc(c, cx, cy, r, st + span / 2, Math.abs(span), 0x88FFEB3B.toInt())
                    ray(c, cx, cy, r, now)
                }
            }
            val s = if (st == null) "${Dirs.arrow(markMask)} 시작점을 누르세요" else "${Dirs.arrow(markMask)} 끝점을 누르세요"
            banner(c, cx, cy, s)
        } else if (touching) {
            // 누른 자리와 판정 결과
            val m = e.dirMask(touchX - cx, touchY - cy, r, set)
            fill.color = HIT
            c.drawCircle(touchX, touchY, 6 * density, fill)
            line.color = HIT; line.strokeWidth = 1.5f * density
            c.drawLine(cx, cy, touchX, touchY, line)
            banner(c, cx, cy, Dirs.name(m))
        }
    }

    private fun banner(c: Canvas, cx: Float, cy: Float, s: String) {
        text.textSize = 14f * density
        fill.color = 0xCC000000.toInt()
        val tw = text.measureText(s) / 2 + 8 * density
        c.drawRect(cx - tw, cy - 14 * density, cx + tw, cy + 10 * density, fill)
        text.color = HIT
        c.drawText(s, cx, cy + 5 * density, text)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true) // 설정 창이 스크롤되지 않게
                touching = true; touchX = ev.x; touchY = ev.y
                if (markMask != 0) {
                    startedHere = markStart == null
                    if (startedHere) markStart = angleAt(ev.x, ev.y)
                }
            }
            MotionEvent.ACTION_MOVE -> { touching = true; touchX = ev.x; touchY = ev.y }
            MotionEvent.ACTION_UP -> {
                touching = false
                val st = markStart
                if (markMask != 0 && st != null) {
                    val end = angleAt(ev.x, ev.y)
                    val dragged = Math.abs(Zone.norm(end - st)) > 5
                    // 끌어서 놓았거나, 두 번째로 누른 거면 구간 완성
                    if (dragged || !startedHere) {
                        if (Math.abs(Zone.norm(end - st)) >= 2) {
                            set.custom.add(Zone(Math.round(st).toInt(), Math.round(end).toInt(), markMask))
                            markStart = null
                            onZoneAdded?.invoke()
                        } else markStart = null
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> touching = false
        }
        invalidate()
        return true
    }
}

/** 방향 조합(Render.U/D/L/R) 이름 */
object Dirs {
    val ALL: List<Int> get() = listOf(
        Render.U, Render.D, Render.L, Render.R,
        Render.U or Render.R, Render.U or Render.L, Render.D or Render.L, Render.D or Render.R
    )

    fun arrow(m: Int): String = when (m) {
        0 -> "·"
        Render.U -> "↑"
        Render.D -> "↓"
        Render.L -> "←"
        Render.R -> "→"
        Render.U or Render.R -> "↗"
        Render.U or Render.L -> "↖"
        Render.D or Render.L -> "↙"
        Render.D or Render.R -> "↘"
        else -> "?"
    }

    fun name(m: Int): String = when (m) {
        0 -> "무반응"
        Render.U -> "↑ 위"
        Render.D -> "↓ 아래"
        Render.L -> "← 왼쪽"
        Render.R -> "→ 오른쪽"
        Render.U or Render.R -> "↗ 오른쪽 위"
        Render.U or Render.L -> "↖ 왼쪽 위"
        Render.D or Render.L -> "↙ 왼쪽 아래"
        Render.D or Render.R -> "↘ 오른쪽 아래"
        else -> "?"
    }
}
