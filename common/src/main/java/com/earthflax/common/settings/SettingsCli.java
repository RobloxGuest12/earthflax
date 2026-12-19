package com.earthflax.common.settings;

import com.earthflax.common.paths.EarthflaxPaths;

import java.io.IOException;
import java.util.Scanner;

/**
 * Interactive editor for {@link PlayerSettings}. Plain text, no dependency on
 * the game/server/studio/engine modules, so it also works in offline builds.
 */
public final class SettingsCli {

	private SettingsCli() {
	}

	public static void main(String[] args) {
		EarthflaxPaths paths;
		try {
			paths = EarthflaxPaths.userOrThrow();
		} catch (IOException e) {
			System.out.println("Could not open the data directory: " + e.getMessage());
			return;
		}

		PlayerSettings s = new PlayerSettings(paths).load();
		Scanner in = new Scanner(System.in);
		System.out.println("SETTINGS  (" + paths.settingsFile() + ")");

		while (true) {
			printMenu(s);
			System.out.print("choice> ");
			if (!in.hasNextLine()) {
				break;
			}
			String choice = in.nextLine().trim();
			switch (choice) {
				case "1" -> {
					int v = promptInt(in, "Camera mode (0 first / 1 third): ");
					if (v == 0 || v == 1) {
						s.setCameraMode(v);
					} else {
						System.out.println("Use 0 or 1.");
					}
				}
				case "2" -> s.setInvertY(promptBool(in, "Invert mouse Y: "));
				case "3" -> {
					int v = promptInt(in, "Mouse sensitivity (1-100): ");
					if (v > 0) {
						s.setMouseSensitivity(v);
					}
				}
				case "4" -> {
					int v = promptInt(in, "View distance in blocks (20-400): ");
					if (v > 0) {
						s.setViewDistanceBlocks(v);
					}
				}
				case "5" -> {
					String v = in.nextLine().trim();
					if (!v.isEmpty()) {
						s.setDefaultWorld(v);
					}
				}
				case "6" -> s.setShowGrid(promptBool(in, "Show grid: "));
				case "7" -> {
					int v = promptInt(in, "Grid snap size in studs (1-8): ");
					if (v > 0) {
						s.setGridSnapSize(v);
					}
				}
				case "8" -> {
					int v = promptInt(in, "Render quality (0 low / 1 medium / 2 high): ");
					if (v >= 0 && v <= 2) {
						s.setRenderQuality(v);
					}
				}
				case "9" -> s.setShadows(promptBool(in, "Shadows: "));
				case "10" -> {
					int v = promptInt(in, "Day/night cycle in minutes (0 = fixed day): ");
					if (v >= 0) {
						s.setDayNightCycleSpeedMinutes(v);
					}
				}
				case "11" -> {
					int v = promptInt(in, "Music volume (0-100): ");
					if (v >= 0) {
						s.setMusicVolume(v);
					}
				}
				case "12" -> {
					int v = promptInt(in, "SFX volume (0-100): ");
					if (v >= 0) {
						s.setSfxVolume(v);
					}
				}
				case "13" -> {
					int v = promptInt(in, "Connect timeout seconds (1-120): ");
					if (v > 0) {
						s.setConnectTimeoutSeconds(v);
					}
				}
				case "14" -> s.setAllowPublicServerDiscovery(
					promptBool(in, "Allow public server discovery: "));
				case "15" -> s.setColoredOutput(promptBool(in, "Colored CLI output: "));
				case "0", "s" -> {
					try {
						s.save();
						System.out.println("Settings saved to " + paths.settingsFile());
					} catch (IOException e) {
						System.out.println("Save failed: " + e.getMessage());
					}
					return;
				}
				case "x" -> {
					System.out.println("Discarding changes.");
					return;
				}
				default -> System.out.println("Unknown choice: " + choice);
			}
		}
	}

	private static void printMenu(PlayerSettings s) {
		System.out.println();
		System.out.println("  1) camera mode      " + s.cameraMode());
		System.out.println("  2) invert mouse Y   " + s.invertY());
		System.out.println("  3) mouse sensitivity " + s.mouseSensitivity());
		System.out.println("  4) view distance    " + s.viewDistanceBlocks() + " blocks");
		System.out.println("  5) default world    " + s.defaultWorld());
		System.out.println("  6) show grid        " + s.showGrid());
		System.out.println("  7) grid snap        " + s.gridSnapSize() + " studs");
		System.out.println("  8) render quality   " + s.renderQuality());
		System.out.println("  9) shadows          " + s.shadows());
		System.out.println(" 10) day/night speed  " + s.dayNightCycleSpeedMinutes() + " min");
		System.out.println(" 11) music volume     " + s.musicVolume());
		System.out.println(" 12) sfx volume       " + s.sfxVolume());
		System.out.println(" 13) connect timeout  " + s.connectTimeoutSeconds() + " s");
		System.out.println(" 14) public discovery " + s.allowPublicServerDiscovery());
		System.out.println(" 15) colored output   " + s.coloredOutput());
		System.out.println("  0) save & exit      x) discard & exit");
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

	private static boolean promptBool(Scanner in, String label) {
		System.out.print(label + " (y/n): ");
		String v = in.hasNextLine() ? in.nextLine().trim().toLowerCase() : "n";
		return v.startsWith("y");
	}
}
