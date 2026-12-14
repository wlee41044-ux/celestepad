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
 * 방향패드 설정 화면의 판정 범위 미리보기.
 * 상하좌우 / 대각선 4개 / 가운데 무반응 영역을 색으로 나눠 그리고,
 * 그림을 손가락으로 누르면 그 자리가 어느 방향으로 인식되는지 보여 준다.
 * 판정은 플레이 화면과 같은 Element.dirMask를 쓴다.
 */
@SuppressLint("ViewConstructor")
class ZonePreview(ctx: Context, private val e: Element) : View(ctx) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val oval = RectF()

    private var touchX = 0f; private var touchY = 0f; private var touching = false

    private val CARD = 0xFF3A6EA5.toInt()   // 상하좌우
    private val DIAG = 0xFFE0A040.toInt()   // 대각선
    private val DEAD = 0xFF2A2A2A.toInt()   // 무반응
    private val HIT = 0xFFFFFFFF.toInt()

    private fun arc(c: Canvas, cx: Float, cy: Float, r: Float, centerDeg: Double, width: Double, color: Int) {
        oval.set(cx - r, cy - r, cx + r, cy + r)
        fill.color = color
        // 수학 각도(반시계, 0 = 오른쪽) → 캔버스 각도(시계 방향)
        c.drawArc(oval, (-(centerDeg + width / 2)).toFloat(), width.toFloat(), true, fill)
    }

    private fun label(mask: Int): String {
        val U = Render.U; val D = Render.D; val L = Render.L; val R = Render.R
        return when (mask) {
            0 -> "무반응"
            U -> "↑ 위"
            D -> "↓ 아래"
            L -> "← 왼쪽"
            R -> "→ 오른쪽"
            U or R -> "↗ 오른쪽 위"
            U or L -> "↖ 왼쪽 위"
            D or L -> "↙ 왼쪽 아래"
            D or R -> "↘ 오른쪽 아래"
            else -> "?"
        }
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(width, height) / 2f - 4 * density

        // 상하좌우 (기본 바탕)
        for (deg in doubleArrayOf(0.0, 90.0, 180.0, 270.0)) arc(c, cx, cy, r, deg, 90.0, CARD)
        // 대각선
        if (!e.fourWay) {
            val centers = doubleArrayOf(45.0, 135.0, 225.0, 315.0)
            for (i in 0..3) {
                val ccw = e.diagSides[2 * i]; val cw = e.diagSides[2 * i + 1]
                arc(c, cx, cy, r, centers[i] + (ccw - cw) / 2.0, (ccw + cw).toDouble(), DIAG)
            }
        }
        // 경계선
        line.strokeWidth = 1.5f * density; line.color = 0x88000000.toInt()
        val bounds = mutableListOf<Double>()
        if (e.fourWay) bounds += listOf(45.0, 135.0, 225.0, 315.0)
        else {
            val centers = doubleArrayOf(45.0, 135.0, 225.0, 315.0)
            for (i in 0..3) { bounds += centers[i] - e.diagSides[2 * i + 1]; bounds += centers[i] + e.diagSides[2 * i] }
        }
        for (b in bounds) {
            val rad = Math.toRadians(b)
            c.drawLine(cx, cy, cx + (r * Math.cos(rad)).toFloat(), cy - (r * Math.sin(rad)).toFloat(), line)
        }
        // 무반응 영역
        fill.color = DEAD
        c.drawCircle(cx, cy, r * e.deadzone / 100f, fill)
        line.color = 0xCCFFFFFF.toInt(); line.strokeWidth = 2f * density
        c.drawCircle(cx, cy, r, line)

        // 방향 글자
        text.textSize = 13f * density; text.color = 0xEEFFFFFF.toInt()
        val lr = r * 0.72f
        val marks = mutableListOf(0.0 to "→", 90.0 to "↑", 180.0 to "←", 270.0 to "↓")
        if (!e.fourWay) marks += listOf(45.0 to "↗", 135.0 to "↖", 225.0 to "↙", 315.0 to "↘")
        for ((deg, s) in marks) {
            val rad = Math.toRadians(deg)
            c.drawText(s, cx + (lr * Math.cos(rad)).toFloat(), cy - (lr * Math.sin(rad)).toFloat() + text.textSize / 3, text)
        }

        // 누른 자리와 판정 결과
        if (touching) {
            val m = e.dirMask(touchX - cx, touchY - cy, r)
            fill.color = HIT
            c.drawCircle(touchX, touchY, 6 * density, fill)
            line.color = HIT; line.strokeWidth = 1.5f * density
            c.drawLine(cx, cy, touchX, touchY, line)
            text.textSize = 15f * density
            fill.color = 0xCC000000.toInt()
            val s = label(m)
            val tw = text.measureText(s) / 2 + 8 * density
            c.drawRect(cx - tw, cy - 14 * density, cx + tw, cy + 10 * density, fill)
            text.color = HIT
            c.drawText(s, cx, cy + 5 * density, text)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true) // 설정 창이 스크롤되지 않게
                touching = true; touchX = ev.x; touchY = ev.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touching = false
        }
        invalidate()
        return true
    }
}
