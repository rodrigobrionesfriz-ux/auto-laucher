package cl.rodrigo.autolauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * Ondas de colores que se mueven con la música (tarjeta superior del diseño Moderno).
 * setLevel() recibe el nivel de audio 0..1 (~30 veces por segundo); sin música quedan
 * ondas suaves que se desplazan despacio.
 */
class WaveView(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    /** Fondo claro (true) u oscuro (false): cambia la mezcla de colores. */
    var day = true
        set(v) { field = v; shaders.clear(); invalidate() }

    private val d = resources.displayMetrics.density
    private var level = 0f
    private var phase = 0.0
    private var lastT = SystemClock.uptimeMillis()

    // Cada onda: color inicial, color final, largo de onda relativo, velocidad, amplitud relativa
    private class Wave(val c1: Int, val c2: Int, val k: Double, val speed: Double, val amp: Float, val offset: Double)
    private val waves = listOf(
        Wave(0xFF22D3EE.toInt(), 0xFF3B82F6.toInt(), 1.6, 1.00, 1.00f, 0.0),
        Wave(0xFFA855F7.toInt(), 0xFFEC4899.toInt(), 2.3, -1.35, 0.82f, 1.7),
        Wave(0xFF2BD99A.toInt(), 0xFF22D3EE.toInt(), 1.1, 0.70, 0.66f, 3.1),
        Wave(0xFFFF8A3D.toInt(), 0xFFFACC15.toInt(), 2.9, 1.80, 0.50f, 4.4),
    )
    private val shaders = HashMap<Int, Shader>()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d; strokeCap = Paint.Cap.ROUND
    }
    private val mid = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f * d }
    private val path = Path()
    private val clip = Path()
    private val rect = RectF()

    fun setLevel(v: Float) {
        // Sube rápido, baja despacio
        val t = v.coerceIn(0f, 1f)
        level = if (t > level) level + (t - level) * 0.55f else level + (t - level) * 0.12f
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        shaders.clear()
        clip.reset()
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        clip.addRoundRect(rect, 20f * d, 20f * d, Path.Direction.CW)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastT).coerceIn(0, 100)) / 1000.0
        lastT = now
        phase += dt * (1.2 + level * 4.0)

        c.save()
        c.clipPath(clip)
        val cy = h / 2f
        mid.color = if (day) 0x14000000 else 0x18FFFFFF
        c.drawLine(12f * d, cy, w - 12f * d, cy, mid)

        // En reposo: ondas suaves que "respiran"; con música crecen hasta casi el borde
        val breath = 0.85f + 0.15f * sin(phase * 0.45).toFloat()
        val baseAmp = h * 0.42f * (0.34f * breath + 0.66f * level)
        val step = 3f * d
        for ((i, wv) in waves.withIndex()) {
            val sh = shaders.getOrPut(i) {
                LinearGradient(0f, 0f, w, 0f, wv.c1, wv.c2, Shader.TileMode.CLAMP)
            }
            val amp = baseAmp * wv.amp
            path.reset()
            // Borde superior de la onda
            path.moveTo(0f, cy - y(0f, w, wv, amp))
            var x = step
            while (x <= w) {
                path.lineTo(x, cy - y(x, w, wv, amp))
                x += step
            }
            // Borde inferior (reflejo más bajo), de vuelta
            x = w
            while (x >= 0f) {
                path.lineTo(x, cy + y(x, w, wv, amp) * 0.55f)
                x -= step
            }
            path.close()
            fill.shader = sh
            fill.alpha = if (day) 70 else 95
            c.drawPath(path, fill)

            // Línea brillante en el borde superior
            path.reset()
            x = 0f
            path.moveTo(0f, cy - y(0f, w, wv, amp))
            while (x <= w) {
                path.lineTo(x, cy - y(x, w, wv, amp))
                x += step
            }
            line.shader = sh
            line.alpha = if (day) 200 else 235
            c.drawPath(path, line)
        }
        c.restore()

        // ~30 cuadros por segundo, aunque no llegue nivel (sin música)
        postInvalidateDelayed(33)
    }

    /** Altura de la onda en x: seno que se apaga hacia los bordes. */
    private fun y(x: Float, w: Float, wv: Wave, amp: Float): Float {
        val u = x / w
        val env = sin(PI * u).pow(1.6)
        return (amp * env * sin(2 * PI * wv.k * u + phase * wv.speed + wv.offset)).toFloat()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        lastT = SystemClock.uptimeMillis()
        if (visibility == VISIBLE) invalidate()
    }
}
