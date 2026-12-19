package com.earthflax.cli;

import com.earthflax.common.launch.JavaProcess;
import java.io.IOException;
import java.util.List;

/**
 * Retro terminal home interface for earthflax.
 * <p>
 * Provides a keyboard-driven menu system with colors, progress indicators,
 * and launch support for Game client, Studio editor, and Dedicated Server.
 * Uses basic Java console I/O (no JLine dependency) so the build is
 * deterministic across all platforms. ANSI escape codes are used for
 * colors and cursor positioning; they work natively on Windows 10+/11
 * and most Unix terminals.
 */
public final class EarthflaxCli {

	private EarthflaxCli() {
	}

	/** Menu choice labels in order. */
	private static final String[] MAIN_MENU = {
		"Play",
		"Game Browser",
		"Server Browser",
		"Join Server",
		"Server Hoster",
		"Studio",
		"Player Profile",
		"Settings",
		"Favorites",
		"Recently Joined",
		"Help",
		"Exit"
	};

	/** ANSI color constants. */
	private static final String RESET   = "\033[0m";
	private static final String BOLD    = "\033[1m";
	private static final String RED     = "\033[31m";
	private static final String GREEN   = "\033[32m";
	private static final String YELLOW  = "\033[33m";
	private static final String BLUE    = "\033[34m";
	private static final String MAGENTA = "\033[35m";
	private static final String CYAN    = "\033[36m";
	private static final String WHITE   = "\033[37m";

	/** Application state for the menu loop. */
	private static boolean running = true;

	/**
	 * Entry point: starts the CLI event loop.
	 *
	 * @args command-line arguments (not used; the CLI is interactive)
	 */
	public static void main(String[] args) {
		while (running) {
			// Clear screen with a simple border
			System.out.print("\033[2J\033[H"); // clear screen + home cursor

			// Header
			System.out.println("  ╔════════════════════════════════════════════╗");
			System.out.println("  ║                EARTHFLAX v0.1                ║");
			System.out.println("  ╚════════════════════════════════════════════╝");
			System.out.println();

			// Menu items - highlight first item (no selection cycling needed;
			// user presses a number key or letter)
			for (int i = 0; i < MAIN_MENU.length; i++) {
				String label = MAIN_MENU[i];
				if (i == 0) {
					System.out.print("  ║ > " + BOLD + CYAN + label + RESET);
					int pad = 35 - label.length();
					for (int p = 0; p < pad; p++) System.out.print(" ");
					System.out.println(" " + CYAN + "║" + RESET);
				} else {
					System.out.print("  ║   " + label);
					int pad = 35 - label.length();
					for (int p = 0; p < pad; p++) System.out.print(" ");
					System.out.println(" ║");
				}
			}
			System.out.println();
			System.out.println("  Use number keys 1-" + MAIN_MENU.length + " or letter shortcuts, Enter to confirm, 'q' to quit.");
			System.out.print("  Your choice: ");

			java.io.Console con = System.console();
			String line;
			if (con == null) {
				// Fallback: use Scanner if no console (e.g., IDE run or redirected stdin)
				// (no close(): closing would also close System.in for the next loop)
				java.util.Scanner sc = new java.util.Scanner(System.in);
				line = sc.nextLine().trim();
			} else {
				line = con.readLine().trim();
			}

			processChoice(line);
		}

		System.out.println("  " + GREEN + "Goodbye!" + RESET);
	}

