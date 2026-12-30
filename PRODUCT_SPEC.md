# Bedtime Ban Product Specification

## Overview

Bedtime Ban is a server-side-only Minecraft server add-on that helps players stop playing at a self-declared bedtime. Each player sets a timezone once, chooses a ban duration if they do not want the default, then declares a bedtime for the current play session. The server warns the player shortly before that time and, when the time arrives, temporarily bans the player for the configured duration.

The product is intentionally session-based rather than recurring. A player must opt in each time by scheduling a bedtime for that play session. The system is meant to enforce a player-declared commitment, not a permanent server-curated sleep schedule.

This product is meant for multiplayer server environments. It does not provide meaningful value in single-player or local-only use.

## Product Goals

- Let each player define bedtime in their own local timezone.
- Enforce the bedtime on the server without requiring any client-side installation.
- Keep the workflow simple: set timezone once, then set bedtime when starting a play session.
- Let each player choose a whole-hour ban duration from 4 through 12, defaulting to 8.
- Make bedtime enforcement predictable through reminder messages before the ban begins.

## Server-Only Behavior

- The add-on runs entirely on the server.
- Players do not need a client-side mod or plugin component.
- All command handling, scheduling, warning delivery, ban creation, unban handling, and persistence occur on the server.
- The product should not rely on any client-reported timezone data. Timezone is set manually by the player through a command and then stored by the server.

## Core Data Model

The product persists three product-level per-player record types.

### Player Timezone Record

Fields:

- `playerUuid`: unique player identifier
- `zoneId`: canonical timezone identifier supported by the server runtime

Behavior:

- At most one timezone record exists per player UUID.
- A timezone persists until the player changes it.
- A timezone can only be changed when the player does not currently have a scheduled bedtime/ban record.

### Scheduled Bedtime/Ban Record

Fields:

- `playerUuid`: unique player identifier
- `start`: absolute instant when the ban should begin; later cleared after successful ban application
- `end`: absolute instant when the ban should end
- `reason`: human-readable reason string; default value is `Bedtime`
- `warningsSent`: integer counter tracking how many reminder thresholds have already been consumed

Behavior:

- At most one scheduled record exists per player UUID.
- A scheduled record is created when a player successfully runs the bedtime scheduling command.
- The end is calculated from the player's effective ban duration when the bedtime is scheduled.
- After the bedtime ban is successfully applied, the record remains but its `start` field is cleared so enforcement is not applied twice.
- After the ban end time passes, the player is unbanned and the scheduled record is removed.

### Player Ban Duration Record

Fields:

- `playerUuid`: unique player identifier
- `hours`: whole-number duration from 4 through 12, inclusive

Behavior:

- At most one explicit duration record exists per player UUID.
- A player without a duration record has an effective duration of 8 hours.
- Reading the default does not need to create a persisted record.
- Duration is independent of timezone and may be configured before a timezone exists.
- Changing duration while a bedtime is pending updates that scheduled record's end to `start + hours`.
- Changing duration through console/RCON while a bedtime ban is active stores the preference for future bedtimes but does not change the active record or ban-list expiry.

## Command Surface

All product functionality is exposed through the root slash command `/bedtime`.

### `/bedtime`

Purpose:

- Display the player’s currently scheduled bedtime reminder, if one exists.

Who can run it:

- Any player.

Success behavior:

- If the player has a scheduled bedtime and a stored timezone, the server sends:
  - `Reminder that your bedtime is: <formatted local time>`
- The formatted local time uses the player’s stored timezone and includes an am/pm time plus timezone abbreviation, such as `11:30PM CDT` or equivalent runtime-generated formatting.

Failure / empty-state behavior:

- If the player has no scheduled bedtime, the server sends:
  - `You haven't set a bedtime yet.`

Notes:

- This command is player-centric. It is not defined as a general admin inspection command.

### `/bedtime timezone`

Purpose:

- Show the player’s currently stored timezone.

Who can run it:

- Any player.

Success behavior:

