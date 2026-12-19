# earthflax

An original, independent retro 3D multiplayer sandbox gaming platform inspired by
classic mid-2000s sandbox games. Built from scratch in Java with LWJGL 3
(OpenGL, GLFW, OpenAL, JOML) and Gradle. There is no Roblox branding or
proprietary content anywhere — this is a clean-room project.

- **Client**: retro 3D sandbox game (build bricks, play games, chat, explore).
- **Studio**: console world editor with undo/redo, templates, playtest.
- **Dedicated server**: authoritative multiplayer server you host yourself.
- **No account required**: your identity is a local UUID + username ("Player
  ID"), stored in `identity.json` — no email, password, or registration.

## Modules

| Module    | What it is |
|-----------|------------|
| `common`  | Core: identity, world files, protocol codec, physics, server config, settings, bookmarks |
| `networking` | Client networking: game client, LAN discovery, DNS/SRV resolution |
| `server`  | Dedicated server + server hoster (create/start/stop/configure local servers) |
| `engine`  | OpenGL renderer, camera, character, lighting, day/night, procedural textures |
| `game`    | The playable client: game loop, HUD, building, genres, playtest |
| `studio`  | Studio editor model (projects, undo/redo, raycasting, asset presets) |
| `cli`     | Retro terminal home menu + all command-line entry points |

## Building and running

See [BUILDING.md](BUILDING.md) for toolchain requirements. In short:

```bash
# from the repo root
./gradlew :cli:installDist          # builds everything into a launchable folder
./gradlew build test                # compile + run the full test suite
```

Then start the home menu from the installed distribution:

```bash
# Windows
cli\build\install\earthflax\bin\earthflax
# Linux / macOS
./cli/build/install/earthflax/bin/earthflax
```

Or directly with `java` (all main classes are in the install folder's
`lib/` jars):

```bash
java -cp "cli/build/install/earthflax/lib/*" com.earthflax.cli.EarthflaxCli
```

## The home menu

The CLI starts in an interactive retro terminal launcher:

```
 1  Play               (p / play)        game client with the default world
 2  Game Browser       (gb / gamebrowser) LAN discovery, join a listed server
 3  Server Browser     (sb / serverbrowser) ping favorites/recents/entered addresses
 4  Join Server        (j / join)        connect to host:port, domain or DNS-SRV target
 5  Server Hoster      (h / host)        create/start/stop/configure local servers
 6  Studio             (sp / studio)     console world editor
 7  Player Profile     (pp / profile)    view/rename/export/import/back up identity
 8  Settings           (st / settings)   edit local preferences
 9  Favorites          (fa / favorites)  manage favorite server addresses
10  Recently Joined    (rj / recent)     servers joined recently
11  Help               (hl / help)       this reference
12  Exit               (e / q / exit)    quit
```

Each entry launches the corresponding tool in a child JVM (or runs inline),
then returns to the menu. The JVM system property
`-Dearthflax.dataDir=<dir>` redirects all data to a custom directory
(default: `~/.earthflax`; used by the smoke tests).

### Direct entry points

| Class | Purpose |
|-------|---------|
| `com.earthflax.cli.EarthflaxCli` | home menu |
| `com.earthflax.cli.HelpCmd` | static help (keybindings, data layout, formats) |
| `com.earthflax.cli.JoinServerCli` | join a server headlessly (`--server host:port`) |
| `com.earthflax.game.GameMain` | the game client (`--server` optional) |
| `com.earthflax.game.GameBrowser` | LAN/game server browser |
| `com.earthflax.server.ServerBrowser` | ping-and-list server browser |
| `com.earthflax.server.ServerHosterCli` | manage local dedicated servers |
| `com.earthflax.studio.StudioMain` | Studio editor |
| `com.earthflax.common.identity.PlayerProfileCli` | identity management |
| `com.earthflax.common.settings.SettingsCli` | settings editor |
| `com.earthflax.common.networking.BookmarksCli` | favorites editor |
| `com.earthflax.common.networking.RecentCli` | recently-joined list |

## In-game controls

WASD + mouse, Space to jump, B toggles build mode, 1–8 materials, C color,
`[` `]` shape (Shift resizes), `R` rotate/respawn, Enter chat (`/` is a
server command), F5 screenshot, F1 in-game help, Esc pause. Full list via
`HelpCmd`.

## Data and file formats

All data lives under the data directory (default `~/.earthflax` on all
platforms; override with `-Dearthflax.dataDir=<dir>`):

```
identity.json            Player ID (UUID + username)
settings.json            local preferences
server_bookmarks.json    favorites + recently joined
social.json              friends / players met
credentials.json         signed credentials from trusted servers (optional)
worlds/*.efworld         saved worlds
projects/<name>/         Studio projects (.efx + embedded world)
servers/config/<id>/     per-server server.properties, secrets, bans, logs
backups/, exports/       identity and world backups/exports
screenshots/             F5 captures
```

Detailed format documentation: [docs/formats.md](docs/formats.md).

## Docs

- [BUILDING.md](BUILDING.md) — toolchain, Gradle tasks, launching, tests
- [CONTRIBUTING.md](CONTRIBUTING.md) — development rules, code layout, style
- [docs/identity.md](docs/identity.md) — accountless Player ID
- [docs/hosting.md](docs/hosting.md) — dedicated servers, hosting, firewall
- [docs/worlds.md](docs/worlds.md) — world building in Studio and in-game
- [docs/formats.md](docs/formats.md) — .efx, .efworld, server.properties, identity files
- [PROGRESS.md](PROGRESS.md) — phase status and session log

## Status

Phases 1–9, 11 are complete: CLI home interface, accountless identity,
OpenGL engine, building system, gameplay genres, networking, dedicated
server, server browser, Studio editor (including its 3D OpenGL
viewport), and security hardening. Phase 10 (community features) is
the next milestone.
Full detail in [PROGRESS.md](PROGRESS.md).
