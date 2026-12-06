package cl.rodrigo.autolauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin

/**
 * Visualizador de espectro en barras (tarjeta superior del diseño Moderno).
 * Graves a la izquierda, agudos a la derecha; cada barra con su color del arcoíris
 * y una marca de pico que cae despacio. setSpectrum() ~30 veces por segundo.
 */
class SpectrumView(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var day = true
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private var values = FloatArray(AudioLevel.SPEC)
    private val peaks = FloatArray(AudioLevel.SPEC)
    private val peakHold = LongArray(AudioLevel.SPEC)
    private val colors = IntArray(AudioLevel.SPEC)
    private var t0 = SystemClock.uptimeMillis()

    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ghost = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cap = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    init {
        // Arcoíris de verde (graves) a celeste, azul, violeta, rosado y naranjo (agudos)
        val hsv = FloatArray(3)
        for (i in colors.indices) {
            val u = i.toFloat() / (colors.size - 1)
            hsv[0] = (150f + 230f * u) % 360f      // 150° verde → 20° naranjo dando la vuelta
            hsv[1] = 0.78f
            hsv[2] = 0.98f
            colors[i] = Color.HSVToColor(hsv)
        }
    }

    fun setSpectrum(s: FloatArray) {
        if (values.size != s.size) values = FloatArray(s.size)
        System.arraycopy(s, 0, values, 0, minOf(s.size, values.size))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val n = values.size
        val padX = 14f * d; val padY = 9f * d
        val slot = (w - 2 * padX) / n
        val bw = slot * 0.62f
        val maxH = h - 2 * padY
        val radius = minOf(bw / 2f, 3f * d)
        val now = SystemClock.uptimeMillis()
        val t = (now - t0) / 1000.0

        ghost.color = if (day) Color.argb(18, 0, 0, 0) else Color.argb(22, 255, 255, 255)
        for (i in 0 until n) {
            val x = padX + i * slot + (slot - bw) / 2f
            // En reposo: barritas mínimas que ondulan suave
            val idle = (0.05f + 0.03f * sin(t * 1.6 + i * 0.45).toFloat())
            val v = maxOf(values[i], idle).coerceIn(0f, 1f)
            val bh = maxOf(bw, v * maxH)

            // Carril de fondo (barra vacía)
            r.set(x, padY, x + bw, h - padY)
            c.drawRoundRect(r, radius, radius, ghost)

            // Barra
            bar.color = colors[i]
            bar.alpha = if (day) 230 else 245
            r.set(x, h - padY - bh, x + bw, h - padY)
            c.drawRoundRect(r, radius, radius, bar)

            // Pico: se queda un momento arriba y luego cae
            if (v >= peaks[i]) { peaks[i] = v; peakHold[i] = now }
            else if (now - peakHold[i] > 350) peaks[i] = maxOf(v, peaks[i] - 0.012f)
            if (peaks[i] > 0.12f) {
                val py = h - padY - peaks[i] * maxH - 3f * d
                cap.color = if (day) Color.argb(200, 40, 44, 52) else Color.argb(230, 255, 255, 255)
                r.set(x, py - 2f * d, x + bw, py)
                c.drawRoundRect(r, 1f * d, 1f * d, cap)
            }
        }
        postInvalidateDelayed(33)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) invalidate()
    }
}
