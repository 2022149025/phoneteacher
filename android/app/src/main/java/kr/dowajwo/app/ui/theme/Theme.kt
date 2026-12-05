package kr.dowajwo.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

val Paper = Color(Tokens.PAPER)
val Ink = Color(Tokens.INK)
val Action = Color(Tokens.ACTION)
val Stop = Color(Tokens.STOP)
val Line = Color(Tokens.LINE)

/** design-policy 2장 글자 표. 기본 글꼴, 400 미만 굵기·기울임꼴 없음. */
object Type {
    val Title = TextStyle(fontSize = Tokens.TEXT_TITLE.sp, fontWeight = FontWeight.Bold, lineHeight = 1.3.em, color = Ink)
    val Guide = TextStyle(fontSize = Tokens.TEXT_GUIDE.sp, fontWeight = FontWeight.Medium, lineHeight = 1.5.em, color = Ink)
    val Body = TextStyle(fontSize = Tokens.TEXT_BODY.sp, fontWeight = FontWeight.Medium, lineHeight = 1.5.em, color = Ink)
    val Small = TextStyle(fontSize = Tokens.TEXT_MIN.sp, fontWeight = FontWeight.Medium, lineHeight = 1.5.em, color = Ink)
    val Button = TextStyle(fontSize = Tokens.TEXT_BUTTON.sp, fontWeight = FontWeight.Bold, lineHeight = 1.2.em)
    val HelpButton = TextStyle(fontSize = Tokens.TEXT_HELP.sp, fontWeight = FontWeight.Bold, lineHeight = 1.1.em)
}

/** 언제나 밝은 화면 하나만 쓴다(다크 모드 없음). 그림자·물결 효과 없음. */
@Composable
fun DowajwoTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = Action, onPrimary = Paper,
        secondary = Ink, onSecondary = Paper,
        error = Stop, onError = Paper,
        background = Paper, onBackground = Ink,
        surface = Paper, onSurface = Ink,
        surfaceVariant = Paper, onSurfaceVariant = Ink,
        outline = Line,
    )
    MaterialTheme(colorScheme = colors, content = content)
}
