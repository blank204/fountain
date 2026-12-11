package com.fountain.launcher.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * One time-gate session, scoped to a package (spec §2.3). Timing is anchored to
 * [endEpochMs] — an absolute wall-clock instant — so it survives process death: on
 * restart we compare against `now`, never a lost in-memory countdown.
 *
 * A row persists after the session ends ([active] = false) so the reopen-breathing
 * window (spec §2.3) can measure time-since-kick without a second store.
 */
@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val packageName: String,
    val startEpochMs: Long,
    val durationMs: Long,
    val endEpochMs: Long,
    val active: Boolean,
    /** When the session really ended: time ran out, or the user left. Null before v5. */
    val lastUsedEpochMs: Long? = null,
    /** Reopens since the last hour-long break, for the growing reopen pause. */
    @ColumnInfo(defaultValue = "0") val reopenStreak: Int = 0,
)

@Dao
interface SessionDao {
    @Upsert
    suspend fun upsert(session: SessionEntity)

    @Query("SELECT * FROM sessions WHERE packageName = :packageName")
    suspend fun get(packageName: String): SessionEntity?

    @Query("UPDATE sessions SET active = 0, lastUsedEpochMs = :lastUsedMs WHERE packageName = :packageName")
    suspend fun end(packageName: String, lastUsedMs: Long)

    @Query("UPDATE sessions SET reopenStreak = :streak WHERE packageName = :packageName")
    suspend fun setReopenStreak(packageName: String, streak: Int)

    @Query("SELECT * FROM sessions WHERE active = 1")
    suspend fun getAllActive(): List<SessionEntity>

    @Query("SELECT * FROM sessions WHERE active = 1")
    fun observeActive(): Flow<List<SessionEntity>>
}
