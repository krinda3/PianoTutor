package com.javier.pianotutor.midi

/** Nota con tiempos en segundos al tempo original del archivo. */
data class Note(
    val startSec: Double,
    val endSec: Double,
    val pitch: Int,
    val velocity: Int,
    val partId: Int,
    /** Hasta cuándo suena la nota (puede ser mayor que endSec si el pedal de resonancia está pisado). */
    val soundEndSec: Double = endSec,
)

/** Una "voz" del archivo: una pista + canal MIDI (p. ej. mano derecha / mano izquierda). */
data class Part(
    val id: Int,
    val name: String,
    val channel: Int,
    val program: Int,
    val noteCount: Int,
    val minPitch: Int,
    val maxPitch: Int,
) {
    val isDrums: Boolean get() = channel == 9
    /** Programas GM 0..7 = familia piano. */
    val isPiano: Boolean get() = !isDrums && program in 0..7
}

data class Song(
    val title: String,
    val notes: List<Note>,
    val parts: List<Part>,
    val durationSec: Double,
    /** Inicio de cada compás en segundos; el último elemento es el final del último compás. */
    val barStartsSec: List<Double>,
    val bpm: Double,
    val timeSigNum: Int,
    val timeSigDen: Int,
    /** Armaduras: (segundo, alteraciones) con + = sostenidos y - = bemoles. */
    val keySigs: List<Pair<Double, Int>> = emptyList(),
) {
    /** Armadura vigente en un instante; null si el archivo no trae ninguna. */
    fun keySigAt(sec: Double): Int? {
        if (keySigs.isEmpty()) return null
        var sf = keySigs.first().second
        for ((t, v) in keySigs) {
            if (t <= sec + 1e-6) sf = v else break
        }
        return sf
    }

    val barCount: Int get() = barStartsSec.size - 1

    fun barIndexAt(sec: Double): Int {
        var lo = 0
        var hi = barCount - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (barStartsSec[mid] <= sec) lo = mid else hi = mid - 1
        }
        return lo.coerceIn(0, (barCount - 1).coerceAtLeast(0))
    }

    /** Partes que se deben mostrar por defecto: las de piano; si no hay, todas menos la batería. */
    fun defaultPartIds(): Set<Int> {
        val piano = parts.filter { it.isPiano }
        val chosen = if (piano.isNotEmpty()) piano else parts.filter { !it.isDrums }
        return chosen.map { it.id }.toSet()
    }
}
