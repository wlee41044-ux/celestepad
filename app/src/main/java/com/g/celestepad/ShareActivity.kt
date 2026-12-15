package com.g.celestepad

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * GameBanana 모드를 받는 입구 (화면 없이 바로 닫힘).
 * - 브라우저·GameBanana 앱에서 "공유 → 셀레스트 매니저" (텍스트 안의 gamebanana.com/mods/번호)
 * - GameBanana 페이지의 "1-click install" 버튼 (everest:<다운로드URL>,<타입>,<번호>)
 */
class ShareActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        finish()
    }

    private fun handle(i: Intent?) {
        var modId: String? = null
        var url: String? = null

        when (i?.action) {
            Intent.ACTION_SEND -> {
                val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                modId = MOD_LINK.find(text)?.groupValues?.get(1)
            }
            Intent.ACTION_VIEW -> {
                val data = i.dataString.orEmpty()
                if (data.startsWith("everest:", ignoreCase = true)) {
                    val parts = data.substring("everest:".length).split(',').map { it.trim() }
                    url = parts.firstOrNull()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                    modId = parts.drop(1).lastOrNull { it.isNotEmpty() && it.all(Char::isDigit) }
                }
            }
        }

        if (!Perms.files(this)) {
            toast("모드를 받으려면 '모든 파일 접근' 권한이 필요해요")
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EXTRA_NOTICE, "공유 설치에는 모든 파일 접근 권한이 필요해요")
            )
            return
        }
        if (modId == null && url == null) {
            toast("GameBanana 모드 링크가 아니에요")
            return
        }

        val svc = Intent(this, ModInstallService::class.java)
        modId?.let { svc.putExtra(ModInstallService.EXTRA_MOD_ID, it) }
        url?.let { svc.putExtra(ModInstallService.EXTRA_URL, it) }
        startForegroundService(svc)
        toast("모드를 받기 시작해요 (알림에서 진행 상황 확인)")
    }

    private fun toast(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_LONG).show()

    companion object {
        private val MOD_LINK = Regex("gamebanana\\.com/mods/(\\d+)", RegexOption.IGNORE_CASE)
    }
}
