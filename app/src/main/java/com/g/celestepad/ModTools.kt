package com.g.celestepad

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File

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
        if (!Perms.files(a)) {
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

    // ── 설치된 모드 목록 / 켜기·끄기 ───────────────────────────
    /** 훅이 게임 실행 때 내보내는 설치된 모드 목록 */
    val MODS_JSON: File get() = File(ModInstallService.DIR, "mods.json")
    /** 다음 실행 때 Mods/blacklist.txt가 될 내용 (끌 모드 파일명, 한 줄에 하나) */
    val BLACKLIST_SET: File get() = File(ModInstallService.DIR, "blacklist.set")

    data class ModEntry(
        val file: String,
        val name: String,
        val version: String,
        val deps: List<String>,
        val size: Long,
        val enabled: Boolean,
    )

    /** mods.json을 읽는다. 없거나 깨졌으면 null */
    fun readMods(): List<ModEntry>? {
        val f = MODS_JSON
        if (!f.exists()) return null
        return try {
            val arr = JSONObject(f.readText()).optJSONArray("mods") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val file = o.optString("file").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val d = o.optJSONArray("deps")
                ModEntry(
                    file = file,
                    name = o.optString("name").ifBlank { file.removeSuffix(".zip") },
                    version = o.optString("version"),
                    deps = if (d == null) emptyList() else (0 until d.length()).map { d.optString(it).trim() }.filter { it.isNotEmpty() },
                    size = o.optLong("size", 0L),
                    enabled = o.optBoolean("enabled", true),
                )
            }
        } catch (_: Throwable) { null }
    }

    fun modsJsonTime(): Long = MODS_JSON.takeIf { it.exists() }?.lastModified() ?: 0L

    /** 아직 적용 안 된 blacklist.set (없으면 null) */
    fun readBlacklistSet(): Set<String>? = try {
        BLACKLIST_SET.takeIf { it.exists() }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() && !it.startsWith("#") }?.toSet()
    } catch (_: Throwable) { null }

    /** 꺼진 모드 파일명을 줄마다 저장 (모두 켜짐이면 빈 파일) */
    fun writeBlacklistSet(off: Collection<String>): Boolean = try {
        ModInstallService.DIR.mkdirs()
        val tmp = File(ModInstallService.DIR, "blacklist.set.tmp")
        tmp.writeText(off.sorted().joinToString("") { "$it\n" })
        BLACKLIST_SET.delete()
        tmp.renameTo(BLACKLIST_SET)
    } catch (_: Throwable) { false }

    /** 다음 실행 때 들어갈 (받아 둔) 모드 zip 이름들 */
    fun pendingZips(): List<String> =
        ModInstallService.MODS.listFiles { f -> f.isFile && f.name.lowercase().endsWith(".zip") }
            ?.map { it.name }?.sorted() ?: emptyList()

    /** 게임 링크(Prefs.launchUri)를 여는 앱 = DroidDeck을 찾아서 연다 */
    fun openDroidDeck(c: Context): Boolean {
        val pm = c.packageManager
        val pkg = try {
            pm.resolveActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Prefs.launchUri)), 0)
                ?.activityInfo?.packageName?.takeIf { it != "android" }
        } catch (_: Throwable) { null }
        val launch = pkg?.let { pm.getLaunchIntentForPackage(it) }
        if (launch == null) { Toast.makeText(c, "DroidDeck 앱을 못 찾았어요", Toast.LENGTH_SHORT).show(); return false }
        return try { c.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        catch (t: Throwable) { Toast.makeText(c, "DroidDeck 열기 실패: $t", Toast.LENGTH_SHORT).show(); false }
    }

    /** Everest 설치·업데이트 예약: 훅 쓰기 + everest.request + 감시 시작 + 게임 실행 */
    fun requestEverest(a: Activity) {
        if (!Perms.files(a)) { Toast.makeText(a, "모든 파일 접근 권한이 필요해요", Toast.LENGTH_SHORT).show(); return }
        if (!ModInstallService.writeHook(a)) { Toast.makeText(a, "hook.sh 쓰기 실패", Toast.LENGTH_SHORT).show(); return }
        try {
            ModInstallService.EVEREST_REQUEST.createNewFile()
            ModInstallService.STATUS.delete()
        } catch (t: Throwable) { Toast.makeText(a, "예약 파일 만들기 실패: $t", Toast.LENGTH_SHORT).show(); return }
        a.startForegroundService(Intent(a, ModInstallService::class.java).putExtra(ModInstallService.EXTRA_WATCH, true))
        launchGame(a)
        Toast.makeText(a, "게임을 켜면서 Everest를 설치해요 (알림에서 진행 상황 확인)", Toast.LENGTH_LONG).show()
    }

    /** 대기 중인(아직 게임에 안 들어간) 모드 zip과 받다 만 파일을 지운다 */
    fun clearPending(): Int {
        var n = 0
        ModInstallService.MODS.listFiles()?.forEach { f ->
            val l = f.name.lowercase()
            if (f.isFile && (l.endsWith(".zip") || l.endsWith(".part") || l.endsWith(".broken")) && f.delete()) n++
        }
        return n
    }

    /** 훅이 지난 게임 실행 기록에서 찾은 문제 코드 (oom / crash / deps) */
    val LASTRUN: File get() = File(ModInstallService.DIR, "lastrun.txt")
    fun readLastRun(): List<String> = try {
        LASTRUN.takeIf { it.exists() }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
    } catch (_: Throwable) { emptyList() }
    fun clearLastRun() { try { LASTRUN.delete() } catch (_: Throwable) {} }

    /** 문제 해결 페이지 열기 */
    fun openTopic(c: Context, id: String) {
        c.startActivity(Intent(c, GuideActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(GuideActivity.EXTRA_REASON, "topic").putExtra(GuideActivity.EXTRA_TOPIC, id))
    }
    fun openTroubleIndex(c: Context) {
        c.startActivity(Intent(c, GuideActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(GuideActivity.EXTRA_REASON, "index"))
    }

    /** 홈 "셀레스트" 아이콘과 같은 방식으로 게임 실행 (컨트롤러 같이 켜기 설정 따름) */
    fun launchGame(c: Context) {
        c.startActivity(Intent(c, LaunchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
