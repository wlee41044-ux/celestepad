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
import kotlin.math.max

class OverlayService : Service(), SharedPreferences.OnSharedPreferenceChangeListener,
    ControlView.Listener {

    companion object {
        const val ACTION_STOP = "com.celestepad.action.STOP"
        private const val CHANNEL_ID = "overlay"
        private const val NOTIFICATION_ID = 1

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
    private lateinit var buttons: ButtonsView
    private lateinit var gear: GearView
    private val padLp = makeLp()
    private val btnLp = makeLp()
    private val gearLp = makeLp()

    private var created = false
    private var controlsShown = false
    private var editing = false
    private var hidden = false
    private val heldKeys = HashMap<Action, Int>()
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
        buttons = ButtonsView(this).also { it.listener = this }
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
        wm.addView(buttons, btnLp)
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
            buttons.releaseAll()
            releaseHeld()
            if (controlsShown) {
                safeRemove(pad)
                safeRemove(buttons)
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
        clamp(btnLp)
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
        btnLp.width = (dp(210f) * scale).toInt()
        btnLp.height = btnLp.width
        gearLp.width = dp(44f).toInt()
        gearLp.height = gearLp.width
    }

    private fun applyPositions() {
        val s = screen()
        val margin = dp(32f).toInt()
        padLp.x = prefs.getInt(Prefs.PAD_X, -1).let { if (it < 0) margin else it }
        padLp.y = prefs.getInt(Prefs.PAD_Y, -1).let { if (it < 0) s.y - padLp.height - margin else it }
        btnLp.x = prefs.getInt(Prefs.BTN_X, -1).let { if (it < 0) s.x - btnLp.width - margin else it }
        btnLp.y = prefs.getInt(Prefs.BTN_Y, -1).let { if (it < 0) s.y - btnLp.height - margin else it }
        gearLp.x = prefs.getInt(Prefs.GEAR_X, -1).let { if (it < 0) (s.x - gearLp.width) / 2 else it }
        gearLp.y = prefs.getInt(Prefs.GEAR_Y, -1).let { if (it < 0) dp(6f).toInt() else it }
        clamp(padLp)
        clamp(btnLp)
        clamp(gearLp)
    }

    private fun applyDiagonal() {
        pad.diagWidth = Prefs.diagWidth(prefs).toFloat()
        pad.diagAngle = Prefs.diagAngle(prefs).toFloat()
    }

    private fun applyOpacity() {
        val a = Prefs.opacity(prefs) / 100f
        pad.alpha = a
        buttons.alpha = a
        gear.alpha = if (hidden) 0.35f else max(a, 0.6f)
    }

    private fun clamp(lp: WindowManager.LayoutParams) {
        val s = screen()
        lp.x = lp.x.coerceIn(0, max(0, s.x - lp.width))
        lp.y = lp.y.coerceIn(0, max(0, s.y - lp.height))
    }

    private fun savePositions() {
        prefs.edit()
            .putInt(Prefs.PAD_X, padLp.x).putInt(Prefs.PAD_Y, padLp.y)
            .putInt(Prefs.BTN_X, btnLp.x).putInt(Prefs.BTN_Y, btnLp.y)
            .putInt(Prefs.GEAR_X, gearLp.x).putInt(Prefs.GEAR_Y, gearLp.y)
            .apply()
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
            update(buttons, btnLp)
        }
        update(gear, gearLp)
    }

    private fun safeRemove(v: View) {
        try {
            wm.removeView(v)
        } catch (e: IllegalArgumentException) {
        }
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
        buttons.editMode = e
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
            buttons.releaseAll()
            releaseHeld()
            if (controlsShown) {
                safeRemove(pad)
                safeRemove(buttons)
                controlsShown = false
            }
        } else if (!controlsShown) {
            wm.addView(pad, padLp)
            wm.addView(buttons, btnLp)
            controlsShown = true
        }
        applyOpacity()
    }

    // ---------- 입력 ----------

    override fun onPress(action: Action) {
        if (editing || hidden) return
        val gamepad = Prefs.isGamepad(prefs)
        val code = Prefs.key(prefs, action, gamepad)
        heldKeys.remove(action)?.let { KeyInjector.release(it) }
        heldKeys[action] = code
        KeyInjector.press(code, gamepad)
        vibrate()
    }

    override fun onRelease(action: Action) {
        heldKeys.remove(action)?.let { KeyInjector.release(it) }
    }

    override fun onDrag(view: View, dx: Int, dy: Int) {
        val lp = if (view === pad) padLp else btnLp
        moveBy(view, lp, dx, dy)
    }

    override fun onDragEnd(view: View) {
        savePositions()
    }

    private fun releaseHeld() {
        for (code in heldKeys.values) KeyInjector.release(code)
        heldKeys.clear()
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
                clamp(btnLp)
                updateAll()
            }
            key == Prefs.OPACITY -> applyOpacity()
            key == Prefs.DIAG_WIDTH || key == Prefs.DIAG_ANGLE -> applyDiagonal()
            key == null || (key in Prefs.POSITION_KEYS && !prefs.contains(key)) -> {
                applyPositions()
                updateAll()
            }
        }
    }
}
