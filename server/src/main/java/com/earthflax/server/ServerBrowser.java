package com.earthflax.server;

import com.earthflax.common.launch.JavaProcess;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.networking.ServerBookmarks;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.networking.DnsResolver;
import com.earthflax.networking.LanDiscovery;
import com.earthflax.networking.ServerPinger;
import com.earthflax.networking.ServerStatus;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Server browser: discovers LAN servers and pings entered / favorited
 * addresses (including DNS SRV names), showing a status table before letting
 * the user join one. No central service is required for any of this.
 */
public final class ServerBrowser {

	private static final int PING_TIMEOUT_MS = 2500;

	private ServerBrowser() {
	}

	public static void main(String[] args) {
		EarthflaxPaths paths;
		try {
			paths = EarthflaxPaths.userOrThrow();
		} catch (IOException e) {
			System.out.println("Could not open the data directory: " + e.getMessage());
			return;
		}

		ServerBookmarks bookmarks = new ServerBookmarks(paths).load();
		Scanner in = new Scanner(System.in);

		while (true) {
			System.out.println();
			System.out.println("=== SERVER BROWSER ===");
			System.out.println("Scanning the local network ...");

			List<ServerStatus> servers = new ArrayList<>();
			servers.addAll(scanLan());
			servers.addAll(pingedList(bookmarks.favorites().stream()
				.map(ServerBookmarks.Bookmark::address).toList(), "favorite", bookmarks));
			servers.addAll(pingedList(bookmarks.recentlyJoined(), "recent", bookmarks));

			printTable(servers);

			System.out.println();
			System.out.println("  j) join one    p) ping an address    a) add a favorite");
			System.out.println("  0) back / exit");
			System.out.print("choice> ");
			if (!in.hasNextLine()) {
				break;
			}
			String choice = in.nextLine().trim();
			switch (choice) {
				case "j" -> {
					if (servers.isEmpty()) {
						System.out.println("Nothing to join.");
						break;
					}
					int idx = promptIndex(in, "Join which index? (-1 to cancel): ");
					if (idx >= 0 && idx < servers.size()) {
						join(servers.get(idx).address(), bookmarks);
					}
				}
				case "p" -> {
					String addr = prompt(in, "Address to ping (host, host:port, or DNS name): ");
					ServerStatus result = ping(addr);
					if (result != null) {
						servers.add(result);
						System.out.println();
						printTable(List.of(result));
					}
				}
				case "a" -> {
					String addr = prompt(in, "Address to add as favorite: ");
					addFavorite(addr, bookmarks);
				}
				case "0" -> {
					System.out.println("Bye.");
					return;
				}
				default -> System.out.println("Unknown choice: " + choice);
			}
		}
	}

	private static List<ServerStatus> scanLan() {
		try {
			return LanDiscovery.discover(Duration.ofMillis(1500));
		} catch (RuntimeException e) {
			System.out.println("LAN scan unavailable: " + e.getMessage());
			return List.of();
		}
	}

	private static List<ServerStatus> pingedList(List<String> connections, String source,
		ServerBookmarks bookmarks) {
		List<ServerStatus> out = new ArrayList<>();
		for (String c : connections) {
			ServerAddress address = parseSafely(c);
			if (address != null) {
				String label = bookmarkLabel(bookmarks, c, source);
				out.add(pingOrOffline(address, source, label));
			}
		}
		return out;
	}

	private static ServerStatus pingOrOffline(ServerAddress address, String source, String label) {
		try {
			ServerStatus status = ServerPinger.ping(address, PING_TIMEOUT_MS, source);
			return status.withOnline(true).withSource(source);
		} catch (IOException e) {
			return ServerStatus.offline(address, source, label);
		}
	}

