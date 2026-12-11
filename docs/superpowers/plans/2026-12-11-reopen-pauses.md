# Reopen Pauses Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the fixed "Breathing screen on reopen" with a configurable reopen pause that can grow with each reopen, with per-app overrides.

**Architecture:** One pure function decides the pause from (last use, streak, per-app override, defaults, now), so all of the rules can be unit-tested on the JVM. Room stores the real last-use time and the streak on the existing `sessions` row, and the overrides in a new `pause_rules` table (migration 4 → 5). DataStore holds the defaults. `GateActivity` reads all three, persists the new streak, and shows the existing countdown.

**Tech Stack:** Kotlin, Jetpack Compose (Material 3), Room 2.6.1 + KSP, DataStore Preferences, JUnit 4 (JVM tests only; there is no Robolectric or instrumentation in this project).

**Spec:** `docs/superpowers/specs/2026-12-11-reopen-pauses-design.md`

## Global Constraints

- Pause choices (seconds): `0, 5, 15, 30, 60, 180, 300, 600` — labels Off, 5 s, 15 s, 30 s, 1 min, 3 min, 5 min, 10 min.
- Reopen window choices (minutes): `1, 5, 15`. Longest-pause choices (seconds): `120, 300, 600, 1200`.
- Defaults: pause Off (0), window 1 min, growth off, longest pause 5 min (300 s).
- Streak resets after more than one hour (3 600 000 ms) since last use.
- Old users: if `reopen_breathing_enabled` was true and the new pause key is absent, the default pause is 5 s with a 1-minute window.
- Back during the pause always goes home. Everything is off by default.
- No new permissions, no network. All data stays in Room/DataStore on the device.
- The app is already on Play: schema changes go through a real `Migration`; never rely on `fallbackToDestructiveMigration`.
- **Do not commit or push.** The owner decides when; every task ends with a build-and-test checkpoint instead of a commit.
- Build/test command (from the repo root, Git Bash): `./gradlew.bat assembleDebug testDebugUnitTest --console=plain`.

## Review Focus

- Rows from before the update have no `lastUsedEpochMs`, and an early-left row's `endEpochMs` is in the future. The first open after updating must not pause. Covered by `ReopenHistoryTest.migratedEarlyLeave_hasNoLastUse` (Task 3).
- Leaving an app is only detected after the 30-second leave grace, so "last used" must be when the user left, not 30 s later. Covered by `endSession(packageName, endedAtMs)` taking the departure time (Task 3, Step 5).
- A very long streak must not overflow `base × 2^streak`. Covered by `ReopenPauseTest.hugeStreak_capsWithoutOverflow` (Task 1).
- A device clock moved backwards (last use in the future) must not produce a negative gap or a crash. Covered by `ReopenPauseTest.clockBackwards_countsAsReopen` (Task 1).
- Countdowns of 3–10 minutes must read as minutes, not "600…". Covered by `ReopenPauseTest.countdownFormat` (Task 1).

---

### Task 1: Pure pause rules

**Files:**
- Create: `app/src/main/java/com/fountain/launcher/gate/ReopenPause.kt`
- Test: `app/src/test/java/com/fountain/launcher/gate/ReopenPauseTest.kt`

**Interfaces:**
- Produces:
  - `data class PauseDefaults(val pauseSeconds: Int = 0, val windowMinutes: Int = 1, val grows: Boolean = false, val capSeconds: Int = 300)`
  - `data class ReopenPause(val seconds: Int, val streak: Int, val grown: Boolean)`. `streak` is the value to persist, and `grown` is true when growth made this pause longer than the base.
  - `fun decideReopenPause(lastUsedMs: Long?, previousStreak: Int, overridePauseSeconds: Int?, overrideGrows: Boolean?, defaults: PauseDefaults, nowMs: Long): ReopenPause`
  - `fun pauseLabel(seconds: Int): String`, `fun formatCountdown(seconds: Int): String`, `fun ruleSummary(pauseSeconds: Int?, grows: Boolean?): String?`
  - `val PAUSE_CHOICES_SECONDS`, `val WINDOW_CHOICES_MINUTES`, `val CAP_CHOICES_SECONDS: List<Int>` (values from Global Constraints), `const val STREAK_RESET_MS = 3_600_000L`

