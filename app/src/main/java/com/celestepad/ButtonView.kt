package com.celestepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import kotlin.math.min

/**
 * 버튼 하나(점프/대시/잡기/일시정지)를 그리는 창.
 * 버튼마다 따로 창을 두어 편집 모드에서 하나씩 옮길 수 있다.
 * 손가락이 창 밖으로 미끄러져도 이 창이 계속 이벤트를 받으므로,
 * 화면 좌표로 다른 버튼을 찾아(resolver) 버튼 전환을 처리한다.
 */
class ButtonView(
    context: Context,
    val action: Action,
    private val label: String,
    private val color: Int,
) : ControlView(context) {

    /** 화면 좌표 → 그 위치의 버튼(없으면 null) */
    var resolver: ((Float, Float) -> Action?)? = null

    /** 눌린 상태 표시 */
    var lit = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val pointers = HashMap<Int, Action?>()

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

    private fun resolve(sx: Float, sy: Float): Action? = resolver?.invoke(sx, sy)

    override fun handleControl(e: MotionEvent) {
        // 화면 좌표 = 창 안 좌표 + (rawX - x)
        val offX = e.rawX - e.x
        val offY = e.rawY - e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val a = resolve(e.getX(i) + offX, e.getY(i) + offY) ?: action
                pointers[e.getPointerId(i)] = a
                listener?.onPress(a)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val id = e.getPointerId(i)
                    if (!pointers.containsKey(id)) continue
                    val old = pointers[id]
                    val a = resolve(e.getX(i) + offX, e.getY(i) + offY)
                    if (a != old) {
                        if (a != null) listener?.onPress(a)
                        if (old != null) listener?.onRelease(old)
                        pointers[id] = a
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val old = pointers.remove(e.getPointerId(e.actionIndex))
                if (old != null) listener?.onRelease(old)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> releaseAll()
        }
    }

    override fun releaseAll() {
        val held = pointers.values.filterNotNull()
        pointers.clear()
        for (a in held) listener?.onRelease(a)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - ringPaint.strokeWidth
        fillPaint.color = ((if (lit) 0xEE else 0x77) shl 24) or color
        canvas.drawCircle(cx, cy, r, fillPaint)
        canvas.drawCircle(cx, cy, r, ringPaint)
        textPaint.textSize = if (action == Action.PAUSE) r * 0.8f else r * 0.55f
        val fm = textPaint.fontMetrics
        canvas.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        drawEditFrame(canvas)
    }
}
