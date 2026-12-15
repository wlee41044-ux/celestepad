package com.g.celestepad

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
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
    private lateinit var status: TextView
    private lateinit var toggleBtn: Button
    private lateinit var gamepadCb: CheckBox
    private lateinit var modStatus: TextView
    private val spinners = HashMap<String, Spinner>()

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refresh() } }
    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { refresh() } }
    private val deadListener = Shizuku.OnBinderDeadListener { runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        buildUi()
    }

    override fun onResume() { super.onResume(); refresh() }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(deadListener)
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

    private fun buildUi() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(32)) }
        setContentView(ScrollView(this).apply { addView(root) })

        TextView(this).apply { text = "셀레스트 패드"; textSize = 24f; setTypeface(typeface, Typeface.BOLD) }.also { root.addView(it) }
        status = TextView(this).apply { setPadding(0, dp(8), 0, dp(8)) }.also { root.addView(it) }

        button("Shizuku 권한 요청") { requestShizuku() }
        button("다른 앱 위에 표시 권한 열기") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        toggleBtn = button("컨트롤러 켜기") { toggle() }
        CheckBox(this).apply {
            text = "컨트롤러를 켜면 셀레스트도 자동 실행"; isChecked = Prefs.autoLaunch
            setOnCheckedChangeListener { _, c -> Prefs.autoLaunch = c }
        }.also { root.addView(it) }
        button("버튼 배치 편집") { startActivity(Intent(this, EditorActivity::class.java)) }
        note("게임 중에는 화면 위쪽 가운데 ⚙를 누르면 게임 위에서 바로 편집할 수 있어요.")

        header("모드 자동 설치")
        modStatus = TextView(this).apply { setPadding(0, 0, 0, dp(4)) }.also { root.addView(it) }
        button("모든 파일 접근 권한 열기") { openAllFilesAccess() }
        button("스팀 실행 옵션 복사") {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("셀레스트 실행 옵션", ModInstallService.LAUNCH_OPTION))
            toast("스팀 → 셀레스트 → 속성 → 실행 옵션에 붙여 넣으세요")
        }
        button("Everest 설치·업데이트 예약") { requestEverest() }
        val modRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { root.addView(it) }
        button("훅 파일 다시 쓰기", modRow) {
            if (!ModInstallService.hasAllFiles(this)) { toast("모든 파일 접근 권한이 필요해요"); return@button }
            toast(if (ModInstallService.writeHook(this)) "hook.sh를 다시 썼어요" else "hook.sh 쓰기 실패")
            refresh()
        }
        button("설치 기록 보기", modRow) { showHookLog() }
        note("GameBanana 모드 페이지에서 공유 → 셀레스트 패드, 또는 1-click install 버튼을 누르면 받아서 게임 실행까지 자동으로 해요. 처음 한 번만 위 실행 옵션을 스팀에 넣어 주세요.")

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
        CheckBox(this).apply {
            text = "실행할 때 컨트롤러도 같이 켜기"; isChecked = Prefs.launchWithPad
            setOnCheckedChangeListener { _, c -> Prefs.launchWithPad = c }
        }.also { root.addView(it) }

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

        header("사용법")
        TextView(this).apply {
            textSize = 14f
            text = """
                1. Shizuku를 켜고 위 두 권한을 허용
                2. '컨트롤러 켜기' 후 드로이드덱에서 셀레스트 실행 (드로이드덱 터치 컨트롤은 끄기)
                3. 화면 위 ⚙: 누르면 배치 편집, 길게 누르면 숨기기·끄기 메뉴 (숨긴 동안 ◎ 누르면 다시 표시)
                4. 편집 화면: 끌어서 이동, 두 손가락으로 크기, 한 번 탭하면 세부 설정 (꾹 누르거나 끌면 안 뜸)
                5. ＋ 추가에서 동작 버튼, 키보드 키, 콤보(월바운스 등)를 고를 수 있어요
                6. 콤보 버튼은 누를 때마다 다음 단계로 넘어가요 (월바운스: 위대시 → 점프)
                7. 키가 안 먹히면 '게임패드 기본'으로 바꿔 보기
                8. 모드: GameBanana에서 공유 → 셀레스트 패드 (처음 한 번 '모드 자동 설치'의 실행 옵션을 스팀에 넣기)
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

    private fun openAllFilesAccess() {
        if (Build.VERSION.SDK_INT < 30) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), 3)
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Throwable) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            catch (t: Throwable) { toast("설정 화면을 못 열었어요: $t") }
        }
    }

    private fun requestEverest() {
        if (!ModInstallService.hasAllFiles(this)) { toast("모든 파일 접근 권한이 필요해요"); return }
        if (!ModInstallService.writeHook(this)) { toast("hook.sh 쓰기 실패"); return }
        try {
            ModInstallService.EVEREST_REQUEST.createNewFile()
            ModInstallService.STATUS.delete()
        } catch (t: Throwable) { toast("예약 파일 만들기 실패: $t"); return }
        startForegroundService(Intent(this, ModInstallService::class.java).putExtra(ModInstallService.EXTRA_WATCH, true))
        startActivity(Intent(this, LaunchActivity::class.java))
        toast("게임을 켜면서 Everest를 설치해요 (알림에서 진행 상황 확인)")
    }

    private fun showHookLog() {
        if (!ModInstallService.hasAllFiles(this)) { toast("모든 파일 접근 권한이 필요해요"); return }
        val f = ModInstallService.LOG
        val text = try {
            if (f.exists()) f.readLines().takeLast(80).joinToString("\n").ifBlank { "(비어 있음)" }
            else "아직 기록이 없어요.\n스팀 실행 옵션을 넣고 게임을 한 번 실행하면 생겨요."
        } catch (t: Throwable) { "읽기 실패: $t" }
        val tv = TextView(this).apply {
            this.text = text; textSize = 12f; typeface = Typeface.MONOSPACE
            setTextIsSelectable(true); setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val sv = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this).setTitle("설치 기록 (hook.log)").setView(sv)
            .setPositiveButton("닫기", null).show()
        sv.post { sv.fullScroll(View.FOCUS_DOWN) }
    }

    private fun requestShizuku() {
        try {
            when {
                !Shizuku.pingBinder() -> toast("Shizuku 앱에서 먼저 서비스를 시작해 주세요")
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> toast("이미 허용됨")
                Shizuku.shouldShowRequestPermissionRationale() -> toast("Shizuku 앱의 '권한 관리'에서 직접 허용해 주세요")
                else -> Shizuku.requestPermission(1)
            }
        } catch (t: Throwable) { toast("Shizuku 오류: $t") }
    }

    private fun toggle() {
        if (OverlayService.running) {
            stopService(Intent(this, OverlayService::class.java))
        } else {
            if (!Settings.canDrawOverlays(this)) { toast("'다른 앱 위에 표시' 권한이 필요해요"); return }
            if (!Injector.ready()) { toast("Shizuku 권한이 필요해요"); return }
            startForegroundService(Intent(this, OverlayService::class.java).putExtra(OverlayService.EXTRA_LAUNCH, Prefs.autoLaunch))
        }
        root.postDelayed({ refresh() }, 400)
    }

    private fun refresh() {
        if (!::status.isInitialized) return
        val shizuku = try {
            when {
                !Shizuku.pingBinder() -> "꺼짐 ✗"
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> "준비됨 ✓"
                else -> "권한 필요 ✗"
            }
        } catch (_: Throwable) { "꺼짐 ✗" }
        val overlay = if (Settings.canDrawOverlays(this)) "허용됨 ✓" else "필요 ✗"
        status.text = "Shizuku: $shizuku\n다른 앱 위에 표시: $overlay"
        val files = ModInstallService.hasAllFiles(this)
        val pending = if (files) "${ModInstallService.pendingCount()}개" else "-"
        modStatus.text = "모든 파일 접근: ${if (files) "허용됨 ✓" else "필요 ✗"}\n대기 중인 모드: $pending"
        toggleBtn.text = if (OverlayService.running) "컨트롤러 끄기" else "컨트롤러 켜기"
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
