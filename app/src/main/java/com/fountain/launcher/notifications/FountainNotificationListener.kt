package com.fountain.launcher.notifications

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.fountain.launcher.data.CapturedNotificationEntity
import com.fountain.launcher.data.NotificationMode
import com.fountain.launcher.data.NotificationRepository
import com.fountain.launcher.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Captures posted notifications and applies each app's rule (spec §2.5). Suppress and
 * "show in inbox" are necessarily post-then-cancel: we can only act after the system
 * posts, so the origin app's first heads-up/sound may already have fired.
 */
class FountainNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var repo: NotificationRepository
    private lateinit var settings: SettingsRepository
    private var sound: PixelSound? = null

    override fun onCreate() {
        super.onCreate()
        repo = NotificationRepository(applicationContext)
        settings = SettingsRepository(applicationContext)
        sound = PixelSound(applicationContext)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        if (notification.packageName == packageName) return
        // Leave persistent/ongoing notifications (music, our own service) alone.
        if (notification.isOngoing) return

        scope.launch {
            // Master switch off: behave like we have no listener at all — leave everything
            // in the normal shade, ignoring per-app rules.
            if (!settings.settings.first().notificationReadingEnabled) return@launch
            when (repo.modeFor(notification.packageName)) {
                NotificationMode.PASSTHROUGH -> Unit
                NotificationMode.SUPPRESS -> cancelNotification(notification.key)
                NotificationMode.SHOW -> {
                    // A group summary ("3 new messages") only restates its children, which
                    // are captured on their own. Clear it from the shade without keeping it.
                    if (notification.isGroupSummary) {
                        cancelNotification(notification.key)
                        return@launch
                    }
                    val entity = notification.toEntity()
                    val hasContent = entity.title.isNotEmpty() || entity.text.isNotEmpty()
                    if (hasContent) repo.capture(entity)
                    cancelNotification(notification.key)
                    // Updates flagged alert-once (progress, edits) don't re-alert in the
                    // shade either, so they shouldn't pop here.
                    if (hasContent && !notification.isAlertOnce) sound?.play()
                }
            }
        }
    }

    private val StatusBarNotification.isGroupSummary: Boolean
        get() = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

    private val StatusBarNotification.isAlertOnce: Boolean
        get() = notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0

    private fun StatusBarNotification.toEntity(): CapturedNotificationEntity {
        val title = NotificationContent.title(notification)
        return CapturedNotificationEntity(
            packageName = packageName,
            appLabel = resolveLabel(packageName),
            title = title,
            text = NotificationContent.body(notification, title),
            postedAtEpochMs = postTime,
            notificationKey = key,
        )
    }

    private fun resolveLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pkg
    }

    override fun onDestroy() {
        scope.cancel()
        sound?.release()
        super.onDestroy()
    }
}
