package com.javier.pianotutor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.javier.pianotutor.midi.noteName

val PartColors = listOf(
    Color(0xFF4FC3F7), // azul
    Color(0xFFFFB74D), // naranja
    Color(0xFF81C784), // verde
    Color(0xFFBA68C8), // violeta
    Color(0xFFF06292), // rosa
    Color(0xFFFFF176), // amarillo
)

fun partColor(partId: Int): Color = PartColors[partId % PartColors.size]

val RightHandColor = Color(0xFF4FC3F7) // azul
val LeftHandColor = Color(0xFF66BB6A)  // verde

private val WHITE_INDEX = intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)
private val IS_BLACK = booleanArrayOf(false, true, false, true, false, false, true, false, true, false, true, false)

@Composable
fun FallingNotes(state: PlayerState, modifier: Modifier = Modifier) {
    val song = state.song
    val selected = state.selectedParts
    val measurer = rememberTextMeasurer(cacheSize = 96)

    // Rango de teclado según las notas visibles (octavas completas, mínimo 3).
    val (loOct, hiOct) = remember(selected) {
        val ps = song.notes.filter { it.partId in selected }.map { it.pitch }
        if (ps.isEmpty()) {
            3 to 5
        } else {
            var lo = ps.min() / 12
            var hi = ps.max() / 12
            var growUp = true
            while (hi - lo + 1 < 3) {
                if (growUp && hi < 9) hi++ else if (lo > 0) lo-- else hi++
                growUp = !growUp
            }
            lo to hi
        }
    }
    val octaves = hiOct - loOct + 1
    val whiteCount = octaves * 7

    Canvas(modifier = modifier.fillMaxSize()) {
        val pos = state.position
        val lookahead = state.lookaheadSec.toDouble()
        val w = size.width / whiteCount
        val bw = w * 0.62f
        val keyboardH = (size.height * 0.2f).coerceIn(70f, 220f)
        val fallH = size.height - keyboardH

        fun whiteIdx(p: Int) = (p / 12 - loOct) * 7 + WHITE_INDEX[p % 12]
        fun keyX(p: Int): Float =
            if (IS_BLACK[p % 12]) (whiteIdx(p) + 1) * w - bw / 2 else whiteIdx(p) * w
        fun keyW(p: Int): Float = if (IS_BLACK[p % 12]) bw else w

        // Fondo y guías verticales (más marcadas en cada Do).
        drawRect(Color(0xFF101418), size = Size(size.width, fallH))
        for (i in 0..whiteCount) {
            val isC = i % 7 == 0
            drawLine(
                color = if (isC) Color(0x40FFFFFF) else Color(0x14FFFFFF),
                start = Offset(i * w, 0f),
                end = Offset(i * w, fallH),
                strokeWidth = if (isC) 2f else 1f,
            )
        }

        fun yOf(t: Double): Float = (fallH - (t - pos) / lookahead * fallH).toFloat()

        // Líneas de compás.
        for (i in 0 until song.barStartsSec.size) {
            val t = song.barStartsSec[i]
            if (t < pos - 0.05 || t > pos + lookahead) continue
            val y = yOf(t)
            drawLine(Color(0x55FFFFFF), Offset(0f, y), Offset(size.width, y), strokeWidth = 2f)
        }

        // Notas y teclas activas.
        val active = HashMap<Int, Color>()
        val minNamePx = 6.dp.toPx()
        val lowestVisible = pos
        val highestVisible = pos + lookahead
        for (i in song.notes.indices) {
            val n = song.notes[i]
            if (n.startSec > highestVisible) break
            if (n.endSec < lowestVisible || n.partId !in selected) continue
            if (n.pitch / 12 < loOct || n.pitch / 12 > hiOct) continue
            val muted = state.isMuted(n)
            val base = if (state.isRightHand(n)) RightHandColor else LeftHandColor
            val color = if (muted) base.copy(alpha = 0.35f) else base
            val yTop = yOf(n.endSec).coerceAtLeast(0f)
            val yBottom = yOf(n.startSec).coerceAtMost(fallH)
            val x = keyX(n.pitch)
            val kw = keyW(n.pitch)
            var h = (yBottom - yTop).coerceAtLeast(5f)

            // Etiqueta: dedo (grande; algo menor en teclas negras) y/o nombre de la nota. Las notas
            // muy cortas se alargan hacia arriba lo justo para que quepa (el borde inferior sigue
            // marcando el inicio).
            val finger = if (state.showFingers) state.fingerOf(i) else 0
            val black = IS_BLACK[n.pitch % 12]
            val fingerPx = if (finger > 0) w * (if (black) 0.62f else 0.85f) else 0f
            val namePx = when {
                !state.showNames -> 0f
                finger > 0 -> fingerPx * 0.5f
                else -> w * 0.55f
            }
            var label: androidx.compose.ui.text.TextLayoutResult? = null
            if (fingerPx >= minNamePx || (finger == 0 && namePx >= minNamePx)) {
                val ink = Color.Black.copy(alpha = if (muted) 0.45f else 0.92f)
                val text = buildAnnotatedString {
                    if (finger > 0) {
                        withStyle(SpanStyle(fontSize = fingerPx.toSp(), fontWeight = FontWeight.ExtraBold)) { append("$finger") }
                        if (namePx >= minNamePx) append("\n")
                    }
                    if (namePx >= minNamePx) {
                        withStyle(SpanStyle(fontSize = namePx.toSp(), fontWeight = FontWeight.Bold)) {
                            append(noteName(n.pitch, song.keySigAt(n.startSec)))
                        }
                    }
                }
                label = measurer.measure(text, TextStyle(color = ink, textAlign = TextAlign.Center))
                h = maxOf(h, label.size.height + 6f)
            }

            drawRoundRect(
                color = color,
                topLeft = Offset(x + 1.5f, yBottom - h),
                size = Size(kw - 3f, h - 2f),
                cornerRadius = CornerRadius(6f, 6f),
            )
            if (label != null) {
                drawText(
                    label,
                    topLeft = Offset(x + (kw - label.size.width) / 2f, yBottom - 4f - label.size.height),
                )
            }
            if (n.startSec <= pos && pos < n.endSec) active[n.pitch] = color
        }

        drawKeyboard(loOct, whiteCount, w, bw, fallH, keyboardH, active, ::keyX)
    }
}

