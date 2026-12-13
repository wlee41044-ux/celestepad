package com.g.celestepad

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import rikka.shizuku.Shizuku

/**
 * 홈 화면의 "셀레스트" 아이콘.
 * 누르면 셀레스트 패드 컨트롤러를 켜고, 드로이드덱 링크로 셀레스트를 바로 실행한다.
 */
class LaunchActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private var done = false
    private var listener: Shizuku.OnBinderReceivedListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)

        if (!Prefs.launchWithPad || OverlayService.running || !Settings.canDrawOverlays(this)) {
            if (Prefs.launchWithPad && !Settings.canDrawOverlays(this)) toast("다른 앱 위에 표시 권한이 없어서 컨트롤러 없이 실행해요")
            launchGame()
            return
        }

        // Shizuku 연결은 앱을 막 켰을 때 조금 늦게 올 수 있어서 잠깐 기다린다
        val l = Shizuku.OnBinderReceivedListener { h.post { startPadThenGame() } }
        listener = l
        try { Shizuku.addBinderReceivedListenerSticky(l) } catch (_: Throwable) {}
        h.postDelayed({
            if (!done) { toast("Shizuku가 꺼져 있어서 컨트롤러 없이 실행해요"); launchGame() }
        }, 1500)
    }

    private fun startPadThenGame() {
        if (done) return
        if (Injector.ready()) {
            // 컨트롤러를 켜고, 서비스가 준비되면 서비스가 게임을 실행한다
            done = true
            startForegroundService(Intent(this, OverlayService::class.java).putExtra(OverlayService.EXTRA_LAUNCH, true))
            finish()
        }
        // 권한이 아직 없으면 위의 1.5초 대기 후 컨트롤러 없이 실행된다
    }

    private fun launchGame() {
        if (done) return
        done = true
        Launcher.openGame(applicationContext)
        finish()
    }

    private fun toast(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        listener?.let { try { Shizuku.removeBinderReceivedListener(it) } catch (_: Throwable) {} }
        super.onDestroy()
    }
}
