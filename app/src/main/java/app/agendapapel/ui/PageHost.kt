package app.agendapapel.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.agendapapel.AgendaApp
import app.agendapapel.data.PageKeys
import app.agendapapel.data.Repository
import app.agendapapel.data.RowEntity
import app.agendapapel.data.StrokeEntity
import app.agendapapel.ink.Gesture
import app.agendapapel.ink.Gestures
import app.agendapapel.ink.PageGeometry
import app.agendapapel.ink.PageView
import app.agendapapel.ink.Stroke
import app.agendapapel.ink.Template
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Muestra una hoja (de un día o de una libreta) y conecta la escritura con la base de datos,
 * el reconocimiento de letra y los avisos.
 */
@Composable
fun PageHost(
    pageKey: String,
    template: Template,
    title: String,
    subtitle: String,
    snackbar: SnackbarHostState,
    modifier: Modifier = Modifier,
    headerRight: String = "",
    onSwipe: (Int) -> Unit = {},
    scrollToRow: Int? = null,
    reloadKey: Int = 0,
) {
    val ctx = LocalContext.current
    val app = AgendaApp.instance
    val repo = app.repo
    val scope = rememberCoroutineScope()
    val geo = remember(template) { PageGeometry(template) }
    val zoomKind = if (template == Template.DAY) "day" else "note"
    val view = remember(pageKey) { PageView(ctx, geo).apply { zoom = app.prefs.zoom(zoomKind) } }
    val rowStates by repo.rowsFlow(pageKey).collectAsState(initial = emptyList())
    val inkColor by app.prefs.inkColor.collectAsState()
    val zoom by app.prefs.zoomFlow(zoomKind).collectAsState()
    val maxRow by repo.dao.maxRowFlow(pageKey).collectAsState(initial = null)
    val swipe by rememberUpdatedState(onSwipe)
    var menuRow by remember(pageKey) { mutableStateOf<Int?>(null) }

    LaunchedEffect(pageKey, reloadKey) {
        view.setStrokes(repo.loadStrokes(pageKey))
        scrollToRow?.let { view.post { view.scrollToRow(it) } }
    }
    LaunchedEffect(rowStates) { view.setRowStates(rowStates) }
    LaunchedEffect(inkColor) { view.inkColor = inkColor }
    LaunchedEffect(zoom) { if (kotlin.math.abs(view.zoom - zoom) > 0.01f) view.zoomAround(zoom) }
    LaunchedEffect(title, subtitle, headerRight) {
        view.title = title; view.subtitle = subtitle; view.headerRight = headerRight
    }
    LaunchedEffect(maxRow, template) {
        view.rows = if (template == Template.DAY) PageGeometry.DAY_ROWS
        else maxOf(PageGeometry.MIN_NOTE_ROWS, (maxRow ?: 0) + 14)
    }

    fun reload() = scope.launch { view.setStrokes(repo.loadStrokes(pageKey)) }

    fun deleteRowWithUndo(row: Int, message: String) = scope.launch {
        view.removeRows(Repository.groupIn(rowStates, row))
        val snap = repo.deleteTask(pageKey, row)
        val res = snackbar.showSnackbar(message, actionLabel = "Deshacer", duration = SnackbarDuration.Short)
        if (res == SnackbarResult.ActionPerformed) {
            repo.restore(snap)
            reload()
        }
    }

    fun pickTime(row: Int) {
        val cur = rowStates.firstOrNull { it.row == row }?.timeMinutes
            ?: ((java.time.LocalTime.now().hour + 1) % 24) * 60
        TimePickerDialog(ctx, { _, h, m ->
            scope.launch { repo.setTime(pageKey, row, h * 60 + m) }
        }, cur / 60, cur % 60, true).show()
    }

    fun pickDateAndMove(row: Int) {
        val base = PageKeys.dateOf(pageKey)?.plusDays(1) ?: LocalDate.now()
        DatePickerDialog(ctx, { _, y, mo, d ->
            scope.launch {
                val target = LocalDate.of(y, mo + 1, d)
                repo.moveRow(pageKey, row, target)
                snackbar.showSnackbar("Tarea pasada al ${shortDate(target)}")
            }
        }, base.year, base.monthValue - 1, base.dayOfMonth).show()
    }

    DisposableEffect(view) {
        view.listener = object : PageView.Listener {
            override fun onStrokeFinished(stroke: Stroke) {
                when (Gestures.classify(stroke, view.currentStrokes(), geo)) {
                    Gesture.INK -> scope.launch {
                        repo.saveStroke(pageKey, stroke, geo)
                        repo.scheduleRecognition(pageKey, geo, stroke.row, stroke.col)
                    }
                    Gesture.STRIKE -> {
                        stroke.kind = StrokeEntity.KIND_STRIKE
                        view.refresh()
                        scope.launch {
                            repo.saveStroke(pageKey, stroke)
                            repo.setDone(pageKey, stroke.row, true)
                        }
                    }
                    Gesture.SCRIBBLE -> {
                        view.removeStrokes(listOf(stroke))
                        if (template == Template.FREE) {
                            val hit = Gestures.overlapping(stroke, view.currentStrokes())
                            view.removeStrokes(hit)
                            scope.launch {
                                repo.deleteStrokes(pageKey, hit, geo)
                                val res = snackbar.showSnackbar("Borrado", actionLabel = "Deshacer", duration = SnackbarDuration.Short)
                                if (res == SnackbarResult.ActionPerformed) {
                                    hit.forEach { repo.saveStroke(pageKey, it) }
                                    hit.map { it.row to it.col }.distinct().forEach { (r, c) -> repo.scheduleRecognition(pageKey, geo, r, c, immediate = true) }
                                    reload()
                                }
                            }
                        } else {
                            deleteRowWithUndo(stroke.row, if (template == Template.DAY) "Tarea borrada" else "Renglón borrado")
                        }
                    }
                }
            }

            override fun onErase(erased: List<Stroke>) {
                scope.launch { repo.deleteStrokes(pageKey, erased, geo) }
            }

            override fun onRowTap(row: Int, col: Int, byPen: Boolean) {
                when (col) {
                    geo.checkCol -> scope.launch {
                        val done = rowStates.firstOrNull { it.row == row }?.done ?: false
                        repo.setDone(pageKey, row, !done)
                    }
                    geo.timeCol -> pickTime(row)
                }
            }

            override fun onRowLongPress(row: Int) {
                menuRow = row
            }

            override fun onSwipe(direction: Int) = swipe(direction)

            override fun onZoomChanged(zoom: Float) = app.prefs.setZoom(zoomKind, zoom)
        }
        onDispose { view.listener = null }
    }

    AndroidView(factory = { view }, modifier = modifier)

    menuRow?.let { row ->
        val group = Repository.groupIn(rowStates, row)
        val st: RowEntity? = rowStates.firstOrNull { it.row == group.first() }
        val thisRow: RowEntity? = rowStates.firstOrNull { it.row == row }
        RowMenu(
            template = template,
            state = st,
            canJoin = row > 0 && thisRow?.cont != true,
            canSplit = thisRow?.cont == true,
            lines = group.size,
            onDismiss = { menuRow = null },
            onToggleDone = { scope.launch { repo.setDone(pageKey, row, !(st?.done ?: false)) } },
            onTime = { pickTime(row) },
            onClearTime = { scope.launch { repo.setTime(pageKey, row, null) } },
            onTomorrow = {
                scope.launch {
                    val target = (PageKeys.dateOf(pageKey) ?: LocalDate.now()).plusDays(1)
                    repo.moveRow(pageKey, row, target)
                    snackbar.showSnackbar("Tarea pasada al ${shortDate(target)}")
                }
            },
            onMove = { pickDateAndMove(row) },
            onJoin = { scope.launch { repo.setContinuation(pageKey, row, true) } },
            onSplit = { scope.launch { repo.setContinuation(pageKey, row, false) } },
            onDelete = { deleteRowWithUndo(row, if (template == Template.DAY) "Tarea borrada" else "Renglón borrado") },
        )
    }
}

