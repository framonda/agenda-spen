package app.agendapapel.ink

import android.graphics.Path
import android.graphics.RectF
import app.agendapapel.data.StrokeEntity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Trazo en memoria. [pts] intercala x, y, presión y tiempo relativo (ms) por punto,
 * en unidades de página (ancho = [PageGeometry.PAGE_W]).
 */
class Stroke(
    var id: Long,
    var row: Int,
    var col: Int,
    val color: Int,
    val width: Float,
    val startTime: Long,
    pts: FloatArray,
    var kind: Int = StrokeEntity.KIND_INK,
) {
    var pts: FloatArray = pts
        private set
    val size: Int get() = pts.size / 4
    fun x(i: Int) = pts[i * 4]
    fun y(i: Int) = pts[i * 4 + 1]
    fun p(i: Int) = pts[i * 4 + 2]
    fun t(i: Int) = pts[i * 4 + 3]

    private var cachedPath: Path? = null
    private var cachedBounds: RectF? = null

    val bounds: RectF
        get() = cachedBounds ?: RectF().also { r ->
            if (size == 0) return@also
            r.set(x(0), y(0), x(0), y(0))
            for (i in 1 until size) r.union(x(i), y(i))
            cachedBounds = r
        }

    val outline: Path get() = cachedPath ?: InkOutline.build(this).also { cachedPath = it }

    fun translate(dy: Float): Stroke {
        val n = pts.copyOf()
        for (i in 0 until size) n[i * 4 + 1] += dy
        return Stroke(id, row, col, color, width, startTime, n, kind)
    }

    fun pathLength(): Float {
        var l = 0f
        for (i in 1 until size) l += hypot(x(i) - x(i - 1), y(i) - y(i - 1))
        return l
    }

    /** Cantidad de veces que el trazo cambia de dirección horizontal (para detectar garabatos). */
    fun xReversals(minStep: Float = 8f): Int {
        var dir = 0
        var count = 0
        var anchor = if (size > 0) x(0) else 0f
        for (i in 1 until size) {
            val dx = x(i) - anchor
            if (abs(dx) < minStep) continue
            val d = if (dx > 0) 1 else -1
            if (dir != 0 && d != dir) count++
            dir = d
            anchor = x(i)
        }
        return count
    }

    fun hits(px: Float, py: Float, radius: Float): Boolean {
        val b = bounds
        if (px < b.left - radius || px > b.right + radius || py < b.top - radius || py > b.bottom + radius) return false
        for (i in 0 until size) if (hypot(x(i) - px, y(i) - py) <= radius) return true
        // segmentos
        for (i in 1 until size) if (segDist(px, py, x(i - 1), y(i - 1), x(i), y(i)) <= radius) return true
        return false
    }

    fun toEntity(pageKey: String) = StrokeEntity(
        id = id, pageKey = pageKey, row = row, col = col, color = color, width = width,
        points = InkCodec.encode(startTime, pts), kind = kind,
    )

    companion object {
        fun fromEntity(e: StrokeEntity): Stroke {
            val (start, pts) = InkCodec.decode(e.points)
            return Stroke(e.id, e.row, e.col, e.color, e.width, start, pts, e.kind)
        }

        private fun segDist(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            if (len2 == 0f) return hypot(px - ax, py - ay)
            val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
            return hypot(px - (ax + t * dx), py - (ay + t * dy))
        }
    }
}

object InkCodec {
    fun encode(start: Long, pts: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(8 + 4 + pts.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(start)
        buf.putInt(pts.size)
        for (f in pts) buf.putFloat(f)
        return buf.array()
    }

    fun decode(bytes: ByteArray): Pair<Long, FloatArray> {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val start = buf.long
        val n = buf.int
        val arr = FloatArray(n) { buf.float }
        return start to arr
    }
}

/** Arma el contorno relleno del trazo: el ancho varía con la presión, como una birome/fibra. */
object InkOutline {
    fun widthAt(s: Stroke, i: Int): Float {
        val p = s.p(i).coerceIn(0f, 1f)
        return s.width * (0.45f + 0.9f * p)
    }

    fun build(s: Stroke): Path {
        val path = Path()
        val n = s.size
        if (n == 0) return path
        if (n == 1) {
            path.addCircle(s.x(0), s.y(0), widthAt(s, 0) / 2f, Path.Direction.CW)
            return path
        }
        val lx = FloatArray(n)
        val ly = FloatArray(n)
        val rx = FloatArray(n)
        val ry = FloatArray(n)
        for (i in 0 until n) {
            val a = (i - 1).coerceAtLeast(0)
            val b = (i + 1).coerceAtMost(n - 1)
            var dx = s.x(b) - s.x(a)
            var dy = s.y(b) - s.y(a)
            val len = hypot(dx, dy).takeIf { it > 0.0001f } ?: 1f
            dx /= len; dy /= len
            val hw = widthAt(s, i) / 2f
            lx[i] = s.x(i) - dy * hw; ly[i] = s.y(i) + dx * hw
            rx[i] = s.x(i) + dy * hw; ry[i] = s.y(i) - dx * hw
        }
        path.moveTo(lx[0], ly[0])
        for (i in 1 until n) {
            val mx = (lx[i - 1] + lx[i]) / 2f
            val my = (ly[i - 1] + ly[i]) / 2f
            path.quadTo(lx[i - 1], ly[i - 1], mx, my)
        }
        path.lineTo(lx[n - 1], ly[n - 1])
        path.lineTo(rx[n - 1], ry[n - 1])
        for (i in n - 2 downTo 0) {
            val mx = (rx[i + 1] + rx[i]) / 2f
            val my = (ry[i + 1] + ry[i]) / 2f
            path.quadTo(rx[i + 1], ry[i + 1], mx, my)
        }
        path.lineTo(rx[0], ry[0])
        path.close()
        // puntas redondeadas
        path.addCircle(s.x(0), s.y(0), widthAt(s, 0) / 2f, Path.Direction.CW)
        path.addCircle(s.x(n - 1), s.y(n - 1), widthAt(s, n - 1) / 2f, Path.Direction.CW)
        return path
    }
}
