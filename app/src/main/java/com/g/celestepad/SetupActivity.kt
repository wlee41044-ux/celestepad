package com.g.celestepad

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku

/**
 * 처음 설치했을 때 보이는 설정 도우미.
 * 1/2 공통 권한 (컨트롤러·모드 둘 다 필요) → 2/2 컨트롤러 / 모드 설치 준비.
 * 단계마다 번호, 필요한 이유, 누르면 해당 화면으로 가는 버튼. 끝나면 기능 화면(MainActivity).
 */
class SetupActivity : Activity() {
    /** 한 단계: 제목, 설명, 완료 여부, 버튼 이름과 동작 */
    private class Step(
        val title: String,
        val desc: String,
        val done: () -> Boolean,
        val action: String,
        val extra: (LinearLayout) -> Unit = {},
        val run: () -> Unit,
    )

    private lateinit var root: LinearLayout
    private var page = 0

    // "실행 옵션 확인하기": 0 = 안 함, 1 = 확인 중, 2 = 실패(시간 초과)
    private var verify = 0
    private var verifyStart = 0L
    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            if (verify != 1) return
            if (VERIFY_OK.exists()) { verifyPassed(); return }
            if (System.currentTimeMillis() - verifyStart > VERIFY_TIMEOUT) {
                verify = 2; VERIFY_REQ.delete(); render(); return
            }
            h.postDelayed(this, 1000)
        }
    }

    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { render() } }
    private val deadListener = Shizuku.OnBinderDeadListener { runOnUiThread { render() } }
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { render() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        page = savedInstanceState?.getInt("page") ?: 0
        try {
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addBinderDeadListener(deadListener)
            Shizuku.addRequestPermissionResultListener(permListener)
        } catch (_: Throwable) {}
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(root)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("page", page) }

    override fun onResume() {
        super.onResume()
        if (Perms.files(this) && verify != 1) ModInstallService.ensureHook(this)
        if (verify == 1 && VERIFY_OK.exists()) { verifyPassed(); return }
        render()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        // 확인하다 말고 나가면 다음 게임 실행이 막히지 않게 요청을 지운다
        if (verify == 1) try { VERIFY_REQ.delete() } catch (_: Throwable) {}
        try {
            Shizuku.removeBinderReceivedListener(binderListener)
            Shizuku.removeBinderDeadListener(deadListener)
            Shizuku.removeRequestPermissionResultListener(permListener)
        } catch (_: Throwable) {}
        super.onDestroy()
    }

    // ── 단계 정의 ────────────────────────────────────────────────
    private fun commonSteps() = listOf(
        Step("알림 허용", "컨트롤러가 켜져 있다는 표시와 모드 받는 진행 상황을 알림으로 보여 줘요.",
            { Perms.notif(this) }, "알림 허용하기") { Perms.request(this, Perms.P.NOTIF) },
        Step("다른 앱 위에 표시 허용", "게임 위에 컨트롤러 버튼을 띄우고, 모드를 다 받은 뒤 게임을 자동으로 켤 때 필요해요.\n설정 화면 목록에서 '셀레스트 매니저'를 찾아 켜 주세요.",
            { Perms.overlay(this) }, "설정 화면 열기") { Perms.request(this, Perms.P.OVERLAY) },
    )

    private fun controllerSteps() = listOf(
        Step("Shizuku 앱 설치", "컨트롤러가 게임에 키 입력을 보내려면 Shizuku 앱이 있어야 해요.",
            { shizukuInstalled() }, "Play 스토어에서 설치") { openStore() },
        Step("Shizuku 시작", "Shizuku 앱을 열고 '시작'을 눌러 서비스를 켜 주세요. (폰을 다시 켜면 또 해야 해요)",
            { Perms.shizukuRunning() }, "Shizuku 앱 열기") { openShizuku() },
        Step("Shizuku 권한 허용", "뜨는 창에서 '허용'을 눌러 주세요.",
            { Perms.shizuku() }, "권한 요청") { Perms.request(this, Perms.P.SHIZUKU) },
    )

    private fun modSteps() = listOf(
        Step("모든 파일 접근 허용", "받은 모드를 폰의 Download/CelestePad 폴더에 두고, 드로이드덱이 남긴 설치 기록을 읽을 때 필요해요.\n설정 화면에서 '셀레스트 매니저'를 켜 주세요.",
            { Perms.files(this) }, "설정 화면 열기") { Perms.request(this, Perms.P.FILES) },
        Step("스팀 실행 옵션 넣기",
            "드로이드덱 Steam → 라이브러리 → 셀레스트 → ⚙ → 속성 → 일반 → 실행 옵션 칸에 아래 글을 붙여 넣어 주세요.\n버튼을 누르면 글이 복사되고 DroidDeck이 열려요.",
            { steamDone() }, "복사하고 DroidDeck 열기", extra = { box ->
            box.addView(TextView(this).apply {
                text = ModTools.LAUNCH_OPTION; textSize = 12f; typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply { setColor(Color.argb(50, 255, 255, 255)); cornerRadius = dp(8).toFloat() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            })
            if (!steamDone() && Perms.files(this)) {
                box.addView(TextView(this).apply {
                    textSize = 13f; setPadding(0, dp(8), 0, 0)
                    text = when (verify) {
                        1 -> "⏳ 셀레스트를 켜서 확인하는 중… (확인되면 셀레스트는 자동으로 꺼져요)"
                        2 -> "✗ 확인이 안 됐어요. 실행 옵션이 아직 없거나, 게임이 안 켜졌어요.\n" +
                            "실행 옵션 칸에 위 글이 그대로 들어갔는지 보고 다시 확인해 주세요. " +
                            "DroidDeck 세션이 일시 중지돼 있으면 알림에서 '재개'를 눌러 주세요."
                        else -> "붙여 넣었으면 아래 버튼으로 확인해요. 셀레스트를 잠깐 켰다가, 확인되면 자동으로 꺼요."
                    }
                    if (verify == 2) setTextColor(Color.rgb(255, 150, 130))
                })
                if (verify != 1) box.addView(Button(this).apply {
                    text = if (verify == 2) "다시 확인하기" else "넣었어요 · 셀레스트 켜서 확인하기"; isAllCaps = false
                    setOnClickListener { startVerify() }
                }) else box.addView(Button(this).apply {
                    text = "확인 취소"; isAllCaps = false; alpha = 0.8f
                    setOnClickListener { verify = 0; VERIFY_REQ.delete(); render() }
                })
                if (verify == 2) box.addView(Button(this).apply {
                    text = "게임이 안 켜질 때 안내 보기"; isAllCaps = false; alpha = 0.85f
                    setOnClickListener {
                        startActivity(Intent(this@SetupActivity, GuideActivity::class.java).putExtra(GuideActivity.EXTRA_REASON, "waiting"))
                    }
                })
            }
        }) {
            ModTools.copyLaunchOption(this)
            ModTools.openDroidDeck(this)
        },
    )

    private fun steamDone() = Prefs.steamOptDone || (Perms.files(this) && ModInstallService.LOG.exists())

    /** 확인 요청 파일을 두고 셀레스트를 켠다. 훅이 돌면 verify.ok를 남기고 게임을 켜지 않고 끝낸다 */
    private fun startVerify() {
        if (!Perms.files(this)) { toast("모든 파일 접근 권한이 먼저 필요해요"); return }
        if (!ModInstallService.writeHook(this)) { toast("hook.sh 쓰기 실패"); return }
        try {
            VERIFY_OK.delete()
            VERIFY_REQ.createNewFile()
        } catch (t: Throwable) { toast("확인 파일 만들기 실패: $t"); return }
        verify = 1; verifyStart = System.currentTimeMillis()
        render()
        h.removeCallbacks(poll); h.postDelayed(poll, 1000)
        // 컨트롤러는 켜지 않고 게임만 실행
        if (!Launcher.openGame(this)) { verify = 2; VERIFY_REQ.delete(); render() }
    }

    private fun verifyPassed() {
        verify = 0
        VERIFY_OK.delete(); VERIFY_REQ.delete()
        Prefs.steamOptDone = true
        // 확인 화면으로 돌아온다 (다른 앱 위에 표시 권한이 있으면 바로 앞으로 옴)
        try {
            startActivity(Intent(this, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        } catch (_: Throwable) {}
        Toast.makeText(applicationContext, "✓ 실행 옵션이 확인됐어요! 셀레스트는 자동으로 껐어요", Toast.LENGTH_LONG).show()
        render()
    }

    // ── 화면 그리기 ──────────────────────────────────────────────
    private fun render() {
        if (!::root.isInitialized) return
        root.removeAllViews()
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(24)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        text(body, "셀레스트 매니저 준비하기", 24f, bold = true)
        text(body, "${page + 1} / 2", 13f, alpha = 0.6f)

        val allDone: Boolean
        if (page == 0) {
            text(body, "공통 권한", 20f, bold = true, top = 14)
            text(body, "컨트롤러와 모드 설치 둘 다 필요한 권한이에요. 순서대로 눌러 주세요.", 14f, alpha = 0.8f)
            val steps = commonSteps()
            renderSteps(body, steps, "")
            allDone = steps.all { it.done() }
        } else {
            val c = controllerSteps()
            val m = modSteps()
            text(body, "A. 화면 컨트롤러", 20f, bold = true, top = 14)
            text(body, "게임 위에 터치 버튼을 띄워요.", 14f, alpha = 0.8f)
            renderSteps(body, c, "A")
            text(body, "B. 모드 자동 설치", 20f, bold = true, top = 22)
            text(body, "GameBanana에서 공유하면 모드를 받아 게임에 넣어 줘요.", 14f, alpha = 0.8f)
            renderSteps(body, m, "B")
            text(body, "하나만 쓸 거면 그쪽만 해도 돼요. 나중에 앱 화면에서도 다시 할 수 있어요.", 12f, alpha = 0.6f, top = 12)
            allDone = (c + m).all { it.done() }
        }

        // 하단 버튼
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(6), dp(12), dp(10))
            setBackgroundColor(Color.argb(40, 255, 255, 255))
        }
        if (page > 0) bar.addView(Button(this).apply {
            text = "이전"; isAllCaps = false; setOnClickListener { page = 0; render() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val nextLabel = when {
            page == 0 && allDone -> "다음"
            page == 0 -> "건너뛰고 다음"
            allDone -> "시작하기"
            else -> "나중에 하고 시작하기"
        }
        bar.addView(Button(this).apply {
            text = nextLabel; isAllCaps = false; textSize = 16f
            setOnClickListener { if (page == 0) { page = 1; render() } else finishSetup() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))
        root.addView(bar)
    }

    private fun renderSteps(parent: LinearLayout, steps: List<Step>, prefix: String) {
        val current = steps.indexOfFirst { !it.done() }
        steps.forEachIndexed { i, s ->
            val done = s.done()
            val isCurrent = i == current
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.argb(if (isCurrent) 45 else 22, 255, 255, 255))
                    if (isCurrent) setStroke(dp(2), YELLOW)
                }
                alpha = if (done || isCurrent) 1f else 0.6f
            }
            // 번호 동그라미 (완료면 ✓)
            card.addView(TextView(this).apply {
                text = if (done) "✓" else "$prefix${i + 1}"
                textSize = if (prefix.isEmpty()) 18f else 15f; setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
                setTextColor(if (done) Color.BLACK else Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (done) GREEN else if (isCurrent) Color.rgb(90, 80, 20) else Color.rgb(70, 70, 75))
                }
            }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(12) })

            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
                text = s.title; textSize = 17f; setTypeface(typeface, Typeface.BOLD)
            })
            col.addView(TextView(this).apply { text = s.desc; textSize = 13f; alpha = 0.8f; setPadding(0, dp(2), 0, 0) })
            s.extra(col)
            if (done) {
                col.addView(TextView(this).apply { text = "완료"; textSize = 13f; setTextColor(GREEN); setPadding(0, dp(4), 0, 0) })
            } else {
                col.addView(Button(this).apply {
                    text = "${s.action} →"; isAllCaps = false; textSize = 15f
                    setOnClickListener { s.run() }
                })
            }
            card.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            parent.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            })
        }
    }

    private fun finishSetup() {
        Prefs.setupDone = true
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    // ── Shizuku 앱 ──────────────────────────────────────────────
    private fun shizukuInstalled(): Boolean = try {
        packageManager.getPackageInfo(SHIZUKU_PKG, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false } catch (_: Throwable) { Perms.shizukuRunning() }

    private fun openShizuku() {
        val i = packageManager.getLaunchIntentForPackage(SHIZUKU_PKG)
        if (i == null) { toast("Shizuku 앱이 없어요. 먼저 설치해 주세요"); return }
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openStore() {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$SHIZUKU_PKG"))) }
        catch (_: Throwable) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$SHIZUKU_PKG"))) }
            catch (t: Throwable) { toast("스토어를 못 열었어요: $t") }
        }
    }

    // ── UI 조각 ─────────────────────────────────────────────────
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(p: LinearLayout, t: String, size: Float, bold: Boolean = false, alpha: Float = 1f, top: Int = 0) =
        TextView(this).apply {
            text = t; textSize = size; this.alpha = alpha; setPadding(0, dp(top), 0, dp(2))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }.also { p.addView(it) }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
        private const val VERIFY_TIMEOUT = 3 * 60_000L
        private val VERIFY_REQ get() = java.io.File(ModInstallService.DIR, "verify.request")
        private val VERIFY_OK get() = java.io.File(ModInstallService.DIR, "verify.ok")
        private val YELLOW = Color.rgb(255, 204, 0)
        private val GREEN = Color.rgb(120, 220, 140)

        /** 처음 실행이면 설정 도우미를 연다. 열었으면 true */
        fun openIfFirstRun(a: Activity): Boolean {
            if (Prefs.setupDone) return false
            a.startActivity(Intent(a, SetupActivity::class.java))
            return true
        }
    }
}
