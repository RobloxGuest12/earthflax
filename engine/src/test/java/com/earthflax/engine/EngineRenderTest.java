package com.earthflax.engine;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;
import com.earthflax.common.world.WorldTemplates;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless-ish smoke tests: pure math tests always run, while the OpenGL
 * tests create a real window and are skipped only when no display/OpenGL 3.3
 * context is available.
 */
class EngineRenderTest {

	static boolean glAvailable() {
		try (Window w = Window.create("earthflax engine test probe", 320, 180, false)) {
			return true;
		} catch (Throwable t) {
			return false;
		}
	}

	// ------------------------------------------------------------------
	// Pure math tests
	// ------------------------------------------------------------------

	@Test
	void dayNightCycleProducesSensibleLighting() {
		DayNightCycle.Lighting noon = DayNightCycle.compute(12f);
		DayNightCycle.Lighting midnight = DayNightCycle.compute(0f);
		DayNightCycle.Lighting sunrise = DayNightCycle.compute(6f);

		assertFalse(noon.night());
		assertTrue(midnight.night());
		assertFalse(sunrise.night());
		assertTrue(noon.towardLight().y() > 0.5f, "sun is high at noon");
		assertTrue(noon.ambient().x > midnight.ambient().x, "noon ambient is brighter than midnight");
		assertTrue(noon.lightColor().x > midnight.lightColor().x, "sun light is stronger than moonlight");
		assertTrue(noon.zenith().z > noon.zenith().x, "daytime sky is blue");
		assertEquals(0.999f, noon.towardLight().length(), 0.01f, "light direction is normalized");
		assertEquals(0.999f, midnight.towardLight().length(), 0.01f, "moon direction is normalized");
		// Warm horizon at sunrise/sunset compared to noon.
		DayNightCycle.Lighting dusk = DayNightCycle.compute(18.2f);
		assertTrue(dusk.horizon().x - dusk.horizon().z > noon.horizon().x - noon.horizon().z,
			"horizon is warmer near sunset");
		// Time wraps.
		DayNightCycle.Lighting wrapped = DayNightCycle.compute(36f);
		assertEquals(noon.zenith().x, wrapped.zenith().x, 1e-6f);
		assertTrue(noon.shadowStrength() > 0f && noon.shadowStrength() < 1f);
	}

	@Test
	void proceduralTexturesAreOpaqueAndVaried() {
		for (int[] px : new int[][] {
			ProceduralTextures.studs(64), ProceduralTextures.plastic(64), ProceduralTextures.grass(64),
			ProceduralTextures.wood(64), ProceduralTextures.metal(64), ProceduralTextures.sand(64),
			ProceduralTextures.water(64)
		}) {
			assertEquals(64 * 64, px.length);
			Set<Integer> values = new HashSet<>();
			for (int p : px) {
				assertEquals(0xFF, (p >>> 24) & 0xFF, "textures are opaque grayscale");
				int r = (p >> 16) & 0xFF;
				assertEquals(r, (p >> 8) & 0xFF);
				assertEquals(r, p & 0xFF);
				values.add(p);
			}
			assertTrue(values.size() > 12, "procedural texture should have visible detail");
		}
	}

	// ------------------------------------------------------------------
	// OpenGL tests
	// ------------------------------------------------------------------

