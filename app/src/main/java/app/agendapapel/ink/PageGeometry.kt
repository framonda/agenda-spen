package app.agendapapel.ink

/** Plantillas de hoja. */
enum class Template(val id: Int, val label: String) {
    DAY(0, "Día"),
    FREE(1, "Hoja libre"),
    LIST(2, "Lista para tildar"),
    ACCOUNT(3, "Cuenta");

    companion object {
        fun of(id: Int) = entries.firstOrNull { it.id == id } ?: FREE
    }
}

/**
 * Geometría de la hoja en unidades de página: el ancho siempre vale [PAGE_W]
 * y la vista escala según la pantalla.
 */
class PageGeometry(val template: Template) {
    /** Bordes de columnas (x), incluyendo 0 y PAGE_W. */
    val columns: FloatArray = when (template) {
        Template.DAY -> floatArrayOf(0f, 190f, PAGE_W)
        Template.FREE -> floatArrayOf(0f, PAGE_W)
        Template.LIST -> floatArrayOf(0f, 110f, PAGE_W)
        Template.ACCOUNT -> floatArrayOf(0f, 210f, 720f, PAGE_W)
    }

    /** Columna donde va el texto principal (la tarea / el ítem / el concepto). */
    val textCol: Int = when (template) {
        Template.FREE -> 0
        else -> 1
    }

    val timeCol: Int = if (template == Template.DAY) 0 else -1
    val checkCol: Int = if (template == Template.LIST) 0 else -1
    val dateCol: Int = if (template == Template.ACCOUNT) 0 else -1
    val amountCol: Int = if (template == Template.ACCOUNT) 2 else -1

    val columnTitles: List<String> = when (template) {
        Template.DAY -> listOf("hora", "")
        Template.ACCOUNT -> listOf("fecha", "concepto", "monto")
        else -> emptyList()
    }

    fun rowAt(y: Float): Int = ((y - TOP) / ROW_H).toInt()
    fun rowTop(row: Int): Float = TOP + row * ROW_H
    fun rowBottom(row: Int): Float = rowTop(row) + ROW_H

    fun colAt(x: Float): Int {
        for (i in 1 until columns.size) if (x < columns[i]) return i - 1
        return columns.size - 2
    }

    fun contentHeight(rows: Int): Float = TOP + rows * ROW_H + BOTTOM

    companion object {
        const val PAGE_W = 1000f
        const val ROW_H = 92f
        const val TOP = 170f
        const val BOTTOM = 120f
        const val DAY_ROWS = 24
        const val MIN_NOTE_ROWS = 30
    }
}
