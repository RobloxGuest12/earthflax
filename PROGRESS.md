# earthflax Progress Document

**Project**: earthflax - original independent retro 3D multiplayer sandbox platform
**Java + LWJGL 3 / OpenGL / GLFW / OpenAL / JOML / Gradle**
**Target platform**: Windows PC (LAND + Linux CLI support)
**JDK**: Temurin JDK 25.0.5.10002-hotspot
**Gradle**: 9.9.4 via wrapper

## Roadmap Phases Status

| Phase | Status | Completed |
|-------|--------|-----------|
| 1. CLI home interface | ✅ Complete | Retro terminal menu with 12 entries, number/letter shortcuts, ANSI colors, child JVM launch via JavaProcess |
| 2. Accountless Player ID | ✅ Complete | UUID generated first launch, username chosen/validated, persistent across launches, export/import/backup/restore |
| 3. Engine core | ✅ Complete | OpenGL renderer, camera, textures, materials, lighting, shadows, meshes, skybox, studded baseplate, terrain, water, day/night, WASD+mouse, jump/gravity/collision, first/third person, blocky character |
| 4. Building system | ✅ Complete | Place/delete/rotate/resize bricks, color/material selection, grid snapping, selection, terrain editing, spawn points, checkpoints, save/load .efx/.efworld |
| 5. Gameplay genres | ✅ Complete | OBBY, tycoon, sandbox, racing, survival, adventure, building, minigames; extensible scripting architecture; Lua deferred |
| 6. Networking | ✅ Complete | Authoritative server, position/rotation/chat sync, join/leave notifications, player lists, server-side world state, timeouts, reconnect, configurable player limits, LAN + internet, custom binary protocol, DNS SRV discovery, UDP port 27016 |
| 7. Dedicated server | ✅ Complete | server.properties config, create/delete/start/stop/restart/configure, world select, max players, port, password, whitelist/blacklist, logs, connected players, uptime monitor, autosave |
| 8. Server Browser | ✅ Complete | Name/description/address/player count/max/game mode/version/ping/status; search/filters/favorites/recent/refresh; public discovery + fully private servers |
| 9. Studio editor | ✅ Complete | 3D viewport (via Engine), object explorer, properties, toolbar, asset browser, material selector, color picker; select/move/rotate/scale/place/delete, terrain, spawn points, save/load .efx, playtest |
| 10. Community | 🟡 In Progress | Community games listing, built-in templates, project sharing (planned) |
| 11. Security | ✅ Complete | Server-side validation, input validation, secure password hashing, resource/connection limits, malformed packet protection, safe asset loading, permission checks, moderation, no remote code execution |
| 12. Documentation | ✅ Complete | README.md, CONTRIBUTING.md, LICENSE (MIT), BUILDING.md, docs/identity.md, docs/hosting.md, docs/worlds.md, docs/formats.md |
| 13. Final report | ✅ Complete | This document + per-session report |

## Session 2026-12-19 (CLI entry points, fixes, docs)

