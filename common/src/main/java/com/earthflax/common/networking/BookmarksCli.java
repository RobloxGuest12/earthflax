package com.earthflax.common.networking;

import com.earthflax.common.launch.JavaProcess;
import com.earthflax.common.paths.EarthflaxPaths;

import java.io.IOException;
import java.util.List;
import java.util.Scanner;

/**
 * Favorites + recently-joined server lister/manager. Records connection
 * strings locally; joining a favorite launches the game client in a child
 * process so this tool has no compile-time dependency on the game module.
 */
public final class BookmarksCli {

	private BookmarksCli() {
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
		System.out.println("FAVORITES  (" + paths.serverBookmarksFile() + ")");

		while (true) {
			printBookmarks(bookmarks);
			System.out.println();
			System.out.println("  a) add favorite        d) remove favorite");
			System.out.println("  j) join a favorite     0) back / exit");
			System.out.print("choice> ");
			if (!in.hasNextLine()) {
				break;
			}
			String choice = in.nextLine().trim();
			switch (choice) {
				case "a" -> {
					String addr = prompt(in, "Address (host, host:port, or IP): ");
					ServerAddress target = parseOrError(addr, in);
					if (target != null) {
						String label = prompt(in, "Label (optional): ");
						if (label == null) {
							label = "";
						}
						bookmarks.addFavorite(target, label);
						try {
							bookmarks.save();
						} catch (IOException e) {
							System.out.println("Could not save: " + e.getMessage());
						}
						System.out.println("Added favorite " + target.toConnectionTarget() + ".");
					}
				}
				case "d" -> {
					List<ServerBookmarks.Bookmark> favs = bookmarks.favorites();
					if (favs.isEmpty()) {
						System.out.println("No favorites to remove.");
					} else {
						for (int i = 0; i < favs.size(); i++) {
							System.out.println("  " + i + ") " + favs.get(i).address()
								+ (favs.get(i).label().isEmpty() ? "" : "  (" + favs.get(i).label() + ")"));
						}
						int idx = promptIndex(in, "Remove which? (-1 to cancel): ");
						if (idx >= 0 && idx < favs.size()) {
							bookmarks.removeFavorite(favs.get(idx).address());
							try {
								bookmarks.save();
							} catch (IOException e) {
								System.out.println("Could not save: " + e.getMessage());
							}
						}
					}
				}
				case "j" -> {
					List<ServerBookmarks.Bookmark> favs = bookmarks.favorites();
					if (favs.isEmpty()) {
						System.out.println("No favorites to join.");
					} else {
						for (int i = 0; i < favs.size(); i++) {
							System.out.println("  " + i + ") " + favs.get(i).address()
								+ (favs.get(i).label().isEmpty() ? "" : "  (" + favs.get(i).label() + ")"));
						}
						int idx = promptIndex(in, "Join which? (-1 to cancel): ");
						if (idx >= 0 && idx < favs.size()) {
							join(bookmarks.favorites().get(idx).address(), in, bookmarks, paths);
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
	}

	private static void join(String connectionTarget, Scanner in, ServerBookmarks bookmarks, EarthflaxPaths paths) {
		ServerAddress target;
		try {
			target = ServerAddress.parse(connectionTarget);
		} catch (IllegalArgumentException e) {
			System.out.println("Not a valid address: " + e.getMessage());
			return;
		}
		String pw = prompt(in, "Password (press Enter for none): ");
		try {
			bookmarks.addRecent(target);
			bookmarks.save();
		} catch (IOException e) {
			System.out.println("Note: could not record recent join: " + e.getMessage());
		}
		System.out.println("Connecting to " + target.toConnectionTarget() + " ...");
		try {
			List<String> gameArgs = new java.util.ArrayList<>();
			gameArgs.add("--server");
			gameArgs.add(target.toConnectionTarget());
			if (pw != null && !pw.isBlank()) {
				gameArgs.add("--password");
				gameArgs.add(pw);
			}
			JavaProcess.launch("com.earthflax.game.GameMain", gameArgs).waitFor();
		} catch (IOException e) {
			System.out.println("Failed to launch the game: " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static void printBookmarks(ServerBookmarks bookmarks) {
		List<ServerBookmarks.Bookmark> favs = bookmarks.favorites();
		System.out.println();
		if (favs.isEmpty()) {
			System.out.println("  (no favorites)");
		} else {
			for (ServerBookmarks.Bookmark b : favs) {
				System.out.println("  * " + b.address() + (b.label().isEmpty() ? "" : "  (" + b.label() + ")"));
			}
		}
	}

	private static ServerAddress parseOrError(String raw, Scanner in) {
		if (raw == null || raw.isBlank()) {
			System.out.println("No address entered.");
			return null;
		}
		try {
			return ServerAddress.parse(raw.trim());
		} catch (IllegalArgumentException e) {
			System.out.println("Invalid address: " + e.getMessage());
			return null;
		}
	}

	private static String prompt(Scanner in, String label) {
		System.out.print(label);
		return in.hasNextLine() ? in.nextLine().trim() : null;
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
