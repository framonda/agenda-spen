package app.agendapapel.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AgendaDao {
    // ---- trazos
    @Query("SELECT * FROM strokes WHERE pageKey = :pageKey ORDER BY id")
    suspend fun strokes(pageKey: String): List<StrokeEntity>

    @Query("SELECT * FROM strokes WHERE pageKey = :pageKey AND row = :row ORDER BY id")
    suspend fun strokesOfRow(pageKey: String, row: Int): List<StrokeEntity>

    @Insert
    suspend fun insertStroke(s: StrokeEntity): Long

    @Insert
    suspend fun insertStrokes(s: List<StrokeEntity>)

    @Query("DELETE FROM strokes WHERE id IN (:ids)")
    suspend fun deleteStrokes(ids: List<Long>)

    @Query("DELETE FROM strokes WHERE pageKey = :pageKey AND row = :row")
    suspend fun deleteStrokesOfRow(pageKey: String, row: Int)

    @Query("DELETE FROM strokes WHERE pageKey = :pageKey")
    suspend fun deleteStrokesOfPage(pageKey: String)

    @Query("UPDATE strokes SET row = :newRow, points = :points WHERE id = :id")
    suspend fun moveStroke(id: Long, newRow: Int, points: ByteArray)

    @Query("SELECT COUNT(*) FROM strokes WHERE pageKey = :pageKey AND row = :row AND col = :col AND kind = 0")
    suspend fun inkCount(pageKey: String, row: Int, col: Int): Int

    // ---- renglones
    @Query("SELECT * FROM rows WHERE pageKey = :pageKey ORDER BY row")
    fun rowsFlow(pageKey: String): Flow<List<RowEntity>>

    @Query("SELECT * FROM rows WHERE pageKey = :pageKey ORDER BY row")
    suspend fun rows(pageKey: String): List<RowEntity>

    @Query("SELECT * FROM rows WHERE pageKey = :pageKey AND row = :row")
    suspend fun row(pageKey: String, row: Int): RowEntity?

    @Upsert
    suspend fun upsertRow(r: RowEntity)

    @Query("DELETE FROM rows WHERE pageKey = :pageKey AND row = :row")
    suspend fun deleteRow(pageKey: String, row: Int)

    @Query("DELETE FROM rows WHERE pageKey = :pageKey")
    suspend fun deleteRowsOfPage(pageKey: String)

    /** Tareas de días sin hacer y sin pasar a otro día. */
    @Query("SELECT * FROM rows WHERE pageKey LIKE 'day:%' AND hasInk = 1 AND done = 0 AND movedTo IS NULL AND cont = 0 ORDER BY pageKey, timeMinutes, row")
    fun pendingFlow(): Flow<List<RowEntity>>

    @Query("SELECT * FROM rows WHERE pageKey LIKE 'day:%' AND hasInk = 1 AND done = 0 AND movedTo IS NULL AND cont = 0 AND pageKey < :beforeKey AND pageKey >= :sinceKey ORDER BY pageKey, timeMinutes, row")
    suspend fun pendingBetween(sinceKey: String, beforeKey: String): List<RowEntity>

    @Query("SELECT * FROM rows WHERE pageKey LIKE 'day:%' AND timeMinutes IS NOT NULL AND done = 0 AND movedTo IS NULL AND cont = 0 AND pageKey >= :fromKey")
    suspend fun timedFrom(fromKey: String): List<RowEntity>

    @Query("SELECT * FROM rows WHERE cont = 0 AND text LIKE '%' || :q || '%' ORDER BY updatedAt DESC LIMIT 200")
    fun search(q: String): Flow<List<RowEntity>>

    @Query("SELECT MAX(row) FROM rows WHERE pageKey = :pageKey AND hasInk = 1")
    fun maxRowFlow(pageKey: String): Flow<Int?>

    // ---- libretas
    @Query("SELECT * FROM notebooks ORDER BY createdAt")
    fun notebooksFlow(): Flow<List<NotebookEntity>>

    @Query("SELECT * FROM notebooks WHERE id = :id")
    suspend fun notebook(id: Long): NotebookEntity?

    @Query("SELECT * FROM notebooks WHERE id = :id")
    fun notebookFlow(id: Long): Flow<NotebookEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotebook(n: NotebookEntity): Long

    @Delete
    suspend fun deleteNotebook(n: NotebookEntity)

    @Query("SELECT COUNT(*) FROM rows WHERE pageKey = :pageKey AND hasInk = 1 AND cont = 0")
    fun inkRowCountFlow(pageKey: String): Flow<Int>
}
