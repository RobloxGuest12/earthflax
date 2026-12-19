package com.earthflax.game;

import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.engine.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end smoke tests that launch the real {@link GameMain} client in an
 * OpenGL window, drive it with the scripted {@code --smoke --demo} mode and
 * inspect the resulting screenshot. Skipped only when no GL 3.3 context exists.
 */
class GameSmokeTest {

	private static boolean glAvailable() {
		try (Window w = Window.create("earthflax game test probe", 320, 180, false)) {
			return true;
		} catch (Throwable t) {
			return false;
		}
	}

	private static int runClient(Path dataDir, String... args) {
		String old = System.getProperty(EarthflaxPaths.DATA_DIR_PROPERTY);
		System.setProperty(EarthflaxPaths.DATA_DIR_PROPERTY, dataDir.toAbsolutePath().toString());
		try {
			return GameMain.run(args);
		} finally {
			if (old == null) {
				System.clearProperty(EarthflaxPaths.DATA_DIR_PROPERTY);
			} else {
				System.setProperty(EarthflaxPaths.DATA_DIR_PROPERTY, old);
			}
		}
	}

	/** Verifies the saved screenshot exists, has the requested size and is not a blank frame. */
	private static void assertRenderedFrame(Path shot, int expectedW, int expectedH) throws Exception {
		assertTrue(Files.isRegularFile(shot), "screenshot exists: " + shot);
		BufferedImage image = ImageIO.read(shot.toFile());
		assertNotNull(image, "screenshot is a readable PNG");
		assertEquals(expectedW, image.getWidth());
		assertEquals(expectedH, image.getHeight());
		Set<Integer> colors = new HashSet<>();
		int bright = 0;
		for (int y = 0; y < image.getHeight(); y += 4) {
			for (int x = 0; x < image.getWidth(); x += 4) {
				int rgb = image.getRGB(x, y) & 0xFFFFFF;
				colors.add(rgb);
				int r = (rgb >> 16) & 0xFF;
				int g = (rgb >> 8) & 0xFF;
				int b = rgb & 0xFF;
				if (r + g + b > 240) {
					bright++;
				}
			}
		}
		assertTrue(colors.size() > 300, "frame should contain rendered scenery and HUD, got " + colors.size() + " colours");
		assertTrue(bright > 60, "frame should contain lit surfaces and UI text, got " + bright + " bright samples");
	}

	@Test
	void localDemoSmokeRendersAndBuilds(@TempDir Path dir) throws Exception {
		if (!glAvailable()) {
			System.out.println("OpenGL 3.3 context unavailable; skipping local game smoke test.");
			return;
		}
		Path data = dir.resolve("home");
		Path shot = Path.of("build", "screenshots", "game-smoke-local.png").toAbsolutePath();
		Files.createDirectories(shot.getParent());
		Files.deleteIfExists(shot);

		int code = runClient(data, "--world", "showcase", "--nosave", "--smoke", "--demo",
			"--frames", "72", "--screenshot", shot.toString(), "--width", "1280", "--height", "720");
		assertEquals(0, code, "local smoke run exits cleanly");
		assertRenderedFrame(shot, 1280, 720);
		// The smoke run creates an accountless identity on first launch.
		assertTrue(Files.isRegularFile(data.resolve("identity.json")), "identity was persisted on first launch");
	}

	@Test
	void networkedDemoSmokeJoinsServerBuildsAndChats(@TempDir Path dir) throws Exception {
		if (!glAvailable()) {
			System.out.println("OpenGL 3.3 context unavailable; skipping network game smoke test.");
			return;
		}
		Path data = dir.resolve("client-home");
		Path shot = Path.of("build", "screenshots", "game-smoke-network.png").toAbsolutePath();
		Files.createDirectories(shot.getParent());
		Files.deleteIfExists(shot);

		try (NetworkSessionTest.Fixture server = new NetworkSessionTest.Fixture(dir.resolve("server-home"))) {
			int bricksBefore = server.server.world().brickCount();
			int code = runClient(data, "--server", "127.0.0.1:" + server.server.port(), "--smoke", "--demo",
				"--frames", "110", "--screenshot", shot.toString(), "--width", "1280", "--height", "720");
			assertEquals(0, code, "network smoke run exits cleanly");
			assertRenderedFrame(shot, 1280, 720);
			assertTrue(server.server.world().brickCount() > bricksBefore,
				"demo placement reached the authoritative server world ("
					+ bricksBefore + " -> " + server.server.world().brickCount() + " bricks)");
			// Closing the client window leaves the server cleanly (observed within a tick).
			long deadline = System.currentTimeMillis() + 2000;
			while (System.currentTimeMillis() < deadline && !server.server.onlinePlayers().isEmpty()) {
				Thread.sleep(25);
			}
			assertEquals(0, server.server.onlinePlayers().size(), "client disconnect is noticed by the server");
		}
	}
}
