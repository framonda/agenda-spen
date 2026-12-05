package app.agendapapel.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.agendapapel.AgendaApp
import app.agendapapel.data.AgendaDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Copia de seguridad: un .zip con la base de datos, guardado donde elijas (por ejemplo tu Google Drive). */
object Backup {
    private const val ENTRY = "agenda.db"

    private fun open(ctx: Context, uri: Uri): OutputStream =
        runCatching { ctx.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: ctx.contentResolver.openOutputStream(uri, "w")
            ?: error("No se pudo abrir el archivo de copia")

    suspend fun export(ctx: Context, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val app = AgendaApp.instance
            app.db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
            val dbFile = ctx.getDatabasePath(AgendaDb.NAME)
            open(ctx, uri).use { os ->
                ZipOutputStream(os).use { zip ->
                    zip.putNextEntry(ZipEntry(ENTRY))
                    dbFile.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            app.prefs.lastBackupAt = System.currentTimeMillis()
        }
    }

    /** Si hay cambios desde la última copia, la actualiza en el archivo elegido. */
    suspend fun autoBackupIfNeeded(ctx: Context) {
        val prefs = AgendaApp.instance.prefs
        val uri = prefs.backupUri.takeIf { it.isNotEmpty() }?.let(Uri::parse) ?: return
        if (prefs.lastChangeAt <= prefs.lastBackupAt) return
        if (System.currentTimeMillis() - prefs.lastBackupAt < 20 * 60_000L) return
        export(ctx, uri)
    }

    /** Reemplaza todos los datos por los de la copia y reinicia la app. */
    suspend fun restore(ctx: Context, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(ctx.cacheDir, "restore.db")
            var found = false
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (e.name == ENTRY) {
                            tmp.outputStream().use { zip.copyTo(it) }
                            found = true
                            break
                        }
                    }
                }
            } ?: error("No se pudo leer el archivo")
            check(found) { "El archivo no es una copia de la agenda" }
            val header = tmp.inputStream().use { s -> ByteArray(15).also { s.read(it) } }
            check(String(header) == "SQLite format 3") { "El archivo de copia está dañado" }

            AgendaApp.instance.db.close()
            val dbFile = ctx.getDatabasePath(AgendaDb.NAME)
            File(dbFile.path + "-wal").delete()
            File(dbFile.path + "-shm").delete()
            tmp.copyTo(dbFile, overwrite = true)
            tmp.delete()
            Unit
        }
    }

    fun restartApp(ctx: Context) {
        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        Runtime.getRuntime().exit(0)
    }
}
