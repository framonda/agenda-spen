package app.agendapapel.data

import android.content.Context
import app.agendapapel.ink.Gestures
import app.agendapapel.ink.PageGeometry
import app.agendapapel.ink.Template
import app.agendapapel.ink.Stroke
import app.agendapapel.notify.Alarms
import app.agendapapel.recog.AmountParser
import app.agendapapel.recog.Recognizer
import app.agendapapel.recog.TimeParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/** Snapshot de una tarea (uno o varios renglones), para poder deshacer un borrado. */
data class RowSnapshot(val pageKey: String, val rows: List<Int>, val strokes: List<StrokeEntity>, val states: List<RowEntity>)

class Repository(
    private val context: Context,
    val dao: AgendaDao,
    private val recognizer: Recognizer,
    private val prefs: Prefs,
    private val scope: CoroutineScope,
) {
    private val pending = HashMap<String, Job>()
    private val writeLock = Mutex()

    private fun touch() {
        prefs.lastChangeAt = System.currentTimeMillis()
    }

    // ------------------------------------------------------------------ tareas de varios renglones

    /** Renglones de la tarea a la que pertenece [row], empezando por la cabeza. */
    suspend fun groupOf(pageKey: String, row: Int): List<Int> = groupIn(dao.rows(pageKey), row)

    /** Une el renglón a la tarea de arriba (true) o lo separa como tarea nueva (false). */
    suspend fun setContinuation(pageKey: String, row: Int, cont: Boolean) = writeLock.withLock {
        if (row == 0 && cont) return@withLock
        val r = dao.row(pageKey, row) ?: RowEntity(pageKey, row, hasInk = true)
        if (r.cont == cont) return@withLock
        // al unirse, adopta el estado de la tarea de arriba
        val head = if (cont) dao.row(pageKey, groupIn(dao.rows(pageKey), row - 1).first()) else null
        dao.upsertRow(
            r.copy(
                cont = cont,
                contLocked = true,
                done = head?.done ?: r.done,
                timeMinutes = if (cont) null else r.timeMinutes,
                timeText = if (cont) "" else r.timeText,
                updatedAt = now(),
            )
        )
        if (cont) Alarms.cancel(context, r)
        recomputeTexts(pageKey, row - 1)
        recomputeTexts(pageKey, row)
        touch()
    }

    /** La cabeza de la tarea guarda el texto completo; los renglones de continuación, sólo el suyo. */
    private suspend fun recomputeTexts(pageKey: String, row: Int) {
        if (row < 0) return
        val all = dao.rows(pageKey)
        val group = groupIn(all, row)
        val byRow = all.associateBy { it.row }
        val joined = group.mapNotNull { byRow[it]?.lineText?.takeIf { t -> t.isNotBlank() } }.joinToString(" ")
        group.forEachIndexed { i, r ->
            val e = byRow[r] ?: return@forEachIndexed
            val want = if (i == 0) joined else ""
            if (e.text != want) dao.upsertRow(e.copy(text = want))
        }
        byRow[group.first()]?.let { h -> if (h.isDay) Alarms.schedule(context, dao.row(pageKey, h.row) ?: h) }
    }

    // ------------------------------------------------------------------ trazos

    suspend fun loadStrokes(pageKey: String): List<Stroke> =
        dao.strokes(pageKey).map { Stroke.fromEntity(it) }

    suspend fun strokesOfRow(pageKey: String, row: Int): List<Stroke> =
        dao.strokesOfRow(pageKey, row).map { Stroke.fromEntity(it) }

    /** Trazos de toda la tarea (todos sus renglones). */
    suspend fun strokesOfTask(pageKey: String, row: Int): List<Stroke> =
        groupOf(pageKey, row).flatMap { strokesOfRow(pageKey, it) }

    suspend fun saveStroke(pageKey: String, s: Stroke, geo: PageGeometry? = null): Long = writeLock.withLock {
        val before = dao.strokesOfRow(pageKey, s.row)
        val id = dao.insertStroke(s.toEntity(pageKey).copy(id = 0))
        s.id = id
        var r = dao.row(pageKey, s.row) ?: RowEntity(pageKey, s.row)
        val isInk = s.kind == StrokeEntity.KIND_INK
        if (isInk) r = r.copy(hasInk = true)

        if (geo != null && isInk && geo.template != Template.DAY) {
            // Listas y cuentas: cada renglón es un ítem, salvo que la letra baje desde el renglón de arriba.
            if (s.col == geo.textCol && !r.cont && !r.contLocked && s.row > 0 &&
                before.none { it.kind == StrokeEntity.KIND_INK && it.col == geo.textCol } &&
                s.bounds.top < geo.rowTop(s.row) - PageGeometry.ROW_H * 0.3f
            ) {
                val prev = dao.row(pageKey, s.row - 1)
                if (prev?.hasInk == true) {
                    val head = dao.row(pageKey, groupIn(dao.rows(pageKey), s.row - 1).first())
                    r = r.copy(cont = true, done = head?.done ?: false)
                }
            }
        }
        dao.upsertRow(r.copy(updatedAt = now()))
        if (geo?.template == Template.DAY) {
            evaluateCont(pageKey, geo, s.row)
            evaluateCont(pageKey, geo, s.row + 1)
        }
        touch()
        id
    }

    /**
     * Agenda: un renglón sigue la tarea de arriba salvo que empiece con un guión, tenga hora
     * en el margen, o el renglón de arriba esté vacío. (Lo elegido a mano no se toca.)
     */
    private suspend fun evaluateCont(pageKey: String, geo: PageGeometry, row: Int) {
        val r = dao.row(pageKey, row) ?: return
        if (r.contLocked) return
        val rowStrokes = dao.strokesOfRow(pageKey, row).filter { it.kind == StrokeEntity.KIND_INK }
        val textInk = rowStrokes.filter { it.col == geo.textCol }.map { Stroke.fromEntity(it) }
        if (textInk.isEmpty()) return
        val prev = if (row > 0) dao.row(pageKey, row - 1) else null
        val prevHasText = prev != null && prev.hasInk && prev.movedTo == null && dao.inkCount(pageKey, row - 1, geo.textCol) > 0
        val hasTime = r.timeMinutes != null || rowStrokes.any { it.col == geo.timeCol }
        val want = prevHasText && !hasTime && r.movedTo == null && !Gestures.startsWithDash(textInk, geo)
        if (want == r.cont) return
        val head = if (want) dao.row(pageKey, groupIn(dao.rows(pageKey), row - 1).first()) else null
        dao.upsertRow(r.copy(cont = want, done = head?.done ?: r.done, updatedAt = now()))
        if (want) Alarms.cancel(context, r)
        recomputeTexts(pageKey, row - 1)
        recomputeTexts(pageKey, row)
    }

    suspend fun deleteStrokes(pageKey: String, strokes: List<Stroke>, geo: PageGeometry) {
        if (strokes.isEmpty()) return
        writeLock.withLock {
            dao.deleteStrokes(strokes.map { it.id })
            touch()
        }
        for (row in strokes.map { it.row }.distinct()) {
            refreshRow(pageKey, row)
            if (geo.template == Template.DAY) writeLock.withLock {
                evaluateCont(pageKey, geo, row)
                evaluateCont(pageKey, geo, row + 1)
            }
            // si se borró la raya que tachaba, la tarea vuelve a estar pendiente
            if (strokes.any { it.row == row && it.kind == StrokeEntity.KIND_STRIKE }) {
                val stillStruck = groupOf(pageKey, row).any { r ->
                    dao.strokesOfRow(pageKey, r).any { it.kind == StrokeEntity.KIND_STRIKE }
                }
                if (!stillStruck) setDone(pageKey, row, false)
            }
        }
        for ((row, col) in strokes.filter { it.kind == StrokeEntity.KIND_INK }.map { it.row to it.col }.distinct()) {
            scheduleRecognition(pageKey, geo, row, col, immediate = true)
        }
    }

    /** Recalcula si el renglón tiene tinta; si quedó vacío, lo borra. */
    private suspend fun refreshRow(pageKey: String, row: Int) = writeLock.withLock {
        val strokes = dao.strokesOfRow(pageKey, row)
        val r = dao.row(pageKey, row) ?: return@withLock
        val hasInk = strokes.any { it.kind == StrokeEntity.KIND_INK }
        if (!hasInk && r.timeMinutes == null) {
            dao.deleteRow(pageKey, row)
            Alarms.cancel(context, r)
            // el renglón de abajo, si seguía esta tarea, pasa a ser una tarea propia
            dao.row(pageKey, row + 1)?.takeIf { it.cont }?.let { dao.upsertRow(it.copy(cont = false)) }
            recomputeTexts(pageKey, row - 1)
            recomputeTexts(pageKey, row + 1)
        } else if (hasInk != r.hasInk) {
            dao.upsertRow(r.copy(hasInk = hasInk, updatedAt = now()))
        }
    }

    // ------------------------------------------------------------------ reconocimiento

    fun scheduleRecognition(pageKey: String, geo: PageGeometry, row: Int, col: Int, immediate: Boolean = false) {
        val key = "$pageKey#$row#$col"
        pending[key]?.cancel()
        pending[key] = scope.launch {
            if (!immediate) delay(1100)
            recognizeCell(pageKey, geo, row, col)
        }
    }

    private suspend fun recognizeCell(pageKey: String, geo: PageGeometry, row: Int, col: Int) {
        val strokes = dao.strokesOfRow(pageKey, row)
            .filter { it.col == col && it.kind == StrokeEntity.KIND_INK }
            .map { Stroke.fromEntity(it) }
        val w = geo.columns[col + 1] - geo.columns[col]
        val candidates = if (strokes.isEmpty()) emptyList() else recognizer.recognize(strokes, w, PageGeometry.ROW_H)
        val best = candidates.firstOrNull().orEmpty()
        writeLock.withLock {
            val r = dao.row(pageKey, row) ?: if (strokes.isEmpty()) return else RowEntity(pageKey, row, hasInk = true)
            val updated = when (col) {
                geo.timeCol -> {
                    val parsed = TimeParser.parseFirst(candidates)
                    if (strokes.isEmpty()) r.copy(timeText = "", timeMinutes = null)
                    else r.copy(timeText = parsed?.first ?: best, timeMinutes = parsed?.second ?: r.timeMinutes.takeIf { r.timeText.startsWith("✎") })
                }
                geo.amountCol -> r.copy(amount = AmountParser.parseFirst(candidates))
                geo.dateCol -> r.copy(dateText = best)
                geo.textCol -> r.copy(lineText = best.trimStart('-', '–', '—', '•', '_', '~', ' '))
                else -> r
            }
            dao.upsertRow(updated.copy(updatedAt = now()))
            if (col == geo.textCol) recomputeTexts(pageKey, row)
            else if (updated.isDay) Alarms.schedule(context, updated)
        }
    }

    // ------------------------------------------------------------------ renglones / tareas

    fun rowsFlow(pageKey: String): Flow<List<RowEntity>> = dao.rowsFlow(pageKey)

    suspend fun setDone(pageKey: String, row: Int, done: Boolean) = writeLock.withLock {
        val group = groupIn(dao.rows(pageKey), row)
        for (gr in group) {
            val r = dao.row(pageKey, gr) ?: RowEntity(pageKey, gr)
            val u = r.copy(done = done, updatedAt = now())
            dao.upsertRow(u)
            if (u.isDay && gr == group.first()) Alarms.schedule(context, u)
        }
        touch()
    }

    /** Hora puesta a mano con el selector (o null para quitarla). Va siempre en la cabeza de la tarea. */
    suspend fun setTime(pageKey: String, row: Int, minutes: Int?) = writeLock.withLock {
        val head = groupIn(dao.rows(pageKey), row).first()
        val r = dao.row(pageKey, head) ?: RowEntity(pageKey, head)
        val u = r.copy(
            timeMinutes = minutes,
            timeText = minutes?.let { "✎" + TimeParser.format(it) } ?: "",
            updatedAt = now(),
        )
        dao.upsertRow(u)
        touch()
        Alarms.schedule(context, u)
    }

    /** Borra la tarea entera (todos sus renglones). */
    suspend fun deleteTask(pageKey: String, row: Int): RowSnapshot = writeLock.withLock {
        val group = groupIn(dao.rows(pageKey), row)
        val strokes = group.flatMap { dao.strokesOfRow(pageKey, it) }
        val states = group.mapNotNull { dao.row(pageKey, it) }
        for (gr in group) {
            dao.deleteStrokesOfRow(pageKey, gr)
            dao.deleteRow(pageKey, gr)
        }
        states.forEach { Alarms.cancel(context, it) }
        touch()
        RowSnapshot(pageKey, group, strokes, states)
    }

    suspend fun restore(snap: RowSnapshot) = writeLock.withLock {
        snap.rows.forEach { dao.deleteStrokesOfRow(snap.pageKey, it) }
        dao.insertStrokes(snap.strokes.map { it.copy(id = 0) })
        snap.states.forEach {
            dao.upsertRow(it)
            if (it.isDay && !it.cont) Alarms.schedule(context, it)
        }
        touch()
    }

    /** Primer renglón libre a partir del cual entran [count] renglones seguidos. */
    suspend fun firstFreeRow(pageKey: String, count: Int = 1): Int {
        val used = dao.rows(pageKey).filter { it.hasInk || it.timeMinutes != null }.map { it.row }.toSet() +
            dao.strokes(pageKey).map { it.row }.toSet()
        var r = 0
        while ((r until r + count).any { it in used }) r++
        return r
    }

    /** Pasa una tarea (tinta + estado, todos sus renglones) a los primeros renglones libres de otro día. */
    suspend fun moveRow(pageKey: String, row: Int, target: LocalDate): Int {
        val targetKey = PageKeys.day(target)
        val group = groupOf(pageKey, row)
        val newRow = firstFreeRow(targetKey, group.size)
        writeLock.withLock {
            group.forEachIndexed { i, oldRow ->
                val dest = newRow + i
                val dy = (dest - oldRow) * PageGeometry.ROW_H
                val strokes = dao.strokesOfRow(pageKey, oldRow)
                    .filter { it.kind == StrokeEntity.KIND_INK }
                    .map { Stroke.fromEntity(it).translate(dy).also { s -> s.row = dest }.toEntity(targetKey).copy(id = 0) }
                dao.insertStrokes(strokes)
                val r = dao.row(pageKey, oldRow) ?: RowEntity(pageKey, oldRow, hasInk = true)
                val moved = r.copy(pageKey = targetKey, row = dest, done = false, movedTo = null, cont = i > 0, updatedAt = now())
                dao.upsertRow(moved)
                val old = r.copy(movedTo = target.toString(), updatedAt = now())
                dao.upsertRow(old)
                Alarms.cancel(context, old)
                if (i == 0) Alarms.schedule(context, moved)
            }
            touch()
        }
        return newRow
    }

    /** Lista: borra los ítems tildados y sube los demás para que no queden huecos. */
    suspend fun clearCheckedAndCompact(pageKey: String) = writeLock.withLock {
        val rows = dao.rows(pageKey)
        val strokes = dao.strokes(pageKey)
        val doneRows = rows.filter { it.done }.map { it.row }.toSet()
        val keepRows = (rows.map { it.row } + strokes.map { it.row }).toSet().filter { it !in doneRows }.sorted()
        dao.deleteStrokesOfPage(pageKey)
        dao.deleteRowsOfPage(pageKey)
        val byRow = strokes.groupBy { it.row }
        val rowState = rows.associateBy { it.row }
        keepRows.forEachIndexed { newRow, oldRow ->
            val dy = (newRow - oldRow) * PageGeometry.ROW_H
            dao.insertStrokes(byRow[oldRow].orEmpty().map {
                Stroke.fromEntity(it).translate(dy).also { s -> s.row = newRow }.toEntity(pageKey).copy(id = 0)
            })
            rowState[oldRow]?.let { dao.upsertRow(it.copy(row = newRow, cont = it.cont && newRow > 0)) }
        }
        touch()
    }

    // ------------------------------------------------------------------ libretas

    fun notebooks() = dao.notebooksFlow()
    fun notebook(id: Long) = dao.notebookFlow(id)

    suspend fun saveNotebook(n: NotebookEntity): Long {
        touch()
        return dao.upsertNotebook(n)
    }

    suspend fun deleteNotebook(n: NotebookEntity) = writeLock.withLock {
        val key = PageKeys.notebook(n.id)
        dao.deleteStrokesOfPage(key)
        dao.deleteRowsOfPage(key)
        dao.deleteNotebook(n)
        touch()
    }

    // ------------------------------------------------------------------ pendientes

    fun pending() = dao.pendingFlow()
    fun search(q: String) = dao.search(q)

    /** Tareas sin hacer de días anteriores (últimos 60 días). */
    suspend fun overdue(today: LocalDate = LocalDate.now()): List<RowEntity> =
        dao.pendingBetween(PageKeys.day(today.minusDays(60)), PageKeys.day(today))

    private fun now() = System.currentTimeMillis()

    companion object {
        fun groupIn(rows: List<RowEntity>, row: Int): List<Int> {
            val m = rows.associateBy { it.row }
            var h = row
            while (h > 0 && m[h]?.cont == true) h--
            val out = mutableListOf(h)
            var n = h + 1
            while (m[n]?.cont == true) { out += n; n++ }
            return out
        }
    }
}
