package com.javier.pianotutor

import com.javier.pianotutor.midi.Fingering
import com.javier.pianotutor.midi.Note
import org.junit.Assert.assertEquals
import org.junit.Test

class FingeringTest {
    private fun seq(vararg pitches: Int) = pitches.mapIndexed { i, p -> Note(i * 0.5, i * 0.5 + 0.4, p, 80, 0) }
    private fun run(right: Boolean, notes: List<Note>) =
        Fingering.compute(notes, setOf(0)) { right }.toList()

    @Test
    fun rightHandScaleUsesThumbUnder() {
        val f = run(true, seq(60, 62, 64, 65, 67, 69, 71, 72))
        println("MD escala Do: $f")
        assertEquals(listOf(1, 2, 3, 1, 2, 3, 4, 5), f)
    }

    @Test
    fun leftHandScale() {
        val f = run(false, seq(48, 50, 52, 53, 55, 57, 59, 60))
        println("MI escala Do: $f")
        assertEquals(listOf(5, 4, 3, 2, 1, 3, 2, 1), f)
    }

    @Test
    fun chordsGetOneFingerPerNote() {
        val triad = listOf(Note(0.0, 1.0, 60, 80, 0), Note(0.0, 1.0, 64, 80, 0), Note(0.0, 1.0, 67, 80, 0))
        val f = Fingering.compute(triad, setOf(0)) { true }.toList()
        println("MD acorde Do: $f")
        assertEquals(listOf(1, 3, 5), f)
        val lh = Fingering.compute(triad, setOf(0)) { false }.toList()
        println("MI acorde Do: $lh")
        assertEquals(listOf(5, 3, 1), lh)
    }

    @Test
    fun descendingRightHand() {
        val f = run(true, seq(72, 71, 69, 67, 65, 64, 62, 60))
        println("MD escala Do bajando: $f")
        assertEquals(listOf(5, 4, 3, 2, 1, 3, 2, 1), f)
    }
}
