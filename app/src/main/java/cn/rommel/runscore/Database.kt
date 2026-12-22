package cn.rommel.runscore

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface RunDao {
    @Query("SELECT * FROM runs ORDER BY start")
    fun runs(): Flow<List<Run>>

    @Query("SELECT * FROM checked_days")
    fun checks(): Flow<List<CheckedDay>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(run: Run)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun checkDay(check: CheckedDay)

    @Query("DELETE FROM checked_days WHERE day = :day")
    suspend fun uncheck(day: Long)

    @Query("DELETE FROM runs WHERE id = :id")
    suspend fun delete(id: String)

    @Transaction
    suspend fun save(run: Run) {
        uncheck(run.day)
        put(run)
    }

    @Query("SELECT * FROM runs WHERE day BETWEEN :first AND :last")
    suspend fun nearby(first: Long, last: Long): List<Run>

    @Transaction
    suspend fun importMiRun(run: Run): ImportOutcome {
        val outcome = checkIncoming(run, nearby(run.day - 1, run.day + 1))
        if (outcome == ImportOutcome.SAVED) save(run)
        return outcome
    }

    @Query("SELECT * FROM runs WHERE imported = 1 AND day BETWEEN :first AND :today")
    suspend fun imported(first: Long, today: Long): List<Run>

    @Query("SELECT COUNT(*) FROM runs WHERE day = :day")
    suspend fun count(day: Long): Int

    @Transaction
    suspend fun merge(first: Long, today: Long, incoming: List<Run>, verifiedFrom: Long) {
        val old = imported(first, today).associateBy { it.id }
        val received = incoming.associateBy { it.id }
        val localStarts = nearby(first, today).filter { it.miSource != null }.map { it.start / 60000 }.toSet()
        for (id in old.keys - received.keys) delete(id)
        for (run in incoming) {
            if (run.start / 60000 in localStarts) continue
            val previous = old[run.id]
            save(run.copy(correction = previous?.correction,
                keepOverlap = previous?.keepOverlap == true && previous.start == run.start))
        }
        for (day in maxOf(first, verifiedFrom) until today) {
            if (count(day) == 0) markEmptyIfNew(CheckedDay(day, false))
        }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markEmptyIfNew(day: CheckedDay)
}

@Database(entities = [Run::class, CheckedDay::class], version = 1, exportSchema = false)
abstract class RunDatabase : RoomDatabase() {
    abstract fun dao(): RunDao

    companion object {
        @Volatile private var instance: RunDatabase? = null
        fun open(context: Context): RunDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, RunDatabase::class.java, "run.db")
                .build().also { instance = it }
        }
    }
}
