package app.agendapapel.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import app.agendapapel.AgendaApp
import app.agendapapel.data.PageKeys
import app.agendapapel.data.RowEntity
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

object Alarms {
    const val ACTION_ALARM = "app.agendapapel.ALARM"
    const val ACTION_DONE = "app.agendapapel.DONE"
    const val ACTION_SNOOZE = "app.agendapapel.SNOOZE"
    const val ACTION_MORNING = "app.agendapapel.MORNING"

    const val EXTRA_PAGE = "page"
    const val EXTRA_ROW = "row"
    const val EXTRA_TYPE = "type"

    const val TYPE_PRE = 0
    const val TYPE_AT = 1

    private fun am(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    private fun intent(ctx: Context, r: RowEntity, type: Int, action: String = ACTION_ALARM): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_PAGE, r.pageKey)
            putExtra(EXTRA_ROW, r.row)
            putExtra(EXTRA_TYPE, type)
        }
        return PendingIntent.getBroadcast(ctx, r.alarmId * 4 + type, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun actionIntent(ctx: Context, r: RowEntity, action: String): PendingIntent =
        intent(ctx, r, if (action == ACTION_DONE) 2 else 3, action)

    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am(ctx).canScheduleExactAlarms()

    private fun setAt(ctx: Context, millis: Long, pi: PendingIntent) {
        val am = am(ctx)
        if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
    }

    fun millisOf(date: LocalDate, minutes: Int): Long =
        LocalDateTime.of(date, java.time.LocalTime.of(minutes / 60, minutes % 60))
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Programa (o cancela) los avisos de un renglón según su estado actual. */
    fun schedule(ctx: Context, r: RowEntity) {
        cancel(ctx, r)
        val date = PageKeys.dateOf(r.pageKey) ?: return
        val minutes = r.timeMinutes ?: return
        if (r.done || r.movedTo != null || !r.hasInk) return
        val at = millisOf(date, minutes)
        val now = System.currentTimeMillis()
        if (at > now) setAt(ctx, at, intent(ctx, r, TYPE_AT))
        val lead = AgendaApp.instance.prefs.leadMinutes
        if (lead > 0) {
            val pre = at - lead * 60_000L
            if (pre > now) setAt(ctx, pre, intent(ctx, r, TYPE_PRE))
        }
    }

    fun snooze(ctx: Context, r: RowEntity, minutes: Int = 10) {
        setAt(ctx, System.currentTimeMillis() + minutes * 60_000L, intent(ctx, r, TYPE_AT))
    }

    fun cancel(ctx: Context, r: RowEntity) {
        am(ctx).cancel(intent(ctx, r, TYPE_PRE))
        am(ctx).cancel(intent(ctx, r, TYPE_AT))
    }

    // ---------------------------------------------------------------- resumen matinal

    private fun morningIntent(ctx: Context): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).apply { action = ACTION_MORNING }
        return PendingIntent.getBroadcast(ctx, 7, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun scheduleMorning(ctx: Context) {
        val pi = morningIntent(ctx)
        am(ctx).cancel(pi)
        val minutes = AgendaApp.instance.prefs.morningMinutes
        if (minutes < 0) return
        var date = LocalDate.now()
        if (millisOf(date, minutes) <= System.currentTimeMillis()) date = date.plusDays(1)
        setAt(ctx, millisOf(date, minutes), pi)
    }

    suspend fun rescheduleAll(ctx: Context) {
        val dao = AgendaApp.instance.db.dao()
        for (r in dao.timedFrom(PageKeys.day(LocalDate.now()))) schedule(ctx, r)
        scheduleMorning(ctx)
    }
}
