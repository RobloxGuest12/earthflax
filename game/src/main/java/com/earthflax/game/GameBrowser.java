package com.earthflax.game;

import com.earthflax.common.launch.JavaProcess;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.networking.ServerBookmarks;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.networking.LanDiscovery;
import com.earthflax.networking.ServerStatus;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Game browser: lists LAN-discovered earthflax servers plus the local
 * favorites and recently-joined servers, then launches the game client against
 * a chosen one. Discovery is UDP beacon based and local-only; no central
 * service is required.
 */
public final class GameBrowser {

	private GameBrowser() {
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
			System.out.println("=== GAME BROWSER ===");
			System.out.println("Scanning the local network for earthflax servers ...");

			List<ServerStatus> servers = new ArrayList<>();
			servers.addAll(scanLan());
			servers.addAll(statusOf(bookmarks.favorites().stream()
				.map(ServerBookmarks.Bookmark::address).toList(), "favorite", bookmarks));
			servers.addAll(statusOf(bookmarks.recentlyJoined(), "recent", bookmarks));

			if (servers.isEmpty()) {
				System.out.println("No servers found on the LAN or in your list.");
			} else {
				for (int i = 0; i < servers.size(); i++) {
					System.out.printf("  %2d) %s%n", i, servers.get(i).summary());
				}
			}
			System.out.println();
			System.out.println("  j) join one    a) add a manual address    0) back / exit");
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
				case "a" -> {
					String addr = prompt(in, "Address (host, host:port, or IP): ");
					ServerStatus added = addManual(addr, bookmarks);
					if (added != null) {
						servers.add(added);
					}
				}
				case "0" -> {
					System.out.println("Bye.");
					return;
				}
				default -> System.out.println("Unknown choice: " + choice);
			}
		}
	}

	/** Runs a LAN beacon scan; returns whatever was collected on error. */
	private static List<ServerStatus> scanLan() {
		try {
			return LanDiscovery.discover(Duration.ofMillis(1500));
		} catch (RuntimeException e) {
			System.out.println("LAN scan unavailable: " + e.getMessage());
			return List.of();
		}
	}

	/** Builds status placeholders for a list of connection strings. */
	private static List<ServerStatus> statusOf(List<String> connections, String source,
		ServerBookmarks bookmarks) {
		List<ServerStatus> out = new ArrayList<>();
		for (String c : connections) {
			ServerAddress address = parseSafely(c);
			if (address != null) {
				String label = bookmarkLabel(bookmarks, c, source);
				out.add(ServerStatus.offline(address, source, label));
			}
		}
		return out;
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

	/** Adds a manual address to the favorites list and returns its status row. */
	private static ServerStatus addManual(String raw, ServerBookmarks bookmarks) {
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
		bookmarks.addFavorite(address, "");
		try {
			bookmarks.save();
		} catch (IOException e) {
			System.out.println("Note: could not save favorites: " + e.getMessage());
		}
		System.out.println("Added " + address.toConnectionTarget() + " to favorites.");
		return ServerStatus.offline(address, "favorite", address.toConnectionTarget());
	}

	/** Launches the game client against a connection string. */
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