	private static ServerStatus ping(String raw) {
		if (raw == null || raw.isBlank()) {
			System.out.println("No address entered.");
			return null;
		}
		ServerAddress address;
		try {
			address = ServerAddress.parse(raw.trim());
		} catch (IllegalArgumentException e) {
			System.out.println("Invalid address: " + e.getMessage());
			return null;
		}
		try {
			// If it's a domain, show the SRV targets that would be used.
			if (!DnsResolver.isIpLiteral(address.host())) {
				List<DnsResolver.Target> targets = DnsResolver.resolve(address);
				if (!targets.isEmpty()) {
					System.out.println("Resolved '" + address.host() + "' to:");
					for (DnsResolver.Target t : targets) {
						System.out.println("  " + t.host() + ":" + t.port()
							+ (t.fromSrv() ? " (SRV)" : " (A/AAAA)"));
					}
				}
			}
			ServerStatus status = ServerPinger.ping(address, PING_TIMEOUT_MS, "direct");
			return status.withOnline(true);
		} catch (IOException e) {
			System.out.println("Could not reach " + address.toConnectionTarget() + ": " + e.getMessage());
			return ServerStatus.offline(address, "direct", address.toConnectionTarget());
		}
	}

	private static void addFavorite(String raw, ServerBookmarks bookmarks) {
		if (raw == null || raw.isBlank()) {
			System.out.println("No address entered.");
			return;
		}
		ServerAddress address = parseSafely(raw);
		if (address == null) {
			return;
		}
		bookmarks.addFavorite(address, "");
		try {
			bookmarks.save();
		} catch (IOException e) {
			System.out.println("Note: could not save favorites: " + e.getMessage());
		}
		System.out.println("Added " + address.toConnectionTarget() + " to favorites.");
	}

	private static void join(String connection, ServerBookmarks bookmarks) {
		ServerAddress target = parseSafely(connection);
		if (target == null) {
			return;
		}
		bookmarks.addRecent(target);
		try {
			bookmarks.save();
		} catch (IOException e) {
			System.out.println("Note: could not record recent join: " + e.getMessage());
		}
		System.out.println("Connecting to " + target.toConnectionTarget() + " ...");
		try {
			JavaProcess.launch("com.earthflax.game.GameMain",
				List.of("--server", target.toConnectionTarget())).waitFor();
		} catch (IOException e) {
			System.out.println("Failed to launch the game: " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static void printTable(List<ServerStatus> servers) {
		if (servers.isEmpty()) {
			System.out.println("No servers found.");
			return;
		}
		System.out.println();
		System.out.printf("  %-40s  %-6s  %-10s%n", "name / address", "players", "mode");
		for (ServerStatus s : servers) {
			if (s.online()) {
				System.out.printf("  %-40s  %2d/%-4d  %-8s  %s%n",
					truncate(s.name().isEmpty() ? s.address() : s.name(), 40),
					s.players(), s.maxPlayers(), s.gameMode(), s.address());
			} else {
				System.out.printf("  %-40s  %-6s  %-8s  [OFFLINE]  %s%n",
					truncate(s.name().isEmpty() ? s.address() : s.name(), 40),
					"-", "-", s.address());
			}
		}
	}

	private static String truncate(String s, int max) {
		return s.length() <= max ? s : s.substring(0, max - 1) + "…";
	}

	private static ServerAddress parseSafely(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return ServerAddress.parse(raw.trim());
		} catch (IllegalArgumentException e) {
			System.out.println("Invalid address: " + e.getMessage());
			return null;
		}
	}

	private static String bookmarkLabel(ServerBookmarks bookmarks, String connection, String source) {
		if ("favorite".equals(source)) {
			for (ServerBookmarks.Bookmark b : bookmarks.favorites()) {
				if (b.address().equals(connection)) {
					return b.label().isEmpty() ? connection : b.label();
				}
			}
		}
		return connection;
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

	private static String prompt(Scanner in, String label) {
		System.out.print(label);
		return in.hasNextLine() ? in.nextLine().trim() : null;
	}
}
