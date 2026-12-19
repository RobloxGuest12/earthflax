# Contributing to earthflax

Thanks for helping build an original, independent retro sandbox platform.
A few ground rules keep the project honest and moving.

## Development rules

1. **Work in phases, incrementally.** Build a bit, compile it, test it,
   then move on. See `PROGRESS.md` for the phase status.
2. **Never claim unfinished features work.** No TODO placeholders, no
   fake interfaces, no "will be implemented later" comments presented as
   functionality. If something doesn't exist, say so in `PROGRESS.md`.
3. **Don't put everything in one class.** Small, single-responsibility
   classes; follow the module boundaries below.
4. **Don't ignore compiler errors.** A green `./gradlew build` and
   `./gradlew test` are required before any change is "done".
5. **Don't break working functionality.** If you must change a working
   behavior, update the tests that cover it in the same change.

## Module layout

```
common      shared, dependency-free: identity, world IO, protocol codec,
            physics, server config/secrets, settings, paths, JavaProcess
networking  client networking: GameClient, LAN discovery, DNS SRV
server      DedicatedServer + hoster (ServerManager, ServerHosterCli)
engine      OpenGL renderer, camera, character, lighting (LWJGL)
game        the playable client: GameMain, GameApp, browsers, HUD
studio      Studio editor model: StudioMain, StudioModel, StudioRaycast
cli         leaf module: home menu + CLI entry points (depends on all)
```

A module may only depend on the ones above it in this list. No cycles.
The `cli` module is where new command-line tools go.

## Style

- Java 21+ (records, switch expressions, pattern matching are fine).
- Tabs in the existing code; keep what you touch consistent with the
  file it lives in.
- Naming: classes `PascalCase`, methods/fields `camelCase`, constants
  `UPPER_SNAKE_CASE`.
- Throw `IOException` for file problems, `ProtocolException` for wire
  problems; user-facing CLIs catch and print, they don't stack-trace.
- Security constraints (non-negotiable): no IP addresses as Player IDs,
  no auto-opening firewall ports, no Roblox branding or assets, no
  remote-code-execution paths, passwords only in the PBKDF2 secrets
  sidecar — never in `server.properties`.

## Testing

- JUnit 5 (`junit-jupiter`) per module.
- Headless tests (common/networking/server) run anywhere; `engine` GL
  tests and `game` smoke tests need a display.
- `tools/smoke-cli.ps1` covers the CLI entry points end to end; extend
  it when you add an entry point.

## Committing

This project is not yet under version control. When a VCS is adopted,
commit messages should be short imperative sentences and end with:

```
Co-Authored-By: Claude Code <noreply@anthropic.com>
```

(only when the change was produced by Claude Code).

## Reporting bugs

Reproduce first: note the data directory used
(`-Dearthflax.dataDir=...`), the exact input that fails, and what you
expected. Include the output of `./gradlew build` so we know the tree
was green before the change.
