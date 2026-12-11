package com.fountain.launcher.gate

/**
 * Reopen-pause rules (docs/superpowers/specs/2026-12-11-reopen-pauses-design.md).
 * Pure functions, so every rule is unit-tested on the JVM.
 */

/** Pause choices, in seconds. 0 is Off. */
val PAUSE_CHOICES_SECONDS = listOf(0, 5, 15, 30, 60, 180, 300, 600)

/** How soon after last using an app a reopen counts, in minutes. */
val WINDOW_CHOICES_MINUTES = listOf(1, 5, 15)

/** The longest a growing pause can get, in seconds. */
val CAP_CHOICES_SECONDS = listOf(120, 300, 600, 1200)

/** An hour away from an app resets its reopen streak. */
const val STREAK_RESET_MS = 3_600_000L

/** The global defaults from Settings → Behavior. */
data class PauseDefaults(
    val pauseSeconds: Int = 0,
    val windowMinutes: Int = 1,
    val grows: Boolean = false,
    val capSeconds: Int = 300,
)

/**
 * The decision for one open of a timed app.
 * [streak] is the value to persist; [grown] is true when growth made the pause longer
 * than the base, which is when the pause screen mentions the reopen count.
 */
data class ReopenPause(val seconds: Int, val streak: Int, val grown: Boolean)

/**
 * How long to pause before a timed app's time choices, given when it was last used,
 * how many times it was reopened since the last hour-long break, and its settings.
 * A per-app override, where not null, wins over the default.
 */
fun decideReopenPause(
    lastUsedMs: Long?,
    previousStreak: Int,
    overridePauseSeconds: Int?,
    overrideGrows: Boolean?,
    defaults: PauseDefaults,
    nowMs: Long,
): ReopenPause {
    if (lastUsedMs == null) return ReopenPause(0, 0, false)
    // A clock moved backwards puts last use in the future: treat that as "just now".
    val gap = (nowMs - lastUsedMs).coerceAtLeast(0)
    if (gap > STREAK_RESET_MS) return ReopenPause(0, 0, false)
    if (gap > defaults.windowMinutes * 60_000L) return ReopenPause(0, previousStreak, false)

    val base = overridePauseSeconds ?: defaults.pauseSeconds
    val grows = overrideGrows ?: defaults.grows
    // The streak counts even while the pause is off, so switching it on applies at once.
    val streak = previousStreak + 1
    if (base == 0 || !grows) return ReopenPause(base, streak, false)

    // A base already above the cap stays as it is: growth never shortens a pause.
    val limit = maxOf(defaults.capSeconds, base).toLong()
    // Shifting by at most 20 keeps base × 2^streak well inside a Long.
    val grownSeconds = base.toLong() shl previousStreak.coerceIn(0, 20)
    val seconds = minOf(grownSeconds, limit).toInt()
    return ReopenPause(seconds, streak, seconds > base)
}

/** "Off", "15 s", "3 min". */
fun pauseLabel(seconds: Int): String = when {
    seconds <= 0 -> "Off"
    seconds < 60 -> "$seconds s"
    else -> "${seconds / 60} min"
}

/** Countdown text: plain seconds under a minute, m:ss from a minute up. */
fun formatCountdown(seconds: Int): String =
    if (seconds < 60) "$seconds" else "%d:%02d".format(seconds / 60, seconds % 60)

/** The short line under a timed app that has its own pause settings; null when it has none. */
fun ruleSummary(pauseSeconds: Int?, grows: Boolean?): String? {
    val parts = buildList {
        if (pauseSeconds != null) add(if (pauseSeconds == 0) "no pause" else "${pauseLabel(pauseSeconds)} pause")
        if (grows != null) add(if (grows) "grows" else "doesn't grow")
    }
    if (parts.isEmpty()) return null
    return parts.joinToString(", ").replaceFirstChar { it.uppercase() }
}