- If a timezone exists, the server sends:
  - `Your timezone is: <display name> (<zone id>)`

Failure / empty-state behavior:

- If no timezone exists, the server sends:
  - `You haven't set a timezone yet.`

### `/bedtime timezone <tz>`

Purpose:

- Store or replace the player’s timezone.

Who can run it:

- Any player.

Accepted input:

- Any timezone string accepted by the server runtime’s timezone database.
- Examples:
  - `America/Chicago`
  - `US/Pacific`
  - `EDT`

Preconditions:

- The player must not currently have a scheduled bedtime/ban record.

Success behavior:

- The timezone record is created or replaced for that player UUID.
- The server sends:
  - `Updated your timezone to <display name> (<zone id>).`

Failure behavior:

- If the player already has a scheduled bedtime/ban record:
  - `You already have a ban scheduled! Cannot change timezone.`
- If the timezone string is invalid:
  - `No such timezone. Use a standard timezone ID like "US/Pacific" or "America/Chicago" or "EDT".`

### `/bedtime duration`

Purpose:

- Show the player's effective ban duration.

Who can run it:

- Any player.

Success behavior:

- The server sends:
  - `Your ban duration is <hours> hours.`
- Players without an explicit duration record are shown the 8-hour default.

### `/bedtime duration <hours>`

Purpose:

- Store or replace the player's ban duration.

Who can run it:

- Any player.

Accepted input:

- One integer from `4` through `12`, inclusive.
- Fractions and non-numeric values are not accepted.

Preconditions:

- No timezone is required.
- The command may be used with or without a pending scheduled bedtime.

Success behavior:

- The duration record is created or replaced.
- If a bedtime is pending, its end is recalculated as the existing start plus the new duration.
- The server sends:
  - `Updated your ban duration to <hours> hours.`

Failure behavior:

- Values outside 4 through 12, fractions, and non-integer input are rejected by command parsing and do not change persisted state.

### `/bedtime duration <player> <hours>`

Purpose:

- Set another player's ban duration from the server console or RCON.

Who can run it:

- Only the server console or RCON.

Important behavior:

- The target must already be known to Bedtime Ban through locally persisted metadata or be online.
- The command must not perform a remote profile lookup for a brand-new name.
- If the target has a pending bedtime, its end is recalculated immediately.
- If the target's bedtime ban is active, its expiry remains unchanged and the new duration applies to future bedtimes.

Success behavior:

- The server sends:
  - `Updated <player>'s ban duration to <hours> hours.`

Failure behavior:

- Unknown targets fail without creating a duration record.
- Invalid duration input is rejected by command parsing without changing persisted state.

### `/bedtime set <time>`

Purpose:

- Schedule a one-time bedtime for the current play session.

Who can run it:

- Any player.

Accepted time formats:

- 12-hour and 24-hour time.
- Case-insensitive.
- Leading and trailing whitespace ignored.
- Internal spaces are allowed before the am/pm marker.
- `:` and `.` are both accepted as the hour/minute separator.
- Accepted forms:
  - `11pm`
  - `9am`
  - `11:30pm`
  - `09:05am`
  - `11:30 pm`
  - `11:30 P.M.`
  - `23:30`
  - `23.30`

Formally accepted patterns:

- 12-hour:
  - `h(am|pm)`
  - `hh(am|pm)`
  - `h:mm(am|pm)`
  - `hh:mm(am|pm)`
  - `h.mm(am|pm)`
  - `hh.mm(am|pm)`
  - with optional space before am/pm
  - with optional periods in `a.m.` / `p.m.`
- 24-hour:
  - `H:mm`
  - `HH:mm`
  - `H.mm`
  - `HH.mm`

Preconditions:

- The player must already have a stored timezone.

Success behavior:

- The player’s local bedtime is converted to an absolute scheduled instant using the stored timezone.
- If the player does not already have a scheduled bedtime/ban record, a new one is created.
- If the player already has a scheduled bedtime/ban record and the newly resolved absolute scheduled instant is earlier than the existing scheduled start while still in the future, the existing record is replaced.
- The end time is set to exactly the player's effective duration after the start time.
- The server sends:
  - `Ok, you will be banned at <hh:mma z> for <hours> hours.` when the ban is later that local day.
  - `Ok, you will be banned tomorrow at <hh:mma z> for <hours> hours.` when the ban is on the next local day.
- If the player enters the exact same resolved instant they already have scheduled, the record is left unchanged and the server sends:
  - `Your bedtime is already set to <hh:mma z>. You will be banned for <hours> hours.` when the ban is later that local day.
  - `Your bedtime is already set to tomorrow at <hh:mma z>. You will be banned for <hours> hours.` when the ban is on the next local day.

Failure behavior:

- If the time string is invalid:
  - `The time argument should be a valid bedtime like 11:30pm or 23:30.`
- If the player has not configured a timezone:
  - `You have not configured your timezone yet. Use \`/bedtime timezone\` to set your timezone first.`
- If the player already has a bedtime scheduled and the newly resolved instant is later than or equal to the current one:
  - `You already have a bedtime set. You can only change it to an earlier future time.`
- If the player already has a bedtime/ban record whose ban has already started:
  - `You already have a bedtime set. You can only change it to an earlier future time.`

### `/bedtime set <player> <time>`

Purpose:

- Schedule or update another player's bedtime from the server console or RCON.

Who can run it:

- Only the server console or RCON.

Important behavior:

- The target player must already be known to Bedtime Ban through locally persisted metadata or be online.
- The player's stored timezone is used when resolving the bedtime.
- Unlike the player self-service command, this admin command may move the bedtime later as long as the resolved time is still in the future.

Success behavior:

- The target player's local bedtime is converted to an absolute scheduled instant using the stored timezone.
- A new scheduled record is created or the existing one is replaced, even when the updated bedtime is later than the prior bedtime.
- The target's effective duration is used, and the success or same-time response includes that duration.

Failure behavior:

- If the target is unknown to Bedtime Ban and not currently online, the command fails.
- If the target has not configured a timezone, the command fails.
- If the resolved scheduled instant is not in the future, the command fails.
- If the target's bedtime ban is already active, the command fails.

### `/bedtime timezone <player> <tz>`

Purpose:

- Set another player's timezone from the server console or RCON.

Who can run it:

- Only the server console or RCON.

Important behavior:

- The target player must already be known to Bedtime Ban through locally persisted metadata or be online.
- The command must not perform a remote profile lookup for a brand-new name.

Success behavior:

- The target player's timezone is created or replaced.

Failure behavior:

- If the target is unknown to Bedtime Ban and not currently online, the command fails.
- If the target already has a scheduled bedtime/ban record, the command fails.

### `/bedtime cancel <playername-or-uuid>`

Purpose:

- Cancel another player’s scheduled bedtime/ban and remove any active bedtime ban for that player.

Who can run it:

- Only the server console or RCON.

## Scheduling Rules

### Timezone Handling

- Bedtime is interpreted in the player’s stored timezone, not in server local time.
- The scheduled reminder shown to the player is also formatted in the player’s stored timezone.

### Conversion from Local Bedtime to Absolute Time

When a player enters a bedtime, the server constructs a target local date-time in the stored timezone using the current date in that timezone.

The exact scheduling rule is:

1. Take the current time in the player’s timezone.
2. Round that current time down to the start of the current minute and second bucket used by the implementation:
   - minute, second, and sub-second precision are reset to zero before comparison.
3. Replace the hour and minute with the player-entered bedtime.
4. If the resulting date-time is before that rounded-down current local time, move it forward by one day.
5. Convert the resulting local date-time to an absolute instant.

Important quirk to preserve:

- Because the comparison baseline is rounded down to the top of the current hour in practice, a bedtime earlier than the current minute but still within the current hour can resolve to a time in the immediate past instead of tomorrow.
- Example: if it is 10:45 locally and the player sets `10:30pm`, the scheduled start may already be in the past and can therefore trigger almost immediately on the next enforcement pass.

