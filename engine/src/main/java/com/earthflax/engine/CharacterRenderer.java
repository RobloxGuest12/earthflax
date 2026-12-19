package com.earthflax.engine;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.player.PlayerState;
import org.joml.Matrix4f;
import org.joml.Vector3fc;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import java.util.HashMap;
import java.util.Map;

/**
 * Draws classic blocky earthflax avatars: head, torso, two arms and two legs
 * with faces, clothing styles, hats and accessories, plus simple walk and
 * jump animation. Every part is the same unit cube mesh transformed with the
 * model matrix and tinted per draw, so there are no per-avatar GPU resources
 * except small cached face textures.
 */
public final class CharacterRenderer implements AutoCloseable {

	// Body proportions in studs; the total height is ~4.95, matching PlayerPhysics.HEIGHT (5.0).
	private static final float LEG_W = 0.82f;
	private static final float LEG_D = 0.86f;
	private static final float LEG_H = 1.35f;
	private static final float LEG_X = 0.44f;
	private static final float TORSO_W = 1.72f;
	private static final float TORSO_H = 2.25f;
	private static final float TORSO_D = 0.86f;
	private static final float TORSO_CY = LEG_H + TORSO_H * 0.5f;
	private static final float SHOULDER_Y = LEG_H + TORSO_H;
	private static final float ARM_W = 0.62f;
	private static final float ARM_H = 2.15f;
	private static final float ARM_D = 0.82f;
	private static final float ARM_X = TORSO_W * 0.5f + ARM_W * 0.5f + 0.01f;
	private static final float HEAD_SIZE = 1.35f;
	private static final float HEAD_CY = SHOULDER_Y + HEAD_SIZE * 0.5f;
	private static final float HEAD_HALF = HEAD_SIZE * 0.5f;

	private final ShaderProgram shader;
	private final Mesh cube;
	private final Texture white;
	private final Map<String, Texture> faceTextures = new HashMap<>();
	private final Matrix4f root = new Matrix4f();
	private final Matrix4f model = new Matrix4f();
	private Texture bound;
	private boolean active;
	private RenderContext ctx;

	public CharacterRenderer() {
		shader = ShaderProgram.fromResource("world");
		cube = buildCube();
		white = Texture.white();
	}

	public ShaderProgram shader() {
		return shader;
	}

	/** Starts a batch of character draws using the given world environment. */
	public void begin(RenderContext context) {
		this.ctx = context;
		active = true;
		GL11.glEnable(GL11.GL_DEPTH_TEST);
		GL11.glDepthFunc(GL11.GL_LEQUAL);
		GL11.glDepthMask(true);
		GL11.glEnable(GL11.GL_CULL_FACE);
		GL11.glCullFace(GL11.GL_BACK);
		GL11.glDisable(GL11.GL_BLEND);
		shader.use();
		WorldRenderer.applyUniforms(shader, context, true);
		WorldRenderer.bindShadowTexture(context.shadow());
		bound = null;
		bind(white);
	}

	/** Ends the batch. */
	public void end() {
		active = false;
		ctx = null;
		GL20.glUseProgram(0);
	}

	public boolean isActive() {
		return active;
	}

