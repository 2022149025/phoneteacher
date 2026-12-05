package kr.dowajwo.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import kr.dowajwo.app.R
import kr.dowajwo.app.ui.theme.Action
import kr.dowajwo.app.ui.theme.Ink
import kr.dowajwo.app.ui.theme.Paper
import kr.dowajwo.app.ui.theme.Stop
import kr.dowajwo.app.ui.theme.Tokens
import kr.dowajwo.app.ui.theme.Type

enum class ButtonKind { Primary, Secondary, Stop, OnStop }

/**
 * design-policy 3장 단추. 화면 너비를 채우는 한 줄, 높이 80dp.
 * 누르면 바탕이 검정으로 바뀌고 짧게 진동한다. 물결·흐림 효과는 없다.
 */
@Composable
fun BigButton(
    text: String,
    kind: ButtonKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(Tokens.RADIUS_BUTTON.dp)

    val (bg, fg, border) = when (kind) {
        ButtonKind.Primary -> Triple(Action, Paper, null)
        ButtonKind.Secondary -> Triple(Paper, Ink, Ink)
        ButtonKind.Stop -> Triple(Stop, Paper, null)
        ButtonKind.OnStop -> Triple(Paper, Ink, Paper) // 빨강 멈춤 화면 위의 흰 단추
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.BUTTON_HEIGHT.dp)
            .background(if (pressed) Ink else bg, shape)
            .let { if (border != null) it.border(BorderStroke(Tokens.BORDER.dp, border), shape) else it }
            .clickable(interactionSource = source, indication = null, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = Type.Button, color = if (pressed) Paper else fg, textAlign = TextAlign.Center)
    }
}

/** 홈 화면의 '도와줘' 단추. 높이 220dp 이상, 말풍선 + 글자. */
@Composable
fun HelpButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.HELP_BUTTON_HEIGHT.dp)
            .background(if (pressed) Ink else Action, RoundedCornerShape(Tokens.RADIUS_HELP.dp))
            .clickable(interactionSource = source, indication = null, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            }
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(R.drawable.ic_help_bubble), contentDescription = null, modifier = Modifier.size(72.dp))
        Text("도와줘", style = Type.HelpButton, color = Paper)
    }
}
