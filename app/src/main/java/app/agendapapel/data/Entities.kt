package app.agendapapel.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Un trazo de tinta. Los puntos se guardan en unidades de página (ancho de página = 1000). */
@Entity(tableName = "strokes", indices = [Index("pageKey"), Index("pageKey", "row")])
data class StrokeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pageKey: String,
    val row: Int,
    val col: Int,
    val color: Int,
    val width: Float,
    val points: ByteArray,
    val kind: Int = KIND_INK,
    val createdAt: Long = System.currentTimeMillis(),
) {
    override fun equals(other: Any?) = other is StrokeEntity && other.id == id
    override fun hashCode() = id.hashCode()

    companion object {
        const val KIND_INK = 0
        const val KIND_STRIKE = 1
    }
}

/** Estado de un renglón: lo que la app entendió de la letra y si está hecho. */
@Entity(tableName = "rows", primaryKeys = ["pageKey", "row"], indices = [Index("done"), Index("movedTo")])
data class RowEntity(
    val pageKey: String,
    val row: Int,
    val hasInk: Boolean = false,
    val text: String = "",
    val timeText: String = "",
    val timeMinutes: Int? = null,
    val done: Boolean = false,
    val movedTo: String? = null,
    val amount: Double? = null,
    val dateText: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** true = este renglón sigue la tarea del renglón de arriba. */
    val cont: Boolean = false,
    /** Lo reconocido en este renglón solo. En la cabeza de la tarea, [text] junta todos sus renglones. */
    val lineText: String = "",
    /** true = la unión/separación la eligió a mano: la regla del guión no la toca. */
    val contLocked: Boolean = false,
) {
    val isDay: Boolean get() = pageKey.startsWith(PageKeys.DAY)
    val alarmId: Int get() = (pageKey + "#" + row).hashCode()
}

@Entity(tableName = "notebooks")
data class NotebookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int,
    val template: Int,
    val createdAt: Long = System.currentTimeMillis(),
)

object PageKeys {
    const val DAY = "day:"
    const val NOTEBOOK = "nb:"
    fun day(date: java.time.LocalDate) = DAY + date.toString()
    fun notebook(id: Long) = NOTEBOOK + id
    fun dateOf(pageKey: String): java.time.LocalDate? =
        if (pageKey.startsWith(DAY)) runCatching { java.time.LocalDate.parse(pageKey.removePrefix(DAY)) }.getOrNull() else null
    fun notebookIdOf(pageKey: String): Long? =
        if (pageKey.startsWith(NOTEBOOK)) pageKey.removePrefix(NOTEBOOK).toLongOrNull() else null
}
