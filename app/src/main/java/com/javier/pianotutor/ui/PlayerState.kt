package com.javier.pianotutor.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.javier.pianotutor.audio.NoteSink
import com.javier.pianotutor.midi.Fingering
import com.javier.pianotutor.midi.Note
import com.javier.pianotutor.midi.Song

/** Estado de reproducción: posición, velocidad y bucle por compases. */
class PlayerState(val song: Song) {
    var position by mutableDoubleStateOf(0.0)
        private set
    var playing by mutableStateOf(false)
        private set
    /** 1.0 = tempo original. */
    var speed by mutableFloatStateOf(1f)
    var selectedParts by mutableStateOf(song.defaultPartIds())

    var loopEnabled by mutableStateOf(false)
    /** Compases 0-based, ambos incluidos. */
    var loopStartBar by mutableIntStateOf(0)
        private set
    var loopEndBar by mutableIntStateOf((song.barCount - 1).coerceAtLeast(0))
        private set

    /** Mostrar el nombre de la nota sobre cada nota que cae. */
    var showNames by mutableStateOf(true)

    /** Segundos de canción visibles por encima del teclado. */
    var lookaheadSec by mutableFloatStateOf(4f)

    /** Silenciar el sonido de cada mano (las notas siguen viéndose, atenuadas). */
    var muteLeft by mutableStateOf(false)
        private set
    var muteRight by mutableStateOf(false)
        private set

    fun toggleMuteLeft() { muteLeft = !muteLeft; silenceMuted() }
    fun toggleMuteRight() { muteRight = !muteRight; silenceMuted() }

    private fun silenceMuted() {
        val out = sink ?: return
        val it = sounding.iterator()
        while (it.hasNext()) {
            val n = it.next()
            if (isMuted(n)) { out.noteOff(n.pitch); it.remove() }
        }
    }

    // Reparto de manos: con 2 o más pistas seleccionadas, las de registro más alto son la mano
    // derecha; con una sola pista, se parte por el Do central (60).
    private var handKey: Set<Int>? = null
    private var rightParts: Set<Int> = emptySet()
    private var splitByPitch = true

    private fun refreshHands() {
        val sel = selectedParts
        if (handKey === sel) return
        handKey = sel
        val parts = song.parts.filter { it.id in sel }
        if (parts.size >= 2) {
            val means = parts.associate { it.id to (it.minPitch + it.maxPitch) / 2.0 }
            val threshold = (means.values.max() + means.values.min()) / 2.0
            rightParts = parts.filter { means.getValue(it.id) >= threshold }.map { it.id }.toSet()
            splitByPitch = false
        } else {
            splitByPitch = true
        }
    }

    fun isRightHand(n: Note): Boolean {
        refreshHands()
        return if (splitByPitch) n.pitch >= 60 else n.partId in rightParts
    }

    /** Mostrar el número de dedo sobre cada nota. */
    var showFingers by mutableStateOf(true)

    private var fingerKey: Set<Int>? = null
    private var fingers = IntArray(0)

    /** Dedo (1..5, 1 = pulgar) de la nota número [noteIndex] de la canción; 0 = sin dedo. */
    fun fingerOf(noteIndex: Int): Int {
        if (fingerKey !== selectedParts || fingers.size != song.notes.size) {
            fingerKey = selectedParts
            fingers = Fingering.compute(song.notes, selectedParts, ::isRightHand)
        }
        return fingers[noteIndex]
    }

    fun isMuted(n: Note): Boolean = if (isRightHand(n)) muteRight else muteLeft

    /** Destino del sonido; null = silencio. */
    var sink: NoteSink? = null
        set(value) {
            field?.allOff()
            field = value
            resyncAudio()
        }

    // Seguimiento de notas que suenan.
    private var nextIdx = 0
    private val sounding = ArrayList<Note>()

    val currentBar: Int get() = song.barIndexAt(position)

