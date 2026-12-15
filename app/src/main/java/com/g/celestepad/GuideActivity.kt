package com.g.celestepad

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * 모드를 받았는데 게임이 안 켜졌을 때(또는 설치 오류) 보여 주는 안내 화면.
 * reason: "waiting" / "timeout" / "error" (+ msg) / "topic" (+ topic) / "index"(문제 해결 목록)
 */
class GuideActivity : Activity() {
    private lateinit var root: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(40)) }
        setContentView(ScrollView(this).apply { addView(root) })

        when (intent.getStringExtra(EXTRA_REASON)) {
            "error" -> intent.getStringExtra(EXTRA_MSG).orEmpty().let { buildTopic(Troubles.match(it), it) }
            "topic" -> buildTopic(Troubles.byId(intent.getStringExtra(EXTRA_TOPIC)) ?: Troubles.GENERIC, null)
            "index" -> buildIndex()
            else -> buildNotStarted()
        }
    }

    // ── 게임이 안 켜졌을 때 (waiting / timeout) ───────────────────
    private fun buildNotStarted() {
        title("게임이 안 켜졌나요?")
        text("모드는 다 받아 놨어요. 드로이드덱 세션이 일시 중지돼 있으면 게임이 안 켜져요. 아래처럼 다시 켜 주세요.", 15f, 0.8f)

        step(1, "화면 맨 위에서 아래로 쓸어내려 알림창을 열어요.")
        step(2, "'DroidDeck — 세션이 일시 중지됨' 알림을 찾아요.")
        step(3, "그 알림을 누르고 '재개'를 눌러요.")
        root.addView(NotificationSketch(this), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150)).apply {
            setMargins(dp(28), dp(4), 0, dp(12))
        })
        step(4, "셀레스트가 켜질 때까지 기다리면 모드가 자동으로 들어가요.")

        bigButton("DroidDeck 열기") { openDroidDeck() }
        bigButton("셀레스트 다시 실행") { relaunch() }
        text("받은 모드는 폰에 저장돼 있어서, 나중에 그냥 게임을 켜도 자동으로 들어가요.", 13f, 0.65f)

        // 접히는 섹션
        val more = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val toggle = TextView(this).apply {
            text = "▶ 그래도 안 되면"; textSize = 16f; setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(24), 0, dp(8))
            setOnClickListener {
                val open = more.visibility != View.VISIBLE
                more.visibility = if (open) View.VISIBLE else View.GONE
                text = if (open) "▼ 그래도 안 되면" else "▶ 그래도 안 되면"
            }
        }
        root.addView(toggle)
        root.addView(more)
        more.addView(TextView(this).apply {
            text = "스팀 실행 옵션이 설정돼 있는지 확인하세요. (스팀 → 셀레스트 → 속성 → 실행 옵션)"
            textSize = 14f; alpha = 0.85f
        })
        more.addView(plainButton("실행 옵션 복사") { ModTools.copyLaunchOption(this) })
        more.addView(plainButton("설치 기록 보기") { ModTools.showLog(this) })
        more.addView(plainButton("다른 문제 보기 (문제 해결 목록)") { ModTools.openTroubleIndex(this) })
    }

    // ── 문제별 해결 페이지 ─────────────────────────────────────────
    private fun buildTopic(t: Troubles.Topic, msg: String?) {
        title(t.title)
        if (!msg.isNullOrBlank()) {
            section("오류 내용")
            TextView(this).apply {
                text = msg; textSize = 15f; setTextColor(Color.rgb(255, 140, 120)); setTextIsSelectable(true)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply { setColor(Color.argb(40, 255, 120, 100)); cornerRadius = dp(8).toFloat() }
            }.also { root.addView(it) }
        }
        section("왜 생기나요")
        text(t.cause, 15f, 0.85f)
        section("이렇게 해 보세요")
        t.steps.forEachIndexed { i, st -> step(i + 1, st) }
        section("바로가기")
        for (a in t.acts) bigButton(a.label) { act(a) }
        if (Troubles.Act.LOG !in t.acts) plainButton("설치 기록 보기") { ModTools.showLog(this) }.also { root.addView(it) }
        root.addView(plainButton("다른 문제 보기 (문제 해결 목록)") { ModTools.openTroubleIndex(this) })
        text("해결이 안 되면 이 화면과 설치 기록을 캡처해서 물어보면 해결하기 쉬워요.", 13f, 0.65f)
    }

    // ── 문제 해결 목록 ───────────────────────────────────────────
    private fun buildIndex() {
        title("문제 해결")
        val last = if (Perms.files(this)) ModTools.readLastRun() else emptyList()
        if (last.isNotEmpty()) {
            section("⚠ 지난번 게임에서 발견된 문제")
            for (c in last) Troubles.forLastRun(c)?.let { t -> topicButton("${Troubles.lastRunLabel(c)} → ${t.title}", t.id, true) }
        }
        section("게임이 안 켜져요")
        root.addView(listButton("드로이드덱 세션이 멈춰 게임이 안 켜져요") {
            startActivity(Intent(this, GuideActivity::class.java).putExtra(EXTRA_REASON, "waiting"))
        })
        for (id in listOf("too_many_mods", "game_crash", "no_game", "proton")) topicButton(null, id)
        section("모드가 안 들어가요")
        for (id in listOf("mods_list", "launch_option", "missing_deps", "everest_install", "everest_too_new", "exe", "stuck")) topicButton(null, id)
        section("모드를 못 받았어요")
        for (id in listOf("network", "storage", "bad_link", "broken_zip", "files_perm")) topicButton(null, id)
        section("컨트롤러")
        topicButton(null, "controller")
    }

    private fun topicButton(label: String?, id: String, warn: Boolean = false) {
        val t = Troubles.byId(id) ?: return
        root.addView(listButton(label ?: t.title, warn) { ModTools.openTopic(this, id) })
    }

    private fun listButton(t: String, warn: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        text = "$t  ›"; isAllCaps = false; textSize = 15f; gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
        if (warn) setTextColor(Color.rgb(255, 170, 150))
        setOnClickListener { onClick() }
    }

    private fun section(t: String) = TextView(this).apply {
        text = t; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(18), 0, dp(4))
    }.also { root.addView(it) }

    /** 해결 페이지의 바로가기 동작 */
    private fun act(a: Troubles.Act) {
        try {
            when (a) {
                Troubles.Act.DROIDDECK -> openDroidDeck()
                Troubles.Act.RELAUNCH -> relaunch()
                Troubles.Act.WIFI -> startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                Troubles.Act.STORAGE -> try { startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
                    catch (_: Throwable) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                Troubles.Act.MODS -> startActivity(Intent(this, ModsActivity::class.java))
                Troubles.Act.CLEAR_PENDING -> confirmClearPending()
                Troubles.Act.EVEREST -> ModTools.requestEverest(this)
                Troubles.Act.COPY_OPTION -> { ModTools.copyLaunchOption(this); ModTools.openDroidDeck(this) }
                Troubles.Act.FILES_PERM -> Perms.request(this, Perms.P.FILES)
                Troubles.Act.OVERLAY_PERM -> Perms.request(this, Perms.P.OVERLAY)
                Troubles.Act.SHIZUKU_APP -> packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    ?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } ?: toast("Shizuku 앱이 없어요")
                Troubles.Act.SHIZUKU_PERM -> Perms.request(this, Perms.P.SHIZUKU)
                Troubles.Act.GAMEBANANA -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://gamebanana.com/games/6460")))
                Troubles.Act.NOT_STARTED -> startActivity(Intent(this, GuideActivity::class.java).putExtra(EXTRA_REASON, "waiting"))
                Troubles.Act.SETUP -> startActivity(Intent(this, SetupActivity::class.java))
                Troubles.Act.LOG -> ModTools.showLog(this)
            }
        } catch (t: Throwable) { toast("열지 못했어요: $t") }
    }

    private fun confirmClearPending() {
        if (!Perms.files(this)) { toast("모든 파일 접근 권한이 필요해요"); return }
        val names = ModTools.pendingZips()
        if (names.isEmpty() && ModInstallService.MODS.listFiles()?.isEmpty() != false) { toast("대기 중인 모드가 없어요"); return }
        AlertDialog.Builder(this)
            .setTitle("대기 중인 모드 지우기")
            .setMessage(if (names.isEmpty()) "받다 만 파일을 지울까요?" else "아직 게임에 안 들어간 모드를 지울까요?\n\n" + names.joinToString("\n"))
            .setPositiveButton("지우기") { _, _ -> toast("${ModTools.clearPending()}개 지웠어요") }
            .setNegativeButton("취소", null).show()
    }

    // ── 동작 ────────────────────────────────────────────────────
    private fun openDroidDeck() { ModTools.openDroidDeck(this) }

    private fun relaunch() {
        if (Perms.files(this)) try { ModInstallService.STATUS.delete() } catch (_: Throwable) {}
        if (Launcher.openGame(this)) {
            startForegroundService(Intent(this, ModInstallService::class.java).putExtra(ModInstallService.EXTRA_WATCH, true))
            finish()
        }
    }

    // ── UI 조각 ─────────────────────────────────────────────────
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun title(t: String) = TextView(this).apply {
        text = t; textSize = 26f; setTypeface(typeface, Typeface.BOLD); setPadding(0, 0, 0, dp(10))
    }.also { root.addView(it) }

    private fun text(t: String, size: Float, a: Float) = TextView(this).apply {
        text = t; textSize = size; alpha = a; setPadding(0, dp(6), 0, dp(6))
    }.also { root.addView(it) }

    private fun step(n: Int, t: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(4)) }
        row.addView(TextView(this).apply {
            text = "$n"; textSize = 20f; setTypeface(typeface, Typeface.BOLD); setTextColor(YELLOW)
        }, LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.WRAP_CONTENT))
        row.addView(TextView(this).apply { text = t; textSize = 19f },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row)
    }

    private fun bigButton(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t; textSize = 18f; isAllCaps = false; minHeight = dp(64)
        setOnClickListener { onClick() }
    }.also {
        root.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
    }

    private fun plainButton(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; setOnClickListener { onClick() }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    /** 'DroidDeck — 세션이 일시 중지됨' 알림 카드를 그린 그림 ('재개'를 노란 테두리 + 👆로 강조) */
    private class NotificationSketch(c: Context) : View(c) {
        private val d = c.resources.displayMetrics.density
        private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(48, 50, 56) }
        private val titleP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 15 * d; typeface = Typeface.DEFAULT_BOLD
        }
        private val bodyP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 200, 205); textSize = 13 * d }
        private val actionP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(140, 180, 255); textSize = 14 * d; typeface = Typeface.DEFAULT_BOLD
        }
        private val hl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = YELLOW; style = Paint.Style.STROKE; strokeWidth = 3 * d
        }
        private val finger = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26 * d }

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat()
            val r = RectF(0f, 0f, w - 4 * d, 112 * d)
            cv.drawRoundRect(r, 16 * d, 16 * d, card)

            val x = 16 * d
            cv.drawText("DroidDeck", x, 28 * d, titleP)
            cv.drawText("세션이 일시 중지됨 - 준비되면", x, 52 * d, bodyP)
            cv.drawText("'재개'를 탭하세요", x, 70 * d, bodyP)

            val label = "재개"
            val tw = actionP.measureText(label)
            val bx = x
            val by = 100 * d
            cv.drawText(label, bx, by, actionP)
            val box = RectF(bx - 8 * d, by - 18 * d, bx + tw + 8 * d, by + 6 * d)
            cv.drawRoundRect(box, 8 * d, 8 * d, hl)
            cv.drawText("👆", bx + tw / 2 - 13 * d, by + 36 * d, finger)
        }
    }

    companion object {
        const val EXTRA_REASON = "reason"
        const val EXTRA_MSG = "msg"
        const val EXTRA_TOPIC = "topic"
        private val YELLOW = Color.rgb(255, 204, 0)
    }
}
