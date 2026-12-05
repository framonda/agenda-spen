package app.agendapapel.data

import android.content.Context
import app.agendapapel.ink.PageGeometry
import app.agendapapel.ink.Stroke
import app.agendapapel.ink.Template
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

/** Snapshot de un renglón, para poder deshacer un borrado. */
data class RowSnapshot(val pageKey: String, val row: Int, val strokes: List<StrokeEntity>, val state: RowEntity?)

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

    // ------------------------------------------------------------------ trazos

    suspend fun loadStrokes(pageKey: String): List<Stroke> =
        dao.strokes(pageKey).map { Stroke.fromEntity(it) }

    suspend fun strokesOfRow(pageKey: String, row: Int): List<Stroke> =
        dao.strokesOfRow(pageKey, row).map { Stroke.fromEntity(it) }

    suspend fun saveStroke(pageKey: String, s: Stroke): Long = writeLock.withLock {
        val id = dao.insertStroke(s.toEntity(pageKey).copy(id = 0))
        s.id = id
        val r = dao.row(pageKey, s.row) ?: RowEntity(pageKey, s.row)
        if (!r.hasInk && s.kind == StrokeEntity.KIND_INK) dao.upsertRow(r.copy(hasInk = true, updatedAt = now()))
        else if (dao.row(pageKey, s.row) == null) dao.upsertRow(r.copy(updatedAt = now()))
        touch()
        id
    }

    suspend fun deleteStrokes(pageKey: String, strokes: List<Stroke>, template: Template) {
        if (strokes.isEmpty()) return
        writeLock.withLock {
            dao.deleteStrokes(strokes.map { it.id })
            touch()
        }
        val geo = PageGeometry(template)
        for (row in strokes.map { it.row }.distinct()) {
            refreshRow(pageKey, row)
            // si se borró la raya que tachaba, la tarea vuelve a estar pendiente
            if (strokes.any { it.row == row && it.kind == StrokeEntity.KIND_STRIKE }) {
                val stillStruck = dao.strokesOfRow(pageKey, row).any { it.kind == StrokeEntity.KIND_STRIKE }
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
                geo.textCol -> r.copy(text = best)
                else -> r
            }
            dao.upsertRow(updated.copy(updatedAt = now()))
            if (updated.isDay) Alarms.schedule(context, updated)
        }
    }

    // ------------------------------------------------------------------ renglones

    fun rowsFlow(pageKey: String): Flow<List<RowEntity>> = dao.rowsFlow(pageKey)

    suspend fun setDone(pageKey: String, row: Int, done: Boolean) = writeLock.withLock {
        val r = dao.row(pageKey, row) ?: RowEntity(pageKey, row)
        val u = r.copy(done = done, updatedAt = now())
        dao.upsertRow(u)
        touch()
        if (u.isDay) Alarms.schedule(context, u)
    }

    /** Hora puesta a mano con el selector (o null para quitarla). */
    suspend fun setTime(pageKey: String, row: Int, minutes: Int?) = writeLock.withLock {
        val r = dao.row(pageKey, row) ?: RowEntity(pageKey, row)
        val u = r.copy(
            timeMinutes = minutes,
            timeText = minutes?.let { "✎" + TimeParser.format(it) } ?: "",
            updatedAt = now(),
        )
        dao.upsertRow(u)
        touch()
        Alarms.schedule(context, u)
    }

    suspend fun snapshot(pageKey: String, row: Int) =
        RowSnapshot(pageKey, row, dao.strokesOfRow(pageKey, row), dao.row(pageKey, row))

    suspend fun deleteRow(pageKey: String, row: Int): RowSnapshot = writeLock.withLock {
        val snap = RowSnapshot(pageKey, row, dao.strokesOfRow(pageKey, row), dao.row(pageKey, row))
        dao.deleteStrokesOfRow(pageKey, row)
        dao.deleteRow(pageKey, row)
        snap.state?.let { Alarms.cancel(context, it) }
        touch()
        snap
    }

    suspend fun restore(snap: RowSnapshot) = writeLock.withLock {
        dao.deleteStrokesOfRow(snap.pageKey, snap.row)
        dao.insertStrokes(snap.strokes.map { it.copy(id = 0) })
        snap.state?.let {
            dao.upsertRow(it)
            if (it.isDay) Alarms.schedule(context, it)
        }
        touch()
    }

    suspend fun firstFreeRow(pageKey: String, rows: Int = PageGeometry.DAY_ROWS): Int {
        val used = dao.rows(pageKey).filter { it.hasInk || it.timeMinutes != null }.map { it.row }.toSet() +
            dao.strokes(pageKey).map { it.row }.toSet()
        var r = 0
        while (r in used) r++
        return r.coerceAtLeast(0).let { if (it >= rows) it else it }
    }

    /** Pasa un renglón (tinta + estado) al primer renglón libre de otro día. */
    suspend fun moveRow(pageKey: String, row: Int, target: LocalDate): Int {
        val targetKey = PageKeys.day(target)
        val newRow = firstFreeRow(targetKey)
        writeLock.withLock {
            val dy = (newRow - row) * PageGeometry.ROW_H
            val strokes = dao.strokesOfRow(pageKey, row)
                .filter { it.kind == StrokeEntity.KIND_INK }
                .map { Stroke.fromEntity(it).translate(dy).also { s -> s.row = newRow }.toEntity(targetKey).copy(id = 0) }
            dao.insertStrokes(strokes)
            val r = dao.row(pageKey, row) ?: RowEntity(pageKey, row, hasInk = true)
            val moved = r.copy(pageKey = targetKey, row = newRow, done = false, movedTo = null, updatedAt = now())
            dao.upsertRow(moved)
            val old = r.copy(movedTo = target.toString(), updatedAt = now())
            dao.upsertRow(old)
            Alarms.cancel(context, old)
            Alarms.schedule(context, moved)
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
            rowState[oldRow]?.let { dao.upsertRow(it.copy(row = newRow)) }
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
}
