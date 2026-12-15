package com.g.celestepad

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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

private const val THEME = android.R.style.Theme_DeviceDefault_Dialog_Alert

private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

private fun Context.section(parent: LinearLayout, t: String) = TextView(this).apply {
    text = t; textSize = 15f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(14), 0, dp(6))
}.also { parent.addView(it) }

private fun Context.note(parent: LinearLayout, t: String) = TextView(this).apply {
    text = t; textSize = 12f; alpha = 0.75f
}.also { parent.addView(it) }

/** 여러 칸을 줄 맞춰 배치 */
private fun Context.grid(parent: LinearLayout, views: List<View>, cols: Int) {
    var row: LinearLayout? = null
    views.forEachIndexed { i, v ->
        if (i % cols == 0) row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { parent.addView(it) }
        row!!.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
    val rest = views.size % cols
    if (rest != 0) repeat(cols - rest) { row!!.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
}

private fun Context.chip(t: String, color: Int, onClick: () -> Unit) = TextView(this).apply {
    text = t; textSize = 14f; gravity = Gravity.CENTER
    setTextColor(0xFFFFFFFF.toInt())
    setPadding(dp(4), dp(10), dp(4), dp(10))
    background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(color) }
    setOnClickListener { onClick() }
    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
}.also { (it.layoutParams as LinearLayout.LayoutParams).setMargins(dp(3), dp(3), dp(3), dp(3)) }

private fun Context.scrollBox(): Pair<ScrollView, LinearLayout> {
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
    return ScrollView(this).apply { addView(root) } to root
}

private val keyboardKeys get() = Prefs.KEY_OPTIONS.filter { !it.first.startsWith("패드") }
private val padKeys get() = Prefs.KEY_OPTIONS.filter { it.first.startsWith("패드") }

private fun actionColor(a: String) = when (a) {
    "jump" -> Colors.JUMP; "dash" -> Colors.DASH; "grab" -> Colors.GRAB; "pause" -> Colors.PAUSE
    "crouchdash" -> 0xFFF48FB1.toInt()
    else -> 0xFF90A4AE.toInt()
}

object Dialogs {

    /** ＋ 추가 메뉴: 동작 키 / 테크닉·콤보 / 키보드 키 / 게임패드 버튼 */
    fun add(act: Activity, onAdd: (Element, openSettings: Boolean) -> Unit) {
        val (scroll, root) = act.scrollBox()
        var dlg: AlertDialog? = null
        fun pick(e: Element, open: Boolean = false) { dlg?.dismiss(); onAdd(e, open) }

        act.section(root, "동작 버튼")
        act.note(root, "셀레스트 동작으로 넣어요. 키 설정을 바꿔도 알아서 따라가요.")
        act.grid(root, Actions.LIST.map { a ->
            act.chip(Actions.LABEL.getValue(a), 0xFF37474F.toInt()) {
                pick(Element().apply {
                    type = Element.TYPE_BUTTON; label = Actions.SHORT.getValue(a); keys = mutableListOf(a)
                    color = actionColor(a); size = if (a == "pause") 40f else 66f
                    group = if (a == "pause") "" else "R"
                })
            }
        }, 4)

        act.section(root, "테크닉 · 콤보")
        act.note(root, "콤보 버튼은 누를 때마다 다음 단계로 넘어가요.")
        act.grid(root, listOf(
            act.chip("월바운스\n위대시→점프", 0xFF8D6E2F.toInt()) {
                pick(Presets.technique().first { it.label == "월바운스" }.copy().apply { id = Element.newId() })
            },
            act.chip("대시점프\n대시→점프", 0xFF5E4B8B.toInt()) {
                pick(Presets.technique().first { it.label == "대시점프" }.copy().apply { id = Element.newId() })
            },
            act.chip("위대시\n↑+대시 동시", 0xFF8D3B48.toInt()) {
                pick(Element().apply {
                    type = Element.TYPE_BUTTON; label = "위대시"; keys = mutableListOf("up", "dash")
                    overrideDir = true; color = Colors.DASH; size = 58f
                })
            },
            act.chip("낮은 점프\n짧게만 눌리는 점프", 0xFF2F6B8D.toInt()) {
                // 손가락을 오래 대도 점프 키는 정해진 시간 뒤에 떼져서 항상 낮게 뜬다. 높이는 세부 설정에서 조정
                pick(Element().apply {
                    type = Element.TYPE_BUTTON; label = "낮은점프"; keys = mutableListOf("jump")
                    jumpHoldMs = 60; color = Colors.JUMP; size = 58f
                }, open = true)
            },
            act.chip("중립 점프\n좌우 무시 점프", 0xFF2F6B8D.toInt()) {
                // 누르는 동안(기본 150ms) 조이스틱 입력을 무시해서 기울이고 있어도 제자리 점프. 시간이 지나면 조이스틱이 다시 먹힘
                pick(Element().apply {
                    type = Element.TYPE_BUTTON; label = "중립점프"; keys = mutableListOf("jump")
                    ignoreIds = mutableListOf(Element.ALL_DPADS); ignoreMs = 150; color = Colors.JUMP; size = 58f
                }, open = true)
            },
            act.chip("익스텐디드 대시\n대시 → 점프 예약", 0xFF5E4B8B.toInt()) {
                // 한 번 누르면 대시하고, 정한 시간 뒤에 점프가 자동으로 눌린다
                pick(Element().apply {
                    type = Element.TYPE_MACRO; label = "익스텐디드"; color = Colors.COMBO2; size = 58f
                    steps = mutableListOf(mutableListOf("dash"), mutableListOf("jump"))
                    stepLabels = mutableListOf("대시", "점프")
                    gaps = mutableListOf(150); holdMs = 50
                }, open = true)
            },
            act.chip("예약 콤보\n시간 맞춰 차례로", 0xFF37474F.toInt()) {
                pick(Element().apply {
                    type = Element.TYPE_MACRO; label = "예약콤보"; color = Colors.COMBO2; size = 58f
                }, open = true)
            },
            act.chip("동시 콤보\n여러 키 한 번에", 0xFF37474F.toInt()) {
                dlg?.dismiss()
                multi(act, "동시에 누를 키 고르기", emptyList()) { ks ->
                    if (ks.isNotEmpty()) onAdd(Element().apply {
                        type = Element.TYPE_BUTTON; label = Tokens.join(ks); keys = ks.toMutableList(); size = 58f
                        color = Colors.COMBO
                    }, false)
                }
            },
            act.chip("빈 콤보\n단계 직접 만들기", 0xFF37474F.toInt()) {
                pick(Element().apply {
                    type = Element.TYPE_SEQ; label = "콤보"; color = Colors.COMBO; size = 58f
                }, open = true)
            },
            act.chip("조이스틱\n손잡이가 따라 움직임", 0xFF37474F.toInt()) {
                pick(Element().apply {
                    type = Element.TYPE_DPAD; label = "조이스틱"; group = "L"; size = 150f
                    keys = Actions.DIRS.toMutableList(); stick = true
                })
            },
            act.chip("십자 방향패드\n화살표 모양", 0xFF37474F.toInt()) {
                pick(Element().apply {
                    type = Element.TYPE_DPAD; label = "패드"; group = "L"; size = 150f
                    keys = Actions.DIRS.toMutableList(); stick = false
                })
            },
        ), 2)

        act.section(root, "키보드 키")
        act.note(root, "누른 키 그대로 보내요.")
        act.grid(root, keyboardKeys.map { (name, code) ->
            act.chip(name, 0xFF263238.toInt()) {
                pick(Element().apply {
                    type = Element.TYPE_BUTTON; label = name; keys = mutableListOf("k:$code")
                    size = 52f; color = 0xFF90A4AE.toInt()
                })
            }
        }, 6)

        act.section(root, "게임패드 버튼")
        act.grid(root, padKeys.map { (name, code) ->
            act.chip(name.removePrefix("패드 "), 0xFF263238.toInt()) {
                pick(Element().apply {
                    type = Element.TYPE_BUTTON; label = name.removePrefix("패드 "); keys = mutableListOf("k:$code")
                    size = 56f; color = 0xFF90A4AE.toInt()
                })
            }
        }, 5)

        dlg = AlertDialog.Builder(act, THEME).setTitle("버튼 추가").setView(scroll)
            .setNegativeButton("닫기", null).show()
    }

    /** 키 여러 개 고르기 (동시에 누를 키 / 콤보 한 단계) */
    fun multi(ctx: Context, title: String, current: List<String>, onDone: (List<String>) -> Unit) {
        val (scroll, root) = ctx.scrollBox()
        val checks = LinkedHashMap<String, CheckBox>()
        fun box(token: String, text: String) = CheckBox(ctx).apply {
            this.text = text; isChecked = token in current; textSize = 13f
        }.also { checks[token] = it }

        ctx.section(root, "동작 키")
        ctx.grid(root, Actions.LIST.map { box(it, Tokens.long(it)) }, 2)
        ctx.section(root, "키보드 키")
        ctx.grid(root, keyboardKeys.map { (n, c) -> box("k:$c", n) }, 5)
        ctx.section(root, "게임패드 버튼")
        ctx.grid(root, padKeys.map { (n, c) -> box("k:$c", n.removePrefix("패드 ")) }, 4)

        AlertDialog.Builder(ctx, THEME).setTitle(title).setView(scroll)
            .setPositiveButton("확인") { _, _ -> onDone(checks.filter { it.value.isChecked }.keys.toList()) }
            .setNegativeButton("취소", null).show()
    }

    private fun Context.seek(parent: LinearLayout, label: String, min: Int, max: Int, value: Int, unit: String, set: (Int) -> Unit): SeekBar {
        val tv = TextView(this).apply { text = "$label: $value$unit" }.also { parent.addView(it) }
        return SeekBar(this).apply {
            this.max = max - min; progress = (value - min).coerceIn(0, max - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { tv.text = "$label: ${p + min}$unit"; set(p + min) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }.also { parent.addView(it) }
    }

    private fun Context.check(parent: LinearLayout, label: String, value: Boolean, set: (Boolean) -> Unit) =
        CheckBox(this).apply { text = label; isChecked = value; setOnCheckedChangeListener { _, c -> set(c) } }
            .also { parent.addView(it) }

    private fun watcher(set: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) { set(s?.toString() ?: "") }
    }

    /** 판정 범위 한 벌(이동용/대시용) 편집: 그림 + 직접 지정 + 대각선 슬라이더. 그림을 돌려준다 */
    private fun zoneEditor(act: Activity, root: LinearLayout, e: Element, set: ZoneSet): ZonePreview {
        act.note(root, "그림을 눌러 보면 어느 방향으로 인식되는지 보여요. 파랑 = 상하좌우, 주황 = 대각선, 보라 = 직접 지정")
        val preview = ZonePreview(act, e, set)
        root.addView(preview, LinearLayout.LayoutParams(act.dp(230), act.dp(230)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = act.dp(6); bottomMargin = act.dp(6)
        })

        // 직접 지정: 방향을 고르고 그림에서 시작점 → 끝점
        act.note(root, "직접 지정: 아래에서 방향을 고른 뒤 그림에서 시작점과 끝점을 차례로 누르거나 끌면, 그 사이(180° 미만)가 그 방향으로 입력돼요. 직접 지정한 구간이 대각선·상하좌우보다 먼저예요.")
        val chips = mutableListOf<TextView>()
        fun refreshChips() = chips.forEachIndexed { i, v -> v.alpha = if (Dirs.ALL[i] == preview.markMask) 1f else 0.55f }
        act.grid(root, Dirs.ALL.map { m ->
            act.chip(Dirs.arrow(m), 0xFF5E3B7A.toInt()) {
                preview.markMask = if (preview.markMask == m) 0 else m
                refreshChips()
            }.also { chips += it }
        }, 4)
        refreshChips()
        preview.onZoneAdded = { preview.markMask = 0; refreshChips() }
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }.also { root.addView(it) }
        row.addView(Button(act).apply {
            text = "마지막 구간 지우기"; isAllCaps = false
            setOnClickListener { if (set.custom.isNotEmpty()) set.custom.removeAt(set.custom.size - 1); preview.invalidate() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Button(act).apply {
            text = "직접 지정 모두 지우기"; isAllCaps = false
            setOnClickListener { set.custom.clear(); preview.invalidate() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // 대각선 각도
        val names = listOf("↗ 오른쪽 위", "↖ 왼쪽 위", "↙ 왼쪽 아래", "↘ 오른쪽 아래")
        // 대각선마다 [반시계 쪽, 시계 쪽] 이름
        val sideNames = listOf("위쪽(↑)" to "오른쪽(→)", "왼쪽(←)" to "위쪽(↑)", "아래쪽(↓)" to "왼쪽(←)", "오른쪽(→)" to "아래쪽(↓)")
        val totals = mutableListOf<SeekBar>()
        act.seek(root, "대각선 4개 한 번에 (양쪽 같이)", 10, 80, set.width(0), "°") { v ->
            if (set === e.move) e.diag = v
            totals.forEach { b -> b.progress = v - 10 }
            preview.invalidate()
        }
        act.note(root, "대각선 각도가 클수록 그 대각선이 잘 들어가고, 작을수록 옆의 상하좌우가 잘 들어가요. 기본 45° (양쪽 22°씩)")
        names.forEachIndexed { i, n ->
            act.section(root, "$n 대각선")
            var lock = false
            lateinit var total: SeekBar
            val sides = arrayOfNulls<SeekBar>(2)
            total = act.seek(root, "전체 각도 (양쪽 같이 늘리기)", 10, 80, set.width(i), "°") { v ->
                if (lock) return@seek
                set.setWidth(i, v)
                lock = true
                sides[0]?.progress = set.sides[2 * i]; sides[1]?.progress = set.sides[2 * i + 1]
                lock = false
                preview.invalidate()
            }
            for (k in 0..1) {
                val side = if (k == 0) sideNames[i].first else sideNames[i].second
                sides[k] = act.seek(root, "$side 방향으로 넓히기", 0, 40, set.sides[2 * i + k], "°") { v ->
                    set.sides[2 * i + k] = v
                    if (!lock) { lock = true; total.progress = (set.width(i) - 10).coerceAtLeast(0); lock = false }
                    preview.invalidate()
                }
            }
            totals += total
        }
        return preview
    }

    /** 누르는 동안 입력을 무시할 버튼·조이스틱 고르기 (중립 점프 등) */
    private fun ignorePicker(act: Activity, root: LinearLayout, e: Element, others: List<Element>) {
        act.section(root, "누르는 동안 무시할 버튼·조이스틱")
        act.note(root, "이 버튼을 누르면 고른 버튼·조이스틱의 입력이 잠시 무시돼요. 무시가 끝났을 때 그쪽을 아직 누르고 있으면 손을 떼지 않아도 바로 다시 입력돼요. 예: 점프 버튼에 '모든 조이스틱' → 중립 점프")
        // 고를 수 있는 것: 모든 조이스틱 + 자기 말고 배치된 요소들
        val pool = others.filter { it.id != e.id }
        val ids = listOf(Element.ALL_DPADS) + pool.map { it.id }
        val names = listOf("모든 조이스틱·방향패드") + pool.map { it.describe() }
        fun summary() = e.ignoreIds.mapNotNull { id -> ids.indexOf(id).takeIf { it >= 0 }?.let { names[it] } }
            .joinToString(", ").ifEmpty { "(없음)" }
        val tv = TextView(act).apply { text = summary(); textSize = 15f }.also { root.addView(it) }
        Button(act).apply {
            text = "무시할 버튼·조이스틱 고르기"; isAllCaps = false
            setOnClickListener {
                val checked = BooleanArray(ids.size) { ids[it] in e.ignoreIds }
                AlertDialog.Builder(act, THEME).setTitle("누르는 동안 무시할 것")
                    .setMultiChoiceItems(names.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                    .setPositiveButton("확인") { _, _ ->
                        e.ignoreIds = ids.filterIndexed { i, _ -> checked[i] }.toMutableList()
                        tv.text = summary()
                    }
                    .setNegativeButton("취소", null).show()
            }
        }.also { root.addView(it) }
        act.seek(root, "무시 시간 (0 = 버튼을 누르고 있는 동안 계속)", 0, 1000, e.ignoreMs, "ms") { e.ignoreMs = it }
    }

    /** 요소 하나의 세부 설정 */
    fun element(act: Activity, src: Element, others: List<Element> = emptyList(), onApply: (Element) -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
        val e = src.copy()
        val (scroll, root) = act.scrollBox()

        act.section(root, "이름")
        val name = EditText(act).apply { setText(e.label); hint = "버튼에 보일 글자" }.also { root.addView(it) }

        act.section(root, "크기 · 묶음")
        if (Prefs.unlimitedSize) {
            // 크기 제한 해제 모드: 숫자로 직접 입력
            act.note(root, "크기 (dp, 숫자 입력 · ${Prefs.minSize.toInt()}~${Prefs.maxSize.toInt()})")
            EditText(act).apply {
                setText(e.size.toInt().toString()); hint = "예: 70"
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                addTextChangedListener(watcher { t -> t.toFloatOrNull()?.let { v -> e.size = v.coerceIn(Prefs.minSize, Prefs.maxSize) } })
            }.also { root.addView(it) }
        } else act.seek(root, "크기", 28, 280, e.size.toInt(), "dp") { e.size = it.toFloat() }
        val groups = listOf("오른쪽 묶음", "왼쪽 묶음", "단독") to listOf("R", "L", "")
        Spinner(act).apply {
            adapter = ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, groups.first)
            setSelection(groups.second.indexOf(e.group).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { e.group = groups.second[pos] }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }.also { root.addView(it) }
        act.note(root, "같은 묶음 안에서는 손가락을 떼지 않고 다른 버튼으로 미끄러뜨릴 수 있어요.")
        act.check(root, "겹칠 때 우선: 다른 버튼과 겹친 자리를 누르면 이 버튼만 눌림", e.priority) { e.priority = it }

        if (e.type != Element.TYPE_DPAD) {
            act.section(root, "모양")
            Spinner(act).apply {
                adapter = ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, Element.SHAPE_NAMES)
                setSelection(Element.SHAPES.indexOf(e.shape).coerceAtLeast(0))
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { e.shape = Element.SHAPES[pos] }
                    override fun onNothingSelected(p: AdapterView<*>?) {}
                }
            }.also { root.addView(it) }
            act.note(root, "반원은 볼록한 쪽을 고를 수 있어요. 버튼 두 개를 반원으로 맞붙이면 한 원처럼 쓸 수 있어요.")

            act.section(root, "색")
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }.also { root.addView(it) }
            val swatches = mutableListOf<View>()
            fun refresh() = swatches.forEachIndexed { i, v ->
                (v.background as GradientDrawable).setStroke(act.dp(3), if (Colors.PALETTE[i] == e.color) 0xFFFFFFFF.toInt() else 0x00000000)
            }
            Colors.PALETTE.forEach { col ->
                val v = View(act).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col) }
                    setOnClickListener { e.color = col; refresh() }
                }
                row.addView(v, LinearLayout.LayoutParams(act.dp(30), act.dp(30)).apply { setMargins(act.dp(4), act.dp(4), act.dp(4), act.dp(4)) })
                swatches += v
            }
            refresh()
        }

        when (e.type) {
            Element.TYPE_BUTTON -> {
                act.section(root, "누를 키")
                val tv = TextView(act).apply { text = Tokens.join(e.keys); textSize = 16f }.also { root.addView(it) }
                Button(act).apply {
                    text = "키 고르기 (여러 개면 동시에 눌림)"; isAllCaps = false
                    setOnClickListener { multi(act, "누를 키", e.keys) { e.keys = it.toMutableList(); tv.text = Tokens.join(e.keys) } }
                }.also { root.addView(it) }
                act.check(root, "토글: 한 번 누르면 계속 눌림, 다시 누르면 뗌", e.toggle) { e.toggle = it }
                act.check(root, "누르는 동안 패드 방향 무시 (위대시처럼 정확한 방향용)", e.overrideDir) { e.overrideDir = it }
                ignorePicker(act, root, e, others)
                act.seek(root, "점프 최대 누름 시간 (0 = 제한 없음, 하이퍼·버니합용 짧은 점프)", 0, 300, e.jumpHoldMs, "ms") { e.jumpHoldMs = it }
            }
            Element.TYPE_SEQ, Element.TYPE_MACRO -> {
                val macro = e.type == Element.TYPE_MACRO
                act.section(root, "콤보 단계")
                act.note(root, if (macro) "한 번 누르면 1단계부터 정한 시간 간격으로 차례로 눌러요 (손가락을 떼도 끝까지). 한 단계에 키를 여러 개 고르면 동시에 눌려요."
                    else "누를 때마다 다음 단계를 실행해요. 마지막 단계 다음은 1단계로 돌아가요. 한 단계에 키를 여러 개 고르면 동시에 눌려요.")
                val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }.also { root.addView(it) }
                fun fixLabels() { while (e.stepLabels.size < e.steps.size) e.stepLabels.add(""); while (e.stepLabels.size > e.steps.size) e.stepLabels.removeAt(e.stepLabels.size - 1) }
                fun fixGaps() { while (e.gaps.size < e.steps.size - 1) e.gaps.add(150); while (e.gaps.size > (e.steps.size - 1).coerceAtLeast(0)) e.gaps.removeAt(e.gaps.size - 1) }
                fun render() {
                    fixLabels(); if (macro) fixGaps()
                    box.removeAllViews()
                    e.steps.forEachIndexed { i, st ->
                        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                        row.addView(TextView(act).apply { text = "${i + 1}. ${Tokens.join(st)}"; textSize = 14f },
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f))
                        row.addView(EditText(act).apply {
                            setText(e.stepLabels[i]); hint = "표시 이름"; textSize = 13f
                            addTextChangedListener(watcher { s -> if (i < e.stepLabels.size) e.stepLabels[i] = s })
                        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        row.addView(Button(act).apply {
                            text = "키"; isAllCaps = false
                            setOnClickListener { multi(act, "${i + 1}단계 키", st) { e.steps[i] = it.toMutableList(); render() } }
                        })
                        row.addView(Button(act).apply {
                            text = "✕"
                            setOnClickListener { e.steps.removeAt(i); e.stepLabels.removeAt(i); render() }
                        })
                        box.addView(row)
                        if (macro && i < e.steps.size - 1) {
                            act.seek(box, "   ↓ ${i + 2}단계까지 (이 단계 시작부터)", 0, 600, e.gaps[i], "ms") { v -> if (i < e.gaps.size) e.gaps[i] = v }
                        }
                    }
                }
                render()
                Button(act).apply {
                    text = "＋ 단계 추가"; isAllCaps = false
                    setOnClickListener {
                        multi(act, "${e.steps.size + 1}단계 키", emptyList()) {
                            if (it.isNotEmpty()) { e.steps.add(it.toMutableList()); e.stepLabels.add(""); render() }
                        }
                    }
                }.also { root.addView(it) }
                if (macro) act.seek(root, "각 단계 키를 누르고 있는 시간", 16, 300, e.holdMs, "ms") { e.holdMs = it }
                else act.seek(root, "이 시간 동안 안 누르면 1단계로", 200, 3000, e.resetMs, "ms") { e.resetMs = it }
                act.check(root, "누르는 동안 패드 방향 무시 (월바운스처럼 정확한 방향용)", e.overrideDir) { e.overrideDir = it }
                ignorePicker(act, root, e, others)
                act.seek(root, "단계 속 점프 최대 누름 시간 (0 = 제한 없음)", 0, 300, e.jumpHoldMs, "ms") { e.jumpHoldMs = it }
            }
            Element.TYPE_DPAD -> {
                act.section(root, "방향패드 세부 조정")
                val previews = mutableListOf<ZonePreview>()
                act.seek(root, "가운데 무반응 영역 (이동·대시 공통)", 0, 60, e.deadzone, "%") { e.deadzone = it; previews.forEach { p -> p.invalidate() } }

                act.section(root, "이동할 때 판정 범위")
                previews += zoneEditor(act, root, e, e.move)

                act.section(root, "대시할 때 판정 범위")
                act.note(root, "켜면 대시 키(대시·웅크리기 대시)를 누르고 있는 동안 조이스틱이 아래 범위로 판정해요. 대시 방향만 따로 맞출 수 있어요.")
                val dashBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
                act.check(root, "대시할 때 범위 따로 쓰기", e.dashZones) {
                    e.dashZones = it; dashBox.visibility = if (it) View.VISIBLE else View.GONE
                }
                val copyBtn = Button(act).apply { text = "이동 범위를 대시 범위로 복사"; isAllCaps = false }.also { dashBox.addView(it) }
                val holder = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }.also { dashBox.addView(it) }
                previews += zoneEditor(act, holder, e, e.dash)
                copyBtn.setOnClickListener {
                    e.dash.copyFrom(e.move)
                    // 슬라이더 위치도 새 값으로 다시 그린다
                    holder.removeAllViews(); previews.removeAt(previews.size - 1)
                    previews += zoneEditor(act, holder, e, e.dash)
                }
                dashBox.visibility = if (e.dashZones) View.VISIBLE else View.GONE
                root.addView(dashBox)

                act.check(root, "조이스틱 모양 (손잡이가 손가락을 따라 움직임)", e.stick) { e.stick = it }
                act.check(root, "플로팅: 처음 누른 곳에 조이스틱이 나타남", e.floating) { e.floating = it }
                act.check(root, "4방향만 (대각선 없음)", e.fourWay) { e.fourWay = it; previews.forEach { p -> p.invalidate() } }
            }
        }

        val title = when (e.type) { Element.TYPE_DPAD -> "방향패드 설정"; Element.TYPE_SEQ -> "콤보 버튼 설정"; Element.TYPE_MACRO -> "예약 콤보 설정"; else -> "버튼 설정" }
        AlertDialog.Builder(act, THEME).setTitle(title).setView(scroll)
            .setPositiveButton("적용") { _, _ -> e.label = name.text.toString(); onApply(e) }
            .setNeutralButton("삭제") { _, _ -> onDelete() }
            .setNegativeButton("취소", null)
            .setOnDismissListener { onClose() }
            .show()
    }
}
