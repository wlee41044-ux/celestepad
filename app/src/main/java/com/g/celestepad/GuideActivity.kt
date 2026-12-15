package com.g.celestepad

import android.app.Activity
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
 * reason: "waiting" / "timeout" / "error" (+ msg)
 */
class GuideActivity : Activity() {
    private lateinit var root: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(40)) }
        setContentView(ScrollView(this).apply { addView(root) })

        when (intent.getStringExtra(EXTRA_REASON)) {
            "error" -> buildError(intent.getStringExtra(EXTRA_MSG).orEmpty())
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
    }

    // ── 설치 오류 ────────────────────────────────────────────────
    private fun buildError(msg: String) {
        title("설치 중 문제가 생겼어요")
        TextView(this).apply {
            text = msg.ifBlank { "(내용 없음)" }; textSize = 16f; setTextColor(Color.rgb(255, 140, 120))
            setTextIsSelectable(true); setPadding(0, dp(8), 0, dp(16))
        }.also { root.addView(it) }
        bigButton("설치 기록 보기") { ModTools.showLog(this) }
        bigButton("셀레스트 다시 실행") { relaunch() }
        text("기록 화면을 캡처해서 물어보면 해결하기 쉬워요.", 13f, 0.65f)
    }

    // ── 동작 ────────────────────────────────────────────────────
    private fun openDroidDeck() {
        val pkg = try {
            packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Prefs.launchUri)), 0)
                ?.activityInfo?.packageName?.takeIf { it != "android" }
        } catch (_: Throwable) { null }
        val launch = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (launch == null) { toast("DroidDeck 앱을 못 찾았어요"); return }
        try { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (t: Throwable) { toast("DroidDeck 열기 실패: $t") }
    }

    private fun relaunch() {
        if (ModInstallService.hasAllFiles(this)) try { ModInstallService.STATUS.delete() } catch (_: Throwable) {}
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
        private val YELLOW = Color.rgb(255, 204, 0)
    }
}
