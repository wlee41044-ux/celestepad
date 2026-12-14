package com.g.celestepad

import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** 게임 동작(액션). 실제 키는 Prefs에서 정한 키로 바뀐다 */
object Actions {
    val LIST = listOf("up", "down", "left", "right", "jump", "dash", "grab", "pause", "talk", "crouchdash")
    val DIRS = listOf("up", "down", "left", "right")
    val LABEL = mapOf(
        "up" to "위", "down" to "아래", "left" to "왼쪽", "right" to "오른쪽",
        "jump" to "점프", "dash" to "대시", "grab" to "잡기", "pause" to "일시정지", "talk" to "대화",
        "crouchdash" to "웅크리기 대시"
    )
    val SHORT = mapOf(
        "up" to "↑", "down" to "↓", "left" to "←", "right" to "→",
        "jump" to "점프", "dash" to "대시", "grab" to "잡기", "pause" to "II", "talk" to "대화",
        "crouchdash" to "웅크대시"
    )

    // 셀레스트 키보드 기본값
    val KEYBOARD = mapOf(
        "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN,
        "left" to KeyEvent.KEYCODE_DPAD_LEFT, "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
        "jump" to KeyEvent.KEYCODE_C, "dash" to KeyEvent.KEYCODE_X, "grab" to KeyEvent.KEYCODE_Z,
        "pause" to KeyEvent.KEYCODE_ESCAPE, "talk" to KeyEvent.KEYCODE_X,
        "crouchdash" to KeyEvent.KEYCODE_V
    )

    // 셀레스트 패드 기본값
    val GAMEPAD = mapOf(
        "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN,
        "left" to KeyEvent.KEYCODE_DPAD_LEFT, "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
        "jump" to KeyEvent.KEYCODE_BUTTON_A, "dash" to KeyEvent.KEYCODE_BUTTON_X,
        "grab" to KeyEvent.KEYCODE_BUTTON_R2, "pause" to KeyEvent.KEYCODE_BUTTON_START,
        "talk" to KeyEvent.KEYCODE_BUTTON_B,
        "crouchdash" to KeyEvent.KEYCODE_BUTTON_R1
    )
}

/** 버튼에 담기는 값: 액션 이름("dash") 또는 직접 키("k:52") */
object Tokens {
    fun code(t: String): Int =
        if (t.startsWith("k:")) t.substring(2).toIntOrNull() ?: KeyEvent.KEYCODE_UNKNOWN else Prefs.actionKey(t)

    fun short(t: String): String =
        if (t.startsWith("k:")) Prefs.keyName(code(t)) else Actions.SHORT[t] ?: t

    fun long(t: String): String =
        if (t.startsWith("k:")) "키 " + Prefs.keyName(code(t))
        else "${Actions.LABEL[t] ?: t}  (${Prefs.keyName(Prefs.actionKey(t))})"

    fun join(list: List<String>): String = if (list.isEmpty()) "(없음)" else list.joinToString("+") { short(it) }

    /** 방향을 먼저 누르도록 정렬 */
    fun sorted(list: List<String>): List<String> = list.sortedBy { if (it in Actions.DIRS) 0 else 1 }

    fun all(): List<String> = Actions.LIST + Prefs.KEY_OPTIONS.map { "k:${it.second}" }
}

