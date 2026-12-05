package app.agendapapel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.agendapapel.AgendaApp
import app.agendapapel.data.NotebookEntity
import app.agendapapel.data.PageKeys
import app.agendapapel.data.RowEntity
import app.agendapapel.ink.PageGeometry
import app.agendapapel.ink.Template
import app.agendapapel.recog.TimeParser
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Todo lo que falta hacer, más un buscador sobre todo lo escrito. */
@Composable
fun PendingScreen(
    snackbar: SnackbarHostState,
    onOpenDay: (LocalDate, Int) -> Unit,
    onOpenNotebook: (Long, Int) -> Unit,
) {
    val repo = AgendaApp.instance.repo
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    val pending by repo.pending().collectAsState(initial = emptyList())
    val notebooks by repo.notebooks().collectAsState(initial = emptyList())
    val searchFlow = remember(query) { if (query.isBlank()) flowOf(emptyList()) else repo.search(query.trim()) }
    val results by searchFlow.collectAsState(initial = emptyList())
    val today = LocalDate.now()

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Buscar en todo lo escrito") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Borrar") } },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        )
        if (query.isNotBlank()) {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                if (results.isEmpty()) item { Empty("No encontré nada con \"$query\"") }
                items(results, key = { it.pageKey + "#" + it.row }) { r ->
                    SearchItem(r, notebooks) {
                        PageKeys.dateOf(r.pageKey)?.let { onOpenDay(it, r.row) }
                            ?: PageKeys.notebookIdOf(r.pageKey)?.let { onOpenNotebook(it, r.row) }
                    }
                }
            }
            return@Column
        }

        val (overdue, rest) = pending.partition { (PageKeys.dateOf(it.pageKey) ?: today) < today }
        val todays = rest.filter { PageKeys.dateOf(it.pageKey) == today }
        val upcoming = rest.filter { (PageKeys.dateOf(it.pageKey) ?: today) > today }

        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (pending.isEmpty()) item { Empty("No tenés nada pendiente. ¡Bien ahí!") }
            if (overdue.isNotEmpty()) {
                item { Header("Atrasadas", "${overdue.size}") }
                items(overdue, key = { it.pageKey + "#" + it.row }) { r ->
                    PendingItem(r, showDate = true, onOpen = { onOpenDay(PageKeys.dateOf(r.pageKey)!!, r.row) },
                        onDone = { scope.launch { repo.setDone(r.pageKey, r.row, true) } },
                        onToToday = {
                            scope.launch {
                                repo.moveRow(r.pageKey, r.row, today)
                                snackbar.showSnackbar("Pasada a hoy")
                            }
                        })
                }
            }
            if (todays.isNotEmpty()) {
                item { Header("Hoy", "${todays.size}") }
                items(todays, key = { it.pageKey + "#" + it.row }) { r ->
                    PendingItem(r, showDate = false, onOpen = { onOpenDay(today, r.row) },
                        onDone = { scope.launch { repo.setDone(r.pageKey, r.row, true) } })
                }
            }
            if (upcoming.isNotEmpty()) {
                item { Header("Próximos días", "${upcoming.size}") }
                items(upcoming, key = { it.pageKey + "#" + it.row }) { r ->
                    PendingItem(r, showDate = true, onOpen = { onOpenDay(PageKeys.dateOf(r.pageKey)!!, r.row) },
                        onDone = { scope.launch { repo.setDone(r.pageKey, r.row, true) } })
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, count: String) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Leather, modifier = Modifier.weight(1f))
        Text(count, color = Muted)
    }
    HorizontalDivider(color = PaperDark)
}

@Composable
fun Empty(text: String) {
    Text(text, color = Muted, fontStyle = FontStyle.Italic, modifier = Modifier.fillMaxWidth().padding(32.dp))
}

@Composable
private fun PendingItem(r: RowEntity, showDate: Boolean, onOpen: () -> Unit, onDone: () -> Unit, onToToday: (() -> Unit)? = null) {
    val geo = PageGeometry(Template.DAY)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = false, onCheckedChange = { onDone() })
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val label = listOfNotNull(
                if (showDate) PageKeys.dateOf(r.pageKey)?.let { shortDate(it) } else null,
                r.timeMinutes?.let { TimeParser.format(it) },
            ).joinToString(" · ")
            if (label.isNotEmpty()) Text(label, color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            InkThumb(r.pageKey, r.row, geo.textCol, version = r.updatedAt)
            if (r.text.isNotBlank()) Text(r.text, color = Muted, fontSize = 13.sp, maxLines = 1)
        }
        if (onToToday != null) TextButton(onClick = onToToday) { Text("A hoy") }
    }
    HorizontalDivider(color = PaperDark, modifier = Modifier.padding(start = 56.dp))
}

@Composable
private fun SearchItem(r: RowEntity, notebooks: List<NotebookEntity>, onOpen: () -> Unit) {
    val where = PageKeys.dateOf(r.pageKey)?.let { shortDate(it) }
        ?: PageKeys.notebookIdOf(r.pageKey)?.let { id -> notebooks.firstOrNull { it.id == id }?.name }
        ?: ""
    val template = PageKeys.notebookIdOf(r.pageKey)?.let { id -> notebooks.firstOrNull { it.id == id }?.template }?.let { Template.of(it) } ?: Template.DAY
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(where + if (r.done) " · hecha" else "", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        InkThumb(r.pageKey, r.row, PageGeometry(template).textCol, version = r.updatedAt)
        Text(r.text, color = Muted, fontSize = 13.sp, maxLines = 1)
    }
    HorizontalDivider(color = PaperDark)
}
