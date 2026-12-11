# Reopen pauses: a growing pause with per-app settings

Date: 11 December 2026
Status: proposed

## Why

Fountain's only friction on reopening a timed app is "Breathing screen on reopen":
off by default, a fixed 5-second hold, and only when the app is reopened 5–20
seconds after Fountain closed it. The owner wants stronger friction for
themselves, but not forced on everyone. So every pause has to be adjustable,
and an app that keeps getting reopened should be able to cost more each time.
The owner picked a mix of two options: a pause that can grow (B) and settings
per app (C).

## Goals

- A default pause for every timed app: how long it is, and how soon after
  last using the app a reopen counts.
- An optional growing pause: each reopen within the hour doubles the pause, up
  to a cap, and the count resets after an hour away from the app.
- Any timed app can use the defaults or have its own pause length and growth
  setting.
- Existing users keep what they had: their current setting carries over.

## Non-goals

- Typing a reason before opening (skipped: it would need a model to judge it).
- Per-app reopen windows or per-app caps. Pause length and growth are the
  per-app knobs; the window and cap stay global.
- Usage statistics or history screens.
- Renaming "Gated apps" in settings.

## Anti-goals (a failure even if it works)

- A pause on the first open after a real break. Pauses only apply to reopens
  inside the window.
- Trapping the user: Back always leaves the pause and goes home.
- Friction for people who never asked for it. Everything stays off by default.
- Losing anyone's timed apps or sessions in the database upgrade.

## Approaches considered

| | What it is | Trade-off |
|---|---|---|
| A | Fixed pause, user picks length and window | Simple, but repeat reopens cost the same every time |
| B | A, plus a pause that doubles with each reopen | Targets the "one more look" loop; needs a reopen count |
| C | Separate settings per app | Most flexible; crowded settings if everything is per-app |
| **B + C (chosen)** | B's global settings, with pause length and growth per app | Gets B's escalation and C's per-app control without making every setting per-app |

## How it behaves

**Defaults** (Settings → Behavior, replacing "Breathing screen on reopen"):

- *Pause before reopening*: Off, 5 s, 15 s, 30 s, 1 min, 3 min, 5 min, 10 min.
  Default **Off**.
- *Counts as a reopen if within*: 1 min, 5 min, 15 min of last using the app.
  Default **1 min**. Shown only when the pause is on.
- *Grow with each reopen*: on/off. Default **off**. Shown only when the pause
  is on.
- *Longest pause*: 2 min, 5 min, 10 min, 20 min. Default **5 min**. Shown only when
  growth is on.

**Per app**: in Settings → Gated apps, tapping a timed app's name (not its
switch) opens a sheet with *Pause* (Use default, or any of the default pause choices)
and *Grow with each reopen* (Use default, On, Off). The row shows a short
summary when the app overrides the default, such as "30 s pause, grows".

**The pause itself**, when a timed app is opened with no session running:

1. "Last used" is when the app's previous session actually ended: when its
   time ran out, or when the user left it.
2. If the effective pause is Off, or last use was longer ago than the window,
   there's no pause. Go straight to the 1/5/10-minute choice.
3. Otherwise this is a reopen. The streak is the number of reopens since the
   last break of an hour or more.
4. Pause = base × 2^streak if growth is on, capped at the longest pause (or at
   the base itself, if the base is already longer than the cap), else
   base.
5. The existing "Take a breath." countdown shows the pause. When growth has
   raised it, a second line says so, such as "Reopened 3 times this hour".
6. Back leaves the pause and goes home. When the countdown ends, the time
   choices appear as they do today.

The streak resets when more than an hour has passed since last use.

## Data

- `sessions` gains `lastUsedEpochMs` (when the session really ended) and
  `reopenStreak` (count since the last hour-long break). Ending a session sets
  `lastUsedEpochMs = min(now, endEpochMs)`. Today the row keeps only the
  planned end time, so leaving early looks like the session is still running.
- New table `pause_rules(packageName PK, pauseSeconds INTEGER NULL,
  grows INTEGER NULL)`. Null means "use default". Deleting a timed app deletes
  its rule.
- Room migration 4 → 5 adds both, following the existing `MIGRATION_3_4`
  pattern and checked against Room's generated schema. No destructive
  fallback is relied on.
- DataStore: new keys for the defaults. On first read after the update, if the
  old `reopen_breathing_enabled` was on, the default pause becomes 5 s with a
  1-minute window. That's the closest match to the old 5–20 s window.

## Constraints

- No internet, no new permissions. Everything stays on the device.
- The accessibility service's 3-second cooldown after Fountain closes an app
  stays. It bounces instant reopens home before the pause can apply.
- Reopening within 30 seconds of leaving still resumes the same session with
  no prompt (`LEAVE_GRACE_MS`). That isn't a reopen.

## Calls made in writing this (the owner can overrule them)

- The defaults: pause Off, window 1 min, growth off, longest pause 5 min.
- The pause choices run from 5 s to 10 min, roughly doubling or tripling each step;
  5 s is kept so the old breathing screen carries over exactly.
- A reopen counts toward the streak when the pause *starts*, so backing out
  of a pause and reopening still makes the next pause longer.
- The streak is tracked even when the effective pause is Off, so turning a
  pause on mid-hour applies straight away.
- The window and the longest pause stay global; only pause length and growth
  are per app.

## Left to the builder

- Layout of the per-app sheet and the Behavior settings rows, matching the
  existing `ChoiceRow` style.
- Exact wording of the growth line on the pause screen.
- Whether the pause decision lives in `SessionManager` or a small new class.
  It should be a pure function so it can be unit-tested: (last used, streak,
  rule, defaults, now) → pause seconds and new streak.
- Unit tests for that function, and a migration test or schema check for 4 → 5.
