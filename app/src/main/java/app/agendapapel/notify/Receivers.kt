package app.agendapapel.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.agendapapel.AgendaApp
import app.agendapapel.R
import app.agendapapel.data.PageKeys
import app.agendapapel.data.StrokeEntity
import app.agendapapel.ink.PageGeometry
import app.agendapapel.ink.Stroke
import app.agendapapel.ink.InkRender
import app.agendapapel.ink.Template
import app.agendapapel.recog.TimeParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                handle(context.applicationContext, intent)
            } finally {
                result.finish()
            }
        }
    }

    private suspend fun handle(ctx: Context, intent: Intent) {
        val app = AgendaApp.instance
        val dao = app.db.dao()
        if (intent.action == Alarms.ACTION_MORNING) {
            morning(ctx)
            Alarms.scheduleMorning(ctx)
            return
        }
        val pageKey = intent.getStringExtra(Alarms.EXTRA_PAGE) ?: return
        val row = intent.getIntExtra(Alarms.EXTRA_ROW, -1)
        val r = dao.row(pageKey, row) ?: return
        when (intent.action) {
            Alarms.ACTION_DONE -> {
                app.repo.setDone(pageKey, row, true)
                Notifications.cancel(ctx, r.alarmId)
                return
            }
            Alarms.ACTION_SNOOZE -> {
                Notifications.cancel(ctx, r.alarmId)
                Alarms.snooze(ctx, r)
                return
            }
        }
        if (r.done || r.movedTo != null) return
        val type = intent.getIntExtra(Alarms.EXTRA_TYPE, Alarms.TYPE_AT)
        val geo = PageGeometry(Template.DAY)
        val ink = app.repo.strokesOfTask(pageKey, row)
            .filter { it.col == geo.textCol && it.kind == StrokeEntity.KIND_INK }
        val lines = ink.map { it.row }.distinct().size.coerceIn(1, 3)
        val bmp = InkRender.toBitmap(ink, heightPx = 140 * lines, maxWidthPx = 1400)
        val time = r.timeMinutes?.let { TimeParser.format(it) } ?: ""
        val title = r.text.ifBlank { "Tarea de las $time" }
        val body = if (type == Alarms.TYPE_PRE) {
            val lead = app.prefs.leadMinutes
            "En $lead min · $time"
        } else "Ahora · $time"
        Notifications.showTask(
            ctx, r.alarmId, title, body, bmp,
            PageKeys.dateOf(pageKey)?.toString() ?: LocalDate.now().toString(),
            listOf(
                NotificationCompat.Action(R.drawable.ic_stat_agenda, "Hecha", Alarms.actionIntent(ctx, r, Alarms.ACTION_DONE)),
                NotificationCompat.Action(R.drawable.ic_stat_agenda, "+10 min", Alarms.actionIntent(ctx, r, Alarms.ACTION_SNOOZE)),
            ),
        )
    }

    private suspend fun morning(ctx: Context) {
        val app = AgendaApp.instance
        val dao = app.db.dao()
        val today = LocalDate.now()
        val todayRows = dao.rows(PageKeys.day(today)).filter { it.hasInk && !it.done && it.movedTo == null && !it.cont }
            .sortedWith(compareBy({ it.timeMinutes ?: Int.MAX_VALUE }, { it.row }))
        val overdue = app.repo.overdue(today)
        val lines = mutableListOf<String>()
        todayRows.forEach { r ->
            val t = r.timeMinutes?.let { TimeParser.format(it) + "  " } ?: "•  "
            lines += t + r.text.ifBlank { "(tarea escrita a mano)" }
        }
        if (overdue.isNotEmpty()) lines += "Tenés ${overdue.size} pendiente(s) de días anteriores: tocá para elegir cuáles pasar a hoy"
        if (lines.isEmpty()) lines += "Hoy no tenés tareas anotadas"
        val title = when (todayRows.size) {
            0 -> "Buen día"
            1 -> "Buen día · 1 tarea para hoy"
            else -> "Buen día · ${todayRows.size} tareas para hoy"
        }
        Notifications.showMorning(ctx, title, lines, carryOver = overdue.isNotEmpty())
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                Alarms.rescheduleAll(context.applicationContext)
            } finally {
                result.finish()
            }
        }
    }
}