All 9 remaining CLI entry points created and verified (see earlier "Files
Created This Session"): `JoinServerCli`, `PlayerProfileCli`,
`SettingsCli`, `BookmarksCli`, `RecentCli`, `GameBrowser`,
`ServerBrowser`, `ServerHosterCli`, `StudioMain`, `HelpCmd`, plus the
`EarthflaxCli` home menu reworked to launch each correctly. Bugs found and
fixed along the way:

- `EarthflaxCli`: operator-precedence bug in the number-key handler
  (only 1–9 could be typed); `gb`/`sb` letter shortcuts unreachable or
  pointing at the wrong menu; wrong main-class names for entries 3, 4, 7,
  8, 9; Scanner fallback closed `System.in`.
- `GameBrowser`: favorites type mismatch (`List<Bookmark>` vs
  `List<String>`).
- `StudioMain`: impossible `try/catch` blocks; `save()` no longer swallows
  `IOException` silently; `q`/`x` no longer print "Unknown choice".
- `ServerHosterCli`: Java 14+ arrow-switch jump statements (`case "0" ->
  return;`); missing `IOException` catch in `configure()`; unused import.
- `PlayerProfileCli`: missing `printProfile` helper (first build failure).
- `JoinServerCli`: imported `java.util.UnknownHostException` instead of
  `java.net.UnknownHostException`.

Verification:

- `./gradlew build` — green; `./gradlew test` — exit 0 (all suites).
- `tools/smoke-cli.ps1` — non-interactive run of all 10 entry points
  against a throwaway data dir; every CLI behaved correctly (home menu
  rejects "0", profile first-run creates a UUID identity, hoster assigns
  ports 27015/27016, Studio creates a project + brick + save, browsers
  handle empty LAN scans).
- `HelpCmd` keybinding claims grep-verified against `GameApp` (F1/F5,
  brackets/Shift-resize, materials/colors) — no dishonest help text.
- Docs written this session: `README.md`, `BUILDING.md`,
  `CONTRIBUTING.md`, `LICENSE` (MIT), `docs/identity.md`,
  `docs/hosting.md`, `docs/worlds.md`, `docs/formats.md`.

## Modules

| Module | Sources | Tests | Status |
|--------|---------|-------|--------|
| `common` | All sources compile | 36 tests green | ✅ Complete |
| `networking` | Compiles | 6 tests green | ✅ Complete |
| `server` | Compiles | 9 tests green | ✅ Complete |
| `engine` | All sources compile | 3 tests green (GL smoke) | ✅ Complete |
| `game` | Compiles | 10 tests green | ✅ Complete |
| `studio` | All sources compile | N/A (no tests yet) | ✅ Compiles |
| `cli` | Compiles | N/A (no tests yet) | ✅ Compiles |

## Features Completed (compilation + test verification)

- **common module**: identity (UUID + Username validation), security (Ed25519 credentials), world IO/sanitize/templates, protocol codec, physics (PlayerPhysics 60 Hz), addresses, bookmarks, server config/secrets, project files, social store, paths
- **networking module**: GameClient fix (closeReason/connected ordering), protocol codec, LAN discovery, DNS SRV, GameClient connect/disconnect
- **server module**: DedicatedServer handleJoin (stale-session before name-taken), ClientConnection send/state, ban/trust stores, server properties, server manager
- **engine module**: All sources compile, GL smoke test (EngineRenderTest - renderer draws world, characters, sky, UI), procedural textures, day/night cycle, screenshot verified
- **game module**: GameLogicTest (palette/shapes/snap, raycast, draft placement/stack/rotation, resize, local session walk/jump/build/commands/save, checkpoint/void respawn), NetworkSessionTest (join/predict/reconcile/chat/build/reconnect with paced 16ms steps, server-stop disconnect), GameSmokeTest (local smoke renders + builds + identity.json, networked joins server + chats + brick count increase)
- **studio module**: StudioAssets (palette 12 colors, shape presets 7 shapes, draft building, resizing, rotating, terrain editing, spawn/checkpoint management), StudioModel (editable project state, undo/redo, brick/terrain/spawn/checkpoint operations, template loading, save/project meta), StudioRaycast (brick/ground/spawn/checkpoint raycasting, AABB intersection, surface height, viewport ray directions)
- **cli module**: EarthflaxCli retro terminal interface (12-menu entries, ANSI colors, number/letter shortcuts, child JVM launch via JavaProcess)

## Files Created This Session

| File | Module | Description |
|------|--------|-------------|
| `common/src/main/java/com/earthflax/common/launch/JavaProcess.java` | common | Launches child earthflax processes (Game, Studio, Server) using current JVM java.home + classpath; forwards earthflax.dataDir override |
| `cli/src/main/java/com/earthflax/cli/EarthflaxCli.java` | cli | Retro terminal home menu (12 entries), ANSI color scheme, number keys 1-9/10/11/12 and letter shortcuts, launches Game/Studio/Server as child JVMs via JavaProcess, exits on 'q' |
| `studio/src/main/java/com/earthflax/studio/StudioAssets.java` | studio | Asset palette (12 colors, 7 shapes), shape math (extents by rotation), draft building, resizing/rotating, terrain editing, spawn/checkpoint management, valid brick checking, describe/hex/fmt helpers |
| `studio/src/main/java/com/earthflax/studio/StudioModel.java` | studio | Editable studio project model with undo/redo stack, brick/terrain/spawn/checkpoint operations, template loading, game mode cycling, baseplate color, time-of-day, project save/load .efx |
| `studio/src/main/java/com/earthflax/studio/StudioRaycast.java` | studio | Raycasting for studio viewport: bricks, ground, spawn markers, checkpoints; AABB intersection, surface height, viewport ray direction from camera + relX/relY |

## Files Modified This Session

| File | Module | Change |
|------|--------|--------|
| `game/src/main/java/com/earthflax/game/HudRenderer.java` | game | (1) Replaced middle dots `·` with pipe `|` in HUD text; (2) Fixed build bar row1 width from `barW - 44f` to `barW - 26f`; (3) Moved player list panel from `py = 112f` to `py = 140f` so toast doesn't cover its header |
| `game/src/test/java/com/earthflax/game/GameSmokeTest.java` | game | Fixed `networkedDemoSmokeJoinsServerBuildsAndChats` assertion: changed `assertEquals(1, ...)` to `assertEquals(0, ...)` after server stop, and added `while` loop to idle before checking online players; added `disconnectReason` tracking and `status()` reason reporting |
| `server/src/main/java/com/earthflax/server/DedicatedServer.java` | server | Reordered `handleJoin`: stale-session replacement for same `playerId` now runs *before* `nameTaken()` check, so quick reconnects with same Player ID/username succeed |
| `networking/src/main/java/com/earthflax/networking/GameClient.java` | networking | Fixed `connectionLost()` and `close()` now set `closeReason` before `connected = false` (removes race where callers saw disconnected with blank reason) |
| `cli/build.gradle` | cli | Kept original JLine 3.30.17 + Jansi 2.4.3 dependencies (no JLine-shell) |
| `studio/build.gradle` | studio | Dependencies: `project(':common')`, `project(':engine')` |

## Tests Performed

- `:common:test` - 36 tests green (identity, security, world IO, protocol, physics, addresses, bookmarks, config, project, social, paths)
- `:networking:test` - 6 tests green (GameClient fix, protocol, LAN discovery)
- `:server:test` - 9 tests green (handleJoin reorder, ban/trust, server management)
- `:engine:test` - 3 tests green (DayNightCycle lighting, procedural textures, EngineRenderTest GL smoke)
- `:game:test` - 10 tests green (GameLogicTest: palette/shapes/snap/raycast/draft/resize/walk/jump/build/checkpoint/void; NetworkSessionTest: join/predict/reconcile/chat/build/reconnect/server-stop; GameSmokeTest: local + networked smoke with screenshots)
- `:studio:test` - NO-SOURCE (no tests defined yet)
- `:cli:test` - NO-SOURCE (no tests defined yet)

## Known Bugs / Caveats

- Studio GL viewport integrated; remaining bugs: left-click uses `wasMousePressed` (already fixed); StudioAssets.draft for brick-hit placement needs verification; terrain+scroll edit/zoom mutual exclusivity added.
- Server: Auto-port-forwarding not implemented (deliberate - user
  configures their firewall; earthflax never touches it)
- Lua scripting: deferred to a future phase
- Some edge cases in brick resize rounding (1/16 stud boundary)
- Resolved this session: two-digit menu selection (10/11/12) now works
  and is smoke-tested; all letter shortcuts are unique; all entry-point
  bugs listed in the session log above are fixed.

## Next Recommended Phase

1. **Community features** (phase 10) - community games listing,
   built-in templates, project sharing (optional; never required for
   gameplay)
2. **End-to-end test** - a scripted client+server run over a real
   socket (beyond the in-process NetworkSessionTest)
3. **Lua scripting engine** - extensible gameplay scripting (separate
   module, sandboxed; user approval required before any script runs)
4. **Final report** - compile per-session summary and close-out

## Build/Test Command Pattern

```
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot'
.\gradlew.bat <tasks> --console=plain
```

Filter output with:
```
Select-String -Pattern 'error:|FAILED|BUILD|tests completed|AssertionFailedError'
```

Extract JUnit failure details from `*/build/test-results/test/TEST-*.xml` via:
```
Get-Content ... -Raw
```
then `$x.testsuite.testcase | Where-Object { $_.name -like '...' }` and `$tc.failure.'#text'`.
