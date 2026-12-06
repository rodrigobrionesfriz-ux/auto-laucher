package cl.rodrigo.autolauncher

import android.media.audiofx.Visualizer
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Nivel de la música que está sonando (0..1).
 * Lee la forma de onda de la salida general con el Visualizer de Android. Si la radio no entrega
 * audio real (lectura plana o fija, típico cuando el Bluetooth va por hardware), simula un ritmo
 * mientras haya música reproduciéndose.
 */
class AudioLevel {
    companion object { const val SPEC = 32 }
    private var vis: Visualizer? = null
    private var buf = ByteArray(0)
    private var smooth = 0f
    private var t = 0.0
    private val history = FloatArray(60)
    private var hi = 0
    private var filled = 0
    var simulated = false
        private set

    /** Energía por banda (0..1): graves, medios bajos, medios altos, agudos. */
    val bands = FloatArray(4)
    private val rawBands = FloatArray(4)
    private val bandPeak = floatArrayOf(0.3f, 0.3f, 0.3f, 0.3f)
    private var fft = ByteArray(0)
    private var realBands = false

    /** Espectro en barras (0..1), de graves (0) a agudos (SPEC-1). */
    val spectrum = FloatArray(SPEC)
    private val rawSpec = FloatArray(SPEC)
    private val specPeak = FloatArray(SPEC) { 0.3f }
    private val jitter = FloatArray(SPEC)

    /** Tempo de la canción (de internet); se usa para el ritmo simulado. */
    var bpm = 118.0

    fun start() {
        if (vis != null) return
        try {
            vis = Visualizer(0).apply {
                enabled = false
                captureSize = Visualizer.getCaptureSizeRange()[0].coerceAtLeast(128)
                enabled = true
            }
            buf = ByteArray(vis!!.captureSize)
            fft = ByteArray(vis!!.captureSize)
        } catch (e: Throwable) {
            vis = null
        }
    }

    fun stop() {
        try { vis?.release() } catch (e: Throwable) {}
        vis = null
        filled = 0
    }

    private fun readReal(): Float? {
        val v = vis ?: return null
        return try {
            if (v.getWaveForm(buf) != Visualizer.SUCCESS) return null
            // Buffer vacío o todo igual (la radio no entrega audio): lectura inválida
            val first = buf[0]
            if (buf.all { it == first }) return null
            // muestras de 8 bits sin signo, centro en 128
            var sum = 0.0
            for (b in buf) {
                val s = ((b.toInt() and 0xFF) - 128) / 128.0
                sum += s * s
            }
            readBands(v)
            (sqrt(sum / buf.size) * 3.2).toFloat().coerceIn(0f, 1f)
        } catch (e: Throwable) {
            null
        }
    }

    /** Reparte el espectro (FFT) en 4 bandas con ganancia automática. */
    private fun readBands(v: Visualizer) {
        realBands = false
        try {
            if (v.getFft(fft) != Visualizer.SUCCESS) return
            val n = fft.size / 2                       // número de bins
            // Límites aproximados en bins (escala logarítmica)
            val edges = intArrayOf(1, (n * 0.02).toInt().coerceAtLeast(2), (n * 0.08).toInt().coerceAtLeast(4),
                (n * 0.25).toInt().coerceAtLeast(8), n)
            for (b in 0 until 4) {
                var e = 0.0
                var cnt = 0
                for (k in edges[b] until edges[b + 1].coerceAtMost(n)) {
                    val re = fft[2 * k].toDouble(); val im = fft[2 * k + 1].toDouble()
                    e += sqrt(re * re + im * im); cnt++
                }
                val m = if (cnt > 0) (e / cnt).toFloat() else 0f
                bandPeak[b] = maxOf(m, bandPeak[b] * 0.995f, 0.5f)
                rawBands[b] = (m / bandPeak[b]).coerceIn(0f, 1f)
            }
            // Barras con escala logarítmica (de ~40 Hz a ~16 kHz)
            val lo = 1.0; val hi = n.toDouble()
            for (i in 0 until SPEC) {
                val a = (lo * Math.pow(hi / lo, i.toDouble() / SPEC)).toInt().coerceIn(1, n - 1)
                val b = (lo * Math.pow(hi / lo, (i + 1).toDouble() / SPEC)).toInt().coerceIn(a + 1, n)
                var e = 0.0
                for (k in a until b) {
                    val re = fft[2 * k].toDouble(); val im = fft[2 * k + 1].toDouble()
                    e = maxOf(e, sqrt(re * re + im * im))
                }
                val m = e.toFloat()
                specPeak[i] = maxOf(m, specPeak[i] * 0.996f, 0.6f)
                rawSpec[i] = (m / specPeak[i]).coerceIn(0f, 1f)
            }
            realBands = true
        } catch (e: Throwable) {}
    }