This quirk is part of the current product behavior and should be preserved if the goal is exact end-user equivalence.

When `/bedtime set` is used to correct an existing future bedtime, the comparison is based on the resolved absolute scheduled instant, not just the clock face time. This allows corrections such as:

- entering `11:30` and getting tomorrow at `11:30`
- then correcting it to `11:30pm` or `23:30`
- resulting in tonight at `23:30`, which is accepted because it is earlier than the currently stored scheduled instant and still in the future

## Warning Schedule

Before the bedtime ban starts, the product can send up to three warning messages, using these thresholds:

1. 15 minutes before bedtime
2. 5 minutes before bedtime
3. 1 minute before bedtime

User-visible warning text:

- `15 minutes until bedtime!`
- `5 minutes until bedtime!`
- `1 minute until bedtime!`

Warning behavior details:

- Warnings are tracked by the `warningsSent` counter on the scheduled record.
- `warningsSent` counts how many leading thresholds have already been consumed or permanently skipped.
- Thresholds larger than the original lead time when the bedtime is scheduled are skipped immediately and must never be sent later.
- On each enforcement pass, the system sends at most one warning.
- When multiple unsent thresholds are already in the past, the system skips the older/larger ones and sends the nearest currently applicable threshold instead.
- A warning is consumed only once.
- If the player is offline when a warning threshold passes, no message is delivered, but the warning still counts as consumed.
- Missed warnings are not replayed when the player logs in later.

### Warning Sounds

When an online player receives a 15-, 5-, or 1-minute warning message, the server also sends that player a vanilla sound event. This uses Minecraft's normal sound packet and does not require a client-side mod or resource pack. The sound is played in the `MASTER` sound category.

Each warning has independently configurable sound, volume, and pitch values in the per-world server config at `serverconfig/bedtimeban-server.toml`:

```toml
[warningSounds.fifteenMinutes]
sound = "minecraft:block.note_block.chime"
volume = 0.7
pitch = 1.189207

[warningSounds.fiveMinutes]
sound = "minecraft:block.note_block.chime"
volume = 0.7
pitch = 1.189207

[warningSounds.oneMinute]
sound = "minecraft:block.note_block.pling"
volume = 1.0
pitch = 1.0
```

Sound behavior details:

- Setting a warning's `sound` to the exactly empty string `""` disables sound for that warning. Whitespace is not treated as empty.
- Sound names must identify events registered in the running Minecraft version. Malformed or unavailable non-empty names are logged and skipped.
- Volume accepts values from `0.0` through the maximum finite Java float value. Pitch accepts vanilla `/playsound` values from `0.0` through `2.0`.
- Successfully reloaded server-config values apply to subsequent warnings without a restart; values are read when each warning fires.
- A player disconnecting immediately before sound playback, an invalid sound, or an unexpected playback failure does not suppress the text warning or prevent the warning threshold from being persisted as consumed.
- Offline and missed warnings do not play sounds, and login reminders remain silent.

## Enforcement Loop

The server runs a periodic enforcement pass approximately once per minute.

Each pass processes every scheduled bedtime/ban record independently.

### Pre-Ban Phase

If `start` exists and the current instant has not yet reached `start`, the enforcement loop checks whether the next warning threshold has passed.

If so:

- If the player is online, the corresponding warning message and configured sound are sent.
- The `warningsSent` counter is advanced and persisted to reflect the warning that was just consumed and any larger thresholds that were skipped.

### Ban Start Phase

If `start` exists and the current instant is after `start`:

- If the player is not already banned, the server creates a temporary ban entry.
- The ban entry uses:
  - created-at time equal to the scheduled start instant
  - source string `BedtimeBan`
  - expiry equal to the scheduled end instant
  - localized ban-list reason (`Bedtime` in English)
- If the player is currently online, the server disconnects them immediately with:
  - `Good night!`
- After successful ban creation, the scheduled record remains but `start` is cleared to prevent reapplying the ban.