- [ ] **Step 1: Write the failing tests** in `ReopenPauseTest`. `d` is `PauseDefaults(pauseSeconds = 30, windowMinutes = 1, grows = true, capSeconds = 300)`, `now = 10_000_000L` and `min = 60_000L`:

```kotlin
@Test fun noHistory_noPause() = assertEquals(ReopenPause(0, 0, false), decideReopenPause(null, 3, null, null, d, now))
@Test fun outsideWindow_noPause_keepsStreak() = assertEquals(ReopenPause(0, 2, false), decideReopenPause(now - 2 * min, 2, null, null, d, now))
@Test fun overAnHour_resetsStreak() = assertEquals(ReopenPause(0, 0, false), decideReopenPause(now - 61 * min, 4, null, null, d, now))
@Test fun firstReopen_isBasePause() = assertEquals(ReopenPause(30, 1, false), decideReopenPause(now - 30_000, 0, null, null, d, now))
@Test fun growth_doublesPerPreviousReopen() = assertEquals(ReopenPause(120, 3, true), decideReopenPause(now - 30_000, 2, null, null, d, now))
@Test fun growth_isCapped() = assertEquals(ReopenPause(300, 5, true), decideReopenPause(now - 30_000, 4, null, null, d, now))
@Test fun baseAboveCap_neverShrinks() = assertEquals(ReopenPause(600, 2, false), decideReopenPause(now - 30_000, 1, 600, null, d, now))
@Test fun growthOff_staysAtBase() = assertEquals(ReopenPause(30, 4, false), decideReopenPause(now - 30_000, 3, null, false, d, now))
@Test fun overridePause_winsOverDefault() = assertEquals(15, decideReopenPause(now - 30_000, 0, 15, null, d.copy(pauseSeconds = 0), now).seconds)
@Test fun pauseOff_stillCountsStreak() = assertEquals(ReopenPause(0, 2, false), decideReopenPause(now - 30_000, 1, 0, null, d, now))
@Test fun clockBackwards_countsAsReopen() = assertEquals(ReopenPause(30, 1, false), decideReopenPause(now + 5 * min, 0, null, null, d, now))
@Test fun hugeStreak_capsWithoutOverflow() = assertEquals(1200, decideReopenPause(now - 30_000, 1000, 600, true, d.copy(capSeconds = 1200), now).seconds)
@Test fun countdownFormat() { assertEquals("5", formatCountdown(5)); assertEquals("59", formatCountdown(59)); assertEquals("1:00", formatCountdown(60)); assertEquals("2:05", formatCountdown(125)); assertEquals("10:00", formatCountdown(600)) }
@Test fun labels() { assertEquals("Off", pauseLabel(0)); assertEquals("15 s", pauseLabel(15)); assertEquals("1 min", pauseLabel(60)); assertEquals("3 min", pauseLabel(180)) }
@Test fun summaries() { assertNull(ruleSummary(null, null)); assertEquals("30 s pause, grows", ruleSummary(30, true)); assertEquals("No pause", ruleSummary(0, null)); assertEquals("Doesn't grow", ruleSummary(null, false)) }
```

- [ ] **Step 2: Run them to make sure they fail**

Run: `./gradlew.bat testDebugUnitTest --tests "com.fountain.launcher.gate.ReopenPauseTest" --console=plain`
Expected: compilation fails with "Unresolved reference: decideReopenPause".

- [ ] **Step 3: Implement `ReopenPause.kt`**

The algorithm:

```kotlin
val gap = (nowMs - (lastUsedMs ?: return ReopenPause(0, 0, false))).coerceAtLeast(0)
if (gap > STREAK_RESET_MS) return ReopenPause(0, 0, false)
if (gap > defaults.windowMinutes * 60_000L) return ReopenPause(0, previousStreak, false)
val base = overridePauseSeconds ?: defaults.pauseSeconds
val grows = overrideGrows ?: defaults.grows
val streak = previousStreak + 1
if (base == 0 || !grows) return ReopenPause(base, streak, false)
val limit = maxOf(defaults.capSeconds, base)
val grownSeconds = base.toLong() shl previousStreak.coerceAtMost(20)  // 2^20 × 600 s still fits in a Long
val seconds = minOf(grownSeconds, limit.toLong()).toInt()
return ReopenPause(seconds, streak, seconds > base)
```