/** 화면 위 컨트롤 하나 (방향패드 / 버튼 / 콤보) */
class Element {
    var id: String = newId()
    var type: String = TYPE_BUTTON
    var label: String = ""
    var fx = 0.5f          // 화면 가로 비율 (중심)
    var fy = 0.5f          // 화면 세로 비율 (중심)
    var size = 70f         // 지름 dp
    var color: Int = 0xFF5BC0EB.toInt()
    var group = "R"        // 같은 묶음끼리 손가락 미끄러뜨려 전환 가능. "" = 단독
    var keys = mutableListOf<String>()               // 버튼: 동시에 누를 키 / 패드: 위,아래,왼,오
    var toggle = false                               // 한 번 누르면 계속 눌림
    var steps = mutableListOf<MutableList<String>>() // 콤보: 누를 때마다 다음 단계
    var stepLabels = mutableListOf<String>()
    var resetMs = 1000                               // 이 시간 동안 안 누르면 1단계로
    var overrideDir = false                          // 누르는 동안 패드 방향 무시
    var shape = SHAPE_CIRCLE                         // 버튼 모양: 원 / 반원(볼록한 쪽 방향)
    var priority = false                             // 다른 버튼과 겹친 자리를 누르면 이 버튼만 눌림
    var jumpHoldMs = 0                               // 점프 키 최대 누름 시간 (0 = 제한 없음, 하이퍼/버니합용)
    var deadzone = 15                                // 패드 중앙 무반응 영역 %
    var diag = 45                                    // 대각선 인식 각도 (예전 설정, 4방향 공통값)
    /**
     * 대각선별로 양쪽 경계를 따로 정한다. 대각선 i(↗ ↖ ↙ ↘)마다
     * [2i] = 반시계 쪽(↗이면 위쪽)으로 넓힌 각도, [2i+1] = 시계 쪽(↗이면 오른쪽)으로 넓힌 각도.
     */
    var diagSides = IntArray(8) { 22 }

    fun diagWidth(i: Int) = diagSides[2 * i] + diagSides[2 * i + 1]
    fun setDiagWidth(i: Int, w: Int) { diagSides[2 * i] = w / 2; diagSides[2 * i + 1] = w - w / 2 }
    var floating = false                             // 누른 곳이 패드 중심
    var fourWay = false                              // 4방향만
    var stick = true                                 // 조이스틱 모양 (손잡이가 손가락을 따라감)

    val isHalf get() = type != TYPE_DPAD && shape != SHAPE_CIRCLE

    /** 버튼 위치에서 (dx, dy) 떨어진 곳이 버튼 안인지. 안이면 거리 비율(작을수록 가까움), 밖이면 null */
    fun hitDist(dx: Float, dy: Float, r: Float, tol: Float): Float? {
        if (!isHalf) { val d = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat() / r; return if (d < tol) d else null }
        val (ox, oy) = halfOffset(shape, r)
        val px = dx - ox; val py = dy - oy
        // 평평한 변에서 볼록한 쪽으로 잰 높이
        val v = when (shape) { SHAPE_HALF_UP -> -py; SHAPE_HALF_DOWN -> py; SHAPE_HALF_LEFT -> -px; else -> px }
        if (v < -r * (tol - 1f)) return null
        if (Math.hypot(px.toDouble(), py.toDouble()) >= r * tol) return null
        return Math.hypot(dx.toDouble(), dy.toDouble()).toFloat() / r
    }

    /**
     * 패드 중심에서 (dx, dy)만큼 떨어진 곳이 어느 방향인지 (Render.U/D/L/R 조합, 0 = 무반응).
     * 플레이 화면과 설정 미리보기가 같은 판정을 쓴다.
     */
    fun dirMask(dx: Float, dy: Float, r: Float): Int {
        if (Math.hypot(dx.toDouble(), dy.toDouble()) < r * deadzone / 100.0) return 0
        val a = (Math.toDegrees(Math.atan2(-dy.toDouble(), dx.toDouble())) + 360.0) % 360.0
        fun dist(b: Double): Double { val d = Math.abs(a - b) % 360.0; return if (d > 180) 360 - d else d }
        // b에서 반시계 방향으로 잰 차이 (-180..180)
        fun signed(b: Double): Double { var d = (a - b) % 360.0; if (d > 180) d -= 360; if (d < -180) d += 360; return d }
        val R = Render.R; val U = Render.U; val L = Render.L; val D = Render.D
        if (!fourWay) {
            val masks = intArrayOf(R or U, U or L, L or D, D or R)
            for (i in 0..3) {
                val d = signed(45.0 + 90.0 * i)
                if (d <= diagSides[2 * i] && d >= -diagSides[2 * i + 1]) return masks[i]
            }
        }
        return when {
            dist(0.0) <= 45 -> R
            dist(90.0) <= 45 -> U
            dist(180.0) <= 45 -> L
            else -> D
        }
    }