    fun togglePlay() {
        if (!playing && position >= song.durationSec - 0.01 && !loopEnabled) position = 0.0
        playing = !playing
        resyncAudio()
    }

    /** Corta lo que suena y recoloca el puntero de notas en la posición actual. */
    private fun resyncAudio() {
        sink?.allOff()
        sounding.clear()
        nextIdx = firstNoteAtOrAfter(position - 1e-6)
    }

    private fun firstNoteAtOrAfter(t: Double): Int {
        var lo = 0
        var hi = song.notes.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (song.notes[mid].startSec < t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun triggerAudio(horizon: Double) {
        val out = sink ?: return
        val notes = song.notes
        while (nextIdx < notes.size && notes[nextIdx].startSec <= horizon) {
            val n = notes[nextIdx++]
            if (n.partId in selectedParts && !isMuted(n) && n.soundEndSec > position) {
                out.noteOn(n.pitch, n.velocity)
                sounding += n
            }
        }
        val it = sounding.iterator()
        while (it.hasNext()) {
            val n = it.next()
            if (n.soundEndSec <= horizon) {
                out.noteOff(n.pitch)
                it.remove()
            }
        }
    }

    fun stop() {
        playing = false
        seek(if (loopEnabled) loopStartSec() else 0.0)
    }

    fun seek(sec: Double) {
        position = sec.coerceIn(0.0, song.durationSec)
        resyncAudio()
    }

    fun seekToBar(bar: Int) {
        seek(song.barStartsSec[bar.coerceIn(0, (song.barCount - 1).coerceAtLeast(0))])
    }

    fun setLoop(startBar: Int, endBar: Int) {
        val max = (song.barCount - 1).coerceAtLeast(0)
        val a = startBar.coerceIn(0, max)
        loopStartBar = a
        loopEndBar = endBar.coerceIn(a, max)
    }

    fun pause() {
        if (playing) togglePlay()
    }

    fun setLoopStart(bar: Int) {
        loopStartBar = bar.coerceIn(0, loopEndBar)
    }

    fun setLoopEnd(bar: Int) {
        loopEndBar = bar.coerceIn(loopStartBar, (song.barCount - 1).coerceAtLeast(0))
    }

    /** Fija el bucle al compás actual (inicio) y lo deja abierto por el final hasta que se elija. */
    fun setLoopFromCurrentBar() {
        loopStartBar = currentBar
        if (loopEndBar < loopStartBar) loopEndBar = loopStartBar
    }

    fun toggleLoop() {
        loopEnabled = !loopEnabled
        if (loopEnabled && (position < loopStartSec() || position >= loopEndSec())) seek(loopStartSec())
    }

    private fun loopStartSec() = song.barStartsSec[loopStartBar]
    private fun loopEndSec() = song.barStartsSec[(loopEndBar + 1).coerceAtMost(song.barStartsSec.size - 1)]

    fun advance(dtSec: Double) {
        if (!playing) return
        var p = position + dtSec.coerceAtMost(0.1) * speed
        var wrapped = false
        var loopEnd = Double.MAX_VALUE
        if (loopEnabled) {
            val s = loopStartSec()
            val e = loopEndSec()
            loopEnd = e
            if (e > s && p >= e) {
                p = s + (p - e) % (e - s)
                wrapped = true
            }
        } else if (p >= song.durationSec) {
            p = song.durationSec
            playing = false
        }
        position = p
        if (wrapped) {
            // Al volver al inicio del bucle se incluyen las notas que empiezan justo ahí.
            sink?.allOff()
            sounding.clear()
            nextIdx = firstNoteAtOrAfter(loopStartSec() - 1e-6)
        }
        if (sink != null) {
            // Se adelanta un poco para compensar la latencia de salida del audio.
            val horizon = minOf(p + AUDIO_LEAD_SEC * speed, loopEnd - 1e-6)
            triggerAudio(horizon)
            if (!playing) sink?.allOff()
        }
    }

    private companion object {
        const val AUDIO_LEAD_SEC = 0.06
    }
}
