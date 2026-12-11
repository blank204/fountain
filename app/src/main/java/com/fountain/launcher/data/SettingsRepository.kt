package com.fountain.launcher.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import com.fountain.launcher.gate.PauseDefaults

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "fountain_settings")

/** User-tunable settings. Defaults follow the spec; later milestones read these. */
data class FountainSettings(
    val notificationReadingEnabled: Boolean = true, // master switch for capturing notifications
    val onboardingSeen: Boolean = false,           // first-run setup completed
    val consentAccessibility: Boolean = false,     // Play disclosure acknowledged
    val consentNotifications: Boolean = false,     // Play disclosure acknowledged
    val pauseDefaults: PauseDefaults = PauseDefaults(), // reopen pause defaults
)

class SettingsRepository(private val context: Context) {

    val settings: Flow<FountainSettings> = context.dataStore.data.map { p ->
        FountainSettings(
            notificationReadingEnabled = p[KEY_NOTIF_READING] ?: true,
            onboardingSeen = p[KEY_ONBOARDING_SEEN] ?: false,
            consentAccessibility = p[KEY_CONSENT_ACCESSIBILITY] ?: false,
            consentNotifications = p[KEY_CONSENT_NOTIFICATIONS] ?: false,
            pauseDefaults = readPauseDefaults(
                p[KEY_PAUSE_SECONDS], p[KEY_PAUSE_WINDOW], p[KEY_PAUSE_GROWS], p[KEY_PAUSE_CAP],
                p[KEY_REOPEN_BREATHING],
            ),
        )
    }

    suspend fun setPauseSeconds(seconds: Int) = edit { it[KEY_PAUSE_SECONDS] = seconds }

    suspend fun setPauseWindowMinutes(minutes: Int) = edit { it[KEY_PAUSE_WINDOW] = minutes }

    suspend fun setPauseGrows(grows: Boolean) = edit { it[KEY_PAUSE_GROWS] = grows }

    suspend fun setPauseCapSeconds(seconds: Int) = edit { it[KEY_PAUSE_CAP] = seconds }

    suspend fun setNotificationReadingEnabled(enabled: Boolean) =
        edit { it[KEY_NOTIF_READING] = enabled }

    suspend fun setOnboardingSeen(seen: Boolean) =
        edit { it[KEY_ONBOARDING_SEEN] = seen }

    /**
     * Records that the user acknowledged the Play prominent disclosure. This does not
     * gate the flow — DisclosureGate already does — it is a record, shown in About.
     */
    suspend fun setConsentAccessibility(granted: Boolean) =
        edit { it[KEY_CONSENT_ACCESSIBILITY] = granted }

    suspend fun setConsentNotifications(granted: Boolean) =
        edit { it[KEY_CONSENT_NOTIFICATIONS] = granted }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }

    private companion object {
        val KEY_REOPEN_BREATHING = booleanPreferencesKey("reopen_breathing_enabled")
        val KEY_NOTIF_READING = booleanPreferencesKey("notification_reading_enabled")
        val KEY_ONBOARDING_SEEN = booleanPreferencesKey("onboarding_seen")
        val KEY_CONSENT_ACCESSIBILITY = booleanPreferencesKey("consent_accessibility")
        val KEY_CONSENT_NOTIFICATIONS = booleanPreferencesKey("consent_notifications")
        val KEY_PAUSE_SECONDS = intPreferencesKey("pause_seconds")
        val KEY_PAUSE_WINDOW = intPreferencesKey("pause_window_minutes")
        val KEY_PAUSE_GROWS = booleanPreferencesKey("pause_grows")
        val KEY_PAUSE_CAP = intPreferencesKey("pause_cap_seconds")
    }
}

/**
 * The reopen-pause defaults from what DataStore holds. Before the reopen pause existed,
 * "Breathing screen on reopen" was a fixed 5-second hold just after a kick: when that was
 * on and no pause has been chosen yet, it carries over as a 5 s pause with a 1-minute window.
 */
internal fun readPauseDefaults(
    pauseSeconds: Int?,
    windowMinutes: Int?,
    grows: Boolean?,
    capSeconds: Int?,
    legacyBreathing: Boolean?,
): PauseDefaults {
    val fallback = PauseDefaults()
    val legacy = pauseSeconds == null && legacyBreathing == true
    return PauseDefaults(
        pauseSeconds = pauseSeconds ?: if (legacy) 5 else fallback.pauseSeconds,
        windowMinutes = windowMinutes ?: if (legacy) 1 else fallback.windowMinutes,
        grows = grows ?: fallback.grows,
        capSeconds = capSeconds ?: fallback.capSeconds,
    )
}
