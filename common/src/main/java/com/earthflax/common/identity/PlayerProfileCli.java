package com.earthflax.common.identity;

import com.earthflax.common.paths.EarthflaxPaths;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Scanner;

/**
 * Accountless player profile tool. View, rename, export, import, back up and
 * restore the local Player ID. The UUID is preserved across renames; only the
 * username / display name change.
 *
 * <p>This tool is plain text and has no dependency on the game, server, studio
 * or engine modules, so it also works in fully offline installs.
 */
public final class PlayerProfileCli {

	private PlayerProfileCli() {
	}

	public static void main(String[] args) {
		EarthflaxPaths paths;
		try {
			paths = EarthflaxPaths.userOrThrow();
		} catch (IOException e) {
			System.out.println("Could not open the data directory: " + e.getMessage());
			return;
		}

		IdentityStore store = new IdentityStore(paths);
		PlayerIdentity identity = store.load();
		if (identity == null) {
			System.out.println("No player identity found yet; creating a new one.");
			identity = firstRun(store, paths);
			if (identity == null) {
				return;
			}
		}

		// Interactive loop.
		Scanner in = new Scanner(System.in);
		while (true) {
			printProfile(identity, store, paths);
			System.out.println();
			System.out.println("  1) rename username     2) set display name");
			System.out.println("  3) export identity     4) import identity");
			System.out.println("  5) back up             6) list backups");
			System.out.println("  7) restore last backup  8) delete identity");
			System.out.println("  0) back / exit");
			System.out.print("choice> ");
			if (!in.hasNextLine()) {
				break;
			}
			String choice = in.nextLine().trim();
			try {
				switch (choice) {
					case "1" -> {
						String u = prompt(in, "New username: ");
						if (u != null && !u.isBlank()) {
							String error = UsernameValidation.check(u.trim());
							if (error != null) {
								System.out.println("Invalid username: " + error);
							} else {
								identity = identity.withUsername(u.trim());
								store.save(identity);
								System.out.println("Username set to '" + u.trim()
									+ "'. Player ID is unchanged.");
							}
						}
					}
					case "2" -> {
						String d = prompt(in, "Display name (shown in chat): ");
						if (d != null) {
							identity = identity.withDisplayName(d.trim());
							store.save(identity);
							System.out.println("Display name set.");
						}
					}
					case "3" -> {
						String p = prompt(in, "Export to (path): ");
						if (p != null && !p.isBlank()) {
							Path dest = Path.of(p.trim());
							store.exportTo(dest, identity);
							System.out.println("Exported to " + dest);
						}
					}
					case "4" -> {
						String p = prompt(in, "Import from (path): ");
						if (p != null && !p.isBlank()) {
							PlayerIdentity imported = store.importFrom(Path.of(p.trim()));
							System.out.println("Imported identity " + imported.playerId()
								+ " as '" + imported.username()
								+ "'. A backup of the previous identity was kept.");
							identity = imported;
						}
					}
					case "5" -> {
						Path backup = store.createBackup(paths);
						System.out.println("Backup written to " + backup);
					}
					case "6" -> {
						List<Path> backups = store.listBackups(paths);
						if (backups.isEmpty()) {
							System.out.println("No backups yet.");
						} else {
							for (Path b : backups) {
								System.out.println("  " + b.getFileName());
							}
						}
					}
					case "7" -> {
						identity = store.restoreFromBackup(paths);
						System.out.println("Restored identity " + identity.playerId()
							+ " from the most recent backup.");
					}
					case "8" -> {
						String confirm = prompt(in, "Type 'delete' to confirm: ");
						if ("delete".equals(confirm)) {
							store.delete();
							System.out.println("Identity deleted.");
							return;
						}
					}
					case "0" -> {
						System.out.println("Bye.");
						return;
					}
					default -> System.out.println("Unknown choice: " + choice);
				}
			} catch (IOException e) {
				System.out.println("Error: " + e.getMessage());
			}
		}
	}

	/** Prints the current identity summary at the top of each menu loop. */
	private static void printProfile(PlayerIdentity identity, IdentityStore store, EarthflaxPaths paths) {
		System.out.println();
		System.out.println("=== PLAYER PROFILE ===");
		System.out.println("  player id   " + identity.playerId());
		System.out.println("  username    " + identity.username());
		System.out.println("  display     " + identity.displayName());
		System.out.println("  created     " + identity.createdAt());
		System.out.println("  file        " + store.file());
	}

	/** First-launch flow: ask for and validate a username, then create+save. */
	private static PlayerIdentity firstRun(IdentityStore store, EarthflaxPaths paths) {
		Scanner in = new Scanner(System.in);
		String username = prompt(in, "Pick a username (3-20 chars, letters/digits/underscore, "
			+ "no leading digit): ");
		if (username == null || username.isBlank()) {
			System.out.println("No username entered; cannot create an identity. Bye.");
			return null;
		}
		String error = UsernameValidation.check(username.trim());
		if (error != null) {
			System.out.println("Invalid username: " + error);
			return null;
		}
		try {
			PlayerIdentity identity = PlayerIdentity.newIdentity(username.trim(), Instant.now());
			store.save(identity);
			System.out.println("Created player " + identity.displayName()
				+ " (Player ID " + identity.playerId() + ").");
			return identity;
		} catch (IOException e) {
			System.out.println("Could not save the identity: " + e.getMessage());
			return null;
		}
	}

	private static String prompt(Scanner in, String label) {
		System.out.print(label);
		if (!in.hasNextLine()) {
			return null;
		}
		return in.nextLine().trim();
	}
}
