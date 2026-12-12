package com.celestepad

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.max

class OverlayService : Service(), SharedPreferences.OnSharedPreferenceChangeListener,
    ControlView.Listener {

    companion object {
        const val ACTION_STOP = "com.celestepad.action.STOP"
        private const val CHANNEL_ID = "overlay"
        private const val NOTIFICATION_ID = 1

        /** 예전 묶음 배치 기준(크기 210dp 정사각형 안의 위치 비율과 반지름 비율) */
        private const val CLUSTER_DP = 210f

        private class Spec(
            val action: Action,
            val label: String,
            val fx: Float,
            val fy: Float,
            val fr: Float,
            val color: Int,
            /** 0 이상이면 기본 위치가 화면 오른쪽 위 줄의 해당 칸(메뉴 버튼) */
            val topSlot: Int = -1,
        )

        private val SPECS = listOf(
            Spec(Action.JUMP, "점프", 0.5f, 0.77f, 0.18f, 0x4CAF50),
            Spec(Action.DASH, "대시", 0.22f, 0.5f, 0.18f, 0xE53935),
            Spec(Action.GRAB, "잡기", 0.78f, 0.5f, 0.18f, 0x1E88E5),
            Spec(Action.PAUSE, "Ⅱ", 0.5f, 0.23f, 0.12f, 0x9E9E9E),
            Spec(Action.CONFIRM, "확인", 0f, 0f, 0.12f, 0x43A047, topSlot = 2),
            Spec(Action.BACK, "뒤로", 0f, 0f, 0.12f, 0x757575, topSlot = 1),
            Spec(Action.JOURNAL, "저널", 0f, 0f, 0.12f, 0x8E24AA, topSlot = 0),
        )

        @Volatile
        var running = false
            private set

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, OverlayService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, OverlayService::class.java))
        }
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private lateinit var pad: PadView
    private val buttonViews = LinkedHashMap<Action, ButtonView>()
    private val buttonLps = HashMap<Action, WindowManager.LayoutParams>()
    private lateinit var gear: GearView
    private val padLp = makeLp()
    private val gearLp = makeLp()

    private var created = false
    private var controlsShown = false
    private var editing = false
    private var hidden = false
    private val heldKeys = HashMap<Action, Int>()
    private val pressCounts = HashMap<Action, Int>()
    private val screenLoc = IntArray(2)
    private var vibrator: Vibrator? = null
    private var lastVibrate = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        startInForeground()
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "다른 앱 위에 표시 권한이 필요합니다", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefs = Prefs.of(this)
        @Suppress("DEPRECATION")
        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

        pad = PadView(this).also { it.listener = this }
        applyDiagonal()
        for (spec in SPECS) {
            val v = ButtonView(this, spec.action, spec.label, spec.color)
            v.listener = this
            v.resolver = { x, y -> buttonAt(x, y) }
            buttonViews[spec.action] = v
            buttonLps[spec.action] = makeLp()
        }
        gear = GearView(this).also {
            it.onClick = { onGearClick() }
            it.onLongClick = { setHidden(!hidden) }
            it.onDrag = { dx, dy -> moveBy(gear, gearLp, dx, dy) }
            it.onDragEnd = { savePositions() }
        }

        applySizes()
        applyPositions()
        applyOpacity()

        wm.addView(pad, padLp)
        addButtons()
        wm.addView(gear, gearLp)
        controlsShown = true
        created = true

        prefs.registerOnSharedPreferenceChangeListener(this)

        if (!KeyInjector.hasPermission()) {
            Toast.makeText(this, "Shizuku 권한이 없어 키 입력이 동작하지 않습니다", Toast.LENGTH_LONG).show()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        if (created) {
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            pad.releaseAll()
            for (v in buttonViews.values) v.releaseAll()
            releaseHeld()
            if (controlsShown) {
                safeRemove(pad)
                removeButtons()
            }
            safeRemove(gear)
            created = false
        }
        KeyInjector.releaseAll()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!created) return
        clamp(padLp)
        for (lp in buttonLps.values) clamp(lp)
        clamp(gearLp)
        updateAll()
    }

    // ---------- 알림 / 포그라운드 ----------

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "컨트롤러 실행 중", NotificationManager.IMPORTANCE_LOW)
        )
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openPi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("셀레스트 패드 실행 중")
            .setContentText("탭하면 설정을 엽니다")
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null as Icon?, "중지", stopPi).build())
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    // ---------- 창 배치 ----------

    private fun makeLp(): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return lp
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private fun screen(): Point {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            Point(b.width(), b.height())
        } else {
            val p = Point()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealSize(p)
            p
        }
    }

    private fun applySizes() {
        val scale = Prefs.size(prefs) / 100f
        padLp.width = (dp(170f) * scale).toInt()
        padLp.height = padLp.width
        for (spec in SPECS) {
            val lp = buttonLps.getValue(spec.action)
            val centerX = lp.x + lp.width / 2
            val centerY = lp.y + lp.height / 2
            lp.width = (2f * spec.fr * dp(CLUSTER_DP) * scale).toInt()
            lp.height = lp.width
            // 크기를 바꿔도 버튼 중심은 그대로
            if (created) {
                lp.x = centerX - lp.width / 2
                lp.y = centerY - lp.height / 2
            }
        }
        gearLp.width = dp(44f).toInt()
        gearLp.height = gearLp.width
    }

    private fun applyPositions() {
        val s = screen()
        val margin = dp(32f).toInt()
        padLp.x = prefs.getInt(Prefs.PAD_X, -1).let { if (it < 0) margin else it }
        padLp.y = prefs.getInt(Prefs.PAD_Y, -1).let { if (it < 0) s.y - padLp.height - margin else it }
        // 버튼별 위치(중심 좌표). 저장된 값이 없으면 예전 묶음 배치 기준으로 놓는다.
        val cluster = (dp(CLUSTER_DP) * Prefs.size(prefs) / 100f).toInt()
        val clusterX = prefs.getInt(Prefs.BTN_X, -1).let { if (it < 0) s.x - cluster - margin else it }
        val clusterY = prefs.getInt(Prefs.BTN_Y, -1).let { if (it < 0) s.y - cluster - margin else it }
        for (spec in SPECS) {
            val lp = buttonLps.getValue(spec.action)
            // 메뉴 버튼 기본 위치: 오른쪽 위에 한 줄로 (오른쪽부터 저널, 뒤로, 확인)
            val slotX = s.x - margin - lp.width / 2 - spec.topSlot * (lp.width + dp(12f).toInt())
            val slotY = margin / 2 + lp.height / 2
            val cx = prefs.getInt(Prefs.buttonXKey(spec.action), -1).let {
                if (it >= 0) it
                else if (spec.topSlot >= 0) slotX
                else clusterX + (spec.fx * cluster).toInt()
            }
            val cy = prefs.getInt(Prefs.buttonYKey(spec.action), -1).let {
                if (it >= 0) it
                else if (spec.topSlot >= 0) slotY
                else clusterY + (spec.fy * cluster).toInt()
            }
            lp.x = cx - lp.width / 2
            lp.y = cy - lp.height / 2
            clamp(lp)
        }
        gearLp.x = prefs.getInt(Prefs.GEAR_X, -1).let { if (it < 0) (s.x - gearLp.width) / 2 else it }
        gearLp.y = prefs.getInt(Prefs.GEAR_Y, -1).let { if (it < 0) dp(6f).toInt() else it }
        clamp(padLp)
        clamp(gearLp)
    }

    private fun applyDiagonal() {
        pad.diagWidth = Prefs.diagWidth(prefs).toFloat()
        pad.diagAngle = Prefs.diagAngle(prefs).toFloat()
    }

    private fun applyOpacity() {
        val a = Prefs.opacity(prefs) / 100f
        pad.alpha = a
        for (v in buttonViews.values) v.alpha = a
        gear.alpha = if (hidden) 0.35f else max(a, 0.6f)
    }

    private fun clamp(lp: WindowManager.LayoutParams) {
        val s = screen()
        lp.x = lp.x.coerceIn(0, max(0, s.x - lp.width))
        lp.y = lp.y.coerceIn(0, max(0, s.y - lp.height))
    }

    private fun savePositions() {
        val e = prefs.edit()
            .putInt(Prefs.PAD_X, padLp.x).putInt(Prefs.PAD_Y, padLp.y)
            .putInt(Prefs.GEAR_X, gearLp.x).putInt(Prefs.GEAR_Y, gearLp.y)
        for ((a, lp) in buttonLps) {
            e.putInt(Prefs.buttonXKey(a), lp.x + lp.width / 2)
            e.putInt(Prefs.buttonYKey(a), lp.y + lp.height / 2)
        }
        e.apply()
    }

    private fun update(v: View, lp: WindowManager.LayoutParams) {
        try {
            wm.updateViewLayout(v, lp)
        } catch (e: IllegalArgumentException) {
        }
    }

    private fun updateAll() {
        if (controlsShown) {
            update(pad, padLp)
            for ((a, v) in buttonViews) update(v, buttonLps.getValue(a))
        }
        update(gear, gearLp)
    }

    private fun safeRemove(v: View) {
        try {
            wm.removeView(v)
        } catch (e: IllegalArgumentException) {
        }
    }

    private val addedButtons = HashSet<Action>()

    /** 설정에서 켜 둔 버튼만 화면에 올린다. */
    private fun addButtons() {
        for ((a, v) in buttonViews) {
            if (Prefs.buttonVisible(prefs, a) && addedButtons.add(a)) {
                wm.addView(v, buttonLps.getValue(a))
            }
        }
    }

    private fun removeButtons() {
        for ((a, v) in buttonViews) {
            v.releaseAll()
            if (addedButtons.remove(a)) safeRemove(v)
        }
    }

    /** 화면 좌표에서 가장 가까운 버튼(반지름의 1.35배 안). 미끄러뜨려 전환할 때 쓴다. */
    private fun buttonAt(sx: Float, sy: Float): Action? {
        var best: Action? = null
        var bestD = Float.MAX_VALUE
        for ((a, v) in buttonViews) {
            if (a !in addedButtons) continue
            val r = v.width / 2f
            if (r <= 0f) continue
            v.getLocationOnScreen(screenLoc)
            val d = hypot(sx - (screenLoc[0] + r), sy - (screenLoc[1] + r)) / r
            if (d < bestD) {
                bestD = d
                best = a
            }
        }
        return if (bestD <= 1.35f) best else null
    }

    private fun moveBy(v: View, lp: WindowManager.LayoutParams, dx: Int, dy: Int) {
        lp.x += dx
        lp.y += dy
        clamp(lp)
        update(v, lp)
    }

    // ---------- ⚙ 동작 ----------

    private fun onGearClick() {
        if (hidden) setHidden(false) else setEditing(!editing)
    }

    private fun setEditing(e: Boolean) {
        if (e == editing) return
        editing = e
        pad.editMode = e
        for (v in buttonViews.values) v.editMode = e
        gear.editing = e
        releaseHeld()
        if (!e) savePositions()
    }

    private fun setHidden(h: Boolean) {
        if (h == hidden) return
        setEditing(false)
        hidden = h
        if (h) {
            pad.releaseAll()
            for (v in buttonViews.values) v.releaseAll()
            releaseHeld()
            if (controlsShown) {
                safeRemove(pad)
                removeButtons()
                controlsShown = false
            }
        } else if (!controlsShown) {
            wm.addView(pad, padLp)
            addButtons()
            controlsShown = true
        }
        applyOpacity()
    }

    // ---------- 입력 ----------

    override fun onPress(action: Action) {
        if (editing || hidden) return
        // 같은 버튼을 여러 손가락이 누를 수 있으므로 횟수를 센다
        val c = (pressCounts[action] ?: 0) + 1
        pressCounts[action] = c
        if (c > 1) return
        buttonViews[action]?.lit = true
        val gamepad = Prefs.isGamepad(prefs)
        val code = Prefs.key(prefs, action, gamepad)
        heldKeys.remove(action)?.let { KeyInjector.release(it) }
        heldKeys[action] = code
        KeyInjector.press(code, gamepad)
        vibrate()
    }

    override fun onRelease(action: Action) {
        val c = pressCounts[action] ?: return
        if (c > 1) {
            pressCounts[action] = c - 1
            return
        }
        pressCounts.remove(action)
        buttonViews[action]?.lit = false
        heldKeys.remove(action)?.let { KeyInjector.release(it) }
    }

    override fun onDrag(view: View, dx: Int, dy: Int) {
        val lp = if (view is ButtonView) buttonLps.getValue(view.action) else padLp
        moveBy(view, lp, dx, dy)
    }

    override fun onDragEnd(view: View) {
        savePositions()
    }

    private fun releaseHeld() {
        for (code in heldKeys.values) KeyInjector.release(code)
        heldKeys.clear()
        pressCounts.clear()
        for (v in buttonViews.values) v.lit = false
    }

    private fun vibrate() {
        if (!Prefs.vibrate(prefs)) return
        val now = SystemClock.uptimeMillis()
        if (now - lastVibrate < 40) return
        lastVibrate = now
        try {
            vibrator?.vibrate(VibrationEffect.createOneShot(15, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Throwable) {
        }
    }

    // ---------- 설정 변경 ----------

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (!created) return
        when {
            key == Prefs.SIZE -> {
                applySizes()
                clamp(padLp)
                for (lp in buttonLps.values) clamp(lp)
                updateAll()
            }
            key == Prefs.OPACITY -> applyOpacity()
            key == Prefs.DIAG_WIDTH || key == Prefs.DIAG_ANGLE -> applyDiagonal()
            key != null && key.startsWith("show_") -> {
                if (controlsShown) {
                    removeButtons()
                    releaseHeld()
                    addButtons()
                }
            }
            key == null || (key in Prefs.POSITION_KEYS && !prefs.contains(key)) -> {
                applyPositions()
                updateAll()
            }
        }
    }
}