@Composable
private fun RowMenu(
    template: Template,
    state: RowEntity?,
    onDismiss: () -> Unit,
    onToggleDone: () -> Unit,
    onTime: () -> Unit,
    onClearTime: () -> Unit,
    onTomorrow: () -> Unit,
    onMove: () -> Unit,
    onJoin: () -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    canJoin: Boolean,
    canSplit: Boolean,
    lines: Int,
) {
    val items = buildList<Pair<String, () -> Unit>> {
        if (template == Template.DAY || template == Template.LIST) {
            val done = state?.done == true
            add((if (template == Template.DAY) (if (done) "Marcar como pendiente" else "Marcar como hecha") else (if (done) "Destildar" else "Tildar")) to onToggleDone)
        }
        if (template == Template.DAY) {
            add((if (state?.timeMinutes != null) "Cambiar hora" else "Poner hora") to onTime)
            if (state?.timeMinutes != null) add("Quitar hora" to onClearTime)
            if (state?.movedTo == null) {
                add("Pasar a mañana" to onTomorrow)
                add("Pasar a otro día…" to onMove)
            }
        }
        if (canJoin) add("Unir con el renglón de arriba" to onJoin)
        if (canSplit) add("Separar: empezar tarea nueva acá" to onSplit)
        val what = if (template == Template.DAY) "tarea" else if (lines > 1) "ítem" else "renglón"
        add((if (lines > 1) "Eliminar $what ($lines renglones)" else "Eliminar $what") to onDelete)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(state?.text?.takeIf { it.isNotBlank() } ?: "Renglón") },
        text = {
            Column {
                items.forEach { (label, action) ->
                    TextButton(onClick = { onDismiss(); action() }, modifier = Modifier.fillMaxWidth()) {
                        Text(label, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}