The summaries join these parts with ", ". Pause part: `0` gives "No pause", otherwise "${pauseLabel(s)} pause". Grows part: "grows" or "doesn't grow". Capitalise the first letter of the joined string. The result is null only when both inputs are null.

- [ ] **Step 4: Run the tests until they pass** (same command; expected: 15 tests, 0 failures).

- [ ] **Step 5: Checkpoint.** Run the build/test command; expected `BUILD SUCCESSFUL`, all suites at 0 failures. Do not commit.

---

### Task 2: Pause defaults in DataStore, with the old setting carried over

**Files:**
- Modify: `app/src/main/java/com/fountain/launcher/data/SettingsRepository.kt`
- Test: `app/src/test/java/com/fountain/launcher/data/PauseDefaultsTest.kt`

**Interfaces:**
- Consumes: `PauseDefaults` (Task 1).
- Produces:
  - `FountainSettings.pauseDefaults: PauseDefaults` (default `PauseDefaults()`).
  - `internal fun readPauseDefaults(pauseSeconds: Int?, windowMinutes: Int?, grows: Boolean?, capSeconds: Int?, legacyBreathing: Boolean?): PauseDefaults`
  - Setters `setPauseSeconds(Int)`, `setPauseWindowMinutes(Int)`, `setPauseGrows(Boolean)`, `setPauseCapSeconds(Int)` with keys `pause_seconds`, `pause_window_minutes`, `pause_grows`, `pause_cap_seconds`.
  - Keep `reopenBreathingEnabled`/`reopenWindowSeconds` and their setters for now; Task 5 deletes them once nothing reads them.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun nothingStored_givesDefaults() = assertEquals(PauseDefaults(), readPauseDefaults(null, null, null, null, null))
