package com.earthflax.common.networking;

import com.earthflax.common.launch.JavaProcess;
import com.earthflax.common.paths.EarthflaxPaths;

import java.io.IOException;
import java.util.List;
import java.util.Scanner;

/**
 * Lists servers the player joined most recently (up to 12, local-only) and can
 * re-join one. Re-joining launches the game client in a child process so this
 * tool has no compile-time dependency on the game module.
 */
public final class RecentCli {

	private RecentCli() {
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
		List<String> recent = bookmarks.recentlyJoined();
		Scanner in = new Scanner(System.in);
		System.out.println("RECENTLY JOINED  (" + paths.serverBookmarksFile() + ")");

		if (recent.isEmpty()) {
			System.out.println("  (none yet)");
		} else {
			for (int i = 0; i < recent.size(); i++) {
				System.out.println("  " + i + ") " + recent.get(i));
			}
		}
		System.out.println();
		System.out.println("  j) join one          0) back / exit");

		while (true) {
			System.out.print("choice> ");
			if (!in.hasNextLine()) {
				break;
			}
			String choice = in.nextLine().trim();
			switch (choice) {
				case "j" -> {
					if (recent.isEmpty()) {
						System.out.println("Nothing to join yet.");
						break;
					}
					int idx = -1;
					System.out.print("Join which index? (-1 to cancel): ");
					if (in.hasNextInt()) {
						idx = in.nextInt();
						if (in.hasNextLine()) {
							in.nextLine();
						}
					}
					if (idx >= 0 && idx < recent.size()) {
						join(recent.get(idx), bookmarks, in);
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

	private static void join(String connectionTarget, ServerBookmarks bookmarks, Scanner in) {
		ServerAddress target;
		try {
			target = ServerAddress.parse(connectionTarget);
		} catch (IllegalArgumentException e) {
			System.out.println("Not a valid address: " + e.getMessage());
			return;
		}
		System.out.print("Password (press Enter for none): ");
		String pw = in.hasNextLine() ? in.nextLine().trim() : "";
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
			if (!pw.isEmpty()) {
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
}
