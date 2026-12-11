package com.javier.pianotutor.midi

class MidiParseException(message: String) : Exception(message)

/** Lector mínimo de Standard MIDI Files (formatos 0 y 1) pensado para reproducir notas. */
object MidiParser {

    private class Cursor(val data: ByteArray, var pos: Int, val end: Int) {
        fun u8(): Int {
            if (pos >= end) throw MidiParseException("Archivo MIDI truncado")
            return data[pos++].toInt() and 0xFF
        }
        fun vlq(): Long {
            var v = 0L
            repeat(4) {
                val b = u8()
                v = (v shl 7) or (b and 0x7F).toLong()
                if (b and 0x80 == 0) return v
            }
            return v
        }
        fun skip(n: Int) {
            pos = (pos + n).coerceAtMost(end)
        }
    }

    private class RawNote(val tick: Long, val track: Int, val channel: Int, val pitch: Int, val on: Boolean, val vel: Int)
    private class ProgChange(val tick: Long, val track: Int, val channel: Int, val program: Int)
    private class PedalEvent(val tick: Long, val track: Int, val channel: Int, val down: Boolean)
    private class KeySigEv(val tick: Long, val sf: Int)
    private class Tempo(val tick: Long, val usPerQuarter: Int)
    private class TimeSig(val tick: Long, val num: Int, val den: Int)

    fun parse(bytes: ByteArray, title: String): Song {
        if (bytes.size < 14 || String(bytes, 0, 4, Charsets.US_ASCII) != "MThd") {
            throw MidiParseException("No es un archivo MIDI válido")
        }
        fun be16(p: Int) = ((bytes[p].toInt() and 0xFF) shl 8) or (bytes[p + 1].toInt() and 0xFF)
        fun be32(p: Int) = (be16(p) shl 16) or be16(p + 2)

        val headerLen = be32(4)
        val trackCount = be16(10)
        val division = be16(12)
        if (division and 0x8000 != 0) throw MidiParseException("MIDI con tiempo SMPTE no soportado")
        val ppq = division.coerceAtLeast(1)

        val raw = ArrayList<RawNote>()
        val progs = ArrayList<ProgChange>()
        val pedals = ArrayList<PedalEvent>()
        val keySigEvents = ArrayList<KeySigEv>()
        val tempos = ArrayList<Tempo>()
        val sigs = ArrayList<TimeSig>()
        val trackNames = HashMap<Int, String>()

        var pos = 8 + headerLen
        var trackIndex = 0
        while (pos + 8 <= bytes.size && trackIndex < trackCount) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val len = be32(pos + 4)
            val start = pos + 8
            val end = (start + len).coerceAtMost(bytes.size)
            pos = end
            if (id != "MTrk") continue
            readTrack(Cursor(bytes, start, end), trackIndex, raw, progs, pedals, tempos, sigs, keySigEvents, trackNames)
            trackIndex++
        }
        if (raw.isEmpty()) throw MidiParseException("El archivo no contiene notas")

        // Mapa de tempos: tick -> segundos.
        tempos.sortBy { it.tick }
        val tTicks = ArrayList<Long>()
        val tSecs = ArrayList<Double>()
        val tUs = ArrayList<Int>()
        tTicks += 0L; tSecs += 0.0; tUs += 500_000
        for (t in tempos) {
            val last = tTicks.size - 1
            if (t.tick == tTicks[last]) {
                tUs[last] = t.usPerQuarter
            } else {
                val sec = tSecs[last] + (t.tick - tTicks[last]) * tUs[last] / 1_000_000.0 / ppq
                tTicks += t.tick; tSecs += sec; tUs += t.usPerQuarter
            }
        }
        fun tickToSec(tick: Long): Double {
            var i = tTicks.size - 1
            while (i > 0 && tTicks[i] > tick) i--
            return tSecs[i] + (tick - tTicks[i]) * tUs[i] / 1_000_000.0 / ppq
        }

