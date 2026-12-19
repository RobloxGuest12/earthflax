# File formats

All files are UTF-8 JSON unless noted. Nothing in earthflax is binary
except the network protocol and `.class` files — every world, project,
config and identity file can be read and edited by hand.

## `identity.json`

The accountless Player ID. See [identity.md](identity.md).

```json
{
  "schema": "1.1",
  "playerId": "3719b9ab-cf2c-4fb5-b6ba-946c518892da",
  "username": "SmokeTest",
  "displayName": "",
  "avatar": { ... },
  "createdAt": "2026-12-19T12:00:00Z",
  "note": ""
}
```

`playerId` is the permanent UUID; everything else is editable. Export/backup
files use the same schema.

## `.efworld` — a saved world

A single JSON object, written by `WorldIO.save`. The top level always
starts with an envelope:

```json
{ "format": "efworld", "version": "1", ... }
```

followed by the world document: `name`, `size` (blocks, 16–1024),
`baseplate` color, `timeOfDay`, `spawn` point, the `bricks` array
(id, position, size, rotation, color, material), an optional `terrain`
height grid, and a `checkpoints` array. The same document (without the
envelope) is what travels over the network when a server syncs a world,
and what Studio embeds inside a `.efx` project.

Worlds are stored in `worlds/<name>.efworld`. Limits: up to 6000 bricks,
64 checkpoints, terrain up to 64 blocks high.

## `.efx` — a Studio project

Also JSON, written by `ProjectFile.save`. It carries `format: "efx"`,
`version`, `name`, `author` (+ author UUID), `gameMode`, `tags`,
`createdAt`/`modifiedAt`, and an embedded world tree in `.efworld` shape.
Projects live under `projects/<slug>/`. A project can be loaded in Studio
or exported to a standalone `.efworld`.

## `server.properties` — dedicated server config

Plain-text Java `.properties` (one `key=value` per line, `#` comments).
Written readably by the server hoster and loadable by hand:

```properties
name=My Server
description=
port=27015
maxPlayers=20
passwordRequired=false
world=baseplate
motd=
gameMode=sandbox
autoSaveMinutes=5
allowBuild=true
lanDiscovery=true
allowPublicListing=false
whitelist=
blacklist=
```

Values are clamped on load: port 1–65535, `maxPlayers` 1–200,
`autoSaveMinutes` 1–1440. `whitelist`/`blacklist` are comma-separated
lists of Player IDs (preferred) or usernames.

**Passwords are never stored in `server.properties`.** When a password is
set, it is PBKDF2-hashed into a sidecar file `secrets.properties` next to
the config — the hash and salt live there, never the plaintext password.

## Settings

`settings.json` — local player preferences: camera mode, invert-Y, mouse
sensitivity, view distance, default world, grid + snap size, render
quality, shadows, day/night speed, music/SFX volume, connect timeout,
public-discovery opt-in, colored output.

## Bookmarks and social

`server_bookmarks.json` — favorite and recently-joined server addresses.
`social.json` — friends and players you've met.
