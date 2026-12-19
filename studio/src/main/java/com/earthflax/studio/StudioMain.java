package com.earthflax.studio;

import com.earthflax.common.identity.IdentityStore;
import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.launch.JavaProcess;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.project.ProjectFile;
import com.earthflax.common.gameplay.GameMode;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.WorldIO;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Scanner;

/**
 * earthflax Studio: open or create an {@code .efx} project, place / edit /
 * delete bricks, edit terrain, spawn and checkpoints via the 3D OpenGL
 * interactive viewport or console, then save and playtest by launching the
 * game client.
 */
public final class StudioMain {

	private StudioMain() {
	}

	public static void main(String[] args) {
		EarthflaxPaths paths;
		try {
			paths = EarthflaxPaths.userOrThrow();
		} catch (IOException e) {
			System.out.println("Could not open the data directory: " + e.getMessage());
			return;
		}

		// Author identity (optional; load() never throws, a corrupt file just
		// returns null so the project is created without an author).
		PlayerIdentity me = new IdentityStore(paths).load();
		String authorName = me != null ? me.displayName() : "";
		String authorId = me != null ? String.valueOf(me.playerId()) : "";

		// Project selection.
		ProjectFile project = pickProject(paths, authorName, authorId);
		if (project == null) {
			return;
		}

		Path file = paths.projectsDir().resolve(ProjectFile.slugify(project.name()) + ".efx");
		StudioModel model = StudioModel.wrap(paths, file, project, false);

		Scanner in = new Scanner(System.in);
		System.out.println("STUDIO  (" + project.name() + ", " + project.gameMode() + " mode)");
		System.out.println("Working file: " + file);

		while (true) {
			printWorldSummary(model);
			System.out.println();
			System.out.println("  brick    1) place      2) delete       3) rotate");
			System.out.println("             4) resize     5) recolor      6) material");
			System.out.println("  terrain  7) raise/lower 8) flatten")
			;
			System.out.println("  spawn    9) set        10) rotate");
			System.out.println("  checkpnt 11) add       12) remove");
			System.out.println("  draft    13) shape     14) color       15) grid snap");
			System.out.println("  meta     16) name      17) game mode   18) baseplate color");
			System.out.println("  edit     u) undo       s) save        p) playtest");
			System.out.println("            q) quit (without saving)  /  save-then-quit via s then q");
			System.out.println("            v) open 3D viewport");
			System.out.print("choice> ");
			if (!in.hasNextLine()) {
				break;
			}
			String choice = in.nextLine().trim();
			doChoice(model, choice, in, paths);
			if ("q".equals(choice) || "x".equals(choice)) {
				System.out.println("Closed " + project.name() + "." + (model.dirty() ? " (unsaved changes remain)" : ""));
				return;
			}
		}
	}

