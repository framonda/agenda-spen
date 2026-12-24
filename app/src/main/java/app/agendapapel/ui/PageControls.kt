package app.agendapapel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.agendapapel.AgendaApp
import app.agendapapel.R
import app.agendapapel.data.Prefs

private val ButtonSize = Modifier.size(42.dp)

/** Botones para agrandar / achicar la hoja (lo mismo que hacer pinza con dos dedos). */
@Composable
fun ZoomButtons(kind: String, tint: Color = InkBrown) {
    val prefs = AgendaApp.instance.prefs
    val zoom by prefs.zoomFlow(kind).collectAsState()
    IconButton(onClick = { prefs.setZoom(kind, zoom - 0.25f) }, enabled = zoom > 1.01f, modifier = ButtonSize) {
        Text("−", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (zoom > 1.01f) tint else tint.copy(alpha = 0.3f))
    }
    IconButton(onClick = { prefs.setZoom(kind, zoom + 0.25f) }, enabled = zoom < 2.99f, modifier = ButtonSize) {
        Text("+", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = if (zoom < 2.99f) tint else tint.copy(alpha = 0.3f))
    }
}

@Composable
fun FullScreenButton(tint: Color = InkBrown) {
    val prefs = AgendaApp.instance.prefs
    IconButton(onClick = { prefs.setFullScreen(true) }, modifier = ButtonSize) {
        Icon(painterResource(R.drawable.ic_fullscreen), "Pantalla completa", tint = tint)
    }
}

/** Botón flotante para salir de pantalla completa. */
@Composable
fun ExitFullScreenButton(modifier: Modifier = Modifier) {
    val prefs = AgendaApp.instance.prefs
    SmallFloatingActionButton(
        onClick = { prefs.setFullScreen(false) },
        containerColor = PaperDark.copy(alpha = 0.85f),
        modifier = modifier.padding(10.dp),
    ) {
        Icon(painterResource(R.drawable.ic_fullscreen_exit), "Salir de pantalla completa", tint = InkBrown)
    }
}

/** Color de la tinta: un punto con el color actual que despliega los demás. */
@Composable
fun InkColorPicker() {
    val prefs = AgendaApp.instance.prefs
    val current by prefs.inkColor.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .padding(8.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color(current))
                .border(3.dp, Color.White, CircleShape)
                .clickable { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf("Azul", "Negro", "Rojo", "Verde").zip(Prefs.INK_COLORS).forEach { (name, c) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    leadingIcon = { Box(Modifier.size(22.dp).clip(CircleShape).background(Color(c))) },
                    onClick = { prefs.setInkColor(c); open = false },
                )
            }
        }
    }
}
