package com.g.celestepad

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 설치된 모드 목록 + 켜기/끄기.
 * 목록은 훅이 게임 실행 때 내보낸 mods.json(마지막 실행 기준),
 * 바꾼 내용은 blacklist.set으로 저장 → 다음 게임 실행 때 훅이 Mods/blacklist.txt에 적용.
 */
class ModsActivity : Activity() {
    private class Row(val mod: ModTools.ModEntry, val view: View, val sw: Switch)

    private lateinit var root: LinearLayout
    private var mods: List<ModTools.ModEntry> = emptyList()
    private val rows = ArrayList<Row>()
    /** file → 켜짐 */
    private val state = HashMap<String, Boolean>()
    private val saved = HashMap<String, Boolean>()
    private var pendingSet = false
    private var updating = false
    private var query = ""

    private lateinit var summary: TextView
    private lateinit var badge: TextView
    private lateinit var dirtyText: TextView
    private lateinit var heavyWarn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
    }

    override fun onResume() {
        super.onResume()
        // 바꾸던 중이 아니면 (게임 갔다 오면 목록이 바뀌었을 수 있으니) 다시 읽는다
        if (!::root.isInitialized || !isDirty()) build()
    }

    private fun isDirty() = state.any { (f, on) -> saved[f] != on }

    // ── 화면 만들기 ─────────────────────────────────────────────
    private fun build() {
        rows.clear(); state.clear(); saved.clear()
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)) }
        outer.addView(ScrollView(this).apply { addView(root) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(outer)

        TextView(this).apply { text = "설치된 모드"; textSize = 24f; setTypeface(typeface, Typeface.BOLD) }.also { root.addView(it) }

        if (!Perms.files(this)) {
            text("설치된 모드를 보려면 모든 파일 접근 권한이 필요해요.", 15f, 0.85f)
            button("모든 파일 접근 권한 열기", root) { Perms.request(this, Perms.P.FILES) }
            return
        }

        val hookUpdated = ModInstallService.ensureHook(this)
        val list = ModTools.readMods()
        val pending = ModTools.pendingZips()

        if (list == null || list.none { !it.name.equals("Everest", true) }) {
            pendingLine(pending)
            explainNoList(list, hookUpdated)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { root.addView(it) }
            button("셀레스트 실행", row) { ModTools.launchGame(this) }
            button("새로 고침", row) { build() }
            button("설치 기록 보기", root) { ModTools.showLog(this) }
            button("목록이 안 뜰 때 해결 방법", root) { ModTools.openTopic(this, "mods_list") }
            footer()
            return
        }

        mods = list.filter { !it.name.equals("Everest", ignoreCase = true) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

        val set = ModTools.readBlacklistSet()
        pendingSet = set != null
        for (m in mods) {
            val on = if (set != null) m.file !in set else m.enabled
            state[m.file] = on; saved[m.file] = on
        }

        val time = ModTools.modsJsonTime()
        text("마지막 게임 실행 기준 · " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(Date(time)), 12f, 0.6f)
        summary = text("", 14f, 0.9f)
        badge = TextView(this).apply {
            text = "적용 대기 중 — 다음 실행 때 반영"; textSize = 13f; setTextColor(Color.BLACK)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply { setColor(Color.rgb(255, 204, 0)); cornerRadius = dp(12).toFloat() }
        }
        root.addView(badge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4); bottomMargin = dp(4)
        })
        pendingLine(pending)
        // 켜진 모드가 많거나 지난 실행이 메모리 부족이었으면 경고 (누르면 해결 페이지)
        heavyWarn = TextView(this).apply {
            textSize = 14f; setTextColor(Color.BLACK); setPadding(dp(12), dp(8), dp(12), dp(8)); visibility = View.GONE
            background = GradientDrawable().apply { setColor(Color.rgb(255, 170, 120)); cornerRadius = dp(10).toFloat() }
            setOnClickListener { ModTools.openTopic(this@ModsActivity, "too_many_mods") }
        }
        root.addView(heavyWarn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6); bottomMargin = dp(4)
        })

        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { root.addView(it) }
        button("모두 켜기", quick) { setAll(true) }
        button("모두 끄기(순정)", quick) { setAll(false) }

        EditText(this).apply {
            hint = "검색 (이름·파일명)"; textSize = 15f; setSingleLine()
            setText(query)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty(); filter() }
            })
        }.also { root.addView(it) }

        if (mods.isEmpty()) text("설치된 모드가 없어요.", 15f, 0.8f)
        for (m in mods) addRow(m)
        filter()
        footer()

        // 하단 고정 버튼
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(8))
            setBackgroundColor(Color.argb(40, 255, 255, 255))
        }
        dirtyText = TextView(this).apply { textSize = 12f; alpha = 0.8f; gravity = Gravity.CENTER }.also { bar.addView(it) }
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { bar.addView(it) }
        button("저장", btns, 1f) { save() }
        button("저장하고 게임 실행", btns, 1.6f) { if (save()) ModTools.launchGame(this) }
        outer.addView(bar)

        updateSummary()
    }

    private fun addRow(m: ModTools.ModEntry) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = m.name; textSize = 16f; setTypeface(typeface, Typeface.BOLD) })
        val sub = listOfNotNull(m.version.takeIf { it.isNotBlank() }?.let { "v$it" }, mb(m.size), m.file.takeIf { it != m.name && it != "${m.name}.zip" })
        texts.addView(TextView(this).apply { text = sub.joinToString(" · "); textSize = 12f; alpha = 0.6f })
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this).apply { isChecked = state[m.file] == true }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        root.addView(row)
        val r = Row(m, row, sw)
        rows.add(r)
        sw.setOnCheckedChangeListener { _, on -> if (!updating) onToggle(r, on) }
    }

    /** 목록이 없거나 비었을 때 왜 그런지 설치 기록(hook.log)으로 짐작해서 알려 준다 */
    private fun explainNoList(list: List<ModTools.ModEntry>?, hookUpdated: Boolean) {
        val log = ModInstallService.LOG
        val tail = try { if (log.exists()) log.readLines().takeLast(60) else emptyList() } catch (_: Throwable) { emptyList() }
        val lastRun = tail.lastOrNull { it.startsWith("=====") && it.contains("훅 시작") }
            ?.removePrefix("=====")?.substringBefore("훅 시작")?.trim()
        val since = tail.dropWhile { !(it.startsWith("=====") && it.contains("훅 시작")) }.let { all ->
            val i = all.indexOfLast { it.contains("훅 시작") }; if (i >= 0) all.drop(i) else all
        }
        val (msg, warn) = when {
            hookUpdated && log.exists() ->
                "폰에 있던 훅 파일(hook.sh)이 예전 버전이라 목록을 못 만들었어요. 방금 새 버전으로 바꿨으니 셀레스트를 한 번 더 켜 주세요." to true
            !log.exists() ->
                "셀레스트를 켰을 때 훅이 한 번도 실행되지 않았어요. 스팀 실행 옵션이 안 들어갔을 가능성이 커요.\n" +
                    "설정 도우미의 '셀레스트 켜서 확인하기'로 확인해 주세요." to true
            since.any { it.contains("목록 내보내기 실패") } ->
                "훅이 모드 목록을 만들다 실패했어요. 설치 기록을 확인해 주세요." to true
            since.any { it.contains("셀레스트 폴더를 못 찾음") } ->
                "훅이 셀레스트 게임 폴더를 못 찾았어요. 드로이드덱 Steam에서 셀레스트를 한 번 실행해 주세요." to true
            list != null ->
                "게임의 Mods 폴더에 모드가 없어요 (마지막 실행: ${lastRun ?: "모름"}).\n" +
                    "모드를 받았는데 이렇게 나오면 아직 게임을 안 켰거나, 넣는 중에 문제가 있었어요. 설치 기록을 확인해 주세요." to false
            else ->
                "마지막 실행(${lastRun ?: "모름"})에서 목록이 만들어지지 않았어요. 셀레스트를 한 번 더 켜 보고, 그래도 안 되면 설치 기록을 확인해 주세요." to true
        }
        text(msg, 15f, 0.95f).apply { if (warn) setTextColor(Color.rgb(255, 190, 120)) }
        if (!log.exists()) button("설정 도우미 열기", root) {
            startActivity(android.content.Intent(this, SetupActivity::class.java))
        }
    }

    private fun pendingLine(pending: List<String>) {
        if (pending.isEmpty()) return
        text("다음 실행 때 들어갈 모드: " + pending.joinToString(", "), 13f, 0.9f).setTextColor(Color.rgb(140, 200, 255))
    }

    private fun footer() {
        text("안 하는 큰 모드(딸기잼, 콜랍 등)를 꺼 두면 게임 켜지는 시간이 줄어요. 게임 안의 Mod Options에서 바꾼 것도 다음 실행 때 여기에 반영돼요.", 12f, 0.6f)
            .setPadding(0, dp(16), 0, dp(8))
    }

    // ── 켜기/끄기 + 의존성 ──────────────────────────────────────
    private fun byName(name: String) = mods.filter { it.name.equals(name, ignoreCase = true) }

    /** 켜진 모드 중에서 target(이름)을 필요로 하는 것들 (연쇄 포함) */
    private fun dependentsOf(target: ModTools.ModEntry): List<ModTools.ModEntry> {
        val out = LinkedHashSet<ModTools.ModEntry>()
        val todo = ArrayDeque(listOf(target.name))
        while (todo.isNotEmpty()) {
            val n = todo.removeFirst()
            for (m in mods) {
                if (m == target || m in out || state[m.file] != true) continue
                if (m.deps.any { it.equals(n, ignoreCase = true) }) { out.add(m); todo.add(m.name) }
            }
        }
        return out.toList()
    }

    /** target을 켤 때 같이 켜야 하는 꺼진 모드들 (연쇄 포함, 목록에 없는 이름·Everest는 무시) */
    private fun missingDepsOf(target: ModTools.ModEntry): List<ModTools.ModEntry> {
        val out = LinkedHashSet<ModTools.ModEntry>()
        val seen = HashSet<String>()
        val todo = ArrayDeque(target.deps)
        while (todo.isNotEmpty()) {
            val n = todo.removeFirst()
            if (!seen.add(n.lowercase()) || n.equals("Everest", ignoreCase = true)) continue
            val found = byName(n)
            if (found.isEmpty() || found.any { state[it.file] == true }) {
                found.forEach { m -> todo.addAll(m.deps) }
                continue
            }
            val pick = found.first()
            if (pick != target && out.add(pick)) todo.addAll(pick.deps)
        }
        return out.toList()
    }

    private fun onToggle(r: Row, on: Boolean) {
        val m = r.mod
        if (!on) {
            val deps = dependentsOf(m)
            if (deps.isEmpty()) { set(m, false); return }
            AlertDialog.Builder(this)
                .setMessage("${deps.joinToString(", ") { it.name }}가 이 모드를 필요로 해요. 같이 끌까요?")
                .setPositiveButton("같이 끄기") { _, _ -> set(m, false); deps.forEach { set(it, false) } }
                .setNeutralButton("이것만 끄기") { _, _ -> set(m, false) }
                .setNegativeButton("취소") { _, _ -> set(m, true) }
                .setOnCancelListener { set(m, true) }
                .show()
        } else {
            val need = missingDepsOf(m)
            if (need.isEmpty()) { set(m, true); return }
            AlertDialog.Builder(this)
                .setMessage("필요한 모드 ${need.joinToString(", ") { it.name }}도 켤까요?")
                .setPositiveButton("같이 켜기") { _, _ -> set(m, true); need.forEach { set(it, true) } }
                .setNegativeButton("이것만") { _, _ -> set(m, true) }
                .setOnCancelListener { set(m, true) }
                .show()
        }
    }

    private fun set(m: ModTools.ModEntry, on: Boolean) {
        state[m.file] = on
        rows.firstOrNull { it.mod == m }?.let { r ->
            if (r.sw.isChecked != on) { updating = true; r.sw.isChecked = on; updating = false }
        }
        updateSummary()
    }

    private fun setAll(on: Boolean) { mods.forEach { set(it, on) } }

    private fun filter() {
        val q = query.trim()
        for (r in rows) {
            val show = q.isEmpty() || r.mod.name.contains(q, true) || r.mod.file.contains(q, true)
            r.view.visibility = if (show) View.VISIBLE else View.GONE
        }
    }

    private fun updateSummary() {
        if (!::summary.isInitialized) return
        val on = mods.filter { state[it.file] == true }
        summary.text = "켜짐 ${on.size} / 전체 ${mods.size} · 켜진 모드 ${mb(on.sumOf { it.size })}"
        badge.visibility = if (pendingSet) View.VISIBLE else View.GONE
        val bytes = on.sumOf { it.size }
        val oom = ModTools.readLastRun().any { it.startsWith("oom") }
        val heavy = bytes > HEAVY_BYTES || on.size > HEAVY_COUNT
        heavyWarn.visibility = if (oom || heavy) View.VISIBLE else View.GONE
        heavyWarn.text = when {
            oom -> "⚠ 지난번 게임에서 메모리가 부족했어요. 안 하는 큰 모드를 꺼 주세요. (눌러서 해결 방법 보기)"
            else -> "⚠ 켜진 모드가 많아요 (${mb(bytes)}). 게임이 안 켜지거나 튕기면 안 하는 모드를 꺼 주세요. (눌러서 해결 방법 보기)"
        }
        if (::dirtyText.isInitialized) {
            val n = mods.count { saved[it.file] != state[it.file] }
            dirtyText.text = if (n > 0) "바꾼 것 ${n}개 · 아직 저장 안 됨" else "바꾼 것 없음"
        }
    }

    private fun save(): Boolean {
        val off = mods.filter { state[it.file] != true }.map { it.file }
        if (!ModTools.writeBlacklistSet(off)) { toast("저장 실패"); return false }
        saved.clear(); saved.putAll(state)
        pendingSet = true
        updateSummary()
        toast("다음에 게임을 켤 때 적용돼요")
        return true
    }

    // ── UI 조각 ─────────────────────────────────────────────────
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun mb(b: Long): String {
        val m = b / 1048576.0
        return if (m >= 100) "${m.toLong()}MB" else String.format(Locale.US, "%.1fMB", m)
    }

    private fun text(t: String, size: Float, a: Float) = TextView(this).apply {
        text = t; textSize = size; alpha = a; setPadding(0, dp(4), 0, dp(4))
    }.also { root.addView(it) }

    private fun button(t: String, parent: LinearLayout, weight: Float = 1f, onClick: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; setOnClickListener { onClick() }
    }.also {
        if (parent.orientation == LinearLayout.HORIZONTAL)
            parent.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight))
        else parent.addView(it)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        // 이보다 많이 켜 두면 메모리 한도(약 1.5GB)에 가까워져서 경고
        private const val HEAVY_BYTES = 1200L * 1024 * 1024
        private const val HEAVY_COUNT = 60
    }
}
