package app.agendapapel.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

val Paper = Color(0xFFF8F0DC)
val PaperDark = Color(0xFFEFE3C6)
val Leather = Color(0xFF6B3E2E)
val InkBrown = Color(0xFF4A3328)
val Muted = Color(0xFF8A7666)
val Accent = Color(0xFF2E7D5B)

private val scheme = lightColorScheme(
    primary = Leather,
    onPrimary = Color.White,
    secondary = Accent,
    background = Paper,
    surface = Paper,
    surfaceVariant = PaperDark,
    surfaceContainer = PaperDark,
    onBackground = InkBrown,
    onSurface = InkBrown,
)

@Composable
fun AgendaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}

val ES: Locale = Locale("es", "AR")

fun String.capitalized() = replaceFirstChar { it.titlecase(ES) }

/** "Sábado 5" */
fun dayTitle(d: LocalDate): String = DateTimeFormatter.ofPattern("EEEE d", ES).format(d).capitalized()

/** "diciembre 2026 · semana 49" (+ "· hoy") */
fun daySubtitle(d: LocalDate): String {
    val month = d.month.getDisplayName(TextStyle.FULL_STANDALONE, ES)
    val week = d.get(WeekFields.of(ES).weekOfWeekBasedYear())
    val rel = when (d) {
        LocalDate.now() -> " · hoy"
        LocalDate.now().plusDays(1) -> " · mañana"
        LocalDate.now().minusDays(1) -> " · ayer"
        else -> ""
    }
    return "$month ${d.year} · semana $week$rel"
}

/** "sáb 5/12" */
fun shortDate(d: LocalDate): String =
    DateTimeFormatter.ofPattern("EEE d/M", ES).format(d).replace(".", "")
