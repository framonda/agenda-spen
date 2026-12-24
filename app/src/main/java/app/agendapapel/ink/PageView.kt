package app.agendapapel.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import app.agendapapel.data.RowEntity
import app.agendapapel.data.StrokeEntity
import app.agendapapel.recog.AmountParser
import app.agendapapel.recog.TimeParser
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * La hoja de papel. Escribe sólo el S Pen (o cualquier lápiz); el dedo sirve para
 * desplazarse, cambiar de página deslizando y abrir el menú de un renglón.
 * Con el botón lateral del S Pen apretado, el lápiz borra.
 */
@SuppressLint("ViewConstructor")
class PageView(context: Context, geometry: PageGeometry) : View(context) {

    interface Listener {
        fun onStrokeFinished(stroke: Stroke)
        fun onErase(erased: List<Stroke>)
        fun onRowTap(row: Int, col: Int, byPen: Boolean)
        fun onRowLongPress(row: Int)
        fun onSwipe(direction: Int)
        fun onZoomChanged(zoom: Float) {}
    }

    var listener: Listener? = null

    var geometry: PageGeometry = geometry
        set(v) { field = v; invalidate() }

    var rows: Int = PageGeometry.DAY_ROWS
        set(v) { if (field != v) { field = v; clampScroll(); invalidate() } }

    var title: String = ""
        set(v) { field = v; invalidate() }
    var subtitle: String = ""
        set(v) { field = v; invalidate() }
    var headerRight: String = ""
        set(v) { field = v; invalidate() }

    var inkColor: Int = Color.rgb(0x1F, 0x3A, 0x68)
    var inkWidth: Float = 4.2f

    private val strokes = ArrayList<Stroke>()
    private var rowStates: Map<Int, RowEntity> = emptyMap()

    fun setStrokes(list: List<Stroke>) {
        strokes.clear(); strokes.addAll(list); invalidate()
    }

    fun currentStrokes(): List<Stroke> = strokes.toList()

    fun removeStrokes(ids: Collection<Stroke>) {
        strokes.removeAll(ids.toSet()); invalidate()
    }

    fun removeRows(rows: Collection<Int>) {
        val set = rows.toSet()
        strokes.removeAll { it.row in set }; invalidate()
    }

    fun addStroke(s: Stroke) {
        strokes.add(s); invalidate()
    }

    fun refresh() = invalidate()

    fun setRowStates(list: List<RowEntity>) {
        rowStates = list.associateBy { it.row }; invalidate()
    }

    // --------------------------------------------------------------- escala y scroll (en unidades de página)

    /** Zoom elegido con dos dedos (1 = la hoja entra justa de ancho). */
    var zoom: Float = 1f
        set(v) { field = v.coerceIn(MIN_ZOOM, MAX_ZOOM); clampScroll(); invalidate() }

    private val scale: Float get() = if (width > 0) width / PageGeometry.PAGE_W * zoom else zoom
    private var scrollUnits = 0f
    private var scrollXUnits = 0f
    private val scroller = OverScroller(context)

    private fun maxScroll(): Float = max(0f, geometry.contentHeight(rows) - height / scale)
    private fun maxScrollX(): Float = max(0f, PageGeometry.PAGE_W - width / scale)

    private fun clampScroll() {
        scrollUnits = scrollUnits.coerceIn(0f, maxScroll())
        scrollXUnits = scrollXUnits.coerceIn(0f, maxScrollX())
    }

    /** Cambia el zoom manteniendo fijo el centro de lo que se ve (botones +/-). */
    fun zoomAround(z: Float) {
        if (width == 0) { zoom = z; return }
        val cx = ux(width / 2f); val cy = uy(height / 2f)
        zoom = z
        scrollXUnits = cx - width / 2f / scale
        scrollUnits = cy - height / 2f / scale
        clampScroll()
        invalidate()
    }

