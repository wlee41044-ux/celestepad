package com.g.celestepad

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 게임 위에 반투명하게 뜨는 배치 편집 화면 */
class EditorActivity : Activity() {
    private lateinit var view: EditorView
    private lateinit var panel: LinearLayout
    private lateinit var selBar: LinearLayout
    private lateinit var gridBtn: TextView
    private var atTop = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        if (Build.VERSION.SDK_INT != 26) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        view = EditorView(this, Prefs.loadLayout())
        val root = FrameLayout(this)
        root.addView(view, FrameLayout.LayoutParams(-1, -1))

        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val bar = row()
        bar.addView(tool("＋ 추가") { addElement() })
        bar.addView(tool("기본 배치") { presets() })
        bar.addView(tool("좌우 반전") { view.mirror() })
        gridBtn = tool(gridText()) { Prefs.grid = !Prefs.grid; gridBtn.text = gridText(); view.invalidate() }
        bar.addView(gridBtn)
        bar.addView(tool("⇅") { movePanel() })
        bar.addView(tool("완료") { finish() })
        panel.addView(bar)

        selBar = row()
        selBar.addView(tool("◀") { view.nudge(-1, 0) })
        selBar.addView(tool("▲") { view.nudge(0, -1) })
        selBar.addView(tool("▼") { view.nudge(0, 1) })
        selBar.addView(tool("▶") { view.nudge(1, 0) })
        selBar.addView(tool("－") { view.resize(-2f) })
        selBar.addView(tool("＋") { view.resize(2f) })
        selBar.addView(tool("설정") { openSettings() })
        selBar.addView(tool("복제") { view.duplicate() })
        selBar.addView(tool("삭제") { view.delete() })
        selBar.visibility = View.GONE
        panel.addView(selBar)

        root.addView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        setContentView(root)

        view.onSelect = { selBar.visibility = if (it != null) View.VISIBLE else View.GONE }
        view.onTap = { openSettings() }
    }

    private fun gridText() = if (Prefs.grid) "격자 켬" else "격자 끔"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

    private fun tool(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 13f; setTextColor(0xFFFFFFFF.toInt())
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0xCC263238.toInt()) }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
    }

    private fun movePanel() {
        atTop = !atTop
        panel.layoutParams = FrameLayout.LayoutParams(-2, -2,
            (if (atTop) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL)
    }

    private fun addElement() {
        Dialogs.add(this) { e, open ->
            view.add(e)
            if (open) openSettings()
        }
    }

    private fun presets() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("기본 배치로 바꾸기 (지금 배치는 사라져요)")
            .setItems(Presets.NAMES.toTypedArray()) { _, i -> view.replaceAll(Presets.get(i)) }
            .setNegativeButton("취소", null).show()
    }

    private fun openSettings() {
        val sel = view.sel ?: return
        Dialogs.element(this, sel, others = view.els,
            onApply = { view.replace(sel, it) },
            onDelete = { view.delete() },
            onClose = { immersive() })
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        }
    }

    override fun onResume() {
        super.onResume()
        immersive()
        OverlayService.instance?.setEditing(true)
    }

    override fun onPause() {
        super.onPause()
        Prefs.saveLayout(view.els)
        // 저장한 배치로 오버레이를 다시 만든다 (다시 보이게 됨)
        OverlayService.instance?.build()
    }
}

/**
 * 배치 편집 화면: 한 번 탭하면 설정, 끌면 이동, 두 손가락으로 크기.
 * 손가락이 조금이라도(터치 슬롭 이상) 움직이면 이동으로, 꾹 누르고 있으면(길게 누르기)
 * 아무 창도 띄우지 않는다.
 */
@SuppressLint("ViewConstructor")
class EditorView(ctx: Context, val els: MutableList<Element>) : View(ctx) {
    private val density = resources.displayMetrics.density
    private val sw: Int; private val sh: Int
    init { val s = OverlayService.screenSize(ctx); sw = s.first; sh = s.second }

    var sel: Element? = null
    var onSelect: ((Element?) -> Unit)? = null
    var onTap: (() -> Unit)? = null

    private val loc = IntArray(2)
    private var dragging = false
    private var offX = 0f; private var offY = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f; private var downY = 0f
    private var downTime = 0L
    private var moved = false       // 슬롭 넘게 움직임 → 이동
    private var multi = false       // 두 손가락 → 크기 조절

