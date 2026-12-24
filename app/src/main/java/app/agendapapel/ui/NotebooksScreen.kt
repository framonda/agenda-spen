package app.agendapapel.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.agendapapel.AgendaApp
import app.agendapapel.data.NotebookEntity
import app.agendapapel.data.PageKeys
import app.agendapapel.data.Prefs
import app.agendapapel.ink.Template
import app.agendapapel.recog.AmountParser
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotebooksScreen(onOpen: (Long) -> Unit) {
    val repo = AgendaApp.instance.repo
    val scope = rememberCoroutineScope()
    val notebooks by repo.notebooks().collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<NotebookEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<NotebookEntity?>(null) }

    Box(Modifier.fillMaxSize()) {
        if (notebooks.isEmpty()) {
            Empty("Todavía no tenés libretas. Creá una para el súper, una cuenta con alguien, ideas…")
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(notebooks, key = { it.id }) { nb ->
                NotebookCover(nb, Modifier.combinedClickable(onClick = { onOpen(nb.id) }, onLongClick = { editing = nb }))
            }
        }
        ExtendedFloatingActionButton(
            onClick = { creating = true },
            icon = { Icon(Icons.Filled.Add, null) },
            text = { Text("Nueva libreta") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (creating || editing != null) {
        NotebookDialog(
            initial = editing,
            onDismiss = { creating = false; editing = null },
            onSave = { nb -> scope.launch { repo.saveNotebook(nb) }; creating = false; editing = null },
            onDelete = editing?.let { e -> { deleting = e; editing = null } },
        )
    }
    deleting?.let { nb ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("¿Borrar \"${nb.name}\"?") },
            text = { Text("Se borra la libreta con todo lo que tiene escrito. No se puede deshacer.") },
            confirmButton = { TextButton(onClick = { scope.launch { repo.deleteNotebook(nb) }; deleting = null }) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun NotebookCover(nb: NotebookEntity, modifier: Modifier) {
    val count by AgendaApp.instance.repo.dao.inkRowCountFlow(PageKeys.notebook(nb.id)).collectAsState(initial = 0)
    Row(
        modifier
            .aspectRatio(0.72f)
            .clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp, topStart = 3.dp, bottomStart = 3.dp))
            .background(Color(nb.color)),
    ) {
        // lomo
        Box(Modifier.width(12.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.18f)))
        Column(Modifier.fillMaxSize().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(4.dp)).padding(vertical = 10.dp, horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(nb.name, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = InkBrown, textAlign = TextAlign.Center, maxLines = 3)
            }
            Spacer(Modifier.weight(1f))
            Text(Template.of(nb.template).label, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
            Text(if (count == 1) "1 renglón" else "$count renglones", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
        }
    }
}

@Composable
private fun NotebookDialog(
    initial: NotebookEntity?,
    onDismiss: () -> Unit,
    onSave: (NotebookEntity) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var template by remember { mutableIntStateOf(initial?.template ?: Template.LIST.id) }
    var color by remember { mutableIntStateOf(initial?.color ?: Prefs.NOTEBOOK_COLORS[0]) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nueva libreta" else "Editar libreta") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (initial == null) {
                    Spacer(Modifier.height(12.dp))
                    Text("Tipo de hoja", color = Muted, fontSize = 13.sp)
                    listOf(
                        Template.LIST to "Para tildar: súper, cosas para llevar…",
                        Template.ACCOUNT to "Fecha, concepto y monto, con el total sumado",
                        Template.FREE to "Renglones para escribir lo que quieras",
                    ).forEach { (t, hint) ->
                        Row(Modifier.fillMaxWidth().clickable { template = t.id }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = template == t.id, onClick = { template = t.id })
                            Column {
                                Text(t.label)
                                Text(hint, color = Muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Color de tapa", color = Muted, fontSize = 13.sp)
                Row(Modifier.padding(top = 6.dp)) {
                    Prefs.NOTEBOOK_COLORS.forEach { c ->
                        Box(
                            Modifier.padding(4.dp).size(32.dp).clip(CircleShape).background(Color(c))
                                .border(if (c == color) 3.dp else 0.dp, if (c == color) InkBrown else Color.Transparent, CircleShape)
                                .clickable { color = c },
                        )
                    }
                }
                if (onDelete != null) {
                    TextButton(onClick = onDelete, modifier = Modifier.padding(top = 8.dp)) {
                        Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(6.dp)); Text("Borrar libreta")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave((initial ?: NotebookEntity(name = "", color = color, template = template)).copy(name = name.trim(), color = color))
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun NotebookScreen(id: Long, snackbar: SnackbarHostState, onBack: () -> Unit, scrollToRow: Int? = null) {
    val repo = AgendaApp.instance.repo
    val scope = rememberCoroutineScope()
    val nb by repo.notebook(id).collectAsState(initial = null)
    val key = PageKeys.notebook(id)
    val rows by repo.rowsFlow(key).collectAsState(initial = emptyList())
    var confirmClear by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }
    val n = nb ?: return
    val template = Template.of(n.template)
    val total = if (template == Template.ACCOUNT) rows.mapNotNull { it.amount }.sum() else null
    val checked = rows.count { it.done && !it.cont }
    val fullScreen by AgendaApp.instance.prefs.fullScreen.collectAsState()

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        if (!fullScreen) Row(Modifier.fillMaxWidth().background(Color(n.color)).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = Color.White) }
            Text(n.name, color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f), maxLines = 1)
            if (template == Template.LIST && checked > 0) {
                TextButton(onClick = { confirmClear = true }) { Text("Quitar tildados", color = Color.White) }
            }
            InkColorPicker()
            ZoomButtons("note", tint = Color.White)
            FullScreenButton(tint = Color.White)
        }
        PageHost(
            pageKey = key,
            template = template,
            title = n.name,
            subtitle = when (template) {
                Template.LIST -> "tocá el círculo o tachá para tildar"
                Template.ACCOUNT -> "el total se suma solo"
                else -> template.label.lowercase()
            },
            headerRight = total?.let { "Total " + AmountParser.format(it) } ?: "",
            snackbar = snackbar,
            scrollToRow = scrollToRow,
            reloadKey = reloadKey,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
        if (fullScreen) ExitFullScreenButton(Modifier.align(Alignment.TopEnd))
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("¿Quitar los $checked ítems tildados?") },
            text = { Text("Se borran de la lista y los demás suben para no dejar huecos.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch { repo.clearCheckedAndCompact(key); reloadKey++ }
                }) { Text("Quitar") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } },
        )
    }
}
