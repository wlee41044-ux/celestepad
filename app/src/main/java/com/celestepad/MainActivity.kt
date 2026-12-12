package com.celestepad

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku

class MainActivity : Activity() {

    companion object {
        private const val SHIZUKU_REQUEST = 100
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var statusText: TextView
    private lateinit var toggleButton: Button
    private val keyButtons = HashMap<Action, Button>()
    private lateinit var preview: PadView

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refresh() } }
    private val binderReceivedListener =
        Shizuku.OnBinderReceivedListener { runOnUiThread { refresh() } }
    private val binderDeadListener =
        Shizuku.OnBinderDeadListener { runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs.of(this)
        setContentView(buildUi())

        Shizuku.addRequestPermissionResultListener(permissionListener)
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ---------- 화면 구성 ----------

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(32))
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Shizuku로 키 입력을 넣는 플로팅 게임 컨트롤러"
            setPadding(0, dp(4), 0, dp(12))
        })

        statusText = TextView(this).apply {
            textSize = 15f
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(statusText)

        root.addView(button("Shizuku 권한 요청") { requestShizuku() })
        root.addView(button("다른 앱 위에 표시 권한 열기") { openOverlaySettings() })
        toggleButton = button("컨트롤러 시작") { toggleController() }
        root.addView(toggleButton)

        // 신호 모드
        root.addView(header("신호 모드"))
        val gamepad = Prefs.isGamepad(prefs)
        val keyboardRb = RadioButton(this).apply {
            id = View.generateViewId()
            text = "키보드"
        }
        val gamepadRb = RadioButton(this).apply {
            id = View.generateViewId()
            text = "게임패드"
        }
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(keyboardRb)
            addView(gamepadRb)
            check(if (gamepad) gamepadRb.id else keyboardRb.id)
            setOnCheckedChangeListener { _, checkedId ->
                Prefs.setGamepad(prefs, checkedId == gamepadRb.id)
                refreshKeys()
            }
        }
        root.addView(group)

        // 키 설정
        root.addView(header("키 바꾸기"))
        for (a in Action.values()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(this).apply {
                text = a.label
                textSize = 16f
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val b = Button(this).apply {
                isAllCaps = false
                setOnClickListener { pickKey(a) }
            }
            keyButtons[a] = b
            row.addView(b, LinearLayout.LayoutParams(dp(160), LinearLayout.LayoutParams.WRAP_CONTENT))
            root.addView(row)
        }
        root.addView(button("현재 모드 키를 기본값으로") {
            Prefs.resetKeys(prefs, Prefs.isGamepad(prefs))
            refreshKeys()
        })
        refreshKeys()

        // 크기
        root.addView(header("크기"))
        root.addView(seek(50, 200, Prefs.size(prefs)) { v ->
            prefs.edit().putInt(Prefs.SIZE, v).apply()
        })

        // 대각선
        root.addView(header("대각선 범위"))
        root.addView(TextView(this).apply {
            text = "대각선 칸의 폭입니다. 넓히면 대각선이 잘 들어가고, 좁히면 위·아래·좌·우가 잘 들어갑니다. (기본 45°)"
        })
        root.addView(seek(10, 80, Prefs.diagWidth(prefs), "°") { v ->
            prefs.edit().putInt(Prefs.DIAG_WIDTH, v).apply()
            preview.diagWidth = v.toFloat()
        })
        root.addView(header("대각선 각도"))
        root.addView(TextView(this).apply {
            text = "가로축 기준 대각선 칸의 중심 각도입니다. 작게 하면 대각선이 가로 쪽으로, 크게 하면 세로 쪽으로 기웁니다. (기본 45°)"
        })
        root.addView(seek(20, 70, Prefs.diagAngle(prefs), "°") { v ->
            prefs.edit().putInt(Prefs.DIAG_ANGLE, v).apply()
            preview.diagAngle = v.toFloat()
        })
        root.addView(TextView(this).apply {
            text = "미리보기 (눌러서 확인해 보세요)"
            setPadding(0, dp(8), 0, dp(4))
        })
        preview = PadView(this).apply {
            diagWidth = Prefs.diagWidth(prefs).toFloat()
            diagAngle = Prefs.diagAngle(prefs).toFloat()
        }
        root.addView(preview, LinearLayout.LayoutParams(dp(180), dp(180)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        root.addView(button("대각선 설정 기본값으로") {
            prefs.edit().remove(Prefs.DIAG_WIDTH).remove(Prefs.DIAG_ANGLE).apply()
            recreate()
        })

        // 불투명도
        root.addView(header("불투명도"))
        root.addView(seek(10, 100, Prefs.opacity(prefs)) { v ->
            prefs.edit().putInt(Prefs.OPACITY, v).apply()
        })

        // 진동
        root.addView(header("진동"))
        @Suppress("UseSwitchCompatOrMaterialCode")
        val sw = Switch(this).apply {
            text = "버튼을 누를 때 진동"
            isChecked = Prefs.vibrate(prefs)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(Prefs.VIBRATE, checked).apply()
            }
        }
        root.addView(sw)

        root.addView(header("표시할 버튼"))
        root.addView(TextView(this).apply {
            text = "확인/뒤로/저널은 타이틀·파일 선택·챕터 선택·일시정지 메뉴에서 쓰는 버튼입니다. 필요 없는 버튼은 꺼 두세요."
        })
        for (a in Prefs.BUTTON_ACTIONS) {
            root.addView(android.widget.CheckBox(this).apply {
                text = a.label
                isChecked = Prefs.buttonVisible(prefs, a)
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean(Prefs.visibleKey(a), checked).apply()
                }
            })
        }

        root.addView(header("위치"))
        root.addView(button("버튼 위치 초기화") {
            val e = prefs.edit()
            for (k in Prefs.POSITION_KEYS) e.remove(k)
            e.apply()
            toast("위치를 초기화했습니다")
        })

        root.addView(header("사용법"))
        root.addView(TextView(this).apply {
            text = "1. Shizuku 앱을 실행하고 권한을 허용하세요.\n" +
                "2. 다른 앱 위에 표시 권한을 허용하세요.\n" +
                "3. 컨트롤러를 시작한 뒤 게임으로 돌아가세요.\n\n" +
                "• 왼쪽 패드: 8방향(기본 45°씩, 대각선 범위·각도 조절 가능). 손가락을 미끄러뜨려 방향을 바꿉니다.\n" +
                "• 오른쪽: 점프/대시/잡기/일시정지. 미끄러뜨려 버튼을 바꿀 수 있습니다.\n" +
                "• 오른쪽 위: 확인/뒤로/저널 (메뉴용). 대화는 대시 키(X)와 같습니다.\n" +
                "• 메뉴 이동은 왼쪽 패드, 선택은 확인(또는 점프), 취소는 뒤로(또는 대시)로 합니다.\n" +
                "• 화면 위 ⚙: 누르면 위치 편집(패드와 버튼을 하나씩 끌어서 이동, ✓로 저장), 길게 누르면 숨기기/보이기."
            setPadding(0, dp(4), 0, 0)
        })

        return ScrollView(this).apply { addView(root) }
    }

    private fun header(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(6))
    }

    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun seek(
        min: Int,
        maxValue: Int,
        value: Int,
        unit: String = "%",
        onChange: (Int) -> Unit,
    ): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val label = TextView(this).apply {
            text = "$value$unit"
            minWidth = dp(56)
        }
        val bar = SeekBar(this).apply {
            this.min = min
            max = maxValue
            progress = value
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    label.text = "$progress$unit"
                    if (fromUser) onChange(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        box.addView(bar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(label)
        return box
    }

    private fun refreshKeys() {
        val gamepad = Prefs.isGamepad(prefs)
        for ((a, b) in keyButtons) b.text = Prefs.keyName(Prefs.key(prefs, a, gamepad))
    }

    private fun pickKey(action: Action) {
        val gamepad = Prefs.isGamepad(prefs)
        val codes = Prefs.KEY_CHOICES
        val names = codes.map { Prefs.keyName(it) }.toTypedArray()
        val current = codes.indexOf(Prefs.key(prefs, action, gamepad))
        AlertDialog.Builder(this)
            .setTitle("${action.label} 키 선택")
            .setSingleChoiceItems(names, current) { d, which ->
                prefs.edit().putInt(Prefs.keyPref(action, gamepad), codes[which]).apply()
                refreshKeys()
                d.dismiss()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ---------- 권한 / 실행 ----------

    private fun shizukuState(): String = try {
        when {
            !Shizuku.pingBinder() -> "실행 안 됨"
            Shizuku.isPreV11() -> "버전이 너무 낮음"
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> "준비됨 ✓"
            else -> "권한 필요"
        }
    } catch (t: Throwable) {
        "오류"
    }

    private fun refresh() {
        if (!::statusText.isInitialized) return
        val overlay = if (Settings.canDrawOverlays(this)) "허용됨 ✓" else "권한 필요"
        val running = if (OverlayService.running) "실행 중" else "꺼짐"
        val err = KeyInjector.lastError
        statusText.text = "Shizuku: ${shizukuState()}\n" +
            "다른 앱 위에 표시: $overlay\n" +
            "컨트롤러: $running" +
            (if (err != null) "\n최근 오류: $err" else "")
        toggleButton.text = if (OverlayService.running) "컨트롤러 중지" else "컨트롤러 시작"
    }

    private fun requestShizuku() {
        try {
            when {
                !Shizuku.pingBinder() -> toast("Shizuku 앱을 먼저 실행해 주세요")
                Shizuku.isPreV11() -> toast("Shizuku 버전이 너무 낮습니다")
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED ->
                    toast("이미 권한이 허용되어 있습니다")
                Shizuku.shouldShowRequestPermissionRationale() ->
                    toast("Shizuku 앱에서 직접 권한을 허용해 주세요")
                else -> Shizuku.requestPermission(SHIZUKU_REQUEST)
            }
        } catch (t: Throwable) {
            toast("Shizuku 오류: $t")
        }
        refresh()
    }

    private fun openOverlaySettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        } catch (t: Throwable) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    private fun toggleController() {
        if (OverlayService.running) {
            OverlayService.stop(this)
        } else {
            if (!Settings.canDrawOverlays(this)) {
                toast("다른 앱 위에 표시 권한을 먼저 허용해 주세요")
                openOverlaySettings()
                return
            }
            if (!KeyInjector.hasPermission()) {
                toast("Shizuku 권한이 없으면 키 입력이 동작하지 않습니다")
            }
            OverlayService.start(this)
        }
        statusText.postDelayed({ refresh() }, 300)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
