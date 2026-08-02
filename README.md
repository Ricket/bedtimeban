# Bedtime Ban

Bedtime Ban is a server-side Minecraft mod that lets each player set a one-time bedtime in their own timezone. Before the deadline, the server sends reminder messages. When the deadline arrives, the player is temporarily banned for their configured duration. Ban durations are whole hours from 4 through 12 and default to 8 hours.

Note this mod **only works on a server**; it is not for single player. And you only need to install it to the server, clients do not need to install it.

The currently supported targets are:

- Minecraft `1.21.1`, Loader `NeoForge`, Java `21`
- Minecraft `1.20.1`, Loader `Forge`, Java `17`

## Workspace Layout

```text
bedtimeban/
  core/         Pure Java domain logic and persistence codec
  common/       Shared server logic for the active Minecraft version
  forge/        Forge bootstrap, commands, and server integration for 1.20.1
  neoforge/     NeoForge bootstrap, commands, and server integration
  buildSrc/     Shared Gradle conventions
  versionProperties/
```

The build selects one configured target at a time with `-PmcVer=...`. The current configured targets are `1.21.1` and `1.20.1`.

## Build

From the repository root:

```bash
./gradlew -PmcVer=1.21.1 test
./gradlew -PmcVer=1.21.1 build
./gradlew -PmcVer=1.20.1 test
./gradlew -PmcVer=1.20.1 build
```

Run a development server:

```bash
./gradlew -PmcVer=1.21.1 :neoforge:runServer
./gradlew -PmcVer=1.20.1 :forge:runServer
```

The repository also has interactive end-to-end test wrappers for both supported versions. Run both before release, stopping the first local server before starting the second because they publish the same port:

```bash
./scripts/test-bedtimeban-1.20.1.sh
./scripts/test-bedtimeban-1.21.1.sh
```

## Formatting

Java formatting is enforced with Spotless and google-java-format. Run the formatter with JDK 21, regardless of the Minecraft target:

```bash
./gradlew spotlessApply
```

Check formatting without changing files:

```bash
./gradlew spotlessCheck
```

These Gradle tasks are the source of truth for formatting, regardless of IDE settings.

A normal local `build` or `test` does not run Spotless. Run `spotlessCheck` explicitly before pushing; CI enforces it in a separate JDK 21 formatting job so the Java 17 Forge build remains compatible.

## CI And Releases

GitHub Actions validates all supported targets on every pull request to `master` and every push to `master`.

- `1.20.1` Forge builds on Java `17`
- `1.21.1` NeoForge builds on Java `21`

Each CI run uploads temporary workflow artifacts containing the built loader jar for each target. These are useful for validation, but they are not the permanent public download location.

Tagged releases publish permanent GitHub Release assets. To cut a release:

```bash
git tag v2.0.0
git push origin v2.0.0
```

That tag builds both targets and publishes:

- `bedtimeban-v2.0.0-mc1.20.1-forge.jar`
- `bedtimeban-v2.0.0-mc1.21.1-neoforge.jar`

Release builds inject the version with `-PreleaseVersion=...`, so development stays on `2.0.0-SNAPSHOT` while release jars and embedded mod metadata use the tagged version.

## Install Into Local Test Servers

The repository includes a helper for pulling built jars from GitHub and installing them into the local Docker test server directories:

- `../server-1.20.1-forge/data/mods`
- `../server-1.21.1-neoforge/data/mods`

Prerequisite:

```bash
gh auth login
```

Install the latest successful CI artifacts for a pull request into both local test servers:

```bash
./scripts/install-bedtimeban.sh pr 3
```

Install only one target from a pull request:

```bash
./scripts/install-bedtimeban.sh pr 3 --target 1.21.1
```

Install a tagged GitHub Release into both local test servers:

```bash
./scripts/install-bedtimeban.sh release v2.0.0-rc1
```

Install only one target from a release:

```bash
./scripts/install-bedtimeban.sh release v2.0.0-rc1 --target 1.20.1
```

Notes:

- Pull request installs use `gh` to download the CI workflow artifacts. GitHub expands those artifacts into directories, and the script installs the jar found inside each one.
- Pull request installs now try each requested target independently. If one matrix artifact has not been uploaded yet, the script prints a skip message for that target and still installs any target that is already ready.
- When no requested PR artifacts are ready yet, the script exits non-zero after printing the skip messages.
- Release installs use `gh` to download the release jar assets directly.
- Before installing, the script removes existing `bedtimeban*.jar` files from the target `data/mods` directory so only the newly installed jar remains.

## Current Behavior

- `/bedtime`
  Shows the caller's scheduled bedtime reminder, if one exists.
- `/bedtime timezone`
  Shows the caller's saved timezone.
- `/bedtime timezone <tz>`
  Saves the caller's timezone if they do not already have a scheduled bedtime.
- `/bedtime duration`
  Shows the caller's ban duration. Players without an explicit setting use the 8-hour default.
- `/bedtime duration <hours>`
  Saves the caller's ban duration as a whole number from 4 through 12. This does not require a timezone and updates the end of a pending bedtime ban.
- `/bedtime set <time>`
  Schedules a one-time bedtime using `11pm`, `11:30 pm`, `23:30`, or `23.30`. If a bedtime is already set, the player may only update it to an earlier future time.
- `/bedtime duration <player> <hours>`
  Server-console/RCON-only duration update for a known or online player. If the player's ban is already active, the setting applies to future bedtimes without changing the active ban's expiry.
- `/bedtime cancel <playername-or-uuid>`
  Server-console/RCON-only cancel for a player's scheduled bedtime or active bedtime ban. This command is not available to in-game players, including operators.

State is persisted in a JSON file under the server's `serverconfig` directory as `bedtimeban-state.json`.

## Warning Sound Configuration

Warning sounds are configured per world in `serverconfig/bedtimeban-server.toml`. The server sends vanilla sound events, so players do not need a client-side mod or resource pack.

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

Set a `sound` value to the empty string `""` to disable sound for that warning. Malformed or unavailable sound IDs are logged and skipped without affecting the warning message. Successfully reloaded config values apply to subsequent warnings.

## Notes

- This mod is intended to be server-side only.
- The current implementation follows the behavior described in [`PRODUCT_SPEC.md`](./PRODUCT_SPEC.md).

# Localization

Server-side localization files live in `common/src/main/resources/assets/bedtimeban/lang/`.
Add a new locale by copying `en_us.json` to `<locale>.json` and translating the values.
The server renders strings from these files using each player's reported Minecraft locale, with `en_us` as the fallback.
