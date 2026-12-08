package kr.dowajwo.app.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kr.dowajwo.app.R
import kr.dowajwo.app.session.EntryPoint
import kr.dowajwo.app.session.HelpSession
import kr.dowajwo.app.session.LocalVoice
import kr.dowajwo.app.session.StartHelpActivity

/**
 * F5 상단 바로 시작 (design-policy 8-1장).
 * 화면 맨 위를 내리면 보이는 빠른 설정 판의 '폰선생' 칸.
 * 누르면 판이 닫히고, 막혀 있던 화면 그대로 도움을 시작한다.
 * 칸의 색·글자 크기는 휴대폰이 정한다. 모양(말풍선)과 이름("폰선생")만 앱과 같게 맞춘다.
 */
class HelpTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val active = HelpSession.state.value.isActive
        tile.label = getString(R.string.tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_help_bubble)
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = getString(if (active) R.string.tile_subtitle_active else R.string.tile_subtitle_idle)
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (HelpSession.state.value.isActive) {
            LocalVoice.say("지금 도와드리고 있어요.")
            return
        }
        if (isLocked) {
            LocalVoice.say("휴대폰 잠금을 먼저 풀어 주세요.")
            unlockAndRun { launchHelp() }
        } else {
            launchHelp()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchHelp() {
        val intent = StartHelpActivity.intent(this, EntryPoint.Tile)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
