package com.g.celestepad

import android.app.AlertDialog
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
import android.view.ContextThemeWrapper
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
        const val ACTION_TOGGLE_HIDE = "toggle_hide"
        const val EXTRA_LAUNCH = "launch_game"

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
        nm.createNotificationChannel(NotificationChannel("pad", "셀레스트 매니저", NotificationManager.IMPORTANCE_LOW))
        val n = notification()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    /** 알림: 숨기기/다시 표시, 끄기 버튼 */
    private fun notification(): Notification {
        val stopPi = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val hidePi = PendingIntent.getService(
            this, 2, Intent(this, OverlayService::class.java).setAction(ACTION_TOGGLE_HIDE), PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "pad")
            .setSmallIcon(if (hidden) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
            .setContentTitle(if (hidden) "셀레스트 매니저 · 컨트롤러 숨김" else "셀레스트 매니저 · 컨트롤러 켜짐")
            .setContentText(if (hidden) "◎ 누르거나 '다시 표시'로 되돌리기" else "⚙ 누르면 배치 편집, 길게 누르면 숨기기·끄기")
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, if (hidden) "다시 표시" else "숨기기", hidePi).build())
            .addAction(Notification.Action.Builder(null, "끄기", stopPi).build())
            .setOngoing(true)
            .build()
    }

    private fun updateNotification() {
        try { getSystemService(NotificationManager::class.java).notify(1, notification()) } catch (_: Throwable) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (intent?.action == ACTION_TOGGLE_HIDE) {
            if (running) toggleHidden() else stopSelf()
            return START_NOT_STICKY
        }
        if (!Injector.ready()) { toast("Shizuku가 꺼져 있거나 권한이 없어요"); stopSelf(); return START_NOT_STICKY }
        val err = Injector.init()
        if (err != null) { toast("입력 연결 실패: $err"); stopSelf(); return START_NOT_STICKY }
        Injector.onError = { toast("키 입력 실패: $it") }
        build()
        running = true
        // 켜면서 게임도 실행하라고 했으면 셀레스트를 연다 (설정 다시 불러오기 때는 실행 안 함)
        if (intent?.action != ACTION_RELOAD && intent?.getBooleanExtra(EXTRA_LAUNCH, false) == true) Launcher.openGame(this)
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
        updateNotification()
        hapticOn = Prefs.haptic
        Injector.gamepadMode = Prefs.gamepad
        Injector.minPressMs = Prefs.minPressMs

        val (sw, sh) = screenSize(this)
        val density = resources.displayMetrics.density
        val alpha = Prefs.opacity / 100f
        val pad = dp(6f)

        // 같은 묶음은 한 창에 (손가락 미끄러뜨리기 가능), 단독은 각자 창
        val byGroup = LinkedHashMap<String, MutableList<Element>>()
        val layout = Prefs.loadLayout()
        dpadIds = layout.filter { it.type == Element.TYPE_DPAD }.map { it.id }.toSet()
        for (e in layout) {
            val key = if (e.group.isBlank()) "solo:" + e.id else e.group
            byGroup.getOrPut(key) { mutableListOf() }.add(e)
        }
        // '우선' 버튼이 든 창을 나중에 붙여 위에 오게 한다 (다른 묶음과 겹쳐도 우선 버튼이 터치를 받음)
        for (list in byGroup.values.sortedBy { l -> if (l.any { it.priority }) 1 else 0 }) {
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
            // Android 12+는 불투명도 80% 넘는 다른 앱 창 아래로는 터치를 넘겨주지 않으므로
            // 창 자체 투명도를 0.8 이하로 두고, 나머지는 뷰 투명도로 맞춘다
            val winAlpha = min(alpha, 0.8f).coerceAtLeast(0.01f)
            val v = GroupView(this, this, list, minX, minY, w, h, sw, sh).apply { this.alpha = min(1f, alpha / winAlpha) }
            wm.addView(v, params(w, h, minX.toInt(), minY.toInt(), Gravity.TOP or Gravity.START).apply { this.alpha = winAlpha })
            windows += v; groups += v
        }

        // 위쪽 가운데 ⚙ 손잡이
        val hs = dp(40f).toInt()
        val hv = TextView(this).apply {
            text = "⚙"; textSize = 18f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66000000) }
            this.alpha = 0.8f
            setOnClickListener { if (hidden) toggleHidden() else openEditor() }
            setOnLongClickListener { if (hidden) toggleHidden() else showMenu(); true }
        }
        wm.addView(hv, params(hs, hs, 0, dp(4f).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        windows += hv; handle = hv
    }

    private var dpadIds: Set<String> = emptySet()

    /** 이 버튼이 누르는 동안 무시할 버튼·조이스틱 id ("모든 조이스틱"을 실제 id로 풀고, 자기 자신은 뺀다) */
    fun resolveIgnore(e: Element): Set<String> {
        if (e.ignoreIds.isEmpty()) return emptySet()
        val out = HashSet<String>()
        for (id in e.ignoreIds) if (id == Element.ALL_DPADS) out += dpadIds else out += id
        out -= e.id
        return out
    }

    /** 대시 키를 누르고 있는 버튼 수. 0보다 크면 조이스틱이 대시용 판정 범위를 쓴다 */
    private var dashHolds = 0
    val dashing get() = dashHolds > 0

    fun dashChanged(delta: Int) {
        val before = dashing
        dashHolds = (dashHolds + delta).coerceAtLeast(0)
        if (before != dashing) groups.forEach { it.refreshDpads() }
    }

    private fun clearInput() {
        dashHolds = 0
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

    /** ⚙ 길게 누르기: 잠시 숨기기 / 패드 끄기 */
    private fun showMenu() {
        clearInput()
        buzz()
        try {
            val ctx = ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            AlertDialog.Builder(ctx)
                .setTitle("셀레스트 매니저")
                .setItems(arrayOf("잠시 숨기기", "패드 끄기(정지)", "취소")) { _, which ->
                    when (which) {
                        0 -> if (!hidden) toggleHidden()
                        1 -> { toast("패드를 껐어요"); stopSelf() }
                    }
                }
                .create().apply {
                    window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                    show()
                }
        } catch (_: Throwable) {
            toggleHidden() // 메뉴를 띄울 수 없으면 예전처럼 바로 숨김
        }
    }

    private fun toggleHidden() {
        clearInput()
        hidden = !hidden
        val vis = if (hidden) View.GONE else View.VISIBLE
        groups.forEach { it.visibility = vis }
        handle?.text = if (hidden) "◎" else "⚙"
        toast(if (hidden) "숨김 (◎ 누르면 다시 표시)" else "다시 표시")
        updateNotification()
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