        // Emparejar note-on / note-off.
        raw.sortWith(compareBy<RawNote> { it.tick }.thenBy { if (it.on) 1 else 0 })
        progs.sortBy { it.tick }
        fun programAt(track: Int, channel: Int, tick: Long): Int {
            var p = 0
            for (pc in progs) {
                if (pc.tick > tick) break
                if (pc.track == track && pc.channel == channel) p = pc.program
            }
            return p
        }

        class Open(val tick: Long, val vel: Int)
        val open = HashMap<Long, ArrayDeque<Open>>()
        class Built(val track: Int, val channel: Int, val pitch: Int, val startTick: Long, val endTick: Long, val vel: Int)
        val built = ArrayList<Built>()
        fun key(track: Int, ch: Int, pitch: Int) = (track.toLong() shl 16) or (ch.toLong() shl 8) or pitch.toLong()
        for (e in raw) {
            val k = key(e.track, e.channel, e.pitch)
            if (e.on) {
                open.getOrPut(k) { ArrayDeque() }.addLast(Open(e.tick, e.vel))
            } else {
                val o = open[k]?.removeFirstOrNull() ?: continue
                built += Built(e.track, e.channel, e.pitch, o.tick, maxOf(e.tick, o.tick + 1), o.vel)
            }
        }
        val lastTick = raw.maxOf { it.tick }
        for ((k, q) in open) {
            for (o in q) {
                built += Built((k shr 16).toInt(), ((k shr 8) and 0xFF).toInt(), (k and 0xFF).toInt(), o.tick, maxOf(lastTick, o.tick + 1), o.vel)
            }
        }
        if (built.isEmpty()) throw MidiParseException("El archivo no contiene notas")

        // Partes = (pista, canal).
        val partKeys = built.map { it.track to it.channel }.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        val parts = ArrayList<Part>()
        val partIdByKey = HashMap<Pair<Int, Int>, Int>()
        for ((idx, pk) in partKeys.withIndex()) {
            val mine = built.filter { it.track == pk.first && it.channel == pk.second }
            val firstTick = mine.minOf { it.startTick }
            val name = trackNames[pk.first]?.takeIf { it.isNotBlank() }
                ?: "Pista ${pk.first + 1}"
            parts += Part(
                id = idx,
                name = name,
                channel = pk.second,
                program = programAt(pk.first, pk.second, firstTick),
                noteCount = mine.size,
                minPitch = mine.minOf { it.pitch },
                maxPitch = mine.maxOf { it.pitch },
            )
            partIdByKey[pk] = idx
        }

        // Pedal de resonancia: si está pisado al terminar la nota, esta suena hasta que se suelta.
        pedals.sortBy { it.tick }
        val pedalByPart = pedals.groupBy { it.track to it.channel }
        // Para no solapar con la misma tecla repetida: siguiente inicio por (pista, canal, tecla).
        val nextStart = HashMap<Built, Long>()
        built.groupBy { key(it.track, it.channel, it.pitch) }.values.forEach { g ->
            val sorted = g.sortedBy { it.startTick }
            for (i in 0 until sorted.size - 1) nextStart[sorted[i]] = sorted[i + 1].startTick
        }
        fun soundEndTick(b: Built): Long {
            val evs = pedalByPart[b.track to b.channel] ?: return b.endTick
            var down = false
            var releaseTick = -1L
            for (e in evs) {
                if (e.tick <= b.endTick) { down = e.down; continue }
                if (down && !e.down) { releaseTick = e.tick; break }
            }
            if (!down) return b.endTick
            val end = if (releaseTick >= 0) releaseTick else maxOf(b.endTick, lastTick)
            val cap = nextStart[b]
            return if (cap != null) minOf(end, maxOf(cap, b.endTick)) else end
        }

        val notes = built.map {
            Note(
                startSec = tickToSec(it.startTick),
                endSec = tickToSec(it.endTick),
                pitch = it.pitch,
                velocity = it.vel,
                partId = partIdByKey.getValue(it.track to it.channel),
                soundEndSec = tickToSec(soundEndTick(it)),
            )
        }.sortedBy { it.startSec }

        val endTick = built.maxOf { it.endTick }
        val duration = tickToSec(endTick)

