package com.g.celestepad

import android.Manifest
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.widget.FrameLayout
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var notice: TextView
    private lateinit var permCard: LinearLayout
    private lateinit var permOk: TextView
    private lateinit var lastRunBox: LinearLayout
    private val permRows = HashMap<Perms.P, View>()
    private val gated = ArrayList<Gated>()
    private lateinit var toggleBtn: Button
    private lateinit var gamepadCb: CheckBox
    private lateinit var modStatus: TextView
    private val spinners = HashMap<String, Spinner>()

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refresh() } }
    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { refresh() } }
    private val deadListener = Shizuku.OnBinderDeadListener { runOnUiThread { refresh() } }

    /** 권한이 없으면 막아 두는 버튼·체크박스. 막힌 동안 누르면 감싼 Gate가 클릭을 받는다 */
    private class Gate(c: Context) : FrameLayout(c) {
        var blocked = false
        override fun onInterceptTouchEvent(ev: MotionEvent?) = blocked
    }
    private class Gated(val gate: Gate, val view: TextView, val label: () -> String, val needs: List<Perms.P>)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        // 처음 설치했으면 기능 화면 대신 설정 도우미부터
        if (SetupActivity.openIfFirstRun(this)) { finish(); return }
        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        buildUi()
        showNotice(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        showNotice(intent)
    }

    override fun onResume() {
        super.onResume()
        if (Perms.files(this)) ModInstallService.ensureHook(this)
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun showNotice(i: Intent?) {
        val msg = i?.getStringExtra(EXTRA_NOTICE)
        if (msg.isNullOrBlank()) return
        notice.text = "⚠ $msg"
        notice.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(permListener)
            Shizuku.removeBinderReceivedListener(binderListener)
            Shizuku.removeBinderDeadListener(deadListener)
        } catch (_: Throwable) {}
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun header(t: String) = TextView(this).apply {
        text = t; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(18), 0, dp(6))
    }.also { root.addView(it) }

    private fun note(t: String) = TextView(this).apply { text = t; textSize = 13f; alpha = 0.75f }.also { root.addView(it) }

    private fun button(t: String, parent: LinearLayout = root, onClick: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; setOnClickListener { onClick() }
    }.also { parent.addView(it) }

    /** 권한이 필요한 버튼·체크박스를 Gate로 감싸서 넣는다 */
    private fun <T : TextView> gate(v: T, needs: List<Perms.P>, parent: LinearLayout = root, weight: Float = 0f, label: () -> String = { v.text.toString() }): T {
        val g = Gate(this)
        g.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        g.setOnClickListener {
            val miss = Perms.missing(this, needs)
            if (miss.isNotEmpty()) {
                toast("${miss.first().label} 권한이 필요해요")
                Perms.request(this, miss.first())
            }
        }
        if (weight > 0f) parent.addView(g, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight))
        else parent.addView(g)
        gated.add(Gated(g, v, label, needs))
        return v
    }

    private fun gatedButton(t: String, needs: List<Perms.P>, parent: LinearLayout = root, label: () -> String = { t }, onClick: () -> Unit) =
        gate(Button(this).apply { text = t; isAllCaps = false; setOnClickListener { onClick() } }, needs, parent,
            if (parent === root) 0f else 1f, label)

    private fun buildPermCard() {
        notice = TextView(this).apply {
            textSize = 15f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.BLACK); visibility = View.GONE
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply { setColor(Color.rgb(255, 204, 0)); cornerRadius = dp(10).toFloat() }
        }
        root.addView(notice, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        permCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.argb(30, 255, 255, 255)); cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.argb(90, 255, 204, 0))
            }
        }
        root.addView(permCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        permCard.addView(TextView(this).apply { text = "권한"; textSize = 17f; setTypeface(typeface, Typeface.BOLD) })
        for (p in Perms.P.values()) {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(2)) }
            box.addView(Button(this).apply {
                text = p.button; isAllCaps = false; tag = p
                setOnClickListener { Perms.request(this@MainActivity, p) }
            })
            box.addView(TextView(this).apply { text = "이게 없으면 안 되는 것: ${p.needs}"; textSize = 12f; alpha = 0.7f })
            permCard.addView(box)
            permRows[p] = box
        }
        permOk = TextView(this).apply {
            text = "✓ 모든 권한 준비됨"; textSize = 14f; setTextColor(Color.rgb(120, 220, 140)); setPadding(0, dp(8), 0, dp(4))
        }.also { root.addView(it) }
    }

    private fun buildUi() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(32)) }
        setContentView(ScrollView(this).apply { addView(root) })

        TextView(this).apply { text = "셀레스트 매니저"; textSize = 24f; setTypeface(typeface, Typeface.BOLD) }.also { root.addView(it) }
        buildPermCard()
        // 지난 게임 실행에서 찾은 문제 (메모리 부족 / 충돌 / 의존 모드 없음)
        lastRunBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)); visibility = View.GONE
            background = GradientDrawable().apply { setColor(Color.argb(60, 255, 120, 100)); cornerRadius = dp(10).toFloat() }
        }
        root.addView(lastRunBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        val helpRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { root.addView(it) }
        button("문제 해결", helpRow) { ModTools.openTroubleIndex(this) }
        button("설정 도우미 다시 보기", helpRow) { startActivity(Intent(this, SetupActivity::class.java)) }

        header("컨트롤러")
        toggleBtn = gatedButton("컨트롤러 켜기", Perms.CONTROLLER,
            label = { if (OverlayService.running) "컨트롤러 끄기" else "컨트롤러 켜기" }) { toggle() }
        gate(CheckBox(this).apply {
            text = "컨트롤러를 켜면 셀레스트도 자동 실행"; isChecked = Prefs.autoLaunch
            setOnCheckedChangeListener { _, c -> Prefs.autoLaunch = c }
        }, Perms.CONTROLLER)
        gatedButton("버튼 배치 편집", Perms.CONTROLLER) { startActivity(Intent(this, EditorActivity::class.java)) }
        note("게임 중에는 화면 위쪽 가운데 ⚙를 누르면 게임 위에서 바로 편집할 수 있어요.")

        header("모드 자동 설치")
        modStatus = TextView(this).apply { setPadding(0, 0, 0, dp(4)) }.also { root.addView(it) }
        val files = listOf(Perms.P.FILES)
        gatedButton("설치된 모드 관리", files) { startActivity(Intent(this, ModsActivity::class.java)) }
        button("스팀 실행 옵션 복사") { ModTools.copyLaunchOption(this) }
        gatedButton("Everest 설치·업데이트 예약", files) { requestEverest() }
        val modRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { root.addView(it) }
        gatedButton("훅 파일 다시 쓰기", files, modRow) {
            toast(if (ModInstallService.writeHook(this)) "hook.sh를 다시 썼어요" else "hook.sh 쓰기 실패")
            refresh()
        }
        gatedButton("설치 기록 보기", files, modRow) { ModTools.showLog(this) }
        note("GameBanana 모드 페이지에서 공유 → 셀레스트 매니저, 또는 1-click install 버튼을 누르면 받아서 게임 실행까지 자동으로 해요. 처음 한 번만 위 실행 옵션을 스팀에 넣어 주세요.")

        header("홈 화면 \"셀레스트\" 아이콘")
        note("앱 목록에 생긴 '셀레스트' 아이콘을 누르면 컨트롤러를 켜고 아래 링크로 게임을 바로 실행해요. 홈 화면에 끌어다 두세요.")
        val uriEdit = EditText(this).apply { setText(Prefs.launchUri); hint = "droiddeck://game/504230"; textSize = 14f }
            .also { root.addView(it) }
        val launchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { root.addView(it) }
        button("링크 저장", launchRow) { Prefs.launchUri = uriEdit.text.toString(); toast("저장했어요") }
        button("지금 실행해 보기", launchRow) {
            Prefs.launchUri = uriEdit.text.toString()
            startActivity(Intent(this, LaunchActivity::class.java))
        }
        gate(CheckBox(this).apply {
            text = "실행할 때 컨트롤러도 같이 켜기"; isChecked = Prefs.launchWithPad
            setOnCheckedChangeListener { _, c -> Prefs.launchWithPad = c }
        }, Perms.CONTROLLER)

        header("동작 키 설정")
        note("버튼은 '점프', '대시' 같은 동작으로 만들어져 있어서, 여기서 키를 바꾸면 모든 버튼이 따라가요.")
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { root.addView(it) }
        button("키보드 기본 (C/X/Z)", presetRow) { Prefs.applyKeyPreset(false); loadKeys(); reload() }
        button("게임패드 기본 (A/X/RT)", presetRow) { Prefs.applyKeyPreset(true); loadKeys(); reload() }
        gamepadCb = CheckBox(this).apply {
            text = "게임패드 신호로 보내기 (키보드가 안 먹힐 때)"
            setOnCheckedChangeListener { _, c -> if (c != Prefs.gamepad) { Prefs.gamepad = c; reload() } }
        }.also { root.addView(it) }

        val labels = Prefs.KEY_OPTIONS.map { it.first }
        for (a in Actions.LIST) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(TextView(this).apply { text = Actions.LABEL[a]; textSize = 15f },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val sp = Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, labels).also {
                    it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
            }
            row.addView(sp, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f))
            root.addView(row)
            spinners[a] = sp
        }
        loadKeys()
        for ((a, sp) in spinners) {
            sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    val code = Prefs.KEY_OPTIONS[pos].second
                    if (code != Prefs.actionKey(a)) { Prefs.setActionKey(a, code); reload() }
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }

        header("전체 설정")
        seek("불투명도", 15, 100, Prefs.opacity, "%") { Prefs.opacity = it }
        check("누를 때 진동", Prefs.haptic) { Prefs.haptic = it }
        check("버튼에 키 이름 작게 표시", Prefs.showKeys) { Prefs.showKeys = it }
        check("버튼 사이 손가락 미끄러뜨리기 (같은 묶음 안)", Prefs.slide) { Prefs.slide = it }
        check("크기 제한 해제 (버튼 크기를 숫자로 자유롭게 입력)", Prefs.unlimitedSize) { Prefs.unlimitedSize = it }
        seek("키 최소 입력 시간 (연타가 씹히면 올리기)", 0, 100, Prefs.minPressMs, "ms") { Prefs.minPressMs = it }
        seek("키 잠금 후 입력까지 (중립 점프가 방향 섞이면 올리기)", 0, 100, Prefs.lockLeadMs, "ms") { Prefs.lockLeadMs = it }

        header("사용법")
        TextView(this).apply {
            textSize = 14f
            text = """
                1. 맨 위 '권한' 카드에 보이는 권한을 모두 허용 (Shizuku는 먼저 켜 두기)
                2. '컨트롤러 켜기' 후 드로이드덱에서 셀레스트 실행 (드로이드덱 터치 컨트롤은 끄기)
                3. 화면 위 ⚙: 누르면 배치 편집, 길게 누르면 숨기기·끄기 메뉴 (숨긴 동안 ◎ 누르면 다시 표시)
                4. 편집 화면: 끌어서 이동, 두 손가락으로 크기, 한 번 탭하면 세부 설정 (꾹 누르거나 끌면 안 뜸)
                5. ＋ 추가에서 동작 버튼, 키보드 키, 콤보(월바운스 등)를 고를 수 있어요
                6. 콤보 버튼은 누를 때마다 다음 단계로 넘어가요 (월바운스: 위대시 → 점프)
                7. 키가 안 먹히면 '게임패드 기본'으로 바꿔 보기
                8. 모드: GameBanana에서 공유 → 셀레스트 매니저 (처음 한 번 '모드 자동 설치'의 실행 옵션을 스팀에 넣기)
            """.trimIndent()
        }.also { root.addView(it) }
    }

    private fun seek(label: String, min: Int, max: Int, value: Int, unit: String, save: (Int) -> Unit) {
        val tv = TextView(this).apply { text = "$label: $value$unit" }.also { root.addView(it) }
        SeekBar(this).apply {
            this.max = max - min; progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { tv.text = "$label: ${p + min}$unit"; save(p + min) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { reload() }
            })
        }.also { root.addView(it) }
    }

    private fun check(label: String, value: Boolean, save: (Boolean) -> Unit) = CheckBox(this).apply {
        text = label; isChecked = value
        setOnCheckedChangeListener { _, c -> save(c); reload() }
    }.also { root.addView(it) }

    private fun loadKeys() {
        for ((a, sp) in spinners) {
            val i = Prefs.KEY_OPTIONS.indexOfFirst { it.second == Prefs.actionKey(a) }
            if (i >= 0) sp.setSelection(i)
        }
        gamepadCb.isChecked = Prefs.gamepad
    }

    private fun reload() {
        if (OverlayService.running)
            startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_RELOAD))
    }

    private fun requestEverest() = ModTools.requestEverest(this)

    private fun showLastRun(codes: List<String>) {
        lastRunBox.removeAllViews()
        lastRunBox.visibility = if (codes.isEmpty()) View.GONE else View.VISIBLE
        if (codes.isEmpty()) return
        lastRunBox.addView(TextView(this).apply {
            text = "⚠ 지난번 게임에서 문제가 있었어요"; textSize = 15f; setTypeface(typeface, Typeface.BOLD)
        })
        for (c in codes) {
            val t = Troubles.forLastRun(c) ?: continue
            lastRunBox.addView(Button(this).apply {
                text = "${Troubles.lastRunLabel(c)} → 해결 방법"; isAllCaps = false
                setOnClickListener { ModTools.openTopic(this@MainActivity, t.id) }
            })
        }
        lastRunBox.addView(Button(this).apply {
            text = "확인했어요 (닫기)"; isAllCaps = false; alpha = 0.8f
            setOnClickListener { ModTools.clearLastRun(); refresh() }
        })
    }

    private fun toggle() {
        if (OverlayService.running) {
            stopService(Intent(this, OverlayService::class.java))
        } else {
            if (!Perms.overlay(this)) { toast("'다른 앱 위에 표시' 권한이 필요해요"); return }
            if (!Injector.ready()) { toast("Shizuku 권한이 필요해요"); return }
            startForegroundService(Intent(this, OverlayService::class.java).putExtra(OverlayService.EXTRA_LAUNCH, Prefs.autoLaunch))
        }
        root.postDelayed({ refresh() }, 400)
    }

    /** 권한을 다시 검사해서 권한 카드와 막힌 버튼들을 바로 갱신 */
    private fun refresh() {
        if (!::permCard.isInitialized) return
        val missing = Perms.P.values().filter { !Perms.has(this, it) }
        for ((p, v) in permRows) v.visibility = if (p in missing) View.VISIBLE else View.GONE
        (permRows[Perms.P.SHIZUKU]?.let { (it as LinearLayout).getChildAt(0) as Button })?.text =
            if (Perms.shizukuRunning()) Perms.P.SHIZUKU.button else "${Perms.P.SHIZUKU.button} (Shizuku 앱이 꺼져 있어요)"
        permCard.visibility = if (missing.isEmpty()) View.GONE else View.VISIBLE
        permOk.visibility = if (missing.isEmpty()) View.VISIBLE else View.GONE
        if (Perms.files(this) && notice.visibility == View.VISIBLE && notice.text.contains("모든 파일")) notice.visibility = View.GONE

        for (g in gated) {
            // 켜져 있는 컨트롤러를 끄는 건 권한과 상관없이 허용
            val miss = if (g.view === toggleBtn && OverlayService.running) emptyList() else Perms.missing(this, g.needs)
            val ok = miss.isEmpty()
            g.view.isEnabled = ok
            g.view.alpha = if (ok) 1f else 0.4f
            g.gate.blocked = !ok
            g.view.text = if (ok) g.label() else "${g.label()} (${miss.joinToString(", ") { it.label }} 권한 필요)"
        }

        val files = Perms.files(this)
        showLastRun(if (files) ModTools.readLastRun() else emptyList())
        val pending = if (files) "${ModInstallService.pendingCount()}개" else "-"
        modStatus.text = if (files) "대기 중인 모드: $pending" else "모든 파일 접근 권한이 있어야 모드 기능을 쓸 수 있어요"
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        const val EXTRA_NOTICE = "notice"
    }
}