    /** ¿Las últimas ~2 s de lectura son planas (sin variación)? */
    private fun flat(): Boolean {
        if (filled < history.size) return false
        var mean = 0f
        for (x in history) mean += x
        mean /= history.size
        var dev = 0f
        for (x in history) dev += abs(x - mean)
        dev /= history.size
        return dev < 0.012f
    }

    /** "auto", "sim" (siempre simulado) u "off" (apagado). */
    var mode = "auto"

    /** Llamar ~30 veces por segundo. playing = hay música sonando según el reproductor. */
    fun read(playing: Boolean): Float {
        if (mode == "off") { smooth = 0f; bands.fill(0f); spectrum.fill(0f); return 0f }
        realBands = false
        val real = if (mode == "sim") null else readReal()
        if (real != null) {
            history[hi] = real; hi = (hi + 1) % history.size
            if (filled < history.size) filled++
        }
        val playing = playing || mode == "sim"   // solo rama capturas: mostrar barras sin música
        simulated = playing && (real == null || flat())
        val raw: Float = when {
            simulated -> {
                // ritmo simulado al tempo de la canción (o ~118 bpm si no se conoce)
                t += 0.033
                val beat = (t * bpm / 60.0) % 1.0
                val kick = Math.exp(-beat * 6.0)
                val snare = Math.exp(-((beat + 0.5) % 1.0) * 5.0)
                val hat = Math.exp(-((beat * 2.0) % 1.0) * 9.0)
                rawBands[0] = (0.15 + 0.85 * kick).toFloat()
                rawBands[1] = (0.25 + 0.45 * snare + 0.2 * sin(t * 3.1)).toFloat().coerceIn(0f, 1f)
                rawBands[2] = (0.30 + 0.35 * snare + 0.25 * Math.random()).toFloat().coerceIn(0f, 1f)
                rawBands[3] = (0.15 + 0.6 * hat + 0.15 * Math.random()).toFloat().coerceIn(0f, 1f)
                for (i in 0 until SPEC) {
                    val pos = i.toFloat() / (SPEC - 1) * 3f          // 0..3 entre bandas
                    val b0 = pos.toInt().coerceAtMost(2); val f = pos - b0
                    val base = rawBands[b0] * (1 - f) + rawBands[b0 + 1] * f
                    jitter[i] = jitter[i] * 0.7f + (Math.random().toFloat() - 0.5f) * 0.3f
                    // la música real tiene más energía en graves: se inclina un poco
                    val tilt = 1f - 0.25f * i / SPEC
                    rawSpec[i] = (base * tilt + jitter[i]).coerceIn(0.03f, 1f)
                }
                val wobble = 0.5 + 0.25 * sin(t * 7.3) + 0.15 * sin(t * 13.1)
                (0.22 + 0.55 * kick + 0.25 * wobble * Math.random()).toFloat().coerceIn(0f, 1f)
            }
            !playing && (real == null || flat()) -> 0f
            else -> real ?: 0f
        }
        // subida rápida, bajada suave
        smooth = if (raw > smooth) smooth + (raw - smooth) * 0.6f else smooth + (raw - smooth) * 0.15f
        val live = simulated || (playing && realBands) || (realBands && raw > 0.02f)
        for (i in 0 until SPEC) {
            val target = if (live) rawSpec[i] else 0f
            spectrum[i] = if (target > spectrum[i]) spectrum[i] + (target - spectrum[i]) * 0.65f
                          else spectrum[i] + (target - spectrum[i]) * 0.16f
        }
        for (b in 0 until 4) {
            val target = if (live) rawBands[b] else 0f
            bands[b] = if (target > bands[b]) bands[b] + (target - bands[b]) * 0.6f
                       else bands[b] + (target - bands[b]) * 0.14f
        }
        return smooth
    }
}
