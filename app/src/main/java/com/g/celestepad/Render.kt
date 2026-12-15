package com.g.celestepad

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** 플레이 화면과 편집 화면이 똑같이 그리도록 그리기 코드를 한곳에 둔다 */
object Render {
    const val U = 1; const val D = 2; const val L = 4; const val R = 8

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val tri = Paint(Paint.ANTI_ALIAS_FLAG)
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()

    fun dpad(c: Canvas, e: Element, cx: Float, cy: Float, r: Float, mask: Int,
             knobX: Float, knobY: Float, touching: Boolean, density: Float) {
        fill.color = 0x66000000
        c.drawCircle(cx, cy, r, fill)
        ring.strokeWidth = 2f * density
        ring.color = 0xCCFFFFFF.toInt()
        c.drawCircle(cx, cy, r, ring)

        // 무반응 영역 표시
        guide.strokeWidth = 1f * density
        guide.color = 0x44FFFFFF
        c.drawCircle(cx, cy, r * e.deadzone / 100f, guide)

        val a = r * 0.22f; val far = r * 0.82f; val near = r * 0.5f
        for (d in intArrayOf(U, D, L, R)) {
            path.reset()
            when (d) {
                U -> { path.moveTo(cx, cy - far); path.lineTo(cx - a, cy - near); path.lineTo(cx + a, cy - near) }
                D -> { path.moveTo(cx, cy + far); path.lineTo(cx - a, cy + near); path.lineTo(cx + a, cy + near) }
                L -> { path.moveTo(cx - far, cy); path.lineTo(cx - near, cy - a); path.lineTo(cx - near, cy + a) }
                R -> { path.moveTo(cx + far, cy); path.lineTo(cx + near, cy - a); path.lineTo(cx + near, cy + a) }
            }
            path.close()
            tri.color = if (mask and d != 0) Colors.JUMP else 0x99FFFFFF.toInt()
            c.drawPath(path, tri)
        }
        if (touching) {
            fill.color = 0x88FFFFFF.toInt()
            c.drawCircle(knobX, knobY, r * 0.22f, fill)
        }
    }

    /** 조이스틱: 받침 + 손가락을 따라가는 손잡이 */
    fun stick(c: Canvas, e: Element, bx: Float, by: Float, r: Float, mask: Int,
              knobX: Float, knobY: Float, touching: Boolean, density: Float) {
        fill.color = if (touching) 0x77000000 else 0x55000000
        c.drawCircle(bx, by, r, fill)
        ring.strokeWidth = 2f * density
        ring.color = 0xAAFFFFFF.toInt()
        c.drawCircle(bx, by, r, ring)
        guide.strokeWidth = 1f * density
        guide.color = 0x33FFFFFF
        c.drawCircle(bx, by, r * e.deadzone / 100f, guide)

        // 가장자리 작은 방향 표시 (눌린 방향은 밝게)
        val a = r * 0.1f; val far = r * 0.95f; val near = r * 0.8f
        for (d in intArrayOf(U, D, L, R)) {
            path.reset()
            when (d) {
                U -> { path.moveTo(bx, by - far); path.lineTo(bx - a, by - near); path.lineTo(bx + a, by - near) }
                D -> { path.moveTo(bx, by + far); path.lineTo(bx - a, by + near); path.lineTo(bx + a, by + near) }
                L -> { path.moveTo(bx - far, by); path.lineTo(bx - near, by - a); path.lineTo(bx - near, by + a) }
                R -> { path.moveTo(bx + far, by); path.lineTo(bx + near, by - a); path.lineTo(bx + near, by + a) }
            }
            path.close()
            tri.color = if (mask and d != 0) Colors.JUMP else 0x66FFFFFF
            c.drawPath(path, tri)
        }

        // 손잡이: 받침 안쪽으로 제한
        var kx = bx; var ky = by
        if (touching) {
            val dx = knobX - bx; val dy = knobY - by
            val dist = kotlin.math.hypot(dx, dy)
            val max = r * 0.6f
            val k = if (dist > max) max / dist else 1f
            kx = bx + dx * k; ky = by + dy * k
        }
        fill.color = if (touching) 0xDDFFFFFF.toInt() else 0x99FFFFFF.toInt()
        c.drawCircle(kx, ky, r * 0.38f, fill)
        ring.color = if (mask != 0) Colors.JUMP else 0x55000000
        c.drawCircle(kx, ky, r * 0.38f, ring)
    }

