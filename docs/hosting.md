# Hosting servers

earthflax ships an authoritative dedicated server. You host your own
servers — there is no central service, and basic gameplay never depends
on one.

## Local hosting (Server Hoster, home menu entry 5)

`ServerHosterCli` manages servers under `servers/config/<id>/`:

- **Create** a server — you give it a name; a port is auto-assigned
  (first free port from 27015 upward), a default world, and sane
  defaults.
- **Start / stop / restart** servers.
- **Configure** any `server.properties` value: name, description, port,
  max players, world, MOTD, game mode, autosave interval, allow-build,
  LAN discovery, public listing.
- **Set / clear the password** (stored only as a PBKDF2 hash in
  `secrets.properties`, never in the readable config).
- **Whitelist / blacklist** players by Player ID or username.
- **Console commands** on the running server: `players`, `say`, `kick`,
  `ban`, `tempban`, `mute`, `role`, `trust`, `time`, `save`, `allowbuild`
  (full list via `HelpCmd`).
- **Logs** — rotating files at `servers/logs/<id>.log`; uptime is tracked
  per running server; the world autosaves every N minutes.

## Firewall and port exposure

The server listens on its configured TCP port. earthflax **never**
modifies your firewall and never opens ports for you — if you want a
friends-and-family server reachable over the internet, you open the port
yourself (a single UDP/TCP port on your router, pointed at your machine).
LAN play (discovery + joining) works with zero configuration.

## Joining

Clients join by:

- `host:port` (IP or hostname),
- a bare domain, or
- a **DNS-SRV** target — `DnsResolver` looks up `_earthflax._tcp` SRV
  records, so you can point a domain at your server and let clients join
  by domain name.

Server Browser and Game Browser list LAN servers (UDP discovery, port
27016 is reserved for the discovery broadcast), favorites, and
recently-joined servers, showing name, MOTD, address, player count/max,
game mode, version, ping, and online status. Private servers (public
listing off, LAN only) still appear to anyone who knows the address.

## Security model

- The server is **authoritative**: it validates position, rotation, build
  actions, and chat before they take effect; clients never get to decide
  game state.
- Malformed packets are rejected, not executed — there is no remote code
  execution path.
- Banning is tracked by Player ID (the permanent UUID), so renaming or
  reconnecting does not clear a ban.
- Passwords are hashed (PBKDF2), credentials are signed (Ed25519), and
  the trust/ban stores live on disk next to the server config.
