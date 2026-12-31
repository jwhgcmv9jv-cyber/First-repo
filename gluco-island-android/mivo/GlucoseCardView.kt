package com.autovpn.switcher // при необходимости замените на пакет проекта

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import java.util.Date
import kotlin.math.max
import kotlin.math.min

/**
 * Карточка глюкозы — такая же, как в «Глюко‑острове»: крупное значение, стрелка тренда,
 * шкала «низкий / норма / высокий», изменение за интервал и время замера.
 *
 * Один самостоятельный View без ресурсов и библиотек. Данные — из broadcast
 * com.autovpn.switcher.GLUCOSE: `card.show(intent)`. В Compose: `AndroidView({ GlucoseCardView(it) })`.
 */
class GlucoseCardView(context: Context) : View(context) {

    private var value = "––"
    private var unit = ""
    private var delta = ""
    private var time = 0L
    private var tint = GREEN
    private var degrees = Float.NaN
    private var twin = false
    private var mgdl = Float.NaN
    private var low = 70f
    private var high = 180f

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private fun sp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        textSize = sp(56f)
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(14f) }
    private val path = Path()
    private val rect = RectF()

    private val pad = dp(22f)
    private val barHeight = dp(18f)
    private val gap = dp(8f)
    private val barGap = dp(14f) // под запятой в «5,8» маркер не должен её задевать
    private val topPad = dp(18f)
    private val bottomPad = dp(16f)

    private val numberHeight get() = -number.fontMetrics.ascent * 0.86f
    private val smallHeight get() = small.fontMetrics.run { descent - ascent }

    // Раз в 15 с обновляем «N мин назад», пока карточка на экране.
    private val ticker = object : Runnable {
        override fun run() {
            describe()
            invalidate()
            postDelayed(this, 15_000)
        }
    }

    /** Показать замер из com.autovpn.switcher.GLUCOSE. */
    fun show(i: Intent) {
        value = i.getStringExtra("value") ?: "––"
        unit = i.getStringExtra("unit") ?: ""
        time = i.getLongExtra("time", 0L)
        delta = i.getStringExtra("delta") ?: ""
        val trend = i.getStringExtra("trend") ?: ""
        low = i.getIntExtra("low", 70).toFloat()
        high = i.getIntExtra("high", 180).toFloat()
        // Нет mgdl (другой отправитель) — считаем из показанного значения.
        mgdl = i.getFloatExtra("mgdl", Float.NaN)
        if (mgdl.isNaN()) {
            val v = value.replace(',', '.').toFloatOrNull()
            mgdl = when {
                v == null -> Float.NaN
                unit.startsWith("ммоль") || unit.startsWith("mmol") -> v * 18.0182f
                else -> v
            }
        }
        degrees = i.getFloatExtra("degrees", glyphDegrees(trend))
        twin = trend == "⇈" || trend == "⇊"
        tint = if (i.hasExtra("color")) i.getIntExtra("color", GREEN) else when {
            mgdl < low -> RED
            mgdl > high -> AMBER
            else -> GREEN
        }
        describe()
        invalidate()
    }

    private fun glyphDegrees(t: String) = when (t) {
        "⇈", "↑" -> 90f
        "↗" -> 45f
        "→" -> 0f
        "↘" -> -45f
        "↓", "⇊" -> -90f
        else -> Float.NaN
    }

    private fun age(): String {
        if (time <= 0) return ""
        val m = max(0L, (System.currentTimeMillis() - time) / 60_000)
        val ago = if (m == 0L) "только что" else "$m мин назад"
        return ago + " · " + DateFormat.getTimeFormat(context).format(Date(time))
    }

    private fun describe() {
        contentDescription = listOf("Глюкоза $value $unit", delta, age())
            .filter { it.isNotEmpty() }.joinToString(", ")
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val h = topPad + numberHeight + barGap + barHeight + gap + smallHeight + bottomPad
        setMeasuredDimension(
            resolveSize(dp(320f).toInt(), widthSpec), resolveSize(h.toInt(), heightSpec)
        )
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        rect.set(0f, 0f, w, height.toFloat())
        fill.color = Color.BLACK
        c.drawRoundRect(rect, dp(30f), dp(30f), fill)

        // Значение и единицы на одной базовой линии, стрелка справа.
        val base = topPad + numberHeight
        number.color = tint
        c.drawText(value, pad, base, number)
        small.color = GRAY
        small.textAlign = Paint.Align.LEFT
        c.drawText(unit, pad + number.measureText(value) + dp(8f), base, small)
        if (!degrees.isNaN()) {
            val s = dp(48f)
            drawArrow(c, w - pad - s / 2, base - numberHeight / 2, s)
        }

        var y = base + barGap
        drawBar(c, y + barHeight / 2)
        y += barHeight + gap

        val text = y - small.fontMetrics.ascent
        small.color = Color.WHITE
        c.drawText(delta, pad, text, small)
        small.color = GRAY
        small.textAlign = Paint.Align.RIGHT
        c.drawText(age(), w - pad, text, small)
    }

    private fun drawArrow(c: Canvas, cx: Float, cy: Float, s: Float) {
        stroke.color = tint
        stroke.strokeWidth = s * if (twin) 0.09f else 0.12f
        c.save()
        c.translate(cx, cy)
        c.rotate(-degrees)
        if (twin) {
            arrow(c, -s * 0.24f, s * 0.34f, s * 0.15f)
            arrow(c, s * 0.24f, s * 0.34f, s * 0.15f)
        } else {
            arrow(c, 0f, s * 0.36f, s * 0.26f)
        }
        c.restore()
    }

    private fun arrow(c: Canvas, y: Float, half: Float, head: Float) {
        path.reset()
        path.moveTo(-half, y)
        path.lineTo(half, y)
        path.moveTo(half - head, y - head)
        path.lineTo(half, y)
        path.lineTo(half - head, y + head)
        c.drawPath(path, stroke)
    }

    private fun barX(mg: Float): Float {
        val inset = pad + barHeight / 2
        return inset + (min(MAX, max(MIN, mg)) - MIN) / (MAX - MIN) * (width - 2 * inset)
    }

    private fun drawBar(c: Canvas, cy: Float) {
        val t = dp(3f)
        val xl = barX(low)
        val xh = barX(high)
        fill.color = dim(RED)
        rect.set(barX(MIN), cy - t, xl, cy + t)
        c.drawRoundRect(rect, t, t, fill)
        fill.color = dim(GREEN)
        c.drawRect(xl + dp(2f), cy - t, xh - dp(2f), cy + t, fill)
        fill.color = dim(AMBER)
        rect.set(xh, cy - t, barX(MAX), cy + t)
        c.drawRoundRect(rect, t, t, fill)
        if (!mgdl.isNaN()) {
            val r = barHeight / 2 - dp(1f)
            fill.color = Color.BLACK
            c.drawCircle(barX(mgdl), cy, r, fill)
            fill.color = Color.WHITE
            c.drawCircle(barX(mgdl), cy, r - dp(3f), fill)
        }
    }

    private fun dim(color: Int) = (color and 0x00FFFFFF) or (0xCC shl 24)

    private companion object {
        const val MIN = 40f
        const val MAX = 300f
        val RED = 0xFFFF453A.toInt()
        val GREEN = 0xFF30D158.toInt()
        val AMBER = 0xFFFFB020.toInt()
        val GRAY = 0xFFAAAAAA.toInt()
    }
}