	/**
	 * Renders one avatar standing at {@code feet} (player position, feet-based).
	 *
	 * @param flags     {@link PlayerState} flags for movement/animation
	 * @param walkPhase advancing phase in radians while walking
	 */
	public void render(Vector3fc feet, float yaw, float pitch, AvatarConfig avatarConfig,
		int flags, float walkPhase) {
		if (!active) {
			throw new IllegalStateException("call begin() before render()");
		}
		AvatarConfig av = avatarConfig == null ? new AvatarConfig() : avatarConfig.sanitized();
		int head = AvatarConfig.hexToRgb(av.head());
		int torso = AvatarConfig.hexToRgb(av.torso());
		int arms = AvatarConfig.hexToRgb(av.arms());
		int legs = AvatarConfig.hexToRgb(av.legs());

		boolean onGround = (flags & PlayerState.FLAG_ON_GROUND) != 0;
		boolean moving = (flags & PlayerState.FLAG_MOVING) != 0;
		float amp = moving && onGround ? 0.8f : 0f;
		float swing = (float) Math.sin(walkPhase) * amp;
		float idle = (float) Math.sin(walkPhase * 0.5f) * 0.03f;

		root.identity().translate(feet.x(), feet.y(), feet.z()).rotateY((float) Math.toRadians(-yaw));

		// ---- Legs ----
		float leftLegAngle = -swing;
		float rightLegAngle = swing;
		if (!onGround) {
			leftLegAngle = -0.22f;
			rightLegAngle = 0.28f;
		}
		drawLeg(-LEG_X, leftLegAngle, av.pants(), legs, arms);
		drawLeg(LEG_X, rightLegAngle, av.pants(), legs, arms);

		// ---- Torso ----
		bind(white);
		drawCube(0f, TORSO_CY, 0f, TORSO_W, TORSO_H, TORSO_D, torso, 1f);
		drawShirtDetails(av.shirt(), torso);

		// ---- Arms (swing opposite to the legs) ----
		float leftArmAngle = swing * 0.85f;
		float rightArmAngle = -swing * 0.85f;
		if (!onGround) {
			leftArmAngle = -2.2f;
			rightArmAngle = -2.2f;
		}
		drawArm(-ARM_X, leftArmAngle + idle, arms);
		drawArm(ARM_X, rightArmAngle - idle, arms);

		// ---- Hips / belt / accessories ----
		if ("jeans".equals(av.pants()) || "shorts".equals(av.pants())) {
			drawCube(0f, LEG_H + 0.07f, 0f, TORSO_W + 0.03f, 0.14f, TORSO_D + 0.03f, 0x2A2118, 1f);
			drawCube(0f, LEG_H + 0.07f, -(TORSO_D * 0.5f + 0.03f), 0.22f, 0.14f, 0.04f, 0xD9B44A, 1f);
		}
		if ("backpack".equals(av.accessory())) {
			drawCube(0f, TORSO_CY + 0.1f, TORSO_D * 0.5f + 0.21f, 1.05f, 1.45f, 0.42f, 0x6E4B2A, 1f);
			drawCube(0f, SHOULDER_Y - 0.42f, TORSO_D * 0.5f + 0.21f, 1.09f, 0.16f, 0.46f, 0x8A6238, 1f);
		}
		if ("scarf".equals(av.accessory())) {
			drawCube(0f, SHOULDER_Y - 0.06f, 0f, TORSO_W + 0.08f, 0.28f, TORSO_D + 0.08f, 0xD64541, 1f);
			drawCube(0.42f, SHOULDER_Y - 0.62f, -(TORSO_D * 0.5f + 0.07f), 0.26f, 0.82f, 0.12f, 0xC13A37, 1f);
			drawCube(0.42f, SHOULDER_Y - 1.07f, -(TORSO_D * 0.5f + 0.07f), 0.26f, 0.12f, 0.14f, 0xE8C55A, 1f);
		}

		// ---- Head (pitches with the look direction) ----
		float headPitch = (float) Math.toRadians(pitch) * 0.85f;
		model.set(root).translate(0f, SHOULDER_Y, 0f).rotateX(headPitch);
		drawCubeInModel(0f, HEAD_CY - SHOULDER_Y, 0f, HEAD_SIZE, HEAD_SIZE, HEAD_SIZE, head, 1f);
		// Face overlay maps the full texture onto the front (-Z) side.
		bind(faceTexture(av.face(), AvatarConfig.rgbToHex(head)));
		drawCubeInModel(0f, HEAD_CY - SHOULDER_Y, -(HEAD_HALF + 0.012f), HEAD_SIZE, HEAD_SIZE, 0.02f, 0xFFFFFF, 1f);
		bind(white);
		drawHat(av.hat(), torso);

		restoreRoot();
	}

	private void restoreRoot() {
		model.set(root);
	}

