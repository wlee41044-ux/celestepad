package com.g.celestepad

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** MainActivity와 GuideActivity가 같이 쓰는 모드 설치 도구 */
object ModTools {
    /** 스팀 → 셀레스트 → 속성 → 실행 옵션 */
    const val LAUNCH_OPTION =
        "DOTNET_EnableWriteXorExecute=0 DOTNET_GCHeapHardLimit=0x60000000 bash -c 'h=~/Storage/Download/CelestePad/hook.sh; [ -f \"\$h\" ] && bash \"\$h\"; exec \"\$@\"' _ %command%"

    fun copyLaunchOption(c: Context) {
        c.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("셀레스트 실행 옵션", LAUNCH_OPTION))
        Toast.makeText(c, "스팀 → 셀레스트 → 속성 → 실행 옵션에 붙여 넣으세요", Toast.LENGTH_LONG).show()
    }

    /** hook.log 마지막 n줄 */
    fun readLogTail(lines: Int = 80): String {
        val f = ModInstallService.LOG
        return try {
            if (f.exists()) f.readLines().takeLast(lines).joinToString("\n").ifBlank { "(비어 있음)" }
            else "아직 기록이 없어요.\n스팀 실행 옵션을 넣고 게임을 한 번 실행하면 생겨요."
        } catch (t: Throwable) { "읽기 실패: $t" }
    }

    fun showLog(a: Activity) {
        if (!ModInstallService.hasAllFiles(a)) {
            Toast.makeText(a, "모든 파일 접근 권한이 필요해요", Toast.LENGTH_SHORT).show(); return
        }
        val pad = (16 * a.resources.displayMetrics.density).toInt()
        val tv = TextView(a).apply {
            text = readLogTail(); textSize = 12f; typeface = Typeface.MONOSPACE
            setTextIsSelectable(true); setPadding(pad, pad / 2, pad, pad / 2)
        }
        val sv = ScrollView(a).apply { addView(tv) }
        AlertDialog.Builder(a).setTitle("설치 기록 (hook.log)").setView(sv)
            .setPositiveButton("닫기", null).show()
        sv.post { sv.fullScroll(View.FOCUS_DOWN) }
    }
}
