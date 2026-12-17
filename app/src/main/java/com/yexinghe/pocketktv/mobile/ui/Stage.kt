package com.yexinghe.pocketktv.mobile.ui

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yexinghe.pocketktv.AudioRole
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ButtonDefaults as TvDefaults

internal val roleInk = Color(0xFF241D45)
internal val lavender = Color(0xFFE0D8FF)
internal val seafoam = Color(0xFFBAF3DF)
internal val television: Boolean
    @Composable get() = LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK ==
        Configuration.UI_MODE_TYPE_TELEVISION

internal val wideScreen: Boolean
    @Composable get() = LocalConfiguration.current.screenWidthDp >= 720

@Composable
internal fun Brand() {
    val color = Color(0xFF613BDA)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(31.dp)) {
            val u = size.width / 32f
            drawCircle(color)
            listOf(5, 12, 20, 13, 6).forEachIndexed { i, h ->
                val x = (7+i*4.5f)*u
                drawLine(if (i==2) Color(0xFF87F9D8) else Color.White,
                    Offset(x, (16-h/2f)*u), Offset(x, (16+h/2f)*u), 2.7f*u, StrokeCap.Round)
            }
        }
        Text("PocketKTV", fontWeight = FontWeight.ExtraBold, letterSpacing = (-.7).sp, fontSize = 20.sp)
    }
}

@Composable
internal fun Modifier.firstControl(): Modifier {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    return focusRequester(focus)
}

internal enum class Style { Primary, Soft, Quiet, Stop, Ink }

@Composable
internal fun Action(
    label: String,
    modifier: Modifier = Modifier,
    style: Style = Style.Soft,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val (bg, fg) = when (style) {
        Style.Primary -> c.primary to c.onPrimary
        Style.Ink -> roleInk to Color.White
        Style.Quiet -> Color.Transparent to c.onSurfaceVariant
        Style.Stop -> c.errorContainer to c.onErrorContainer
        Style.Soft -> c.secondaryContainer to c.onSecondaryContainer
    }
    val main = style == Style.Primary || style == Style.Ink
    val size = if (main) 17.sp else if (television) 16.sp else 15.sp
    val padding = PaddingValues(horizontal = if (style == Style.Quiet) 10.dp else 15.dp, vertical = 10.dp)
    val shape = RoundedCornerShape(16.dp)
    val button = modifier.heightIn(min = if (main) 56.dp else 48.dp)
    if (television) {
        TvButton(
            onClick = onClick, enabled = enabled, modifier = button,
            colors = TvDefaults.colors(containerColor = bg, contentColor = fg,
                focusedContainerColor = Color(0xFF84F6D4), focusedContentColor = roleInk),
            contentPadding = padding
        ) {
            androidx.tv.material3.Text(label, fontSize = size, fontWeight = FontWeight.Bold)
        }
    } else {
        var focused by remember { mutableStateOf(false) }
        Button(
            onClick = onClick, enabled = enabled, shape = shape,
            modifier = button.onFocusChanged { focused = it.isFocused }
                .then(if (focused) Modifier.border(3.dp, c.tertiary, shape) else Modifier),
            contentPadding = padding,
            colors = ButtonDefaults.buttonColors(containerColor = bg, contentColor = fg,
                disabledContainerColor = c.onSurface.copy(alpha = .10f),
                disabledContentColor = c.onSurface.copy(alpha = .48f))
        ) { Text(label, fontWeight = FontWeight.SemiBold, fontSize = size, lineHeight = 22.sp) }
    }
}

@Composable
internal fun Hint(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, color = color, fontSize = if (television) 17.sp else 15.sp, lineHeight = 22.sp)
}

@Composable
internal fun Heading(text: String) {
    Text(text, fontSize = if (television) 22.sp else 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(24.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = body
    )
}

@Composable
internal fun Stage(
    debug: Boolean, switchRole: () -> Unit, toggleDebug: () -> Unit,
    body: @Composable ColumnScope.() -> Unit
) {
    val wide = wideScreen
    val padding = if (wide) 38.dp else 20.dp
    val scroll = key(debug) { rememberScrollState() }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(scroll)
            .padding(horizontal = padding, vertical = if (wide) 22.dp else 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            Modifier.widthIn(max = if (wide) 1040.dp else 520.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (debug) {
                    Heading("调试")
                    Spacer(Modifier.weight(1f))
                    Action("返回首页", Modifier.firstControl(), onClick = toggleDebug)
                } else {
                    if (LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale >= 350) Brand()
                    else Text("KTV", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Action("切换角色", style = Style.Quiet, onClick = switchRole)
                    Action("调试", style = Style.Quiet, onClick = toggleDebug)
                }
            }
            body()
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
internal fun RoleBanner(role: AudioRole, title: String, subtitle: String, large: Boolean = false) {
    val bg = if (role == AudioRole.SENDER) lavender else seafoam
    val artSize = when {
        large -> 152.dp
        LocalConfiguration.current.screenWidthDp < 360 -> 86.dp
        else -> 108.dp
    }
    Row(
        Modifier.fillMaxWidth().background(bg, RoundedCornerShape(26.dp))
            .padding(start = if (large) 26.dp else 20.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = roleInk, fontWeight = FontWeight.ExtraBold,
                fontSize = if (large) 31.sp else 25.sp, lineHeight = if (large) 39.sp else 32.sp)
            Text(subtitle, color = roleInk.copy(alpha = .8f), fontSize = if (large) 17.sp else 15.sp, lineHeight = 22.sp)
        }
        RoleArt(role, Modifier.size(artSize))
    }
}

@Composable
internal fun SplitStage(first: @Composable ColumnScope.() -> Unit, second: @Composable ColumnScope.() -> Unit) {
    val gap = Arrangement.spacedBy(16.dp)
    if (wideScreen) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = gap, content = first)
            Column(Modifier.weight(1f), verticalArrangement = gap, content = second)
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = gap) {
            first()
            second()
        }
    }
}
