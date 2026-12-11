package com.fountain.launcher.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * A timed app's own reopen-pause settings. A null field means "use the default" from
 * Settings → Behavior; a row with both fields null is deleted rather than stored.
 */
@Entity(tableName = "pause_rules")
data class PauseRuleEntity(
    @PrimaryKey val packageName: String,
    val pauseSeconds: Int?,
    val grows: Boolean?,
)

@Dao
interface PauseRuleDao {
    @Query("SELECT * FROM pause_rules WHERE packageName = :packageName")
    suspend fun get(packageName: String): PauseRuleEntity?

    @Query("SELECT * FROM pause_rules")
    fun observeAll(): Flow<List<PauseRuleEntity>>

    @Upsert
    suspend fun upsert(rule: PauseRuleEntity)

    @Query("DELETE FROM pause_rules WHERE packageName = :packageName")
    suspend fun delete(packageName: String)
}
