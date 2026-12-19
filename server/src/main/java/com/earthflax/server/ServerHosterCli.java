package com.earthflax.server;

import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.server.hoster.ServerManager;
import com.earthflax.server.hoster.ServerProfile;

import java.io.IOException;
import java.util.List;
import java.util.Scanner;

/**
 * Server hoster: an interactive menu over {@link ServerManager}. Create,
 * delete, start, stop, restart, configure and inspect locally hosted dedicated
 * servers. Everything is local; the hoster never publishes a port or touches
 * the firewall.
 */
public final class ServerHosterCli {

	private ServerHosterCli() {
	}

	public static void main(String[] args) {
		EarthflaxPaths paths;
		try {
			paths = EarthflaxPaths.userOrThrow();
		} catch (IOException e) {
			System.out.println("Could not open the data directory: " + e.getMessage());
			return;
		}

		ServerManager manager = new ServerManager(paths);
		try {
			Scanner in = new Scanner(System.in);
			while (true) {
				printList(manager);
				System.out.println();
				System.out.println("  c) create    l) manage a server    0) exit");
				System.out.print("choice> ");
				if (!in.hasNextLine()) {
					break;
				}
				String choice = in.nextLine().trim();
				switch (choice) {
					case "c" -> {
						String name = prompt(in, "Server name: ");
						if (name == null || name.isBlank()) {
							System.out.println("No name entered.");
							break;
						}
						try {
							ServerProfile profile = manager.create(name.trim());
							System.out.println("Created server '" + profile.id()
								+ "' on port " + profile.config().port()
								+ ". World: " + profile.config().world() + ".");
						} catch (IOException e) {
							System.out.println("Could not create the server: " + e.getMessage());
						}
					}
					case "l" -> {
						List<ServerProfile> profiles = manager.profiles();
						if (profiles.isEmpty()) {
							System.out.println("No servers to manage. Create one first.");
						} else {
							for (int i = 0; i < profiles.size(); i++) {
								ServerProfile p = profiles.get(i);
								System.out.printf("  %2d) %s  (port %d, %s)%n", i, p.id(),
									p.config().port(), manager.isRunning(p.id()) ? "running" : "stopped");
							}
							int idx = promptIndex(in, "Manage which? (-1 to cancel): ");
							if (idx >= 0 && idx < profiles.size()) {
								manage(manager, profiles.get(idx).id(), in);
							}
						}
					}
					case "0" -> {
						System.out.println("Bye.");
						return;
					}
					default -> System.out.println("Unknown choice: " + choice);
				}
			}
		} finally {
			manager.close();
		}
	}

	/** Per-server management menu. */
	private static void manage(ServerManager manager, String id, Scanner in) {
		while (true) {
			ServerProfile profile = manager.profile(id);
			printStatus(manager, id, profile);
			System.out.println();
			System.out.println("  s) start     t) stop      r) restart");
			System.out.println("  o) online players   f) console command   l) recent log");
			System.out.println("  e) configure    w) select world    0) back");
			System.out.print("choice> ");
			if (!in.hasNextLine()) {
				break;
			}
			String choice = in.nextLine().trim();
			switch (choice) {
				case "s" -> {
					try {
						manager.start(id);
						System.out.println("Started " + id + ".");
					} catch (IOException e) {
						System.out.println("Could not start: " + e.getMessage());
					}
				}
				case "t" -> {
					manager.stop(id);
					System.out.println("Stopped " + id + ".");
				}
				case "r" -> {
					try {
						manager.restart(id);
						System.out.println("Restarted " + id + ".");
					} catch (IOException e) {
						System.out.println("Could not restart: " + e.getMessage());
					}
				}
				case "o" -> printOnlinePlayers(manager, id);
				case "f" -> {
					String line = prompt(in, "Console command: ");
					if (line != null && !line.isBlank()) {
						boolean ok = manager.command(id, line.trim());
						System.out.println(ok ? "Command accepted." : "Command rejected or server stopped.");
					}
				}
				case "l" -> printRecentLog(manager, id, in);
				case "e" -> configure(manager, id, profile, in);
				case "w" -> selectWorld(manager, id, in);
				case "0" -> {
					return;
				}
				default -> System.out.println("Unknown choice: " + choice);
			}
		}
	}

	private static void configure(ServerManager manager, String id, ServerProfile profile, Scanner in) {
		while (true) {
			printConfig(profile);
			System.out.println();
			System.out.println("  1) name  2) description  3) port  4) max players  5) world file");
			System.out.println("  6) game mode  7) autosave minutes  8) allow build");
			System.out.println("  9) password  0) save & back");
			System.out.print("choice> ");
			if (!in.hasNextLine()) {
				break;
			}
			String choice = in.nextLine().trim();
			try {
				switch (choice) {
					case "1" -> {
						String v = prompt(in, "Name: ");
						if (v != null && !v.isBlank()) {
							profile.config().name(v.trim());
						}
					}
					case "2" -> {
						String v = prompt(in, "Description: ");
						if (v != null) {
							profile.config().description(v.trim());
						}
					}
					case "3" -> {
						int v = promptInt(in, "Port: ");
						if (v > 0) {
							profile.config().port(v);
						} else {
							System.out.println("Invalid port.");
						}
					}
					case "4" -> {
						int v = promptInt(in, "Max players: ");
						if (v > 0) {
							profile.config().maxPlayers(v);
						}
					}
					case "5" -> {
						String v = prompt(in, "World reference (template name or .efworld in worlds/): ");
						if (v != null && !v.isBlank()) {
							profile.config().world(v.trim());
						}
					}
					case "6" -> {
						String v = prompt(in, "Game mode (e.g. sandbox, obby, tycoon): ");
						if (v != null && !v.isBlank()) {
							profile.config().gameMode(v.trim());
						}
					}
					case "7" -> {
						int v = promptInt(in, "Autosave minutes: ");
						if (v > 0) {
							profile.config().autoSaveMinutes(v);
						}
					}
					case "8" -> {
						String v = prompt(in, "Allow building? (y/n): ");
						if (v != null) {
							profile.config().allowBuild(v.trim().toLowerCase().startsWith("y"));
						}
					}
					case "9" -> configurePassword(manager, id, profile, in);
					case "0" -> {
						profile.saveConfig();
						System.out.println("Configuration saved.");
						return;
					}
					default -> System.out.println("Unknown choice: " + choice);
				}
			} catch (IllegalArgumentException e) {
				System.out.println("Invalid value: " + e.getMessage());
			} catch (IOException e) {
				System.out.println("Could not save: " + e.getMessage());
			}
		}
	}

