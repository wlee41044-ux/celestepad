package com.celestepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/** 패드/버튼 공통: 편집 모드에서는 끌어서 이동, 평소에는 입력 처리. */
abstract class ControlView(context: Context) : View(context) {

    interface Listener {
        fun onPress(action: Action)
        fun onRelease(action: Action)
        fun onDrag(view: View, dx: Int, dy: Int)
        fun onDragEnd(view: View)
    }

    var listener: Listener? = null

    var editMode = false
        set(value) {
            if (field != value) {
                if (value) releaseAll()
                field = value
                invalidate()
            }
        }

    protected val density = resources.displayMetrics.density

    private val editPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = 0xFFFFC107.toInt()
        pathEffect = DashPathEffect(floatArrayOf(8f * density, 6f * density), 0f)
    }
    private val editFill = Paint().apply { color = 0x33FFC107 }

    private var lastRawX = 0f
    private var lastRawY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        if (editMode) handleDrag(event) else handleControl(event)
        return true
    }

    private fun handleDrag(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastRawX = e.rawX
                lastRawY = e.rawY
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (e.rawX - lastRawX).toInt()
                val dy = (e.rawY - lastRawY).toInt()
                if (dx != 0 || dy != 0) {
                    lastRawX += dx
                    lastRawY += dy
                    listener?.onDrag(this, dx, dy)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> listener?.onDragEnd(this)
        }
    }

    protected abstract fun handleControl(e: MotionEvent)

    /** 눌려 있는 입력을 모두 뗀다. */
    abstract fun releaseAll()

    protected fun drawEditFrame(canvas: Canvas) {
        if (!editMode) return
        val i = editPaint.strokeWidth
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), editFill)
        canvas.drawRect(i, i, width - i, height - i, editPaint)
    }
}
