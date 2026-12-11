package com.javier.pianotutor

import com.javier.pianotutor.midi.MidiParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MidiParserTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun parsesPianoTrackWithTempoAndBars() {
        val header = bytes(0x4D, 0x54, 0x68, 0x64, 0, 0, 0, 6, 0, 1, 0, 2, 0x01, 0xE0) // formato 1, 2 pistas, 480 ppq
        val tempoTrack = bytes(
            0x4D, 0x54, 0x72, 0x6B, 0, 0, 0, 0x13,
            0, 0xFF, 0x58, 4, 4, 2, 24, 8,          // 4/4
            0, 0xFF, 0x51, 3, 0x07, 0xA1, 0x20,     // 500000 us = 120 bpm
            0, 0xFF, 0x2F, 0,
        )
        val noteTrack = bytes(
            0x4D, 0x54, 0x72, 0x6B, 0, 0, 0, 0x19,
            0, 0xC0, 0x00,                          // programa 0 (piano)
            0, 0x90, 60, 100,
            0x83, 0x60, 0x80, 60, 0,                // 480 ticks = 0.5 s
            0x00, 0x90, 64, 100,                    // running status no usado, nuevo note-on
            0x83, 0x60, 0x80, 64, 0,
            0, 0xFF, 0x2F, 0,
        )
        val song = MidiParser.parse(header + tempoTrack + noteTrack, "test")
        assertEquals(2, song.notes.size)
        assertEquals(0.0, song.notes[0].startSec, 1e-6)
        assertEquals(0.5, song.notes[0].endSec, 1e-6)
        assertEquals(60, song.notes[0].pitch)
        assertEquals(120.0, song.bpm, 1e-6)
        assertTrue(song.parts.single().isPiano)
        assertEquals(setOf(0), song.defaultPartIds())
        assertTrue(song.barCount >= 1)
    }
}

class NoteNamesTest {
    @org.junit.Test
    fun spellsByKey() {
        org.junit.Assert.assertEquals("Bb", com.javier.pianotutor.midi.noteName(70, null))
        org.junit.Assert.assertEquals("A#", com.javier.pianotutor.midi.noteName(70, 2))
        org.junit.Assert.assertEquals("Bb", com.javier.pianotutor.midi.noteName(70, -2))
        org.junit.Assert.assertEquals("E#", com.javier.pianotutor.midi.noteName(65, 6))
        org.junit.Assert.assertEquals("Cb", com.javier.pianotutor.midi.noteName(71, -6))
        org.junit.Assert.assertEquals("C", com.javier.pianotutor.midi.noteName(60, 0))
    }
}
