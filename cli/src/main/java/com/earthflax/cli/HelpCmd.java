package com.earthflax.cli;

import com.earthflax.common.paths.EarthflaxPaths;

/**
 * Help display for the earthflax CLI. Launched by the home menu ("Help") or
 * directly: {@code java -cp ... com.earthflax.cli.HelpCmd}.
 *
 * <p>Shows the menu reference, keyboard shortcuts, keybindings, the data
 * directory layout and the file formats used by earthflax. Everything
 * printed here is real — no feature listed is a promise, only a description
 * of what already works.
 */
public final class HelpCmd {

	private HelpCmd() {
	}

	public static void main(String[] args) {
		EarthflaxPaths paths = EarthflaxPaths.user();
		System.out.println();
		System.out.println("EARTHFLAX HELP");
		System.out.println("==============");
		System.out.println();
		System.out.println("The home menu offers (number key or shortcut):");
		System.out.println();
		System.out.println("  1  Play            p / play        Launch the game client with the default world");
		System.out.println("  2  Game Browser    gb / gamebrowser  LAN server discovery, join a listed server");
		System.out.println("  3  Server Browser  sb / serverbrowser  Ping favorites, recents and entered addresses");
		System.out.println("  4  Join Server     j / join          Connect to host:port, domain or DNS-SRV target");
		System.out.println("  5  Server Hoster   h / host          Create, start, stop and configure local servers");
		System.out.println("  6  Studio          sp / studio       World editor with a 3D OpenGL viewport (build, terrain, save, playtest)");
		System.out.println("  7  Player Profile  pp / profile      View, rename, export, import, back up identity");
		System.out.println("  8  Settings        st / settings     Edit local preferences");
		System.out.println("  9  Favorites       fa / favorites    Manage favorite server addresses");
		System.out.println("  10 Recently Joined rj / recent       List servers joined recently");
		System.out.println("  11 Help            hl / help       This text");
		System.out.println("  12 Exit            e / q / exit    Quit the CLI");
		System.out.println();
		System.out.println("GAME KEYBINDINGS");
		System.out.println("==================");
		System.out.println();
		System.out.println("  WASD                 move");
		System.out.println("  Space              jump");
		System.out.println("  Mouse              look (click to grab / release the pointer)");
		System.out.println("  V                  first / third person camera");
		System.out.println("  B                  toggle building mode (place / delete bricks)");
		System.out.println("  1-8                in build mode: pick a material");
		System.out.println("  C                  in build mode: cycle brick color");
		System.out.println("  [ ]                in build mode: cycle shape; Shift+[ ] resize");
		System.out.println("  - =                in build mode: resize the selected brick");
		System.out.println("  R                  in build mode: rotate; otherwise: respawn at spawn point");
		System.out.println("  Right click        in build mode: delete brick under cursor");
		System.out.println("  Middle click       in build mode: pick a brick");
		System.out.println("  Enter / T          open chat ('/' sends a server command)");
		System.out.println("  Tab                player list (multiplayer only)");
		System.out.println("  F5                 screenshot (saved to the screenshots folder)");
		System.out.println("  F1                 in-game help; also available from the pause menu");
		System.out.println("  Esc                pause / release mouse; Q from the pause menu leaves");
		System.out.println();
		System.out.println("SERVER CONSOLE COMMANDS (Hoster menu, \"send command\")");
		System.out.println("=======================================================");
		System.out.println();
		System.out.println("  help, players, say <msg>, kick <player>, ban <player>, tempban <player> <minutes>,");
		System.out.println("  unban <ip-or-id>, banid, bans, mute <player>, unmute <player>,");
		System.out.println("  role <player> <owner|admin|mod|player|guest>, trust <player>, untrust <player>,");
		System.out.println("  time <0-24>, save, allowbuild <on|off>");
		System.out.println();
		System.out.println("DATA DIRECTORY: " + paths.dataDir());
		System.out.println("===============");
		System.out.println();
		System.out.println("  identity.json            accountless Player ID (UUID) + username, survives renames");
		System.out.println("  settings.json            local preferences (camera, volumes, world, discovery)");
		System.out.println("  server_bookmarks.json    favorite + recently joined servers");
		System.out.println("  social.json              friends and players met");
		System.out.println("  credentials.json         signed credentials issued by trusted servers (optional)");
		System.out.println("  worlds/*.efworld         saved worlds (JSON: name, size, baseplate, spawn, bricks, terrain, checkpoints)");
		System.out.println("  projects/<name>/         Studio projects (.efx project file + embedded world)");
		System.out.println("  servers/config/<id>/     server.properties + secrets + bans + logs per hosted server");
		System.out.println("  servers/logs/<id>.log    rotating host log files");
		System.out.println("  backups/                 identity and world backups");
		System.out.println("  exports/                 identity export files");
		System.out.println("  community/               shared game files (optional)");
		System.out.println("  screenshots/             in-game screenshots");
		System.out.println();
		System.out.println("FILE FORMATS");
		System.out.println("============");
		System.out.println();
		System.out.println("  .efworld   JSON world manifest: version, name, size, baseplate color, time of day,");
		System.out.println("             spawn point, brick list (id, position, size, rotation, color, material),");
		System.out.println("             optional terrain grid and checkpoint list.");
		System.out.println("  .efx       JSON Studio project: name, author, game mode, tags, and the embedded");
		System.out.println("             world tree (WorldIO format). Loadable in Studio, exportable to .efworld.");
		System.out.println("  server.properties  readable plain-text server config: name, port, max players,");
		System.out.println("             world, motd, whitelist/blacklist. Passwords are NOT stored here; they");
		System.out.println("             live in a PBKDF2-hashed secrets sidecar file next to the config.");
		System.out.println();
		System.out.println("NOTE: The Studio 3D viewport and editing work through this terminal and the");
		System.out.println("game client. The optional Lua scripting engine is not yet implemented.");
		System.out.println();
	}
}
