package app.agendapapel.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [StrokeEntity::class, RowEntity::class, NotebookEntity::class], version = 1, exportSchema = false)
abstract class AgendaDb : RoomDatabase() {
    abstract fun dao(): AgendaDao

    companion object {
        const val NAME = "agenda.db"
        fun build(context: Context): AgendaDb =
            Room.databaseBuilder(context, AgendaDb::class.java, NAME).build()
    }
}