        // Compases según el compás (time signature).
        sigs.sortBy { it.tick }
        val firstSig = sigs.firstOrNull { it.tick == 0L } ?: sigs.firstOrNull()
        val sigNum = firstSig?.num ?: 4
        val sigDen = firstSig?.den ?: 4
        val bars = ArrayList<Double>()
        var barTick = 0L
        var sigIdx = -1
        var curNum = 4
        var curDen = 4
        while (true) {
            while (sigIdx + 1 < sigs.size && sigs[sigIdx + 1].tick <= barTick) {
                sigIdx++
                curNum = sigs[sigIdx].num
                curDen = sigs[sigIdx].den
            }
            bars += tickToSec(barTick)
            if (barTick >= endTick) break
            barTick += (ppq.toLong() * 4 * curNum / curDen).coerceAtLeast(1)
            if (bars.size > 20_000) break
        }

        val bpm = 60_000_000.0 / (tUs.first())
        keySigEvents.sortBy { it.tick }
        val keySigs = keySigEvents.map { tickToSec(it.tick) to it.sf }
        return Song(title, notes, parts, duration, bars, bpm, sigNum, sigDen, keySigs)
    }

    private fun readTrack(
        c: Cursor,
        trackIndex: Int,
        raw: MutableList<RawNote>,
        progs: MutableList<ProgChange>,
        pedals: MutableList<PedalEvent>,
        tempos: MutableList<Tempo>,
        sigs: MutableList<TimeSig>,
        keySigEvents: MutableList<KeySigEv>,
        names: MutableMap<Int, String>,
    ) {
        var tick = 0L
        var running = 0
        try {
            while (c.pos < c.end) {
                tick += c.vlq()
                var status = c.u8()
                if (status < 0x80) {
                    // Running status: el byte leído es el primer dato.
                    c.pos--
                    status = running
                    if (status == 0) return
                }
                when {
                    status == 0xFF -> {
                        val type = c.u8()
                        val len = c.vlq().toInt()
                        when (type) {
                            0x03 -> if (!names.containsKey(trackIndex)) {
                                names[trackIndex] = String(c.data, c.pos, len.coerceAtMost(c.end - c.pos), Charsets.ISO_8859_1)
                            }
                            0x51 -> if (len == 3) {
                                val us = (c.data[c.pos].toInt() and 0xFF shl 16) or
                                    (c.data[c.pos + 1].toInt() and 0xFF shl 8) or
                                    (c.data[c.pos + 2].toInt() and 0xFF)
                                if (us > 0) tempos += Tempo(tick, us)
                            }
                            0x59 -> if (len >= 1) {
                                keySigEvents += KeySigEv(tick, c.data[c.pos].toInt())
                            }
                            0x58 -> if (len >= 2) {
                                val num = c.data[c.pos].toInt() and 0xFF
                                val den = 1 shl (c.data[c.pos + 1].toInt() and 0xFF)
                                if (num > 0 && den > 0) sigs += TimeSig(tick, num, den)
                            }
                        }
                        c.skip(len)
                        if (type == 0x2F) return
                    }
                    status == 0xF0 || status == 0xF7 -> c.skip(c.vlq().toInt())
                    else -> {
                        running = status
                        val ch = status and 0x0F
                        when (status and 0xF0) {
                            0x90 -> {
                                val p = c.u8(); val v = c.u8()
                                raw += RawNote(tick, trackIndex, ch, p, v > 0, v)
                            }
                            0x80 -> {
                                val p = c.u8(); c.u8()
                                raw += RawNote(tick, trackIndex, ch, p, false, 0)
                            }
                            0xC0 -> progs += ProgChange(tick, trackIndex, ch, c.u8())
                            0xB0 -> {
                                val cc = c.u8(); val v = c.u8()
                                if (cc == 64) pedals += PedalEvent(tick, trackIndex, ch, v >= 64)
                            }
                            0xD0 -> c.u8()
                            else -> { c.u8(); c.u8() }
                        }
                    }
                }
            }
        } catch (_: MidiParseException) {
            // Pista truncada: nos quedamos con lo leído.
        }
    }
}
