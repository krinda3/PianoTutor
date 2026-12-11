package com.javier.pianotutor.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.javier.pianotutor.audio.PianoSynth
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val NOTE_NAMES = arrayOf("Do", "Do#", "Re", "Re#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si")
private fun pitchName(p: Int) = NOTE_NAMES[p % 12] + (p / 12 - 1)

private val SPEED_PRESETS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f)
private const val MIN_SPEED = 0.25f
private const val MAX_SPEED = 2f

private fun formatTime(sec: Double): String {
    val s = sec.roundToInt()
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun PlayerScreen(state: PlayerState, onBack: () -> Unit) {
    var stage by remember { mutableStateOf(false) }
    var soundOn by remember { mutableStateOf(true) }

    // Sintetizador de piano ligado a este reproductor.
    val synth = remember { PianoSynth() }
    DisposableEffect(synth) {
        synth.start()
        onDispose {
            state.pause()
            state.sink = null
            synth.release()
        }
    }
    LaunchedEffect(soundOn) { state.sink = if (soundOn) synth else null }

    // Reloj de reproducción.
    LaunchedEffect(state.playing) {
        if (!state.playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            state.advance((now - last) / 1_000_000_000.0)
            last = now
        }
    }

    if (stage) {
        StageScreen(state, onExit = { state.pause(); stage = false })
    } else {
        SetupScreen(
            state = state,
            soundOn = soundOn,
            onSoundChange = { soundOn = it },
            onBack = onBack,
            onPlay = { stage = true },
        )
    }
}

// ---------------------------------------------------------------- Escenario (horizontal)

@Composable
private fun StageScreen(state: PlayerState, onExit: () -> Unit) {
    val view = LocalView.current
    val activity = view.context as? Activity

    // Horizontal, pantalla completa y encendida mientras se toca.
    DisposableEffect(activity) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Esperar a que termine el giro de pantalla antes de empezar.
    LaunchedEffect(Unit) {
        delay(700)
        if (!state.playing) state.togglePlay()
    }

    BackHandler(onBack = onExit)

    Column(modifier = Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
        // Barra superior con espacio propio: no tapa las notas.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BarButton("↩ Volver", onExit)
            BarButton(if (state.playing) "⏸ Pausa" else "▶ Seguir") { state.togglePlay() }
            BarButton("⏮ Inicio") { state.stop(); state.togglePlay() }
            FilterChip(
                selected = !state.muteLeft,
                onClick = { state.toggleMuteLeft() },
                label = { Text("MI", maxLines = 1) },
            )
            FilterChip(
                selected = !state.muteRight,
                onClick = { state.toggleMuteRight() },
                label = { Text("MD", maxLines = 1) },
            )
            FilterChip(
                selected = state.showFingers,
                onClick = { state.showFingers = !state.showFingers },
                label = { Text("Dedos", maxLines = 1) },
            )
            FilterChip(
                selected = state.showNames,
                onClick = { state.showNames = !state.showNames },
                label = { Text("Notas", maxLines = 1) },
            )
            BarButton("−") { state.speed = stepSpeed(state.speed, -1) }
            Text(
                "${(state.speed * 100).roundToInt()}%",
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                softWrap = false,
            )
            BarButton("+") { state.speed = stepSpeed(state.speed, 1) }
            Text(
                "Compás ${state.currentBar + 1}/${state.song.barCount}",
                color = Color(0xCCFFFFFF),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
            )
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            FallingNotes(state)
        }
    }
}

@Composable
private fun BarButton(text: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.height(40.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    ) {
        Text(text, maxLines = 1, softWrap = false)
    }
}

