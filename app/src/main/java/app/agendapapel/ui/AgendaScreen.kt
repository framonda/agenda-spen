package app.agendapapel.ui

import android.app.DatePickerDialog
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.agendapapel.AgendaApp
import app.agendapapel.data.PageKeys
import app.agendapapel.data.Prefs
import app.agendapapel.ink.Template
import java.time.LocalDate

@Composable
fun AgendaScreen(
    date: LocalDate,
    onDate: (LocalDate) -> Unit,
    snackbar: SnackbarHostState,
    scrollToRow: Int? = null,
) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(PaperDark)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onDate(date.minusDays(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Día anterior")
            }
            IconButton(onClick = {
                DatePickerDialog(ctx, { _, y, m, d -> onDate(LocalDate.of(y, m + 1, d)) }, date.year, date.monthValue - 1, date.dayOfMonth).show()
            }) { Icon(Icons.Filled.DateRange, "Elegir fecha") }
            TextButton(onClick = { onDate(LocalDate.now()) }, enabled = date != LocalDate.now()) { Text("Hoy") }
            IconButton(onClick = { onDate(date.plusDays(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Día siguiente")
            }
            Spacer(Modifier.weight(1f))
            InkColorPicker()
            Spacer(Modifier.width(8.dp))
        }
        AnimatedContent(
            targetState = date,
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally { w -> if (forward) w else -w }) togetherWith
                    (slideOutHorizontally { w -> if (forward) -w else w })
            },
            label = "pagina",
            modifier = Modifier.weight(1f),
        ) { d ->
            PageHost(
                pageKey = PageKeys.day(d),
                template = Template.DAY,
                title = dayTitle(d),
                subtitle = daySubtitle(d),
                snackbar = snackbar,
                onSwipe = { dir -> onDate(d.plusDays(dir.toLong())) },
                scrollToRow = if (d == date) scrollToRow else null,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun InkColorPicker() {
    val prefs = AgendaApp.instance.prefs
    val current by prefs.inkColor.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Prefs.INK_COLORS.forEach { c ->
            val selected = c == current
            Box(
                Modifier
                    .padding(3.dp)
                    .size(if (selected) 26.dp else 20.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(if (selected) 3.dp else 0.dp, if (selected) Color.White else Color.Transparent, CircleShape)
                    .clickable { prefs.setInkColor(c) },
            )
        }
    }
}
