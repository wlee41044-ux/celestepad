package com.g.celestepad

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import rikka.shizuku.Shizuku

/** 모든 화면이 같이 쓰는 권한 검사·요청 */
object Perms {
    enum class P(val label: String, val button: String, val needs: String) {
        SHIZUKU(
            "Shizuku", "Shizuku 권한 요청",
            "컨트롤러 켜기, 버튼 배치 편집, \"실행할 때 컨트롤러도 같이 켜기\"",
        ),
        OVERLAY(
            "다른 앱 위에 표시", "다른 앱 위에 표시 권한 열기",
            "컨트롤러 켜기, 버튼 배치 편집, \"실행할 때 컨트롤러도 같이 켜기\"",
        ),
        FILES(
            "모든 파일 접근", "모든 파일 접근 권한 열기",
            "모드 공유 설치, Everest 설치·업데이트 예약, 설치된 모드 관리, 훅 파일 다시 쓰기, 설치 기록 보기",
        ),
        NOTIF(
            "알림", "알림 권한 허용",
            "모드 설치 진행 알림 (없어도 설치는 되지만 진행 상황이 안 보여요)",
        ),
    }

    /** 컨트롤러 기능에 필요한 권한 */
    val CONTROLLER = listOf(P.SHIZUKU, P.OVERLAY)

    fun shizukuRunning(): Boolean = try { Shizuku.pingBinder() } catch (_: Throwable) { false }

    fun shizuku(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    fun overlay(c: Context): Boolean = Settings.canDrawOverlays(c)

    fun files(c: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun notif(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun has(c: Context, p: P): Boolean = when (p) {
        P.SHIZUKU -> shizuku()
        P.OVERLAY -> overlay(c)
        P.FILES -> files(c)
        P.NOTIF -> notif(c)
    }

    fun missing(c: Context, ps: List<P>): List<P> = ps.filter { !has(c, it) }

    /** 해당 권한을 받는 화면(또는 요청 창)을 연다 */
    fun request(a: Activity, p: P) {
        try {
            when (p) {
                P.SHIZUKU -> when {
                    !Shizuku.pingBinder() -> toast(a, "Shizuku 앱에서 먼저 서비스를 시작해 주세요")
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> toast(a, "이미 허용됨")
                    Shizuku.shouldShowRequestPermissionRationale() -> toast(a, "Shizuku 앱의 '권한 관리'에서 직접 허용해 주세요")
                    else -> Shizuku.requestPermission(1)
                }
                P.OVERLAY -> a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${a.packageName}")))
                P.FILES -> openFiles(a)
                P.NOTIF -> openNotif(a)
            }
        } catch (t: Throwable) { toast(a, "권한 화면을 못 열었어요: $t") }
    }

    private fun openFiles(a: Activity) {
        if (Build.VERSION.SDK_INT < 30) {
            a.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), 3)
            return
        }
        try {
            a.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${a.packageName}")))
        } catch (_: Throwable) {
            a.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    private fun openNotif(a: Activity) {
        if (Build.VERSION.SDK_INT < 33) return
        val sp = a.getSharedPreferences("celestepad", Context.MODE_PRIVATE)
        // 처음엔 요청 창, 한 번 거절된 뒤엔 창이 안 뜨므로 앱 알림 설정으로 보낸다
        if (!sp.getBoolean("notifAsked", false) || a.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            sp.edit().putBoolean("notifAsked", true).apply()
            a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        } else {
            a.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName))
        }
    }

    private fun toast(c: Context, s: String) = Toast.makeText(c, s, Toast.LENGTH_SHORT).show()
}
