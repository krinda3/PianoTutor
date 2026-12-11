package com.javier.pianotutor.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Receptor de eventos de nota (lo implementa el sintetizador). */
interface NoteSink {
    fun noteOn(pitch: Int, velocity: Int)
    fun noteOff(pitch: Int)
    fun allOff()
}

/**
 * Sintetizador de piano por síntesis aditiva: parciales ligeramente inarmónicos con caída
 * independiente, cuerdas desafinadas (batido), caída en dos fases y golpe de martillo.
 * Se renderiza en un hilo propio hacia un AudioTrack de baja latencia.
 */
class PianoSynth : NoteSink {

    private class Event(val type: Int, val pitch: Int, val velocity: Int) // 0=on 1=off 2=allOff

    private class Voice {
        var active = false
        var held = false
        var pitch = 0
        var age = 0L
        var n = 0
        val re = DoubleArray(MAX_PARTIALS)
        val im = DoubleArray(MAX_PARTIALS)
        val cr = DoubleArray(MAX_PARTIALS)
        val ci = DoubleArray(MAX_PARTIALS)
        val amp = DoubleArray(MAX_PARTIALS)
        val dec = DoubleArray(MAX_PARTIALS)
        var fast = 1.0
        var fastDec = 1.0
        var relEnv = 1.0
        var relDec = 1.0
        var noiseEnv = 0.0
        var noiseDec = 0.0
        var noiseLp = 0.0
        var noiseCoef = 0.5
        var noiseGain = 0.0
        var gainL = 0.0
        var gainR = 0.0
    }

    @Volatile var volume: Float = 0.8f

    private val events = ConcurrentLinkedQueue<Event>()
    private val voices = Array(MAX_VOICES) { Voice() }
    @Volatile private var running = false
    private var thread: Thread? = null
    private var rng = 0x2545F491L

    fun start() {
        if (running) return
        running = true
        thread = Thread({ renderLoop() }, "PianoSynth").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun release() {
        running = false
        thread?.join(500)
        thread = null
    }

    override fun noteOn(pitch: Int, velocity: Int) { events.add(Event(0, pitch, velocity)) }
    override fun noteOff(pitch: Int) { events.add(Event(1, pitch, 0)) }
    override fun allOff() { events.add(Event(2, 0, 0)) }

    // ---- hilo de audio ----

    private fun renderLoop() {
        val block = 256
        val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val bufBytes = maxOf(minBuf, block * 8 * 3)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setBufferSizeInBytes(bufBytes)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            running = false
            return
        }
        track.play()
        val out = FloatArray(block * 2)
        try {
            while (running) {
                drainEvents()
                java.util.Arrays.fill(out, 0f)
                var any = false
                for (v in voices) {
                    if (v.active) {
                        any = true
                        renderVoice(v, out, block)
                    }
                }
                if (any) {
                    val vol = volume
                    for (i in out.indices) out[i] = tanh(out[i] * vol).toFloat()
                }
                track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
            }
        } finally {
            try { track.stop() } catch (_: Exception) {}
            track.release()
        }
    }

    private fun drainEvents() {
        while (true) {
            val e = events.poll() ?: return
            when (e.type) {
                0 -> startVoice(e.pitch, e.velocity)
                1 -> for (v in voices) if (v.active && v.held && v.pitch == e.pitch) { releaseVoice(v); break }
                else -> for (v in voices) if (v.active && v.held) releaseVoice(v)
            }
        }
    }

    private fun releaseVoice(v: Voice) {
        v.held = false
        val p = v.pitch
        val relSec = 0.10 + 0.30 * (1.0 - (p - 21) / 87.0).coerceIn(0.0, 1.0)
        v.relDec = exp(-1.0 / (relSec * SAMPLE_RATE))
    }

    private fun nextNoise(): Double {
        rng = rng xor (rng shl 13)
        rng = rng xor (rng ushr 7)
        rng = rng xor (rng shl 17)
        return ((rng ushr 11).toDouble() / (1L shl 53).toDouble()) * 2.0 - 1.0
    }