    fun stepLabel(i: Int): String =
        stepLabels.getOrNull(i)?.takeIf { it.isNotBlank() } ?: Tokens.join(steps.getOrNull(i) ?: emptyList())

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("type", type); put("label", label)
        put("fx", fx.toDouble()); put("fy", fy.toDouble()); put("size", size.toDouble())
        put("color", color); put("group", group)
        put("keys", JSONArray(keys))
        put("toggle", toggle)
        put("steps", JSONArray().apply { steps.forEach { put(JSONArray(it)) } })
        put("stepLabels", JSONArray(stepLabels))
        put("resetMs", resetMs); put("overrideDir", overrideDir); put("jumpHoldMs", jumpHoldMs)
        put("priority", priority); put("shape", shape)
        put("deadzone", deadzone); put("diag", diag)
        put("diagSides", JSONArray().apply { diagSides.forEach { put(it) } })
        put("floating", floating); put("fourWay", fourWay); put("stick", stick)
    }

    fun copy(): Element = fromJson(toJson())

    companion object {
        const val TYPE_DPAD = "dpad"
        const val TYPE_BUTTON = "button"
        const val TYPE_SEQ = "seq"

        const val SHAPE_CIRCLE = "circle"
        const val SHAPE_HALF_UP = "half_up"       // 위로 볼록 (평평한 쪽이 아래)
        const val SHAPE_HALF_DOWN = "half_down"
        const val SHAPE_HALF_LEFT = "half_left"
        const val SHAPE_HALF_RIGHT = "half_right"
        val SHAPES = listOf(SHAPE_CIRCLE, SHAPE_HALF_UP, SHAPE_HALF_DOWN, SHAPE_HALF_LEFT, SHAPE_HALF_RIGHT)
        val SHAPE_NAMES = listOf("원", "반원 (위로 볼록)", "반원 (아래로 볼록)", "반원 (왼쪽으로 볼록)", "반원 (오른쪽으로 볼록)")

        /** 반원일 때 원래 원의 중심(평평한 변의 가운데)이 버튼 위치에서 떨어진 정도. 반원이 위치 한가운데 오게 r/2만큼 민다 */
        fun halfOffset(shape: String, r: Float): Pair<Float, Float> = when (shape) {
            SHAPE_HALF_UP -> 0f to r / 2
            SHAPE_HALF_DOWN -> 0f to -r / 2
            SHAPE_HALF_LEFT -> r / 2 to 0f
            SHAPE_HALF_RIGHT -> -r / 2 to 0f
            else -> 0f to 0f
        }

        fun newId() = "e" + System.nanoTime().toString(36) + Random.nextInt(1000)

        private fun strList(a: JSONArray?): MutableList<String> {
            val out = mutableListOf<String>()
            if (a != null) for (i in 0 until a.length()) out.add(a.getString(i))
            return out
        }

        fun fromJson(o: JSONObject): Element = Element().apply {
            id = o.optString("id", newId()); type = o.optString("type", TYPE_BUTTON)
            label = o.optString("label", "")
            fx = o.optDouble("fx", 0.5).toFloat(); fy = o.optDouble("fy", 0.5).toFloat()
            size = o.optDouble("size", 70.0).toFloat()
            color = o.optInt("color", color); group = o.optString("group", "R")
            keys = strList(o.optJSONArray("keys"))
            toggle = o.optBoolean("toggle", false)
            val st = o.optJSONArray("steps")
            if (st != null) for (i in 0 until st.length()) steps.add(strList(st.optJSONArray(i)))
            stepLabels = strList(o.optJSONArray("stepLabels"))
            resetMs = o.optInt("resetMs", 1000); overrideDir = o.optBoolean("overrideDir", false)
            jumpHoldMs = o.optInt("jumpHoldMs", 0)
            priority = o.optBoolean("priority", false)
            shape = o.optString("shape", SHAPE_CIRCLE)
            deadzone = o.optInt("deadzone", 15); diag = o.optInt("diag", 45)
            val ds = o.optJSONArray("diagSides")
            if (ds != null && ds.length() >= 8) diagSides = IntArray(8) { ds.optInt(it, diag / 2) }
            else {
                // 예전 설정: 대각선별 전체 각도(diags) 또는 공통 각도(diag)를 양쪽 반씩
                val da = o.optJSONArray("diags")
                for (i in 0..3) setDiagWidth(i, da?.optInt(i, diag) ?: diag)
            }
            floating = o.optBoolean("floating", false); fourWay = o.optBoolean("fourWay", false)
            stick = o.optBoolean("stick", true)
        }

        fun listToJson(list: List<Element>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(s: String): MutableList<Element> {
            val a = JSONArray(s)
            return MutableList(a.length()) { fromJson(a.getJSONObject(it)) }
        }
    }
}