If the player has an active ban at that moment:

- No new ban is created.
- The scheduled record remains unchanged by the failed re-ban attempt.

An expired entry must not prevent a later bedtime, even if the player has stayed offline. Manually pardoning an applied ban does not cause the mod to reapply it.

### Ban End Phase

When the end is reached, the next enforcement pass removes the scheduled record, including a schedule whose entire window passed while the server was down. An expired schedule never authorizes removing a different ban for the same UUID.

The server cleans up expired temporary entries with source `BedtimeBan` at startup and during operation, even if the player is offline or the schedule is missing. It saves changes to `banned-players.json`. Console cancellation can remove an active ban only when the UUID, source and expiry match an applied bedtime.

## Login-Time Behavior

An expired bedtime ban must not interrupt the first login after expiration, including while an empty server is paused. All other login rules, including administrative bans, the whitelist, IP bans and capacity limits, continue to apply.

When a player logs into the server:

- If they have a scheduled bedtime and a stored timezone, the server sends:
  - `Reminder that your bedtime is: <formatted local time>`
- If they do not have a scheduled bedtime, nothing special happens on login.

This reminder is informational only. It does not resend missed warning thresholds.

## Persistence Requirements

The implementation must persist server-scoped state across restarts.

Required persisted collections:

- `timezones`: a collection of serialized player timezone records
- `banDurations`: a collection of explicit player duration records; this collection may be absent in state written by older versions
- `scheduledBans`: a collection of serialized scheduled bedtime/ban records

Persistence requirements:

- Records are keyed logically by player UUID.
- A later write for the same UUID replaces the older record of that type.
- Persistence must survive server restarts.
- Invalid persisted entries should be ignored rather than crashing the product.
- Persisted records may be stored in any implementation-specific format, but they must preserve the fields described in this document.

Ordering requirements:

- No user-visible behavior depends on storage order.
- Deterministic ordering is acceptable but not required as a product behavior.

## Permissions Model

### Ordinary Players

Ordinary players can:

- check their scheduled bedtime with `/bedtime`
- check their stored timezone with `/bedtime timezone`
- set or update timezone with `/bedtime timezone <tz>` when no bedtime is currently scheduled
- check their effective duration with `/bedtime duration`
- set their duration with `/bedtime duration <hours>` regardless of timezone or pending-bedtime state
- schedule a bedtime with `/bedtime set <time>`
- move an existing bedtime earlier with `/bedtime set <time>` when the newly resolved scheduled instant is earlier than the stored one and still in the future

Ordinary players cannot:

- cancel their own bedtime
- cancel another player’s bedtime
- move a scheduled bedtime later with `/bedtime set <time>`
- edit a bedtime after its scheduled start has already been consumed by enforcement

### Admins / Operators

In-game admins/operators can:

- perform all ordinary player actions available to them as players

Being an admin/operator does not grant access to the console-only command forms. In particular, in-game admins/operators cannot cancel their own or another player's bedtime. Cancellation with `/bedtime cancel <playername-or-uuid>` is available only from the server console or RCON.

The server console and RCON can set a known or online player's duration with `/bedtime duration <player> <hours>`. This does not grant in-game operators access to the targeted form.

## User-Visible Constraints and Quirks

The following behaviors are part of the current product contract and should be preserved for equivalence:

- Timezone is not auto-detected; the player must set it manually.
- Timezone is remembered until changed.
- Ban duration is remembered until changed and defaults to 8 hours when absent.
- Bedtime is one-time only and must be set again for each play session.
- Once a bedtime is scheduled, the player can only move it to an earlier future time.
- Once a bedtime is scheduled, the player cannot change timezone.
- Players cannot cancel a bedtime from in game, including admins/operators; cancellation is available only from the server console or RCON and requires a player name or UUID.
- Warning thresholds are fixed at 15, 5, and 1 minute.
- Warning delivery depends on the player being online at the moment the threshold is processed.
- The enforcement loop is periodic rather than exact-to-the-second.
- A bedtime set earlier than the current minute but within the same local hour can effectively schedule into the immediate past and trigger on the next pass.