    private fun startVoice(pitch: Int, velocity: Int) {
        // Si la misma tecla ya suena, se suelta la anterior.
        for (v in voices) if (v.active && v.held && v.pitch == pitch) releaseVoice(v)

        var slot = voices.firstOrNull { !it.active }
        if (slot == null) {
            // Robar la voz más tenue/antigua.
            slot = voices.minByOrNull { (if (it.held) 1.0 else 0.0) * 1e3 + it.relEnv * it.fast - it.age * 1e-9 } ?: voices[0]
        }
        val v = slot
        val vel = (velocity / 127.0).coerceIn(0.02, 1.0)
        val f0 = 440.0 * 2.0.pow((pitch - 69) / 12.0)

        // Inarmonicidad: mayor en graves y agudos extremos.
        val b = 0.00008 * 2.0.pow(abs(pitch - 55) / 14.0)
        val tau0 = (14.0 * 2.0.pow(-(pitch - 21) / 24.0)).coerceIn(0.9, 14.0)
        val brightness = 0.55 - 0.40 * vel
        // Graves: el altavoz del móvil apenas reproduce por debajo de ~150 Hz, así que se aligera
        // el fundamental y se refuerzan los armónicos 2-8 (el oído reconstruye el tono) y se
        // añaden más parciales, como en un piano real.
        val low = ((60 - pitch) / 39.0).coerceIn(0.0, 1.0)

        v.n = 0
        fun addPartial(freq: Double, a: Double, tau: Double) {
            if (v.n >= MAX_PARTIALS || freq > SAMPLE_RATE * 0.45 || a < 1e-4) return
            val w = 2.0 * PI * freq / SAMPLE_RATE
            val i = v.n++
            v.re[i] = 0.0
            v.im[i] = 0.0
            // Fase inicial 0: re=1 para que im comience en 0 tras la primera rotación.
            v.re[i] = 1.0
            v.cr[i] = cos(w)
            v.ci[i] = sin(w)
            v.amp[i] = a
            v.dec[i] = exp(-1.0 / (tau * SAMPLE_RATE))
        }

        var k = 1
        val kMax = 14 + (low * 14).toInt()
        while (k <= kMax && v.n < MAX_PARTIALS) {
            val fk = k * f0 * sqrt(1.0 + b * k * k)
            // Posición de golpe del martillo ~1/8 de la cuerda.
            val strike = 0.35 + 0.65 * abs(sin(PI * k / 8.0 + 0.3))
            var a = strike * k.toDouble().pow(-(1.15 - 0.65 * low)) *
                exp(-(k - 1) * brightness * 0.55 * (1.0 - 0.75 * low))
            if (k == 1) a *= 1.0 - 0.6 * low
            else if (k <= 12) a *= 1.0 + low * (0.8 + 0.1 * k)
            val tau = tau0 / (1.0 + 0.7 * (k - 1))
            addPartial(fk, a, tau)
            // Cuerda desafinada (varias cuerdas por nota en el piano real): batido suave.
            if (k <= 3 && pitch >= 36) addPartial(fk * 1.00045, a * 0.55, tau * 0.9)
            k++
        }

        val level = 0.16 * vel.pow(1.25) * (1.0 + 0.8 * low)
        for (i in 0 until v.n) v.amp[i] *= level

        v.fast = 1.0
        v.fastDec = exp(-1.0 / (0.45 * SAMPLE_RATE))
        v.relEnv = 1.0
        v.relDec = 1.0
        v.noiseEnv = 1.0
        v.noiseDec = exp(-1.0 / (0.007 * SAMPLE_RATE))
        v.noiseLp = 0.0
        v.noiseCoef = (0.15 + 0.5 * (pitch - 21) / 87.0 + 0.2 * low).coerceIn(0.1, 0.8)
        v.noiseGain = 0.05 * vel * (1.0 + 1.5 * low)
        val pan = ((pitch - 60) / 60.0).coerceIn(-1.0, 1.0) * 0.35
        v.gainL = sqrt(0.5 * (1.0 - pan))
        v.gainR = sqrt(0.5 * (1.0 + pan))
        v.pitch = pitch
        v.held = true
        v.age = 0
        v.active = true
    }

    private fun renderVoice(v: Voice, out: FloatArray, frames: Int) {
        val n = v.n
        for (s in 0 until frames) {
            var sum = 0.0
            for (j in 0 until n) {
                val r = v.re[j] * v.cr[j] - v.im[j] * v.ci[j]
                val i = v.re[j] * v.ci[j] + v.im[j] * v.cr[j]
                v.re[j] = r
                v.im[j] = i
                sum += i * v.amp[j]
                v.amp[j] *= v.dec[j]
            }
            // Caída en dos fases: ataque brillante y cola más suave.
            val level = 0.45 + 0.55 * v.fast
            v.fast *= v.fastDec

            // Golpe de martillo (ruido filtrado muy breve).
            v.noiseLp += v.noiseCoef * (nextNoise() - v.noiseLp)
            val thump = v.noiseLp * v.noiseEnv * v.noiseGain
            v.noiseEnv *= v.noiseDec

            // Rampa de ataque de 2 ms para evitar clics.
            val attack = if (v.age < ATTACK_SAMPLES) (v.age + 1).toDouble() / ATTACK_SAMPLES else 1.0
            if (!v.held) v.relEnv *= v.relDec

            val x = (sum * level + thump) * v.relEnv * attack
            out[2 * s] += (x * v.gainL).toFloat()
            out[2 * s + 1] += (x * v.gainR).toFloat()
            v.age++
        }
        // Apagar la voz cuando ya no se oye.
        var peak = 0.0
        for (j in 0 until n) peak = maxOf(peak, v.amp[j])
        if (peak * v.relEnv < 1e-5 || v.relEnv < 1e-4 || v.age > SAMPLE_RATE * 40L) v.active = false
    }

    companion object {
        const val SAMPLE_RATE = 44100
        private const val MAX_VOICES = 32
        private const val MAX_PARTIALS = 28
        private const val ATTACK_SAMPLES = 90L
    }
}
