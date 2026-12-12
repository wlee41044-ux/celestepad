package com.celestepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import kotlin.math.hypot
import kotlin.math.min

/** 점프/대시/잡기/일시정지 버튼. 손가락을 미끄러뜨리면 버튼이 바뀐다. */
class ButtonsView(context: Context) : ControlView(context) {

    private class Btn(
        val action: Action,
        val label: String,
        val fx: Float,
        val fy: Float,
        val fr: Float,
        val color: Int,
    ) {
        var count = 0
    }

    private val buttons = listOf(
        Btn(Action.JUMP, "점프", 0.5f, 0.77f, 0.18f, 0x4CAF50),
        Btn(Action.DASH, "대시", 0.22f, 0.5f, 0.18f, 0xE53935),
        Btn(Action.GRAB, "잡기", 0.78f, 0.5f, 0.18f, 0x1E88E5),
        Btn(Action.PAUSE, "Ⅱ", 0.5f, 0.23f, 0.12f, 0x9E9E9E),
    )

    private val pointers = HashMap<Int, Btn?>()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xDDFFFFFF.toInt()
        strokeWidth = 2.5f * density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private fun hit(x: Float, y: Float): Btn? {
        val s = min(width, height).toFloat()
        if (s <= 0f) return null
        var best: Btn? = null
        var bestD = Float.MAX_VALUE
        for (b in buttons) {
            val d = hypot(x - b.fx * width, y - b.fy * height) / (b.fr * s)
            if (d < bestD) {
                bestD = d
                best = b
            }
        }
        return if (bestD <= 1.35f) best else null
    }

    private fun press(b: Btn) {
        b.count++
        if (b.count == 1) {
            listener?.onPress(b.action)
            invalidate()
        }
    }

    private fun release(b: Btn) {
        if (b.count <= 0) return
        b.count--
        if (b.count == 0) {
            listener?.onRelease(b.action)
            invalidate()
        }
    }

    override fun handleControl(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val b = hit(e.getX(i), e.getY(i))
                pointers[e.getPointerId(i)] = b
                if (b != null) press(b)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val id = e.getPointerId(i)
                    if (!pointers.containsKey(id)) continue
                    val old = pointers[id]
                    val b = hit(e.getX(i), e.getY(i))
                    if (b !== old) {
                        if (b != null) press(b)
                        if (old != null) release(old)
                        pointers[id] = b
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val old = pointers.remove(e.getPointerId(e.actionIndex))
                if (old != null) release(old)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> releaseAll()
        }
    }

    override fun releaseAll() {
        pointers.clear()
        for (b in buttons) {
            if (b.count > 0) {
                b.count = 0
                listener?.onRelease(b.action)
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = min(width, height).toFloat()
        for (b in buttons) {
            val cx = b.fx * width
            val cy = b.fy * height
            val r = b.fr * s
            val alpha = if (b.count > 0) 0xEE else 0x77
            fillPaint.color = (alpha shl 24) or b.color
            canvas.drawCircle(cx, cy, r, fillPaint)
            canvas.drawCircle(cx, cy, r, ringPaint)
            textPaint.textSize = if (b.action == Action.PAUSE) r * 0.8f else r * 0.55f
            val fm = textPaint.fontMetrics
            canvas.drawText(b.label, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        }
        drawEditFrame(canvas)
    }
}
