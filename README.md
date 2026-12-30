# Bedtime Ban

Bedtime Ban is a server-side Minecraft mod that lets each player set a one-time bedtime in their own timezone. Before the deadline, the server sends reminder messages. When the deadline arrives, the player is temporarily banned for their configured duration. Ban durations are whole hours from 4 through 12 and default to 8 hours.

Note this mod **only works on a server**; it is not for single player. And you only need to install it to the server, clients do not need to install it.

The currently supported targets are:

- Minecraft `26.1.2`, Loader `NeoForge 26.1.2.130`, Java `25`
- Minecraft `1.21.1`, Loader `NeoForge`, Java `21`
- Minecraft `1.20.1`, Loader `Forge`, Java `17`

Minecraft 26.1.2 pauses an empty dedicated server by default. New bedtimes and reminders are processed when server ticks resume. To keep processing them while the server is empty, set `pause-when-empty-seconds=0` in `server.properties`. Existing bedtime bans still expire for login purposes while paused.

Bedtime Ban cleans up expired temporary bans marked with source `BedtimeBan` on startup and during normal operation. This also covers entries left by older versions. Expiration and `/bedtime cancel` leave administrative bans in place. A manual pardon of an applied bedtime ban lasts for the rest of that bedtime.

## Workspace Layout

```text
bedtimeban/
  core/         Pure Java domain logic and persistence codec
  common/       Shared server logic for the active Minecraft version
    src/minecraft/  Minecraft ban-list integration compiled into each loader
    src/legacy/     GameProfile and login hooks for 1.20.1 and 1.21.1
  forge/        Forge bootstrap, commands, and server integration for 1.20.1
  neoforge/     Shared NeoForge bootstrap and commands, plus the 1.21.1 adapter
  neoforge26/   NeoForge 26.1.2 build and server adapter
  buildSrc/     Shared Gradle conventions
  versionProperties/
```

The build selects one configured target at a time with `-PmcVer=...`. Use `gradlew26` with JDK 25 for `26.1.2`, and `gradlew` with the target's JDK for `1.21.1` and `1.20.1`.

## Build

From the repository root:

```bash
./gradlew26 -PmcVer=26.1.2 test build
./gradlew -PmcVer=1.21.1 test
./gradlew -PmcVer=1.21.1 build
./gradlew -PmcVer=1.20.1 test
./gradlew -PmcVer=1.20.1 build
```

Run a development server:

```bash
./gradlew26 -PmcVer=26.1.2 :neoforge26:runServer
./gradlew -PmcVer=1.21.1 :neoforge:runServer
./gradlew -PmcVer=1.20.1 :forge:runServer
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
- `26.1.2` NeoForge builds on Java `25`

Each CI run uploads temporary workflow artifacts containing the built loader jar for each target. These are useful for validation, but they are not the permanent public download location.

Tagged releases publish permanent GitHub Release assets. To cut a release:

```bash
git tag v2.0.0
git push origin v2.0.0
```

That tag builds all supported targets and publishes:

- `bedtimeban-v2.0.0-mc1.20.1-forge.jar`
- `bedtimeban-v2.0.0-mc1.21.1-neoforge.jar`
- `bedtimeban-v2.0.0-mc26.1.2-neoforge.jar`

Release builds inject the version with `-PreleaseVersion=...`, so development stays on `2.0.0-SNAPSHOT` while release jars and embedded mod metadata use the tagged version.

## Project-Local Test Servers

Disposable Forge and NeoForge test servers are declared in `test-servers/compose.yaml`. Every Minecraft service is assigned a Compose profile, so a bare Compose `up` starts no server. All targets use port `25565` and are intended to run one at a time.

The server data lives in disposable named volumes. Built or downloaded Bedtime Ban jars are staged under the ignored `test-servers/mods/` directories and synchronized into the selected server at startup. Worlds, loader libraries, logs, player caches, bans, and other runtime data are not stored in Git.

From the `dev` distrobox, install the Podman Compose provider once:

```bash
sudo dnf install podman-compose
```

The lifecycle scripts invoke `podman-compose` directly inside the distrobox, where it uses Distrobox's host-Podman forwarding command. They also support a native `podman compose` provider or Docker Compose on other systems.

Check the local setup without starting a server:

```bash
./scripts/test-server.sh doctor
```

Manage a server explicitly:

```bash
./scripts/test-server.sh up 1.21.1
./scripts/test-server.sh status 1.21.1
./scripts/test-server.sh logs 1.21.1
./scripts/test-server.sh down 1.21.1
```

Delete one target's disposable server data and rebuild it from scratch:

```bash
./scripts/test-server.sh clean 1.21.1
```

The interactive test scripts build the mod, stage it, provision the selected server, and guide the remaining client-visible checks:

```bash
./scripts/test-bedtimeban-1.20.1.sh
./scripts/test-bedtimeban-1.21.1.sh
./scripts/test-bedtimeban-26.1.2.sh
```

Run the three wrappers separately before release. Stop each server before starting the next because they share a port.

They default to player `Ricket` and timezone `America/Chicago`. Override those with `BEDTIMEBAN_TEST_PLAYER` and `BEDTIMEBAN_TEST_ZONE`. Set `BEDTIMEBAN_CONTAINER_ENGINE=podman` or `docker` to bypass automatic engine selection.

## Install CI Artifacts Into Local Test Servers

The repository includes a helper for pulling built jars from GitHub and staging them for the project-local test servers.

Prerequisite:

```bash
gh auth login
```

Stage the available jars from the latest successful CI run for a pull request:

```bash
./scripts/install-bedtimeban.sh pr 3
```

Install only one target from a pull request:

```bash
./scripts/install-bedtimeban.sh pr 3 --target 1.21.1
```

Stage the available jars from a tagged GitHub Release:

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
- Release installs use `gh` to download the release jar assets directly. With no explicit target, the installer skips missing assets so older releases can still be staged.
- Before staging, the script removes existing `bedtimeban*.jar` files from the target's ignored mod directory so only the newly installed jar remains. Restart the selected test server to synchronize it.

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