	private static void doChoice(StudioModel model, String choice, Scanner in, EarthflaxPaths paths) {
		switch (choice) {
			case "1" -> placeBrick(model, in);
			case "2" -> {
				int id = promptInt(in, "Brick id to delete: ");
				System.out.println(model.deleteBrick(id) ? "Deleted." : "No such brick.");
			}
			case "3" -> {
				int id = promptInt(in, "Brick id to rotate: ");
				int delta = promptInt(in, "Quarter turns (+1 / -1): ");
				System.out.println(model.rotateBrick(id, delta) ? "Rotated." : "No such brick or invalid.");
			}
			case "4" -> {
				int id = promptInt(in, "Brick id to resize: ");
				int axis = promptInt(in, "Axis (0 x / 1 y / 2 z): ");
				float factor = promptFloat(in, "Scale factor (e.g. 1.5): ");
				System.out.println(model.resizeBrick(id, axis, factor) ? "Resized." : "No such brick or out of range.");
			}
			case "5" -> {
				int id = promptInt(in, "Brick id to recolor: ");
				int color = promptRgb(in, "New color index (palette) : ");
				System.out.println(model.setBrickColor(id, StudioAssets.paletteColor(color))
					? "Recolored." : "No such brick.");
			}
			case "6" -> {
				int id = promptInt(in, "Brick id to change material on: ");
				int delta = promptInt(in, "Material step (+1 / -1): ");
				System.out.println(model.cycleBrickMaterial(id, delta) ? "Material changed." : "No such brick.");
			}
			case "7" -> {
				float x = promptFloat(in, "World x: ");
				float z = promptFloat(in, "World z: ");
				int delta = promptInt(in, "Raise (+) / lower (-): ");
				System.out.println(model.editTerrainAt(x, z, delta) ? "Terrain edited." : "Not in terrain range.");
			}
			case "8" -> System.out.println(model.flattenTerrain() ? "Flattened." : "Terrain is not enabled.");
			case "9" -> {
				float x = promptFloat(in, "x: ");
				float y = promptFloat(in, "y: ");
				float z = promptFloat(in, "z: ");
				float yaw = promptFloat(in, "yaw (degrees): ");
				System.out.println(model.setSpawn(x, y, z, yaw) ? "Spawn set." : "Invalid spawn position.");
			}
			case "10" -> {
				float delta = promptFloat(in, "Rotate spawn by (degrees): ");
				System.out.println(model.rotateSpawn(delta) ? "Spawn rotated." : "No spawn to rotate.");
			}
			case "11" -> {
				float x = promptFloat(in, "x: ");
				float y = promptFloat(in, "y: ");
				float z = promptFloat(in, "z: ");
				System.out.println(model.addCheckpoint(x, y, z) ? "Checkpoint added." : "At capacity or invalid.");
			}
			case "12" -> {
				int idx = promptInt(in, "Checkpoint index: ");
				System.out.println(model.removeCheckpoint(idx) ? "Removed." : "No such checkpoint.");
			}
			case "13" -> {
				System.out.println("Shapes: " + StudioAssets.SHAPES.stream().map(StudioAssets.Shape::name).toList());
				System.out.println("Current: " + model.shape().name());
				int delta = promptInt(in, "Cycle shape (+1 / -1): ");
				model.cycleShape(delta);
				System.out.println("Now: " + model.shape().name());
			}
			case "14" -> {
				System.out.println("Palette: " + List.of(StudioAssets.PALETTE_NAMES));
				System.out.println("Current: " + model.colorLabel() + " " + StudioAssets.hex(model.currentColor()));
				int delta = promptInt(in, "Cycle color (+1 / -1): ");
				model.cycleColor(delta);
				System.out.println("Now: " + model.colorLabel() + " " + StudioAssets.hex(model.currentColor()));
			}
			case "15" -> {
				float snap = promptFloat(in, "Grid snap (0.5 / 1 / 2 / 4): ");
				model.setGridSnap(snap);
				System.out.println("Grid snap = " + model.gridSnap());
			}
			case "16" -> {
				String name = in.nextLine().trim();
				if (!name.isEmpty()) {
					model.setProjectName(name);
					System.out.println("Name set to '" + model.project().name() + "'.");
				}
			}
			case "17" -> {
				System.out.println("Game modes: " + java.util.Arrays.stream(GameMode.values())
					.map(GameMode::id).toList());
				System.out.println("Current: " + model.project().gameMode());
				int delta = promptInt(in, "Cycle game mode (+1 / -1): ");
				model.cycleGameMode(delta);
				System.out.println("Now: " + model.project().gameMode());
			}
			case "18" -> {
				int color = promptRgb(in, "Baseplate color index (palette): ");
				System.out.println(model.setBaseplateColor(StudioAssets.paletteColor(color))
					? "Baseplate recolored." : "Invalid color.");
			}
			case "u" -> System.out.println(model.undo() ? "Undid last action." : "Nothing to undo.");
			case "s" -> save(model, in, paths);
			case "p" -> playtest(model, in, paths);
			case "v" -> {
				try {
					System.out.println("Opening 3D viewport...");
					new StudioViewport(model).run();
					System.out.println("Viewport closed; returning to console.");
				} catch (Exception e) {
					System.err.println("Viewport error: " + e.getMessage());
				}
			}
			case "q", "x" -> {
				// handled by the caller after doChoice returns
			}
			default -> System.out.println("Unknown choice: " + choice);
		}
	}