    fun scrollToRow(row: Int) {
        scrollUnits = (geometry.rowTop(row) - 2 * PageGeometry.ROW_H).coerceIn(0f, maxScroll()); invalidate()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollUnits = scroller.currY / 100f
            scrollXUnits = scroller.currX / 100f
            clampScroll()
            postInvalidateOnAnimation()
        }
    }

    private fun ux(x: Float) = x / scale + scrollXUnits
    private fun uy(y: Float) = y / scale + scrollUnits

    // --------------------------------------------------------------- lápiz

    private var penPts = FloatArray(512)
    private var penCount = 0
    private var penStart = 0L
    private var penActive = false
    private var erasing = false
    private val erasedThisGesture = ArrayList<Stroke>()
    private var penMaxMove = 0f

    private fun addPenPoint(x: Float, y: Float, p: Float, t: Long) {
        if (penCount * 4 + 4 > penPts.size) penPts = penPts.copyOf(penPts.size * 2)
        val ux = ux(x); val uy = uy(y)
        if (penCount > 0) {
            val px = penPts[(penCount - 1) * 4]; val py = penPts[(penCount - 1) * 4 + 1]
            if (hypot(ux - px, uy - py) < 0.6f) return
            penMaxMove = max(penMaxMove, hypot(ux - penPts[0], uy - penPts[1]))
        }
        penPts[penCount * 4] = ux
        penPts[penCount * 4 + 1] = uy
        penPts[penCount * 4 + 2] = if (p <= 0f) 0.5f else p
        penPts[penCount * 4 + 3] = (t - penStart).toFloat()
        penCount++
    }

    private fun liveStroke(): Stroke =
        Stroke(0, -1, -1, inkColor, inkWidth, penStart, penPts.copyOf(penCount * 4))

    private fun eraseAt(x: Float, y: Float) {
        val ux = ux(x); val uy = uy(y)
        val hit = strokes.filter { it.hits(ux, uy, 16f) }
        if (hit.isNotEmpty()) {
            strokes.removeAll(hit.toSet())
            erasedThisGesture.addAll(hit)
            invalidate()
        }
        eraserX = ux; eraserY = uy
    }

    private var eraserX = -1f
    private var eraserY = -1f

    private fun isPen(ev: MotionEvent): Boolean {
        val t = ev.getToolType(0)
        return t == MotionEvent.TOOL_TYPE_STYLUS || t == MotionEvent.TOOL_TYPE_ERASER
    }

    private fun wantsErase(ev: MotionEvent): Boolean =
        ev.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
            (ev.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 ||
            (ev.buttonState and MotionEvent.BUTTON_SECONDARY) != 0

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (isPen(ev) || penActive) return onPen(ev)
        return onFinger(ev)
    }

    private fun onPen(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                requestUnbufferedDispatch(ev)
                scroller.forceFinished(true)
                penActive = true
                erasing = wantsErase(ev)
                erasedThisGesture.clear()
                penCount = 0
                penMaxMove = 0f
                penStart = ev.eventTime
                if (erasing) eraseAt(ev.x, ev.y) else addPenPoint(ev.x, ev.y, ev.pressure, ev.eventTime)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!erasing && wantsErase(ev) && penCount < 4) {
                    // apretó el botón justo al empezar: pasa a goma
                    erasing = true; penCount = 0
                }
                for (h in 0 until ev.historySize) {
                    if (erasing) eraseAt(ev.getHistoricalX(h), ev.getHistoricalY(h))
                    else addPenPoint(ev.getHistoricalX(h), ev.getHistoricalY(h), ev.getHistoricalPressure(h), ev.getHistoricalEventTime(h))
                }
                if (erasing) eraseAt(ev.x, ev.y) else addPenPoint(ev.x, ev.y, ev.pressure, ev.eventTime)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                penActive = false
                if (erasing) {
                    eraserX = -1f
                    if (erasedThisGesture.isNotEmpty()) listener?.onErase(erasedThisGesture.toList())
                    erasedThisGesture.clear()
                } else if (penCount > 0) {
                    val s = liveStroke()
                    val b = s.bounds
                    val row = geometry.rowAt((b.top + b.bottom) / 2f).coerceIn(0, rows - 1)
                    val col = geometry.colAt(s.x(0))
                    val isTap = penMaxMove < 10f && ev.eventTime - penStart < 300
                    if (isTap && (col == geometry.timeCol || col == geometry.checkCol)) {
                        penCount = 0
                        listener?.onRowTap(row, col, true)
                    } else {
                        s.row = row; s.col = col
                        strokes.add(s)
                        penCount = 0
                        listener?.onStrokeFinished(s)
                    }
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                penActive = false
                penCount = 0
                if (erasedThisGesture.isNotEmpty()) listener?.onErase(erasedThisGesture.toList())
                erasedThisGesture.clear()
                eraserX = -1f
                invalidate()
            }
        }
        return true
    }

    // --------------------------------------------------------------- dedo

    private var scaling = false

    private val scaleDetector = android.view.ScaleGestureDetector(context, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: android.view.ScaleGestureDetector): Boolean {
            scaling = true
            scroller.forceFinished(true)
            return true
        }

        override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
            // mantiene fijo el punto entre los dedos
            val fx = ux(d.focusX); val fy = uy(d.focusY)
            zoom *= d.scaleFactor
            scrollXUnits = fx - d.focusX / scale
            scrollUnits = fy - d.focusY / scale
            clampScroll()
            invalidate()
            return true
        }

        override fun onScaleEnd(d: android.view.ScaleGestureDetector) {
            listener?.onZoomChanged(zoom)
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scaling || e2.pointerCount > 1) return true
            scrollUnits += dy / scale
            scrollXUnits += dx / scale
            clampScroll()
            invalidate()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (scaling) return true
            val start = e1 ?: return false
            val dx = e2.x - start.x
            val dy = e2.y - start.y
            if (abs(dx) > abs(dy) * 1.6f && abs(dx) > width * 0.18f && abs(vx) > 600) {
                // con zoom, primero se recorre la hoja; al llegar al borde, se cambia de día
                val atEdge = maxScrollX() < 1f ||
                    (dx < 0 && startScrollX >= maxScrollX() - 2f) || (dx > 0 && startScrollX <= 2f)
                if (atEdge) {
                    listener?.onSwipe(if (dx < 0) 1 else -1)
                    return true
                }
            }
            scroller.fling(
                (scrollXUnits * 100).toInt(), (scrollUnits * 100).toInt(),
                (-vx / scale * 100).toInt(), (-vy / scale * 100).toInt(),
                0, (maxScrollX() * 100).toInt(), 0, (maxScroll() * 100).toInt(),
            )
            postInvalidateOnAnimation()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            // doble toque con el dedo: alterna entre ver la hoja entera y la vista ampliada
            val fx = ux(e.x); val fy = uy(e.y)
            zoom = if (zoom > 1.05f) 1f else 1.7f
            scrollXUnits = fx - e.x / scale
            scrollUnits = fy - e.y / scale
            clampScroll()
            invalidate()
            listener?.onZoomChanged(zoom)
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val row = geometry.rowAt(uy(e.y))
            if (row in 0 until rows) listener?.onRowTap(row, geometry.colAt(ux(e.x)), false)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (scaling) return
            val row = geometry.rowAt(uy(e.y))
            if (row in 0 until rows) {
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                listener?.onRowLongPress(row)
            }
        }
    })

    private var startScrollX = 0f

    private fun onFinger(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            scaling = false
            startScrollX = scrollXUnits
        }
        scaleDetector.onTouchEvent(ev)
        gestures.onTouchEvent(ev)
        return true
    }

    // --------------------------------------------------------------- dibujo

    private val linePaint = Paint().apply { color = Color.rgb(0xA9, 0xC2, 0xD6); strokeWidth = 1.6f }
    private val marginPaint = Paint().apply { color = Color.rgb(0xD9, 0x8C, 0x8C); strokeWidth = 2f }
    private val colPaint = Paint().apply { color = Color.rgb(0xC9, 0xBF, 0xA8); strokeWidth = 1.6f }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x4A, 0x33, 0x28); textSize = 54f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x8A, 0x76, 0x66); textSize = 30f
        typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    }
    private val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x4A, 0x33, 0x28); textSize = 40f; textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x2E, 0x7D, 0x5B); textSize = 22f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val noteRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x8A, 0x76, 0x66); textSize = 22f; textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
    }
    private val colTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0xA0, 0x90, 0x80); textSize = 22f
        typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x8A, 0x76, 0x66); style = Paint.Style.STROKE; strokeWidth = 3f
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x2E, 0x7D, 0x5B); style = Paint.Style.STROKE; strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val strikePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND
    }
    private val contPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 0x2E, 0x7D, 0x5B); strokeWidth = 5f; strokeCap = Paint.Cap.ROUND
    }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f; color = Color.GRAY
        pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(InkRender.PAPER)
        canvas.save()
        canvas.scale(scale, scale)
        canvas.translate(-scrollXUnits, -scrollUnits)
        val visTop = scrollUnits
        val visBottom = scrollUnits + height / scale
        val g = geometry

        // encabezado
        canvas.drawText(title, 30f, 78f, titlePaint)
        if (subtitle.isNotEmpty()) canvas.drawText(subtitle, 30f, 122f, subPaint)
        if (headerRight.isNotEmpty()) canvas.drawText(headerRight, PageGeometry.PAGE_W - 30f, 78f, rightPaint)
        g.columnTitles.forEachIndexed { i, t ->
            if (t.isNotEmpty()) canvas.drawText(t, g.columns[i] + 12f, PageGeometry.TOP - 12f, colTitlePaint)
        }

        // renglones
        val firstRow = max(0, g.rowAt(visTop) - 1)
        val lastRow = (g.rowAt(visBottom) + 1).coerceAtMost(rows - 1)
        val bottom = g.rowBottom(rows - 1)
        canvas.drawLine(0f, PageGeometry.TOP, PageGeometry.PAGE_W, PageGeometry.TOP, linePaint)
        for (r in firstRow..lastRow) {
            val y = g.rowBottom(r)
            canvas.drawLine(0f, y, PageGeometry.PAGE_W, y, linePaint)
        }
        // columnas
        when (g.template) {
            Template.DAY -> {
                canvas.drawLine(g.columns[1], PageGeometry.TOP - 40f, g.columns[1], bottom, marginPaint)
                canvas.drawLine(g.columns[1] + 6f, PageGeometry.TOP - 40f, g.columns[1] + 6f, bottom, marginPaint)
            }
            Template.ACCOUNT -> {
                canvas.drawLine(g.columns[1], PageGeometry.TOP - 40f, g.columns[1], bottom, colPaint)
                canvas.drawLine(g.columns[2], PageGeometry.TOP - 40f, g.columns[2], bottom, colPaint)
            }
            Template.LIST -> {
                canvas.drawLine(g.columns[1], PageGeometry.TOP, g.columns[1], bottom, marginPaint)
            }
            Template.FREE -> Unit
        }

        // marcas por renglón (casilleros, hora reconocida, montos…)
        for (r in firstRow..lastRow) {
            val st = rowStates[r]
            val top = g.rowTop(r)
            val mid = top + PageGeometry.ROW_H / 2f
            if (g.template == Template.LIST && st?.cont != true) {
                canvas.drawCircle(g.columns[1] / 2f, mid, 22f, checkPaint)
                if (st?.done == true) {
                    val cx = g.columns[1] / 2f
                    canvas.drawLine(cx - 14f, mid, cx - 4f, mid + 12f, tickPaint)
                    canvas.drawLine(cx - 4f, mid + 12f, cx + 18f, mid - 16f, tickPaint)
                }
            }
            if (st == null) continue
            if (st.cont) {
                // unión con el renglón de arriba: es la misma tarea
                val x = if (g.textCol > 0) g.columns[g.textCol] + 14f else 12f
                canvas.drawLine(x, top - PageGeometry.ROW_H * 0.45f, x, top + PageGeometry.ROW_H * 0.5f, contPaint)
            }
            if (g.template == Template.DAY && st.timeMinutes != null) {
                canvas.drawText("⏰ " + TimeParser.format(st.timeMinutes), 10f, top + 24f, smallPaint)
            }
            if (g.template == Template.ACCOUNT && st.amount != null) {
                canvas.drawText(AmountParser.format(st.amount), PageGeometry.PAGE_W - 8f, top + PageGeometry.ROW_H - 8f, noteRightPaint)
            }
            if (st.movedTo != null) {
                val d = runCatching { java.time.LocalDate.parse(st.movedTo) }.getOrNull()
                val label = d?.let { "→ pasada al %d/%d".format(it.dayOfMonth, it.monthValue) } ?: "→ pasada"
                canvas.drawText(label, PageGeometry.PAGE_W - 8f, top + 26f, noteRightPaint)
            }
            if (st.done && g.template == Template.DAY) {
                val struck = strokes.any { it.row == r && it.kind == StrokeEntity.KIND_STRIKE }
                if (!struck) {
                    val ink = strokes.filter { it.row == r && it.col == g.textCol }
                    InkRender.bounds(ink)?.let { b ->
                        strikePaint.color = inkColor
                        val y = (b.top + b.bottom) / 2f
                        canvas.drawLine(b.left - 6f, y, b.right + 6f, y, strikePaint)
                    }
                }
            }
        }

        // tinta
        for (s in strokes) {
            val b = s.bounds
            if (b.bottom < visTop || b.top > visBottom) continue
            val st = rowStates[s.row]
            inkPaint.color = s.color
            inkPaint.alpha = when {
                st?.movedTo != null -> 90
                st?.done == true && g.template == Template.DAY && s.kind == StrokeEntity.KIND_INK -> 120
                else -> 255
            }
            canvas.drawPath(s.outline, inkPaint)
        }
        if (penActive && !erasing && penCount > 0) {
            val live = liveStroke()
            inkPaint.color = live.color
            inkPaint.alpha = 255
            canvas.drawPath(live.outline, inkPaint)
        }
        if (penActive && erasing && eraserX >= 0) {
            canvas.drawCircle(eraserX, eraserY, 16f, eraserPaint)
        }
        canvas.restore()
    }

    companion object {
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 3f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clampScroll()
    }
}
