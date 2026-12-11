package com.javier.pianotutor.midi

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * Digitación automática (el MIDI no trae dedos). Para cada mano se busca, por programación
 * dinámica, la secuencia de dedos 1..5 (1 = pulgar) de menor coste según reglas sencillas:
 * extensión cómoda entre dedos, pasar el pulgar por debajo / el dedo por encima, evitar dedos
 * débiles y el pulgar en teclas negras, y un dedo por nota en los acordes.
 * La mano izquierda se resuelve espejando las alturas.
 */
object Fingering {

    private const val CHORD_WINDOW_SEC = 0.035
    private const val PHRASE_GAP_SEC = 1.5

    private val BLACK = booleanArrayOf(false, true, false, true, false, false, true, false, true, false, true, false)
    private fun isBlack(pitch: Int) = BLACK[((pitch % 12) + 12) % 12]

    // (extensión cómoda, extensión máxima práctica) en semitonos para el par de dedos (a<b).
    private fun comfort(a: Int, b: Int): Int = when (a * 10 + b) {
        12 -> 5; 13 -> 7; 14 -> 9; 15 -> 10
        23 -> 3; 24 -> 5; 25 -> 7
        34 -> 2; 35 -> 4
        45 -> 2
        else -> 2
    }
    private fun practical(a: Int, b: Int): Int = comfort(a, b) + 3

    private class Event(val start: Double, val tp: IntArray, val orig: IntArray, val idxs: List<List<Int>>) {
        val skip: Boolean get() = tp.size > 5
        lateinit var states: List<IntArray>
    }

    /** Devuelve, por cada nota de [notes], el dedo (1..5) o 0 si no tiene. */
    fun compute(notes: List<Note>, selected: Set<Int>, isRight: (Note) -> Boolean): IntArray {
        val result = IntArray(notes.size)
        for (right in booleanArrayOf(true, false)) {
            val idx = notes.indices.filter { notes[it].partId in selected && isRight(notes[it]) == right }
            solveHand(notes, idx, right, result)
        }
        return result
    }

    private fun solveHand(notes: List<Note>, idx: List<Int>, right: Boolean, result: IntArray) {
        if (idx.isEmpty()) return

        // Agrupar por instante de ataque (acordes).
        val events = ArrayList<Event>()
        var i = 0
        while (i < idx.size) {
            val start = notes[idx[i]].startSec
            var j = i
            while (j < idx.size && notes[idx[j]].startSec - start <= CHORD_WINDOW_SEC) j++
            val group = idx.subList(i, j)
            val byPitch = group.groupBy { notes[it].pitch }.toSortedMap()
            val pitches = byPitch.keys.toList() // ascendentes
            // Orden de dedos: derecha, más agudo = dedo mayor; izquierda, más agudo = dedo menor.
            val ordered = if (right) pitches else pitches.reversed()
            val tp = IntArray(ordered.size) { if (right) ordered[it] else -ordered[it] }
            val orig = IntArray(ordered.size) { ordered[it] }
            events += Event(start, tp, orig, ordered.map { byPitch.getValue(it) })
            i = j
        }

        // Estados posibles por evento: subconjuntos crecientes de dedos.
        for (e in events) {
            e.states = if (e.skip) {
                listOf(IntArray(0))
            } else {
                val m = e.tp.size
                (1..31).filter { Integer.bitCount(it) == m }.map { mask ->
                    val fs = IntArray(m)
                    var k = 0
                    for (f in 1..5) if (mask and (1 shl (f - 1)) != 0) fs[k++] = f
                    fs
                }
            }
        }

        // Programación dinámica.
        val n = events.size
        val cost = Array(n) { DoubleArray(events[it].states.size) }
        val back = Array(n) { IntArray(events[it].states.size) }
        for (s in events[0].states.indices) cost[0][s] = unary(events[0], events[0].states[s])
        for (t in 1 until n) {
            val prev = events[t - 1]
            val cur = events[t]
            for (s in cur.states.indices) {
                val u = unary(cur, cur.states[s])
                var best = Double.MAX_VALUE
                var bestP = 0
                for (p in prev.states.indices) {
                    val c = cost[t - 1][p] + transition(prev, prev.states[p], cur, cur.states[s]) + u
                    if (c < best) { best = c; bestP = p }
                }
                cost[t][s] = best
                back[t][s] = bestP
            }
        }
        var s = cost[n - 1].indices.minByOrNull { cost[n - 1][it] } ?: 0
        for (t in n - 1 downTo 0) {
            val e = events[t]
            if (!e.skip) {
                val fs = e.states[s]
                for (k in fs.indices) for (noteIdx in e.idxs[k]) result[noteIdx] = fs[k]
            }
            s = back[t][s]
        }
    }

    /** Coste propio de un estado: dedos débiles, pulgar en tecla negra y extensión dentro del acorde. */
    private fun unary(e: Event, fs: IntArray): Double {
        if (e.skip) return 0.0
        var c = 0.0
        for (k in fs.indices) {
            val f = fs[k]
            if (fs.size == 1) c += when (f) { 4 -> 0.3; 5 -> 0.5; else -> 0.0 }
            if (isBlack(e.orig[k])) {
                if (f == 1) c += 1.2
                if (f == 5) c += 0.3
            }
        }
        // Acordes amplios (quinta o más): extremos con pulgar y meñique.
        if (fs.size >= 2 && abs(e.tp.last() - e.tp.first()) >= 7) {
            if (fs.first() != 1) c += 0.5
            if (fs.last() != 5) c += 0.5
        }
        for (a in 0 until fs.size) for (b in a + 1 until fs.size) {
            val span = abs(e.tp[b] - e.tp[a])
            val comf = comfort(fs[a], fs[b])
            val prac = practical(fs[a], fs[b])
            if (span > prac) c += 100.0
            else if (span > comf) c += (span - comf) * 2.0
            c += 0.15 * abs(span - 2 * (fs[b] - fs[a]))
        }
        return c
    }

    private fun transition(a: Event, fa: IntArray, b: Event, fb: IntArray): Double {
        if (a.skip || b.skip || b.start - a.start > PHRASE_GAP_SEC) return 0.0
        var c = 0.0
        for (q in b.tp.indices) {
            // Nota anterior más cercana.
            var p = 0
            for (k in a.tp.indices) if (abs(a.tp[k] - b.tp[q]) < abs(a.tp[p] - b.tp[q])) p = k
            c += pairCost(
                d = b.tp[q] - a.tp[p],
                f = fa[p],
                g = fb[q],
                blackFrom = isBlack(a.orig[p]),
                blackTo = isBlack(b.orig[q]),
            )
        }
        return c
    }

    private fun pairCost(d: Int, f: Int, g: Int, blackFrom: Boolean, blackTo: Boolean): Double {
        val gap = g - f
        if (d == 0) return if (gap == 0) 0.0 else 1.0
        if (gap == 0) {
            return (if (blackFrom && !blackTo) 1.5 else 3.0) + 0.15 * min(abs(d), 8)
        }
        if (sign(d.toDouble()) == sign(gap.toDouble())) {
            return 0.15 * min(abs(d - 2 * gap), 12)
        }
        // Cruce.
        val extra = 0.3 * max(0, abs(d) - 3)
        return when {
            d > 0 && g == 1 -> when (f) { 3 -> 1.0; 4 -> 1.5; 2 -> 2.0; else -> 4.0 } + extra
            d < 0 && f == 1 -> when (g) { 3 -> 1.0; 4 -> 1.8; 2 -> 2.5; else -> 4.0 } + extra
            else -> 8.0
        }
    }
}
