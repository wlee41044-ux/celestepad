package com.g.celestepad

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min

class OverlayService : Service() {
    companion object {
        @Volatile var running = false
        var instance: OverlayService? = null
        const val ACTION_STOP = "stop"
        const val ACTION_RELOAD = "reload"

        /** 가로 화면 기준 실제 화면 크기 */
        fun screenSize(c: Context): Pair<Int, Int> {
            val wm = c.getSystemService(WINDOW_SERVICE) as WindowManager
            val (w, h) = if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds.let { it.width() to it.height() }
            else c.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
            return max(w, h) to min(w, h)
        }
    }

    private lateinit var wm: WindowManager
    private val windows = mutableListOf<View>()
    private val groups = mutableListOf<GroupView>()
    private var handle: TextView? = null
    private var hidden = false
    private var hapticOn = true

    private val vibrator: Vibrator by lazy {
        if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator
        else getSystemService(VIBRATOR_SERVICE) as Vibrator
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startAsForeground()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("pad", "셀레스트 패드", NotificationManager.IMPORTANCE_LOW))
        val stopPi = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "pad")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("셀레스트 패드 켜짐")
            .setContentText("⚙ 누르면 배치 편집, 길게 누르면 숨기기")
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, "끄기", stopPi).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (!Injector.ready()) { toast("Shizuku가 꺼져 있거나 권한이 없어요"); stopSelf(); return START_NOT_STICKY }
        val err = Injector.init()
        if (err != null) { toast("입력 연결 실패: $err"); stopSelf(); return START_NOT_STICKY }
        Injector.onError = { toast("키 입력 실패: $it") }
        build()
        running = true
        return START_NOT_STICKY
    }

    fun buzz() {
        if (!hapticOn) return
        try { vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE)) } catch (_: Throwable) {}
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private fun params(w: Int, h: Int, x: Int, y: Int, gravity: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        this.gravity = gravity; this.x = x; this.y = y
        if (Build.VERSION.SDK_INT >= 28)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    fun build() {
        removeAll()
        hidden = false
        hapticOn = Prefs.haptic
        Injector.gamepadMode = Prefs.gamepad

        val (sw, sh) = screenSize(this)
        val density = resources.displayMetrics.density
        val alpha = Prefs.opacity / 100f
        val pad = dp(6f)

        // 같은 묶음은 한 창에 (손가락 미끄러뜨리기 가능), 단독은 각자 창
        val byGroup = LinkedHashMap<String, MutableList<Element>>()
        for (e in Prefs.loadLayout()) {
            val key = if (e.group.isBlank()) "solo:" + e.id else e.group
            byGroup.getOrPut(key) { mutableListOf() }.add(e)
        }
        for (list in byGroup.values) {
            var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            for (e in list) {
                val r = e.size * density / 2f * 1.15f
                val cx = e.fx * sw; val cy = e.fy * sh
                minX = min(minX, cx - r); minY = min(minY, cy - r)
                maxX = max(maxX, cx + r); maxY = max(maxY, cy + r)
            }
            minX -= pad; minY -= pad; maxX += pad; maxY += pad
            val w = (maxX - minX).toInt(); val h = (maxY - minY).toInt()
            val v = GroupView(this, this, list, minX, minY, w, h, sw, sh).apply { this.alpha = alpha }
            wm.addView(v, params(w, h, minX.toInt(), minY.toInt(), Gravity.TOP or Gravity.START))
            windows += v; groups += v
        }

        // 위쪽 가운데 ⚙ 손잡이
        val hs = dp(40f).toInt()
        val hv = TextView(this).apply {
            text = "⚙"; textSize = 18f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66000000) }
            this.alpha = 0.8f
            setOnClickListener { openEditor() }
            setOnLongClickListener { toggleHidden(); true }
        }
        wm.addView(hv, params(hs, hs, 0, dp(4f).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        windows += hv; handle = hv
    }

    private fun clearInput() {
        groups.forEach { it.reset() }
        Injector.releaseAll()
    }

    private fun openEditor() {
        startActivity(Intent(this, EditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** 편집 화면이 열려 있는 동안 오버레이를 숨긴다 */
    fun setEditing(on: Boolean) {
        clearInput()
        val vis = if (on) View.GONE else View.VISIBLE
        windows.forEach { it.visibility = vis }
    }

    private fun toggleHidden() {
        clearInput()
        hidden = !hidden
        val vis = if (hidden) View.GONE else View.VISIBLE
        groups.forEach { it.visibility = vis }
        handle?.text = if (hidden) "◎" else "⚙"
        toast(if (hidden) "숨김 (◎ 길게 누르면 다시 표시)" else "다시 표시")
    }

    private fun removeAll() {
        clearInput()
        for (v in windows) try { wm.removeView(v) } catch (_: Throwable) {}
        windows.clear(); groups.clear(); handle = null
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        removeAll()
        Injector.onError = null
        running = false
        instance = null
        super.onDestroy()
    }
}
