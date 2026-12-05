package app.agendapapel.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

object InkRender {
    val PAPER = android.graphics.Color.rgb(0xF8, 0xF0, 0xDC)

    fun bounds(strokes: List<Stroke>): RectF? {
        if (strokes.isEmpty()) return null
        val r = RectF(strokes[0].bounds)
        strokes.forEach { r.union(it.bounds) }
        return r
    }

    /** Dibuja los trazos recortados a su contenido, con alto [heightPx]. */
    fun toBitmap(strokes: List<Stroke>, heightPx: Int, maxWidthPx: Int = heightPx * 8, background: Int = PAPER): Bitmap? {
        val b = bounds(strokes) ?: return null
        val pad = 12f
        b.inset(-pad, -pad)
        val scale = heightPx / b.height()
        val w = (b.width() * scale).toInt().coerceIn(1, maxWidthPx)
        val bmp = Bitmap.createBitmap(w, heightPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(background)
        c.scale(scale, scale)
        c.translate(-b.left, -b.top)
        draw(c, strokes)
        return bmp
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    fun draw(c: Canvas, strokes: List<Stroke>, alpha: Int = 255) {
        for (s in strokes) {
            paint.color = s.color
            paint.alpha = alpha
            c.drawPath(s.outline, paint)
        }
    }
}
