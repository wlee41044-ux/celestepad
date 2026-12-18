package com.g.celestepad

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Region
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import java.lang.reflect.Proxy
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * 한 묶음(그룹)의 컨트롤을 담는 오버레이 창.
 * 같은 묶음 안에서는 손가락을 떼지 않고 다른 버튼으로 미끄러뜨릴 수 있다.
 */
@SuppressLint("ViewConstructor")
class GroupView(
    ctx: Context,
    private val svc: OverlayService,
    elements: List<Element>,
    private val originX: Float,
    private val originY: Float,
    private val w: Int,
    private val h: Int,
    private val screenW: Int,
    private val screenH: Int,
) : View(ctx) {

    private val density = resources.displayMetrics.density
    private val allDirCodes: Set<Int> = Actions.DIRS.map { Prefs.actionKey(it) }.toSet()

    inner class Item(val e: Element) {
        val cx = e.fx * screenW - originX
        val cy = e.fy * screenH - originY
        val r = e.size * density / 2f

        // 버튼
        val codes: List<Int> = Tokens.sorted(e.keys).map { Tokens.code(it) }
        var toggled = false
        var active = 0

        // 콤보
        val stepCodes: List<List<Int>> = e.steps.map { s -> Tokens.sorted(s).map { Tokens.code(it) } }
        var step = 0
        var lastUp = 0L
        val pressedStep = HashMap<Int, Int>()

        // 예약 콤보: 지금 실행 중인 회차 (다시 누르면 새 회차로 바뀌어 이전 예약은 무시됨)
        var macroRun: Any? = null

        // 패드
        val dirCodes = IntArray(4) { Tokens.code(e.keys.getOrNull(it) ?: Actions.DIRS[it]) }
        var mask = 0
        var dpadPointer = -1
        var ox = 0f; var oy = 0f; var tx = 0f; var ty = 0f
    }

    private val items = elements.map { Item(it) }
    private val bind = HashMap<Int, Item?>()

    /** 한 번 누를 때 실제로 누르고 있는 키 (점프 시간 제한으로 먼저 뗄 수 있음) */
    private class Press(val codes: MutableList<Int>, val dash: Boolean, val src: String, val muted: Set<String>) {
        var muting = muted.isNotEmpty()   // 아직 무시 중인지 (무시 시간이 끝나면 false)
        var alive = true                  // 손가락을 떼면 false (잠금 뒤 늦게 누르려던 키는 안 누름)
        var pressed = false               // 자기 키를 실제로 눌렀는지
    }

    private fun unmute(p: Press) { if (p.muting) { p.muting = false; Injector.mute(p.muted, -1) } }
    private val held = HashMap<Any, Press>()

    override fun onMeasure(wm: Int, hm: Int) = setMeasuredDimension(w, h)

    // ── 터치 통과 ─────────────────────────────
    // 창은 묶음 전체를 감싸는 사각형이지만, 실제로 터치를 받는 곳은 버튼 원 안쪽뿐.
    // 나머지 빈 곳의 터치는 아래 게임 화면으로 그대로 넘어간다.

    private var insetsListener: Any? = null

    private fun touchRegion(): Region {
        val reg = Region()
        for (it in items) {
            val limit = if (it.e.type == Element.TYPE_DPAD) 1.1f else 1.15f
            val rr = it.r * limit
            // 반원이면 원래 원의 중심에서 그린 뒤 볼록한 쪽 절반만 남긴다
            val (ox, oy) = Element.halfOffset(if (it.e.isHalf) it.e.shape else Element.SHAPE_CIRCLE, it.r)
            val ccx = it.cx + ox; val ccy = it.cy + oy
            val one = Region()
            // 원을 가로 띠로 잘라 근사
            val n = 12
            for (k in 0 until n) {
                val y0 = -rr + 2 * rr * k / n; val y1 = -rr + 2 * rr * (k + 1) / n
                val ym = if (abs(y0) < abs(y1)) y0 else y1
                val hw = kotlin.math.sqrt((rr * rr - ym * ym).coerceAtLeast(0f)).coerceAtLeast(rr * 0.3f)
                one.op(
                    (ccx - hw).toInt(), (ccy + y0).toInt(), (ccx + hw).toInt() + 1, (ccy + y1).toInt() + 1,
                    Region.Op.UNION
                )
            }
            if (it.e.isHalf) {
                val m = rr - it.r  // 평평한 변 바깥으로 주는 여유
                val big = 100000
                when (it.e.shape) {
                    Element.SHAPE_HALF_UP -> one.op(-big, -big, big, (ccy + m).toInt(), Region.Op.INTERSECT)
                    Element.SHAPE_HALF_DOWN -> one.op(-big, (ccy - m).toInt(), big, big, Region.Op.INTERSECT)
                    Element.SHAPE_HALF_LEFT -> one.op(-big, -big, (ccx + m).toInt(), big, Region.Op.INTERSECT)
                    else -> one.op((ccx - m).toInt(), -big, big, big, Region.Op.INTERSECT)
                }
            }
            reg.op(one, Region.Op.UNION)
        }
        return reg
    }

    private fun installTouchRegion() {
        if (insetsListener != null) return
        try {
            val lc = Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
            val region = touchRegion()
            val proxy = Proxy.newProxyInstance(lc.classLoader, arrayOf(lc)) { self, m, args ->
                when (m.name) {
                    "onComputeInternalInsets" -> {
                        val info = args!![0]
                        info.javaClass.getMethod("setTouchableInsets", Int::class.javaPrimitiveType).invoke(info, 3) // TOUCHABLE_INSETS_REGION
                        (info.javaClass.getField("touchableRegion").get(info) as Region).set(region)
                        null
                    }
                    "equals" -> self === args?.get(0)
                    "hashCode" -> System.identityHashCode(self)
                    "toString" -> "CelestePadTouchRegion"
                    else -> null
                }
            }
            ViewTreeObserver::class.java.getMethod("addOnComputeInternalInsetsListener", lc).invoke(viewTreeObserver, proxy)
            insetsListener = proxy
        } catch (_: Throwable) {
            // 지원 안 되는 기기면 예전처럼 사각형 전체가 터치를 받는다
        }
    }

    private fun removeTouchRegion() {
        val p = insetsListener ?: return
        insetsListener = null
        try {
            val lc = Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
            ViewTreeObserver::class.java.getMethod("removeOnComputeInternalInsetsListener", lc).invoke(viewTreeObserver, p)
        } catch (_: Throwable) {}
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); installTouchRegion() }
    override fun onDetachedFromWindow() { removeTouchRegion(); super.onDetachedFromWindow() }

    private fun hit(x: Float, y: Float, withDpad: Boolean): Item? {
        var best: Item? = null; var bestD = Float.MAX_VALUE
        for (it in items) {
            if (it.e.type == Element.TYPE_DPAD && !withDpad) continue
            val limit = if (it.e.type == Element.TYPE_DPAD) 1.1f else 1.15f
            val d = it.e.hitDist(x - it.cx, y - it.cy, it.r, limit) ?: continue
            // 겹친 자리면 '우선' 버튼이 이긴다. 둘 다 같으면 가까운 쪽
            val better = best == null ||
                (it.e.priority && !best.e.priority) ||
                (it.e.priority == best.e.priority && d < bestD)
            if (better) { best = it; bestD = d }
        }
        return best
    }

    // ── 버튼 / 콤보 ─────────────────────────────

    private fun dashCodes() = setOf(Prefs.actionKey("dash"), Prefs.actionKey("crouchdash"))

    private fun releasePress(p: Press) {
        p.alive = false
        if (p.pressed) for (c in p.codes.asReversed()) Injector.release(c, p.src)
        p.codes.clear()
        if (p.dash) svc.dashChanged(-1)
        unmute(p)
    }

    private fun down(owner: Any, it: Item, codes: List<Int>) {
        held.remove(owner)?.let { releasePress(it) }
        // 방향 무시: 자기 방향 빼고 다른 방향키를 막는다
        if (it.e.overrideDir) Injector.setSuppress(owner, allDirCodes - codes.toSet())
        // 누르는 동안 고른 버튼·조이스틱의 입력을 무시 (자기 키를 누르기 전에)
        val mutedIds = svc.resolveIgnore(it.e)
        val lockWait = Injector.mute(mutedIds, +1)
        val isDash = codes.any { c -> c in dashCodes() }
        // 대시 판정 범위로 조이스틱 방향을 먼저 바꿔 놓고 대시 키를 누른다
        if (isDash) svc.dashChanged(+1)
        val p = Press(codes.toMutableList(), isDash, it.e.id, mutedIds)
        held[owner] = p
        // 무시 시간이 정해져 있으면 그 뒤에 풀어 준다. 무시당한 조이스틱을 아직 누르고 있으면 그 방향이 바로 다시 들어간다
        // 잠금으로 뗀 키가 있으면: 그 키가 게임에 떼진 걸로 먼저 들어가게 잠깐 기다렸다가 자기 키를 누른다 (중립 점프)
        val lead = if (lockWait >= 0) lockWait + Prefs.lockLeadMs else 0L
        // 무시 시간은 자기 키를 누른 때부터 센다
        if (p.muting && it.e.ignoreMs > 0) postDelayed({ unmute(p) }, lead + it.e.ignoreMs.toLong())
        val item = it
        val pressNow = Runnable {
            if (!p.alive) return@Runnable
            p.pressed = true
            for (c in codes) Injector.press(c, item.e.id)
            // 점프 최대 누름 시간: 손가락을 계속 대고 있어도 점프 키는 이 시간 뒤에 뗀다
            val jump = Prefs.actionKey("jump")
            if (item.e.jumpHoldMs > 0 && jump in codes) {
                postDelayed({ if (p.codes.remove(jump)) Injector.release(jump, p.src) }, item.e.jumpHoldMs.toLong())
            }
        }
        if (lead > 0) postDelayed(pressNow, lead) else pressNow.run()
    }

    private fun up(owner: Any, it: Item) {
        held.remove(owner)?.let { releasePress(it) }
        if (it.e.overrideDir) Injector.setSuppress(owner, null)
    }

    /** 예약 콤보: 단계마다 정해진 시각에 누르고 holdMs 뒤에 뗀다. 손가락을 떼도 끝까지 실행 */
    private fun runMacro(it: Item) {
        if (it.stepCodes.isEmpty()) return
        val run = Any()
        // 이전 회차가 누르고 있던 키는 바로 뗀다
        for (i in it.stepCodes.indices) up(it.macroRun to i, it)
        it.macroRun = run
        var t = 0L
        it.stepCodes.forEachIndexed { i, codes ->
            val owner = run to i
            val hold = it.e.holdMs.toLong().coerceAtLeast(1)
            val start = Runnable {
                if (it.macroRun !== run) return@Runnable
                down(owner, it, codes)
                postDelayed({ up(owner, it) }, hold)
                invalidate()
            }
            if (t == 0L) start.run() else postDelayed(start, t)
            t += (it.e.gaps.getOrNull(i) ?: 150).toLong().coerceAtLeast(1)
        }
    }

    private fun pressItem(it: Item, pid: Int) {
        when (it.e.type) {
            Element.TYPE_BUTTON -> {
                if (it.e.toggle) {
                    it.toggled = !it.toggled
                    if (it.toggled) down(it, it, it.codes) else up(it, it)
                } else down(pid to it, it, it.codes)
            }
            Element.TYPE_SEQ -> {
                if (it.stepCodes.isEmpty()) return
                val now = SystemClock.uptimeMillis()
                if (it.active == 0 && now - it.lastUp > it.e.resetMs) it.step = 0
                val s = it.step.coerceIn(0, it.stepCodes.size - 1)
                it.pressedStep[pid] = s
                // 누르는 순간 바로 다음 단계로 넘긴다 (손가락을 떼기 전에 다시 눌러도 다음 단계가 나가게)
                it.step = (s + 1) % it.stepCodes.size
                it.lastUp = now
                down(pid to it, it, it.stepCodes[s])
            }
            Element.TYPE_MACRO -> runMacro(it)
        }
        it.active++
        svc.buzz()
    }

    private fun releaseItem(it: Item, pid: Int) {
        when (it.e.type) {
            Element.TYPE_BUTTON -> if (!it.e.toggle) up(pid to it, it)
            Element.TYPE_SEQ -> {
                it.pressedStep.remove(pid) ?: return
                up(pid to it, it)
                it.lastUp = SystemClock.uptimeMillis()
            }
        }
        it.active = (it.active - 1).coerceAtLeast(0)
    }

    // ── 방향패드 ─────────────────────────────

    private fun dirMask(it: Item, dx: Float, dy: Float): Int = it.e.dirMask(dx, dy, it.r, svc.dashing)

    /** 대시 키가 눌리거나 떼질 때: 손가락 위치는 그대로 두고 판정 범위만 바꿔 다시 판정 */
    fun refreshDpads() {
        for (it in items) if (it.e.type == Element.TYPE_DPAD && it.dpadPointer != -1 && it.e.dashZones) {
            setMask(it, dirMask(it, it.tx - it.ox, it.ty - it.oy))
        }
    }

    private fun setMask(it: Item, m: Int) {
        if (m == it.mask) return
        val bits = intArrayOf(Render.U, Render.D, Render.L, Render.R)
        for (i in 0..3) if (it.mask and bits[i] != 0 && m and bits[i] == 0) Injector.release(it.dirCodes[i], it.e.id)
        for (i in 0..3) if (it.mask and bits[i] == 0 && m and bits[i] != 0) Injector.press(it.dirCodes[i], it.e.id)
        if (m != 0) svc.buzz()
        it.mask = m
    }

    private fun dpadMove(it: Item, x: Float, y: Float) {
        it.tx = x; it.ty = y
        setMask(it, dirMask(it, x - it.ox, y - it.oy))
    }

    private fun endPointer(pid: Int) {
        val it = bind.remove(pid) ?: return
        if (it.e.type == Element.TYPE_DPAD) {
            if (it.dpadPointer == pid) { it.dpadPointer = -1; setMask(it, 0) }
        } else releaseItem(it, pid)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                val pid = ev.getPointerId(i)
                val x = ev.getX(i); val y = ev.getY(i)
                val it = hit(x, y, true)
                if (it == null) bind[pid] = null
                else if (it.e.type == Element.TYPE_DPAD) {
                    if (it.dpadPointer == -1) {
                        it.dpadPointer = pid; bind[pid] = it
                        if (it.e.floating) { it.ox = x; it.oy = y } else { it.ox = it.cx; it.oy = it.cy }
                        dpadMove(it, x, y)
                    }
                } else { bind[pid] = it; pressItem(it, pid) }
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until ev.pointerCount) {
                val pid = ev.getPointerId(i)
                if (!bind.containsKey(pid)) continue
                val x = ev.getX(i); val y = ev.getY(i)
                val cur = bind[pid]
                if (cur != null && cur.e.type == Element.TYPE_DPAD) { dpadMove(cur, x, y); continue }
                if (cur != null && !Prefs.slide) continue
                // 빈 곳에서는 그대로 유지, 다른 버튼에 닿을 때만 전환
                val n = hit(x, y, false) ?: continue
                if (n === cur) continue
                if (cur != null) releaseItem(cur, pid)
                bind[pid] = n
                pressItem(n, pid)
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> endPointer(ev.getPointerId(ev.actionIndex))
            MotionEvent.ACTION_CANCEL -> for (pid in bind.keys.toList()) endPointer(pid)
        }
        invalidate()
        return true
    }

    /** 키를 보내지 않고 상태만 비운다 (Injector.releaseAll과 같이 씀) */
    fun reset() {
        bind.clear()
        for (p in held.values) p.codes.clear()
        held.clear()
        for (it in items) {
            it.macroRun = null
            it.mask = 0; it.dpadPointer = -1; it.active = 0; it.toggled = false
            it.pressedStep.clear(); it.step = 0
        }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        for (it in items) when (it.e.type) {
            Element.TYPE_DPAD -> {
                val touching = it.dpadPointer != -1
                if (it.e.stick) {
                    // 플로팅이면 누른 자리에 받침이 나타난다
                    val bx = if (touching && it.e.floating) it.ox else it.cx
                    val by = if (touching && it.e.floating) it.oy else it.cy
                    Render.stick(c, it.e, bx, by, it.r, it.mask, it.tx, it.ty, touching, density)
                } else Render.dpad(c, it.e, it.cx, it.cy, it.r, it.mask, it.tx, it.ty, touching, density)
            }
            Element.TYPE_SEQ -> {
                val idle = SystemClock.uptimeMillis() - it.lastUp > it.e.resetMs
                val next = if (idle) 0 else it.step
                Render.button(c, it.e.label, "▶ " + it.e.stepLabel(next), it.cx, it.cy, it.r, it.e.color, it.active > 0, density, it.e.shape)
                // 1단계로 되돌아갈 때 표시가 바뀌도록 다시 그리기 예약
                if (!idle && it.active == 0) postInvalidateDelayed(it.e.resetMs.toLong())
            }
            Element.TYPE_MACRO -> Render.button(
                c, it.e.label, it.e.macroText(), it.cx, it.cy, it.r, it.e.color, it.active > 0, density, it.e.shape
            )
            else -> Render.button(
                c, it.e.label, if (Prefs.showKeys) Tokens.join(it.e.keys) else null,
                it.cx, it.cy, it.r, it.e.color, it.active > 0 || it.toggled, density, it.e.shape
            )
        }
    }
}