object Colors {
    val JUMP = 0xFF5BC0EB.toInt()
    val DASH = 0xFFE9566A.toInt()
    val GRAB = 0xFF8BD17C.toInt()
    val PAUSE = 0xFFFFFFFF.toInt()
    val COMBO = 0xFFFFB74D.toInt()
    val COMBO2 = 0xFFB39DDB.toInt()
    val PALETTE = listOf(JUMP, DASH, GRAB, COMBO, COMBO2, PAUSE, 0xFFFFD54F.toInt(), 0xFF4DB6AC.toInt())
}

/** 기본 배치. 위치는 화면 비율이라 기기 해상도와 상관없이 같은 자리에 놓인다 */
object Presets {
    val NAMES = listOf("표준 (추천)", "표준 + 테크닉 버튼", "큰 버튼")

    fun get(i: Int): MutableList<Element> = when (i) {
        1 -> technique()
        2 -> standard().onEach { it.size *= 1.2f }
        else -> standard()
    }

    private fun dpad() = Element().apply {
        type = Element.TYPE_DPAD; label = "패드"; group = "L"
        fx = 0.135f; fy = 0.73f; size = 150f
        keys = Actions.DIRS.toMutableList()
        color = 0xFFFFFFFF.toInt()
    }

    private fun btn(l: String, k: List<String>, x: Float, y: Float, s: Float, c: Int, g: String = "R") = Element().apply {
        type = Element.TYPE_BUTTON; label = l; keys = k.toMutableList()
        fx = x; fy = y; size = s; color = c; group = g
    }

    fun standard(): MutableList<Element> = mutableListOf(
        dpad(),
        btn("점프", listOf("jump"), 0.92f, 0.78f, 80f, Colors.JUMP),
        btn("대시", listOf("dash"), 0.82f, 0.83f, 72f, Colors.DASH),
        btn("잡기", listOf("grab"), 0.887f, 0.55f, 62f, Colors.GRAB),
        btn("II", listOf("pause"), 0.42f, 0.09f, 40f, Colors.PAUSE, ""),
    )

    fun technique(): MutableList<Element> = standard().apply {
        // 웅크리기 대시 (셀레스트 '웅크리기 대시' 키)
        add(btn("웅크대시", listOf("crouchdash"), 0.70f, 0.86f, 56f, 0xFFF48FB1.toInt()))
        // 월바운스: 1번 누르면 위 대시, 2번 누르면 점프, 다시 위 대시...
        add(Element().apply {
            type = Element.TYPE_SEQ; label = "월바운스"; group = "R"
            fx = 0.786f; fy = 0.60f; size = 58f; color = Colors.COMBO
            steps = mutableListOf(mutableListOf("up", "dash"), mutableListOf("jump"))
            stepLabels = mutableListOf("위대시", "점프")
            overrideDir = true; resetMs = 1000
        })
        // 대시 → 점프 (하이퍼/슈퍼 연습용). 방향은 패드를 따른다
        add(Element().apply {
            type = Element.TYPE_SEQ; label = "대시점프"; group = "R"
            fx = 0.775f; fy = 0.36f; size = 54f; color = Colors.COMBO2
            steps = mutableListOf(mutableListOf("dash"), mutableListOf("jump"))
            stepLabels = mutableListOf("대시", "점프")
            overrideDir = false; resetMs = 1000
        })
    }
}