private fun stepSpeed(current: Float, dir: Int): Float {
    val steps = listOf(0.25f, 0.4f, 0.5f, 0.6f, 0.75f, 0.9f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    val idx = steps.indexOfFirst { it >= current - 0.001f }.let { if (it < 0) steps.size - 1 else it }
    return steps[(idx + dir).coerceIn(0, steps.size - 1)]
}

// ---------------------------------------------------------------- Preparación (vertical)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupScreen(
    state: PlayerState,
    soundOn: Boolean,
    onSoundChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onPlay: () -> Unit,
) {
    val song = state.song
    val maxBar = (song.barCount - 1).coerceAtLeast(0)

    Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("← Canciones") }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                Text(song.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                Text(
                    "♩ ${song.bpm.roundToInt()} · ${song.timeSigNum}/${song.timeSigDen} · " +
                        "${song.barCount} compases · ${formatTime(song.durationSec)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("Pistas") {
                song.parts.forEach { part ->
                    val checked = part.id in state.selectedParts
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                state.selectedParts =
                                    if (checked) state.selectedParts - part.id else state.selectedParts + part.id
                            },
                        )
                        Box(Modifier.size(14.dp).clip(CircleShape).background(partColor(part.id)))
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(
                                (if (part.isDrums) "${part.name} (batería)" else part.name) +
                                    if (part.isPiano) " · piano" else "",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                "${part.noteCount} notas · ${pitchName(part.minPitch)}–${pitchName(part.maxPitch)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Section("Velocidad: ${(state.speed * 100).roundToInt()}%") {
                SPEED_PRESETS.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { s ->
                            FilterChip(
                                selected = kotlin.math.abs(state.speed - s) < 0.001f,
                                onClick = { state.speed = s },
                                label = { Text("${(s * 100).roundToInt()}%") },
                            )
                        }
                    }
                }
                Slider(
                    value = state.speed,
                    onValueChange = { v ->
                        state.speed = ((v * 20).roundToInt() / 20f).coerceIn(MIN_SPEED, MAX_SPEED)
                    },
                    valueRange = MIN_SPEED..MAX_SPEED,
                )
            }

            Section("Bucle") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(checked = state.loopEnabled, onCheckedChange = { state.toggleLoop() })
                    Text(
                        if (state.loopEnabled) "Repetir compases ${state.loopStartBar + 1} – ${state.loopEndBar + 1}"
                        else "Sin bucle",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                if (maxBar > 0) {
                    RangeSlider(
                        value = state.loopStartBar.toFloat()..state.loopEndBar.toFloat(),
                        onValueChange = { r -> state.setLoop(r.start.roundToInt(), r.endInclusive.roundToInt()) },
                        valueRange = 0f..maxBar.toFloat(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    BarStepper("Inicio", state.loopStartBar + 1) { state.setLoopStart(state.loopStartBar + it) }
                    BarStepper("Fin", state.loopEndBar + 1) { state.setLoopEnd(state.loopEndBar + it) }
                }
            }

            if (!state.loopEnabled && maxBar > 0) {
                Section("Empezar en el compás ${state.currentBar + 1}") {
                    Slider(
                        value = state.currentBar.toFloat(),
                        onValueChange = { state.seekToBar(it.roundToInt()) },
                        valueRange = 0f..maxBar.toFloat(),
                    )
                }
            }

            Section("Pantalla") {
                Text(
                    "Tiempo de caída: ${state.lookaheadSec.roundToInt()} s",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Slider(
                    value = state.lookaheadSec,
                    onValueChange = { state.lookaheadSec = it.roundToInt().toFloat() },
                    valueRange = 2f..8f,
                    steps = 5,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(checked = soundOn, onCheckedChange = onSoundChange)
                    Text(if (soundOn) "Sonido de piano activado" else "Sonido desactivado", style = MaterialTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Button(
            onClick = onPlay,
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text("▶  Tocar (pone la pantalla en horizontal)", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun BarStepper(label: String, value: Int, onDelta: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = { onDelta(-1) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), modifier = Modifier.size(40.dp)) { Text("−") }
        Text("$value", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { onDelta(1) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), modifier = Modifier.size(40.dp)) { Text("+") }
    }
}
