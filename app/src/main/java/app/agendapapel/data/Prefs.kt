package app.agendapapel.data

import android.content.Context
import android.graphics.Color
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("agenda", Context.MODE_PRIVATE)

    /** Minutos de aviso previo (0 = sin aviso previo). */
    var leadMinutes: Int
        get() = sp.getInt("leadMinutes", 15)
        set(v) = sp.edit { putInt("leadMinutes", v) }

    /** Hora del resumen matinal, en minutos desde medianoche (-1 = apagado). */
    var morningMinutes: Int
        get() = sp.getInt("morningMinutes", 8 * 60)
        set(v) = sp.edit { putInt("morningMinutes", v) }

    var lastCarryDate: String
        get() = sp.getString("lastCarryDate", "") ?: ""
        set(v) = sp.edit { putString("lastCarryDate", v) }

    var backupUri: String
        get() = sp.getString("backupUri", "") ?: ""
        set(v) = sp.edit { putString("backupUri", v) }

    var lastBackupAt: Long
        get() = sp.getLong("lastBackupAt", 0L)
        set(v) = sp.edit { putLong("lastBackupAt", v) }

    var lastChangeAt: Long
        get() = sp.getLong("lastChangeAt", 0L)
        set(v) = sp.edit { putLong("lastChangeAt", v) }

    /** Zoom de la hoja, guardado por tipo de hoja. */
    fun zoom(kind: String): Float = sp.getFloat("zoom_$kind", 1.3f)
    fun setZoom(kind: String, z: Float) = sp.edit { putFloat("zoom_$kind", z) }

    private val _inkColor = MutableStateFlow(sp.getInt("inkColor", INK_COLORS[0]))
    val inkColor: StateFlow<Int> = _inkColor
    fun setInkColor(c: Int) {
        _inkColor.value = c
        sp.edit { putInt("inkColor", c) }
    }

    companion object {
        val INK_COLORS = listOf(
            Color.rgb(0x1F, 0x3A, 0x68), // azul birome
            Color.rgb(0x22, 0x22, 0x22), // negro
            Color.rgb(0xB0, 0x2A, 0x2A), // rojo
            Color.rgb(0x2E, 0x6B, 0x3A), // verde
        )
        val NOTEBOOK_COLORS = listOf(
            Color.rgb(0x6B, 0x3E, 0x2E), // cuero
            Color.rgb(0x2F, 0x4F, 0x6F), // azul
            Color.rgb(0x3F, 0x6B, 0x4A), // verde
            Color.rgb(0x8A, 0x2E, 0x3B), // bordó
            Color.rgb(0xC0, 0x8A, 0x2E), // mostaza
            Color.rgb(0x55, 0x55, 0x5E), // gris
        )
    }
}
