package com.g.celestepad

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.LinkedBlockingQueue
import java.util.zip.ZipFile

/**
 * GameBanana 모드를 폰의 Download/CelestePad/mods/ 에 받아 두고 셀레스트를 실행한다.
 * 실제로 게임 Mods 폴더에 넣는 일은 드로이드덱 안에서 hook.sh(스팀 실행 옵션)가 한다.
 * 그 진행 상황은 hook.sh가 status.txt에 쓰고, 여기서 1초마다 읽어 알림으로 보여 준다.
 */
class ModInstallService : Service() {

    private data class Job(val modId: String?, val url: String?, val watchOnly: Boolean) {
        val key get() = modId ?: url
    }
    private data class GbFile(val url: String, val name: String)

    private val queue = LinkedBlockingQueue<Job>()
    @Volatile private var worker: Thread? = null
    private lateinit var nm: NotificationManager
    private var lastNotify = 0L
    // 중복 방지: 지금 받는 모드, 이번 작업에서 "이미 설치됨"으로 건너뛴 파일 수, 설치된 파일 이름들
    @Volatile private var currentKey: String? = null
    private var skippedInstalled = 0
    private var installedFiles: Set<String> = emptySet()
    private var lastStartId = 0
    // 감시 중에 "다시 실행"이 오면 새로 줄 세우지 않고 기다리는 시간을 처음부터 다시 잰다
    @Volatile private var watching = false
    @Volatile private var watchRestart = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "모드 설치", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = build("모드 설치", "준비 중…", ongoing = true)
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(ID_PROGRESS, n)

        val modId = intent?.getStringExtra(EXTRA_MOD_ID)
        val url = intent?.getStringExtra(EXTRA_URL)
        val watch = intent?.getBooleanExtra(EXTRA_WATCH, false) == true
        if (watch && modId == null && url == null && watching) watchRestart = true
        else if (modId != null || url != null || watch) {
            val job = Job(modId, url, watch)
            if (!watch && (job.key == currentKey || queue.any { it.key == job.key })) toastMain("이미 받고 있는 모드예요")
            else queue.add(job)
        }