	/**
	 * Processes a user choice string and performs the corresponding action.
	 * Updates the running flag if Exit is chosen.
	 *
	 * @line the raw input line from the user
	 */
	private static void processChoice(String line) {
		String trimmed = line.toLowerCase().trim();

		// Number keys 1-12 for direct selection
		if (trimmed.matches("[0-9]+")) {
			int num = Integer.parseInt(trimmed);
			if (num >= 1 && num <= MAIN_MENU.length) {
				handleMenuSelection(num - 1);
				if (num == MAIN_MENU.length) {
					running = false;
				}
			} else {
				System.out.println("  " + RED + "Error: pick a number between 1 and " + MAIN_MENU.length + "." + RESET);
			}
			return;
		}

		// Letter shortcuts
		if (trimmed.equals("p") || trimmed.equals("play")) {
			handleMenuSelection(0);
		} else if (trimmed.equals("b") || trimmed.equals("browser")
				|| trimmed.equals("gb") || trimmed.equals("gamebrowser")) {
			handleMenuSelection(1); // Game Browser
		} else if (trimmed.equals("sb") || trimmed.equals("serverbrowser")) {
			handleMenuSelection(2); // Server Browser
		} else if (trimmed.equals("j") || trimmed.equals("join")) {
			handleMenuSelection(3); // Join Server
		} else if (trimmed.equals("h") || trimmed.equals("host")) {
			handleMenuSelection(4); // Server Hoster
		} else if (trimmed.equals("sp") || trimmed.equals("studio")) {
			handleMenuSelection(5);
		} else if (trimmed.equals("pp") || trimmed.equals("profile")) {
			handleMenuSelection(6);
		} else if (trimmed.equals("st") || trimmed.equals("settings")) {
			handleMenuSelection(7);
		} else if (trimmed.equals("fa") || trimmed.equals("favorites")) {
			handleMenuSelection(8);
		} else if (trimmed.equals("rj") || trimmed.equals("recent")) {
			handleMenuSelection(9);
		} else if (trimmed.equals("hl") || trimmed.equals("help")) {
			handleMenuSelection(10);
		} else if (trimmed.equals("e") || trimmed.equals("exit") || trimmed.equals("q")) {
			running = false;
		} else {
			// Unknown command - show error and wait briefly
			System.out.println("  " + RED + "Error: unknown command. Press Enter to continue." + RESET);
			try {
				Thread.sleep(1000);
			} catch (InterruptedException ignored) {
			}
		}
	}

	/**
	 * Handles a menu selection by launching the corresponding subsystem
	 * as a child JVM process via {@link JavaProcess}, then returns to the
	 * main menu when the child process exits.
	 *
	 * @param index the zero-based menu index
	 */
	private static void handleMenuSelection(int index) {
		String mainClass;
		if (index == 0) { // Play -> Game client
			mainClass = "com.earthflax.game.GameMain";
			System.out.println("  " + GREEN + "Launching Game client..." + RESET);
		} else if (index == 1) { // Game Browser
			mainClass = "com.earthflax.game.GameBrowser";
			System.out.println("  " + CYAN + "Opening Game Browser..." + RESET);
		} else if (index == 2) { // Server Browser
			mainClass = "com.earthflax.server.ServerBrowser";
			System.out.println("  " + CYAN + "Opening Server Browser..." + RESET);
		} else if (index == 3) { // Join Server
			mainClass = "com.earthflax.cli.JoinServerCli";
			System.out.println("  " + YELLOW + "Join Server prompt (IP/Port/DNS-SRV)..." + RESET);
		} else if (index == 4) { // Server Hoster
			mainClass = "com.earthflax.server.ServerHosterCli";
			System.out.println("  " + YELLOW + "Server Hoster: create/start/stop/restart..." + RESET);
		} else if (index == 5) { // Studio
			mainClass = "com.earthflax.studio.StudioMain";
			System.out.println("  " + MAGENTA + "Launching Studio editor..." + RESET);
		} else if (index == 6) { // Player Profile
			mainClass = "com.earthflax.common.identity.PlayerProfileCli";
			System.out.println("  " + MAGENTA + "Player Profile management..." + RESET);
		} else if (index == 7) { // Settings
			mainClass = "com.earthflax.common.settings.SettingsCli";
			System.out.println("  " + CYAN + "Settings editor..." + RESET);
		} else if (index == 8) { // Favorites
			mainClass = "com.earthflax.common.networking.BookmarksCli";
			System.out.println("  " + CYAN + "Favorites manager..." + RESET);
		} else if (index == 9) { // Recently Joined
			mainClass = "com.earthflax.common.networking.RecentCli";
			System.out.println("  " + CYAN + "Recently joined servers list..." + RESET);
		} else if (index == 10) { // Help
			mainClass = "com.earthflax.cli.HelpCmd";
			System.out.println("  " + YELLOW + "Help display..." + RESET);
		} else if (index == 11) { // Exit
			System.out.println("  " + RED + "Goodbye!" + RESET);
			return;
		} else {
			System.out.println("  " + RED + "Error: unexpected menu index " + index + RESET);
			return;
		}

		// Launch the child process using the current JVM's java.home + classpath
		try {
			Process proc = JavaProcess.launch(mainClass, List.of());
			proc.waitFor();
			System.out.println("  Child process exited.");
			int exitCode = proc.exitValue();
			System.out.println("  Exit code: " + exitCode);
			// Small delay so the user sees the exit message
			Thread.sleep(500);
		} catch (IOException e) {
			System.out.println("  " + RED + "Error launching: " + e.getMessage() + RESET);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			System.out.println("  " + RED + "Launch interrupted." + RESET);
		}
	}
}