@Test fun legacyBreathingOn_becomesFiveSecondPause() = assertEquals(PauseDefaults(pauseSeconds = 5, windowMinutes = 1), readPauseDefaults(null, null, null, null, true))
@Test fun legacyBreathingOff_staysOff() = assertEquals(PauseDefaults(), readPauseDefaults(null, null, null, null, false))
@Test fun newKeys_winOverLegacy() = assertEquals(PauseDefaults(0, 5, true, 600), readPauseDefaults(0, 5, true, 600, true))
```

- [ ] **Step 2: Run them to make sure they fail** (`--tests "com.fountain.launcher.data.PauseDefaultsTest"`; expected: unresolved `readPauseDefaults`).

- [ ] **Step 3: Implement.** In `settings`, map `pauseDefaults = readPauseDefaults(p[KEY_PAUSE_SECONDS], p[KEY_PAUSE_WINDOW], p[KEY_PAUSE_GROWS], p[KEY_PAUSE_CAP], p[KEY_REOPEN_BREATHING])`. The legacy key is only read when `pauseSeconds` is null, and then it sets both the pause (5) and the window (1). No migration write is needed, because the first time the user changes a setting the new key is stored.

- [ ] **Step 4: Run the tests until they pass, then checkpoint** (build/test command; do not commit).

---

### Task 3: Database: real last use, the streak, and per-app rules

**Files:**
- Modify: `app/src/main/java/com/fountain/launcher/data/SessionEntity.kt`, `data/FountainDatabase.kt`, `data/GatedAppRepository.kt`, `gate/SessionManager.kt`, `gate/SessionExpiryReceiver.kt` (only if its call needs the new parameter), `accessibility/FountainAccessibilityService.kt:106-121`
- Create: `app/src/main/java/com/fountain/launcher/data/PauseRule.kt`
- Test: `app/src/test/java/com/fountain/launcher/gate/ReopenHistoryTest.kt`

**Interfaces:**
- Produces:
  - `SessionEntity` gains `val lastUsedEpochMs: Long? = null` and `@ColumnInfo(defaultValue = "0") val reopenStreak: Int = 0`.
  - `SessionDao`: `@Query("UPDATE sessions SET active = 0, lastUsedEpochMs = :lastUsedMs WHERE packageName = :packageName") suspend fun end(packageName: String, lastUsedMs: Long)` (replaces `deactivate`), and `@Query("UPDATE sessions SET reopenStreak = :streak WHERE packageName = :packageName") suspend fun setReopenStreak(packageName: String, streak: Int)`.
  - `@Entity(tableName = "pause_rules") data class PauseRuleEntity(@PrimaryKey val packageName: String, val pauseSeconds: Int?, val grows: Boolean?)` and `PauseRuleDao` with `suspend fun get(packageName: String): PauseRuleEntity?`, `fun observeAll(): Flow<List<PauseRuleEntity>>`, `@Upsert suspend fun upsert(rule: PauseRuleEntity)`, `@Query("DELETE FROM pause_rules WHERE packageName = :packageName") suspend fun delete(packageName: String)`. `FountainDatabase.pauseRuleDao()`.
  - `data class ReopenHistory(val lastUsedMs: Long?, val streak: Int)` and `internal fun reopenHistoryOf(row: SessionEntity?, nowMs: Long): ReopenHistory` in `gate/SessionManager.kt`.
  - `SessionManager.endSession(packageName: String, endedAtMs: Long = System.currentTimeMillis())`, `suspend fun reopenHistory(packageName: String, nowMs: Long): ReopenHistory`, `suspend fun recordReopenStreak(packageName: String, streak: Int)`.

- [ ] **Step 1: Write the failing tests** for `reopenHistoryOf`. A row is built with `SessionEntity(packageName = "p", startEpochMs = 0, durationMs = 0, endEpochMs = end, active = active, lastUsedEpochMs = last, reopenStreak = s)`.

```kotlin
@Test fun noRow_noHistory() = assertEquals(ReopenHistory(null, 0), reopenHistoryOf(null, now))
@Test fun endedRow_usesLastUsed() = assertEquals(ReopenHistory(now - 5_000, 2), reopenHistoryOf(row(end = now + 60_000, active = false, last = now - 5_000, s = 2), now))
@Test fun migratedEarlyLeave_hasNoLastUse() = assertEquals(ReopenHistory(null, 0), reopenHistoryOf(row(end = now + 60_000, active = false, last = null, s = 0), now))
@Test fun migratedExpiredRow_usesEndTime() = assertEquals(ReopenHistory(now - 9_000, 0), reopenHistoryOf(row(end = now - 9_000, active = false, last = null, s = 0), now))
@Test fun staleActiveRow_usesEndTime() = assertEquals(ReopenHistory(now - 1_000, 1), reopenHistoryOf(row(end = now - 1_000, active = true, last = null, s = 1), now))
```

- [ ] **Step 2: Run them to make sure they fail** (`--tests "com.fountain.launcher.gate.ReopenHistoryTest"`).

- [ ] **Step 3: Implement the entities, DAOs and `reopenHistoryOf`.** The rule is `lastUsedMs = row.lastUsedEpochMs ?: row.endEpochMs.takeIf { it <= nowMs }`, and `streak = row.reopenStreak`.

- [ ] **Step 4: Add `MIGRATION_4_5`, bump `version = 5`, add `PauseRuleEntity` to `entities`.**

```sql
ALTER TABLE sessions ADD COLUMN lastUsedEpochMs INTEGER
ALTER TABLE sessions ADD COLUMN reopenStreak INTEGER NOT NULL DEFAULT 0
CREATE TABLE IF NOT EXISTS `pause_rules` (`packageName` TEXT NOT NULL, `pauseSeconds` INTEGER, `grows` INTEGER, PRIMARY KEY(`packageName`))
```

Append it to `MIGRATIONS` with a one-line comment in the style of `MIGRATION_3_4`.

- [ ] **Step 5: Update `SessionManager`.**
  - `startSession` reads the existing row and carries over its `reopenStreak` and `lastUsedEpochMs` into the upserted row.
  - `endSession` calls `dao.end(packageName, minOf(endedAtMs, row.endEpochMs))`. `reconcile` keeps its call unchanged.
  - Delete `kickedWithin` once Task 4 no longer calls it. If keeping it until then is simpler, leave it in place and delete it in Task 4.
  - In the accessibility service, record `val leftAt = System.currentTimeMillis()` when the leave job is scheduled, and call `endSession(left, leftAt)`.
  - In `GatedAppRepository.setGated(..., gated = false)`, also call `pauseRuleDao().delete(packageName)`.

- [ ] **Step 6: Verify the migration matches Room's schema.** After `assembleDebug`, open `app/build/generated/ksp/debug/java/com/fountain/launcher/data/FountainDatabase_Impl.java` and compare `createAllTables`:
  - The `pause_rules` statement must equal the one in Step 4 character for character.
  - The `sessions` statement must declare `lastUsedEpochMs` INTEGER (nullable) and `reopenStreak` INTEGER NOT NULL DEFAULT 0.

  Expected: identical. If they differ, change the migration SQL to match.

- [ ] **Step 7: Run the tests until they pass, then checkpoint** (do not commit).

---

### Task 4: Gate flow uses the new pause

**Files:**
- Modify: `app/src/main/java/com/fountain/launcher/gate/GateActivity.kt:53-70,113-116`, `gate/GateScreen.kt:33-37,67-80`, `gate/SessionManager.kt` (delete `kickedWithin`)

**Interfaces:**
- Consumes: `decideReopenPause`, `formatCountdown` (Task 1); `FountainSettings.pauseDefaults` (Task 2); `reopenHistory`, `recordReopenStreak`, `pauseRuleDao().get` (Task 3).
- Produces: `GateUi.Breathing(val remaining: Int, val reopenCount: Int?)`

- [ ] **Step 1: Rewrite `decideFlow`.**
  1. If there's an active session, behave as today.
  2. Otherwise read `history = manager.reopenHistory(pkg, now)`, `rule = pauseRuleDao().get(pkg)` and the `settings.pauseDefaults`, then call `decideReopenPause(history.lastUsedMs, history.streak, rule?.pauseSeconds, rule?.grows, defaults, now)`.
  3. If `result.streak != history.streak`, call `recordReopenStreak`.
  4. Count `result.seconds` down to 1, emitting `GateUi.Breathing(s, reopenCount = result.streak.takeIf { result.grown })` once a second.
  5. Then show `Presets`.

  Remove `HOLD_SECONDS`.

- [ ] **Step 2: Make Back go home from every gate state.** Use `onBackPressedDispatcher.addCallback(this) { goHomeAndFinish() }` in `onCreate`.

- [ ] **Step 3: Update the Breathing UI.** Use `"$appLabel opens in ${formatCountdown(state.remaining)}…"`. When `reopenCount != null`, add a third line in the same style: `"Reopened $reopenCount times this hour"`.

- [ ] **Step 4: Checkpoint.** Build/test command passes. On a device with pause 5 s, window 1 min and growth on:
  - Open a timed app, choose 1 min, leave it, and reopen within a minute. Expected: a 5 s pause.
  - Back out and reopen. Expected: a 10 s pause with "Reopened 2 times this hour".
  - Press Back during a pause. Expected: home.

  Do not commit.

---

### Task 5: Behavior settings for the defaults

**Files:**
- Create: `app/src/main/java/com/fountain/launcher/settings/SettingsRows.kt` (move `ToggleRow` and `ChoiceRow` here as `internal`)
- Modify: `settings/PreferencesScreen.kt`, `settings/PreferencesViewModel.kt`, `settings/SettingsHubScreen.kt:59`, `data/SettingsRepository.kt` (delete the legacy fields and setters, but keep the legacy key constant for `readPauseDefaults`)

**Interfaces:**
- Consumes: Task 1 choice lists and `pauseLabel`; Task 2 setters.
- Produces: `internal fun ChoiceRow(title: String, choices: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit, subtitle: String? = null)`. The chips use `FlowRow` with 8 dp spacing, so that nine chips wrap instead of overflowing. Also `internal fun ToggleRow(...)` (unchanged signature).

- [ ] **Step 1: Replace the breathing rows** with these, in order:
  - `ChoiceRow("Pause before reopening", subtitle = "When you reopen a timed app soon after using it, wait this long first.")` over `PAUSE_CHOICES_SECONDS`.
  - When the pause is above 0: `ChoiceRow("Counts as a reopen within")` over the window choices, labelled "1 min", "5 min" and "15 min".
  - When the pause is above 0: `ToggleRow("Grow with each reopen", "Each reopen within an hour doubles the pause. An hour away resets it.")`.
  - When growth is on: `ChoiceRow("Longest pause")` over `CAP_CHOICES_SECONDS`.

  Add matching `PreferencesViewModel` setters, and delete `setReopenBreathing` and `setReopenWindow`.

- [ ] **Step 2: Change the hub subtitle** to `"Reopen pause, notification reading."`.

- [ ] **Step 3: Checkpoint.** Build/test passes, and `grep -rn "reopenBreathing\|reopenWindow" app/src/main/java` returns only `KEY_REOPEN_BREATHING`. Do not commit.

---

### Task 6: Per-app pause settings

**Files:**
- Modify: `app/src/main/java/com/fountain/launcher/settings/GatedAppsViewModel.kt`, `settings/GatedAppsScreen.kt:178-210`

**Interfaces:**
- Consumes: `PauseRuleDao` (Task 3); `ChoiceRow` (Task 5); `pauseLabel`, `ruleSummary` and `PAUSE_CHOICES_SECONDS` (Task 1); `FountainSettings.pauseDefaults` (Task 2), for the "Default (…)" label.
- Produces:
  - `GatedAppsUiState.rules: Map<String, PauseRuleEntity>`
  - `GatedAppsUiState.defaults: PauseDefaults`
  - `fun onSetPause(packageName: String, seconds: Int?)` and `fun onSetGrows(packageName: String, grows: Boolean?)`. Each merges with the existing rule, and deletes the row when both fields end up null.

- [ ] **Step 1: Feed `pauseRuleDao().observeAll()` and the settings into `uiState`,** and add the two functions.

- [ ] **Step 2: Change `GatedRow`.**
  - Tapping a **timed** app's row opens the pause sheet. The switch still turns timing off.
  - Tapping an untimed row still turns timing on, as today.
  - When `ruleSummary(...)` is not null, show it under the label in `labelSmall` / `Mono3`.

- [ ] **Step 3: Add the pause sheet.** It's a `ModalBottomSheet` titled with the app's label, holding two `ChoiceRow`s.
  - **Pause:** `-1` is "Default (${pauseLabel(defaults.pauseSeconds)})", followed by `PAUSE_CHOICES_SECONDS`.
  - **Grow with each reopen:** `-1` is "Default (On|Off)", `1` is "On" and `0` is "Off".
  - Map `-1` to `null` when saving.

- [ ] **Step 4: Checkpoint.** Build/test passes. On a device: give one timed app "30 s, grows". Expected: its row reads "30 s pause, grows" and its reopens pause 30 s while other apps use the default. Turn its timing off and on again. Expected: the summary is gone, because the rule was deleted. Do not commit.

---

### Task 7: Docs

**Files:**
- Modify: `docs/privacy.md` and `app/src/main/assets/legal/privacy-policy.md` (keep them identical; `PrivacyPolicyMirrorTest` checks this), `README.md` (only if it describes the breathing screen)

- [ ] **Step 1: Update both privacy copies.** In the stored-data table, change the "Session history" row's purpose to "Powers the time-gate mechanic and the reopen pause". Add a row: `| Reopen pause settings, per app | Decide how long to pause before an app reopens |`. Change "last updated" to 11 December 2026 if it isn't already.

- [ ] **Step 2: Checkpoint.** Build/test passes, with `PrivacyPolicyMirrorTest` green. Report to the owner. Do not commit.
