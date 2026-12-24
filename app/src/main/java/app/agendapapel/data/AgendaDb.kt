package app.agendapapel.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [StrokeEntity::class, RowEntity::class, NotebookEntity::class], version = 3, exportSchema = false)
abstract class AgendaDb : RoomDatabase() {
    abstract fun dao(): AgendaDao

    companion object {
        const val NAME = "agenda.db"
        fun build(context: Context): AgendaDb =
            Room.databaseBuilder(context, AgendaDb::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()

        /** Unión/separación elegida a mano. */
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rows ADD COLUMN contLocked INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Tareas de varios renglones. */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rows ADD COLUMN cont INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rows ADD COLUMN lineText TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE rows SET lineText = text")
            }
        }
    }
}