	private void drawLeg(float x, float angle, String pants, int legColor, int skinColor) {
		bind(white);
		Matrix4f base = new Matrix4f(root).translate(x, LEG_H, 0f).rotateX(angle);
		if ("shorts".equals(pants)) {
			float upper = LEG_H * 0.6f;
			float lower = LEG_H - upper;
			// Shorts cuff (upper part) around the hip.
			model.set(base).translate(0f, -upper * 0.5f, 0f).scale(LEG_W + 0.04f, upper, LEG_D + 0.04f);
			drawScaledCube(legColor, 0.95f);
			// Bare lower leg.
			model.set(base).translate(0f, -upper - lower * 0.5f, 0f).scale(LEG_W - 0.08f, lower, LEG_D - 0.08f);
			drawScaledCube(skinColor, 1f);
			// Shoe.
			model.set(base).translate(0f, -LEG_H + 0.11f, -0.08f).scale(LEG_W - 0.02f, 0.22f, LEG_D + 0.2f);
			drawScaledCube(0x2B2B30, 1f);
		} else {
			model.set(base).translate(0f, -LEG_H * 0.5f, 0f).scale(LEG_W, LEG_H, LEG_D);
			drawScaledCube(legColor, 1f);
			// Shoe.
			model.set(base).translate(0f, -LEG_H + 0.11f, -0.08f).scale(LEG_W + 0.04f, 0.22f, LEG_D + 0.22f);
			drawScaledCube(0x2B2B30, 1f);
			if ("jeans".equals(pants)) {
				int pocket = darken(legColor, 0.62f);
				model.set(base).translate(0f, -0.36f, -(LEG_D * 0.5f + 0.012f)).scale(LEG_W * 0.55f, 0.2f, 0.02f);
				drawScaledCube(pocket, 1f);
			}
		}
		restoreRoot();
	}

	private void drawArm(float x, float angle, int armColor) {
		bind(white);
		Matrix4f base = new Matrix4f(root).translate(x, SHOULDER_Y, 0f).rotateX(angle);
		model.set(base).translate(0f, -ARM_H * 0.5f, 0f).scale(ARM_W, ARM_H, ARM_D);
		drawScaledCube(armColor, 1f);
		// Slightly darker glove/hand tip so arms read better against the torso.
		model.set(base).translate(0f, -ARM_H + 0.2f, 0f).scale(ARM_W + 0.03f, 0.38f, ARM_D + 0.03f);
		drawScaledCube(armColor, 0.9f);
		restoreRoot();
	}

	private void drawShirtDetails(String shirt, int torsoColor) {
		if ("stripe".equals(shirt)) {
			int stripe = 0xECECEC;
			drawCube(0f, TORSO_CY + 0.55f, 0f, TORSO_W + 0.024f, 0.26f, TORSO_D + 0.024f, stripe, 1f);
			drawCube(0f, TORSO_CY - 0.55f, 0f, TORSO_W + 0.024f, 0.26f, TORSO_D + 0.024f, stripe, 1f);
		} else if ("jacket".equals(shirt)) {
			int panel = darken(torsoColor, 0.68f);
			int collar = darken(torsoColor, 0.55f);
			float front = -(TORSO_D * 0.5f + 0.014f);
			drawCube(-0.47f, TORSO_CY - 0.05f, front, 0.66f, TORSO_H - 0.1f, 0.03f, panel, 1f);
			drawCube(0.47f, TORSO_CY - 0.05f, front, 0.66f, TORSO_H - 0.1f, 0.03f, panel, 1f);
			drawCube(0f, TORSO_CY, front - 0.012f, 0.1f, TORSO_H - 0.2f, 0.03f, 0xD8D8D8, 1f);
			// Collar wraps the neck at the front and back.
			drawCube(0f, SHOULDER_Y - 0.12f, 0f, TORSO_W + 0.03f, 0.22f, TORSO_D + 0.03f, collar, 1f);
		}
	}

