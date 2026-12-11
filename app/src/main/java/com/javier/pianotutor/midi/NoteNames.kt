package com.javier.pianotutor.midi

private val SHARPS = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
private val FLATS = arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
// Sin armadura: ortografía habitual (Db, Eb, F#, Ab, Bb).
private val DEFAULT = arrayOf("C", "Db", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")

/**
 * Nombre de la nota en notación inglesa (C, Bb, E#...). [keySig] = alteraciones de la armadura
 * (+ sostenidos, - bemoles) o null si se desconoce.
 */
fun noteName(pitch: Int, keySig: Int?): String {
    val pc = ((pitch % 12) + 12) % 12
    if (keySig == null || keySig == 0) return DEFAULT[pc]
    if (keySig > 0) {
        if (keySig >= 7 && pc == 0) return "B#"
        if (keySig >= 6 && pc == 5) return "E#"
        return SHARPS[pc]
    }
    if (keySig <= -7 && pc == 4) return "Fb"
    if (keySig <= -6 && pc == 11) return "Cb"
    return FLATS[pc]
}