	@Test
	void rendererDrawsWorldCharactersSkyAndUi() throws Exception {
		if (!glAvailable()) {
			System.out.println("OpenGL 3.3 context unavailable; skipping renderer smoke test.");
			return;
		}
		// Written inside the module build folder so developers (and CI artefacts) can inspect it.
		Path shot = Path.of("build", "screenshots", "engine-smoke.png");
		int width = 960;
		int height = 540;
		try (Window window = Window.create("earthflax engine smoke test", width, height, false);
			 WorldRenderer worldRenderer = new WorldRenderer(WorldTemplates.showcase());
			 CharacterRenderer characters = new CharacterRenderer();
			 SkyRenderer sky = new SkyRenderer();
			 OutlineRenderer outlines = new OutlineRenderer();
			 UiRenderer ui = new UiRenderer();
			 AudioEngine audio = new AudioEngine()) {

			assertTrue(window.width() > 0 && window.height() > 0);
			window.pollEvents();
			int fbw = window.width();
			int fbh = window.height();

			WorldData world = worldRenderer.world();
			SpawnPoint spawn = world.spawn();
			Camera camera = new Camera();
			camera.aspect = (float) fbw / fbh;
			camera.position.set(spawn.x(), spawn.y() + 9f, spawn.z() + 22f);
			camera.yaw = spawn.yaw();
			camera.pitch = -12f;
			camera.update();

			RenderContext ctx = worldRenderer.context(camera, world.timeOfDay(), true);

			GL11.glViewport(0, 0, fbw, fbh);
			GL11.glClearColor(0f, 0f, 0f, 1f);
			GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);

			sky.render(camera, ctx.lighting());
			worldRenderer.render(ctx);

			// Draw three avatars with different outfits in front of the camera.
			Vector3f forward = camera.forward();
			Vector3f right = camera.right();
			Vector3f base = new Vector3f(spawn.x(), spawn.y(), spawn.z());
			characters.begin(ctx);
			AvatarConfig outfitA = new AvatarConfig();
			outfitA.setFace("smile");
			characters.render(new Vector3f(base).add(right.x() * -5f, 0f, right.z() * -5f).add(forward.x() * 6f, 0f, forward.z() * 6f), 180f + spawn.yaw(), 0f, outfitA, PlayerState.FLAG_ON_GROUND | PlayerState.FLAG_MOVING, 0.9f);

			AvatarConfig outfitB = new AvatarConfig();
			outfitB.setTorso("D9482B");
			outfitB.setLegs("3B3F4A");
			outfitB.setHead("8D5524");
			outfitB.setArms("8D5524");
			outfitB.setFace("shades");
			outfitB.setShirt("jacket");
			outfitB.setPants("jeans");
			outfitB.setHat("tophat");
			outfitB.setAccessory("scarf");
			characters.render(new Vector3f(base).add(forward.x() * 8f, 0f, forward.z() * 8f),
				20f, 0f, outfitB, PlayerState.FLAG_ON_GROUND, 0f);

			AvatarConfig outfitC = new AvatarConfig();
			outfitC.setTorso("28A36A");
			outfitC.setLegs("C9A24B");
			outfitC.setHead("F1C27D");
			outfitC.setArms("F1C27D");
			outfitC.setFace("wink");
			outfitC.setShirt("stripe");
			outfitC.setPants("shorts");
			outfitC.setHat("crown");
			outfitC.setAccessory("backpack");
			characters.render(new Vector3f(base).add(right.x() * 6f, 2.5f, right.z() * 6f).add(forward.x() * 7f, 0f, forward.z() * 7f),
				-140f, -15f, outfitC, PlayerState.FLAG_MOVING, 2.2f);
			characters.end();

			outlines.begin(camera);
			outlines.drawBox(base.x(), base.y() + 1f, base.z() + 3f, 2f, 2f, 2f, 0xFFFFE04A);
			outlines.end();

			// UI pass.
			ui.begin(fbw, fbh);
			ui.panel(20f, 20f, Math.min(430f, fbw * 0.45f), 86f, 0xD0141826, 0xFF5A7BD6);
			ui.textShadow(34f, 30f, "EARTHFLAX ENGINE SMOKE", 0xFFFFFFFF, 1.0f);
			ui.textShadow(34f, 64f, "World: " + world.name() + "  Bricks: " + world.brickCount(), 0xFF9FF28C, 0.8f);
			float tw = ui.textWidth("abcdefghijklmnopqrstuvwxyz 0123456789 !?", 0.8f);
			ui.rect(32f, 104f, tw + 16f, 30f, 0xB0203040);
			ui.text(40f, 104f, "abcdefghijklmnopqrstuvwxyz 0123456789 !?", 0xFFFFE9A8, 0.8f);
			ui.rectVertical(fbw * 0.5f, fbh - 120f, 180f, 14f, 0xFF44DD88, 0x22FFFFFF);
			ui.end();

			String glError = Gl.error("smoke frame");
			assertNull(glError, glError);

			Screenshot.saveBackBuffer(fbw, fbh, shot);
			window.swapBuffers();

			assertTrue(Files.isRegularFile(shot));
			BufferedImage image = ImageIO.read(shot.toFile());
			assertNotNull(image);
			assertEquals(fbw, image.getWidth());
			assertEquals(fbh, image.getHeight());

			// The frame must not be blank/black: check colour variety and bright pixels.
			Set<Integer> colors = new HashSet<>();
			int bright = 0;
			int skyBlue = 0;
			for (int y = 0; y < image.getHeight(); y += 3) {
				for (int x = 0; x < image.getWidth(); x += 3) {
					int rgb = image.getRGB(x, y) & 0xFFFFFF;
					colors.add(rgb);
					int r = (rgb >> 16) & 0xFF;
					int g = (rgb >> 8) & 0xFF;
					int b = rgb & 0xFF;
					if (r + g + b > 180) {
						bright++;
					}
					if (b > r + 20 && b > 90) {
						skyBlue++;
					}
				}
			}
			assertTrue(colors.size() > 400, "rendered frame should contain many shades, got " + colors.size());
			assertTrue(bright > 200, "frame should contain lit geometry and UI, got " + bright);
			assertTrue(skyBlue > 50, "sky or water should contribute blue pixels, got " + skyBlue);

			// No GL errors after the whole frame.
			assertNull(Gl.error("post frame"), "OpenGL error after rendering");

			// Audio engine may or may not have a device; calls must be safe either way.
			audio.play("place");
			audio.play("click");
			audio.play("does-not-exist");

			// Camera projection helper.
			Vector3f screen = new Vector3f();
			assertTrue(camera.worldToScreen(new Vector3f(camera.position).add(forward.mul(10f)), fbw, fbh, screen));
			assertEquals(fbw * 0.5f, screen.x, 2f);
			assertEquals(fbh * 0.5f, screen.y, 2f);
			assertFalse(camera.worldToScreen(new Vector3f(camera.position).sub(forward.mul(10f)), fbw, fbh, screen),
				"points behind the camera do not project");
		}
	}
}
