# Building earthflax

## Requirements

- **JDK 21 or newer** (the build targets the Java 21 API and is known-good on
  Temurin JDK 25). Set `JAVA_HOME` to your JDK.
- **Gradle**: use the wrapper (`./gradlew` on Unix, `gradlew.bat` on
  Windows) — no separate Gradle install needed.
- **OS**: Windows, Linux, macOS (Linux/Windows tested).
- LWJGL natives are pulled from Maven Central automatically; no manual
  native setup.

The `engine` module requires a working OpenGL context at runtime (the game,
Studio playtest, and engine tests open a window). The CLI, server, and
all headless tools do not need a display.

## Build

From the repository root:

```bash
# compile all modules + run all tests
./gradlew build

# compile only (faster)
./gradlew classes

# run just the test suite
./gradlew test
```

Windows PowerShell:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot'
.\gradlew.bat build --console=plain
```

### Per-module

Each module (`common`, `networking`, `server`, `engine`, `game`, `studio`,
`cli`) builds and tests independently:

```bash
./gradlew :common:test
./gradlew :game:test
```

Currently there are tests in `common` (36), `networking` (6), `server` (9),
`engine` (3, including a GL smoke render test), and `game` (10, including
local and networked client-server smoke tests). `studio` and `cli` have no
tests yet — they are exercised by the smoke script below instead.

## Install a launchable distribution

The `cli` module bundles every launchable module's jar into one folder:

```bash
./gradlew :cli:installDist
```

Result (25 jars in `lib/`, starter scripts in `bin/`):

```
cli/build/install/earthflax/
  bin/earthflax, earthflax.bat
  lib/*.jar   (cli, common, networking, server, engine, game, studio,
              gson, joml, lwjgl natives, ...)
```

Run the home menu with the starter script, or with plain `java`:

```bash
java -cp "cli/build/install/earthflax/lib/*" com.earthflax.cli.EarthflaxCli
```

Every main class listed in the README works the same way against that
`lib/*` classpath.

## Running without the data directory in the way

Pass a custom data directory to keep runs isolated (what the smoke tests
do):

```bash
java -Dearthflax.dataDir=/tmp/ef-test -cp "cli/build/install/earthflax/lib/*" \
     com.earthflax.cli.EarthflaxCli
```

## Smoke test (non-interactive)

`tools/smoke-cli.ps1` pipes scripted input into each of the 10 CLI entry
points against a throwaway data directory and checks the expected output.
Run it after `:cli:installDist`:

```bash
powershell -NoProfile -ExecutionPolicy Bypass -File tools/smoke-cli.ps1
```

It exercises the home menu, help, settings, bookmarks, recents, player
profile (first-run identity creation), server hoster (create servers on
auto-assigned ports), Studio (new project, place brick, save, quit), and
both browsers.

## Troubleshooting

- **"no main manifest attribute"** — you launched a jar without a
  `Main-Class`. Always use `-cp "…/lib/*" <MainClass>` as shown above.
- **GL context errors on a headless CI** — the `engine` GL smoke test and
  `GameMain` need a display; run headless tests only
  (`./gradlew :common:test :server:test :networking:test`).
- **Port collisions** — the server hoster picks the first free port from
  27015 upward; if you run many local servers, watch the hoster output for
  the assigned port.
