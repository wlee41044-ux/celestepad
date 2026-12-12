package com.celestepad

import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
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
 * Shizuku(셸 권한)로 IInputManager.injectInputEvent 를 호출해 키 이벤트를 넣는다.
 * 모든 주입은 전용 스레드에서 순서대로 처리한다.
 */
object KeyInjector {
    private const val INJECT_MODE_ASYNC = 0

    private val thread = HandlerThread("CelestePadInject").also { it.start() }
    private val handler = Handler(thread.looper)

    // 아래 필드는 handler 스레드에서만 접근
    private var manager: Any? = null
    private var injectMethod: Method? = null
    private val counts = HashMap<Int, Int>()
    private val downTimes = HashMap<Int, Long>()
    private val sources = HashMap<Int, Int>()

    @Volatile
    var lastError: String? = null
        private set

    fun hasPermission(): Boolean = try {
        Shizuku.pingBinder() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (t: Throwable) {
        false
    }

    fun press(keyCode: Int, gamepad: Boolean) {
        handler.post {
            val c = counts[keyCode] ?: 0
            counts[keyCode] = c + 1
            if (c == 0) {
                val now = SystemClock.uptimeMillis()
                val source = if (gamepad) InputDevice.SOURCE_GAMEPAD else InputDevice.SOURCE_KEYBOARD
                downTimes[keyCode] = now
                sources[keyCode] = source
                send(KeyEvent.ACTION_DOWN, keyCode, now, now, source)
            }
        }
    }

    fun release(keyCode: Int) {
        handler.post {
            val c = counts[keyCode] ?: return@post
            if (c <= 1) {
                counts.remove(keyCode)
                sendUp(keyCode)
            } else {
                counts[keyCode] = c - 1
            }
        }
    }

    fun releaseAll() {
        handler.post {
            val keys = counts.keys.toList()
            counts.clear()
            for (k in keys) sendUp(k)
        }
    }

    private fun sendUp(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        val down = downTimes.remove(keyCode) ?: now
        val source = sources.remove(keyCode) ?: InputDevice.SOURCE_KEYBOARD
        send(KeyEvent.ACTION_UP, keyCode, down, now, source)
    }

    private fun ensure(): Boolean {
        if (manager != null && injectMethod != null) return true
        if (!hasPermission()) {
            lastError = "Shizuku 권한이 없습니다"
            return false
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                HiddenApiBypass.addHiddenApiExemptions("L")
            }
            val binder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("input"))
            val stub = Class.forName("android.hardware.input.IInputManager\$Stub")
            val im = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
                ?: throw IllegalStateException("IInputManager 없음")
            val m = im.javaClass.getMethod(
                "injectInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
            manager = im
            injectMethod = m
            lastError = null
            true
        } catch (t: Throwable) {
            lastError = t.toString()
            manager = null
            injectMethod = null
            false
        }
    }

    private fun send(action: Int, keyCode: Int, downTime: Long, eventTime: Long, source: Int) {
        if (!ensure()) return
        val ev = KeyEvent(
            downTime, eventTime, action, keyCode, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, source
        )
        try {
            injectMethod?.invoke(manager, ev, INJECT_MODE_ASYNC)
        } catch (t: Throwable) {
            lastError = (t.cause ?: t).toString()
            manager = null
            injectMethod = null
        }
    }
}
