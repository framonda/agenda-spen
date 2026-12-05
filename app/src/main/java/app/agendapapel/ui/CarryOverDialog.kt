package app.agendapapel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.agendapapel.data.PageKeys
import app.agendapapel.data.RowEntity
import app.agendapapel.ink.PageGeometry
import app.agendapapel.ink.Template
import app.agendapapel.recog.TimeParser

/** Cada mañana: "¿qué pendientes de días anteriores pasás a hoy?" */
@Composable
fun CarryOverDialog(
    items: List<RowEntity>,
    onConfirm: (List<RowEntity>) -> Unit,
    onDismiss: () -> Unit,
) {
    val selected = remember(items) { mutableStateListOf<RowEntity>().apply { addAll(items) } }
    val textCol = PageGeometry(Template.DAY).textCol
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pendientes de días anteriores") },
        text = {
            Column {
                Text("Elegí cuáles pasar a la hoja de hoy. Las demás quedan en su día y en Pendientes.", color = Muted, fontSize = 14.sp)
                LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 8.dp)) {
                    items(items, key = { it.pageKey + "#" + it.row }) { r ->
                        val checked = r in selected
                        Row(
                            Modifier.fillMaxWidth().clickable { if (checked) selected.remove(r) else selected.add(r) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { if (it) selected.add(r) else selected.remove(r) })
                            Column(Modifier.weight(1f)) {
                                val label = listOfNotNull(PageKeys.dateOf(r.pageKey)?.let { shortDate(it) }, r.timeMinutes?.let { TimeParser.format(it) }).joinToString(" · ")
                                Text(label, color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                InkThumb(r.pageKey, r.row, textCol, version = r.updatedAt)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected.toList()) }) {
                Text(if (selected.isEmpty()) "Listo" else "Pasar ${selected.size} a hoy")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Dejar donde están") } },
    )
}