## Out of Scope

The current product does not implement any of the following:

- recurring schedules by weekday or calendar rule
- player self-service cancellation, regardless of admin/operator privileges
- post-scheduling bedtime edits that move the bedtime later
- automatic typo correction beyond ordinary `/bedtime set` re-entry
- automatic client-side timezone detection
- client-side UI beyond standard slash command interaction

## Acceptance Criteria for a Compatible Reimplementation

A fresh implementation should be considered compatible only if it preserves the same end-user behavior in these areas:

- server-only deployment model
- per-player stored timezone
- one-time bedtime scheduling workflow
- supported slash commands and argument forms
- player/server-console permission split
- exact warning thresholds
- independently configurable warning sounds with the documented defaults and disable behavior
- configurable 4-through-12-hour ban window with an 8-hour default
- login reminder behavior
- immediate disconnect at ban start with `Good night!`
- automatic unban after the scheduled end time
- persistence of timezone, explicit duration, and scheduled state across restarts
- current quirks, including the same-hour past-minute scheduling behavior

## Validation Scenarios

The following scenarios should all behave as described:

1. A player with no timezone runs `/bedtime` and is told no bedtime is set.
2. A player with no timezone runs `/bedtime timezone` and is told no timezone is set.
3. A player with no timezone runs `/bedtime set 11:30pm` and is told to configure timezone first.
4. A player sets timezone successfully and later retrieves it successfully.
5. A player with timezone set schedules a bedtime successfully and receives the confirmation with a localized local time and timezone, using a separate tomorrow-specific message when applicable.
6. A player who already has a scheduled bedtime can move it earlier by running `/bedtime set <time>` again with an earlier future resolved instant.
7. A player who already has a scheduled bedtime cannot change timezone.
8. A scheduled player who logs in before bedtime receives a reminder of their bedtime.
9. An online player receives warning messages at the 15-minute, 5-minute, and 1-minute thresholds.
10. An offline player misses those warnings and does not receive catch-up messages later.
11. When bedtime arrives, the player is temporarily banned and immediately disconnected if online.
12. After the configured number of hours elapses, the player is automatically unbanned and the scheduled record is removed.
13. An in-game admin/operator cannot cancel their own or another player's bedtime.
14. The server console or RCON can cancel a player's bedtime using `/bedtime cancel <playername>`.
15. The server console or RCON can cancel a player's bedtime using `/bedtime cancel <uuid>`.
16. Console/RCON cancellation of a nonexistent scheduled bedtime returns the appropriate no-schedule response.
17. A bedtime entered earlier than the current minute but within the same local hour can trigger almost immediately instead of rolling to the next day.
18. A player who tries to move an existing bedtime later is rejected.
19. A player who re-enters the same resolved bedtime instant gets an informational no-op response.
20. A player can use 24-hour notation and `.` separators such as `23:30` and `23.30`.
21. A player can use spaced or punctuated am/pm forms such as `11:30 pm` and `11:30 P.M.`.
22. A player with no timezone or duration record sees an 8-hour duration and can set a duration before setting timezone.
23. Duration values 4 and 12 are accepted, while 3, 13, fractions, and non-numeric values are rejected without changing state.
24. Changing duration while a bedtime is pending recalculates its end from the unchanged start.
25. Console/RCON can change a known or online target's duration, while in-game operators cannot use the targeted form.
26. Changing the stored duration during an active ban leaves that ban's expiry unchanged and affects the next bedtime instead.
27. A state file written before duration support loads successfully and gives players the 8-hour default.
28. All duration commands and scheduling confirmations behave equivalently on Forge 1.20.1, NeoForge 1.21.1, and NeoForge 26.1.2.
29. An eligible player can join on the first attempt after a bedtime ban expires, including after a restart or while the server is paused.
30. A new administrative ban survives both cancellation and expiration of the former bedtime.
31. A second one-time bedtime takes effect even if no login cleared the previous expired entry.
