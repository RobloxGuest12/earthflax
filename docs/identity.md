# Accountless Player Identity

earthflax has no accounts, no email addresses, no passwords, and no
registration. Your identity is a local file: `identity.json` in the data
directory.

## The Player ID

- On **first launch**, earthflax generates a random **UUID v4** — that UUID
  is your permanent Player ID.
- You then choose a **username** (validated: 3–20 characters, letters,
  digits and `_` only, must not start with a digit).
- The username (and the optional display name) can be changed later, but
  **the Player ID never changes** — it is what servers use to recognize
  you, remember bans, and track your world. IP addresses are *never* used
  as Player IDs.

## Storage and format

`identity.json` (Gson-written) contains:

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

Loading is defensive: a missing or corrupt file yields `null` (never an
exception), so the first-launch flow always works.

## Managing it (`PlayerProfileCli`, home menu entry 7)

- **View** the full profile (ID, username, display name, creation time, file path).
- **Rename** the username or display name — the UUID is preserved.
- **Export** the identity to a portable JSON file for moving to another
  machine.
- **Import** an identity file — the current identity is automatically backed
  up first, so an import is reversible.
- **Back up / restore** — timestamped copies in `backups/`; restore picks
  the newest one.
- **Delete** the local identity (next launch starts over with a fresh UUID).

## Multiplayer

When you join a server you are identified by your UUID plus your chosen
username. Servers keep trust/ban records keyed on the UUID (and on IP for
temporary bans), not on the mutable username, so renaming yourself does
not bypass moderation.

## Offline

Everything here works with no network at all. Community features (when
added) are optional and never required for basic gameplay.