	/** Places a brick at a typed coordinate using the current draft tool settings. */
	private static void placeBrick(StudioModel model, Scanner in) {
		float x = promptFloat(in, "x: ");
		float z = promptFloat(in, "z: ");
		float ground = model.world().groundHeightAt(x, z);
		if (Float.isNaN(ground)) {
			System.out.println("Outside the baseplate; cannot place there.");
			return;
		}
		// A GROUND-kind hit tells StudioAssets.draft to rest the shape on the surface.
		StudioRaycast.Hit hit = new StudioRaycast.Hit(StudioRaycast.Kind.GROUND, null, -1, x, ground, z, 0f, 1f, 0f, 0f);
		Brick draft = model.previewDraft(hit);
		if (draft == null) {
			System.out.println("Cannot place here with the current draft settings.");
			return;
		}
		System.out.println("Placing " + StudioAssets.describe(draft));
		System.out.println(model.placeBrick(draft) ? "Placed." : "Placement rejected.");
	}

	private static void save(StudioModel model, Scanner in, EarthflaxPaths paths) {
		try {
			model.save();
			System.out.println("Saved " + model.file() + ".");
		} catch (IOException e) {
			System.out.println("Could not save: " + e.getMessage());
		}
	}

	/** Exports the current world to a temporary .efworld and launches the game client on it. */
	private static void playtest(StudioModel model, Scanner in, EarthflaxPaths paths) {
		try {
			Path tempWorld = Files.createTempFile("earthflax-playtest-", ".efworld");
			WorldIO.save(tempWorld, model.world());
			System.out.println("Playtesting '" + model.project().name() + "' in the game client ...");
			JavaProcess.launch("com.earthflax.game.GameMain",
				List.of("--world", tempWorld.toString(), "--nosave")).waitFor();
		} catch (IOException e) {
			System.out.println("Could not playtest: " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** New / open a project from the projects directory. */
	private static ProjectFile pickProject(EarthflaxPaths paths, String authorName, String authorId) {
		ProjectFile project;
		try {
			List<Path> existing = ProjectFile.list(paths.projectsDir());
			ProjectFile selected = promptProjectPicker(existing, authorName, authorId);
			if (selected == null) {
				return null;
			}
			project = selected;
		} catch (IOException e) {
			System.out.println("Could not list projects: " + e.getMessage());
			return null;
		}
		return project;
	}

	private static ProjectFile promptProjectPicker(List<Path> existing, String authorName, String authorId)
		throws IOException {
		Scanner in = new Scanner(System.in);
		System.out.println("STUDIO: pick a project");
		System.out.println("  n) new project");
		for (int i = 0; i < existing.size(); i++) {
			System.out.printf("  %2d) open %-32s (%s)%n", i,
				existing.get(i).getFileName().toString(), ProjectFile.load(existing.get(i)).gameMode());
		}
		System.out.print("choice> ");
		if (!in.hasNextLine()) {
			return null;
		}
		String choice = in.nextLine().trim();
		if (choice.equalsIgnoreCase("n")) {
			System.out.print("Project name> ");
			String projName = in.nextLine().trim();
			if (projName.isEmpty()) {
				projName = "Untitled Game";
			}
			System.out.println("Creating new project '" + projName + "'.");
			return ProjectFile.create(projName, authorName, authorId, null);
		}
		int idx;
		try {
			idx = Integer.parseInt(choice);
		} catch (NumberFormatException e) {
			System.out.println("Invalid choice: " + choice);
			return null;
		}
		if (idx < 0 || idx >= existing.size()) {
			System.out.println("No such project at index " + idx + ".");
			return null;
		}
		Path file = existing.get(idx);
		ProjectFile p = ProjectFile.load(file);
		System.out.println("Opened '" + p.name() + "'.");
		return p;
	}

	private static void printWorldSummary(StudioModel model) {
		var world = model.world();
		System.out.println();
		System.out.println("  world   " + world.name() + "  (" + world.size() + "x" + world.size() + ", "
			+ world.brickCount() + " bricks, " + world.checkpoints().size() + " checkpoints)");
		System.out.println("  spawn   " + world.spawn());
		if (model.dirty()) {
			System.out.println("  status  UNSAVED CHANGES");
		}
	}

	// ---- small prompt helpers ----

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

	private static float promptFloat(Scanner in, String label) {
		System.out.print(label);
		String s = in.hasNextLine() ? in.nextLine().trim() : "";
		try {
			return s.isEmpty() ? -1f : Float.parseFloat(s);
		} catch (NumberFormatException e) {
			return -1f;
		}
	}

	private static int promptRgb(Scanner in, String label) {
		return promptInt(in, label + " (" + "0-" + (StudioAssets.PALETTE.length - 1) + "): ");
	}
}
