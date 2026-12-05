package app.agendapapel.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.agendapapel.R
import app.agendapapel.ui.MainActivity

object Notifications {
    const val CH_TASKS = "tareas"
    const val CH_MORNING = "resumen"
    const val MORNING_ID = 7

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_TASKS, "Avisos de tareas", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Aviso previo y a la hora de cada tarea"
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_MORNING, "Resumen de la mañana", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Las tareas del día y los pendientes atrasados"
            }
        )
    }

    fun openAppIntent(ctx: Context, date: String?, requestCode: Int, carryOver: Boolean = false): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            date?.let { putExtra(MainActivity.EXTRA_DATE, it) }
            if (carryOver) putExtra(MainActivity.EXTRA_CARRY, true)
        }
        return PendingIntent.getActivity(ctx, requestCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun canPost(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    @android.annotation.SuppressLint("MissingPermission")
    fun showTask(
        ctx: Context,
        id: Int,
        title: String,
        body: String,
        ink: Bitmap?,
        date: String,
        actions: List<NotificationCompat.Action>,
    ) {
        if (!canPost(ctx)) return
        val b = NotificationCompat.Builder(ctx, CH_TASKS)
            .setSmallIcon(R.drawable.ic_stat_agenda)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx, date, id))
        if (ink != null) {
            b.setLargeIcon(ink)
            b.setStyle(NotificationCompat.BigPictureStyle().bigPicture(ink).bigLargeIcon(null as Bitmap?).setSummaryText(body))
        }
        actions.forEach { b.addAction(it) }
        NotificationManagerCompat.from(ctx).notify(id, b.build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun showMorning(ctx: Context, title: String, lines: List<String>, carryOver: Boolean) {
        if (!canPost(ctx)) return
        val style = NotificationCompat.InboxStyle()
        lines.take(7).forEach { style.addLine(it) }
        if (lines.size > 7) style.setSummaryText("y ${lines.size - 7} más")
        val n = NotificationCompat.Builder(ctx, CH_MORNING)
            .setSmallIcon(R.drawable.ic_stat_agenda)
            .setContentTitle(title)
            .setContentText(lines.firstOrNull() ?: "")
            .setStyle(style)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx, null, MORNING_ID, carryOver))
            .build()
        NotificationManagerCompat.from(ctx).notify(MORNING_ID, n)
    }

    fun cancel(ctx: Context, id: Int) = NotificationManagerCompat.from(ctx).cancel(id)
}
