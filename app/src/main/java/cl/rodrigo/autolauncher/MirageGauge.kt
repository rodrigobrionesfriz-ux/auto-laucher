package cl.rodrigo.autolauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Velocímetro del diseño Mirage: arco de 270° con puntos, números cada 40 km/h,
 * arco naranjo-rojo que se llena con la velocidad, aguja blanca y número grande al centro.
 */
class MirageGauge @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) :
    View(ctx, attrs), Gauge {

    override var limit = 100
    override var heading = ""
        set(v) { field = v; invalidate() }
    override var status = ""
        set(v) { field = v; invalidate() }

    private val MAX = 220f
    private val START = 135f
    private val SWEEP = 270f
    private var target = 0f
    private var shown = 0f

    private val d = resources.displayMetrics.density
    private val tfBold = Fonts.bold(ctx)
    private val tfMid = Fonts.medium(ctx)

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val needle = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; color = Color.WHITE }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Color.WHITE }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val oval = RectF()
    private var lastW = 0; private var lastH = 0

    override fun setSpeed(kmh: Int) { target = kmh.toFloat().coerceIn(0f, MAX); postInvalidateOnAnimation() }
    override fun setLights(on: Boolean) {}

    private fun angleFor(v: Float) = START + SWEEP * (v / MAX)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // Suavizado de la aguja
        shown += (target - shown) * 0.18f
        if (kotlin.math.abs(target - shown) > 0.2f) postInvalidateOnAnimation() else shown = target

        val r = min(w, h * 1.12f) / 2f * 0.86f
        val cx = w / 2f
        val cy = h / 2f + r * 0.10f
        val sw = r * 0.085f
        oval.set(cx - r, cy - r, cx + r, cy + r)

        // Carril del arco
        track.strokeWidth = sw
        track.color = Color.argb(60, 255, 255, 255)
        c.drawArc(oval, START, SWEEP, false, track)

        // Arco de velocidad: naranjo → rojo
        if (lastW != width || lastH != height) {
            lastW = width; lastH = height
            val g = SweepGradient(cx, cy, intArrayOf(
                Color.parseColor("#FF4D3A"), Color.parseColor("#FF6A3D"), Color.parseColor("#FFB15C"),
                Color.parseColor("#FF4D3A")), floatArrayOf(0f, 0.25f, 0.6f, 1f))
            val m = Matrix(); m.setRotate(START - 10f, cx, cy); g.setLocalMatrix(m)
            fill.shader = g
        }
        fill.strokeWidth = sw
        val sweepNow = SWEEP * (shown / MAX)
        if (sweepNow > 0.5f) c.drawArc(oval, START, sweepNow, false, fill)

        // Puntos cada 20 km/h y números cada 40
        val dotR = r * 0.80f
        val labR = r * 0.64f
        label.typeface = tfMid
        label.textSize = r * 0.13f
        label.color = Color.argb(225, 255, 255, 255)
        dot.color = Color.argb(220, 255, 255, 255)
        var v = 0
        while (v <= MAX.toInt()) {
            val a = Math.toRadians(angleFor(v.toFloat()).toDouble())
            val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            c.drawCircle(cx + ca * dotR, cy + sa * dotR, if (v % 40 == 0) r * 0.028f else r * 0.018f, dot)
            if (v % 40 == 0) {
                c.drawText(v.toString(), cx + ca * labR, cy + sa * labR - (label.descent() + label.ascent()) / 2f, label)
            }
            v += 20
        }

        // Aguja: línea blanca desde el arco hacia adentro
        val a = Math.toRadians(angleFor(shown).toDouble())
        val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
        needle.strokeWidth = r * 0.035f
        c.drawLine(cx + ca * r * 1.02f, cy + sa * r * 1.02f, cx + ca * r * 0.70f, cy + sa * r * 0.70f, needle)

        // Número grande y unidad
        val over = shown > limit
        val near = shown > limit - 10
        big.typeface = tfBold
        big.textSize = r * 0.42f
        big.color = when {
            over -> Color.parseColor("#FF6B5A")
            near -> Color.parseColor("#FFC266")
            else -> Color.WHITE
        }
        unit.typeface = tfMid
        unit.textSize = r * 0.14f
        unit.color = Color.argb(215, 255, 255, 255)
        c.drawText("km/h", cx, cy - r * 0.20f, unit)
        c.drawText(Math.round(shown).toString(), cx, cy + r * 0.22f, big)
        // Estado del GPS abajo, en la abertura del arco (lejos de los números)
        if (status.isNotBlank()) {
            unit.textSize = r * 0.10f
            unit.color = Color.argb(150, 255, 255, 255)
            c.drawText(status, cx, cy + r * 0.86f, unit)
        }
    }
}
