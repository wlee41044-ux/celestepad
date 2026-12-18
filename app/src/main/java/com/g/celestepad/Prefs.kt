package com.g.celestepad

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent

object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        if (!::sp.isInitialized) sp = c.applicationContext.getSharedPreferences("celestepad", Context.MODE_PRIVATE)
    }

    val KEY_OPTIONS: List<Pair<String, Int>> = buildList {
        add("↑" to KeyEvent.KEYCODE_DPAD_UP)
        add("↓" to KeyEvent.KEYCODE_DPAD_DOWN)
        add("←" to KeyEvent.KEYCODE_DPAD_LEFT)
        add("→" to KeyEvent.KEYCODE_DPAD_RIGHT)
        for (ch in 'A'..'Z') add(ch.toString() to KeyEvent.keyCodeFromString("KEYCODE_$ch"))
        for (n in 0..9) add(n.toString() to KeyEvent.keyCodeFromString("KEYCODE_$n"))
        add("Space" to KeyEvent.KEYCODE_SPACE)
        add("Enter" to KeyEvent.KEYCODE_ENTER)
        add("Esc" to KeyEvent.KEYCODE_ESCAPE)
        add("Tab" to KeyEvent.KEYCODE_TAB)
        add("Shift" to KeyEvent.KEYCODE_SHIFT_LEFT)
        add("Ctrl" to KeyEvent.KEYCODE_CTRL_LEFT)
        add("Alt" to KeyEvent.KEYCODE_ALT_LEFT)
        add("Backspace" to KeyEvent.KEYCODE_DEL)
        add("패드 A" to KeyEvent.KEYCODE_BUTTON_A)
        add("패드 B" to KeyEvent.KEYCODE_BUTTON_B)
        add("패드 X" to KeyEvent.KEYCODE_BUTTON_X)
        add("패드 Y" to KeyEvent.KEYCODE_BUTTON_Y)
        add("패드 LB" to KeyEvent.KEYCODE_BUTTON_L1)
        add("패드 RB" to KeyEvent.KEYCODE_BUTTON_R1)
        add("패드 LT" to KeyEvent.KEYCODE_BUTTON_L2)
        add("패드 RT" to KeyEvent.KEYCODE_BUTTON_R2)
        add("패드 Start" to KeyEvent.KEYCODE_BUTTON_START)
        add("패드 Back" to KeyEvent.KEYCODE_BUTTON_SELECT)
    }

    fun keyName(code: Int): String = KEY_OPTIONS.firstOrNull { it.second == code }?.first ?: "#$code"

    // 액션별 실제 키 (v1과 같은 저장 이름이라 이전 설정이 이어진다)
    fun actionKey(a: String): Int = sp.getInt("k_$a", Actions.KEYBOARD[a] ?: KeyEvent.KEYCODE_UNKNOWN)
    fun setActionKey(a: String, code: Int) = sp.edit().putInt("k_$a", code).apply()

    fun applyKeyPreset(gamepadMode: Boolean) {
        val m = if (gamepadMode) Actions.GAMEPAD else Actions.KEYBOARD
        val e = sp.edit()
        m.forEach { (a, c) -> e.putInt("k_$a", c) }
        e.putBoolean("gamepad", gamepadMode)
        e.apply()
    }

    var gamepad: Boolean
        get() = sp.getBoolean("gamepad", false)
        set(v) { sp.edit().putBoolean("gamepad", v).apply() }
    var opacity: Int
        get() = sp.getInt("opacity", 65)
        set(v) { sp.edit().putInt("opacity", v).apply() }
    var haptic: Boolean
        get() = sp.getBoolean("haptic", true)
        set(v) { sp.edit().putBoolean("haptic", v).apply() }
    var showKeys: Boolean
        get() = sp.getBoolean("showKeys", true)
        set(v) { sp.edit().putBoolean("showKeys", v).apply() }
    var slide: Boolean
        get() = sp.getBoolean("slide", true)
        set(v) { sp.edit().putBoolean("slide", v).apply() }
    // 키를 누른 상태/뗀 상태를 최소 이만큼 유지 (너무 빠른 연타가 게임에서 씹히지 않게)
    // 키 잠금(무시)으로 방향을 뗀 뒤 자기 키를 누르기까지 기다리는 시간. 게임이 방향이 떼진 걸 먼저 보게 (중립 점프)
    var lockLeadMs: Int
        get() = sp.getInt("lockLeadMs", 20)
        set(v) { sp.edit().putInt("lockLeadMs", v).apply() }
    var minPressMs: Int
        get() = sp.getInt("minPressMs", 35)
        set(v) { sp.edit().putInt("minPressMs", v).apply() }
    // 크기 제한 해제: 켜면 버튼 크기를 숫자로 자유롭게 (아주 작게/크게) 정할 수 있다
    var unlimitedSize: Boolean
        get() = sp.getBoolean("unlimitedSize", false)
        set(v) { sp.edit().putBoolean("unlimitedSize", v).apply() }
    val minSize get() = if (unlimitedSize) 4f else 28f
    val maxSize get() = if (unlimitedSize) 2000f else 280f
    var grid: Boolean
        get() = sp.getBoolean("grid", true)
        set(v) { sp.edit().putBoolean("grid", v).apply() }

    // 홈 화면 "셀레스트" 아이콘이 여는 링크
    var launchUri: String
        get() = sp.getString("launchUri", null)?.takeIf { it.isNotBlank() } ?: "droiddeck://game/504230"
        set(v) { sp.edit().putString("launchUri", v.trim()).apply() }
    // 앱에서 "컨트롤러 켜기"를 누르면 게임도 같이 실행
    var autoLaunch: Boolean
        get() = sp.getBoolean("autoLaunch", true)
        set(v) { sp.edit().putBoolean("autoLaunch", v).apply() }
    var launchWithPad: Boolean
        get() = sp.getBoolean("launchWithPad", true)
        set(v) { sp.edit().putBoolean("launchWithPad", v).apply() }
    // 처음 설치 때 설정 도우미를 끝냈는지
    var setupDone: Boolean
        get() = sp.getBoolean("setupDone", false)
        set(v) { sp.edit().putBoolean("setupDone", v).apply() }
    // 스팀 실행 옵션을 넣었다고 직접 표시했는지 (hook.log가 생기면 자동으로 완료 처리)
    var steamOptDone: Boolean
        get() = sp.getBoolean("steamOptDone", false)
        set(v) { sp.edit().putBoolean("steamOptDone", v).apply() }

    fun loadLayout(): MutableList<Element> {
        val s = sp.getString("layout", null) ?: return Presets.standard()
        return try { Element.listFromJson(s) } catch (_: Throwable) { Presets.standard() }
    }

    fun saveLayout(list: List<Element>) = sp.edit().putString("layout", Element.listToJson(list)).apply()
}
