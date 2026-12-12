package com.celestepad

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent

enum class Action(val label: String) {
    UP("위"),
    DOWN("아래"),
    LEFT("왼쪽"),
    RIGHT("오른쪽"),
    JUMP("점프"),
    DASH("대시"),
    GRAB("잡기"),
    PAUSE("일시정지"),
    CONFIRM("확인"),
    BACK("뒤로"),
    JOURNAL("저널");

    val prefId: String get() = name.lowercase()
}

object Prefs {
    private const val FILE = "celestepad"

    const val MODE = "mode"
    const val SIZE = "size"
    const val OPACITY = "opacity"
    const val VIBRATE = "vibrate"
    const val DIAG_WIDTH = "diag_width"
    const val DIAG_ANGLE = "diag_angle"

    const val PAD_X = "pad_x"
    const val PAD_Y = "pad_y"
    const val BTN_X = "btn_x"
    const val BTN_Y = "btn_y"
    const val GEAR_X = "gear_x"
    const val GEAR_Y = "gear_y"
    val BUTTON_ACTIONS = listOf(
        Action.JUMP, Action.DASH, Action.GRAB, Action.PAUSE,
        Action.CONFIRM, Action.BACK, Action.JOURNAL,
    )

    /** 버튼 표시 여부 */
    fun visibleKey(a: Action): String = "show_${a.prefId}"
    fun buttonVisible(p: SharedPreferences, a: Action): Boolean = p.getBoolean(visibleKey(a), true)

    /** 버튼별 중심 좌표 */
    fun buttonXKey(a: Action): String = "btn_${a.prefId}_cx"
    fun buttonYKey(a: Action): String = "btn_${a.prefId}_cy"

    val POSITION_KEYS: List<String> = listOf(PAD_X, PAD_Y, BTN_X, BTN_Y, GEAR_X, GEAR_Y) +
        BUTTON_ACTIONS.flatMap { listOf(buttonXKey(it), buttonYKey(it)) }

    fun of(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isGamepad(p: SharedPreferences): Boolean = p.getString(MODE, "keyboard") == "gamepad"

    fun setGamepad(p: SharedPreferences, gamepad: Boolean) {
        p.edit().putString(MODE, if (gamepad) "gamepad" else "keyboard").apply()
    }

    fun keyPref(action: Action, gamepad: Boolean): String =
        "key_" + (if (gamepad) "gamepad" else "keyboard") + "_" + action.prefId

    fun defaultKey(action: Action, gamepad: Boolean): Int = when (action) {
        Action.UP -> KeyEvent.KEYCODE_DPAD_UP
        Action.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        Action.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        Action.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        Action.JUMP -> if (gamepad) KeyEvent.KEYCODE_BUTTON_A else KeyEvent.KEYCODE_C
        Action.DASH -> if (gamepad) KeyEvent.KEYCODE_BUTTON_X else KeyEvent.KEYCODE_X
        Action.GRAB -> if (gamepad) KeyEvent.KEYCODE_BUTTON_R1 else KeyEvent.KEYCODE_Z
        Action.PAUSE -> if (gamepad) KeyEvent.KEYCODE_BUTTON_START else KeyEvent.KEYCODE_ESCAPE
        // 메뉴용: 확인(Enter/A), 뒤로가기(안드로이드 뒤로/B), 저널(Tab/Select)
        Action.CONFIRM -> if (gamepad) KeyEvent.KEYCODE_BUTTON_A else KeyEvent.KEYCODE_ENTER
        Action.BACK -> if (gamepad) KeyEvent.KEYCODE_BUTTON_B else KeyEvent.KEYCODE_BACK
        Action.JOURNAL -> if (gamepad) KeyEvent.KEYCODE_BUTTON_SELECT else KeyEvent.KEYCODE_TAB
    }

    fun key(p: SharedPreferences, action: Action, gamepad: Boolean = isGamepad(p)): Int =
        p.getInt(keyPref(action, gamepad), defaultKey(action, gamepad))

    fun resetKeys(p: SharedPreferences, gamepad: Boolean) {
        val e = p.edit()
        for (a in Action.values()) e.remove(keyPref(a, gamepad))
        e.apply()
    }

    /** 크기 배율(%) 50..200 */
    fun size(p: SharedPreferences): Int = p.getInt(SIZE, 100)

    /** 불투명도(%) 10..100 */
    fun opacity(p: SharedPreferences): Int = p.getInt(OPACITY, 60)

    fun vibrate(p: SharedPreferences): Boolean = p.getBoolean(VIBRATE, true)

    /** 대각선 칸의 폭(°) 10..80, 기본 45 */
    fun diagWidth(p: SharedPreferences): Int = p.getInt(DIAG_WIDTH, 45)

    /** 대각선 칸 중심의 각도(가로축 기준 °) 20..70, 기본 45 */
    fun diagAngle(p: SharedPreferences): Int = p.getInt(DIAG_ANGLE, 45)

    fun keyName(code: Int): String = KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")

    val KEY_CHOICES: IntArray by lazy {
        val list = ArrayList<Int>()
        list += listOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        )
        for (c in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) list += c
        for (c in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) list += c
        list += listOf(
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT,
            KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_SLASH,
            KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_APOSTROPHE,
            KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_RIGHT_BRACKET,
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_EQUALS,
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_MODE,
        )
        list.toIntArray()
    }
}