    private val gridPaint = Paint().apply { color = 0x22FFFFFF; strokeWidth = 1f }
    private val gridStrong = Paint().apply { color = 0x44FFFFFF; strokeWidth = 1f }
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFFFFD54F.toInt(); strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(14f, 8f), 0f)
    }
    private val info = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD54F.toInt(); textAlign = Paint.Align.CENTER; textSize = 12f * density
    }

    private val scale = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val e = sel ?: return false
            e.size = (e.size * d.scaleFactor).coerceIn(Prefs.minSize, Prefs.maxSize)
            invalidate(); return true
        }
    })

    private fun cx(e: Element) = e.fx * sw - loc[0]
    private fun cy(e: Element) = e.fy * sh - loc[1]
    private fun r(e: Element) = e.size * density / 2f

    private fun select(e: Element?) { sel = e; onSelect?.invoke(e); invalidate() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        getLocationOnScreen(loc)
        scale.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = ev.x; val y = ev.y
                val hit = els.asReversed().firstOrNull { hypot(x - cx(it), y - cy(it)) < r(it) * 1.1f }
                downX = x; downY = y; downTime = ev.eventTime
                moved = false; multi = false
                select(hit)
                if (hit != null) { dragging = true; offX = cx(hit) - x; offY = cy(hit) - y }
            }
            MotionEvent.ACTION_MOVE -> {
                val e = sel
                if (!moved && hypot(ev.x - downX, ev.y - downY) > slop) moved = true
                if (dragging && moved && e != null && !scale.isInProgress && ev.pointerCount == 1) {
                    var sx = ev.x + offX + loc[0]; var sy = ev.y + offY + loc[1]
                    if (Prefs.grid) { val g = 8f * density; sx = (sx / g).roundToInt() * g; sy = (sy / g).roundToInt() * g }
                    e.fx = (sx / sw).coerceIn(0f, 1f); e.fy = (sy / sh).coerceIn(0f, 1f)
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> { dragging = false; multi = true }
            MotionEvent.ACTION_UP -> {
                // 짧게 한 번 누르고 뗐을 때만 설정 창 (이동·길게 누르기·두 손가락이면 안 띄움)
                val quick = ev.eventTime - downTime < ViewConfiguration.getLongPressTimeout()
                if (dragging && !moved && !multi && quick && sel != null) onTap?.invoke()
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }

    fun nudge(dxDp: Int, dyDp: Int) {
        val e = sel ?: return
        e.fx = (e.fx + dxDp * density / sw).coerceIn(0f, 1f)
        e.fy = (e.fy + dyDp * density / sh).coerceIn(0f, 1f)
        invalidate()
    }

    fun resize(d: Float) { val e = sel ?: return; e.size = (e.size + d).coerceIn(Prefs.minSize, Prefs.maxSize); invalidate() }

    fun mirror() { els.forEach { it.fx = 1f - it.fx; if (it.group == "L") it.group = "R" else if (it.group == "R") it.group = "L" }; invalidate() }

    fun add(e: Element) { e.fx = 0.5f; e.fy = 0.5f; els.add(e); select(e) }

    fun duplicate() {
        val e = sel ?: return
        val c = e.copy().apply { id = Element.newId(); fx = (e.fx + 0.04f).coerceAtMost(1f); fy = (e.fy + 0.04f).coerceAtMost(1f) }
        els.add(c); select(c)
    }

    fun delete() { val e = sel ?: return; els.remove(e); select(null) }

    fun replace(old: Element, new: Element) {
        val i = els.indexOf(old)
        if (i >= 0) els[i] = new else els.add(new)
        select(new)
    }

    fun replaceAll(list: List<Element>) { els.clear(); els.addAll(list); select(null) }

    override fun onDraw(c: Canvas) {
        getLocationOnScreen(loc)
        c.drawColor(0x66000000)
        if (Prefs.grid) {
            val g = 8f * density
            var i = 0
            var x = -loc[0] % g
            while (x < width) { c.drawLine(x, 0f, x, height.toFloat(), if (i % 5 == 0) gridStrong else gridPaint); x += g; i++ }
            i = 0
            var y = -loc[1] % g
            while (y < height) { c.drawLine(0f, y, width.toFloat(), y, if (i % 5 == 0) gridStrong else gridPaint); y += g; i++ }
        }
        for (e in els) Render.preview(c, e, cx(e), cy(e), r(e), density)
        sel?.let { e ->
            c.drawCircle(cx(e), cy(e), r(e) + 4f * density, selPaint)
            val tag = when (e.group) { "L" -> "왼쪽 묶음"; "R" -> "오른쪽 묶음"; else -> "단독" }
            c.drawText("${e.size.roundToInt()}dp · $tag · 탭: 설정", cx(e), cy(e) - r(e) - 10f * density, info)
        }
    }
}
