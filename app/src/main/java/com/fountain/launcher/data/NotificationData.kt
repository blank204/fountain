package com.fountain.launcher.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** How Fountain treats an app's notifications (spec §2.5). */
enum class NotificationMode {
    PASSTHROUGH, // leave the native notification untouched (default)
    SHOW,        // capture into our inbox + play the pixel pop, remove from the shade
    SUPPRESS;    // remove it, don't keep it

    companion object {
        fun fromInt(value: Int): NotificationMode = entries.getOrElse(value) { PASSTHROUGH }
    }
}

@Entity(tableName = "notification_rules")
data class NotificationRuleEntity(
    @PrimaryKey val packageName: String,
    val mode: Int,
)

/**
 * One notification in the inbox. [text] is the fullest body the app provided: the
 * recent messages of a conversation, the expanded text, or the plain one-liner.
 *
 * [notificationKey] is the system's StatusBarNotification key. It is unique, so when an
 * app updates a notification (a chat gaining a message, a download progressing) the new
 * version replaces the old row instead of stacking a duplicate — mirroring the shade.
 * It is null for rows captured before the key was recorded (schema v3).
 */
@Entity(
    tableName = "captured_notifications",
    indices = [Index(value = ["notificationKey"], unique = true)],
)
data class CapturedNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAtEpochMs: Long,
    val notificationKey: String? = null,
)

@Dao
interface NotificationRuleDao {
    @Query("SELECT * FROM notification_rules")
    fun observeRules(): Flow<List<NotificationRuleEntity>>

    @Query("SELECT mode FROM notification_rules WHERE packageName = :packageName")
    suspend fun modeFor(packageName: String): Int?

    @Upsert
    suspend fun upsert(rule: NotificationRuleEntity)
}

@Dao
interface CapturedNotificationDao {
    @Query("SELECT * FROM captured_notifications ORDER BY postedAtEpochMs DESC")
    fun observeAll(): Flow<List<CapturedNotificationEntity>>

    /** REPLACE on the unique key: an updated notification supersedes its older version. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrReplace(notification: CapturedNotificationEntity)

    @Query("DELETE FROM captured_notifications")
    suspend fun clear()

    @Query("DELETE FROM captured_notifications WHERE packageName = :packageName")
    suspend fun clearPackage(packageName: String)
}