	private void drawHat(String hat, int torsoColor) {
		if (hat == null || "none".equals(hat)) {
			return;
		}
		float top = HEAD_CY - SHOULDER_Y + HEAD_HALF; // head top in neck-local space
		switch (hat) {
			case "cap" -> {
				int capColor = torsoColor;
				drawCubeInModel(0f, top + 0.14f, 0f, HEAD_SIZE + 0.1f, 0.34f, HEAD_SIZE + 0.1f, capColor, 1f);
				drawCubeInModel(0f, top + 0.05f, -(HEAD_HALF + 0.3f), 0.95f, 0.09f, 0.58f, darken(capColor, 0.75f), 1f);
				drawCubeInModel(0f, top + 0.33f, 0f, 0.16f, 0.08f, 0.16f, 0xE8E8E8, 1f);
			}
			case "beanie" -> {
				int color = lighten(torsoColor, 1.25f);
				drawCubeInModel(0f, top + 0.22f, 0f, HEAD_SIZE + 0.08f, 0.52f, HEAD_SIZE + 0.08f, color, 1f);
				drawCubeInModel(0f, top + 0.02f, 0f, HEAD_SIZE + 0.12f, 0.16f, HEAD_SIZE + 0.12f, darken(color, 0.78f), 1f);
				drawCubeInModel(0f, top + 0.62f, 0f, 0.32f, 0.32f, 0.32f, 0xF2F2F2, 1f);
			}
			case "crown" -> {
				int gold = 0xF2C230;
				drawCubeInModel(0f, top + 0.15f, 0f, HEAD_SIZE + 0.08f, 0.30f, HEAD_SIZE + 0.08f, gold, 1f);
				for (int sx = -1; sx <= 1; sx += 2) {
					for (int sz = -1; sz <= 1; sz += 2) {
						drawCubeInModel(sx * 0.52f, top + 0.44f, sz * 0.52f, 0.24f, 0.3f, 0.24f, gold, 1f);
					}
				}
				drawCubeInModel(0f, top + 0.5f, -0.64f, 0.24f, 0.32f, 0.2f, gold, 1f);
				drawCubeInModel(0f, top + 0.16f, -0.7f, 0.17f, 0.17f, 0.05f, 0xD2344A, 1f);
				drawCubeInModel(0f, top + 0.16f, 0.7f, 0.17f, 0.17f, 0.05f, 0x2F7FE0, 1f);
			}
			case "tophat" -> {
				int dark = 0x25252B;
				drawCubeInModel(0f, top + 0.06f, 0f, HEAD_SIZE + 0.3f, 0.12f, HEAD_SIZE + 0.3f, dark, 1f);
				drawCubeInModel(0f, top + 0.55f, 0f, 1.08f, 0.86f, 1.08f, dark, 1f);
				drawCubeInModel(0f, top + 0.2f, 0f, 1.12f, 0.17f, 1.12f, 0xB8323C, 1f);
			}
			default -> {
				// unknown hat names sanitize to "none" in AvatarConfig; nothing to draw
			}
		}
	}

	/** Draws the unit cube with a model matrix relative to the character root. */
	private void drawCube(float cx, float cy, float cz, float sx, float sy, float sz, int rgb, float shade) {
		bind(white);
		model.set(root).translate(cx, cy, cz).scale(sx, sy, sz);
		drawScaledCube(rgb, shade);
	}

	/** Draws the unit cube in neck-local model space (caller already set {@link #model} from root). */
	private void drawCubeInModel(float cx, float cy, float cz, float sx, float sy, float sz, int rgb, float shade) {
		bind(white);
		Matrix4f kept = new Matrix4f(model);
		model.translate(cx, cy, cz).scale(sx, sy, sz);
		drawScaledCube(rgb, shade);
		model.set(kept);
	}

	/** Issues the draw with the model matrix already containing translation+scale. */
	private void drawScaledCube(int rgb, float shade) {
		float r = Math.min(1f, ((rgb >> 16) & 0xFF) / 255f * shade);
		float g = Math.min(1f, ((rgb >> 8) & 0xFF) / 255f * shade);
		float b = Math.min(1f, (rgb & 0xFF) / 255f * shade);
		shader.set("uTint", r, g, b, 1f);
		shader.set("uModel", model);
		cube.draw();
	}

