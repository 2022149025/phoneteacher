package kr.dowajwo.app.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.dowajwo.app.data.Consent
import kr.dowajwo.app.session.LocalVoice
import kr.dowajwo.app.session.SessionState
import kr.dowajwo.app.ui.components.BigButton
import kr.dowajwo.app.ui.components.ButtonKind
import kr.dowajwo.app.ui.components.HelpButton
import kr.dowajwo.app.ui.theme.Paper
import kr.dowajwo.app.ui.theme.Tokens
import kr.dowajwo.app.ui.theme.Type

/** design-policy 4장: 한 화면 한 가지 일. 위에 제목, 아래 엄지 닿는 곳에 단추. */
@Composable
private fun ScreenFrame(
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Paper)
            .safeDrawingPadding()
            .padding(horizontal = Tokens.SCREEN_PADDING_H.dp, vertical = Tokens.SCREEN_PADDING_V.dp),
    ) {
        // 글자를 200%로 키운 휴대폰에서도 잘리지 않도록 본문만 스크롤을 허용한다.
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Tokens.GAP.dp),
        ) { content() }
        Spacer(Modifier.height(Tokens.GAP.dp))
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.BUTTON_GAP.dp)) { actions() }
    }
}

@Composable
fun HomeScreen(state: SessionState, onHelp: () -> Unit, onStop: () -> Unit) {
    if (state.isActive) {
        ScreenFrame(actions = { BigButton("그만할래요", ButtonKind.Stop, onStop) }) {
            Text("화면을 같이\n보는 중이에요", style = Type.Title)
            Text("막힌 화면으로 돌아가서\n안내를 따라 해 보세요.", style = Type.Body)
        }
    } else {
        ScreenFrame(actions = { HelpButton(onHelp) }) {
            Text("막히셨어요?", style = Type.Title)
            Text("아래 파란 단추를 누르고\n말로 물어보세요.", style = Type.Body)
        }
    }
}

private data class ConsentCopy(val title: String, val why: String, val allow: String)

private fun copyFor(step: Consent): ConsentCopy = when (step) {
    Consent.Microphone -> ConsentCopy(
        title = "목소리를 들어도\n될까요?",
        why = "말로 물어보시면 알아듣고 대답해 드리려면 목소리를 들어야 해요.",
        allow = "허락할게요",
    )
    Consent.ScreenReading -> ConsentCopy(
        title = "화면을 같이\n봐도 될까요?",
        why = "어디를 누를지 동그라미로 알려 드리려면 화면에 있는 글자와 단추를 읽어야 해요. 비밀번호와 계좌번호는 읽지 않고 가려요.",
        allow = "켜러 갈게요",
    )
    Consent.Notifications -> ConsentCopy(
        title = "알림을 보여 드려도\n될까요?",
        why = "도와드리는 동안 위쪽에 '화면을 같이 보는 중'이라고 알려 드려요.",
        allow = "허락할게요",
    )
    Consent.QuickTile -> ConsentCopy(
        title = "위쪽에 '폰선생' 칸을\n넣을까요?",
        why = if (Build.VERSION.SDK_INT >= 33)
            "화면 맨 위를 손가락으로 내리면 '폰선생' 칸이 보여요. 막힌 화면에서 바로 누르시면 돼요."
        else
            "화면 맨 위를 내렸을 때 '폰선생' 칸이 보이게, 도와드리는 분이 넣어 드릴게요.",
        allow = if (Build.VERSION.SDK_INT >= 33) "넣을게요" else "알겠어요",
    )
}

/** design-policy 8장: 허락 하나에 한 화면, 왜 필요한지 + 언제든 끌 수 있음, 음성으로도 읽어 줌. */
@Composable
fun ConsentScreen(step: Consent, index: Int, total: Int, onAllow: () -> Unit, onLater: () -> Unit) {
    val copy = copyFor(step)
    LaunchedEffect(step) {
        LocalVoice.say("${copy.title.replace('\n', ' ')} ${copy.why} 언제든 끌 수 있어요.")
    }
    ScreenFrame(
        actions = {
            BigButton(copy.allow, ButtonKind.Primary, onAllow)
            BigButton("나중에 할게요", ButtonKind.Secondary, onLater)
        },
    ) {
        Text("${total}개 중 ${index}번째", style = Type.Small)
        Text(copy.title, style = Type.Title)
        Text(copy.why, style = Type.Body)
        Text("언제든 끌 수 있어요.", style = Type.Body)
    }
}