        synchronized(this) {
            lastStartId = startId
            if (worker == null) {
                worker = Thread({ runQueue() }, "mod-install").also { it.start() }
            } else if (modId != null || url != null) {
                toastMain("앞의 작업이 끝나면 이어서 받을게요")
            }
        }
        return START_NOT_STICKY
    }

    private fun runQueue() {
        try {
            while (true) {
                val job = queue.poll() ?: break
                if (!Perms.files(this)) {
                    finalNote("모드 설치 실패", "모든 파일 접근 권한이 필요해요. 눌러서 해결 방법 보기", guidePi("error", "모든 파일 접근 권한이 필요해요"))
                    queue.clear(); break
                }
                if (job.watchOnly) { watchStatus(); continue }

                currentKey = job.key
                val ok = try { download(job) } catch (t: Throwable) {
                    val m = t.message ?: t.javaClass.simpleName
                    finalNote("모드 받기 실패", "$m\n눌러서 해결 방법 보기", guidePi("error", m)); false
                } finally { currentKey = null }
                // 대기 중인 다운로드가 더 있으면 다 받은 다음 한 번만 게임을 켠다
                if (queue.any { !it.watchOnly }) continue
                if (ok || pendingCount() > 0) launchAndWatch()
            }
        } finally {
            synchronized(this) {
                if (queue.isEmpty()) {
                    worker = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(lastStartId)
                } else {
                    worker = Thread({ runQueue() }, "mod-install").also { it.start() }
                }
            }
        }
    }

    // ── (a)(b) 파일 목록 → (c) 다운로드 ─────────────────────────
    private fun download(job: Job): Boolean {
        writeHook(this)
        MODS.mkdirs()
        var title = job.modId?.let { "모드 $it" } ?: "모드"
        progress(title, "파일 목록 확인 중…")

        val files: List<GbFile>
        if (job.url != null) {
            if (job.modId != null) try { fetchList(job.modId).first?.let { title = it } } catch (_: Throwable) {}
            files = listOf(GbFile(job.url, ""))
        } else {
            val (name, list) = fetchList(job.modId!!)
            name?.let { title = it }
            if (list.isEmpty()) {
                finalNote("$title 받기 실패", "받을 zip 파일을 못 찾았어요 · 눌러서 해결 방법 보기", guidePi("error", "받을 zip 파일을 못 찾았어요")); return false
            }
            files = list
        }

        // 마지막 게임 실행 때 이미 Mods에 있던 파일은 다시 받지 않는다
        installedFiles = ModTools.readMods()?.map { it.file.lowercase() }?.toSet() ?: emptySet()
        skippedInstalled = 0
        var okCount = 0
        val fails = ArrayList<String>()
        files.forEachIndexed { i, f ->
            val label = "${i + 1}/${files.size}"
            val err = downloadOne(title, label, f)
            if (err == null) okCount++ else fails.add(err)
        }
        if (fails.isNotEmpty()) {
            val m = fails.joinToString("\n")
            finalNote("$title: ${fails.size}개 실패", "$m\n눌러서 해결 방법 보기", guidePi("error", m))
        }
        if (fails.isEmpty() && okCount > 0 && okCount == skippedInstalled) {
            finalNote("$title", "이미 설치돼 있어요 (같은 버전). 눌러서 설치된 모드 보기", openMods())
            return false
        }
        return okCount - skippedInstalled > 0
    }

    /** (이름, 파일 목록) — 두 API를 차례로 시도 */
    private fun fetchList(id: String): Pair<String?, List<GbFile>> {
        val urls = listOf(
            "https://gamebanana.com/apiv11/Mod/$id?_csvProperties=_aFiles,_sName",
            "https://api.gamebanana.com/Core/Item/Data?itemtype=Mod&itemid=$id&fields=name,Files().aFiles()",
        )
        var lastErr: Throwable? = null
        for (u in urls) {
            try {
                val text = getText(u)
                val root: Any = text.trim().let { if (it.startsWith("[")) JSONArray(it) else JSONObject(it) }
                val name = when (root) {
                    is JSONObject -> root.optString("_sName").takeIf { it.isNotBlank() }
                    is JSONArray -> (root.opt(0) as? String)?.takeIf { it.isNotBlank() }
                    else -> null
                }
                val raw = ArrayList<JSONObject>()
                collectFiles(root, raw)
                if (raw.isEmpty()) continue
                return name to pickFiles(raw)
            } catch (t: Throwable) { lastErr = t }
        }
        if (lastErr != null) throw RuntimeException("파일 목록을 못 가져왔어요 (${lastErr.message})")
        return null to emptyList()
    }

    private fun collectFiles(o: Any?, out: MutableList<JSONObject>) {
        when (o) {
            is JSONObject -> {
                if (o.has("_sFile") && o.has("_sDownloadUrl")) { out.add(o); return }
                for (k in o.keys()) collectFiles(o.opt(k), out)
            }
            is JSONArray -> for (i in 0 until o.length()) collectFiles(o.opt(i), out)
        }
    }

    private fun pickFiles(raw: List<JSONObject>): List<GbFile> {
        val oldWord = Regex("\\bold\\b", RegexOption.IGNORE_CASE)
        val best = LinkedHashMap<String, Pair<Long, GbFile>>()
        for (f in raw) {
            val name = f.optString("_sFile")
            if (!name.lowercase().endsWith(".zip")) continue
            if (oldWord.containsMatchIn(f.optString("_sDescription"))) continue
            val base = name.lowercase().removeSuffix(".zip").substringBefore("_")
            val t = f.optLong("_tsDateAdded", 0L)
            val cur = best[base]
            if (cur == null || t > cur.first) best[base] = t to GbFile(f.optString("_sDownloadUrl"), name)
        }
        return best.values.map { it.second }
    }

    /** 성공하면 null, 실패하면 이유 */
    private fun downloadOne(title: String, label: String, f: GbFile): String? {
        var lastErr = "알 수 없는 오류"
        for (attempt in 1..3) {
            try {
                return fetchFile(title, label, f)
            } catch (t: Throwable) {
                lastErr = t.message ?: t.javaClass.simpleName
                progress(title, "받는 중 $label · 다시 시도 ($attempt/3)…")
                Thread.sleep(2000L * attempt)
            }
        }
        return "${f.name.ifBlank { f.url }}: $lastErr"
    }

    /** 이미 Mods에 같은 파일이 있으면 true (받지 않음) */
    private fun alreadyInstalled(name: String): Boolean =
        name.lowercase() in installedFiles && !File(MODS, name).exists()

    /** 같은 모드(파일명 앞부분이 같은)의 다른 버전 대기 파일은 지운다 → 새로 받은 것만 남김 */
    private fun dropOtherPending(name: String) {
        val base = groupKey(name)
        MODS.listFiles()?.forEach { f ->
            val n = f.name.removeSuffix(".part")
            if (n != name && n.lowercase().endsWith(".zip") && groupKey(n) == base) f.delete()
        }
    }

    private fun groupKey(n: String) = n.lowercase().removeSuffix(".zip").substringBefore("_")

    private fun fetchFile(title: String, label: String, f: GbFile): String? {
        var name = safeName(f.name)
        if (name.isNotBlank() && alreadyInstalled(name)) {
            progress(title, "받는 중 $label · 이미 설치됨: $name"); skippedInstalled++; return null
        }
        var part = if (name.isNotBlank()) File(MODS, "$name.part") else null
        val resumeFrom = part?.takeIf { it.exists() }?.length() ?: 0L

        val conn = open(f.url, if (resumeFrom > 0) resumeFrom else -1)
        try {
            val code = conn.responseCode
            if (code == 416 && part != null) { part.delete(); throw RuntimeException("이어받기 실패, 처음부터 다시") }
            if (code != 200 && code != 206) throw RuntimeException("서버 응답 $code")

            if (name.isBlank()) {
                name = safeName(fileNameFrom(conn))
                part = File(MODS, "$name.part")
                if (alreadyInstalled(name)) {
                    progress(title, "받는 중 $label · 이미 설치됨: $name"); skippedInstalled++; return null
                }
            }
            val dest = File(MODS, name)
            val append = code == 206 && resumeFrom > 0 && part!!.exists()
            val len = conn.contentLengthLong
            val total = if (len > 0) (if (append) resumeFrom + len else len) else -1L

            if (!append && dest.exists() && total > 0 && dest.length() == total) {
                progress(title, "받는 중 $label · 이미 있음: $name")
                dropOtherPending(name)
                return null
            }

            var done = if (append) resumeFrom else 0L
            conn.inputStream.use { input ->
                FileOutputStream(part!!, append).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        done += r
                        showBytes(title, label, done, total)
                    }
                }
            }
            if (total > 0 && done < total) throw RuntimeException("받다가 끊겼어요 (${mb(done)}/${mb(total)}MB)")

            if (!isValidZip(part!!)) {
                part.delete()
                return "$name: 받은 파일이 깨졌어요"
            }
            dest.delete()
            if (!part.renameTo(dest)) { part.delete(); return "$name: 저장 실패" }
            dropOtherPending(name)
            return null
        } finally {
            conn.disconnect()
        }
    }

    private fun showBytes(title: String, label: String, done: Long, total: Long) {
        val now = System.currentTimeMillis()
        if (now - lastNotify < 500) return
        lastNotify = now
        val text = if (total > 0) "받는 중 $label · ${mb(done)}/${mb(total)}MB · ${done * 100 / total}%"
        else "받는 중 $label · ${mb(done)}MB"
        val n = builder(title, text, true).apply {
            if (total > 0) setProgress(1000, (done * 1000 / total).toInt(), false) else setProgress(0, 0, true)
        }.build()
        nm.notify(ID_PROGRESS, n)
    }

    private fun mb(b: Long) = b / (1024 * 1024)

    private fun isValidZip(f: File): Boolean = try {
        ZipFile(f).use { z -> z.entries().hasMoreElements() }
    } catch (_: Throwable) { false }

    /** 리다이렉트를 직접 따라간다 (http↔https 넘나드는 것도) */
    private fun open(start: String, rangeFrom: Long): HttpURLConnection {
        var url = start
        repeat(10) {
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20000
                readTimeout = 60000
                setRequestProperty("User-Agent", "CelestePad")
                if (rangeFrom > 0) setRequestProperty("Range", "bytes=$rangeFrom-")
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw RuntimeException("리다이렉트 주소 없음")
                c.disconnect()
                url = URL(URL(url), loc).toString()
            } else return c
        }
        throw RuntimeException("리다이렉트가 너무 많아요")
    }

    private fun getText(url: String): String {
        val c = open(url, -1)
        try {
            if (c.responseCode != 200) throw RuntimeException("서버 응답 ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun fileNameFrom(c: HttpURLConnection): String {
        val cd = c.getHeaderField("Content-Disposition")
        var n: String? = null
        if (cd != null) {
            Regex("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let {
                n = try { URLDecoder.decode(it.groupValues[1].trim(), "UTF-8") } catch (_: Throwable) { null }
            }
            if (n.isNullOrBlank()) Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(cd)?.let {
                n = it.groupValues[1].trim()
            }
        }
        if (n.isNullOrBlank()) n = c.url.path.substringAfterLast('/')
        if (n.isNullOrBlank()) n = "mod_${System.currentTimeMillis()}"
        return if (n!!.lowercase().endsWith(".zip")) n!! else "$n.zip"
    }

    private fun safeName(n: String) = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim()

    // ── (d) 게임 실행 → (e) 감시 ─────────────────────────────────
    private fun launchAndWatch() {
        writeHook(this)
        STATUS.delete()
        try {
            startActivity(Intent(this, LaunchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {}
        watchStatus()
    }

    private fun watchStatus() {
        watching = true
        try { watchLoop() } finally { watching = false; watchRestart = false }
    }

    private fun showWaiting() =
        progress("게임이 켜지면 모드가 들어가요", "게임이 안 켜지면 이 알림을 눌러 주세요", guidePi("waiting"))

    private fun watchLoop() {
        showWaiting()
        var start = System.currentTimeMillis()
        var seenAt = 0L
        var last = ""
        while (true) {
            if (watchRestart) {
                watchRestart = false
                start = System.currentTimeMillis(); seenAt = 0L; last = ""
                showWaiting()
            }
            val now = System.currentTimeMillis()
            val s = try { if (STATUS.exists()) STATUS.readText().trim() else null } catch (_: Throwable) { null }
            if (s != null) {
                if (seenAt == 0L) seenAt = now
                when {
                    s == "done" -> {
                        finalNote("모드 설치 완료!", "게임에서 '빠진 모드 설치'가 뜨면 눌러 주세요 · 눌러서 설치된 모드 보기", openMods())
                        lastRunNote(); return
                    }
                    s.startsWith("error:") -> {
                        val msg = s.removePrefix("error:").trim()
                        finalNote("모드 설치 오류", "$msg\n눌러서 해결 방법 보기", guidePi("error", msg)); return
                    }
                    s != last && s.isNotEmpty() -> { last = s; progress("모드 설치", s, openMain()) }
                }
                if (now - seenAt > 20 * 60_000L) {
                    finalNote("모드 설치 확인 시간 초과", "20분 동안 끝나지 않았어요. 눌러서 기록 보기", guidePi("error", "20분 동안 설치가 끝나지 않았어요 (마지막 상태: $last)"))
                    return
                }
            } else if (seenAt == 0L && now - start > 5 * 60_000L) {
                finalNote("게임이 아직 안 켜졌어요", "눌러서 해결 방법 보기", guidePi("timeout")); return
            }
            Thread.sleep(1000)
        }
    }

    // ── 알림 ───────────────────────────────────────────────────
    private fun builder(title: String, text: String, ongoing: Boolean, pi: PendingIntent? = null) =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(ongoing)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi ?: openMain())

    private fun build(title: String, text: String, ongoing: Boolean) = builder(title, text, ongoing).build()

    private fun progress(title: String, text: String, pi: PendingIntent? = null) {
        lastNotify = System.currentTimeMillis()
        nm.notify(ID_PROGRESS, builder(title, text, true, pi).build())
    }

    /** 훅이 지난 게임 실행에서 문제(메모리 부족 등)를 찾았으면 따로 알려 준다 */
    private fun lastRunNote() {
        val c = ModTools.readLastRun().firstOrNull() ?: return
        val t = Troubles.forLastRun(c) ?: return
        val i = Intent(this, GuideActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(GuideActivity.EXTRA_REASON, "topic").putExtra(GuideActivity.EXTRA_TOPIC, t.id)
        val pi = PendingIntent.getActivity(this, 26, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(ID_LASTRUN, builder("지난번 게임에서 문제가 있었어요", "${Troubles.lastRunLabel(c)} · 눌러서 해결 방법 보기", false, pi).build())
    }

    private fun finalNote(title: String, text: String, pi: PendingIntent) {
        nm.notify(ID_RESULT, builder(title, text, false, pi).build())
    }

    private fun openMain() = PendingIntent.getActivity(
        this, 20, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun openMods() = PendingIntent.getActivity(
        this, 25, Intent(this, ModsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun guidePi(reason: String, msg: String? = null): PendingIntent {
        val i = Intent(this, GuideActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(GuideActivity.EXTRA_REASON, reason)
        msg?.let { i.putExtra(GuideActivity.EXTRA_MSG, it) }
        val code = when (reason) { "waiting" -> 22; "timeout" -> 23; else -> 24 }
        return PendingIntent.getActivity(this, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun toastMain(s: String) = android.os.Handler(mainLooper).post {
        android.widget.Toast.makeText(applicationContext, s, android.widget.Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_MOD_ID = "modId"
        const val EXTRA_URL = "directUrl"
        const val EXTRA_WATCH = "watchOnly"
        private const val CHANNEL = "mods"
        private const val ID_PROGRESS = 40
        private const val ID_RESULT = 41
        private const val ID_LASTRUN = 42

        @Suppress("DEPRECATION")
        val DIR: File get() = File(Environment.getExternalStorageDirectory(), "Download/CelestePad")
        val MODS: File get() = File(DIR, "mods")
        val STATUS: File get() = File(DIR, "status.txt")
        val LOG: File get() = File(DIR, "hook.log")
        val EVEREST_REQUEST: File get() = File(DIR, "everest.request")

        /** 앱 안의 hook.sh를 Download/CelestePad/hook.sh에 덮어쓴다 */
        fun writeHook(c: Context): Boolean = try {
            DIR.mkdirs(); MODS.mkdirs()
            val f = File(DIR, "hook.sh")
            c.assets.open("hook.sh").use { input -> FileOutputStream(f).use { input.copyTo(it) } }
            f.setExecutable(true, false)
            true
        } catch (_: Throwable) { false }

        /**
         * 폰에 있는 hook.sh가 앱 안의 것과 다르면(예전 버전·없음) 새로 쓴다.
         * 앱을 업데이트해도 hook.sh는 그대로라서, 새 기능(모드 목록 등)이 안 돌던 문제를 막는다.
         * 새로 썼으면 true
         */
        fun ensureHook(c: Context): Boolean = try {
            val f = File(DIR, "hook.sh")
            val want = c.assets.open("hook.sh").use { it.readBytes() }
            if (f.exists() && f.readBytes().contentEquals(want)) false else writeHook(c)
        } catch (_: Throwable) { false }

        fun pendingCount(): Int = MODS.listFiles { f -> f.isFile && f.name.lowercase().endsWith(".zip") }?.size ?: 0
    }
}
