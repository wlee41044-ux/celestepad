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
    private lateinit var saveBar: LinearLayout
    private lateinit var playBar: LinearLayout
    private lateinit var helperBox: LinearLayout
    private lateinit var helperHead: TextView
    private var helpersOpen = false
    /** 다른 모드가 필요로 하는 '도우미(라이브러리)' 모드 이름들 (소문자) */
    private var helperNames: Set<String> = emptySet()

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

        helperNames = mods.flatMap { m -> m.deps.map { it.lowercase() } }.toSet()
            .filter { n -> mods.any { it.name.equals(n, true) } }.toSet()

        // ── 맨 위 요약 ──
        summary = TextView(this).apply { textSize = 20f; setTypeface(typeface, Typeface.BOLD) }.also { root.addView(it) }
        val time = SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA).format(Date(ModTools.modsJsonTime()))
        text("마지막 게임 실행($time) 기준이에요. 켜고 끈 건 다음 실행 때 적용돼요.", 12f, 0.6f)
        badge = TextView(this).apply {
            text = "저장됨 · 다음 실행 때 적용"; textSize = 12f; setTextColor(Color.BLACK)
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply { setColor(Color.rgb(255, 204, 0)); cornerRadius = dp(12).toFloat() }
        }
        root.addView(badge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        pendingLine(pending)
        // 켜진 모드가 많거나 지난 실행이 메모리 부족이었으면 경고 (누르면 해결 페이지)
        heavyWarn = TextView(this).apply {
            textSize = 13f; setTextColor(Color.BLACK); setPadding(dp(12), dp(8), dp(12), dp(8)); visibility = View.GONE
            background = GradientDrawable().apply { setColor(Color.rgb(255, 170, 120)); cornerRadius = dp(10).toFloat() }
            setOnClickListener { ModTools.openTopic(this@ModsActivity, "too_many_mods") }
        }
        root.addView(heavyWarn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        // 검색은 모드가 많을 때만
        if (mods.size > 12) EditText(this).apply {
            hint = "🔍 모드 찾기"; textSize = 15f; setSingleLine()
            setText(query)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty(); filter() }
            })
        }.also { root.addView(it) }

        if (mods.isEmpty()) text("설치된 모드가 없어요.", 15f, 0.8f)

        // ── 맵·모드 (다른 모드가 안 쓰는 것) ──
        val main = mods.filter { !isHelper(it) }
        val helpers = mods.filter { isHelper(it) }
        if (main.isNotEmpty()) {
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(TextView(this).apply {
                text = "내 모드 ${main.size}개"; textSize = 16f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(14), 0, dp(4))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(smallButton("모두 켜기") { setAll(true) })
            head.addView(smallButton("모두 끄기") { setAll(false) })
            root.addView(head)
            for (m in main) addRow(m, root)
        }

        // ── 도우미 모드 (접힘) ──
        if (helpers.isNotEmpty()) {
            helperHead = TextView(this).apply {
                textSize = 15f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(18), 0, dp(2))
                setOnClickListener { helpersOpen = !helpersOpen; showHelpers() }
            }.also { root.addView(it) }
            text("받은 모드(딸기잼 같은 콜랍 맵)가 쓰는 부품이라 게임이 자동으로 같이 설치한 거예요. 직접 받은 게 아니니 신경 안 써도 돼요. " +
                "위에서 모드를 켜고 끄면 필요한 것만 자동으로 따라 켜지고 꺼져요.", 12f, 0.55f)
            helperBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { root.addView(it) }
            for (m in helpers) addRow(m, helperBox)
            showHelpers()
        }
        filter()
        footer()

        // ── 하단: 바꾼 게 있으면 저장 바, 없으면 실행 버튼만 ──
        saveBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(8))
            setBackgroundColor(Color.argb(60, 255, 204, 0))
        }
        dirtyText = TextView(this).apply { textSize = 13f; gravity = Gravity.CENTER }.also { saveBar.addView(it) }
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { saveBar.addView(it) }
        button("되돌리기", btns, 1f) { saved.forEach { (f, on) -> mods.firstOrNull { it.file == f }?.let { set(it, on) } } }
        button("저장", btns, 1f) { save() }
        button("저장하고 실행", btns, 1.5f) { if (save()) ModTools.launchGame(this) }
        outer.addView(saveBar)
        playBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(4), dp(12), dp(8)) }
        button("셀레스트 실행", playBar, 1f) { ModTools.launchGame(this) }
        outer.addView(playBar)

        updateSummary()
    }

    private fun isHelper(m: ModTools.ModEntry) = m.name.lowercase() in helperNames

    private fun showHelpers() {
        if (!::helperBox.isInitialized) return
        val open = helpersOpen || query.isNotBlank()
        helperBox.visibility = if (open) View.VISIBLE else View.GONE
        val n = mods.count { isHelper(it) }
        val on = mods.count { isHelper(it) && state[it.file] == true }
        helperHead.text = "${if (open) "▼" else "▶"} 자동으로 같이 설치된 도우미 ${n}개 (켜짐 $on)"
    }

    private fun smallButton(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 12f; minHeight = 0; minimumHeight = 0
        setPadding(dp(10), dp(4), dp(10), dp(4)); setOnClickListener { onClick() }
    }

    private fun addRow(m: ModTools.ModEntry, parent: LinearLayout) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = m.name; textSize = 16f; setTypeface(typeface, Typeface.BOLD) })
        val uses = if (isHelper(m)) 0 else m.deps.count { d -> !d.equals("Everest", true) && mods.any { it.name.equals(d, true) } }
        val sub = listOfNotNull(mb(m.size), m.version.takeIf { it.isNotBlank() }?.let { "v$it" }, if (uses > 0) "도우미 ${uses}개 사용" else null)
        texts.addView(TextView(this).apply { text = sub.joinToString(" · "); textSize = 12f; alpha = 0.6f })
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this).apply { isChecked = state[m.file] == true }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        parent.addView(row)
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
        text("안 하는 큰 모드(딸기잼, 콜랍 등)를 꺼 두면 게임이 빨리 켜져요.", 12f, 0.55f)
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

    /** 맵·모드를 켜고 끄면 도우미는 자동으로: 켤 때 필요한 것 켜기, 끌 때 더는 안 쓰는 것 끄기 */
    private fun onToggle(r: Row, on: Boolean) {
        val m = r.mod
        if (!isHelper(m)) {
            if (on) {
                val need = missingDepsOf(m)
                set(m, true); need.forEach { set(it, true) }
                if (need.isNotEmpty()) toast("필요한 도우미 ${need.size}개도 같이 켰어요")
            } else {
                set(m, false)
                val off = releaseUnusedHelpers(m)
                if (off > 0) toast("이제 안 쓰는 도우미 ${off}개도 같이 껐어요")
            }
            return
        }
        // 도우미를 직접 바꿀 때만 묻는다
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

    /** m이 쓰던 도우미 중 이제 켜진 모드 아무도 안 쓰는 것을 끈다 (연쇄). 끈 개수 */
    private fun releaseUnusedHelpers(m: ModTools.ModEntry): Int {
        val cand = LinkedHashSet<ModTools.ModEntry>()
        val todo = ArrayDeque(m.deps)
        val seen = HashSet<String>()
        while (todo.isNotEmpty()) {
            val n = todo.removeFirst()
            if (!seen.add(n.lowercase())) continue
            byName(n).filter { isHelper(it) }.forEach { cand.add(it); todo.addAll(it.deps) }
        }
        var count = 0
        var changed = true
        while (changed) {
            changed = false
            for (c in cand) {
                if (state[c.file] != true) continue
                val used = mods.any { o -> o != c && state[o.file] == true && o.deps.any { it.equals(c.name, true) } }
                if (!used) { set(c, false); count++; changed = true }
            }
        }
        return count
    }

    private fun set(m: ModTools.ModEntry, on: Boolean) {
        state[m.file] = on
        rows.firstOrNull { it.mod == m }?.let { r ->
            if (r.sw.isChecked != on) { updating = true; r.sw.isChecked = on; updating = false }
        }
        updateSummary()
    }

    private fun setAll(on: Boolean) {
        if (!on) { mods.forEach { set(it, false) }; return }
        mods.filter { !isHelper(it) }.forEach { m -> set(m, true); missingDepsOf(m).forEach { set(it, true) } }
    }

    private fun filter() {
        val q = query.trim()
        for (r in rows) {
            val show = q.isEmpty() || r.mod.name.contains(q, true) || r.mod.file.contains(q, true)
            r.view.visibility = if (show) View.VISIBLE else View.GONE
        }
        showHelpers()
    }

    private fun updateSummary() {
        if (!::summary.isInitialized) return
        val on = mods.filter { state[it.file] == true }
        val mainOn = on.count { !isHelper(it) }
        val mainAll = mods.count { !isHelper(it) }
        summary.text = "내 모드 ${mainAll}개 중 ${mainOn}개 켜짐 · ${mb(on.sumOf { it.size })}"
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
            dirtyText.text = "바꾼 것 ${n}개 · 아직 저장 안 됨"
            saveBar.visibility = if (n > 0) View.VISIBLE else View.GONE
            playBar.visibility = if (n > 0) View.GONE else View.VISIBLE
        }
        showHelpers()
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
