package com.yexinghe.pocketktv.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import com.yexinghe.pocketktv.AudioRole

private val Ink = Color(0xFF241D45)
private val Indigo = Color(0xFF6642DE)
private val Lilac = Color(0xFFAA99FF)
private val Ice = Color(0xFFE8E3FF)
private val Mint = Color(0xFF5AE1BD)
private val Lemon = Color(0xFFFFE479)

@Composable
internal fun RoleArt(role: AudioRole, modifier: Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension / 160f
        translate((size.width - unit * 160f) / 2f, (size.height - unit * 160f) / 2f) {
            scale(unit, unit, Offset.Zero) {
                if (role == AudioRole.SENDER) microphone() else speaker()
            }
        }
    }
}

private fun DrawScope.pill(x: Float, y: Float, w: Float, h: Float, r: Float, color: Color) {
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))
}

private fun DrawScope.spark(x: Float, y: Float, r: Float, color: Color) {
    val path = Path().apply {
        moveTo(x, y-r)
        quadraticTo(x+r*.12f, y-r*.12f, x+r, y)
        quadraticTo(x+r*.12f, y+r*.12f, x, y+r)
        quadraticTo(x-r*.12f, y+r*.12f, x-r, y)
        quadraticTo(x-r*.12f, y-r*.12f, x, y-r)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.note(x: Float, y: Float, angle: Float) {
    rotate(angle, Offset(x, y)) {
        drawOval(Ink, Offset(x-9f, y-5f), Size(13f, 10f))
        pill(x, y-19f, 4f, 19f, 2f, Ink)
        drawLine(Ink, Offset(x+2f, y-18f), Offset(x+10f, y-14f), 5f, StrokeCap.Round)
    }
}

private fun DrawScope.microphone() {
    spark(37f, 37f, 13f, Color.White)
    spark(135f, 99f, 11f, Indigo)
    spark(119f, 122f, 6f, Color.White)
    drawCircle(Indigo, 3f, Offset(54f, 18f))
    note(25f, 89f, -12f)
    rotate(32f, Offset(80f, 80f)) {
        pill(64f, 57f, 32f, 85f, 13f, Ink)
        pill(67f, 58f, 26f, 80f, 10f, Indigo)
        pill(69f, 66f, 7f, 66f, 3.5f, Lilac)
        pill(81f, 93f, 9f, 19f, 4.5f, Ink)
        drawCircle(Mint, 2.8f, Offset(85.5f, 98f))
        pill(60f, 64f, 40f, 21f, 7f, Ink)
        pill(63f, 64f, 34f, 17f, 5f, Lemon)
        pill(43f, 6f, 74f, 71f, 34f, Ink)
        pill(46f, 9f, 68f, 65f, 32f, Lilac)
        pill(47f, 9f, 60f, 61f, 29f, Ice)
        for (row in 0..4) {
            val n = listOf(3, 5, 6, 6, 5)[row]
            repeat(n) { col ->
                drawCircle(Ink, 2.25f, Offset(80f + (col-(n-1)*.5f)*9f, 18f+row*7.5f))
            }
        }
        pill(42f, 52f, 76f, 12f, 6f, Ink)
        pill(45f, 55f, 70f, 6f, 3f, Color.White)
    }
}

private fun DrawScope.speaker() {
    spark(27f, 66f, 10f, Color.White)
    spark(135f, 113f, 10f, Indigo)
    note(121f, 34f, 15f)
    note(20f, 116f, -18f)
    rotate(-10f, Offset(80f, 80f)) {
        pill(38f, 17f, 84f, 126f, 16f, Ink)
        pill(41f, 20f, 78f, 120f, 13f, Indigo)
        pill(38f, 17f, 75f, 126f, 16f, Ink)
        pill(41f, 20f, 69f, 120f, 13f, Color(0xFFF5F2FF))
        pill(48f, 26f, 12f, 4f, 2f, Ink)
        drawCircle(Ink, 17f, Offset(75f, 49f))
        drawCircle(Lilac, 12f, Offset(75f, 49f))
        drawCircle(Ink, 6f, Offset(75f, 49f))
        drawCircle(Ink, 30f, Offset(75f, 101f))
        drawCircle(Indigo, 25f, Offset(75f, 101f))
        drawCircle(Lilac, 19f, Offset(75f, 101f), style=Stroke(2.4f))
        drawCircle(Ink, 13f, Offset(75f, 101f))
        drawCircle(Mint, 9f, Offset(75f, 101f))
        drawCircle(Color.White, 2.6f, Offset(73f, 98f))
        repeat(2) { i ->
            drawArc(Ink, -42f, 84f, false, Offset(99f+i*3, 59f-i*5), Size(34f+i*12, 34f+i*12),
                style=Stroke(4f, cap=StrokeCap.Round))
        }
    }
    spark(34f, 19f, 9f, Ink)
}