    private val oval = android.graphics.RectF()

    fun button(c: Canvas, label: String, sub: String?, cx: Float, cy: Float, r: Float,
               color: Int, pressed: Boolean, density: Float, shape: String = Element.SHAPE_CIRCLE) {
        fill.color = if (pressed) color else 0x66000000
        ring.strokeWidth = 2f * density
        ring.color = if (pressed) 0xFFFFFFFF.toInt() else (color and 0x00FFFFFF) or 0xCC000000.toInt()
        val half = shape != Element.SHAPE_CIRCLE
        if (!half) {
            c.drawCircle(cx, cy, r, fill)
            c.drawCircle(cx, cy, r, ring)
        } else {
            // 반원: 원래 원의 중심(평평한 변의 가운데)에서 볼록한 쪽 절반
            val (ox, oy) = Element.halfOffset(shape, r)
            val ccx = cx + ox; val ccy = cy + oy
            oval.set(ccx - r, ccy - r, ccx + r, ccy + r)
            val start = when (shape) {
                Element.SHAPE_HALF_UP -> 180f
                Element.SHAPE_HALF_DOWN -> 0f
                Element.SHAPE_HALF_LEFT -> 90f
                else -> 270f
            }
            path.reset(); path.addArc(oval, start, 180f); path.close()
            c.drawPath(path, fill)
            c.drawPath(path, ring)
        }

        // 반원은 글자 자리가 좁다 (위/아래 볼록은 높이가, 왼/오른쪽 볼록은 너비가 반)
        val tall = shape == Element.SHAPE_HALF_LEFT || shape == Element.SHAPE_HALF_RIGHT
        val boxW = if (tall) r else 2f * r
        val scale = if (half) 0.75f else 1f
        text.color = if (pressed) 0xFF1A1A2E.toInt() else 0xFFFFFFFF.toInt()
        text.textSize = (r * 0.5f * scale).coerceAtMost(boxW / (label.length.coerceAtLeast(2) * 0.6f))
        val hasSub = !sub.isNullOrEmpty() && r > 22f * density
        val ty = if (hasSub) cy + text.textSize * 0.15f - (if (half && !tall) r * 0.08f else 0f) else cy + text.textSize * 0.35f
        c.drawText(label, cx, ty, text)
        if (hasSub) {
            small.color = if (pressed) 0xCC1A1A2E.toInt() else 0xCCFFFFFF.toInt()
            small.textSize = r * 0.28f * scale
            val sy = if (half && !tall) cy + r * 0.32f else cy + r * 0.58f
            c.drawText(sub!!, cx, sy, small)
        }
    }

    /** 요소 하나를 상태 없이(편집 화면용) 그리기 */
    fun preview(c: Canvas, e: Element, cx: Float, cy: Float, r: Float, density: Float) {
        when (e.type) {
            Element.TYPE_DPAD ->
                if (e.stick) stick(c, e, cx, cy, r, 0, cx, cy, false, density)
                else dpad(c, e, cx, cy, r, 0, cx, cy, false, density)
            Element.TYPE_SEQ -> button(c, e.label, "▶ " + e.stepLabel(0), cx, cy, r, e.color, false, density, e.shape)
            Element.TYPE_MACRO -> button(c, e.label, e.macroText(), cx, cy, r, e.color, false, density, e.shape)
            else -> button(c, e.label, if (Prefs.showKeys) Tokens.join(e.keys) else null, cx, cy, r, e.color, false, density, e.shape)
        }
    }
}