private fun DrawScope.drawKeyboard(
    loOct: Int,
    whiteCount: Int,
    w: Float,
    bw: Float,
    top: Float,
    height: Float,
    active: Map<Int, Color>,
    keyX: (Int) -> Float,
) {
    // Teclas blancas.
    for (i in 0 until whiteCount) {
        val octave = loOct + i / 7
        val pc = intArrayOf(0, 2, 4, 5, 7, 9, 11)[i % 7]
        val pitch = octave * 12 + pc
        drawRect(
            color = active[pitch] ?: Color(0xFFF2F2F2),
            topLeft = Offset(i * w, top),
            size = Size(w, height),
        )
        drawLine(Color(0xFF555555), Offset(i * w, top), Offset(i * w, top + height), strokeWidth = 1.5f)
    }
    drawLine(Color(0xFFB71C1C), Offset(0f, top), Offset(size.width, top), strokeWidth = 4f)
    // Teclas negras.
    for (i in 0 until whiteCount) {
        val octave = loOct + i / 7
        val pc = intArrayOf(0, 2, 4, 5, 7, 9, 11)[i % 7]
        if (pc == 4 || pc == 11) continue // no hay negra tras Mi ni Si
        val pitch = octave * 12 + pc + 1
        drawRect(
            color = active[pitch] ?: Color(0xFF1B1B1B),
            topLeft = Offset(keyX(pitch), top),
            size = Size(bw, height * 0.62f),
        )
    }
}