	private static void configurePassword(ServerManager manager, String id, ServerProfile profile, Scanner in) {
		while (true) {
			System.out.println("  password required? " + profile.config().passwordRequired());
			System.out.println("  has password       " + profile.secrets().hasPassword());
			System.out.println("  1) set password    2) clear password    3) toggle required    0) back");
			System.out.print("choice> ");
			if (!in.hasNextLine()) {
				return;
			}
			String choice = in.nextLine().trim();
			try {
				switch (choice) {
					case "1" -> {
						String pw = prompt(in, "New password: ");
						if (pw != null && !pw.isBlank()) {
							profile.secrets().setPassword(pw);
							profile.config().passwordRequired(true);
							profile.saveConfig();
							System.out.println("Password set.");
						}
					}
					case "2" -> {
						profile.secrets().clearPassword();
						profile.config().passwordRequired(false);
						profile.saveConfig();
						System.out.println("Password cleared.");
					}
					case "3" -> {
						profile.config().passwordRequired(!profile.config().passwordRequired());
						profile.saveConfig();
					}
					case "0" -> {
						return;
					}
					default -> System.out.println("Unknown choice: " + choice);
				}
			} catch (IOException e) {
				System.out.println("Error: " + e.getMessage());
			}
		}
	}

	private static void selectWorld(ServerManager manager, String id, Scanner in) {
		System.out.print("World reference (template name or .efworld in worlds/): ");
		if (!in.hasNextLine()) {
			return;
		}
		String ref = in.nextLine().trim();
		if (ref.isEmpty()) {
			return;
		}
		try {
			manager.selectWorld(id, ref);
			System.out.println("Selected world '" + ref + "' for " + id + ".");
		} catch (IOException e) {
			System.out.println("Could not select the world: " + e.getMessage());
		}
	}

	private static void printStatus(ServerManager manager, String id, ServerProfile profile) {
		System.out.println();
		System.out.println("=== MANAGING " + id + " ===");
		if (manager.status(id) == null) {
			System.out.println("  (profile missing)");
			return;
		}
		System.out.println("  running  " + manager.isRunning(id));
		if (manager.isRunning(id)) {
			System.out.println("  address  " + manager.status(id).resolvedAddress());
			System.out.println("  players  " + manager.onlinePlayers(id).size()
				+ " / " + profile.config().maxPlayers());
		}
	}

	private static void printOnlinePlayers(ServerManager manager, String id) {
		List<?> players = manager.onlinePlayers(id);
		if (players.isEmpty()) {
			System.out.println("No players online.");
		} else {
			for (Object p : players) {
				// DedicatedServer.OnlinePlayer is a record; print its fields.
				System.out.println("  " + p);
			}
		}
	}

	private static void printRecentLog(ServerManager manager, String id, Scanner in) {
		int n = promptInt(in, "How many lines? (default 20): ");
		if (n <= 0) {
			n = 20;
		}
		List<String> lines = manager.recentLogs(id, n);
		if (lines.isEmpty()) {
			System.out.println("(no log lines)");
		}
		for (String line : lines) {
			System.out.println("  " + line);
		}
	}

	private static void printList(ServerManager manager) {
		List<ServerProfile> profiles = manager.profiles();
		System.out.println();
		System.out.println("=== SERVER HOSTER ===");
		if (profiles.isEmpty()) {
			System.out.println("No servers yet. Create one to get started.");
		} else {
			for (ServerProfile p : profiles) {
				String state = manager.isRunning(p.id()) ? "RUNNING" : "stopped";
				System.out.printf("  %-24s  port %-6d  world %-10s  %s%n",
					p.id(), p.config().port(), p.config().world(), state);
			}
		}
	}

	private static void printConfig(ServerProfile profile) {
		System.out.println("  config [" + profile.id() + "]");
		System.out.println("    name        " + profile.config().name());
		System.out.println("    port        " + profile.config().port());
		System.out.println("    max players " + profile.config().maxPlayers());
		System.out.println("    world       " + profile.config().world());
		System.out.println("    game mode   " + profile.config().gameMode());
	}

	private static String prompt(Scanner in, String label) {
		System.out.print(label);
		return in.hasNextLine() ? in.nextLine().trim() : null;
	}

	private static int promptInt(Scanner in, String label) {
		System.out.print(label);
		if (!in.hasNextInt()) {
			if (in.hasNextLine()) {
				in.nextLine();
			}
			return -1;
		}
		return in.nextInt();
	}

	private static int promptIndex(Scanner in, String label) {
		System.out.print(label);
		if (!in.hasNextInt()) {
			if (in.hasNextLine()) {
				in.nextLine();
			}
			return -1;
		}
		return in.nextInt();
	}
}
