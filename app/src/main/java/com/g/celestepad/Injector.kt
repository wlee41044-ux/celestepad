package com.g.celestepad

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.lang.reflect.Method

/**
 * Shizuku(셸 권한)로 키 이벤트를 직접 넣는다.
 * - 같은 키를 여러 버튼이 누르면 마지막 손가락이 뗄 때만 뗀다 (counts)
 * - 콤보 버튼이 "방향 덮어쓰기"를 하면 그동안 다른 방향키를 잠시 뗀다 (suppress)
 * - 실제로 눌린 상태(phys)와 원하는 상태를 비교해 필요할 때만 이벤트를 보낸다
 */
object Injector {
    private var im: Any? = null
    private var injectMethod: Method? = null
    private val worker = HandlerThread("inject").apply { start() }
    private val h = Handler(worker.looper)
    private val main = Handler(Looper.getMainLooper())

    // 키마다 어느 버튼(src = 요소 id)이 몇 번 누르고 있는지
    private val counts = HashMap<Int, HashMap<String, Int>>()
    // 입력을 무시 중인 버튼 id (무시시키는 버튼 수)
    private val muted = HashMap<String, Int>()
    private val phys = HashSet<Int>()
    private val suppress = HashMap<Any, Set<Int>>()
    private val downTimes = HashMap<Int, Long>()

    var gamepadMode = false
    /** 한 키의 눌림/뗌 상태를 최소 이만큼 유지한다. 게임이 한 프레임 안의 누름+뗌을 놓치지 않게 */
    var minPressMs = 35
    private val lastFlip = HashMap<Int, Long>()
    private val pendingSync = HashSet<Int>()
    var onError: ((String) -> Unit)? = null
    private var errorShown = false

    fun ready(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    /** 성공하면 null, 실패하면 오류 문구 */
    fun init(): String? = try {
        if (Build.VERSION.SDK_INT >= 28) HiddenApiBypass.addHiddenApiExemptions("")
        val binder: IBinder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("input"))
        val stub = Class.forName("android.hardware.input.IInputManager\$Stub")
        val obj = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
        injectMethod = obj.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        im = obj
        errorShown = false
        null
    } catch (t: Throwable) {
        (t.cause ?: t).toString()
    }

    fun press(code: Int, src: String = "") {
        val m = counts.getOrPut(code) { HashMap() }
        m[src] = (m[src] ?: 0) + 1
        sync(code)
    }

    fun release(code: Int, src: String = "") {
        val m = counts[code] ?: return
        val cur = m[src] ?: return
        if (cur <= 1) m.remove(src) else m[src] = cur - 1
        if (m.isEmpty()) counts.remove(code)
        sync(code)
    }

    /** ids 버튼들의 입력을 무시(+1)하거나 되살린다(-1). 그 버튼이 누르고 있던 키도 바로 떼졌다가 다시 눌린다 */
    /**
     * 잠금으로 실제로 떼야 하는 키가 있었으면, 그 키들이 모두 떼질 때까지 남은 ms (바로 뗐으면 0).
     * 떼야 할 키가 없었으면 -1.
     */
    fun mute(ids: Collection<String>, delta: Int): Long {
        if (ids.isEmpty()) return -1
        val before = phys.toSet()
        for (id in ids) {
            val n = (muted[id] ?: 0) + delta
            if (n <= 0) muted.remove(id) else muted[id] = n
        }
        for (c in (counts.keys + phys).toList()) sync(c)
        var wait = -1L
        val now = SystemClock.uptimeMillis()
        for (c in before) if (!wanted(c)) {
            // 아직 눌린 채면 최소 입력 시간 때문에 미뤄진 것: 남은 시간만큼
            val left = if (c in phys) (minPressMs - (now - (lastFlip[c] ?: 0L))).coerceAtLeast(0) else 0L
            wait = maxOf(wait, left)
        }
        return wait
    }

    /** owner가 누르는 동안 codes를 막는다. null이면 해제 */
    fun setSuppress(owner: Any, codes: Set<Int>?) {
        val before = suppress[owner] ?: emptySet()
        if (codes == null) suppress.remove(owner) else suppress[owner] = codes
        for (c in before + (codes ?: emptySet())) sync(c)
    }

    fun releaseAll() {
        counts.clear()
        muted.clear()
        suppress.clear()
        for (c in phys.toList()) sync(c)
    }

    private fun wanted(c: Int): Boolean =
        counts[c]?.any { (src, n) -> n > 0 && (muted[src] ?: 0) == 0 } == true && suppress.values.none { c in it }

    private fun sync(c: Int) {
        val w = wanted(c)
        if (w == (c in phys)) return
        // 직전 변화 후 너무 빨리 바뀌면 남은 시간만큼 미뤘다가 다시 맞춘다
        val since = SystemClock.uptimeMillis() - (lastFlip[c] ?: 0L)
        if (minPressMs > 0 && since < minPressMs) {
            if (pendingSync.add(c)) main.postDelayed({ pendingSync.remove(c); sync(c) }, minPressMs - since)
            return
        }
        lastFlip[c] = SystemClock.uptimeMillis()
        if (w) { phys.add(c); send(c, true) } else { phys.remove(c); send(c, false) }
    }

    private fun send(code: Int, down: Boolean) {
        val now = SystemClock.uptimeMillis()
        val downTime = if (down) { downTimes[code] = now; now } else downTimes.remove(code) ?: now
        val source = when {
            !gamepadMode -> InputDevice.SOURCE_KEYBOARD
            code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT -> InputDevice.SOURCE_DPAD
            else -> InputDevice.SOURCE_GAMEPAD
        }
        val ev = KeyEvent(
            downTime, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
            code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, source
        )
        h.post {
            try {
                injectMethod!!.invoke(im, ev, 0)
            } catch (t: Throwable) {
                if (!errorShown) {
                    errorShown = true
                    val msg = (t.cause ?: t).toString()
                    main.post { onError?.invoke(msg) }
                }
            }
        }
    }
}