	private void bind(Texture texture) {
		if (bound == texture) {
			return;
		}
		bound = texture;
		texture.bind(0);
		shader.set("uTexture", 0);
	}

	private Texture faceTexture(String face, String headHex) {
		String key = face + ":" + headHex;
		Texture cached = faceTextures.get(key);
		if (cached != null) {
			return cached;
		}
		int[] px = FaceTextures.create(face, headHex);
		Texture texture = Texture.createPixelated(16, 16, px, false);
		faceTextures.put(key, texture);
		return texture;
	}

	private static int darken(int rgb, float factor) {
		int r = (int) (((rgb >> 16) & 0xFF) * factor);
		int g = (int) (((rgb >> 8) & 0xFF) * factor);
		int b = (int) ((rgb & 0xFF) * factor);
		return (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
	}

	private static int lighten(int rgb, float factor) {
		int r = (int) (((rgb >> 16) & 0xFF) * factor + 40 * (factor - 1f) * 2f);
		int g = (int) (((rgb >> 8) & 0xFF) * factor + 40 * (factor - 1f) * 2f);
		int b = (int) ((rgb & 0xFF) * factor + 40 * (factor - 1f) * 2f);
		return (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
	}

	private static int clampByte(int v) {
		return Math.max(0, Math.min(255, v));
	}

	private static Mesh buildCube() {
		MeshBuilder mb = new MeshBuilder(24);
		float h = 0.5f;
		// +Y
		addQuad(mb, 0, 1, 0, -h, h, -h, 0, 0, -h, h, h, 0, 1, h, h, h, 1, 1, h, h, -h, 1, 0);
		// -Y
		addQuad(mb, 0, -1, 0, -h, -h, -h, 0, 0, h, -h, -h, 1, 0, h, -h, h, 1, 1, -h, -h, h, 0, 1);
		// +X
		addQuad(mb, 1, 0, 0, h, -h, h, 0, 1, h, -h, -h, 1, 1, h, h, -h, 1, 0, h, h, h, 0, 0);
		// -X
		addQuad(mb, -1, 0, 0, -h, -h, -h, 0, 1, -h, -h, h, 1, 1, -h, h, h, 1, 0, -h, h, -h, 0, 0);
		// +Z
		addQuad(mb, 0, 0, 1, -h, -h, h, 0, 1, h, -h, h, 1, 1, h, h, h, 1, 0, -h, h, h, 0, 0);
		// -Z (front): unmirrored when viewed from outside, top of the image at v = 0
		addQuad(mb, 0, 0, -1, h, -h, -h, 0, 1, -h, -h, -h, 1, 1, -h, h, -h, 1, 0, h, h, -h, 0, 0);
		return mb.build();
	}

	private static void addQuad(MeshBuilder mb, float nx, float ny, float nz,
		float ax, float ay, float az, float au, float av,
		float bx, float by, float bz, float bu, float bv,
		float cx, float cy, float cz, float cu, float cv,
		float dx, float dy, float dz, float du, float dv) {
		int i0 = mb.vertex(ax, ay, az, nx, ny, nz, au, av, 1f, 1f, 1f, 1f);
		int i1 = mb.vertex(bx, by, bz, nx, ny, nz, bu, bv, 1f, 1f, 1f, 1f);
		int i2 = mb.vertex(cx, cy, cz, nx, ny, nz, cu, cv, 1f, 1f, 1f, 1f);
		int i3 = mb.vertex(dx, dy, dz, nx, ny, nz, du, dv, 1f, 1f, 1f, 1f);
		mb.quad(i0, i1, i2, i3);
	}

	@Override
	public void close() {
		for (Texture t : faceTextures.values()) {
			t.close();
		}
		faceTextures.clear();
		white.close();
		cube.close();
		shader.close();
	}
}
