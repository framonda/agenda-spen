package app.agendapapel.ink

import android.graphics.RectF
import app.agendapapel.data.StrokeEntity
import kotlin.math.max
import kotlin.math.min

enum class Gesture { INK, STRIKE, SCRIBBLE }

/** Reconoce los gestos de papel: tachar una tarea con una raya, o borrarla con un garabato encima. */
object Gestures {
    fun classify(s: Stroke, others: List<Stroke>, geo: PageGeometry): Gesture {
        val b = s.bounds
        val rowInk = others.filter { it !== s && it.row == s.row && it.kind == StrokeEntity.KIND_INK }
        val inkBox = InkRender.bounds(rowInk) ?: return Gesture.INK

        // Garabato: muchos ida y vuelta horizontales sobre tinta existente.
        val len = s.pathLength()
        if (b.width() > 40f && s.xReversals(10f) >= 4 && len > 3.2f * b.width() && overlapRatio(b, inkBox) > 0.5f) {
            return Gesture.SCRIBBLE
        }

        // Raya: casi recta, horizontal, que cruza la mayor parte de lo escrito en el renglón.
        if (geo.template == Template.DAY || geo.template == Template.LIST) {
            val textInk = rowInk.filter { it.col == geo.textCol }
            val textBox = InkRender.bounds(textInk) ?: return Gesture.INK
            val straight = len <= b.width() * 1.18f
            val flat = b.height() <= PageGeometry.ROW_H * 0.4f
            val coversX = (min(b.right, textBox.right) - max(b.left, textBox.left)) >= textBox.width() * 0.7f
            val midY = (b.top + b.bottom) / 2f
            val crossesY = midY > textBox.top - 6f && midY < textBox.bottom + 6f
            if (straight && flat && coversX && crossesY && b.width() > 60f) return Gesture.STRIKE
        }
        return Gesture.INK
    }

    /** Cuánto se superponen el garabato y la tinta (respecto del más chico de los dos). */
    private fun overlapRatio(a: RectF, b: RectF): Float {
        val w = min(a.right, b.right) - max(a.left, b.left)
        val h = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (w <= 0 || h <= 0) return 0f
        val area = max(1f, min(a.width() * max(a.height(), 1f), b.width() * max(b.height(), 1f)))
        return (w * h) / area
    }

    /**
     * ¿El renglón empieza con un guión? (en la agenda, el guión marca el comienzo de una tarea nueva).
     * Es un trazo corto, horizontal, que está antes que todo lo demás escrito en el renglón.
     */
    fun startsWithDash(rowTextInk: List<Stroke>, geo: PageGeometry): Boolean {
        if (rowTextInk.isEmpty()) return false
        val first = rowTextInk.minByOrNull { it.bounds.left } ?: return false
        val b = first.bounds
        val w = b.width()
        val isDash = w in 12f..120f &&
            b.height() <= PageGeometry.ROW_H * 0.3f &&
            first.pathLength() <= w * 1.4f + 6f
        if (!isDash) return false
        val nearStart = b.left < geo.columns[geo.textCol] + 220f
        val othersAfter = rowTextInk.all { it === first || it.bounds.left > b.right - 8f }
        return nearStart && othersAfter
    }

    fun overlapping(scribble: Stroke, strokes: List<Stroke>): List<Stroke> {
        val b = RectF(scribble.bounds).apply { inset(-6f, -6f) }
        return strokes.filter { it !== scribble && RectF.intersects(b, it.bounds) }
    }
}
