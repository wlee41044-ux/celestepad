package com.g.celestepad

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** 설정된 링크(기본: 드로이드덱 셀레스트)로 게임을 연다 */
object Launcher {
    fun openGame(ctx: Context): Boolean {
        return try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Prefs.launchUri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, "이 링크를 여는 앱이 없어요: ${Prefs.launchUri}", Toast.LENGTH_LONG).show(); false
        } catch (t: Throwable) {
            Toast.makeText(ctx, "게임 실행 실패: $t", Toast.LENGTH_LONG).show(); false
        }
    }
}
