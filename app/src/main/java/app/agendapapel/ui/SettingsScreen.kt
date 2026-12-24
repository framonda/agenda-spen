package app.agendapapel.ui

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.agendapapel.AgendaApp
import app.agendapapel.backup.Backup
import app.agendapapel.notify.Alarms
import app.agendapapel.notify.Notifications
import app.agendapapel.recog.Recognizer
import app.agendapapel.recog.TimeParser
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(snackbar: SnackbarHostState) {
    val ctx = LocalContext.current
    val app = AgendaApp.instance
    val prefs = app.prefs
    val scope = rememberCoroutineScope()
    var lead by remember { mutableIntStateOf(prefs.leadMinutes) }
    var morning by remember { mutableIntStateOf(prefs.morningMinutes) }
    var backupUri by remember { mutableStateOf(prefs.backupUri) }
    var lastBackup by remember { mutableLongStateOf(prefs.lastBackupAt) }
    var confirmRestore by remember { mutableStateOf<Uri?>(null) }
    val recogState by app.recognizer.state.collectAsState()

    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        prefs.backupUri = uri.toString()
        backupUri = uri.toString()
        scope.launch {
            val r = Backup.export(ctx, uri)
            lastBackup = prefs.lastBackupAt
            snackbar.showSnackbar(if (r.isSuccess) "Copia guardada" else "No se pudo guardar la copia: ${r.exceptionOrNull()?.message}")
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirmRestore = uri
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Section("Avisos")
        Text("Aviso previo a cada tarea", fontWeight = FontWeight.Bold)
        Row(Modifier.padding(vertical = 6.dp)) {
            listOf(0 to "No", 5 to "5'", 10 to "10'", 15 to "15'", 30 to "30'", 60 to "1 h").forEach { (m, label) ->
                FilterChip(
                    selected = lead == m,
                    onClick = {
                        lead = m; prefs.leadMinutes = m
                        scope.launch { Alarms.rescheduleAll(ctx) }
                    },
                    label = { Text(label) },
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Resumen de la mañana", fontWeight = FontWeight.Bold)
                Text(
                    if (morning >= 0) "Todos los días a las ${TimeParser.format(morning)}. Te pregunta qué pendientes pasar a hoy."
                    else "Apagado",
                    color = Muted, fontSize = 13.sp,
                )
            }
            Switch(checked = morning >= 0, onCheckedChange = { on ->
                morning = if (on) 8 * 60 else -1
                prefs.morningMinutes = morning
                Alarms.scheduleMorning(ctx)
            })
        }
        if (morning >= 0) {
            TextButton(onClick = {
                TimePickerDialog(ctx, { _, h, m ->
                    morning = h * 60 + m; prefs.morningMinutes = morning; Alarms.scheduleMorning(ctx)
                }, morning / 60, morning % 60, true).show()
            }) { Text("Cambiar hora del resumen") }
        }
        if (!Notifications.canPost(ctx)) {
            Warn("Las notificaciones están desactivadas para la agenda.")
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }) { Text("Activar notificaciones") }
        }
        if (!Alarms.canExact(ctx) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Warn("Los avisos pueden llegar con unos minutos de demora: falta el permiso de alarmas exactas.")
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName)))
            }) { Text("Dar permiso") }
        }

        Section("Reconocimiento de letra")
        Text(
            when (recogState) {
                Recognizer.State.READY -> "Listo. Funciona sin internet."
                Recognizer.State.DOWNLOADING -> "Descargando el modelo de español (una sola vez, necesita internet)…"
                Recognizer.State.ERROR -> "No se pudo descargar el modelo. Conectate a internet y reintentá."
                Recognizer.State.UNKNOWN -> "Preparando…"
            },
            color = Muted,
        )
        if (recogState == Recognizer.State.ERROR) {
            OutlinedButton(onClick = { scope.launch { app.recognizer.ensureModel() } }) { Text("Reintentar") }
        }

        Section("Copia de seguridad en Google Drive")
        Text(
            "Elegí una vez dónde guardar la copia (por ejemplo una carpeta de tu Google Drive) y la app la va a mantener " +
                "actualizada sola cada vez que salgas de la agenda con cambios.",
            color = Muted, fontSize = 14.sp,
        )
        Spacer(Modifier.height(8.dp))
        if (backupUri.isEmpty()) {
            Button(onClick = { createBackup.launch("agenda-copia.zip") }) { Text("Elegir dónde guardar la copia") }
        } else {
            Text(
                if (lastBackup > 0) "Última copia: " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, ES).format(Date(lastBackup))
                else "Todavía no se hizo ninguna copia",
                fontSize = 14.sp,
            )
            Row {
                Button(onClick = {
                    scope.launch {
                        val r = Backup.export(ctx, Uri.parse(backupUri))
                        lastBackup = prefs.lastBackupAt
                        snackbar.showSnackbar(if (r.isSuccess) "Copia actualizada" else "No se pudo guardar: ${r.exceptionOrNull()?.message}")
                    }
                }) { Text("Copiar ahora") }
                Spacer(Modifier.padding(4.dp))
                OutlinedButton(onClick = { createBackup.launch("agenda-copia.zip") }) { Text("Cambiar lugar") }
            }
        }
        TextButton(onClick = { openBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
            Text("Restaurar desde una copia…")
        }

        Section("Cómo se usa")
        listOf(
            "Empezá cada tarea con un guión (–). Lo que escribas en los renglones de abajo sin guión sigue siendo la misma tarea.",
            "Agrandá la hoja con dos dedos, con los botones − / + de arriba, o con doble toque. El botón de pantalla completa deja sólo la hoja.",
            "El S Pen escribe; el dedo sirve para moverte por la hoja.",
            "Escribí la hora en el margen izquierdo (por ejemplo 15:30) o tocá el margen para elegirla.",
            "Tachá la tarea con una raya para marcarla como hecha.",
            "Con el botón del S Pen apretado, borrás. Un garabato encima borra la tarea entera.",
            "Mantené apretado un renglón con el dedo para ver más opciones (pasar a otro día, eliminar…).",
            "Deslizá con el dedo hacia los costados para pasar de día.",
        ).forEach { Text("• $it", fontSize = 14.sp, modifier = Modifier.padding(vertical = 3.dp)) }
        Spacer(Modifier.height(40.dp))
    }

    confirmRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { confirmRestore = null },
            title = { Text("¿Restaurar la copia?") },
            text = { Text("Todo lo que tenés ahora en la agenda se reemplaza por lo de la copia. La app se va a reiniciar.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = null
                    scope.launch {
                        val r = Backup.restore(ctx, uri)
                        if (r.isSuccess) Backup.restartApp(ctx)
                        else snackbar.showSnackbar("No se pudo restaurar: ${r.exceptionOrNull()?.message}")
                    }
                }) { Text("Restaurar") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(20.dp))
    Text(title, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Leather)
    HorizontalDivider(color = PaperDark, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp).fillMaxWidth())
}

@Composable
private fun Warn(text: String) {
    Text(text, color = androidx.compose.ui.graphics.Color(0xFFB02A2A), fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
}
